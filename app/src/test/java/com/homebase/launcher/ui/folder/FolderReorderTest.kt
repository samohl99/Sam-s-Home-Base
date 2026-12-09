package com.homebase.launcher.ui.folder

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DragAndDropTest
import com.homebase.launcher.ui.dnd.DragMove
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.LiveLayoutActions
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Rearranging an open folder by dragging, as One UI does: the other apps make room while an app
 * is held over the panel, and letting go puts it there. Through the real home screen with a
 * [LiveLayoutActions] that saves each move like HomeViewModel. Screenshots:
 * app/build/screenshots/folder_reorder_*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class FolderReorderTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val haptics = RecordingHaptics()
    private lateinit var actions: LiveLayoutActions
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private var finger = Offset.Zero

    private val homeFolder = WidgetFixtures.gridFolder
    private val appsScreenFolder = Fixtures.folder

    private fun show(layout: HomeLayout = WidgetFixtures.layout(DragAndDropTest.Page3)) {
        actions = LiveLayoutActions(layout = layout)
        compose.setContent {
            pagerState = rememberPagerState(initialPage = HomePages.WIDGET_PAGE, pageCount = { HomePages.pageCount(actions.model.layout, ui) })
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWidgetHost provides FakeWidgetHost(), LocalHapticFeedback provides haptics) {
                HomeScreenContent(
                    model = actions.model,
                    ui = ui,
                    pagerState = pagerState,
                    actions = actions,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = 39.dp, bottom = 17.dp),
                )
            }
        }
        compose.waitForIdle()
    }

    /** Opens the home screen folder on page 3 with a tap, as the owner would. */
    private fun openHomeFolder() {
        compose.onAllNodesWithContentDescription(homeFolder.name)[0].performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(homeFolder.id, ui.folder?.folderId)
    }

    /** Opens the Apps screen and its folder. */
    private fun openAppsScreenFolder() {
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
        compose.runOnUiThread { ui.folder = FolderRequest(appsScreenFolder.id, Rect(40f, 300f, 198f, 458f), ItemSource.Drawer) }
        compose.waitForIdle()
    }

    // ---- Fingers ----

    private fun pressAndHold(at: Offset) {
        finger = at
        compose.onRoot().performTouchInput { down(at) }
        compose.mainClock.advanceTimeBy(700)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        compose.waitForIdle()
    }

    private fun moveFinger(to: Offset, steps: Int = 12) {
        val from = finger
        compose.onRoot().performTouchInput {
            for (i in 1..steps) moveTo(from + (to - from) * (i / steps.toFloat()), delayMillis = 16)
        }
        finger = to
        compose.waitForIdle()
    }

    private fun release() {
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    // ---- Where things are (root px) ----

    /** The bounds of the app described as [label] in the open folder (its icon and name). */
    private fun boundsOf(label: String): Rect = compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot

    /** The middle of [label]'s icon (58 dp, at the top of the item). */
    private fun iconOf(label: String): Offset = with(compose.density) {
        val b = boundsOf(label)
        Offset(b.center.x, b.top + 29.dp.toPx())
    }

    private fun keys(folderId: String): List<String> = actions.layout.folders.getValue(folderId).keys

    private fun labels(folderId: String): List<String> = keys(folderId).map { k -> Fixtures.allApps.first { it.key == k }.label }

    private fun assertSamePlace(expected: Rect, actual: Rect) {
        assertEquals(expected.left, actual.left, 1f)
        assertEquals(expected.top, actual.top, 1f)
    }

    // ---- Tests ----

    @Test
    fun homeScreenFolder_appHeldOverAnotherCell_othersMakeRoom_andLettingGoPutsItThere() {
        show()
        openHomeFolder()
        val before = listOf("C15", "C16", "C17", "C18").associateWith { boundsOf(it) }

        pressAndHold(iconOf("C15"))
        moveFinger(iconOf("C17"))
        assertNotNull(ui.dnd.session)
        assertNull(ui.popup) // the menu closed as it lifted
        assertEquals(Hover.Drop(DropSpot.FolderPos(homeFolder.id, 2)), ui.dnd.hover)
        // C16 and C17 moved back one place; C15's empty place is under the finger.
        assertSamePlace(before.getValue("C15"), boundsOf("C16"))
        assertSamePlace(before.getValue("C16"), boundsOf("C17"))
        assertSamePlace(before.getValue("C17"), boundsOf("C15"))
        assertSamePlace(before.getValue("C18"), boundsOf("C18"))
        compose.onRoot().saveAs("folder_reorder_1_dragging")
        release()

        assertEquals(listOf("C16", "C17", "C15", "C18"), labels(homeFolder.id))
        assertEquals(listOf(DragMove(Fixtures.others[14].key, ItemSource.InFolder(homeFolder.id), DropSpot.FolderPos(homeFolder.id, 2))), actions.moves)
        // Still open, with the app where it was let go, and no "can't go there" buzz.
        assertEquals(homeFolder.id, ui.folder?.folderId)
        assertNull(ui.dnd.session)
        assertSamePlace(before.getValue("C17"), boundsOf("C15"))
        assertTrue(HapticFeedbackType.Confirm in haptics.types)
        assertFalse(HapticFeedbackType.Reject in haptics.types)
        // Nothing else on Home changed.
        assertEquals(WidgetFixtures.layout(DragAndDropTest.Page3).gridItems, actions.layout.gridItems)
        compose.onRoot().saveAs("folder_reorder_2_dropped")
    }

    @Test
    fun appsScreenFolder_appDraggedToAnotherCell_movesThere_insteadOfBeingCopiedToHome() {
        show()
        openAppsScreenFolder()
        val c4 = boundsOf("C4")
        pressAndHold(iconOf("C1"))
        moveFinger(iconOf("C4"))
        assertEquals(Hover.Drop(DropSpot.FolderPos(appsScreenFolder.id, 3)), ui.dnd.hover)
        release()

        assertEquals(listOf("C2", "C3", "C4", "C1", "C5"), labels(appsScreenFolder.id))
        assertEquals(appsScreenFolder.id, ui.folder?.folderId)
        assertTrue(ui.drawer.isVisible)
        assertSamePlace(c4, boundsOf("C1"))
        assertFalse(HapticFeedbackType.Reject in haptics.types)
        // Not added to Home.
        assertEquals(WidgetFixtures.layout(DragAndDropTest.Page3).gridItems, actions.layout.gridItems)
    }

    @Test
    fun cancelledTouch_inAnOpenFolder_putsTheAppBackInItsCell() {
        show()
        openHomeFolder()
        val before = listOf("C15", "C16", "C17").associateWith { boundsOf(it) }
        pressAndHold(iconOf("C15"))
        moveFinger(iconOf("C17"))
        assertEquals(Hover.Drop(DropSpot.FolderPos(homeFolder.id, 2)), ui.dnd.hover)

        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { cancel() }
        // The app flies back to its own cell (not to the folder icon under the open panel).
        var last = Rect.Zero
        repeat(40) {
            if (ui.dnd.session == null) return@repeat
            last = ui.dnd.shadowRect()
            compose.mainClock.advanceTimeByFrame()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val icon = before.getValue("C15").let { b -> with(compose.density) { Rect(b.center.x - 29.dp.toPx(), b.top, b.center.x + 29.dp.toPx(), b.top + 58.dp.toPx()) } }
        assertEquals(icon.center.x, last.center.x, 4f)
        assertEquals(icon.center.y, last.center.y, 4f)
        assertEquals(icon.width, last.width, 4f)

        assertTrue(actions.attempts.isEmpty())
        assertEquals(homeFolder.keys, keys(homeFolder.id))
        assertEquals(homeFolder.id, ui.folder?.folderId)
        before.forEach { (label, b) -> assertSamePlace(b, boundsOf(label)) }
    }

    @Test
    fun bigFolder_holdingAtThePanelsEdge_turnsItsPage_andTheAppGoesThere() {
        val twenty = homeFolder.copy(keys = Fixtures.others.take(20).map(AppEntry::key))
        val base = WidgetFixtures.layout(DragAndDropTest.Page3)
        show(base.copy(folders = base.folders + (twenty.id to twenty)))
        openHomeFolder()
        compose.onNodeWithContentDescription("Page 1 of 2").assertExists()
        pressAndHold(iconOf("C2"))
        // Near the panel's right edge, past the last column's icons.
        moveFinger(iconOf("C4") + Offset(with(compose.density) { 30.dp.toPx() }, 0f))
        compose.mainClock.advanceTimeBy(700)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Page 2 of 2").assertExists()
        assertNotNull(ui.folder)

        // Onto C19's place, the second on page 2 now that C17 moved up to page 1 to fill C2's.
        moveFinger(iconOf("C19"))
        assertEquals(Hover.Drop(DropSpot.FolderPos(homeFolder.id, 17)), ui.dnd.hover)
        compose.onRoot().saveAs("folder_reorder_3_next_page")
        release()

        val expected = (listOf("C1") + (3..18).map { "C$it" } + listOf("C2", "C19", "C20"))
        assertEquals(expected, labels(homeFolder.id))
        assertEquals(homeFolder.id, ui.folder?.folderId)
    }
}

/** Records every haptic the home screen plays. */
private class RecordingHaptics : HapticFeedback {
    val types = mutableListOf<HapticFeedbackType>()

    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        types += hapticFeedbackType
    }
}
