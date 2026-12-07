package com.homebase.launcher.widgets

import android.appwidget.AppWidgetProviderInfo.RESIZE_BOTH
import android.appwidget.AppWidgetProviderInfo.RESIZE_HORIZONTAL
import android.appwidget.AppWidgetProviderInfo.RESIZE_NONE
import com.homebase.launcher.data.GridItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cell maths for widgets on the S26+'s 4 x 6 widget page (cells of 90 x 106 dp, 8 dp insets). */
class WidgetSizesTest {

    private val cells = WidgetGrid.DefaultCells

    @Test
    fun aWidgetTakesTheFewestCellsThatHoldItsMinimumSize() {
        // Two cells give 2 * 90 - 16 = 164 dp of widget.
        assertEquals(2, WidgetSizes.spanFor(164f, 90f, 8f, 4))
        assertEquals(2, WidgetSizes.spanFor(165f, 90f, 8f, 4)) // within the 1 dp rounding tolerance
        assertEquals(3, WidgetSizes.spanFor(166f, 90f, 8f, 4))
        assertEquals(1, WidgetSizes.spanFor(40f, 90f, 8f, 4))
        // Never more than the grid, never less than one.
        assertEquals(4, WidgetSizes.spanFor(900f, 90f, 8f, 4))
        assertEquals(1, WidgetSizes.spanFor(0f, 90f, 8f, 4))
    }

    @Test
    fun targetCellsWinOverTheMinimumSize() {
        val spec = WidgetSizeSpec(minWidthDp = 110f, minHeightDp = 40f, targetCellWidth = 4, targetCellHeight = 2)
        val spans = WidgetSizes.spans(spec, cells)
        assertEquals(4, spans.spanX)
        assertEquals(2, spans.spanY)
    }

    @Test
    fun targetCellsAreClampedToTheGrid() {
        val spec = WidgetSizeSpec(minWidthDp = 110f, minHeightDp = 40f, targetCellWidth = 6, targetCellHeight = 9)
        val spans = WidgetSizes.spans(spec, cells)
        assertEquals(4, spans.spanX)
        assertEquals(6, spans.spanY)
    }

    @Test
    fun withoutTargetCellsTheMinimumSizeDecides() {
        // The classic "4 x 1" sizing (250 x 40 dp) fits in 3 of these wider cells (3 * 90 - 16 = 254 dp).
        val spans = WidgetSizes.spans(WidgetSizeSpec(minWidthDp = 250f, minHeightDp = 40f), cells)
        assertEquals(3, spans.spanX)
        assertEquals(1, spans.spanY)
    }

    @Test
    fun aWidgetThatDoesNotResizeKeepsItsSize() {
        val spec = WidgetSizeSpec(
            minWidthDp = 164f, minHeightDp = 180f, minResizeWidthDp = 40f, minResizeHeightDp = 40f,
            targetCellWidth = 2, targetCellHeight = 2, resizeMode = RESIZE_NONE,
        )
        assertEquals(WidgetSpans(2, 2, 2, 2, 2, 2), WidgetSizes.spans(spec, cells))
    }

    @Test
    fun theResizeRangeComesFromTheResizeSizesAndMode() {
        val both = WidgetSizeSpec(
            minWidthDp = 250f, minHeightDp = 180f, minResizeWidthDp = 74f, minResizeHeightDp = 60f,
            targetCellWidth = 4, targetCellHeight = 2, resizeMode = RESIZE_BOTH,
        )
        assertEquals(WidgetSpans(4, 2, 1, 1, 4, 6), WidgetSizes.spans(both, cells))

        val horizontal = both.copy(resizeMode = RESIZE_HORIZONTAL)
        assertEquals(WidgetSpans(4, 2, 1, 2, 4, 2), WidgetSizes.spans(horizontal, cells))

        // A max resize size caps growth (but never below the starting size).
        val capped = both.copy(maxResizeWidthDp = 300f, maxResizeHeightDp = 300f)
        assertEquals(WidgetSpans(4, 2, 1, 1, 4, 2), WidgetSizes.spans(capped, cells))
    }

    @Test
    fun theSlotTakesWidgetsThatCanBeOneRowTall() {
        val oneRow = WidgetSpans(4, 1, 2, 1, 4, 1)
        val shrinksToOneRow = WidgetSpans(4, 2, 2, 1, 4, 3)
        val twoRows = WidgetSpans(2, 2, 2, 2, 2, 2)
        assertTrue(WidgetSizes.fitsSlot(oneRow))
        assertTrue(WidgetSizes.fitsSlot(shrinksToOneRow))
        assertFalse(WidgetSizes.fitsSlot(twoRows))
        // Narrow widgets that don't stretch keep their width in the slot.
        assertEquals(4, WidgetSizes.slotColumns(oneRow))
        assertEquals(2, WidgetSizes.slotColumns(WidgetSpans(2, 1, 2, 1, 2, 1)))
    }

    @Test
    fun aNewWidgetGetsItsPreferredSizeWhenThereIsRoom() {
        val spans = WidgetSpans(4, 2, 2, 1, 4, 6)
        assertEquals(4 to 2, WidgetSizes.spansThatFit(spans, emptyList(), 4, 6))
    }

    @Test
    fun aNewWidgetShrinksWithinItsRangeToFitWhatIsFree() {
        // Rows 0-4 are full and row 5 has 3 free cells: a 4 x 2 that can shrink to 2 x 1 goes in as 3 x 1.
        val items = (0 until 5).map { y -> GridItem("w$y", "widget:$y", 0, y, 4, 1) } + GridItem("a", "app", 3, 5)
        val spans = WidgetSpans(4, 2, 2, 1, 4, 6)
        assertEquals(3 to 1, WidgetSizes.spansThatFit(spans, items, 4, 6))
    }

    @Test
    fun aNewWidgetThatCantShrinkEnoughDoesNotFit() {
        val items = (0 until 5).map { y -> GridItem("w$y", "widget:$y", 0, y, 4, 1) } + GridItem("a", "app", 3, 5)
        assertNull(WidgetSizes.spansThatFit(WidgetSpans(4, 1, 4, 1, 4, 1), items, 4, 6))
    }

    @Test
    fun resizingMovesTheDraggedEdgeOnly() {
        val spans = WidgetSpans(2, 2, 1, 1, 4, 6)
        // Right edge out by one: 2 x 2 at (0, 3) becomes 3 x 2.
        assertEquals(CellRect(0, 3, 3, 2), WidgetSizes.resized(0, 3, 2, 2, 0, 0, 1, 0, spans, 4, 6))
        // Top edge up by two: grows upward, bottom stays.
        assertEquals(CellRect(0, 1, 2, 4), WidgetSizes.resized(0, 3, 2, 2, 0, -2, 0, 0, spans, 4, 6))
        // Left edge in by one: shrinks from the left.
        assertEquals(CellRect(1, 3, 1, 2), WidgetSizes.resized(0, 3, 2, 2, 1, 0, 0, 0, spans, 4, 6))
    }

    @Test
    fun resizingStopsAtTheGridAndTheWidgetsLimits() {
        val spans = WidgetSpans(2, 2, 2, 1, 3, 3)
        // Past the right edge of the grid.
        assertEquals(CellRect(2, 0, 2, 2), WidgetSizes.resized(2, 0, 2, 2, 0, 0, 5, 0, spans, 4, 6))
        // Past the widget's maximum width (3).
        assertEquals(CellRect(0, 0, 3, 2), WidgetSizes.resized(0, 0, 2, 2, 0, 0, 3, 0, spans, 4, 6))
        // Below its minimum width (2).
        assertEquals(CellRect(0, 0, 2, 2), WidgetSizes.resized(0, 0, 2, 2, 0, 0, -1, 0, spans, 4, 6))
        // Above the top of the grid.
        assertEquals(CellRect(0, 0, 2, 3), WidgetSizes.resized(0, 1, 2, 2, 0, -4, 0, 0, spans, 4, 6))
    }

    @Test
    fun aWidgetsSizeOnThePageLeavesItsInsetsFree() {
        assertEquals(164f, cells.widgetWidthDp(2), 0.01f)
        assertEquals(344f, cells.widgetWidthDp(4), 0.01f)
        assertEquals(196f, cells.widgetHeightDp(2), 0.01f)
    }
}
