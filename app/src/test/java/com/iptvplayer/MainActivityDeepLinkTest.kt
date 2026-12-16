package com.iptvplayer

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Looper
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The TV home row opens one channel through an iptvplayer://play/<id> intent.
 * The player screen forces landscape on phones, so orientation is the public
 * signal that the player route is on screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainActivityDeepLinkTest {

    private var controller: ActivityController<MainActivity>? = null

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun deepLink(streamId: Long): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("iptvplayer://play/$streamId"))

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    private fun launch(intent: Intent? = null): MainActivity {
        controller = (if (intent == null) {
            Robolectric.buildActivity(MainActivity::class.java)
        } else {
            Robolectric.buildActivity(MainActivity::class.java, intent)
        }).setup()
        settle()
        return controller!!.get()
    }

    private fun assertPlayerOpen(activity: MainActivity) {
        assertEquals(
            "the player route should be on screen",
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            activity.requestedOrientation,
        )
    }

    private fun assertPlayerClosed(activity: MainActivity) {
        assertEquals(
            "the live tab should be on screen",
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            activity.requestedOrientation,
        )
    }

    private fun goBackToLive(activity: MainActivity) {
        // The first back hides the player overlay, the second leaves the route.
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertPlayerClosed(activity)
    }

    @Test
    fun `a deep link launch opens the requested channel`() {
        val intent = deepLink(42)
        val activity = launch(intent)

        assertPlayerOpen(activity)
        assertEquals(intent.data, activity.intent.data)
    }

    @Test
    fun `recreation does not replay a consumed deep link`() {
        val intent = deepLink(42)
        val activity = launch(intent)
        assertPlayerOpen(activity)
        goBackToLive(activity)

        controller!!.recreate()
        settle()
        val recreated = controller!!.get()

        assertPlayerClosed(recreated)
        assertEquals("the launch intent data must survive recreation", intent.data, recreated.intent.data)
    }

    @Test
    fun `a fresh new intent reopens the same channel after consumption`() {
        val activity = launch(deepLink(42))
        assertPlayerOpen(activity)
        goBackToLive(activity)

        controller!!.newIntent(deepLink(42))
        settle()

        assertPlayerOpen(activity)
        assertEquals(deepLink(42).data, activity.intent.data)
    }

    @Test
    fun `a blank launch leaves the live tab alone`() {
        val activity = launch()

        assertPlayerClosed(activity)
        assertTrue(activity.intent.data == null)
    }
}
