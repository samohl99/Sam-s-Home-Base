package com.homebase.launcher.widgets

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The hosted widget view's own long press (Launcher3's CheckLongPressHelper), list detection, and
 * its screen-reader name and menu action.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LauncherAppWidgetHostViewTest {

    private lateinit var activity: Activity
    private lateinit var view: LauncherAppWidgetHostView
    private lateinit var button: Button
    private var longPresses = 0
    private var clicks = 0
    private var downTime = 0L

    private val timeout = ViewConfiguration.getLongPressTimeout().toLong()

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        view = LauncherAppWidgetHostView(activity)
        button = Button(activity).apply {
            text = "Play"
            setOnClickListener { clicks++ }
        }
        view.addView(button, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        view.onLongPress = { longPresses++ }
        activity.setContentView(view, FrameLayout.LayoutParams(600, 400))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun touch(action: Int, x: Float = 100f, y: Float = 100f) {
        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun exactly(px: Int) = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)

    private fun holdFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun holdingFiresTheLongPressAndTheWidgetGetsNoClick() {
        touch(MotionEvent.ACTION_DOWN)
        holdFor(timeout + 50)
        assertEquals(1, longPresses)
        touch(MotionEvent.ACTION_UP)
        holdFor(50)
        assertEquals(0, clicks)
    }

    @Test
    fun aTapIsAClickNotALongPress() {
        touch(MotionEvent.ACTION_DOWN)
        holdFor(80)
        touch(MotionEvent.ACTION_UP)
        holdFor(timeout + 50)
        assertEquals(0, longPresses)
        assertEquals(1, clicks)
    }

    @Test
    fun movingPastTouchSlopCancelsTheLongPress() {
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_MOVE, y = 100f + slop + 4)
        holdFor(timeout + 50)
        assertEquals(0, longPresses)
    }

    @Test
    fun aSmallWobbleStillCountsAsHolding() {
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_MOVE, x = 102f, y = 101f)
        holdFor(timeout + 50)
        assertEquals(1, longPresses)
    }

    @Test
    fun aCancelledTouchCancelsTheLongPress() {
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_CANCEL)
        holdFor(timeout + 50)
        assertEquals(0, longPresses)
    }

    @Test
    fun emptyWidgetAreasStillDetectTheLongPress() {
        // No child takes the touch: the view itself keeps it until release.
        view.removeAllViews()
        view.addView(TextView(activity).apply { text = "18°" })
        shadowOf(Looper.getMainLooper()).idle()
        touch(MotionEvent.ACTION_DOWN)
        holdFor(timeout + 50)
        assertEquals(1, longPresses)
    }

    @Test
    fun aWidgetWithAListIsScrollable() {
        assertFalse(view.isScrollable)
        view.removeAllViews()
        view.addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(activity).apply { text = "Recordatorios" })
                addView(ListView(activity).apply { adapter = ArrayAdapter(activity, android.R.layout.simple_list_item_1, List(20) { "Tarea $it" }) })
            },
        )
        view.measure(exactly(600), exactly(400))
        view.layout(0, 0, 600, 400)
        assertTrue(view.isScrollable)
    }

    @Test
    fun theWidgetsNameFromTheSystem_makesTheViewTheWidgetsScreenReaderItem() {
        val temperature = TextView(activity).apply { text = "18°" }
        view.addView(temperature)
        // What AppWidgetHostView.setAppWidget does with the widget's name on a phone.
        view.contentDescription = "Reloj"

        assertTrue("TalkBack finds the widget by its name, by touch too", view.isImportantForAccessibility)
        assertTrue("the widget's texts are still read", temperature.isImportantForAccessibility)
        assertTrue("and its buttons", button.isImportantForAccessibility)
        assertFalse("not clickable: TalkBack reads them one by one inside it", view.isClickable || view.isLongClickable)
    }

    @Test
    fun nameForScreenReaders_namesAWidgetTheSystemDidNot_butKeepsTheSystemsName() {
        // No name from the system (no info for the widget): ours, and ours again once its app's name is read.
        view.nameForScreenReaders("Widget")
        assertEquals("Widget", view.contentDescription)
        assertTrue(view.isImportantForAccessibility)
        view.nameForScreenReaders("Reloj")
        assertEquals("Reloj", view.contentDescription)

        // The system's own name (as setAppWidget gives it, for a paused app too) stays.
        view.contentDescription = "Reloj (en pausa)"
        view.nameForScreenReaders("Reloj")
        assertEquals("Reloj (en pausa)", view.contentDescription)
    }

    @Test
    fun theMenuAction_runsTheLatestPlaces_andOnlyItsOwnPlaceTakesItOff() {
        val opened = mutableListOf<String>()
        val oldPlace = { opened += "old"; true }
        val newPlace = { opened += "new"; true }
        view.setMenuAction(MENU, oldPlace)
        // The widget moves: its new place sets its action before the old place lets go.
        view.setMenuAction(MENU, newPlace)
        view.clearMenuAction(oldPlace)

        val menu = actions().single { it.label == MENU }
        assertTrue(view.performAccessibilityAction(menu.id, null))
        assertEquals(listOf("new"), opened)
        assertTrue("still no long click of its own", actions().none { it.id == AccessibilityAction.ACTION_LONG_CLICK.id })

        view.clearMenuAction(newPlace)
        assertTrue(actions().none { it.label == MENU })
        assertFalse(view.performAccessibilityAction(menu.id, null))
        assertEquals(listOf("new"), opened)
    }

    /** The view's actions as a screen reader sees them. */
    private fun actions(): List<AccessibilityAction> = view.createAccessibilityNodeInfo().actionList

    private companion object {
        const val MENU = "Opciones del widget"
    }
}
