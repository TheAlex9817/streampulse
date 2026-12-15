package com.iptvplayer.core.ui.navigation

import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.iptvplayer.core.ui.theme.IptvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The compact/dock branch only changes the chrome. The content slot (the single
 * NavHost in the real shell) must stay mounted, keeping its back stack intact.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppShellLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `back stack survives compact to dock to compact switches`() {
        var useDock by mutableStateOf(false)
        lateinit var controller: NavHostController
        var mounts = 0
        var disposes = 0

        compose.setContent {
            IptvTheme {
                val navController = rememberNavController()
                controller = navController
                val entry by navController.currentBackStackEntryAsState()
                AppShellLayout(
                    useDock = useDock,
                    chromeHidden = false,
                    isTv = false,
                    currentDestination = entry?.destination,
                    onSelect = {},
                    onOpenMultiview = {},
                ) { navModifier ->
                    DisposableEffect(Unit) {
                        mounts++
                        onDispose { disposes++ }
                    }
                    NavHost(
                        navController = navController,
                        startDestination = LiveRoute,
                        modifier = navModifier,
                    ) {
                        composable<LiveRoute> { Text("Home content") }
                        composable<SettingsRoute> { Text("Details content") }
                    }
                }
            }
        }

        compose.onNodeWithText("Home content").assertIsDisplayed()
        compose.runOnIdle { controller.navigate(SettingsRoute) }
        compose.onNodeWithText("Details content").assertIsDisplayed()

        compose.runOnIdle { useDock = true }
        compose.waitForIdle()
        compose.onNodeWithText("Details content").assertIsDisplayed()

        compose.runOnIdle { useDock = false }
        compose.waitForIdle()
        compose.onNodeWithText("Details content").assertIsDisplayed()

        assertEquals("the nav-host slot must not be recreated", 1, mounts)
        assertEquals("the nav-host slot must not be disposed", 0, disposes)

        val popped = mutableStateOf(false)
        compose.runOnIdle { popped.value = controller.popBackStack() }
        compose.waitForIdle()
        assertTrue(popped.value)
        compose.onNodeWithText("Home content").assertIsDisplayed()
    }
}
