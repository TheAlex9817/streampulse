package com.iptvplayer.feature.player

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.iptvplayer.core.common.TimeFormat
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.ui.theme.IptvTheme
import com.iptvplayer.feature.guide.SpoilerMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerGuideTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun resetSpoilerMode() {
        SpoilerMode.reset()
    }

    private val now = 1_900_000_000_000L

    private fun channel(
        id: Long,
        name: String = "Channel $id",
        epgKey: String? = "ch$id",
        playlistId: Long = 1L,
    ) = Stream(
        id = id,
        playlistId = playlistId,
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
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun tvGuideIsASidePanelThatKeepsTheVideoVisible() {
        compose.setContent {
            IptvTheme(isTv = true) {
                Box(Modifier.fillMaxSize()) {
                    PlayerLiveGuide(
                        channels = listOf(channel(1), channel(2)),
                        recentChannels = emptyList(),
                        currentId = 1L,
                        isTv = true,
                        onSelect = {},
                        onDismiss = {},
                        loadProgramme = { null to null },
                        nowMillis = now,
                    )
                }
            }
        }
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Live guide · 2").fetchSemanticsNode().boundsInRoot
        assertTrue("TV guide must sit on the right half, title=$title root=$root", title.left > root.width / 2f)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h360dp-land-xxhdpi")
    fun landscapePhoneGuideIsAlsoASidePanel() {
        compose.setContent {
            IptvTheme(isTv = false) {
                Box(Modifier.fillMaxSize()) {
                    PlayerLiveGuide(
                        channels = listOf(channel(1), channel(2)),
                        recentChannels = emptyList(),
                        currentId = 1L,
                        isTv = false,
                        onSelect = {},
                        onDismiss = {},
                        loadProgramme = { null to null },
                        nowMillis = now,
                    )
                }
            }
        }
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Live guide · 2").fetchSemanticsNode().boundsInRoot
        assertTrue("Landscape phone guide must keep video visible on the left, title=$title root=$root", title.left > root.width / 2f)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h720dp-xxhdpi")
    fun narrowPhoneGuideUsesTheFullWidthAccessibly() {
        compose.setContent {
            IptvTheme(isTv = false) {
                Box(Modifier.fillMaxSize()) {
                    PlayerLiveGuide(
                        channels = listOf(channel(1), channel(2)),
                        recentChannels = emptyList(),
                        currentId = 1L,
                        isTv = false,
                        onSelect = {},
                        onDismiss = {},
                        loadProgramme = { null to null },
                        nowMillis = now,
                    )
                }
            }
        }
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Live guide · 2")
        title.assertIsDisplayed()
        assertTrue(
            "Narrow guide must use the available width",
            title.fetchSemanticsNode().boundsInRoot.left < root.width / 2f,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun guideShowsNowNextProgressRecentAndFallback() {
        val start = now - 15 * 60_000L
        val end = now + 45 * 60_000L
        val nextStart = end
        compose.setContent {
            IptvTheme(isTv = true) {
                Box(Modifier.fillMaxSize()) {
                    PlayerLiveGuide(
                        channels = listOf(
                            channel(1, "News One"),
                            channel(2, "Music Two"),
                            channel(3, "Noir Three"),
                        ),
                        recentChannels = listOf(channel(3, "Noir Three")),
                        currentId = 1L,
                        isTv = true,
                        onSelect = {},
                        onDismiss = {},
                        loadProgramme = { stream ->
                            when (stream.id) {
                                1L -> programme("Evening Report", start, end) to
                                    programme("Late Edition", nextStart, nextStart + 1_800_000L)
                                2L -> null to null
                                else -> programme("Noir Marathon", start, end) to
                                    programme("Midnight News", nextStart, nextStart + 1_800_000L)
                            }
                        },
                        nowMillis = now,
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Recent").assertIsDisplayed()
        compose.onNodeWithText("Evening Report").assertIsDisplayed()
        compose.onNodeWithText(
            "Next ${TimeFormat.time(nextStart)} · Late Edition",
        ).assertIsDisplayed()
        compose.onNodeWithText("No programme information").assertIsDisplayed()
        assertTrue(
            "guide rows must expose programme progress",
            compose.onAllNodes(
                androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(
                    SemanticsProperties.ProgressBarRangeInfo,
                ),
            ).fetchSemanticsNodes().isNotEmpty(),
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun guideLoadsOnlyComposedRowsForLargePlaylists() {
        val loaded = mutableListOf<Long>()
        val channels = (1L..80L).map { channel(it) }
        compose.setContent {
            IptvTheme(isTv = true) {
                Box(Modifier.fillMaxSize()) {
                    PlayerLiveGuide(
                        channels = channels,
                        recentChannels = emptyList(),
                        currentId = 40L,
                        isTv = true,
                        onSelect = {},
                        onDismiss = {},
                        loadProgramme = { stream ->
                            loaded += stream.id
                            null to null
                        },
                        nowMillis = now,
                    )
                }
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { 40L in loaded }
        val snapshot = loaded.toList()
        assertTrue("current/focused row must be loaded", 40L in snapshot)
        assertTrue("visible rows only, got ${snapshot.size}: $snapshot", snapshot.size < 20)
        assertFalse("far rows must not be queried", 1L in snapshot)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun guideReloadsWhenTheChannelEpgKeyChangesWithoutStaleData() {
        val channels = androidx.compose.runtime.mutableStateOf(listOf(channel(1, "News", epgKey = "old")))
        compose.setContent {
            IptvTheme(isTv = true) {
                Box(Modifier.fillMaxSize()) {
                    PlayerLiveGuide(
                        channels = channels.value,
                        recentChannels = emptyList(),
                        currentId = 1L,
                        isTv = true,
                        onSelect = {},
                        onDismiss = {},
                        loadProgramme = { stream ->
                            if (stream.epgKey == "old") {
                                programme("Old Show", now - 60_000L, now + 60_000L) to null
                            } else {
                                programme("New Show", now - 60_000L, now + 60_000L) to null
                            }
                        },
                        nowMillis = now,
                    )
                }
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Old Show").fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnUiThread {
            channels.value = listOf(channel(1, "News", epgKey = "new"))
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("New Show").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(compose.onAllNodesWithText("Old Show").fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun browsingOnlyMovesFocusAndOkOrTapTunes() {
        val selected = mutableListOf<Long>()
        var dismissed = 0
        compose.setContent {
            IptvTheme(isTv = true) {
                Box(Modifier.fillMaxSize()) {
                    PlayerLiveGuide(
                        channels = listOf(channel(1, "News"), channel(2, "Sport"), channel(3, "Cinema")),
                        recentChannels = listOf(channel(4, "Recent Channel")),
                        currentId = 2L,
                        isTv = true,
                        onSelect = { selected += it },
                        onDismiss = { dismissed += 1 },
                        loadProgramme = { null to null },
                        nowMillis = now,
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Sport").assertIsFocused()
        compose.onNodeWithText("Sport").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNodeWithText("Cinema").assertIsFocused()
        assertTrue("focus browsing must not tune", selected.isEmpty())
        compose.onNodeWithText("Cinema").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(listOf(3L), selected)

        compose.onNodeWithText("Recent Channel").performClick()
        compose.waitForIdle()
        assertEquals(listOf(3L, 4L), selected)
        assertEquals("selecting a row must not dismiss the guide", 0, dismissed)

        compose.onNodeWithText("Close").performClick()
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun guideRefreshesNowNextWhenTheClockCrossesTheProgrammeBoundary() {
        val start = 1_900_000_000_000L
        val boundary = start + 60_000L
        val clock = mutableStateOf(start)
        val first = programme("First Programme", start - 600_000L, boundary)
        val second = programme("Second Programme", boundary, boundary + 1_800_000L)
        compose.setContent {
            IptvTheme(isTv = true) {
                Box(Modifier.fillMaxSize()) {
                    PlayerLiveGuide(
                        channels = listOf(channel(1, "News")),
                        recentChannels = emptyList(),
                        currentId = 1L,
                        isTv = true,
                        onSelect = {},
                        onDismiss = {},
                        loadProgramme = {
                            if (clock.value <= boundary) first to null else second to null
                        },
                        nowMillis = clock.value,
                    )
                }
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("First Programme").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("First Programme").assertIsDisplayed()

        compose.runOnIdle { clock.value = boundary + 1L }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Second Programme").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Second Programme").assertIsDisplayed()
        assertTrue(
            "the ended programme must not stay visible after the boundary",
            compose.onAllNodesWithText("First Programme").fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun antiSpoilerHidesTitlesButKeepsChannelTimesAndTuning() {
        SpoilerMode.reset()
        val selected = mutableListOf<Long>()
        val start = now - 15 * 60_000L
        val end = now + 45 * 60_000L
        compose.setContent {
            IptvTheme(isTv = true) {
                Box(Modifier.fillMaxSize()) {
                    PlayerLiveGuide(
                        channels = listOf(channel(1, "News One")),
                        recentChannels = emptyList(),
                        currentId = 1L,
                        isTv = true,
                        onSelect = { selected += it },
                        onDismiss = {},
                        loadProgramme = {
                            programme("Evening Report", start, end) to
                                programme("Late Edition", end, end + 1_800_000L)
                        },
                        nowMillis = now,
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Evening Report").assertIsDisplayed()

        compose.onNodeWithText("Anti-spoiler").performClick()
        compose.waitForIdle()

        assertTrue(compose.onAllNodesWithText("Evening Report").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Late Edition").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("News One").assertIsDisplayed()
        compose.onNodeWithText(TimeFormat.range(start, end), substring = true).assertIsDisplayed()
        compose.onNodeWithText("Hidden programme").assertIsDisplayed()
        compose.onNodeWithText("Hides guide titles in the app, not the video").assertIsDisplayed()

        compose.onNodeWithText("News One").performClick()
        compose.waitForIdle()
        assertEquals(listOf(1L), selected)
    }
}
