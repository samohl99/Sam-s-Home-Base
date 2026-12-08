package com.homebase.launcher.data

import android.content.Context
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Grid items' pages on disk: saved with each item, and older layouts (without) on the first grid page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LayoutStorePagesTest {

    private val context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences(LayoutStore.PREFS, Context.MODE_PRIVATE)

    private val twoPages = HomeLayout(
        initialized = true,
        gridItems = listOf(
            GridItem("item:clock", Refs.widget(7), 0, 0, 4, 2),
            GridItem("item:notes", "com.example.notes/.Main#0", 1, 2),
            GridItem("item:maps", "com.example.maps/.Main#0", 3, 5, page = 1),
            GridItem("item:weather", Refs.widget(8), 0, 0, 2, 2, page = 1),
        ),
    )

    @Test
    fun pagesAreSaved_andReadBack() {
        LayoutStore(context).update { twoPages }
        StoreWriter.flush() // saved in the background
        val json = JSONObject(prefs.getString(LayoutStore.KEY, null)!!)
        assertEquals(2, json.getInt("version"))
        assertEquals(1, json.getJSONArray("grid").getJSONObject(2).getInt("page"))

        val read = LayoutStore(context).state.value
        assertEquals(twoPages, read)
        assertEquals(2, read.gridPageCount)
        assertEquals(listOf("item:maps", "item:weather"), read.gridItemsOn(1).map { it.id })
    }

    @Test
    fun anOlderLayoutWithoutPages_isAllOnTheFirstGridPage() {
        // As version 1 saved it: no version, no pages.
        val old = """
            {"initialized":true,"dock":[null,null,null,null],"folders":[],"drawerOrder":[],"drawerSort":"CUSTOM",
             "grid":[{"id":"item:clock","ref":"widget:7","x":0,"y":0,"w":4,"h":2},
                     {"id":"item:notes","ref":"com.example.notes/.Main#0","x":1,"y":2}]}
        """.trimIndent()
        prefs.edit().putString(LayoutStore.KEY, old).commit()

        val read = LayoutStore(context).state.value
        assertFalse(read.loadFailed)
        assertEquals(listOf(0, 0), read.gridItems.map { it.page })
        assertEquals(1, read.gridPageCount)
        assertEquals(GridItem("item:notes", "com.example.notes/.Main#0", 1, 2), read.gridItems[1])
    }

    @Test
    fun aNegativePage_readsAsTheFirst() {
        LayoutStore(context).update { twoPages }
        StoreWriter.flush() // saved in the background
        val json = JSONObject(prefs.getString(LayoutStore.KEY, null)!!)
        json.getJSONArray("grid").getJSONObject(2).put("page", -3)
        prefs.edit().putString(LayoutStore.KEY, json.toString()).commit()
        assertEquals(0, LayoutStore(context).state.value.gridItems[2].page)
    }
}
