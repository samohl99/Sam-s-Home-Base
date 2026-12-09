package com.homebase.launcher.ui.home

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

/**
 * The dock re-spaces its apps smoothly, never with a jump: when a drag starts and its empty slot
 * opens, and when an app leaves it. Sampled frame by frame with the clock paused.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class DockRespaceTest {

    @get:Rule
    val compose = createComposeRule()

    private val d = Fixtures.dockApps

    /** D4's centre (dp from the left of the screen), wherever the dock is. */
    private fun d4x(): Float = with(compose.density) {
        compose.onNodeWithContentDescription("D4").fetchSemanticsNode().boundsInRoot.center.x.toDp().value
    }

    /** D4's centre after each of [frames] frames, the clock paused. */
    private fun sampleFrames(frames: Int = 24): List<Float> = List(frames) {
        compose.mainClock.advanceTimeByFrame()
        d4x()
    }

    /** That [xs] go from [from] to [to] (dp) step by step, never jumping more than [maxStep]. */
    private fun assertGlides(xs: List<Float>, from: Float, to: Float, maxStep: Float = 12f) {
        val path = listOf(from) + xs
        assertEquals(to, xs.last(), 0.5f)
        val steps = path.zipWithNext { a, b -> b - a }
        assertTrue("moves one way: $path", steps.all { if (to > from) it >= -0.01f else it <= 0.01f })
        assertTrue("no jump: $path", steps.all { kotlin.math.abs(it) <= maxStep })
        assertTrue("in between on the way: $path", xs.count { kotlin.math.abs(it - from) > 1f && kotlin.math.abs(it - to) > 1f } >= 5)
    }

    @Test
    fun aDragStarting_opensTheEmptySlot_smoothly() {
        val ui = HomeUiState()
        val model = Fixtures.model(layout = Fixtures.layout().copy(dock = listOf(d[0].key, d[1].key, null, d[3].key)))
        compose.setContent {
            val pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) })
            HomeScreenContent(
                model = model,
                ui = ui,
                pagerState = pagerState,
                actions = RecordingActions(),
                modifier = Modifier.fillMaxSize().background(Fixtures.Wallpaper).padding(top = 39.dp, bottom = 17.dp),
            )
        }
        compose.waitForIdle()
        // Three apps in three equal cells: D4 in the middle of the last (12 dp of side padding).
        val threeCells = 12f + 120f * 2.5f
        assertEquals(threeCells, d4x(), 0.5f)

        // A long press on a ring app, then moving the finger picks it up.
        val a1 = compose.onAllNodesWithContentDescription("A1").fetchSemanticsNodes().first().boundsInRoot.center
        compose.onRoot().performTouchInput { down(a1) }
        compose.mainClock.advanceTimeBy(700)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { moveTo(a1 + Offset(0f, 60f)) }
        compose.waitForIdle()
        assertNotNull(ui.dnd.session)

        // Four cells now (the empty one blank): D4 glides to the middle of the last one.
        assertGlides(sampleFrames(), from = threeCells, to = 12f + 90f * 3.5f)

        // Let go over nothing: the item flies back, the drag ends and the slot closes again, smoothly.
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        var frames = 0
        while (ui.dnd.session != null && frames++ < 60) compose.mainClock.advanceTimeByFrame()
        assertNull(ui.dnd.session)
        assertGlides(sampleFrames(), from = 12f + 90f * 3.5f, to = threeCells)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun anAppLeavingTheDock_closesItsSlot_smoothly() {
        var apps by mutableStateOf<List<AppEntry?>>(d)
        compose.setContent {
            Dock(
                apps = apps,
                badgeFor = { 0 },
                badgeStyle = BadgeStyle.NUMBER,
                onClick = { _, _ -> },
                onLongClick = { _, _, _ -> },
                onEmptySlotClick = {},
                modifier = Modifier.fillMaxWidth().height(DockHeight),
            )
        }
        compose.waitForIdle()
        assertEquals(12f + 90f * 3.5f, d4x(), 0.5f)

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { apps = listOf(d[0], d[1], null, d[3]) }
        compose.waitForIdle()
        assertGlides(sampleFrames(), from = 12f + 90f * 3.5f, to = 12f + 120f * 2.5f)
        // Gone for TalkBack at once; the dock's apps offer to fill the empty slot.
        assertEquals(0, compose.onAllNodesWithContentDescription("D3").fetchSemanticsNodes().size)
        val actions = compose.onNodeWithContentDescription("D1").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf(str(R.string.dock_add_app)), actions.map { it.label })

        // And back, fading in as its slot opens.
        compose.runOnUiThread { apps = d }
        compose.waitForIdle()
        assertGlides(sampleFrames(), from = 12f + 120f * 2.5f, to = 12f + 90f * 3.5f)
        compose.mainClock.autoAdvance = true
    }

    private fun str(id: Int): String = RuntimeEnvironment.getApplication().getString(id)
}
