package com.homebase.launcher.ui.picker

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.PickPurpose
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.popup.OneUiEaseOut
import com.homebase.launcher.ui.popup.PopupColors
import com.homebase.launcher.ui.popup.popupColors
import java.text.Normalizer

/** Sizes of the One UI app picker grid. */
private val SheetCorner = 26.dp
private val PickerIconSize = 54.dp
private val CheckSize = 22.dp
private const val Columns = 4

/**
 * Choose an app for a ring slot or the dock (tap picks), or several apps to add to a folder
 * (tick them, then Done). One UI style: a full-height sheet with a search field and a
 * four-column grid of apps in alphabetical order.
 */
@Composable
fun AppPickerSheet(request: SheetRequest.PickApp, model: HomeModel, ui: HomeUiState, actions: HomeActions) {
    val purpose = request.purpose
    val exclude: Set<String> = remember(purpose, model) {
        fun ringKeys(pageId: Int) = model.pages.firstOrNull { it.spec.id == pageId }?.apps.orEmpty().mapTo(HashSet()) { it.key }
        when (purpose) {
            is PickPurpose.RingReplace -> ringKeys(purpose.pageId)
            is PickPurpose.RingAdd -> ringKeys(purpose.pageId)
            is PickPurpose.DockSlot -> model.dock.filterNotNull().mapTo(HashSet()) { it.key }
            is PickPurpose.FolderAdd -> model.folders[purpose.folderId]?.folder?.keys.orEmpty().toSet()
        }
    }
    val hidden = model.settings.hiddenApps
    val apps = remember(model.apps, exclude, hidden) { model.apps.filter { it.key !in exclude && it.key !in hidden } }
    val title = stringResource(
        when (purpose) {
            is PickPurpose.RingReplace -> R.string.popup_picker_replace
            is PickPurpose.RingAdd -> R.string.popup_picker_add
            is PickPurpose.DockSlot -> R.string.popup_picker_dock
            is PickPurpose.FolderAdd -> R.string.popup_folder_add_apps
        },
    )
    AppGridSheet(
        title = title,
        apps = apps,
        onDismiss = { ui.sheet = null },
        multiSelect = purpose is PickPurpose.FolderAdd,
        onConfirm = { keys ->
            ui.sheet = null
            if (purpose is PickPurpose.FolderAdd) actions.folderAdd(purpose.folderId, keys)
        },
        onPick = { app ->
            ui.sheet = null
            when (purpose) {
                is PickPurpose.RingReplace -> actions.ringReplace(purpose.pageId, purpose.oldKey, app.key)
                is PickPurpose.RingAdd -> actions.ringAdd(purpose.pageId, purpose.afterKey, app.key)
                is PickPurpose.DockSlot -> actions.dockSet(purpose.slot, app.key)
                is PickPurpose.FolderAdd -> actions.folderAdd(purpose.folderId, listOf(app.key))
            }
        },
    )
}

/**
 * The app menu's "Select": tick apps ([initiallySelected] already ticked) and create a folder
 * of them. "Create folder" needs at least two apps.
 */
@Composable
fun SelectAppsSheet(
    apps: List<AppEntry>,
    initiallySelected: String,
    onDismiss: () -> Unit,
    onCreateFolder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    AppGridSheet(
        title = stringResource(R.string.popup_picker_select),
        apps = apps,
        onDismiss = onDismiss,
        modifier = modifier,
        multiSelect = true,
        initialSelection = listOf(initiallySelected),
        confirmLabel = R.string.popup_picker_create_folder,
        minSelection = 2,
        onConfirm = onCreateFolder,
    )
}

/** A plain app chooser in a bottom sheet window, for screens without the home overlay. Tap picks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPickerList(title: String, apps: List<AppEntry>, onDismiss: () -> Unit, onPick: (AppEntry) -> Unit) {
    val colors = popupColors()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.sheet,
    ) {
        AppGridContent(
            title = title,
            apps = apps,
            colors = colors,
            onBack = onDismiss,
            multiSelect = false,
            selected = emptyList(),
            onToggle = {},
            onPick = onPick,
            modifier = Modifier.fillMaxHeight(0.92f),
        )
    }
}

/**
 * A full-height picker sheet over the home screen: slides up, dims what's behind, and closes
 * with back (the home screen's back handler) or its own back arrow / Cancel.
 *
 * In [multiSelect] mode apps get check circles and a bottom bar with Cancel and [confirmLabel]
 * (enabled from [minSelection] apps); [onConfirm] gets the ticked keys in the order they were
 * ticked. Otherwise a tap calls [onPick].
 */
@Composable
fun AppGridSheet(
    title: String,
    apps: List<AppEntry>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    multiSelect: Boolean = false,
    initialSelection: List<String> = emptyList(),
    @StringRes confirmLabel: Int = R.string.popup_picker_done,
    minSelection: Int = 1,
    onConfirm: (List<String>) -> Unit = {},
    onPick: (AppEntry) -> Unit = {},
) {
    val colors = popupColors()
    val selected = remember { mutableStateListOf<String>().apply { addAll(initialSelection.distinct()) } }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(300, easing = OneUiEaseOut)) }
    val closeLabel = stringResource(R.string.popup_close)

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = enter.value }
                .background(colors.folderDim)
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .semantics {
                    contentDescription = closeLabel
                    onClick { onDismiss(); true }
                },
        )
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 8.dp)
                .graphicsLayer {
                    translationY = (1f - enter.value) * size.height
                }
                .clip(RoundedCornerShape(topStart = SheetCorner, topEnd = SheetCorner))
                .background(colors.sheet)
                // Touches on the sheet never reach the dim or the home screen.
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
                .navigationBarsPadding()
                .imePadding(),
        ) {
            AppGridContent(
                title = title,
                apps = apps,
                colors = colors,
                onBack = onDismiss,
                multiSelect = multiSelect,
                selected = selected,
                onToggle = { key -> if (!selected.remove(key)) selected.add(key) },
                onPick = onPick,
                modifier = Modifier.weight(1f),
            )
            if (multiSelect) {
                BottomBar(
                    colors = colors,
                    confirmLabel = stringResource(confirmLabel),
                    confirmEnabled = selected.size >= minSelection,
                    onCancel = onDismiss,
                    onConfirm = { onConfirm(selected.toList()) },
                )
            }
        }
    }
}

/** Header (back arrow and title, or the selected count), search field and the app grid. */
@Composable
private fun AppGridContent(
    title: String,
    apps: List<AppEntry>,
    colors: PopupColors,
    onBack: () -> Unit,
    multiSelect: Boolean,
    selected: List<String>,
    onToggle: (String) -> Unit,
    onPick: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    val folded = remember(apps) { apps.map { it to foldForSearch(it.label) } }
    val shown = remember(folded, query) {
        val q = foldForSearch(query.trim())
        if (q.isEmpty()) apps else folded.filter { (_, label) -> label.contains(q) }.map { it.first }
    }
    val heading = if (multiSelect && selected.isNotEmpty()) {
        pluralStringResource(R.plurals.popup_picker_selected, selected.size, selected.size)
    } else {
        title
    }

    Column(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(start = 4.dp, end = 16.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
            ) {
                Icon(
                    painterResource(R.drawable.ic_popup_back),
                    contentDescription = stringResource(R.string.popup_picker_back),
                    tint = colors.icon,
                    modifier = Modifier.size(24.dp),
                )
            }
            Text(
                text = heading,
                color = colors.text,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SearchField(query, { query = it }, colors, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                Text(
                    stringResource(R.string.popup_picker_no_results),
                    color = colors.secondaryText,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(top = 48.dp),
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(Columns),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 16.dp),
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                items(shown, key = { it.key }) { app ->
                    PickerCell(
                        app = app,
                        colors = colors,
                        multiSelect = multiSelect,
                        checked = multiSelect && app.key in selected,
                        onClick = { if (multiSelect) onToggle(app.key) else onPick(app) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, colors: PopupColors, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val placeholder = stringResource(R.string.popup_picker_search)
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = TextStyle(color = colors.text, fontSize = 16.sp),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, capitalization = KeyboardCapitalization.None),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.field)
                    .padding(start = 14.dp, end = 4.dp),
            ) {
                Icon(painterResource(R.drawable.ic_popup_search), contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(placeholder, color = colors.secondaryText, fontSize = 16.sp, maxLines = 1)
                    inner()
                }
                if (query.isNotEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onQuery("") },
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_popup_clear),
                            contentDescription = stringResource(R.string.popup_picker_clear),
                            tint = colors.secondaryText,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun PickerCell(app: AppEntry, colors: PopupColors, multiSelect: Boolean, checked: Boolean, onClick: () -> Unit) {
    val interaction = if (multiSelect) {
        Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .padding(2.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(interaction)
            .padding(vertical = 10.dp, horizontal = 2.dp),
    ) {
        Box(Modifier.size(PickerIconSize)) {
            Image(app.icon, contentDescription = null, modifier = Modifier.size(PickerIconSize))
            if (multiSelect) {
                CheckCircle(checked, colors, Modifier.align(Alignment.TopStart).offset(x = (-6).dp, y = (-6).dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = app.label,
            color = colors.text,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One UI's selection circle: hollow when off, filled blue with a white tick when on. */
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

@Composable
private fun BottomBar(colors: PopupColors, confirmLabel: String, confirmEnabled: Boolean, onCancel: () -> Unit, onConfirm: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 12.dp),
    ) {
        BarButton(stringResource(R.string.popup_picker_cancel), colors, enabled = true, onClick = onCancel, modifier = Modifier.weight(1f))
        Box(Modifier.width(1.dp).height(20.dp).background(colors.divider))
        BarButton(confirmLabel, colors, enabled = confirmEnabled, onClick = onConfirm, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun BarButton(label: String, colors: PopupColors, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Text(
            label,
            color = colors.text.copy(alpha = if (enabled) 1f else 0.38f),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** Lower case without accents, so "camara" finds "Cámara". */
internal fun foldForSearch(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(Diacritics, "").lowercase()

private val Diacritics = Regex("\\p{Mn}+")
