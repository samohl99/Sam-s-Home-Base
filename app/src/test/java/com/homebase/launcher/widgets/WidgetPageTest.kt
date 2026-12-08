package com.homebase.launcher.widgets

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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.Refs
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetMenuRequest
import com.homebase.launcher.ui.WidgetTarget
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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
 * The widget page (page 3), page 1's widget slot and the widget menu, inside the real home screen
 * on an S26+-sized screen, with fake widgets (plain views inside real LauncherAppWidgetHostViews).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class WidgetPageTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private val ui = HomeUiState()
    private val actions = WidgetRecordingActions()
    private val host = FakeWidgetHost()
    private var model by mutableStateOf(HomeModel())

    private fun show(layout: HomeLayout = WidgetFixtures.layout(), settings: HomeSettings = HomeSettings(), page: Int = HomePages.WIDGET_PAGE) {
        model = Fixtures.model(layout = layout, settings = settings)
        compose.setContent {
            pagerState = rememberPagerState(initialPage = page, pageCount = { HomePages.pageCount(model.layout, ui) })
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWidgetHost provides host) {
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
        }
        compose.waitForIdle()
    }

    /**
     * The point at grid position (x, y) of page 3 (cell corners at whole numbers), in screen px:
     * from the cells the real grid measured (host.cells) and its padding inside the page.
     */
    private fun gridPoint(x: Float, y: Float): Offset = with(compose.density) {
        val cells = checkNotNull(host.cells) { "page 3 isn't laid out" }
        val left = WidgetGrid.PagePaddingX
        val top = StatusBar + WidgetGrid.PagePaddingTop
        Offset((left + (cells.cellWidthDp * x).dp).toPx(), (top + (cells.cellHeightDp * y).dp).toPx())
    }

    /** Long press driving both clocks: Compose's (home gestures) and the main looper's (the widget view's). */
    private fun longPressAt(position: Offset) {
        compose.onRoot().performTouchInput { down(position) }
        compose.mainClock.advanceTimeBy(700)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        compose.waitForIdle()
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    @Test
    fun screenshots() {
        show()
        compose.onRoot().saveAs("widgets_1_page3")
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        compose.onRoot().saveAs("widgets_2_page3_edit_mode")
        compose.runOnUiThread { ui.editMode = false }
        compose.waitForIdle()
        longPressAt(gridPoint(2f, 1f))
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        compose.onRoot().saveAs("widgets_3_widget_menu")
    }

    @Test
    fun screenshots_emptyPageAndSlot() {
        show(layout = Fixtures.layout(), page = 0)
        compose.onRoot().saveAs("widgets_4_page1_empty_slot")
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(HomePages.WIDGET_PAGE) } }
        compose.waitForIdle()
        compose.onRoot().saveAs("widgets_5_page3_empty")
    }

    @Test
    fun screenshot_slotWithWidget() {
        show(layout = WidgetFixtures.layout(slotWidgetId = WidgetFixtures.SLOT_WIDGET), page = 0)
        compose.onRoot().saveAs("widgets_6_page1_slot_widget")
    }

    @Test
    fun page3_showsAppsFoldersAndWidgetsAtTheirCells() {
        show()
        compose.onNodeWithContentDescription("C12").assertIsDisplayed()
        compose.onNodeWithContentDescription("C13").assertIsDisplayed()
        compose.onNodeWithContentDescription("C14").assertIsDisplayed()
        compose.onNodeWithContentDescription("Social").assertIsDisplayed()
        // Each widget got its view, sized to its cells minus the insets.
        val clock = host.viewOf(WidgetFixtures.CLOCK)!!
        assertEquals(((384 - 24) - 16) * TEST_DENSITY, clock.width.toFloat(), 3f)
        val weather = host.viewOf(WidgetFixtures.WEATHER)!!
        assertEquals(((384 - 24) / 2 - 16) * TEST_DENSITY, weather.width.toFloat(), 3f)
        assertTrue(weather.height > 0)
        // The page told the host its cell size (for the picker's spans).
        assertEquals(90f, host.cells!!.cellWidthDp, 0.5f)
        assertEquals(4, host.cells!!.columns)
    }

    @Test
    fun tapApp_launches_longPressOpensAppMenuFromGrid() {
        show()
        compose.onNodeWithContentDescription("C12").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(listOf("C12"), actions.launched)
        compose.onNodeWithContentDescription("C12").performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertEquals(ItemSource.Grid("item:app1"), ui.popup?.source)
        assertFalse(ui.editMode)
    }

    @Test
    fun tapFolder_opensIt() {
        show()
        compose.onNodeWithContentDescription("Social").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(WidgetFixtures.gridFolder.id, ui.folder?.folderId)
        assertEquals(ItemSource.Grid("item:folder"), ui.folder?.source)
    }

    @Test
    fun longPressOnWidget_opensWidgetMenu_notEditMode() {
        show()
        longPressAt(gridPoint(2f, 1f))
        assertFalse(ui.editMode)
        val menu = ui.widgetMenu
        assertNotNull(menu)
        assertEquals("item:clock", menu!!.itemId)
        assertEquals(WidgetFixtures.CLOCK, menu.appWidgetId)
        // Anchored to the widget's 4 x 2 cells.
        assertEquals(360 * TEST_DENSITY, menu.anchor.width, 4f)
    }

    @Test
    fun longPressOnEmptyCell_stillOpensEditMode() {
        show(layout = WidgetFixtures.layout(items = WidgetFixtures.pageItems.filter { it.y < 2 }))
        longPressAt(gridPoint(2f, 4f))
        assertTrue(ui.editMode)
        assertNull(ui.widgetMenu)
    }

    @Test
    fun swipeUpOnWidget_opensDrawer() {
        show()
        compose.onRoot().performTouchInput {
            val start = gridPoint(1f, 4f) // weather
            swipe(start, start - Offset(0f, 160.dp.toPx()), durationMillis = 150)
        }
        compose.waitForIdle()
        assertTrue(ui.drawer.isOpen)
    }

    @Test
    fun swipeUpOnListWidget_scrollsIt_doesNotOpenDrawer() {
        show()
        assertTrue(host.viewOf(WidgetFixtures.NOTES)!!.isScrollable)
        assertFalse(host.viewOf(WidgetFixtures.WEATHER)!!.isScrollable)
        compose.onRoot().performTouchInput {
            val start = gridPoint(3f, 4.4f) // notes list
            swipe(start, start - Offset(0f, 120.dp.toPx()), durationMillis = 300)
        }
        compose.waitForIdle()
        assertFalse(ui.drawer.isVisible)
    }

    @Test
    fun emptyPage_hintOpensPicker() {
        show(layout = Fixtures.layout())
        compose.onNodeWithText("Touch and hold an empty space to add widgets").assertIsDisplayed().performClick()
        compose.waitForIdle()
        // The picker now knows which grid page asked (F10): the first one here.
        assertEquals(SheetRequest.Widgets(WidgetTarget.PAGE, gridPage = 0), ui.sheet)
    }

    @Test
    fun emptySlot_tapOpensPickerForTheSlot() {
        show(layout = Fixtures.layout(), page = 0)
        compose.onNodeWithText("Add widget").performClick()
        compose.waitForIdle()
        assertEquals(SheetRequest.Widgets(WidgetTarget.SLOT), ui.sheet)
    }

    @Test
    fun finishedAdds_arePlacedOnPageAndSlot() {
        show(layout = WidgetFixtures.layout(slotWidgetId = WidgetFixtures.SLOT_WIDGET))
        compose.runOnUiThread {
            host.placementFlow.value = listOf(
                WidgetPlacement(201, WidgetTarget.PAGE, 2, 2),
                WidgetPlacement(202, WidgetTarget.SLOT, 4, 1),
            )
        }
        compose.waitForIdle()
        assertTrue(actions.calls.contains("gridAdd:${Refs.widget(201)}:2x2"))
        assertTrue(actions.calls.contains("setSlotWidget:202"))
        assertTrue(actions.calls.contains("widgetDelete:${WidgetFixtures.SLOT_WIDGET}")) // replaced
        assertTrue(host.placementFlow.value.isEmpty())
    }

    @Test
    fun placementWithoutRoom_freesTheWidget() {
        actions.gridAddResult = false
        show()
        compose.runOnUiThread { host.placementFlow.value = listOf(WidgetPlacement(203, WidgetTarget.PAGE, 4, 4)) }
        compose.waitForIdle()
        assertTrue(actions.calls.contains("widgetDelete:203"))
    }

    @Test
    fun uninstalledWidgets_leaveThePageAndSlot() {
        show(layout = WidgetFixtures.layout(slotWidgetId = WidgetFixtures.SLOT_WIDGET))
        compose.runOnUiThread {
            host.gone = setOf(WidgetFixtures.WEATHER, WidgetFixtures.SLOT_WIDGET)
            host.changeFlow.value++
        }
        compose.waitForIdle()
        assertTrue(actions.calls.contains("gridRemove:item:weather"))
        assertTrue(actions.calls.contains("setSlotWidget:null"))
        assertFalse(actions.calls.contains("gridRemove:item:clock"))
        // Unused ids were checked against everything the layout uses.
        assertTrue(host.unusedChecks.first().containsAll(listOf(WidgetFixtures.CLOCK, WidgetFixtures.SLOT_WIDGET)))
    }

    @Test
    fun widgetMenu_remove_settings_appInfo() {
        show()
        compose.runOnUiThread { ui.widgetMenu = WidgetMenuRequest("item:clock", WidgetFixtures.CLOCK, clockAnchor()) }
        compose.waitForIdle()
        compose.onNodeWithText("Widget settings").assertIsDisplayed()
        compose.onNodeWithText("App info").performClick()
        compose.waitForIdle()
        assertTrue(actions.calls.contains("appInfo:${WidgetFixtures.clockApp.label}"))
        assertNull(ui.widgetMenu)

        compose.runOnUiThread { ui.widgetMenu = WidgetMenuRequest("item:clock", WidgetFixtures.CLOCK, clockAnchor()) }
        compose.waitForIdle()
        compose.onNodeWithText("Widget settings").performClick()
        compose.waitForIdle()
        assertTrue(actions.calls.contains("widgetReconfigure:${WidgetFixtures.CLOCK}"))

        compose.runOnUiThread { ui.widgetMenu = WidgetMenuRequest("item:clock", WidgetFixtures.CLOCK, clockAnchor()) }
        compose.waitForIdle()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertTrue(actions.calls.contains("gridRemove:item:clock"))
        assertTrue(actions.calls.contains("widgetDelete:${WidgetFixtures.CLOCK}"))
    }

    @Test
    fun slotWidgetMenu_removeEmptiesSlot() {
        show(layout = WidgetFixtures.layout(slotWidgetId = WidgetFixtures.SLOT_WIDGET), page = 0)
        compose.runOnUiThread { ui.widgetMenu = WidgetMenuRequest(null, WidgetFixtures.SLOT_WIDGET, androidx.compose.ui.geometry.Rect(60f, 200f, 940f, 390f)) }
        compose.waitForIdle()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertTrue(actions.calls.contains("setSlotWidget:null"))
        assertTrue(actions.calls.contains("widgetDelete:${WidgetFixtures.SLOT_WIDGET}"))
    }

    @Test
    fun lockedLayout_noRemoveNoResize() {
        show(settings = HomeSettings(lockLayout = true))
        compose.runOnUiThread { ui.widgetMenu = WidgetMenuRequest("item:clock", WidgetFixtures.CLOCK, clockAnchor()) }
        compose.waitForIdle()
        compose.onNodeWithText("Remove").assertDoesNotExist()
        compose.onNodeWithContentDescription("Resize widget").assertDoesNotExist()
        compose.onNodeWithText("App info").assertIsDisplayed()
    }

    @Test
    fun resizeHandle_snapsToCells() {
        // Room under the clock: drop the apps row.
        show(layout = WidgetFixtures.layout(items = WidgetFixtures.pageItems.filter { it.y != 2 }))
        compose.runOnUiThread { ui.widgetMenu = WidgetMenuRequest("item:clock", WidgetFixtures.CLOCK, clockAnchor()) }
        compose.waitForIdle()
        // Shrink from the right by two cells: 4 x 2 -> 2 x 2.
        val handles = compose.onAllNodesWithContentDescriptionCompat("Resize widget")
        handles[1].performTouchInput { swipe(center, center - Offset(180.dp.toPx(), 0f), durationMillis = 300) }
        compose.waitForIdle()
        assertTrue(actions.calls.toString(), actions.calls.contains("gridResize:item:clock:2x2"))
    }

    private fun clockAnchor() = with(compose.density) {
        val c0 = gridPoint(0f, 0f)
        val c1 = gridPoint(4f, 2f)
        androidx.compose.ui.geometry.Rect(c0.x, c0.y, c1.x, c1.y)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithContentDescriptionCompat(label: String) =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(label)).fetchSemanticsNodes().indices.map { i ->
            onAllNodes(androidx.compose.ui.test.hasContentDescription(label))[i]
        }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
    }
}
