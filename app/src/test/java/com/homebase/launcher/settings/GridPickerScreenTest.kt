package com.homebase.launcher.settings

import android.graphics.Bitmap
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The grid pickers in Spanish on an S26+: the whole title shows, and the previews look like the real screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "es-rES-w384dp-h832dp-420dpi")
class GridPickerScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun appsGridTitle_isShownWhole_notCutOff() {
        compose.setContent {
            CompositionLocalProvider(LocalSettingsInsets provides WindowInsets(top = 39.dp, bottom = 17.dp)) {
                OneUiTheme(dark = false) {
                    GridPickerScreen(GridKind.APPS, columns = 4, rows = 6, onSave = { _, _ -> }, onCancel = {})
                }
            }
        }
        val title = context.getString(R.string.settings_apps_grid)
        assertTrue(title, title.length > 35) // long in Spanish: "Cuadrícula de la pantalla Aplicaciones"
        val layout = compose.onNode(hasText(title)).textLayout()
        assertFalse(layout.hasVisualOverflow)
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
    }

    @Test
    fun appsPreview_hasTheSearchPillAtTheBottom_likeTheAppsScreen() {
        val preview = capture(GridKind.APPS)
        val w = preview.width
        val h = preview.height
        // A plain, lighter band (the pill) across the middle near the bottom...
        val y = (h * 0.921f).toInt()
        val pill = (w * 3 / 10 until w * 7 / 10).map { preview.getPixel(it, y) }
        assertTrue(pill.distinct().size <= 2)
        assertTrue(luminance(pill.first()) > luminance(preview.getPixel(w / 2, (h * 0.975f).toInt())) + 0.05f)
        // ...and nothing like it at the top, where the first row of apps is.
        val top = (w * 3 / 10 until w * 7 / 10).map { preview.getPixel(it, (h * 0.08f + h * 0.77f / 6 * 0.3f).toInt()) }
        assertTrue(top.distinct().size > 2)
    }

    @Test
    fun homePreview_marksTheMainPageWithAHouse() {
        val preview = capture(GridKind.HOME)
        val w = preview.width.toFloat()
        val h = preview.height.toFloat()
        val r = w * 0.009f
        val gap = r * 5f
        val y = h * 0.835f
        /** Lit pixels around the dot at [index] (of three, centred). */
        fun lit(index: Int): Int {
            val cx = w / 2f + (index - 1) * gap
            var n = 0
            for (x in (cx - 2.5f * r).toInt()..(cx + 2.5f * r).toInt()) {
                for (yy in (y - 2.5f * r).toInt()..(y + 2.5f * r).toInt()) {
                    if (luminance(preview.getPixel(x, yy)) > 0.45f) n++
                }
            }
            return n
        }
        // The house (page 1) is bigger than the plain dot of page 2; page 3, the widget page, is current.
        assertTrue("house ${lit(0)} vs dot ${lit(1)}", lit(0) > lit(1) * 1.5f)
        assertTrue(lit(2) > 0)
    }

    private fun capture(kind: GridKind): Bitmap {
        compose.setContent {
            OneUiTheme(dark = false) {
                GridPreview(kind, columns = 4, rows = 6, modifier = Modifier.size(216.dp, 468.dp).testTag("preview"))
            }
        }
        return compose.onNodeWithTag("preview").captureToImage().asAndroidBitmap()
    }

    private fun luminance(argb: Int): Float {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
}

/** The node's text layout, through the semantics action Compose offers for that. */
private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    return layouts.single()
}
