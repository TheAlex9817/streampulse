package com.iptvplayer.feature.player

import androidx.compose.ui.input.key.Key
import com.iptvplayer.core.data.prefs.ButtonMapping
import com.iptvplayer.core.data.prefs.RemoteAction
import com.iptvplayer.core.data.prefs.RemoteButton
import com.iptvplayer.core.data.prefs.RemoteButtonMappings
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The press decoder: one physical press must be one decision. A stock remote is
 * untouched, a held key never repeats its action, and a pending timer can never
 * run something after the player is left.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RemoteKeyHandlerTest {
    private var now = 0L

    private fun mapping(vararg entries: Pair<RemoteButton, ButtonMapping>) =
        entries.fold(RemoteButtonMappings.Default) { acc, (button, mapping) ->
            acc.with(button, mapping)
        }

    private fun newHandler(vararg entries: Pair<RemoteButton, ButtonMapping>) = RemoteKeyHandler(
        mappings = mapping(*entries),
        longPressMs = 500,
        doublePressMs = 300,
        clock = { now },
    )

    @Test
    fun `an unmapped button is left to the built-in keys`() {
        val handler = newHandler()
        assertEquals(RemoteKeyHandler.Outcome.PassThrough, handler.onKeyDown(RemoteButton.Up))
        now = 100
        assertEquals(RemoteKeyHandler.Outcome.PassThrough, handler.onKeyUp(RemoteButton.Up))
    }

    @Test
    fun `a short press runs its action on release`() {
        val handler = newHandler(RemoteButton.Up to ButtonMapping(short = RemoteAction.NextChannel))
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onKeyDown(RemoteButton.Up))
        now = 120
        assertEquals(RemoteKeyHandler.Outcome.Run(RemoteAction.NextChannel), handler.onKeyUp(RemoteButton.Up))
    }

    @Test
    fun `a long press runs once at the timeout and its release does nothing`() {
        val handler = newHandler(RemoteButton.Ok to ButtonMapping(long = RemoteAction.OpenChannelList))
        assertEquals(RemoteKeyHandler.Outcome.AwaitLong, handler.onKeyDown(RemoteButton.Ok))
        now = 100
        // Held repeats never run a second action.
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onKeyDown(RemoteButton.Ok))
        now = 550
        assertEquals(RemoteKeyHandler.Outcome.Run(RemoteAction.OpenChannelList), handler.onLongTimeout(RemoteButton.Ok))
        now = 600
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onKeyUp(RemoteButton.Ok))
        // A timer that fires again is stale.
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onLongTimeout(RemoteButton.Ok))
    }

    @Test
    fun `a release before the long timeout keeps the short action`() {
        val handler = newHandler(
            RemoteButton.Ok to ButtonMapping(
                short = RemoteAction.ToggleControls,
                long = RemoteAction.OpenChannelList,
            ),
        )
        handler.onKeyDown(RemoteButton.Ok)
        now = 200
        assertEquals(RemoteKeyHandler.Outcome.Run(RemoteAction.ToggleControls), handler.onKeyUp(RemoteButton.Ok))
    }

    @Test
    fun `the long action wins when the key is released after the threshold`() {
        // The timer coroutine can be late: the release still resolves as long.
        val handler = newHandler(
            RemoteButton.Ok to ButtonMapping(
                short = RemoteAction.ToggleControls,
                long = RemoteAction.OpenChannelList,
            ),
        )
        handler.onKeyDown(RemoteButton.Ok)
        now = 600
        assertEquals(RemoteKeyHandler.Outcome.Run(RemoteAction.OpenChannelList), handler.onKeyUp(RemoteButton.Ok))
    }

    @Test
    fun `a double press runs the double action once`() {
        val handler = newHandler(RemoteButton.Ok to ButtonMapping(double = RemoteAction.PlayPause))
        handler.onKeyDown(RemoteButton.Ok)
        now = 100
        assertEquals(RemoteKeyHandler.Outcome.AwaitDouble, handler.onKeyUp(RemoteButton.Ok))
        now = 200
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onKeyDown(RemoteButton.Ok))
        now = 250
        assertEquals(RemoteKeyHandler.Outcome.Run(RemoteAction.PlayPause), handler.onKeyUp(RemoteButton.Ok))
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onDoubleTimeout(RemoteButton.Ok))
    }

    @Test
    fun `a slow second press is a new press, not a double`() {
        val handler = newHandler(
            RemoteButton.Ok to ButtonMapping(
                short = RemoteAction.ToggleControls,
                double = RemoteAction.PlayPause,
            ),
        )
        handler.onKeyDown(RemoteButton.Ok)
        assertEquals(RemoteKeyHandler.Outcome.AwaitDouble, handler.onKeyUp(RemoteButton.Ok))
        now = 350
        assertEquals(RemoteKeyHandler.Outcome.Run(RemoteAction.ToggleControls), handler.onDoubleTimeout(RemoteButton.Ok))
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onKeyDown(RemoteButton.Ok))
    }

    @Test
    fun `the second press of a double never starts a long action`() {
        val handler = newHandler(
            RemoteButton.Ok to ButtonMapping(
                long = RemoteAction.OpenChannelList,
                double = RemoteAction.PlayPause,
            ),
        )
        handler.onKeyDown(RemoteButton.Ok)
        now = 100
        assertEquals(RemoteKeyHandler.Outcome.AwaitDouble, handler.onKeyUp(RemoteButton.Ok))
        now = 200
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onKeyDown(RemoteButton.Ok))
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onLongTimeout(RemoteButton.Ok))
        now = 900
        assertEquals(RemoteKeyHandler.Outcome.Run(RemoteAction.PlayPause), handler.onKeyUp(RemoteButton.Ok))
    }

    @Test
    fun `an unconfigured press kind replays the built-in action`() {
        val handler = newHandler(RemoteButton.Ok to ButtonMapping(long = RemoteAction.OpenChannelList))
        handler.onKeyDown(RemoteButton.Ok)
        now = 100
        assertEquals(RemoteKeyHandler.Outcome.Default, handler.onKeyUp(RemoteButton.Ok))
    }

    @Test
    fun `nothing runs after the player is left`() {
        val handler = newHandler(
            RemoteButton.Ok to ButtonMapping(
                short = RemoteAction.ToggleControls,
                double = RemoteAction.PlayPause,
            ),
        )
        handler.onKeyDown(RemoteButton.Ok)
        handler.onKeyUp(RemoteButton.Ok) // waiting for a second press
        handler.reset()
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onDoubleTimeout(RemoteButton.Ok))
        // The next press is fresh, not the second half of a double.
        assertEquals(RemoteKeyHandler.Outcome.Consume, handler.onKeyDown(RemoteButton.Ok))
        assertEquals(RemoteKeyHandler.Outcome.AwaitDouble, handler.onKeyUp(RemoteButton.Ok))
    }

    @Test
    fun `restoring the defaults hands the button back`() {
        val handler = newHandler(RemoteButton.Ok to ButtonMapping(long = RemoteAction.PlayPause))
        handler.mappings = RemoteButtonMappings.Default
        assertEquals(RemoteKeyHandler.Outcome.PassThrough, handler.onKeyDown(RemoteButton.Ok))
    }

    @Test
    fun `menus keep the d-pad and the visible controls keep it too`() {
        assertFalse(remoteMappingApplies(RemoteButton.Up, controlsVisible = false, menuOpen = true))
        assertFalse(remoteMappingApplies(RemoteButton.Up, controlsVisible = true, menuOpen = false))
        assertTrue(remoteMappingApplies(RemoteButton.Up, controlsVisible = false, menuOpen = false))
        // Transport keys are not the D-pad: they still map while the OSD is up.
        assertTrue(remoteMappingApplies(RemoteButton.PlayPause, controlsVisible = true, menuOpen = false))
    }

    @Test
    fun `reserved and unknown keys are never mapped`() {
        assertNull(remoteButtonOf(Key.Back))
        assertNull(remoteButtonOf(Key.VolumeUp))
        assertNull(remoteButtonOf(Key.Zero))
        assertEquals(RemoteButton.Up, remoteButtonOf(Key.DirectionUp))
        assertEquals(RemoteButton.Ok, remoteButtonOf(Key.Enter))
        assertEquals(RemoteButton.Ok, remoteButtonOf(Key.NumPadEnter))
    }

    @Test
    fun `every button maps back to the key it replays`() {
        for (button in RemoteButton.entries) {
            assertEquals(button, remoteButtonOf(button.defaultKey()))
        }
    }

    // The scheduler is the production timing path: these tests run real
    // coroutine delays on virtual time, not the state machine alone.

    private fun TestScope.scheduler(
        mappings: RemoteButtonMappings,
        actions: MutableList<RemoteAction>,
    ) = RemoteKeyScheduler(
        handler = RemoteKeyHandler(
            mappings = mappings,
            longPressMs = 550,
            doublePressMs = 300,
            clock = { testScheduler.currentTime },
        ),
        scope = this,
    ).apply {
        onAction = { action ->
            actions += action
        }
    }

    @Test
    fun `a tap never leaves its long timer for the next press`() = runTest {
        val actions = mutableListOf<RemoteAction>()
        val scheduler = scheduler(
            mapping(RemoteButton.Ok to ButtonMapping(long = RemoteAction.OpenChannelList)),
            actions,
        )
        // Tap: down at 0, up at 50 ms.
        scheduler.onKeyDown(RemoteButton.Ok)
        advanceTimeBy(50)
        scheduler.onKeyUp(RemoteButton.Ok)
        // Press again at 450 ms and hold.
        advanceTimeBy(400)
        scheduler.onKeyDown(RemoteButton.Ok)
        // 550 ms after the first press, only 100 into the second: no long yet.
        advanceTimeBy(100)
        runCurrent()
        assertEquals(emptyList<RemoteAction>(), actions)
        // Its own threshold is 550 ms after the second press.
        advanceTimeBy(450)
        runCurrent()
        assertEquals(listOf(RemoteAction.OpenChannelList), actions)
        scheduler.onKeyUp(RemoteButton.Ok)
        advanceUntilIdle()
        assertEquals(listOf(RemoteAction.OpenChannelList), actions)
    }

    @Test
    fun `two double windows run independently`() = runTest {
        val actions = mutableListOf<RemoteAction>()
        val scheduler = scheduler(
            mapping(
                RemoteButton.Ok to ButtonMapping(
                    short = RemoteAction.ToggleControls,
                    double = RemoteAction.PlayPause,
                ),
                RemoteButton.Up to ButtonMapping(
                    short = RemoteAction.SeekForward,
                    double = RemoteAction.SeekBackward,
                ),
            ),
            actions,
        )
        // Tap A (OK) at 0-50: its window ends at 350.
        scheduler.onKeyDown(RemoteButton.Ok)
        advanceTimeBy(50)
        scheduler.onKeyUp(RemoteButton.Ok)
        // Tap B (Up) at 150-200: its window ends at 500.
        advanceTimeBy(100)
        scheduler.onKeyDown(RemoteButton.Up)
        advanceTimeBy(50)
        scheduler.onKeyUp(RemoteButton.Up)
        // At 350 A is a single; B is still waiting.
        advanceTimeBy(150)
        runCurrent()
        assertEquals(listOf(RemoteAction.ToggleControls), actions)
        // At 500 B is its own single, not a cancelled A.
        advanceTimeBy(150)
        runCurrent()
        assertEquals(listOf(RemoteAction.ToggleControls, RemoteAction.SeekForward), actions)
        // A later press of A is a new single, never the second half of a double.
        scheduler.onKeyDown(RemoteButton.Ok)
        advanceTimeBy(50)
        scheduler.onKeyUp(RemoteButton.Ok)
        advanceTimeBy(300)
        runCurrent()
        assertEquals(
            listOf(RemoteAction.ToggleControls, RemoteAction.SeekForward, RemoteAction.ToggleControls),
            actions,
        )
    }

    @Test
    fun `reset cancels a pending double window`() = runTest {
        val actions = mutableListOf<RemoteAction>()
        val scheduler = scheduler(
            mapping(
                RemoteButton.Ok to ButtonMapping(
                    short = RemoteAction.ToggleControls,
                    double = RemoteAction.PlayPause,
                ),
            ),
            actions,
        )
        scheduler.onKeyDown(RemoteButton.Ok)
        advanceTimeBy(50)
        scheduler.onKeyUp(RemoteButton.Ok)
        scheduler.reset()
        advanceUntilIdle()
        assertEquals(emptyList<RemoteAction>(), actions)
    }
}
