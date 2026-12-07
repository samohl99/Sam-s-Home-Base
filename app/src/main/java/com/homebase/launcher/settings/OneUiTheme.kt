package com.homebase.launcher.settings

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One UI 8's settings colours, light and dark (measured from Galaxy screenshots). */
@Immutable
data class OneUiColors(
    val isDark: Boolean,
    /** Screen background behind the cards. */
    val background: Color,
    /** Rounded list cards. */
    val card: Color,
    val text: Color,
    /** Grey explanation text under a title. */
    val secondaryText: Color,
    /** Blue: current values, links, buttons, switches. */
    val accent: Color,
    val divider: Color,
    val switchTrackOff: Color,
    val switchThumbOff: Color,
    val sliderTrack: Color,
    /** Press highlight. */
    val ripple: Color,
    /** Dims the screen behind dialogs. */
    val scrim: Color,
    /** Placeholder for app icons that are still loading, empty states. */
    val placeholder: Color,
) {
    companion object {
        val Light = OneUiColors(
            isDark = false,
            background = Color(0xFFF6F6F6),
            card = Color(0xFFFFFFFF),
            text = Color(0xFF0D0D0D),
            secondaryText = Color(0xFF737373),
            accent = Color(0xFF0381FE),
            divider = Color(0xFFE5E5E5),
            switchTrackOff = Color(0xFFD3D3D3),
            switchThumbOff = Color(0xFFFFFFFF),
            sliderTrack = Color(0xFFDCDCDC),
            ripple = Color(0xFF000000),
            scrim = Color(0x66000000),
            placeholder = Color(0xFFECECEC),
        )

        val Dark = OneUiColors(
            isDark = true,
            background = Color(0xFF000000),
            card = Color(0xFF171717),
            text = Color(0xFFF5F5F5),
            secondaryText = Color(0xFF9E9E9E),
            accent = Color(0xFF3E91FF),
            divider = Color(0xFF2C2C2C),
            switchTrackOff = Color(0xFF474747),
            switchThumbOff = Color(0xFFE6E6E6),
            sliderTrack = Color(0xFF3A3A3A),
            ripple = Color(0xFFFFFFFF),
            scrim = Color(0x99000000),
            placeholder = Color(0xFF2A2A2A),
        )
    }
}

/** One UI 8's settings type scale. Sizes are One UI's; the font is the phone's (SamsungOne on Galaxy). */
object OneUiType {
    val expandedTitle = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Normal)
    val toolbarTitle = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val rowTitle = TextStyle(fontSize = 17.sp, lineHeight = 22.sp)
    val rowSummary = TextStyle(fontSize = 14.sp, lineHeight = 19.sp)
    val subheader = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
    val button = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val dialogTitle = TextStyle(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
    val dialogBody = TextStyle(fontSize = 15.sp, lineHeight = 21.sp)
    val appLabel = TextStyle(fontSize = 12.sp, lineHeight = 15.sp)
}

/** One UI 8's settings sizes. */
object OneUiDimens {
    val CardRadius = 26.dp
    val CardMargin = 12.dp
    val CardGap = 16.dp
    val RowPaddingH = 22.dp
    val RowPaddingV = 15.dp
    val RowMinHeight = 60.dp
    val ToolbarHeight = 56.dp

    /** The expanded app bar, as a fraction of the window height (status bar included). */
    const val ExpandedAppBarFraction = 0.36f
}

val LocalOneUiColors = compositionLocalOf { OneUiColors.Light }

/**
 * Insets the settings screens pad for. Null means the real window insets (safe drawing);
 * tests pass fixed insets so screenshots show where the status and gesture bars go.
 */
val LocalSettingsInsets = staticCompositionLocalOf<WindowInsets?> { null }

@Composable
fun OneUiTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) OneUiColors.Dark else OneUiColors.Light
    CompositionLocalProvider(
        LocalOneUiColors provides colors,
        LocalIndication provides ripple(color = colors.ripple),
        LocalTextSelectionColors provides TextSelectionColors(colors.accent, colors.accent.copy(alpha = 0.3f)),
        content = content,
    )
}
