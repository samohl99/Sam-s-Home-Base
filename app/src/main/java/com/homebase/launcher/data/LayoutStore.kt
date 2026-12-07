package com.homebase.launcher.data

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything placed on the home screen outside the rings: the dock, folders, the app drawer's
 * custom order, the widget page's grid (page 3) and page 1's widget slot.
 *
 * Items are referred to by "refs": an app key ("pkg/.Activity#userSerial"), a folder id
 * ("folder:…") or a widget ("widget:<appWidgetId>"). See [Refs].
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
    /** Apps, folders and widgets on the widget page (page 3). */
    val gridItems: List<GridItem> = emptyList(),
    /** The widget in page 1's slot above the ring, if any. */
    val slotWidgetId: Int? = null,
) {
    /** Folders that live in the app drawer (their apps don't show on their own there). */
    val drawerFolderIds: Set<String> get() = drawerOrder.filterTo(HashSet()) { Refs.isFolder(it) }

    companion object {
        const val DOCK_SLOTS = 4
    }
}

/** A folder of apps. [color] indexes the folder colour palette (0 = default). */
@Immutable
data class Folder(val id: String, val name: String, val color: Int = 0, val keys: List<String> = emptyList())

/** Something on the widget page's grid: [ref] at cell ([x], [y]), [spanX] by [spanY] cells. */
@Immutable
data class GridItem(val id: String, val ref: String, val x: Int, val y: Int, val spanX: Int = 1, val spanY: Int = 1) {
    fun overlaps(ox: Int, oy: Int, ow: Int, oh: Int): Boolean =
        x < ox + ow && ox < x + spanX && y < oy + oh && oy < y + spanY
}

enum class DrawerSort { CUSTOM, ALPHABETICAL }

/** Helpers for the string refs used in [HomeLayout]. */
object Refs {
    private const val FOLDER = "folder:"
    private const val WIDGET = "widget:"

    fun isFolder(ref: String) = ref.startsWith(FOLDER)
    fun isWidget(ref: String) = ref.startsWith(WIDGET)
    fun isApp(ref: String) = !isFolder(ref) && !isWidget(ref)

    fun newFolderId() = FOLDER + UUID.randomUUID().toString().take(8)
    fun newItemId() = "item:" + UUID.randomUUID().toString().take(8)

    fun widget(appWidgetId: Int) = "$WIDGET$appWidgetId"
    fun widgetId(ref: String): Int? = if (isWidget(ref)) ref.removePrefix(WIDGET).toIntOrNull() else null
}

/** Grid placement maths for the widget page. */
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

/** Saves [HomeLayout] as JSON in SharedPreferences. */
class LayoutStore(context: Context) {

    private val prefs = context.getSharedPreferences("layout", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<HomeLayout> = _state.asStateFlow()

    fun update(transform: (HomeLayout) -> HomeLayout) {
        var changed: HomeLayout? = null
        _state.update { old -> transform(old).also { changed = if (it != old) it else null } }
        changed?.let { save(it) }
    }

    private fun save(layout: HomeLayout) {
        prefs.edit { putString(KEY, encode(layout).toString()) }
    }

    /**
     * Sets [layout] and saves it together with [journal] (the ring changes of the same move) in
     * one write that reaches the disk before this returns. See [MoveJournal].
     */
    fun replaceWithJournal(layout: HomeLayout, journal: String) {
        _state.value = layout
        val saved = prefs.edit().putString(KEY, encode(layout).toString()).putString(JOURNAL, journal).commit()
        if (!saved) Log.w(TAG, "Couldn't save layout")
    }

    /** Ring changes saved by [replaceWithJournal] that the rings file may not have yet. */
    fun journal(): String? = prefs.getString(JOURNAL, null)

    fun clearJournal() {
        prefs.edit { remove(JOURNAL) }
    }

    private fun load(): HomeLayout {
        val raw = prefs.getString(KEY, null) ?: return HomeLayout()
        return try {
            decode(JSONObject(raw))
        } catch (e: Exception) {
            Log.w(TAG, "Unreadable layout; starting fresh", e)
            HomeLayout()
        }
    }

    private companion object {
        const val TAG = "LayoutStore"
        const val KEY = "layout.v1"
        const val JOURNAL = "layout.v1.ringJournal"

        fun encode(l: HomeLayout) = JSONObject().apply {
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
                    })
                }
            })
            l.slotWidgetId?.let { put("slotWidget", it) }
        }

        fun decode(o: JSONObject): HomeLayout {
            val dock = o.optJSONArray("dock")?.let { a ->
                List(HomeLayout.DOCK_SLOTS) { i -> if (i < a.length() && !a.isNull(i)) a.getString(i) else null }
            } ?: List(HomeLayout.DOCK_SLOTS) { null }
            val folders = o.optJSONArray("folders")?.objects()?.map { f ->
                Folder(f.getString("id"), f.optString("name"), f.optInt("color"), f.optJSONArray("keys")?.strings().orEmpty())
            }.orEmpty().associateBy { it.id }
            val grid = o.optJSONArray("grid")?.objects()?.map { g ->
                GridItem(g.getString("id"), g.getString("ref"), g.getInt("x"), g.getInt("y"), g.optInt("w", 1), g.optInt("h", 1))
            }.orEmpty()
            return HomeLayout(
                initialized = o.optBoolean("initialized"),
                dock = dock,
                folders = folders,
                drawerOrder = o.optJSONArray("drawerOrder")?.strings().orEmpty(),
                drawerSort = runCatching { DrawerSort.valueOf(o.optString("drawerSort")) }.getOrDefault(DrawerSort.CUSTOM),
                gridItems = grid,
                slotWidgetId = if (o.has("slotWidget")) o.getInt("slotWidget") else null,
            )
        }

        fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
        fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
    }
}
