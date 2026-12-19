package com.iptvplayer

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.compose.ui.unit.dp
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.local.AppDatabase
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Guards the visual polish of Live TV and Movies on phone and TV: no overlapping
 * banner metadata, aligned phone margins, room for a second TV channel row, a
 * full-height Play CTA and poster initials that clear the title.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualLayoutTest {

    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(SeedRule()).around(composeRule)

    class SeedRule : TestRule {
        override fun apply(base: Statement, description: Description): Statement =
            object : Statement() {
                override fun evaluate() {
                    seedDatabase()
                    base.evaluate()
                }
            }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
    fun `phone live banner stacks meta, aligns margins and shows both actions`() {
        composeRule.waitForIdle()
        val rangeText = TimeFormat.range(seedStart, seedEnd)
        val progress = composeRule.onNodeWithText("left", substring = true)
            .fetchSemanticsNode().boundsInRoot
        val ranges = composeRule.onAllNodesWithText(rangeText).fetchSemanticsNodes()
        val heroRange = ranges.minBy { abs(it.boundsInRoot.center.y - progress.center.y) }
            .boundsInRoot
        val density = composeRule.activity.resources.displayMetrics.density
        val verticalGap = progress.top - heroRange.bottom
        val horizontalGap = progress.left - heroRange.right
        assertTrue(
            "hero time $heroRange and remaining $progress must have clear separation",
            verticalGap >= 0f || horizontalGap >= 4f * density,
        )
        val row = composeRule.onNodeWithText("Canal Norte").fetchSemanticsNode().boundsInRoot
        assertEquals("phone Live margin", 12f * density, row.left, 1f)
        val fourthRow = composeRule.onNodeWithText("Mundo Noticias").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "fourth channel row must be fully visible at 360x800, bounds=$fourthRow",
            fourthRow.height >= 76f * density,
        )
        composeRule.onNodeWithText("Edición central", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Watch live").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add to Multiview")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `tv live reveals the second channel row with both actions intact`() {
        composeRule.waitForIdle()
        // waitForIdle only settles Compose: the channel page still arrives from
        // Room on a background executor, and the featured card renders nothing
        // without it. Wait for the first seeded channel, an independent signal,
        // instead of assuming the data is already there.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Canal Norte").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Watch live").assertIsDisplayed()
        composeRule.onNodeWithText("Add to Multiview").assertIsDisplayed()
        val density = composeRule.activity.resources.displayMetrics.density
        val rowBounds = composeRule.onNodeWithText("Cine Nocturno HD").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "second channel row must be fully visible, bounds=$rowBounds",
            rowBounds.height >= 76f * density,
        )
        composeRule.onNodeWithText("Ciclo de cine negro", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `tv movies Play CTA meets 48dp and poster initials clear the title`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Movies").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Play").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val initials = composeRule.onNodeWithText("CS", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val title = composeRule.onNodeWithText("La Ciudad Sumergida", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("initials $initials must end above title $title", initials.bottom <= title.top)
        assertTrue(
            "narrow TV metadata keeps the genre without the redundant quality estimate",
            composeRule.onAllNodesWithText("≈", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
    fun `phone movies keeps its quality metadata`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Movies").performClick()
        composeRule.waitForIdle()
        assertTrue(
            "phone metadata keeps quality",
            composeRule.onAllNodesWithText("≈ 4K", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
    }

    private companion object {
        @Volatile private var seedStart: Long = 0L
        @Volatile private var seedEnd: Long = 0L

        fun seedDatabase() {
            val context = RuntimeEnvironment.getApplication()
            context.deleteDatabase(AppDatabase.NAME)
            val db = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
                .allowMainThreadQueries()
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .build()
            try {
                runBlocking {
                    val now = System.currentTimeMillis()
                    seedStart = now - 15 * 60_000L
                    seedEnd = now + 45 * 60_000L
                    val playlistId = db.playlistDao().insert(
                        Playlist(
                            id = 1L,
                            name = "España Premium",
                            type = PlaylistType.M3U,
                            url = "http://example.invalid/list.m3u",
                            createdAt = 1L,
                            lastRefreshedAt = now - 60_000L,
                            liveCount = 12,
                            movieCount = 12,
                        ),
                    )
                    val liveCategories = listOf("Generalistas", "Deportes", "Cine", "Noticias", "Documentales")
                    val liveCategoryIds = liveCategories.mapIndexed { index, name ->
                        db.catalogDao().insertCategory(
                            Category(playlistId = playlistId, name = name, kind = StreamKind.LIVE, sortIndex = index),
                        )
                    }
                    val channelNames = listOf(
                        "Canal Norte", "Deportes Sur", "Cine Nocturno HD", "Mundo Noticias",
                        "DocuVida", "Cocina Real", "Viajes TV", "Canal Música",
                        "Infantil Sur", "Historia Viva HD", "Cine Clásico", "Acción Total",
                    )
                    val titles = listOf(
                        "Mañana en directo", "Derbi de la jornada", "Ciclo de cine negro",
                        "Edición central", "Océanos profundos", "Recetas de temporada",
                        "Rutas por el norte", "Clásicos en vinilo", "Aventuras animadas",
                        "Grandes civilizaciones", "Matinal de cine", "Maratón de acción",
                    )
                    val programs = mutableListOf<EpgProgram>()
                    val liveStreams = channelNames.mapIndexed { index, name ->
                        val key = "ch${index + 1}"
                        programs += EpgProgram(
                            playlistId = playlistId,
                            xmltvChannelId = key,
                            title = titles[index],
                            description = "Programación de ejemplo para la captura visual.",
                            startUtc = seedStart,
                            endUtc = seedEnd,
                        )
                        programs += EpgProgram(
                            playlistId = playlistId,
                            xmltvChannelId = key,
                            title = "Siguiente programa",
                            startUtc = seedEnd,
                            endUtc = seedEnd + 60 * 60_000L,
                        )
                        Stream(
                            playlistId = playlistId,
                            categoryId = liveCategoryIds[index % liveCategoryIds.size],
                            kind = StreamKind.LIVE,
                            uid = "live:$key",
                            remoteId = (index + 1).toString(),
                            name = name,
                            streamUrl = "http://example.invalid/live/$key.ts",
                            epgKey = key,
                            channelNumber = index + 1,
                            sortIndex = index,
                            providerOrder = index.toLong(),
                        )
                    }
                    db.catalogDao().insertStreams(liveStreams)
                    db.epgDao().insertPrograms(programs)

                    val movieCategories = listOf("Acción", "Comedia", "Drama", "Ciencia ficción", "Animación")
                    val movieCategoryIds = movieCategories.mapIndexed { index, name ->
                        db.catalogDao().insertCategory(
                            Category(playlistId = playlistId, name = name, kind = StreamKind.MOVIE, sortIndex = index),
                        )
                    }
                    val movieNames = listOf(
                        "El Último Faro 4K", "Sombras de Neptuno HD", "La Ciudad Sumergida",
                        "Órbita Cero 4K", "Café de Medianoche", "El Jardín de Acero HD",
                        "Rumbo al Norte", "La Última Estación", "Bajo el Agua",
                        "Fuego Lejano HD", "Voces del Bosque", "La Hora Azul",
                    )
                    db.catalogDao().insertStreams(
                        movieNames.mapIndexed { index, name ->
                            Stream(
                                playlistId = playlistId,
                                categoryId = movieCategoryIds[index % movieCategoryIds.size],
                                kind = StreamKind.MOVIE,
                                uid = "movie:$index",
                                remoteId = (100 + index).toString(),
                                name = name,
                                streamUrl = "http://example.invalid/movie/$index.mp4",
                                sortIndex = index,
                                providerOrder = index.toLong(),
                            )
                        },
                    )
                }
            } finally {
                db.close()
            }
        }
    }
}
