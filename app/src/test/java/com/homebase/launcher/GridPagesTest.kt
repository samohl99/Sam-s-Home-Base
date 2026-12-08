package com.homebase.launcher

import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.widgets.WidgetSpans
import com.homebase.launcher.widgets.pageWidgetSpans
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Several grid pages (One UI's standard home pages, after the two ring pages): adding goes to the
 * first page with room and appends a page when they're all full, empty pages at the end go away,
 * moves and resizes stay on their page, and every saved item takes its cells, shown or not.
 */
class GridPagesTest {

    private val apps = List(60) { "a$it" }
    private fun ctx(shown: Collection<String> = apps) =
        LayoutMoves.Context(shown = shown.toSet(), columns = 4, rows = 6, folderName = "Folder")

    /** Grid page [page] with every cell taken by 1 x 1 apps. */
    private fun fullPage(page: Int) = (0 until 6).flatMap { y ->
        (0 until 4).map { x -> GridItem("item:$page:$x,$y", "a${page * 24 + y * 4 + x}", x, y, page = page) }
    }

    private fun layoutOf(items: List<GridItem>) = HomeLayout(initialized = true, gridItems = items)

    private val rings = mapOf(
        HomePages.rings[0].id to SavedRing(listOf("r0", "r1", "r2"), "r0"),
        HomePages.rings[1].id to SavedRing(listOf("s0", "s1"), "s0"),
    )

    // ---- Adding ----

    @Test
    fun aFullPage_appendsAPage_andThePagerGrows() {
        val l = layoutOf(fullPage(0))
        val ui = HomeUiState()
        assertEquals(1, l.gridPageCount)
        assertEquals(3, HomePages.pageCount(l, ui))

        val placed = LayoutOps.placeInFirstFreeCell(l, "b0", 1, 1, ctx(), { "item:new" })!!
        assertEquals(GridItem("item:new", "b0", 0, 0, page = 1), placed.item)
        assertEquals(l.gridItems, placed.layout.gridItems - placed.item)
        assertEquals(2, placed.layout.gridPageCount)
        assertEquals(4, HomePages.pageCount(placed.layout, ui))
        assertEquals(1, HomePages.gridPageOf(3))
        assertEquals(3, HomePages.pagerPageOf(1))
    }

    @Test
    fun earlierPagesWithRoom_fillFirst() {
        // Page 0 is full, page 1 has one free cell (its last), page 2 holds one app.
        val l = layoutOf(fullPage(0) + fullPage(1).dropLast(1) + GridItem("item:p2", "a50", 0, 0, page = 2))
        assertEquals(GridItem("item:new", "b0", 3, 5, page = 1), LayoutOps.placeInFirstFreeCell(l, "b0", 1, 1, ctx(), { "item:new" })!!.item)
        // A 2 x 2 widget doesn't fit page 1's one cell: page 2 has room.
        assertEquals(
            GridItem("item:w", Refs.widget(5), 1, 0, 2, 2, page = 2),
            LayoutOps.placeInFirstFreeCell(l, Refs.widget(5), 2, 2, ctx(), { "item:w" })!!.item,
        )
        // A whole-page widget only fits a new page.
        assertEquals(
            GridItem("item:w", Refs.widget(5), 0, 0, 4, 6, page = 3),
            LayoutOps.placeInFirstFreeCell(l, Refs.widget(5), 4, 6, ctx(), { "item:w" })!!.item,
        )
    }

    @Test
    fun placeOnPage_usesThatPageOnly() {
        val l = layoutOf(fullPage(0) + GridItem("item:p1", "a50", 0, 0, page = 1))
        assertEquals(GridItem("item:new", "b0", 1, 0, page = 1), LayoutOps.placeOnPage(l, "b0", 1, 1, 1, ctx(), { "item:new" })!!.item)
        assertNull(LayoutOps.placeOnPage(l, "b0", 1, 1, 0, ctx(), { "item:new" })) // full
        assertEquals(2, LayoutOps.placeOnPage(l, "b0", 1, 1, 2, ctx(), { "item:new" })!!.item.page) // a new page
        assertNull(LayoutOps.placeOnPage(l, "b0", 1, 1, 3, ctx(), { "item:new" })) // not with an empty page before it
    }

    // ---- Hidden apps keep their cells (F08) ----

    @Test
    fun aHiddenAppAtTheTopLeft_sendsA4x2WidgetBelowIt() {
        val l = layoutOf(listOf(GridItem("item:hidden", "a0", 0, 0)))
        val hidden = ctx(apps - "a0")
        assertEquals(GridItem("item:w", Refs.widget(5), 0, 1, 4, 2), LayoutOps.placeInFirstFreeCell(l, Refs.widget(5), 4, 2, hidden, { "item:w" })!!.item)
        // Moving or resizing onto its cell is refused too.
        val withWidget = layoutOf(l.gridItems + GridItem("item:w", Refs.widget(5), 0, 1, 2, 2))
        assertNull(LayoutOps.gridMove(withWidget, "item:w", 0, 0, hidden))
        assertNotNull(LayoutOps.gridMove(withWidget, "item:w", 1, 0, hidden))
        val hiddenBelow = layoutOf(listOf(GridItem("item:hidden", "a0", 0, 3), GridItem("item:w", Refs.widget(5), 0, 1, 2, 2)))
        assertNull(LayoutOps.gridResize(hiddenBelow, "item:w", 2, 3, hidden))
        assertNotNull(LayoutOps.gridResize(hiddenBelow, "item:w", 3, 2, hidden))
    }

    @Test
    fun theWidgetPickersSize_countsHiddenAppsAndTriesThePreferredPageFirst() {
        val spans = WidgetSpans(spanX = 4, spanY = 6, minSpanX = 2, minSpanY = 2, maxSpanX = 4, maxSpanY = 6)
        // A hidden app's item at (0,0): the 4 x 6 widget shrinks to what fits around it (4 x 5).
        val hiddenAtTop = layoutOf(listOf(GridItem("item:hidden", "a0", 0, 0)))
        assertEquals(4 to 5, pageWidgetSpans(spans, hiddenAtTop, 4, 6))
        // Page 0 is full, page 1 is empty: full size there.
        val pages = layoutOf(fullPage(0) + GridItem("item:p2", "a50", 0, 0, page = 2))
        assertEquals(4 to 6, pageWidgetSpans(spans, pages, 4, 6))
        // Asked for page 2 (one cell taken): the largest size that fits there.
        assertEquals(4 to 5, pageWidgetSpans(spans, pages, 4, 6, preferredPage = 2))
        // Every page full: its preferred size, for a new page.
        assertEquals(4 to 6, pageWidgetSpans(spans, layoutOf(fullPage(0) + fullPage(1)), 4, 6))
    }

    @Test
    fun aWidgetForTheEmptyPageAddedWithPlus_getsItsFullSize() {
        // The only page: a 4 x 2 clock and apps, leaving just a 2 x 2 hole at (2,4).
        val apps = (2 until 6).flatMap { y -> (0 until 4).map { x -> x to y } }
            .filterNot { (x, y) -> x >= 2 && y >= 4 }
            .mapIndexed { i, (x, y) -> GridItem("item:$x,$y", "a$i", x, y) }
        val page0 = layoutOf(listOf(GridItem("item:clock", Refs.widget(7), 0, 0, 4, 2)) + apps)
        val spans = WidgetSpans(spanX = 4, spanY = 2, minSpanX = 2, minSpanY = 2, maxSpanX = 4, maxSpanY = 6)
        assertEquals(1, page0.gridPageCount)
        // On the first page only the 2 x 2 hole is left.
        assertEquals(2 to 2, pageWidgetSpans(spans, page0, 4, 6))
        assertEquals(2 to 2, pageWidgetSpans(spans, page0, 4, 6, preferredPage = 0))
        // Edit mode's "+" added page 1, which is empty: the widget goes there at 4 x 2.
        assertEquals(4 to 2, pageWidgetSpans(spans, page0, 4, 6, preferredPage = 1))
        val placed = LayoutOps.placeOnPage(page0, Refs.widget(8), 4, 2, page = 1, ctx())!!.item
        assertEquals(GridItem(placed.id, Refs.widget(8), 0, 0, 4, 2, page = 1), placed)
        // A page further on isn't one (placeOnPage refuses it too): the size comes from the pages there are.
        assertEquals(2 to 2, pageWidgetSpans(spans, page0, 4, 6, preferredPage = 2))
        assertNull(LayoutOps.placeOnPage(page0, Refs.widget(8), 4, 2, page = 2, ctx()))
    }

    // ---- Moves and resizes stay on their page ----

    @Test
    fun moveAndResize_checkOnlyTheItemsOwnPage() {
        val l = layoutOf(
            listOf(
                GridItem("item:p0", "a0", 0, 0, 2, 2),
                GridItem("item:p1", "a1", 2, 0, page = 1),
                GridItem("item:p1b", "a2", 3, 3, page = 1),
            ),
        )
        // (0,0) is taken on page 0, free on page 1.
        val moved = LayoutOps.gridMove(l, "item:p1", 0, 0, ctx())!!
        assertEquals(GridItem("item:p1", "a1", 0, 0, page = 1), moved.gridItems.single { it.id == "item:p1" })
        // Growing to 2 x 2 at (0,0) of page 1: page 0's item there doesn't count.
        assertEquals(2, LayoutOps.gridResize(moved, "item:p1", 2, 2, ctx())!!.gridItems.single { it.id == "item:p1" }.spanX)
        // Page 1's own items do.
        assertNull(LayoutOps.gridMove(l, "item:p1", 3, 3, ctx()))
    }

    // ---- Drag and drop ----

    @Test
    fun aRingAppDroppedOnTheSecondGridPage_landsThere() {
        val l = layoutOf(fullPage(0) + GridItem("item:p1", "a50", 0, 0, page = 1))
        val moved = LayoutMoves.plan(l, rings, "r1", ItemSource.Ring(HomePages.rings[0].id), DropSpot.Cell(2, 3, page = 1), ctx(apps + "r1")) as LayoutMoves.Result.Moved
        val placed = moved.layout.gridItems.single { it.ref == "r1" }
        assertEquals(Triple(2, 3, 1), Triple(placed.x, placed.y, placed.page))
        // The same cell of page 0 holds app a14: dropped there, the two make a folder on page 0.
        val merged = LayoutMoves.plan(l, rings, "r1", ItemSource.Ring(HomePages.rings[0].id), DropSpot.Cell(2, 3, page = 0), ctx(apps + "r1")) as LayoutMoves.Result.Moved
        val folderItem = merged.layout.gridItems.single { it.id == "item:0:2,3" }
        assertEquals(0, folderItem.page)
        assertEquals(listOf("a14", "r1"), merged.layout.folders.getValue(folderItem.ref).keys)
    }

    @Test
    fun aDropPastTheLastPage_makesTheNextPage_notOneFurther() {
        val l = layoutOf(fullPage(0))
        val moved = LayoutMoves.plan(l, rings, "r1", ItemSource.Ring(HomePages.rings[0].id), DropSpot.Cell(1, 1, page = 5), ctx(apps + "r1")) as LayoutMoves.Result.Moved
        assertEquals(1, moved.layout.gridItems.single { it.ref == "r1" }.page)
    }

    @Test
    fun aHiddenAppsCell_takesNoDrop() {
        val l = layoutOf(listOf(GridItem("item:hidden", "a0", 0, 0)))
        val result = LayoutMoves.plan(l, rings, "r1", ItemSource.Ring(HomePages.rings[0].id), DropSpot.Cell(0, 0), ctx(apps - "a0" + "r1"))
        assertTrue(result is LayoutMoves.Result.Failed)
    }

    // ---- Empty pages at the end ----

    @Test
    fun emptyPagesAtTheEnd_areDropped_butOneGridPageStays() {
        val l = layoutOf(fullPage(0) + GridItem("item:p1", "a50", 0, 0, page = 1))
        val ui = HomeUiState()
        assertEquals(4, HomePages.pageCount(l, ui))
        // The second page's only item goes: so does the page.
        val removed = LayoutOps.gridRemove(l, "item:p1")
        assertEquals(1, removed.gridPageCount)
        assertEquals(3, HomePages.pageCount(removed, ui))
        // Moved back to the first page by drag and drop: the same.
        val freed = layoutOf(fullPage(0).drop(1) + GridItem("item:p1", "a50", 0, 0, page = 1))
        val moved = LayoutMoves.plan(freed, rings, "a50", ItemSource.Grid("item:p1"), DropSpot.Cell(0, 0, page = 0), ctx()) as LayoutMoves.Result.Moved
        assertEquals(1, moved.layout.gridPageCount)
        // With nothing on any page, the first grid page still shows.
        assertEquals(1, layoutOf(emptyList()).gridPageCount)
        assertEquals(3, HomePages.pageCount(layoutOf(emptyList()), ui))
    }

    // ---- Edit mode's "+" page ----

    @Test
    fun editMode_offersAPlusPage_whoseEmptyPageGoesWhenEditModeEnds() {
        val l = layoutOf(listOf(GridItem("item:p0", "a0", 0, 0)))
        val ui = HomeUiState()
        ui.editMode = true
        assertTrue(HomePages.showsAddPage(l, ui))
        assertEquals(4, HomePages.pageCount(l, ui)) // rings, one grid page, "+"

        // "+" adds an empty page; no "+" after an empty page.
        ui.minGridPages = HomePages.gridPages(l, ui) + 1
        assertEquals(2, HomePages.gridPages(l, ui))
        assertFalse(HomePages.showsAddPage(l, ui))
        assertEquals(4, HomePages.pageCount(l, ui))

        ui.editMode = false
        assertEquals(0, ui.minGridPages)
        assertEquals(3, HomePages.pageCount(l, ui))
    }
}
