package com.iptvplayer.core.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.player.IptvPlayer
import com.iptvplayer.core.player.timeshift.TsFixture
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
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
 * Timeshift is opt-in: an install that never touched the toggle reads it as
 * off, and the toggle is still what opens (or closes) the local proxy.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsRepositoryTest {

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: SettingsRepository

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("settings-repo-test").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "settings.preferences_pb")
        }
        repository = SettingsRepository(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    @Test
    fun `an unset timeshift preference reads false`() = runBlocking {
        assertFalse(repository.settings.first().timeshiftEnabled)
    }

    @Test
    fun `the timeshift toggle starts the proxy only when it is on`() = runBlocking {
        val frames = (0..10).map { step -> TsFixture.Frame(pts = step * 180_000L, keyframe = true) }
        val server = MockWebServer()
        repeat(4) { server.enqueue(MockResponse().setBody(Buffer().write(TsFixture.stream(frames)))) }
        server.start()
        val url = server.url("/live.ts").toString()
        try {
            repository.setTimeshiftEnabled(true)
            assertTrue(repository.settings.first().timeshiftEnabled)
            val enabled = player(repository.settings.first())
            try {
                enabled.play(url, StreamKind.LIVE)
                assertNotNull("an enabled toggle must open the loopback proxy", timeshiftSession(enabled))
            } finally {
                enabled.release()
            }

            repository.setTimeshiftEnabled(false)
            assertFalse(repository.settings.first().timeshiftEnabled)
            val disabled = player(repository.settings.first())
            try {
                disabled.play(url, StreamKind.LIVE)
                assertNull("a disabled toggle must not open the proxy", timeshiftSession(disabled))
            } finally {
                disabled.release()
            }
        } finally {
            server.shutdown()
        }
    }

    private fun player(settings: AppSettings) = IptvPlayer(
        RuntimeEnvironment.getApplication(),
        OkHttpClient(),
        "ua",
        settings,
        enableCast = false,
    )

    /** The proxy session the player opened, or null when timeshift did not apply. */
    private fun timeshiftSession(player: IptvPlayer): Any? {
        val field = IptvPlayer::class.java.getDeclaredField("timeshift")
        field.isAccessible = true
        return field.get(player)
    }
}
