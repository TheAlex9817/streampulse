package com.iptvplayer.core.work

import android.content.Context
import com.iptvplayer.core.common.RecordingStorage
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.di.PlaybackClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CompletableDeferred
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * Records a live stream to a file on disk.
 *
 * Recording is implemented as a parallel download of the stream URL: the player
 * keeps playing from the network while this downloads the same bytes to a file.
 * The file is a raw container dump (TS/HLS) that any player can read back.
 *
 * Limitation: a provider that caps concurrent connections to one will stall one
 * of the two. A proper tee inside the player's data source would avoid that,
 * but it requires restarting playback, which is worse UX.
 */
@Singleton
class RecordingManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:PlaybackClient private val client: OkHttpClient,
    settings: SettingsRepository,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var job: Job? = null

    @Volatile
    private var call: Call? = null

    private val _isRecording = MutableStateFlow(false)

    /** Observable truth of the download job: the UI follows this, never a hand-written flag. */
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    /** Mirror of the storage setting: read synchronously when a recording starts. */
    @Volatile
    private var storage: RecordingStorage = RecordingStorage.INTERNAL

    init {
        scope.launch {
            settings.settings
                .map { it.recordingStorage }
                .distinctUntilChanged()
                .collect { storage = it }
        }
    }

    suspend fun start(stream: Stream): File? {
        stop()
        val dir = recordingDirectory(context, storage)
        val safe = stream.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40)
        val file = File(dir, "${safe}_${System.currentTimeMillis()}.ts")
        // The bytes land on a .part sibling first and are renamed only when the
        // copy ends, so a failed recording never shows up in the list as a
        // broken file.
        val temp = File(dir, "${file.name}.part")
        _isRecording.value = true
        // LAZY: the job is stored in `job` before the body can run, so the
        // finally block below always sees `job === self` and cannot leave
        // isRecording stuck on a recording that already finished.
        // The caller gets the file only once there are bytes on disk: returning
        // it earlier let the list show a recording that aborted a second later.
        val ready = CompletableDeferred<Boolean>()
        val started = scope.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext[Job]
            var copied = false
            try {
                val request = Request.Builder().url(stream.streamUrl).get().build()
                val active = client.newCall(request)
                call = active
                active.execute().use { response ->
                    val body = if (response.isSuccessful) response.body else null
                    if (body == null) ready.complete(false)
                    if (body != null) {
                        FileOutputStream(temp).use { out ->
                            body.byteStream().use { input ->
                                val buf = ByteArray(64 * 1024)
                                // isActive is the cancellation point: the read is
                                // blocking IO, only the cancelled call unblocks it.
                                while (isActive) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    out.flush()
                                    if (!ready.isCompleted) ready.complete(true)
                                }
                            }
                        }
                        copied = true
                    }
                }
                if (!ready.isCompleted) ready.complete(copied)
                if (copied) publish(temp, file) else temp.delete()
            } catch (e: CancellationException) {
                if (!ready.isCompleted) ready.complete(false)
                // The viewer stopped the recording: what was captured is a valid
                // recording, so it is kept.
                publish(temp, file)
                throw e
            } catch (e: Exception) {
                // A cancelled call surfaces as a plain IOException, and the job
                // is already cancelled by then: that is a deliberate stop, not
                // a failure. Anything else is a real error and the partial file
                // stays hidden.
                if (!ready.isCompleted) ready.complete(false)
                if (!isActive) publish(temp, file) else temp.delete()
            } finally {
                // Only the still-current job may clear the shared fields, so a
                // stale cleanup cannot unset a recording started right after.
                if (self != null && job === self) {
                    call = null
                    _isRecording.value = false
                }
            }
        }
        job = started
        started.start()
        val established = withTimeoutOrNull(START_TIMEOUT_MS) { ready.await() } ?: false
        if (!established) {
            // The provider refused, or answered too slowly to call it a start.
            stop()
            temp.delete()
            return null
        }
        return file
    }

    /** Renames the finished capture into the list; a clash loses the file. */
    private fun publish(temp: File, file: File) {
        if (!temp.exists()) return
        if (!temp.renameTo(file)) temp.delete()
    }

    fun stop() {
        // The job is cancelled first so the copy loop knows the stop was
        // deliberate; the cancelled call is what unblocks the thread parked in
        // execute(), so it has to follow.
        val j = job
        job = null
        j?.cancel()
        // The coroutine's finally only clears the call while it is still the
        // current job, and by now it is not: clear it here or a dead call lives
        // until the next recording.
        call?.cancel()
        call = null
        _isRecording.value = false
    }

    fun recordings(): List<File> =
        // Both folders: switching the storage setting must not hide what was
        // already recorded in the other one.
        RecordingStorage.entries
            .flatMap { recordingDirectory(context, it).listFiles()?.toList().orEmpty() }
            .filter { it.isFile && !it.name.endsWith(".part") }
            .sortedByDescending { it.lastModified() }

    fun delete(file: File): Boolean = file.delete()
}

/** How long [RecordingManager.start] waits for the provider to send a byte. */
private const val START_TIMEOUT_MS = 15_000L
