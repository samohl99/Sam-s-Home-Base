package com.homebase.launcher.ui.drawer

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.data.DrawerSort

/** Which list the More options menu shows. */
internal enum class DrawerMenuPage { MAIN, SORT }

private val MenuShape = RoundedCornerShape(26.dp)

/**
 * One UI's More options menu, anchored above the button at the bottom right: Sort, Clean up
 * pages (custom order only) and Settings. Sort swaps the list for the two orders, the current one
 * ticked in blue. A tap anywhere else closes it.
 *
 * Drawn inside the Apps screen rather than in a popup window, so it shares the screen's touch
 * handling and shows in screenshots.
 */
@Composable
internal fun DrawerMoreMenu(
    page: DrawerMenuPage,
    sort: DrawerSort,
    onDismiss: () -> Unit,
    onOpenSort: () -> Unit,
    onSort: (DrawerSort) -> Unit,
    onCleanUp: () -> Unit,
    onSettings: () -> Unit,
    /** Applied to the menu card (its position above the More options button). */
    modifier: Modifier = Modifier,
) {
    val colors = menuColors()
    val appear = remember { Animatable(0f) }
    LaunchedEffect(page) {
        appear.snapTo(0f)
        appear.animateTo(1f, tween(180))
    }
    val closeLabel = stringResource(R.string.popup_close)
    val title = stringResource(R.string.drawer_more_options)
    Box(Modifier.fillMaxSize()) {
        // Outside the menu: any touch closes it and goes no further. For TalkBack it covers the
        // Apps screen (nothing behind the menu can be reached) and closes the menu.
        Box(
            Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = closeLabel
                    onClick { onDismiss(); true }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(pass = PointerEventPass.Main).consume()
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        onDismiss()
                    }
                },
        )
        Column(
            modifier
                .align(Alignment.BottomEnd)
                .graphicsLayer {
                    val a = appear.value
                    alpha = a
                    val s = 0.9f + 0.1f * a
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(1f, 1f)
                }
                .width(IntrinsicSize.Max)
                .widthIn(min = 200.dp)
                .shadow(16.dp, MenuShape)
                .clip(MenuShape)
                .background(colors.background)
                .semantics { paneTitle = title }
                .padding(vertical = 10.dp),
        ) {
            when (page) {
                DrawerMenuPage.MAIN -> {
                    MenuItem(R.string.drawer_sort, colors, onClick = onOpenSort)
                    if (sort == DrawerSort.CUSTOM) MenuItem(R.string.drawer_clean_up_pages, colors, onClick = onCleanUp)
                    MenuItem(R.string.drawer_settings, colors, onClick = onSettings)
                }
                DrawerMenuPage.SORT -> {
                    MenuItem(R.string.drawer_sort_custom, colors, selected = sort == DrawerSort.CUSTOM) { onSort(DrawerSort.CUSTOM) }
                    MenuItem(R.string.drawer_sort_alphabetical, colors, selected = sort == DrawerSort.ALPHABETICAL) {
                        onSort(DrawerSort.ALPHABETICAL)
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuItem(@StringRes label: Int, colors: MenuColors, selected: Boolean? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = if (selected == null) Role.Button else Role.RadioButton, onClick = onClick)
            .then(if (selected != null) Modifier.semantics { this.selected = selected } else Modifier)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(label),
            color = if (selected == true) colors.accent else colors.text,
            fontSize = 17.sp,
            modifier = Modifier.weight(1f),
        )
        if (selected != null) {
            Box(Modifier.padding(start = 16.dp).size(22.dp)) {
                if (selected) {
                    Icon(painterResource(R.drawable.ic_drawer_check), contentDescription = null, tint = colors.accent)
                }
            }
        }
    }
}
