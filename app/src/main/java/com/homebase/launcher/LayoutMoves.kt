package com.homebase.launcher

import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.GridMath
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.MoveJournal
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.RingStore
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.MoveResult

/**
 * Drag and drop on the saved layout: a pure function from (layout, rings) to the new (layout,
 * rings), so a move is worked out in one piece and then saved in one piece ([HomeMoves]).
 *
 * Rules (One UI's, plus the rings):
 * - Apps from the Apps screen, or from one of its folders, are added; everything else moves.
 * - Rings and the dock hold apps only. A full ring (one showing its maximum) refuses with
 *   [MoveResult.NO_ROOM]; apps saved on a ring that don't show now give up their places.
 * - Dock onto dock swaps. Anything else onto a dock app takes its slot, and the dock app goes
 *   where the dragged app was if that was a ring, a widget page cell or a home screen folder.
 *   An app added from the Apps screen (or one of its folders) is refused there: it goes into an
 *   empty slot, so no dock app leaves the home screen unseen. A slot held by an app that doesn't
 *   show now (hidden or uninstalled) counts as empty: its app gives the slot up and goes nowhere,
 *   as on the rings, instead of turning into an invisible item where the dragged app was.
 * - On a grid page an item needs free cells (also those of hidden, paused or not yet loaded apps'
 *   items, which keep them; uninstalled apps give theirs up, see [LayoutOps.pruneApps]); an app
 *   dropped onto an app makes a folder of the two, onto a folder joins it.
 *   An item can go on a new page after the last one holding something.
 * - A shortcut another app pinned moves between grid cells and to Remove only: it never goes on
 *   a ring or the dock, never joins a folder, and nothing joins it.
 * - A ring keeps the app at its front unless that app is the one moving; then the app that slides
 *   into its place is in front (so the ring never seems to spin after a drop).
 * - Inside an open folder its own apps change places ([DropSpot.FolderPos]); the folder keeps
 *   every app, also in the Apps screen, where apps dragged out are otherwise copied. A place
 *   counts the apps the folder shows ([Context.shownIn]): saved apps it doesn't show keep theirs.
 * - A grid page the move leaves empty goes, the pages after it moving down one
 *   ([LayoutOps.compactGridPages]); only once it's dropped, never while it's dragged.
 */
object LayoutMoves {

    /** What a move needs to know besides the saved layout and rings. */
    data class Context(
        /** App keys that show on the home screen: installed and not hidden. */
        val shown: Set<String>,
        val columns: Int,
        val rows: Int,
        /** Name of a folder made by dropping an app onto another. */
        val folderName: String,
        /** Most apps each ring page holds, by page id. */
        val ringMax: Map<Int, Int> = HomePages.rings.associate { it.id to it.maxApps },
        /**
         * Keys in [shown] that the Apps screen's folders don't show: the work apps while the Apps
         * screen has Personal and Work tabs (its folders are on the Personal tab; one saved in such
         * a folder shows loose on the Work tab). Home's folders show them.
         */
        val notInAppsScreenFolders: Set<String> = emptySet(),
    ) {
        /** App keys that would show in folder [folderId] of [layout]: [shown], less [notInAppsScreenFolders] for an Apps screen folder. */
        fun shownIn(layout: HomeLayout, folderId: String): Set<String> =
            if (notInAppsScreenFolders.isNotEmpty() && folderId in layout.drawerFolderIds) shown - notInAppsScreenFolders else shown
    }

    sealed interface Result {
        data class Moved(val layout: HomeLayout, val rings: Map<Int, SavedRing>) : Result
        data class Failed(val reason: MoveResult) : Result
    }

    private val refused = Result.Failed(MoveResult.REFUSED)

    /** Whether items from [from] are added to the home screen rather than moved there: Apps screen items are. */
    fun isCopy(layout: HomeLayout, from: ItemSource): Boolean = LayoutOps.inAppsScreen(layout, from)

    fun plan(
        layout: HomeLayout,
        rings: Map<Int, SavedRing>,
        ref: String,
        from: ItemSource,
        to: DropSpot,
        ctx: Context,
    ): Result {
        if (!holds(layout, rings, ref, from)) return refused
        if (to is DropSpot.FolderPos) {
            // Rearranging an open folder: only its own apps, and nothing else changes (not even in
            // the Apps screen, whose apps are otherwise copied; never dissolving the folder).
            if (from !is ItemSource.InFolder || from.folderId != to.folderId || !Refs.isApp(ref)) return refused
            // Its place counts the apps the open folder shows, as the panel lays them out.
            return Result.Moved(LayoutOps.folderMove(layout, to.folderId, ref, to.index, ctx.shownIn(layout, to.folderId)), rings)
        }
        val copy = isCopy(layout, from)
        if ((to is DropSpot.Ring || to is DropSpot.Dock) && !Refs.isApp(ref)) return refused
        if (to is DropSpot.Remove && copy) return refused

        if (to is DropSpot.Ring) {
            val max = ctx.ringMax[to.pageId] ?: return refused
            if (from is ItemSource.Ring && from.pageId == to.pageId) {
                val ring = rings[from.pageId] ?: return refused
                return Result.Moved(layout, rings + (to.pageId to reorder(ring, ref, to.index, ctx, max)))
            }
            val shown = displayed(rings[to.pageId], ctx, max)
            if (ref !in shown && shown.size >= max) return Result.Failed(MoveResult.NO_ROOM)
        }
        if (to is DropSpot.Dock && to.slot !in 0 until HomeLayout.DOCK_SLOTS) return refused
        if (to is DropSpot.Dock && from is ItemSource.Dock && from.slot == to.slot) return Result.Moved(layout, rings)
        // An app added from the Apps screen never pushes a dock app off the home screen.
        if (copy && to is DropSpot.Dock && shownDockApp(layout, to.slot, ref, ctx) != null) return refused
        if (to is DropSpot.Cell && from is ItemSource.InFolder) {
            // Back onto its own folder: nothing to do (and taking it out could dissolve the folder).
            val onto = showingGrid(layout, ctx).firstOrNull { it.page == to.page && it.overlaps(to.x, to.y, 1, 1) }
            if (onto?.ref == from.folderId) return refused
        }

        // 1. Take it out of where it was (unless it's a copy).
        var l = layout
        val r = rings.toMutableMap()
        var gridHole: GridItem? = null
        if (!copy) {
            when (from) {
                is ItemSource.Ring -> {
                    val ring = rings[from.pageId] ?: return refused
                    r[from.pageId] = removeFromRing(ring, ref, ctx, ctx.ringMax[from.pageId] ?: Int.MAX_VALUE)
                }
                is ItemSource.Dock -> l = l.copy(dock = l.dock.toMutableList().also { it[from.slot] = null })
                is ItemSource.Grid -> {
                    gridHole = l.gridItems.first { it.id == from.itemId }
                    l = l.copy(gridItems = l.gridItems.filterNot { it.id == from.itemId })
                }
                is ItemSource.InFolder -> {
                    val displaced = (to as? DropSpot.Dock)?.let { shownDockApp(l, it.slot, ref, ctx) }
                    val folder = l.folders.getValue(from.folderId)
                    l = if (displaced != null && displaced !in folder.keys) {
                        // Onto a dock app: the two swap, the dock app going into the folder.
                        l.copy(folders = l.folders + (folder.id to folder.copy(keys = folder.keys.map { if (it == ref) displaced else it })))
                    } else {
                        removeFromFolder(l, from.folderId, ref)
                    }
                }
                ItemSource.Drawer -> Unit
            }
        }

        // 2. Put it where it was dropped.
        when (to) {
            DropSpot.Remove -> {
                // A folder taken off the home screen goes with its shortcuts (like One UI).
                if (Refs.isFolder(ref) && ref !in l.drawerFolderIds) l = l.copy(folders = l.folders - ref)
            }
            is DropSpot.Ring -> {
                val max = ctx.ringMax.getValue(to.pageId)
                r[to.pageId] = insertIntoRing(r[to.pageId], ref, to.index, ctx, max)
            }
            is DropSpot.Dock -> {
                // An app that doesn't show (hidden, uninstalled) just gives its slot up.
                val displaced = shownDockApp(l, to.slot, ref, ctx)
                val dock = l.dock.toMutableList()
                dock[to.slot] = ref
                if (from is ItemSource.Dock) {
                    dock[from.slot] = displaced // swap
                } else if (displaced != null && !copy) {
                    // The dock app takes the dragged app's old place, when that place still exists.
                    when (from) {
                        is ItemSource.Ring -> {
                            val ring = rings.getValue(from.pageId)
                            if (displaced !in ring.keys) {
                                r[from.pageId] = ring.copy(
                                    keys = ring.keys.map { if (it == ref) displaced else it },
                                    frontKey = if (ring.frontKey == ref) displaced else ring.frontKey,
                                )
                            }
                        }
                        is ItemSource.Grid -> gridHole?.let { hole ->
                            l = l.copy(gridItems = l.gridItems + hole.copy(ref = displaced))
                        }
                        else -> Unit
                    }
                }
                l = l.copy(dock = dock)
            }
            is DropSpot.Cell -> l = placeOnGrid(l, ref, to, gridHole, ctx) ?: return refused
            is DropSpot.FolderPos -> return refused // rearranging a folder is done above
        }
        // Once it has landed (its target page worked out above), a page it left empty goes.
        return Result.Moved(LayoutOps.compactGridPages(l), r)
    }

    /** The app in dock slot [slot] that a drop of [ref] there would displace: one that shows, other than [ref]. */
    private fun shownDockApp(l: HomeLayout, slot: Int, ref: String, ctx: Context): String? =
        l.dock.getOrNull(slot)?.takeIf { it != ref && it in ctx.shown }

    /** The apps a ring shows, in order: installed and not hidden, up to its maximum. */
    fun displayed(ring: SavedRing?, ctx: Context, max: Int): List<String> = LayoutOps.displayed(ring, ctx.shown, max)

    /**
     * Grid page items that show (an app dropped there can join them). Items that don't show still
     * take their cells: free cells are worked out from every saved item.
     */
    fun showingGrid(layout: HomeLayout, ctx: Context): List<GridItem> = layout.gridItems.filter { item ->
        when {
            Refs.isWidget(item.ref) -> true
            Refs.isFolder(item.ref) -> layout.folders[item.ref]?.keys?.any { it in ctx.shown } == true
            else -> item.ref in ctx.shown
        }
    }

    private fun holds(layout: HomeLayout, rings: Map<Int, SavedRing>, ref: String, from: ItemSource): Boolean = when (from) {
        is ItemSource.Ring -> rings[from.pageId]?.keys?.contains(ref) == true
        is ItemSource.Dock -> layout.dock.getOrNull(from.slot) == ref
        is ItemSource.Grid -> layout.gridItems.any { it.id == from.itemId && it.ref == ref }
        is ItemSource.InFolder -> layout.folders[from.folderId]?.keys?.contains(ref) == true
        ItemSource.Drawer -> Refs.isApp(ref)
    }

    /** [key] moved to [index] among the ring's other apps. */
    private fun reorder(ring: SavedRing, key: String, index: Int, ctx: Context, max: Int): SavedRing {
        val shown = displayed(ring, ctx, max)
        val at = shown.indexOf(key)
        val front = when {
            ring.frontKey != key -> ring.frontKey
            // Dropped back where it was: still in front. Else its right-hand neighbour slides in.
            index == at -> key
            else -> LayoutOps.nextAfter(shown, key)
        }
        return place(ring.keys - key, shown - key, key, index).let { SavedRing(it, front) }
    }

    private fun removeFromRing(ring: SavedRing, key: String, ctx: Context, max: Int): SavedRing =
        LayoutOps.ringRemove(ring, key, ctx.shown, max)

    /**
     * [key] put before the [index]th app the ring shows. Apps saved on the ring that don't show now
     * give up their places first when needed ([LayoutOps.makeRoom]), so the ring never keeps more
     * than [max] apps. The app showing in front stays there.
     */
    private fun insertIntoRing(ring: SavedRing?, key: String, index: Int, ctx: Context, max: Int): SavedRing {
        val rest = ring?.keys.orEmpty() - key
        val keys = LayoutOps.makeRoom(rest, ring?.frontKey, ctx.shown, max) ?: rest
        val others = keys.filter { it in ctx.shown }.take(max)
        val front = LayoutOps.shownFront(rest, ring?.frontKey, others)?.takeIf { it in others } ?: key
        return SavedRing(place(keys, others, key, index), front)
    }

    /** [keys] with [key] put before the [index]th of [shown] (after the last one for the end). */
    private fun place(keys: List<String>, shown: List<String>, key: String, index: Int): List<String> {
        val out = keys.toMutableList()
        val i = index.coerceIn(0, shown.size)
        when {
            i < shown.size -> out.add(out.indexOf(shown[i]), key)
            shown.isNotEmpty() -> out.add(out.indexOf(shown.last()) + 1, key)
            else -> out.add(key)
        }
        return out
    }

    /** Takes [key] out of a folder; a folder left with one app is dissolved and the app takes its place. */
    private fun removeFromFolder(l: HomeLayout, folderId: String, key: String): HomeLayout =
        LayoutOps.withoutApps(l, folderId, setOf(key))

    /**
     * [ref] placed on grid page [DropSpot.Cell.page] at [to], or null if it doesn't fit there. A page
     * past the last one holding something (once the item has left its old cells) is the page after
     * it: a new page, never one with empty pages before it.
     */
    private fun placeOnGrid(l: HomeLayout, ref: String, to: DropSpot.Cell, hole: GridItem?, ctx: Context): HomeLayout? {
        val spanX = hole?.spanX ?: 1
        val spanY = hole?.spanY ?: 1
        val page = to.page.coerceIn(0, LayoutOps.lastUsedPage(l) + 1)
        if (GridMath.isFree(l.gridItemsOn(page), ctx.columns, ctx.rows, to.x, to.y, spanX, spanY)) {
            val item = hole?.copy(x = to.x, y = to.y, page = page) ?: GridItem(Refs.newItemId(), ref, to.x, to.y, spanX, spanY, page)
            return l.copy(gridItems = l.gridItems + item)
        }
        if (!Refs.isApp(ref) || spanX != 1 || spanY != 1) return null
        // Taken: by an app or folder that shows, the dropped app joins it. A hidden app's cell stays its own.
        val onto = showingGrid(l, ctx).firstOrNull { it.page == page && it.overlaps(to.x, to.y, 1, 1) } ?: return null
        return when {
            Refs.isFolder(onto.ref) -> {
                val folder = l.folders[onto.ref] ?: return null
                l.copy(folders = l.folders + (folder.id to folder.copy(keys = (folder.keys + ref).distinct())))
            }
            Refs.isApp(onto.ref) && onto.spanX == 1 && onto.spanY == 1 && onto.ref != ref -> {
                val folder = Folder(Refs.newFolderId(), ctx.folderName, 0, listOf(onto.ref, ref))
                l.copy(
                    folders = l.folders + (folder.id to folder),
                    gridItems = l.gridItems.map { if (it.id == onto.id) it.copy(ref = folder.id) else it },
                )
            }
            else -> null
        }
    }
}

/**
 * Applies [LayoutMoves] to the stores: one write per store, and the two together through
 * [MoveJournal] when a move touches both, so the app is never lost or doubled.
 */
class HomeMoves(private val layout: LayoutStore, private val rings: RingStore) {

    fun move(ref: String, from: ItemSource, to: DropSpot, ctx: LayoutMoves.Context): MoveResult {
        val oldLayout = layout.state.value
        val oldRings = rings.state.value
        return when (val result = LayoutMoves.plan(oldLayout, oldRings, ref, from, to, ctx)) {
            is LayoutMoves.Result.Failed -> result.reason
            is LayoutMoves.Result.Moved -> {
                val ringChanges = result.rings.filter { (id, ring) -> oldRings[id] != ring }
                when {
                    ringChanges.isEmpty() -> if (result.layout != oldLayout) layout.update { result.layout }
                    result.layout == oldLayout -> rings.replace(ringChanges)
                    else -> MoveJournal.write(layout, rings, result.layout, ringChanges)
                }
                MoveResult.MOVED
            }
        }
    }
}
