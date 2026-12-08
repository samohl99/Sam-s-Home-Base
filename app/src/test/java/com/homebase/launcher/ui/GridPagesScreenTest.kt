package com.homebase.launcher.ui

import android.appwidget.AppWidgetProviderInfo
import android.os.Looper
import android.os.UserHandle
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.R
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.dnd.DragBarHeight
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.MoveResult
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
import com.homebase.launcher.widgets.WidgetPlacement
import java.time.Duration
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * Several grid pages on the real home screen: the pager grows when Home is full, edit mode's "+"
 * page, drag and drop onto the second grid page, and a widget that finished adding being shown
 * where it landed (out of edit mode), only once the saved layout is loaded.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class GridPagesScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val host = FakeWidgetHost()
    private lateinit var actions: LivePagesActions
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private var finger = Offset.Zero

    private val c = Fixtures.others

    /** Grid page [page] with every cell taken by an app (the second ring's and C1 to C12). */
    private fun fullPage(page: Int): List<GridItem> {
        val apps = Fixtures.ringB + c.take(12)
        return (0 until 6).flatMap { y -> (0 until 4).map { x -> GridItem("item:$page:$x,$y", apps[y * 4 + x].key, x, y, page = page) } }
    }

    /** Whether an item described as [label] shows on screen (pages off screen are composed too). */
    private fun onScreen(label: String): Boolean {
        val width = rootWidth
        return compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().any { !it.boundsInRoot.isEmpty && it.boundsInRoot.center.x in 0f..width }
    }

    private fun show(actions: LivePagesActions, page: Int = 0) {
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

    // ---- The pager grows ----

    @Test
    fun addToHome_onAFullPage_addsAPage_andThePagerGrows() {
        show(LivePagesActions(Fixtures.layout(gridItems = fullPage(0))))
        assertEquals(3, pagerState.pageCount)
        val app = c[20]
        compose.runOnUiThread { ui.popup = AppPopupRequest(app, Rect(200f, 600f, 358f, 758f), ItemSource.Drawer) }
        compose.waitForIdle()
        compose.onNodeWithText("Add to Home").performClick()
        compose.waitForIdle()

        assertNull(ShadowToast.getTextOfLatestToast()) // no "no space" any more
        assertEquals(GridItem("item:new0", app.key, 0, 0, page = 1), actions.layout.gridItems.last())
        assertEquals(4, pagerState.pageCount)
        // The new page shows it.
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(3) } }
        compose.waitForIdle()
        assertTrue(onScreen(app.label))
        compose.onNodeWithContentDescription(str(R.string.drawer_page, 4, 4)).assertExists()
    }

    // ---- Edit mode's "+" page ----

    @Test
    fun editMode_plusPageAddsAnEmptyPage_thatGoesWhenEditModeEnds() {
        show(LivePagesActions(Fixtures.layout(gridItems = DragPage)), page = HomePages.WIDGET_PAGE)
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        assertEquals(4, pagerState.pageCount)
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(3) } }
        compose.waitForIdle()
        compose.onRoot().saveAs("pages_1_add_page")

        compose.onNode(addPageButton("Add page")).performClick()
        compose.waitForIdle()
        // Still in edit mode, on the new empty page; no "+" after an empty page.
        assertTrue(ui.editMode)
        assertEquals(2, HomePages.gridPages(actions.model.layout, ui))
        assertEquals(4, pagerState.pageCount)
        assertEquals(3, pagerState.currentPage)
        assertTrue(compose.onAllNodes(addPageButton("Add page")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription(str(R.string.drawer_page, 4, 4)).assertExists()
        assertEquals(DragPage, actions.layout.gridItems) // nothing saved for an empty page

        compose.runOnUiThread { ui.editMode = false }
        compose.waitForIdle()
        assertEquals(3, pagerState.pageCount)
        assertEquals(HomePages.WIDGET_PAGE, pagerState.currentPage)
    }

    @Test
    @Config(qualifiers = "es")
    fun plusPage_inSpanish() {
        show(LivePagesActions(Fixtures.layout(gridItems = DragPage)), page = HomePages.WIDGET_PAGE)
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodes(addPageButton("Añadir página")).fetchSemanticsNodes().size)
    }

    // ---- Drag and drop onto the second grid page ----

    @Test
    fun anAppDraggedToTheNextPage_dropsOnACellThere() {
        val page1 = listOf(GridItem("item:p1", c[20].key, 0, 0, page = 1))
        show(LivePagesActions(Fixtures.layout(gridItems = DragPage + page1)), page = HomePages.WIDGET_PAGE)
        val app = c[11] // at (0,2) of the first grid page
        pressAndHold(iconOf(app.label))
        moveFinger(Offset(rootWidth - 10f, iconOf(app.label).y))
        hold(700)
        assertEquals(3, pagerState.currentPage)

        moveFinger(whileLifted(gridPoint(2.5f, 3.5f)))
        assertEquals(Hover.Drop(DropSpot.Cell(2, 3, page = 1)), ui.dnd.hover)
        // C21, in the first row there, shows below the Remove bar.
        assertTrue(boundsOf("C21").top >= barBottom)
        compose.onRoot().saveAs("pages_2_drop_on_second_page")
        release()

        val moved = actions.layout.gridItems.single { it.ref == app.key }
        assertEquals(Triple(2, 3, 1), Triple(moved.x, moved.y, moved.page))
        assertEquals(listOf(app.key to DropSpot.Cell(2, 3, page = 1)), actions.moves)
        assertEquals(3, pagerState.currentPage)
    }

    @Test
    fun aCellOnTheSecondPage_isFreeEvenWhenTakenOnTheFirst() {
        // (0,0) is the clock's on the first page; on the second it's free.
        val page1 = listOf(GridItem("item:p1", c[20].key, 3, 5, page = 1))
        show(LivePagesActions(Fixtures.layout(gridItems = DragPage + page1)), page = 3)
        val app = c[20]
        pressAndHold(iconOf(app.label))
        // The middle of the first cell, as it shows below the Remove bar while the app is lifted.
        val target = whileLifted(gridPoint(0.5f, 0.5f))
        assertTrue(target.y > barBottom)
        moveFinger(target)
        assertEquals(Hover.Drop(DropSpot.Cell(0, 0, page = 1)), ui.dnd.hover)
        release()
        assertEquals(GridItem("item:p1", app.key, 0, 0, page = 1), actions.layout.gridItems.single { it.id == "item:p1" })
    }

    @Test
    fun anAppDroppedOnTheFirstRowOfTheSecondPage_makesAFolder_withWhatShowsThere() {
        // C21 in the first row of the second grid page: while an app is lifted it shows below the
        // Remove bar, not under it, and dropping on it (where it shows) makes a folder.
        val page1 = listOf(GridItem("item:p1", c[20].key, 0, 0, page = 1))
        show(LivePagesActions(Fixtures.layout(gridItems = DragPage + page1)), page = HomePages.WIDGET_PAGE)
        val app = c[11] // at (0,2) of the first grid page
        pressAndHold(iconOf(app.label))
        moveFinger(Offset(rootWidth - 10f, iconOf(app.label).y))
        hold(700)
        assertEquals(3, pagerState.currentPage)

        val c21 = boundsOf("C21")
        assertTrue("C21 at ${c21.top}, the bar ends at $barBottom", c21.top >= barBottom)
        moveFinger(iconOf("C21"))
        assertEquals(Hover.Drop(DropSpot.Cell(0, 0, page = 1), merge = true), ui.dnd.hover)
        compose.onRoot().saveAs("pages_3_folder_on_second_page")
        release()

        val folderId = actions.layout.gridItems.single { it.id == "item:p1" }.ref
        assertEquals(listOf(c[20].key, app.key), actions.layout.folders.getValue(folderId).keys)
        assertTrue(actions.layout.gridItems.none { it.ref == app.key })
        // The pages are back to full size: C21's folder is where C21 was, under where the bar was.
        compose.waitForIdle()
        assertTrue(boundsOf(str(R.string.drawer_new_folder), substring = true).top < barBottom)
    }

    // ---- A widget that finished adding (F04) ----

    @Test
    fun aWidgetAddedOnThePlusPage_getsItsFullSizeThere() {
        // Only a 4 x 3 area is left on the first page (rows 3 to 5): the 4 x 4 calendar would
        // shrink to 4 x 3 there, but it's for the empty page "+" just added.
        show(LivePagesActions(Fixtures.layout(gridItems = DragPage)), page = HomePages.WIDGET_PAGE)
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(3) } }
        compose.waitForIdle()
        compose.onNode(addPageButton("Add page")).performClick()
        compose.waitForIdle()
        assertEquals(3, pagerState.currentPage)

        compose.onNodeWithText(str(R.string.edit_widgets)).performClick()
        compose.waitForIdle()
        assertEquals(SheetRequest.Widgets(WidgetTarget.PAGE, gridPage = 1), ui.sheet)
        compose.onNodeWithText("Calendario").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Calendario mensual").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.widgets_add)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("test.Month:PAGE:4x4"), actions.added)

        // Bound (and set up): it's placed on the new page at that size, and shown there.
        compose.runOnUiThread { host.placementFlow.value = listOf(WidgetPlacement(306, WidgetTarget.PAGE, 4, 4)) }
        compose.waitForIdle()
        assertEquals(GridItem("item:new0", Refs.widget(306), 0, 0, 4, 4, page = 1), actions.layout.gridItems.last())
        assertFalse(ui.editMode)
        assertEquals(3, pagerState.currentPage)
        assertEquals(4, pagerState.pageCount)
    }

    @Test
    fun aPlacedWidget_leavesEditMode_andTurnsToThePageItLandedOn() {
        show(LivePagesActions(Fixtures.layout(gridItems = fullPage(0))), page = 0)
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()

        compose.runOnUiThread { host.placementFlow.value = listOf(WidgetPlacement(301, WidgetTarget.PAGE, 2, 2)) }
        compose.waitForIdle()

        val placed = actions.layout.gridItems.single { it.ref == Refs.widget(301) }
        assertEquals(1, placed.page) // the first page is full
        assertFalse(ui.editMode)
        assertEquals(HomePages.pagerPageOf(1), pagerState.currentPage)
        assertTrue(host.placementFlow.value.isEmpty())
    }

    @Test
    fun aPlacedWidget_closesTheAppsScreen_andShowsTheFirstPageWithRoom() {
        show(LivePagesActions(Fixtures.layout(gridItems = DragPage)), page = 1)
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
        assertTrue(ui.drawer.isVisible)

        compose.runOnUiThread { host.placementFlow.value = listOf(WidgetPlacement(302, WidgetTarget.PAGE, 2, 1)) }
        compose.waitForIdle()

        assertEquals(0, actions.layout.gridItems.single { it.ref == Refs.widget(302) }.page)
        assertFalse(ui.drawer.isVisible)
        assertEquals(HomePages.WIDGET_PAGE, pagerState.currentPage)
    }

    @Test
    fun theWidgetPickersPage_isTriedFirst() {
        // Edit mode's Widgets button on the second grid page: the widget goes there.
        val page1 = listOf(GridItem("item:p1", c[20].key, 0, 0, page = 1))
        show(LivePagesActions(Fixtures.layout(gridItems = DragPage + page1)), page = 3)
        compose.runOnUiThread {
            ui.pendingWidgetPage = 1
            host.placementFlow.value = listOf(WidgetPlacement(303, WidgetTarget.PAGE, 2, 2))
        }
        compose.waitForIdle()
        assertEquals(GridItem("item:new0", Refs.widget(303), 1, 0, 2, 2, page = 1), actions.layout.gridItems.last())
        assertNull(ui.pendingWidgetPage)
        assertEquals(3, pagerState.currentPage)
    }

    // ---- Only once the layout is loaded (F08) ----

    @Test
    fun aPlacementQueuedWhileLoading_waitsUntilTheLayoutIsReady() {
        // As after the launcher was killed during a widget's setup: the placement is there before
        // the saved layout and the apps are.
        val live = LivePagesActions(HomeLayout(), loading = true)
        show(live, page = HomePages.WIDGET_PAGE)
        compose.runOnUiThread { host.placementFlow.value = listOf(WidgetPlacement(304, WidgetTarget.PAGE, 4, 2)) }
        compose.waitForIdle()
        assertTrue(live.calls.none { it.startsWith("gridAdd") })
        assertEquals(1, host.placementFlow.value.size)

        // Loaded: the clock takes (0,0) to (3,1), so the widget goes below it, not over it.
        compose.runOnUiThread {
            live.layout = Fixtures.layout(gridItems = DragPage)
            live.loading = false
        }
        compose.waitForIdle()
        assertEquals(1, live.calls.count { it.startsWith("gridAdd") })
        val placed = actions.layout.gridItems.single { it.ref == Refs.widget(304) }
        assertTrue(DragPage.none { it.overlaps(placed.x, placed.y, placed.spanX, placed.spanY) })
        assertTrue(host.placementFlow.value.isEmpty())
    }

    @Test
    fun aHiddenAppsCell_isNotGivenToANewWidget() {
        // A hidden app at the top left of an otherwise empty page.
        val hidden = c[5]
        val live = LivePagesActions(
            Fixtures.layout(gridItems = listOf(GridItem("item:hidden", hidden.key, 0, 0))),
            settings = HomeSettings(hiddenApps = setOf(hidden.key)),
        )
        show(live, page = HomePages.WIDGET_PAGE)
        compose.runOnUiThread { host.placementFlow.value = listOf(WidgetPlacement(305, WidgetTarget.PAGE, 4, 2)) }
        compose.waitForIdle()
        assertEquals(GridItem("item:new0", Refs.widget(305), 0, 1, 4, 2), live.layout.gridItems.last())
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

    /** The "+" page's button (the page dots say "Add page" too while it shows). */
    private fun addPageButton(label: String): SemanticsMatcher =
        hasContentDescription(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private val rootWidth: Float get() = compose.onRoot().fetchSemanticsNode().size.width.toFloat()

    /** The bounds of the only on-screen item described as [label] (pages off screen are composed too). */
    private fun boundsOf(label: String, substring: Boolean = false): Rect {
        val width = rootWidth
        return compose.onAllNodesWithContentDescription(label, substring = substring).fetchSemanticsNodes().map { it.boundsInRoot }
            .single { !it.isEmpty && it.center.x in 0f..width }
    }

    /** The middle of the icon of the only on-screen item described as [label] (60 dp at the top of the item). */
    private fun iconOf(label: String): Offset = with(compose.density) {
        val b = boundsOf(label)
        Offset(b.center.x, b.top + 30.dp.toPx())
    }

    /** The bottom of drag and drop's bars (DragLayer): the status bar, then the bars' strip. */
    private val barBottom: Float get() = with(compose.density) { (StatusBar + DragBarHeight).toPx() }

    /** The point at grid position (x, y) of the grid page showing (cell corners at whole numbers). */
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

    private fun str(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp

        /** A first grid page with room: a clock across the top, two apps below it. */
        val DragPage = listOf(
            GridItem("item:clock", Refs.widget(WidgetFixtures.CLOCK), 0, 0, 4, 2),
            GridItem("item:app1", Fixtures.others[11].key, 0, 2),
            GridItem("item:app2", Fixtures.others[12].key, 1, 2),
        )
    }
}

/**
 * Home actions over a live layout, like HomeViewModel's (minus the disk): grid adds and drag and
 * drop apply the same pure functions, and [model] is rebuilt from the layout. [loading] stands for
 * the apps and the saved layout not being loaded yet.
 */
private class LivePagesActions(
    layout: HomeLayout,
    loading: Boolean = false,
    settings: HomeSettings = HomeSettings(),
) : RecordingActions() {
    var layout by mutableStateOf(layout)
    var loading by mutableStateOf(loading)
    private val settings = settings
    private val rings = mapOf(
        HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, Fixtures.ringA[0].key),
        HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, Fixtures.ringB[0].key),
    )
    val moves = mutableListOf<Pair<String, DropSpot>>()
    /** Widgets the picker asked to add: "class:target:WxH". */
    val added = mutableListOf<String>()
    private var nextId = 0

    val model: HomeModel
        get() = buildHomeModel(
            apps = if (loading) null else Fixtures.allApps,
            saved = rings,
            layout = layout,
            settings = settings,
            badges = emptyMap(),
        ).copy(loading = loading)

    private val ctx: LayoutMoves.Context
        get() = LayoutMoves.Context(
            shown = Fixtures.allApps.filter { it.key !in settings.hiddenApps }.mapTo(HashSet()) { it.key },
            columns = settings.gridColumns,
            rows = settings.gridRows,
            folderName = RuntimeEnvironment.getApplication().getString(R.string.drawer_new_folder),
        )

    override fun gridAdd(ref: String, spanX: Int, spanY: Int, page: Int?): Int? {
        calls += "gridAdd:$ref:${spanX}x$spanY:$page"
        val id = { "item:new${nextId++}" }
        val placed = page?.let { LayoutOps.placeOnPage(layout, ref, spanX, spanY, it, ctx, id) }
            ?: LayoutOps.placeInFirstFreeCell(layout, ref, spanX, spanY, ctx, id)
            ?: return null
        layout = placed.layout
        return placed.item.page
    }

    override fun moveItem(ref: String, from: ItemSource, to: DropSpot): MoveResult =
        when (val result = LayoutMoves.plan(layout, rings, ref, from, to, ctx)) {
            is LayoutMoves.Result.Failed -> result.reason
            is LayoutMoves.Result.Moved -> {
                moves += ref to to
                layout = result.layout
                MoveResult.MOVED
            }
        }

    override fun widgetDelete(appWidgetId: Int) {
        calls += "widgetDelete:$appWidgetId"
    }

    override fun widgetAdd(provider: AppWidgetProviderInfo, user: UserHandle, target: WidgetTarget, spanX: Int, spanY: Int) {
        added += "${provider.provider.className}:$target:${spanX}x$spanY"
    }
}
