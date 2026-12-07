package com.homebase.launcher.ui.dnd

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * Somewhere a dragged item can go: a ring, the dock, the widget page's grid, the bars at the top,
 * an open folder. Registered with [DragController] while composed ([rememberDropTarget]); the
 * controller asks the top-most one under the finger what dropping there would do.
 *
 * All positions are window px. Targets are asked from event handlers, never during composition.
 */
abstract class DropTarget(internal val priority: Int) {
    /** Set by [dropTarget]: the area this target covers. */
    internal var coordinates: LayoutCoordinates? = null

    /** The home page this target is on, or null when it shows on every page (dock, bars, folders). */
    open val page: Int? get() = null

    /** The area under which the finger is over this target. */
    open fun bounds(): Rect? = coordinates?.takeIf { it.isAttached }?.boundsInWindow()

    /** What dropping [session]'s item at [p] would do, or null to let a target below answer. */
    abstract fun hoverAt(p: Offset, session: DragSession): Hover?

    /** Where the item settles after a drop at [spot] (its icon or cells), or null to just fade out. */
    open fun landing(spot: DropSpot, session: DragSession): Rect? = null

    companion object {
        /** Pages: the rings and the widget page. */
        const val PRIORITY_PAGE = 1
        const val PRIORITY_DOCK = 2
        /** The Remove, Uninstall and Add to Home bars at the top. */
        const val PRIORITY_BAR = 3
        /** An open folder, above everything else. */
        const val PRIORITY_FOLDER = 4
    }
}

/** Registers a target made by [create] with [controller] for as long as this is composed. */
@Composable
fun <T : DropTarget> rememberDropTarget(controller: DragController?, create: () -> T): T {
    val target = remember { create() }
    if (controller != null) {
        DisposableEffect(controller, target) {
            controller.register(target)
            onDispose { controller.unregister(target) }
        }
    }
    return target
}

/** Marks this element's area as [target]'s. */
fun Modifier.dropTarget(target: DropTarget): Modifier = onGloballyPositioned { target.coordinates = it }

/** A bar at the top that does one thing with whatever is dropped on it. */
internal class BarTarget(val action: Hover) : DropTarget(PRIORITY_BAR) {
    override fun hoverAt(p: Offset, session: DragSession): Hover = action
}

/**
 * An open folder's panel: dropping an app back on it leaves it in the folder. Moving out of it
 * closes the folder (see [DragController]).
 */
internal class FolderPanelTarget : DropTarget(PRIORITY_FOLDER) {
    override fun hoverAt(p: Offset, session: DragSession): Hover = Hover.Refuse(null)
}
