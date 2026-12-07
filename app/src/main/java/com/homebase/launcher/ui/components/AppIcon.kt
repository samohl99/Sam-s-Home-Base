package com.homebase.launcher.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.gestures.LocalTouchClaims
import com.homebase.launcher.ui.gestures.claimsLongPress

/** One UI home screen sizes, measured from Galaxy screenshots (S26+, 384dp wide). */
object HomeDimens {
    /** App icons on the home screen, dock and apps screen. */
    val IconSize: Dp = 60.dp
    val LabelGap: Dp = 6.dp
    val LabelFontSize = 13.sp
    val LabelLineHeight = 16.sp

    /** One UI's orange-red notification badge. */
    val BadgeColor = Color(0xFFF26B3A)
}

/** White label with a soft shadow, readable on any wallpaper. */
val HomeLabelStyle = TextStyle(
    color = Color.White,
    fontSize = HomeDimens.LabelFontSize,
    lineHeight = HomeDimens.LabelLineHeight,
    textAlign = TextAlign.Center,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.6f), offset = Offset(0f, 1f), blurRadius = 4f),
)

/**
 * An app as One UI shows it: icon, optional label underneath and a notification badge.
 * Tap opens it, long press opens its menu. Callbacks get the icon's bounds in window coordinates.
 */
@Composable
fun AppIcon(
    app: AppEntry,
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
        label = app.label,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        iconSize = iconSize,
        showLabel = showLabel,
        labelStyle = labelStyle,
        badge = badge,
        badgeStyle = badgeStyle,
    ) {
        Image(app.icon, contentDescription = null, modifier = Modifier.size(iconSize))
    }
}

/**
 * Any home item with an icon and a label (apps, folders): press feedback, tap, long press with
 * haptics, a badge, accessibility, and the icon's window bounds for animations and menus.
 */
@Composable
fun LauncherItem(
    label: String,
    onClick: (Rect) -> Unit,
    onLongClick: ((Rect) -> Unit)?,
    modifier: Modifier = Modifier,
    iconSize: Dp = HomeDimens.IconSize,
    showLabel: Boolean = true,
    labelStyle: TextStyle = HomeLabelStyle,
    badge: Int = 0,
    badgeStyle: BadgeStyle = BadgeStyle.NUMBER,
    icon: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val claims = LocalTouchClaims.current
    val holder = remember { CoordinatesHolder() }
    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(if (pressed) 0.9f else 1f, label = "press")
    val currentClick by rememberUpdatedState(onClick)
    val currentLongClick by rememberUpdatedState(onLongClick)

    fun bounds(): Rect = holder.coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
    fun longClick() {
        val handler = currentLongClick ?: return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        handler(bounds())
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .semantics(mergeDescendants = true) {
                contentDescription = label
                role = Role.Button
                onClick { currentClick(bounds()); true }
                if (currentLongClick != null) onLongClick { longClick(); true }
            }
            .then(if (onLongClick != null) Modifier.claimsLongPress(claims) else Modifier)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { currentClick(bounds()) },
                    onLongPress = { if (currentLongClick != null) longClick() },
                )
            },
    ) {
        Box(
            Modifier
                .size(iconSize)
                .onGloballyPositioned { holder.coordinates = it }
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                },
        ) {
            icon()
            if (badge > 0 && badgeStyle != BadgeStyle.OFF) {
                IconBadge(badge, badgeStyle, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp))
            }
        }
        if (showLabel) {
            Spacer(Modifier.height(HomeDimens.LabelGap))
            Text(
                text = label,
                style = labelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/** One UI's notification badge: a number in an orange-red circle, or just a dot. */
@Composable
fun IconBadge(count: Int, style: BadgeStyle, modifier: Modifier = Modifier) {
    when (style) {
        BadgeStyle.OFF -> Unit
        BadgeStyle.DOT -> Box(modifier.size(10.dp).background(HomeDimens.BadgeColor, CircleShape))
        BadgeStyle.NUMBER -> Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                .background(HomeDimens.BadgeColor, CircleShape)
                .padding(horizontal = 5.dp),
        ) {
            Text(
                text = if (count > 999) "999+" else count.toString(),
                color = Color.White,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

private class CoordinatesHolder {
    var coordinates: LayoutCoordinates? = null
}
