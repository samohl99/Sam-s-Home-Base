package com.homebase.launcher

import org.robolectric.RuntimeEnvironment
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.GridMath
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.Refs
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.ui.DrawerItem
import com.homebase.launcher.ui.GridContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeModelTest {

    @Test
    fun customDrawer_folderFirst_membersHidden_newAppsAppended() {
        val model = Fixtures.model()
        val first = model.drawer.first()
        assertTrue(first is DrawerItem.FolderItem)
        val inFolder = Fixtures.folder.keys.toSet()
        assertTrue(model.drawer.none { it is DrawerItem.App && it.app.key in inFolder })
        // Every other app shows exactly once.
        val shown = model.drawer.filterIsInstance<DrawerItem.App>().map { it.app.key }
        assertEquals(Fixtures.allApps.size - inFolder.size, shown.size)
        assertEquals(shown.size, shown.toSet().size)
    }

    @Test
    fun alphabeticalDrawer_sortsFoldersWithApps() {
        val model = Fixtures.model(layout = Fixtures.layout(drawerSort = DrawerSort.ALPHABETICAL))
        val labels = model.drawer.map { it.label }
        assertEquals(labels.sortedWith(java.text.Collator.getInstance()), labels)
    }

    @Test
    fun hiddenApps_leaveRingsDockAndDrawer() {
        val hidden = setOf(Fixtures.ringA[0].key, Fixtures.dockApps[0].key)
        val model = Fixtures.model(settings = HomeSettings(hiddenApps = hidden))
        assertTrue(model.pages[0].apps.none { it.key in hidden })
        assertNull(model.dock[0])
        assertTrue(model.drawer.none { it.id in hidden })
        assertEquals(Fixtures.allApps.size, model.apps.size) // still listed for settings
    }

    @Test
    fun gridResolvesContent_andSkipsMissingApps() {
        val items = listOf(
            GridItem("1", Fixtures.others[10].key, 0, 0),
            GridItem("2", "gone.app/.Main#0", 1, 0),
            GridItem("3", Refs.widget(42), 0, 1, 4, 2),
            GridItem("4", Fixtures.folder.id, 2, 0),
        )
        val model = Fixtures.model(layout = Fixtures.layout(gridItems = items))
        assertEquals(listOf("1", "3", "4"), model.grid.map { it.item.id })
        assertTrue(model.grid[1].content is GridContent.Widget)
        assertTrue(model.grid[2].content is GridContent.FolderContent)
    }

    @Test
    fun gridMath_findsFirstFreeArea() {
        val items = listOf(GridItem("a", "x", 0, 0, 4, 2), GridItem("b", "y", 0, 2))
        assertEquals(1 to 2, GridMath.firstFree(items, 4, 6, 1, 1))
        assertEquals(0 to 3, GridMath.firstFree(items, 4, 6, 4, 2))
        assertNull(GridMath.firstFree(items, 4, 3, 2, 2))
        assertFalse(GridMath.isFree(items, 4, 6, 3, 1, 1, 1))
        assertTrue(GridMath.isFree(items, 4, 6, 0, 0, 4, 2, ignoreId = "a"))
    }

    @Test
    fun layoutStore_roundTripsThroughPreferences() {
        val context = RuntimeEnvironment.getApplication()
        val layout = Fixtures.layout(gridItems = listOf(GridItem("1", Refs.widget(7), 0, 0, 4, 2)))
        LayoutStore(context).update { layout.copy(slotWidgetId = 9, dock = listOf("a", null, "c", null)) }
        val reloaded = LayoutStore(context).state.value
        assertEquals(layout.copy(slotWidgetId = 9, dock = listOf("a", null, "c", null)), reloaded)
    }
}
