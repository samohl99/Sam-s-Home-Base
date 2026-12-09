package com.homebase.launcher.ui

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.ui.dnd.DragMove
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.LiveLayoutActions
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import java.time.Duration
import org.junit.Assert.assertEquals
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
 * The home screen cancels any drag when something opens on top of it (Lifecycle ON_PAUSE, as
 * Launcher3 does): a cancel that comes while a dropped item is still landing only ends the
 * landing. The drop stays made, once, and an Uninstall drop asks the system once.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class DragCancelOnPauseTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val actions = LiveLayoutActions()
    private val a = Fixtures.ringA
    private val d = Fixtures.dockApps
    private var finger = Offset.Zero

    private fun show() {
        compose.setContent {
            val pagerState = rememberPagerState(pageCount = { HomePages.pageCount(actions.model.layout, ui) })
            CompositionLocalProvider(LocalWidgetHost provides FakeWidgetHost()) {
                HomeScreenContent(
                    model = actions.model,
                    ui = ui,
                    pagerState = pagerState,
                    actions = actions,
                    modifier = Modifier.fillMaxSize().background(Fixtures.Wallpaper).padding(top = 39.dp, bottom = 17.dp),
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aCancelWhileTheDropLands_keepsTheDrop_once() {
        show()
        pressAndHold(ringIcon("A3"))
        moveFinger(dockIcon("D2"))
        assertEquals(Hover.Drop(DropSpot.Dock(1)), ui.dnd.hover)

        releaseAndCancelWhileLanding()

        assertEquals(listOf(DragMove(a[2].key, ItemSource.Ring(HomePages.rings[0].id), DropSpot.Dock(1))), actions.moves)
        assertEquals(a[2].key, actions.layout.dock[1])
        assertEquals(d[1].key, actions.rings.getValue(HomePages.rings[0].id).keys[2])
    }

    @Test
    fun aCancelAfterAnUninstallDrop_asksOnce_andTheAppStays() {
        show()
        pressAndHold(ringIcon("A3"))
        moveFinger(finger + Offset(0f, 60f), steps = 4)
        compose.waitUntil(5_000) { ui.dnd.canUninstall }
        compose.waitForIdle()
        moveFinger(compose.onAllNodesWithText("Uninstall").fetchSemanticsNodes().first().boundsInRoot.center)
        assertEquals(Hover.Uninstall, ui.dnd.hover)

        // The system's uninstall dialog opens on top: the home screen pauses.
        releaseAndCancelWhileLanding()

        assertEquals(listOf("uninstall:A3"), actions.calls.filter { it.startsWith("uninstall:") })
        assertTrue(actions.moves.isEmpty())
        assertEquals(a.map { it.key }, actions.rings.getValue(HomePages.rings[0].id).keys)
    }

    /** Lets go, then cancels (what ON_PAUSE does) while the item is still landing, and lets time pass. */
    private fun releaseAndCancelWhileLanding() {
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertTrue(ui.dnd.isSettling)
        compose.runOnUiThread { ui.dnd.cancel() }
        assertNull(ui.dnd.session)
        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertNull(ui.dnd.session)
    }

    // ---- Fingers and places (root px), as DragAndDropTest ----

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

    private fun boundsOf(label: String): Rect {
        val width = compose.onRoot().fetchSemanticsNode().size.width.toFloat()
        return compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().map { it.boundsInRoot }
            .single { !it.isEmpty && it.center.x in 0f..width }
    }

    private fun ringIcon(label: String): Offset {
        val b = boundsOf(label)
        return Offset(b.center.x, b.top + b.width / 1.45f / 2f)
    }

    private fun dockIcon(label: String): Offset = with(compose.density) {
        val b = boundsOf(label)
        Offset(b.center.x, b.top + 30.dp.toPx())
    }
}
