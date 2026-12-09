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
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DragAndDropTest
import com.homebase.launcher.ui.dnd.DragController
import com.homebase.launcher.ui.dnd.DragMove
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.LiveLayoutActions
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
import java.time.Duration
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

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

    private fun show(layout: HomeLayout = WidgetFixtures.layout(DragAndDropTest.Page3), settings: HomeSettings = HomeSettings()) {
        actions = LiveLayoutActions(layout = layout, settings = settings)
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

    @Test
    fun bigFolder_movingAwayFromTheEdgeWhileItsPageTurns_neverLeavesItBetweenTwoPages() {
        val columns = showBigFolder()
        val inward = iconOf("C3")
        pressAndHold(iconOf("C2"))
        compose.mainClock.autoAdvance = false
        moveFinger(iconOf("C4") + Offset(with(compose.density) { 30.dp.toPx() }, 0f))
        turnPartway(columns)
        // Nothing shows where it would go while the cells slide away under the finger.
        assertNull(ui.dnd.hover)

        // The natural reaction to the page moving: towards the place the app should go.
        moveFinger(inward, steps = 1)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val page = assertOnAPage(columns)
        assertNotNull(ui.dnd.session)
        // Where it would go shows again, on the page showing (C3's column, the third).
        assertEquals(Hover.Drop(DropSpot.FolderPos(homeFolder.id, page * 16 + 2)), ui.dnd.hover)
        compose.onRoot().saveAs("folder_reorder_4_turn_stopped")

        release()
        assertOnAPage(columns)
        assertEquals(homeFolder.id, ui.folder?.folderId)
        assertEquals(listOf(DragMove(Fixtures.others[1].key, ItemSource.InFolder(homeFolder.id), DropSpot.FolderPos(homeFolder.id, page * 16 + 2))), actions.moves)
    }

    @Test
    fun bigFolder_lettingGoWhileItsPageTurns_putsTheAppBack_andLeavesTheOrder() {
        val columns = showBigFolder()
        pressAndHold(iconOf("C2"))
        compose.mainClock.autoAdvance = false
        moveFinger(iconOf("C4") + Offset(with(compose.density) { 30.dp.toPx() }, 0f))
        // Held over the first page's last column, where it would go until the page turns.
        assertEquals(Hover.Drop(DropSpot.FolderPos(homeFolder.id, 3)), ui.dnd.hover)
        turnPartway(columns)

        // Let go as the page turns: not into the page it's leaving, nor a place it can't see.
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertNull(ui.dnd.session)
        assertTrue(actions.moves.isEmpty())
        assertEquals(Fixtures.others.take(20).map(AppEntry::key), keys(homeFolder.id))
        assertEquals(homeFolder.id, ui.folder?.folderId)
        assertOnAPage(columns)
    }

    @Test
    fun lockedLayout_appsScreenFolder_appsStillChangePlaces_andNothingSaysItsLocked() {
        show(settings = HomeSettings(lockLayout = true))
        openAppsScreenFolder()
        val c4 = boundsOf("C4")
        pressAndHold(iconOf("C1"))
        moveFinger(iconOf("C4"))
        assertNotNull(ui.dnd.session)
        assertEquals(Hover.Drop(DropSpot.FolderPos(appsScreenFolder.id, 3)), ui.dnd.hover)
        release()

        assertEquals(listOf("C2", "C3", "C4", "C1", "C5"), labels(appsScreenFolder.id))
        assertEquals(appsScreenFolder.id, ui.folder?.folderId)
        assertTrue(ui.drawer.isVisible)
        assertSamePlace(c4, boundsOf("C1"))
        assertEquals(0, ShadowToast.shownToastCount())
        assertFalse(HapticFeedbackType.Reject in haptics.types)
        assertEquals(WidgetFixtures.layout(DragAndDropTest.Page3).gridItems, actions.layout.gridItems)
    }

    @Test
    fun lockedLayout_homeScreenFolder_appsStayPut_andItSaysSo() {
        show(settings = HomeSettings(lockLayout = true))
        openHomeFolder()
        pressAndHold(iconOf("C15"))
        moveFinger(iconOf("C17"))
        release()

        assertEquals("Home screen layout is locked.", ShadowToast.getTextOfLatestToast())
        assertTrue(HapticFeedbackType.Reject in haptics.types)
        assertNull(ui.dnd.session)
        assertTrue(actions.attempts.isEmpty())
        assertEquals(homeFolder.keys, keys(homeFolder.id))
    }

    @Test
    fun lockedLayout_appDraggedOffAnAppsScreenFolder_staysInIt_andNothingOnHomeOffersAPlace() {
        show(settings = HomeSettings(lockLayout = true))
        val d2 = iconOf("D2")
        openAppsScreenFolder()
        val c1 = boundsOf("C1")
        pressAndHold(iconOf("C1"))

        // Off the panel, where page 3's empty cell is (unlocked, the folder and the Apps screen
        // close there and the cell's outline shows): the folder and the Apps screen stay, and
        // the only thing said is that the layout is locked.
        moveFinger(emptyCellOfPage3())
        assertNotNull(ui.dnd.session)
        assertEquals(appsScreenFolder.id, ui.folder?.folderId)
        assertTrue(ui.drawer.isVisible)
        assertEquals(Hover.Refuse(R.string.dnd_layout_locked), ui.dnd.hover)
        compose.onRoot().saveAs("folder_reorder_5_locked_off_the_panel")

        // Nor does a full dock slot (it would say to find an empty one, which is refused too)...
        moveFinger(d2)
        assertEquals(Hover.Refuse(R.string.dnd_layout_locked), ui.dnd.hover)
        // ... nor holding it at the screen's edge turn the home pages behind the Apps screen.
        moveFinger(Offset(with(compose.density) { 384.dp.toPx() } - 4f, emptyCellOfPage3().y))
        compose.mainClock.advanceTimeBy(DragController.EDGE_HOLD_MILLIS * 3)
        compose.waitForIdle()
        assertEquals(HomePages.WIDGET_PAGE, pagerState.currentPage)
        assertEquals(Hover.Refuse(R.string.dnd_layout_locked), ui.dnd.hover)
        moveFinger(d2)
        release()

        // Let go off the panel: the lock is named once and the app flies back to its own cell.
        assertEquals("Home screen layout is locked.", ShadowToast.getTextOfLatestToast())
        assertEquals(1, ShadowToast.shownToastCount())
        assertNull(ui.dnd.session)
        assertTrue(actions.attempts.isEmpty())
        assertEquals(appsScreenFolder.id, ui.folder?.folderId)
        assertTrue(ui.drawer.isVisible)
        assertSamePlace(c1, boundsOf("C1"))
        assertEquals(appsScreenFolder.keys, keys(appsScreenFolder.id))
        assertEquals(WidgetFixtures.layout(DragAndDropTest.Page3).gridItems, actions.layout.gridItems)
        assertEquals(Fixtures.dockApps.map(AppEntry::key), actions.layout.dock)
    }

    @Test
    fun lockedLayout_appsScreenFolder_appTakenOffThePanelAndBack_stillChangesPlaces() {
        show(settings = HomeSettings(lockLayout = true))
        openAppsScreenFolder()
        val c4 = boundsOf("C4")
        pressAndHold(iconOf("C1"))
        moveFinger(emptyCellOfPage3())
        assertEquals(Hover.Refuse(R.string.dnd_layout_locked), ui.dnd.hover)

        // Back over the panel: the folder's apps make room again and letting go puts it there.
        moveFinger(iconOf("C4"))
        assertEquals(Hover.Drop(DropSpot.FolderPos(appsScreenFolder.id, 3)), ui.dnd.hover)
        release()

        assertEquals(listOf("C2", "C3", "C4", "C1", "C5"), labels(appsScreenFolder.id))
        assertEquals(listOf(DragMove(Fixtures.others[0].key, ItemSource.InFolder(appsScreenFolder.id), DropSpot.FolderPos(appsScreenFolder.id, 3))), actions.attempts)
        assertEquals(appsScreenFolder.id, ui.folder?.folderId)
        assertTrue(ui.drawer.isVisible)
        assertSamePlace(c4, boundsOf("C1"))
        assertEquals(0, ShadowToast.shownToastCount())
        assertEquals(WidgetFixtures.layout(DragAndDropTest.Page3).gridItems, actions.layout.gridItems)
    }

    /** The middle of page 3's empty cell in its last row and column (root px), below an open folder's panel. */
    private fun emptyCellOfPage3(): Offset = with(compose.density) {
        val cellW = (384.dp - 24.dp) / 4
        val cellH = (832.dp - 39.dp - 17.dp - 32.dp - 104.dp - 8.dp) / 6
        Offset((12.dp + cellW * 3.5f).toPx(), (39.dp + 4.dp + cellH * 5.5f).toPx())
    }

    // ---- A folder of 20 apps: two pages of cells ----

    /** Where a page's columns are: the first one's left (root px, as laid out) and a cell's width. */
    private data class Columns(val first: Float, val width: Float)

    /** Opens a home screen folder of 20 apps (C1..C20) on its first page; returns where its columns are. */
    private fun showBigFolder(): Columns {
        val twenty = homeFolder.copy(keys = Fixtures.others.take(20).map(AppEntry::key))
        val base = WidgetFixtures.layout(DragAndDropTest.Page3)
        show(base.copy(folders = base.folders + (twenty.id to twenty)))
        openHomeFolder()
        compose.onNodeWithContentDescription("Page 1 of 2").assertExists()
        val first = leftOf("C1")!!
        return Columns(first, leftOf("C2")!! - first)
    }

    /** Where the app described as [label] is laid out (root px, not cut off by the panel), or null when it isn't. */
    private fun leftOf(label: String): Float? =
        compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().singleOrNull()?.positionInRoot?.x

    /**
     * With the finger held at the panel's edge (and the clock stopped), waits out the hold and
     * lets the page start turning: a frame or two, until the first page has slid partway.
     */
    private fun turnPartway(columns: Columns) {
        compose.mainClock.advanceTimeBy(DragController.EDGE_HOLD_MILLIS)
        repeat(10) {
            compose.mainClock.advanceTimeByFrame()
            val c1 = leftOf("C1")
            if (c1 != null && c1 < columns.first - 4f) {
                assertTrue("not partway: C1 at $c1", c1 > columns.first - 3.5f * columns.width)
                return
            }
        }
        fail("the folder's page didn't start turning")
    }

    /**
     * Fails unless the big folder shows one page as it should (each of its apps showing in one of
     * the four columns, none cut off between two pages); returns which page (0 or 1).
     */
    private fun assertOnAPage(columns: Columns): Int {
        val showing = Fixtures.others.take(20).mapNotNull { app -> leftOf(app.label)?.let { app.label to it } }
            .filter { (_, x) -> x > columns.first - columns.width / 2f && x < columns.first + 3.5f * columns.width }
        assertTrue("nothing showing", showing.isNotEmpty())
        showing.forEach { (label, x) ->
            val column = (x - columns.first) / columns.width
            assertEquals("$label between two pages (column $column; showing: $showing)", column.roundToInt().toFloat(), column, 1f / columns.width)
        }
        val labels = showing.map { it.first }
        return when {
            "C1" in labels -> 0
            "C20" in labels -> 1
            else -> fail("neither page showing: $showing").let { -1 }
        }
    }
}

/** Records every haptic the home screen plays. */
private class RecordingHaptics : HapticFeedback {
    val types = mutableListOf<HapticFeedbackType>()

    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        types += hapticFeedbackType
    }
}
