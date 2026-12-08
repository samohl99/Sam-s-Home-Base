package com.homebase.launcher.widgets

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.appwidget.AppWidgetHostView
import android.view.View
import android.widget.RemoteViews
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.R
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetTarget
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.launch

/**
 * The size a widget added to the grid pages gets: the largest of its sizes (by area, then width)
 * that fits on the first page with room for one, trying [preferredPage] first, then the pages in
 * order. Every saved item takes its cells, also a hidden app's ([HomeLayout.gridItems], not what
 * shows). With no room anywhere it goes on a new page at its preferred size.
 *
 * [preferredPage] may also be the empty page after the last one holding something (edit mode's
 * "+" adds it): the widget goes there ([LayoutOps.placeOnPage] takes that page), so it gets the
 * size that fits there, its preferred size, not one from a fuller page.
 */
internal fun pageWidgetSpans(spans: WidgetSpans, layout: HomeLayout, columns: Int, rows: Int, preferredPage: Int? = null): Pair<Int, Int> {
    val pages = (0 until layout.gridPageCount).toList()
    val preferred = preferredPage?.takeIf { it in 0..LayoutOps.lastUsedPage(layout) + 1 }
    val order = listOfNotNull(preferred) + pages.filter { it != preferred }
    return order.firstNotNullOfOrNull { WidgetSizes.spansThatFit(spans, layout.gridItemsOn(it), columns, rows) }
        ?: (spans.spanX.coerceIn(1, columns.coerceAtLeast(1)) to spans.spanY.coerceIn(1, rows.coerceAtLeast(1)))
}

private val SheetCorner = 26.dp
private val CardCorner = 26.dp
private val SidePadding = 16.dp

/** Widget previews are shown at most this big inside their card. */
private val PreviewMaxWidth = 296.dp
private val PreviewMaxHeight = 210.dp

/**
 * One UI 8's widget picker: a full-height sheet with "Widgets", a search field and the apps that
 * have widgets (icon, name, "N widgets"). Tapping an app shows its widgets with previews and sizes;
 * tapping one selects it and "Add" puts it on a grid page (the one [SheetRequest.Widgets.gridPage]
 * names when it has room, else the first with room, else a new page) or page 1's slot (one-row
 * widgets only). Opened from an app's menu ([SheetRequest.Widgets.packageName]) it shows just that app.
 */
@Composable
fun WidgetPicker(request: SheetRequest.Widgets, model: HomeModel, ui: HomeUiState, actions: HomeActions) {
    val host = rememberWidgetHost()
    val palette = widgetPalette()
    val scope = rememberCoroutineScope()
    val cells = host.cells ?: WidgetGrid.DefaultCells

    val catalog by produceState<List<WidgetApp>?>(null, host, model.apps) { value = host.loadCatalog(model.apps) }
    val scoped = remember(catalog, request, cells) { catalog?.let { WidgetCatalog.forRequest(it, request, cells) } }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(scoped, query) { scoped?.let { WidgetCatalog.filter(it, query) } }
    val singleApp = request.packageName != null
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    val openApp = if (singleApp) scoped?.firstOrNull() else scoped?.firstOrNull { it.key == openKey }
    val listState = rememberLazyListState()

    val progress = remember { Animatable(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(420, easing = OneUiDecelerate)) }
    fun close() {
        scope.launch {
            progress.animateTo(0f, tween(240, easing = OneUiStandard))
            if (ui.sheet == request) ui.sheet = null
        }
    }
    BackHandler(enabled = openApp != null && !singleApp) { openKey = null }

    fun add(option: WidgetOption) {
        val spans = WidgetSizes.spans(option.size, cells)
        when (request.target) {
            WidgetTarget.PAGE -> {
                val fit = pageWidgetSpans(spans, model.layout, model.settings.gridColumns, model.settings.gridRows, request.gridPage)
                // Placed when the widget is bound (and set up): see WidgetPlacementEffect.
                ui.pendingWidgetPage = request.gridPage
                actions.widgetAdd(option.info, option.user, WidgetTarget.PAGE, fit.first, fit.second)
            }
            WidgetTarget.SLOT -> actions.widgetAdd(option.info, option.user, WidgetTarget.SLOT, WidgetGrid.SLOT_COLUMNS, WidgetGrid.SLOT_ROWS)
        }
        close()
    }

    val closeLabel = stringResource(R.string.widgets_close)
    val title = stringResource(R.string.widgets_title)
    Box(Modifier.fillMaxSize()) {
        // Dimmed home screen; tap to close. For TalkBack it covers the home screen (nothing behind
        // the sheet can be reached) and closes the sheet.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress.value }
                .background(palette.scrim)
                .pointerInput(Unit) { detectTapGestures { close() } }
                .semantics {
                    contentDescription = closeLabel
                    onClick { close(); true }
                },
        )
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 10.dp),
        ) {
            val sheetHeight = constraints.maxHeight.toFloat()
            Column(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = (1f - progress.value) * sheetHeight + dragY }
                    .clip(RoundedCornerShape(topStart = SheetCorner, topEnd = SheetCorner))
                    .background(palette.sheet)
                    .semantics { paneTitle = title }
                    // Touches on the sheet stay on the sheet (not the scrim behind it).
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Final) } }
                    .imePadding(),
            ) {
                val dragState = rememberDraggableState { dy -> dragY = (dragY + dy).coerceAtLeast(0f) }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            dragState,
                            Orientation.Vertical,
                            onDragStopped = { velocity ->
                                if (dragY > sheetHeight * 0.2f || velocity > 1800f) {
                                    close()
                                } else {
                                    Animatable(dragY).animateTo(0f, tween(200)) { dragY = value }
                                }
                            },
                        )
                        .padding(top = 10.dp, bottom = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(36.dp, 4.dp).background(palette.handle, CircleShape))
                }
                AnimatedContent(
                    targetState = openApp,
                    contentKey = { it?.key },
                    transitionSpec = {
                        if (targetState != null) {
                            (slideInHorizontally(tween(320, easing = OneUiDecelerate)) { it / 5 } + fadeIn(tween(220)))
                                .togetherWith(fadeOut(tween(120)))
                        } else {
                            (slideInHorizontally(tween(320, easing = OneUiDecelerate)) { -it / 5 } + fadeIn(tween(220)))
                                .togetherWith(slideOutHorizontally(tween(200)) { it / 5 } + fadeOut(tween(120)))
                        }
                    },
                    label = "widgetPickerPage",
                    modifier = Modifier.weight(1f),
                ) { app ->
                    if (app == null) {
                        AppListPage(
                            apps = shown,
                            query = query,
                            onQuery = { query = it },
                            target = request.target,
                            listState = listState,
                            palette = palette,
                            onOpen = { openKey = it.key },
                            singleApp = singleApp,
                        )
                    } else {
                        AppWidgetsPage(
                            app = app,
                            cells = cells,
                            target = request.target,
                            palette = palette,
                            host = host,
                            onBack = { if (singleApp) close() else openKey = null },
                            onAdd = ::add,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppListPage(
    apps: List<WidgetApp>?,
    query: String,
    onQuery: (String) -> Unit,
    target: WidgetTarget,
    listState: LazyListState,
    palette: WidgetPalette,
    onOpen: (WidgetApp) -> Unit,
    singleApp: Boolean,
) {
    Column(Modifier.fillMaxSize()) {
        Text(
            stringResource(R.string.widgets_title),
            color = palette.text,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(start = 24.dp, end = 24.dp, top = 8.dp)
                .semantics { heading() },
        )
        if (target == WidgetTarget.SLOT) {
            Text(
                stringResource(R.string.widgets_slot_subtitle),
                color = palette.textSecondary,
                fontSize = 14.sp,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp),
            )
        }
        if (!singleApp) {
            SearchField(query, onQuery, palette, Modifier.padding(start = SidePadding, end = SidePadding, top = 16.dp, bottom = 12.dp))
        } else {
            Spacer(Modifier.height(16.dp))
        }
        when {
            apps == null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.textSecondary, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            }
            apps.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f).padding(top = 48.dp), contentAlignment = Alignment.TopCenter) {
                Text(
                    stringResource(if (query.isBlank()) R.string.widgets_none else R.string.widgets_no_results),
                    color = palette.textSecondary,
                    fontSize = 16.sp,
                )
            }
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = SidePadding,
                    end = SidePadding,
                    bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                itemsIndexed(apps, key = { _, app -> app.key }) { index, app ->
                    AppRow(app, first = index == 0, last = index == apps.lastIndex, palette = palette, onClick = { onOpen(app) })
                }
            }
        }
    }
}

/** A row of One UI's grouped list: rounded at the top of the first and bottom of the last row. */
@Composable
private fun AppRow(app: WidgetApp, first: Boolean, last: Boolean, palette: WidgetPalette, onClick: () -> Unit) {
    val top = if (first) CardCorner else 0.dp
    val bottom = if (last) CardCorner else 0.dp
    val count = pluralStringResource(R.plurals.widgets_count, app.widgets.size, app.widgets.size)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(palette.card),
    ) {
        if (!first) {
            Box(Modifier.padding(start = 78.dp, end = 20.dp).fillMaxWidth().height(1.dp).background(palette.textSecondary.copy(alpha = 0.16f)))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 76.dp)
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            AppIconImage(app.icon, 44.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, color = palette.text, fontSize = 17.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(count, color = palette.textSecondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1)
            }
            Image(
                painterResource(R.drawable.ic_widget_chevron),
                contentDescription = null,
                colorFilter = ColorFilter.tint(palette.textSecondary),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun AppIconImage(icon: ImageBitmap?, size: Dp) {
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Image(
            painterResource(R.drawable.ic_widget_add_widgets),
            contentDescription = null,
            colorFilter = ColorFilter.tint(Color(0xFF8A8A8A)),
            modifier = Modifier.size(size).padding(size / 5),
        )
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, palette: WidgetPalette, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val hint = stringResource(R.string.widgets_search_hint)
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = TextStyle(color = palette.text, fontSize = 16.sp),
        cursorBrush = SolidColor(palette.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = hint },
        decorationBox = { inner ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(palette.field)
                    .padding(start = 16.dp),
            ) {
                Image(
                    painterResource(R.drawable.ic_widget_search),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(palette.textSecondary),
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(hint, color = palette.textSecondary, fontSize = 16.sp, maxLines = 1)
                    inner()
                }
                if (query.isNotEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.widgets_clear_search)) { onQuery("") },
                    ) {
                        Image(
                            painterResource(R.drawable.ic_widget_clear),
                            contentDescription = stringResource(R.string.widgets_clear_search),
                            colorFilter = ColorFilter.tint(palette.textSecondary),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.width(16.dp))
                }
            }
        },
    )
}

@Composable
private fun AppWidgetsPage(
    app: WidgetApp,
    cells: WidgetCells,
    target: WidgetTarget,
    palette: WidgetPalette,
    host: WidgetHost,
    onBack: () -> Unit,
    onAdd: (WidgetOption) -> Unit,
) {
    var selectedKey by remember(app.key) { mutableStateOf(app.widgets.singleOrNull()?.key) }
    val selected = app.widgets.firstOrNull { it.key == selectedKey }
    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
            ) {
                Image(
                    painterResource(R.drawable.ic_widget_back),
                    contentDescription = stringResource(R.string.widgets_back),
                    colorFilter = ColorFilter.tint(palette.text),
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            AppIconImage(app.icon, 30.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                app.label,
                color = palette.text,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(start = SidePadding, end = SidePadding, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            itemsIndexed(app.widgets, key = { _, w -> w.key }) { _, option ->
                WidgetCard(
                    option = option,
                    appIcon = app.icon,
                    cells = cells,
                    target = target,
                    selected = option.key == selectedKey,
                    palette = palette,
                    host = host,
                    onClick = { selectedKey = option.key },
                )
            }
        }
        AnimatedVisibility(
            visible = selected != null,
            enter = slideInVertically(tween(260, easing = OneUiDecelerate)) { it } + fadeIn(),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(palette.sheet)
                    .padding(start = 24.dp, end = 24.dp, top = 8.dp)
                    .padding(bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .clickable(role = Role.Button) { selected?.let(onAdd) },
                ) {
                    Text(stringResource(R.string.widgets_add), color = palette.onAccent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun WidgetCard(
    option: WidgetOption,
    appIcon: ImageBitmap?,
    cells: WidgetCells,
    target: WidgetTarget,
    selected: Boolean,
    palette: WidgetPalette,
    host: WidgetHost,
    onClick: () -> Unit,
) {
    val spans = remember(option, cells) { WidgetSizes.spans(option.size, cells) }
    val (spanX, spanY) = if (target == WidgetTarget.SLOT) WidgetGrid.SLOT_COLUMNS to WidgetGrid.SLOT_ROWS else spans.spanX to spans.spanY
    val selectedLabel = stringResource(R.string.widgets_selected)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CardCorner))
            .background(palette.card)
            .border(2.dp, if (selected) palette.accent else Color.Transparent, RoundedCornerShape(CardCorner))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                this.selected = selected
                if (selected) contentDescription = "${option.label}, $selectedLabel"
            }
            .padding(14.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.previewStage)
                .padding(vertical = 18.dp, horizontal = 12.dp),
        ) {
            WidgetPreviewBox(option, appIcon, cells.widgetWidthDp(spanX).dp, cells.widgetHeightDp(spanY).dp, host)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                option.label,
                color = palette.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.widgets_size, spanX, spanY), color = palette.textSecondary, fontSize = 14.sp)
        }
        option.description?.let {
            Text(
                it,
                color = palette.textSecondary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp),
            )
        }
    }
}

/** The widget's preview at its real size on the page, scaled down to fit the card. */
@Composable
private fun WidgetPreviewBox(option: WidgetOption, appIcon: ImageBitmap?, width: Dp, height: Dp, host: WidgetHost) {
    val scale = min(1f, min(PreviewMaxWidth / width, PreviewMaxHeight / height))
    val density = LocalDensity.current
    val maxW = with(density) { (width * scale).roundToPx() }
    val maxH = with(density) { (height * scale).roundToPx() }
    val preview by produceState<WidgetPreview?>(null, option.key) { value = host.loadPreview(option, maxW, maxH) }
    Box(Modifier.size(width * scale, height * scale), contentAlignment = Alignment.Center) {
        when (val p = preview) {
            null -> Unit
            is WidgetPreview.Image -> Image(p.bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            is WidgetPreview.Remote -> RemotePreview(p.views, option, width, height, scale)
            WidgetPreview.None -> AppIconImage(appIcon, 56.dp)
        }
        // Previews are pictures: the card takes the touches, the preview's views get none.
        Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
    }
}

private val previewExecutor = Dispatchers.Default.asExecutor()

/** A RemoteViews preview, laid out at the widget's real size and scaled down. */
@Composable
private fun RemotePreview(views: RemoteViews, option: WidgetOption, width: Dp, height: Dp, scale: Float) {
    AndroidView(
        factory = { ctx ->
            AppWidgetHostView(ctx).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                setExecutor(previewExecutor)
                try {
                    setAppWidget(View.NO_ID, option.info)
                    updateAppWidget(views)
                } catch (e: RuntimeException) {
                    android.util.Log.w("WidgetPicker", "Preview of ${option.provider} failed", e)
                }
            }
        },
        modifier = Modifier
            .requiredSize(width, height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    )
}
