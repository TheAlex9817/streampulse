package com.iptvplayer.feature.multiview

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiviewFocusTest {
    @get:Rule val compose = createComposeRule()
    private var reveals = 0

    private fun showTiles(isTv: Boolean) {
        compose.setContent {
            Column {
                MultiviewLayout.TwoVertical.cells.forEachIndexed { index, cell ->
                    Text("Tile $index", Modifier.seamlessUp(cell, true, isTv) { reveals++ }.focusable())
                }
            }
        }
        compose.onNodeWithText("Tile 1").requestFocus().performKeyInput { pressKey(Key.DirectionUp) }
    }

    @Test
    fun `TV moves up before revealing the toolbar at the top`() {
        showTiles(isTv = true)
        compose.onNodeWithText("Tile 0").assertIsFocused()
        assertEquals(0, reveals)
        compose.onNodeWithText("Tile 0").performKeyInput { pressKey(Key.DirectionUp) }
        compose.runOnIdle { assertEquals(1, reveals) }
    }

    @Test
    fun `non TV still reveals toolbar immediately`() {
        showTiles(isTv = false)
        compose.runOnIdle { assertEquals(1, reveals) }
    }
}
