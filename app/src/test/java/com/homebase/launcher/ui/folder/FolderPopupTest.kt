package com.homebase.launcher.ui.folder

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.assertCountEquals
import com.homebase.launcher.data.Folder
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.PickPurpose
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.popup.FakeHomeActions
import com.homebase.launcher.ui.popup.HomeHarness
import com.homebase.launcher.ui.popup.pickerCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The open folder: launching, renaming, colours, taking apps out (dissolving), adding apps, paging. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class FolderPopupTest {

    @get:Rule
    val compose = createComposeRule()

    private val folderId = Fixtures.folder.id

    private fun open(actions: FakeHomeActions = FakeHomeActions(), drawer: Boolean = true): HomeHarness {
        val h = HomeHarness(compose, actions).apply { show() }
        if (drawer) h.runOnUi { h.ui.drawer.open(h.scope) }
        val anchor = h.iconAnchor(actions.layout.folders[folderId]?.name ?: "") ?: Rect(40f, 300f, 198f, 458f)
        h.runOnUi { h.ui.folder = FolderRequest(folderId, anchor, ItemSource.Drawer) }
        return h
    }

    private val nameField = hasSetTextAction()

    @Test
    fun openFolder_showsItsApps_tapLaunchesAndCloses() {
        val actions = FakeHomeActions()
        val h = open(actions)
        compose.onNode(nameField and hasText("Tools")).assertExists()
        compose.onNodeWithContentDescription("Add apps").assertExists()
        compose.onRoot().saveAs("folder_1_open")

        compose.onNodeWithContentDescription("C3").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(listOf("C3"), actions.launched)
        assertNull(h.ui.folder)
    }

    @Test
    fun rename_savesOnDone_emptyNameShowsPlaceholder() {
        val actions = FakeHomeActions()
        open(actions)
        compose.onNode(nameField).requestFocus()
        compose.onNode(nameField).performTextReplacement("Work")
        compose.onNode(nameField).performImeAction()
        compose.waitForIdle()
        assertTrue("folderRename:$folderId:Work" in actions.calls)
        assertEquals("Work", actions.layout.folders[folderId]?.name)

        compose.onNode(nameField).requestFocus()
        compose.onNode(nameField).performTextReplacement("")
        compose.onNode(nameField).performImeAction()
        compose.waitForIdle()
        assertTrue("folderRename:$folderId:" in actions.calls)
        compose.onNodeWithText("Folder").assertExists() // the placeholder
    }

    @Test
    fun closingWhileTyping_savesTheName() {
        val actions = FakeHomeActions()
        val h = open(actions)
        compose.onNode(nameField).requestFocus()
        compose.onNode(nameField).performTextReplacement("  Games ")
        compose.onRoot().performTouchInput { click(percentOffset(0.5f, 0.07f)) } // outside the panel
        compose.waitForIdle()
        assertNull(h.ui.folder)
        assertTrue("folderRename:$folderId:Games" in actions.calls)
    }

    @Test
    fun paletteButton_showsColours_tapSetsColour() {
        val actions = FakeHomeActions()
        open(actions)
        compose.onNodeWithContentDescription("Folder colour").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Default").assertIsSelected()
        compose.onNodeWithContentDescription("Blue").performClick()
        compose.waitForIdle()
        assertTrue("folderColor:$folderId:2" in actions.calls)
        compose.onNodeWithContentDescription("Blue").assertIsSelected()
        compose.onRoot().saveAs("folder_2_colours")
    }

    @Test
    fun longPressAppInFolder_opensItsMenu_removingTheSecondLastAppDissolvesTheFolder() {
        val two = Fixtures.folder.copy(keys = Fixtures.others.take(2).map { it.key })
        val actions = FakeHomeActions(layout = Fixtures.layout().copy(folders = mapOf(folderId to two)))
        val h = open(actions)
        compose.onNodeWithContentDescription("C1").performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertEquals(ItemSource.InFolder(folderId), h.ui.popup?.source)
        compose.onRoot().saveAs("folder_3_app_menu")

        compose.onNodeWithText("Remove from folder").performClick()
        compose.waitForIdle()
        assertTrue("folderRemove:$folderId:${Fixtures.others[0].key}" in actions.calls)
        assertTrue(folderId !in actions.layout.folders)
        assertNull(h.ui.folder)
    }

    @Test
    fun removingAnAppFromABiggerFolder_keepsItOpen() {
        val actions = FakeHomeActions()
        val h = open(actions, drawer = false)
        compose.onNodeWithContentDescription("C2").performTouchInput { longClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("Remove from folder").performClick()
        compose.waitForIdle()
        assertEquals(folderId, h.ui.folder?.folderId)
        compose.onAllNodesWithText("C2").assertCountEquals(0)
    }

    @Test
    fun plusTile_picksSeveralApps_andAddsThem() {
        val actions = FakeHomeActions()
        val h = open(actions)
        compose.onNodeWithContentDescription("Add apps").performClick()
        compose.waitForIdle()
        assertEquals(SheetRequest.PickApp(PickPurpose.FolderAdd(folderId)), h.ui.sheet)
        assertEquals(folderId, h.ui.folder?.folderId) // the folder stays open underneath

        compose.onNode(pickerCell("A2")).performClick()
        compose.onNode(pickerCell("A4")).performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("folder_4_add_apps_picker")
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertTrue("folderAdd:$folderId:${Fixtures.ringA[1].key},${Fixtures.ringA[3].key}" in actions.calls)
        assertNull(h.ui.sheet)
        assertTrue(Fixtures.ringA[3] in actions.model.folders.getValue(folderId).apps)
        compose.onRoot().saveAs("folder_5_after_adding")
    }

    @Test
    fun bigFolder_pagesWithDots() {
        val big = Folder(folderId, "Everything", 0, Fixtures.others.take(20).map { it.key })
        val actions = FakeHomeActions(layout = Fixtures.layout().copy(folders = mapOf(folderId to big)))
        // Over the Apps screen, whose own page dots also read "Page 1 of 2": the open folder is
        // modal, so the Apps screen behind it is out of the accessibility tree and only the
        // folder's dots are found.
        open(actions)
        compose.onNodeWithContentDescription("Page 1 of 2").assertExists()
        compose.onRoot().saveAs("folder_6_paged")
        compose.onNodeWithContentDescription("C10").performTouchInput { swipeLeft(startX = right + 250f, endX = left - 250f) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Page 2 of 2").assertExists()
    }

    @Test
    @Config(qualifiers = "+night")
    fun darkMode_folder_screenshot() {
        val actions = FakeHomeActions()
        actions.layout = actions.layout.copy(folders = mapOf(folderId to Fixtures.folder.copy(color = 2)))
        open(actions, drawer = false)
        compose.onRoot().saveAs("folder_7_blue_dark")
    }

    @Test
    fun deletedFolder_closes() {
        val actions = FakeHomeActions()
        val h = open(actions)
        h.runOnUi { actions.layout = actions.layout.copy(folders = emptyMap()) }
        compose.waitForIdle()
        assertNull(h.ui.folder)
    }
}
