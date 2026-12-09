package com.homebase.launcher.ui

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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.R
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.LiveLayoutActions
import com.homebase.launcher.ui.dnd.MoveResult
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * On the real home screen: a grid page emptied before the one showing goes and the pages keep
 * showing the same items (also when the emptying was a drop, also onto the empty page after the
 * last), and an app dragged from the Apps screen onto a dock app is refused with a message
 * instead of pushing that app off Home. Screenshots: app/build/screenshots/compact_*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class GridPageCompactionTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val host = FakeWidgetHost()
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private var finger = Offset.Zero

    private val c = Fixtures.others

    private fun show(model: () -> HomeModel, actions: HomeActions, page: Int) {
        compose.setContent {
            pagerState = rememberPagerState(initialPage = page, pageCount = { HomePages.pageCount(model().layout, ui) })
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWidgetHost provides host) {
                HomeScreenContent(
                    model = model(),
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

    private fun show(actions: LiveGridActions, page: Int) = show({ actions.model }, actions, page)

    // ---- A page before the one showing goes ----

    @Test
    fun anEarlierPageEmptied_goes_andThePagesStayOnWhatShows() {
        val live = LiveGridActions(
            listOf(
                GridItem("item:p0", c[0].key, 0, 0),
                GridItem("item:p1a", c[1].key, 0, 0, page = 1),
                GridItem("item:p1b", c[2].key, 1, 0, page = 1),
                GridItem("item:p2", c[3].key, 0, 0, page = 2),
            ),
        )
        show(live, page = HomePages.pagerPageOf(1))
        assertEquals(5, pagerState.pageCount)
        assertTrue(onScreen("C2") && onScreen("C3"))

        // C1, alone on the first grid page, is removed (its menu on that page, selection mode, an uninstall).
        compose.runOnUiThread { live.gridRemove("item:p0") }
        compose.waitForIdle()

        assertEquals(listOf(0, 0, 1), live.layout.gridItems.map { it.page })
        assertEquals(4, pagerState.pageCount)
        assertEquals(HomePages.pagerPageOf(0), pagerState.currentPage)
        assertTrue(onScreen("C2") && onScreen("C3"))
        compose.onNodeWithContentDescription(str(R.string.drawer_page, 3, 4)).assertExists()
        compose.onRoot().saveAs("compact_1_earlier_page_gone")
    }

    @Test
    fun thePageShowingRemoved_showsThePageThatTookItsPlace() {
        val live = LiveGridActions(
            listOf(
                GridItem("item:p0", c[0].key, 0, 0),
                GridItem("item:p1", c[1].key, 0, 0, page = 1),
                GridItem("item:p2", c[2].key, 0, 0, page = 2),
            ),
        )
        show(live, page = HomePages.pagerPageOf(1))
        compose.runOnUiThread { live.removeGridPage(1) }
        compose.waitForIdle()
        assertEquals(HomePages.pagerPageOf(1), pagerState.currentPage)
        assertTrue(onScreen("C3"))
        assertFalse(onScreen("C2"))
    }

    // ---- Drops that empty a page ----

    @Test
    fun theOnlyAppOfAPage_droppedOnTheNextPage_staysInSight() {
        val live = LiveGridActions(
            listOf(
                GridItem("item:alone", c[0].key, 1, 2),
                GridItem("item:next", c[20].key, 0, 0, page = 1),
                GridItem("item:last", c[21].key, 0, 0, page = 2),
            ),
        )
        show(live, page = HomePages.WIDGET_PAGE)
        pressAndHold(iconOf("C1"))
        moveFinger(Offset(rootWidth - 10f, iconOf("C1").y))
        hold(700)
        assertEquals(HomePages.pagerPageOf(1), pagerState.currentPage)
        moveFinger(whileLifted(gridPoint(2.5f, 3.5f)))
        assertEquals(Hover.Drop(DropSpot.Cell(2, 3, page = 1)), ui.dnd.hover)
        // In the very frame the drop lands, the pages already show where it went.
        dropAndCheck(HomePages.WIDGET_PAGE)

        // The first grid page emptied and went: both apps are on it now, and it's the one showing.
        assertEquals(
            listOf(GridItem("item:next", c[20].key, 0, 0), GridItem("item:last", c[21].key, 0, 0, page = 1), GridItem("item:alone", c[0].key, 2, 3)),
            live.layout.gridItems,
        )
        assertEquals(4, pagerState.pageCount)
        assertEquals(HomePages.WIDGET_PAGE, pagerState.currentPage)
        assertTrue(onScreen("C1") && onScreen("C21"))
        assertFalse(onScreen("C22"))
        compose.onRoot().saveAs("compact_2_drop_on_next_page")
    }

    @Test
    fun theOnlyAppOfAPage_droppedOnTheEmptyPageAfterTheLast_staysInSight() {
        val live = LiveGridActions(
            listOf(
                GridItem("item:alone", c[0].key, 1, 2),
                GridItem("item:next", c[20].key, 0, 0, page = 1),
            ),
        )
        show(live, page = HomePages.WIDGET_PAGE)
        pressAndHold(iconOf("C1"))
        moveFinger(Offset(rootWidth - 10f, iconOf("C1").y))
        hold(700)
        hold(700)
        // The empty page that shows after the last one while something is dragged.
        assertEquals(HomePages.pagerPageOf(2), pagerState.currentPage)
        moveFinger(whileLifted(gridPoint(1.5f, 1.5f)))
        assertEquals(Hover.Drop(DropSpot.Cell(1, 1, page = 2)), ui.dnd.hover)
        dropAndCheck(HomePages.pagerPageOf(1))

        assertEquals(listOf(GridItem("item:next", c[20].key, 0, 0), GridItem("item:alone", c[0].key, 1, 1, page = 1)), live.layout.gridItems)
        assertEquals(4, pagerState.pageCount)
        assertEquals(HomePages.pagerPageOf(1), pagerState.currentPage)
        assertTrue(onScreen("C1"))
        assertFalse(onScreen("C21"))
    }

    // ---- The dock and the Apps screen ----

    private fun showDrawerDrag(language: String? = null): LiveLayoutActions {
        val dock = Fixtures.dockApps.map { it.key }.toMutableList<String?>().apply { this[2] = null }
        val layout = WidgetFixtures.layout(PageItems).copy(dock = dock, drawerSort = DrawerSort.ALPHABETICAL)
        val live = LiveLayoutActions(layout = layout)
        show({ live.model }, live, page = HomePages.WIDGET_PAGE)
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
        // A3 in the Apps screen (alphabetical): a long press, then moving, takes it to Home.
        pressAndHold(iconOf("A3"))
        moveFinger(finger + Offset(0f, 80f))
        assertFalse(ui.drawer.isVisible)
        return live
    }

    @Test
    fun anAppsScreenApp_onADockApp_isRefusedWithAMessage_andTheDockAppStays() {
        val live = showDrawerDrag()
        moveFinger(iconOf("D2"))
        assertEquals(Hover.Refuse(R.string.dnd_dock_slot_taken), ui.dnd.hover)
        compose.onRoot().saveAs("compact_3_dock_slot_taken")
        release()
        settle()

        assertEquals("Drop it on an empty space in the dock.", ShadowToast.getTextOfLatestToast())
        assertTrue(live.moves.isEmpty())
        assertEquals(listOf(Fixtures.dockApps[0].key, Fixtures.dockApps[1].key, null, Fixtures.dockApps[3].key), live.layout.dock)
        assertNull(ui.dnd.session)
    }

    @Test
    fun anAppsScreenApp_goesIntoAnEmptyDockSlot() {
        val live = showDrawerDrag()
        val dockY = iconOf("D2").y
        // The third of four equal slots, empty: it shows while something is dragged.
        val slot2 = with(compose.density) { Offset((12.dp + 90.dp * 2.5f).toPx(), dockY) }
        moveFinger(slot2, steps = 20)
        assertEquals(Hover.Drop(DropSpot.Dock(2)), ui.dnd.hover)
        release()
        settle()
        assertEquals(Fixtures.ringA[2].key, live.layout.dock[2])
        // Added, not moved: still on its ring.
        assertTrue(Fixtures.ringA[2].key in live.rings.getValue(HomePages.rings[0].id).keys)
    }

    @Test
    @Config(qualifiers = "es-w384dp-h832dp-420dpi")
    fun theDockMessage_isInSpanish() {
        showDrawerDrag()
        moveFinger(iconOf("D1"))
        release()
        settle()
        assertEquals("Suéltala en un espacio libre del dock.", ShadowToast.getTextOfLatestToast())
    }

    // ---- Fingers (as DragAndDropTest) ----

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

    private fun hold(millis: Long) {
        compose.mainClock.advanceTimeBy(millis)
        compose.waitForIdle()
    }

    private fun release() {
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    /**
     * Lets go, and checks that while the dropped item flies to its cell the pages already show
     * pager page [showing] (where it went once the emptied page was dropped); then lets it land.
     */
    private fun dropAndCheck(showing: Int) {
        compose.mainClock.autoAdvance = false
        release()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertTrue(ui.dnd.isSettling)
        assertEquals(showing, pagerState.currentPage)
        compose.mainClock.autoAdvance = true
        settle()
        assertNull(ui.dnd.session)
    }

    /** Lets the dropped item land (and the drag end). */
    private fun settle() {
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
    }

    // ---- Where things are (root px) ----

    private val rootWidth: Float get() = compose.onRoot().fetchSemanticsNode().size.width.toFloat()

    /** Whether an item described as [label] shows on screen (pages off screen are composed too). */
    private fun onScreen(label: String): Boolean {
        val width = rootWidth
        return compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes()
            .any { !it.boundsInRoot.isEmpty && it.boundsInRoot.center.x in 0f..width }
    }

    private fun boundsOf(label: String): Rect {
        val width = rootWidth
        return compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().map { it.boundsInRoot }
            .single { !it.isEmpty && it.center.x in 0f..width }
    }

    /** The middle of the icon of the only on-screen item described as [label] (60 dp at the top of the item). */
    private fun iconOf(label: String): Offset = with(compose.density) {
        val b = boundsOf(label)
        Offset(b.center.x, b.top + 30.dp.toPx())
    }

    /** The point at grid position (x, y) of the grid page showing (cell corners at whole numbers). */
    private fun gridPoint(x: Float, y: Float): Offset = with(compose.density) {
        val cellW = (384.dp - 24.dp) / 4
        val pageTop = StatusBar + 4.dp
        val cellH = (832.dp - StatusBar - GestureBar - 32.dp - 104.dp - 8.dp) / 6
        Offset((12.dp + cellW * x).toPx(), (pageTop + cellH * y).toPx())
    }

    /** Where [p] on the pages shows while something from the home screen is lifted (they shrink below the bars). */
    private fun whileLifted(p: Offset): Offset = with(compose.density) {
        val top = StatusBar.toPx()
        val bottom = (832.dp - GestureBar - 32.dp - 104.dp).toPx()
        val scale = dragRoomScale(bottom - top, DragRoomClearance.toPx(), editProgress = 0f)
        val origin = Offset(rootWidth / 2f, bottom)
        origin + (p - origin) * scale
    }

    private fun str(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp

        /** A first grid page with room: two apps in its top row. */
        val PageItems = listOf(
            GridItem("item:app1", Fixtures.others[11].key, 0, 0),
            GridItem("item:app2", Fixtures.others[12].key, 1, 0),
        )
    }
}

/**
 * Home actions over a live grid layout, like HomeViewModel's (minus the disk): drops, removing an
 * item and removing a page apply the same pure functions, and [model] is rebuilt from the layout.
 */
private class LiveGridActions(gridItems: List<GridItem>) : RecordingActions() {
    var layout by mutableStateOf(Fixtures.layout(gridItems = gridItems))
    private val rings = mapOf(
        HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, Fixtures.ringA[0].key),
        HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, Fixtures.ringB[0].key),
    )

    val model: HomeModel
        get() = buildHomeModel(apps = Fixtures.allApps, saved = rings, layout = layout, settings = HomeSettings(), badges = emptyMap())

    private val ctx = LayoutMoves.Context(
        shown = Fixtures.allApps.mapTo(HashSet()) { it.key },
        columns = HomeSettings().gridColumns,
        rows = HomeSettings().gridRows,
        folderName = RuntimeEnvironment.getApplication().getString(R.string.drawer_new_folder),
    )

    override fun moveItem(ref: String, from: ItemSource, to: DropSpot): MoveResult =
        when (val result = LayoutMoves.plan(layout, rings, ref, from, to, ctx)) {
            is LayoutMoves.Result.Failed -> result.reason
            is LayoutMoves.Result.Moved -> {
                layout = result.layout
                MoveResult.MOVED
            }
        }

    override fun gridRemove(itemId: String) {
        layout = LayoutOps.gridRemove(layout, itemId)
    }

    override fun removeGridPage(gridPage: Int) {
        val removed = LayoutOps.removeGridPage(layout, gridPage)
        layout = removed.layout
        removed.widgetIds.forEach { calls += "widgetDelete:$it" }
    }
}
