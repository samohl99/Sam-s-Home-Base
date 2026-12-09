package com.homebase.launcher

import android.app.Application
import android.content.pm.LauncherApps
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.AppPresence
import com.homebase.launcher.data.AppRemoval
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.PinnedShortcut
import com.homebase.launcher.data.PinnedShortcuts
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.RingStore
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.data.SettingsStore
import com.homebase.launcher.ui.CreatedFolder
import com.homebase.launcher.ui.DrawerItem
import com.homebase.launcher.ui.FolderUi
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.GridItemUi
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.MoveResult
import com.homebase.launcher.ui.drawer.ProfileTabs
import java.text.Collator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What one ring page shows: its installed apps in ring order and the app at the front (the one
 * saved when the ring last stopped or, while that one doesn't show, the one that slid into its place).
 */
data class RingPageUi(val spec: RingPageSpec, val apps: List<AppEntry>, val frontKey: String?)

/**
 * The home screen's data: [model] for the UI, and every change the UI asks for, worked out by
 * [LayoutOps] (and [LayoutMoves] for drag and drop) and saved in the stores.
 */
class HomeViewModel(application: Application) : AndroidViewModel(application) {

    val graph = LauncherGraph.get(application)
    private val rings = graph.rings
    private val layoutStore = graph.layout
    private val settingsStore = graph.settings
    private val launcherApps = application.getSystemService(LauncherApps::class.java)

    /** Shortcuts other apps pinned to the grid pages, kept pinned while they're on them. */
    private val pinnedShortcuts = PinnedShortcuts.get(application)

    val model: StateFlow<HomeModel> =
        combine(
            combine(graph.apps.apps, pinnedShortcuts.state, ::Pair),
            rings.state,
            layoutStore.state,
            settingsStore.state,
            graph.badges.counts,
        ) { (apps, shortcuts), saved, layout, settings, badges ->
            buildHomeModel(apps, saved, layout, settings, badges, shortcuts)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, buildHomeModel(null, emptyMap(), HomeLayout(), HomeSettings(), emptyMap()))

    /** Gives up the places of apps uninstalled for good (see [AppRemovals]). */
    private val removals = AppRemovals(
        layout = layoutStore,
        rings = rings,
        settings = settingsStore,
        presence = graph.apps.presence,
        shown = ::shownApps,
        forget = { keys -> graph.newApps.forget(keys) },
        stillSeen = { keys -> graph.newApps.stillSeen(keys) },
        scope = viewModelScope,
    )

    /** Whether [AppRemovals.sweep] has run for this home screen. */
    private var swept = false

    init {
        viewModelScope.launch {
            graph.apps.apps.filterNotNull().filter { it.isNotEmpty() }.collect { apps -> onAppsChanged(apps) }
        }
        viewModelScope.launch {
            graph.apps.removals.collect { removal -> removals.onRemoval(removal) }
        }
        // The home screen is (re)starting: Home Base may have become the default home since the
        // last look, and only then can pinned shortcuts be read.
        pinnedShortcuts.refresh()
    }

    /**
     * Each time the installed apps change: the first-run defaults (once: rings, dock, the Apps
     * screen's folders and order), then saved items of apps that changed their launcher activity
     * re-pointed, then new apps added at the end of the Apps screen's custom order. The first
     * time, apps uninstalled while the home screen wasn't there are also taken off it.
     */
    private suspend fun onAppsChanged(apps: List<AppEntry>) {
        val newRings = LayoutOps.seedRings(rings.state.value, apps)
        if (newRings.isNotEmpty()) rings.replace(newRings)
        layoutStore.update { LayoutOps.seedLayout(it, apps) }
        repointChangedApps(apps)
        val keys = apps.map { it.key }
        layoutStore.update { LayoutOps.appendNewApps(it, keys) }
        if (!swept) {
            swept = true
            removals.sweep(apps)
        }
    }

    /**
     * Apps that switched their launcher activity (another icon, a renamed main activity) keep
     * their places on the rings, dock, widget page, folders and Apps screen, and stay hidden.
     */
    private suspend fun repointChangedApps(apps: List<AppEntry>) {
        val hidden = settingsStore.state.value.hiddenApps
        val known = LayoutOps.savedAppKeys(layoutStore.state.value, rings.state.value, hidden)
        val renames = withContext(Dispatchers.IO) {
            LayoutOps.keyRenames(known, apps.map { it.key }) { candidates -> mainActivityKey(candidates, apps) }
        }
        if (renames.isEmpty()) return
        Log.i(TAG, "Re-pointing ${renames.size} saved app(s) to their new launcher activity")
        layoutStore.update { LayoutOps.renameKeys(it, renames) }
        val before = rings.state.value
        rings.replace(before.mapValues { (_, ring) -> LayoutOps.renameKeys(ring, renames) }.filter { (id, ring) -> before[id] != ring })
        settingsStore.update { s -> s.copy(hiddenApps = LayoutOps.renameHidden(s.hiddenApps, renames, known)) }
    }

    /** Of one app's launcher activities ([candidates], app keys), the one the system lists first. Blocking. */
    private fun mainActivityKey(candidates: List<String>, apps: List<AppEntry>): String {
        if (candidates.size == 1) return candidates[0]
        val app = apps.firstOrNull { it.key == candidates[0] } ?: return candidates[0]
        val main = try {
            launcherApps.getActivityList(app.packageName, app.user).firstOrNull()?.componentName?.flattenToShortString()
        } catch (e: SecurityException) {
            Log.w(TAG, "Can't list ${app.packageName}'s activities", e)
            null
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Can't list ${app.packageName}'s activities", e)
            null
        }
        return candidates.firstOrNull { it.substringBeforeLast('#') == main } ?: candidates[0]
    }

    /** App keys that show on the home screen now: installed and not hidden. */
    private fun shownApps(): Set<String> {
        val hidden = settingsStore.state.value.hiddenApps
        return graph.apps.apps.value.orEmpty().mapNotNullTo(HashSet()) { app -> app.key.takeIf { it !in hidden } }
    }

    /**
     * What layout edits need besides the saved layout: the apps that show (and those the Apps
     * screen's folders don't, as [buildHomeModel] works it out), the grid pages' size.
     */
    private fun editContext(): LayoutMoves.Context {
        val settings = settingsStore.state.value
        return LayoutMoves.Context(
            shown = shownApps(),
            columns = settings.gridColumns,
            rows = settings.gridRows,
            folderName = getApplication<Application>().getString(R.string.drawer_new_folder),
            notInAppsScreenFolders = ProfileTabs.notInAppsScreenFolders(graph.apps.apps.value.orEmpty()),
        )
    }

    /** Applies [edit] to the layout and saves it; false (and nothing changed) when [edit] returns null. */
    private fun editLayout(edit: (HomeLayout) -> HomeLayout?): Boolean {
        var done = false
        layoutStore.update { l -> edit(l).also { done = it != null } ?: l }
        return done
    }

    private fun maxApps(pageId: Int): Int? = HomePages.rings.firstOrNull { it.id == pageId }?.maxApps

    // ---- Rings ----

    fun onFrontChanged(pageId: Int, key: String) {
        rings.update(pageId) { ring -> LayoutOps.ringFront(ring, key) }
    }

    fun ringReplace(pageId: Int, oldKey: String, newKey: String) {
        rings.update(pageId) { ring -> LayoutOps.ringReplace(ring, oldKey, newKey) }
    }

    /** Ignored when the ring is full (see [LayoutOps.ringAdd]). */
    fun ringAdd(pageId: Int, afterKey: String?, newKey: String) {
        val max = maxApps(pageId) ?: return
        val shown = shownApps()
        rings.update(pageId) { ring -> LayoutOps.ringAdd(ring, afterKey, newKey, shown, max) }
    }

    fun ringRemove(pageId: Int, key: String) {
        val max = maxApps(pageId) ?: return
        val shown = shownApps()
        // The ring doesn't turn: the app that slides into the removed one's place comes to the front.
        rings.update(pageId) { ring -> LayoutOps.ringRemove(ring, key, shown, max) }
    }

    // ---- Dock ----

    fun dockSet(slot: Int, key: String?) {
        layoutStore.update { l -> LayoutOps.dockSet(l, slot, key) }
    }

    // ---- Grid pages and page 1's slot ----

    /**
     * Places [ref] on grid page [page] if it has room there, else in the first free spot of the
     * grid pages (a new page when they're full). Returns the grid page it went on, or null.
     * Free cells come from the saved layout: hidden and not yet loaded apps keep theirs (uninstalled
     * ones give theirs up: [AppRemovals]).
     */
    fun gridAdd(ref: String, spanX: Int = 1, spanY: Int = 1, page: Int? = null): Int? {
        val ctx = editContext()
        var landed: Int? = null
        editLayout { l ->
            val placed = page?.let { LayoutOps.placeOnPage(l, ref, spanX, spanY, it, ctx) }
                ?: LayoutOps.placeInFirstFreeCell(l, ref, spanX, spanY, ctx)
            landed = placed?.item?.page
            placed?.layout
        }
        return landed
    }

    fun gridMove(itemId: String, x: Int, y: Int): Boolean {
        val ctx = editContext()
        return editLayout { l -> LayoutOps.gridMove(l, itemId, x, y, ctx) }
    }

    fun gridResize(itemId: String, spanX: Int, spanY: Int): Boolean {
        val ctx = editContext()
        return editLayout { l -> LayoutOps.gridResize(l, itemId, spanX, spanY, ctx) }
    }

    /** Takes grid item [itemId] off its page; a page it leaves empty goes ([LayoutOps.gridRemove]). */
    fun gridRemove(itemId: String) {
        layoutStore.update { l -> LayoutOps.gridRemove(l, itemId) }
    }

    /**
     * Takes grid page [gridPage] away with everything on it (One UI's "Remove page" in edit mode);
     * the pages after it move down one. Returns the app widget ids of the widgets that were on it,
     * for their host to free now that the layout without them is saved. Refused, removing nothing,
     * while the home screen layout is locked.
     */
    fun removeGridPage(gridPage: Int): List<Int> {
        if (settingsStore.state.value.lockLayout) return emptyList()
        var widgetIds = emptyList<Int>()
        layoutStore.update { l -> LayoutOps.removeGridPage(l, gridPage).also { widgetIds = it.widgetIds }.layout }
        return widgetIds
    }

    fun setSlotWidget(appWidgetId: Int?) {
        layoutStore.update { l -> l.copy(slotWidgetId = appWidgetId) }
    }

    // ---- Folders ----

    /** A new folder in the Apps screen ([inDrawer]) or on the grid pages: its id, or "" when nothing could be made. */
    fun folderCreate(name: String, keys: List<String>, inDrawer: Boolean): String {
        val ctx = editContext()
        return createFolder { l -> LayoutOps.folderCreate(l, name, keys, inDrawer, ctx) }?.folderId.orEmpty()
    }

    /** "Select > Create folder" from an app at [source] (see [LayoutOps.folderCreateFromSelection]); null when there's no room. */
    fun folderCreateFromSelection(name: String, keys: List<String>, source: ItemSource): CreatedFolder? {
        val ctx = editContext()
        return createFolder { l -> LayoutOps.folderCreateFromSelection(l, name, keys, source, ctx) }
    }

    private fun createFolder(create: (HomeLayout) -> LayoutOps.Created?): CreatedFolder? {
        var created: CreatedFolder? = null
        editLayout { l -> create(l).also { created = it?.folder }?.layout }
        return created
    }

    fun folderRename(folderId: String, name: String) = layoutStore.update { LayoutOps.folderRename(it, folderId, name) }

    fun folderSetColor(folderId: String, color: Int) = layoutStore.update { LayoutOps.folderSetColor(it, folderId, color) }

    /**
     * [keys] added to folder [folderId] (see [LayoutOps.folderAdd]), less the work apps when it's
     * one of the Apps screen's folders, which are on its Personal tab ([ProfileTabs.folderTakesWorkApps]).
     */
    fun folderAdd(folderId: String, keys: List<String>) {
        val apps = model.value.apps
        layoutStore.update { l ->
            val adding = if (ProfileTabs.folderTakesWorkApps(l, apps, folderId)) {
                keys
            } else {
                val work = apps.filter { it.isWork }.mapTo(HashSet()) { it.key }
                keys.filter { it !in work }
            }
            if (adding.isEmpty()) l else LayoutOps.folderAdd(l, folderId, adding)
        }
    }

    fun folderRemove(folderId: String, key: String) = layoutStore.update { LayoutOps.folderRemove(it, folderId, key) }

    fun folderRemoveApps(folderId: String, keys: Set<String>) = layoutStore.update { LayoutOps.folderRemoveApps(it, folderId, keys) }

    fun folderDelete(folderId: String) = layoutStore.update { LayoutOps.folderDelete(it, folderId) }

    // ---- Apps screen ----

    fun drawerSetSort(sort: DrawerSort) {
        layoutStore.update { l -> l.copy(drawerSort = sort) }
    }

    fun drawerMove(ref: String, toIndex: Int) {
        val shown = model.value.drawer.map { it.id }
        layoutStore.update { l -> LayoutOps.drawerMove(l, shown, ref, toIndex) ?: l }
    }

    // ---- Drag and drop ----

    private val moves = HomeMoves(layoutStore, rings)

    /**
     * Moves [ref] (app key, folder id or widget ref) from [from] to [to] in one step, saved so it's
     * never lost or doubled even if the process dies halfway (see [HomeMoves], [LayoutMoves]).
     * Refused while the home screen layout is locked, except an app changing places inside its
     * own Apps screen folder: the lock is the home screen's, and the Apps screen stays arranged
     * freely.
     */
    fun moveItem(ref: String, from: ItemSource, to: DropSpot): MoveResult {
        if (settingsStore.state.value.lockLayout) {
            val inItsAppsScreenFolder = to is DropSpot.FolderPos && from is ItemSource.InFolder &&
                to.folderId == from.folderId && LayoutOps.inAppsScreen(layoutStore.state.value, from)
            if (!inItsAppsScreenFolder) return MoveResult.REFUSED
        }
        return moves.move(ref, from, to, editContext())
    }

    // ---- Settings ----

    fun updateSettings(transform: (HomeSettings) -> HomeSettings) = settingsStore.update(transform)

    fun setHidden(key: String, hidden: Boolean) =
        settingsStore.update { s -> s.copy(hiddenApps = if (hidden) s.hiddenApps + key else s.hiddenApps - key) }

    private companion object {
        const val TAG = "HomeViewModel"
    }
}

/**
 * Takes apps that are gone for good off the home screen ([LayoutOps.pruneApps]): uninstalled
 * ([AppRemoval.Package]) or in a profile that was removed ([AppRemoval.ProfileGone]), as it
 * happens ([onRemoval]; a removed profile is followed until the system has finished removing it),
 * and once at start for what happened while the home screen wasn't there ([sweep]). Every app is
 * confirmed gone with the system ([presence], on [io]): an app list that is empty, partial or out
 * of date never takes anything off. Apps that are hidden, paused, in a locked or paused profile,
 * or not available for a moment keep their places and their grid cells.
 * Nothing is taken off while the layout isn't set up yet or couldn't all be read.
 *
 * The layout, the rings and the hidden apps are saved one after the other: if the process dies in
 * between, the next start's [sweep] finishes the job.
 */
internal class AppRemovals(
    private val layout: LayoutStore,
    private val rings: RingStore,
    private val settings: SettingsStore,
    private val presence: AppPresence,
    /** App keys that show now: installed and not hidden. */
    private val shown: () -> Set<String>,
    /** Told the keys of apps that are gone, so installing one again counts as a new app (NewAppsToHome.forget). */
    private val forget: (Set<String>) -> Unit,
    /** Of the app keys given, those still remembered as seen (NewAppsToHome.stillSeen): [forget] would change something. */
    private val stillSeen: (Collection<String>) -> Set<String>,
    /** Where a removed profile is followed until it's gone ([onRemoval]); the home screen's lifetime. */
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    /** The look-ups that follow the last removed profile (see [followRemovedProfile]). */
    private var profileFollowUp: Job? = null

    /** Takes the apps [removal] covers off the home screen. Call on the main thread. */
    suspend fun onRemoval(removal: AppRemoval) {
        when (removal) {
            is AppRemoval.Package -> {
                val gone = savedKeys(withAppsScreenOrder = true).filterTo(HashSet()) { key ->
                    LayoutOps.serialOf(key) == removal.userSerial && LayoutOps.packageOf(key) == removal.packageName
                }
                takeOff(gone)
            }
            AppRemoval.ProfileGone -> {
                val serials = savedKeys(withAppsScreenOrder = true).mapNotNullTo(HashSet()) { LayoutOps.serialOf(it) }
                followRemovedProfile(takeOffRemovedProfiles(serials))
            }
        }
    }

    /**
     * The system announces a removed profile before it has finished removing it: for a while
     * (seconds, longer for a big profile) the profile can still be found by its serial, though it
     * shows no apps. So the profiles of [serials] (those that could still be found) are looked up
     * again a few times, further apart each time, and a profile's apps are taken off once it no
     * longer exists. A profile that still exists (paused, locked, or just not the removed one) is
     * never taken off. A new removal starts the look-ups over.
     */
    private fun followRemovedProfile(serials: Set<Long>) {
        profileFollowUp?.cancel()
        if (serials.isEmpty()) return
        profileFollowUp = scope.launch {
            var waiting = serials
            for (wait in PROFILE_RECHECKS_MS) {
                delay(wait)
                waiting = takeOffRemovedProfiles(waiting)
                if (waiting.isEmpty()) break
            }
        }
    }

    /**
     * Takes off the apps saved for those of [serials] whose profile no longer exists. Returns the
     * serials whose profile still does.
     */
    private suspend fun takeOffRemovedProfiles(serials: Set<Long>): Set<Long> {
        if (serials.isEmpty()) return serials
        val goneUsers = withContext(io) { serials.filterTo(HashSet()) { !presence.userExists(it) } }
        if (goneUsers.isNotEmpty()) {
            takeOff(savedKeys(withAppsScreenOrder = true).filterTo(HashSet()) { LayoutOps.serialOf(it) in goneUsers })
        }
        return serials - goneUsers
    }

    /** [gone] forgotten as new apps and taken off the home screen. */
    private fun takeOff(gone: Set<String>) {
        if (gone.isEmpty()) return
        forget(gone)
        prune(gone)
    }

    /**
     * The start-up check: of the apps saved on the home screen (and the hidden ones), those not
     * in [installed] are looked up one by one, and taken off when their profile no longer exists
     * or the system says they aren't installed (in a profile that is unlocked and not paused).
     * Apps listed only in the Apps screen's order keep their place there (for a reinstall), but
     * those still remembered as seen are looked up the same way and forgotten when gone, as an
     * uninstall seen as it happens does. Empty pages left between others by older versions go
     * too. Call on the main thread.
     */
    suspend fun sweep(installed: List<AppEntry>) {
        val listed = installed.mapTo(HashSet()) { it.key }
        val candidates = savedKeys(withAppsScreenOrder = false).filterNotTo(HashSet()) { it in listed }
        val orderOnly = layout.state.value.drawerOrder.filter { Refs.isApp(it) && it !in listed && it !in candidates }
        val (gone, goneOrderOnly) = if (candidates.isEmpty() && orderOnly.isEmpty()) {
            emptySet<String>() to emptySet()
        } else {
            // Only apps "Add new apps to Home" still remembers: the order keeps every key forever.
            withContext(io) { confirmGone(candidates) to confirmGone(stillSeen(orderOnly)) }
        }
        if (gone.isNotEmpty()) {
            Log.i(TAG, "Taking ${gone.size} uninstalled app(s) off the home screen")
            takeOff(gone)
        }
        if (goneOrderOnly.isNotEmpty()) forget(goneOrderOnly)
        layout.update { l -> if (l.initialized && !l.loadFailed) LayoutOps.compactGridPages(l) else l }
    }

    /** Of [keys], the apps the system confirms gone. Blocking. */
    private fun confirmGone(keys: Collection<String>): Set<String> {
        val userGone = HashMap<Long, Boolean>()
        return keys.filterTo(HashSet()) { key ->
            val serial = LayoutOps.serialOf(key) ?: return@filterTo false
            val pkg = LayoutOps.packageOf(key) ?: return@filterTo false
            userGone.getOrPut(serial) { !presence.userExists(serial) } || presence.isInstalled(pkg, serial) == false
        }
    }

    /**
     * Every app key saved on the home screen (rings, dock, grid pages, every folder) and every
     * hidden one; with [withAppsScreenOrder], also those only listed in the Apps screen's order.
     */
    private fun savedKeys(withAppsScreenOrder: Boolean): Set<String> {
        val l = layout.state.value
        val listed = if (withAppsScreenOrder) l else l.copy(drawerOrder = emptyList())
        return LayoutOps.savedAppKeys(listed, rings.state.value, settings.state.value.hiddenApps)
    }

    /** [gone] taken off the layout, the rings and the hidden apps, each in one write. */
    private fun prune(gone: Set<String>) {
        val ringsBefore = rings.state.value
        val hiddenBefore = settings.state.value.hiddenApps
        var pruned: LayoutOps.Pruned? = null
        layout.update { l ->
            if (!l.initialized || l.loadFailed) {
                l
            } else {
                LayoutOps.pruneApps(l, ringsBefore, hiddenBefore, gone, shown()).also { pruned = it }.layout
            }
        }
        val result = pruned ?: return
        val changed = result.rings.filter { (id, ring) -> ringsBefore[id] != ring }
        if (changed.isNotEmpty()) rings.replace(changed)
        if (result.hidden != hiddenBefore) settings.update { s -> s.copy(hiddenApps = s.hiddenApps - gone) }
    }

    companion object {
        private const val TAG = "AppRemovals"

        /**
         * The waits between the look-ups that follow a removed profile ([followRemovedProfile]):
         * about 9 minutes in all, a few binder calls each.
         */
        val PROFILE_RECHECKS_MS = listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L)
    }
}

/**
 * Builds what the home screen shows from the saved layout and the installed apps. [shortcuts] are
 * the pinned shortcuts the system knows, by ref (see [PinnedShortcuts]): a shortcut on the grid
 * pages shows only once it's there.
 */
internal fun buildHomeModel(
    apps: List<AppEntry>?,
    saved: Map<Int, SavedRing>,
    layout: HomeLayout,
    settings: HomeSettings,
    badges: Map<String, Int>,
    shortcuts: Map<String, PinnedShortcut> = emptyMap(),
): HomeModel {
    val all = apps.orEmpty()
    val hidden = settings.hiddenApps
    val visible = all.filter { it.key !in hidden }
    val byKey = visible.associateBy { it.key }

    val pages = HomePages.rings.map { spec ->
        val ring = saved[spec.id]
        val planet = settings.planetSizeFor(spec.id)
        // Uninstalled and hidden apps drop out; their keys stay saved in case they come back.
        val shown = ring?.keys.orEmpty().mapNotNull { byKey[it] }.take(spec.maxApps)
        RingPageUi(
            spec = if (planet == 1f) spec else spec.copy(config = spec.config.copy(planetScale = spec.config.planetScale * planet)),
            apps = shown,
            // While the saved front app doesn't show, the app that slid into its place is in front.
            frontKey = LayoutOps.shownFront(ring?.keys.orEmpty(), ring?.frontKey, shown.mapTo(HashSet()) { it.key }),
        )
    }

    // With Personal and Work tabs, the Apps screen's folders (on the Personal tab) show no work
    // apps: one saved in such a folder (before the tabs, or before the profile came) shows loose,
    // on the Work tab. Its key stays saved in the folder. Home's folders show every app.
    val drawerFolderIds = layout.drawerFolderIds
    val notInDrawerFolders = ProfileTabs.notInAppsScreenFolders(all)
    val folders = layout.folders.mapValues { (id, f) ->
        val shown = f.keys.mapNotNull { byKey[it] }
        FolderUi(f, if (id in drawerFolderIds) shown.filterNot { it.key in notInDrawerFolders } else shown)
    }
    val drawerFolders = drawerFolderIds.mapNotNull { folders[it] }.filter { it.apps.isNotEmpty() }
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
                    folders[ref]?.takeIf { it.apps.isNotEmpty() && ref in drawerFolderIds }?.let { DrawerItem.FolderItem(it) }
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
            // A shortcut shows also while its app is hidden: it was put on the home screen on purpose.
            Refs.isShortcut(item.ref) -> shortcuts[item.ref]?.let { GridContent.Shortcut(it, shortcutApp(it, all)) }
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

/** The app [shortcut] belongs to: its activity's entry, else any of its package's in the same profile. */
private fun shortcutApp(shortcut: PinnedShortcut, apps: List<AppEntry>): AppEntry? {
    val own = apps.filter { it.packageName == shortcut.packageName && it.userSerial == shortcut.userSerial }
    return own.firstOrNull { it.component == shortcut.activity } ?: own.firstOrNull()
}
