package com.homebase.launcher.ui.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.WidgetMenuRequest
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
import com.homebase.launcher.widgets.WidgetRecordingActions
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The edit mode bar's and the widget menu's labels in Spanish, the phone's language, with the
 * default font size and a larger one (1.3): each fits, on as many lines as it may take, without
 * being cut off or ellipsized ("Fondos de pantalla y estilo", "Información de aplicación").
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "es-rES-w384dp-h832dp-420dpi")
class LabelOverflowTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val ui = HomeUiState()
    private val host = FakeWidgetHost()

    private fun show(fontScale: Float) {
        val model = Fixtures.model(layout = WidgetFixtures.layout(), settings = HomeSettings())
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalWidgetHost provides host,
            ) {
                HomeScreenContent(
                    model = model,
                    ui = ui,
                    pagerState = rememberPagerState(initialPage = HomePages.WIDGET_PAGE, pageCount = { HomePages.pageCount(model.layout, ui) }),
                    actions = WidgetRecordingActions(),
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = 39.dp, bottom = 17.dp),
                )
            }
        }
        compose.waitForIdle()
    }

    /** The laid-out text of the label [text] (the text node itself, not the button it's merged into). */
    private fun layoutOf(text: String): TextLayoutResult {
        val node = compose.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        val get = checkNotNull(node.config[SemanticsActions.GetTextLayoutResult].action)
        assertTrue(get(results))
        return results.single()
    }

    private fun assertFits(text: String, scale: Float) {
        val layout = layoutOf(text)
        assertFalse("\"$text\" at font scale $scale is cut off (${layout.lineCount} lines)", layout.hasVisualOverflow)
        // And nothing hidden behind an ellipsis.
        for (line in 0 until layout.lineCount) {
            assertFalse("\"$text\" at font scale $scale ends in an ellipsis", layout.isLineEllipsized(line))
        }
    }

    private val editLabels = listOf(R.string.edit_wallpaper, R.string.edit_themes, R.string.edit_widgets, R.string.edit_settings)
    private val menuLabels = listOf(R.string.widgets_menu_remove, R.string.widgets_menu_settings, R.string.widgets_menu_app_info)

    private fun editModeBar(scale: Float) {
        show(scale)
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        compose.onRoot().saveAs("labels_edit_bar_es_${(scale * 10).toInt()}")
        editLabels.forEach { assertFits(context.getString(it), scale) }
    }

    private fun widgetMenu(scale: Float) {
        show(scale)
        compose.runOnUiThread { ui.widgetMenu = WidgetMenuRequest("item:clock", WidgetFixtures.CLOCK, Rect(60f, 300f, 940f, 700f)) }
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        compose.onRoot().saveAs("labels_widget_menu_es_${(scale * 10).toInt()}")
        menuLabels.forEach { assertFits(context.getString(it), scale) }
    }

    @Test
    fun editModeBar_spanish_defaultFontSize() = editModeBar(1.0f)

    @Test
    fun editModeBar_spanish_largeFontSize() = editModeBar(1.3f)

    @Test
    fun widgetMenu_spanish_defaultFontSize() = widgetMenu(1.0f)

    @Test
    fun widgetMenu_spanish_largeFontSize() = widgetMenu(1.3f)
}
