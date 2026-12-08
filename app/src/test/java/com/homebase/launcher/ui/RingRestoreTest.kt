package com.homebase.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * After a restart each ring comes back turned the way it was left: the saved front app is at the
 * front (largest, centred at the bottom of the orbit, where a tap opens it).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class RingRestoreTest {

    @get:Rule
    val compose = createComposeRule()

    private val actions = RecordingActions()
    private val ringA = Fixtures.ringA

    /** The home model as HomeViewModel builds it from the saved rings, with ring 1's front app [front]. */
    private fun savedModel(front: String, settings: HomeSettings = HomeSettings()) = buildHomeModel(
        apps = Fixtures.allApps,
        saved = mapOf(
            HomePages.rings[0].id to SavedRing(ringA.map { it.key }, front),
            HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, Fixtures.ringB[0].key),
        ),
        layout = Fixtures.layout(),
        settings = settings,
        badges = emptyMap(),
    )

    private var model by mutableStateOf(savedModel(ringA[0].key))

    private fun show() {
        val ui = HomeUiState()
        compose.setContent {
            HomeScreenContent(
                model = model,
                ui = ui,
                pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) }),
                actions = actions,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Fixtures.Wallpaper)
                    .padding(top = 39.dp, bottom = 17.dp),
            )
        }
        compose.waitForIdle()
    }

    private fun bounds(label: String): Rect = compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInWindow

    /** The ring app drawn largest, which is the one at the front. */
    private fun frontApp(shown: List<String>): String = shown.maxBy { bounds(it).width }

    private fun assertAtTheFront(label: String, shown: List<String>) {
        assertEquals(label, frontApp(shown))
        val others = shown - label
        assertTrue(others.all { bounds(it).width < bounds(label).width })
        val screenCentre = compose.onRoot().fetchSemanticsNode().boundsInWindow.center.x
        assertTrue("$label is centred", abs(bounds(label).center.x - screenCentre) < 2f)
    }

    @Test
    fun theSavedFrontApp_isAtTheFrontAfterARestart() {
        model = savedModel(front = ringA[3].key)
        show()
        compose.onRoot().saveAs("ring_restore_1_front_A4")
        val labels = ringA.map { it.label }
        assertAtTheFront("A4", labels)

        // Tapping the front of the ring opens it.
        val front = bounds("A4")
        compose.onRoot().performTouchInput { click(Offset(centerX, front.center.y)) }
        compose.waitForIdle()
        assertEquals(listOf("A4"), actions.launched)
    }

    @Test
    fun aHiddenFrontApp_hasTheNextAppInItsPlace_untilItShowsAgain() {
        model = savedModel(front = ringA[3].key, settings = HomeSettings(hiddenApps = setOf(ringA[3].key)))
        show()
        compose.onRoot().saveAs("ring_restore_2_front_hidden")
        val shown = ringA.map { it.label } - "A4"
        assertAtTheFront("A5", shown)

        // Shown again (the saved front app wasn't changed): it's back at the front.
        compose.runOnUiThread { model = savedModel(front = ringA[3].key) }
        compose.waitForIdle()
        assertAtTheFront("A4", ringA.map { it.label })
        assertTrue(actions.calls.none { it.startsWith("front:") })
    }
}
