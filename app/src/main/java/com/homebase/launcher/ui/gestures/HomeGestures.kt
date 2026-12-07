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
}

/**
 * Home-level gestures, applied to the root of the home screen:
 *
 * - **Swipe up** anywhere (also starting on an app) opens the app drawer, following the finger.
 * - **Swipe down** opens the notification panel.
 * - **Long press** on empty space, or **pinch in**, opens edit mode.
 * - **Tap** on empty space is reported too (it leaves edit mode).
 *
 * Vertical swipes are decided in the Initial pass, before children: once the finger has moved
 * past touch slop mostly vertically, the swipe is taken and children see consumed events (the
 * pager and ring stop, widgets get a cancel). Horizontal movement is left to the pager and rings.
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
                total += change.positionChange()
                if (total.getDistance() <= slop) continue
                if (abs(total.y) <= abs(total.x) || claims.ownsVertical(down.id) || change.isConsumed) return@awaitEachGesture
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
        // Long press on empty space (Main pass: children have had their say).
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!callbacks.pressesEnabled() || down.isConsumed) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitLongPressCancel(down.id, down.position, slop) }
            when {
                ended == null -> if (!claims.ownsLongPress(down.id) && callbacks.pressesEnabled()) {
                    callbacks.onLongPress(down.position)
                    consumeUntilAllUp(PointerEventPass.Main)
                }
                ended == PressEnd.Tap -> callbacks.onTap(down.position)
                else -> Unit
            }
        }
    }

private enum class PressEnd { Tap, Cancelled }

/** Returns as soon as the touch stops being a long-press candidate: lifted cleanly (a tap) or anything else. */
private suspend fun AwaitPointerEventScope.awaitLongPressCancel(id: PointerId, start: Offset, slop: Float): PressEnd {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.count { it.pressed } > 1) return PressEnd.Cancelled
        val c = event.changes.firstOrNull { it.id == id } ?: return PressEnd.Cancelled
        if (c.isConsumed) return PressEnd.Cancelled
        if (!c.pressed) return PressEnd.Tap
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
