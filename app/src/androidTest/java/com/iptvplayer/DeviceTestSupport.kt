package com.iptvplayer

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.pip.PipController
import com.iptvplayer.core.playback.PlaybackService
import com.iptvplayer.core.playback.PlaybackSessionController
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue

/** Shared helpers for the on-device G5/G6 assertion tests. */
internal object DeviceSupport {

    const val PLAYBACK_CHANNEL_ID = "background-playback"
    const val MEDIA_SESSION_EXTRA = "android.mediaSession"

    fun app(): IptvApplication =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as IptvApplication

    fun targetContext(): Context = InstrumentationRegistry.getInstrumentation().targetContext

    fun session(): PlaybackSessionController = app().playbackSession

    fun pipController(): PipController = session().privateField("pipController")

    /** The production Room database, reached through the session's repository graph. */
    fun database(): AppDatabase {
        val catalog = session().privateField<CatalogRepository>("catalog")
        return catalog.privateField<AppDatabase>("db")
    }

    /**
     * Inserts one playlist with live channels into the real on-device database.
     * Returns the playlist id (for cleanup) and the inserted streams in order.
     */
    fun seedChannels(
        count: Int,
        namePrefix: String = "Device Live",
        urlFor: (index: Int) -> String,
    ): Pair<Long, List<Stream>> = runBlocking {
        val db = database()
        val playlistId = db.playlistDao().insert(
            Playlist(
                name = "Device test ${System.nanoTime()}",
                type = PlaylistType.M3U,
                url = "http://host/list.m3u",
            ),
        )
        db.catalogDao().insertStreams(
            (0 until count).map { index ->
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "device:$playlistId:$index",
                    name = "$namePrefix ${index + 1}",
                    streamUrl = urlFor(index),
                    sortIndex = index,
                    channelNumber = index + 1,
                )
            },
        )
        val channels = db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
        playlistId to channels
    }

    fun deletePlaylist(playlistId: Long) = runBlocking {
        database().playlistDao().deleteById(playlistId)
    }

    fun await(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    fun awaitOrFail(label: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
        assertTrue("$label (timed out after ${timeoutMs}ms)", await(timeoutMs, condition))
    }

    fun onMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    fun <T> onMainResult(block: () -> T): T {
        val result = AtomicReference<T>()
        val failure = AtomicReference<Throwable?>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            try {
                result.set(block())
            } catch (t: Throwable) {
                failure.set(t)
            }
        }
        failure.get()?.let { throw it }
        return result.get()
    }

    /** Stops any session left behind by a test and waits until its player is gone. */
    fun stopSessionAndClearHandle() {
        onMain { runCatching { session().stop() } }
        await(8_000) {
            session().player.value == null &&
                session().stream.value == null &&
                com.iptvplayer.core.playback.PlaybackHandle.actions == null
        }
        // Clear the process-wide handle even if a test failed before the
        // session installed its own owner token.
        onMain {
            val cleanup = com.iptvplayer.core.playback.PlaybackHandle.install(
                com.iptvplayer.core.playback.PlaybackHandle.Actions(
                    play = {},
                    pause = {},
                    next = {},
                    previous = {},
                ),
            ) { 0L }
            cleanup.release()
        }
    }

    @Suppress("DEPRECATION")
    fun playbackServiceRunningForeground(): Boolean {
        val manager = app().getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return manager.getRunningServices(Int.MAX_VALUE).any { service ->
            service.service.className == PlaybackService::class.java.name && service.foreground
        }
    }

    @Suppress("DEPRECATION")
    fun playbackNotification(): Notification? {
        val manager = app().getSystemService(NotificationManager::class.java)
        return manager.activeNotifications
            .firstOrNull { it.notification.channelId == PLAYBACK_CHANNEL_ID }
            ?.notification
    }
}

/** Reads a private Kotlin property from the production object under test. */
internal fun <T> Any.privateField(name: String): T {
    var type: Class<*>? = javaClass
    while (type != null) {
        try {
            val field = type.getDeclaredField(name)
            field.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            return field.get(this) as T
        } catch (_: NoSuchFieldException) {
            type = type.superclass
        }
    }
    error("No field '$name' on ${javaClass.name}")
}
