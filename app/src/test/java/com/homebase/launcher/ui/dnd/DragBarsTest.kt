package com.homebase.launcher.ui.dnd

import android.graphics.Bitmap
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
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
 * Drag and drop's top bars: a near-opaque strip, light or dark with the system theme, that nothing
 * under it shows through, and that covers no icons: the home pages (page 1's widget slot, a grid
 * page's first row) shrink below it while something is lifted, and so does the Apps screen under
 * "Add to Home".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class DragBarsTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val host = FakeWidgetHost()
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private var finger = Offset.Zero

    private lateinit var actions: LiveLayoutActions

    private fun show(page: Int = 0, actions: LiveLayoutActions = LiveLayoutActions()) {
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

    // ---- Home screen: Remove and Uninstall ----

    @Test
    fun homeBars_areANearOpaqueLightStrip() {
        val shot = liftARingApp()
        // Beside and between the two targets, and where the widget slot's outline runs under them.
        val samples = listOf(2.dp to 70.dp, 190.dp to 100.dp, 25.dp to 100.dp, 300.dp to 42.dp)
        samples.forEach { (x, y) -> assertTrue("light strip at $x,$y", luminance(shot, x, y) > 0.88f) }
        assertNearlyUniform(shot, samples)
    }

    @Test
    @Config(qualifiers = "+night")
    fun homeBars_areANearOpaqueDarkStrip_inDarkMode() {
        val shot = liftARingApp()
        compose.onRoot().saveAs("dnd_bars_dark")
        val samples = listOf(2.dp to 70.dp, 190.dp to 100.dp, 25.dp to 100.dp, 300.dp to 42.dp)
        samples.forEach { (x, y) -> assertTrue("dark strip at $x,$y", luminance(shot, x, y) < 0.12f) }
        assertNearlyUniform(shot, samples)
    }

    // ---- Home screen: the pages make room for the bars ----

    @Test
    fun ringPage_makesRoomForTheBars_andGrowsBackAfterTheDrop() {
        show()
        val slot = slotBounds()
        val dock = boundsOf("D1")
        // At full size page 1's widget slot reaches up where the bars go.
        assertTrue(slot.top < barBottom)

        liftRingApp("A2")
        // The slot and every ring app show below the bars; the dots and dock stay where they are.
        val shrunk = slotBounds()
        assertTrue("slot top ${shrunk.top}, bars end at $barBottom", shrunk.top >= barBottom)
        assertTrue(shrunk.width < slot.width)
        Fixtures.ringA.filter { it.label != "A2" }.forEach { app -> assertTrue(app.label, boundsOf(app.label).top >= barBottom) }
        assertEquals(dock, boundsOf("D1"))
        compose.onRoot().saveAs("dnd_7_ring_page_room")

        release()
        assertNull(ui.dnd.session)
        assertEquals(slot, slotBounds())
    }

    @Test
    fun gridPage_makesRoomForTheBars_andItsFirstRowTakesDrops() {
        show(page = HomePages.WIDGET_PAGE, actions = LiveLayoutActions(layout = WidgetFixtures.layout(RowZero)))
        val c21 = boundsOf("C21")
        assertTrue(c21.top < barBottom)

        pressAndHold(iconOf("C13"))
        moveFinger(finger + Offset(0f, 60f))
        assertNotNull(ui.dnd.session)
        // The first row shows below the bars, whole.
        listOf("C21", "C22").forEach { label -> assertTrue(label, boundsOf(label).top >= barBottom) }
        compose.onRoot().saveAs("dnd_8_grid_page_room")

        // Onto C22 where it shows: a folder of the two.
        moveFinger(iconOf("C22"))
        assertEquals(Hover.Drop(DropSpot.Cell(3, 0), merge = true), ui.dnd.hover)
        release()
        val folderId = actions.layout.gridItems.single { it.id == "item:c22" }.ref
        assertEquals(listOf(Fixtures.others[21].key, Fixtures.others[12].key), actions.layout.folders.getValue(folderId).keys)
        assertEquals(c21, boundsOf("C21"))
    }

    @Test
    fun inEditMode_theSmallerPagesClearTheBarsToo() {
        show(page = HomePages.WIDGET_PAGE, actions = LiveLayoutActions(layout = WidgetFixtures.layout(RowZero)))
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        pressAndHold(iconOf("C13"))
        moveFinger(finger + Offset(0f, 60f))
        assertNotNull(ui.dnd.session)
        assertTrue(ui.editMode)
        listOf("C21", "C22").forEach { label -> assertTrue(label, boundsOf(label).top >= barBottom) }
        compose.onRoot().saveAs("dnd_9_edit_mode_room")
    }

    @Test
    fun droppedOnNothing_fliesBackToWhereItShowsOnTheSmallerPage() {
        show(page = HomePages.WIDGET_PAGE, actions = LiveLayoutActions(layout = WidgetFixtures.layout(RowZero)))
        val full = boundsOf("C13")
        pressAndHold(iconOf("C13"))
        moveFinger(finger + Offset(0f, 60f))
        // Over the page dots: nothing takes it there.
        moveFinger(Offset(px(192.dp), px(832.dp - GestureBar - 104.dp - 16.dp)))
        assertNull(ui.dnd.hover)
        val shrunk = boundsOf("C13")
        val scale = shrunk.width / full.width
        assertTrue(scale < 1f)

        // Where the flying item ends up: the icon (60 dp, at the top of the item) as it shows now.
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { up() }
        var last = Rect.Zero
        repeat(40) {
            if (ui.dnd.session == null) return@repeat
            last = ui.dnd.shadowRect()
            compose.mainClock.advanceTimeByFrame()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertNull(ui.dnd.session)
        val icon = px(HomeDimens.IconSize) * scale
        assertEquals(shrunk.center.x, last.center.x, 4f)
        assertEquals(shrunk.top + icon / 2f, last.center.y, 4f)
        assertEquals(icon, last.width, 4f)
        // Then the page grows back with the app on it.
        assertEquals(full, boundsOf("C13"))
        assertTrue(actions.moves.isEmpty())
    }

    // ---- Apps screen: Add to Home ----

    @Test
    fun addToHome_coversNoAppsScreenIcon() {
        show(page = HomePages.WIDGET_PAGE)
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
        pressAndHold(iconOf("C10"))
        moveFinger(finger + Offset(-60f, -40f))
        assertNotNull(ui.dnd.drawerApp)
        assertEquals(1, compose.onAllNodesWithText("Add to Home").fetchSemanticsNodes().size)

        val barBottom = px(StatusBar + BarHeight)
        // Every app and folder on the Apps screen's first page sits below the bar.
        val tops = listOf("Tools", "A1", "A10", "A2").map { label ->
            compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .filter { !it.isEmpty && it.center.x in 0f..px(384.dp) && it.top >= px(StatusBar) && it.bottom < px(832.dp - 200.dp) }
                .minOf { it.top }
        }
        tops.forEach { top -> assertTrue("icon top $top under the bar's bottom $barBottom", top >= barBottom) }

        // Back to normal once the drag ends.
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        val a1 = compose.onAllNodesWithContentDescription("A1").fetchSemanticsNodes().map { it.boundsInRoot }
            .filter { !it.isEmpty && it.top >= px(StatusBar) && it.bottom < px(832.dp - 200.dp) }
            .minOf { it.top }
        assertTrue(a1 < barBottom)
    }

    // ---- Helpers ----

    /** Lifts ring app A2 on page 1 and returns a picture of the screen with the bars showing. */
    private fun liftARingApp(): Bitmap {
        show()
        liftRingApp("A2")
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    /** Long-presses ring app [label] on the page showing and moves the finger down to pick it up. */
    private fun liftRingApp(label: String) {
        val app = boundsOf(label)
        pressAndHold(Offset(app.center.x, app.top + app.width / 1.45f / 2f))
        moveFinger(finger + Offset(0f, 160f))
        assertNotNull(ui.dnd.session)
        assertEquals(1, compose.onAllNodesWithText("Remove").fetchSemanticsNodes().size)
    }

    private fun release() {
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    /** The bottom of the bars: the status bar, then the bars' strip. */
    private val barBottom: Float get() = px(StatusBar + BarHeight)

    /** The bounds of the only on-screen item described as [label] (pages off screen are composed too). */
    private fun boundsOf(label: String): Rect =
        compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().map { it.boundsInRoot }
            .single { !it.isEmpty && it.center.x in 0f..px(384.dp) }

    /** Page 1's empty widget slot ("Add widget"). */
    private fun slotBounds(): Rect =
        compose.onAllNodesWithText("Add widget").fetchSemanticsNodes().map { it.boundsInRoot }
            .single { !it.isEmpty && it.center.x in 0f..px(384.dp) }

    private fun luminance(shot: Bitmap, x: Dp, y: Dp): Float {
        val c = shot.getPixel(px(x).toInt(), px(y).toInt())
        return (0.2126f * android.graphics.Color.red(c) + 0.7152f * android.graphics.Color.green(c) + 0.0722f * android.graphics.Color.blue(c)) / 255f
    }

    /** The strip is one colour: what's under it (the wallpaper, the slot's outline) doesn't show. */
    private fun assertNearlyUniform(shot: Bitmap, samples: List<Pair<Dp, Dp>>) {
        val values = samples.map { (x, y) -> luminance(shot, x, y) }
        assertTrue("strip colours $values", values.max() - values.min() < 0.03f)
    }

    private fun px(dp: Dp): Float = with(compose.density) { dp.toPx() }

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

    /** The middle of an Apps screen or grid page app's icon (60 dp at the top of the item). */
    private fun iconOf(label: String): Offset {
        val b = boundsOf(label)
        return Offset(b.center.x, b.top + px(30.dp))
    }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
        /** The bars' strip below the status bar (DragLayer). */
        val BarHeight = 64.dp

        /** A grid page with apps in its first row (C21 at the left, C22 at the right) and C13 lower down. */
        val RowZero = listOf(
            GridItem("item:c21", Fixtures.others[20].key, 0, 0),
            GridItem("item:c22", Fixtures.others[21].key, 3, 0),
            GridItem("item:c13", Fixtures.others[12].key, 2, 3),
        )
    }
}
