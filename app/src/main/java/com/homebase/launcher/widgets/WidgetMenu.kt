package com.homebase.launcher.widgets

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.GridMath
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.WidgetMenuRequest
import kotlin.math.roundToInt

private val MenuCorner = 26.dp
private val FrameCorner = 26.dp
private val MenuGap = 12.dp

/**
 * The long-press menu of a widget, One UI style: the widget gets a white frame (with handles to
 * resize it cell by cell on the widget page, within the widget's own limits), and a rounded popup
 * next to it offers Remove, Widget settings (for reconfigurable widgets) and App info.
 * Remove and resize are hidden while the home screen layout is locked.
 */
@Composable
fun WidgetMenu(request: WidgetMenuRequest, model: HomeModel, ui: HomeUiState, actions: HomeActions) {
    val host = rememberWidgetHost()
    val palette = widgetPalette()
    val density = LocalDensity.current
    val item: GridItem? = request.itemId?.let { id -> model.grid.firstOrNull { it.item.id == id }?.item }
    val stillThere = if (request.itemId != null) item != null else model.layout.slotWidgetId == request.appWidgetId
    if (!stillThere) {
        LaunchedEffect(request) { if (ui.widgetMenu == request) ui.widgetMenu = null }
        return
    }
    val startItem = remember(request) { item }
    val info = remember(request.appWidgetId) { host.providerInfo(request.appWidgetId) }
    val locked = model.settings.lockLayout
    val cells = host.cells ?: WidgetGrid.DefaultCells
    val spans = remember(info, cells) { info?.let { WidgetSizes.spans(WidgetSizeSpec.from(it, density.density), cells) } }
    val owner = remember(info, model.apps) {
        info?.let { i ->
            val user = i.profileOrNull()
            model.apps.firstOrNull { it.packageName == i.provider.packageName && (user == null || it.user == user) }
        }
    }
    val canResize = item != null && startItem != null && !locked && spans != null &&
        (spans.minSpanX < spans.maxSpanX || spans.minSpanY < spans.maxSpanY)

    fun dismiss() {
        if (ui.widgetMenu == request) ui.widgetMenu = null
    }

    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(240, easing = OneUiDecelerate)) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var drag by remember { mutableStateOf(EdgeDrag()) }
    val menuAlpha by animateFloatAsState(if (drag.active) 0f else 1f, tween(150), label = "menuAlpha")

    // The widget's cells in this overlay's coordinates (they follow resizes).
    val anchor = request.anchor.translate(-origin)
    val geometry = if (item != null && startItem != null) CellGeometry.of(anchor, startItem) else null
    val frame = geometry?.rectOf(item!!) ?: anchor
    val shown = if (geometry != null && spans != null && item != null) drag.applyTo(frame, geometry, spans, model) else frame

    val closeLabel = stringResource(R.string.widgets_close)
    val menuTitle = stringResource(R.string.widgets_menu_options)
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInWindow() },
    ) {
        // On the widget page the widget sits inset in its cells; the frame follows it.
        val inset = if (geometry != null) {
            with(density) { Offset(WidgetGrid.WidgetInsetX.toPx(), WidgetGrid.WidgetInsetY.toPx()) * geometry.scale(cells, density.density) }
        } else {
            Offset.Zero
        }
        val widgetArea = Rect(frame.left + inset.x, frame.top + inset.y, frame.right - inset.x, frame.bottom - inset.y)

        // Everything but the pressed widget dims, like One UI.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = appear.value }
                .drawBehind {
                    val hole = Path().apply { addRoundRect(RoundRect(widgetArea, CornerRadius(FrameCorner.toPx()))) }
                    clipPath(hole, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.22f)) }
                }
                .semantics {
                    contentDescription = closeLabel
                    onClick(closeLabel) { dismiss(); true }
                }
                .pointerInput(Unit) { detectTapGestures { dismiss() } },
        )

        val outline = Rect(shown.left + inset.x, shown.top + inset.y, shown.right - inset.x, shown.bottom - inset.y)
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value }) {
            val stroke = 2.dp.toPx()
            drawRoundRect(
                color = Color.White,
                topLeft = outline.topLeft + Offset(-stroke / 2, -stroke / 2),
                size = Size(outline.width + stroke, outline.height + stroke),
                cornerRadius = CornerRadius(FrameCorner.toPx()),
                style = Stroke(stroke),
            )
        }

        if (canResize && geometry != null && spans != null && item != null) {
            val currentItem by rememberUpdatedState(item)
            val currentModel by rememberUpdatedState(model)
            fun commit(d: EdgeDrag) {
                val cellsMoved = d.toCells(geometry)
                drag = EdgeDrag()
                val target = WidgetSizes.resized(
                    currentItem.x, currentItem.y, currentItem.spanX, currentItem.spanY,
                    cellsMoved.left, cellsMoved.top, cellsMoved.right, cellsMoved.bottom,
                    spans, currentModel.settings.gridColumns, currentModel.settings.gridRows,
                )
                applyResize(currentItem, target, currentModel, actions)
            }
            val handles = buildList {
                if (spans.minSpanX < spans.maxSpanX) {
                    add(Edge.Left to Offset(outline.left, outline.center.y))
                    add(Edge.Right to Offset(outline.right, outline.center.y))
                }
                if (spans.minSpanY < spans.maxSpanY) {
                    add(Edge.Top to Offset(outline.center.x, outline.top))
                    add(Edge.Bottom to Offset(outline.center.x, outline.bottom))
                }
            }
            val handleLabel = stringResource(R.string.widgets_resize)
            handles.forEach { (edge, at) ->
                ResizeHandle(
                    center = at,
                    label = handleLabel,
                    onDrag = { delta -> drag = drag.by(edge, delta) },
                    onEnd = { commit(drag) },
                    onCancel = { drag = EdgeDrag() },
                    modifier = Modifier.graphicsLayer { alpha = appear.value },
                )
            }
        }

        // The popup above the widget (below it when there's no room above).
        PopupPlacement(frame = outline, gap = MenuGap, modifier = Modifier.graphicsLayer {
            alpha = appear.value * menuAlpha
            val s = 0.92f + 0.08f * appear.value
            scaleX = s
            scaleY = s
        }) {
            Row(
                Modifier
                    .shadow(10.dp, RoundedCornerShape(MenuCorner), clip = false)
                    .clip(RoundedCornerShape(MenuCorner))
                    .background(palette.menu)
                    .semantics { paneTitle = menuTitle }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                if (!locked) {
                    MenuButton(R.drawable.ic_widget_remove, R.string.widgets_menu_remove, palette) {
                        dismiss()
                        if (request.itemId != null) actions.gridRemove(request.itemId) else actions.setSlotWidget(null)
                        actions.widgetDelete(request.appWidgetId)
                    }
                }
                if (info != null && WidgetHostManager.isReconfigurable(info)) {
                    MenuButton(R.drawable.ic_widget_settings, R.string.widgets_menu_settings, palette) {
                        dismiss()
                        actions.widgetReconfigure(request.appWidgetId)
                    }
                }
                if (owner != null) {
                    MenuButton(R.drawable.ic_widget_info, R.string.widgets_menu_app_info, palette) {
                        dismiss()
                        actions.openAppInfo(owner)
                    }
                }
            }
        }
    }
}

/**
 * Resizes [item] to [target], moving before growing and shrinking before moving so every step fits.
 * The cells must be free of every saved item on its page, also a hidden app's.
 */
private fun applyResize(item: GridItem, target: CellRect, model: HomeModel, actions: HomeActions) {
    if (target == CellRect(item.x, item.y, item.spanX, item.spanY)) return
    val others = model.layout.gridItemsOn(item.page)
    val cols = model.settings.gridColumns
    val rows = model.settings.gridRows
    if (!GridMath.isFree(others, cols, rows, target.x, target.y, target.spanX, target.spanY, ignoreId = item.id)) return
    val moves = target.x != item.x || target.y != item.y
    val grows = target.spanX > item.spanX || target.spanY > item.spanY
    when {
        !moves -> actions.gridResize(item.id, target.spanX, target.spanY)
        grows -> {
            actions.gridMove(item.id, target.x, target.y)
            actions.gridResize(item.id, target.spanX, target.spanY)
        }
        else -> {
            actions.gridResize(item.id, target.spanX, target.spanY)
            actions.gridMove(item.id, target.x, target.y)
        }
    }
}

private enum class Edge { Left, Top, Right, Bottom }

/** How far (px) each edge of the frame has been dragged. */
private data class EdgeDrag(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    val active: Boolean get() = left != 0f || top != 0f || right != 0f || bottom != 0f

    fun by(edge: Edge, delta: Offset) = when (edge) {
        Edge.Left -> copy(left = left + delta.x)
        Edge.Right -> copy(right = right + delta.x)
        Edge.Top -> copy(top = top + delta.y)
        Edge.Bottom -> copy(bottom = bottom + delta.y)
    }

    /** Whole cells each edge moved (rounded to the nearest cell). */
    fun toCells(g: CellGeometry) = CellDelta(
        (left / g.cellW).roundToInt(),
        (top / g.cellH).roundToInt(),
        (right / g.cellW).roundToInt(),
        (bottom / g.cellH).roundToInt(),
    )

    /** The frame while dragging: follows the finger, but never beyond the widget's limits or the grid. */
    fun applyTo(frame: Rect, g: CellGeometry, spans: WidgetSpans, model: HomeModel): Rect {
        if (!active) return frame
        val cols = model.settings.gridColumns
        val rows = model.settings.gridRows
        val gridRight = g.originX + cols * g.cellW
        val gridBottom = g.originY + rows * g.cellH
        val l = (frame.left + left).coerceIn(maxOf(g.originX, frame.right - spans.maxSpanX * g.cellW), frame.right - spans.minSpanX * g.cellW)
        val r = (frame.right + right).coerceIn(frame.left + spans.minSpanX * g.cellW, minOf(gridRight, frame.left + spans.maxSpanX * g.cellW))
        val t = (frame.top + top).coerceIn(maxOf(g.originY, frame.bottom - spans.maxSpanY * g.cellH), frame.bottom - spans.minSpanY * g.cellH)
        val b = (frame.bottom + bottom).coerceIn(frame.top + spans.minSpanY * g.cellH, minOf(gridBottom, frame.top + spans.maxSpanY * g.cellH))
        return Rect(if (left != 0f) l else frame.left, if (top != 0f) t else frame.top, if (right != 0f) r else frame.right, if (bottom != 0f) b else frame.bottom)
    }
}

private data class CellDelta(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** The widget page's cells as seen on screen (px, after any edit-mode scaling), from a menu anchor. */
private data class CellGeometry(val originX: Float, val originY: Float, val cellW: Float, val cellH: Float) {
    fun rectOf(item: GridItem) = Rect(
        originX + item.x * cellW,
        originY + item.y * cellH,
        originX + (item.x + item.spanX) * cellW,
        originY + (item.y + item.spanY) * cellH,
    )

    /** On-screen size of a dp relative to the page's real size (edit mode shrinks pages). */
    fun scale(cells: WidgetCells, density: Float): Float =
        if (cells.cellWidthDp > 0f) cellW / (cells.cellWidthDp * density) else 1f

    companion object {
        /** [anchor] covers [item]'s cells. */
        fun of(anchor: Rect, item: GridItem): CellGeometry {
            val w = anchor.width / item.spanX.coerceAtLeast(1)
            val h = anchor.height / item.spanY.coerceAtLeast(1)
            return CellGeometry(anchor.left - item.x * w, anchor.top - item.y * h, w, h)
        }
    }
}

/** A round white handle on the frame's edge; drag it to resize. */
@Composable
private fun ResizeHandle(
    center: Offset,
    label: String,
    onDrag: (Offset) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val touch = 48.dp
    val half = with(LocalDensity.current) { (touch / 2).toPx() }
    val currentDrag by rememberUpdatedState(onDrag)
    val currentEnd by rememberUpdatedState(onEnd)
    val currentCancel by rememberUpdatedState(onCancel)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .layoutOffset(IntOffset((center.x - half).roundToInt(), (center.y - half).roundToInt()))
            .size(touch)
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { currentEnd() },
                    onDragCancel = { currentCancel() },
                    onDrag = { change, amount ->
                        change.consume()
                        currentDrag(amount)
                    },
                )
            },
    ) {
        Box(
            Modifier
                .size(14.dp)
                .shadow(3.dp, RoundedCornerShape(50), clip = false)
                .background(Color.White, RoundedCornerShape(50)),
        )
    }
}

/** Draws this element at [offset] in its parent (a full-screen box) without taking the parent's size. */
private fun Modifier.layoutOffset(offset: IntOffset): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(p.width, p.height) { p.place(offset) }
}

/** Places [content] centred over [frame], above it if there's room, else below (else inside, at the top). */
@Composable
private fun PopupPlacement(frame: Rect, gap: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    Layout(content = content, modifier = modifier.fillMaxSize()) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val p = measurables.first().measure(loose)
        val g = with(density) { gap.toPx() }
        val margin = with(density) { 12.dp.toPx() }
        val topLimit = with(density) { 40.dp.toPx() }
        val x = (frame.center.x - p.width / 2f).coerceIn(margin, (constraints.maxWidth - p.width - margin).coerceAtLeast(margin))
        val above = frame.top - g - p.height
        val below = frame.bottom + g
        val y = when {
            above >= topLimit -> above
            below + p.height <= constraints.maxHeight - margin -> below
            else -> frame.top + g
        }
        layout(constraints.maxWidth, constraints.maxHeight) { p.place(x.roundToInt(), y.roundToInt()) }
    }
}

@Composable
private fun MenuButton(@DrawableRes icon: Int, @StringRes label: Int, palette: WidgetPalette, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(84.dp)
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
    ) {
        Image(
            painterResource(icon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(palette.text),
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.height(6.dp))
        // Long labels ("Información de aplicación" with a large font) shrink a little to fit two
        // lines instead of being cut off, like the app menu's.
        BasicText(
            text = stringResource(label),
            style = TextStyle(color = palette.text, fontSize = 12.sp, lineHeight = 1.25.em, textAlign = TextAlign.Center),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
        )
    }
}
