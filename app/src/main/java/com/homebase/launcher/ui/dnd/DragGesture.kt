package com.homebase.launcher.ui.dnd

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.CancellationException

/**
 * Follows the finger for [controller], at the root of the home screen and before the home
 * screen's own gestures in the modifier chain. It runs in the Initial pass, so it sees each touch
 * before anything under it; it only watches until an item has been long-pressed ([DragController.arm]),
 * then keeps the rest of that touch (and any other finger) to itself by consuming it, so the
 * pages, rings, widgets, the app drawer swipe and edit mode see nothing more of it. Lifting the
 * finger drops the item; a cancelled touch puts it back where it came from.
 */
internal fun Modifier.dragAndDrop(controller: DragController): Modifier = this
    .onGloballyPositioned { controller.rootCoordinates = it }
    .pointerInput(controller) {
        fun window(p: Offset): Offset = controller.rootCoordinates?.takeIf { it.isAttached }?.localToWindow(p) ?: p
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            controller.touchSlop = viewConfiguration.touchSlop
            controller.onDown(window(down.position))
            var mine = false
            var othersDown = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        // A cancelled touch (ACTION_CANCEL: the screen turning off, a full-screen
                        // call or alarm on top, a system gesture taking the touch over) arrives as
                        // a release that is already consumed. A real lift is not: nothing sees it
                        // before this handler at the root. So read it before consuming anything.
                        val cancelled = change == null || change.isConsumed
                        if (mine || controller.isDragging) event.changes.forEach { it.consume() }
                        othersDown = event.changes.any { it.pressed }
                        controller.onUp(cancelled = cancelled)
                        break
                    }
                    if (controller.onMove(window(change.position))) mine = true
                    if (mine) event.changes.forEach { it.consume() }
                }
                // Fingers still down after the dragging one lifted stay ignored (only those:
                // once every finger is up, the next touch is a new gesture).
                if (mine && othersDown) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            } catch (e: CancellationException) {
                controller.onUp(cancelled = true)
                throw e
            }
        }
    }
