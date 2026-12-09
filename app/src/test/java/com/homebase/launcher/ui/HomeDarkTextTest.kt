package com.homebase.launcher.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.PinnedShortcut
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.components.HomeDarkTextColor
import com.homebase.launcher.ui.components.HomeLabelStyle
import com.homebase.launcher.ui.components.HomeLabelStyleDark
import com.homebase.launcher.ui.components.LocalHomeDarkText
import com.homebase.launcher.ui.home.pageDotColors
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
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

/**
 * On a light wallpaper (it says dark text suits it) the home pages' own labels, page dots and
 * hints turn dark grey without a shadow, as One UI 8 draws them, and back to white with a shadow
 * while something darkens the wallpaper or the wallpaper is dark. Ring labels, which partly sit
 * over the planet art, stay white. Screenshots: app/build/screenshots/dark_text_*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class HomeDarkTextTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val host = FakeWidgetHost()
    private var wallpaperDark by mutableStateOf(true)
    private var dimmed by mutableStateOf(false)

    // ---- The rule ----

    @Test
    fun darkText_onlyOnALightWallpaper_withNothingDarkeningIt() {
        assertTrue(homeDarkText(wallpaperDarkText = true, drawerProgress = 0f, folderOpen = false, sheetOpen = false))
        assertFalse(homeDarkText(wallpaperDarkText = false, drawerProgress = 0f, folderOpen = false, sheetOpen = false))
        // The Apps screen once it's past half open, an open folder, a sheet, a dialog's scrim.
        assertTrue(homeDarkText(wallpaperDarkText = true, drawerProgress = 0.5f, folderOpen = false, sheetOpen = false))
        assertFalse(homeDarkText(wallpaperDarkText = true, drawerProgress = 0.6f, folderOpen = false, sheetOpen = false))
        assertFalse(homeDarkText(wallpaperDarkText = true, drawerProgress = 0f, folderOpen = true, sheetOpen = false))
        assertFalse(homeDarkText(wallpaperDarkText = true, drawerProgress = 0f, folderOpen = false, sheetOpen = true))
        assertFalse(homeDarkText(wallpaperDarkText = true, drawerProgress = 0f, folderOpen = false, sheetOpen = false, dimmed = true))
    }

    @Test
    fun theStyles() {
        assertEquals(Color(0xFF2A2A2A), HomeDarkTextColor)
        assertEquals(HomeDarkTextColor, HomeLabelStyleDark.color)
        assertNull(HomeLabelStyleDark.shadow)
        assertEquals(HomeLabelStyle.fontSize, HomeLabelStyleDark.fontSize)
        // The usual style is unchanged: white with a shadow.
        assertEquals(Color.White, HomeLabelStyle.color)
        assertTrue(HomeLabelStyle.shadow != null)

        assertEquals(HomeDarkTextColor, pageDotColors(darkText = true).active)
        assertEquals(HomeDarkTextColor.copy(alpha = 0.4f), pageDotColors(darkText = true).inactive)
        assertEquals(Color.White, pageDotColors(darkText = false).active)
        assertEquals(Color.White.copy(alpha = 0.45f), pageDotColors(darkText = false).inactive)
    }

    // ---- On the home screen ----

    private val chatApp = Fixtures.others[5]
    private val chat = PinnedShortcut(
        ref = Refs.shortcut(chatApp.packageName, "chat", chatApp.userSerial),
        packageName = chatApp.packageName,
        id = "chat",
        user = chatApp.user,
        userSerial = chatApp.userSerial,
        label = "Chat",
        icon = null,
        activity = chatApp.component,
    )

    /** The first grid page: an app (C1), a folder ("Social") and a pinned shortcut ("Chat"). */
    private val items = listOf(
        GridItem("item:app", Fixtures.others[0].key, 0, 0),
        GridItem("item:folder", WidgetFixtures.gridFolder.id, 1, 0),
        GridItem("item:chat", chat.ref, 2, 0),
    )

    private fun show(layout: HomeLayout = WidgetFixtures.layout(items), page: Int = HomePages.WIDGET_PAGE, gridPage: (@androidx.compose.runtime.Composable (Int) -> Unit)? = null) {
        val model = buildHomeModel(
            apps = Fixtures.allApps,
            saved = mapOf(
                HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, Fixtures.ringA[0].key),
                HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, Fixtures.ringB[0].key),
            ),
            layout = layout,
            settings = HomeSettings(),
            badges = emptyMap(),
            shortcuts = mapOf(chat.ref to chat),
        )
        compose.setContent {
            val pagerState = rememberPagerState(initialPage = page, pageCount = { HomePages.pageCount(model.layout, ui) })
            CompositionLocalProvider(LocalWidgetHost provides host) {
                HomeScreenContent(
                    model = model,
                    ui = ui,
                    pagerState = pagerState,
                    actions = RecordingActions(),
                    widgetPage = gridPage,
                    wallpaperDarkIcons = { wallpaperDark },
                    dimmed = { dimmed },
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LightWallpaper)
                        .padding(top = 39.dp, bottom = 17.dp),
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun onALightWallpaper_gridLabelsAndDotsAreDarkGrey_ringLabelsStayWhite() {
        show()
        for (label in listOf("C1", WidgetFixtures.gridFolder.name, "Chat")) {
            val style = styleOf(label)
            assertEquals(label, HomeDarkTextColor, style.color)
            assertNull(label, style.shadow)
        }
        // Page 1's ring (off screen, but composed).
        assertEquals(Color.White, styleOf("A1", onScreen = false).color)
        assertTrue(dotsHave { it.isDarkGrey() })
        assertFalse(dotsHave { it.isWhite() })
        compose.onRoot().saveAs("dark_text_1_grid_page")

        // The wallpaper changes to a dark one.
        compose.runOnUiThread { wallpaperDark = false }
        compose.waitForIdle()
        for (label in listOf("C1", WidgetFixtures.gridFolder.name, "Chat")) {
            assertEquals(label, HomeLabelStyle, styleOf(label))
        }
        assertTrue(dotsHave { it.isWhite() })
        assertFalse(dotsHave { it.isDarkGrey() })
    }

    @Test
    fun theEmptyPageAndEmptySlotHints_followToo() {
        show(layout = Fixtures.layout(), page = 0)
        val slotHint = str(R.string.widgets_slot_add)
        assertEquals(HomeDarkTextColor.copy(alpha = 0.7f), styleOf(slotHint).color)
        val pageHint = str(R.string.widgets_page_empty)
        assertEquals(HomeDarkTextColor.copy(alpha = 0.92f), styleOf(pageHint, onScreen = false).color)
        compose.onRoot().saveAs("dark_text_2_page1")

        compose.runOnUiThread { wallpaperDark = false }
        compose.waitForIdle()
        assertEquals(Color.White.copy(alpha = 0.7f), styleOf(slotHint).color)
        assertEquals(Color.White.copy(alpha = 0.92f), styleOf(pageHint, onScreen = false).color)
    }

    @Test
    fun whateverDarkensTheWallpaper_bringsBackWhite() {
        var dark: Boolean? = null
        show(gridPage = { _ ->
            dark = LocalHomeDarkText.current
            Box(Modifier.fillMaxSize())
        })
        fun check(expected: Boolean, change: () -> Unit) {
            compose.runOnUiThread(change)
            compose.waitForIdle()
            assertEquals(expected, dark)
        }
        assertEquals(true, dark)
        check(false) { ui.folder = FolderRequest(WidgetFixtures.gridFolder.id, Rect.Zero, ItemSource.Grid("item:folder")) }
        check(true) { ui.folder = null }
        check(false) { ui.sheet = SheetRequest.Widgets() }
        check(true) { ui.sheet = null }
        check(false) { dimmed = true }
        check(true) { dimmed = false }
        // The Apps screen: the pages have nearly faded by half open.
        check(true) { ui.drawer.dragBy(0.4f) }
        check(false) { ui.drawer.dragBy(0.3f) }
        check(true) { ui.drawer.dragBy(-0.7f) }
        // Edit mode doesn't darken it.
        check(true) { ui.editMode = true }
        check(false) { wallpaperDark = false }
    }

    // ---- Helpers ----

    /** The text style of the on-screen text [text] (the first one, with [onScreen] false). */
    private fun styleOf(text: String, onScreen: Boolean = true): TextStyle {
        val width = compose.onRoot().fetchSemanticsNode().size.width
        val node = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes()
            .first { !onScreen || (!it.boundsInRoot.isEmpty && it.boundsInRoot.center.x in 0f..width.toFloat()) }
        val results = mutableListOf<TextLayoutResult>()
        compose.runOnUiThread { node.config[SemanticsActions.GetTextLayoutResult].action!!(results) }
        return results.first().layoutInput.style
    }

    /** Whether some pixel of the page dots (on page 3 of 3) passes [test]. */
    private fun dotsHave(test: (Int) -> Boolean): Boolean {
        val dots = compose.onNodeWithContentDescription(str(R.string.drawer_page, 3, 3)).captureToImage().asAndroidBitmap()
            .copy(Bitmap.Config.ARGB_8888, false)
        val pixels = IntArray(dots.width * dots.height)
        dots.getPixels(pixels, 0, dots.width, 0, 0, dots.width, dots.height)
        return pixels.any(test)
    }

    private fun Int.channels() = Triple((this shr 16) and 0xFF, (this shr 8) and 0xFF, this and 0xFF)

    private fun Int.isWhite(): Boolean = channels().let { (r, g, b) -> r > 240 && g > 240 && b > 240 }

    private fun Int.isDarkGrey(): Boolean = channels().let { (r, g, b) -> r < 80 && g < 80 && b < 80 }

    private fun str(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)

    private companion object {
        /** A pale, pastel wallpaper (One UI picks dark text for it). */
        val LightWallpaper = Brush.verticalGradient(listOf(Color(0xFFF4EFE6), Color(0xFFE3ECF5)))
    }
}
