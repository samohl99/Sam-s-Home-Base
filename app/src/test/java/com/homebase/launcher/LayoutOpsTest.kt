package com.homebase.launcher

import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.CreatedFolder
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The layout edits HomeViewModel saves (and the test fakes make), as plain functions: folders,
 * rings, the widget page, the Apps screen's order, and apps whose launcher activity changed.
 */
class LayoutOpsTest {

    private val apps = List(12) { "a$it" } + List(6) { "g$it" }
    private fun ctx(shown: Collection<String> = apps) =
        LayoutMoves.Context(shown = shown.toSet(), columns = 4, rows = 6, folderName = "Folder")

    private val google = Folder("folder:google", "Google", 0, listOf("g0", "g1", "g2"))
    private val games = Folder("folder:games", "Games", 0, listOf("g3", "g4"))
    private val homeFolder = Folder("folder:home", "Home", 0, listOf("g5", "a11"))

    /** Apps screen: Google first, then a0..a5 and Games; page 3: a widget, two apps and a folder. */
    private val layout = HomeLayout(
        initialized = true,
        dock = listOf("a6", "a7", null, "a8"),
        folders = mapOf(google.id to google, games.id to games, homeFolder.id to homeFolder),
        drawerOrder = listOf(google.id, "a0", "a1", "a2", "a3", "a4", "a5", games.id),
        gridItems = listOf(
            GridItem("item:w", Refs.widget(7), 0, 0, 4, 2),
            GridItem("item:a9", "a9", 0, 2),
            GridItem("item:a10", "a10", 1, 2),
            GridItem("item:home", homeFolder.id, 2, 2),
        ),
    )

    private fun create(l: HomeLayout, keys: List<String>, source: ItemSource) =
        LayoutOps.folderCreateFromSelection(l, "New", keys, source, ctx(), { NEW }, { ITEM })

    // ---- Folders in the Apps screen ----

    @Test
    fun appsScreenFolder_takesItsFirstAppsPlace_andItsAppsLeaveTheOrder() {
        val created = LayoutOps.folderCreate(layout, "New", listOf("a3", "a1", "a3"), inDrawer = true, ctx(), { NEW }, { ITEM })!!
        val l = created.layout
        assertEquals(listOf(google.id, "a0", NEW, "a2", "a4", "a5", games.id), l.drawerOrder)
        assertEquals(listOf("a3", "a1"), l.folders.getValue(NEW).keys)
        assertEquals(CreatedFolder(NEW, gridItemId = null), created.folder)
        assertEquals(layout.gridItems, l.gridItems)
    }

    @Test
    fun selectInTheAppsScreen_takesThePickedAppsOutOfItsOtherFolders() {
        // g3 leaves Games, which keeps one app (g4): it's dissolved and g4 takes its place.
        val l = create(layout, listOf("a4", "g3", "g0"), ItemSource.Drawer)!!.layout
        assertEquals(listOf("g1", "g2"), l.folders.getValue(google.id).keys)
        assertFalse(games.id in l.folders)
        // The new folder takes the place of the first entry holding one of its apps: Google.
        assertEquals(listOf(NEW, google.id, "a0", "a1", "a2", "a3", "a5", "g4"), l.drawerOrder)
        // A folder on the widget page isn't an Apps screen folder: untouched.
        assertEquals(homeFolder, l.folders.getValue(homeFolder.id))
    }

    @Test
    fun selectInsideAnAppsScreenFolder_makesTheFolderInTheAppsScreen() {
        val created = create(layout, listOf("g1", "g2"), ItemSource.InFolder(google.id))!!
        val l = created.layout
        assertNull(created.folder.gridItemId)
        assertTrue(NEW in l.drawerFolderIds)
        assertEquals(layout.gridItems, l.gridItems) // nothing on Home
        // Google was left with g0 alone: dissolved, g0 in its place.
        assertFalse(google.id in l.folders)
        assertEquals(listOf(NEW, "g0", "a0", "a1", "a2", "a3", "a4", "a5", games.id), l.drawerOrder)
    }

    // ---- Folders on the widget page ----

    @Test
    fun widgetPageFolder_takesTheCellOfItsFirstApp_andFreesTheOthers() {
        val created = create(layout, listOf("a1", "a10", "a9"), ItemSource.Ring(0))!!
        val l = created.layout
        assertEquals(CreatedFolder(NEW, "item:a9"), created.folder)
        assertEquals(GridItem("item:a9", NEW, 0, 2), l.gridItems.single { it.id == "item:a9" })
        assertTrue(l.gridItems.none { it.ref == "a10" })
        assertEquals(listOf("a1", "a10", "a9"), l.folders.getValue(NEW).keys)
        // Ring and dock apps stay where they are, and the Apps screen doesn't change.
        assertEquals(layout.dock, l.dock)
        assertEquals(layout.drawerOrder, l.drawerOrder)
    }

    @Test
    fun widgetPageFolder_withNoAppThere_goesToTheFirstFreeCell() {
        val created = create(layout, listOf("a0", "a6"), ItemSource.Dock(0))!!
        assertEquals(CreatedFolder(NEW, ITEM), created.folder)
        assertEquals(GridItem(ITEM, NEW, 3, 2), created.layout.gridItems.last())
        assertEquals(layout.dock, created.layout.dock)
    }

    @Test
    fun widgetPageFolder_takesThePickedAppsOutOfThePagesOtherFolders() {
        // From inside the page's own folder: a11 leaves it, g5 is left alone and takes its cell.
        val created = create(layout, listOf("a11", "a0"), ItemSource.InFolder(homeFolder.id))!!
        val l = created.layout
        assertFalse(homeFolder.id in l.folders)
        assertEquals(GridItem("item:home", "g5", 2, 2), l.gridItems.single { it.id == "item:home" })
        assertEquals(GridItem(ITEM, NEW, 3, 2), l.gridItems.single { it.ref == NEW })
        // Apps screen folders keep their apps.
        assertEquals(google, l.folders.getValue(google.id))
    }

    // Since grid pages can be added (F10), a full widget page no longer refuses a folder: it goes
    // on a new page. (This used to assert that nothing was made.)
    @Test
    fun widgetPageFull_putsTheFolderOnANewPage() {
        val full = layout.copy(
            gridItems = layout.gridItems + GridItem("item:a3", "a3", 3, 2) + GridItem("item:w2", Refs.widget(8), 0, 3, 4, 3),
        )
        val made = create(full, listOf("a0", "a1"), ItemSource.Ring(0))!!
        assertEquals(GridItem(ITEM, NEW, 0, 0, page = 1), made.layout.gridItems.single { it.ref == NEW })
        val made2 = LayoutOps.folderCreate(full, "New", listOf("a0", "a1"), inDrawer = false, ctx(), { NEW }, { ITEM })!!
        assertEquals(1, made2.layout.gridItems.single { it.ref == NEW }.page)
        // A picked app already on the full page gives the folder its cell.
        val created = create(full, listOf("a0", "a3"), ItemSource.Ring(0))!!
        assertEquals(CreatedFolder(NEW, "item:a3"), created.folder)
    }

    // F08: every saved item takes its cells, also a hidden app's (this used to let a5 take a9's
    // cell while a9 was hidden, so both drew there once it came back).
    @Test
    fun hiddenAppsOnTheWidgetPage_keepTheirCells() {
        val l = LayoutOps.placeInFirstFreeCell(layout, "a5", 1, 1, ctx(apps - "a9"), { ITEM })!!
        assertEquals(GridItem(ITEM, "a5", 3, 2), l.item)
        // A 4 x 5 widget doesn't fit page 3 (rows 0-2 are taken): it goes on a new page.
        assertEquals(GridItem(ITEM, Refs.widget(9), 0, 0, 4, 5, page = 1), LayoutOps.placeInFirstFreeCell(layout, Refs.widget(9), 4, 5, ctx(), { ITEM })!!.item)
        assertEquals(GridItem(ITEM, Refs.widget(9), 0, 3, 4, 3), LayoutOps.placeInFirstFreeCell(layout, Refs.widget(9), 4, 3, ctx(), { ITEM })!!.item)
    }

    @Test
    fun gridMoveAndResize_needFreeCells() {
        assertNull(LayoutOps.gridMove(layout, "item:a9", 1, 2, ctx()))
        assertEquals(GridItem("item:a9", "a9", 3, 5), LayoutOps.gridMove(layout, "item:a9", 3, 5, ctx())!!.gridItems.single { it.id == "item:a9" })
        assertNull(LayoutOps.gridResize(layout, "item:w", 4, 3, ctx()))
        assertEquals(3, LayoutOps.gridResize(layout, "item:w", 3, 2, ctx())!!.gridItems.first().spanX)
        assertTrue(LayoutOps.gridRemove(layout, "item:a10").gridItems.none { it.id == "item:a10" })
    }

    // ---- Taking apps out of folders ----

    @Test
    fun dissolvingAWidgetPageFolder_leavesItsLastAppInItsCell() {
        val l = LayoutOps.folderRemove(layout, homeFolder.id, "g5")
        assertFalse(homeFolder.id in l.folders)
        assertEquals(GridItem("item:home", "a11", 2, 2), l.gridItems.single { it.id == "item:home" })
        assertEquals(layout.drawerOrder, l.drawerOrder)
    }

    @Test
    fun appOutOfAnAppsScreenFolder_goesToTheEnd_andALastAppTakesTheFoldersPlace() {
        val l = LayoutOps.folderRemove(layout, games.id, "g4")
        assertFalse(games.id in l.folders)
        assertEquals(listOf(google.id, "a0", "a1", "a2", "a3", "a4", "a5", "g3", "g4"), l.drawerOrder)
        val l2 = LayoutOps.folderRemove(layout, google.id, "g1")
        assertEquals(listOf("g0", "g2"), l2.folders.getValue(google.id).keys)
        assertEquals(layout.drawerOrder + "g1", l2.drawerOrder)
    }

    @Test
    fun takingEveryAppOutOfAWidgetPageFolderAtOnce_takesTheFolderAndItsCellAway() {
        // One at a time, the folder would dissolve at its last app and that app would stay in its cell.
        val l = LayoutOps.folderRemoveApps(layout, homeFolder.id, setOf("g5", "a11"))
        assertFalse(homeFolder.id in l.folders)
        assertTrue(l.gridItems.none { it.id == "item:home" || it.ref == "g5" || it.ref == "a11" })
        assertEquals(layout.gridItems - layout.gridItems.single { it.id == "item:home" }, l.gridItems)
        assertEquals(layout.drawerOrder, l.drawerOrder)
    }

    @Test
    fun takingSomeAppsOutOfAFolderAtOnce_leavesTheRest_orItsLastAppInItsPlace() {
        val bigger = layout.copy(folders = layout.folders + (homeFolder.id to homeFolder.copy(keys = listOf("g5", "a11", "a0", "a1"))))
        // Two of four: the folder keeps the other two.
        val two = LayoutOps.folderRemoveApps(bigger, homeFolder.id, setOf("a11", "a0"))
        assertEquals(listOf("g5", "a1"), two.folders.getValue(homeFolder.id).keys)
        assertEquals(bigger.gridItems, two.gridItems)
        // Three of four: dissolved, the one left takes the folder's cell.
        val three = LayoutOps.folderRemoveApps(bigger, homeFolder.id, setOf("g5", "a11", "a1"))
        assertFalse(homeFolder.id in three.folders)
        assertEquals(GridItem("item:home", "a0", 2, 2), three.gridItems.single { it.id == "item:home" })
        // Keys that aren't in it change nothing; a folder that's gone neither.
        assertEquals(bigger, LayoutOps.folderRemoveApps(bigger, homeFolder.id, setOf("a5")))
        assertEquals(bigger, LayoutOps.folderRemoveApps(bigger, "folder:gone", setOf("g5")))
    }

    @Test
    fun takingEveryAppOutOfAnAppsScreenFolderAtOnce_listsThemAtTheEnd() {
        val l = LayoutOps.folderRemoveApps(layout, google.id, setOf("g2", "g0", "g1", "a9"))
        assertFalse(google.id in l.folders)
        assertEquals(listOf("a0", "a1", "a2", "a3", "a4", "a5", games.id, "g0", "g1", "g2"), l.drawerOrder)
        assertEquals(layout.gridItems, l.gridItems)
    }

    @Test
    fun deletingAFolder() {
        val home = LayoutOps.folderDelete(layout, homeFolder.id)
        assertFalse(homeFolder.id in home.folders)
        assertTrue(home.gridItems.none { it.id == "item:home" })
        val drawer = LayoutOps.folderDelete(layout, google.id)
        assertEquals(listOf("a0", "a1", "a2", "a3", "a4", "a5", games.id, "g0", "g1", "g2"), drawer.drawerOrder)
    }

    @Test
    fun renameColourAndAdd() {
        var l = LayoutOps.folderRename(layout, games.id, "Play")
        l = LayoutOps.folderSetColor(l, games.id, 3)
        l = LayoutOps.folderAdd(l, games.id, listOf("g4", "a0"))
        assertEquals(Folder(games.id, "Play", 3, listOf("g3", "g4", "a0")), l.folders.getValue(games.id))
        assertEquals(l, LayoutOps.folderRename(l, "folder:none", "x"))
    }

    @Test
    fun addingToAnAppsScreenFolder_takesTheAppOutOfItsOtherFolder() {
        val l = LayoutOps.folderAdd(layout, games.id, listOf("g0"))
        assertEquals(listOf("g3", "g4", "g0"), l.folders.getValue(games.id).keys)
        // One place per app in the Apps screen: g0 left Google.
        assertEquals(listOf("g1", "g2"), l.folders.getValue(google.id).keys)
        assertEquals(1, appsScreenPlaces(l, "g0"))
        assertEquals(layout.drawerOrder, l.drawerOrder)
        // Home is untouched: its folder (also a home screen app's) and the page.
        assertEquals(homeFolder, l.folders.getValue(homeFolder.id))
        assertEquals(layout.gridItems, l.gridItems)
    }

    @Test
    fun addingToAnAppsScreenFolder_dissolvesAFolderLeftWithOneApp_andTakesLooseAppsOutOfTheOrder() {
        val l = LayoutOps.folderAdd(layout, games.id, listOf("g0", "g1", "a2"))
        assertEquals(listOf("g3", "g4", "g0", "g1", "a2"), l.folders.getValue(games.id).keys)
        // Google was left with g2 alone: dissolved, g2 in its place. a2 is in Games only now.
        assertFalse(google.id in l.folders)
        assertEquals(listOf("g2", "a0", "a1", "a3", "a4", "a5", games.id), l.drawerOrder)
        listOf("g0", "g1", "g2", "a2").forEach { assertEquals(it, 1, appsScreenPlaces(l, it)) }
        // Taken out again, an app shows on its own at the end of the Apps screen.
        val out = LayoutOps.folderRemove(l, games.id, "a2")
        assertEquals(listOf("g2", "a0", "a1", "a3", "a4", "a5", games.id, "a2"), out.drawerOrder)
    }

    @Test
    fun addingToAHomeScreenFolder_leavesTheAppsScreenAsItIs() {
        val l = LayoutOps.folderAdd(layout, homeFolder.id, listOf("g0", "a1"))
        assertEquals(listOf("g5", "a11", "g0", "a1"), l.folders.getValue(homeFolder.id).keys)
        assertEquals(google, l.folders.getValue(google.id))
        assertEquals(layout.drawerOrder, l.drawerOrder)
        assertEquals(layout, LayoutOps.folderAdd(layout, "folder:none", listOf("g0")))
    }

    /** How many places app [key] has in the Apps screen: its order and its folders. */
    private fun appsScreenPlaces(l: HomeLayout, key: String): Int =
        l.drawerOrder.count { it == key } + l.drawerFolderIds.count { id -> key in l.folders[id]?.keys.orEmpty() }

    @Test
    fun folderMove_putsTheAppAtThePlace_amongTheAppsThatShow() {
        val f = Folder("folder:f", "F", 0, listOf("a0", "a1", "hidden", "a2", "a3"))
        val l = layout.copy(folders = layout.folders + (f.id to f))
        fun keysAfter(key: String, index: Int) = LayoutOps.folderMove(l, f.id, key, index, ctx().shown).folders.getValue(f.id).keys
        assertEquals(listOf("a1", "hidden", "a2", "a0", "a3"), keysAfter("a0", 2))
        assertEquals(listOf("a3", "a0", "a1", "hidden", "a2"), keysAfter("a3", 0))
        assertEquals(listOf("a0", "hidden", "a2", "a3", "a1"), keysAfter("a1", 3))
        assertEquals(listOf("a0", "hidden", "a2", "a3", "a1"), keysAfter("a1", 99))
        // In its own place, or not in the folder: the same layout.
        assertTrue(LayoutOps.folderMove(l, f.id, "a2", 2, ctx().shown) === l)
        assertTrue(LayoutOps.folderMove(l, f.id, "a9", 0, ctx().shown) === l)
        assertTrue(LayoutOps.folderMove(l, "folder:none", "a0", 1, ctx().shown) === l)
    }

    // ---- Rings ----

    private val ten = List(10) { "r$it" }

    @Test
    fun ringAdd_goesAfterTheApp_andAFullRingRefuses() {
        val ring = SavedRing(ten.take(9), "r4")
        val added = LayoutOps.ringAdd(ring, "r2", "x", ten.toSet() + "x", max = 10)!!
        assertEquals(listOf("r0", "r1", "r2", "x", "r3", "r4", "r5", "r6", "r7", "r8"), added.keys)
        assertEquals("r4", added.frontKey)
        assertNull(LayoutOps.ringAdd(added, "r2", "y", ten.toSet() + "x" + "y", max = 10))
        assertNull(LayoutOps.ringAdd(ring, null, "r3", ten.toSet(), max = 10)) // already on it
        assertEquals(SavedRing(listOf("x"), "x"), LayoutOps.ringAdd(null, null, "x", setOf("x"), max = 10))
    }

    @Test
    fun ringAdd_toARingWithAHiddenApp_takesTheHiddenAppsPlace() {
        // r9 is hidden: the ring shows 9 of its 10 apps, so "Add next to it" is offered.
        val shown = ten.toSet() - "r9" + "x"
        val added = LayoutOps.ringAdd(SavedRing(ten, "r0"), "r0", "x", shown, max = 10)!!
        assertEquals(listOf("r0", "x") + ten.subList(1, 9), added.keys)
        assertEquals(10, added.keys.size) // r9 coming back can't push another app off the ring
        // The front app is the only one not showing: it gives up its place, the app in front now stays.
        val frontHidden = LayoutOps.ringAdd(SavedRing(ten, "r5"), "r0", "x", ten.toSet() - "r5" + "x", max = 10)!!
        assertFalse("r5" in frontHidden.keys)
        assertEquals("r6", frontHidden.frontKey)
    }

    @Test
    fun ringRemove_ofTheFrontApp_bringsTheNextOneToTheFront() {
        val shown = ten.toSet()
        assertEquals(SavedRing(ten - "r3", "r4"), LayoutOps.ringRemove(SavedRing(ten, "r3"), "r3", shown, 10))
        assertEquals(SavedRing(ten - "r9", "r0"), LayoutOps.ringRemove(SavedRing(ten, "r9"), "r9", shown, 10))
        assertEquals(SavedRing(ten - "r3", "r1"), LayoutOps.ringRemove(SavedRing(ten, "r1"), "r3", shown, 10))
        // The next app showing: hidden ones are skipped.
        assertEquals("r5", LayoutOps.ringRemove(SavedRing(ten, "r3"), "r3", shown - "r4", 10).frontKey)
    }

    @Test
    fun ringReplaceAndFront() {
        assertEquals(SavedRing(listOf("r0", "x", "r2"), "x"), LayoutOps.ringReplace(SavedRing(listOf("r0", "r1", "r2"), "r1"), "r1", "x"))
        assertEquals(SavedRing(listOf("r0", "r2"), "r0"), LayoutOps.ringReplace(SavedRing(listOf("r0", "r1", "r2"), "r0"), "r1", "r2"))
        assertEquals(SavedRing(ten, "r7"), LayoutOps.ringFront(SavedRing(ten, "r0"), "r7"))
    }

    @Test
    fun shownFront_whileTheSavedFrontAppDoesntShow_isTheAppThatSlidIntoItsPlace() {
        assertEquals("r3", LayoutOps.shownFront(ten, "r3", ten))
        assertEquals("r4", LayoutOps.shownFront(ten, "r3", ten - "r3"))
        assertEquals("r5", LayoutOps.shownFront(ten, "r3", ten - "r3" - "r4"))
        assertEquals("r0", LayoutOps.shownFront(ten, "r9", ten - "r9")) // going round
        assertEquals("r3", LayoutOps.shownFront(ten, "r3", emptyList())) // nothing shows: kept
        assertNull(LayoutOps.shownFront(ten, null, ten))
    }

    @Test
    fun dropOnARingWithAHiddenApp_takesTheHiddenAppsPlace_andKeepsTheFront() {
        val rings = mapOf(0 to SavedRing(ten, "r9"))
        // r9 (in front) is hidden, so the ring shows r0 in front; x is dropped there from the Apps screen.
        val moved = LayoutMoves.plan(layout, rings, "x", ItemSource.Drawer, DropSpot.Ring(0, 3), ctx(ten - "r9" + "x"))
        val ring = (moved as LayoutMoves.Result.Moved).rings.getValue(0)
        assertEquals(listOf("r0", "r1", "r2", "x", "r3", "r4", "r5", "r6", "r7", "r8"), ring.keys)
        assertEquals("r0", ring.frontKey)
        // A ring showing all ten refuses.
        val full = LayoutMoves.plan(layout, mapOf(0 to SavedRing(ten, "r0")), "x", ItemSource.Drawer, DropSpot.Ring(0, 3), ctx(ten + "x"))
        assertEquals(LayoutMoves.Result.Failed(com.homebase.launcher.ui.dnd.MoveResult.NO_ROOM), full)
    }

    // ---- Apps screen order ----

    @Test
    fun drawerMove_keepsWhatDoesntShowInItsPlace() {
        // a2 is hidden and Games has only hidden apps: neither shows, both keep their places.
        val l = layout.copy(drawerOrder = layout.drawerOrder + "a6")
        val shown = listOf(google.id, "a0", "a1", "a3", "a4", "a5", "a6")
        val moved = LayoutOps.drawerMove(l, shown, "a5", 1)!!
        assertEquals(listOf(google.id, "a5", "a0", "a1", "a2", "a3", "a4", games.id, "a6"), moved.drawerOrder)
        assertTrue(games.id in moved.drawerFolderIds)
        // To the very end: after the last app that shows.
        assertEquals(listOf(google.id, "a1", "a2", "a3", "a4", "a5", games.id, "a6", "a0"), LayoutOps.drawerMove(l, shown, "a0", 99)!!.drawerOrder)
        assertNull(LayoutOps.drawerMove(l, shown, "a2", 0))
    }

    @Test
    fun drawerMove_listsAppsNotListedYet_andTurnsOnTheCustomOrder() {
        val l = layout.copy(drawerOrder = listOf(google.id), drawerSort = DrawerSort.CUSTOM)
        val moved = LayoutOps.drawerMove(l, listOf(google.id, "a0", "a1", "a2"), "a2", 0)!!
        assertEquals(listOf("a2", google.id, "a0", "a1"), moved.drawerOrder)
        val alphabetical = l.copy(drawerSort = DrawerSort.ALPHABETICAL)
        val fromAlpha = LayoutOps.drawerMove(alphabetical, listOf("a0", "a1", google.id), "a1", 0)!!
        assertEquals(listOf("a1", "a0", google.id), fromAlpha.drawerOrder)
        assertEquals(DrawerSort.CUSTOM, fromAlpha.drawerSort)
    }

    @Test
    fun newApps_goAtTheEnd_inTheOrderTheyArrive() {
        val l = LayoutOps.appendNewApps(layout, listOf("a0", "zz", "g4", "b1", "a6"))
        // g4 is in Games: it has its place already. a6 (the dock) shows in the Apps screen too.
        assertEquals(layout.drawerOrder + listOf("zz", "b1", "a6"), l.drawerOrder)
        assertEquals(l, LayoutOps.appendNewApps(l, listOf("b1", "zz")))
        val later = LayoutOps.appendNewApps(l, listOf("aa", "zz", "b1"))
        assertEquals("aa", later.drawerOrder.last())
        // Nothing before the first-run set-up.
        assertEquals(HomeLayout(), LayoutOps.appendNewApps(HomeLayout(), listOf("a0")))
    }

    // ---- Apps that changed their launcher activity ----

    private val telegram = "org.telegram/.DefaultIcon#0"
    private val telegramBlue = "org.telegram/.BlueIcon#0"
    private val work = "org.telegram/.DefaultIcon#10"

    @Test
    fun keyRenames_findTheAppsNewLauncherActivity_onlyWhileTheAppIsInstalled() {
        val installed = listOf(telegramBlue, work, "com.other/.Main#0")
        val renames = LayoutOps.keyRenames(listOf(telegram, work, "gone.app/.Main#0", "a0"), installed)
        assertEquals(mapOf(telegram to telegramBlue), renames)
        // Several launcher activities: the one the system lists first is chosen.
        val two = LayoutOps.keyRenames(listOf(telegram), listOf(telegramBlue, "org.telegram/.Red#0")) { it.last() }
        assertEquals(mapOf(telegram to "org.telegram/.Red#0"), two)
        // Another profile's copy isn't the same app.
        assertEquals(emptyMap<String, String>(), LayoutOps.keyRenames(listOf(telegram), listOf(work)))
    }

    @Test
    fun renameKeys_repointsEveryPlace() {
        val l = HomeLayout(
            initialized = true,
            dock = listOf(telegram, telegramBlue, null, "a0"),
            folders = mapOf(google.id to google.copy(keys = listOf("g0", telegram))),
            drawerOrder = listOf(google.id, telegram, "a0"),
            gridItems = listOf(GridItem("item:t", telegram, 0, 0), GridItem("item:w", Refs.widget(3), 1, 0)),
        )
        val renames = mapOf(telegram to telegramBlue)
        val renamed = LayoutOps.renameKeys(l, renames)
        assertEquals(listOf(telegramBlue, null, null, "a0"), renamed.dock) // never twice in the dock
        assertEquals(listOf("g0", telegramBlue), renamed.folders.getValue(google.id).keys)
        assertEquals(listOf(google.id, telegramBlue, "a0"), renamed.drawerOrder)
        assertEquals(listOf(telegramBlue, Refs.widget(3)), renamed.gridItems.map { it.ref })

        assertEquals(
            SavedRing(listOf("a0", telegramBlue), telegramBlue),
            LayoutOps.renameKeys(SavedRing(listOf("a0", telegram, telegramBlue), telegram), renames),
        )
        val known = LayoutOps.savedAppKeys(l, mapOf(0 to SavedRing(listOf("r0"), "r0")), setOf("h0"))
        assertEquals(setOf(telegram, telegramBlue, "a0", "g0", "r0", "h0"), known)
    }

    @Test
    fun hiddenApps_stayHidden_underTheirNewKey() {
        val renames = mapOf(telegram to telegramBlue)
        assertEquals(setOf("h0", telegramBlue), LayoutOps.renameHidden(setOf("h0", telegram), renames, known = setOf("h0", telegram)))
        // The app had that activity all along (it was saved somewhere): it stays as the owner set it.
        assertEquals(setOf(telegram), LayoutOps.renameHidden(setOf(telegram), renames, known = setOf(telegram, telegramBlue)))
    }

    private companion object {
        const val NEW = "folder:new"
        const val ITEM = "item:new"
    }
}
