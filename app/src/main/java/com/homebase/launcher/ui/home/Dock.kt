package com.homebase.launcher.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.components.AppIcon
import com.homebase.launcher.ui.components.HomeDimens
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
 * An empty slot shows a faint outline; tap it to choose an app.
 *
 * With [dnd], apps can be dragged out of the dock and dropped into it: onto another dock app
 * swaps the two, onto an app from elsewhere takes its slot.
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
) {
    val target = rememberDropTarget(dnd) { DockDropTarget(apps.size) }
    val iconPx = with(LocalDensity.current) { HomeDimens.IconSize.toPx() }
    SideEffect { target.iconPx = iconPx }
    val session = dnd?.session
    val hovered = ((dnd?.hover as? Hover.Drop)?.spot as? DropSpot.Dock)?.slot

    Row(modifier.dropTarget(target).padding(horizontal = DockSidePadding), verticalAlignment = Alignment.CenterVertically) {
        apps.forEachIndexed { slot, app ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onGloballyPositioned { target.slot(slot, it) },
                contentAlignment = Alignment.Center,
            ) {
                if (hovered == slot) SlotHighlight()
                if (app != null) {
                    // The app being dragged out leaves its slot empty.
                    val lifted = session?.source == ItemSource.Dock(slot)
                    AppIcon(
                        app = app,
                        onClick = { bounds -> onClick(app, bounds) },
                        onLongClick = { bounds -> onLongClick(slot, app, bounds) },
                        showLabel = false,
                        badge = badgeFor(app),
                        badgeStyle = badgeStyle,
                        modifier = if (lifted) Modifier.graphicsLayer { alpha = 0f } else Modifier,
                    )
                } else {
                    EmptySlot(onClick = { onEmptySlotClick(slot) })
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

/** The dock as a drop target: apps only, into the slot under the finger. */
private class DockDropTarget(slots: Int) : DropTarget(DropTarget.PRIORITY_DOCK) {
    private val slots = arrayOfNulls<LayoutCoordinates>(slots)
    var iconPx = 0f

    fun slot(index: Int, coordinates: LayoutCoordinates) {
        if (index in slots.indices) slots[index] = coordinates
    }

    private fun slotBounds(index: Int): Rect? = slots.getOrNull(index)?.takeIf { it.isAttached }?.boundsInWindow()

    override fun hoverAt(p: Offset, session: DragSession): Hover {
        if (session.item !is DragItem.App) return Hover.Refuse(null)
        val slot = slots.indices.firstOrNull { i -> slotBounds(i)?.let { p.x >= it.left && p.x < it.right } == true }
        return if (slot == null) Hover.Refuse(null) else Hover.Drop(DropSpot.Dock(slot))
    }

    override fun landing(spot: DropSpot, session: DragSession): Rect? {
        val b = slotBounds((spot as? DropSpot.Dock)?.slot ?: return null) ?: return null
        val half = iconPx / 2f
        return Rect(b.center.x - half, b.center.y - half, b.center.x + half, b.center.y + half)
    }
}

@Composable
private fun EmptySlot(onClick: () -> Unit) {
    val description = stringResource(R.string.dock_add_app)
    Canvas(
        Modifier
            .size(HomeDimens.IconSize)
            .semantics { contentDescription = description }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        val stroke = 1.5.dp.toPx()
        drawRoundRect(
            color = Color.White.copy(alpha = 0.35f),
            topLeft = Offset(stroke, stroke),
            size = size.copy(width = size.width - 2 * stroke, height = size.height - 2 * stroke),
            cornerRadius = CornerRadius(size.minDimension * 0.3f),
            style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
        )
        val c = center
        val arm = size.minDimension * 0.14f
        drawLine(Color.White.copy(alpha = 0.5f), Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), stroke)
        drawLine(Color.White.copy(alpha = 0.5f), Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), stroke)
    }
}

/** The dock's height on the home screen (icons are vertically centred in it). */
val DockHeight = 104.dp
private val DockSidePadding = 12.dp

/** Space for the page dots between the pages and the dock. */
val PageIndicatorHeight = 32.dp
