package com.iptvplayer

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end smoke coverage for the connected-device harness.
 *
 * These tests exercise the real [MainActivity], Hilt graph, Room database and
 * navigation shell on the attached device. The layout width is pinned through
 * the display density so the phone and TV/dock branches can both be reached
 * deterministically even when the attached device is a phone.
 */
@RunWith(AndroidJUnit4::class)
class HarnessSmokeTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val isTvDevice: Boolean
        get() = com.iptvplayer.core.common.DeviceType.isTv(compose.activity)

    @Before
    fun pinInitialLayout() {
        setDensity("reset")
        // A television always uses the dock; a phone starts on the compact path.
        waitForDockLayout(expected = false)
    }

    @After
    fun restoreDisplayDensity() {
        setDensity("reset")
    }

    @Test
    fun appLaunchesAndShowsTheShell() {
        assertFalse(compose.activity.isFinishing)
        compose.onNodeWithText("Guide").assertIsDisplayed()
        compose.onNodeWithText("Search").assertIsDisplayed()
    }

    @Test
    fun phonePathReachesLiveScreen() {
        assumeFalse("A TV has no compact phone branch", isTvDevice)
        waitForDockLayout(expected = false)
        assertLiveScreenReached()
        assertTrue("Search tab should be in the phone bottom bar", searchTabInBottomHalf())
    }

    @Test
    fun tvDockPathReachesLiveScreen() {
        setDockWidth()
        waitForDockLayout(expected = true)
        assertLiveScreenReached()
        assertTrue("Search tab should be in the top dock", searchTabInTopHalf())
    }

    @Test
    fun backStackSurvivesConfigurationChange() {
        waitForDockLayout(expected = false)
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onAllNodesWithText("Profiles").onFirst().assertIsDisplayed()

        compose.activityRule.scenario.recreate()

        compose.onAllNodesWithText("Profiles").onFirst().assertIsDisplayed()
    }

    @Test
    fun backStackSurvivesCompactDockWidthChange() {
        waitForDockLayout(expected = false)
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onAllNodesWithText("Profiles").onFirst().assertIsDisplayed()

        setDockWidth()
        waitForDockLayout(expected = true)
        compose.onAllNodesWithText("Profiles").onFirst().assertIsDisplayed()

        setDensity("reset")
        waitForDockLayout(expected = false)
        compose.onAllNodesWithText("Profiles").onFirst().assertIsDisplayed()
    }

    private fun assertLiveScreenReached() {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("No channels", substring = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithText("All channels")
                    .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForDockLayout(expected: Boolean) {
        val dock = expected || isTvDevice
        compose.waitUntil(timeoutMillis = 10_000) {
            runCatching {
                if (dock) searchTabInTopHalf() else searchTabInBottomHalf()
            }.getOrDefault(false)
        }
    }

    private fun searchTabInTopHalf(): Boolean = searchTabCenterY() < rootHeight() / 2f

    private fun searchTabInBottomHalf(): Boolean = searchTabCenterY() > rootHeight() / 2f

    private fun searchTabCenterY(): Float =
        compose.onNodeWithText("Search").fetchSemanticsNode().boundsInRoot.center.y

    private fun rootHeight(): Float = compose.onRoot().fetchSemanticsNode().boundsInRoot.height

    private fun setDockWidth() {
        val physicalWidthPx = Regex("Physical size:\\s*(\\d+)x(\\d+)")
            .find(shell("wm size"))
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: error("Could not read physical display size: ${shell("wm size")}")
        // 900 dp is comfortably inside WindowWidth.Expanded (>= 840 dp).
        val density = (physicalWidthPx * 160 / 900).coerceAtLeast(120)
        setDensity(density.toString())
    }

    private fun setDensity(value: String) {
        shell("wm density $value")
    }

    private fun shell(command: String): String {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val fd = automation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use {
            it.readBytes().toString(Charsets.UTF_8)
        }
    }
}
