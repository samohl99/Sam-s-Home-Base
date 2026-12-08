package com.homebase.launcher.pin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.homebase.launcher.settings.OneUiTheme
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.widgets.WidgetPreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The "Add to Home screen" card on its own: a shortcut's and a widget's preview, both buttons, and
 * a tap outside the card cancelling; in Spanish as on the phone, light and dark.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class PinRequestCardTest {

    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private val chatShortcut = PinPreview.Shortcut(
        label = "Ana",
        icon = drawn(192, 192, 0xFF3FA66B.toInt(), 0xFF2E7D4F.toInt(), round = true),
        appIcon = Fixtures.others[5].icon,
    )

    private val weatherWidget = PinPreview.Widget(
        label = "Previsión",
        appIcon = Fixtures.others[6].icon,
        preview = WidgetPreview.Image(drawn(720, 360, 0xFF4FB3F6.toInt(), 0xFF1F6FB5.toInt(), round = false)),
        spanX = 4,
        spanY = 2,
        widthDp = 344f,
        heightDp = 196f,
        info = null,
    )

    private fun show(preview: PinPreview, dark: Boolean = false) {
        compose.setContent {
            OneUiTheme(dark = dark) {
                Box(Modifier.fillMaxSize().background(Fixtures.Wallpaper)) {
                    PinRequestCard(preview, onAdd = { calls += "add" }, onCancel = { calls += "cancel" })
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun shortcut_showsItsNameAndBothButtons_addAdds() {
        show(chatShortcut)
        compose.onNodeWithText("Add to Home screen").assertIsDisplayed()
        compose.onNodeWithText("Ana").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Add").performClick()
        assertEquals(listOf("add"), calls)
    }

    @Test
    fun cancel_andATapOutsideTheCard_cancel_aTapOnTheCardDoesNot() {
        show(chatShortcut)
        compose.onNodeWithText("Cancel").performClick()
        // Near the top: the dim.
        compose.onRoot().performTouchInput { click(percentOffset(0.5f, 0.1f)) }
        // On the card's title: nothing.
        compose.onNodeWithText("Add to Home screen").performClick()
        assertEquals(listOf("cancel", "cancel"), calls)
    }

    @Test
    fun widget_showsItsNameAndSizeInCells() {
        show(weatherWidget)
        compose.onNodeWithText("Previsión").assertIsDisplayed()
        compose.onNodeWithText("4 × 2").assertIsDisplayed()
        compose.onNodeWithText("Add").performClick()
        assertEquals(listOf("add"), calls)
    }

    @Test
    @Config(qualifiers = "es-rES-w384dp-h832dp-420dpi")
    fun screenshot_shortcut_es() {
        show(chatShortcut)
        compose.onNodeWithText("Añadir a pantalla Inicio").assertIsDisplayed()
        compose.onNodeWithText("Añadir").assertIsDisplayed()
        compose.onNodeWithText("Cancelar").assertIsDisplayed()
        compose.onRoot().saveAs("pin_4_card_shortcut_es")
    }

    @Test
    @Config(qualifiers = "es-rES-w384dp-h832dp-420dpi")
    fun screenshot_widget_es_dark() {
        show(weatherWidget, dark = true)
        compose.onNodeWithText("Añadir").assertIsDisplayed()
        compose.onRoot().saveAs("pin_5_card_widget_es_dark")
    }

    private fun drawn(w: Int, h: Int, from: Int, to: Int, round: Boolean): ImageBitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), from, to, Shader.TileMode.CLAMP)
        val canvas = Canvas(bitmap)
        if (round) {
            canvas.drawCircle(w / 2f, h / 2f, minOf(w, h) / 2f - 4f, paint)
        } else {
            canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 48f, 48f, paint)
            paint.shader = null
            paint.color = android.graphics.Color.WHITE
            paint.textSize = h * 0.3f
            canvas.drawText("21°", w * 0.08f, h * 0.45f, paint)
            paint.textSize = h * 0.12f
            canvas.drawText("Soleado", w * 0.08f, h * 0.65f, paint)
        }
        return bitmap.asImageBitmap()
    }
}
