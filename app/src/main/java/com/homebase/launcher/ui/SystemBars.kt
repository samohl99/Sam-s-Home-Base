package com.homebase.launcher.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.distinctUntilChanged

/** Whether the status bar's and the navigation bar's icons are dark (for a light background behind them). */
@Immutable
internal data class BarIcons(val darkStatusBar: Boolean, val darkNavigationBar: Boolean)

/** Past this open fraction the Apps screen's dim is behind the status bar, so its icons turn light. */
internal const val DrawerLightIconsProgress = 0.5f

/**
 * The system bars' icons for what the home screen shows. On the home pages they follow the
 * wallpaper ([wallpaperDarkIcons]: dark on a light wallpaper). Over the Apps screen, an open folder
 * or a [dimmed] screen (a dialog's scrim) the screen behind them is dark, so they turn light, like
 * One UI. Over a sheet (app or widget picker) the status bar shows the dim above the sheet, so it's
 * light; the navigation bar shows the sheet itself, so it follows the sheet's colour: dark icons
 * on the light sheet, light ones in dark mode ([darkTheme]). The long-press menus and edit mode
 * dim the wallpaper only a little, so they keep the wallpaper's icons.
 */
internal fun barIcons(
    wallpaperDarkIcons: Boolean,
    drawerProgress: Float,
    folderOpen: Boolean,
    sheetOpen: Boolean,
    darkTheme: Boolean,
    dimmed: Boolean = false,
): BarIcons = when {
    sheetOpen -> BarIcons(darkStatusBar = false, darkNavigationBar = !darkTheme)
    dimmed || folderOpen || drawerProgress > DrawerLightIconsProgress -> BarIcons(darkStatusBar = false, darkNavigationBar = false)
    else -> BarIcons(wallpaperDarkIcons, wallpaperDarkIcons)
}

/**
 * Whether the home pages draw their own text and dots dark grey (One UI 8 on a light wallpaper):
 * when the wallpaper says dark text suits it ([wallpaperDarkText]) and nothing darkens what's
 * behind them, i.e. exactly when the status bar's icons are dark on the home pages ([barIcons]).
 * The Apps screen past half open (the pages have nearly faded by then), an open folder or sheet,
 * or a dialog's scrim ([dimmed]) bring back the white labels. A long-press menu's light dim keeps
 * them dark, as it keeps the status bar's icons: on a light wallpaper it stays light grey.
 */
internal fun homeDarkText(
    wallpaperDarkText: Boolean,
    drawerProgress: Float,
    folderOpen: Boolean,
    sheetOpen: Boolean,
    dimmed: Boolean = false,
): Boolean = barIcons(wallpaperDarkText, drawerProgress, folderOpen, sheetOpen, darkTheme = false, dimmed = dimmed).darkStatusBar

/**
 * Keeps the window's system bar icons right for [ui] (see [barIcons]), changing them as the Apps
 * screen, a folder or a sheet opens and closes. [wallpaperDarkIcons] and [dimmed] are read as
 * state, so a change of wallpaper colours or a dialog showing applies at once.
 */
@Composable
internal fun SystemBars(ui: HomeUiState, wallpaperDarkIcons: () -> Boolean, dimmed: () -> Boolean = { false }) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    val darkTheme = isSystemInDarkTheme()
    val currentWallpaper by rememberUpdatedState(wallpaperDarkIcons)
    val currentDimmed by rememberUpdatedState(dimmed)
    LaunchedEffect(window, view, ui, darkTheme) {
        snapshotFlow {
            barIcons(
                wallpaperDarkIcons = currentWallpaper(),
                drawerProgress = ui.drawer.progress,
                folderOpen = ui.folder != null,
                sheetOpen = ui.sheet != null,
                darkTheme = darkTheme,
                dimmed = currentDimmed(),
            )
        }
            .distinctUntilChanged()
            .collect { icons ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = icons.darkStatusBar
                    isAppearanceLightNavigationBars = icons.darkNavigationBar
                }
            }
    }
}
