package com.homebase.launcher

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.DefaultLayout
import com.homebase.launcher.data.DefaultRingApps
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.GridMath
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.DrawerItem
import com.homebase.launcher.ui.FolderUi
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.GridItemUi
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.MoveResult
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What one ring page shows: its installed apps in ring order and the app that was last at the front. */
data class RingPageUi(val spec: RingPageSpec, val apps: List<AppEntry>, val frontKey: String?)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    val graph = LauncherGraph.get(application)
    private val rings = graph.rings
    private val layoutStore = graph.layout
    private val settingsStore = graph.settings

    val model: StateFlow<HomeModel> =
        combine(graph.apps.apps, rings.state, layoutStore.state, settingsStore.state, graph.badges.counts) { apps, saved, layout, settings, badges ->
            buildHomeModel(apps, saved, layout, settings, badges)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, buildHomeModel(null, emptyMap(), HomeLayout(), HomeSettings(), emptyMap()))

    init {
        // First run: fill empty rings, the dock and the apps screen's folders with sensible defaults.
        viewModelScope.launch {
            val apps = graph.apps.apps.filterNotNull().first { it.isNotEmpty() }
            val saved = rings.state.value
            val missing = HomePages.rings.filter { it.id !in saved }
            if (missing.isNotEmpty()) {
                val used = saved.values.flatMap { it.keys }.toSet()
                val picks = DefaultRingApps.pick(apps, missing.map { it.id to it.maxApps }, used)
                picks.forEach { (pageId, keys) -> rings.update(pageId) { SavedRing(keys, keys.firstOrNull()) } }
            }
            if (!layoutStore.state.value.initialized) {
                val dock = DefaultLayout.dock(apps)
                val folders = DefaultLayout.drawerFolders(apps).map { (name, keys) -> Folder(Refs.newFolderId(), name, 0, keys) }
                layoutStore.update { l ->
                    if (l.initialized) {
                        l
                    } else {
                        l.copy(
                            initialized = true,
                            dock = dock,
                            folders = l.folders + folders.associateBy { it.id },
                            drawerOrder = folders.map { it.id } + l.drawerOrder,
                        )
                    }
                }
            }
        }
    }

    // ---- Rings ----

    fun onFrontChanged(pageId: Int, key: String) {
        rings.update(pageId) { ring -> (ring ?: SavedRing(emptyList(), null)).copy(frontKey = key) }
    }

    fun ringReplace(pageId: Int, oldKey: String, newKey: String) {
        rings.update(pageId) { ring ->
            val r = ring ?: SavedRing(emptyList(), null)
            val keys = r.keys.map { if (it == oldKey) newKey else it }.distinct()
            r.copy(keys = keys, frontKey = if (r.frontKey == oldKey) newKey else r.frontKey)
        }
    }

    fun ringAdd(pageId: Int, afterKey: String?, newKey: String) {
        val max = HomePages.rings.first { it.id == pageId }.maxApps
        rings.update(pageId) { ring ->
            val r = ring ?: SavedRing(emptyList(), null)
            if (newKey in r.keys || shownOnRing(pageId) >= max) return@update r
            val keys = r.keys.toMutableList()
            val at = afterKey?.let { keys.indexOf(it) } ?: -1
            if (at >= 0) keys.add(at + 1, newKey) else keys.add(newKey)
            r.copy(keys = keys, frontKey = r.frontKey ?: newKey)
        }
    }

    fun ringRemove(pageId: Int, key: String) {
        // The ring doesn't turn: the app that slides into the removed one's place comes to the front.
        val shown = model.value.pages.firstOrNull { it.spec.id == pageId }?.apps.orEmpty().map { it.key }
        rings.update(pageId) { ring ->
            val r = ring ?: SavedRing(emptyList(), null)
            val front = if (r.frontKey != key) r.frontKey else shown.getOrNull(shown.indexOf(key) + 1) ?: shown.firstOrNull { it != key }
            r.copy(keys = r.keys - key, frontKey = front)
        }
    }

    private fun shownOnRing(pageId: Int): Int = model.value.pages.firstOrNull { it.spec.id == pageId }?.apps?.size ?: 0

    // ---- Dock ----

    fun dockSet(slot: Int, key: String?) {
        if (slot !in 0 until HomeLayout.DOCK_SLOTS) return
        layoutStore.update { l -> l.copy(dock = l.dock.toMutableList().also { it[slot] = key }) }
    }

    // ---- Widget page grid and page 1's slot ----

    /** Grid items that are actually showing; placements of uninstalled apps don't block cells. */
    private fun occupied(): List<GridItem> = model.value.grid.map { it.item }

    fun gridAdd(ref: String, spanX: Int = 1, spanY: Int = 1): Boolean {
        val s = settingsStore.state.value
        val (x, y) = GridMath.firstFree(occupied(), s.gridColumns, s.gridRows, spanX, spanY) ?: return false
        val item = GridItem(Refs.newItemId(), ref, x, y, spanX.coerceIn(1, s.gridColumns), spanY.coerceIn(1, s.gridRows))
        layoutStore.update { l -> l.copy(gridItems = l.gridItems + item) }
        return true
    }

    fun gridMove(itemId: String, x: Int, y: Int): Boolean {
        val s = settingsStore.state.value
        val item = layoutStore.state.value.gridItems.firstOrNull { it.id == itemId } ?: return false
        if (!GridMath.isFree(occupied(), s.gridColumns, s.gridRows, x, y, item.spanX, item.spanY, ignoreId = itemId)) return false
        layoutStore.update { l -> l.copy(gridItems = l.gridItems.map { if (it.id == itemId) it.copy(x = x, y = y) else it }) }
        return true
    }

    fun gridResize(itemId: String, spanX: Int, spanY: Int): Boolean {
        val s = settingsStore.state.value
        val item = layoutStore.state.value.gridItems.firstOrNull { it.id == itemId } ?: return false
        if (!GridMath.isFree(occupied(), s.gridColumns, s.gridRows, item.x, item.y, spanX, spanY, ignoreId = itemId)) return false
        layoutStore.update { l -> l.copy(gridItems = l.gridItems.map { if (it.id == itemId) it.copy(spanX = spanX, spanY = spanY) else it }) }
        return true
    }

    fun gridRemove(itemId: String) {
        layoutStore.update { l -> l.copy(gridItems = l.gridItems.filterNot { it.id == itemId }) }
    }

    fun setSlotWidget(appWidgetId: Int?) {
        layoutStore.update { l -> l.copy(slotWidgetId = appWidgetId) }
    }

    // ---- Folders ----

    fun folderCreate(name: String, keys: List<String>, inDrawer: Boolean): String {
        val folder = Folder(Refs.newFolderId(), name, 0, keys.distinct())
        layoutStore.update { l ->
            val folders = l.folders + (folder.id to folder)
            if (inDrawer) {
                val order = l.drawerOrder.toMutableList()
                val at = order.indexOfFirst { it in folder.keys }
                order.removeAll { it in folder.keys }
                if (at >= 0) order.add(at.coerceAtMost(order.size), folder.id) else order.add(folder.id)
                l.copy(folders = folders, drawerOrder = order)
            } else {
                l.copy(folders = folders)
            }
        }
        if (!inDrawer) {
            // Take the place of the first member already on the widget page, else the first free cell.
            val grid = layoutStore.state.value.gridItems
            val first = grid.firstOrNull { it.ref in folder.keys && it.spanX == 1 && it.spanY == 1 }
            if (first != null) {
                layoutStore.update { l ->
                    l.copy(gridItems = l.gridItems.mapNotNull { g ->
                        when {
                            g.id == first.id -> g.copy(ref = folder.id)
                            g.ref in folder.keys -> null
                            else -> g
                        }
                    })
                }
            } else {
                gridAdd(folder.id)
            }
        }
        return folder.id
    }

    fun folderRename(folderId: String, name: String) = updateFolder(folderId) { it.copy(name = name) }

    fun folderSetColor(folderId: String, color: Int) = updateFolder(folderId) { it.copy(color = color) }

    fun folderAdd(folderId: String, keys: List<String>) = updateFolder(folderId) { it.copy(keys = (it.keys + keys).distinct()) }

    fun folderRemove(folderId: String, key: String) {
        val folder = layoutStore.state.value.folders[folderId] ?: return
        val left = folder.keys - key
        if (left.size > 1) {
            updateFolder(folderId) { it.copy(keys = left) }
        } else {
            dissolveFolder(folderId, left.firstOrNull())
        }
    }

    fun folderDelete(folderId: String) = dissolveFolder(folderId, null)

    /** Removes a folder; its last app (if any) takes the folder's place, like One UI. */
    private fun dissolveFolder(folderId: String, keep: String?) {
        layoutStore.update { l ->
            l.copy(
                folders = l.folders - folderId,
                drawerOrder = l.drawerOrder.mapNotNull { if (it == folderId) keep else it },
                gridItems = l.gridItems.mapNotNull { g -> if (g.ref == folderId) keep?.let { g.copy(ref = it) } else g },
            )
        }
    }

    private fun updateFolder(folderId: String, transform: (Folder) -> Folder) {
        layoutStore.update { l ->
            val f = l.folders[folderId] ?: return@update l
            l.copy(folders = l.folders + (folderId to transform(f)))
        }
    }

    // ---- Apps screen ----

    fun drawerSetSort(sort: DrawerSort) {
        layoutStore.update { l -> l.copy(drawerSort = sort) }
    }

    fun drawerMove(ref: String, toIndex: Int) {
        // The custom order as shown now (new apps included), with [ref] moved.
        val order = model.value.drawer.map { it.id }.toMutableList()
        if (!order.remove(ref)) return
        order.add(toIndex.coerceIn(0, order.size), ref)
        layoutStore.update { l -> l.copy(drawerOrder = order, drawerSort = DrawerSort.CUSTOM) }
    }

    // ---- Drag and drop ----

    private val moves = HomeMoves(layoutStore, rings)

    /**
     * Moves [ref] (app key, folder id or widget ref) from [from] to [to] in one step, saved so it's
     * never lost or doubled even if the process dies halfway (see [HomeMoves], [LayoutMoves]).
     * Refused while the home screen layout is locked.
     */
    fun moveItem(ref: String, from: ItemSource, to: DropSpot): MoveResult {
        val settings = settingsStore.state.value
        if (settings.lockLayout) return MoveResult.REFUSED
        val shown = graph.apps.apps.value.orEmpty().mapNotNullTo(HashSet()) { app -> app.key.takeIf { it !in settings.hiddenApps } }
        val ctx = LayoutMoves.Context(
            shown = shown,
            columns = settings.gridColumns,
            rows = settings.gridRows,
            folderName = getApplication<Application>().getString(R.string.drawer_new_folder),
        )
        return moves.move(ref, from, to, ctx)
    }

    // ---- Settings ----

    fun updateSettings(transform: (HomeSettings) -> HomeSettings) = settingsStore.update(transform)

    fun setHidden(key: String, hidden: Boolean) =
        settingsStore.update { s -> s.copy(hiddenApps = if (hidden) s.hiddenApps + key else s.hiddenApps - key) }
}

/** Builds what the home screen shows from the saved layout and the installed apps. */
internal fun buildHomeModel(
    apps: List<AppEntry>?,
    saved: Map<Int, SavedRing>,
    layout: HomeLayout,
    settings: HomeSettings,
    badges: Map<String, Int>,
): HomeModel {
    val all = apps.orEmpty()
    val hidden = settings.hiddenApps
    val visible = all.filter { it.key !in hidden }
    val byKey = visible.associateBy { it.key }

    val pages = HomePages.rings.map { spec ->
        val ring = saved[spec.id]
        val planet = settings.planetSizeFor(spec.id)
        RingPageUi(
            spec = if (planet == 1f) spec else spec.copy(config = spec.config.copy(planetScale = spec.config.planetScale * planet)),
            // Uninstalled and hidden apps drop out; their keys stay saved in case they come back.
            apps = ring?.keys.orEmpty().mapNotNull { byKey[it] }.take(spec.maxApps),
            frontKey = ring?.frontKey,
        )
    }

    val folders = layout.folders.mapValues { (_, f) -> FolderUi(f, f.keys.mapNotNull { byKey[it] }) }
    val drawerFolders = layout.drawerFolderIds.mapNotNull { folders[it] }.filter { it.apps.isNotEmpty() }
    val inDrawerFolders = drawerFolders.flatMapTo(HashSet()) { f -> f.apps.map { it.key } }
    val looseApps = visible.filter { it.key !in inDrawerFolders }

    val drawer: List<DrawerItem> = when (layout.drawerSort) {
        DrawerSort.ALPHABETICAL -> {
            val collator = Collator.getInstance()
            (drawerFolders.map { DrawerItem.FolderItem(it) } + looseApps.map { DrawerItem.App(it) })
                .sortedWith { a, b -> collator.compare(a.label, b.label) }
        }
        DrawerSort.CUSTOM -> {
            val loose = looseApps.associateBy { it.key }
            val placed = layout.drawerOrder.mapNotNull { ref ->
                if (Refs.isFolder(ref)) {
                    folders[ref]?.takeIf { it.apps.isNotEmpty() && ref in layout.drawerFolderIds }?.let { DrawerItem.FolderItem(it) }
                } else {
                    loose[ref]?.let { DrawerItem.App(it) }
                }
            }.distinctBy { it.id }
            val placedIds = placed.mapTo(HashSet()) { it.id }
            placed + looseApps.filter { it.key !in placedIds }.map { DrawerItem.App(it) }
        }
    }

    val grid = layout.gridItems.mapNotNull { item ->
        val content = when {
            Refs.isWidget(item.ref) -> Refs.widgetId(item.ref)?.let { GridContent.Widget(it) }
            Refs.isFolder(item.ref) -> folders[item.ref]?.takeIf { it.apps.isNotEmpty() }?.let { GridContent.FolderContent(it) }
            else -> byKey[item.ref]?.let { GridContent.App(it) }
        }
        content?.let { GridItemUi(item, it) }
    }

    return HomeModel(
        pages = pages,
        dock = List(HomeLayout.DOCK_SLOTS) { i -> layout.dock.getOrNull(i)?.let { byKey[it] } },
        apps = all,
        drawer = drawer,
        folders = folders,
        grid = grid,
        layout = layout,
        settings = settings,
        badges = badges,
        loading = apps == null,
    )
}
