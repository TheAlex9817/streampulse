package com.iptvplayer.feature.settings

import com.iptvplayer.core.data.prefs.PressKind
import com.iptvplayer.core.data.prefs.RemoteAction
import com.iptvplayer.core.data.prefs.RemoteButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The custom-remote editor only offers what the player can honour: every
 * mappable button and action exactly once, and nothing reserved by the system.
 */
class RemoteButtonSettingsTest {

    @Test
    fun `every mappable button is offered exactly once`() {
        assertEquals(RemoteButton.entries.toSet(), configurableButtons.toSet())
        assertEquals(RemoteButton.entries.size, configurableButtons.size)
    }

    @Test
    fun `every press kind and action is offered exactly once`() {
        assertEquals(PressKind.entries, configurablePressKinds)
        assertEquals(RemoteAction.entries.toSet(), mappableActions.toSet())
        assertEquals(RemoteAction.entries.size, mappableActions.size)
        // Default first: it is the chip the viewer reaches to undo a mapping.
        assertEquals(RemoteAction.Default, mappableActions.first())
    }

    @Test
    fun `each entry has its own label`() {
        assertEquals(
            configurableButtons.size,
            configurableButtons.map(::remoteButtonLabelRes).toSet().size,
        )
        assertEquals(
            configurablePressKinds.size,
            configurablePressKinds.map(::pressKindLabelRes).toSet().size,
        )
        assertEquals(
            mappableActions.size,
            mappableActions.map(::remoteActionLabelRes).toSet().size,
        )
        assertTrue(
            (configurableButtons.map(::remoteButtonLabelRes) +
                configurablePressKinds.map(::pressKindLabelRes) +
                mappableActions.map(::remoteActionLabelRes)).all { it != 0 },
        )
    }
}
