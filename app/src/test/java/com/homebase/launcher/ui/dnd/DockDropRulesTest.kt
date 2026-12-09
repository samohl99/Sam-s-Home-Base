package com.homebase.launcher.ui.dnd

import com.homebase.launcher.HomeMoves
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.RingStore
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.ItemSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Drops on the dock ([LayoutMoves], saved by [HomeMoves] in the real stores):
 * - a slot whose app doesn't show (hidden, or uninstalled and not pruned yet) counts as empty:
 *   its app gives the slot up and never becomes an invisible item where the dragged app was;
 * - an app added from the Apps screen never pushes a dock app that shows off the home screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DockDropRulesTest {

    private val ring0 = HomePages.rings[0].id

    private val ringApps = List(5) { "r$it" }
    private val hidden = "hiddenDock"
    private val uninstalled = "goneDock"
    private val homeFolder = Folder("folder:home", "Games", 0, listOf("f0", "f1", "f2"))
    private val appsFolder = Folder("folder:apps", "Tools", 0, listOf("t0", "t1"))

    /** Installed and not hidden: [hidden] is installed but hidden, [uninstalled] isn't installed. */
    private val shown = (ringApps + listOf("d0", "d2", "g0", "g1", "x0") + homeFolder.keys + appsFolder.keys).toSet()
    private val ctx = LayoutMoves.Context(shown = shown, columns = 4, rows = 6, folderName = "Folder")

    private lateinit var layout: LayoutStore
    private lateinit var rings: RingStore
    private lateinit var moves: HomeMoves

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        layout = LayoutStore(context)
        rings = RingStore(context, HomePages.rings.map { it.id })
        layout.update {
            HomeLayout(
                initialized = true,
                dock = listOf("d0", hidden, "d2", uninstalled),
                folders = mapOf(homeFolder.id to homeFolder, appsFolder.id to appsFolder),
                drawerOrder = listOf(appsFolder.id, "x0"),
                gridItems = listOf(
                    GridItem("item:g0", "g0", 0, 0),
                    GridItem("item:g1", "g1", 1, 0),
                    GridItem("item:f", homeFolder.id, 2, 0),
                ),
            )
        }
        rings.replace(mapOf(ring0 to SavedRing(ringApps, "r0")), sync = true)
        moves = HomeMoves(layout, rings)
    }

    private fun move(ref: String, from: ItemSource, to: DropSpot) = moves.move(ref, from, to, ctx)

    private val l: HomeLayout get() = layout.state.value

    // ---- Slots whose app doesn't show ----

    @Test
    fun aGridApp_onAHiddenAppsSlot_takesIt_andLeavesNothingInItsCell() {
        assertEquals(MoveResult.MOVED, move("g0", ItemSource.Grid("item:g0"), DropSpot.Dock(1)))
        assertEquals(listOf("d0", "g0", "d2", uninstalled), l.dock)
        // No invisible item took g0's cell: it's free for a drop.
        assertTrue(l.gridItems.none { it.id == "item:g0" || it.ref == hidden })
        assertEquals(MoveResult.MOVED, move("r1", ItemSource.Ring(ring0), DropSpot.Cell(0, 0)))
        assertEquals("r1", l.gridItems.single { it.x == 0 && it.y == 0 }.ref)
    }

    @Test
    fun aGridApp_onAnUninstalledAppsSlot_takesIt_andLeavesNothingInItsCell() {
        assertEquals(MoveResult.MOVED, move("g1", ItemSource.Grid("item:g1"), DropSpot.Dock(3)))
        assertEquals(listOf("d0", hidden, "d2", "g1"), l.dock)
        assertTrue(l.gridItems.none { it.ref == uninstalled })
        assertEquals(listOf("item:g0", "item:f"), l.gridItems.map { it.id })
    }

    @Test
    fun aRingApp_onAHiddenAppsSlot_takesIt_andTheHiddenAppGoesNowhere() {
        assertEquals(MoveResult.MOVED, move("r2", ItemSource.Ring(ring0), DropSpot.Dock(1)))
        assertEquals("r2", l.dock[1])
        val ring = rings.state.value.getValue(ring0)
        assertEquals(listOf("r0", "r1", "r3", "r4"), ring.keys)
        assertFalse(hidden in ring.keys)
    }

    @Test
    fun aHomeFolderApp_onAnUninstalledAppsSlot_leavesTheFolder_withNothingSwappedIn() {
        assertEquals(MoveResult.MOVED, move("f1", ItemSource.InFolder(homeFolder.id), DropSpot.Dock(3)))
        assertEquals("f1", l.dock[3])
        assertEquals(listOf("f0", "f2"), l.folders.getValue(homeFolder.id).keys)
        // Onto an app that shows it's still a swap.
        assertEquals(MoveResult.MOVED, move("f0", ItemSource.InFolder(homeFolder.id), DropSpot.Dock(0)))
        assertEquals("f0", l.dock[0])
        assertEquals(listOf("d0", "f2"), l.folders.getValue(homeFolder.id).keys)
    }

    @Test
    fun aDockApp_onAHiddenAppsSlot_leavesItsOwnSlotEmpty() {
        assertEquals(MoveResult.MOVED, move("d2", ItemSource.Dock(2), DropSpot.Dock(1)))
        assertEquals(listOf("d0", "d2", null, uninstalled), l.dock)
        // Two that show still swap.
        assertEquals(MoveResult.MOVED, move("d0", ItemSource.Dock(0), DropSpot.Dock(1)))
        assertEquals(listOf("d2", "d0", null, uninstalled), l.dock)
    }

    @Test
    fun theLastAppThatShowsInAFolder_draggedOut_leavesNoInvisibleItem() {
        // A folder of a trial app and one that was uninstalled: pruning dissolved it into the trial app.
        val trialFolder = Folder("folder:trial", "Trials", 0, listOf("x0", uninstalled))
        layout.update { it.copy(folders = it.folders + (trialFolder.id to trialFolder), gridItems = it.gridItems + GridItem("item:t", trialFolder.id, 3, 0)) }
        layout.update { LayoutOps.pruneApps(it, rings.state.value, emptySet(), setOf(uninstalled), shown).layout }
        assertEquals("x0", l.gridItems.single { it.id == "item:t" }.ref)

        assertEquals(MoveResult.MOVED, move("x0", ItemSource.Grid("item:t"), DropSpot.Dock(1)))
        assertTrue(l.gridItems.none { it.id == "item:t" })
        assertTrue(l.gridItems.none { it.x == 3 && it.y == 0 })
    }

    // ---- Apps added from the Apps screen ----

    @Test
    fun anAppsScreenApp_onADockAppThatShows_isRefused_andNothingChanges() {
        val before = l
        val ringsBefore = rings.state.value
        assertEquals(MoveResult.REFUSED, move("x0", ItemSource.Drawer, DropSpot.Dock(0)))
        assertEquals(MoveResult.REFUSED, move("t0", ItemSource.InFolder(appsFolder.id), DropSpot.Dock(2)))
        assertEquals(before, l)
        assertEquals(ringsBefore, rings.state.value)
    }

    @Test
    fun anAppsScreenApp_goesIntoAnEmptySlot_orOneWhoseAppDoesNotShow() {
        layout.update { LayoutOps.dockSet(it, 0, null) }
        assertEquals(MoveResult.MOVED, move("x0", ItemSource.Drawer, DropSpot.Dock(0)))
        assertEquals(MoveResult.MOVED, move("t0", ItemSource.InFolder(appsFolder.id), DropSpot.Dock(1)))
        assertEquals(listOf("x0", "t0", "d2", uninstalled), l.dock)
        // Added, not moved: the Apps screen still has them.
        assertEquals(listOf(appsFolder.id, "x0"), l.drawerOrder)
        assertEquals(appsFolder.keys, l.folders.getValue(appsFolder.id).keys)
        assertTrue(l.gridItems.none { it.ref == hidden })
    }

    @Test
    fun aHomeFolderApp_onADockAppThatShows_stillSwaps() {
        assertEquals(MoveResult.MOVED, move("f2", ItemSource.InFolder(homeFolder.id), DropSpot.Dock(2)))
        assertEquals("f2", l.dock[2])
        assertEquals(listOf("f0", "f1", "d2"), l.folders.getValue(homeFolder.id).keys)
        assertTrue(Refs.isFolder(l.gridItems.single { it.id == "item:f" }.ref))
    }
}
