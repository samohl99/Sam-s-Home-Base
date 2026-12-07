package com.homebase.launcher.widgets

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.GridMath
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Spacing of the widget page grid (page 3), like One UI's standard home page. */
object WidgetGrid {
    /** Space between the screen edges and the grid. */
    val PagePaddingX: Dp = 12.dp
    val PagePaddingTop: Dp = 4.dp
    val PagePaddingBottom: Dp = 4.dp

    /** A widget leaves this much of its cells free on each side (so neighbours are 16 dp apart). */
    val WidgetInsetX: Dp = 8.dp
    val WidgetInsetY: Dp = 8.dp

    /** Page 1's slot above the ring is one full row of the grid. */
    const val SLOT_COLUMNS = 4
    const val SLOT_ROWS = 1

    /** Before the widget page has been measured (S26+ portrait: 384 x 640 dp of page). */
    val DefaultCells = WidgetCells(cellWidthDp = 90f, cellHeightDp = 106f, columns = 4, rows = 6)
}

/** The widget page's cells in dp, and the space widgets leave free inside them. */
@Immutable
data class WidgetCells(
    val cellWidthDp: Float,
    val cellHeightDp: Float,
    val columns: Int,
    val rows: Int,
    val insetXDp: Float = WidgetGrid.WidgetInsetX.value,
    val insetYDp: Float = WidgetGrid.WidgetInsetY.value,
) {
    /** The size in dp a widget of [spanX] x [spanY] cells shows at. */
    fun widgetWidthDp(spanX: Int): Float = spanX * cellWidthDp - 2 * insetXDp
    fun widgetHeightDp(spanY: Int): Float = spanY * cellHeightDp - 2 * insetYDp
}

/**
 * A widget's sizes in dp (AppWidgetProviderInfo keeps them in px) plus its preferred cells.
 * Max sizes and target cells of 0 mean "not set".
 */
@Immutable
data class WidgetSizeSpec(
    val minWidthDp: Float,
    val minHeightDp: Float,
    val minResizeWidthDp: Float = 0f,
    val minResizeHeightDp: Float = 0f,
    val maxResizeWidthDp: Float = 0f,
    val maxResizeHeightDp: Float = 0f,
    val targetCellWidth: Int = 0,
    val targetCellHeight: Int = 0,
    val resizeMode: Int = AppWidgetProviderInfo.RESIZE_NONE,
) {
    val resizesHorizontally: Boolean get() = resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0
    val resizesVertically: Boolean get() = resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0

    companion object {
        /** Reads [info]'s sizes; [density] converts its px to dp. */
        fun from(info: AppWidgetProviderInfo, density: Float): WidgetSizeSpec {
            val d = density.coerceAtLeast(0.1f)
            return WidgetSizeSpec(
                minWidthDp = info.minWidth / d,
                minHeightDp = info.minHeight / d,
                minResizeWidthDp = info.minResizeWidth / d,
                minResizeHeightDp = info.minResizeHeight / d,
                maxResizeWidthDp = info.maxResizeWidth / d,
                maxResizeHeightDp = info.maxResizeHeight / d,
                targetCellWidth = info.targetCellWidth,
                targetCellHeight = info.targetCellHeight,
                resizeMode = info.resizeMode,
            )
        }
    }
}

/** How many cells a widget takes when added ([spanX] x [spanY]) and how far it can be resized. */
@Immutable
data class WidgetSpans(
    val spanX: Int,
    val spanY: Int,
    val minSpanX: Int,
    val minSpanY: Int,
    val maxSpanX: Int,
    val maxSpanY: Int,
)

/** Cell maths for widgets, like Launcher3's: sizes in dp against the page's cells. */
object WidgetSizes {

    /** Sizes within this many dp of a cell boundary still fit (rounding in providers' dp-to-px). */
    private const val TOLERANCE_DP = 1f

    /** The fewest cells whose widget area ([cellDp] each, minus the insets) holds [sizeDp]. */
    fun spanFor(sizeDp: Float, cellDp: Float, insetDp: Float, maxSpan: Int): Int {
        if (sizeDp <= 0f || cellDp <= 0f) return 1
        val n = ceil((sizeDp + 2 * insetDp - TOLERANCE_DP) / cellDp).toInt()
        return n.coerceIn(1, maxSpan.coerceAtLeast(1))
    }

    /** The most cells whose widget area still stays within [sizeDp]. */
    fun maxSpanFor(sizeDp: Float, cellDp: Float, insetDp: Float, maxSpan: Int): Int {
        if (cellDp <= 0f) return 1
        val n = floor((sizeDp + 2 * insetDp + TOLERANCE_DP) / cellDp).toInt()
        return n.coerceIn(1, maxSpan.coerceAtLeast(1))
    }

    /**
     * Spans of a widget on a page of [cells]: Android 12's target cells when the provider sets them,
     * else its min size; the resize range from its resize sizes and mode. Always within the grid.
     */
    fun spans(spec: WidgetSizeSpec, cells: WidgetCells): WidgetSpans {
        val cols = cells.columns.coerceAtLeast(1)
        val rows = cells.rows.coerceAtLeast(1)
        val spanX = if (spec.targetCellWidth > 0) {
            spec.targetCellWidth.coerceIn(1, cols)
        } else {
            spanFor(spec.minWidthDp, cells.cellWidthDp, cells.insetXDp, cols)
        }
        val spanY = if (spec.targetCellHeight > 0) {
            spec.targetCellHeight.coerceIn(1, rows)
        } else {
            spanFor(spec.minHeightDp, cells.cellHeightDp, cells.insetYDp, rows)
        }
        val minX = if (spec.resizesHorizontally && spec.minResizeWidthDp > 0f) {
            min(spanX, spanFor(spec.minResizeWidthDp, cells.cellWidthDp, cells.insetXDp, cols))
        } else {
            spanX
        }
        val minY = if (spec.resizesVertically && spec.minResizeHeightDp > 0f) {
            min(spanY, spanFor(spec.minResizeHeightDp, cells.cellHeightDp, cells.insetYDp, rows))
        } else {
            spanY
        }
        val maxX = when {
            !spec.resizesHorizontally -> spanX
            spec.maxResizeWidthDp > 0f -> max(spanX, maxSpanFor(spec.maxResizeWidthDp, cells.cellWidthDp, cells.insetXDp, cols))
            else -> cols
        }
        val maxY = when {
            !spec.resizesVertically -> spanY
            spec.maxResizeHeightDp > 0f -> max(spanY, maxSpanFor(spec.maxResizeHeightDp, cells.cellHeightDp, cells.insetYDp, rows))
            else -> rows
        }
        return WidgetSpans(spanX, spanY, minX, minY, maxX, maxY)
    }

    /** Whether a widget can live in page 1's one-row slot: one row tall, or resizable down to one. */
    fun fitsSlot(spans: WidgetSpans): Boolean =
        spans.minSpanY <= WidgetGrid.SLOT_ROWS && spans.minSpanX <= WidgetGrid.SLOT_COLUMNS

    /** How many of the slot's columns a widget fills (non-resizable narrow widgets keep their width). */
    fun slotColumns(spans: WidgetSpans): Int =
        spans.maxSpanX.coerceIn(spans.minSpanX.coerceAtLeast(1), WidgetGrid.SLOT_COLUMNS)

    /**
     * The spans to add a widget with on a page holding [items]: its preferred size if there is room,
     * else the largest smaller size within its resize range that fits. Null when nothing fits.
     */
    fun spansThatFit(spans: WidgetSpans, items: List<GridItem>, columns: Int, rows: Int): Pair<Int, Int>? {
        val candidates = buildList {
            for (w in spans.spanX downTo spans.minSpanX.coerceAtMost(spans.spanX)) {
                for (h in spans.spanY downTo spans.minSpanY.coerceAtMost(spans.spanY)) add(w to h)
            }
        }.sortedWith(compareByDescending<Pair<Int, Int>> { it.first * it.second }.thenByDescending { it.first })
        return candidates.firstOrNull { (w, h) -> GridMath.firstFree(items, columns, rows, w, h) != null }
    }

    /**
     * A resize of an item from ([x], [y], [spanX], [spanY]) to a new cell rectangle, clamped to the
     * grid and to [minSpanX]..[maxSpanX] / [minSpanY]..[maxSpanY]. The edge being dragged moves;
     * the opposite edge stays put.
     */
    fun resized(
        x: Int, y: Int, spanX: Int, spanY: Int,
        dLeft: Int, dTop: Int, dRight: Int, dBottom: Int,
        spans: WidgetSpans, columns: Int, rows: Int,
    ): CellRect {
        var left = x + dLeft
        var top = y + dTop
        var right = x + spanX + dRight
        var bottom = y + spanY + dBottom
        val minW = spans.minSpanX.coerceIn(1, columns)
        val maxW = spans.maxSpanX.coerceIn(minW, columns)
        val minH = spans.minSpanY.coerceIn(1, rows)
        val maxH = spans.maxSpanY.coerceIn(minH, rows)
        if (dLeft != 0) left = left.coerceIn(max(0, right - maxW), right - minW)
        if (dRight != 0) right = right.coerceIn(left + minW, min(columns, left + maxW))
        if (dTop != 0) top = top.coerceIn(max(0, bottom - maxH), bottom - minH)
        if (dBottom != 0) bottom = bottom.coerceIn(top + minH, min(rows, top + maxH))
        return CellRect(left, top, right - left, bottom - top)
    }
}

/** A rectangle of grid cells. */
@Immutable
data class CellRect(val x: Int, val y: Int, val spanX: Int, val spanY: Int)
