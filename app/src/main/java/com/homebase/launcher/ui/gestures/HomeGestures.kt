package com.homebase.launcher.ui.gestures

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lets things on the home screen tell the home-level gestures "this touch is mine".
 *
 * The home screen listens for a long press on empty space (edit mode) and for vertical swipes
 * (app drawer, notification panel). An app icon, a widget or the ring claims the touch when it
 * starts, so a long press there opens that item's menu instead, and a scrollable widget keeps
 * its vertical scrolling. Claims last for one gesture.
 */
@Stable
class TouchClaims {
    private val longPress = HashSet<PointerId>()
    private val vertical = HashSet<PointerId>()

    /** The long press of this touch belongs to an item (app menu, widget menu). */
    fun claimLongPress(id: PointerId) {
        longPress += id
    }

    /** Vertical movement of this touch belongs to an item (a scrolling widget). */
    fun claimVertical(id: PointerId) {
        vertical += id
    }

    fun ownsLongPress(id: PointerId) = id in longPress
    fun ownsVertical(id: PointerId) = id in vertical

    internal fun reset() {
        longPress.clear()
        vertical.clear()
    }
}

/** No-op claims outside a home screen (previews, tests of single components). */
val LocalTouchClaims = staticCompositionLocalOf { TouchClaims() }

/** Claims the long press of every touch that starts on this element (see [TouchClaims]). */
fun Modifier.claimsLongPress(claims: TouchClaims): Modifier = pointerInput(claims) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        claims.claimLongPress(down.id)
    }
}

/** Callbacks of [homeGestures]. */
interface HomeGestureCallbacks {
    /** Whether swipes and pinch are live now (only the home pages showing, not in edit mode). */
    fun swipesEnabled(): Boolean

    /** Whether long press and tap on empty space are live now. */
    fun pressesEnabled(): Boolean

    /** Finger moved up (negative [dy], px) or back down during a swipe that started upward. */
    fun onSwipeUp(dy: Float)

    /** The upward swipe ended with [velocityY] px/s (negative = up). */
    fun onSwipeUpEnd(velocityY: Float)

    /** A swipe that started downward. Called once. */
    fun onSwipeDown()

    /** Long press on empty space, at [position] (local px). */
    fun onLongPress(position: Offset)

    /** Two fingers pinched together. */
    fun onPinchIn()

    /** A tap that nothing else handled (empty space), at [position] (local px). */
    fun onTap(position: Offset) {}

    /** Whether a double tap on empty space is live now (double tap to turn off screen). */
    fun doubleTapEnabled(): Boolean = false

    /** Two quick taps on empty space, close together, while [doubleTapEnabled]. */
    fun onDoubleTap() {}
}

/**
 * Home-level gestures, applied to the root of the home screen:
 *
 * - **Swipe up** anywhere (also starting on an app) opens the app drawer, following the finger.
 * - **Swipe down** opens the notification panel.
 * - **Long press** on empty space, or **pinch in**, opens edit mode.
 * - **Tap** on empty space is reported too (it leaves edit mode).
 * - **Double tap** on empty space, when [HomeGestureCallbacks.doubleTapEnabled] (turns the screen off).
 *
 * Vertical swipes are decided in the Initial pass, before children: once the finger has moved
 * past touch slop mostly vertically, the swipe is taken and children see consumed events (the
 * pager and ring stop, widgets get a cancel). Horizontal movement is left to the pager and rings.
 * A finger held still until the long-press timeout makes a long press (an item's menu or edit
 * mode), never a swipe: moving it afterwards opens neither the app drawer nor the notification panel.
 * Long press is decided in the Main pass, after children, so items that claimed the touch win.
 */
fun Modifier.homeGestures(claims: TouchClaims, callbacks: HomeGestureCallbacks): Modifier = this
    .pointerInput(claims, callbacks) {
        // Vertical swipes and pinch.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            claims.reset()
            if (!callbacks.swipesEnabled()) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val longPress = viewConfiguration.longPressTimeoutMillis
            var total = Offset.Zero
            var pinchStart = 0f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size >= 2) {
                    // Pinch: compare the distance between the first two fingers with where it started.
                    val d = (pressed[0].position - pressed[1].position).getDistance()
                    if (pinchStart == 0f) pinchStart = d
                    if (pinchStart > 0f && d < pinchStart * PINCH_IN_RATIO) {
                        event.changes.forEach { it.consume() }
                        callbacks.onPinchIn()
                        consumeUntilAllUp(PointerEventPass.Initial)
                        return@awaitEachGesture
                    }
                    continue
                }
                if (pinchStart > 0f) {
                    if (pressed.isEmpty()) return@awaitEachGesture
                    continue // one finger left after a non-pinch; ignore the rest
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                if (!change.pressed) return@awaitEachGesture
                // Held still until the long press: it's a long press (menu, edit mode), not a swipe.
                // A still finger sends no events, so this shows at the first move after the timeout.
                if (change.uptimeMillis - down.uptimeMillis >= longPress && total.getDistance() <= slop) return@awaitEachGesture
                total += change.positionChange()
                if (total.getDistance() <= slop) continue
                if (abs(total.y) <= abs(total.x) || claims.ownsVertical(down.id) || change.isConsumed) return@awaitEachGesture
                // Something may have opened since the finger went down (a menu, edit mode, a drag).
                if (!callbacks.swipesEnabled()) return@awaitEachGesture
                change.consume()
                if (total.y > 0f) {
                    callbacks.onSwipeDown()
                    consumeUntilAllUp(PointerEventPass.Initial)
                    return@awaitEachGesture
                }
                // Swipe up: the drawer follows the finger from here.
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                tracker.addPosition(change.uptimeMillis, change.position)
                callbacks.onSwipeUp(total.y)
                while (true) {
                    val next = awaitPointerEvent(PointerEventPass.Initial)
                    val c = next.changes.firstOrNull { it.id == down.id }
                    if (c == null || !c.pressed) break
                    tracker.addPosition(c.uptimeMillis, c.position)
                    callbacks.onSwipeUp(c.positionChange().y)
                    next.changes.forEach { it.consume() }
                }
                callbacks.onSwipeUpEnd(tracker.calculateVelocity().y)
                return@awaitEachGesture
            }
        }
    }
    .pointerInput(claims, callbacks) {
        // Long press and taps on empty space (Main pass: children have had their say).
        val doubleTapSlop = DoubleTapSlop.toPx()
        // The last tap on empty space that may start a double tap; any other touch forgets it.
        var lastTap: EmptyTap? = null
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val previous = lastTap
            lastTap = null
            if (!callbacks.pressesEnabled() || down.isConsumed) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitLongPressCancel(down.id, down.position, slop) }
            when (ended) {
                null -> if (!claims.ownsLongPress(down.id) && callbacks.pressesEnabled()) {
                    callbacks.onLongPress(down.position)
                    consumeUntilAllUp(PointerEventPass.Main)
                }
                is PressEnd.Tap -> {
                    // Asked before onTap, which may leave edit mode: the tap that leaves it doesn't count.
                    // A ring app claims its touch without consuming it: tapping it isn't empty space.
                    val canDouble = callbacks.doubleTapEnabled() && !claims.ownsLongPress(down.id)
                    callbacks.onTap(down.position)
                    if (!canDouble) return@awaitEachGesture
                    val second = previous != null &&
                        down.uptimeMillis - previous.upTime in viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis &&
                        (down.position - previous.position).getDistance() <= doubleTapSlop
                    if (second) callbacks.onDoubleTap() else lastTap = EmptyTap(down.position, ended.upTime)
                }
                PressEnd.Cancelled -> Unit
            }
        }
    }

private sealed interface PressEnd {
    /** Lifted cleanly, at [upTime] (uptime ms). */
    class Tap(val upTime: Long) : PressEnd
    data object Cancelled : PressEnd
}

/** A tap on empty space: where it went down and when it lifted (uptime ms). */
private class EmptyTap(val position: Offset, val upTime: Long)

/** Returns as soon as the touch stops being a long-press candidate: lifted cleanly (a tap) or anything else. */
private suspend fun AwaitPointerEventScope.awaitLongPressCancel(id: PointerId, start: Offset, slop: Float): PressEnd {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.count { it.pressed } > 1) return PressEnd.Cancelled
        val c = event.changes.firstOrNull { it.id == id } ?: return PressEnd.Cancelled
        if (c.isConsumed) return PressEnd.Cancelled
        if (!c.pressed) return PressEnd.Tap(c.uptimeMillis)
        if ((c.position - start).getDistance() > slop) return PressEnd.Cancelled
    }
}

private suspend fun AwaitPointerEventScope.consumeUntilAllUp(pass: PointerEventPass) {
    do {
        val event = awaitPointerEvent(pass)
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}

/** A pinch counts once the fingers are this much closer than where they started. */
private const val PINCH_IN_RATIO = 0.75f

/** The second tap of a double tap lands this close to the first (Android's double tap slop). */
private val DoubleTapSlop = 100.dp
