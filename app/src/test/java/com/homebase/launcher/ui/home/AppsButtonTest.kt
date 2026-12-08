package com.homebase.launcher.ui.home

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.popup.FakeHomeActions
import com.homebase.launcher.ui.popup.HomeHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Show Apps screen button on Home screen": the dock's Apps button, off by default, opens the Apps screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class AppsButtonTest {

    @get:Rule
    val compose = createComposeRule()

    private val appsButton = hasContentDescription("Apps") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun show(on: Boolean): HomeHarness =
        HomeHarness(compose, FakeHomeActions(settings = HomeSettings(showAppsButton = on))).apply { show() }

    @Test
    fun off_byDefault_noButton() {
        show(on = false)
        assertTrue(compose.onAllNodes(appsButton).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun on_buttonAfterTheDockApps_tapOpensTheAppsScreen() {
        val h = show(on = true)
        val button = compose.onNode(appsButton)
        button.assertHasClickAction()
        compose.onRoot().saveAs("apps_button_1_dock")

        // After the dock's apps, on the same row.
        val buttonBounds = button.fetchSemanticsNode().boundsInRoot
        Fixtures.dockApps.forEach { app ->
            val b = compose.onNodeWithContentDescription(app.label).fetchSemanticsNode().boundsInRoot
            assertTrue("${app.label} is left of the button", b.right <= buttonBounds.left + 1f)
            assertEquals(b.center.y, buttonBounds.center.y, 2f)
        }

        assertFalse(h.ui.drawer.isOpen)
        button.performClick()
        compose.waitForIdle()
        assertTrue(h.ui.drawer.isOpen)
        assertEquals(1f, h.ui.drawer.progress, 0.001f)
        compose.onRoot().saveAs("apps_button_2_apps_screen")
    }

    @Test
    fun inEditMode_doesNothing() {
        val h = show(on = true)
        h.runOnUi { h.ui.editMode = true }
        val buttons = compose.onAllNodesWithContentDescription("Apps").fetchSemanticsNodes()
        if (buttons.isNotEmpty()) {
            compose.onNode(appsButton).performClick()
            compose.waitForIdle()
        }
        assertFalse(h.ui.drawer.isOpen)
    }
}
