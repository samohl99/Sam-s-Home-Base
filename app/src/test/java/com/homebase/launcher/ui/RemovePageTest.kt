package com.homebase.launcher.ui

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
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.R
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Edit mode's trash above each home grid page (One UI's "Remove page"), on the real home screen:
 * it shows only above grid pages, a page that looks empty (added with "+", left between others,
 * or holding only a hidden app) goes at once, and a page that shows something asks first and goes
 * only on "Remove". Screenshots: app/build/screenshots/remove_page_*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class RemovePageTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val host = FakeWidgetHost()
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope

    private val c = Fixtures.others

    /** C1 on the first grid page, C2 and C3 on the second, C4 on the third. */
    private val threePages = listOf(
        GridItem("item:p0", c[0].key, 0, 0),
        GridItem("item:p1a", c[1].key, 0, 0, page = 1),
        GridItem("item:p1b", c[2].key, 1, 0, page = 1),
        GridItem("item:p2", c[3].key, 0, 0, page = 2),
    )

    private fun show(live: LivePages, page: Int = 0) {
        compose.setContent {
            pagerState = rememberPagerState(initialPage = page, pageCount = { HomePages.pageCount(live.layout, ui) })
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWidgetHost provides host) {
                HomeScreenContent(
                    model = live.model,
                    ui = ui,
                    pagerState = pagerState,
                    actions = live,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = StatusBar, bottom = GestureBar),
                )
            }
        }
        compose.waitForIdle()
    }

    private fun editMode(on: Boolean) {
        compose.runOnUiThread { ui.editMode = on }
        compose.waitForIdle()
    }

    private fun turnTo(pagerPage: Int) {
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(pagerPage) } }
        compose.waitForIdle()
    }

    // ---- Where the trash shows ----

    @Test
    fun theTrash_showsAboveGridPagesOnly_andOnlyInEditMode() {
        val live = LivePages(threePages)
        show(live)
        compose.onAllNodesWithContentDescription(removePage).assertCountEquals(0)

        editMode(true)
        // One for each grid page (all pages are composed), none for the rings or the "+" page.
        compose.onAllNodesWithContentDescription(removePage).assertCountEquals(3)
        assertEquals(HomePages.pagerPageOf(3), pagerState.pageCount - 1) // "+" is the last page

        turnTo(0)
        assertEquals(0, trashesOnScreen().size)
        turnTo(1)
        assertEquals(0, trashesOnScreen().size)
        turnTo(HomePages.pagerPageOf(3))
        assertEquals(0, trashesOnScreen().size)

        turnTo(HomePages.pagerPageOf(1))
        val trash = trashesOnScreen().single()
        // In the space above the shrunken page, centred over it.
        val c2 = itemOnScreen("C2")
        assertTrue(trash.bottom <= c2.top)
        assertEquals(rootWidth / 2f, trash.center.x, 2f)
        compose.onRoot().saveAs("remove_page_1_trash")

        editMode(false)
        compose.onAllNodesWithContentDescription(removePage).assertCountEquals(0)
    }

    @Test
    fun noTrash_onTheOnlyGridPageWhileItsEmpty() {
        show(LivePages(emptyList()), page = HomePages.WIDGET_PAGE)
        editMode(true)
        // The first grid page always stays: a trash there would do nothing.
        compose.onAllNodesWithContentDescription(removePage).assertCountEquals(0)
    }

    @Test
    fun noTrash_onPagesWithItems_whileTheLayoutIsLocked() {
        val locked = LivePages(threePages, HomeSettings(lockLayout = true))
        show(locked, page = HomePages.WIDGET_PAGE)
        editMode(true)
        compose.onAllNodesWithContentDescription(removePage).assertCountEquals(0)
    }

    @Test
    fun theTrash_hidesWhileSomethingIsDragged() {
        show(LivePages(threePages), page = HomePages.pagerPageOf(1))
        editMode(true)
        assertEquals(1, trashesOnScreen().size)

        // A long press on C2, then moving the finger, picks it up.
        val c2 = itemOnScreen("C2")
        val at = Offset(c2.center.x, c2.top + c2.width / 4f)
        compose.onRoot().performTouchInput { down(at) }
        compose.mainClock.advanceTimeBy(700)
        compose.waitForIdle()
        compose.onRoot().performTouchInput { moveTo(at + Offset(0f, 80f)) }
        compose.waitForIdle()
        assertTrue(ui.dnd.isActive)
        compose.onAllNodesWithContentDescription(removePage).assertCountEquals(0)

        compose.runOnUiThread { ui.dnd.cancel() }
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(1, trashesOnScreen().size)
    }

    // ---- An empty page goes at once ----

    @Test
    fun anEmptyPageAddedWithPlus_goesAtOnce() {
        val live = LivePages(threePages.take(1))
        show(live, page = HomePages.WIDGET_PAGE)
        editMode(true)
        // "+" (the last page) adds an empty grid page after the first.
        turnTo(HomePages.pagerPageOf(1))
        compose.onNode(hasContentDescription(str(R.string.home_add_page)) and hasClickAction()).performClick()
        compose.waitForIdle()
        assertEquals(2, HomePages.gridPages(live.layout, ui))
        assertEquals(HomePages.pagerPageOf(1), pagerState.currentPage)

        trashOnScreen().performClick()
        compose.waitForIdle()

        // No question, nothing saved changes: the page just stops showing, and "+" is back in its place.
        compose.onAllNodesWithText(str(R.string.home_remove_page_title)).assertCountEquals(0)
        assertEquals(1, HomePages.gridPages(live.layout, ui))
        assertTrue(live.calls.none { it.startsWith("removeGridPage") })
        assertEquals(threePages.take(1), live.layout.gridItems)
        assertTrue(HomePages.showsAddPage(live.layout, ui))
        assertTrue(ui.editMode)
    }

    // ---- A page with something on it asks first ----

    @Test
    fun aPageWithItems_asksFirst_thenRemovesIt() {
        val live = LivePages(threePages)
        show(live)
        editMode(true)
        turnTo(HomePages.pagerPageOf(1))

        trashOnScreen().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.home_remove_page_title)).assertExists()
        compose.onNodeWithText(str(R.string.home_remove_page_message)).assertExists()
        assertTrue(live.calls.none { it.startsWith("removeGridPage") })
        assertEquals(threePages, live.layout.gridItems)
        compose.onRoot().saveAs("remove_page_2_dialog")

        compose.onNodeWithText(str(R.string.home_remove_page_confirm)).performClick()
        compose.waitForIdle()

        assertEquals(listOf("removeGridPage:1"), live.calls.filter { it.startsWith("removeGridPage") })
        // C2 and C3 went with their page; C4's page moved down into its place.
        assertEquals(listOf(threePages[0], threePages[3].copy(page = 1)), live.layout.gridItems)
        compose.onAllNodesWithText(str(R.string.home_remove_page_title)).assertCountEquals(0)
        assertTrue(ui.editMode)
        assertEquals(HomePages.pagerPageOf(1), pagerState.currentPage)
        assertTrue(isOnScreen("C4"))
        assertFalse(isOnScreen("C2"))
    }

    @Test
    fun cancel_keepsThePage() {
        val live = LivePages(threePages)
        show(live, page = HomePages.pagerPageOf(2))
        editMode(true)

        trashOnScreen().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.home_remove_page_cancel)).performClick()
        compose.waitForIdle()

        compose.onAllNodesWithText(str(R.string.home_remove_page_title)).assertCountEquals(0)
        assertTrue(live.calls.none { it.startsWith("removeGridPage") })
        assertEquals(threePages, live.layout.gridItems)
        assertTrue(ui.editMode)
        assertTrue(isOnScreen("C4"))
    }

    @Test
    fun leavingEditMode_closesTheQuestion_withoutRemoving() {
        val live = LivePages(threePages)
        show(live, page = HomePages.pagerPageOf(1))
        editMode(true)
        trashOnScreen().performClick()
        compose.waitForIdle()

        // Home pressed (closeAll) while it asks.
        compose.runOnUiThread { ui.closeAll(scope) }
        compose.waitForIdle()
        compose.onAllNodesWithText(str(R.string.home_remove_page_title)).assertCountEquals(0)
        editMode(true)
        compose.onAllNodesWithText(str(R.string.home_remove_page_title)).assertCountEquals(0)
        assertTrue(live.calls.none { it.startsWith("removeGridPage") })
    }

    @Test
    fun aPageWithAShownItemAndAHiddenOne_stillAsksFirst() {
        // C2 is hidden; C3 still shows on the middle page.
        val live = LivePages(threePages, HomeSettings(hiddenApps = setOf(c[1].key)))
        show(live, page = HomePages.pagerPageOf(1))
        editMode(true)
        assertFalse(isOnScreen("C2"))
        assertTrue(isOnScreen("C3"))

        trashOnScreen().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.home_remove_page_title)).assertExists()
        assertTrue(live.calls.none { it.startsWith("removeGridPage") })

        compose.onNodeWithText(str(R.string.home_remove_page_confirm)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("removeGridPage:1"), live.calls.filter { it.startsWith("removeGridPage") })
        assertEquals(listOf(threePages[0], threePages[3].copy(page = 1)), live.layout.gridItems)
    }

    @Test
    fun whileTheAppsLoad_aPageWithSavedApps_asksFirst() {
        // Nothing but widgets shows until the apps are listed: the saved apps still count.
        val live = LivePages(threePages, apps = null)
        show(live, page = HomePages.pagerPageOf(1))
        editMode(true)

        trashOnScreen().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.home_remove_page_title)).assertExists()
        assertTrue(live.calls.none { it.startsWith("removeGridPage") })
        assertEquals(threePages, live.layout.gridItems)
    }

    // ---- A page that looks empty goes at once ----

    @Test
    fun aPageHoldingOnlyAHiddenApp_looksEmpty_andItsTrashRemovesItWithoutAsking() {
        // C2 is the only item on the middle grid page, and it's hidden: the page shows the empty-page hint.
        val live = LivePages(listOf(threePages[0], threePages[1], threePages[3]), HomeSettings(hiddenApps = setOf(c[1].key)))
        show(live, page = HomePages.pagerPageOf(1))
        assertFalse(isOnScreen("C2"))
        assertTrue(isTextOnScreen(str(R.string.widgets_page_empty)))
        editMode(true)
        compose.onAllNodesWithContentDescription(removePage).assertCountEquals(3)
        compose.onRoot().saveAs("remove_page_3_hidden_only")

        trashOnScreen().performClick()
        compose.waitForIdle()

        // No "Remove page?" for a page that shows nothing: it goes, with the hidden app's spot.
        compose.onAllNodesWithText(str(R.string.home_remove_page_title)).assertCountEquals(0)
        assertEquals(listOf("removeGridPage:1"), live.calls.filter { it.startsWith("removeGridPage") })
        assertEquals(listOf(threePages[0], threePages[3].copy(page = 1)), live.layout.gridItems)
        assertTrue(ui.editMode)
        assertEquals(HomePages.pagerPageOf(1), pagerState.currentPage)
        assertTrue(isOnScreen("C4"))
    }

    @Test
    fun anEmptyPageLeftBetweenOthers_hasATrash_thatRemovesItAtOnce() {
        // C1 on the first grid page, nothing on the second, C4 on the third.
        val gap = listOf(threePages[0], threePages[3])
        val live = LivePages(gap)
        show(live, page = HomePages.pagerPageOf(1))
        editMode(true)
        assertTrue(isTextOnScreen(str(R.string.widgets_page_empty)))
        compose.onAllNodesWithContentDescription(removePage).assertCountEquals(3)
        assertEquals(1, trashesOnScreen().size)
        compose.onRoot().saveAs("remove_page_4_empty_middle")

        trashOnScreen().performClick()
        compose.waitForIdle()

        compose.onAllNodesWithText(str(R.string.home_remove_page_title)).assertCountEquals(0)
        assertEquals(listOf("removeGridPage:1"), live.calls.filter { it.startsWith("removeGridPage") })
        assertEquals(listOf(threePages[0], threePages[3].copy(page = 1)), live.layout.gridItems)
        assertEquals(2, HomePages.gridPages(live.layout, ui))
        assertTrue(isOnScreen("C4"))
        assertTrue(ui.editMode)
    }

    @Test
    fun noTrash_onAnEmptyPageLeftBetweenOthers_whileTheLayoutIsLocked() {
        val locked = LivePages(listOf(threePages[0], threePages[3]), HomeSettings(lockLayout = true))
        show(locked, page = HomePages.pagerPageOf(1))
        editMode(true)
        compose.onAllNodesWithContentDescription(removePage).assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "es-w384dp-h832dp-420dpi")
    fun inSpanish() {
        val live = LivePages(threePages)
        show(live, page = HomePages.pagerPageOf(1))
        editMode(true)
        compose.onAllNodesWithContentDescription("Eliminar página").assertCountEquals(3)
        trashOnScreen().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("¿Eliminar página?").assertExists()
        compose.onNodeWithText("Se eliminarán los elementos de esta página.").assertExists()
        compose.onNodeWithText("Cancelar").assertExists()
        compose.onNodeWithText("Eliminar").performClick()
        compose.waitForIdle()
        assertEquals(listOf("removeGridPage:1"), live.calls)
        assertNull(ui.sheet)
    }

    // ---- Helpers ----

    private val removePage: String get() = str(R.string.home_remove_page)

    private val rootWidth: Float get() = compose.onRoot().fetchSemanticsNode().size.width.toFloat()

    private fun trashesOnScreen(): List<Rect> {
        val width = rootWidth
        return compose.onAllNodesWithContentDescription(removePage).fetchSemanticsNodes()
            .map { it.boundsInRoot }
            .filter { !it.isEmpty && it.center.x in 0f..width }
    }

    /** The trash above the page showing. */
    private fun trashOnScreen(): SemanticsNodeInteraction {
        val width = rootWidth
        val nodes = compose.onAllNodesWithContentDescription(removePage)
        val index = nodes.fetchSemanticsNodes().indexOfFirst { !it.boundsInRoot.isEmpty && it.boundsInRoot.center.x in 0f..width }
        assertTrue("no trash on screen", index >= 0)
        return nodes[index]
    }

    private fun itemOnScreen(label: String): Rect {
        val width = rootWidth
        return compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().map { it.boundsInRoot }
            .single { !it.isEmpty && it.center.x in 0f..width }
    }

    private fun isOnScreen(label: String): Boolean {
        val width = rootWidth
        return compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes()
            .any { !it.boundsInRoot.isEmpty && it.boundsInRoot.center.x in 0f..width }
    }

    /** Whether [text] shows on the page showing (pages beside it are composed too). */
    private fun isTextOnScreen(text: String): Boolean {
        val width = rootWidth
        return compose.onAllNodesWithText(text).fetchSemanticsNodes()
            .any { !it.boundsInRoot.isEmpty && it.boundsInRoot.center.x in 0f..width }
    }

    private fun str(id: Int): String = RuntimeEnvironment.getApplication().getString(id)

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
    }
}

/**
 * Home actions over a live grid layout, like HomeViewModel's: removing a page applies the same
 * pure function ([LayoutOps.removeGridPage]) and [model] is rebuilt from the layout.
 */
private class LivePages(
    gridItems: List<GridItem>,
    private val settings: HomeSettings = HomeSettings(),
    /** The installed apps; null while they're still loading. */
    private val apps: List<AppEntry>? = Fixtures.allApps,
) : RecordingActions() {
    var layout by mutableStateOf(Fixtures.layout(gridItems = gridItems))

    private val rings = mapOf(
        HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, Fixtures.ringA[0].key),
        HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, Fixtures.ringB[0].key),
    )

    val model: HomeModel
        get() = buildHomeModel(apps = apps, saved = rings, layout = layout, settings = settings, badges = emptyMap())

    override fun removeGridPage(gridPage: Int) {
        calls += "removeGridPage:$gridPage"
        if (settings.lockLayout) return
        layout = LayoutOps.removeGridPage(layout, gridPage).layout
    }
}
