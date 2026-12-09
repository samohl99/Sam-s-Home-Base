package com.homebase.launcher.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import com.homebase.launcher.R
import com.homebase.launcher.ui.GridContent

/** The app badge on a pinned shortcut's icon, as a fraction of the icon (Launcher3's 0.444, a little smaller like One UI's). */
private const val AppBadgeFraction = 0.4f

/**
 * A pinned shortcut's icon as the home screen draws it: the shortcut's own icon with its app's
 * icon as a small badge at the bottom right (no badge when the app's icon stands in for a missing
 * shortcut icon). Grey when [greyed].
 */
@Composable
fun ShortcutIconImage(icon: ImageBitmap?, appIcon: ImageBitmap?, greyed: Boolean, modifier: Modifier = Modifier) {
    val filter = if (greyed) PausedIconFilter else null
    Box(modifier) {
        val main = icon ?: appIcon
        if (main != null) {
            Image(main, contentDescription = null, colorFilter = filter, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(30)))
        }
        if (icon != null && appIcon != null) {
            Image(
                appIcon,
                contentDescription = null,
                colorFilter = filter,
                modifier = Modifier.align(Alignment.BottomEnd).fillMaxSize(AppBadgeFraction),
            )
        }
    }
}

/**
 * A shortcut another app pinned, on a grid page: its icon (see [ShortcutIconImage]) and short
 * label, like an app. Grey while the app turned it off or the app is paused; TalkBack then says
 * it isn't available (or paused).
 */
@Composable
fun PinnedShortcutItem(
    content: GridContent.Shortcut,
    onClick: (Rect) -> Unit,
    onLongClick: ((Rect) -> Unit)?,
    modifier: Modifier = Modifier,
    iconSize: Dp = HomeDimens.IconSize,
    labelStyle: TextStyle = HomeLabelStyle,
) {
    val shortcut = content.shortcut
    val unavailable = stringResource(R.string.pin_shortcut_unavailable_state)
    LauncherItem(
        label = shortcut.label,
        onClick = onClick,
        onLongClick = onLongClick,
        // A turned-off shortcut says so; a paused app's shortcut says it's paused (LauncherItem).
        modifier = if (shortcut.enabled) modifier else modifier.semantics { stateDescription = unavailable },
        iconSize = iconSize,
        labelStyle = labelStyle,
        paused = shortcut.enabled && content.app?.paused == true,
    ) {
        ShortcutIconImage(shortcut.icon, content.app?.icon, content.greyed, Modifier.size(iconSize))
    }
}
