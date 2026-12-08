package com.homebase.launcher.ui.popup

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.ShortcutOrder
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.PickPurpose
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The One UI long-press menu: what it offers where, what its buttons do, its shortcuts and "Select". */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class AppPopupTest {

    @get:Rule
    val compose = createComposeRule()

    private val a1 = Fixtures.ringA[0]

    /** Ring 1 with nine apps, so there's room for one more. */
    private fun ringWithRoom() = FakeHomeActions(ring1 = Fixtures.ringA.take(9))

    private fun FakeHomeActions.withChromeLikeShortcuts() = apply {
        shortcuts = listOf(
            fakeShortcut("incognito", "Incognito tab", rank = 1, longLabel = "New incognito tab"),
            fakeShortcut("tab", "New tab", rank = 0),
        )
        widgetPackages = setOf(a1.packageName, Fixtures.dockApps[1].packageName, Fixtures.others[11].packageName)
    }

    private fun HomeHarness.longPress(label: String) {
        compose.onNodeWithContentDescription(label).performTouchInput { longClick(center) }
        compose.waitForIdle()
    }

    @Test
    fun ringApp_showsShortcutsAndRingOptions() {
        val h = HomeHarness(compose, ringWithRoom().withChromeLikeShortcuts()).apply { show() }
        h.longPress("A1")
        h.waitForText("New incognito tab")
        h.waitForText("Widgets")
        for (label in listOf("New tab", "Select", "Replace", "Add next to it", "Remove", "App info")) {
            compose.onNodeWithText(label).assertExists()
        }
        compose.onAllNodesWithText("Uninstall").assertCountEquals(0)
        compose.onAllNodesWithText("Add to Home").assertCountEquals(0)
        compose.onRoot().saveAs("popup_1_ring_app")
    }

    @Test
    fun fullRing_hasNoAddNext_lockedLayout_hasNoRemove() {
        val actions = FakeHomeActions(settings = HomeSettings(lockLayout = true))
        val h = HomeHarness(compose, actions).apply { show() }
        h.longPress("A1")
        compose.onNodeWithText("Replace").assertExists()
        compose.onAllNodesWithText("Add next to it").assertCountEquals(0)
        compose.onAllNodesWithText("Remove").assertCountEquals(0)
        assertEquals(
            listOf(PopupOption.SELECT, PopupOption.REPLACE, PopupOption.APP_INFO),
            popupOptions(ItemSource.Ring(0), actions.model, hasWidgets = false, canUninstall = false),
        )
    }

    @Test
    fun ringRemove_removesFromRing_andCloses() {
        val actions = ringWithRoom()
        val h = HomeHarness(compose, actions).apply { show() }
        h.longPress("A1")
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertTrue("ringRemove:0:${a1.key}" in actions.calls)
        assertNull(h.ui.popup)
    }

    @Test
    fun ringReplaceAndAddNext_openThePicker() {
        val actions = ringWithRoom()
        val h = HomeHarness(compose, actions).apply { show() }
        h.longPress("A1")
        compose.onNodeWithText("Replace").performClick()
        compose.waitForIdle()
        assertEquals(SheetRequest.PickApp(PickPurpose.RingReplace(0, a1.key)), h.ui.sheet)
        assertNull(h.ui.popup)

        h.runOnUi { h.ui.sheet = null }
        h.longPress("A1")
        compose.onNodeWithText("Add next to it").performClick()
        compose.waitForIdle()
        assertEquals(SheetRequest.PickApp(PickPurpose.RingAdd(0, a1.key)), h.ui.sheet)
    }

    @Test
    fun lastAppOnRing_cantBeRemoved() {
        val actions = FakeHomeActions(ring1 = Fixtures.ringA.take(1))
        assertFalse(PopupOption.REMOVE in popupOptions(ItemSource.Ring(0), actions.model, hasWidgets = false, canUninstall = false))
    }

    @Test
    fun dockApp_offersReplaceAndRemove() {
        val actions = FakeHomeActions().withChromeLikeShortcuts()
        val h = HomeHarness(compose, actions).apply { show() }
        h.longPress("D2")
        h.waitForText("New incognito tab")
        h.waitForText("Widgets")
        compose.onNodeWithText("Replace").assertExists()
        compose.onAllNodesWithText("Add next to it").assertCountEquals(0)
        compose.onRoot().saveAs("popup_2_dock_app")

        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertTrue("dock:1:null" in actions.calls)
        assertNull(h.ui.popup)

        h.longPress("D2")
        compose.onNodeWithText("Replace").performClick()
        compose.waitForIdle()
        assertEquals(SheetRequest.PickApp(PickPurpose.DockSlot(1)), h.ui.sheet)
    }

    @Test
    fun lockedDock_hasNoRemove() {
        val actions = FakeHomeActions(settings = HomeSettings(lockLayout = true))
        assertEquals(
            listOf(PopupOption.SELECT, PopupOption.REPLACE, PopupOption.APP_INFO),
            popupOptions(ItemSource.Dock(0), actions.model, hasWidgets = false, canUninstall = false),
        )
        assertEquals(
            listOf(PopupOption.SELECT, PopupOption.APP_INFO),
            popupOptions(ItemSource.Grid("item:1"), actions.model, hasWidgets = false, canUninstall = true),
        )
    }

    @Test
    fun drawerApp_offersAddToHomeAndUninstall() {
        val actions = FakeHomeActions().withChromeLikeShortcuts()
        val h = HomeHarness(compose, actions).apply { show() }
        val app = Fixtures.others[11] // C12, on the first screen of the apps list
        h.runOnUi { h.ui.drawer.open(h.scope) }
        val anchor = h.iconAnchor("C12") ?: Rect(176f, 900f, 334f, 1058f)
        h.runOnUi { h.ui.popup = AppPopupRequest(app, anchor, ItemSource.Drawer) }
        h.waitForText("Uninstall")
        h.waitForText("Widgets")
        compose.onNodeWithText("Add to Home").assertExists()
        compose.onAllNodesWithText("Replace").assertCountEquals(0)
        compose.onRoot().saveAs("popup_3_drawer_app")

        compose.onNodeWithText("Add to Home").performClick()
        compose.waitForIdle()
        assertTrue("gridAdd:${app.key}" in actions.calls)
        assertNull(h.ui.popup)
        assertTrue(h.ui.drawer.isOpen)

        h.runOnUi { h.ui.popup = AppPopupRequest(app, anchor, ItemSource.Drawer) }
        h.waitForText("Uninstall")
        compose.onNodeWithText("Uninstall").performClick()
        compose.waitForIdle()
        assertTrue("uninstall:C12" in actions.calls)
    }

    @Test
    fun systemApp_inDrawer_hasNoUninstall() {
        val actions = FakeHomeActions().apply { uninstallable = false }
        assertEquals(
            listOf(PopupOption.SELECT, PopupOption.ADD_TO_HOME, PopupOption.APP_INFO),
            popupOptions(ItemSource.Drawer, actions.model, hasWidgets = false, canUninstall = false),
        )
    }

    @Test
    fun appInFolder_canBeTakenOut() {
        val actions = FakeHomeActions()
        val h = HomeHarness(compose, actions).apply { show() }
        val app = Fixtures.others[0]
        h.runOnUi { h.ui.popup = AppPopupRequest(app, Rect(200f, 600f, 358f, 758f), ItemSource.InFolder(Fixtures.folder.id)) }
        compose.onAllNodesWithText("Replace").assertCountEquals(0)
        compose.onNodeWithText("Remove from folder").performClick()
        compose.waitForIdle()
        assertTrue("folderRemove:${Fixtures.folder.id}:${app.key}" in actions.calls)
        assertNull(h.ui.popup)
    }

    @Test
    fun appInfo_widgets_andShortcut_doWhatTheySay() {
        val actions = ringWithRoom().withChromeLikeShortcuts()
        val h = HomeHarness(compose, actions).apply { show() }
        h.longPress("A1")
        compose.onNodeWithText("App info").performClick()
        compose.waitForIdle()
        assertTrue("appInfo:A1" in actions.calls)
        assertNull(h.ui.popup)

        h.longPress("A1")
        h.waitForText("Widgets")
        compose.onNodeWithText("Widgets").performClick()
        compose.waitForIdle()
        assertEquals(SheetRequest.Widgets(WidgetTarget.PAGE, a1.packageName, a1.user), h.ui.sheet)

        h.runOnUi { h.ui.sheet = null }
        h.longPress("A1")
        h.waitForText("New tab")
        compose.onNodeWithText("New tab").performClick()
        compose.waitForIdle()
        assertTrue("shortcut:tab" in actions.calls)
        assertNull(h.ui.popup)
    }

    @Test
    fun shortcuts_manifestFirst_thenByRank_atMostFour() {
        data class S(val id: String, val manifest: Boolean, val rank: Int)
        val list = listOf(S("d2", false, 2), S("m1", true, 1), S("d0", false, 0), S("m0", true, 0), S("d1", false, 1))
        val picked = ShortcutOrder.forMenu(list, isManifest = { it.manifest }, rank = { it.rank })
        assertEquals(listOf("m0", "m1", "d0", "d1"), picked.map { it.id })
    }

    @Test
    fun tapOutside_closesMenu() {
        val h = HomeHarness(compose, ringWithRoom()).apply { show() }
        h.longPress("A1")
        compose.onRoot().performTouchInput { click(percentOffset(0.5f, 0.06f)) }
        compose.waitForIdle()
        assertNull(h.ui.popup)
    }

    // "Select" used to open a full-screen picker sheet; like One UI it now ticks the apps in place
    // (selection mode, see SelectionModeTest), so the apps are ticked on the ring itself.
    @Test
    fun select_ticksAppsInPlace_andCreateFolderMakesAFolderOfThem_andOpensIt() {
        val actions = ringWithRoom()
        val h = HomeHarness(compose, actions).apply { show() }
        h.longPress("A1")
        val anchor = h.ui.popup!!.anchor
        compose.onNodeWithText("Select").performClick()
        compose.waitForIdle()
        assertNull(h.ui.popup)
        assertNull(h.ui.sheet) // no picker
        compose.onNodeWithContentDescription("A1").assertIsOn()
        compose.onNodeWithContentDescription("A2").assertIsOff()
        compose.onNodeWithText("1 selected").assertExists()
        compose.onNode(hasText("Create folder")).performClick() // needs two apps: nothing happens yet
        compose.waitForIdle()
        assertFalse(actions.calls.any { it.startsWith("folderCreate") })

        compose.onNodeWithContentDescription("A2").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("A2").assertIsOn()
        compose.onNodeWithText("2 selected").assertExists()
        assertTrue(actions.launched.isEmpty())
        compose.onRoot().saveAs("popup_4_select_in_place")

        compose.onNodeWithText("Create folder").performClick()
        compose.waitForIdle()
        assertTrue("folderCreateFromSelection:Folder:${a1.key},${Fixtures.ringA[1].key}:${ItemSource.Ring(0)}" in actions.calls)
        assertNull(h.ui.selection)
        // From a ring the folder goes to the widget page (the ring keeps its apps: One UI lets Home
        // show an app twice), and it opens as that page's item.
        val item = actions.layout.gridItems.single { it.ref == FakeHomeActions.NEW_FOLDER }
        assertEquals(FolderRequest(FakeHomeActions.NEW_FOLDER, anchor, ItemSource.Grid(item.id)), h.ui.folder)
        compose.onNodeWithContentDescription("Folder name").assertExists()
    }

    @Test
    @Config(qualifiers = "+night")
    fun darkMode_menu_screenshot() {
        val h = HomeHarness(compose, ringWithRoom().withChromeLikeShortcuts()).apply { show() }
        h.longPress("A1")
        h.waitForText("New incognito tab")
        h.waitForText("Widgets")
        compose.onRoot().saveAs("popup_5_ring_app_dark")
    }

    @Test
    @Config(qualifiers = "+es")
    fun spanish_oneUiWording() {
        val h = HomeHarness(compose, FakeHomeActions()).apply { show() }
        h.longPress("D1") // no widgets: four buttons in one row, the tightest fit
        for (label in listOf("Seleccionar", "Reemplazar", "Eliminar", "Información de aplicación")) {
            compose.onNodeWithText(label).assertExists()
        }
        compose.onRoot().saveAs("popup_6_dock_app_spanish")
        h.runOnUi { h.ui.popup = null }
        h.longPress("A1")
        compose.onNodeWithText("Reemplazar").assertExists()
        compose.onRoot().saveAs("popup_7_ring_app_spanish")
    }
}
