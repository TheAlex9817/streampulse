package com.iptvplayer.core.data.repo

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The catalog is the only radio data the rest of the feature trusts: the four
 * bundled streams must parse, user changes must survive a restart and a bad
 * entry must be rejected instead of silently breaking playback.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RadioStationRepositoryTest {

    private lateinit var context: Context
    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: RadioStationRepository

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        dir = Files.createTempDirectory("radio-catalog").toFile()
        newDataStore()
        repository = RadioStationRepository(dataStore, context)
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun newDataStore() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "radio.preferences_pb")
        }
    }

    private suspend fun restart() {
        scope.cancel()
        scope.coroutineContext[Job]?.join()
        newDataStore()
        repository = RadioStationRepository(dataStore, context)
    }

    private fun reason(result: RadioCatalogResult): RadioCatalogResult.Reason =
        (result as RadioCatalogResult.Rejected).reason

    @Test
    fun `bundled catalog parses with four unique official stations`() = runBlocking {
        val catalog = repository.catalog()

        assertEquals(4, catalog.size)
        assertTrue(catalog.all { it.builtin })
        assertEquals(4, catalog.map { it.id }.toSet().size)
        assertEquals(4, catalog.map { it.streamUrl }.toSet().size)
        assertEquals(
            mapOf(
                "COPE" to "https://net2-cope-flucast.flumotion.com/cope/net2.mp3.m3u",
                "Cadena SER" to "https://playerservices.streamtheworld.com/api/livestream-redirect/CADENASER_SC.mp3",
                "Radio Marca" to "https://playerservices.streamtheworld.com/api/livestream-redirect/RADIOMARCA_NACIONAL.mp3",
                "Radio Sevilla" to "https://playerservices.streamtheworld.com/api/livestream-redirect/SER_SEVILLA_SC.mp3",
            ),
            catalog.associate { it.name to it.streamUrl },
        )
    }

    @Test
    fun `user addition persists across a restart`() = runBlocking {
        val added = repository.add("Radio Test", "https://example.com/live.mp3")

        assertTrue(added is RadioCatalogResult.Success)
        restart()

        val catalog = repository.catalog()
        assertEquals(5, catalog.size)
        val station = catalog.single { it.name == "Radio Test" }
        assertEquals("https://example.com/live.mp3", station.streamUrl)
        assertTrue(!station.builtin)
    }

    @Test
    fun `duplicate url is rejected`() = runBlocking {
        val builtinUrl = repository.catalog().first().streamUrl

        assertEquals(RadioCatalogResult.Reason.DUPLICATE_URL, reason(repository.add("Copy", builtinUrl)))

        assertTrue(repository.add("Mine", "https://example.com/mine.mp3") is RadioCatalogResult.Success)
        assertEquals(
            RadioCatalogResult.Reason.DUPLICATE_URL,
            reason(repository.add("Mine again", "https://example.com/mine.mp3")),
        )
        assertEquals(5, repository.catalog().size)
    }

    @Test
    fun `invalid url is rejected`() = runBlocking {
        assertEquals(RadioCatalogResult.Reason.INVALID_URL, reason(repository.add("Bad", "not a url")))
        assertEquals(RadioCatalogResult.Reason.INVALID_URL, reason(repository.add("Bad", "ftp://host/live.mp3")))
        assertEquals(RadioCatalogResult.Reason.INVALID_URL, reason(repository.add("Bad", "https://")))
        assertEquals(4, repository.catalog().size)
    }

    @Test
    fun `blank name is rejected`() = runBlocking {
        assertEquals(
            RadioCatalogResult.Reason.BLANK_NAME,
            reason(repository.add("  ", "https://example.com/live.mp3")),
        )
        assertEquals(4, repository.catalog().size)
    }

    @Test
    fun `builtin stations are protected from edit and remove`() = runBlocking {
        val cope = repository.catalog().single { it.name == "COPE" }

        assertEquals(
            RadioCatalogResult.Reason.BUILTIN_PROTECTED,
            reason(repository.edit(cope.id, "Other", "https://example.com/other.mp3")),
        )
        assertEquals(
            RadioCatalogResult.Reason.BUILTIN_PROTECTED,
            reason(repository.remove(cope.id)),
        )
        assertEquals(cope, repository.catalog().single { it.id == cope.id })
    }

    @Test
    fun `builtin can be overridden and removed by explicit rule`() = runBlocking {
        val marca = repository.catalog().single { it.name == "Radio Marca" }

        val edited = repository.edit(
            marca.id,
            "Radio Marca Sevilla",
            "https://example.com/marca.mp3",
            allowBuiltin = true,
        )
        assertTrue(edited is RadioCatalogResult.Success)
        restart()
        assertEquals(
            "Radio Marca Sevilla",
            repository.catalog().single { it.id == marca.id }.name,
        )

        assertTrue(repository.remove(marca.id, allowBuiltin = true) is RadioCatalogResult.Success)
        restart()
        assertEquals(3, repository.catalog().count { it.builtin })
    }

    @Test
    fun `user station can be edited and removed`() = runBlocking {
        val added = repository.add("Mine", "https://example.com/mine.mp3") as RadioCatalogResult.Success

        assertTrue(
            repository.edit(added.station.id, "Mine 2", "https://example.com/mine2.mp3")
                is RadioCatalogResult.Success,
        )
        assertEquals("Mine 2", repository.catalog().single { it.id == added.station.id }.name)

        assertTrue(repository.remove(added.station.id) is RadioCatalogResult.Success)
        assertEquals(4, repository.catalog().size)
    }

    @Test
    fun `unknown station is not found`() = runBlocking {
        assertEquals(
            RadioCatalogResult.Reason.NOT_FOUND,
            reason(repository.edit("missing", "Name", "https://example.com/a.mp3")),
        )
        assertEquals(RadioCatalogResult.Reason.NOT_FOUND, reason(repository.remove("missing")))
    }
}
