package com.homebase.launcher.ui.folder

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.FolderUi
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.PickPurpose
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.components.AppIcon
import com.homebase.launcher.ui.dnd.DragController
import com.homebase.launcher.ui.dnd.DragItem
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.FolderPanelTarget
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.dropTarget
import com.homebase.launcher.ui.dnd.rememberDropTarget
import com.homebase.launcher.ui.popup.AnimatedOverlay
import com.homebase.launcher.ui.popup.OneUiEaseIn
import com.homebase.launcher.ui.popup.OneUiEaseOut
import com.homebase.launcher.ui.popup.PopupColors
import com.homebase.launcher.ui.popup.popupColors
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** One UI 8 open folder sizes (dp). */
private val PanelMaxWidth = 360.dp
private val PanelMargin = 16.dp
private val PanelCorner = 28.dp
private val TitleHeight = 68.dp
private val AppIconSize = 58.dp
private val CellHeight = 100.dp
/** Space above an app's icon in its cell, and the grid's margin on the left and right. */
private val IconTop = 10.dp
private val GridPadding = 6.dp
private const val Columns = 4
private const val RowsPerPage = 4
private const val CellsPerPage = Columns * RowsPerPage

/** How long the other apps take to make room for one being dragged. */
private const val ShiftMillis = 200

/** How long a just-created folder may take to reach the model before the popup gives up. */
private const val NewFolderWaitMillis = 1_500L

/** Names of [FolderColors] for accessibility, in the same order. */
private val ColorNames = listOf(
    R.string.popup_color_default,
    R.string.popup_color_white,
    R.string.popup_color_blue,
    R.string.popup_color_green,
    R.string.popup_color_yellow,
    R.string.popup_color_red,
    R.string.popup_color_purple,
    R.string.popup_color_dark,
)

/**
 * The open-folder layer: shows [HomeUiState.folder], growing out of the folder icon and shrinking
 * back into it when closed (tap outside, back, home, or launching an app).
 */
@Composable
fun FolderPopupLayer(model: HomeModel, ui: HomeUiState, actions: HomeActions) {
    AnimatedOverlay(
        target = ui.folder,
        enter = tween(320, easing = OneUiEaseOut),
        exit = tween(200, easing = OneUiEaseIn),
    ) { request, progress ->
        FolderPopupContent(request, model, ui, actions, progress)
    }
}

/** The name last saved (or received from the model), so Done and losing focus don't save twice. */
private class SavedName(var name: String)

private class LastSeen {
    var folder: FolderUi? = null
    var panel: Rect? = null
}

/**
 * An open folder, One UI 8 style: a centred panel (opaque, as nothing behind One UI's frosted one
 * can be made out; see [PopupColors]) over a dimmed home screen with the
 * folder's name (tap to rename), a colour button, its apps in a four-column grid (paged when
 * there are more than 16) and a "+" tile to add apps. [progress] is how far it has grown out of
 * the folder icon ([FolderPopupLayer] animates it).
 */
@Composable
private fun FolderPopupContent(
    request: FolderRequest,
    model: HomeModel,
    ui: HomeUiState,
    actions: HomeActions,
    progress: () -> Float,
) {
    val live = model.folders[request.folderId]?.takeIf { it.apps.isNotEmpty() }
    val seen = remember { LastSeen() }
    if (live != null) seen.folder = live
    if (live == null) {
        LaunchedEffect(Unit) {
            // A folder made a moment ago may not be in the model yet; one that was showing has
            // been dissolved (its last app taken out) or deleted.
            if (seen.folder == null) delay(NewFolderWaitMillis)
            if (ui.folder == request) ui.folder = null
        }
    }
    val folder = live ?: seen.folder ?: return

    val colors = popupColors()
    val focus = LocalFocusManager.current
    val closeLabel = stringResource(R.string.popup_close)
    fun close() {
        focus.clearFocus() // saves a name being typed
        if (ui.folder == request) ui.folder = null
    }

    // Drag and drop: the folder's own apps change places on the panel; moving out closes it.
    val panelTarget = rememberDropTarget(ui.dnd) { FolderPanelTarget() }
    SideEffect { panelTarget.isOpen = { ui.folder == request } }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress() }
                .background(colors.folderDim)
                .pointerInput(Unit) { detectTapGestures { close() } }
                .semantics {
                    contentDescription = closeLabel
                    onClick { close(); true }
                },
        )
        FolderPanel(
            folder = folder,
            model = model,
            ui = ui,
            actions = actions,
            colors = colors,
            request = request,
            target = panelTarget,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = PanelMargin)
                .widthIn(max = PanelMaxWidth)
                .fillMaxWidth()
                .onGloballyPositioned { seen.panel = it.boundsInWindow() }
                .dropTarget(panelTarget)
                .graphicsLayer { openFrom(request.anchor, seen.panel, progress()) },
        )
    }
}

/** Grows the panel out of the folder icon at [anchor]: from its size and place to full size in the centre. */
private fun GraphicsLayerScope.openFrom(anchor: Rect, panel: Rect?, p: Float) {
    alpha = (p * 1.8f).coerceAtMost(1f)
    if (panel == null || anchor.isEmpty || panel.width <= 0f) {
        val s = 0.9f + 0.1f * p
        scaleX = s
        scaleY = s
        return
    }
    val start = (anchor.width / panel.width).coerceIn(0.1f, 1f)
    val s = start + (1f - start) * p
    scaleX = s
    scaleY = s
    translationX = (anchor.center.x - panel.center.x) * (1f - p)
    translationY = (anchor.center.y - panel.center.y) * (1f - p)
}

@Composable
private fun FolderPanel(
    folder: FolderUi,
    model: HomeModel,
    ui: HomeUiState,
    actions: HomeActions,
    colors: PopupColors,
    request: FolderRequest,
    target: FolderPanelTarget,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(PanelCorner)
    val tint = folder.folder.color
    val background = if (FolderColors.isDefault(tint)) {
        colors.folder
    } else {
        lerp(colors.folder, FolderColors.solid(tint).copy(alpha = colors.folder.alpha), if (colors.isDark) 0.3f else 0.4f)
    }
    // A dark colour on a light panel needs light text, and the other way round.
    val text = if (background.luminance() > 0.4f) PopupColors.Light.text else PopupColors.Dark.text
    val panelColors = colors.copy(text = text, icon = text, secondaryText = text.copy(alpha = 0.6f))
    val placeholder = stringResource(R.string.popup_folder_name)
    var showColors by remember { mutableStateOf(false) }

    Column(
        modifier
            .shadow(24.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.3f))
            .clip(shape)
            .background(background)
            // Touches on the panel never reach the dim behind it.
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
            .semantics { paneTitle = folder.folder.name.ifEmpty { placeholder } }
            .padding(bottom = 14.dp),
    ) {
        FolderTitle(
            folder = folder,
            colors = panelColors,
            paletteOpen = showColors,
            onPalette = { showColors = !showColors },
            onRename = { name -> actions.folderRename(folder.id, name) },
        )
        AnimatedVisibility(
            visible = showColors,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            ColorRow(selected = tint, colors = panelColors) { index -> actions.folderSetColor(folder.id, index) }
        }
        FolderApps(folder, model, ui, actions, panelColors, request, target)
    }
}

/** The folder's name, editable in place (keyboard Done or closing the folder saves), and the colour button. */
@Composable
private fun FolderTitle(
    folder: FolderUi,
    colors: PopupColors,
    paletteOpen: Boolean,
    onPalette: () -> Unit,
    onRename: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val placeholder = stringResource(R.string.popup_folder_name)
    val nameLabel = stringResource(R.string.popup_folder_name_label)
    var name by remember(folder.id) { mutableStateOf(folder.folder.name) }
    var editing by remember { mutableStateOf(false) }
    val saved = remember(folder.id) { SavedName(folder.folder.name) }
    val rename by rememberUpdatedState(onRename)
    // Follow renames made elsewhere while not typing.
    LaunchedEffect(folder.folder.name) {
        saved.name = folder.folder.name
        if (!editing) name = folder.folder.name
    }

    fun save() {
        val trimmed = name.trim()
        name = trimmed
        if (trimmed != saved.name) {
            saved.name = trimmed
            rename(trimmed)
        }
    }

    val currentSave by rememberUpdatedState(::save)
    val isEditing by rememberUpdatedState(editing)
    DisposableEffect(Unit) {
        onDispose { if (isEditing) currentSave() }
    }

    val style = TextStyle(color = colors.text, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    Box(Modifier.fillMaxWidth().height(TitleHeight)) {
        BasicTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            textStyle = style,
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                save()
                focus.clearFocus()
            }),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 60.dp)
                .fillMaxWidth()
                .onFocusChanged { state ->
                    if (editing && !state.isFocused) save()
                    editing = state.isFocused
                }
                .semantics { contentDescription = nameLabel },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                    if (name.isEmpty()) Text(placeholder, style = style.copy(color = colors.secondaryText), maxLines = 1)
                    inner()
                }
            },
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp)
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onPalette),
        ) {
            Icon(
                painterResource(R.drawable.ic_popup_palette),
                contentDescription = stringResource(R.string.popup_folder_color),
                tint = if (paletteOpen) colors.accent else colors.icon,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** The folder colours as swatches; the folder's own has a tick. */
@Composable
private fun ColorRow(selected: Int, colors: PopupColors, onPick: (Int) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
    ) {
        FolderColors.all.indices.forEach { index ->
            val label = stringResource(ColorNames.getOrElse(index) { R.string.popup_color_default })
            val isSelected = index == selected || (index == 0 && FolderColors.isDefault(selected))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onPick(index) }
                    .semantics { contentDescription = label },
            ) {
                Swatch(index, isSelected, colors)
            }
        }
    }
}

@Composable
private fun Swatch(index: Int, selected: Boolean, colors: PopupColors) {
    val fill = if (FolderColors.isDefault(index)) {
        if (colors.isDark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.7f)
    } else {
        FolderColors.solid(index)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(fill)
            .border(1.dp, colors.text.copy(alpha = if (selected) 0f else 0.18f), CircleShape),
    ) {
        if (selected) {
            val tick = if (fill.copy(alpha = 1f).luminance() > 0.5f || FolderColors.isDefault(index) && !colors.isDark) Color(0xFF1C1C1E) else Color.White
            Icon(painterResource(R.drawable.ic_popup_check), contentDescription = null, tint = tick, modifier = Modifier.size(18.dp))
        }
    }
}

/** Something in a folder's grid: an app, or the "+" tile at the end. */
private sealed interface FolderCell {
    val id: String

    data class App(val app: AppEntry) : FolderCell {
        override val id: String get() = app.key
    }

    data object Add : FolderCell {
        override val id: String get() = "+"
    }
}

@Composable
private fun FolderApps(
    folder: FolderUi,
    model: HomeModel,
    ui: HomeUiState,
    actions: HomeActions,
    colors: PopupColors,
    request: FolderRequest,
    target: FolderPanelTarget,
) {
    val source = ItemSource.InFolder(folder.id)
    val dnd = ui.dnd
    // While one of its apps is held over the panel, the others make room where it would go.
    val lifted = dnd.session?.takeIf { it.source == source }?.item?.ref
    val hoverIndex = ((dnd.hover as? Hover.Drop)?.spot as? DropSpot.FolderPos)?.takeIf { it.folderId == folder.id }?.index
    val shown = remember(folder.apps, lifted, hoverIndex) { orderWhileDragging(folder.apps, lifted, hoverIndex) { it.key } }
    val cells = remember(shown) { shown.map { FolderCell.App(it) } + FolderCell.Add }
    val pages = remember(cells) { cells.chunked(CellsPerPage) }
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val labelStyle = TextStyle(color = colors.text, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)

    val density = LocalDensity.current
    SideEffect {
        target.folderId = folder.id
        target.keys = folder.apps.map { it.key }
        target.columns = Columns
        target.cellsPerPage = CellsPerPage
        with(density) {
            target.gridPadding = GridPadding.toPx()
            target.cellHeight = CellHeight.toPx()
            target.iconTop = IconTop.toPx()
            target.iconSize = AppIconSize.toPx()
        }
        target.folderPage = { if (pagerState.pageCount > 1) pagerState.currentPage else 0 }
        target.pageMoving = { pagerState.isScrollInProgress }
    }

    val page: @Composable (Int) -> Unit = { index ->
        FolderPage(pages[index], folder, model, ui, actions, colors, labelStyle, request, lifted)
    }
    Box(Modifier.fillMaxWidth().onGloballyPositioned { target.grid = it }) {
        if (pages.size == 1) {
            page(0)
        } else {
            HorizontalPager(
                state = pagerState,
                key = { it },
                // A page's apps start at the top, also the last page's few.
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CellHeight * RowsPerPage),
            ) { index ->
                page(index)
            }
        }
    }
    if (pages.size > 1) {
        PageDots(pagerState, pages.size, colors)
        // Holding a dragged app at the panel's left or right edge turns the folder's page. Moving
        // away from the edge, letting go or a cancel stops it (collectLatest), also halfway.
        LaunchedEffect(pagerState, target, source) {
            snapshotFlow {
                val s = dnd.session
                if (s == null || dnd.isSettling || s.source != source) 0 else target.edgeDirection(dnd.pointer)
            }.distinctUntilChanged().collectLatest { direction ->
                if (direction == 0) return@collectLatest
                while (true) {
                    delay(DragController.EDGE_HOLD_MILLIS)
                    val next = pagerState.currentPage + direction
                    if (next !in 0 until pagerState.pageCount) break
                    // Where it would go shows again on the page it turned to (the panel takes
                    // nothing while its pages slide, see FolderPanelTarget.pageMoving).
                    dnd.clearHover()
                    try {
                        pagerState.animateScrollToPage(next)
                    } finally {
                        // Stopped halfway: never left between two pages.
                        DragController.snapIfStopped(pagerState)
                        dnd.targetsMoved() // nothing unless still dragging
                    }
                }
            }
        }
    }
}

/**
 * [items] as a folder shows them while [lifted] (one of them, by [key]) is held over place
 * [hoverIndex]: the lifted one there and the others shifted along to make room. As they are
 * otherwise.
 */
private fun <T> orderWhileDragging(items: List<T>, lifted: String?, hoverIndex: Int?, key: (T) -> String): List<T> {
    if (lifted == null || hoverIndex == null) return items
    val item = items.firstOrNull { key(it) == lifted } ?: return items
    val rest = items.filter { key(it) != lifted }
    val at = hoverIndex.coerceIn(0, rest.size)
    return rest.take(at) + item + rest.drop(at)
}

/**
 * One page of a folder's grid: [cells] in rows of [Columns]. Each cell glides to its new place
 * when the order changes (the apps making room for one being dragged); [lifted], the app being
 * dragged, leaves its place empty.
 */
@Composable
private fun FolderPage(
    cells: List<FolderCell>,
    folder: FolderUi,
    model: HomeModel,
    ui: HomeUiState,
    actions: HomeActions,
    colors: PopupColors,
    labelStyle: TextStyle,
    request: FolderRequest,
    lifted: String?,
) {
    val source = ItemSource.InFolder(folder.id)
    // An app dragged out of a folder on a grid page flies back to the folder's page.
    val folderPage = (request.source as? ItemSource.Grid)?.let { grid ->
        HomePages.pagerPageOf(model.layout.gridItems.firstOrNull { it.id == grid.itemId }?.page ?: 0)
    }
    // In selection mode (started on the screen this folder is on) its apps are ticked in place.
    val selection = ui.selection
    val rows = (cells.size + Columns - 1) / Columns
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = GridPadding)
            .height(CellHeight * rows),
    ) {
        val cellWidth = maxWidth / Columns
        cells.forEachIndexed { index, cell ->
            key(cell.id) {
                // Its place in cells (column, row), gliding there from where it was.
                val slot = Offset((index % Columns).toFloat(), (index / Columns).toFloat())
                val at = remember { Animatable(slot, Offset.VectorConverter) }
                LaunchedEffect(slot) {
                    if (at.targetValue != slot) at.animateTo(slot, tween(ShiftMillis, easing = FastOutSlowInEasing))
                }
                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier
                        .offset {
                            IntOffset((at.value.x * cellWidth.toPx()).roundToInt(), (at.value.y * CellHeight.toPx()).roundToInt())
                        }
                        .size(cellWidth, CellHeight),
                ) {
                    when (cell) {
                        is FolderCell.App -> AppIcon(
                            app = cell.app,
                            onClick = { bounds ->
                                if (selection != null) {
                                    selection.toggle(cell.app.key, source)
                                } else {
                                    ui.folder = null
                                    actions.launch(cell.app, bounds)
                                }
                            },
                            onLongClick = { bounds ->
                                if (ui.dnd.allowsLongPress()) {
                                    ui.popup = AppPopupRequest(cell.app, bounds, source)
                                    ui.dnd.arm(DragItem.App(cell.app), source, bounds, folderPage, returnTo = request.anchor)
                                }
                            },
                            iconSize = AppIconSize,
                            labelStyle = labelStyle,
                            badge = model.badgeFor(cell.app),
                            badgeStyle = model.settings.badgeStyle,
                            selected = selection?.isSelected(cell.app.key, source),
                            modifier = Modifier
                                .padding(top = IconTop, start = 2.dp, end = 2.dp)
                                // The app being dragged leaves its place empty.
                                .graphicsLayer { alpha = if (lifted == cell.app.key) 0f else 1f },
                        )
                        FolderCell.Add -> AddAppsTile(colors) {
                            ui.sheet = SheetRequest.PickApp(PickPurpose.FolderAdd(folder.id))
                        }
                    }
                }
            }
        }
    }
}

/** The "+" tile after the last app: opens the app picker to add apps. */
@Composable
private fun AddAppsTile(colors: PopupColors, onClick: () -> Unit) {
    val label = stringResource(R.string.popup_folder_add_apps)
    val shape = RoundedCornerShape(AppIconSize * 0.32f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(top = IconTop)
            .size(AppIconSize)
            .clip(shape)
            .background(colors.text.copy(alpha = 0.06f))
            .border(1.dp, colors.text.copy(alpha = 0.14f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Icon(painterResource(R.drawable.ic_popup_plus), contentDescription = null, tint = colors.text.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun PageDots(state: PagerState, count: Int, colors: PopupColors) {
    val label = stringResource(R.string.popup_folder_page, state.currentPage + 1, count)
    Row(
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .semantics { contentDescription = label },
    ) {
        repeat(count) { index ->
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(colors.text.copy(alpha = if (index == state.currentPage) 0.8f else 0.25f)),
            )
        }
    }
}
