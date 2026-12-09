package com.homebase.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import kotlinx.coroutines.CoroutineScope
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

/**
 * TalkBack's way into what a long press or a swipe on empty space opens: the page dots' actions
 * ("Edit Home screen", "Wallpaper and style", "Widgets", "Settings", "Apps screen") and their long
 * press, on the real home screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class HomeActionsAccessibilityTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private val actions = object : RecordingActions() {
        override fun openWallpaperPicker() {
            calls += "wallpaper"
        }
    }

    private fun show() {
        val model = Fixtures.model()
        compose.setContent {
            pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) })
            scope = rememberCoroutineScope()
            HomeScreenContent(
                model = model,
                ui = ui,
                pagerState = pagerState,
                actions = actions,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Fixtures.Wallpaper)
                    .padding(top = 39.dp, bottom = 17.dp),
            )
        }
        compose.waitForIdle()
    }

    /** The page dots, as TalkBack finds them on page [page] of [pages]. */
    private fun dots(page: Int = 1, pages: Int = 3): SemanticsNodeInteraction =
        compose.onNodeWithContentDescription(str(R.string.drawer_page, page, pages))

    private fun SemanticsNodeInteraction.actionLabels(): List<String> =
        fetchSemanticsNode().config.getOrElse(SemanticsActions.CustomActions) { emptyList() }.map { it.label }

    private fun SemanticsNodeInteraction.runAction(label: String): Boolean {
        val action = fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == label }
        var handled = false
        compose.runOnUiThread { handled = action.action() }
        compose.waitForIdle()
        return handled
    }

    @Test
    fun theDots_offerTheHomeScreensActions() {
        show()
        assertEquals(
            listOf(
                str(R.string.home_edit_action),
                str(R.string.edit_wallpaper),
                str(R.string.edit_widgets),
                str(R.string.edit_settings),
                str(R.string.drawer_apps_screen),
            ),
            dots().actionLabels(),
        )
    }

    @Test
    fun editHomeScreen_opensEditMode() {
        show()
        assertTrue(dots().runAction(str(R.string.home_edit_action)))
        assertTrue(ui.editMode)
        // In edit mode the buttons under the pages do all of it: the dots only say the page.
        assertEquals(emptyList<String>(), dots().actionLabels())
    }

    @Test
    fun theDotsLongPress_opensEditModeToo() {
        show()
        val longClick = dots().fetchSemanticsNode().config[SemanticsActions.OnLongClick]
        assertEquals(str(R.string.home_edit_action), longClick.label)
        dots().performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        assertTrue(ui.editMode)
    }

    @Test
    fun widgets_opensThePicker_forTheGridPageShowing() {
        show()
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(HomePages.WIDGET_PAGE) } }
        compose.waitForIdle()
        assertTrue(dots(page = 3).runAction(str(R.string.edit_widgets)))
        assertEquals(SheetRequest.Widgets(WidgetTarget.PAGE, gridPage = 0), ui.sheet)
    }

    @Test
    fun wallpaperSettingsAndAppsScreen() {
        show()
        assertTrue(dots().runAction(str(R.string.edit_wallpaper)))
        assertTrue(dots().runAction(str(R.string.edit_settings)))
        assertEquals(listOf("wallpaper", "openHomeSettings"), actions.calls)

        assertTrue(dots().runAction(str(R.string.drawer_apps_screen)))
        assertTrue(ui.drawer.isOpen)
        assertFalse(ui.editMode)
        assertNull(ui.sheet)
    }

    @Test
    fun notWhileSomethingCoversTheHomePages() {
        show()
        val dots = dots()
        val edit = dots.fetchSemanticsNode().config[SemanticsActions.CustomActions].first()
        // Selection mode started since TalkBack read the actions: running one does nothing.
        compose.runOnUiThread { ui.startSelection(SelectSurface.HOME, Fixtures.dockApps[0].key, ItemSource.Dock(0)) }
        var handled = true
        compose.runOnUiThread { handled = edit.action() }
        assertFalse(handled)
        assertFalse(ui.editMode)
        compose.waitForIdle()
        // And while it lasts the dots offer none.
        assertEquals(emptyList<String>(), dots.actionLabels())
    }

    @Test
    @Config(qualifiers = "es-w384dp-h832dp-420dpi")
    fun inSpanish() {
        show()
        assertEquals(
            listOf("Editar pantalla Inicio", "Fondos de pantalla y estilo", "Widgets", "Ajustes", "Pantalla Aplicaciones"),
            dots().actionLabels(),
        )
    }

    private fun str(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)
}
