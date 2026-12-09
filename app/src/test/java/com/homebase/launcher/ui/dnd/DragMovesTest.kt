package com.homebase.launcher.ui.dnd

import android.content.Context
import com.homebase.launcher.HomeMoves
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.MoveJournal
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.RingStore
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.ItemSource
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The move helper behind drag and drop ([HomeMoves], as HomeViewModel.moveItem uses it) on the
 * real [LayoutStore] and [RingStore]: every move is checked against what's saved on disk (fresh
 * stores read back the files), and no move ever loses an app or leaves it in two places, even
 * when the process dies between the two files' writes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DragMovesTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val ring0 = HomePages.rings[0]
    private val ring1 = HomePages.rings[1]

    private val ringA = List(8) { "a$it" }
    private val ringB = List(ring1.maxApps) { "b$it" }
    private val dock = listOf("d0", "d1", null, "d3")
    private val grid = listOf(
        GridItem("item:w", Refs.widget(7), 0, 0, 4, 2),
        GridItem("item:g0", "g0", 0, 2),
        GridItem("item:g1", "g1", 1, 2),
        GridItem("item:f", "folder:home", 2, 2),
    )
    private val homeFolder = Folder("folder:home", "Folder", 0, listOf("f0", "f1", "f2"))
    private val drawerFolder = Folder("folder:drawer", "Tools", 0, listOf("t0", "t1"))
    private val allKeys: Set<String> =
        (ringA + ringB + dock.filterNotNull() + listOf("g0", "g1") + homeFolder.keys + drawerFolder.keys + List(6) { "x$it" }).toSet()

    private val ctx = LayoutMoves.Context(shown = allKeys, columns = 4, rows = 6, folderName = "Folder")

    private lateinit var layout: LayoutStore
    private lateinit var rings: RingStore
    private lateinit var moves: HomeMoves

    @Before
    fun setUp() {
        layout = LayoutStore(context)
        rings = RingStore(context, HomePages.rings.map { it.id })
        layout.update {
            HomeLayout(
                initialized = true,
                dock = dock,
                folders = mapOf(homeFolder.id to homeFolder, drawerFolder.id to drawerFolder),
                drawerOrder = listOf(drawerFolder.id),
                gridItems = grid,
            )
        }
        rings.replace(mapOf(ring0.id to SavedRing(ringA, "a0"), ring1.id to SavedRing(ringB, "b0")), sync = true)
        moves = HomeMoves(layout, rings)
    }

    /** The stores as the next process start would read them. */
    private fun reload(): Pair<HomeLayout, Map<Int, SavedRing>> {
        val l = LayoutStore(context)
        val r = RingStore(context, HomePages.rings.map { it.id })
        MoveJournal.recover(l, r)
        return l.state.value to r.state.value
    }

    /** How many times each app shows on the home screen: rings, dock, widget page and its folders. */
    private fun homeCounts(l: HomeLayout, r: Map<Int, SavedRing>): Map<String, Int> {
        val all = ArrayList<String>()
        r.values.forEach { all += it.keys }
        all += l.dock.filterNotNull()
        l.gridItems.forEach { g ->
            when {
                Refs.isFolder(g.ref) -> all += l.folders[g.ref]?.keys.orEmpty()
                Refs.isApp(g.ref) -> all += g.ref
            }
        }
        return all.groupingBy { it }.eachCount()
    }

    private fun move(ref: String, from: ItemSource, to: DropSpot) = moves.move(ref, from, to, ctx)

    @Test
    fun ringReorder_movesTheAppWithinItsRing_andKeepsTheFront() {
        assertEquals(MoveResult.MOVED, move("a2", ItemSource.Ring(ring0.id), DropSpot.Ring(ring0.id, 5)))
        val (_, r) = reload()
        assertEquals(listOf("a0", "a1", "a3", "a4", "a5", "a2", "a6", "a7"), r.getValue(ring0.id).keys)
        assertEquals("a0", r.getValue(ring0.id).frontKey)
    }

    @Test
    fun ringReorder_ofTheFrontApp_letsItsNeighbourSlideToTheFront() {
        move("a0", ItemSource.Ring(ring0.id), DropSpot.Ring(ring0.id, 3))
        val ring = reload().second.getValue(ring0.id)
        assertEquals(listOf("a1", "a2", "a3", "a0", "a4", "a5", "a6", "a7"), ring.keys)
        assertEquals("a1", ring.frontKey)
        // Dropped back on its own place: nothing moves and it stays in front.
        move("a1", ItemSource.Ring(ring0.id), DropSpot.Ring(ring0.id, 0))
        assertEquals("a1", reload().second.getValue(ring0.id).frontKey)
    }

    @Test
    fun ringToDock_swapsWithTheDockApp_whichTakesTheRingPlace() {
        assertEquals(MoveResult.MOVED, move("a3", ItemSource.Ring(ring0.id), DropSpot.Dock(1)))
        val (l, r) = reload()
        assertEquals(listOf("d0", "a3", null, "d3"), l.dock)
        assertEquals(listOf("a0", "a1", "a2", "d1", "a4", "a5", "a6", "a7"), r.getValue(ring0.id).keys)
        assertNull("the journal is cleared once both files have the move", l.let { LayoutStore(context).journal() })
    }

    @Test
    fun ringToEmptyDockSlot_leavesTheRing() {
        move("a3", ItemSource.Ring(ring0.id), DropSpot.Dock(2))
        val (l, r) = reload()
        assertEquals(listOf("d0", "d1", "a3", "d3"), l.dock)
        assertEquals(ringA - "a3", r.getValue(ring0.id).keys)
    }

    @Test
    fun dockToDock_swaps() {
        move("d0", ItemSource.Dock(0), DropSpot.Dock(3))
        assertEquals(listOf("d3", "d1", null, "d0"), reload().first.dock)
    }

    @Test
    fun dockToRing_insertsIt_andEmptiesTheSlot() {
        assertEquals(MoveResult.MOVED, move("d1", ItemSource.Dock(1), DropSpot.Ring(ring0.id, 2)))
        val (l, r) = reload()
        assertEquals(listOf("d0", null, null, "d3"), l.dock)
        assertEquals(listOf("a0", "a1", "d1", "a2", "a3", "a4", "a5", "a6", "a7"), r.getValue(ring0.id).keys)
        assertEquals("a0", r.getValue(ring0.id).frontKey)
    }

    @Test
    fun fullRing_refuses_andNothingChanges() {
        val before = reload()
        assertEquals(MoveResult.NO_ROOM, move("d0", ItemSource.Dock(0), DropSpot.Ring(ring1.id, 3)))
        assertEquals(before, reload())
    }

    @Test
    fun foldersAndWidgets_canGoOnlyOnTheWidgetPage() {
        assertEquals(MoveResult.REFUSED, move("folder:home", ItemSource.Grid("item:f"), DropSpot.Ring(ring0.id, 0)))
        assertEquals(MoveResult.REFUSED, move(Refs.widget(7), ItemSource.Grid("item:w"), DropSpot.Dock(2)))
        assertEquals(MoveResult.MOVED, move(Refs.widget(7), ItemSource.Grid("item:w"), DropSpot.Cell(0, 4)))
        val w = reload().first.gridItems.single { it.id == "item:w" }
        assertEquals(GridItem("item:w", Refs.widget(7), 0, 4, 4, 2), w)
    }

    @Test
    fun widgetOntoTakenCells_refuses() {
        assertEquals(MoveResult.REFUSED, move(Refs.widget(7), ItemSource.Grid("item:w"), DropSpot.Cell(0, 1)))
    }

    @Test
    fun drawerAppToCell_addsACopy() {
        assertEquals(MoveResult.MOVED, move("x1", ItemSource.Drawer, DropSpot.Cell(3, 3)))
        val (l, _) = reload()
        assertTrue(l.gridItems.any { it.ref == "x1" && it.x == 3 && it.y == 3 })
        assertEquals(listOf(drawerFolder.id), l.drawerOrder)
        // The Apps screen keeps it: dropping it on Remove makes no sense, so it's refused.
        assertEquals(MoveResult.REFUSED, move("x2", ItemSource.Drawer, DropSpot.Remove))
    }

    @Test
    fun appOntoApp_onTheWidgetPage_makesAFolder() {
        assertEquals(MoveResult.MOVED, move("a1", ItemSource.Ring(ring0.id), DropSpot.Cell(1, 2)))
        val (l, r) = reload()
        val cell = l.gridItems.single { it.x == 1 && it.y == 2 }
        val folder = l.folders.getValue(cell.ref)
        assertEquals(listOf("g1", "a1"), folder.keys)
        assertEquals("Folder", folder.name)
        assertTrue("a1" !in r.getValue(ring0.id).keys)
    }

    @Test
    fun appOntoFolder_joinsIt() {
        move("d0", ItemSource.Dock(0), DropSpot.Cell(2, 2))
        val l = reload().first
        assertEquals(listOf("f0", "f1", "f2", "d0"), l.folders.getValue("folder:home").keys)
        assertNull(l.dock[0])
    }

    @Test
    fun appOutOfAFolder_leavesIt_andAFolderOfOneDissolves() {
        move("f0", ItemSource.InFolder("folder:home"), DropSpot.Cell(3, 4))
        move("f1", ItemSource.InFolder("folder:home"), DropSpot.Dock(2))
        val l = reload().first
        assertTrue("folder:home" !in l.folders)
        // The last app took the folder's cell.
        assertEquals("f2", l.gridItems.single { it.id == "item:f" }.ref)
        assertEquals("f1", l.dock[2])
        assertTrue(l.gridItems.any { it.ref == "f0" && it.x == 3 && it.y == 4 })
    }

    @Test
    fun appFromADrawerFolder_isACopy() {
        move("t0", ItemSource.InFolder(drawerFolder.id), DropSpot.Ring(ring0.id, 0))
        val (l, r) = reload()
        assertEquals(listOf("t0", "t1"), l.folders.getValue(drawerFolder.id).keys)
        assertTrue("t0" in r.getValue(ring0.id).keys)
    }

    @Test
    fun remove_takesItOffTheHomeScreen() {
        move("a4", ItemSource.Ring(ring0.id), DropSpot.Remove)
        move("folder:home", ItemSource.Grid("item:f"), DropSpot.Remove)
        val (l, r) = reload()
        assertTrue("a4" !in r.getValue(ring0.id).keys)
        assertTrue(l.gridItems.none { it.id == "item:f" })
        assertTrue("folder:home" !in l.folders)
    }

    // ---- Rearranging an open folder ----

    @Test
    fun inAHomeScreenFolder_anAppChangesPlaces_andTheFolderKeepsEveryApp() {
        val before = layout.state.value
        assertEquals(MoveResult.MOVED, move("f0", ItemSource.InFolder(homeFolder.id), DropSpot.FolderPos(homeFolder.id, 2)))
        val l = layout.state.value
        // Only the order changed: same cell, same rings, nothing added or taken anywhere.
        assertEquals(before.copy(folders = before.folders + (homeFolder.id to homeFolder.copy(keys = listOf("f1", "f2", "f0")))), l)
        assertEquals(homeCounts(before, rings.state.value), homeCounts(l, rings.state.value))

        assertEquals(MoveResult.MOVED, move("f0", ItemSource.InFolder(homeFolder.id), DropSpot.FolderPos(homeFolder.id, 0)))
        assertEquals(listOf("f0", "f1", "f2"), layout.state.value.folders.getValue(homeFolder.id).keys)
    }

    @Test
    fun inAnAppsScreenFolder_anAppChangesPlaces_insteadOfBeingCopied() {
        val before = layout.state.value
        val ringsBefore = rings.state.value
        assertEquals(MoveResult.MOVED, move("t0", ItemSource.InFolder(drawerFolder.id), DropSpot.FolderPos(drawerFolder.id, 1)))
        val l = layout.state.value
        assertEquals(before.copy(folders = before.folders + (drawerFolder.id to drawerFolder.copy(keys = listOf("t1", "t0")))), l)
        assertEquals(ringsBefore, rings.state.value)
    }

    @Test
    fun inAFolder_droppedBackInItsPlace_changesNothing() {
        val before = layout.state.value
        assertEquals(MoveResult.MOVED, move("f1", ItemSource.InFolder(homeFolder.id), DropSpot.FolderPos(homeFolder.id, 1)))
        // Past the end is the last place.
        assertEquals(MoveResult.MOVED, move("f2", ItemSource.InFolder(homeFolder.id), DropSpot.FolderPos(homeFolder.id, 9)))
        assertEquals(before, layout.state.value)
    }

    @Test
    fun aFolderPlace_takesOnlyThatFoldersOwnApps() {
        val before = layout.state.value
        val ringsBefore = rings.state.value
        assertEquals(MoveResult.REFUSED, move("t0", ItemSource.InFolder(drawerFolder.id), DropSpot.FolderPos(homeFolder.id, 0)))
        assertEquals(MoveResult.REFUSED, move("a1", ItemSource.Ring(ring0.id), DropSpot.FolderPos(homeFolder.id, 0)))
        assertEquals(MoveResult.REFUSED, move("folder:home", ItemSource.Grid("item:f"), DropSpot.FolderPos(homeFolder.id, 0)))
        // Not (or no longer) in that folder.
        assertEquals(MoveResult.REFUSED, move("g0", ItemSource.InFolder(homeFolder.id), DropSpot.FolderPos(homeFolder.id, 0)))
        assertEquals(before, layout.state.value)
        assertEquals(ringsBefore, rings.state.value)
    }

    @Test
    fun inAFolderWithAHiddenApp_theHiddenAppKeepsItsPlaceAmongTheOthers() {
        // f1 doesn't show: places count the apps that do (f0, f2), so place 1 is after f2.
        val hidden = ctx.copy(shown = ctx.shown - "f1")
        assertEquals(MoveResult.MOVED, moves.move("f0", ItemSource.InFolder(homeFolder.id), DropSpot.FolderPos(homeFolder.id, 1), hidden))
        assertEquals(listOf("f1", "f2", "f0"), layout.state.value.folders.getValue(homeFolder.id).keys)
    }

    @Test
    fun inAnAppsScreenFolder_aWorkAppItDoesNotShow_keepsItsPlace_whileAHomeFolderCountsIt() {
        // With Personal and Work tabs, work app "w" saved (before the tabs) in the Apps screen's
        // folder shows loose on the Work tab, not in the folder: the panel shows t0, t1, t2, and
        // a place counts those. A Home folder shows "w" too, so there it counts.
        val tabs = ctx.copy(shown = ctx.shown + listOf("w", "t2"), notInAppsScreenFolders = setOf("w"))
        layout.update { l ->
            l.copy(
                folders = l.folders +
                    (drawerFolder.id to drawerFolder.copy(keys = listOf("t0", "w", "t1", "t2"))) +
                    (homeFolder.id to homeFolder.copy(keys = listOf("f0", "w", "f1", "f2"))),
            )
        }
        fun keys(folder: Folder) = layout.state.value.folders.getValue(folder.id).keys

        // t0 onto the 2nd place: after t1 (it was snapping back, before "w").
        assertEquals(MoveResult.MOVED, moves.move("t0", ItemSource.InFolder(drawerFolder.id), DropSpot.FolderPos(drawerFolder.id, 1), tabs))
        assertEquals(listOf("w", "t1", "t0", "t2"), keys(drawerFolder))
        // t1 onto the last place: after t2 (not one place short of it).
        assertEquals(MoveResult.MOVED, moves.move("t1", ItemSource.InFolder(drawerFolder.id), DropSpot.FolderPos(drawerFolder.id, 2), tabs))
        assertEquals(listOf("w", "t0", "t2", "t1"), keys(drawerFolder))

        // In the Home folder the panel shows f0, w, f1, f2: f0 onto the 2nd place goes after w.
        assertEquals(MoveResult.MOVED, moves.move("f0", ItemSource.InFolder(homeFolder.id), DropSpot.FolderPos(homeFolder.id, 1), tabs))
        assertEquals(listOf("w", "f0", "f1", "f2"), keys(homeFolder))

        // Without the tabs (no work profile) the Apps screen's folder shows "w" and counts it.
        assertEquals(MoveResult.MOVED, moves.move("t2", ItemSource.InFolder(drawerFolder.id), DropSpot.FolderPos(drawerFolder.id, 0), ctx.copy(shown = tabs.shown)))
        assertEquals(listOf("t2", "w", "t0", "t1"), keys(drawerFolder))
    }

    @Test
    fun anItemThatIsNotWhereItWasSaid_isRefused() {
        val before = reload()
        assertEquals(MoveResult.REFUSED, move("a1", ItemSource.Dock(0), DropSpot.Ring(ring0.id, 0)))
        assertEquals(MoveResult.REFUSED, move("zz", ItemSource.Ring(ring0.id), DropSpot.Dock(2)))
        assertEquals(before, reload())
    }

    @Test
    fun processDiesBetweenTheTwoWrites_theNextStartFinishesTheMove() {
        // Work out a ring -> dock move, then save it the way MoveJournal does but stop after the
        // first (layout + journal) write, as if the process had been killed there.
        val planned = LayoutMoves.plan(layout.state.value, rings.state.value, "a5", ItemSource.Ring(ring0.id), DropSpot.Dock(0), ctx)
            as LayoutMoves.Result.Moved
        val ringChanges = planned.rings.filter { (id, ring) -> rings.state.value[id] != ring }
        layout.replaceWithJournal(planned.layout, RingStore.encode(ringChanges))

        val onDisk = RingStore(context, HomePages.rings.map { it.id }).state.value
        assertTrue("before recovery the rings file still has the old ring", "a5" in onDisk.getValue(ring0.id).keys)

        val (l, r) = reload()
        assertEquals("a5", l.dock[0])
        assertTrue("a5" !in r.getValue(ring0.id).keys)
        assertTrue("d0" in r.getValue(ring0.id).keys)
        assertEquals(1, homeCounts(l, r)["a5"])
        assertEquals(1, homeCounts(l, r)["d0"])
        assertNull(LayoutStore(context).journal())
    }

    @Test
    fun manyRandomMoves_neverLoseOrDoubleAnApp() {
        val random = Random(42)
        val start = homeCounts(layout.state.value, rings.state.value)
        repeat(300) {
            val l = layout.state.value
            val r = rings.state.value
            // Something on the home screen, from where it is...
            val sources = buildList {
                r.forEach { (id, ring) -> ring.keys.forEach { add(it to ItemSource.Ring(id)) } }
                l.dock.forEachIndexed { slot, key -> if (key != null) add(key to ItemSource.Dock(slot)) }
                l.gridItems.forEach { add(it.ref to ItemSource.Grid(it.id)) }
                l.folders.values.filter { it.id !in l.drawerFolderIds }.forEach { f -> f.keys.forEach { add(it to ItemSource.InFolder(f.id)) } }
            }
            val (ref, from) = sources[random.nextInt(sources.size)]
            // ...to anywhere but Remove.
            val to = when (random.nextInt(3)) {
                0 -> HomePages.rings[random.nextInt(2)].let { DropSpot.Ring(it.id, random.nextInt(it.maxApps + 1)) }
                1 -> DropSpot.Dock(random.nextInt(HomeLayout.DOCK_SLOTS))
                else -> DropSpot.Cell(random.nextInt(4), random.nextInt(6))
            }
            move(ref, from, to)
            val (savedLayout, savedRings) = reload()
            assertEquals("after moving $ref from $from to $to", layout.state.value, savedLayout)
            assertEquals("after moving $ref from $from to $to", rings.state.value, savedRings)
            assertEquals("after moving $ref from $from to $to", start, homeCounts(savedLayout, savedRings))
        }
    }
}
