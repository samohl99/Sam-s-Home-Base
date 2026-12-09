package com.homebase.launcher.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.gestures.LocalTouchClaims
import com.homebase.launcher.ui.gestures.claimsLongPress
import com.homebase.launcher.ui.popup.PopupColors
import com.homebase.launcher.ui.popup.popupColors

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

/**
 * White label with a soft shadow: the home screen's, except on a light wallpaper, where its own
 * pages use [HomeLabelStyleDark] (see [homeLabelStyle]).
 */
val HomeLabelStyle = TextStyle(
    color = Color.White,
    fontSize = HomeDimens.LabelFontSize,
    lineHeight = HomeDimens.LabelLineHeight,
    textAlign = TextAlign.Center,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.6f), offset = Offset(0f, 1f), blurRadius = 4f),
)

/** The dark grey One UI 8 draws the home screen's labels and page dots in on a light wallpaper. */
val HomeDarkTextColor = Color(0xFF2A2A2A)

/** [HomeLabelStyle] for a light wallpaper ([LocalHomeDarkText]): dark grey, no shadow. */
val HomeLabelStyleDark = HomeLabelStyle.copy(color = HomeDarkTextColor, shadow = null)

/**
 * Whether the home pages' own text and dots are dark: the wallpaper is light (it says dark text
 * suits it) and nothing over it darkens it (see [com.homebase.launcher.ui.homeDarkText]). Set by
 * the home screen around its pages, dots and dock only: the Apps screen, folders and sheets keep
 * their own colours, and so do the ring labels, which partly sit over the planet art.
 */
val LocalHomeDarkText = compositionLocalOf { false }

/** The label style for a home page item: [HomeLabelStyleDark] on a light wallpaper, else [HomeLabelStyle]. */
@Composable
@ReadOnlyComposable
fun homeLabelStyle(): TextStyle = if (LocalHomeDarkText.current) HomeLabelStyleDark else HomeLabelStyle

/** The colour of the home pages' own hints and controls: [HomeDarkTextColor] on a light wallpaper, else white. */
@Composable
@ReadOnlyComposable
fun homeContentColor(): Color = if (LocalHomeDarkText.current) HomeDarkTextColor else Color.White

/** Greyscale, for apps that can't be opened right now ([AppEntry.paused]), as One UI and Launcher3 draw them. */
val PausedIconFilter: ColorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/**
 * What TalkBack says about a home item after its name: that it's paused, and its notification
 * badge ("3 notificaciones", or "Tiene notificaciones" for the dot style). Null when there's
 * nothing to add (no badge, or badges turned off).
 */
@Composable
fun itemStateDescription(badge: Int, badgeStyle: BadgeStyle, paused: Boolean = false): String? {
    val badgeText = when {
        badge <= 0 -> null
        badgeStyle == BadgeStyle.NUMBER -> pluralStringResource(R.plurals.badge_count, badge, badge)
        badgeStyle == BadgeStyle.DOT -> stringResource(R.string.badge_dot)
        else -> null
    }
    val pausedText = if (paused) stringResource(R.string.app_paused) else null
    return listOfNotNull(pausedText, badgeText).joinToString(", ").ifEmpty { null }
}

/**
 * An app as One UI shows it: icon, optional label underneath and a notification badge; grey
 * while it's paused. Tap opens it, long press opens its menu. Callbacks get the icon's bounds in
 * window coordinates. In selection mode ([selected] not null) it has a check circle, and a tap
 * ([onClick]) ticks or unticks it; a long press does nothing.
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
    selected: Boolean? = null,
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
        paused = app.paused,
        selected = selected,
    ) {
        Image(
            app.icon,
            contentDescription = null,
            colorFilter = if (app.paused) PausedIconFilter else null,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Any home item with an icon and a label (apps, folders): press feedback, tap, long press with
 * haptics, a badge, accessibility (name, badge and [paused] state), and the icon's window bounds
 * for animations and menus. [icon] draws the icon itself, grey when [paused].
 *
 * In selection mode ([selected] not null) a check circle sits on the icon's top-left corner,
 * filled when [selected]; the item is a checkbox for TalkBack, a tap calls [onClick] (which
 * ticks or unticks it) and a long press does nothing.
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
    paused: Boolean = false,
    selected: Boolean? = null,
    icon: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val claims = LocalTouchClaims.current
    val holder = remember { CoordinatesHolder() }
    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(if (pressed) 0.9f else 1f, label = "press")
    val currentClick by rememberUpdatedState(onClick)
    // No long press while selecting.
    val currentLongClick by rememberUpdatedState(onLongClick.takeIf { selected == null })
    val state = itemStateDescription(badge, badgeStyle, paused)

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
                if (state != null) stateDescription = state
                if (selected != null) {
                    role = Role.Checkbox
                    toggleableState = ToggleableState(selected)
                } else {
                    role = Role.Button
                }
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
            if (selected != null) {
                CheckCircle(selected, popupColors(), Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-4).dp))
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

/**
 * One UI's selection circle, on an icon's top-left corner in selection mode and in app pickers:
 * hollow when off, filled blue with a white tick when on.
 */
@Composable
fun CheckCircle(checked: Boolean, colors: PopupColors, modifier: Modifier = Modifier) {
    val base = modifier.size(CheckSize).clip(CircleShape)
    if (checked) {
        Box(base.background(colors.accent), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_popup_check), contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    } else {
        Box(
            base
                .background(if (colors.isDark) Color(0xFF2C2C2E) else Color.White)
                .border(1.5.dp, if (colors.isDark) Color(0xFF8E8E93) else Color(0xFFB4B4B8), CircleShape),
        )
    }
}

private val CheckSize = 22.dp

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
