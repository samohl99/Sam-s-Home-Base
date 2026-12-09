package com.homebase.launcher.widgets

import android.appwidget.AppWidgetProviderInfo
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.WidgetMenuRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A placed widget for TalkBack, Switch Access and Voice Access: one item named after the widget,
 * whose long press and "Widget options" action open the widget menu (remove, its settings, app
 * info), on page 3's grid and in page 1's slot, also for widgets with nothing of their own to focus.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class HostedWidgetAccessibilityTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val ui = HomeUiState()
    private val actions = WidgetRecordingActions()
    private val menuLabel = context.getString(R.string.widgets_menu_options)
    private val unnamed = context.getString(R.string.widgets_a11y_unnamed)

    /** [info] as the system gives it, with the name its app gives the widget. */
    private fun named(info: AppWidgetProviderInfo, label: String): AppWidgetProviderInfo = info.clone().apply {
        // AppWidgetProviderInfo.loadLabel reads its (hidden) providerInfo.
        AppWidgetProviderInfo::class.java.getField("providerInfo").set(
            this,
            ActivityInfo().apply {
                packageName = provider.packageName
                name = provider.className
                nonLocalizedLabel = label
                applicationInfo = ApplicationInfo().apply { packageName = provider.packageName }
            },
        )
    }

    private val host = FakeWidgetHost(
        infos = mapOf(
            WidgetFixtures.CLOCK to named(WidgetFixtures.clockInfo, "Reloj"),
            WidgetFixtures.SLOT_WIDGET to named(WidgetFixtures.clockInfo, "Música"),
        ),
    )

    /** The window's views. */
    private lateinit var root: View

    private fun show(layout: HomeLayout = WidgetFixtures.layout(), page: Int = HomePages.WIDGET_PAGE) {
        val model = Fixtures.model(layout = layout)
        compose.setContent {
            root = LocalView.current.rootView
            CompositionLocalProvider(LocalWidgetHost provides host) {
                HomeScreenContent(
                    model = model,
                    ui = ui,
                    pagerState = rememberPagerState(initialPage = page, pageCount = { HomePages.pageCount(model.layout, ui) }),
                    actions = actions,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = 39.dp, bottom = 17.dp),
                )
            }
        }
        compose.waitForIdle()
    }

    /** The widget item TalkBack reads as [label] (the name is read in the background). */
    private fun widget(label: String): SemanticsNodeInteraction {
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithContentDescription(label)
    }

    /** The views in the window a screen reader stops on (Compose's own items are inside its view). */
    private fun screenReaderViews(): List<View> = buildList {
        fun visit(v: View) {
            if (v.isImportantForAccessibility) add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) visit(v.getChildAt(i))
        }
        visit(root)
    }

    private fun SemanticsNodeInteraction.runMenuAction() {
        val action = fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == menuLabel }
        compose.runOnUiThread { assertTrue(action.action()) }
        compose.waitForIdle()
    }

    @Test
    fun aGridWidget_isOneNamedItem_whoseLongPressOpensTheWidgetMenu() {
        show()
        val clock = widget("Reloj")
        val node = clock.fetchSemanticsNode()
        assertEquals("its long press says what it does", menuLabel, node.config[SemanticsActions.OnLongClick].label)
        assertTrue("it doesn't swallow the widget's own views", node.children.isEmpty())

        // The system names the widget's view too (as on a phone), but that view is no second stop
        // reading the same name: only the widget's own texts are read after the item.
        assertEquals("Reloj", host.viewOf(WidgetFixtures.CLOCK)?.contentDescription)
        val views = screenReaderViews()
        assertTrue("no view named after the widget", views.none { it.contentDescription == "Reloj" })
        assertTrue("its time is still read", views.any { it is TextView && it.text == "10:08" })

        clock.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        val menu = checkNotNull(ui.widgetMenu)
        assertEquals("item:clock", menu.itemId)
        assertEquals(WidgetFixtures.CLOCK, menu.appWidgetId)
        assertFalse("the menu, not edit mode", ui.editMode)
    }

    @Test
    fun theWidgetOptionsAction_opensTheMenu_alsoForAWidgetWithoutAName() {
        show()
        // The weather widget's app gives it no name (and the fake has no info for it at all).
        val unnamedWidgets = compose.onAllNodesWithContentDescription(unnamed).fetchSemanticsNodes()
        assertEquals("weather, notes and search", 3, unnamedWidgets.size)

        widget("Reloj").runMenuAction()
        assertEquals(WidgetFixtures.CLOCK, ui.widgetMenu?.appWidgetId)

        compose.runOnUiThread { ui.widgetMenu = null }
        compose.waitForIdle()
        // Weather is the top left of the three (notes is to its right, the search bar below).
        val weather = unnamedWidgets.minWith(compareBy({ it.boundsInWindow.top }, { it.boundsInWindow.left }))
        val action = weather.config[SemanticsActions.CustomActions].single { it.label == menuLabel }
        compose.runOnUiThread { assertTrue(action.action()) }
        compose.waitForIdle()
        assertEquals(WidgetFixtures.WEATHER, ui.widgetMenu?.appWidgetId)
        assertEquals("item:weather", ui.widgetMenu?.itemId)
    }

    @Test
    fun theSlotWidgetOnPage1_opensItsMenuFromTheLongPressAction() {
        show(layout = Fixtures.layout().copy(slotWidgetId = WidgetFixtures.SLOT_WIDGET), page = 0)
        widget("Música").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        assertEquals(WidgetMenuRequest(null, WidgetFixtures.SLOT_WIDGET, ui.widgetMenu!!.anchor), ui.widgetMenu)
        assertTrue("anchored on the widget", ui.widgetMenu!!.anchor.width > 0f)
    }

    @Test
    fun inEditMode_theActionStillOpensTheMenu_butNotOverAnotherMenu() {
        show()
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        widget("Reloj").runMenuAction()
        val open = checkNotNull(ui.widgetMenu)
        assertEquals(WidgetFixtures.CLOCK, open.appWidgetId)

        // With a menu open, another doesn't open over it (the action says it did nothing).
        val action = widget("Reloj").fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == menuLabel }
        compose.runOnUiThread { assertFalse(action.action()) }
        assertSame(open, ui.widgetMenu)
    }
}
