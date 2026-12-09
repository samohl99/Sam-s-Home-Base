package com.homebase.launcher.ui.picker

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.PickPurpose
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.popup.FakeHomeActions
import com.homebase.launcher.ui.popup.HomeHarness
import com.homebase.launcher.ui.popup.pickerCell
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

/** The app picker sheet: grid, search, single pick and multi-select. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class AppPickerSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private fun pick(purpose: PickPurpose, actions: FakeHomeActions = FakeHomeActions()): HomeHarness {
        val h = HomeHarness(compose, actions).apply { show() }
        h.runOnUi { h.ui.sheet = SheetRequest.PickApp(purpose) }
        return h
    }

    @Test
    fun ringReplace_listsAppsNotOnTheRing_tapPicks() {
        val actions = FakeHomeActions()
        val h = pick(PickPurpose.RingReplace(0, Fixtures.ringA[0].key), actions)
        compose.onNodeWithText("Replace app").assertExists()
        compose.onAllNodes(pickerCell("A1")).assertCountEquals(0) // already on the ring
        compose.onNode(pickerCell("B1")).assertExists()
        compose.onRoot().saveAs("picker_1_replace")

        compose.onNode(pickerCell("B1")).performClick()
        compose.waitForIdle()
        assertTrue("ringReplace:0:${Fixtures.ringA[0].key}:${Fixtures.ringB[0].key}" in actions.calls)
        assertNull(h.ui.sheet)
    }

    @Test
    fun search_filtersByName_ignoringCaseAndAccents() {
        val actions = FakeHomeActions()
        pick(PickPurpose.DockSlot(2), actions)
        compose.onNode(hasSetTextAction()).performTextInput("c2")
        compose.waitForIdle()
        compose.onNode(pickerCell("C2")).assertExists()
        compose.onNode(pickerCell("C21")).assertExists()
        compose.onAllNodes(pickerCell("B2")).assertCountEquals(0)
        compose.onRoot().saveAs("picker_2_search")

        compose.onNode(pickerCell("C21")).performClick()
        compose.waitForIdle()
        assertTrue("dock:2:${Fixtures.others[20].key}" in actions.calls)
    }

    @Test
    fun search_withoutMatches_saysSo() {
        pick(PickPurpose.DockSlot(0))
        compose.onNode(hasSetTextAction()).performTextInput("zzz")
        compose.waitForIdle()
        compose.onNodeWithText("No results found").assertExists()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.waitForIdle()
        compose.onNode(pickerCell("B1")).assertExists()
    }

    @Test
    fun folderAdd_selectsSeveral_doneAddsThemInOrder() {
        val actions = FakeHomeActions()
        val h = pick(PickPurpose.FolderAdd(Fixtures.folder.id), actions)
        compose.onAllNodes(pickerCell("C1")).assertCountEquals(0) // already in the folder
        compose.onNodeWithText("Done").performClick() // nothing ticked: disabled
        compose.waitForIdle()
        assertFalse(actions.calls.any { it.startsWith("folderAdd") })

        compose.onNode(pickerCell("B2")).performClick()
        compose.onNode(pickerCell("A2")).performClick()
        compose.onNode(pickerCell("A5")).performClick()
        compose.onNode(pickerCell("A5")).performClick() // untick
        compose.waitForIdle()
        compose.onNodeWithText("2 selected").assertExists()
        compose.onRoot().saveAs("picker_3_folder_add")

        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertTrue("folderAdd:${Fixtures.folder.id}:${Fixtures.ringB[1].key},${Fixtures.ringA[1].key}" in actions.calls)
        assertNull(h.ui.sheet)
    }

    @Test
    fun backArrowAndCancel_close() {
        val h = pick(PickPurpose.FolderAdd(Fixtures.folder.id))
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertNull(h.ui.sheet)

        h.runOnUi { h.ui.sheet = SheetRequest.PickApp(PickPurpose.RingAdd(1, null)) }
        compose.onNodeWithText("Add app").assertExists()
        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.waitForIdle()
        assertNull(h.ui.sheet)
    }

    @Test
    fun hiddenApps_areLeftOut() {
        val actions = FakeHomeActions()
        actions.settings = actions.settings.copy(hiddenApps = setOf(Fixtures.ringB[0].key))
        pick(PickPurpose.DockSlot(0), actions)
        compose.onAllNodes(pickerCell("B1")).assertCountEquals(0)
        compose.onAllNodes(pickerCell("B10")).assertCountEquals(1)
    }

    /**
     * With a work profile, the Apps screen's folders (on its Personal tab) take no work apps: their
     * "Add apps" lists neither a work-only app nor the work copy of an app. A Home folder's lists both.
     */
    @Test
    fun folderAdd_appsScreenFolder_listsNoWorkApps_homeFolderDoes() {
        val workOnly = Fixtures.fakeApps("W", 1, hueOffset = 300f).single().copy(isWork = true)
        // The work profile's copy of B2: the same name, another key.
        val workCopy = Fixtures.ringB[1].copy(key = "B1#10", isWork = true)
        val homeFolder = Folder("folder:home", "Social", keys = Fixtures.others.drop(10).take(2).map { it.key })
        val base = Fixtures.layout(gridItems = listOf(GridItem("item:home", homeFolder.id, 0, 0)))
        val actions = FakeHomeActions(
            layout = base.copy(folders = base.folders + (homeFolder.id to homeFolder)),
            apps = (Fixtures.allApps + workOnly + workCopy).sortedBy { it.label },
        )
        val h = pick(PickPurpose.FolderAdd(Fixtures.folder.id), actions)
        // Searched for, so that the grid shows them all.
        compose.onNode(hasSetTextAction()).performTextInput("w1")
        compose.waitForIdle()
        compose.onNodeWithText("No results found").assertExists()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("b2")
        compose.waitForIdle()
        compose.onAllNodes(pickerCell("B2")).assertCountEquals(1)
        compose.onRoot().saveAs("picker_5_apps_screen_folder_work_profile")
        compose.onNode(pickerCell("B2")).performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertTrue("folderAdd:${Fixtures.folder.id}:${Fixtures.ringB[1].key}" in actions.calls)

        h.runOnUi { h.ui.sheet = SheetRequest.PickApp(PickPurpose.FolderAdd(homeFolder.id)) }
        compose.onNode(hasSetTextAction()).performTextInput("b2")
        compose.waitForIdle()
        compose.onAllNodes(pickerCell("B2")).assertCountEquals(2)
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("w1")
        compose.waitForIdle()
        compose.onAllNodes(pickerCell("W1")).assertCountEquals(1)
        compose.onNode(pickerCell("W1")).performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertTrue("folderAdd:${homeFolder.id}:${workOnly.key}" in actions.calls)
    }

    @Test
    @Config(qualifiers = "+night")
    fun darkMode_picker_screenshot() {
        pick(PickPurpose.FolderAdd(Fixtures.folder.id))
        compose.onNode(pickerCell("A2")).performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("picker_4_folder_add_dark")
    }
}
