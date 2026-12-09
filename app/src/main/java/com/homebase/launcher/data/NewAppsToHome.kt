package com.homebase.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.R
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * One UI's "Add new apps to Home screen": an app that is installed puts its icon in the first free
 * cell of the grid pages (a new page when they're full), as well as in the Apps screen.
 *
 * It remembers every app it has seen (its own SharedPreferences), so an install made while the
 * launcher wasn't running is found the next time it starts. The first list of apps it ever gets is
 * only remembered: nothing already installed is added. After that, an app counts as new only when
 * it has never been seen: an update, an app turned on again or one that comes back after a
 * moment away is not new, nor is an app that switched its launcher activity (same package), nor
 * the apps of a profile seen for the first time (a work profile being set up). A new app is not
 * added while the setting is off or the Home screen layout is locked, when it's hidden, or when it
 * is already on the Home screen (rings, dock, grid pages or a folder there); it's remembered all
 * the same, so it isn't added later either.
 *
 * What it has seen is read from its file once and then kept in memory; each change is saved
 * through [StoreWriter], after the layout write that placed the new apps, so the file never says
 * an app was seen before the disk has the layout that put it on the Home screen.
 */
class NewAppsToHome(
    context: Context,
    private val apps: Flow<List<AppEntry>?>,
    private val layout: LayoutStore,
    private val rings: RingStore,
    private val settings: SettingsStore,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val folderName = context.getString(R.string.drawer_new_folder)
    private var job: Job? = null

    /**
     * Guards the seen sets: [onApps] runs on the main thread, [stillSeen] is asked from a
     * background thread.
     */
    private val lock = Any()

    /** Whether [seenKeys] and [seenPackages] were read from the file yet ([load]). */
    private var loaded = false

    /** App keys seen so far; null until the first list of apps. */
    private var seenKeys: Set<String>? = null

    /** Packages seen so far, as "package#userSerial" ([AppEntry.badgeKey]); null until the first list. */
    private var seenPackages: Set<String>? = null

    /** Starts following the installed apps in [scope]; calling it again does nothing. */
    fun start(scope: CoroutineScope) {
        if (job != null) return
        job = scope.launch {
            // An empty list is a load that found nothing (not ready yet), never "every app gone".
            apps.filterNotNull().filter { it.isNotEmpty() }.collect(::onApps)
        }
    }

    /** Handles one list of installed apps: adds the new ones to the Home screen, then remembers them all. */
    internal fun onApps(installed: List<AppEntry>) {
        synchronized(lock) {
            load()
            val seen = seenKeys
            val seenApps = seenPackages
            if (seen != null && seenApps != null) {
                val s = settings.state.value
                val toAdd = if (s.addNewAppsToHome && !s.lockLayout) {
                    newApps(installed, seen, seenApps, s.hiddenApps, homeAppKeys(layout.state.value, rings.state.value))
                } else {
                    emptyList()
                }
                // Queued before the seen sets below, so it reaches the disk first.
                if (toAdd.isNotEmpty()) place(toAdd, s)
                if (installed.all { it.key in seen && it.badgeKey in seenApps }) return
            }
            save(seen.orEmpty() + installed.map { it.key }, seenApps.orEmpty() + installed.map { it.badgeKey })
        }
    }

    /**
     * Forgets the apps [keys] (app keys, and their package in that profile): they were
     * uninstalled, so installing one again puts it on the Home screen like a new app, as on One UI.
     * Their profiles stay known, so the next app installed in one still counts as new there.
     */
    fun forget(keys: Collection<String>) {
        if (keys.isEmpty()) return
        synchronized(lock) {
            load()
            val seen = seenKeys ?: return
            val seenApps = seenPackages ?: return
            val apps = keys.mapNotNullTo(HashSet()) { LayoutOps.appOf(it) }
            val keptSeen = seen - keys.toSet()
            val keptApps = seenApps - apps
            if (keptSeen.size == seen.size && keptApps.size == seenApps.size) return
            // "#<serial>" stands for a profile all of whose known apps were forgotten (no package is "").
            val users = seenApps.mapTo(HashSet()) { it.substringAfterLast('#') }
            val stillKnown = keptApps.mapTo(HashSet()) { it.substringAfterLast('#') }
            save(keptSeen, keptApps + (users - stillKnown).map { "#$it" })
        }
    }

    /**
     * Of [keys] (app keys), those still remembered as seen, by key or by their package in that
     * profile: the ones [forget] would still change something for. Any thread.
     */
    fun stillSeen(keys: Collection<String>): Set<String> {
        if (keys.isEmpty()) return emptySet()
        synchronized(lock) {
            load()
            val seen = seenKeys ?: return emptySet()
            val seenApps = seenPackages ?: return emptySet()
            return keys.filterTo(HashSet()) { key -> key in seen || LayoutOps.appOf(key) in seenApps }
        }
    }

    /**
     * Reads the seen sets from the file, the first time only. Saves an earlier object of this
     * class still has queued are waited for first; the app makes one per process, which reads
     * before it saves, so it never waits there.
     */
    private fun load() {
        if (loaded) return
        if (savesQueued.get() > 0) StoreWriter.flush()
        // Copies: the sets SharedPreferences hands out must not be kept or changed.
        seenKeys = prefs.getStringSet(KEY_APPS, null)?.toHashSet()
        seenPackages = prefs.getStringSet(KEY_PACKAGES, null)?.toHashSet()
        loaded = true
    }

    /** [apps] and [packages] as the seen sets now, saved after every write queued before this one. */
    private fun save(apps: Set<String>, packages: Set<String>) {
        seenKeys = apps
        seenPackages = packages
        savesQueued.incrementAndGet()
        StoreWriter.write {
            try {
                commit(prefs.edit().putStringSet(KEY_APPS, apps).putStringSet(KEY_PACKAGES, packages))
            } finally {
                savesQueued.decrementAndGet()
            }
        }
    }

    /** On the writer's thread: on disk before the next write starts, so the files change in order. */
    private fun commit(editor: SharedPreferences.Editor) {
        if (!editor.commit()) Log.w(TAG, "Couldn't save the apps seen")
    }

    private fun place(keys: List<String>, s: HomeSettings) {
        val ctx = LayoutMoves.Context(
            shown = keys.toSet(),
            columns = s.gridColumns,
            rows = s.gridRows,
            folderName = folderName,
        )
        layout.update { l ->
            keys.fold(l) { acc, key -> LayoutOps.placeInFirstFreeCell(acc, key, 1, 1, ctx)?.layout ?: acc }
        }
    }

    internal companion object {
        const val PREFS = "new_apps"
        private const val KEY_APPS = "seenApps"
        private const val KEY_PACKAGES = "seenPackages"
        private const val TAG = "NewAppsToHome"

        /** Saves of the seen sets queued on [StoreWriter] and not done yet, by any object of this class. */
        private val savesQueued = AtomicInteger()

        /**
         * Which of [installed] to add to the Home screen, in order: apps never seen before ([seen]
         * app keys) whose package was never seen in that profile either ([seenApps], "package#user"
         * as [AppEntry.badgeKey]), of a profile seen before, not [hidden] and not already [onHome].
         * One icon per package, like One UI.
         */
        fun newApps(
            installed: List<AppEntry>,
            seen: Set<String>,
            seenApps: Set<String>,
            hidden: Set<String>,
            onHome: Set<String>,
        ): List<String> {
            val seenUsers = seenApps.mapTo(HashSet()) { it.substringAfterLast('#') }
            return installed
                .asSequence()
                .filter { it.key !in seen && it.badgeKey !in seenApps }
                .filter { it.userSerial.toString() in seenUsers }
                .filter { it.key !in hidden && it.key !in onHome }
                .distinctBy { it.badgeKey }
                .map { it.key }
                .toList()
        }

        /** App keys on the Home screen: on the rings, in the dock, on the grid pages and in folders there. */
        fun homeAppKeys(l: HomeLayout, rings: Map<Int, SavedRing>): Set<String> = buildSet {
            rings.values.forEach { addAll(it.keys) }
            l.dock.forEach { key -> key?.let(::add) }
            l.gridItems.forEach { item ->
                when {
                    Refs.isApp(item.ref) -> add(item.ref)
                    Refs.isFolder(item.ref) -> l.folders[item.ref]?.let { addAll(it.keys) }
                }
            }
        }
    }
}
