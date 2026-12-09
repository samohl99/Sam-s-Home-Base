package com.homebase.launcher.ui.drawer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import com.homebase.launcher.ui.DrawerItem
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Rearranging the Apps screen in custom order, like One UI: long press an app (its menu opens),
 * then move the finger and the menu closes and the app follows the finger. The others make room
 * where it hovers; holding it near the left or right edge turns the page; dropping it on another
 * app's icon makes a folder of the two, on a folder's icon adds it to the folder.
 *
 * The composable side updates [items], [grid], [actions] and the other inputs each composition.
 */
@Stable
internal class DrawerDragController(
    private val scope: CoroutineScope,
    private val pager: PagerState,
    private val ui: HomeUiState,
) {
    // ---- Inputs (set from composition) ----

    /** The Apps screen's items as shown before any drag (on the Personal or Work tab: that tab's). */
    var items: List<DrawerItem> = emptyList()

    /**
     * The ids of the whole Apps screen in display order (both tabs), which [HomeActions.drawerMove]
     * counts in. Null: the same as [items].
     */
    var order: List<String>? = null

    /** Dropping an app on another app or a folder makes or fills a folder (not on the Work tab). */
    var foldersAllowed: Boolean = true
    var grid: DrawerGrid? = null
    var actions: HomeActions = object : HomeActions {}
    var newFolderName: String = ""
    /** Dragging is possible now (custom order, not searching, no menu). */
    var allowed: Boolean = false
    var haptics: HapticFeedback? = null
    /** Called with the order to show until the model catches up with a drop. */
    var onCommitted: (List<String>) -> Unit = {}
    /** The pages' coordinates, for telling the home screen where the dragged app is. */
    var pagesCoordinates: LayoutCoordinates? = null

    // ---- Drag state (read by the pages and the drag shadow) ----

    var dragged by mutableStateOf<DrawerItem?>(null)
        private set

    /** The finger, in the pages' coordinates. */
    var position by mutableStateOf(Offset.Zero)
        private set

    /** Where the finger holds the icon, from the icon's top-left corner. */
    var grabOffset by mutableStateOf(Offset.Zero)
        private set

    /** Where the dragged item would land, as an index in [items]. */
    var targetIndex by mutableIntStateOf(-1)
        private set

    /** The app or folder the dragged app would be dropped into. */
    var folderTargetId by mutableStateOf<String?>(null)
        private set

    val isDragging: Boolean get() = dragged != null

    /** The home screen draws the dragged app (over its "Add to Home" bar), not the pages. */
    val shadowOnHome: Boolean get() = dragged is DrawerItem.App && ui.dnd.drawerApp != null

    private var fromIndex = -1
    private var pendingIndex = -1
    private var reorderJob: Job? = null
    private var edgeJob: Job? = null
    private var edgeDirection = 0
    /** The app is held over "Add to Home": nothing here makes room for it. */
    private var overAddToHome = false

    /** [list] as it shows now: with the dragged item taken out and put back at [targetIndex]. */
    fun display(list: List<DrawerItem>): List<DrawerItem> {
        val d = dragged ?: return list
        val rest = list.filterNot { it.id == d.id }
        if (rest.size == list.size) return list
        return rest.toMutableList().apply { add(targetIndex.coerceIn(0, size), d) }
    }

    fun canStart(): Boolean = allowed && ui.drawer.isOpen && !ui.drawer.isDragging && !ui.hasOverlay && !pager.isScrollInProgress

    /** Index in [items] of the app or folder under [p] on the current page, if any. */
    fun itemIndexAt(p: Offset): Int? {
        val g = grid ?: return null
        val slot = g.slotAt(p)
        if (!g.isOnItem(slot, p)) return null
        return (pager.currentPage * g.perPage + slot).takeIf { it < items.size }
    }

    /** The finger has rested on [index] for a long press. Apps open their menu by themselves. */
    fun onLongPress(index: Int) {
        if (items.getOrNull(index) is DrawerItem.FolderItem) haptics?.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    /** Starts dragging the item at [index], grabbed at [down]; false if it's gone. */
    fun start(index: Int, down: Offset, p: Offset): Boolean {
        val g = grid ?: return false
        val item = items.getOrNull(index) ?: return false
        ui.popup = null // moving after the long press closes the app's menu, like One UI
        fromIndex = index
        targetIndex = index
        pendingIndex = -1
        folderTargetId = null
        grabOffset = down - g.iconTopLeft(index - pager.currentPage * g.perPage)
        position = p
        dragged = item
        // An app can also be taken to the home screen ("Add to Home" at the top).
        ui.dnd.drawerDragStarted((item as? DrawerItem.App)?.app)
        return true
    }

    fun move(p: Offset) {
        val item = dragged ?: return
        val g = grid ?: return
        position = p
        // Held over "Add to Home" long enough, the home screen has taken the app over.
        if (ui.dnd.isActive) return reset()
        val icon = Rect(toWindow(p - grabOffset), Size(g.iconSize.toFloat(), g.iconSize.toFloat()))
        overAddToHome = ui.dnd.drawerDragMoved(toWindow(p), icon)
        if (overAddToHome) {
            cancelReorder()
            folderTargetId = null
            updateEdge(Offset(g.width / 2f, p.y), g)
            return
        }
        updateEdge(p, g)
        if (pager.isScrollInProgress) return
        val slot = g.slotAt(p)
        val index = pager.currentPage * g.perPage + slot
        val under = display(items).getOrNull(index)
        if (under != null && under.id != item.id && item is DrawerItem.App && foldersAllowed && g.isOnIconCenter(slot, p)) {
            cancelReorder()
            folderTargetId = under.id
            return
        }
        folderTargetId = null
        val to = index.coerceAtMost(items.size - 1)
        if (to == targetIndex) {
            cancelReorder()
            return
        }
        if (to == pendingIndex && reorderJob?.isActive == true) return
        // Make room only once the finger settles, so passing over items doesn't shuffle them.
        reorderJob?.cancel()
        pendingIndex = to
        reorderJob = scope.launch {
            delay(REORDER_DELAY_MILLIS)
            targetIndex = to
            pendingIndex = -1
        }
    }

    /** The finger lifted: move the item, or make or fill a folder. */
    fun drop() {
        val item = dragged ?: return
        // Let go over "Add to Home" before it took the app: nothing moves.
        if (overAddToHome) return reset()
        val target = folderTargetId?.let { id -> items.firstOrNull { it.id == id } }
        val to = if (pendingIndex >= 0) pendingIndex else targetIndex
        val ids = items.map { it.id }
        when {
            item is DrawerItem.App && target is DrawerItem.App -> {
                // Put the two side by side first so the new folder takes the target's place.
                actions.drawerMove(item.id, indexInOrder(item.id, ids.indexOf(target.id)))
                actions.folderCreate(newFolderName, listOf(target.app.key, item.app.key), inDrawer = true)
                onCommitted(ids - item.id)
            }
            item is DrawerItem.App && target is DrawerItem.FolderItem -> {
                actions.folderAdd(target.id, listOf(item.app.key))
                onCommitted(ids - item.id)
            }
            to >= 0 && to != fromIndex -> {
                actions.drawerMove(item.id, indexInOrder(item.id, to))
                onCommitted(ids.toMutableList().apply { remove(item.id); add(to.coerceIn(0, size), item.id) })
            }
        }
        reset()
    }

    /**
     * [to], where [ref] goes among [items] (one tab), as an index in the whole Apps screen's
     * [order]: [ref] goes just before the item that now follows it on the tab, or just after the
     * one before it at the tab's end. With no tabs that is [to] itself.
     */
    private fun indexInOrder(ref: String, to: Int): Int {
        val all = order ?: return to
        val tab = items.map { it.id }.toMutableList().apply {
            remove(ref)
            add(to.coerceIn(0, size), ref)
        }
        val at = tab.indexOf(ref)
        val rest = all.filter { it != ref }
        tab.getOrNull(at + 1)?.let { next -> rest.indexOf(next).takeIf { it >= 0 }?.let { return it } }
        tab.getOrNull(at - 1)?.let { previous -> rest.indexOf(previous).takeIf { it >= 0 }?.let { return it + 1 } }
        return to
    }

    fun cancel() = reset()

    private fun cancelReorder() {
        reorderJob?.cancel()
        reorderJob = null
        pendingIndex = -1
    }

    private fun reset() {
        if (dragged != null) ui.dnd.drawerDragEnded()
        overAddToHome = false
        cancelReorder()
        edgeJob?.cancel()
        edgeJob = null
        edgeDirection = 0
        folderTargetId = null
        dragged = null
        targetIndex = -1
        fromIndex = -1
    }

    private fun toWindow(p: Offset): Offset = pagesCoordinates?.takeIf { it.isAttached }?.localToWindow(p) ?: p

    private fun updateEdge(p: Offset, g: DrawerGrid) {
        val direction = when {
            p.x < g.edgeZone -> -1
            p.x > g.width - g.edgeZone -> 1
            else -> 0
        }
        if (direction == edgeDirection) return
        edgeDirection = direction
        edgeJob?.cancel()
        if (direction == 0) return
        edgeJob = scope.launch {
            while (true) {
                delay(EDGE_FLIP_DELAY_MILLIS)
                val next = pager.currentPage + direction
                if (next !in 0 until pager.pageCount) break
                cancelReorder()
                folderTargetId = null
                pager.animateScrollToPage(next)
            }
        }
    }

    private companion object {
        const val REORDER_DELAY_MILLIS = 150L
        const val EDGE_FLIP_DELAY_MILLIS = 600L
    }
}

/**
 * Long press then drag on the pages (see [DrawerDragController]). Runs in the Initial pass so
 * that once a drag starts, the pager and the icon under the finger see only consumed events.
 * Before that it only watches, so taps, long presses and page swipes work as usual.
 */
internal fun Modifier.drawerReorderGesture(controller: DrawerDragController): Modifier = pointerInput(controller) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!controller.canStart()) return@awaitEachGesture
        val index = controller.itemIndexAt(down.position) ?: return@awaitEachGesture
        val slop = viewConfiguration.touchSlop

        // 1. The finger has to rest for a long press: null when the time ran out with it still down.
        val interrupted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var still = true
            while (still) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                still = change != null && change.pressed && !change.isConsumed &&
                    event.changes.count { it.pressed } == 1 &&
                    (change.position - down.position).getDistance() <= slop
            }
            true
        }
        if (interrupted != null) return@awaitEachGesture
        controller.onLongPress(index)

        // 2. Moving past the touch slop picks the item up; lifting drops it. A cancelled touch (a
        // call or the lock screen coming up, the screen turning off, a parent taking the touch)
        // arrives as a release that is already consumed: then the item goes back, like Launcher3.
        var dragging = false
        var ended = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    if (dragging) {
                        val cancelled = change.isConsumed
                        change.consume()
                        ended = true
                        if (cancelled) controller.cancel() else controller.drop()
                    }
                    return@awaitEachGesture
                }
                if (!dragging && (change.position - down.position).getDistance() > slop) {
                    if (!controller.start(index, down.position, change.position)) return@awaitEachGesture
                    dragging = true
                }
                if (dragging) {
                    controller.move(change.position)
                    event.changes.forEach { it.consume() }
                    // The home screen took the app over ("Add to Home"): the rest of the touch is its.
                    if (!controller.isDragging) {
                        ended = true
                        return@awaitEachGesture
                    }
                }
            }
        } finally {
            // The pointer went away, or the gesture was cancelled (the pages left the screen): nothing moves.
            if (dragging && !ended) controller.cancel()
        }
    }
}
