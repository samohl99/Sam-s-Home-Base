package com.homebase.launcher

import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.data.ShortcutPins
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Apps uninstalled for good give their places up ([LayoutOps.pruneApps]), and grid pages never
 * keep an empty page between others ([LayoutOps.compactGridPages], [LayoutOps.removeGridPage]).
 */
class PruneAppsTest {

    /** A real-looking app key: "com.example.<name>/.Main#<serial>". */
    private fun key(name: String, serial: Long = 0) = "com.example.$name/.Main#$serial"

    private val ring0 = HomePages.rings[0].id
    private val ring1 = HomePages.rings[1].id

    private val kept = List(6) { key("kept$it") }
    private val gone = key("trial")
    private val hiddenApp = key("hidden")

    private fun ctx(shown: Collection<String>) =
        LayoutMoves.Context(shown = shown.toSet(), columns = 4, rows = 6, folderName = "Folder")

    private fun layout(
        grid: List<GridItem> = emptyList(),
        dock: List<String?> = listOf(kept[0], null, null, null),
        folders: List<Folder> = emptyList(),
        drawerOrder: List<String> = emptyList(),
    ) = HomeLayout(
        initialized = true,
        dock = dock,
        folders = folders.associateBy { it.id },
        drawerOrder = drawerOrder,
        gridItems = grid,
    )

    private val rings = mapOf(
        ring0 to SavedRing(listOf(kept[0], kept[1], kept[2]), kept[0]),
        ring1 to SavedRing(listOf(kept[3], kept[4]), kept[3]),
    )

    private fun prune(l: HomeLayout, removed: Set<String> = setOf(gone), r: Map<Int, SavedRing> = rings, hidden: Set<String> = emptySet()) =
        LayoutOps.pruneApps(l, r, hidden, removed, shown = (kept + gone).toSet() - hidden)

    // ---- Grid pages ----

    @Test
    fun anAppAloneOnItsGridPage_freesItsCell_andThePageGoes() {
        // A trial app that "Add new apps to Home screen" put on a new page after a full one.
        val first = GridItem("item:k", kept[1], 0, 0)
        val trial = GridItem("item:trial", gone, 0, 0, page = 1)
        val before = layout(listOf(first, trial))
        assertEquals(2, before.gridPageCount)
        // While it's saved, its cell refuses a drop (it may only be hidden).
        assertTrue(LayoutMoves.plan(before, rings, kept[2], ItemSource.Ring(ring0), DropSpot.Cell(0, 0, page = 1), ctx(kept)) is LayoutMoves.Result.Failed)

        val after = prune(before).layout
        assertEquals(listOf(first), after.gridItems)
        assertEquals(1, after.gridPageCount)
        assertEquals(3, HomePages.pageCount(after, HomeUiState()))
        // The cell it had takes a drop now, and a new app can be placed there.
        val moved = LayoutMoves.plan(after, rings, kept[2], ItemSource.Ring(ring0), DropSpot.Cell(1, 0, page = 0), ctx(kept))
        assertTrue(moved is LayoutMoves.Result.Moved)
        assertEquals(GridItem("item:new", key("new"), 1, 0), LayoutOps.placeInFirstFreeCell(after, key("new"), 1, 1, ctx(kept), { "item:new" })!!.item)
    }

    @Test
    fun anUninstalledAppsCell_takesADropAgain() {
        val before = layout(listOf(GridItem("item:trial", gone, 2, 3), GridItem("item:k", kept[1], 0, 0)))
        val after = prune(before).layout
        val moved = LayoutMoves.plan(after, rings, kept[2], ItemSource.Ring(ring0), DropSpot.Cell(2, 3), ctx(kept)) as LayoutMoves.Result.Moved
        assertEquals(2 to 3, moved.layout.gridItems.single { it.ref == kept[2] }.let { it.x to it.y })
    }

    @Test
    fun aHiddenApp_isNotRemoved_andKeepsItsCell() {
        val before = layout(listOf(GridItem("item:hidden", hiddenApp, 0, 0), GridItem("item:trial", gone, 1, 0)))
        val after = prune(before, hidden = setOf(hiddenApp)).layout
        assertEquals(listOf(GridItem("item:hidden", hiddenApp, 0, 0)), after.gridItems)
        assertTrue(LayoutMoves.plan(after, rings, kept[2], ItemSource.Ring(ring0), DropSpot.Cell(0, 0), ctx(kept)) is LayoutMoves.Result.Failed)
    }

    // ---- Folders ----

    @Test
    fun aTwoAppHomeFolder_dissolvesIntoTheOtherApp_inTheSameCell() {
        val folder = Folder("folder:home", "Games", 0, listOf(kept[1], gone))
        val before = layout(listOf(GridItem("item:f", folder.id, 2, 1, page = 0)), folders = listOf(folder))
        val after = prune(before).layout
        assertFalse(folder.id in after.folders)
        assertEquals(listOf(GridItem("item:f", kept[1], 2, 1)), after.gridItems)
    }

    @Test
    fun aBiggerFolder_justLosesTheApp() {
        val folder = Folder("folder:home", "Games", 3, listOf(kept[1], gone, kept[2]))
        val after = prune(layout(listOf(GridItem("item:f", folder.id, 0, 0)), folders = listOf(folder))).layout
        assertEquals(folder.copy(keys = listOf(kept[1], kept[2])), after.folders.getValue(folder.id))
        assertEquals("item:f", after.gridItems.single().id)
    }

    @Test
    fun aFolderWhoseAppsAreAllGone_freesItsCell_andItsPage() {
        val folder = Folder("folder:home", "Trials", 0, listOf(gone, key("trial2")))
        val before = layout(
            listOf(GridItem("item:k", kept[1], 0, 0), GridItem("item:f", folder.id, 0, 0, page = 1), GridItem("item:k2", kept[2], 0, 0, page = 2)),
            folders = listOf(folder),
        )
        val after = prune(before, removed = setOf(gone, key("trial2"))).layout
        assertFalse(folder.id in after.folders)
        assertEquals(listOf(GridItem("item:k", kept[1], 0, 0), GridItem("item:k2", kept[2], 0, 0, page = 1)), after.gridItems)
    }

    @Test
    fun anAppsScreenFolderOfTwo_dissolvesIntoTheOtherAppsPlace() {
        val folder = Folder("folder:apps", "Tools", 0, listOf(gone, kept[5]))
        val before = layout(folders = listOf(folder), drawerOrder = listOf(kept[1], folder.id, kept[2]))
        val after = prune(before).layout
        assertFalse(folder.id in after.folders)
        assertEquals(listOf(kept[1], kept[5], kept[2]), after.drawerOrder)
    }

    // ---- Dock, rings, hidden apps, Apps screen ----

    @Test
    fun aDockSlot_isEmptied() {
        val after = prune(layout(dock = listOf(kept[0], gone, null, kept[1]))).layout
        assertEquals(listOf(kept[0], null, null, kept[1]), after.dock)
    }

    @Test
    fun aRingsFrontApp_givesTheFrontToTheAppThatSlidIntoItsPlace() {
        val r = rings + (ring0 to SavedRing(listOf(kept[0], gone, kept[1], kept[2]), gone))
        val pruned = prune(layout(), r = r)
        assertEquals(SavedRing(listOf(kept[0], kept[1], kept[2]), kept[1]), pruned.rings.getValue(ring0))
        // The other ring is left as it was.
        assertSame(r.getValue(ring1), pruned.rings.getValue(ring1))
    }

    @Test
    fun aRingApp_thatIsNotInFront_justLeaves() {
        val r = rings + (ring1 to SavedRing(listOf(kept[3], gone, kept[4]), kept[4]))
        assertEquals(SavedRing(listOf(kept[3], kept[4]), kept[4]), prune(layout(), r = r).rings.getValue(ring1))
    }

    @Test
    fun aHiddenUninstalledApp_isNoLongerHidden_andTheAppsScreenOrderKeepsIt() {
        val before = layout(drawerOrder = listOf(kept[1], gone, kept[2]))
        val pruned = LayoutOps.pruneApps(before, rings, setOf(gone, hiddenApp), setOf(gone), kept.toSet())
        assertEquals(setOf(hiddenApp), pruned.hidden)
        // A reinstall goes back to its place in the Apps screen.
        assertEquals(listOf(kept[1], gone, kept[2]), pruned.layout.drawerOrder)
    }

    @Test
    fun nothingRemoved_changesNothing() {
        val before = layout(listOf(GridItem("item:k", kept[1], 0, 0)))
        val pruned = LayoutOps.pruneApps(before, rings, setOf(hiddenApp), emptySet(), kept.toSet())
        assertSame(before, pruned.layout)
        assertSame(rings, pruned.rings)
    }

    // ---- Compacting grid pages ----

    @Test
    fun compactGridPages_dropsAnEmptyMiddlePage_andLaterPagesMoveDown() {
        val l = layout(
            listOf(
                GridItem("item:a", kept[1], 0, 0),
                GridItem("item:b", kept[2], 1, 1, page = 2),
                GridItem("item:c", kept[3], 0, 0, page = 4),
            ),
        )
        assertEquals(5, l.gridPageCount)
        val compact = LayoutOps.compactGridPages(l)
        assertEquals(listOf(0, 1, 2), compact.gridItems.map { it.page })
        assertEquals(l.gridItems.map { it.copy(page = 0) }, compact.gridItems.map { it.copy(page = 0) })
        assertEquals(3, compact.gridPageCount)
        // Without gaps (or without items) it's the same layout.
        assertSame(compact, LayoutOps.compactGridPages(compact))
        val empty = layout()
        assertSame(empty, LayoutOps.compactGridPages(empty))
    }

    @Test
    fun removingTheLastItemOfAMiddlePage_movesTheLaterPagesDown() {
        val l = layout(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:b", kept[2], 0, 0, page = 1), GridItem("item:c", kept[3], 0, 0, page = 2)))
        val removed = LayoutOps.gridRemove(l, "item:b")
        assertEquals(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:c", kept[3], 0, 0, page = 1)), removed.gridItems)
    }

    @Test
    fun aDeletedOrEmptiedHomeFolder_takesItsPageWithIt() {
        val folder = Folder("folder:home", "Games", 0, listOf(kept[4], kept[5]))
        val l = layout(
            listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:f", folder.id, 0, 0, page = 1), GridItem("item:c", kept[3], 0, 0, page = 2)),
            folders = listOf(folder),
        )
        assertEquals(listOf(0, 1), LayoutOps.folderDelete(l, folder.id).gridItems.map { it.page })
        // Selection mode's Remove of all its apps: the folder goes, and so does its page.
        val emptied = LayoutOps.folderRemoveApps(l, folder.id, folder.keys.toSet())
        assertFalse(folder.id in emptied.folders)
        assertEquals(listOf("item:a" to 0, "item:c" to 1), emptied.gridItems.map { it.id to it.page })
    }

    @Test
    fun aPinnedShortcutWhoseAppWasUninstalled_takesItsPageWithIt() {
        val shortcut = Refs.shortcut("com.example.chat", "contact", 0)
        val l = layout(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:s", shortcut, 0, 0, page = 1), GridItem("item:c", kept[3], 0, 0, page = 2)))
        val after = ShortcutPins.withoutGone(l, setOf(shortcut))
        assertEquals(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:c", kept[3], 0, 0, page = 1)), after.gridItems)
    }

    @Test
    fun aMoveThatEmptiesAMiddlePage_compactsThePages() {
        val l = layout(
            listOf(
                GridItem("item:a", kept[1], 0, 0),
                GridItem("item:b", kept[2], 0, 0, page = 1),
                GridItem("item:c", kept[3], 0, 0, page = 2),
            ),
        )
        // The middle page's only app, dropped on the last page: it lands there, then that page moves down.
        val moved = LayoutMoves.plan(l, rings, kept[2], ItemSource.Grid("item:b"), DropSpot.Cell(1, 0, page = 2), ctx(kept)) as LayoutMoves.Result.Moved
        assertEquals(
            listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:c", kept[3], 0, 0, page = 1), GridItem("item:b", kept[2], 1, 0, page = 1)),
            moved.layout.gridItems,
        )
        // Dropped on Remove, the same.
        val removed = LayoutMoves.plan(l, rings, kept[2], ItemSource.Grid("item:b"), DropSpot.Remove, ctx(kept)) as LayoutMoves.Result.Moved
        assertEquals(listOf(0, 1), removed.layout.gridItems.map { it.page })
    }

    @Test
    fun selectCreateFolder_fromApps_onSeveralPages_leavesNoEmptyPage() {
        val l = layout(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:b", kept[2], 0, 0, page = 1), GridItem("item:c", kept[3], 0, 0, page = 2)))
        val created = LayoutOps.folderCreate(l, "Folder", listOf(kept[1], kept[2]), inDrawer = false, ctx(kept), { "folder:new" })!!
        assertEquals(listOf("item:a" to 0, "item:c" to 1), created.layout.gridItems.map { it.id to it.page })
        assertEquals("folder:new", created.layout.gridItems.single { it.id == "item:a" }.ref)
    }

    @Test
    fun selectCreateFolder_fromEveryAppOfAHomeFolderAloneOnAMiddlePage_leavesNoEmptyPage() {
        // Page 0: A with free cells; page 1: only the home folder "Social"; page 2: B.
        val social = Folder("folder:social", "Social", 0, listOf(kept[4], kept[5]))
        val l = layout(
            listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:f", social.id, 0, 0, page = 1), GridItem("item:b", kept[2], 0, 0, page = 2)),
            folders = listOf(social),
        )
        // Select inside "Social", tick both its apps, Create folder: "Social" dissolves with its cell,
        // and no ticked app has a cell of its own, so the new folder takes the first free cell.
        val created = LayoutOps.folderCreateFromSelection(
            l, "Folder", social.keys, ItemSource.InFolder(social.id), ctx(kept), { "folder:new" }, { "item:new" },
        )!!
        val out = created.layout
        assertEquals(
            setOf("item:a" to 0, "item:new" to 0, "item:b" to 1),
            out.gridItems.mapTo(HashSet()) { it.id to it.page },
        )
        assertEquals(GridItem("item:new", "folder:new", 1, 0), out.gridItems.single { it.id == "item:new" })
        assertEquals(2, out.gridPageCount)
        assertTrue((0 until out.gridPageCount).all { out.gridItemsOn(it).isNotEmpty() })
        assertFalse(social.id in out.folders)
        assertEquals(social.keys, out.folders.getValue("folder:new").keys)
        // The folder that opens next is found by its item id, which compaction kept.
        assertEquals("item:new", created.folder.gridItemId)
    }

    // ---- Removing a page ----

    @Test
    fun removeGridPage_takesEverythingOnIt_freesItsWidgets_andMovesLaterPagesDown() {
        val homeFolder = Folder("folder:home", "Games", 0, listOf(kept[4], kept[5]))
        val appsFolder = Folder("folder:apps", "Tools", 0, listOf(kept[2], kept[3]))
        val l = layout(
            listOf(
                GridItem("item:a", kept[1], 0, 0),
                GridItem("item:w1", Refs.widget(41), 0, 0, 4, 2, page = 1),
                GridItem("item:f", homeFolder.id, 0, 2, page = 1),
                GridItem("item:s", Refs.shortcut("com.example.chat", "contact", 0), 1, 2, page = 1),
                GridItem("item:w2", Refs.widget(42), 0, 3, 2, 2, page = 1),
                GridItem("item:c", kept[3], 0, 0, page = 2),
            ),
            folders = listOf(homeFolder, appsFolder),
            drawerOrder = listOf(appsFolder.id),
        )
        val removed = LayoutOps.removeGridPage(l, 1)
        assertEquals(listOf(41, 42), removed.widgetIds)
        assertEquals(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:c", kept[3], 0, 0, page = 1)), removed.layout.gridItems)
        assertFalse(homeFolder.id in removed.layout.folders)
        assertTrue(appsFolder.id in removed.layout.folders)
        assertEquals(2, removed.layout.gridPageCount)
    }

    @Test
    fun removeGridPage_ofAnEmptyPage_changesNothing() {
        val l = layout(listOf(GridItem("item:a", kept[1], 0, 0)))
        val removed = LayoutOps.removeGridPage(l, 1)
        assertSame(l, removed.layout)
        assertTrue(removed.widgetIds.isEmpty())
    }

    @Test
    fun removeGridPage_ofAnEmptyMiddlePage_movesTheLaterPagesDown() {
        // An empty page left between others (saved by an older version, say): its trash takes it away.
        val l = layout(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:c", kept[3], 1, 1, page = 2)))
        assertEquals(3, l.gridPageCount)
        val removed = LayoutOps.removeGridPage(l, 1)
        assertEquals(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:c", kept[3], 1, 1, page = 1)), removed.layout.gridItems)
        assertEquals(2, removed.layout.gridPageCount)
        assertTrue(removed.widgetIds.isEmpty())
        assertEquals(l.folders, removed.layout.folders)
    }

    // ---- Following the page showing ----

    @Test
    fun followedGridPage_followsItsItems_whenPagesBeforeItGo() {
        val old = layout(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:b", kept[2], 0, 0, page = 1), GridItem("item:c", kept[3], 1, 0, page = 1)))
        val new = LayoutOps.gridRemove(old, "item:a")
        assertEquals(0, LayoutOps.followedGridPage(old, new, 1))
        // The page whose item went: nothing to follow; a page that didn't move: stays.
        assertNull(LayoutOps.followedGridPage(old, new, 0))
        val same = LayoutOps.gridRemove(old, "item:c")
        assertNull(LayoutOps.followedGridPage(old, same, 1))
    }

    @Test
    fun followedGridPage_ofAnEmptyPage_followsTheItemThatLandedThere() {
        // The first page's only app dropped on the empty page after the last one.
        val old = layout(listOf(GridItem("item:a", kept[1], 0, 0), GridItem("item:b", kept[2], 0, 0, page = 1)))
        val moved = (LayoutMoves.plan(old, rings, kept[1], ItemSource.Grid("item:a"), DropSpot.Cell(2, 2, page = 2), ctx(kept)) as LayoutMoves.Result.Moved).layout
        assertEquals(1, moved.gridItems.single { it.id == "item:a" }.page)
        assertEquals(1, LayoutOps.followedGridPage(old, moved, 2) { it.id == "item:a" })
        assertNull(LayoutOps.followedGridPage(old, moved, 2))
    }
}
