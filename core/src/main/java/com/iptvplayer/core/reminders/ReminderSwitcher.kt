package com.iptvplayer.core.reminders

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Carries an "open this channel now" request from the reminder worker to the
 * player that happens to be on screen.
 *
 * It is deliberately a plain in-process signal with no replay: when nobody is
 * listening (the app is closed, or the viewer is on another screen) the
 * request is dropped and the notification is the way in. That keeps the
 * automatic switch to the only case it can honour, a running player.
 */
@Singleton
class ReminderSwitcher @Inject constructor() {

    private val _requests = MutableSharedFlow<Long>(extraBufferCapacity = 1)

    /** Channel ids a switch reminder asked to open. */
    val requests: SharedFlow<Long> = _requests.asSharedFlow()

    fun request(streamId: Long) {
        if (streamId <= 0L) return
        _requests.tryEmit(streamId)
    }
}
