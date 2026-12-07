package com.homebase.launcher.ui.drawer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** One UI 8 Apps screen sizes on a Galaxy S26+ (384 dp wide). */
internal object DrawerDimens {
    /** Gap between the status bar and the first row of apps. */
    val GridTop = 20.dp

    /** Left and right margin of the app grid. */
    val GridSide = 16.dp

    /** Row of page dots between the grid and the search bar. */
    val DotsHeight = 28.dp

    /** The search pill at the bottom. */
    val BarHeight = 52.dp
    val BarSide = 20.dp
    val BarBottom = 14.dp
    val BarIcon = 22.dp

    /** How far the apps rise while the screen opens. */
    val Rise = 56.dp

    /** Wallpaper blur when fully open (window blur-behind radius). */
    val MaxBlur = 36.dp

    /** Scrim over the wallpaper when fully open: lighter with blur, darker without. */
    const val DimWithBlur = 0.42f
    const val DimWithoutBlur = 0.64f

    /** Extra scrim while searching. */
    const val SearchDim = 0.12f

    /** Swiping this fraction of the screen height closes it fully (same as opening, see HomeScreen). */
    const val Travel = 0.4f

    /** The apps screen reopens on the page it was left on if closed for less than this. */
    const val KeepPageMillis = 60_000L
}

/** One UI colours used on the Apps screen. */
internal object DrawerColors {
    /** The search pill: frosted white over the blurred wallpaper. */
    val Pill = Color.White.copy(alpha = 0.17f)
    val PillIcon = Color.White.copy(alpha = 0.92f)
    val PillHint = Color.White.copy(alpha = 0.72f)

    /** Search result cards. */
    val Card = Color.White.copy(alpha = 0.1f)
    val SectionTitle = Color.White.copy(alpha = 0.7f)

    /** One UI's accent blue (text cursor, selected menu option). */
    val AccentDark = Color(0xFF3E91FF)
    val AccentLight = Color(0xFF0381FE)
}

/** One UI popup menu colours, light or dark like the system. */
@Immutable
internal data class MenuColors(val background: Color, val text: Color, val accent: Color)

@Composable
internal fun menuColors(): MenuColors =
    if (isSystemInDarkTheme()) {
        MenuColors(background = Color(0xFF252525), text = Color(0xFFFAFAFA), accent = DrawerColors.AccentDark)
    } else {
        MenuColors(background = Color(0xFFFCFCFC), text = Color(0xFF111111), accent = DrawerColors.AccentLight)
    }
