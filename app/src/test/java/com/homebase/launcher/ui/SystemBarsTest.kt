package com.homebase.launcher.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import com.homebase.launcher.testing.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The status and navigation bar icons: the wallpaper's choice on the home pages, light over the
 * Apps screen (past half open), an open folder or a dialog's scrim, and over a sheet light in the
 * status bar while the navigation bar's follow the sheet. The long-press menus, the widget menu
 * and edit mode keep the wallpaper's.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class SystemBarsTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun icons(
        wallpaperDark: Boolean = true,
        progress: Float = 0f,
        folder: Boolean = false,
        sheet: Boolean = false,
        dark: Boolean = false,
        dimmed: Boolean = false,
    ) = barIcons(wallpaperDark, progress, folder, sheet, dark, dimmed)

    private val bothDark = BarIcons(darkStatusBar = true, darkNavigationBar = true)
    private val bothLight = BarIcons(darkStatusBar = false, darkNavigationBar = false)

    @Test
    fun barIcons_followWhatShows() {
        // Home pages: the wallpaper says.
        assertEquals(bothDark, icons(wallpaperDark = true))
        assertEquals(bothLight, icons(wallpaperDark = false))
        // The Apps screen: light once it's past half open.
        assertEquals(bothDark, icons(progress = 0.5f))
        assertEquals(bothLight, icons(progress = 0.51f))
        assertEquals(bothLight, icons(progress = 1f))
        // A folder or a dialog's scrim.
        assertEquals(bothLight, icons(folder = true))
        assertEquals(bothLight, icons(dimmed = true))
        // A sheet: the dim above it in the status bar, the sheet in the navigation bar.
        assertEquals(BarIcons(darkStatusBar = false, darkNavigationBar = true), icons(sheet = true))
        assertEquals(BarIcons(darkStatusBar = false, darkNavigationBar = true), icons(wallpaperDark = false, sheet = true))
        assertEquals(bothLight, icons(sheet = true, dark = true))
        // A sheet from a folder or over the Apps screen still shows the sheet in the navigation bar.
        assertEquals(BarIcons(darkStatusBar = false, darkNavigationBar = true), icons(sheet = true, folder = true, progress = 1f))
    }

    @Test
    fun systemBars_setTheWindowsIcons_asThingsOpenAndClose() {
        val ui = HomeUiState()
        var wallpaperDark by mutableStateOf(true)
        var dimmed by mutableStateOf(false)
        compose.setContent { SystemBars(ui, wallpaperDarkIcons = { wallpaperDark }, dimmed = { dimmed }) }
        compose.waitForIdle()
        val window = compose.activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        fun bars() = BarIcons(controller.isAppearanceLightStatusBars, controller.isAppearanceLightNavigationBars)

        assertEquals(bothDark, bars())

        // The wallpaper changes to a dark one.
        compose.runOnUiThread { wallpaperDark = false }
        compose.waitForIdle()
        assertEquals(bothLight, bars())
        compose.runOnUiThread { wallpaperDark = true }
        compose.waitForIdle()
        assertEquals(bothDark, bars())

        // Dragging the Apps screen up: light past half-way, back when it goes down again.
        compose.runOnUiThread { ui.drawer.dragBy(0.4f) }
        compose.waitForIdle()
        assertEquals(bothDark, bars())
        compose.runOnUiThread { ui.drawer.dragBy(0.3f) }
        compose.waitForIdle()
        assertEquals(bothLight, bars())
        compose.runOnUiThread { ui.drawer.snapClosed() }
        compose.waitForIdle()
        assertEquals(bothDark, bars())

        // A folder, then a sheet from it, then both closed.
        compose.runOnUiThread { ui.folder = FolderRequest(Fixtures.folder.id, Rect(0f, 0f, 10f, 10f), ItemSource.Drawer) }
        compose.waitForIdle()
        assertEquals(bothLight, bars())
        compose.runOnUiThread { ui.sheet = SheetRequest.PickApp(PickPurpose.FolderAdd(Fixtures.folder.id)) }
        compose.waitForIdle()
        assertEquals(BarIcons(darkStatusBar = false, darkNavigationBar = true), bars())
        compose.runOnUiThread {
            ui.sheet = null
            ui.folder = null
        }
        compose.waitForIdle()
        assertEquals(bothDark, bars())

        // Edit mode keeps the wallpaper's; a dialog's scrim doesn't.
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        assertEquals(bothDark, bars())
        compose.runOnUiThread { dimmed = true }
        compose.waitForIdle()
        assertEquals(bothLight, bars())
    }
}
