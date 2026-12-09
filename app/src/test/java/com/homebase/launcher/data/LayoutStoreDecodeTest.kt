package com.homebase.launcher.data

import android.content.Context
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.testing.Fixtures
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Reading the saved layout back: everything that can be read is kept, a bad entry is skipped on
 * its own, and a layout that can't be read at all is backed up instead of being replaced by
 * first-run defaults.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class LayoutStoreDecodeTest {

    private val context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences(LayoutStore.PREFS, Context.MODE_PRIVATE)

    private val work = Folder("folder:work", "Work", color = 2, keys = listOf("com.example.mail/.Main#0", "com.example.docs/.Main#0"))
    private val games = Folder("folder:games", "Games", keys = listOf("com.example.chess/.Main#0", "com.example.go/.Main#0"))
    private val saved = HomeLayout(
        initialized = true,
        dock = listOf("com.example.phone/.Main#0", null, "com.example.camera/.Main#0", null),
        folders = mapOf(work.id to work, games.id to games),
        drawerOrder = listOf(work.id, "com.example.maps/.Main#0", "com.example.notes/.Main#0"),
        drawerSort = DrawerSort.CUSTOM,
        gridItems = listOf(
            GridItem("item:clock", Refs.widget(7), 0, 0, 4, 2),
            GridItem("item:games", games.id, 0, 2),
            GridItem("item:notes", "com.example.notes/.Main#0", 1, 2),
            GridItem("item:weather", Refs.widget(8), 0, 3, 2, 2),
        ),
        slotWidgetId = 9,
    )

    /** Saves [saved] the way the app does, then changes the saved text with [edit]; returns that text. */
    private fun saveThenEdit(edit: (JSONObject) -> Unit = {}): String {
        LayoutStore(context).update { saved }
        StoreWriter.flush() // saved in the background
        val json = JSONObject(prefs.getString(LayoutStore.KEY, null)!!)
        edit(json)
        return json.toString().also { prefs.edit().putString(LayoutStore.KEY, it).commit() }
    }

    /** A fresh store's layout, once the backup it may have queued is written. */
    private fun readBack(): HomeLayout = LayoutStore(context).state.value.also { StoreWriter.flush() }

    @Test
    fun aGoodLayout_isReadBackWhole_withItsVersion_andNoBackup() {
        val raw = saveThenEdit()
        assertEquals(LayoutStore.VERSION, JSONObject(raw).getInt("version"))
        val read = readBack()
        assertEquals(saved, read)
        assertFalse(read.loadFailed)
        assertFalse(prefs.contains(LayoutStore.BACKUP_KEY))
    }

    @Test
    fun aLayoutSavedWithoutAVersion_readsAsVersion1() {
        saveThenEdit { it.remove("version") }
        assertEquals(saved, readBack())
        assertFalse(prefs.contains(LayoutStore.BACKUP_KEY))
    }

    @Test
    fun oneBadWidgetPageItem_isSkipped_andEverythingElseKept() {
        val raw = saveThenEdit { it.getJSONArray("grid").getJSONObject(1).remove("ref") }
        val read = readBack()
        assertEquals(saved.gridItems - saved.gridItems[1], read.gridItems)
        assertEquals(saved.dock, read.dock)
        assertEquals(saved.folders, read.folders)
        assertEquals(saved.drawerOrder, read.drawerOrder)
        assertEquals(saved.slotWidgetId, read.slotWidgetId)
        assertTrue(read.initialized)
        // The saved text is kept as it was, and widget ids aren't freed this time round.
        assertTrue(read.loadFailed)
        assertEquals(raw, prefs.getString(LayoutStore.BACKUP_KEY, null))
    }

    @Test
    fun entriesOfTheWrongKind_areSkippedOneByOne() {
        saveThenEdit { o ->
            o.getJSONArray("grid").put("not an item")
            o.getJSONArray("grid").getJSONObject(3).put("x", "left")
            o.getJSONArray("folders").getJSONObject(0).remove("id")
        }
        val read = readBack()
        assertEquals(saved.gridItems.take(3), read.gridItems)
        assertEquals(mapOf(games.id to games), read.folders)
        assertEquals(saved.drawerOrder, read.drawerOrder)
        assertTrue(read.loadFailed)
    }

    @Test
    fun anUnreadableLayout_isBackedUp_andNeverReplacedByFirstRunDefaults() {
        val raw = saveThenEdit().dropLast(40) // cut off mid-write
        prefs.edit().putString(LayoutStore.KEY, raw).commit()
        val store = LayoutStore(context)
        val read = store.state.value
        assertEquals(HomeLayout(initialized = true, loadFailed = true), read)
        StoreWriter.flush()
        assertEquals(raw, prefs.getString(LayoutStore.BACKUP_KEY, null))

        // HomeViewModel's first-run step leaves it alone, so nothing is written over the saved text.
        store.update { LayoutOps.seedLayout(it, Fixtures.allApps) }
        assertSame(read, store.state.value)
        StoreWriter.flush()
        assertEquals(raw, prefs.getString(LayoutStore.KEY, null))

        // Still unreadable next time: the first backup is the one kept.
        prefs.edit().putString(LayoutStore.KEY, "{").commit()
        assertTrue(readBack().loadFailed)
        assertEquals(raw, prefs.getString(LayoutStore.BACKUP_KEY, null))
    }

    @Test
    fun loadFailed_isNeverSaved() {
        saveThenEdit { it.getJSONArray("grid").getJSONObject(0).remove("id") }
        val store = LayoutStore(context)
        assertTrue(store.state.value.loadFailed)
        store.update { it.copy(drawerSort = DrawerSort.ALPHABETICAL) }
        StoreWriter.flush()
        assertFalse(JSONObject(prefs.getString(LayoutStore.KEY, null)!!).has("loadFailed"))
        val next = readBack()
        assertFalse(next.loadFailed)
        assertEquals(DrawerSort.ALPHABETICAL, next.drawerSort)
        assertEquals(saved.gridItems.drop(1), next.gridItems)
    }

    @Test
    fun aLayoutFromANewerVersion_isReadAsFarAsItCanBe_andBackedUp() {
        val raw = saveThenEdit { it.put("version", LayoutStore.VERSION + 1) }
        val read = readBack()
        assertEquals(saved.copy(loadFailed = true), read)
        assertEquals(raw, prefs.getString(LayoutStore.BACKUP_KEY, null))
    }

    @Test
    fun noSavedLayout_startsEmpty_forTheFirstRun() {
        val read = readBack()
        assertEquals(HomeLayout(), read)
        assertFalse(read.initialized)
        assertNull(prefs.getString(LayoutStore.BACKUP_KEY, null))
    }
}
