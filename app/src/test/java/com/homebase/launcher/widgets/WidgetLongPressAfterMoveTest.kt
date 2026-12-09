package com.homebase.launcher.widgets

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.R
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A widget keeps its long press (its menu) after it moves to another place on the home screen.
 * Each widget has one view, shared by whichever place shows it: when a page is removed, or an
 * empty page closes up, the widgets on the pages after it move one page down, and the new place
 * takes the view before the old place lets go of it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class WidgetLongPressAfterMoveTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val actions = WidgetRecordingActions()
    private val host = FakeWidgetHost()
    private var model by mutableStateOf(HomeModel())

    private val clock = WidgetFixtures.pageItems.first { it.id == "item:clock" }

    /** Long press driving both clocks: Compose's (home gestures) and the main looper's (the widget view's). */
    private fun longPressAt(position: Offset) {
        compose.onRoot().performTouchInput { down(position) }
        compose.mainClock.advanceTimeBy(700)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        compose.waitForIdle()
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    /** Which place's menu opened, and where. */
    private val pressed = mutableListOf<Pair<String, Rect>>()

    /** The clock in one place and then (once [moved]) in another, as when its page moves. */
    private fun showMovingWidget(moved: () -> Boolean) {
        compose.setContent {
            if (!moved()) {
                Box(Modifier.size(300.dp, 200.dp)) {
                    HostedWidget(WidgetFixtures.CLOCK, ui, { pressed += "old" to it }, Modifier.fillMaxSize(), host)
                }
            } else {
                Column(Modifier.size(300.dp, 200.dp)) {
                    HostedWidget(WidgetFixtures.CLOCK, ui, { pressed += "new" to it }, Modifier.fillMaxSize(), host)
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aWidgetThatMovesToAnotherPlace_stillOpensItsMenuOnALongPress() {
        var moved by mutableStateOf(false)
        showMovingWidget { moved }
        val view = checkNotNull(host.viewOf(WidgetFixtures.CLOCK))
        assertNotNull("the first place listens", view.onLongPress)

        compose.runOnUiThread { moved = true }
        compose.waitForIdle()
        assertSame("the new place shows the same view", view, host.viewOf(WidgetFixtures.CLOCK))
        assertNotNull("the old place letting go doesn't take the new place's long press", view.onLongPress)

        longPressAt(with(compose.density) { Offset(150.dp.toPx(), 100.dp.toPx()) })
        assertEquals("the long press reaches the widget's new place", listOf("new"), pressed.map { it.first })
        assertFalse(ui.editMode)
    }

    @Test
    fun aWidgetThatMovesToAnotherPlace_keepsItsWidgetOptionsActionForTalkBack() {
        var moved by mutableStateOf(false)
        showMovingWidget { moved }
        compose.runOnUiThread { moved = true }
        compose.waitForIdle()

        val view = checkNotNull(host.viewOf(WidgetFixtures.CLOCK))
        val menuLabel = view.context.getString(R.string.widgets_menu_options)
        val menu = view.createAccessibilityNodeInfo().actionList.filter { it.label == menuLabel }
        assertEquals("one 'Widget options' action, the new place's", 1, menu.size)
        compose.runOnUiThread { assertTrue(view.performAccessibilityAction(menu.single().id, null)) }
        assertEquals(listOf("new"), pressed.map { it.first })
    }

    @Test
    fun afterTheFirstGridPageIsRemoved_theWidgetFromTheNextPage_opensItsMenu() {
        // An app on the first grid page (home page 3), the clock on the second (page 4).
        val before = layoutOf(
            GridItem("item:app", Fixtures.others[11].key, 0, 0),
            clock.copy(page = 1),
        )
        show(before, pagerPage = HomePages.pagerPageOf(0))
        assertNotNull(host.viewOf(WidgetFixtures.CLOCK)?.onLongPress)

        // Edit mode's trash removes page 3 (as HomeViewModel does): page 4 slides into its place.
        val after = LayoutOps.removeGridPage(before, 0).layout
        assertEquals(listOf(clock.copy(page = 0)), after.gridItems)
        compose.runOnUiThread { model = Fixtures.model(layout = after) }
        compose.waitForIdle()

        longPressAt(clockCenter())
        val menu = ui.widgetMenu
        assertNotNull("the widget's menu opens", menu)
        assertEquals("item:clock", menu!!.itemId)
        assertEquals(WidgetFixtures.CLOCK, menu.appWidgetId)
        assertFalse("the menu, not edit mode", ui.editMode)
    }

    @Test
    fun aWidgetMovedToAnEarlierPage_stillOpensItsMenu() {
        // The clock on page 4, moved (dragged) to page 3 while page 4 keeps an app.
        val before = layoutOf(
            GridItem("item:app", Fixtures.others[11].key, 0, 3, page = 1),
            clock.copy(page = 1),
        )
        show(before, pagerPage = HomePages.pagerPageOf(0))
        compose.runOnUiThread {
            model = Fixtures.model(layout = before.copy(gridItems = before.gridItems.map { if (it.id == clock.id) it.copy(page = 0) else it }))
        }
        compose.waitForIdle()

        longPressAt(clockCenter())
        assertEquals(WidgetFixtures.CLOCK, ui.widgetMenu?.appWidgetId)
        assertFalse(ui.editMode)
    }

    private fun layoutOf(vararg items: GridItem): HomeLayout = WidgetFixtures.layout(items = items.toList())

    private fun show(layout: HomeLayout, pagerPage: Int) {
        model = Fixtures.model(layout = layout)
        compose.setContent {
            val pagerState = rememberPagerState(initialPage = pagerPage, pageCount = { HomePages.pageCount(model.layout, ui) })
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

    /** The middle of the clock's 4 x 2 cells at the top of the page showing (cells from the real grid). */
    private fun clockCenter(): Offset = with(compose.density) {
        val cells = checkNotNull(host.cells) { "the grid page isn't laid out" }
        val left = WidgetGrid.PagePaddingX
        val top = StatusBar + WidgetGrid.PagePaddingTop
        Offset((left + (cells.cellWidthDp * 2f).dp).toPx(), (top + (cells.cellHeightDp * 1f).dp).toPx())
    }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
    }
}
