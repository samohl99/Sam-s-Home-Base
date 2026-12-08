package com.homebase.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Drives the real home screen (pager, rings, dots, dock, edit mode, drawer) with fake apps on a
 * Galaxy S26+-sized screen (384 x 832 dp), checks the gesture rules, and writes screenshots to
 * app/build/screenshots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class HomeScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private val ui = HomeUiState()
    private val actions = RecordingActions()

    private fun showHome() {
        val model = Fixtures.model()
        compose.setContent {
            pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) })
            scope = rememberCoroutineScope()
            HomeScreenContent(
                model = model,
                ui = ui,
                pagerState = pagerState,
                actions = actions,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Fixtures.Wallpaper)
                    .padding(top = StatusBar, bottom = GestureBar),
            )
        }
        compose.waitForIdle()
    }

    /** Empty space on page 1, between the widget slot and the ring (dp from the top of the screen). */
    private val emptyY = 215.dp

    @Test
    fun screenshots() {
        showHome()
        compose.onRoot().saveAs("home_1_page1")
        compose.onNodeWithContentDescription("A1").performTouchInput { swipeLeft(centerX, centerX - 140f, durationMillis = 250) }
        compose.waitForIdle()
        compose.onRoot().saveAs("home_2_page1_after_spin")
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(1) } }
        compose.waitForIdle()
        compose.onRoot().saveAs("home_3_page2")
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(0) } }
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        compose.onRoot().saveAs("home_4_edit_mode")
        compose.runOnUiThread { ui.editMode = false }
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
        compose.onRoot().saveAs("home_5_drawer")
    }

    @Test
    fun horizontalDragOnRing_spinsRing_notPages() {
        showHome()
        compose.onNodeWithContentDescription("A1").performTouchInput { swipeLeft(centerX, centerX - 400f, durationMillis = 200) }
        compose.waitForIdle()
        assertEquals(0, pagerState.currentPage)
        assertTrue(actions.calls.any { it.startsWith("front:0:") && it != "front:0:A0#0" })
    }

    @Test
    fun horizontalSwipeOffRing_changesPage_notRing() {
        showHome()
        // Starts in the widget slot above the ring.
        compose.onRoot().performTouchInput {
            val y = (StatusBar + 16.dp + 52.dp).toPx()
            swipe(Offset(width * 0.85f, y), Offset(width * 0.1f, y), durationMillis = 200)
        }
        compose.waitForIdle()
        assertEquals(1, pagerState.currentPage)
        assertTrue(actions.calls.none { it.startsWith("front:") })
    }

    @Test
    fun swipeUpOnRingApp_opensDrawer_withoutSpinningOrLaunching() {
        showHome()
        compose.onNodeWithContentDescription("A1").performTouchInput { swipeUp(centerY, centerY - 500f, durationMillis = 200) }
        compose.waitForIdle()
        assertTrue(ui.drawer.isOpen)
        assertEquals(1f, ui.drawer.progress)
        assertTrue(actions.calls.none { it.startsWith("front:") })
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun swipeUpOnEmptySpace_opensDrawer() {
        showHome()
        compose.onRoot().performTouchInput {
            val y = emptyY.toPx()
            swipe(Offset(centerX, y), Offset(centerX, y - 160.dp.toPx()), durationMillis = 150)
        }
        compose.waitForIdle()
        assertTrue(ui.drawer.isOpen)
    }

    @Test
    fun shortSlowSwipeUp_fallsBackClosed() {
        showHome()
        compose.onRoot().performTouchInput {
            val y = emptyY.toPx()
            swipe(Offset(centerX, y), Offset(centerX, y - 40.dp.toPx()), durationMillis = 1500)
        }
        compose.waitForIdle()
        assertFalse(ui.drawer.isOpen)
        assertEquals(0f, ui.drawer.progress)
    }

    @Test
    fun swipeDown_opensNotificationPanel() {
        showHome()
        compose.onRoot().performTouchInput {
            val y = emptyY.toPx()
            swipe(Offset(centerX, y), Offset(centerX, y + 300.dp.toPx()), durationMillis = 200)
        }
        compose.waitForIdle()
        assertEquals(listOf("expandNotifications"), actions.calls)
        assertFalse(ui.drawer.isVisible)
    }

    @Test
    fun tapLaunches_longPressOpensAppMenu_notEditMode() {
        showHome()
        compose.onNodeWithContentDescription("A1").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(listOf("A1"), actions.launched)
        compose.onNodeWithContentDescription("A1").performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertEquals("A1", ui.popup?.app?.label)
        assertEquals(ItemSource.Ring(0), ui.popup?.source)
        assertFalse(ui.editMode)
        assertEquals(listOf("A1"), actions.launched) // the long press didn't also launch
    }

    @Test
    fun longPressOnEmptySpace_opensEditMode_tapLeavesIt() {
        showHome()
        compose.onRoot().performTouchInput { longClick(Offset(centerX, emptyY.toPx())) }
        compose.waitForIdle()
        assertTrue(ui.editMode)
        assertNull(ui.popup)
        compose.onRoot().performTouchInput { click(Offset(centerX, emptyY.toPx())) }
        compose.waitForIdle()
        assertFalse(ui.editMode)
    }

    @Test
    fun dockIcon_tapLaunches_longPressOpensMenu() {
        showHome()
        compose.onNodeWithContentDescription("D2").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(listOf("D2"), actions.launched)
        compose.onNodeWithContentDescription("D2").performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertEquals(ItemSource.Dock(1), ui.popup?.source)
        assertFalse(ui.editMode)
    }

    @Test
    fun appsOnRingsAndDockShowAfterBadges() {
        showHome()
        // A1 has 3 notifications, D1 has 12 (see Fixtures.model): the badge is drawn on the icon and
        // announced after the name; the names stay as they are.
        compose.onNodeWithContentDescription("A1")
            .assertTextContains("3")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3 notifications"))
        compose.onNodeWithContentDescription("D1")
            .assertTextContains("12")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "12 notifications"))
        compose.onNodeWithContentDescription("A2").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
    }
}
