package com.homebase.launcher.ui.folder

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.FolderUi
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.ui.components.HomeLabelStyle
import com.homebase.launcher.ui.components.LauncherItem

/**
 * One UI's folder colours, by the index saved in [com.homebase.launcher.data.Folder.color].
 * Index 0 is the default frosted glass; the order must not change (it's saved).
 */
object FolderColors {
    val all: List<Color> = listOf(
        Color.White.copy(alpha = 0.30f),
        Color(0xFFF7F7F7),
        Color(0xFF8DB4FF),
        Color(0xFF86D9C0),
        Color(0xFFFFD670),
        Color(0xFFFF9D8C),
        Color(0xFFC7A6FF),
        Color(0xFF3A3A3C),
    )

    fun of(index: Int): Color = all.getOrElse(index) { all[0] }

    /** The colour without its transparency, for tinting an open folder or drawing a swatch. */
    fun solid(index: Int): Color = of(index).copy(alpha = 1f)

    /** Whether [index] is the default frosted glass. */
    fun isDefault(index: Int): Boolean = index !in 1 until all.size
}

/** A folder as an icon: a frosted rounded tile with its first nine apps in a 3 x 3 grid, plus its name. */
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

/**
 * The folder tile alone, One UI 8 style: an icon-shaped (squircle-like) tile of frosted glass
 * (or the folder's colour) with a soft top sheen and a hairline edge, holding up to nine mini icons.
 */
@Composable
fun FolderPreview(folder: FolderUi, size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(size * 0.32f)
    val pad = size * 0.15f
    val gap = size * 0.055f
    val mini = (size - pad * 2 - gap * 2) / 3
    val colorIndex = folder.folder.color
    val glass = FolderColors.isDefault(colorIndex)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(FolderColors.of(colorIndex))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (glass) 0.14f else 0.1f), Color.Transparent)))
            .border(0.75.dp, Color.White.copy(alpha = if (glass) 0.38f else 0.2f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.fillMaxSize().padding(pad), verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in 0 until 3) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (col in 0 until 3) {
                        val app = folder.apps.getOrNull(row * 3 + col)
                        if (app != null) {
                            Image(app.icon, contentDescription = null, filterQuality = FilterQuality.Medium, modifier = Modifier.size(mini))
                        } else {
                            Spacer(Modifier.size(mini))
                        }
                    }
                }
            }
        }
    }
}
