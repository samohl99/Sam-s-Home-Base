package com.homebase.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.Immutable
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Everything placed on the home screen outside the rings: the dock, folders, the app drawer's
 * custom order, the grid pages (One UI's standard home pages, from page 3 on) and page 1's widget slot.
 *
 * Items are referred to by "refs": an app key ("pkg/.Activity#userSerial"), a folder id
 * ("folder:…"), a widget ("widget:<appWidgetId>") or a shortcut another app pinned
 * ("shortcut:<pkg>/<shortcutId>#<userSerial>", grid pages only). See [Refs].
 */
@Immutable
data class HomeLayout(
    /** False until first-run defaults (dock apps, drawer folders) have been filled in. */
    val initialized: Boolean = false,
    /** App keys in the dock, left to right; null is an empty slot. Always [DOCK_SLOTS] long. */
    val dock: List<String?> = List(DOCK_SLOTS) { null },
    /** Every folder by id. A folder shows wherever its id is placed (drawer order or the grid). */
    val folders: Map<String, Folder> = emptyMap(),
    /** The app drawer's custom order: app keys and folder ids. Apps not listed go at the end. */
    val drawerOrder: List<String> = emptyList(),
    val drawerSort: DrawerSort = DrawerSort.CUSTOM,
    /** Apps, folders, widgets and pinned shortcuts on the grid pages (page 3 on), each on its [GridItem.page]. */
    val gridItems: List<GridItem> = emptyList(),
    /** The widget in page 1's slot above the ring, if any. */
    val slotWidgetId: Int? = null,
    /**
     * Part of the saved layout couldn't be read this time (see [LayoutStore]); never saved. While
     * it's set, unused widget ids aren't freed: the unreadable part may still use some.
     */
    val loadFailed: Boolean = false,
) {
    /** Folders that live in the app drawer (their apps don't show on their own there). */
    val drawerFolderIds: Set<String> get() = drawerOrder.filterTo(HashSet()) { Refs.isFolder(it) }

    /**
     * How many grid pages there are: up to the last one holding something (hidden apps' items
     * included: they keep their cells), at least one. Empty pages at the end aren't kept.
     */
    val gridPageCount: Int get() = (gridItems.maxOfOrNull { it.page } ?: 0) + 1

    /** The items on grid page [page] (0 is the first, home page 3). */
    fun gridItemsOn(page: Int): List<GridItem> = gridItems.filter { it.page == page }

    companion object {
        const val DOCK_SLOTS = 4
    }
}

/** A folder of apps. [color] indexes the folder colour palette (0 = default). */
@Immutable
data class Folder(val id: String, val name: String, val color: Int = 0, val keys: List<String> = emptyList())

/**
 * Something on a grid page: [ref] at cell ([x], [y]) of grid page [page] (0 is the first, home
 * page 3), [spanX] by [spanY] cells.
 */
@Immutable
data class GridItem(
    val id: String,
    val ref: String,
    val x: Int,
    val y: Int,
    val spanX: Int = 1,
    val spanY: Int = 1,
    val page: Int = 0,
) {
    /** Whether this item takes any of the cells ([ox], [oy]) to ([ox] + [ow], [oy] + [oh]) of its own page. */
    fun overlaps(ox: Int, oy: Int, ow: Int, oh: Int): Boolean =
        x < ox + ow && ox < x + spanX && y < oy + oh && oy < y + spanY
}

enum class DrawerSort { CUSTOM, ALPHABETICAL }

/** A pinned shortcut's ref read back: shortcut [id] of [packageName] in the profile [userSerial]. */
@Immutable
data class ShortcutRef(val packageName: String, val id: String, val userSerial: Long)

/** Helpers for the string refs used in [HomeLayout]. */
object Refs {
    private const val FOLDER = "folder:"
    private const val WIDGET = "widget:"
    private const val SHORTCUT = "shortcut:"

    fun isFolder(ref: String) = ref.startsWith(FOLDER)
    fun isWidget(ref: String) = ref.startsWith(WIDGET)

    /** A shortcut another app pinned ("Add to Home screen"). It lives on the grid pages only. */
    fun isShortcut(ref: String) = ref.startsWith(SHORTCUT)
    fun isApp(ref: String) = !isFolder(ref) && !isWidget(ref) && !isShortcut(ref)

    fun newFolderId() = FOLDER + UUID.randomUUID().toString().take(8)
    fun newItemId() = "item:" + UUID.randomUUID().toString().take(8)

    fun widget(appWidgetId: Int) = "$WIDGET$appWidgetId"
    fun widgetId(ref: String): Int? = if (isWidget(ref)) ref.removePrefix(WIDGET).toIntOrNull() else null

    /**
     * The ref of [packageName]'s pinned shortcut [id] in the profile [userSerial]:
     * "shortcut:<package>/<id>#<userSerial>". Package names have no '/' or '#' and the serial is
     * what follows the last '#', so any id (which may hold both) reads back with [shortcutOf].
     */
    fun shortcut(packageName: String, id: String, userSerial: Long) = "$SHORTCUT$packageName/$id#$userSerial"

    fun shortcut(ref: ShortcutRef) = shortcut(ref.packageName, ref.id, ref.userSerial)

    /** What [shortcut] wrote, or null when [ref] isn't a shortcut ref or can't be read. */
    fun shortcutOf(ref: String): ShortcutRef? {
        if (!isShortcut(ref)) return null
        val body = ref.substring(SHORTCUT.length)
        val slash = body.indexOf('/')
        val hash = body.lastIndexOf('#')
        if (slash <= 0 || hash <= slash + 1) return null
        val serial = body.substring(hash + 1).toLongOrNull() ?: return null
        return ShortcutRef(body.substring(0, slash), body.substring(slash + 1, hash), serial)
    }
}

/** Grid placement maths for one grid page: callers pass that page's items. */
object GridMath {
    /** Top-left cell of the first free [spanX] x [spanY] area, row by row, or null if the grid is full. */
    fun firstFree(items: List<GridItem>, columns: Int, rows: Int, spanX: Int, spanY: Int): Pair<Int, Int>? {
        val w = spanX.coerceIn(1, columns)
        val h = spanY.coerceIn(1, rows)
        for (y in 0..rows - h) {
            for (x in 0..columns - w) {
                if (items.none { it.overlaps(x, y, w, h) }) return x to y
            }
        }
        return null
    }

    fun isFree(items: List<GridItem>, columns: Int, rows: Int, x: Int, y: Int, spanX: Int, spanY: Int, ignoreId: String? = null): Boolean =
        x >= 0 && y >= 0 && x + spanX <= columns && y + spanY <= rows &&
            items.none { it.id != ignoreId && it.overlaps(x, y, spanX, spanY) }
}

/**
 * Saves [HomeLayout] as JSON in SharedPreferences. Changes show in [state] at once; the disk
 * writes run on [StoreWriter]'s thread, in the order of the changes.
 */
class LayoutStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<HomeLayout> = _state.asStateFlow()

    /** Keeps the order of [state]'s changes and of their writes the same, from any thread. */
    private val lock = Any()

    fun update(transform: (HomeLayout) -> HomeLayout) {
        synchronized(lock) {
            val old = _state.value
            val new = transform(old)
            if (new == old) return
            _state.value = new
            // The layout as it is now (immutable): it's encoded on the writer's thread.
            StoreWriter.write { commit(prefs.edit().putString(KEY, encode(new).toString())) }
        }
    }

    /**
     * Sets [layout] and queues one write of it together with [journal] (the ring changes of the
     * same move): both reach the disk at once, before any write queued after this one. See [MoveJournal].
     */
    fun replaceWithJournal(layout: HomeLayout, journal: String) {
        synchronized(lock) {
            _state.value = layout
            StoreWriter.write { commit(prefs.edit().putString(KEY, encode(layout).toString()).putString(JOURNAL, journal)) }
        }
    }

    /** Ring changes saved by [replaceWithJournal] that the rings file may not have yet (read from disk). */
    fun journal(): String? {
        StoreWriter.flush()
        return prefs.getString(JOURNAL, null)
    }

    /** Queues taking the journal away, once the rings file has its changes (a write queued before this). */
    fun clearJournal() {
        StoreWriter.write { commit(prefs.edit().remove(JOURNAL)) }
    }

    /** On the writer's thread: on disk before the next write starts, so the files change in order. */
    private fun commit(editor: SharedPreferences.Editor) {
        if (!editor.commit()) Log.w(TAG, "Couldn't save layout")
    }

    /**
     * The saved layout. What can't be read (a bad folder or widget page item, or the whole text)
     * is skipped instead of starting from scratch: the rest is kept, the saved text is copied to
     * [BACKUP_KEY] first, first-run defaults aren't filled in over it ([HomeLayout.initialized])
     * and [HomeLayout.loadFailed] is set. No saved layout at all (a fresh install) starts empty.
     */
    private fun load(): HomeLayout {
        StoreWriter.flush() // what an earlier store of this file still had to write
        val raw = prefs.getString(KEY, null) ?: return HomeLayout()
        val problems = ArrayList<String>()
        val layout = try {
            decode(JSONObject(raw), problems)
        } catch (e: Exception) {
            problems += "unreadable: $e"
            HomeLayout()
        }
        if (problems.isEmpty()) return layout
        Log.w(TAG, "Couldn't read all of the saved layout (copied to $BACKUP_KEY): ${problems.joinToString("; ")}")
        // The first copy is kept: it's the one with the most in it.
        if (!prefs.contains(BACKUP_KEY)) StoreWriter.write { commit(prefs.edit().putString(BACKUP_KEY, raw)) }
        return layout.copy(initialized = true, loadFailed = true)
    }

    companion object {
        /** The SharedPreferences file and keys (tests write broken layouts with them). */
        internal const val PREFS = "layout"
        internal const val KEY = "layout.v1"
        internal const val BACKUP_KEY = "layout.v1.bad"

        /**
         * Version of the saved JSON; a layout saved without one is version 1. Version 2 added each
         * grid item's page; items saved without one are on the first grid page.
         */
        internal const val VERSION = 2

        private const val TAG = "LayoutStore"
        private const val JOURNAL = "layout.v1.ringJournal"

        private fun encode(l: HomeLayout) = JSONObject().apply {
            put("version", VERSION)
            put("initialized", l.initialized)
            put("dock", JSONArray().apply { l.dock.forEach { put(it ?: JSONObject.NULL) } })
            put("folders", JSONArray().apply {
                l.folders.values.forEach { f ->
                    put(JSONObject().apply {
                        put("id", f.id)
                        put("name", f.name)
                        put("color", f.color)
                        put("keys", JSONArray(f.keys))
                    })
                }
            })
            put("drawerOrder", JSONArray(l.drawerOrder))
            put("drawerSort", l.drawerSort.name)
            put("grid", JSONArray().apply {
                l.gridItems.forEach { g ->
                    put(JSONObject().apply {
                        put("id", g.id)
                        put("ref", g.ref)
                        put("x", g.x)
                        put("y", g.y)
                        put("w", g.spanX)
                        put("h", g.spanY)
                        put("page", g.page)
                    })
                }
            })
            l.slotWidgetId?.let { put("slotWidget", it) }
        }

        /**
         * Reads [encode]'s JSON entry by entry: a folder or widget page item that can't be read is
         * skipped, and every problem is noted in [problems]. A newer version's layout is read as
         * far as this version understands it, and noted too.
         */
        private fun decode(o: JSONObject, problems: MutableList<String>): HomeLayout {
            val version = o.optInt("version", 1)
            if (version > VERSION) problems += "saved by a newer version ($version)"
            val dock = read(problems, "dock", List(HomeLayout.DOCK_SLOTS) { null }) {
                o.array("dock")?.let { a -> List(HomeLayout.DOCK_SLOTS) { i -> if (i < a.length() && !a.isNull(i)) a.getString(i) else null } }
            }
            val folders = o.each(problems, "folders") { f ->
                Folder(f.getString("id"), f.optString("name"), f.optInt("color"), f.array("keys")?.strings().orEmpty())
            }.associateBy { it.id }
            val grid = o.each(problems, "grid") { g ->
                GridItem(
                    g.getString("id"), g.getString("ref"), g.getInt("x"), g.getInt("y"), g.optInt("w", 1), g.optInt("h", 1),
                    page = g.optInt("page", 0).coerceAtLeast(0),
                )
            }
            return HomeLayout(
                initialized = o.optBoolean("initialized"),
                dock = dock,
                folders = folders,
                drawerOrder = read(problems, "drawerOrder", emptyList()) { o.array("drawerOrder")?.strings() },
                drawerSort = runCatching { DrawerSort.valueOf(o.optString("drawerSort")) }.getOrDefault(DrawerSort.CUSTOM),
                gridItems = grid,
                slotWidgetId = read(problems, "slotWidget", null) { if (o.has("slotWidget")) o.getInt("slotWidget") else null },
            )
        }

        /** [block]'s value ([fallback] when it's null), or [fallback] noted in [problems] when it can't be read. */
        private fun <T> read(problems: MutableList<String>, what: String, fallback: T, block: () -> T?): T = try {
            block() ?: fallback
        } catch (e: JSONException) {
            problems += "$what: ${e.message}"
            fallback
        }

        /** The array [name], or null when it's missing; anything else there can't be read. */
        private fun JSONObject.array(name: String): JSONArray? = if (isNull(name)) null else getJSONArray(name)

        /** Each object of the array [name], read by [block]; one that can't be read is skipped and noted. */
        private fun <T : Any> JSONObject.each(problems: MutableList<String>, name: String, block: (JSONObject) -> T): List<T> {
            val items = read<JSONArray?>(problems, name, null) { array(name) } ?: return emptyList()
            return (0 until items.length()).mapNotNull { i ->
                read<T?>(problems, "$name[$i]", null) { block(items.getJSONObject(i)) }
            }
        }

        private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
    }
}
