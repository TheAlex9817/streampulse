package com.iptvplayer.core.work

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.prefs.SettingsRepository
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A recording that never got a byte must not be handed to the list as if it
 * had: `start` returns only once the provider has sent something.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingManagerTest {

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var manager: RecordingManager

    private fun stream() = Stream(
        playlistId = 1,
        uid = "live:1",
        name = "One",
        streamUrl = server.url("/live.ts").toString(),
    )

    private fun awaitFile(file: File, timeoutMs: Long = 5_000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (file.exists() && file.length() > 0) return true
            Thread.sleep(25)
        }
        return file.exists()
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val dir = Files.createTempDirectory("recording-manager").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "settings.preferences_pb")
        }
        manager = RecordingManager(
            RuntimeEnvironment.getApplication(),
            OkHttpClient(),
            SettingsRepository(dataStore),
        )
    }

    @After
    fun tearDown() {
        manager.stop()
        scope.cancel()
        server.shutdown()
    }

    @Test
    fun `start returns only once the provider has sent bytes`() = runBlocking {
        val body = "x".repeat(200_000)
        server.enqueue(MockResponse().setBody(body))

        val file = manager.start(stream())

        assertNotNull("a stream with bytes is a recording", file)
        assertTrue(file!!.name.endsWith(".ts"))
        // Let the body finish: the file is published when the copy ends.
        assertTrue("the recording is published at the end", awaitFile(file))
        assertEquals(body.length.toLong(), file.length())
    }

    @Test
    fun `a refused stream is null, not a recording that aborts`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))

        assertNull(manager.start(stream()))
        assertFalse(manager.isRecording.value)
    }
}
