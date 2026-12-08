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
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
 * under it shows through; and in the Apps screen, "Add to Home" covers none of the icons.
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

    private fun show(page: Int = 0) {
        val actions = LiveLayoutActions()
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
        val a2 = compose.onAllNodesWithContentDescription("A2").fetchSemanticsNodes().map { it.boundsInRoot }
            .first { !it.isEmpty && it.center.x in 0f..px(384.dp) }
        pressAndHold(Offset(a2.center.x, a2.top + a2.width / 1.45f / 2f))
        moveFinger(finger + Offset(0f, 160f))
        assertNotNull(ui.dnd.session)
        assertEquals(1, compose.onAllNodesWithText("Remove").fetchSemanticsNodes().size)
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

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
        val width = px(384.dp)
        val b = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().map { it.boundsInRoot }
            .single { !it.isEmpty && it.center.x in 0f..width }
        return Offset(b.center.x, b.top + px(30.dp))
    }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
        /** The bars' strip below the status bar (DragLayer). */
        val BarHeight = 64.dp
    }
}
