package com.homebase.launcher.ui.dnd

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drag and drop on the home screen, One UI style.
 *
 * Long press an app, folder or widget: its menu opens as usual and the item tells this
 * controller it may be picked up ([arm]). If the finger then moves past touch slop, the menu
 * closes and the item lifts: a larger copy with a shadow follows the finger while its own place
 * stays empty. Lifting the finger drops it on whatever [DropTarget] is under it (a ring, the dock,
 * a widget page cell, a place in an open folder, the Remove bar...), saved through
 * [HomeActions.moveItem]; where it can't go, or when the touch is cancelled, it flies back.
 * Holding it at a page's left or right edge turns the page.
 *
 * The finger is followed by [dragAndDrop] at the root of the home screen, which sees every touch
 * before anything else and, once something is picked up, keeps the rest of the touch for itself:
 * no ring spins, no page swipes, no app drawer, no edit mode, no scrolling widget, and other
 * fingers are ignored.
 *
 * The Apps screen rearranges its own apps; while it does, [drawerDragStarted] shows "Add to Home"
 * at the top and holding an app there for a moment closes the Apps screen and carries on here.
 */
@Stable
class DragController internal constructor(private val ui: HomeUiState) {

    // ---- Set by the home screen while it shows (see HomeScreenContent) ----
    private var scope: CoroutineScope? = null
    internal var actions: HomeActions = object : HomeActions {}
    internal var model: HomeModel = HomeModel()
    internal var pager: PagerState? = null
    internal var haptics: HapticFeedback? = null
    internal var toast: (Int) -> Unit = {}
    internal var touchSlop = 18f
    /** An app icon's size in px; dragged apps and folders are drawn [LIFT_SCALE] times that. */
    internal var iconPx = 158f
    /** Holding an item this close to the pages' left or right edge turns the page. */
    internal var edgeZonePx = 70f
    /** The home pages' area in the window (pages turn only from there). */
    internal var pagesBounds: () -> Rect? = { null }
    /**
     * Where a rect on the home pages (window px, measured as they were laid out) is once they have
     * shrunk to make room for the bars ([makesRoom]).
     */
    internal var onShrunkPages: (Rect) -> Rect = { it }
    /** The home screen's root, for turning window px into its own. */
    internal var rootCoordinates: LayoutCoordinates? = null

    /** Whether a home screen is showing to drag on (a lone Apps screen in tests has none). */
    val isBound: Boolean get() = scope != null

    internal fun bind(scope: CoroutineScope) {
        this.scope = scope
    }

    internal fun unbind() {
        cancel()
        scope = null
    }

    // ---- What's being dragged (snapshot state, read by the pages, the dock and the overlay) ----

    /** The drag in progress, also while the dropped item settles. */
    var session by mutableStateOf<DragSession?>(null)
        private set

    /** What dropping now would do; null when the finger is over nothing that takes items. */
    var hover by mutableStateOf<Hover?>(null)
        private set

    /** The item is flying to where it was dropped (or back). */
    var isSettling by mutableStateOf(false)
        private set

    /** The dragged app can be uninstalled: the Uninstall bar shows next to Remove. */
    var canUninstall by mutableStateOf(false)
        private set

    /** The Apps screen is rearranging this app: "Add to Home" shows at the top. */
    var drawerApp by mutableStateOf<AppEntry?>(null)
        private set

    /**
     * Where the Apps screen has [drawerApp]'s icon (window px, before lifting), drawn here so it
     * stays above "Add to Home". Read it only in layout and draw lambdas.
     */
    internal var drawerIcon by mutableStateOf(Rect.Zero)
        private set

    /** The finger in window px. Read it only in layout and draw lambdas (it changes every frame). */
    var pointer by mutableStateOf(Offset.Zero)
        private set

    private val settle = Animatable(0f)
    private var settleFrom = Rect.Zero
    private var settleTo: Rect? = null

    /** Something is lifted (or settling): the home screen's own gestures stay off. */
    val isActive: Boolean get() = session != null

    val isDragging: Boolean get() = session != null && !isSettling

    /** Remove (and Uninstall) show at the top: something on the home screen is lifted, not dropped yet. */
    val showsBars: Boolean get() = session?.isCopy == false && !isSettling

    /**
     * The home pages shrink to keep clear of the bars ([showsBars]): from the lift until the
     * dropped item has landed, as where it lands is worked out on the shrunk pages.
     */
    val makesRoom: Boolean get() = session?.isCopy == false

    // ---- Not snapshot state: only touched by event handlers ----
    private var armed: Armed? = null
    private var claimed = false
    private var lastPointer = Offset.Zero
    private val targets = ArrayList<DropTarget>()
    private var hoverTarget: DropTarget? = null
    private var edgeDirection = 0
    private var edgeJob: Job? = null
    private var settleJob: Job? = null
    private var addToHomeJob: Job? = null

    private class Armed(
        val item: DragItem,
        val source: ItemSource,
        val bounds: Rect,
        val anchor: Offset,
        val sourcePage: Int?,
        val returnTo: Rect,
        val locked: Boolean,
    )

    internal fun register(target: DropTarget) {
        targets += target
    }

    internal fun unregister(target: DropTarget) {
        targets -= target
        if (hoverTarget === target) {
            hoverTarget = null
            hover = null
        }
    }

    // ---- Called by items ----

    /**
     * A long press on [item] (at [bounds], window px) opened its menu: moving the finger from here
     * picks it up. [sourcePage] is the home page it's on, [returnTo] where it flies back to.
     * Does nothing when no home screen is showing or in selection mode; while the home screen
     * layout is locked, moving only says so. The lock is the home screen's: the apps in one of the
     * Apps screen's folders still change places there, as the Apps screen's own apps do, and stay
     * in their folder ([keptInFolder]).
     */
    fun arm(item: DragItem, source: ItemSource, bounds: Rect, sourcePage: Int? = null, returnTo: Rect = bounds) {
        if (!isBound || session != null || ui.selection != null) return
        val inAppsScreenFolder = source is ItemSource.InFolder && LayoutMoves.isCopy(model.layout, source)
        val locked = model.settings.lockLayout && !inAppsScreenFolder
        armed = Armed(item, source, bounds, lastPointer, sourcePage, returnTo, locked)
        claimed = true
    }

    /**
     * Whether a long press may open a menu (or edit mode) now: not while something is lifted, nor
     * in selection mode, where a tap ticks apps and a long press does nothing.
     */
    fun allowsLongPress(): Boolean = session == null && ui.selection == null

    // ---- Called by the root gesture (window px) ----

    internal fun onDown(p: Offset) {
        armed = null
        claimed = false
        lastPointer = p
    }

    /** The finger moved; returns whether the rest of this touch is the drag's (consume it). */
    internal fun onMove(p: Offset): Boolean {
        lastPointer = p
        if (session != null) {
            if (!isSettling) moveTo(p)
            return true
        }
        val a = armed ?: return claimed
        if ((p - a.anchor).getDistance() <= touchSlop) return true
        armed = null
        if (a.locked) {
            toast(R.string.dnd_layout_locked)
            haptics?.performHapticFeedback(HapticFeedbackType.Reject)
        } else {
            start(a, p)
        }
        return true
    }

    /** The finger lifted (or the touch was cancelled: [cancelled]). */
    internal fun onUp(cancelled: Boolean = false) {
        armed = null
        claimed = false
        if (!isDragging) return
        if (cancelled) goBack() else drop()
    }

    // ---- Apps screen hand-over ----

    /** The Apps screen started rearranging [app]: "Add to Home" shows (not while the layout is locked). */
    internal fun drawerDragStarted(app: AppEntry?) {
        if (!isBound || app == null || model.settings.lockLayout || session != null) return
        drawerIcon = Rect.Zero
        drawerApp = app
    }

    /**
     * The app the Apps screen is rearranging is at [p] (window px), drawn at [icon] (window px).
     * Returns true when the finger is over "Add to Home" (the Apps screen should not rearrange
     * then); once held there long enough the home screen takes the drag over, closes the Apps
     * screen, and [isActive] turns true: the Apps screen should let go.
     */
    internal fun drawerDragMoved(p: Offset, icon: Rect): Boolean {
        val app = drawerApp ?: return false
        lastPointer = p
        drawerIcon = icon
        val over = targets.any { it is BarTarget && it.action == Hover.AddToHome && it.bounds()?.contains(p) == true }
        if (over) {
            if (hover != Hover.AddToHome) haptics?.performHapticFeedback(HapticFeedbackType.SegmentTick)
            hover = Hover.AddToHome
            if (addToHomeJob == null) {
                addToHomeJob = scope?.launch {
                    delay(ADD_TO_HOME_HOLD_MILLIS)
                    addToHomeJob = null
                    takeOverFromDrawer(app, icon)
                }
            }
        } else {
            if (hover == Hover.AddToHome) hover = null
            addToHomeJob?.cancel()
            addToHomeJob = null
        }
        return over
    }

    /** The Apps screen's drag ended (dropped there, cancelled, or taken over here). */
    internal fun drawerDragEnded() {
        addToHomeJob?.cancel()
        addToHomeJob = null
        drawerApp = null
        if (hover == Hover.AddToHome) hover = null
    }

    private fun takeOverFromDrawer(app: AppEntry, icon: Rect) {
        val p = lastPointer
        drawerApp = null
        hover = null
        val grab = grabOf(icon, p)
        session = DragSession(DragItem.App(app), ItemSource.Drawer, icon, grab, sourcePage = null, isCopy = true)
        pointer = p
        claimed = true
        haptics?.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        scope?.let { ui.drawer.close(it) }
        moveTo(p)
    }

    // ---- The drag ----

    private fun start(a: Armed, p: Offset) {
        val copy = LayoutMoves.isCopy(model.layout, a.source)
        val s = DragSession(a.item, a.source, a.bounds, grabOf(a.bounds, a.anchor), a.sourcePage, copy, a.returnTo)
        session = s
        pointer = p
        // Moving after the long press closes the menu, like One UI.
        ui.popup = null
        ui.widgetMenu = null
        // From the Apps screen (not rearranging) the drag goes straight to the home screen.
        if (a.source == ItemSource.Drawer) scope?.let { ui.drawer.close(it) }
        haptics?.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        canUninstall = false
        val app = s.app
        if (!copy && app != null) {
            scope?.launch {
                val can = withContext(Dispatchers.IO) { actions.canUninstall(app) }
                if (session === s) canUninstall = can
            }
        }
        moveTo(p)
    }

    private fun moveTo(p: Offset) {
        pointer = p
        val s = session ?: return
        // Leaving an open folder closes it (and the Apps screen behind one of its folders), unless
        // the app can't go anywhere else.
        if (ui.folder != null && s.source is ItemSource.InFolder && !keptInFolder(s)) {
            val panel = targets.firstOrNull { it is FolderPanelTarget }?.bounds()
            if (panel == null || !panel.contains(p)) {
                ui.folder = null
                if (ui.drawer.isVisible) scope?.let { ui.drawer.close(it) }
            }
        }
        updateHover(p)
        updateEdge(p)
    }

    private fun updateHover(p: Offset) {
        val s = session ?: return
        val pager = pager
        val page = if (pager == null || pager.isScrollInProgress) null else pager.currentPage
        val kept = keptInFolder(s)
        var found: Hover? = null
        var by: DropTarget? = null
        for (t in targets.sortedByDescending { it.priority }) {
            if (kept && t !is FolderPanelTarget) continue
            if (t.page != null && t.page != page) continue
            if (t.bounds()?.contains(p) != true) continue
            val h = t.hoverAt(p, s) ?: continue
            found = h
            by = t
            break
        }
        // Off its folder's panel it goes nowhere, and letting go there says why.
        if (kept && found == null) found = Hover.Refuse(R.string.dnd_layout_locked)
        if (by is BarTarget && hoverTarget !== by) haptics?.performHapticFeedback(HapticFeedbackType.SegmentTick)
        hover = found
        hoverTarget = by
    }

    /**
     * While the home screen layout is locked, an app from one of the Apps screen's folders (the
     * only thing picked up then, see [arm]) only changes places in that folder: leaving the panel
     * doesn't close it nor the Apps screen, and nothing on the home screen (a ring's gap, a cell's
     * outline, a dock slot) offers it a place it would refuse. Let go off the panel, it flies back
     * to its own cell ([goBack]) and the lock is named.
     */
    private fun keptInFolder(s: DragSession): Boolean =
        model.settings.lockLayout && s.isCopy && s.source is ItemSource.InFolder

    /** The drop targets moved under the finger (the home pages shrank or grew): what's under it now. */
    internal fun targetsMoved() {
        if (isDragging) updateHover(pointer)
    }

    /**
     * Shows nowhere the item would go while the targets under the finger slide away (an open
     * folder turning its page); [targetsMoved] asks again once they stop.
     */
    internal fun clearHover() {
        hover = null
        hoverTarget = null
    }

    private fun updateEdge(p: Offset) {
        val pages = pagesBounds()
        val direction = when {
            pages == null || !pages.contains(p) || ui.folder != null || ui.drawer.isVisible -> 0
            p.x < pages.left + edgeZonePx -> -1
            p.x > pages.right - edgeZonePx -> 1
            else -> 0
        }
        if (direction == edgeDirection) return
        edgeDirection = direction
        edgeJob?.cancel()
        edgeJob = null
        if (direction == 0) return
        edgeJob = scope?.launch {
            while (true) {
                delay(EDGE_HOLD_MILLIS)
                val pager = pager ?: break
                val next = pager.currentPage + direction
                if (next !in 0 until pager.pageCount) break
                clearHover()
                try {
                    pager.animateScrollToPage(next)
                } finally {
                    // Stopped halfway (dropped, cancelled, the finger left the edge): never left
                    // between two pages.
                    snapIfStopped(pager)
                }
                updateHover(pointer)
            }
        }
    }

    private fun stopEdge() {
        edgeJob?.cancel()
        edgeJob = null
        edgeDirection = 0
    }

    private fun drop() {
        val s = session ?: return
        stopEdge()
        val target = hoverTarget
        when (val h = hover) {
            is Hover.Drop -> when (actions.moveItem(s.item.ref, s.source, h.spot)) {
                MoveResult.MOVED -> {
                    haptics?.performHapticFeedback(HapticFeedbackType.Confirm)
                    if (h.spot == DropSpot.Remove) {
                        // A widget taken off the home screen is freed in the widget host, as the
                        // widget menu's Remove does, so its app stops updating it. The layout is
                        // saved by now: dying in between only leaves an id the next start frees.
                        (s.item as? DragItem.Widget)?.let { actions.widgetDelete(it.appWidgetId) }
                        settleTo(null)
                    } else {
                        settleTo(target?.landing(h.spot, s))
                    }
                }
                MoveResult.NO_ROOM -> {
                    toast(if (h.spot is DropSpot.Ring) R.string.dnd_no_room_ring else R.string.widgets_no_room)
                    goBack()
                }
                MoveResult.REFUSED -> {
                    // While the home screen layout is locked nothing goes on it (the drag stays in
                    // an Apps screen folder then, see keptInFolder: this is only a safety net).
                    if (model.settings.lockLayout && h.spot !is DropSpot.FolderPos) toast(R.string.dnd_layout_locked)
                    goBack()
                }
            }
            is Hover.Refuse -> {
                h.message?.let(toast)
                goBack()
            }
            Hover.Uninstall -> {
                // The system asks; the app stays where it was meanwhile.
                s.app?.let(actions::uninstall)
                goBack()
            }
            Hover.AddToHome, null -> goBack()
        }
    }

    /**
     * Flies the item back to where it came from (Apps screen items just fade: it's closed). An app
     * whose folder is still open goes back into its own cell there, not to the folder icon under
     * the panel. Nothing shows where it would have gone any more (a ring's gap, a folder's
     * shifted apps).
     */
    private fun goBack() {
        val s = session ?: return
        stopEdge()
        hover = null
        val folder = targets.filterIsInstance<FolderPanelTarget>().firstOrNull { it.isOpen() && it.holds(s) }
        if (folder != null) {
            if (!s.isCopy) haptics?.performHapticFeedback(HapticFeedbackType.Reject)
            return settleTo(folder.iconOf(s.item.ref))
        }
        if (s.isCopy) return settleTo(null)
        val page = s.sourcePage
        val pager = pager
        if (page != null && pager != null && pager.currentPage != page) scope?.launch { pager.animateScrollToPage(page) }
        haptics?.performHapticFeedback(HapticFeedbackType.Reject)
        val back = s.returnTo.takeUnless { it.isEmpty } ?: s.origin
        // From the home pages: to where the item is on them now, shrunk (they grow back once it's there).
        settleTo(if (page != null) onShrunkPages(back) else back)
    }

    /** Animates the shadow into [to], or shrinks and fades it out when null, then ends the drag. */
    private fun settleTo(to: Rect?) {
        val scope = scope ?: return finish()
        settleFrom = shadowRect()
        settleTo = to?.takeUnless { it.isEmpty }
        isSettling = true
        hoverTarget = null
        settleJob?.cancel()
        settleJob = scope.launch {
            try {
                settle.snapTo(0f)
                settle.animateTo(1f, tween(SETTLE_MILLIS, easing = FastOutSlowInEasing))
            } finally {
                finish()
            }
        }
    }

    private fun finish() {
        session = null
        hover = null
        hoverTarget = null
        isSettling = false
        canUninstall = false
        settleTo = null
    }

    /** Drops whatever is dragged without moving it (back, home, the screen turning off). */
    fun cancel() {
        armed = null
        claimed = false
        stopEdge()
        addToHomeJob?.cancel()
        addToHomeJob = null
        drawerApp = null
        settleJob?.cancel()
        settleJob = null
        finish()
    }

    // ---- The shadow (DragLayer) ----

    /** The size the dragged item is drawn at while it follows the finger. */
    internal fun liftedSize(s: DragSession): Size = when (s.item) {
        is DragItem.Widget -> s.origin.size * WIDGET_LIFT_SCALE
        else -> Size(iconPx * LIFT_SCALE, iconPx * LIFT_SCALE)
    }

    /** Where the dragged item is drawn now, window px. Reads [pointer]: call it from layout or draw only. */
    internal fun shadowRect(): Rect {
        val s = session ?: return Rect.Zero
        if (isSettling) {
            val t = settle.value
            val to = settleTo ?: (settleFrom.size * VANISH_SCALE).let { small ->
                Rect(settleFrom.center - Offset(small.width / 2f, small.height / 2f), small)
            }
            return lerp(settleFrom, to, t)
        }
        val size = liftedSize(s)
        return Rect(pointer - Offset(s.grab.x * size.width, s.grab.y * size.height), size)
    }

    /** The shadow's opacity: it fades only when it vanishes (removed, or from the Apps screen). */
    internal fun shadowAlpha(): Float = if (isSettling && settleTo == null) 1f - settle.value else 1f

    private fun grabOf(bounds: Rect, p: Offset): Offset =
        if (bounds.width <= 0f || bounds.height <= 0f) {
            Offset(0.5f, 0.5f)
        } else {
            Offset(((p.x - bounds.left) / bounds.width).coerceIn(0f, 1f), ((p.y - bounds.top) / bounds.height).coerceIn(0f, 1f))
        }

    companion object {
        /** Dragged apps and folders are drawn this much larger than on the home screen. */
        const val LIFT_SCALE = 1.12f
        const val WIDGET_LIFT_SCALE = 1.04f
        const val EDGE_HOLD_MILLIS = 600L
        const val ADD_TO_HOME_HOLD_MILLIS = 400L
        const val SETTLE_MILLIS = 220
        private const val VANISH_SCALE = 0.5f

        /**
         * A page turn whose coroutine was cancelled halfway (animateScrollToPage then leaves the
         * pages where they were) goes to the nearest page at once, so [pager] never stays between
         * two; not while something else scrolls it (going back to an item's own page, a swipe).
         * Not a suspend call: safe in a cancelled coroutine's finally.
         */
        internal fun snapIfStopped(pager: PagerState) {
            if (!pager.isScrollInProgress && pager.currentPageOffsetFraction != 0f) pager.requestScrollToPage(pager.currentPage)
        }
    }
}
