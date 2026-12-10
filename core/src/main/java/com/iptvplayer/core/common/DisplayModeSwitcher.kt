package com.iptvplayer.core.common

import android.app.Activity
import android.hardware.display.DisplayManager
import android.view.Display
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Asks the window for a display mode and waits until the system confirms it.
 *
 * A heavy mode switch (refresh *and* possibly resolution) blank the screen for a
 * moment, so the caller must have paused video first and resume only after this
 * returns, exactly as Android recommends and as Kodi does on start/stop.
 * Returns false on timeout, in which case the caller should just resume.
 */
suspend fun switchDisplayMode(
    activity: Activity,
    modeId: Int,
    timeoutMs: Long = 2_500L,
): Boolean = withTimeoutOrNull(timeoutMs) {
    suspendCancellableCoroutine { continuation ->
        val manager = activity.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY && continuation.isActive) {
                    manager.unregisterDisplayListener(this)
                    continuation.resume(Unit)
                }
            }

            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
        }
        // Registered before the request, or a fast switch could complete
        // before we are listening.
        manager.registerDisplayListener(listener, null)
        continuation.invokeOnCancellation { manager.unregisterDisplayListener(listener) }
        activity.window.attributes = activity.window.attributes.apply {
            preferredDisplayModeId = modeId
        }
    }
    true
} ?: false
