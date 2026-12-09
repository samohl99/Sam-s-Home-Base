package com.homebase.launcher.widgets

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.homebase.launcher.R
import kotlin.math.hypot

/**
 * A hosted widget, like Launcher3's LauncherAppWidgetHostView:
 *
 * - Detects a long press itself ([onLongPress]), watching every touch on its way to the widget's
 *   own views, so a long press works on buttons and lists inside the widget too. Once it fires,
 *   the widget's views get a cancel (no click on release).
 * - Knows whether the widget holds a vertically scrolling list ([isScrollable]), so the home
 *   screen lets vertical drags scroll it instead of opening the app drawer.
 * - Tells the provider its size in dp ([updateSizeDp]) only when it changes.
 * - Is the widget's one screen-reader item: named after the widget, with the widget's menu as an
 *   action ([setMenuAction]), and the widget's own texts and buttons read inside it.
 */
class LauncherAppWidgetHostView(context: Context) : AppWidgetHostView(context) {

    /** Called on the main thread when the widget is long-pressed. */
    var onLongPress: (() -> Unit)? = null

    private val longPress = CheckLongPressHelper(this) {
        // Keep the rest of this touch (the pager, the widget's own scrolling) away from the widget.
        parent?.requestDisallowInterceptTouchEvent(true)
        onLongPress?.invoke()
    }

    /** The widget contains a list or scroll view (checked on every layout, like Launcher3). */
    var isScrollable: Boolean = false
        private set

    private var lastSize: SizeF? = null

    /** The menu action's owner (see [setMenuAction]) and its id among the view's actions. */
    private var menuAction: (() -> Boolean)? = null
    private var menuActionId = NO_ID

    /** The name [nameForScreenReaders] gave the view last. */
    private var ownName: CharSequence? = null

    init {
        // Our own long-press handling replaces the framework's focus highlight and long click.
        isLongClickable = false
        defaultFocusHighlightEnabled = false
        // Left important for accessibility (its name makes it so): TalkBack must find the widget by
        // touch too, also over a picture or a blank part of it. Not clickable, so TalkBack still
        // reads the widget's own texts and buttons one by one inside it.
    }

    /**
     * Names the widget for screen readers ("Reloj digital"), unless the system already has: the
     * framework's name from setAppWidget stays (it also says when the widget's app is paused).
     */
    fun nameForScreenReaders(name: CharSequence) {
        val current = contentDescription
        if (current.isNullOrBlank() || current == ownName) {
            ownName = name
            contentDescription = name
        }
    }

    /**
     * Offers the widget's menu to screen readers and switch users as an action named [label]
     * ("Widget options"), which runs [action] (true when the menu opened). The view moves between
     * places on the home screen, and a new place sets its action before the old one lets go, so
     * [clearMenuAction] only takes off the action it is given.
     */
    fun setMenuAction(label: CharSequence, action: () -> Boolean) {
        if (menuActionId != NO_ID) ViewCompat.removeAccessibilityAction(this, menuActionId)
        menuAction = action
        menuActionId = ViewCompat.addAccessibilityAction(this, label) { _, _ -> menuAction?.invoke() ?: false }
    }

    /** Takes the menu action off, if [action] is still the one set (see [setMenuAction]). */
    fun clearMenuAction(action: () -> Boolean) {
        if (menuAction !== action) return
        menuAction = null
        if (menuActionId != NO_ID) ViewCompat.removeAccessibilityAction(this, menuActionId)
        menuActionId = NO_ID
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        longPress.onTouchEvent(ev)
        return longPress.hasPerformedLongPress
    }

    @SuppressLint("ClickableViewAccessibility") // screen readers open the menu through its action (setMenuAction)
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        longPress.onTouchEvent(ev)
        // Keep receiving this touch so a release cancels the pending long press.
        return true
    }

    override fun cancelLongPress() {
        super.cancelLongPress()
        longPress.cancel()
    }

    override fun onDetachedFromWindow() {
        longPress.cancel()
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        try {
            super.onLayout(changed, left, top, right, bottom)
        } catch (e: RuntimeException) {
            // A broken widget layout must not take the home screen down with it.
            Log.w(TAG, "Widget layout failed", e)
        }
        isScrollable = hasVerticalScroller(this)
    }

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        try {
            super.updateAppWidget(remoteViews)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Widget update failed", e)
        }
    }

    /** Gives the provider the widget's size in dp (Android 12+ size list). Skipped when unchanged. */
    fun updateSizeDp(widthDp: Float, heightDp: Float) {
        if (widthDp <= 0f || heightDp <= 0f) return
        val size = SizeF(widthDp, heightDp)
        if (size == lastSize) return
        lastSize = size
        try {
            updateAppWidgetSize(Bundle(), listOf(size))
        } catch (e: RuntimeException) {
            // Binder failures (provider process gone, transaction too large) only cost a resize.
            Log.w(TAG, "Can't tell widget $appWidgetId its size", e)
        }
    }

    override fun getErrorView(): View = TextView(context).apply {
        setText(R.string.widgets_cant_load)
        gravity = Gravity.CENTER
        setTextColor(0xE6FFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
        setBackgroundResource(R.drawable.ic_widget_error_background)
    }

    private companion object {
        const val TAG = "LauncherWidgetView"

        /** Lists (ListView, GridView, StackView…) and scroll views scroll vertically inside a widget. */
        fun hasVerticalScroller(view: View): Boolean {
            if (view is AdapterView<*> || view is ScrollView) return true
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    if (hasVerticalScroller(view.getChildAt(i))) return true
                }
            }
            return false
        }
    }
}

/**
 * Launcher3's CheckLongPressHelper: starts a timer on touch down and fires after the system's
 * long-press timeout unless the finger lifts, moves past touch slop, a second finger lands, or the
 * touch is cancelled.
 */
internal class CheckLongPressHelper(private val view: View, private val onLongPress: () -> Unit) {

    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
    private val timeout = ViewConfiguration.getLongPressTimeout().toLong()
    private var downX = 0f
    private var downY = 0f
    private var pending: Runnable? = null

    /** The current touch has already been taken as a long press. */
    var hasPerformedLongPress = false
        private set

    fun onTouchEvent(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancel()
                hasPerformedLongPress = false
                downX = ev.x
                downY = ev.y
                val check = Runnable { perform() }
                pending = check
                view.postDelayed(check, timeout)
            }
            MotionEvent.ACTION_MOVE -> if (pending != null && hypot(ev.x - downX, ev.y - downY) > slop) cancel()
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cancel()
        }
    }

    fun cancel() {
        pending?.let(view::removeCallbacks)
        pending = null
    }

    private fun perform() {
        pending = null
        if (!view.isAttachedToWindow || hasPerformedLongPress) return
        hasPerformedLongPress = true
        onLongPress()
    }
}
