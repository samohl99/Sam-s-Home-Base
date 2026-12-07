package com.homebase.launcher.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.components.AppIcon
import com.homebase.launcher.ui.components.HomeDimens

/**
 * One UI's dock: the same apps on every home page, icons only, no background.
 * An empty slot shows a faint outline; tap it to choose an app.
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
) {
    Row(modifier.padding(horizontal = DockSidePadding), verticalAlignment = Alignment.CenterVertically) {
        apps.forEachIndexed { slot, app ->
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (app != null) {
                    AppIcon(
                        app = app,
                        onClick = { bounds -> onClick(app, bounds) },
                        onLongClick = { bounds -> onLongClick(slot, app, bounds) },
                        showLabel = false,
                        badge = badgeFor(app),
                        badgeStyle = badgeStyle,
                    )
                } else {
                    EmptySlot(onClick = { onEmptySlotClick(slot) })
                }
            }
        }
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
