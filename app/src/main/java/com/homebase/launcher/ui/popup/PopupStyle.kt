package com.homebase.launcher.ui.popup

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.homebase.launcher.settings.OneUiColors

/**
 * One UI 8 surface colours for menus, open folders and pickers, light or dark with the system
 * theme. One UI's menus and folders are frosted cards over a dimmed home screen: what's behind
 * them is blurred out of sight. Compose can't blur what's behind a card, so they're opaque instead
 * (a translucent one lets the icons behind show through, legibly).
 */
@Immutable
data class PopupColors(
    /** The app menu card (opaque). */
    val card: Color,
    /** An open folder's panel (opaque), before the folder's own colour tints it. */
    val folder: Color,
    /** Full-height sheets (app picker). */
    val sheet: Color,
    /** Search fields and tiles on [sheet] or [folder]. */
    val field: Color,
    val text: Color,
    val secondaryText: Color,
    val icon: Color,
    val divider: Color,
    /** One UI's blue, for check marks. */
    val accent: Color,
    /** Over the home screen behind a menu. */
    val menuDim: Color,
    /** Over the home screen behind an open folder or a sheet. */
    val folderDim: Color,
    val isDark: Boolean,
) {
    companion object {
        val Light = PopupColors(
            card = Color(0xFFF9F9FA),
            folder = Color(0xFFF2F2F4),
            sheet = Color(0xFFF7F7F7),
            field = Color(0xFFEAEAEC),
            text = Color(0xFF111111),
            secondaryText = Color(0xFF6B6B6B),
            icon = Color(0xFF2E2E2E),
            divider = Color(0x1F000000),
            // One accent per mode across the app: light mode's blue, as in Ajustes and the Apps screen.
            accent = OneUiColors.Light.accent,
            menuDim = Color(0x33000000),
            folderDim = Color(0x66000000),
            isDark = false,
        )

        val Dark = PopupColors(
            card = Color(0xFF262628),
            folder = Color(0xFF1E1E20),
            sheet = Color(0xFF111111),
            field = Color(0xFF2A2A2C),
            text = Color(0xFFF2F2F2),
            secondaryText = Color(0xFFA6A6A6),
            icon = Color(0xFFE8E8E8),
            divider = Color(0x29FFFFFF),
            accent = OneUiColors.Dark.accent,
            menuDim = Color(0x4D000000),
            folderDim = Color(0x80000000),
            isDark = true,
        )
    }
}

/** The colours for the current system theme (light or dark mode). */
@Composable
fun popupColors(): PopupColors = if (isSystemInDarkTheme()) PopupColors.Dark else PopupColors.Light

/** One UI's standard deceleration curve for things appearing. */
val OneUiEaseOut = CubicBezierEasing(0.22f, 0.25f, 0f, 1f)

/** For things going away. */
val OneUiEaseIn = CubicBezierEasing(0.33f, 0f, 0.83f, 0.83f)

/**
 * Shows the last non-null [target] and animates a 0..1 progress: up to 1 when a target appears,
 * back to 0 (still showing the old one) when it goes to null, then removes it. [content] gets the
 * progress as a lambda so it can be read in layout or draw without recomposing.
 */
@Composable
fun <T : Any> AnimatedOverlay(
    target: T?,
    enter: AnimationSpec<Float> = tween(220, easing = OneUiEaseOut),
    exit: AnimationSpec<Float> = tween(150, easing = OneUiEaseIn),
    content: @Composable (value: T, progress: () -> Float) -> Unit,
) {
    var shown by remember { mutableStateOf<T?>(null) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(target) {
        if (target != null) {
            if (shown != null && shown != target) progress.snapTo(0f)
            shown = target
            progress.animateTo(1f, enter)
        } else if (shown != null) {
            progress.animateTo(0f, exit)
            shown = null
        }
    }
    val current = target ?: shown ?: return
    key(current) {
        content(current) { progress.value }
    }
}
