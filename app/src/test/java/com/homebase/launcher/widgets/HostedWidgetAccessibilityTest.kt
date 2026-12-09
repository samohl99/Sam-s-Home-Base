package com.homebase.launcher.widgets

import android.appwidget.AppWidgetProviderInfo
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A placed widget for TalkBack, Switch Access and Voice Access: its view is one item named after
 * the widget, found by swiping and by touch, whose "Widget options" action opens the widget menu
 * (remove, its settings, app info), on the grid pages and in page 1's slot, also for widgets with
 * nothing of their own to focus. The widget's own texts are still read inside it.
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

    private fun widgetView(appWidgetId: Int): LauncherAppWidgetHostView = checkNotNull(host.viewOf(appWidgetId))

    /** The views in the window a screen reader stops on (Compose's own items are inside its view). */
    private fun screenReaderViews(): List<View> = buildList {
        fun visit(v: View) {
            if (v.isImportantForAccessibility) add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) visit(v.getChildAt(i))
        }
        visit(root)
    }

    /** The actions a screen reader is offered on [view]. */
    private fun actionsOf(view: View): List<AccessibilityAction> {
        return view.createAccessibilityNodeInfo().actionList.toList()
    }

    /** Runs [view]'s "Widget options" action as TalkBack does; true when it did something. */
    private fun runMenuAction(view: View): Boolean {
        val action = actionsOf(view).single { it.label == menuLabel }
        var done = false
        compose.runOnUiThread { done = view.performAccessibilityAction(action.id, null) }
        compose.waitForIdle()
        return done
    }

    /** Compose nodes offering the widget menu: none, the widget's view does. */
    private val offersTheMenu = SemanticsMatcher("offers '$menuLabel'") { node ->
        node.config.getOrNull(SemanticsActions.CustomActions).orEmpty().any { it.label == menuLabel } ||
            node.config.getOrNull(SemanticsActions.OnLongClick)?.label == menuLabel
    }

    @Test
    fun aGridWidget_isOneNamedItem_whoseMenuActionOpensTheWidgetMenu() {
        show()
        val clock = widgetView(WidgetFixtures.CLOCK)
        assertTrue("the widget's view is a screen-reader item", clock.isImportantForAccessibility)
        assertEquals("named after the widget", "Reloj", clock.contentDescription)

        // One item with the name: the view, no Compose node beside it.
        val views = screenReaderViews()
        assertEquals(listOf(clock), views.filter { it.contentDescription == "Reloj" })
        assertTrue(compose.onAllNodesWithContentDescription("Reloj").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(offersTheMenu).fetchSemanticsNodes().isEmpty())
        // Not clickable, so TalkBack still reads the widget's own texts one by one inside it.
        assertFalse(clock.isClickable || clock.isLongClickable)
        assertTrue(actionsOf(clock).none { it.id == AccessibilityAction.ACTION_CLICK.id || it.id == AccessibilityAction.ACTION_LONG_CLICK.id })
        assertTrue("its time is still read", views.any { it is TextView && it.text == "10:08" })

        assertTrue(runMenuAction(clock))
        val menu = checkNotNull(ui.widgetMenu)
        assertEquals("item:clock", menu.itemId)
        assertEquals(WidgetFixtures.CLOCK, menu.appWidgetId)
        assertFalse("the menu, not edit mode", ui.editMode)
    }

    @Test
    fun theWidgetOptionsAction_opensTheMenu_alsoForAWidgetWithoutAName() {
        show()
        // The weather, notes and search widgets' apps give them no name (the fake has no info).
        for (id in listOf(WidgetFixtures.WEATHER, WidgetFixtures.NOTES, WidgetFixtures.SEARCH)) {
            val view = widgetView(id)
            assertEquals(unnamed, view.contentDescription)
            assertTrue(view.isImportantForAccessibility)
        }

        assertTrue(runMenuAction(widgetView(WidgetFixtures.WEATHER)))
        assertEquals(WidgetFixtures.WEATHER, ui.widgetMenu?.appWidgetId)
        assertEquals("item:weather", ui.widgetMenu?.itemId)
    }

    @Test
    fun theSlotWidgetOnPage1_opensItsMenuFromTheAction() {
        show(layout = Fixtures.layout().copy(slotWidgetId = WidgetFixtures.SLOT_WIDGET), page = 0)
        val slot = widgetView(WidgetFixtures.SLOT_WIDGET)
        assertEquals("Música", slot.contentDescription)
        assertTrue(runMenuAction(slot))
        assertEquals(WidgetMenuRequest(null, WidgetFixtures.SLOT_WIDGET, ui.widgetMenu!!.anchor), ui.widgetMenu)
        assertTrue("anchored on the widget", ui.widgetMenu!!.anchor.width > 0f)
    }

    @Test
    fun inEditMode_theActionStillOpensTheMenu_butNotOverAnotherMenu() {
        show()
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        val clock = widgetView(WidgetFixtures.CLOCK)
        assertTrue(runMenuAction(clock))
        val open = checkNotNull(ui.widgetMenu)
        assertEquals(WidgetFixtures.CLOCK, open.appWidgetId)

        // With a menu open, another doesn't open over it (the action says it did nothing).
        assertFalse(runMenuAction(clock))
        assertSame(open, ui.widgetMenu)
    }

    @Test
    fun exploringByTouch_findsTheWidgetByName_alsoWhereItShowsNoText() {
        val accessibility = shadowOf(context.getSystemService(AccessibilityManager::class.java))
        accessibility.setEnabled(true)
        accessibility.setTouchExplorationEnabled(true)
        show()

        // A finger on the clock's blank top strip (its texts sit in the middle) ...
        val clock = widgetView(WidgetFixtures.CLOCK)
        assertEquals("Reloj", hoverEnteredAt(clock, 0.5f, 0.06f)?.contentDescription)
        // ... and on the unnamed weather card's padding.
        val weather = widgetView(WidgetFixtures.WEATHER)
        assertEquals(unnamed, hoverEnteredAt(weather, 0.03f, 0.5f)?.contentDescription)
    }

    /**
     * Touch exploration's hover at ([fx], [fy]) of [view]'s size, sent to the window as TalkBack's
     * finger would be; the hover-enter event it announced, if any.
     */
    private fun hoverEnteredAt(view: View, fx: Float, fy: Float): AccessibilityEvent? {
        val accessibility = shadowOf(context.getSystemService(AccessibilityManager::class.java))
        val before = accessibility.sentAccessibilityEvents.size
        val inWindow = IntArray(2).also(view::getLocationInWindow)
        val x = inWindow[0] + view.width * fx
        val y = inWindow[1] + view.height * fy
        val now = SystemClock.uptimeMillis()
        compose.runOnUiThread {
            for (action in listOf(MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_EXIT)) {
                val event = MotionEvent.obtain(now, now, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
                root.dispatchGenericMotionEvent(event)
                event.recycle()
            }
        }
        compose.waitForIdle()
        return accessibility.sentAccessibilityEvents.drop(before).firstOrNull { it.eventType == AccessibilityEvent.TYPE_VIEW_HOVER_ENTER }
    }
}
