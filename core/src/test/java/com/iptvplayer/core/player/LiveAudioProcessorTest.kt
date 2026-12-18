package com.iptvplayer.core.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import com.iptvplayer.core.common.LiveAudioOptions
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.AppSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The live stages sit in the PCM path, so the tests feed synthetic buffers
 * through the real [AudioProcessor] contract: what the player is playing
 * decides whether the bytes change, and every encoding it does not understand
 * must come out exactly as it went in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveAudioProcessorTest {

    private val stereo16 = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)

    private fun pcm16(samples: ShortArray): ByteBuffer {
        val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buffer.putShort(it) }
        buffer.flip()
        return buffer
    }

    private fun readShorts(processor: BaseAudioProcessor): ShortArray {
        val output = processor.getOutput()
        val shorts = ShortArray(output.remaining() / 2)
        output.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        return shorts
    }

    @Test
    fun `pcm passes through unchanged while the stream is not live`() {
        val processor = LiveAudioProcessor(LiveAudioOptions(volumeLeveling = true, dialogueEnhancement = true))
        processor.configure(stereo16)
        val input = shortArrayOf(1_000, -1_000, 20_000, -20_000, 5, 7)

        processor.queueInput(pcm16(input))

        assertArrayEquals(input, readShorts(processor))
    }

    @Test
    fun `live audio is processed and stays inside the sample range`() {
        val processor = LiveAudioProcessor(LiveAudioOptions(volumeLeveling = true))
        processor.configure(stereo16)
        processor.setLive(true)
        val loud = ShortArray(4_096) { Short.MAX_VALUE }
        var last = ShortArray(0)
        repeat(20) {
            processor.queueInput(pcm16(loud))
            last = readShorts(processor)
        }

        assertTrue("loud live audio was not attenuated", last.maxOf { abs(it.toInt()) } < Short.MAX_VALUE / 2)
        assertTrue("a positive peak wrapped negative", last.all { it >= 0 })
    }

    @Test
    fun `an unsupported encoding passes through`() {
        val processor = LiveAudioProcessor(LiveAudioOptions(volumeLeveling = true, dialogueEnhancement = true))
        val pcm24 = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_24BIT)
        processor.configure(pcm24)
        processor.setLive(true)
        val bytes = ByteArray(64) { (it * 7).toByte() }
        val input = ByteBuffer.wrap(bytes.copyOf())

        processor.queueInput(input)
        val output = processor.getOutput()
        val actual = ByteArray(output.remaining()).also { output.get(it) }

        assertArrayEquals(bytes, actual)
    }

    @Test
    fun `switching to an episode turns the stages back off`() {
        val processor = LiveAudioProcessor(LiveAudioOptions(volumeLeveling = true))
        processor.configure(stereo16)
        processor.setLive(true)
        repeat(10) {
            processor.queueInput(pcm16(ShortArray(1_024) { Short.MAX_VALUE }))
            readShorts(processor)
        }

        processor.setLive(false)
        val input = shortArrayOf(12_345, -12_345, 7, -7)
        processor.queueInput(pcm16(input))

        assertArrayEquals(input, readShorts(processor))
    }

    @Test
    fun `float pcm is processed without leaving full scale`() {
        val processor = LiveAudioProcessor(LiveAudioOptions(volumeLeveling = true, dialogueEnhancement = true))
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        processor.setLive(true)
        val buffer = ByteBuffer.allocate(1_024 * 2 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(1_024 * 2) { buffer.putFloat(if (it % 2 == 0) 1f else -1f) }
        buffer.flip()

        processor.queueInput(buffer)
        val output = processor.getOutput().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val values = FloatArray(output.remaining()).also { output.get(it) }

        values.forEach { assertTrue("float sample out of range: $it", abs(it) <= 1f) }
    }

    @Test
    fun `the audio delay still delays pcm`() {
        // The delay shares the audio sink with the live stages, so it has to keep
        // its old behaviour: silence while the ring fills, then the input.
        val processor = AudioDelayProcessor(delayMs = 10)
        processor.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT))
        val first = ShortArray(480) { (it + 1).toShort() }

        processor.queueInput(pcm16(first))
        val initial = readShorts(processor)
        processor.queueInput(pcm16(ShortArray(480)))
        val delayed = readShorts(processor)

        assertTrue("the delay did not start with silence", initial.all { it.toInt() == 0 })
        assertArrayEquals(first, delayed)
    }

    @Test
    fun `the player runs the live stages only for live streams`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val settings = AppSettings(
            timeshiftEnabled = false,
            audioDelayMs = 200,
            liveVolumeLeveling = true,
            liveDialogueEnhancement = true,
        )
        val player = IptvPlayer(context, OkHttpClient(), "ua", settings, enableCast = false)
        try {
            val processorField = IptvPlayer::class.java.getDeclaredField("liveAudioProcessor")
                .apply { isAccessible = true }
            val processor = processorField.get(player) as LiveAudioProcessor
            val liveField = LiveAudioProcessor::class.java.getDeclaredField("live")
                .apply { isAccessible = true }

            player.play(
                Stream(
                    playlistId = 1,
                    kind = StreamKind.LIVE,
                    uid = "u",
                    name = "Channel",
                    streamUrl = "http://127.0.0.1:1/live.ts",
                ),
            )
            assertTrue("a live channel did not enable the stages", liveField.getBoolean(processor))

            player.play("http://127.0.0.1:1/movie.mp4", StreamKind.SERIES)
            assertFalse("an episode kept the live stages", liveField.getBoolean(processor))
        } finally {
            player.release()
        }
    }

    @Test
    fun `both options off keep the stock audio path`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val settings = AppSettings(timeshiftEnabled = false)
        val player = IptvPlayer(context, OkHttpClient(), "ua", settings, enableCast = false)
        try {
            val processorField = IptvPlayer::class.java.getDeclaredField("liveAudioProcessor")
                .apply { isAccessible = true }

            assertEquals(null, processorField.get(player))
        } finally {
            player.release()
        }
    }
}
