package com.homebase.launcher.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.Selection
import com.homebase.launcher.ui.components.AppIcon
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.ui.components.LauncherItem
import com.homebase.launcher.ui.dnd.DragController
import com.homebase.launcher.ui.dnd.DragItem
import com.homebase.launcher.ui.dnd.DragSession
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.DropTarget
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.dropTarget
import com.homebase.launcher.ui.dnd.rememberDropTarget

/**
 * One UI's dock: the same apps on every home page, icons only, no background.
 *
 * Like One UI, the dock centres the apps it has and spaces them evenly: a slot left empty (an
 * app removed or uninstalled) leaves no gap and no placeholder. [apps] keeps every slot, though:
 * while something is dragged ([dnd]) each slot shows, empty ones blank, so an app can be dropped
 * into any of them. Onto another dock app swaps the two, onto an app from elsewhere on Home takes
 * its slot; an app from the Apps screen goes into an empty slot only. The dock re-spaces smoothly
 * whenever a slot opens or closes (a drag starting or ending, an app leaving or arriving), never
 * with a jump: every slot stays composed and only its share of the width changes.
 *
 * Without dragging, an empty slot is filled through TalkBack: while one is empty, the dock's apps
 * offer "Add app to dock", which calls [onEmptySlotClick] with the first empty slot.
 *
 * With [onAppsButton] (One UI's "Show Apps screen button on Home screen") the Apps button comes
 * after the apps, spaced like them; tapping it calls [onAppsButton].
 *
 * In selection mode ([selection]) the dock's apps have check circles and a tap ticks or unticks
 * one instead of opening it.
 */
@Composable
fun Dock(
    apps: List<AppEntry?>,
    badgeFor: (AppEntry) -> Int,
    badgeStyle: BadgeStyle,
    onClick: (AppEntry, Rect) -> Unit,
    onLongClick: (slot: Int, AppEntry, Rect) -> Unit,
    onEmptySlotClick: (slot: Int) -> Unit,
    modifier: Modifier = Modifier,
    dnd: DragController? = null,
    onAppsButton: (() -> Unit)? = null,
    selection: Selection? = null,
) {
    val target = rememberDropTarget(dnd) { DockDropTarget(apps.size) }
    val iconPx = with(LocalDensity.current) { HomeDimens.IconSize.toPx() }
    SideEffect {
        target.iconPx = iconPx
        target.shownKeys = apps.map { it?.key }
    }
    val session = dnd?.session
    val hovered = ((dnd?.hover as? Hover.Drop)?.spot as? DropSpot.Dock)?.slot
    // While something is dragged every slot shows, so it can go into an empty one too.
    val allSlots = session != null

    val addLabel = stringResource(R.string.dock_add_app)
    val firstEmpty = apps.indexOfFirst { it == null }
    val addApp = if (firstEmpty >= 0) Modifier.semantics {
        customActions = listOf(CustomAccessibilityAction(addLabel) { onEmptySlotClick(firstEmpty); true })
    } else Modifier

    Row(modifier.dropTarget(target).padding(horizontal = DockSidePadding), verticalAlignment = Alignment.CenterVertically) {
        apps.forEachIndexed { slot, app ->
            key(slot) {
                // A blank slot shows (and takes width) only while something is dragged.
                DockCell(open = app != null || allSlots, onMoved = { target.slot(slot, it) }, dnd = dnd) { shown ->
                    if (hovered == slot) SlotHighlight()
                    if (app != null) {
                        // The app being dragged out leaves its slot empty.
                        val lifted = session?.source == ItemSource.Dock(slot)
                        AppIcon(
                            app = app,
                            onClick = { bounds ->
                                if (selection != null) selection.toggle(app.key, ItemSource.Dock(slot)) else onClick(app, bounds)
                            },
                            onLongClick = { bounds -> onLongClick(slot, app, bounds) },
                            showLabel = false,
                            badge = badgeFor(app),
                            badgeStyle = badgeStyle,
                            selected = selection?.isSelected(app.key, ItemSource.Dock(slot)),
                            // An app put into a closed slot (not by dragging) fades in as the slot opens.
                            modifier = addApp.then(Modifier.graphicsLayer { alpha = if (lifted) 0f else shown() }),
                        )
                    }
                }
            }
        }
        // Nothing in the dock: nothing to see, but TalkBack can still add an app. It makes way
        // smoothly too (for the Apps button) when the slots open for a drag.
        val noApps = !allSlots && apps.isNotEmpty() && apps.all { it == null }
        key(EmptyDockKey) {
            DockCell(open = noApps) {
                if (noApps) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .semantics {
                                contentDescription = addLabel
                                role = Role.Button
                                onClick { onEmptySlotClick(0); true }
                            },
                    )
                }
            }
        }
        if (onAppsButton != null) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                AppsButton(onAppsButton)
            }
        }
    }
}

/**
 * One cell of the dock's row: an equal share of the width while [open], none while closed, and in
 * between for [DockRespaceMillis] as it opens or closes, so the other cells glide aside instead of
 * jumping. [content] gets how open the cell is (0 to 1; read it while drawing). [onMoved] gets the
 * cell's coordinates whenever it moves; while it moves under something being dragged ([dnd]), what
 * the finger is over is worked out again.
 */
@Composable
private fun RowScope.DockCell(
    open: Boolean,
    onMoved: (LayoutCoordinates) -> Unit = {},
    dnd: DragController? = null,
    content: @Composable BoxScope.(shown: () -> Float) -> Unit,
) {
    val target = if (open) 1f else 0f
    val share by animateFloatAsState(target, tween(DockRespaceMillis), label = "dockCell")
    val moving = share != target
    Box(
        Modifier
            // A closed cell takes no width at all; a weight has to stay above zero.
            .then(if (share > 0f) Modifier.weight(share.coerceAtLeast(MinCellShare)) else Modifier.width(0.dp))
            .fillMaxHeight()
            .onGloballyPositioned { c ->
                onMoved(c)
                if (moving) dnd?.targetsMoved()
            },
        contentAlignment = Alignment.Center,
    ) {
        content { share }
    }
}

/** How long the dock takes to re-space its apps as a slot opens or closes. */
internal const val DockRespaceMillis = 250

/** The smallest share of the width a cell takes while it opens or closes (a weight has to stay above zero). */
private const val MinCellShare = 0.001f

/** The key of the cell that stands in for an empty dock (after the slots' keys, 0 until the slot count). */
private const val EmptyDockKey = -1

/**
 * One UI's Apps button: a frosted icon-sized tile with a 3 x 3 grid of dots, no label (like the
 * dock's apps). TalkBack reads it as "Apps".
 */
@Composable
private fun AppsButton(onClick: () -> Unit) {
    LauncherItem(
        label = stringResource(R.string.home_apps_button),
        onClick = { onClick() },
        onLongClick = null,
        showLabel = false,
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(30)),
        ) {
            val dot = size.minDimension * 0.065f
            val step = size.minDimension * 0.2f
            for (row in -1..1) {
                for (column in -1..1) {
                    drawCircle(Color.White, radius = dot, center = center + Offset(column * step, row * step))
                }
            }
        }
    }
}

/** The frosted square behind a dock slot while a dragged app hovers over it. */
@Composable
private fun SlotHighlight() {
    Box(
        Modifier
            .size(HomeDimens.IconSize * 1.2f)
            .background(Color.White.copy(alpha = 0.28f), RoundedCornerShape(30)),
    )
}

/**
 * The dock as a drop target: apps only, into the slot under the finger. An app added from the Apps
 * screen ([DragSession.isCopy]) takes an empty slot only: over a slot whose app shows it's refused
 * and says so, so no dock app leaves the home screen unseen. A slot whose app doesn't show (hidden
 * or uninstalled) counts as empty.
 */
private class DockDropTarget(slots: Int) : DropTarget(DropTarget.PRIORITY_DOCK) {
    private val slots = arrayOfNulls<LayoutCoordinates>(slots)
    var iconPx = 0f

    /** The key of the app each slot shows; null where it shows none. */
    var shownKeys: List<String?> = emptyList()

    fun slot(index: Int, coordinates: LayoutCoordinates) {
        if (index in slots.indices) slots[index] = coordinates
    }

    private fun slotBounds(index: Int): Rect? = slots.getOrNull(index)?.takeIf { it.isAttached }?.boundsInWindow()

    override fun hoverAt(p: Offset, session: DragSession): Hover {
        if (session.item !is DragItem.App) return Hover.Refuse(null)
        val slot = slots.indices.firstOrNull { i -> slotBounds(i)?.let { p.x >= it.left && p.x < it.right } == true }
            ?: return Hover.Refuse(null)
        val held = shownKeys.getOrNull(slot)
        if (session.isCopy && held != null && held != session.item.ref) return Hover.Refuse(R.string.dnd_dock_slot_taken)
        return Hover.Drop(DropSpot.Dock(slot))
    }

    override fun landing(spot: DropSpot, session: DragSession): Rect? {
        val b = slotBounds((spot as? DropSpot.Dock)?.slot ?: return null) ?: return null
        val half = iconPx / 2f
        return Rect(b.center.x - half, b.center.y - half, b.center.x + half, b.center.y + half)
    }
}

/** The dock's height on the home screen (icons are vertically centred in it). */
val DockHeight = 104.dp
private val DockSidePadding = 12.dp

/** Space for the page dots between the pages and the dock. */
val PageIndicatorHeight = 32.dp
