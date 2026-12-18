package com.iptvplayer.feature.remote

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.iptvplayer.R
import com.iptvplayer.core.remote.CompanionNotice
import com.iptvplayer.core.remote.RemoteActions
import com.iptvplayer.core.remote.RemoteCommand
import com.iptvplayer.core.remote.RemoteNavigation
import com.iptvplayer.core.remote.RemoteState
import com.iptvplayer.core.ui.theme.IptvTheme
import com.iptvplayer.feature.guide.SpoilerMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The companion controls stay phone-only: programme info, transport, hand-off,
 * navigation and ordinary search text, all as plain commands.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompanionControlsTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun resetSpoiler() {
        SpoilerMode.reset()
    }

    @After
    fun clearSpoiler() {
        SpoilerMode.reset()
    }

    private fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    @Test
    fun `programme info shows only what the peer's guide knows`() {
        compose.setContent {
            IptvTheme {
                CompanionNowNext(
                    RemoteState(
                        device = "Salón",
                        title = "LaLiga",
                        playing = true,
                        nowTitle = "Match",
                        nextTitle = "News",
                    ),
                )
            }
        }

        compose.onNodeWithText("LaLiga").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.live_companion_now, "Match")).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.live_companion_next, "News")).assertIsDisplayed()
    }

    @Test
    fun `programme info hides the next line when there is none`() {
        compose.setContent {
            IptvTheme {
                CompanionNowNext(RemoteState(device = "Salón", title = "LaLiga", playing = true))
            }
        }

        compose.onNodeWithText("LaLiga").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.live_companion_next, ""), substring = true).assertDoesNotExist()
    }

    @Test
    fun `replay steps clamp at the start and keep the peer position otherwise`() {
        val sent = ArrayList<RemoteCommand>()
        compose.setContent {
            IptvTheme {
                CompanionMediaControls(
                    state = RemoteState(device = "Salón", playing = true, positionMs = 10_000),
                    onCommand = { sent += it },
                )
            }
        }

        compose.onNodeWithText(string(R.string.live_companion_seek_back)).performClick()
        compose.onNodeWithText(string(R.string.live_companion_seek_forward)).performClick()

        assertEquals(
            listOf(
                RemoteCommand(RemoteActions.SEEK, positionMs = 0L),
                RemoteCommand(RemoteActions.SEEK, positionMs = 25_000L),
            ),
            sent,
        )
    }

    @Test
    fun `transport buttons send their actions`() {
        val sent = ArrayList<RemoteCommand>()
        compose.setContent {
            IptvTheme {
                CompanionMediaControls(
                    state = RemoteState(device = "Salón", playing = true),
                    onCommand = { sent += it },
                )
            }
        }

        compose.onNodeWithText(string(com.iptvplayer.core.R.string.remote_pause)).performClick()
        compose.onNodeWithText(string(com.iptvplayer.core.R.string.remote_next)).performClick()

        assertEquals(
            listOf(RemoteCommand(RemoteActions.PAUSE), RemoteCommand(RemoteActions.NEXT)),
            sent,
        )
    }

    @Test
    fun `bring to phone is offered only for a playing live peer`() {
        var brought = 0
        compose.setContent {
            IptvTheme {
                CompanionHandoff(
                    state = RemoteState(device = "Salón", title = "Movie", playing = true, kind = "MOVIE"),
                    canSendToTv = false,
                    onSendToTv = {},
                    onBringToPhone = { brought++ },
                )
            }
        }

        compose.onNodeWithText(string(R.string.live_companion_bring_to_phone)).assertIsNotEnabled()
        compose.onNodeWithText(string(com.iptvplayer.core.R.string.remote_send_current)).assertIsNotEnabled()
        assertEquals(0, brought)
    }

    @Test
    fun `navigation buttons stay on the allow-listed destinations`() {
        val targets = ArrayList<String>()
        val searches = ArrayList<String>()
        compose.setContent {
            IptvTheme {
                CompanionNavigation(
                    onNavigate = { targets += it },
                    onSearch = { searches += it },
                )
            }
        }

        compose.onNodeWithText(string(com.iptvplayer.core.R.string.nav_guide)).performClick()
        compose.onNodeWithText(string(com.iptvplayer.core.R.string.multiview_open))
            .performScrollTo()
            .performClick()
        compose.onNodeWithText(string(com.iptvplayer.core.R.string.action_back))
            .performScrollTo()
            .performClick()

        assertEquals(
            listOf(RemoteNavigation.GUIDE, RemoteNavigation.MULTIVIEW, RemoteNavigation.BACK),
            targets,
        )

        compose.onNode(hasSetTextAction()).performTextInput("la liga")
        compose.onNodeWithText(string(R.string.live_companion_search_send)).performClick()
        assertEquals(listOf("la liga"), searches)
    }

    @Test
    fun `a notice is spoken in the user's words`() {
        compose.setContent {
            IptvTheme {
                CompanionNoticeText(CompanionNotice.HANDOFF_FAILED)
            }
        }

        compose.onNodeWithText(string(R.string.live_companion_handoff_failed)).assertIsDisplayed()
        assertTrue(RemoteNavigation.GUIDE in RemoteNavigation.ALL)
    }

    @Test
    fun `programme info masks live titles while the phone opts in`() {
        compose.setContent {
            IptvTheme {
                CompanionNowNext(
                    RemoteState(
                        device = "Salón",
                        title = "LaLiga",
                        playing = true,
                        kind = "LIVE",
                        nowTitle = "Match",
                        nextTitle = "News",
                    ),
                )
            }
        }
        compose.onNodeWithText("LaLiga").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.live_companion_now, "Match")).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.live_companion_next, "News")).assertIsDisplayed()

        compose.runOnIdle { SpoilerMode.toggle() }
        compose.waitForIdle()

        // The channel stays; the programme titles become placeholders.
        compose.onNodeWithText("LaLiga").assertIsDisplayed()
        compose.onNodeWithText(
            string(R.string.live_companion_now, string(R.string.spoiler_hidden_programme)),
        ).assertIsDisplayed()
        compose.onNodeWithText(
            string(R.string.live_companion_next, string(R.string.spoiler_hidden_programme)),
        ).assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Match").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("News").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `programme info keeps vod titles while the phone opts in`() {
        SpoilerMode.toggle()
        compose.setContent {
            IptvTheme {
                CompanionNowNext(
                    RemoteState(
                        device = "Salón",
                        title = "LaLiga",
                        playing = true,
                        kind = "MOVIE",
                        nowTitle = "A Film",
                    ),
                )
            }
        }
        compose.onNodeWithText("LaLiga").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.live_companion_now, "A Film")).assertIsDisplayed()
    }
}
