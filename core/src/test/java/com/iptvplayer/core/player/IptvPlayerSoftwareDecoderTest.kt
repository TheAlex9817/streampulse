package com.iptvplayer.core.player

import android.content.Context
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A channel can ask for the software decoder even when hardware decoding is
 * enabled globally; the per-channel flag must survive into play().
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IptvPlayerSoftwareDecoderTest {

    private fun settings() = AppSettings(
        useHardwareDecoding = true,
        timeshiftEnabled = false,
        timeshiftStorage = TimeshiftStorage.Ram,
        bufferSizeMs = 1500,
        lowLatencyMode = false,
    )

    private fun softwareOnly(player: IptvPlayer): Boolean {
        val field = IptvPlayer::class.java.getDeclaredField("softwareOnly")
        field.isAccessible = true
        return field.getBoolean(player)
    }

    @Test
    fun `a channel forcing software decoding keeps the flag after play`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val player = IptvPlayer(context, OkHttpClient(), "ua", settings(), enableCast = false)
        try {
            val stream = Stream(
                playlistId = 1,
                kind = StreamKind.LIVE,
                uid = "u",
                name = "Channel",
                streamUrl = "http://127.0.0.1:1/live.ts",
                forceSoftwareDecoder = true,
            )

            player.play(stream)

            assertTrue("per-channel software decoder was overwritten", softwareOnly(player))
        } finally {
            player.release()
        }
    }

    @Test
    fun `a normal channel still uses hardware decoding when enabled`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val player = IptvPlayer(context, OkHttpClient(), "ua", settings(), enableCast = false)
        try {
            val stream = Stream(
                playlistId = 1,
                kind = StreamKind.LIVE,
                uid = "u2",
                name = "Channel",
                streamUrl = "http://127.0.0.1:1/live.ts",
            )

            player.play(stream)

            assertFalse(softwareOnly(player))
        } finally {
            player.release()
        }
    }
}
