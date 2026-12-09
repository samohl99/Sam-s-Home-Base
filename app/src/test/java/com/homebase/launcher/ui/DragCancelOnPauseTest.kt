package com.homebase.launcher.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import com.homebase.launcher.HomePages
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.InstalledApps
import com.homebase.launcher.ui.dnd.DragMove
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.LiveLayoutActions
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import java.time.Duration
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The home screen cancels any drag when something opens on top of it (Lifecycle ON_PAUSE, as
 * Launcher3 does): an app held when the activity pauses goes nowhere, even if the finger then
 * lifts over Remove (the real [HomeScreen] and view model, paused through the activity's own
 * lifecycle). A cancel that comes while a dropped item is still landing only ends the landing:
 * the drop stays made, once, and an Uninstall drop asks the system once.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class DragCancelOnPauseTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val ui = HomeUiState()
    private val actions = LiveLayoutActions()
    private val a = Fixtures.ringA
    private val d = Fixtures.dockApps
    private var finger = Offset.Zero
    private val installed = InstalledApps()

    @Before
    fun setUp() = installed.start()

    @After
    fun tearDown() = installed.stop()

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
    fun theHomeScreenPausing_whileAnAppIsHeld_dropsItNowhere() {
        // The real home screen over its real view model, in an activity whose lifecycle it follows.
        val vm = installed.startedWith(*(1..4).map { "com.example.app$it" }.toTypedArray())
        val ring = HomePages.rings[0].id
        val held = installed.graph.rings.state.value.getValue(ring).frontKey!!
        compose.setContent {
            CompositionLocalProvider(LocalWidgetHost provides FakeWidgetHost()) {
                HomeScreen(viewModel = vm, homePresses = emptyFlow())
            }
        }
        compose.waitForIdle()
        val layout = installed.layout
        val rings = installed.graph.rings.state.value

        pressAndHold(ringIcon(held.substringBefore('/')))
        moveFinger(finger + Offset(0f, 60f), steps = 4)
        moveFinger(textCenter("Remove"))
        assertTrue(barShows("Remove")) // it's lifted, over Remove

        // Something opens on top for a moment (a call, an alarm, a dialog): the activity pauses,
        // and only pauses (stopping cancels too), then shows again with the finger still down.
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        assertEquals(Lifecycle.State.STARTED, compose.activity.lifecycle.currentState)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertFalse(barShows("Remove")) // nothing is held any more

        // The finger lifts where Remove was: nothing is taken off the ring, nothing moved.
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(rings, installed.graph.rings.state.value)
        assertEquals(layout, installed.layout)
        assertTrue(held in installed.graph.rings.state.value.getValue(ring).keys)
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
        moveFinger(textCenter("Uninstall"))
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
        assertNotNull(ui.dnd.session)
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

    private fun barShows(text: String): Boolean = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun textCenter(text: String): Offset = compose.onAllNodesWithText(text).fetchSemanticsNodes().first().boundsInRoot.center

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
