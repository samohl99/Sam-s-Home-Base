package com.homebase.launcher.widgets

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.GridItemUi
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetMenuRequest
import com.homebase.launcher.ui.WidgetTarget
import com.homebase.launcher.ui.components.AppIcon
import com.homebase.launcher.ui.components.HomeLabelStyle
import com.homebase.launcher.ui.folder.FolderIcon
import kotlin.math.roundToInt

/**
 * Page 3: One UI's standard home page, a grid of [HomeModel.settings]' columns x rows cells filling
 * the page, holding widgets, apps and folders ([HomeModel.grid]) at their cells.
 *
 * Apps: tap opens, long press opens the app menu. Folders: tap opens. Widgets: long press opens the
 * widget menu. An empty page says how to add widgets (and tapping the hint opens the picker).
 */
@Composable
fun WidgetPage(model: HomeModel, ui: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val host = rememberWidgetHost()
    WidgetPlacementEffect(host, model, actions, WidgetTarget.PAGE)
    WidgetPageCleanupEffect(host, model, actions)

    val columns = model.settings.gridColumns.coerceAtLeast(1)
    val rows = model.settings.gridRows.coerceAtLeast(1)
    val density = LocalDensity.current

    Box(modifier) {
        if (model.grid.isEmpty()) {
            EmptyPageHint(
                onClick = { ui.sheet = SheetRequest.Widgets(WidgetTarget.PAGE) },
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Layout(
            content = {
                model.grid.forEach { gi ->
                    key(gi.item.id) {
                        Box(Modifier.layoutId(gi.item)) { GridCell(gi, model, ui, actions, host) }
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = WidgetGrid.PagePaddingX,
                    end = WidgetGrid.PagePaddingX,
                    top = WidgetGrid.PagePaddingTop,
                    bottom = WidgetGrid.PagePaddingBottom,
                ),
        ) { measurables, constraints ->
            val cellW = constraints.maxWidth / columns.toFloat()
            val cellH = constraints.maxHeight / rows.toFloat()
            with(density) { host.cells = WidgetCells(cellW.toDp().value, cellH.toDp().value, columns, rows) }
            val placed = measurables.map { m ->
                val item = m.layoutId as GridItem
                val w = (cellW * item.spanX).roundToInt().coerceAtLeast(0)
                val h = (cellH * item.spanY).roundToInt().coerceAtLeast(0)
                item to m.measure(Constraints.fixed(w, h))
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placed.forEach { (item, p) -> p.place((item.x * cellW).roundToInt(), (item.y * cellH).roundToInt()) }
            }
        }
    }
}

@Composable
private fun GridCell(gi: GridItemUi, model: HomeModel, ui: HomeUiState, actions: HomeActions, host: WidgetHost) {
    val item = gi.item
    when (val content = gi.content) {
        is GridContent.App -> AppIcon(
            app = content.app,
            onClick = { bounds -> if (ui.editMode) ui.editMode = false else actions.launch(content.app, bounds) },
            onLongClick = { bounds -> ui.popup = AppPopupRequest(content.app, bounds, ItemSource.Grid(item.id)) },
            badge = model.badgeFor(content.app),
            badgeStyle = model.settings.badgeStyle,
            modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center),
        )
        is GridContent.FolderContent -> FolderIcon(
            folder = content.folder,
            onClick = { bounds ->
                if (ui.editMode) ui.editMode = false else ui.folder = FolderRequest(content.folder.id, bounds, ItemSource.Grid(item.id))
            },
            onLongClick = null,
            badge = model.badgeFor(content.folder),
            badgeStyle = model.settings.badgeStyle,
            modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center),
        )
        is GridContent.Widget -> {
            // The menu is anchored to the widget's cells (the resize frame snaps to them).
            val cell = remember { CoordinatesRef() }
            Box(Modifier.fillMaxSize().onGloballyPositioned { cell.coordinates = it }) {
                HostedWidget(
                    appWidgetId = content.appWidgetId,
                    ui = ui,
                    onLongPress = { bounds ->
                        val anchor = cell.coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: bounds
                        ui.widgetMenu = WidgetMenuRequest(item.id, content.appWidgetId, anchor)
                    },
                    host = host,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = WidgetGrid.WidgetInsetX, vertical = WidgetGrid.WidgetInsetY),
                )
            }
        }
    }
}

internal class CoordinatesRef {
    var coordinates: LayoutCoordinates? = null
}

/** One UI-style hint on an empty widget page. */
@Composable
private fun EmptyPageHint(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .widthIn(max = 260.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Image(
            painterResource(R.drawable.ic_widget_add_widgets),
            contentDescription = null,
            colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.85f)),
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = stringResource(R.string.widgets_page_empty),
            style = HomeLabelStyle.copy(fontSize = 15.sp, lineHeight = 20.sp, color = Color.White.copy(alpha = 0.92f)),
            textAlign = TextAlign.Center,
        )
    }
}
