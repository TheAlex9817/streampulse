package com.iptvplayer.core.player

import com.iptvplayer.core.data.prefs.AppSettings
import com.iptvplayer.core.data.prefs.ImagePreset
import com.iptvplayer.core.data.prefs.TimeshiftStorage
import okhttp3.OkHttpClient
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The constructor applies the picture filters before anything else runs.
 *
 * It reads the preset and sharpening fields, so they must already exist when
 * the init block runs: declared later, Kotlin would leave them null and a
 * viewer with sharpening on (or a preset set) crashed as soon as the player
 * opened. Each case builds a real player with the setting and releases it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IptvPlayerInitEffectsTest {

    private fun build(
        sharpening: Boolean = false,
        preset: ImagePreset = ImagePreset.Standard,
    ): IptvPlayer = IptvPlayer(
        RuntimeEnvironment.getApplication(),
        OkHttpClient(),
        "ua",
        AppSettings(
            useHardwareDecoding = true,
            timeshiftEnabled = false,
            timeshiftStorage = TimeshiftStorage.Ram,
            bufferSizeMs = 1_500,
            lowLatencyMode = true,
            videoSharpening = sharpening,
            imagePreset = preset,
        ),
        enableCast = false,
    )

    @Test
    fun `sharpening on at startup builds the player`() {
        build(sharpening = true).release()
    }

    @Test
    fun `a colour preset at startup builds the player`() {
        build(preset = ImagePreset.Sports).release()
    }

    @Test
    fun `both filters at startup build the player`() {
        build(sharpening = true, preset = ImagePreset.Vivid).release()
    }
}
