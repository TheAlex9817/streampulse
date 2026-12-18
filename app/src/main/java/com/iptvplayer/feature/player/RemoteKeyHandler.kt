package com.iptvplayer.feature.player

import androidx.compose.ui.input.key.Key
import com.iptvplayer.core.data.prefs.PressKind
import com.iptvplayer.core.data.prefs.RemoteAction
import com.iptvplayer.core.data.prefs.RemoteButton
import com.iptvplayer.core.data.prefs.RemoteButtonMappings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Turns a physical remote into short, long and double presses.
 *
 * One press is one decision:
 * - a button with no custom mapping is never touched: the built-in handler
 *   keeps it, repeats included;
 * - a mapped button is owned here, so its key repeats are swallowed and a
 *   configured press runs once;
 * - a press kind left as Default falls back to the built-in single-press
 *   behaviour ([Outcome.Default]), so remapping one gesture does not kill the
 *   others.
 *
 * The handler owns no timers: [RemoteKeyScheduler] runs one per button and
 * gesture and calls [onLongTimeout] / [onDoubleTimeout]. [reset] forgets
 * everything, so leaving the player can never run a late action.
 */
class RemoteKeyHandler(
    mappings: RemoteButtonMappings = RemoteButtonMappings.Default,
    val longPressMs: Long = LONG_PRESS_MS,
    val doublePressMs: Long = DOUBLE_PRESS_MS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {

    sealed interface Outcome {
        /** Run [action] and consume the key. */
        data class Run(val action: RemoteAction) : Outcome

        /** Swallow the key: a repeat, or the tail of a press already resolved. */
        data object Consume : Outcome

        /** No custom mapping owns the button: the built-in handler keeps it. */
        data object PassThrough : Outcome

        /** The button is held: start the long-press timer. */
        data object AwaitLong : Outcome

        /** The button was released: start the double-press window. */
        data object AwaitDouble : Outcome

        /** Run the built-in single-press behaviour for the button once. */
        data object Default : Outcome
    }

    /** Updated when the preference changes; pending state survives. */
    var mappings: RemoteButtonMappings = mappings

    private class Press(
        var downAt: Long,
        var longFired: Boolean = false,
        var waitingDouble: Boolean = false,
        /** This press is the second one of a double. */
        var second: Boolean = false,
    )

    private val presses = HashMap<RemoteButton, Press>()

    fun onKeyDown(button: RemoteButton): Outcome {
        val mapping = mappings.mapping(button)
        if (mapping.isDefault) return Outcome.PassThrough
        val press = presses[button]
        if (press == null) {
            presses[button] = Press(downAt = clock())
            return if (mapping.long != RemoteAction.Default) Outcome.AwaitLong else Outcome.Consume
        }
        if (press.waitingDouble) {
            // The second press of a double resolves on its release, never as a
            // long press: one gesture, one action.
            press.waitingDouble = false
            press.second = true
            press.longFired = false
            press.downAt = clock()
        }
        // Held repeats (and the key down that opens a double) do nothing more.
        return Outcome.Consume
    }

    fun onKeyUp(button: RemoteButton): Outcome {
        val press = presses[button] ?: return Outcome.PassThrough
        val mapping = mappings.mapping(button)
        presses.remove(button)
        if (press.second) {
            return if (mapping.double == RemoteAction.Default) Outcome.Default
            else Outcome.Run(mapping.double)
        }
        if (press.longFired) return Outcome.Consume
        if (mapping.double != RemoteAction.Default) {
            // Wait out the window: a second press turns this into a double.
            press.waitingDouble = true
            presses[button] = press
            return Outcome.AwaitDouble
        }
        val held = clock() - press.downAt
        if (held >= longPressMs && mapping.long != RemoteAction.Default) {
            return Outcome.Run(mapping.long)
        }
        return if (mapping.short == RemoteAction.Default) Outcome.Default
        else Outcome.Run(mapping.short)
    }

    /** The long-press timer elapsed while [button] was still held. */
    fun onLongTimeout(button: RemoteButton): Outcome {
        val press = presses[button] ?: return Outcome.Consume
        val mapping = mappings.mapping(button)
        if (press.longFired || press.waitingDouble || press.second) return Outcome.Consume
        if (mapping.long == RemoteAction.Default) return Outcome.Consume
        press.longFired = true
        return Outcome.Run(mapping.long)
    }

    /** The double-press window elapsed with no second press. */
    fun onDoubleTimeout(button: RemoteButton): Outcome {
        val press = presses[button] ?: return Outcome.Consume
        if (!press.waitingDouble) return Outcome.Consume
        presses.remove(button)
        val mapping = mappings.mapping(button)
        return if (mapping.short == RemoteAction.Default) Outcome.Default
        else Outcome.Run(mapping.short)
    }

    /** Forget every pending press: nothing runs after the player is left. */
    fun reset() {
        presses.clear()
    }

    companion object {
        const val LONG_PRESS_MS = 550L
        const val DOUBLE_PRESS_MS = 300L
    }
}

/**
 * Connects [handler] to real time.
 *
 * One timer per button and gesture type, not one slot for the whole remote: a
 * second press of the same button never inherits the first press's timer, and
 * the double windows of two different buttons run independently instead of
 * cancelling each other. [reset] cancels every timer together with the handler
 * state, so nothing runs after the player is left.
 */
class RemoteKeyScheduler(
    private val handler: RemoteKeyHandler,
    private val scope: CoroutineScope,
) {
    /** Runs a configured action; the screen wires it to its player controls. */
    var onAction: (RemoteAction) -> Unit = {}

    /** Replays the built-in single press for a gesture left on default. */
    var onDefault: (RemoteButton) -> Unit = {}

    private val timers = HashMap<Pair<RemoteButton, PressKind>, Job>()

    /** Feeds a key down; true when the custom remote consumed it. */
    fun onKeyDown(button: RemoteButton): Boolean = dispatch(handler.onKeyDown(button), button)

    /** Feeds a key up; true when the custom remote consumed it. */
    fun onKeyUp(button: RemoteButton): Boolean {
        // The press is over: its long timer must not survive into the next one.
        cancel(button, PressKind.Long)
        val outcome = handler.onKeyUp(button)
        if (outcome == RemoteKeyHandler.Outcome.AwaitDouble) {
            schedule(button, PressKind.Double)
            return true
        }
        // Resolved (or handed back): no double window is left open.
        cancel(button, PressKind.Double)
        return dispatch(outcome, button)
    }

    /** Drops every pending press and timer. */
    fun reset() {
        handler.reset()
        timers.values.forEach { it.cancel() }
        timers.clear()
    }

    private fun dispatch(outcome: RemoteKeyHandler.Outcome, button: RemoteButton): Boolean =
        when (outcome) {
            is RemoteKeyHandler.Outcome.Run -> {
                onAction(outcome.action)
                true
            }
            RemoteKeyHandler.Outcome.Default -> {
                onDefault(button)
                true
            }
            RemoteKeyHandler.Outcome.AwaitLong -> {
                schedule(button, PressKind.Long)
                true
            }
            RemoteKeyHandler.Outcome.Consume -> true
            RemoteKeyHandler.Outcome.PassThrough -> false
            // Only ever returned by onKeyUp, which schedules it itself.
            RemoteKeyHandler.Outcome.AwaitDouble -> true
        }

    private fun schedule(button: RemoteButton, kind: PressKind) {
        val key = button to kind
        timers[key]?.cancel()
        timers[key] = scope.launch {
            delay(if (kind == PressKind.Long) handler.longPressMs else handler.doublePressMs)
            // A timer that was cancelled or replaced never reaches its outcome.
            timers.remove(key)
            val outcome = if (kind == PressKind.Long) {
                handler.onLongTimeout(button)
            } else {
                handler.onDoubleTimeout(button)
            }
            dispatch(outcome, button)
        }
    }

    private fun cancel(button: RemoteButton, kind: PressKind) {
        timers.remove(button to kind)?.cancel()
    }
}

/**
 * Whether a custom mapping owns [button] right now. Menus always keep their
 * keys, and the D-pad keeps navigating while the on-screen controls are up.
 */
fun remoteMappingApplies(button: RemoteButton, controlsVisible: Boolean, menuOpen: Boolean): Boolean =
    !menuOpen && (!button.isNavigation || !controlsVisible)

/** The remote button a key press belongs to, or null for anything reserved. */
fun remoteButtonOf(key: Key): RemoteButton? = when (key) {
    Key.DirectionUp -> RemoteButton.Up
    Key.DirectionDown -> RemoteButton.Down
    Key.DirectionLeft -> RemoteButton.Left
    Key.DirectionRight -> RemoteButton.Right
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> RemoteButton.Ok
    Key.ChannelUp -> RemoteButton.ChannelUp
    Key.ChannelDown -> RemoteButton.ChannelDown
    Key.MediaPlayPause -> RemoteButton.PlayPause
    Key.MediaNext -> RemoteButton.Next
    Key.MediaPrevious -> RemoteButton.Previous
    Key.MediaRewind -> RemoteButton.Rewind
    Key.MediaFastForward -> RemoteButton.FastForward
    else -> null
}

/** The key whose built-in behaviour [RemoteButton] stands for, for the replay. */
fun RemoteButton.defaultKey(): Key = when (this) {
    RemoteButton.Up -> Key.DirectionUp
    RemoteButton.Down -> Key.DirectionDown
    RemoteButton.Left -> Key.DirectionLeft
    RemoteButton.Right -> Key.DirectionRight
    RemoteButton.Ok -> Key.DirectionCenter
    RemoteButton.ChannelUp -> Key.ChannelUp
    RemoteButton.ChannelDown -> Key.ChannelDown
    RemoteButton.PlayPause -> Key.MediaPlayPause
    RemoteButton.Next -> Key.MediaNext
    RemoteButton.Previous -> Key.MediaPrevious
    RemoteButton.Rewind -> Key.MediaRewind
    RemoteButton.FastForward -> Key.MediaFastForward
}
