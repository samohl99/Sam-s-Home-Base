package com.homebase.launcher.ui.dnd

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.components.ShortcutIconImage
import com.homebase.launcher.ui.folder.FolderPreview
import com.homebase.launcher.ui.popup.popupColors
import kotlin.math.roundToInt

/**
 * What drag and drop draws over the whole home screen: the bars at the top ("Remove" and
 * "Uninstall" for things dragged on the home screen, "Add to Home" for an app being rearranged on
 * the Apps screen) and the dragged item under the finger.
 */
@Composable
internal fun DragLayer(controller: DragController, modifier: Modifier = Modifier) {
    val session = controller.session
    Box(modifier.fillMaxSize()) {
        if (session != null && controller.showsBars) {
            TopBar {
                BarItem(controller, DropSpotRemove, R.drawable.ic_popup_remove, R.string.popup_remove)
                if (controller.canUninstall && session.app != null) {
                    BarItem(controller, Hover.Uninstall, R.drawable.ic_popup_uninstall, R.string.popup_uninstall)
                }
            }
        }
        val drawerApp = controller.drawerApp
        if (drawerApp != null && session == null) {
            TopBar {
                BarItem(controller, Hover.AddToHome, R.drawable.ic_popup_add_home, R.string.popup_add_to_home, danger = false)
            }
            DrawerAppShadow(controller, drawerApp)
        }
        if (session != null) DragShadow(controller, session)
    }
}

/**
 * The app the Apps screen is rearranging, drawn here while "Add to Home" shows so it passes over
 * that bar rather than under it. Same size, lift and place as the Apps screen draws it.
 */
@Composable
private fun DrawerAppShadow(controller: DragController, app: AppEntry) {
    val size = controller.iconPx.roundToInt().coerceAtLeast(1)
    val elevation = with(LocalDensity.current) { 10.dp.toPx() }
    Image(
        app.icon,
        contentDescription = null,
        modifier = Modifier
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints.fixed(size, size))
                layout(0, 0) {
                    val r = controller.drawerIcon
                    if (r.isEmpty) return@layout
                    val at = controller.rootCoordinates?.takeIf { it.isAttached }?.windowToLocal(r.topLeft) ?: r.topLeft
                    val x = at.x.roundToInt()
                    val y = at.y.roundToInt()
                    placeable.placeWithLayer(x, y) {
                        translationX = at.x - x
                        translationY = at.y - y
                        scaleX = DragController.LIFT_SCALE
                        scaleY = DragController.LIFT_SCALE
                        shadowElevation = elevation
                        shape = AppShape
                    }
                }
            }
            .clearAndSetSemantics {},
    )
}

private val AppShape = RoundedCornerShape(30)

private val DropSpotRemove = Hover.Drop(DropSpot.Remove)

/**
 * The targets' strip at the top, under the status bar: near-opaque and light or dark with the
 * system theme, like One UI's, so nothing shows through it. It covers no icons: the home pages
 * (HomeContent) and the Apps screen shrink below it while it shows. The status bar stays clear so
 * its icons stay readable.
 */
@Composable
private fun TopBar(content: @Composable RowScope.() -> Unit) {
    // Fades in as the item lifts.
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(150)) }
    val strip = popupColors().sheet.copy(alpha = StripAlpha)
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = appear.value },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(DragBarHeight)
                .background(strip),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** One target in the top bar: its whole half (status bar included) takes the drop. */
@Composable
private fun RowScope.BarItem(
    controller: DragController,
    action: Hover,
    @DrawableRes icon: Int,
    @StringRes label: Int,
    danger: Boolean = true,
) {
    val target = rememberDropTarget(controller) { BarTarget(action) }
    val hovered = controller.hover == action
    val colors = popupColors()
    val background by animateColorAsState(
        when {
            !hovered -> colors.field
            danger -> DangerColor
            else -> colors.accent
        },
        tween(120),
        label = "bar",
    )
    val content by animateColorAsState(if (hovered) Color.White else colors.text, tween(120), label = "barContent")
    Box(
        Modifier
            .weight(1f)
            .dropTarget(target)
            .windowInsetsPadding(WindowInsets.statusBars)
            .height(DragBarHeight)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(background, RoundedCornerShape(50))
                .padding(horizontal = 12.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(label), style = BarLabelStyle, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The dragged item: a little larger than on the home screen, with a shadow, under the finger.
 * Its position is read only when it's placed, so following the finger never recomposes. It's a
 * picture of the item, not the item: screen readers skip it.
 */
@Composable
private fun DragShadow(controller: DragController, session: DragSession) {
    val density = LocalDensity.current
    val base = controller.liftedSize(session)
    val w = base.width.roundToInt().coerceAtLeast(1)
    val h = base.height.roundToInt().coerceAtLeast(1)
    val item = session.item
    val shape = if (item is DragItem.Widget) RoundedCornerShape(20.dp) else RoundedCornerShape(30)
    val elevation = with(density) { 12.dp.toPx() }
    Box(
        Modifier
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(0, 0) {
                    val r = controller.shadowRect()
                    val at = controller.rootCoordinates?.takeIf { it.isAttached }?.windowToLocal(r.topLeft) ?: r.topLeft
                    val x = at.x.roundToInt()
                    val y = at.y.roundToInt()
                    placeable.placeWithLayer(x, y) {
                        translationX = at.x - x
                        translationY = at.y - y
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = r.width / w
                        scaleY = r.height / h
                        alpha = controller.shadowAlpha()
                        shadowElevation = elevation
                        this.shape = shape
                    }
                }
            }
            .clearAndSetSemantics {},
    ) {
        val sizeDp = with(density) { w.toDp() }
        when (item) {
            is DragItem.App -> Image(item.app.icon, contentDescription = null, modifier = Modifier.fillMaxSize())
            is DragItem.Folder -> FolderPreview(item.folder, sizeDp)
            is DragItem.Widget -> {
                val preview = item.preview
                if (preview != null) {
                    Image(preview, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.35f), shape))
                }
            }
            is DragItem.Shortcut -> ShortcutIconImage(
                item.content.shortcut.icon,
                item.content.app?.icon,
                item.content.greyed,
                Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * The height of the bars' strip below the status bar. While it shows, the home pages shrink to
 * keep clear of it (see HomeContent), as the Apps screen does for "Add to Home".
 */
internal val DragBarHeight = 64.dp
private val DangerColor = Color(0xFFE5484D)
private const val StripAlpha = 0.96f
private val BarLabelStyle = TextStyle(
    fontSize = 15.sp,
    fontWeight = FontWeight.Medium,
)
