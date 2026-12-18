package com.iptvplayer.feature.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.iptvplayer.core.data.prefs.SettingsRepository
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The two live audio options are independent and off by default: a viewer who
 * never touched them must keep the stock audio path, and turning one on must
 * not turn the other on.
 */
class LiveAudioSettingsTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var settings: SettingsRepository

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(temporary.newFolder(), "settings.preferences_pb")
        }
        settings = SettingsRepository(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `the live audio options are off by default`() = runBlocking {
        val snapshot = settings.settings.first()

        assertFalse(snapshot.liveVolumeLeveling)
        assertFalse(snapshot.liveDialogueEnhancement)
    }

    @Test
    fun `each live audio option toggles independently`() = runBlocking {
        settings.setLiveVolumeLeveling(true)
        assertEquals(true, settings.settings.first().liveVolumeLeveling)
        assertEquals(false, settings.settings.first().liveDialogueEnhancement)

        settings.setLiveDialogueEnhancement(true)
        settings.setLiveVolumeLeveling(false)

        val snapshot = settings.settings.first()
        assertEquals(false, snapshot.liveVolumeLeveling)
        assertEquals(true, snapshot.liveDialogueEnhancement)
    }
}
