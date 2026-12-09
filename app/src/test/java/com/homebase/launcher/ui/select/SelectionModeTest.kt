package com.homebase.launcher.ui.select

import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.CreatedFolder
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.SelectSurface
import com.homebase.launcher.ui.SelectedItem
import com.homebase.launcher.ui.Selection
import com.homebase.launcher.ui.drawer.ProfileTabs
import com.homebase.launcher.ui.popup.FakeHomeActions
import com.homebase.launcher.ui.popup.HomeHarness
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * One UI's in-place selection mode ("Select" in an app's menu): check circles on the icons where
 * they are (rings, dock, grid pages, Apps screen, an open folder), a tap ticks instead of opening,
 * the bar at the top with the count and the screen's actions, and Back or Home to leave it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class SelectionModeTest {

    @get:Rule
    val compose = createComposeRule()

    private val a = Fixtures.ringA
    private val c = Fixtures.others
    private val d = Fixtures.dockApps

    /** Grid page 0 (home page 3): C12 and C13 on their own, and a folder of C15 to C18. */
    private val gridFolder = Folder("folder:grid", "Social", keys = c.drop(14).take(4).map { it.key })
    private val gridItems = listOf(
        GridItem("item:c12", c[11].key, 0, 0),
        GridItem("item:c13", c[12].key, 1, 0),
        GridItem("item:folder", gridFolder.id, 2, 0),
    )

    private fun homeWithGrid(settings: HomeSettings = HomeSettings()): FakeHomeActions {
        val base = Fixtures.layout(gridItems = gridItems)
        return FakeHomeActions(layout = base.copy(folders = base.folders + (gridFolder.id to gridFolder)), settings = settings, ring1 = a.take(9))
    }

    /** A9 and A10 only on the Apps screen (its first page), not on Home too. */
    private fun appsOnly() = FakeHomeActions(ring1 = a.take(8))

    private fun HomeHarness.longPress(label: String) {
        compose.onNodeWithContentDescription(label).performTouchInput { longClick(center) }
        compose.waitForIdle()
    }

    /** The app menu's "Select" ("Seleccionar" in Spanish) on [label]. */
    private fun HomeHarness.select(label: String) {
        longPress(label)
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.popup_select)).performClick()
        compose.waitForIdle()
    }

    private fun tap(label: String) {
        compose.onNodeWithContentDescription(label).performClick()
        compose.waitForIdle()
    }

    private fun HomeHarness.toPage(page: Int) {
        runOnUi { scope.launch { pagerState.scrollToPage(page) } }
    }

    /** No check circle: an ordinary button again. */
    private val notSelectable = SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState)

    @Test
    fun selectOnARingApp_entersSelectionModeInPlace_withItTicked() {
        val actions = homeWithGrid()
        val h = HomeHarness(compose, actions).apply { show() }
        h.select("A1")

        val selection = h.ui.selection!!
        assertEquals(SelectSurface.HOME, selection.surface)
        assertEquals(listOf(SelectedItem(a[0].key, ItemSource.Ring(0))), selection.items)
        assertNull(h.ui.popup)
        assertNull(h.ui.sheet)
        // Every app on Home has a check circle where it is: the ring's and the dock's.
        compose.onNodeWithContentDescription("A1").assertIsOn()
        compose.onNodeWithContentDescription("A2").assertIsOff()
        compose.onNodeWithContentDescription("D1").assertIsOff()
        compose.onNodeWithContentDescription("A1").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        compose.onNodeWithText("1 selected").assertExists()
        compose.onNodeWithText("Create folder").assertExists()
        compose.onNodeWithText("Remove").assertExists()
        compose.onAllNodesWithText("Add to Home").assertCountEquals(0)
        // Home's own gestures (Apps screen, edit mode) are off while selecting.
        assertFalse(h.ui.isHomeIdle)
        assertTrue(h.ui.isSelectingHome)
        compose.onRoot().saveAs("select_1_home")
    }

    @Test
    fun tap_ticksAndUnticks_insteadOfOpening_onRingsAndDock() {
        val actions = homeWithGrid()
        val h = HomeHarness(compose, actions).apply { show() }
        h.select("A1")

        tap("A2")
        tap("D2")
        compose.onNodeWithContentDescription("A2").assertIsOn()
        compose.onNodeWithContentDescription("D2").assertIsOn()
        compose.onNodeWithText("3 selected").assertExists()
        assertEquals(
            listOf(SelectedItem(a[0].key, ItemSource.Ring(0)), SelectedItem(a[1].key, ItemSource.Ring(0)), SelectedItem(d[1].key, ItemSource.Dock(1))),
            h.ui.selection!!.items,
        )

        tap("A1")
        compose.onNodeWithContentDescription("A1").assertIsOff()
        compose.onNodeWithText("2 selected").assertExists()
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun longPress_whileSelecting_opensNoMenu_andPicksNothingUp() {
        val actions = homeWithGrid()
        val h = HomeHarness(compose, actions).apply { show() }
        h.select("A1")
        h.longPress("A2")
        h.longPress("D3")
        assertNull(h.ui.popup)
        assertFalse(h.ui.dnd.isActive)
        assertFalse(h.ui.editMode)
        assertEquals(1, h.ui.selection!!.count)
    }

    @Test
    fun emptyWidgetSlot_opensNoPicker_whileSelecting() {
        val h = HomeHarness(compose, homeWithGrid()).apply { show() }
        h.select("A1")
        compose.onNodeWithText("Add widget").performClick()
        compose.waitForIdle()
        assertNull(h.ui.sheet)
        assertEquals(1, h.ui.selection?.count)

        h.runOnUi { h.ui.closeTop(h.scope) }
        compose.onNodeWithText("Add widget").performClick()
        compose.waitForIdle()
        assertTrue(h.ui.sheet != null)
    }

    @Test
    fun createFolder_onHome_makesItOnTheGrid_opensIt_andTurnsToItsPage() {
        val actions = homeWithGrid()
        val h = HomeHarness(compose, actions).apply { show() }
        h.select("A1")
        val anchor = h.ui.selection!!.anchor
        tap("D1")
        compose.onNodeWithText("Create folder").performClick()
        compose.waitForIdle()

        assertTrue("folderCreateFromSelection:Folder:${a[0].key},${d[0].key}:${ItemSource.Ring(0)}" in actions.calls)
        assertNull(h.ui.selection)
        val item = actions.layout.gridItems.single { it.ref == FakeHomeActions.NEW_FOLDER }
        assertEquals(FolderRequest(FakeHomeActions.NEW_FOLDER, anchor, ItemSource.Grid(item.id)), h.ui.folder)
        compose.onNodeWithContentDescription("Folder name").assertExists()
        // The pages turned to where the folder went, so it's there when the folder closes.
        assertEquals(HomePages.pagerPageOf(item.page), h.pagerState.currentPage)
    }

    @Test
    fun createFolder_withNoRoom_saysSo_andEndsSelection() {
        // Whether Home has room is LayoutOps' business; here Home refuses the folder.
        val refusing = object : RecordingActions() {
            override fun folderCreateFromSelection(name: String, keys: List<String>, source: ItemSource): CreatedFolder? {
                calls += "folderCreateFromSelection:$name:${keys.joinToString(",")}:$source"
                return null
            }
        }
        val ui = HomeUiState().apply {
            startSelection(SelectSurface.HOME, a[0].key, ItemSource.Ring(0))
            selection!!.toggle(d[0].key, ItemSource.Dock(0))
        }
        compose.setContent { SelectionLayer(Fixtures.model(), ui, refusing, rememberPagerState { 3 }) }
        compose.onNodeWithText("2 selected").assertExists()
        compose.onNodeWithText("Create folder").performClick()
        compose.waitForIdle()

        assertEquals(listOf("folderCreateFromSelection:Folder:${a[0].key},${d[0].key}:${ItemSource.Ring(0)}"), refusing.calls)
        assertEquals("No space on the Home screen", ShadowToast.getTextOfLatestToast())
        assertNull(ui.selection)
        assertNull(ui.folder)
    }

    @Test
    fun remove_takesEveryTickedAppOffHome_fromWhereverItWas() {
        val actions = homeWithGrid()
        val h = HomeHarness(compose, actions).apply { show() }
        h.select("A1")
        tap("D2")
        h.toPage(2)
        tap("C12")
        // A folder still opens while selecting; its apps are ticked inside.
        tap("Social")
        assertEquals(gridFolder.id, h.ui.folder?.folderId)
        tap("C15")
        compose.onNodeWithText("4 selected").assertExists()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()

        assertNull(h.ui.selection)
        assertTrue("ringRemove:0:${a[0].key}" in actions.calls)
        assertTrue("dock:1:null" in actions.calls)
        assertTrue("gridRemove:item:c12" in actions.calls)
        assertTrue("folderRemoveApps:${gridFolder.id}:${c[14].key}" in actions.calls)
        assertEquals(gridFolder.keys.drop(1), actions.layout.folders.getValue(gridFolder.id).keys)
        assertTrue(actions.launched.isEmpty())
    }

    /**
     * Selects from C12 on page 3 and unticks it, then opens the grid folder ("Social"), ticks the
     * apps [labels] in it, and taps Remove: only those apps are ticked.
     */
    private fun HomeHarness.removeFromTheGridFolder(vararg labels: String) {
        toPage(2)
        select("C12")
        tap("C12")
        tap("Social")
        labels.forEach { tap(it) }
        assertEquals(labels.size, ui.selection!!.items.count { it.source == ItemSource.InFolder(gridFolder.id) })
        compose.onNodeWithText("${labels.size} selected").assertExists()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
    }

    @Test
    fun remove_everyAppOfAFolderTicked_takesTheFolderAway_withNoneLeftOnHome() {
        val actions = homeWithGrid()
        val h = HomeHarness(compose, actions).apply { show() }
        h.removeFromTheGridFolder("C15", "C16", "C17", "C18")

        // All four leave the folder together: none of them stays behind in its cell.
        val ticked = gridFolder.keys
        assertTrue(actions.layout.gridItems.none { it.ref in ticked || it.ref == gridFolder.id })
        assertTrue(actions.layout.folders.values.none { f -> f.keys.any { it in ticked } })
        assertFalse(gridFolder.id in actions.layout.folders)
        assertEquals(listOf("item:c12", "item:c13"), actions.layout.gridItems.map { it.id })
        assertEquals(listOf("folderRemoveApps:${gridFolder.id}:${gridFolder.keys.joinToString(",")}"), actions.calls.filter { it.startsWith("folder") })
        // The open folder closes, as it's gone.
        assertNull(h.ui.selection)
        assertNull(h.ui.folder)
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun remove_bothAppsOfATwoAppFolderTicked_takesTheFolderAway() {
        val pair = gridFolder.copy(keys = gridFolder.keys.take(2))
        val actions = homeWithGrid().apply { layout = layout.copy(folders = layout.folders + (pair.id to pair)) }
        val h = HomeHarness(compose, actions).apply { show() }
        h.removeFromTheGridFolder("C15", "C16")

        assertFalse(pair.id in actions.layout.folders)
        assertTrue(actions.layout.gridItems.none { it.ref == c[14].key || it.ref == c[15].key || it.ref == pair.id })
        assertNull(h.ui.folder)
    }

    @Test
    fun remove_allButOneAppOfAFolderTicked_leavesTheOtherInTheFoldersCell() {
        val actions = homeWithGrid()
        val h = HomeHarness(compose, actions).apply { show() }
        h.removeFromTheGridFolder("C15", "C16", "C18")

        // As in One UI, a folder left with one app becomes that app, where the folder was.
        assertFalse(gridFolder.id in actions.layout.folders)
        assertEquals(GridItem("item:folder", c[16].key, 2, 0), actions.layout.gridItems.single { it.id == "item:folder" })
        assertTrue(actions.layout.gridItems.none { it.ref == c[14].key || it.ref == c[15].key || it.ref == c[17].key })
    }

    @Test
    fun remove_leavesARingItsLastApp() {
        val actions = FakeHomeActions(ring1 = a.take(2))
        val h = HomeHarness(compose, actions).apply { show() }
        h.select("A1")
        tap("A2")
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertEquals(listOf("ringRemove:0:${a[0].key}"), actions.calls.filter { it.startsWith("ringRemove") })
    }

    @Test
    fun lockedLayout_offersNoRemove() {
        val h = HomeHarness(compose, homeWithGrid(HomeSettings(lockLayout = true))).apply { show() }
        h.select("A1")
        compose.onNodeWithText("Create folder").assertExists()
        compose.onAllNodesWithText("Remove").assertCountEquals(0)
    }

    @Test
    fun gridPageApps_areTickedInPlace() {
        val actions = homeWithGrid()
        val h = HomeHarness(compose, actions).apply { show() }
        h.toPage(2)
        h.select("C12")
        assertEquals(listOf(SelectedItem(c[11].key, ItemSource.Grid("item:c12"))), h.ui.selection!!.items)
        compose.onNodeWithContentDescription("C12").assertIsOn()
        compose.onNodeWithContentDescription("C13").assertIsOff()
        // Folders aren't ticked themselves (they open).
        compose.onNodeWithContentDescription("Social").assert(notSelectable)
        compose.onRoot().saveAs("select_3_grid_page")
    }

    @Test
    fun back_leavesSelectionMode_thenHome_too() {
        val actions = homeWithGrid()
        val h = HomeHarness(compose, actions).apply { show() }
        h.select("A1")
        tap("A2")
        h.runOnUi { assertTrue(h.ui.closeTop(h.scope)) }
        assertNull(h.ui.selection)
        compose.onAllNodesWithText("2 selected").assertCountEquals(0)
        compose.onNodeWithContentDescription("A1").assert(notSelectable)
        // Taps open apps again.
        tap("D1")
        assertEquals(listOf("D1"), actions.launched)

        h.select("A1")
        h.runOnUi { assertTrue(h.ui.closeAll(h.scope)) }
        assertNull(h.ui.selection)
    }

    @Test
    fun back_withAFolderOpen_closesTheFolderFirst() {
        val h = HomeHarness(compose, homeWithGrid()).apply { show() }
        h.toPage(2)
        h.select("C12")
        tap("Social")
        h.runOnUi { h.ui.closeTop(h.scope) }
        assertNull(h.ui.folder)
        assertEquals(1, h.ui.selection?.count)
        h.runOnUi { h.ui.closeTop(h.scope) }
        assertNull(h.ui.selection)
    }

    @Test
    fun pagesStillTurn_whileSelecting() {
        val h = HomeHarness(compose, homeWithGrid()).apply { show() }
        h.select("A1")
        // Along the dock, as on One UI (a sideways drag on a ring spins it instead).
        compose.onRoot().performTouchInput {
            val y = height - 69.dp.toPx()
            swipe(Offset(width * 0.9f, y), Offset(width * 0.1f, y), durationMillis = 200)
        }
        compose.waitForIdle()
        assertEquals(1, h.pagerState.currentPage)
        assertEquals(1, h.ui.selection?.count)
    }

    @Test
    fun appsScreen_selectsInPlace_andAddToHome_placesEveryTickedApp() {
        val actions = appsOnly()
        val h = HomeHarness(compose, actions).apply { show() }
        h.runOnUi { h.ui.drawer.open(h.scope) }
        h.select("A9")

        val selection = h.ui.selection!!
        assertEquals(SelectSurface.APPS, selection.surface)
        assertEquals(listOf(SelectedItem(a[8].key, ItemSource.Drawer)), selection.items)
        compose.onNodeWithContentDescription("A9").assertIsOn()
        compose.onNodeWithContentDescription("A10").assertIsOff()
        // Folders open rather than being ticked; no searching while selecting.
        compose.onNodeWithContentDescription("Tools").assert(notSelectable)
        compose.onAllNodesWithText("Search").assertCountEquals(0)
        compose.onAllNodesWithText("Remove").assertCountEquals(0)

        tap("A10")
        compose.onNodeWithText("2 selected").assertExists()
        compose.onRoot().saveAs("select_2_apps_screen")
        compose.onNodeWithText("Add to Home").performClick()
        compose.waitForIdle()

        assertEquals(listOf("gridAdd:${a[8].key}", "gridAdd:${a[9].key}"), actions.calls.filter { it.startsWith("gridAdd") })
        assertNull(h.ui.selection)
        assertTrue(h.ui.drawer.isOpen)
        assertNull(ShadowToast.getTextOfLatestToast())
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun appsScreen_addToHome_withNoRoom_saysSo() {
        val actions = appsOnly().apply { gridHasRoom = false }
        val h = HomeHarness(compose, actions).apply { show() }
        h.runOnUi { h.ui.drawer.open(h.scope) }
        h.select("A9")
        compose.onNodeWithText("Add to Home").performClick()
        compose.waitForIdle()
        assertEquals("No space on the Home screen", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun appsScreen_createFolder_makesItOnTheAppsScreen_andOpensIt() {
        val actions = appsOnly()
        val h = HomeHarness(compose, actions).apply { show() }
        h.runOnUi { h.ui.drawer.open(h.scope) }
        h.select("A9")
        val anchor = h.ui.selection!!.anchor
        tap("A10")
        compose.onNodeWithText("Create folder").performClick()
        compose.waitForIdle()

        assertTrue("folderCreateFromSelection:Folder:${a[8].key},${a[9].key}:${ItemSource.Drawer}" in actions.calls)
        assertEquals(FakeHomeActions.NEW_FOLDER, actions.layout.drawerOrder.last())
        assertTrue(actions.layout.gridItems.isEmpty())
        assertEquals(FolderRequest(FakeHomeActions.NEW_FOLDER, anchor, ItemSource.Drawer), h.ui.folder)
        assertTrue(h.ui.drawer.isOpen)
    }

    @Test
    fun appsScreen_selectionEnds_withTheAppsScreen() {
        val h = HomeHarness(compose, appsOnly()).apply { show() }
        h.runOnUi { h.ui.drawer.open(h.scope) }
        h.select("A9")
        h.runOnUi { h.ui.drawer.close(h.scope) }
        assertNull(h.ui.selection)
    }

    @Test
    fun barButtons_needEnoughApps() {
        val h = HomeHarness(compose, homeWithGrid()).apply { show() }
        h.select("A1")
        val selection = h.ui.selection!!
        assertFalse(SelectAction.CREATE_FOLDER.isEnabled(selection))
        assertTrue(SelectAction.REMOVE.isEnabled(selection))
        h.runOnUi { selection.toggle(a[0].key, ItemSource.Ring(0)) }
        compose.onNodeWithText("Select apps").assertExists()
        assertFalse(SelectAction.REMOVE.isEnabled(selection))
        // The same app ticked in two places is one app: still no folder.
        h.runOnUi {
            selection.toggle(a[0].key, ItemSource.Ring(0))
            selection.toggle(a[0].key, ItemSource.Grid("item:a1"))
        }
        assertFalse(SelectAction.CREATE_FOLDER.isEnabled(selection))
        compose.onNodeWithText("Create folder").performClick()
        compose.waitForIdle()
        assertFalse(h.actions.calls.any { it.startsWith("folderCreate") })
        assertTrue(h.ui.selection === selection)
    }

    @Test
    fun selectionActions_bySurface() {
        val model = Fixtures.model()
        assertEquals(listOf(SelectAction.CREATE_FOLDER, SelectAction.REMOVE), selectionActions(SelectSurface.HOME, model))
        assertEquals(listOf(SelectAction.CREATE_FOLDER, SelectAction.ADD_TO_HOME), selectionActions(SelectSurface.APPS, model))
        val locked = Fixtures.model(settings = HomeSettings(lockLayout = true))
        assertEquals(listOf(SelectAction.CREATE_FOLDER), selectionActions(SelectSurface.HOME, locked))
    }

    @Test
    @Config(qualifiers = "+es")
    fun spanish_oneUiWording() {
        val h = HomeHarness(compose, homeWithGrid()).apply { show() }
        h.select("A1")
        compose.onNodeWithText("1 seleccionada").assertExists()
        tap("A2")
        compose.onNodeWithText("2 seleccionadas").assertExists()
        compose.onNodeWithText("Crear carpeta").assertExists()
        compose.onNodeWithText("Eliminar").assertExists()
        compose.onRoot().saveAs("select_4_home_spanish")

        h.runOnUi {
            h.ui.selection = null
            h.ui.drawer.open(h.scope)
        }
        h.select("A10")
        compose.onNodeWithText("Añadir a Inicio").assertExists()
        compose.onNodeWithText("Crear carpeta").assertExists()
        compose.onRoot().saveAs("select_5_apps_screen_spanish")
    }

    // ---- The Apps screen's Personal and Work tabs ----

    /** Three work apps, W1..W3 (keys "W0#0".."W2#0"), last in the Apps screen's order. */
    private val w = Fixtures.fakeApps("W", 3, hueOffset = 300f).map { it.copy(isWork = true) }

    /** [appsOnly] on a phone with a work profile: the Apps screen has Personal and Work tabs. */
    private fun withWorkApps() = FakeHomeActions(ring1 = a.take(8), apps = (Fixtures.allApps + w).sortedBy { it.label })

    /** Opens the Apps screen on its Work tab ([tab] is its name in the test's language). */
    private fun HomeHarness.openWorkTab(tab: String = "Work") {
        runOnUi { ui.drawer.open(scope) }
        compose.onNodeWithText(tab).performClick()
        compose.waitForIdle()
    }

    /**
     * The Apps screen's folders are on the Personal tab, so the Work tab makes none: as dropping a
     * work app on another there makes no folder, its selection bar has no Create folder. Its apps
     * stay on the Work tab, and Add to Home still works.
     */
    @Test
    fun appsScreen_workTab_selectionMakesNoFolder() {
        val actions = withWorkApps()
        val h = HomeHarness(compose, actions).apply { show() }
        h.openWorkTab()
        h.select("W1")
        tap("W2")

        val selection = h.ui.selection!!
        assertEquals(SelectSurface.APPS, selection.surface)
        assertEquals(listOf(SelectedItem(w[0].key, ItemSource.Drawer), SelectedItem(w[1].key, ItemSource.Drawer)), selection.items)
        compose.onNodeWithText("2 selected").assertExists()
        compose.onRoot().saveAs("select_7_apps_screen_work_tab")
        compose.onAllNodesWithText("Create folder").assertCountEquals(0)
        assertEquals(listOf(SelectAction.ADD_TO_HOME), selectionActions(selection, actions.model))

        val folders = actions.layout.folders
        compose.onNodeWithText("Add to Home").performClick()
        compose.waitForIdle()
        assertEquals(listOf("gridAdd:${w[0].key}", "gridAdd:${w[1].key}"), actions.calls.filter { it.startsWith("gridAdd") })
        assertFalse(actions.calls.any { it.startsWith("folderCreate") })
        assertEquals(folders, actions.layout.folders)
        assertNull(h.ui.selection)
        assertNull(h.ui.folder)
        // Still on the Work tab, both apps where they were.
        compose.onNodeWithText("Work").assertIsSelected()
        compose.onNodeWithContentDescription("W1").assertIsDisplayed()
        compose.onNodeWithContentDescription("W2").assertIsDisplayed()
    }

    /** With a work profile too, the Personal tab's selection still makes folders there. */
    @Test
    fun appsScreen_personalTab_selectionStillMakesFolders() {
        val actions = withWorkApps()
        val h = HomeHarness(compose, actions).apply { show() }
        h.runOnUi { h.ui.drawer.open(h.scope) }
        compose.onNodeWithText("Personal").assertIsSelected()
        h.select("A9")
        val anchor = h.ui.selection!!.anchor
        tap("A10")
        compose.onNodeWithText("Create folder").performClick()
        compose.waitForIdle()

        assertTrue("folderCreateFromSelection:Folder:${a[8].key},${a[9].key}:${ItemSource.Drawer}" in actions.calls)
        assertEquals(FolderRequest(FakeHomeActions.NEW_FOLDER, anchor, ItemSource.Drawer), h.ui.folder)
        assertTrue(FakeHomeActions.NEW_FOLDER in actions.layout.drawerOrder)
    }

    @Test
    @Config(qualifiers = "+es")
    fun appsScreen_workTab_spanish_onlyAddToHome() {
        val h = HomeHarness(compose, withWorkApps()).apply { show() }
        h.openWorkTab("Trabajo")
        h.select("W1")
        tap("W3")
        compose.onNodeWithText("2 seleccionadas").assertExists()
        compose.onNodeWithText("Añadir a Inicio").assertExists()
        compose.onAllNodesWithText("Crear carpeta").assertCountEquals(0)
        compose.onRoot().saveAs("select_8_work_tab_spanish")
    }

    /**
     * Which tab a selection is on is set when it starts, from the app whose menu it was: a work app
     * on the Apps screen's pages is on the Work tab; a personal app, or any app in one of the Apps
     * screen's folders (they're on the Personal tab), is not. Home has no tabs. The bar's buttons
     * follow [Selection.workTab], not what is ticked.
     */
    @Test
    fun selectionActions_onTheWorkTab() {
        val model = withWorkApps().model
        assertEquals(listOf(SelectAction.ADD_TO_HOME), selectionActions(SelectSurface.APPS, model, workTab = true))
        fun actionsFor(surface: SelectSurface, app: AppEntry, source: ItemSource): List<SelectAction> {
            val workTab = ProfileTabs.startsOnWorkTab(surface, source, app)
            return selectionActions(Selection(surface, SelectedItem(app.key, source), workTab = workTab), model)
        }

        assertEquals(listOf(SelectAction.ADD_TO_HOME), actionsFor(SelectSurface.APPS, w[0], ItemSource.Drawer))
        assertEquals(
            listOf(SelectAction.CREATE_FOLDER, SelectAction.ADD_TO_HOME),
            actionsFor(SelectSurface.APPS, a[8], ItemSource.Drawer),
        )
        assertEquals(
            listOf(SelectAction.CREATE_FOLDER, SelectAction.ADD_TO_HOME),
            actionsFor(SelectSurface.APPS, w[0], ItemSource.InFolder(Fixtures.folder.id)),
        )
        assertEquals(
            listOf(SelectAction.CREATE_FOLDER, SelectAction.REMOVE),
            actionsFor(SelectSurface.HOME, w[0], ItemSource.Grid("item:w1")),
        )

        // Started on the Work tab, it stays there whatever is ticked: a personal app ticked meanwhile
        // (from an open folder, say) doesn't bring Create folder back, and neither does nothing.
        val work = Selection(SelectSurface.APPS, SelectedItem(w[0].key, ItemSource.Drawer), workTab = true)
        work.toggle(w[0].key, ItemSource.Drawer)
        assertEquals(0, work.count)
        assertEquals(listOf(SelectAction.ADD_TO_HOME), selectionActions(work, model))
        work.toggle(a[8].key, ItemSource.Drawer)
        assertEquals(listOf(SelectAction.ADD_TO_HOME), selectionActions(work, model))
        // And the other way round: the Personal tab's selection keeps Create folder.
        val personal = Selection(SelectSurface.APPS, SelectedItem(a[8].key, ItemSource.Drawer))
        personal.toggle(a[8].key, ItemSource.Drawer)
        personal.toggle(w[0].key, ItemSource.Drawer)
        assertEquals(listOf(SelectAction.CREATE_FOLDER, SelectAction.ADD_TO_HOME), selectionActions(personal, model))
    }

    /**
     * On the Work tab, unticking the only ticked app leaves selection mode on, titled "Select apps";
     * the bar keeps offering only Add to Home (no greyed Create folder coming and going), and still
     * does once another work app is ticked.
     */
    @Test
    fun appsScreen_workTab_untickingEverything_keepsTheBarsButtons() {
        val actions = withWorkApps()
        val h = HomeHarness(compose, actions).apply { show() }
        h.openWorkTab()
        h.select("W1")
        assertTrue(h.ui.selection!!.workTab)
        compose.onAllNodesWithText("Create folder").assertCountEquals(0)
        compose.onNodeWithText("Add to Home").assertExists()

        tap("W1")
        assertEquals(0, h.ui.selection!!.count)
        compose.onNodeWithText("Select apps").assertExists()
        compose.onRoot().saveAs("select_9_work_tab_none_ticked")
        compose.onAllNodesWithText("Create folder").assertCountEquals(0)
        compose.onNodeWithText("Add to Home").assertExists()

        tap("W2")
        compose.onNodeWithText("1 selected").assertExists()
        compose.onAllNodesWithText("Create folder").assertCountEquals(0)
        compose.onNodeWithText("Add to Home").assertExists()
        assertEquals(listOf(SelectedItem(w[1].key, ItemSource.Drawer)), h.ui.selection!!.items)
    }

    /**
     * The Apps screen's search looks through both tabs. "Select" on a work app found from the
     * Personal tab starts selection mode on the Work tab, whose pages show it ticked; the bar has no
     * Create folder there. A personal app found from the Work tab goes the other way.
     */
    @Test
    fun appsScreen_selectFromSearch_showsTheTabOfTheApp() {
        val actions = withWorkApps()
        val h = HomeHarness(compose, actions).apply { show() }
        h.runOnUi { h.ui.drawer.open(h.scope) }
        compose.onNodeWithText("Personal").assertIsSelected()
        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("w2")
        compose.waitForIdle()
        h.select("W2")

        val selection = h.ui.selection!!
        assertEquals(SelectSurface.APPS, selection.surface)
        assertTrue(selection.workTab)
        compose.onNodeWithText("Work").assertIsSelected()
        compose.onNodeWithContentDescription("W2").assertIsDisplayed().assertIsOn()
        compose.onNodeWithContentDescription("W1").assertIsDisplayed().assertIsOff()
        compose.onAllNodesWithText("Create folder").assertCountEquals(0)
        compose.onRoot().saveAs("select_10_work_app_from_search")

        // Back to the Personal tab through a personal app found from the Work tab.
        h.runOnUi { h.ui.selection = null }
        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("a10")
        compose.waitForIdle()
        h.select("A10")
        assertFalse(h.ui.selection!!.workTab)
        compose.onNodeWithText("Personal").assertIsSelected()
        compose.onNodeWithContentDescription("A10").assertIsDisplayed().assertIsOn()
        compose.onNodeWithText("Create folder").assertExists()
    }

    @Test
    @Config(qualifiers = "+night")
    fun darkMode_bar_screenshot() {
        val h = HomeHarness(compose, homeWithGrid()).apply { show() }
        h.select("A1")
        tap("A2")
        compose.onRoot().saveAs("select_6_home_dark")
    }

    @Test
    fun anchor_isTheLongPressedIcon() {
        val h = HomeHarness(compose, homeWithGrid()).apply { show() }
        h.longPress("A1")
        val anchor: Rect = h.ui.popup!!.anchor
        compose.onNodeWithText("Select").performClick()
        compose.waitForIdle()
        assertEquals(anchor, h.ui.selection!!.anchor)
    }
}
