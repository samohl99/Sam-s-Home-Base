package com.homebase.launcher.ui.dnd

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.R
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.DragRoomClearance
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dragRoomScale
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
import java.time.Duration
import kotlin.math.abs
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
import org.robolectric.shadows.ShadowToast

/**
 * Drag and drop through the real home screen on an S26+-sized screen, with a [LiveLayoutActions]
 * that applies each drop to an in-memory layout and rings the way HomeViewModel saves them, so
 * what's dropped shows up on screen. Screenshots: app/build/screenshots/dnd_*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class DragAndDropTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val host = FakeWidgetHost()
    private lateinit var actions: LiveLayoutActions
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private var finger = Offset.Zero

    private val ringA = HomePages.rings[0].id
    private val ringB = HomePages.rings[1].id

    private fun show(actions: LiveLayoutActions = LiveLayoutActions(), page: Int = 0) {
        this.actions = actions
        compose.setContent {
            pagerState = rememberPagerState(initialPage = page, pageCount = { HomePages.pageCount(actions.model.layout, ui) })
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWidgetHost provides host) {
                HomeScreenContent(
                    model = actions.model,
                    ui = ui,
                    pagerState = pagerState,
                    actions = actions,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = StatusBar, bottom = GestureBar),
                )
            }
        }
        compose.waitForIdle()
    }

    // ---- Fingers ----

    /** Puts a finger down on [at] and keeps it there for a long press (Compose's clock and the main looper's, for widgets). */
    private fun pressAndHold(at: Offset) {
        finger = at
        compose.onRoot().performTouchInput { down(at) }
        compose.mainClock.advanceTimeBy(700)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        compose.waitForIdle()
    }

    /** Slides the finger to [to] in small steps, like a real drag. */
    private fun moveFinger(to: Offset, steps: Int = 12) {
        val from = finger
        compose.onRoot().performTouchInput {
            for (i in 1..steps) moveTo(from + (to - from) * (i / steps.toFloat()), delayMillis = 16)
        }
        finger = to
        compose.waitForIdle()
    }

    /**
     * Moves the finger just enough to pick up what it holds, and lets the pages shrink below the
     * bars, so points on them are then read where they show.
     */
    private fun lift() {
        moveFinger(finger + Offset(0f, 60f), steps = 4)
        assertNotNull(ui.dnd.session)
    }

    private fun hold(millis: Long) {
        compose.mainClock.advanceTimeBy(millis)
        compose.waitForIdle()
    }

    private fun release() {
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    /** The touch is cancelled (ACTION_CANCEL: the screen turning off, a full-screen call on top). */
    private fun cancelTouch() {
        compose.onRoot().performTouchInput { cancel() }
        compose.waitForIdle()
    }

    // ---- Where things are (root px) ----

    private val rootWidth: Float get() = compose.onRoot().fetchSemanticsNode().size.width.toFloat()

    /** The bounds of the only item described as [label] on screen (pages off screen are composed too). */
    private fun boundsOf(label: String): Rect {
        val width = rootWidth
        val all = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().map { it.boundsInRoot }
        val onScreen = all.filter { !it.isEmpty && it.center.x in 0f..width }
        check(onScreen.size == 1) { "$label on screen: $onScreen (all: $all)" }
        return onScreen.single()
    }

    /** The middle of a ring app's icon (the item is the icon, 1.45 times as wide, then the label). */
    private fun ringIcon(label: String): Offset {
        val b = boundsOf(label)
        return Offset(b.center.x, b.top + b.width / 1.45f / 2f)
    }

    /** Between two neighbouring ring apps: where a drop opens a gap between them. */
    private fun between(a: String, b: String): Offset = (ringIcon(a) + ringIcon(b)) / 2f

    /** The middle of a page 3 or dock app's icon (60 dp at the top of the item). */
    private fun iconOf(label: String): Offset = with(compose.density) {
        val b = boundsOf(label)
        Offset(b.center.x, b.top + 30.dp.toPx())
    }

    private fun textCenter(text: String): Offset =
        compose.onAllNodesWithText(text).fetchSemanticsNodes().first().boundsInRoot.center

    /** The point at grid position (x, y) of page 3 (cell corners at whole numbers), as WidgetPageTest. */
    private fun gridPoint(x: Float, y: Float): Offset = with(compose.density) {
        val cellW = (384.dp - 24.dp) / 4
        val pageTop = StatusBar + 4.dp
        val cellH = (832.dp - StatusBar - GestureBar - 32.dp - 104.dp - 8.dp) / 6
        Offset((12.dp + cellW * x).toPx(), (pageTop + cellH * y).toPx())
    }

    /**
     * Where [p] on the pages (as laid out) shows while something from the home screen is lifted:
     * the pages shrink towards their bottom centre so the Remove bar covers none of them.
     */
    private fun whileLifted(p: Offset): Offset = with(compose.density) {
        val top = StatusBar.toPx()
        val bottom = (832.dp - GestureBar - 32.dp - 104.dp).toPx()
        val scale = dragRoomScale(bottom - top, DragRoomClearance.toPx(), editProgress = 0f)
        val origin = Offset(rootWidth / 2f, bottom)
        origin + (p - origin) * scale
    }

    private fun ring(pageId: Int): List<String> = actions.rings.getValue(pageId).keys

    private fun key(app: AppEntry) = app.key

    private val a = Fixtures.ringA
    private val b = Fixtures.ringB
    private val d = Fixtures.dockApps
    private val c = Fixtures.others

    // ---- Rings ----

    @Test
    fun ringApp_droppedBetweenTwoOthers_movesThereOnTheSameRing() {
        show()
        pressAndHold(ringIcon("A10"))
        assertEquals("A10", ui.popup?.app?.label) // the menu opens first
        moveFinger(between("A2", "A3"))
        // Lifted: the menu closed and the ring opened a gap between A2 and A3.
        assertNull(ui.popup)
        assertEquals(Hover.Drop(DropSpot.Ring(ringA, 2)), ui.dnd.hover)
        compose.onRoot().saveAs("dnd_1_ring_insert")
        release()

        assertEquals(listOf(a[0], a[1], a[9]) + a.subList(2, 9), ring(ringA).map { k -> a.first { it.key == k } })
        assertEquals(a[0].key, actions.rings.getValue(ringA).frontKey) // didn't spin
        assertNull(ui.dnd.session)
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun ringApp_droppedOnDockApp_swapsWithIt() {
        show()
        pressAndHold(ringIcon("A3"))
        moveFinger(iconOf("D2"))
        assertEquals(Hover.Drop(DropSpot.Dock(1)), ui.dnd.hover)
        compose.onRoot().saveAs("dnd_2_dock_slot")
        release()

        assertEquals(key(a[2]), actions.layout.dock[1])
        // D2 took A3's place on the ring.
        assertEquals(key(d[1]), ring(ringA)[2])
        assertFalse(key(a[2]) in ring(ringA))
        assertEquals(listOf(DragMove(key(a[2]), ItemSource.Ring(ringA), DropSpot.Dock(1))), actions.moves)
    }

    @Test
    fun dockApp_droppedOnRingWithRoom_joinsTheRing() {
        show(LiveLayoutActions(ring1 = a.take(8)))
        pressAndHold(iconOf("D3"))
        moveFinger(between("A2", "A3"))
        assertEquals(Hover.Drop(DropSpot.Ring(ringA, 2)), ui.dnd.hover)
        release()

        assertEquals(listOf(key(a[0]), key(a[1]), key(d[2])) + a.subList(2, 8).map { it.key }, ring(ringA))
        assertNull(actions.layout.dock[2])
        assertEquals(key(a[0]), actions.rings.getValue(ringA).frontKey)
    }

    @Test
    fun dockApp_droppedOnFullRing_isRefusedWithToast_andFliesBack() {
        show()
        pressAndHold(iconOf("D2"))
        moveFinger(between("A2", "A3"))
        assertEquals(Hover.Refuse(R.string.dnd_no_room_ring), ui.dnd.hover)
        release()

        assertEquals("No more room on this ring.", ShadowToast.getTextOfLatestToast())
        assertTrue(actions.moves.isEmpty())
        assertEquals(Fixtures.dockApps.map { it.key }, actions.layout.dock)
        assertEquals(a.map { it.key }, ring(ringA))
        assertNull(ui.dnd.session)
    }

    @Test
    @Config(qualifiers = "es-w384dp-h832dp-420dpi")
    fun fullRing_toastIsInSpanish() {
        show()
        pressAndHold(iconOf("D2"))
        moveFinger(between("A2", "A3"))
        release()
        assertEquals("No hay espacio en este anillo.", ShadowToast.getTextOfLatestToast())
    }

    // ---- Remove, menu only, locked layout ----

    @Test
    fun ringApp_droppedOnRemove_leavesTheHomeScreen() {
        show()
        pressAndHold(ringIcon("A3"))
        moveFinger(ringIcon("A3") + Offset(0f, -120f))
        // Uninstall shows next to Remove once the app is known to be uninstallable.
        compose.waitUntil(5_000) { ui.dnd.canUninstall }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithText("Uninstall").fetchSemanticsNodes().size)
        moveFinger(textCenter("Remove"))
        assertEquals(Hover.Drop(DropSpot.Remove), ui.dnd.hover)
        compose.onRoot().saveAs("dnd_4_remove_target")
        release()

        assertFalse(key(a[2]) in ring(ringA))
        assertEquals(9, ring(ringA).size)
        assertTrue(actions.calls.none { it.startsWith("uninstall:") })
        // The bars go away with the drag.
        assertTrue(compose.onAllNodesWithText("Remove").fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "es-w384dp-h832dp-420dpi")
    fun removeAndUninstallBars_areInSpanish() {
        show()
        pressAndHold(ringIcon("A3"))
        moveFinger(ringIcon("A3") + Offset(0f, -120f))
        compose.waitUntil(5_000) { ui.dnd.canUninstall }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithText("Eliminar").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("Desinstalar").fetchSemanticsNodes().size)
        // Dropped on Uninstall: the system is asked, and the app stays on its ring meanwhile.
        moveFinger(textCenter("Desinstalar"))
        assertEquals(Hover.Uninstall, ui.dnd.hover)
        release()
        assertEquals(listOf("uninstall:A3"), actions.calls.filter { it.startsWith("uninstall:") })
        assertTrue(key(a[2]) in ring(ringA))
        assertTrue(actions.moves.isEmpty())
    }

    @Test
    fun longPressWithoutMoving_onlyOpensTheMenu() {
        show()
        pressAndHold(ringIcon("A3"))
        release()
        assertEquals("A3", ui.popup?.app?.label)
        assertNull(ui.dnd.session)
        assertTrue(actions.moves.isEmpty())
        assertTrue(compose.onAllNodesWithText("Remove").fetchSemanticsNodes().none { it.boundsInRoot.top < 120f })
        assertEquals(a.map { it.key }, ring(ringA))
    }

    @Test
    fun afterALongPressWithTheFingerStirring_theMenuStillTakesTaps() {
        show()
        // A long click is a swipe on the spot: small moves while held, which the drag watches.
        compose.onAllNodesWithContentDescription("A3").onFirstNode().performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertEquals("A3", ui.popup?.app?.label)
        assertNull(ui.dnd.session)
        compose.onAllNodesWithText("Remove").onFirstNode().performTouchInput { click(center) }
        compose.waitForIdle()
        assertTrue("ringRemove:$ringA:${key(a[2])}" in actions.calls)
        assertNull(ui.popup)
    }

    @Test
    fun lockedLayout_movingAfterLongPress_keepsTheMenu_andSaysSo() {
        show(LiveLayoutActions(settings = HomeSettings(lockLayout = true)))
        pressAndHold(ringIcon("A3"))
        moveFinger(iconOf("D2"))
        release()

        assertEquals("Home screen layout is locked.", ShadowToast.getTextOfLatestToast())
        assertNull(ui.dnd.session)
        assertEquals("A3", ui.popup?.app?.label)
        assertTrue(actions.moves.isEmpty())
        assertEquals(a.map { it.key }, ring(ringA))
        assertEquals(Fixtures.dockApps.map { it.key }, actions.layout.dock)
        // Nor did the ring spin or the page turn under the finger.
        assertEquals(0, pagerState.currentPage)
        assertTrue(actions.calls.none { it.startsWith("front:") })
    }

    // ---- Pages ----

    @Test
    fun holdingAtTheEdge_turnsThePage_thenTheAppGoesOnTheNextRing() {
        show(LiveLayoutActions(ring2 = b.take(11)))
        pressAndHold(ringIcon("A2"))
        val edgeY = ringIcon("A1").y - 200f
        // The clock moves only when told to, so the hold is timed exactly.
        compose.mainClock.autoAdvance = false
        moveFinger(Offset(rootWidth - 10f, edgeY))
        assertEquals(0, pagerState.currentPage)
        hold(400) // not yet
        assertFalse(pagerState.isScrollInProgress)
        assertEquals(0, pagerState.currentPage)
        hold(300)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, pagerState.currentPage)
        assertNotNull(ui.dnd.session)

        moveFinger(between("B2", "B3"))
        assertEquals(Hover.Drop(DropSpot.Ring(ringB, 2)), ui.dnd.hover)
        release()

        assertEquals(listOf(key(b[0]), key(b[1]), key(a[1])) + b.subList(2, 11).map { it.key }, ring(ringB))
        assertFalse(key(a[1]) in ring(ringA))
        assertEquals(1, pagerState.currentPage)
    }

    @Test
    fun movingAwayFromTheEdgeWhileThePageTurns_neverLeavesThePagesBetweenTwo() {
        show(LiveLayoutActions(ring2 = b.take(11)))
        pressAndHold(ringIcon("A2"))
        val edgeY = ringIcon("A1").y - 200f
        compose.mainClock.autoAdvance = false
        moveFinger(Offset(rootWidth - 10f, edgeY))
        hold(DragController.EDGE_HOLD_MILLIS)
        // A frame or two into the turn.
        var frames = 0
        while (!(pagerState.isScrollInProgress && abs(pagerState.currentPageOffsetFraction) > 0.02f) && frames++ < 10) {
            compose.mainClock.advanceTimeByFrame()
        }
        assertTrue(pagerState.isScrollInProgress)
        assertTrue(abs(pagerState.currentPageOffsetFraction) in 0.02f..0.49f)

        // Back towards the middle as the page slides: the turn stops on a page, not between two.
        moveFinger(Offset(rootWidth / 2f, edgeY), steps = 1)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertFalse(pagerState.isScrollInProgress)
        assertEquals(0f, pagerState.currentPageOffsetFraction, 0f)
        assertNotNull(ui.dnd.session)
        release()
        assertEquals(0f, pagerState.currentPageOffsetFraction, 0f)
    }

    @Test
    fun droppedOnNothing_fliesBackToItsPage() {
        show()
        pressAndHold(ringIcon("A2"))
        moveFinger(Offset(rootWidth - 10f, ringIcon("A1").y - 200f))
        hold(700)
        assertEquals(1, pagerState.currentPage)
        // Over the second ring's planet area but it's full: let go there.
        moveFinger(between("B2", "B3"))
        release()
        assertEquals(0, pagerState.currentPage)
        assertEquals(a.map { it.key }, ring(ringA))
        assertTrue(actions.moves.isEmpty())
    }

    // ---- Widget page ----

    @Test
    fun appsScreenApp_heldOnAddToHome_goesToAFreeCellOnPage3() {
        show(page = HomePages.WIDGET_PAGE)
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
        // C10: the last app on the first page of the Apps screen.
        pressAndHold(iconOf("C10"))
        moveFinger(finger + Offset(-60f, -40f))
        assertNull(ui.popup)
        assertEquals(1, compose.onAllNodesWithText("Add to Home").fetchSemanticsNodes().size)
        // Anywhere on the bar (to the right of its label here, so the label shows in the screenshot).
        moveFinger(Offset(rootWidth * 0.82f, textCenter("Add to Home").y))
        assertEquals(Hover.AddToHome, ui.dnd.hover)
        compose.onRoot().saveAs("dnd_5_add_to_home")
        assertNull(ui.dnd.session) // not before the app has been held there a moment

        hold(500)
        assertNotNull(ui.dnd.session)
        assertFalse(ui.drawer.isVisible)
        // Apps screen drags have no Remove target.
        assertTrue(compose.onAllNodesWithText("Remove").fetchSemanticsNodes().isEmpty())

        moveFinger(gridPoint(3.5f, 2.5f))
        assertEquals(Hover.Drop(DropSpot.Cell(3, 2)), ui.dnd.hover)
        release()

        val placed = actions.layout.gridItems.single { it.ref == key(c[9]) }
        assertEquals(3 to 2, placed.x to placed.y)
        assertEquals(listOf(DragMove(key(c[9]), ItemSource.Drawer, DropSpot.Cell(3, 2))), actions.moves)
        // Still in the Apps screen too: it was added, not moved.
        assertEquals(HomePages.WIDGET_PAGE, pagerState.currentPage)
    }

    @Test
    fun appsScreenInAlphabeticalOrder_longPressThenMove_goesStraightToTheHomeScreen() {
        val layout = WidgetFixtures.layout(Page3).copy(drawerSort = DrawerSort.ALPHABETICAL)
        show(LiveLayoutActions(layout = layout), page = HomePages.WIDGET_PAGE)
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
        pressAndHold(iconOf("A3"))
        assertEquals("A3", ui.popup?.app?.label)
        moveFinger(finger + Offset(0f, 80f))
        // Picked up: the menu and the Apps screen closed, and nothing in it was rearranged.
        assertNull(ui.popup)
        assertNotNull(ui.dnd.session)
        assertFalse(ui.drawer.isVisible)
        assertTrue(actions.calls.none { it.startsWith("move:") })

        moveFinger(gridPoint(3.5f, 2.5f))
        assertEquals(Hover.Drop(DropSpot.Cell(3, 2)), ui.dnd.hover)
        release()
        assertEquals(3 to 2, actions.layout.gridItems.single { it.ref == key(a[2]) }.let { it.x to it.y })
        // Added, so it's still on its ring as well.
        assertTrue(key(a[2]) in ring(ringA))
    }

    @Test
    fun widget_movedToFreeCells_keepsItsSize() {
        show(page = HomePages.WIDGET_PAGE)
        pressAndHold(gridPoint(1f, 4f))
        assertNotNull(ui.widgetMenu)
        // Held by its middle, a bit short of two cells to the right: it goes to the nearest cells.
        // (Lifted, the pages shrink below the bars: the grid is aimed at where it shows then.)
        moveFinger(whileLifted(gridPoint(2.7f, 3.8f)))
        assertNull(ui.widgetMenu)
        assertEquals(Hover.Drop(DropSpot.Cell(2, 3)), ui.dnd.hover)
        compose.onRoot().saveAs("dnd_3_page3_cell")
        release()

        val weather = actions.layout.gridItems.single { it.id == "item:weather" }
        assertEquals(listOf(2, 3, 2, 2), listOf(weather.x, weather.y, weather.spanX, weather.spanY))
    }

    @Test
    fun widget_overTakenCells_fliesBack() {
        show(page = HomePages.WIDGET_PAGE)
        pressAndHold(gridPoint(1f, 4f))
        // Onto the clock.
        moveFinger(whileLifted(gridPoint(1f, 1f)))
        assertEquals(Hover.Refuse(null), ui.dnd.hover)
        release()
        assertEquals(Page3, actions.layout.gridItems)
        assertTrue(actions.moves.isEmpty())
    }

    @Test
    @Config(qualifiers = "es-w384dp-h832dp-420dpi")
    fun page3App_droppedOnAnotherApp_makesAFolderOfTheTwo() {
        show(page = HomePages.WIDGET_PAGE)
        pressAndHold(iconOf("C13"))
        // Onto C12 where it shows once the pages have shrunk below the bars.
        lift()
        moveFinger(iconOf("C12"))
        assertEquals(Hover.Drop(DropSpot.Cell(0, 2), merge = true), ui.dnd.hover)
        compose.onRoot().saveAs("dnd_6_page3_new_folder")
        release()

        val items = actions.layout.gridItems
        assertTrue(items.none { it.id == "item:app2" })
        val folderId = items.single { it.id == "item:app1" }.ref
        val folder = actions.layout.folders.getValue(folderId)
        assertEquals("Carpeta", folder.name)
        assertEquals(listOf(key(c[11]), key(c[12])), folder.keys)
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithContentDescription("Carpeta", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun appDraggedOutOfAnOpenFolder_closesIt_andGoesWhereDropped() {
        show(page = HomePages.WIDGET_PAGE)
        compose.onAllNodesWithContentDescription("Social").onFirstNode().performTouchInput { click(center) }
        compose.waitForIdle()
        assertNotNull(ui.folder)
        pressAndHold(iconOf("C16"))
        moveFinger(whileLifted(gridPoint(3.5f, 5.5f)), steps = 20)
        assertNull(ui.folder)
        assertEquals(Hover.Drop(DropSpot.Cell(3, 5)), ui.dnd.hover)
        release()

        val placed = actions.layout.gridItems.single { it.ref == key(c[15]) }
        assertEquals(3 to 5, placed.x to placed.y)
        assertEquals(WidgetFixtures.gridFolder.keys - key(c[15]), actions.layout.folders.getValue(WidgetFixtures.gridFolder.id).keys)
    }

    // ---- A cancelled touch puts the item back: nothing is dropped ----

    /** Nothing was asked of the layout or the system, and the home screen is as it was. */
    private fun assertNothingChanged() {
        assertNull(ui.dnd.session)
        assertTrue(actions.attempts.isEmpty())
        assertTrue(actions.moves.isEmpty())
        assertTrue(actions.calls.none { it.startsWith("uninstall:") || it.startsWith("widgetDelete:") })
        assertEquals(WidgetFixtures.layout(Page3), actions.layout)
        assertEquals(a.map { it.key }, ring(ringA))
        assertEquals(b.map { it.key }, ring(ringB))
    }

    @Test
    fun cancelledTouch_ringAppOverAnotherSpot_putsItBack() {
        show()
        pressAndHold(ringIcon("A10"))
        moveFinger(between("A2", "A3"))
        assertEquals(Hover.Drop(DropSpot.Ring(ringA, 2)), ui.dnd.hover)
        cancelTouch()
        assertNothingChanged()
        // The next touch works as usual: a long press, a move and a lift drop the app.
        pressAndHold(ringIcon("A10"))
        moveFinger(between("A2", "A3"))
        release()
        assertEquals(listOf(DragMove(key(a[9]), ItemSource.Ring(ringA), DropSpot.Ring(ringA, 2))), actions.moves)
    }

    @Test
    fun cancelledTouch_overRemove_keepsTheAppOnItsRing() {
        show()
        pressAndHold(ringIcon("A3"))
        moveFinger(ringIcon("A3") + Offset(0f, -120f))
        moveFinger(textCenter("Remove"))
        assertEquals(Hover.Drop(DropSpot.Remove), ui.dnd.hover)
        cancelTouch()
        assertNothingChanged()
    }

    @Test
    fun cancelledTouch_overUninstall_asksNothing() {
        show()
        pressAndHold(ringIcon("A3"))
        moveFinger(ringIcon("A3") + Offset(0f, -120f))
        compose.waitUntil(5_000) { ui.dnd.canUninstall }
        compose.waitForIdle()
        moveFinger(textCenter("Uninstall"))
        assertEquals(Hover.Uninstall, ui.dnd.hover)
        cancelTouch()
        assertNothingChanged()
    }

    @Test
    fun cancelledTouch_page3AppOverAnotherApp_makesNoFolder() {
        show(page = HomePages.WIDGET_PAGE)
        pressAndHold(iconOf("C13"))
        lift()
        moveFinger(iconOf("C12"))
        assertEquals(Hover.Drop(DropSpot.Cell(0, 2), merge = true), ui.dnd.hover)
        cancelTouch()
        assertNothingChanged()
    }

    @Test
    fun cancelledTouch_folderOverRemove_keepsTheFolder() {
        show(page = HomePages.WIDGET_PAGE)
        pressAndHold(iconOf("Social"))
        lift()
        assertTrue(ui.dnd.session?.item is DragItem.Folder)
        moveFinger(textCenter("Remove"))
        assertEquals(Hover.Drop(DropSpot.Remove), ui.dnd.hover)
        cancelTouch()
        assertNothingChanged()
        assertEquals(WidgetFixtures.gridFolder, actions.layout.folders[WidgetFixtures.gridFolder.id])
    }

    @Test
    fun cancelledTouch_widgetOverRemove_keepsTheWidget() {
        show(page = HomePages.WIDGET_PAGE)
        pressAndHold(gridPoint(1f, 4f))
        lift()
        moveFinger(textCenter("Remove"))
        assertEquals(Hover.Drop(DropSpot.Remove), ui.dnd.hover)
        cancelTouch()
        assertNothingChanged()
    }

    // ---- A widget taken off the home screen is freed ----

    @Test
    fun widget_droppedOnRemove_leavesThePage_andIsFreedInTheWidgetHost() {
        show(page = HomePages.WIDGET_PAGE)
        pressAndHold(gridPoint(1f, 4f))
        lift()
        assertNull(ui.widgetMenu)
        moveFinger(textCenter("Remove"))
        assertEquals(Hover.Drop(DropSpot.Remove), ui.dnd.hover)
        release()

        assertTrue(actions.layout.gridItems.none { it.id == "item:weather" })
        assertEquals(listOf("widgetDelete:${WidgetFixtures.WEATHER}"), actions.calls.filter { it.startsWith("widgetDelete:") })
        assertNull(ui.dnd.session)
    }

    @Test
    fun widget_movedOnThePage_orAppRemoved_freesNoWidget() {
        show(page = HomePages.WIDGET_PAGE)
        pressAndHold(gridPoint(1f, 4f))
        moveFinger(whileLifted(gridPoint(2.7f, 3.8f)))
        assertEquals(Hover.Drop(DropSpot.Cell(2, 3)), ui.dnd.hover)
        release()
        pressAndHold(iconOf("C13"))
        lift()
        moveFinger(textCenter("Remove"))
        release()

        assertEquals(2 to 3, actions.layout.gridItems.single { it.id == "item:weather" }.let { it.x to it.y })
        assertTrue(actions.layout.gridItems.none { it.id == "item:app2" })
        assertEquals(2, actions.moves.size)
        assertTrue(actions.calls.none { it.startsWith("widgetDelete:") })
    }

    companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp

        /** Page 3 with room: a clock, two apps, a folder and a 2 x 2 widget; the right half below the apps is free. */
        val Page3 = listOf(
            GridItem("item:clock", Refs.widget(WidgetFixtures.CLOCK), 0, 0, 4, 2),
            GridItem("item:app1", Fixtures.others[11].key, 0, 2),
            GridItem("item:app2", Fixtures.others[12].key, 1, 2),
            GridItem("item:folder", WidgetFixtures.gridFolder.id, 2, 2),
            GridItem("item:weather", Refs.widget(WidgetFixtures.WEATHER), 0, 3, 2, 2),
        )
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.onFirstNode() = get(0)

data class DragMove(val ref: String, val from: ItemSource, val to: DropSpot)

/**
 * [RecordingActions] with a live layout and rings: [moveItem] applies [LayoutMoves] with the same
 * rules as HomeViewModel ([Fixtures.planMove]: hidden apps don't show, nothing moves while the
 * layout is locked; minus the disk), and [model] is rebuilt from them like the view model's.
 */
class LiveLayoutActions(
    layout: HomeLayout = WidgetFixtures.layout(DragAndDropTest.Page3),
    ring1: List<AppEntry> = Fixtures.ringA,
    ring2: List<AppEntry> = Fixtures.ringB,
    settings: HomeSettings = HomeSettings(),
) : RecordingActions() {
    var layout by mutableStateOf(layout)
    var rings by mutableStateOf(
        mapOf(
            HomePages.rings[0].id to SavedRing(ring1.map { it.key }, ring1.first().key),
            HomePages.rings[1].id to SavedRing(ring2.map { it.key }, ring2.first().key),
        ),
    )
    var settings by mutableStateOf(settings)
    /** Moves that went through. */
    val moves = mutableListOf<DragMove>()
    /** Every move asked for, refused ones too. */
    val attempts = mutableListOf<DragMove>()

    val model: HomeModel
        get() = buildHomeModel(apps = Fixtures.allApps, saved = rings, layout = layout, settings = settings, badges = emptyMap())

    override fun moveItem(ref: String, from: ItemSource, to: DropSpot): MoveResult {
        attempts += DragMove(ref, from, to)
        return when (val result = Fixtures.planMove(layout, rings, ref, from, to, settings)) {
            is LayoutMoves.Result.Failed -> result.reason
            is LayoutMoves.Result.Moved -> {
                moves += DragMove(ref, from, to)
                layout = result.layout
                rings = result.rings
                MoveResult.MOVED
            }
        }
    }

    override fun canUninstall(app: AppEntry): Boolean = true

    override fun ringRemove(pageId: Int, key: String) {
        calls += "ringRemove:$pageId:$key"
    }

    override fun uninstall(app: AppEntry) {
        calls += "uninstall:${app.label}"
    }

    override fun widgetDelete(appWidgetId: Int) {
        calls += "widgetDelete:$appWidgetId"
    }
}
