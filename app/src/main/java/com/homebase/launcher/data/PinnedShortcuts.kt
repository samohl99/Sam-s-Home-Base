package com.homebase.launcher.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import com.homebase.launcher.LauncherGraph
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** An app in a profile, for pinned shortcut bookkeeping. */
data class PinKey(val packageName: String, val userSerial: Long)

/** Pure bookkeeping of pinned shortcuts: which ones the layout holds, and what to (un)pin. */
object ShortcutPins {

    /** The pinned shortcuts [layout] holds on its grid pages, by app and profile. */
    fun wanted(layout: HomeLayout): Map<PinKey, Set<String>> {
        val out = LinkedHashMap<PinKey, MutableSet<String>>()
        layout.gridItems.forEach { item ->
            val s = Refs.shortcutOf(item.ref) ?: return@forEach
            out.getOrPut(PinKey(s.packageName, s.userSerial)) { LinkedHashSet() } += s.id
        }
        return out
    }

    /**
     * The pin calls that make the system's pinned shortcuts ([pinned], what Home Base has pinned
     * now) match the layout's ([wanted]): for each app whose two sets differ, the ids to keep
     * pinned (empty: unpin them all). Only profiles in [readable] are touched: a locked or paused
     * profile's pins can't be read, so they're left as they are.
     */
    fun changes(
        wanted: Map<PinKey, Set<String>>,
        pinned: Map<PinKey, Set<String>>,
        readable: Set<Long>,
    ): Map<PinKey, Set<String>> = (wanted.keys + pinned.keys)
        .filter { it.userSerial in readable }
        .mapNotNull { key ->
            val want = wanted[key].orEmpty()
            if (want == pinned[key].orEmpty()) null else key to want
        }
        .toMap()
}

/**
 * The shortcuts other apps pinned to the grid pages: loaded from the system for the home screen
 * ([state], by ref) and kept in step with the layout, like Launcher3 does.
 *
 * - The system keeps a set of pinned shortcuts per launcher. Whenever the layout's shortcuts
 *   change (one added, removed by any path: the menu, the Remove bar, a deleted page), the set is
 *   made equal to what the layout holds, so a removed shortcut is unpinned and the app knows.
 * - When an app changes its shortcuts (a new name or icon, one turned off), they're loaded again:
 *   a shortcut turned off shows grey.
 *
 * The system is only asked off the main thread, one update at a time. Nothing is unpinned while
 * part of the saved layout couldn't be read ([HomeLayout.loadFailed]): it may hold some.
 */
class PinnedShortcuts internal constructor(
    private val layout: StateFlow<HomeLayout>,
    private val source: Source,
    scope: CoroutineScope,
    worker: CoroutineDispatcher = Dispatchers.IO,
) {

    /** What [PinnedShortcuts] needs from the system (LauncherApps in the app, a fake in tests). */
    interface Source {
        /** Whether Home Base may read and pin shortcuts: only the default home app may. */
        fun canRead(): Boolean

        /** Serials of the profiles Home Base shows (personal, work). */
        fun profiles(): List<Long>

        /** Ids Home Base has pinned in profile [userSerial], by package; null when they can't be read now. */
        fun pinned(userSerial: Long): Map<String, Set<String>>?

        /** Makes [ids] the shortcuts of [packageName] Home Base keeps pinned in profile [userSerial]. */
        fun pin(packageName: String, ids: Set<String>, userSerial: Long)

        /** [packageName]'s pinned shortcuts [ids] in profile [userSerial]; null when they can't be read now. */
        fun load(packageName: String, ids: Set<String>, userSerial: Long): List<PinnedShortcut>?

        /** Calls [onChanged] (on any thread) when an app's shortcuts may have changed. */
        fun listen(onChanged: (packageName: String, userSerial: Long) -> Unit)
    }

    private val _state = MutableStateFlow<Map<String, PinnedShortcut>>(emptyMap())

    /** The shortcuts on the grid pages by ref; one that isn't pinned (or can't be read) is missing. */
    val state: StateFlow<Map<String, PinnedShortcut>> = _state.asStateFlow()

    private val updates = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch(worker) {
            for (request in updates) update()
        }
        scope.launch {
            layout.map { ShortcutPins.wanted(it) }.distinctUntilChanged().collect { refresh() }
        }
        source.listen { packageName, serial ->
            if (PinKey(packageName, serial) in ShortcutPins.wanted(layout.value)) refresh()
        }
    }

    /** Syncs the pins and loads the shortcuts again (soon, off the main thread). */
    fun refresh() {
        updates.trySend(Unit)
    }

    private fun update() {
        if (!source.canRead()) return
        sync()
        load()
    }

    private fun sync() {
        val pinned = HashMap<PinKey, Set<String>>()
        val readable = HashSet<Long>()
        source.profiles().forEach { serial ->
            val byPackage = source.pinned(serial) ?: return@forEach
            readable += serial
            byPackage.forEach { (pkg, ids) -> pinned[PinKey(pkg, serial)] = ids }
        }
        // The layout is read after the system: a new shortcut is saved in the layout before its pin
        // is accepted (see PinRequestActivity), so any pin seen above is in this layout already.
        val now = layout.value
        if (now.loadFailed) return
        ShortcutPins.changes(ShortcutPins.wanted(now), pinned, readable).forEach { (key, ids) ->
            source.pin(key.packageName, ids, key.userSerial)
        }
    }

    private fun load() {
        val before = _state.value
        val out = HashMap<String, PinnedShortcut>()
        ShortcutPins.wanted(layout.value).forEach { (key, ids) ->
            val loaded = source.load(key.packageName, ids, key.userSerial)
            if (loaded == null) {
                // Can't be read now (a paused work profile): keep showing what was there.
                ids.forEach { id -> val ref = Refs.shortcut(key.packageName, id, key.userSerial); before[ref]?.let { out[ref] = it } }
            } else {
                loaded.forEach { out[it.ref] = it }
            }
        }
        _state.value = out
    }

    private class Instance(val context: Context, val shortcuts: PinnedShortcuts)

    companion object {
        // Holds only the application context, which lives as long as the process anyway.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: Instance? = null

        /** The process's pinned shortcuts (a fresh one for each test Application, like LauncherGraph). */
        fun get(context: Context): PinnedShortcuts {
            val app = context.applicationContext
            instance?.takeIf { it.context === app }?.let { return it.shortcuts }
            return synchronized(this) {
                instance?.takeIf { it.context === app }?.shortcuts ?: run {
                    val graph = LauncherGraph.get(app)
                    PinnedShortcuts(graph.layout.state, SystemSource(app), graph.scope).also { instance = Instance(app, it) }
                }
            }
        }
    }
}

/** [PinnedShortcuts.Source] backed by LauncherApps. */
private class SystemSource(private val context: Context) : PinnedShortcuts.Source {
    private val repo = ShortcutRepository(context)
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    private fun user(serial: Long): UserHandle? = userManager.getUserForSerialNumber(serial)

    override fun canRead(): Boolean = repo.canReadShortcuts()

    override fun profiles(): List<Long> = launcherApps.profiles.map { userManager.getSerialNumberForUser(it) }

    override fun pinned(userSerial: Long): Map<String, Set<String>>? = user(userSerial)?.let { repo.pinnedIds(it) }

    override fun pin(packageName: String, ids: Set<String>, userSerial: Long) {
        user(userSerial)?.let { repo.pin(packageName, ids, it) }
    }

    override fun load(packageName: String, ids: Set<String>, userSerial: Long): List<PinnedShortcut>? {
        // A profile that's gone (a removed work profile) has no shortcuts: none show.
        val user = user(userSerial) ?: return emptyList()
        return repo.loadPinned(packageName, ids, user, userSerial, repo.pinnedIconPx())
    }

    override fun listen(onChanged: (packageName: String, userSerial: Long) -> Unit) {
        fun changed(packageName: String, user: UserHandle) = onChanged(packageName, userManager.getSerialNumberForUser(user))
        launcherApps.registerCallback(
            object : LauncherApps.Callback() {
                override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) =
                    changed(packageName, user)

                override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName, user)
                override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName, user)
                override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName, user)
                override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
                    packageNames.forEach { changed(it, user) }

                override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
                    packageNames.forEach { changed(it, user) }

                override fun onPackagesSuspended(packageNames: Array<out String>, user: UserHandle) =
                    packageNames.forEach { changed(it, user) }

                override fun onPackagesUnsuspended(packageNames: Array<out String>, user: UserHandle) =
                    packageNames.forEach { changed(it, user) }
            },
            Handler(Looper.getMainLooper()),
        )
    }
}
