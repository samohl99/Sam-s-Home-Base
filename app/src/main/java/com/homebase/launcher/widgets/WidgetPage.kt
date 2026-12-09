package com.homebase.launcher.widgets

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.drawToBitmap
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.GridMath
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.GridItemUi
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.SelectSurface
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetMenuRequest
import com.homebase.launcher.ui.WidgetTarget
import com.homebase.launcher.ui.components.AppIcon
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.ui.components.PinnedShortcutItem
import com.homebase.launcher.ui.components.homeContentColor
import com.homebase.launcher.ui.components.homeLabelStyle
import com.homebase.launcher.ui.dnd.DragController
import com.homebase.launcher.ui.dnd.DragItem
import com.homebase.launcher.ui.dnd.DragSession
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.DropTarget
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.dropTarget
import com.homebase.launcher.ui.dnd.rememberDropTarget
import com.homebase.launcher.ui.folder.FolderColors
import com.homebase.launcher.ui.folder.FolderIcon
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Grid page [gridPage] (0 is home page 3): One UI's standard home page, a grid of
 * [HomeModel.settings]' columns x rows cells filling the page, holding the widgets, apps and
 * folders of [HomeModel.grid] that are on it, at their cells.
 *
 * Apps: tap opens, long press opens the app menu. Folders: tap opens, long press opens edit mode
 * (there's no folder menu on the home screen yet). Shortcuts other apps pinned ("Add to Home
 * screen"): tap opens, long press opens their menu (Remove, App info). Widgets: long press opens
 * the widget menu. An empty page says how to add widgets: tapping the hint opens the picker,
 * long-pressing it (like any empty space) opens edit mode.
 *
 * Drag and drop: after a long press, moving the finger picks an app, folder, shortcut or widget
 * up. Dropped items need free cells (a translucent outline shows where they'd go); an app dropped
 * onto an app makes a folder of the two, onto a folder joins it. Cells of hidden apps' items stay
 * taken.
 *
 * The first grid page also places widgets that finished adding (for all grid pages; [onWidgetPlaced]
 * gets the grid page each went on) and cleans up removed widgets on every page.
 *
 * In selection mode ([HomeUiState.selection] on Home) apps have check circles and a tap ticks or
 * unticks one; folders still open (their apps can be ticked inside), shortcuts and widgets can't
 * be ticked, and long presses do nothing.
 */
@Composable
fun WidgetPage(
    model: HomeModel,
    ui: HomeUiState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    gridPage: Int = 0,
    onWidgetPlaced: (gridPage: Int) -> Unit = {},
) {
    val host = rememberWidgetHost()
    if (gridPage == 0) {
        // Once, not on every page: a placement must be handled once.
        WidgetPlacementEffect(
            host, model, actions, WidgetTarget.PAGE,
            preferredPage = { ui.pendingWidgetPage.also { ui.pendingWidgetPage = null } },
            onPlaced = onWidgetPlaced,
        )
        WidgetPageCleanupEffect(host, model, actions)
    }

    val columns = model.settings.gridColumns.coerceAtLeast(1)
    val rows = model.settings.gridRows.coerceAtLeast(1)
    val density = LocalDensity.current
    val dnd = ui.dnd
    val items = remember(model.grid, gridPage) { model.grid.filter { it.item.page == gridPage } }
    // Every saved item on this page takes its cells, also a hidden or uninstalled app's.
    val taken = remember(model.layout.gridItems, gridPage) { model.layout.gridItemsOn(gridPage) }
    val pagerPage = HomePages.pagerPageOf(gridPage)

    val target = rememberDropTarget(dnd) { GridDropTarget(dnd) }
    val iconPx = with(density) { HomeDimens.IconSize.toPx() }
    val itemPx = with(density) { (HomeDimens.IconSize + HomeDimens.LabelGap).toPx() + HomeDimens.LabelLineHeight.toPx() }
    val insetX = with(density) { WidgetGrid.WidgetInsetX.toPx() }
    val insetY = with(density) { WidgetGrid.WidgetInsetY.toPx() }
    val corner = with(density) { 20.dp.toPx() }
    val stroke = with(density) { 1.5.dp.toPx() }
    SideEffect {
        target.gridPage = gridPage
        target.columns = columns
        target.rows = rows
        target.items = items
        target.taken = taken
        target.iconPx = iconPx
        target.itemPx = itemPx
        target.insetX = insetX
        target.insetY = insetY
    }

    Box(modifier) {
        if (items.isEmpty() && dnd.session == null && ui.selection == null) {
            EmptyPageHint(
                onClick = { ui.sheet = SheetRequest.Widgets(WidgetTarget.PAGE, gridPage = gridPage) },
                onLongClick = { if (dnd.allowsLongPress()) ui.editMode = true },
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Layout(
            content = {
                items.forEach { gi ->
                    key(gi.item.id) {
                        Box(
                            Modifier
                                .layoutId(gi.item)
                                // The item being dragged leaves its cells empty.
                                .graphicsLayer { alpha = if (dnd.session?.source == ItemSource.Grid(gi.item.id)) 0f else 1f },
                        ) { GridCell(gi, model, ui, actions, host, pagerPage) }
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
                )
                .dropTarget(target)
                .drawBehind {
                    // Where the dragged item would go: its cells outlined, or the app or folder it would join.
                    val hover = dnd.hover as? Hover.Drop ?: return@drawBehind
                    val cell = hover.spot as? DropSpot.Cell ?: return@drawBehind
                    if (cell.page != gridPage) return@drawBehind
                    val session = dnd.session ?: return@drawBehind
                    val cw = size.width / columns
                    val ch = size.height / rows
                    if (hover.merge) {
                        val tile = iconPx * 1.22f
                        val cx = (cell.x + 0.5f) * cw
                        val cy = cell.y * ch + (ch - itemPx) / 2f + iconPx / 2f
                        drawRoundRect(
                            color = FolderColors.of(0),
                            topLeft = Offset(cx - tile / 2f, cy - tile / 2f),
                            size = Size(tile, tile),
                            cornerRadius = CornerRadius(tile * 0.3f),
                        )
                    } else {
                        val (sx, sy) = target.spanOf(session.item)
                        val topLeft = Offset(cell.x * cw + insetX / 2f, cell.y * ch + insetY / 2f)
                        val area = Size(sx * cw - insetX, sy * ch - insetY)
                        drawRoundRect(Color.White.copy(alpha = 0.16f), topLeft, area, CornerRadius(corner))
                        drawRoundRect(Color.White.copy(alpha = 0.6f), topLeft, area, CornerRadius(corner), style = Stroke(stroke))
                    }
                },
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
private fun GridCell(gi: GridItemUi, model: HomeModel, ui: HomeUiState, actions: HomeActions, host: WidgetHost, pagerPage: Int) {
    val item = gi.item
    val context = LocalContext.current
    val source = ItemSource.Grid(item.id)
    val selection = ui.selection?.takeIf { it.surface == SelectSurface.HOME }
    // Dark grey labels on a light wallpaper, like One UI (set here, not as the default: folders
    // and the Apps screen keep theirs).
    val labelStyle = homeLabelStyle()
    when (val content = gi.content) {
        is GridContent.App -> AppIcon(
            app = content.app,
            onClick = { bounds ->
                when {
                    selection != null -> selection.toggle(content.app.key, source)
                    ui.editMode -> ui.editMode = false
                    else -> actions.launch(content.app, bounds)
                }
            },
            onLongClick = { bounds ->
                if (ui.dnd.allowsLongPress()) {
                    ui.popup = AppPopupRequest(content.app, bounds, source)
                    ui.dnd.arm(DragItem.App(content.app), source, bounds, sourcePage = pagerPage)
                }
            },
            labelStyle = labelStyle,
            badge = model.badgeFor(content.app),
            badgeStyle = model.settings.badgeStyle,
            selected = selection?.isSelected(content.app.key, source),
            modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center),
        )
        is GridContent.FolderContent -> FolderIcon(
            folder = content.folder,
            onClick = { bounds ->
                if (ui.editMode) ui.editMode = false else ui.folder = FolderRequest(content.folder.id, bounds, source)
            },
            // No folder menu yet: a long press opens edit mode (like empty space), and moving the
            // finger then picks the folder up. Nothing while selecting.
            onLongClick = if (ui.selection != null) null else { bounds ->
                if (ui.dnd.allowsLongPress()) {
                    ui.editMode = true
                    ui.dnd.arm(DragItem.Folder(content.folder), source, bounds, sourcePage = pagerPage)
                }
            },
            labelStyle = labelStyle,
            badge = model.badgeFor(content.folder),
            badgeStyle = model.settings.badgeStyle,
            modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center),
        )
        is GridContent.Shortcut -> {
            val unavailable = stringResource(R.string.pin_shortcut_unavailable)
            PinnedShortcutItem(
                content = content,
                onClick = { bounds ->
                    when {
                        // Not one of the things selection mode ticks.
                        ui.selection != null -> Unit
                        ui.editMode -> ui.editMode = false
                        // Turned off by its app: say why instead of opening it (like One UI and Launcher3).
                        !content.shortcut.enabled -> Toast.makeText(
                            context,
                            content.shortcut.disabledMessage ?: unavailable,
                            Toast.LENGTH_SHORT,
                        ).show()
                        else -> actions.startPinnedShortcut(content.shortcut, bounds)
                    }
                },
                // Its menu (Remove, App info) opens like an app's, and moving the finger picks it up.
                // Without its app there's no menu: edit mode opens, as for a folder. Nothing while selecting.
                onLongClick = if (ui.selection != null) null else { bounds ->
                    if (ui.dnd.allowsLongPress()) {
                        val app = content.app
                        if (app != null) ui.popup = AppPopupRequest(app, bounds, source) else ui.editMode = true
                        ui.dnd.arm(DragItem.Shortcut(content), source, bounds, sourcePage = pagerPage)
                    }
                },
                labelStyle = labelStyle,
                modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center),
            )
        }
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
                        val picture = snapshot(host, context, content.appWidgetId)
                        ui.dnd.arm(
                            DragItem.Widget(content.appWidgetId, item.spanX, item.spanY, picture),
                            source,
                            bounds,
                            sourcePage = pagerPage,
                        )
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

/** A picture of a widget as it shows now, for dragging it; null if it can't be drawn. */
private fun snapshot(host: WidgetHost, context: Context, appWidgetId: Int): ImageBitmap? {
    val view = host.view(context, appWidgetId)
    if (!view.isLaidOut || view.width <= 0 || view.height <= 0) return null
    return runCatching { view.drawToBitmap().asImageBitmap() }.getOrNull()
}

/**
 * A grid page as a drop target. An app or folder goes in the cell under the finger; a widget keeps
 * its size, at the cells nearest where its picture is. Items need free cells (every saved item's,
 * [taken]), except an app dropped onto an app (a new folder) or onto a folder (it joins) that shows.
 */
private class GridDropTarget(private val dnd: DragController) : DropTarget(DropTarget.PRIORITY_PAGE) {
    var gridPage = 0
    var columns = 4
    var rows = 6
    /** The page's items that show. */
    var items: List<GridItemUi> = emptyList()
    /** Every saved item on the page, showing or not. */
    var taken: List<GridItem> = emptyList()
    var iconPx = 0f
    /** Icon, gap and one label line: an app or folder as it sits centred in its cell. */
    var itemPx = 0f
    var insetX = 0f
    var insetY = 0f

    override val page: Int get() = HomePages.pagerPageOf(gridPage)

    fun spanOf(item: DragItem): Pair<Int, Int> =
        if (item is DragItem.Widget) item.spanX.coerceIn(1, columns) to item.spanY.coerceIn(1, rows) else 1 to 1

    private fun grid(): Pair<LayoutCoordinates, Size>? {
        val c = coordinates?.takeIf { it.isAttached } ?: return null
        return c to Size(c.size.width / columns.toFloat(), c.size.height / rows.toFloat())
    }

    override fun hoverAt(p: Offset, session: DragSession): Hover? {
        val (c, cell) = grid() ?: return null
        val (sx, sy) = spanOf(session.item)
        val x: Int
        val y: Int
        if (sx == 1 && sy == 1) {
            val local = c.windowToLocal(p)
            x = floor(local.x / cell.width).toInt().coerceIn(0, columns - 1)
            y = floor(local.y / cell.height).toInt().coerceIn(0, rows - 1)
        } else {
            // A widget goes where its picture's top-left corner is nearest a cell corner.
            val size = dnd.liftedSize(session)
            val corner = c.windowToLocal(p - Offset(session.grab.x * size.width, session.grab.y * size.height))
            x = (corner.x / cell.width).roundToInt().coerceIn(0, columns - sx)
            y = (corner.y / cell.height).roundToInt().coerceIn(0, rows - sy)
        }
        val lifted = (session.source as? ItemSource.Grid)?.itemId
        val others = items.filter { it.item.id != lifted }
        if (GridMath.isFree(taken, columns, rows, x, y, sx, sy, ignoreId = lifted)) return Hover.Drop(DropSpot.Cell(x, y, gridPage))
        if (session.item is DragItem.App) {
            val onto = others.firstOrNull { it.item.overlaps(x, y, 1, 1) }
            val joins = when (val content = onto?.content) {
                is GridContent.App -> onto.item.spanX == 1 && onto.item.spanY == 1 && content.app.key != session.item.ref
                is GridContent.FolderContent -> session.source != ItemSource.InFolder(content.folder.id)
                else -> false
            }
            if (joins) return Hover.Drop(DropSpot.Cell(x, y, gridPage), merge = true)
        }
        // Taken: it flies back.
        return Hover.Refuse(null)
    }

    override fun landing(spot: DropSpot, session: DragSession): Rect? {
        val at = spot as? DropSpot.Cell ?: return null
        val (c, cell) = grid() ?: return null
        val (sx, sy) = spanOf(session.item)
        val local = if (session.item is DragItem.Widget) {
            Rect(at.x * cell.width + insetX, at.y * cell.height + insetY, (at.x + sx) * cell.width - insetX, (at.y + sy) * cell.height - insetY)
        } else {
            val cx = (at.x + 0.5f) * cell.width
            val top = at.y * cell.height + (cell.height - itemPx) / 2f
            Rect(cx - iconPx / 2f, top, cx + iconPx / 2f, top + iconPx)
        }
        return Rect(c.localToWindow(local.topLeft), c.localToWindow(local.bottomRight))
    }
}

internal class CoordinatesRef {
    var coordinates: LayoutCoordinates? = null
}

/**
 * One UI-style hint on an empty widget page: white, or dark grey on a light wallpaper. Its long
 * press plays the long-press haptic (combinedClickable's default).
 */
@Composable
private fun EmptyPageHint(onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val color = homeContentColor()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .widthIn(max = 260.dp)
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = stringResource(R.string.home_edit_action),
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Image(
            painterResource(R.drawable.ic_widget_add_widgets),
            contentDescription = null,
            colorFilter = ColorFilter.tint(color.copy(alpha = 0.85f)),
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = stringResource(R.string.widgets_page_empty),
            style = homeLabelStyle().copy(fontSize = 15.sp, lineHeight = 20.sp, color = color.copy(alpha = 0.92f)),
            textAlign = TextAlign.Center,
        )
    }
}
