package com.iptvplayer.core.work

import android.content.Context
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.di.PlaybackClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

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
    @ApplicationContext private val context: Context,
    @PlaybackClient private val client: OkHttpClient,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var currentFile: File? = null

    val isRecording: Boolean get() = job?.isActive == true

    fun start(stream: Stream): File {
        stop()
        val dir = File(context.filesDir, "recordings").apply { mkdirs() }
        val safe = stream.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40)
        val file = File(dir, "${safe}_${System.currentTimeMillis()}.ts")
        currentFile = file
        job = scope.launch {
            runCatching {
                val request = Request.Builder().url(stream.streamUrl).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body ?: return@use
                    FileOutputStream(file).use { out ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                out.flush()
                            }
                        }
                    }
                }
            }
        }
        return file
    }

    fun stop() {
        val j = job
        job = null
        scope.launch {
            j?.cancelAndJoin()
        }
        currentFile = null
    }

    fun recordings(): List<File> =
        File(context.filesDir, "recordings").listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun delete(file: File): Boolean = file.delete()
}
