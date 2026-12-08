package com.homebase.launcher.ui.popup

import android.content.pm.ShortcutInfo
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.ShortcutOrder
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.PickPurpose
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetTarget
import com.homebase.launcher.ui.components.ShortcutIconImage
import com.homebase.launcher.ui.picker.SelectAppsSheet
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One UI 8 app menu sizes (dp), from Galaxy screenshots. */
private val CardWidth = 304.dp
private val CardCorner = 26.dp
private val ScreenMargin = 12.dp
private val AnchorGap = 10.dp

/** Room kept for an icon's label when the menu opens below the icon. */
private val LabelRoom = 22.dp
private val ShortcutRowHeight = 52.dp
private val ShortcutIconSize = 30.dp
private val ShortcutPaddingH = 20.dp
private val ShortcutIconGap = 16.dp
private const val MaxOptionsPerRow = 4

/** How long the menu waits for shortcuts before appearing without them (they pop in later). */
private const val ShortcutWaitMillis = 150L

/** An app shortcut as the menu shows it. [info] is null only in previews. */
@Immutable
data class PopupShortcut(
    val id: String,
    val shortLabel: String,
    val longLabel: String,
    val icon: ImageBitmap?,
    val info: ShortcutInfo?,
)

/** What the menu loads off the main thread when it opens. */
@Immutable
internal data class PopupExtras(val shortcuts: List<PopupShortcut>, val hasWidgets: Boolean, val canUninstall: Boolean)

/**
 * The long-press menu layer: shows [HomeUiState.popup], growing out of the icon and shrinking
 * back into it when closed (tap outside, back, home, or any of its buttons). A request from a
 * grid page item that is a pinned shortcut ([pinnedShortcutAt]) opens the shortcut's menu.
 */
@Composable
fun AppPopupLayer(model: HomeModel, ui: HomeUiState, actions: HomeActions) {
    AnimatedOverlay(ui.popup) { request, progress ->
        // Decided once per menu, so it doesn't turn into the app's menu while a removed shortcut leaves.
        val shortcut = remember(request) { pinnedShortcutAt(request, model) }
        if (shortcut != null) {
            PinnedShortcutPopupContent(request, shortcut, model, ui, actions, progress)
        } else {
            AppPopupContent(request, model, ui, actions, progress)
        }
    }
}

/**
 * The pinned shortcut a menu [request] was opened for: the grid item it came from holds one (its
 * [AppPopupRequest.app] is then the shortcut's app). Null for an app's menu.
 */
internal fun pinnedShortcutAt(request: AppPopupRequest, model: HomeModel): GridContent.Shortcut? {
    val source = request.source as? ItemSource.Grid ?: return null
    return model.grid.firstOrNull { it.item.id == source.itemId }?.content as? GridContent.Shortcut
}

/** A pinned shortcut's menu buttons: Remove (unless the layout is locked), then its app's info. */
internal fun pinnedShortcutOptions(model: HomeModel): List<PopupOption> = buildList {
    if (!model.settings.lockLayout) add(PopupOption.REMOVE)
    add(PopupOption.APP_INFO)
}

/**
 * The long-press menu of a shortcut another app pinned to a grid page: the same card as an app's,
 * with Remove (it leaves the page and is unpinned) and its app's App info.
 */
@Composable
private fun PinnedShortcutPopupContent(
    request: AppPopupRequest,
    content: GridContent.Shortcut,
    model: HomeModel,
    ui: HomeUiState,
    actions: HomeActions,
    progress: () -> Float,
) {
    val colors = popupColors()
    val shortcut = content.shortcut
    val itemId = (request.source as ItemSource.Grid).itemId

    fun choose(option: PopupOption) {
        ui.popup = null
        when (option) {
            PopupOption.REMOVE -> actions.gridRemove(itemId)
            PopupOption.APP_INFO -> actions.openAppInfo(request.app)
            else -> Unit
        }
    }

    PopupFrame(
        anchor = request.anchor,
        icon = { ShortcutIconImage(shortcut.icon, content.app?.icon, content.greyed, Modifier.fillMaxSize()) },
        colors = colors,
        progress = progress,
        onDismiss = { ui.popup = null },
    ) {
        MenuCard(
            appLabel = shortcut.label,
            appIcon = shortcut.icon ?: request.app.icon,
            shortcuts = emptyList(),
            options = pinnedShortcutOptions(model),
            colors = colors,
            onShortcut = { _, _ -> },
            onOption = ::choose,
        )
    }
}

/**
 * The long-press menu of an app, One UI 8 style: a frosted rounded card above the icon (below
 * when there's no room) with the app's shortcuts on top and a row of buttons underneath, over a
 * light dim that leaves the pressed icon showing.
 */
@Composable
private fun AppPopupContent(
    request: AppPopupRequest,
    model: HomeModel,
    ui: HomeUiState,
    actions: HomeActions,
    progress: () -> Float,
) {
    val app = request.app
    var selecting by remember { mutableStateOf(false) }
    if (selecting) {
        SelectForFolder(request, model, ui, actions, progress)
        return
    }

    val context = LocalContext.current
    val colors = popupColors()
    val iconPx = with(LocalDensity.current) { ShortcutIconSize.roundToPx() }
    val extras by produceState<PopupExtras?>(null, app.key, actions) {
        value = withContext(Dispatchers.IO) { loadExtras(actions, app, iconPx) }
    }
    // Appear once the shortcuts are in (usually a few ms), so the card doesn't grow while opening.
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        withTimeoutOrNull(ShortcutWaitMillis) { snapshotFlow { extras }.first { it != null } }
        reveal.animateTo(1f, tween(220, easing = OneUiEaseOut))
    }
    val options = popupOptions(request.source, model, extras?.hasWidgets == true, extras?.canUninstall == true)
    val noSpace = stringResource(R.string.popup_no_space)

    fun choose(option: PopupOption) {
        if (option == PopupOption.SELECT) {
            selecting = true
            return
        }
        ui.popup = null
        val source = request.source
        when (option) {
            PopupOption.APP_INFO -> actions.openAppInfo(app)
            PopupOption.WIDGETS -> ui.sheet = SheetRequest.Widgets(WidgetTarget.PAGE, app.packageName, app.user)
            PopupOption.REPLACE -> when (source) {
                is ItemSource.Ring -> ui.sheet = SheetRequest.PickApp(PickPurpose.RingReplace(source.pageId, app.key))
                is ItemSource.Dock -> ui.sheet = SheetRequest.PickApp(PickPurpose.DockSlot(source.slot))
                else -> Unit
            }
            PopupOption.ADD_NEXT -> if (source is ItemSource.Ring) {
                ui.sheet = SheetRequest.PickApp(PickPurpose.RingAdd(source.pageId, app.key))
            }
            PopupOption.REMOVE -> when (source) {
                is ItemSource.Ring -> actions.ringRemove(source.pageId, app.key)
                is ItemSource.Dock -> actions.dockSet(source.slot, null)
                is ItemSource.Grid -> actions.gridRemove(source.itemId)
                else -> Unit
            }
            PopupOption.REMOVE_FROM_FOLDER -> if (source is ItemSource.InFolder) actions.folderRemove(source.folderId, app.key)
            PopupOption.ADD_TO_HOME -> if (actions.gridAdd(app.key) == null) Toast.makeText(context, noSpace, Toast.LENGTH_SHORT).show()
            PopupOption.UNINSTALL -> actions.uninstall(app)
            PopupOption.SELECT -> Unit
        }
    }

    fun startShortcut(shortcut: PopupShortcut, bounds: Rect) {
        ui.popup = null
        shortcut.info?.let { actions.startShortcut(it, bounds) }
    }

    PopupFrame(
        anchor = request.anchor,
        icon = { Image(app.icon, contentDescription = null) },
        colors = colors,
        progress = { minOf(progress(), reveal.value) },
        onDismiss = { ui.popup = null },
    ) {
        MenuCard(
            appLabel = app.label,
            appIcon = app.icon,
            shortcuts = extras?.shortcuts.orEmpty(),
            options = options,
            colors = colors,
            onShortcut = ::startShortcut,
            onOption = ::choose,
        )
    }
}

/**
 * "Select": pick apps (this one ticked already) and put them in a new folder, which then opens.
 * From the Apps screen (or one of its folders) the folder goes there, else to the widget page;
 * with no room there nothing is made and One UI's "no space" message shows.
 */
@Composable
private fun SelectForFolder(request: AppPopupRequest, model: HomeModel, ui: HomeUiState, actions: HomeActions, progress: () -> Float) {
    val context = LocalContext.current
    val folderName = stringResource(R.string.popup_folder_name)
    val noSpace = stringResource(R.string.popup_no_space)
    val hidden = model.settings.hiddenApps
    val apps = remember(model.apps, hidden) { model.apps.filter { it.key !in hidden } }
    SelectAppsSheet(
        apps = apps,
        initiallySelected = request.app.key,
        onDismiss = { ui.popup = null },
        onCreateFolder = { keys ->
            ui.popup = null
            val created = actions.folderCreateFromSelection(folderName, keys, request.source)
            if (created == null) {
                Toast.makeText(context, noSpace, Toast.LENGTH_SHORT).show()
            } else {
                val where = created.gridItemId?.let { ItemSource.Grid(it) } ?: ItemSource.Drawer
                ui.folder = FolderRequest(created.folderId, request.anchor, where)
            }
        },
        modifier = Modifier.graphicsLayer { alpha = progress() },
    )
}

private fun loadExtras(actions: HomeActions, app: AppEntry, iconPx: Int): PopupExtras {
    val shortcuts = actions.shortcutsFor(app).take(ShortcutOrder.MAX_SHORTCUTS).map { s ->
        PopupShortcut(
            id = s.id,
            shortLabel = (s.shortLabel ?: s.longLabel)?.toString().orEmpty(),
            longLabel = s.longLabel?.toString().orEmpty(),
            icon = actions.shortcutIcon(s, iconPx),
            info = s,
        )
    }
    return PopupExtras(shortcuts, hasWidgets = actions.hasWidgets(app), canUninstall = actions.canUninstall(app))
}

/**
 * The dim, the pressed icon ([icon], drawn at [anchor]'s size) kept above it, and the card placed
 * next to the icon. [anchor] is in window coordinates; the frame converts it to its own. The card
 * grows out of the icon.
 */
@Composable
private fun PopupFrame(
    anchor: Rect,
    icon: @Composable () -> Unit,
    colors: PopupColors,
    progress: () -> Float,
    onDismiss: () -> Unit,
    card: @Composable () -> Unit,
) {
    val closeLabel = stringResource(R.string.popup_close)
    val density = LocalDensity.current
    val insets = WindowInsets.safeDrawing
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = progress() }
                    .background(colors.menuDim)
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                    .semantics {
                        contentDescription = closeLabel
                        onClick { onDismiss(); true }
                    },
            )
            Box(propagateMinConstraints = true) { icon() }
            Box(
                // Touches on the card never reach the dim behind it.
                Modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } },
            ) {
                card()
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val margin = ScreenMargin.roundToPx()
        val top = insets.getTop(density) + margin
        val bottom = height - insets.getBottom(density) - margin
        val dim = measurables[0].measure(Constraints.fixed(width, height))
        val iconPlaceable = measurables[1].measure(
            Constraints.fixed(anchor.width.roundToInt().coerceAtLeast(0), anchor.height.roundToInt().coerceAtLeast(0)),
        )
        val cardPlaceable = measurables[2].measure(
            Constraints(maxWidth = (width - 2 * margin).coerceAtLeast(0), maxHeight = (bottom - top).coerceAtLeast(0)),
        )
        layout(width, height) {
            dim.place(0, 0)
            val origin = coordinates?.positionInWindow() ?: Offset.Zero
            val local = anchor.translate(-origin)
            val cardW = cardPlaceable.width
            val cardH = cardPlaceable.height
            val x: Int
            val y: Int
            if (anchor.isEmpty) {
                x = (width - cardW) / 2
                y = (height - cardH) / 2
            } else {
                iconPlaceable.place(local.left.roundToInt(), local.top.roundToInt())
                x = (local.center.x - cardW / 2f).roundToInt().coerceIn(margin, (width - margin - cardW).coerceAtLeast(margin))
                val above = (local.top - AnchorGap.toPx() - cardH).roundToInt()
                val below = (local.bottom + AnchorGap.toPx() + LabelRoom.toPx()).roundToInt()
                y = when {
                    above >= top -> above
                    below + cardH <= bottom -> below
                    else -> (bottom - cardH).coerceAtLeast(top)
                }
            }
            val pivotX = if (cardW > 0 && !anchor.isEmpty) (local.center.x - x) / cardW else 0.5f
            val pivotY = if (cardH > 0 && !anchor.isEmpty) (local.center.y - y) / cardH else 0.5f
            cardPlaceable.placeWithLayer(x, y) {
                val p = progress()
                alpha = (p * 1.6f).coerceAtMost(1f)
                val scale = 0.55f + 0.45f * p
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(pivotX, pivotY)
            }
        }
    }
}

/** The menu card: shortcuts (if any), a divider, then the buttons. */
@Composable
private fun MenuCard(
    appLabel: String,
    appIcon: ImageBitmap,
    shortcuts: List<PopupShortcut>,
    options: List<PopupOption>,
    colors: PopupColors,
    onShortcut: (PopupShortcut, Rect) -> Unit,
    onOption: (PopupOption) -> Unit,
) {
    val shape = RoundedCornerShape(CardCorner)
    Column(
        Modifier
            .width(CardWidth)
            .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.2f), spotColor = Color.Black.copy(alpha = 0.28f))
            .clip(shape)
            .background(colors.card)
            .semantics { paneTitle = appLabel },
    ) {
        if (shortcuts.isNotEmpty()) {
            Column(Modifier.padding(top = 8.dp, bottom = 6.dp)) {
                shortcuts.forEach { shortcut ->
                    key(shortcut.id) { ShortcutRow(shortcut, appIcon, colors, onShortcut) }
                }
            }
            Box(
                Modifier
                    .padding(horizontal = ShortcutPaddingH)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.divider),
            )
        }
        OptionRows(options, colors, onOption)
    }
}

@Composable
private fun ShortcutRow(shortcut: PopupShortcut, appIcon: ImageBitmap, colors: PopupColors, onClick: (PopupShortcut, Rect) -> Unit) {
    val holder = remember { CoordinatesHolder() }
    val style = TextStyle(color = colors.text, fontSize = 15.sp, lineHeight = 20.sp)
    val label = rememberFittingLabel(shortcut, style)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(ShortcutRowHeight)
            .clickable(role = Role.Button) { onClick(shortcut, holder.bounds()) }
            .padding(horizontal = ShortcutPaddingH),
    ) {
        Image(
            shortcut.icon ?: appIcon,
            contentDescription = null,
            modifier = Modifier
                .size(ShortcutIconSize)
                .onGloballyPositioned { holder.coordinates = it },
        )
        Spacer(Modifier.width(ShortcutIconGap))
        Text(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The long label when it fits on one line (like Launcher3 and One UI), else the short one. */
@Composable
private fun rememberFittingLabel(shortcut: PopupShortcut, style: TextStyle): String {
    val measurer = rememberTextMeasurer(cacheSize = 8)
    val density = LocalDensity.current
    return remember(shortcut.longLabel, shortcut.shortLabel, style, density) {
        val available = with(density) { (CardWidth - ShortcutPaddingH * 2 - ShortcutIconSize - ShortcutIconGap).roundToPx() }
        val long = shortcut.longLabel
        if (long.isNotEmpty() && measurer.measure(long, style, maxLines = 1, softWrap = false).size.width <= available) {
            long
        } else {
            shortcut.shortLabel.ifEmpty { long }
        }
    }
}

/** Buttons in rows of up to four, spread evenly (six become two rows of three). */
@Composable
private fun OptionRows(options: List<PopupOption>, colors: PopupColors, onOption: (PopupOption) -> Unit) {
    if (options.isEmpty()) return
    val rows = (options.size + MaxOptionsPerRow - 1) / MaxOptionsPerRow
    val perRow = (options.size + rows - 1) / rows
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp)) {
        options.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                val missing = perRow - row.size
                if (missing > 0) Spacer(Modifier.weight(missing / 2f))
                row.forEach { option ->
                    key(option) { OptionButton(option, colors, Modifier.weight(1f)) { onOption(option) } }
                }
                if (missing > 0) Spacer(Modifier.weight(missing / 2f))
            }
        }
    }
}

@Composable
private fun OptionButton(option: PopupOption, colors: PopupColors, modifier: Modifier, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 8.dp),
    ) {
        Icon(painterResource(option.icon), contentDescription = null, tint = colors.icon, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        // Long labels ("Información de aplicación") shrink a little to fit two lines instead of
        // being cut off.
        BasicText(
            text = stringResource(option.label),
            style = TextStyle(color = colors.text, fontSize = 12.sp, lineHeight = 1.2.em, textAlign = TextAlign.Center),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
        )
    }
}

private class CoordinatesHolder {
    var coordinates: LayoutCoordinates? = null

    fun bounds(): Rect = coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
}
