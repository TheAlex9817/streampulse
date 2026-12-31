package com.iptvplayer.feature.live

import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.collectAsLazyPagingItems
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.ui.components.IconPill
import com.iptvplayer.core.ui.theme.IptvTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The automatic focus restore of the channel grid is meant for the
 * return-from-player case: the screen is recreated and must land on the
 * channel that was playing. It must not overrule a viewer who already moved
 * focus somewhere else while the list was still loading.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveFocusRestoreTest {

    @get:Rule
    val compose = createComposeRule()

    private fun channel(id: Long) = Stream(
        id = id,
        playlistId = 1L,
        kind = StreamKind.LIVE,
        uid = "live:$id",
        name = "Channel $id",
        streamUrl = "http://example.invalid/live/$id.ts",
        epgKey = "ch$id",
        channelNumber = id.toInt(),
    )

    /** Holds the first page load until the test releases it. */
    private class LoadGate {
        private val open = MutableStateFlow(false)
        fun release() {
            open.value = true
        }
        suspend fun await() = open.first { it }
    }

    private class GatedPagingSource(
        private val streams: List<Stream>,
        private val gate: LoadGate,
    ) : PagingSource<Int, Stream>() {
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Stream> {
            gate.await()
            return LoadResult.Page(data = streams, prevKey = null, nextKey = null)
        }

        override fun getRefreshKey(state: PagingState<Int, Stream>): Int? = null
    }

    /**
     * Robolectric starts in touch input mode, where clickable focus targets are
     * not focusable. A television is driven by a remote, so the test provides a
     * keyboard input mode instead of changing any production behavior.
     */
    private val keyboardInput = object : InputModeManager {
        override val inputMode: InputMode get() = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode): Boolean = true
    }

    /**
     * The screen content plus the focus target that lives in the app top bar:
     * a round icon action above the list, exactly like the gear the viewer
     * reaches with the D-pad.
     */
    @Composable
    private fun ContentUnderTest(
        streams: List<Stream>,
        gate: LoadGate,
        lastPosition: LiveTvViewModel.ChannelPosition?,
    ) {
        CompositionLocalProvider(LocalInputModeManager provides keyboardInput) {
            IptvTheme(isTv = true) {
                Column {
                    IconPill(
                        icon = Icons.Outlined.Settings,
                        contentDescription = "Settings",
                        onClick = {},
                    )
                    val items = remember(streams) {
                        Pager(PagingConfig(pageSize = 20)) { GatedPagingSource(streams, gate) }.flow
                    }.collectAsLazyPagingItems()
                    LiveContent(
                        channels = items,
                        categories = emptyList(),
                        playlists = emptyList(),
                        filters = LiveFilters(),
                        tags = emptyList(),
                        nowPlaying = emptyMap(),
                        channelCount = streams.size,
                        favouriteUids = emptySet(),
                        qualityLabels = emptyMap(),
                        lastPosition = lastPosition,
                        home = LiveHomeState(),
                        previewEnabled = false,
                        previewGuard = ChannelPreviewGuard(),
                        hasPin = false,
                        lockedCount = 0,
                        allCategories = "All",
                        allPlaylists = "All playlists",
                        onSelectCategory = {},
                        onSelectTag = {},
                        onSelectPlaylist = {},
                        onToggleFavourites = {},
                        onToggleRadio = {},
                        onToggleQualitySort = {},
                        onTogglePreview = {},
                        createPreviewPlayer = { awaitCancellation() },
                        onManageGroups = {},
                        onUnlockGroups = {},
                        onChannelFocused = { _, _ -> },
                        onChannelClick = {},
                        onToggleFavourite = {},
                        onMapEpg = {},
                        onManage = {},
                        onLongPress = {},
                        onOpenMultiview = { _, _ -> },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    private fun waitForSavedChannel() {
        val deadline = System.currentTimeMillis() + 5_000
        while (compose.onAllNodesWithText("Channel 2").fetchSemanticsNodes().isEmpty()) {
            check(System.currentTimeMillis() < deadline) { "saved channel row never appeared" }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(10)
        }
        compose.waitForIdle()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `a completed late load keeps focus where the viewer already moved it`() {
        val gate = LoadGate()
        val channels = (1..6).map { channel(it.toLong()) }
        compose.setContent {
            ContentUnderTest(
                streams = channels,
                gate = gate,
                lastPosition = LiveTvViewModel.ChannelPosition(index = 1, id = channels[1].id),
            )
        }
        compose.waitForIdle()

        // The viewer navigates the content while the list is still loading:
        // any D-pad press since the screen appeared is the viewer's intent.
        compose.onNodeWithText("All").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("All").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        // Then the focus lands on a top bar action and the viewer waits.
        compose.onNodeWithContentDescription("Settings").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Settings").assertIsFocused()

        // The list finishes loading late: it must not reclaim the focus.
        gate.release()
        waitForSavedChannel()

        compose.onNodeWithContentDescription("Settings").assertIsFocused()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `without viewer keys the completed load still restores the saved channel`() {
        val gate = LoadGate()
        val channels = (1..6).map { channel(it.toLong()) }
        compose.setContent {
            ContentUnderTest(
                streams = channels,
                gate = gate,
                lastPosition = LiveTvViewModel.ChannelPosition(index = 1, id = channels[1].id),
            )
        }
        compose.waitForIdle()

        // Coming back from the player recreates the screen: no key was pressed
        // yet, so the saved channel is where focus must land.
        gate.release()
        waitForSavedChannel()

        compose.onNodeWithText("Channel 2").assertIsFocused()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `a stale saved index still restores the channel by id`() {
        val gate = LoadGate()
        val channels = ((3L..42L).map { channel(it) } + channel(2L))
        compose.setContent {
            ContentUnderTest(
                streams = channels,
                gate = gate,
                lastPosition = LiveTvViewModel.ChannelPosition(index = 1, id = 2L),
            )
        }
        compose.waitForIdle()

        gate.release()
        waitForSavedChannel()

        compose.onNodeWithText("Channel 2").assertIsFocused()
    }
}
