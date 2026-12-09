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
import com.homebase.launcher.ui.ItemSource
import kotlin.math.floor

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
 * An open folder's panel. One of the folder's own apps held over it goes to the cell under the
 * finger ([DropSpot.FolderPos]), the folder's other apps shifting along; anything else is refused
 * there. Moving out of the panel closes the folder (see [DragController]).
 *
 * The folder keeps its grid's geometry up to date here (window px): [grid] is the area of the
 * cells' pages, [gridPadding] its inner margin on the left and right, [cellHeight] a cell's height
 * (a cell's width is the rest of the grid's width over [columns]), [iconTop] and [iconSize] where
 * an app's icon is in its cell. [keys] are the apps it shows, in order, and [folderPage] the page
 * of cells showing; [pageMoving] says its pages are sliding to another (no cell is where it's
 * drawn then, so nothing is dropped there: the app goes back to its own cell).
 */
internal class FolderPanelTarget : DropTarget(PRIORITY_FOLDER) {
    var folderId: String = ""
    var keys: List<String> = emptyList()
    var grid: LayoutCoordinates? = null
    var gridPadding = 0f
    var columns = 4
    var cellsPerPage = 16
    var cellHeight = 0f
    var iconTop = 0f
    var iconSize = 0f
    var folderPage: () -> Int = { 0 }
    var pageMoving: () -> Boolean = { false }

    /** Whether the folder is open; while it closes, the panel takes nothing. */
    var isOpen: () -> Boolean = { true }

    override fun hoverAt(p: Offset, session: DragSession): Hover? {
        if (!isOpen()) return null
        if (!holds(session)) return Hover.Refuse(null)
        if (pageMoving()) return Hover.Refuse(null)
        val index = indexAt(p) ?: return Hover.Refuse(null)
        return Hover.Drop(DropSpot.FolderPos(folderId, index))
    }

    override fun landing(spot: DropSpot, session: DragSession): Rect? =
        (spot as? DropSpot.FolderPos)?.takeIf { it.folderId == folderId }?.let { iconRect(it.index) }

    /** Whether [session] is dragging one of this folder's apps. */
    fun holds(session: DragSession): Boolean =
        session.item is DragItem.App && (session.source as? ItemSource.InFolder)?.folderId == folderId

    /** Where app [ref] shows in the folder (its icon, window px), or null when it's on another page. */
    fun iconOf(ref: String): Rect? = keys.indexOf(ref).takeIf { it >= 0 }?.let(::iconRect)

    /**
     * The index (among the folder's apps) of the cell under [p] on the page showing; past the last
     * app (or on the "+" tile) it's the last app's. Null while the grid isn't laid out.
     */
    fun indexAt(p: Offset): Int? {
        if (keys.isEmpty()) return null
        val (area, cellWidth) = area() ?: return null
        val col = floor((p.x - area.left - gridPadding) / cellWidth).toInt().coerceIn(0, columns - 1)
        val row = floor((p.y - area.top) / cellHeight).toInt().coerceIn(0, cellsPerPage / columns - 1)
        return (folderPage() * cellsPerPage + row * columns + col).coerceIn(0, keys.size - 1)
    }

    /**
     * -1 or 1 while [p] is on the panel near the grid's left or right edge, where holding a dragged
     * app turns the folder's page (up to [EDGE_CELL_FRACTION] of a cell in); else 0.
     */
    fun edgeDirection(p: Offset): Int {
        if (!isOpen() || bounds()?.contains(p) != true) return 0
        val (area, cellWidth) = area() ?: return 0
        val zone = gridPadding + cellWidth * EDGE_CELL_FRACTION
        return when {
            p.x < area.left + zone -> -1
            p.x > area.right - zone -> 1
            else -> 0
        }
    }

    /** The icon of the app at [index] (window px), or null when it's on a page that isn't showing. */
    private fun iconRect(index: Int): Rect? {
        val (area, cellWidth) = area() ?: return null
        val cell = index - folderPage() * cellsPerPage
        if (cell !in 0 until cellsPerPage) return null
        val left = area.left + gridPadding + (cell % columns + 0.5f) * cellWidth - iconSize / 2f
        val top = area.top + (cell / columns) * cellHeight + iconTop
        return Rect(left, top, left + iconSize, top + iconSize)
    }

    /** The grid in window px and a cell's width, or null while it isn't laid out. */
    private fun area(): Pair<Rect, Float>? {
        val area = grid?.takeIf { it.isAttached }?.boundsInWindow() ?: return null
        val cellWidth = (area.width - 2f * gridPadding) / columns
        if (cellWidth <= 0f || cellHeight <= 0f) return null
        return area to cellWidth
    }

    private companion object {
        /** How far into the outer cells the page-turning edges reach: a bit under half a cell. */
        const val EDGE_CELL_FRACTION = 0.45f
    }
}
