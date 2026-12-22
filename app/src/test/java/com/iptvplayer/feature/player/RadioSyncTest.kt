package com.iptvplayer.feature.player

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.iptvplayer.core.data.model.RadioStation
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.playback.RadioSyncController
import com.iptvplayer.core.playback.RadioSyncEngine
import com.iptvplayer.core.playback.RadioVideoAudio
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The radio-sync state machine: one engine at a time, the picture muted while
 * it plays, pause/resume mirrored exactly, and the manual delay clamped and
 * remembered per channel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RadioSyncTest {

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var settings: SettingsRepository

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("radio-sync-test").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "settings.preferences_pb")
        }
        settings = SettingsRepository(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private class FakeEngine : RadioSyncEngine {
        val calls = mutableListOf<String>()
        var lastDelayMs = 0
        private var onError: ((String) -> Unit)? = null

        override fun start(url: String, onError: (String) -> Unit) {
            calls += "start:$url"
            this.onError = onError
        }

        fun fail(message: String) {
            onError?.invoke(message)
        }

        override fun setDelayMs(ms: Int) {
            lastDelayMs = ms
            calls += "delay:$ms"
        }

        override fun pause() {
            calls += "pause"
        }

        override fun resume() {
            calls += "resume"
        }

        override fun stop() {
            calls += "stop"
        }

        override fun release() {
            calls += "release"
        }
    }

    private class FakeVideoAudio : RadioVideoAudio {
        val calls = mutableListOf<String>()

        override fun mute() {
            calls += "mute"
        }

        override fun restore() {
            calls += "restore"
        }
    }

    private class Harness {
        val engines = mutableListOf<FakeEngine>()
        val video = FakeVideoAudio()
        val persisted = mutableListOf<Pair<Long?, Int>>()
        val controller = RadioSyncController(
            engineFactory = { FakeEngine().also { engines += it } },
            videoAudio = video,
            persistDelay = { channelId, delayMs -> persisted += channelId to delayMs },
        )

        val engine: FakeEngine get() = engines.single()
    }

    private val cope = RadioStation(
        id = "cope",
        name = "Cope",
        streamUrl = "https://cope.test/live.mp3",
    )
    private val marca = RadioStation(
        id = "marca",
        name = "Radio Marca",
        streamUrl = "https://marca.test/live.mp3",
    )

    @Test
    fun `starting a station starts one engine and mutes the picture`() {
        val harness = Harness()
        harness.controller.start(cope, channelId = 7L, initialDelayMs = 1_500)

        assertEquals(1, harness.engines.size)
        assertEquals(
            listOf("delay:1500", "start:https://cope.test/live.mp3"),
            harness.engine.calls,
        )
        assertEquals(listOf("mute"), harness.video.calls)
        assertEquals(1_500, harness.controller.state.value.delayMs)
        assertTrue(harness.controller.state.value.enabled)
    }

    @Test
    fun `the same station never starts a second engine`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)
        harness.controller.start(cope, 7L, 0)

        assertEquals(1, harness.engines.size)
        assertEquals(1, harness.engine.calls.count { it.startsWith("start:") })
    }

    @Test
    fun `choosing another station stops the first engine before starting the next`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)
        harness.controller.start(marca, 7L, 0)

        assertEquals(2, harness.engines.size)
        assertEquals(listOf("stop", "release"), harness.engines[0].calls.takeLast(2))
        assertEquals("start:https://marca.test/live.mp3", harness.engines[1].calls.last())
        assertEquals("marca", harness.controller.state.value.station?.id)
    }

    @Test
    fun `the radio pauses and resumes with the picture exactly once`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)

        harness.controller.onPicturePlaying(false)
        harness.controller.onPicturePlaying(false)
        assertEquals(1, harness.engine.calls.count { it == "pause" })

        harness.controller.onPicturePlaying(true)
        harness.controller.onPicturePlaying(true)
        assertEquals(1, harness.engine.calls.count { it == "resume" })
        assertFalse(harness.controller.state.value.waitingForPicture)
    }

    @Test
    fun `a rebuffer holds the radio until the picture plays again`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)

        // A rebuffer or a reconnecting live window surfaces as "not playing".
        harness.controller.onPicturePlaying(false)
        assertTrue(harness.controller.state.value.waitingForPicture)
        assertEquals(1, harness.engine.calls.count { it == "pause" })

        harness.controller.onPicturePlaying(true)
        assertFalse(harness.controller.state.value.waitingForPicture)
        assertEquals(1, harness.engine.calls.count { it == "resume" })
    }

    @Test
    fun `starting while the picture is paused starts the radio held`() {
        val harness = Harness()
        harness.controller.onPicturePlaying(false)
        harness.controller.start(cope, 7L, 0)

        assertEquals(
            listOf("delay:0", "start:https://cope.test/live.mp3", "pause"),
            harness.engine.calls,
        )
        assertTrue(harness.controller.state.value.waitingForPicture)
    }

    @Test
    fun `the delay is clamped to the half-second grid and saved for the channel`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)

        harness.controller.setDelayMs(730)
        assertEquals(500, harness.controller.state.value.delayMs)
        assertEquals(500, harness.engine.lastDelayMs)

        harness.controller.setDelayMs(31_000)
        assertEquals(30_000, harness.controller.state.value.delayMs)

        harness.controller.stepDelay(-1)
        assertEquals(29_500, harness.controller.state.value.delayMs)

        harness.controller.setDelayMs(-500)
        assertEquals(0, harness.controller.state.value.delayMs)

        assertEquals(
            listOf(7L to 500, 7L to 30_000, 7L to 29_500, 7L to 0),
            harness.persisted,
        )
    }

    @Test
    fun `a saved channel delay is applied when its station starts`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 7_300)

        assertEquals(7_500, harness.engine.lastDelayMs)
        assertEquals(7_500, harness.controller.state.value.delayMs)
    }

    @Test
    fun `a channel change stops the mode and restores the picture audio`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)

        // A refresh of the same channel is not a change.
        harness.controller.onChannelChanged(7L)
        assertTrue(harness.controller.state.value.enabled)

        harness.controller.onChannelChanged(8L)
        assertFalse(harness.controller.state.value.enabled)
        assertEquals(listOf("stop", "release"), harness.engine.calls.takeLast(2))
        assertEquals(listOf("mute", "restore"), harness.video.calls)
    }

    @Test
    fun `stopping releases the engine exactly once and a new start gets a fresh one`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)

        harness.controller.stop()
        harness.controller.stop()

        assertEquals(1, harness.engine.calls.count { it == "stop" })
        assertEquals(1, harness.engine.calls.count { it == "release" })
        assertEquals(listOf("mute", "restore"), harness.video.calls)

        harness.controller.start(cope, 7L, 0)
        assertEquals(2, harness.engines.size)
    }

    @Test
    fun `a station failure releases the engine restores the picture and exposes the error`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)

        harness.engine.fail("The stream could not be reached.")

        assertFalse(harness.controller.state.value.enabled)
        assertEquals("The stream could not be reached.", harness.controller.state.value.error)
        assertEquals(listOf("stop", "release"), harness.engine.calls.takeLast(2))
        assertEquals(listOf("mute", "restore"), harness.video.calls)
    }

    @Test
    fun `a failure from a replaced engine is ignored`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)
        harness.controller.start(marca, 7L, 0)

        harness.engines[0].fail("Old station failed")

        assertEquals("marca", harness.controller.state.value.station?.id)
        assertNull(harness.controller.state.value.error)
        assertTrue(harness.controller.state.value.enabled)
    }

    @Test
    fun `starting another station or changing channel clears a previous error`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)
        harness.engine.fail("Failed")
        assertFalse(harness.controller.state.value.enabled)

        harness.controller.start(marca, 7L, 0)
        assertNull(harness.controller.state.value.error)
        assertTrue(harness.controller.state.value.enabled)

        harness.engines.last().fail("Failed again")
        harness.controller.onChannelChanged(8L)
        assertNull(harness.controller.state.value.error)
    }

    @Test
    fun `clearing the error returns the radio to idle`() {
        val harness = Harness()
        harness.controller.start(cope, 7L, 0)
        harness.engine.fail("Failed")

        harness.controller.clearError()

        assertNull(harness.controller.state.value.error)
        assertFalse(harness.controller.state.value.enabled)
    }

    @Test
    fun `the delay is remembered per channel with the last one as fallback`() = runBlocking {
        assertEquals(0, settings.radioDelayMs(7L))

        settings.setRadioDelayMs(7L, 4_000)
        assertEquals(4_000, settings.radioDelayMs(7L))
        // A channel without an entry yet inherits the last delay used.
        assertEquals(4_000, settings.radioDelayMs(9L))

        settings.setRadioDelayMs(9L, 1_500)
        assertEquals(1_500, settings.radioDelayMs(9L))
        assertEquals(4_000, settings.radioDelayMs(7L))

        // Out-of-range and off-grid writes land on the engine's grid.
        settings.setRadioDelayMs(7L, 31_000)
        assertEquals(30_000, settings.radioDelayMs(7L))
        settings.setRadioDelayMs(7L, 730)
        assertEquals(500, settings.radioDelayMs(7L))
    }
}
