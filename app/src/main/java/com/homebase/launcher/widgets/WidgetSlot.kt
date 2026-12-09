package com.homebase.launcher.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetMenuRequest
import com.homebase.launcher.ui.WidgetTarget
import com.homebase.launcher.ui.components.homeContentColor
import com.homebase.launcher.ui.components.homeLabelStyle

/** Corner radius of the empty slot's outline (One UI's widget corner). */
private val SlotCorner = 24.dp

/**
 * Page 1's widget slot above the ring: one 4 x 1 row showing [HomeModel.layout]'s slot widget.
 * Empty, it's a faint dashed outline; tapping it opens the widget picker for one-row widgets and
 * long-pressing it opens edit mode, as on any empty space. Long-pressing the widget opens its menu.
 */
@Composable
fun WidgetSlot(model: HomeModel, ui: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val host = rememberWidgetHost()
    val density = LocalDensity.current
    WidgetPlacementEffect(host, model, actions, WidgetTarget.SLOT)
    WidgetSlotCleanupEffect(host, model, actions)

    val id = model.layout.slotWidgetId
    Box(
        modifier.onSizeChanged { with(density) { host.slotSizeDp = it.width.toDp().value to it.height.toDp().value } },
        contentAlignment = Alignment.Center,
    ) {
        if (id == null) {
            EmptySlot(
                // In selection mode taps only tick apps.
                onClick = { if (ui.selection == null) ui.sheet = SheetRequest.Widgets(WidgetTarget.SLOT) },
                onLongClick = { if (ui.dnd.allowsLongPress()) ui.editMode = true },
            )
        } else {
            // A narrow widget that can't stretch keeps its width, centred (like One UI).
            val columns = remember(host, id, host.cells) {
                host.providerInfo(id)?.let { info ->
                    WidgetSizes.slotColumns(WidgetSizes.spans(WidgetSizeSpec.from(info, density.density), host.cells ?: WidgetGrid.DefaultCells))
                } ?: WidgetGrid.SLOT_COLUMNS
            }
            HostedWidget(
                appWidgetId = id,
                ui = ui,
                onLongPress = { bounds -> ui.widgetMenu = WidgetMenuRequest(null, id, bounds) },
                host = host,
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(columns / WidgetGrid.SLOT_COLUMNS.toFloat()),
            )
        }
    }
}

/**
 * The empty slot's outline and hint: white, or dark grey on a light wallpaper. Its long press
 * plays the long-press haptic (combinedClickable's default).
 */
@Composable
private fun EmptySlot(onClick: () -> Unit, onLongClick: () -> Unit) {
    val color = homeContentColor()
    Box(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(SlotCorner))
            .combinedClickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.widgets_slot_add),
                onLongClickLabel = stringResource(R.string.home_edit_action),
                onLongClick = onLongClick,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 1.dp.toPx()
            drawRoundRect(
                color = color.copy(alpha = 0.32f),
                topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(SlotCorner.toPx()),
                style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.ic_widget_add),
                contentDescription = null,
                colorFilter = ColorFilter.tint(color.copy(alpha = 0.7f)),
                modifier = Modifier.size(18.dp),
            )
            Text(
                stringResource(R.string.widgets_slot_add),
                style = homeLabelStyle().copy(fontSize = 14.sp, color = color.copy(alpha = 0.7f)),
            )
        }
    }
}
