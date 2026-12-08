package com.homebase.launcher.ui.popup

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.widgets.WidgetFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/** "Select" then "Create folder": where the folder goes, and what happens when there's no room. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class SelectToFolderTest {

    @get:Rule
    val compose = createComposeRule()

    private fun selectAndCreate(vararg more: String) {
        compose.onNodeWithText("Select").performClick()
        compose.waitForIdle()
        more.forEach { label ->
            compose.onNode(hasSetTextAction()).performTextInput(label)
            compose.waitForIdle()
            compose.onNode(pickerCell(label)).performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText("${more.size + 1} selected").assertExists()
        compose.onNodeWithText("Create folder").performClick()
        compose.waitForIdle()
    }

    // Since grid pages can be added (F10), a full first grid page no longer refuses the folder:
    // like One UI, it goes on a new page after it.
    @Test
    fun fromARing_withTheWidgetPageFull_putsTheFolderOnANewPage() {
        val full = WidgetFixtures.layout() // every cell of page 3 is taken
        val actions = FakeHomeActions(layout = full, ring1 = Fixtures.ringA.take(9))
        HomeHarness(compose, actions).apply { show() }
        compose.onNodeWithContentDescription("A1").performTouchInput { longClick(center) }
        compose.waitForIdle()
        selectAndCreate("A3")

        assertTrue(actions.calls.any { it.startsWith("folderCreateFromSelection:") })
        assertNull(ShadowToast.getTextOfLatestToast())
        val placed = actions.layout.gridItems.single { it.ref == FakeHomeActions.NEW_FOLDER }
        assertEquals(1, placed.page)
        assertEquals(0 to 0, placed.x to placed.y)
        assertEquals(full.gridItems, actions.layout.gridItems - placed)
    }

    /** When Home refuses an app (Add to Home answers no room), the message is One UI's, in Spanish. */
    @Test
    @Config(qualifiers = "es")
    fun noSpace_inSpanish() {
        val actions = FakeHomeActions(ring1 = Fixtures.ringA.take(9)).apply { gridHasRoom = false }
        val h = HomeHarness(compose, actions).apply { show() }
        h.runOnUi { h.ui.popup = AppPopupRequest(Fixtures.others[0], Rect(200f, 600f, 358f, 758f), ItemSource.Drawer) }
        compose.waitForIdle()
        compose.onNodeWithText("Añadir a Inicio").performClick()
        compose.waitForIdle()
        assertEquals("No hay espacio en la pantalla Inicio", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun insideAnAppsScreenFolder_makesTheFolderInTheAppsScreen_andTakesTheAppsOut() {
        val actions = FakeHomeActions()
        val h = HomeHarness(compose, actions).apply { show() }
        val c1 = Fixtures.others[0]
        val c2 = Fixtures.others[1]
        val anchor = Rect(200f, 600f, 358f, 758f)
        h.runOnUi { h.ui.popup = AppPopupRequest(c1, anchor, ItemSource.InFolder(Fixtures.folder.id)) }
        selectAndCreate("C2")
        compose.onRoot().saveAs("select_folder_in_apps_screen")

        assertTrue("folderCreateFromSelection:Folder:${c1.key},${c2.key}:${ItemSource.InFolder(Fixtures.folder.id)}" in actions.calls)
        val layout = actions.layout
        val made = layout.folders.getValue(FakeHomeActions.NEW_FOLDER)
        assertEquals(listOf(c1.key, c2.key), made.keys)
        // In the Apps screen where the apps were (not on the widget page), and they left "Tools".
        assertEquals(listOf(FakeHomeActions.NEW_FOLDER, Fixtures.folder.id), layout.drawerOrder)
        assertTrue(layout.gridItems.isEmpty())
        assertEquals(Fixtures.folder.keys.drop(2), layout.folders.getValue(Fixtures.folder.id).keys)
        assertEquals(FolderRequest(FakeHomeActions.NEW_FOLDER, anchor, ItemSource.Drawer), h.ui.folder)
    }
}
