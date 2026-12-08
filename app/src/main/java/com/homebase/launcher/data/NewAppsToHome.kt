package com.homebase.launcher.data

import android.content.Context
import androidx.core.content.edit
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.R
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
        val seen = prefs.getStringSet(KEY_APPS, null)
        val seenApps = prefs.getStringSet(KEY_PACKAGES, null)
        if (seen != null && seenApps != null) {
            val s = settings.state.value
            val toAdd = if (s.addNewAppsToHome && !s.lockLayout) {
                newApps(installed, seen, seenApps, s.hiddenApps, homeAppKeys(layout.state.value, rings.state.value))
            } else {
                emptyList()
            }
            if (toAdd.isNotEmpty()) place(toAdd, s)
            if (installed.all { it.key in seen && it.badgeKey in seenApps }) return
        }
        prefs.edit {
            putStringSet(KEY_APPS, seen.orEmpty() + installed.map { it.key })
            putStringSet(KEY_PACKAGES, seenApps.orEmpty() + installed.map { it.badgeKey })
        }
    }

    /**
     * Forgets the apps [keys] (app keys, and their package in that profile): they were
     * uninstalled, so installing one again puts it on the Home screen like a new app, as on One UI.
     * Their profiles stay known, so the next app installed in one still counts as new there.
     */
    fun forget(keys: Collection<String>) {
        if (keys.isEmpty()) return
        val seen = prefs.getStringSet(KEY_APPS, null) ?: return
        val seenApps = prefs.getStringSet(KEY_PACKAGES, null) ?: return
        val apps = keys.mapNotNullTo(HashSet()) { LayoutOps.appOf(it) }
        val keptSeen = seen - keys.toSet()
        val keptApps = seenApps - apps
        if (keptSeen.size == seen.size && keptApps.size == seenApps.size) return
        // "#<serial>" stands for a profile all of whose known apps were forgotten (no package is "").
        val users = seenApps.mapTo(HashSet()) { it.substringAfterLast('#') }
        val stillKnown = keptApps.mapTo(HashSet()) { it.substringAfterLast('#') }
        prefs.edit {
            putStringSet(KEY_APPS, keptSeen)
            putStringSet(KEY_PACKAGES, keptApps + (users - stillKnown).map { "#$it" })
        }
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
