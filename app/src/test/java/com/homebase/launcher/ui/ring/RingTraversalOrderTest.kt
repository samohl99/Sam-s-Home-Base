package com.homebase.launcher.ui.ring

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * TalkBack's order on the ring pages: the ring's apps are read as one group, starting at the app
 * at the front and going round the ring (to the right, round the back, in from the left), taken
 * from where the ring last stopped. Every app stays reachable, also those on the far half.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class RingTraversalOrderTest {

    @get:Rule
    val compose = createComposeRule()

    private val actions = RecordingActions()
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope

    private fun savedModel(frontA: AppEntry, frontB: AppEntry = Fixtures.ringB[0], settings: HomeSettings = HomeSettings()) = buildHomeModel(
        apps = Fixtures.allApps,
        saved = mapOf(
            HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, frontA.key),
            HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, frontB.key),
        ),
        layout = Fixtures.layout(),
        settings = settings,
        badges = emptyMap(),
    )

    private var model by mutableStateOf(savedModel(Fixtures.ringA[0]))

    private fun show() {
        val ui = HomeUiState()
        compose.setContent {
            pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) })
            scope = rememberCoroutineScope()
            HomeScreenContent(
                model = model,
                ui = ui,
                pagerState = pagerState,
                actions = actions,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Fixtures.Wallpaper)
                    .padding(top = 39.dp, bottom = 17.dp),
            )
        }
        compose.waitForIdle()
    }

    private fun node(app: AppEntry): SemanticsNode = compose.onNodeWithContentDescription(app.label).fetchSemanticsNode()

    /** The ring's apps in the order a screen reader goes through them (by their traversal index). */
    private fun readingOrder(apps: List<AppEntry>): List<String> =
        apps.sortedBy { node(it).config.getOrNull(SemanticsProperties.TraversalIndex) ?: 0f }.map { it.label }

    /** [apps] starting at [front], going round. */
    private fun roundFrom(apps: List<AppEntry>, front: AppEntry): List<String> {
        val i = apps.indexOf(front)
        return (apps.drop(i) + apps.take(i)).map { it.label }
    }

    /** The ring app drawn largest: the one at the front. */
    private fun drawnAtTheFront(apps: List<AppEntry>): AppEntry = apps.maxBy { node(it).boundsInWindow.width }

    @Test
    fun page1_isReadFromTheSavedFrontApp_roundTheRing() {
        val ring = Fixtures.ringA
        model = savedModel(frontA = ring[3])
        show()
        assertEquals(ring[3], drawnAtTheFront(ring))
        assertEquals(listOf("A4", "A5", "A6", "A7", "A8", "A9", "A10", "A1", "A2", "A3"), readingOrder(ring))

        // The ring's apps form one group, so the widget slot above it isn't read in the middle of them.
        val group = generateSequence(node(ring[0]).parent) { it.parent }
            .firstOrNull { it.config.getOrNull(SemanticsProperties.IsTraversalGroup) == true }
        assertTrue("the ring is a traversal group", group != null)
        assertTrue(ring.all { app -> generateSequence(node(app).parent) { it.parent }.any { it.id == group!!.id } })

        // Every app is still there for a screen reader, the far half and the back app included, and opens.
        ring.forEach { app ->
            val config = node(app).config
            assertFalse(app.label, config.contains(SemanticsProperties.HideFromAccessibility))
            assertTrue(app.label, config.contains(SemanticsActions.OnClick))
        }
    }

    @Test
    fun theOrderFollowsTheRing_onceItStops_notWhileItTurns() {
        val ring = Fixtures.ringA
        model = savedModel(frontA = ring[3])
        show()
        val start = node(ring[3]).boundsInWindow

        // A finger turns the ring by more than an app and stays down: the order doesn't change yet.
        compose.onRoot().performTouchInput {
            down(start.center)
            repeat(10) { moveBy(Offset(-30f, 0f)) }
        }
        compose.waitForIdle()
        assertNotEquals("the ring turned", ring[3], drawnAtTheFront(ring))
        assertEquals(roundFrom(ring, ring[3]), readingOrder(ring))

        // Let go: it settles on an app, and reading starts there.
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        val front = drawnAtTheFront(ring)
        assertNotEquals(ring[3], front)
        assertEquals(roundFrom(ring, front), readingOrder(ring))
    }

    @Test
    fun anAppHiddenBeforeTheFront_theRingIsStillReadFromItsFrontApp() {
        val ring = Fixtures.ringA
        model = savedModel(frontA = ring[3])
        show()
        // Hiding A2 moves A4 to the third place in the ring; the ring turns to keep it in front.
        compose.runOnUiThread { model = savedModel(frontA = ring[3], settings = HomeSettings(hiddenApps = setOf(ring[1].key))) }
        compose.waitForIdle()
        val shown = ring - ring[1]
        assertEquals(ring[3], drawnAtTheFront(shown))
        assertEquals(roundFrom(shown, ring[3]), readingOrder(shown))
    }

    @Test
    fun page2_isReadFromItsFrontAppToo() {
        val ring = Fixtures.ringB
        model = savedModel(frontA = Fixtures.ringA[0], frontB = ring[10])
        show()
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(1) } }
        compose.waitForIdle()
        assertEquals(ring[10], drawnAtTheFront(ring))
        assertEquals(listOf("B11", "B12") + (1..10).map { "B$it" }, readingOrder(ring))
    }
}
