package com.homebase.launcher.ui.ring

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.popup.FakeHomeActions
import com.homebase.launcher.ui.popup.HomeHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A ring app's long-press menu opens at the icon as it is drawn, also in edit mode, where the
 * whole page is drawn at 80% (the menu keeps a copy of the icon above the dim at that spot).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class RingMenuAnchorTest {

    @get:Rule
    val compose = createComposeRule()

    /** The window bounds of ring app [label]'s icon as drawn: the top of its item, which is 1.45 icons wide. */
    private fun drawnIcon(label: String): Rect {
        val b = compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInWindow
        val icon = b.width / 1.45f
        return Rect(b.center.x - icon / 2, b.top, b.center.x + icon / 2, b.top + icon)
    }

    private fun HomeHarness.menuAnchorAfterLongPress(label: String): Rect {
        compose.onNodeWithContentDescription(label).performTouchInput { longClick(center) }
        compose.waitForIdle()
        val popup = ui.popup
        assertNotNull("long press on $label opens its menu", popup)
        return popup!!.anchor
    }

    private fun assertClose(expected: Rect, actual: Rect) {
        val tolerance = 2f // px, rounding of the item's width
        assertEquals("left", expected.left, actual.left, tolerance)
        assertEquals("top", expected.top, actual.top, tolerance)
        assertEquals("right", expected.right, actual.right, tolerance)
        assertEquals("bottom", expected.bottom, actual.bottom, tolerance)
    }

    @Test
    fun menuOpensAtTheDrawnIcon_alsoInEditMode() {
        val h = HomeHarness(compose, FakeHomeActions()).apply { show() }
        assertClose(drawnIcon("A1"), h.menuAnchorAfterLongPress("A1"))
        h.runOnUi { h.ui.popup = null }

        h.runOnUi { h.ui.editMode = true }
        val drawn = drawnIcon("A1")
        val anchor = h.menuAnchorAfterLongPress("A1")
        compose.onRoot().saveAs("ring_menu_edit_mode")
        assertClose(drawn, anchor)
    }
}
