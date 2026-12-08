package com.homebase.launcher.widgets

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.homebase.launcher.settings.OneUiColors

/** One UI 8's neutral colours for the widget picker and the widget menu (light and dark mode). */
@Immutable
data class WidgetPalette(
    val sheet: Color,
    val card: Color,
    val cardPressed: Color,
    val field: Color,
    val previewStage: Color,
    val text: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val disabled: Color,
    val handle: Color,
    val menu: Color,
    val scrim: Color,
) {
    companion object {
        val Light = WidgetPalette(
            sheet = Color(0xFFF2F2F2),
            card = Color(0xFFFFFFFF),
            cardPressed = Color(0xFFE9E9E9),
            field = Color(0xFFFFFFFF),
            previewStage = Color(0xFFE4E6EA),
            text = Color(0xFF111111),
            textSecondary = Color(0xFF7A7A7A),
            // One accent per mode across the app: light mode's blue, as in Ajustes and the Apps screen.
            accent = OneUiColors.Light.accent,
            onAccent = Color.White,
            disabled = Color(0xFFBDBDBD),
            handle = Color(0xFFC4C4C4),
            menu = Color(0xFFFCFCFC),
            scrim = Color.Black.copy(alpha = 0.35f),
        )
        val Dark = WidgetPalette(
            sheet = Color(0xFF111111),
            card = Color(0xFF232323),
            cardPressed = Color(0xFF303030),
            field = Color(0xFF232323),
            previewStage = Color(0xFF34373C),
            text = Color(0xFFF7F7F7),
            textSecondary = Color(0xFF9A9A9A),
            accent = OneUiColors.Dark.accent,
            onAccent = Color.White,
            disabled = Color(0xFF4A4A4A),
            handle = Color(0xFF5A5A5A),
            menu = Color(0xFF262626),
            scrim = Color.Black.copy(alpha = 0.45f),
        )
    }
}

/** The palette for the phone's light or dark mode. */
@Composable
fun widgetPalette(): WidgetPalette = if (isSystemInDarkTheme()) WidgetPalette.Dark else WidgetPalette.Light

/** One UI's "sine out" deceleration, used for sheets and menus opening. */
internal val OneUiDecelerate = CubicBezierEasing(0.17f, 0.17f, 0f, 1f)

/** One UI's "sine in-out", used for sheets closing. */
internal val OneUiStandard = CubicBezierEasing(0.33f, 0f, 0.3f, 1f)
