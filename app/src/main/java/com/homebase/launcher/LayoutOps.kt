package com.homebase.launcher

import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.DefaultLayout
import com.homebase.launcher.data.DefaultRingApps
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.GridMath
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.CreatedFolder
import com.homebase.launcher.ui.ItemSource
import java.util.TreeSet

/**
 * Every edit of the saved home screen besides drag and drop ([LayoutMoves]): pure functions from
 * the saved layout and rings to the new ones. HomeViewModel saves what they return, and the test
 * fakes call the same functions, so what the tests see is what the phone does.
 *
 * [LayoutMoves.Context] says which apps show (installed and not hidden) and how big the grid
 * pages are. Every saved grid item takes its cells, also while its app is hidden, paused or
 * not loaded yet: it shows there again when the app comes back, so nothing may be put on top of it.
 * An app that is uninstalled for good gives its places up ([pruneApps]).
 *
 * Grid pages have no gaps: once a page's last item goes, the pages after it move down one
 * ([compactGridPages]), like One UI drops an emptied page.
 */
internal object LayoutOps {

    val EmptyRing = SavedRing(emptyList(), null)

    // ---- Rings ----

    /** [ring] with [key] as the app it last stopped at. */
    fun ringFront(ring: SavedRing?, key: String): SavedRing = (ring ?: EmptyRing).copy(frontKey = key)

    /** [ring] with [newKey] in [oldKey]'s place (and at the front if that one was). */
    fun ringReplace(ring: SavedRing?, oldKey: String, newKey: String): SavedRing {
        val r = ring ?: EmptyRing
        return SavedRing(
            keys = r.keys.map { if (it == oldKey) newKey else it }.distinct(),
            frontKey = if (r.frontKey == oldKey) newKey else r.frontKey,
        )
    }

    /**
     * [ring] with [newKey] added after [afterKey] (at the end when that isn't on the ring), or
     * null when it can't take it: the app is on it already, or the ring shows [max] apps. Saved
     * apps that don't show now (hidden or uninstalled) give up their places first when needed, so
     * a ring never keeps more than [max] apps and one coming back can't push another off it.
     */
    fun ringAdd(ring: SavedRing?, afterKey: String?, newKey: String, shown: Set<String>, max: Int): SavedRing? {
        val r = ring ?: EmptyRing
        if (newKey in r.keys) return null
        val keys = makeRoom(r.keys, r.frontKey, shown, max)?.toMutableList() ?: return null
        val at = afterKey?.let { keys.indexOf(it) } ?: -1
        if (at >= 0) keys.add(at + 1, newKey) else keys.add(newKey)
        val front = when (r.frontKey) {
            null -> newKey
            in keys -> r.frontKey
            // The front app gave up its place: the app showing in front now stays there.
            else -> shownFront(r.keys, r.frontKey, shown).takeIf { it in keys } ?: newKey
        }
        return SavedRing(keys, front)
    }

    /**
     * [keys] less enough apps that don't show (in [shown]) for one more to fit in [max]: the last
     * ones first, the ring's [front] app only when there's no other. Null when the ring shows [max]
     * apps already.
     */
    fun makeRoom(keys: List<String>, front: String?, shown: Set<String>, max: Int): List<String>? {
        val excess = keys.size - (max - 1)
        if (excess <= 0) return keys
        val notShown = keys.filter { it !in shown }
        val drop = (notShown.filter { it != front }.asReversed() + notShown.filter { it == front }).take(excess)
        if (drop.size < excess) return null
        val dropped = drop.toHashSet()
        return keys.filter { it !in dropped }
    }

    /**
     * [ring] without [key]. The ring doesn't turn: when [key] was in front, the app that slides
     * into its place (the next one showing, going round) comes to the front.
     */
    fun ringRemove(ring: SavedRing?, key: String, shown: Set<String>, max: Int): SavedRing {
        val r = ring ?: EmptyRing
        val front = if (r.frontKey == key) nextAfter(displayed(r, shown, max), key) else r.frontKey
        return SavedRing(r.keys - key, front)
    }

    /** The apps a ring shows, in order: installed and not hidden, up to [max]. */
    fun displayed(ring: SavedRing?, shown: Set<String>, max: Int): List<String> =
        ring?.keys.orEmpty().filter { it in shown }.take(max)

    /** The app after [key] going round [shown], or another one when [key] isn't there; null if it's alone. */
    fun nextAfter(shown: List<String>, key: String): String? {
        val i = shown.indexOf(key)
        if (i < 0 || shown.size < 2) return shown.firstOrNull { it != key }
        return shown[(i + 1) % shown.size]
    }

    /**
     * The app a ring shows in front: its saved front app, or, while that one doesn't show (hidden,
     * uninstalled, mid-update), the first app after it in [keys] that does, going round: the app
     * that slid into its place. The saved front app itself stays saved, so the ring turns back to
     * it when it returns.
     */
    fun shownFront(keys: List<String>, frontKey: String?, shown: Collection<String>): String? {
        if (frontKey == null || frontKey in shown) return frontKey
        val i = keys.indexOf(frontKey)
        if (i < 0) return frontKey
        for (step in 1 until keys.size) {
            val k = keys[(i + step) % keys.size]
            if (k in shown) return k
        }
        return frontKey
    }

    // ---- Dock ----

    fun dockSet(l: HomeLayout, slot: Int, key: String?): HomeLayout =
        if (slot !in 0 until HomeLayout.DOCK_SLOTS) l else l.copy(dock = l.dock.toMutableList().also { it[slot] = key })

    // ---- Grid pages ----

    /** A grid page edit: the new layout and the item placed. */
    data class Placed(val layout: HomeLayout, val item: GridItem)

    /**
     * [ref] in the first free [spanX] x [spanY] area of the grid pages: page by page, row by row,
     * and on a new page after the last one when they're all full (like One UI). Spans are kept
     * within the grid, so there's always a place; null only if one couldn't be made. Every new
     * grid page item is placed by this.
     */
    fun placeInFirstFreeCell(
        l: HomeLayout,
        ref: String,
        spanX: Int,
        spanY: Int,
        ctx: LayoutMoves.Context,
        newItemId: () -> String = Refs::newItemId,
    ): Placed? {
        for (page in 0..l.gridPageCount) {
            placeOnPage(l, ref, spanX, spanY, page, ctx, newItemId)?.let { return it }
        }
        return null
    }

    /**
     * [ref] in the first free [spanX] x [spanY] area of grid page [page], or null when it has no
     * room there. [page] can be one past the last page holding something (a new page).
     */
    fun placeOnPage(
        l: HomeLayout,
        ref: String,
        spanX: Int,
        spanY: Int,
        page: Int,
        ctx: LayoutMoves.Context,
        newItemId: () -> String = Refs::newItemId,
    ): Placed? {
        if (page !in 0..lastUsedPage(l) + 1) return null
        val w = spanX.coerceIn(1, ctx.columns)
        val h = spanY.coerceIn(1, ctx.rows)
        val (x, y) = GridMath.firstFree(l.gridItemsOn(page), ctx.columns, ctx.rows, w, h) ?: return null
        val item = GridItem(newItemId(), ref, x, y, w, h, page)
        return Placed(l.copy(gridItems = l.gridItems + item), item)
    }

    /**
     * A shortcut or widget another app asked to pin ("Add to Home screen"), in the first free
     * [spanX] x [spanY] area of the grid pages ([placeInFirstFreeCell]: a new page when they're
     * full). A shortcut already on them isn't placed twice: null then, like Launcher3.
     */
    fun placePinned(
        l: HomeLayout,
        ref: String,
        spanX: Int,
        spanY: Int,
        ctx: LayoutMoves.Context,
        newItemId: () -> String = Refs::newItemId,
    ): Placed? {
        if (Refs.isShortcut(ref) && l.gridItems.any { it.ref == ref }) return null
        return placeInFirstFreeCell(l, ref, spanX, spanY, ctx, newItemId)
    }

    /** The last grid page holding something, or -1 when they're all empty. */
    fun lastUsedPage(l: HomeLayout): Int = l.gridItems.maxOfOrNull { it.page } ?: -1

    /** Item [itemId] moved to cell ([x], [y]) of its page, or null if it isn't there or doesn't fit. */
    fun gridMove(l: HomeLayout, itemId: String, x: Int, y: Int, ctx: LayoutMoves.Context): HomeLayout? {
        val item = l.gridItems.firstOrNull { it.id == itemId } ?: return null
        if (!GridMath.isFree(l.gridItemsOn(item.page), ctx.columns, ctx.rows, x, y, item.spanX, item.spanY, ignoreId = itemId)) return null
        return l.copy(gridItems = l.gridItems.map { if (it.id == itemId) it.copy(x = x, y = y) else it })
    }

    /** Item [itemId] resized to [spanX] x [spanY], or null if it isn't there or doesn't fit on its page. */
    fun gridResize(l: HomeLayout, itemId: String, spanX: Int, spanY: Int, ctx: LayoutMoves.Context): HomeLayout? {
        val item = l.gridItems.firstOrNull { it.id == itemId } ?: return null
        if (!GridMath.isFree(l.gridItemsOn(item.page), ctx.columns, ctx.rows, item.x, item.y, spanX, spanY, ignoreId = itemId)) return null
        return l.copy(gridItems = l.gridItems.map { if (it.id == itemId) it.copy(spanX = spanX, spanY = spanY) else it })
    }

    /** [l] without grid item [itemId]; a page it leaves empty goes ([compactGridPages]). */
    fun gridRemove(l: HomeLayout, itemId: String): HomeLayout =
        compactGridPages(l.copy(gridItems = l.gridItems.filterNot { it.id == itemId }))

    /**
     * [l] with no empty grid page before the last one holding something: the pages in use are
     * numbered 0, 1, 2… again, in the same order (empty pages at the end are never kept anyway).
     * [l] itself when there's no gap. Every edit that can take grid items away ends with this, in
     * the same write, so an emptied page never stays between the others (One UI drops it).
     */
    fun compactGridPages(l: HomeLayout): HomeLayout {
        val used = l.gridItems.mapTo(TreeSet()) { it.page }
        if (used.isEmpty() || used.last() == used.size - 1) return l
        val to = used.withIndex().associate { (i, page) -> page to i }
        return l.copy(gridItems = l.gridItems.map { it.copy(page = to.getValue(it.page)) })
    }

    /** A grid page taken away: the new layout and the app widget ids of the widgets that were on it. */
    data class PageRemoved(val layout: HomeLayout, val widgetIds: List<Int>)

    /**
     * Grid page [page] taken away with everything on it, the pages after it moving down one (One
     * UI's "Remove page"). Home screen folders that were on it go with their records (their apps
     * were only shortcuts there; an Apps screen folder keeps its record). The widgets' ids come
     * back so their host can free them once the layout is saved; pinned shortcuts are unpinned by
     * the pins' sync. A page with nothing on it goes too when pages after it hold something
     * ([compactGridPages]); past the last one it changes nothing.
     */
    fun removeGridPage(l: HomeLayout, page: Int): PageRemoved {
        val on = l.gridItemsOn(page)
        if (on.isEmpty()) return PageRemoved(compactGridPages(l), emptyList())
        val drawerFolders = l.drawerFolderIds
        val homeFolders = on.mapNotNullTo(HashSet()) { item -> item.ref.takeIf { Refs.isFolder(it) && it !in drawerFolders } }
        val out = l.copy(
            gridItems = l.gridItems.filterNot { it.page == page },
            folders = l.folders - homeFolders,
        )
        return PageRemoved(compactGridPages(out), on.mapNotNull { Refs.widgetId(it.ref) })
    }

    /**
     * Where the grid page [page] the home screen was showing went when [old] became [new]: the
     * page most of its items are on now, when none of them is on [page] any more (the pages before
     * it moved down: [compactGridPages]). When it had no items left (it was empty, like the page
     * an item is dropped on past the last one), where the item [landed] picks is, if any. Null
     * when there's nothing to follow or it's still [page]: the pages stay where they are then
     * (on the page that took the removed one's place).
     */
    fun followedGridPage(old: HomeLayout, new: HomeLayout, page: Int, landed: (GridItem) -> Boolean = { false }): Int? {
        val ids = old.gridItemsOn(page).mapTo(HashSet()) { it.id }
        val stayed = new.gridItems.filter { it.id in ids }
        val to = if (stayed.isNotEmpty()) {
            if (stayed.any { it.page == page }) return null
            stayed.groupingBy { it.page }.eachCount().maxBy { it.value }.key
        } else {
            new.gridItems.firstOrNull(landed)?.page ?: return null
        }
        return to.takeIf { it != page }
    }

    // ---- Folders ----

    /** A new folder: the layout with it, and where it went. */
    data class Created(val layout: HomeLayout, val folder: CreatedFolder)

    /** Whether an app at [source] belongs to the Apps screen: the Apps screen itself or one of its folders. */
    fun inAppsScreen(l: HomeLayout, source: ItemSource): Boolean = when (source) {
        ItemSource.Drawer -> true
        is ItemSource.InFolder -> source.folderId in l.drawerFolderIds
        else -> false
    }

    /**
     * "Select > Create folder" from the menu of an app at [source]: the folder goes to the Apps
     * screen when the app is from there (or one of its folders), else to the grid pages.
     */
    fun folderCreateFromSelection(
        l: HomeLayout,
        name: String,
        keys: List<String>,
        source: ItemSource,
        ctx: LayoutMoves.Context,
        newFolderId: () -> String = Refs::newFolderId,
        newItemId: () -> String = Refs::newItemId,
    ): Created? = folderCreate(l, name, keys, inAppsScreen(l, source), ctx, newFolderId, newItemId)

    /**
     * A new folder of [keys], made in one step so it never ends up on no screen:
     * - In the Apps screen ([inDrawer]) it takes the place of the first of its apps there (for an
     *   app in another folder, that folder's place). The apps leave the Apps screen's other
     *   folders; one left with a single app is dissolved, that app taking its place.
     * - On the grid pages it takes the cell of the first of its apps there, else the first free
     *   cell (a new page when they're full). The apps leave the grid pages' other folders.
     *
     * Ring and dock apps stay where they are: like One UI, Home can show the same app twice.
     */
    fun folderCreate(
        l: HomeLayout,
        name: String,
        keys: List<String>,
        inDrawer: Boolean,
        ctx: LayoutMoves.Context,
        newFolderId: () -> String = Refs::newFolderId,
        newItemId: () -> String = Refs::newItemId,
    ): Created? {
        val folder = Folder(newFolderId(), name, 0, keys.distinct())
        return if (inDrawer) createInAppsScreen(l, folder) else createOnWidgetPage(l, folder, ctx, newItemId)
    }

    private fun createInAppsScreen(l: HomeLayout, folder: Folder): Created {
        val picked = folder.keys.toHashSet()
        val drawerFolders = l.drawerFolderIds
        fun holdsPicked(ref: String) =
            ref in picked || (ref in drawerFolders && l.folders[ref]?.keys?.any { it in picked } == true)
        val at = l.drawerOrder.indexOfFirst(::holdsPicked)
        val order = ArrayList<String>(l.drawerOrder.size + 1)
        l.drawerOrder.forEachIndexed { i, ref ->
            if (i == at) order += folder.id
            if (ref !in picked) order += ref
        }
        if (at < 0) order += folder.id
        var out = l.copy(folders = l.folders + (folder.id to folder), drawerOrder = order)
        drawerFolders.forEach { id -> out = withoutApps(out, id, picked) }
        return Created(out, CreatedFolder(folder.id, gridItemId = null))
    }

    private fun createOnWidgetPage(l: HomeLayout, folder: Folder, ctx: LayoutMoves.Context, newItemId: () -> String): Created? {
        val picked = folder.keys.toHashSet()
        var out = l
        l.gridItems.map { it.ref }.filter { Refs.isFolder(it) }.distinct().forEach { id -> out = withoutApps(out, id, picked) }
        out = out.copy(folders = out.folders + (folder.id to folder))
        val first = out.gridItems.firstOrNull { it.ref in picked && it.spanX == 1 && it.spanY == 1 }
        if (first != null) {
            // The folder takes the first app's cell; the others' cells are freed.
            out = out.copy(
                gridItems = out.gridItems.mapNotNull { g ->
                    when {
                        g.id == first.id -> g.copy(ref = folder.id)
                        g.ref in picked -> null
                        else -> g
                    }
                },
            )
            // An app from another page may have been the last thing on it.
            return Created(compactGridPages(out), CreatedFolder(folder.id, first.id))
        }
        val placed = placeInFirstFreeCell(out, folder.id, 1, 1, ctx, newItemId) ?: return null
        // A home folder whose apps were all picked went with its cell, maybe the last thing on its
        // page. Item ids stay as they are, so the new folder's is still found.
        return Created(compactGridPages(placed.layout), CreatedFolder(folder.id, placed.item.id))
    }

    /**
     * [l] with [keys] taken out of folder [folderId]. A folder left with one app is dissolved and
     * that app takes its place; one left empty goes.
     */
    fun withoutApps(l: HomeLayout, folderId: String, keys: Set<String>): HomeLayout {
        val folder = l.folders[folderId] ?: return l
        if (folder.keys.none { it in keys }) return l
        val left = folder.keys.filter { it !in keys }
        return if (left.size > 1) {
            l.copy(folders = l.folders + (folderId to folder.copy(keys = left)))
        } else {
            dissolve(l, folderId, left.firstOrNull())
        }
    }

    fun folderRename(l: HomeLayout, folderId: String, name: String) = updateFolder(l, folderId) { it.copy(name = name) }

    fun folderSetColor(l: HomeLayout, folderId: String, color: Int) = updateFolder(l, folderId) { it.copy(color = color) }

    /**
     * [keys] added at the end of folder [folderId] (its "+" tile, or an app dropped on it in the
     * Apps screen). In the Apps screen an app has one place, as when a folder is made there: the
     * apps leave the Apps screen's other folders (one left with a single app is dissolved, that
     * app taking its place) and their own places in its order. A home screen folder may hold an
     * app that is elsewhere on Home too (they're shortcuts there): nothing else changes then.
     */
    fun folderAdd(l: HomeLayout, folderId: String, keys: List<String>): HomeLayout {
        if (folderId !in l.folders) return l
        var out = updateFolder(l, folderId) { it.copy(keys = (it.keys + keys).distinct()) }
        val drawerFolders = l.drawerFolderIds
        if (folderId in drawerFolders) {
            val added = keys.toHashSet()
            out = out.copy(drawerOrder = out.drawerOrder.filter { it !in added })
            drawerFolders.forEach { id -> if (id != folderId) out = withoutApps(out, id, added) }
        }
        return out
    }

    /**
     * App [key] moved to [index] among the apps folder [folderId] shows ([shown]: installed and not
     * hidden), the others shifting along: it goes before the [index]th of the other apps that show,
     * or after the last of them. Apps that don't show keep their places among the rest. [l] itself
     * when the folder doesn't hold [key] or nothing changes.
     */
    fun folderMove(l: HomeLayout, folderId: String, key: String, index: Int, shown: Set<String>): HomeLayout {
        val folder = l.folders[folderId] ?: return l
        if (key !in folder.keys) return l
        val rest = folder.keys.filter { it != key }.toMutableList()
        val others = rest.filter { it in shown }
        val i = index.coerceIn(0, others.size)
        when {
            i < others.size -> rest.add(rest.indexOf(others[i]), key)
            others.isNotEmpty() -> rest.add(rest.indexOf(others.last()) + 1, key)
            else -> rest.add(key)
        }
        return if (rest == folder.keys) l else l.copy(folders = l.folders + (folderId to folder.copy(keys = rest)))
    }

    /**
     * [key] taken out of folder [folderId]; a folder left with one app is dissolved and that app
     * takes its place (like One UI). Out of an Apps screen folder the app shows on its own again,
     * at the end of the Apps screen.
     */
    fun folderRemove(l: HomeLayout, folderId: String, key: String): HomeLayout = folderRemoveApps(l, folderId, setOf(key))

    /**
     * [keys] taken out of folder [folderId] in one go (selection mode's Remove). A folder left with
     * one app is dissolved and that app takes its place; one left with none goes, with its places
     * (on Home its apps were only shortcuts). Out of an Apps screen folder the apps show on their
     * own again, at the end of the Apps screen.
     */
    fun folderRemoveApps(l: HomeLayout, folderId: String, keys: Set<String>): HomeLayout {
        val folder = l.folders[folderId] ?: return l
        val removed = folder.keys.filter { it in keys }
        if (removed.isEmpty()) return l
        val wasInAppsScreen = folderId in l.drawerFolderIds
        val out = compactGridPages(withoutApps(l, folderId, keys))
        return if (wasInAppsScreen) listInAppsScreen(out, removed) else out
    }

    /**
     * Deletes a folder and its places. Its apps go with it from the widget page (they're only
     * shortcuts there); in the Apps screen they show on their own again, at the end.
     */
    fun folderDelete(l: HomeLayout, folderId: String): HomeLayout {
        val folder = l.folders[folderId] ?: return l
        val wasInAppsScreen = folderId in l.drawerFolderIds
        val out = compactGridPages(dissolve(l, folderId, keep = null))
        return if (wasInAppsScreen) listInAppsScreen(out, folder.keys) else out
    }

    /**
     * Removes folder [folderId]: [keep] (its last app) takes its place in the Apps screen's order
     * and on the widget page; with none, its places go.
     */
    fun dissolve(l: HomeLayout, folderId: String, keep: String?): HomeLayout {
        val order = if (folderId in l.drawerOrder) {
            l.drawerOrder.filter { it != keep }.mapNotNull { if (it == folderId) keep else it }
        } else {
            l.drawerOrder
        }
        return l.copy(
            folders = l.folders - folderId,
            drawerOrder = order,
            gridItems = l.gridItems.mapNotNull { g -> if (g.ref == folderId) keep?.let { g.copy(ref = it) } else g },
        )
    }

    /** [keys] that have no place in the Apps screen (its order or one of its folders) added at its end. */
    private fun listInAppsScreen(l: HomeLayout, keys: List<String>): HomeLayout {
        val placed = appsScreenEntries(l)
        val added = keys.filter { placed.add(it) }
        return if (added.isEmpty()) l else l.copy(drawerOrder = l.drawerOrder + added)
    }

    /** Everything with a place in the Apps screen: its order and the apps in its folders. */
    private fun appsScreenEntries(l: HomeLayout): HashSet<String> {
        val placed = l.drawerOrder.toHashSet()
        l.drawerFolderIds.forEach { id -> l.folders[id]?.keys?.let(placed::addAll) }
        return placed
    }

    private fun updateFolder(l: HomeLayout, folderId: String, transform: (Folder) -> Folder): HomeLayout {
        val f = l.folders[folderId] ?: return l
        return l.copy(folders = l.folders + (folderId to transform(f)))
    }

    // ---- Apps screen ----

    /**
     * [ref] moved to [toIndex] of the Apps screen as it shows now ([shown]: its app keys and folder
     * ids in order), saved as the custom order. Entries that don't show (hidden apps, folders whose
     * apps are all hidden or gone) keep their places, and [ref] goes just before its new right-hand
     * neighbour (after the left-hand one at the end). Null when [ref] isn't showing.
     */
    fun drawerMove(l: HomeLayout, shown: List<String>, ref: String, toIndex: Int): HomeLayout? {
        if (ref !in shown) return null
        val now = shown.toMutableList().apply {
            remove(ref)
            add(toIndex.coerceIn(0, size), ref)
        }
        // In alphabetical order the shown order becomes the custom one (entries not shown after it).
        val base = if (l.drawerSort == DrawerSort.CUSTOM) l.drawerOrder else shown + l.drawerOrder
        val order = (base + shown).distinct().toMutableList()
        order.remove(ref)
        val i = now.indexOf(ref)
        val next = now.getOrNull(i + 1)
        val previous = now.getOrNull(i - 1)
        when {
            next != null -> order.add(order.indexOf(next), ref)
            previous != null -> order.add(order.indexOf(previous) + 1, ref)
            else -> order.add(ref)
        }
        return l.copy(drawerOrder = order, drawerSort = DrawerSort.CUSTOM)
    }

    /**
     * Apps with no place in the Apps screen yet (neither in its order nor in one of its folders:
     * just installed) added at the end, in [appKeys]' order, like One UI's custom order. Nothing
     * before the first-run set-up.
     */
    fun appendNewApps(l: HomeLayout, appKeys: List<String>): HomeLayout = if (l.initialized) listInAppsScreen(l, appKeys) else l

    // ---- First run ----

    /** Apps for each ring never set up (none saved yet), picked from [apps]; empty once all are. */
    fun seedRings(
        saved: Map<Int, SavedRing>,
        apps: List<AppEntry>,
        pages: List<RingPageSpec> = HomePages.rings,
    ): Map<Int, SavedRing> {
        val missing = pages.filter { it.id !in saved }
        if (missing.isEmpty()) return emptyMap()
        val used = saved.values.flatMapTo(HashSet()) { it.keys }
        return DefaultRingApps.pick(apps, missing.map { it.id to it.maxApps }, used)
            .mapValues { (_, keys) -> SavedRing(keys, keys.firstOrNull()) }
    }

    /**
     * The first-run dock, Apps screen folders ("Google", "Samsung") and Apps screen order (the
     * folders, then every other app as the Apps screen shows them), once: a layout already set up
     * is returned as it is.
     */
    fun seedLayout(l: HomeLayout, apps: List<AppEntry>, newFolderId: () -> String = Refs::newFolderId): HomeLayout {
        if (l.initialized) return l
        val folders = DefaultLayout.drawerFolders(apps).map { (name, keys) -> Folder(newFolderId(), name, 0, keys) }
        val seeded = l.copy(
            initialized = true,
            dock = DefaultLayout.dock(apps),
            folders = l.folders + folders.associateBy { it.id },
            drawerOrder = folders.map { it.id } + l.drawerOrder,
        )
        return listInAppsScreen(seeded, apps.map { it.key })
    }

    // ---- Apps whose launcher activity changed ----

    /** Every app key saved anywhere: rings and their front apps, dock, widget page, folders, Apps screen order, hidden apps. */
    fun savedAppKeys(l: HomeLayout, rings: Map<Int, SavedRing>, hidden: Set<String>): Set<String> = buildSet {
        rings.values.forEach { r ->
            addAll(r.keys)
            r.frontKey?.let(::add)
        }
        l.dock.forEach { key -> key?.let(::add) }
        l.gridItems.forEach { if (Refs.isApp(it.ref)) add(it.ref) }
        l.folders.values.forEach { addAll(it.keys) }
        l.drawerOrder.forEach { if (Refs.isApp(it)) add(it) }
        addAll(hidden)
    }

    /**
     * Saved app keys whose activity is gone while the app (same package, same profile) still has
     * a launcher activity, mapped to that activity's key: an app that switched icons (an activity
     * alias) or renamed its main activity in an update keeps its places, like Launcher3 re-points
     * such items. Keys of apps that are gone altogether (uninstalled, or mid-update) are left alone.
     * [choose] picks among the app's [installed] keys when it has several launcher activities.
     */
    fun keyRenames(
        saved: Collection<String>,
        installed: List<String>,
        choose: (List<String>) -> String = { it.first() },
    ): Map<String, String> {
        val have = installed.toHashSet()
        val byApp = installed.groupBy { appOf(it) }
        return saved.asSequence()
            .filter { it !in have }
            .mapNotNull { key ->
                val app = appOf(key) ?: return@mapNotNull null
                byApp[app]?.takeIf { it.isNotEmpty() }?.let { key to choose(it) }
            }
            .toMap()
    }

    /** "package#userSerial" of an app key ("package/.Activity#userSerial"), or null if it isn't one. */
    fun appOf(key: String): String? {
        val slash = key.indexOf('/')
        val hash = key.lastIndexOf('#')
        if (slash <= 0 || hash < slash) return null
        return key.substring(0, slash) + key.substring(hash)
    }

    /** The package of an app key ("package/.Activity#userSerial"), or null if it isn't one. */
    fun packageOf(key: String): String? = appOf(key)?.substringBeforeLast('#')

    /** The user profile serial of an app key ("package/.Activity#userSerial"), or null if it isn't one. */
    fun serialOf(key: String): Long? = appOf(key)?.substringAfterLast('#')?.toLongOrNull()

    // ---- Apps uninstalled for good ----

    /** The home screen after [pruneApps]. */
    data class Pruned(val layout: HomeLayout, val rings: Map<Int, SavedRing>, val hidden: Set<String>)

    /**
     * Takes the apps [removed] (app keys of apps uninstalled for good, or of a profile that was
     * removed) off the home screen, like One UI and Launcher3 do:
     * - their grid page items go, and so does a page left empty ([compactGridPages]);
     * - they leave every folder: one left with a single app is dissolved, that app taking its
     *   cell (or its place in the Apps screen), and one left empty goes with its cells;
     * - their dock slots are emptied;
     * - they leave the rings; a ring whose front app went keeps the app that had slid into its
     *   place in front ([shownFront] among [shown], the apps that show), so it doesn't turn;
     * - they're no longer hidden.
     * The Apps screen's custom order keeps them, so an app installed again goes back to its place
     * there (one that was in a folder comes back at the end). Apps that are only hidden, paused or
     * not available for a moment are never [removed]: they keep their places.
     */
    fun pruneApps(
        l: HomeLayout,
        rings: Map<Int, SavedRing>,
        hidden: Set<String>,
        removed: Set<String>,
        shown: Set<String>,
    ): Pruned {
        if (removed.isEmpty()) return Pruned(l, rings, hidden)
        var out = l.copy(
            gridItems = l.gridItems.filterNot { it.ref in removed },
            dock = l.dock.map { key -> key?.takeUnless { it in removed } },
        )
        l.folders.values.filter { f -> f.keys.any { it in removed } }.forEach { f -> out = withoutApps(out, f.id, removed) }
        val stillShown = shown - removed
        val prunedRings = rings.mapValues { (_, ring) ->
            if (ring.keys.none { it in removed } && ring.frontKey !in removed) {
                ring
            } else {
                val front = if (ring.frontKey in removed) {
                    shownFront(ring.keys, ring.frontKey, stillShown)?.takeUnless { it in removed }
                } else {
                    ring.frontKey
                }
                SavedRing(ring.keys.filterNot { it in removed }, front)
            }
        }
        return Pruned(compactGridPages(out), prunedRings, hidden - removed)
    }

    /**
     * [l] with app keys renamed ([keyRenames]) in the dock, widget page, folders and Apps screen
     * order. An app ending up twice in the dock keeps the first slot; an Apps screen entry whose new
     * key is listed already keeps its old key (harmless while that activity is gone).
     */
    fun renameKeys(l: HomeLayout, renames: Map<String, String>): HomeLayout {
        if (renames.isEmpty()) return l
        fun rename(key: String) = renames[key] ?: key
        val dock = ArrayList<String?>(l.dock.size)
        l.dock.forEach { key -> dock += key?.let(::rename)?.takeIf { it !in dock } }
        val listed = l.drawerOrder.toHashSet()
        return l.copy(
            dock = dock,
            folders = l.folders.mapValues { (_, f) -> f.copy(keys = f.keys.map(::rename).distinct()) },
            drawerOrder = l.drawerOrder.map { key -> renames[key]?.takeIf { it !in listed } ?: key }.distinct(),
            gridItems = l.gridItems.map { g -> if (Refs.isApp(g.ref)) g.copy(ref = rename(g.ref)) else g },
        )
    }

    fun renameKeys(ring: SavedRing, renames: Map<String, String>): SavedRing =
        if (renames.isEmpty()) ring else SavedRing(ring.keys.map { renames[it] ?: it }.distinct(), ring.frontKey?.let { renames[it] ?: it })

    /**
     * [hidden] with renamed keys ([keyRenames]) hidden under their new names, except where the new
     * key was [known] before (saved somewhere: an activity the app had all along stays visible or
     * hidden as the owner set it).
     */
    fun renameHidden(hidden: Set<String>, renames: Map<String, String>, known: Set<String>): Set<String> {
        val moved = hidden.mapNotNull { key -> renames[key]?.takeIf { it !in known }?.let { key to it } }
        if (moved.isEmpty()) return hidden
        return hidden - moved.mapTo(HashSet()) { it.first } + moved.map { it.second }
    }
}
