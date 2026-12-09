package com.homebase.launcher

import org.robolectric.RuntimeEnvironment
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.GridMath
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.Refs
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.ui.DrawerItem
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.drawer.ProfileTabs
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

    /**
     * With work apps on the phone (Personal and Work tabs), a work app saved in one of the Apps
     * screen's folders (which are on the Personal tab) shows loose on the Work tab, not in the
     * folder; its key stays saved there. A Home folder still shows its work app. Without the tabs
     * the same layout shows it in the Apps screen's folder, as before.
     */
    @Test
    fun workAppInAnAppsScreenFolder_showsLooseOnTheWorkTab() {
        val work = Fixtures.fakeApps("W", 2, hueOffset = 300f).map { it.copy(isWork = true) }
        val drawerFolder = Fixtures.folder.copy(keys = Fixtures.folder.keys + work[0].key)
        val homeFolder = Folder("folder:home", "Social", keys = listOf(Fixtures.others[10].key, work[1].key))
        val base = Fixtures.layout(gridItems = listOf(GridItem("item:home", homeFolder.id, 0, 0)))
        val layout = base.copy(folders = mapOf(drawerFolder.id to drawerFolder, homeFolder.id to homeFolder))
        val model = buildHomeModel((Fixtures.allApps + work).sortedBy { it.label }, emptyMap(), layout, HomeSettings(), emptyMap())

        val tools = model.folders.getValue(drawerFolder.id)
        assertEquals(Fixtures.others.take(5).map { it.key }, tools.apps.map { it.key })
        assertEquals(drawerFolder.keys, tools.folder.keys)
        assertEquals(drawerFolder, model.layout.folders[drawerFolder.id])
        val workTab = ProfileTabs.items(model.drawer, work = true)
        assertEquals(work.map { it.key }, workTab.map { it.id })
        val personalTab = ProfileTabs.items(model.drawer, work = false)
        assertEquals(drawerFolder.id, personalTab.first().id)
        assertTrue(personalTab.none { it.id == work[0].key })
        assertEquals(listOf(Fixtures.others[10].key, work[1].key), model.folders.getValue(homeFolder.id).apps.map { it.key })
        assertEquals(work[1].key, (model.grid.single().content as GridContent.FolderContent).folder.apps[1].key)

        // No work profile (the same apps, none of them work apps): no tabs, the folder shows it.
        val personal = (Fixtures.allApps + work.map { it.copy(isWork = false) }).sortedBy { it.label }
        val noTabs = buildHomeModel(personal, emptyMap(), layout, HomeSettings(), emptyMap())
        assertEquals(drawerFolder.keys, noTabs.folders.getValue(drawerFolder.id).apps.map { it.key })
        assertTrue(noTabs.drawer.none { it.id == work[0].key })
    }

    /** A work app alone in an Apps-screen folder leaves it empty there: the folder doesn't show. */
    @Test
    fun appsScreenFolderOfWorkAppsOnly_doesNotShow() {
        val work = Fixtures.fakeApps("W", 2, hueOffset = 300f).map { it.copy(isWork = true) }
        val folder = Folder("folder:work", "Office", keys = work.map { it.key })
        val layout = Fixtures.layout().let { it.copy(folders = it.folders + (folder.id to folder), drawerOrder = it.drawerOrder + folder.id) }
        val model = buildHomeModel((Fixtures.allApps + work).sortedBy { it.label }, emptyMap(), layout, HomeSettings(), emptyMap())
        assertTrue(model.drawer.none { it.id == folder.id })
        assertEquals(work.map { it.key }, ProfileTabs.items(model.drawer, work = true).map { it.id })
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
