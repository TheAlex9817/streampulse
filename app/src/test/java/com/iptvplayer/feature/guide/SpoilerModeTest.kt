package com.iptvplayer.feature.guide

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.EpgSearchResult
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.remote.RemoteState
import com.iptvplayer.core.ui.theme.IptvTheme
import com.iptvplayer.feature.live.ChannelRow
import com.iptvplayer.feature.live.LiveHomeRow
import com.iptvplayer.feature.live.LiveHomeState
import com.iptvplayer.feature.search.ProgrammeResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The anti-spoiler opt-in and the text it masks on the live surfaces. It hides
 * titles and descriptions only; channel identity, times, progress and tuning
 * have to survive.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpoilerModeTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() {
        SpoilerMode.reset()
    }

    @After
    fun tearDown() {
        SpoilerMode.reset()
    }

    private fun channel(
        id: Long = 1L,
        name: String = "News One",
        epgKey: String = "ch1",
    ) = Stream(
        id = id,
        playlistId = 1L,
        kind = StreamKind.LIVE,
        uid = "live:$id",
        name = name,
        streamUrl = "http://example.invalid/live/$id.ts",
        epgKey = epgKey,
        channelNumber = id.toInt(),
    )

    private fun programme(title: String, start: Long, end: Long) = EpgProgram(
        playlistId = 1L,
        xmltvChannelId = "ch1",
        title = title,
        startUtc = start,
        endUtc = end,
    )

    @Test
    fun antiSpoilerIsSessionWideOffByDefaultAndToggles() {
        assertFalse(SpoilerMode.enabled)
        SpoilerMode.toggle()
        assertTrue(SpoilerMode.enabled)
        SpoilerMode.toggle()
        assertFalse(SpoilerMode.enabled)
    }

    @Test
    fun titleAndDescriptionAreMaskedOnlyWhileEnabled() {
        compose.setContent {
            IptvTheme {
                Column {
                    Text(spoilerTitle("Final score"))
                    Text(spoilerDescription("The winner is decided") ?: "No description")
                }
            }
        }
        compose.onNodeWithText("Final score").assertIsDisplayed()
        compose.onNodeWithText("The winner is decided").assertIsDisplayed()

        compose.runOnIdle { SpoilerMode.toggle() }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Final score").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("The winner is decided").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Hidden programme").assertIsDisplayed()
        compose.onNodeWithText("Description hidden by anti-spoiler mode").assertIsDisplayed()

        compose.runOnIdle { SpoilerMode.toggle() }
        compose.waitForIdle()
        compose.onNodeWithText("Final score").assertIsDisplayed()
        compose.onNodeWithText("The winner is decided").assertIsDisplayed()
    }

    @Test
    fun missingDescriptionStaysEmptyInsteadOfInventingOne() {
        compose.setContent {
            IptvTheme { Text(spoilerDescription(null) ?: "No description") }
        }
        compose.runOnIdle { SpoilerMode.toggle() }
        compose.waitForIdle()
        compose.onNodeWithText("No description").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Description hidden").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun pillTogglesTheMode() {
        compose.setContent { IptvTheme { SpoilerModePill() } }
        compose.onNodeWithText("Anti-spoiler").performClick()
        compose.waitForIdle()
        assertTrue(SpoilerMode.enabled)
    }

    @Test
    fun liveHomeHidesProgrammeTitleButKeepsChannelIdentity() {
        val now = 1_900_000_000_000L
        val home = LiveHomeState(profileId = 1L, resume = channel())
        val nowPlaying = mapOf(
            EpgProgram.mapKey(1L, "ch1") to
                programme("Evening Report", now - 60_000L, now + 60_000L),
        )
        compose.setContent {
            IptvTheme(isTv = true) {
                LiveHomeRow(home = home, onOpen = {}, nowPlaying = nowPlaying)
            }
        }
        compose.onNodeWithText("Evening Report").assertIsDisplayed()

        compose.runOnIdle { SpoilerMode.toggle() }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Evening Report").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("News One").assertIsDisplayed()
        compose.onNodeWithText("Hidden programme").assertIsDisplayed()
    }

    @Test
    fun channelCardHidesProgrammeTitleButKeepsTimesProgressAndTuning() {
        val now = System.currentTimeMillis()
        val program = programme("Evening Report", now - 15 * 60_000L, now + 45 * 60_000L)
        var tuned = 0
        compose.setContent {
            IptvTheme(isTv = true) {
                ChannelRow(stream = channel(), program = program, onClick = { tuned++ })
            }
        }
        compose.onNodeWithText("Evening Report", substring = true).assertIsDisplayed()

        compose.runOnIdle { SpoilerMode.toggle() }
        compose.waitForIdle()
        assertTrue(
            compose.onAllNodesWithText("Evening Report", substring = true).fetchSemanticsNodes().isEmpty(),
        )
        compose.onNodeWithText(
            TimeFormat.range(program.startUtc, program.endUtc),
            substring = true,
        ).assertIsDisplayed()
        assertTrue(
            "progress must survive the masking",
            compose.onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            ).fetchSemanticsNodes().isNotEmpty(),
        )
        compose.onNodeWithText("News One").performClick()
        compose.waitForIdle()
        assertEquals(1, tuned)
    }

    @Test
    fun companionStateMasksLiveTitlesOnlyWhileEnabled() {
        val live = RemoteState(
            device = "Salon",
            title = "LaLiga",
            playing = true,
            positionMs = 12_000L,
            kind = "LIVE",
            nowTitle = "Match",
            nextTitle = "News",
        )
        assertEquals(
            live,
            spoilerSafeCompanionState(live, enabled = false, placeholder = "Hidden programme"),
        )

        val masked = spoilerSafeCompanionState(live, enabled = true, placeholder = "Hidden programme")
        assertEquals("Hidden programme", masked.nowTitle)
        assertEquals("Hidden programme", masked.nextTitle)
        // Channel identity, transport and the original state survive.
        assertEquals("LaLiga", masked.title)
        assertEquals(12_000L, masked.positionMs)
        assertEquals("Match", live.nowTitle)

        // A VOD session is not a live spoiler and is sent exactly as it is.
        val vod = live.copy(kind = "MOVIE", nowTitle = "A Film", nextTitle = null)
        assertEquals(
            vod,
            spoilerSafeCompanionState(vod, enabled = true, placeholder = "Hidden programme"),
        )

        // Unknown now/next stays unknown: no invented placeholder.
        val unknown = live.copy(nowTitle = null, nextTitle = null)
        assertEquals(
            unknown,
            spoilerSafeCompanionState(unknown, enabled = true, placeholder = "Hidden programme"),
        )
    }

    @Test
    fun searchProgrammeResultHidesTitleButKeepsTimesAndChannel() {
        val start = 1_900_000_000_000L
        val end = start + 30 * 60_000L
        val result = EpgSearchResult(
            program = programme("Evening Report", start, end),
            channelName = "News One",
            streamId = 1L,
            channelLogoUrl = null,
        )
        compose.setContent {
            IptvTheme(isTv = true) {
                ProgrammeResult(result = result, onClick = {})
            }
        }
        compose.onNodeWithText("Evening Report").assertIsDisplayed()

        compose.runOnIdle { SpoilerMode.toggle() }
        compose.waitForIdle()

        assertTrue(compose.onAllNodesWithText("Evening Report").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText(TimeFormat.range(start, end), substring = true).assertIsDisplayed()
        compose.onNodeWithText("News One", substring = true).assertIsDisplayed()
    }
}
