package com.homebase.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
import com.homebase.launcher.widgets.WidgetRecordingActions
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What TalkBack finds over the home screen: each panel announces itself (its pane title), the dim
 * or scrim around a menu or sheet is a "Close" button that closes it, and modal surfaces (an open
 * folder, a sheet, the Apps screen's More options menu) keep what's behind them out of reach.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class OverlayAccessibilityTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val host = FakeWidgetHost()
    private lateinit var scope: CoroutineScope
    private lateinit var pagerState: PagerState

    private fun show(layout: HomeLayout = WidgetFixtures.layout(), page: Int = 0) {
        val model = Fixtures.model(layout = layout)
        compose.setContent {
            pagerState = rememberPagerState(initialPage = page, pageCount = { HomePages.pageCount(model.layout, ui) })
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWidgetHost provides host) {
                HomeScreenContent(
                    model = model,
                    ui = ui,
                    pagerState = pagerState,
                    actions = WidgetRecordingActions(),
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = 39.dp, bottom = 17.dp),
                )
            }
        }
        compose.waitForIdle()
    }

    private fun runOnUi(block: () -> Unit) {
        compose.runOnUiThread(block)
        compose.waitForIdle()
    }

    private fun hasPaneTitle(title: String) = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

    /** The only "Close" button on screen (the dim or scrim). */
    private fun closeButton(): SemanticsNodeInteraction {
        val matcher = hasContentDescription("Close") and hasClickAction()
        assertEquals(1, compose.onAllNodes(matcher).fetchSemanticsNodes().size)
        return compose.onNode(matcher)
    }

    /** Clicks the way TalkBack does (the node's click action), not with a touch at its middle. */
    private fun SemanticsNodeInteraction.accessibilityClick() {
        val action = checkNotNull(fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnUiThread { action() }
        compose.waitForIdle()
    }

    private fun dockShows(): Boolean = compose.onAllNodesWithContentDescription(Fixtures.dockApps[0].label).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun appsScreensMoreOptionsMenu_isAPane_closesFromOutside_andHidesTheAppsBehindIt() {
        show()
        runOnUi { ui.drawer.open(scope) }
        val anApp = Fixtures.ringA[1].label
        assertTrue(compose.onAllNodesWithContentDescription(anApp).fetchSemanticsNodes().isNotEmpty())

        compose.onNodeWithContentDescription("More options").accessibilityClick()
        compose.onNode(hasPaneTitle("More options")).assertExists()
        // Behind the menu the Apps screen's apps are out of reach.
        assertTrue(compose.onAllNodesWithContentDescription(anApp).fetchSemanticsNodes().isEmpty())

        closeButton().accessibilityClick()
        compose.onNode(hasPaneTitle("More options")).assertDoesNotExist()
        assertTrue(compose.onAllNodesWithContentDescription(anApp).fetchSemanticsNodes().isNotEmpty())
        assertTrue(ui.drawer.isOpen)
    }

    @Test
    fun widgetPicker_isAPane_itsScrimCloses_andTheHomeScreenBehindIsHidden() {
        show(layout = WidgetFixtures.layout(items = emptyList()), page = HomePages.WIDGET_PAGE)
        runOnUi { ui.sheet = SheetRequest.Widgets(WidgetTarget.PAGE) }
        compose.onNode(hasPaneTitle("Widgets")).assertExists()
        assertTrue(!dockShows())

        closeButton().accessibilityClick()
        assertNull(ui.sheet)
        assertTrue(dockShows())
    }

    @Test
    fun widgetMenu_isAPane_itsDimCloses() {
        show(page = HomePages.WIDGET_PAGE)
        runOnUi { ui.widgetMenu = WidgetMenuRequest("item:clock", WidgetFixtures.CLOCK, Rect(60f, 300f, 940f, 700f)) }
        compose.onNode(hasPaneTitle("Widget options")).assertExists()
        // Not modal: the finger that opened it can still drag the widget.
        assertTrue(dockShows())

        closeButton().accessibilityClick()
        assertNull(ui.widgetMenu)
        compose.onNode(hasPaneTitle("Widget options")).assertDoesNotExist()
    }

    @Test
    fun openFolder_hidesTheHomeScreen_aLongPressMenuDoesnt() {
        show(layout = Fixtures.layout())
        assertTrue(dockShows())

        runOnUi { ui.folder = FolderRequest(Fixtures.folder.id, Rect(40f, 300f, 198f, 458f), ItemSource.Drawer) }
        assertTrue(!dockShows())
        // The folder's own apps are there.
        compose.onNodeWithContentDescription(Fixtures.others[0].label).assertExists()
        runOnUi { ui.folder = null }
        assertTrue(dockShows())

        val app = Fixtures.dockApps[1]
        runOnUi { ui.popup = AppPopupRequest(app, Rect(300f, 1800f, 460f, 1960f), ItemSource.Dock(1)) }
        assertNotNull(ui.popup)
        assertTrue(dockShows())
    }
}
