package com.homebase.launcher.ui.folder

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.FolderUi
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.ui.components.HomeLabelStyle
import com.homebase.launcher.ui.components.LauncherItem

/** One UI's folder colours; index 0 is the default frosted white. */
object FolderColors {
    val all: List<Color> = listOf(
        Color.White.copy(alpha = 0.32f),
        Color(0xFFFFFFFF),
        Color(0xFF8FB5FF),
        Color(0xFF7FD6C2),
        Color(0xFFFFD36E),
        Color(0xFFFF9C8A),
        Color(0xFFC9A7FF),
        Color(0xFF3A3A3C),
    )

    fun of(index: Int): Color = all.getOrElse(index) { all[0] }
}

/** A folder as an icon: a rounded tile with its first nine apps in a 3 x 3 grid, plus its name. */
@Composable
fun FolderIcon(
    folder: FolderUi,
    onClick: (Rect) -> Unit,
    onLongClick: ((Rect) -> Unit)?,
    modifier: Modifier = Modifier,
    iconSize: Dp = HomeDimens.IconSize,
    showLabel: Boolean = true,
    labelStyle: TextStyle = HomeLabelStyle,
    badge: Int = 0,
    badgeStyle: BadgeStyle = BadgeStyle.NUMBER,
) {
    LauncherItem(
        label = folder.folder.name,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        iconSize = iconSize,
        showLabel = showLabel,
        labelStyle = labelStyle,
        badge = badge,
        badgeStyle = badgeStyle,
    ) {
        FolderPreview(folder, iconSize)
    }
}

/** The folder tile alone (also used while a folder opens). */
@Composable
fun FolderPreview(folder: FolderUi, size: Dp, modifier: Modifier = Modifier) {
    val corner = size * 0.3f
    val pad = size * 0.14f
    val gap = size * 0.05f
    val mini = (size - pad * 2 - gap * 2) / 3
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(FolderColors.of(folder.folder.color)),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.fillMaxSize().padding(pad), verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in 0 until 3) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (col in 0 until 3) {
                        val app = folder.apps.getOrNull(row * 3 + col)
                        if (app != null) {
                            Image(app.icon, contentDescription = null, modifier = Modifier.size(mini))
                        } else {
                            Spacer(Modifier.size(mini))
                        }
                    }
                }
            }
        }
    }
}
