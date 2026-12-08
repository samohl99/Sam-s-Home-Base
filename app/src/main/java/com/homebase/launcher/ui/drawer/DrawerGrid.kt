package com.homebase.launcher.ui.drawer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.DrawerItem
import com.homebase.launcher.ui.FolderUi
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.Selection
import com.homebase.launcher.ui.components.AppIcon
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.ui.folder.FolderColors
import com.homebase.launcher.ui.folder.FolderIcon
import com.homebase.launcher.ui.folder.FolderPreview
import kotlin.math.min

/**
 * Where the cells of one Apps screen page are, in px inside the page: [columns] x [rows] equal
 * cells between side margins of [sidePadding]. An item (icon, gap, label) is centred in its cell.
 */
@Immutable
internal data class DrawerGrid(
    val width: Int,
    val height: Int,
    val columns: Int,
    val rows: Int,
    val sidePadding: Int,
    val iconSize: Int,
    /** Icon + gap + one label line. */
    val itemHeight: Int,
) {
    val perPage: Int get() = columns * rows
    val cellWidth: Int get() = ((width - 2 * sidePadding) / columns).coerceAtLeast(1)
    val cellHeight: Int get() = (height / rows).coerceAtLeast(1)

    /** Pages needed for [count] items (at least one). */
    fun pageCount(count: Int): Int = ((count + perPage - 1) / perPage).coerceAtLeast(1)

    fun cellOffset(slot: Int): IntOffset =
        IntOffset(sidePadding + (slot % columns) * cellWidth, (slot / columns) * cellHeight)

    /** The slot (0 until [perPage]) under [p], clamped into the grid. */
    fun slotAt(p: Offset): Int {
        val col = ((p.x - sidePadding) / cellWidth).toInt().coerceIn(0, columns - 1)
        val row = (p.y / cellHeight).toInt().coerceIn(0, rows - 1)
        return row * columns + col
    }

    fun iconCenter(slot: Int): Offset {
        val o = cellOffset(slot)
        return Offset(o.x + cellWidth / 2f, o.y + (cellHeight - itemHeight) / 2f + iconSize / 2f)
    }

    fun iconTopLeft(slot: Int): Offset = iconCenter(slot) - Offset(iconSize / 2f, iconSize / 2f)

    /** [p] is on the item in [slot] (its icon or label), not on the empty space around it. */
    fun isOnItem(slot: Int, p: Offset): Boolean {
        val top = iconCenter(slot).y - iconSize / 2f
        val o = cellOffset(slot)
        return p.x >= o.x && p.x < o.x + cellWidth && p.y >= top && p.y <= top + itemHeight
    }

    /** [p] is near the middle of the icon in [slot]: dropping there makes or fills a folder. */
    fun isOnIconCenter(slot: Int, p: Offset): Boolean = (p - iconCenter(slot)).getDistance() <= iconSize * 0.42f

    /** Holding a dragged item this close to the left or right edge turns the page. */
    val edgeZone: Float get() = sidePadding + cellWidth * 0.25f
}

/**
 * The Apps screen's pages: [items] in reading order, [DrawerGrid.perPage] per page. While an item
 * is dragged ([drag]), the others make room for it and its own cell stays empty. In selection mode
 * ([selection]) apps have check circles and a tap ticks or unticks one; folders still open.
 */
@Composable
internal fun DrawerPages(
    items: List<DrawerItem>,
    grid: DrawerGrid,
    pagerState: PagerState,
    drag: DrawerDragController,
    badgeFor: (DrawerItem) -> Int,
    badgeStyle: BadgeStyle,
    onAppClick: (AppEntry, Rect) -> Unit,
    onAppLongClick: (AppEntry, Rect) -> Unit,
    onFolderClick: (FolderUi, Rect) -> Unit,
    modifier: Modifier = Modifier,
    selection: Selection? = null,
) {
    val draggedId = drag.dragged?.id
    val folderTargetId = drag.folderTargetId
    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = 1,
        modifier = modifier,
    ) { page ->
        val from = page * grid.perPage
        val pageItems = if (from < items.size) items.subList(from, min(items.size, from + grid.perPage)) else emptyList()
        Box(Modifier.fillMaxSize()) {
            pageItems.forEachIndexed { slot, item ->
                key(item.id) {
                    CellSlot(grid.cellOffset(slot), grid.cellWidth, grid.cellHeight) {
                        if (item.id == folderTargetId) FolderTargetHighlight(grid)
                        val hidden = item.id == draggedId
                        val cellModifier = if (hidden) Modifier.graphicsLayer { alpha = 0f } else Modifier
                        when (item) {
                            is DrawerItem.App -> AppIcon(
                                app = item.app,
                                onClick = { bounds ->
                                    if (selection != null) selection.toggle(item.app.key, ItemSource.Drawer) else onAppClick(item.app, bounds)
                                },
                                onLongClick = { bounds -> onAppLongClick(item.app, bounds) },
                                modifier = cellModifier,
                                badge = badgeFor(item),
                                badgeStyle = badgeStyle,
                                selected = selection?.isSelected(item.app.key, ItemSource.Drawer),
                            )
                            is DrawerItem.FolderItem -> FolderIcon(
                                folder = item.folder,
                                onClick = { bounds -> onFolderClick(item.folder, bounds) },
                                onLongClick = null,
                                modifier = cellModifier,
                                badge = badgeFor(item),
                                badgeStyle = badgeStyle,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * One cell, at [target] inside the page. When the target changes (items making room for a
 * dragged one) the cell glides there with a spring; the position is read at placement only.
 */
@Composable
private fun CellSlot(target: IntOffset, width: Int, height: Int, content: @Composable BoxScope.() -> Unit) {
    val position = remember { Animatable(target, IntOffset.VectorConverter) }
    LaunchedEffect(target) {
        if (position.targetValue != target) {
            position.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset(1, 1)))
        }
    }
    Box(
        Modifier
            .offset { position.value }
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(width, height) { placeable.place(0, 0) }
            },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** The frosted tile that grows behind an app while another app hovers over it (drop = new folder). */
@Composable
private fun BoxScope.FolderTargetHighlight(grid: DrawerGrid) {
    val density = LocalDensity.current
    val tile = with(density) { (grid.iconSize * 1.22f).toDp() }
    val top = with(density) { ((grid.cellHeight - grid.itemHeight) / 2f - grid.iconSize * 0.11f).toDp() }
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .offset(y = top)
            .size(tile)
            .background(FolderColors.of(0), RoundedCornerShape(tile * 0.3f)),
    )
}

/** The dragged item under the finger: its icon, a little larger, lifted with a shadow. */
@Composable
internal fun DragShadow(drag: DrawerDragController) {
    val item = drag.dragged ?: return
    // While "Add to Home" shows, the home screen draws the app, above that bar.
    if (drag.shadowOnHome) return
    val shape = RoundedCornerShape(30)
    Box(
        Modifier
            .offset { (drag.position - drag.grabOffset).round() }
            .size(HomeDimens.IconSize)
            .graphicsLayer {
                scaleX = DragScale
                scaleY = DragScale
                shadowElevation = 10.dp.toPx()
                this.shape = shape
            },
    ) {
        when (item) {
            is DrawerItem.App -> Image(item.app.icon, contentDescription = null, modifier = Modifier.fillMaxSize())
            is DrawerItem.FolderItem -> FolderPreview(item.folder, HomeDimens.IconSize)
        }
    }
}

private const val DragScale = 1.12f
