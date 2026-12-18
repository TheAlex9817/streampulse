package com.iptvplayer.feature.player

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.iptvplayer.core.data.model.Category
import com.iptvplayer.core.data.model.Playlist
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.PressKind
import com.iptvplayer.core.data.prefs.RemoteAction
import com.iptvplayer.core.data.prefs.RemoteButton
import com.iptvplayer.core.data.prefs.RemoteButtonMappings
import com.iptvplayer.testsupport.TestStack
import com.iptvplayer.testsupport.awaitCondition
import com.iptvplayer.testsupport.callOnClearedForTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Next/previous zapping must follow playlist order and wrap at both ends after
 * the channel list is loaded and reused across switches.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerViewModelZappingTest {

    private lateinit var stack: TestStack
    private lateinit var channels: List<Stream>

    @Before
    fun setUp() = runBlocking {
        stack = TestStack()
        stack.settings.setTimeshiftEnabled(false)
        val playlistId = stack.db.playlistDao().insert(
            Playlist(name = "p", type = PlaylistType.XTREAM, url = "http://panel"),
        )
        stack.db.catalogDao().insertStreams(
            (1..3).map { index ->
                Stream(
                    playlistId = playlistId,
                    kind = StreamKind.LIVE,
                    uid = "live:$index",
                    name = "Channel $index",
                    streamUrl = "http://127.0.0.1:1/$index.ts",
                    channelNumber = index,
                    sortIndex = index,
                )
            },
        )
        channels = stack.db.catalogDao().streamsOfPlaylist(playlistId, StreamKind.LIVE)
    }

    @After
    fun tearDown() {
        stack.close()
    }

    private fun playerViewModel() = PlayerViewModel(
        savedStateHandle = SavedStateHandle(),
        session = stack.playbackSession,
        catalog = stack.catalog,
        recording = stack.recording,
        playerFactory = stack.playerFactory,
        floatingPrefs = stack.floatingPrefs,
        settings = stack.settings,
        reminderSwitcher = stack.reminderSwitcher,
        context = stack.context,
    )

    private fun settleMain(ms: Long = 120) {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test
    fun `promoting a floating channel transfers the main volume and mutes the demoted player`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            viewModel.zapTo(channels[0])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
            assertTrue(awaitCondition { viewModel.player.value != null })
            val oldMainPlayer = viewModel.player.value!!
            viewModel.setVolume(0.35f)
            assertEquals(0.35f, oldMainPlayer.activePlayer.volume, 0.0001f)

            viewModel.addFloating(channels[1])
            assertTrue(awaitCondition { viewModel.floating.value.size == 1 })
            val promotedPlayer = viewModel.floating.value.single().player

            viewModel.promoteFloating(0)
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })

            assertSame(promotedPlayer, viewModel.player.value)
            assertEquals(0.35f, promotedPlayer.activePlayer.volume, 0.0001f)
            assertSame(oldMainPlayer, viewModel.floating.value.single().player)
            assertEquals(0f, oldMainPlayer.activePlayer.volume, 0.0001f)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `promoting a floating channel preserves a muted main volume`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            viewModel.zapTo(channels[0])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
            assertTrue(awaitCondition { viewModel.player.value != null })
            val oldMainPlayer = viewModel.player.value!!
            viewModel.setVolume(0f)
            assertEquals(0f, oldMainPlayer.activePlayer.volume, 0.0001f)

            viewModel.addFloating(channels[1])
            assertTrue(awaitCondition { viewModel.floating.value.size == 1 })
            val promotedPlayer = viewModel.floating.value.single().player

            viewModel.promoteFloating(0)
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })

            assertSame(promotedPlayer, viewModel.player.value)
            assertEquals(0f, promotedPlayer.activePlayer.volume, 0.0001f)
            assertEquals(0f, oldMainPlayer.activePlayer.volume, 0.0001f)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `next and previous wrap around the cached channel list`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            viewModel.zapTo(channels[1])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })
            assertTrue(awaitCondition { viewModel.channelList.value.size == 3 })

            viewModel.next()
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[2].id })

            viewModel.next()
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })

            viewModel.previous()
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[2].id })

            assertEquals(channels.map { it.id }, viewModel.channelList.value.map { it.id })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `previous live channels are most recent first and never the current one`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            viewModel.zapTo(channels[0])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
            assertTrue(awaitCondition { viewModel.channelList.value.size == 3 })
            assertEquals(emptyList<Long>(), viewModel.recentChannels.value.map { it.id })

            viewModel.zapTo(channels[1])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })
            assertTrue(
                awaitCondition { viewModel.recentChannels.value.map { it.id } == listOf(channels[0].id) },
            )

            viewModel.zapTo(channels[2])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[2].id })
            assertTrue(
                awaitCondition {
                    viewModel.recentChannels.value.map { it.id } ==
                        listOf(channels[1].id, channels[0].id)
                },
            )

            // Tuning back to the oldest channel moves it out of recents and
            // pushes the one just left to the front, with no duplicates.
            viewModel.zapTo(channels[0])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
            assertTrue(
                awaitCondition {
                    viewModel.recentChannels.value.map { it.id } ==
                        listOf(channels[2].id, channels[1].id)
                },
            )
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `hidden and parental locked channels stay out of zapping recents and numeric jumps`() = runBlocking {
        val lockedCategoryId = stack.db.catalogDao().insertCategory(
            Category(
                playlistId = channels[0].playlistId,
                name = "Adults",
                kind = StreamKind.LIVE,
                locked = true,
            ),
        )
        stack.db.catalogDao().updateStreams(
            listOf(channels[1].copy(categoryId = lockedCategoryId)),
        )
        stack.db.catalogDao().hideStreams(listOf(channels[2].id))
        stack.settings.setParentalPin("1234")
        val viewModel = playerViewModel()
        try {
            viewModel.zapTo(channels[0])
            assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
            assertTrue(awaitCondition { viewModel.channelList.value.size == 1 })

            assertEquals(listOf(channels[0].id), viewModel.channelList.value.map { it.id })
            assertTrue(viewModel.recentChannels.value.isEmpty())

            // Previous/next cannot reach the excluded channels, and a numeric
            // jump does not resolve them either.
            viewModel.next()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(channels[0].id, viewModel.stream.value?.id)
            assertEquals(null, viewModel.findByNumber(2))
            assertEquals(null, viewModel.findByNumber(3))
            assertEquals(channels[0].id, viewModel.findByNumber(1)?.id)

            // The live guide resolver applies the same policy: a locked or
            // hidden id cannot tune from a stale card.
            viewModel.zapToChannel(channels[1].id)
            viewModel.zapToChannel(channels[2].id)
            settleMain()
            assertEquals(channels[0].id, viewModel.stream.value?.id)
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `selecting a recent channel from another category tunes it through the permitted resolver`() =
        runBlocking {
            val otherCategoryId = stack.db.catalogDao().insertCategory(
                Category(
                    playlistId = channels[0].playlistId,
                    name = "Other",
                    kind = StreamKind.LIVE,
                ),
            )
            val browseCategoryId = stack.db.catalogDao().insertCategory(
                Category(
                    playlistId = channels[0].playlistId,
                    name = "Browse",
                    kind = StreamKind.LIVE,
                ),
            )
            stack.db.catalogDao().updateStreams(
                listOf(
                    channels[0].copy(categoryId = otherCategoryId),
                    channels[1].copy(categoryId = browseCategoryId),
                    channels[2].copy(categoryId = browseCategoryId),
                ),
            )
            val viewModel = playerViewModel()
            try {
                // Tune A so it becomes the permitted recent from another category.
                viewModel.zapTo(channels[0])
                assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
                assertTrue(awaitCondition { viewModel.channelList.value.size == 3 })

                // Enter B inside the browsed category: the guide rows are [B, C]
                // while the recents carousel still holds A.
                stack.playbackSession.startStream(channels[1].id, categoryId = browseCategoryId)
                assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })
                assertTrue(
                    awaitCondition {
                        viewModel.channelList.value.map { it.id } ==
                            listOf(channels[1].id, channels[2].id)
                    },
                )
                assertTrue(
                    awaitCondition {
                        viewModel.recentChannels.value.map { it.id } == listOf(channels[0].id)
                    },
                )

                // Production resolver resolves A from the permitted playlist
                // even though the browsed channel list only has B and C.
                viewModel.zapToChannel(channels[0].id)
                assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
            } finally {
                viewModel.callOnClearedForTest()
            }
        }

    @Test
    fun `recents invalidate immediately on profile change and stale history cannot reappear`() =
        runBlocking {
            stack.settings.setActiveProfile(1L)
            val viewModel = playerViewModel()
            try {
                viewModel.zapTo(channels[0])
                assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
                assertTrue(awaitCondition { viewModel.channelList.value.size == 3 })

                viewModel.zapTo(channels[1])
                assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })
                assertTrue(
                    awaitCondition {
                        viewModel.recentChannels.value.map { it.id } == listOf(channels[0].id)
                    },
                )

                // Profile change invalidates the old history without a tune.
                stack.settings.setActiveProfile(2L)
                assertTrue(awaitCondition { viewModel.recentChannels.value.isEmpty() })

                // A later channel-list refresh from Room must not resurrect the
                // previous profile's recent channel.
                stack.db.catalogDao().updateStreams(listOf(channels[0].copy(tag = "refresh")))
                assertTrue(
                    awaitCondition {
                        viewModel.channelList.value.any { it.id == channels[0].id && it.tag == "refresh" }
                    },
                )
                settleMain()
                assertTrue(viewModel.recentChannels.value.isEmpty())

                // A tune under profile 2 records only profile 2's history.
                viewModel.zapTo(channels[2])
                assertTrue(awaitCondition { viewModel.stream.value?.id == channels[2].id })
                settleMain()
                assertTrue(viewModel.recentChannels.value.isEmpty())
            } finally {
                viewModel.callOnClearedForTest()
            }
        }

    @Test
    fun `the custom remote mapping follows the shared settings`() = runBlocking {
        val viewModel = playerViewModel()
        try {
            assertEquals(RemoteButtonMappings.Default, viewModel.remoteButtons.value)

            stack.settings.setRemoteButton(RemoteButton.Ok, PressKind.Long, RemoteAction.OpenChannelList)
            assertTrue(
                awaitCondition {
                    viewModel.remoteButtons.value.action(RemoteButton.Ok, PressKind.Long) ==
                        RemoteAction.OpenChannelList
                },
            )

            // Restoring the defaults is visible too: the mapping is reversible.
            stack.settings.resetRemoteButtons()
            assertTrue(awaitCondition { viewModel.remoteButtons.value.isDefault })
        } finally {
            viewModel.callOnClearedForTest()
        }
    }

    @Test
    fun `category lock changes refresh the live guide list and recents without a tune`() =
        runBlocking {
            val categoryId = stack.db.catalogDao().insertCategory(
                Category(
                    playlistId = channels[0].playlistId,
                    name = "News",
                    kind = StreamKind.LIVE,
                    locked = false,
                ),
            )
            stack.db.catalogDao().updateStreams(
                listOf(
                    channels[0].copy(categoryId = categoryId),
                    channels[1].copy(categoryId = categoryId),
                ),
            )
            stack.settings.setParentalPin("1234")
            val viewModel = playerViewModel()
            try {
                viewModel.zapTo(channels[0])
                assertTrue(awaitCondition { viewModel.stream.value?.id == channels[0].id })
                assertTrue(awaitCondition { viewModel.channelList.value.size == 3 })

                viewModel.zapTo(channels[1])
                assertTrue(awaitCondition { viewModel.stream.value?.id == channels[1].id })
                assertTrue(
                    awaitCondition {
                        viewModel.recentChannels.value.map { it.id } == listOf(channels[0].id)
                    },
                )

                // Locking the category removes its channels from the guide rows
                // and from recents without another tune, per LiveTv policy.
                stack.db.catalogDao().setCategoryLocked(categoryId, true)
                assertTrue(
                    awaitCondition {
                        viewModel.channelList.value.map { it.id } == listOf(channels[2].id)
                    },
                )
                assertTrue(awaitCondition { viewModel.recentChannels.value.isEmpty() })

                // The locked category cannot be reached by the selection resolver.
                viewModel.zapToChannel(channels[0].id)
                settleMain()
                assertEquals(channels[1].id, viewModel.stream.value?.id)

                // Removing the PIN follows the same policy: hidden lock no longer applies.
                stack.settings.setParentalPin(null)
                assertTrue(awaitCondition { viewModel.channelList.value.size == 3 })
            } finally {
                viewModel.callOnClearedForTest()
            }
        }
}
