package com.homebase.launcher.ui.drawer

import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.DrawerItem
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.SelectSurface
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.ui.dnd.DragItem
import com.homebase.launcher.ui.home.PageIndicator
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One UI 8's Apps screen, opened by swiping up on the home screen; [HomeUiState.drawer] is how
 * far open it is.
 *
 * Pages of apps (settings' drawer columns x rows) over the blurred, dimmed wallpaper, page dots,
 * and at the bottom the search pill with the microphone and More options (Sort, Clean up pages,
 * Settings). Swipe down anywhere to close it; tap an app to open it, long press for its menu and
 * then drag to rearrange (custom order) or drop it on another app to make a folder.
 *
 * "Select" in an app's menu puts it into selection mode ([HomeUiState.selection] on the Apps
 * screen): apps get check circles and a tap ticks them, while the search pill, rearranging and
 * swiping down to close are off; the selection bar at the top acts on them.
 *
 * Always called by the home screen: while closed it keeps only its state (page, search field,
 * drag, voice search) and the search index, and composes nothing on screen, so it reopens on the
 * page it was left on. The pages, dots and search pill are composed again at each opening.
 */
@Composable
fun AppDrawer(model: HomeModel, ui: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    AppsScreen(model, ui, actions, WindowInsets.systemBars, modifier)
}

/** What the Apps screen remembers between openings and while open. */
@Stable
internal class AppsScreenState {
    var searching by mutableStateOf(false)
    val query = TextFieldState()
    var menu by mutableStateOf<DrawerMenuPage?>(null)

    /** Focus the search field (and raise the keyboard) once it shows. */
    var focusSearch by mutableStateOf(false)

    /** The order to show after a drop until the model has it (the store updates asynchronously). */
    var pendingOrder by mutableStateOf<List<String>?>(null)

    /** The Work tab is chosen (it shows only while the phone has work apps, see [ProfileTabs]). */
    var workTab by mutableStateOf(false)

    /**
     * "Pause work apps" or "Resume" was tapped and the work apps aren't there yet: the Work tab's
     * button waits meanwhile (see [WorkAppsRequest]).
     */
    var workRequest by mutableStateOf<WorkAppsRequest?>(null)

    /** Where the keyboard's search key opens the first result from. */
    val searchBounds = SearchLaunchBounds()

    /** Voice input is open; its answer may come after the home screen stopped and closed this. */
    var voicePending = false
    var closedAt = 0L

    fun openSearch() {
        menu = null
        searching = true
        focusSearch = true
    }

    fun closeSearch() {
        searching = false
        focusSearch = false
        query.clearText()
    }

    /** [items] in [pendingOrder] while one is set. */
    fun ordered(items: List<DrawerItem>): List<DrawerItem> {
        val order = pendingOrder ?: return items
        val byId = items.associateBy { it.id }
        return order.mapNotNull { byId[it] }
    }
}

/**
 * The work apps were asked to be [paused] (or resumed) at [at] ([SystemClock.uptimeMillis]). The
 * system stops or starts the work profile, then broadcasts it and the app list is read again: the
 * Work tab's button waits until the work apps get there, or [WorkRequestMillis] at most (resuming
 * may first ask for the work profile's lock, which can be cancelled), as Launcher3's does.
 */
@Immutable
internal data class WorkAppsRequest(val paused: Boolean, val at: Long)

/** How long the Work tab's button waits at most after a tap (see [WorkAppsRequest]). */
internal const val WorkRequestMillis = 5_000L

/** [AppDrawer] with the window insets to keep clear of (tests pass fixed ones). */
@Composable
internal fun AppsScreen(
    model: HomeModel,
    ui: HomeUiState,
    actions: HomeActions,
    insets: WindowInsets,
    modifier: Modifier = Modifier,
    state: AppsScreenState = remember { AppsScreenState() },
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val visible by remember(ui) { derivedStateOf { ui.drawer.isVisible } }

    // With work apps on the phone, Personal and Work tabs, each with its own pages.
    val tabs = remember(model.apps) { ProfileTabs.shown(model.apps) }
    val onWorkTab = tabs && state.workTab
    val items = state.ordered(if (tabs) ProfileTabs.items(model.drawer, onWorkTab) else model.drawer)
    val columns = model.settings.drawerColumns.coerceAtLeast(1)
    val rows = model.settings.drawerRows.coerceAtLeast(1)
    val perPage = columns * rows
    val pageCount = ((items.size + perPage - 1) / perPage).coerceAtLeast(1)
    val pagerState = rememberPagerState(pageCount = { pageCount })
    val drag = remember(pagerState) { DrawerDragController(scope, pagerState, ui) }

    // Voice search. Registered while closed too: the recogniser may cover the home screen long
    // enough for it to stop (which closes this), and its answer reopens the search.
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        state.voicePending = false
        val text = if (result.resultCode == Activity.RESULT_OK) DrawerIntents.voiceResult(result.data) else null
        if (text != null) {
            state.menu = null
            state.searching = true
            state.query.setTextAndPlaceCursorAtEnd(text)
            if (!ui.drawer.isOpen) ui.drawer.open(scope)
        }
    }

    // Registered once for the home screen's lifetime, not at every opening.
    val blur = rememberCrossWindowBlurEnabled()
    // The mic shows only when a speech recogniser is installed (checked again when apps change).
    val voiceAvailable = remember(model.apps) { DrawerIntents.canSearchByVoice(context) }

    // A drop is shown right away; the model follows a moment later.
    LaunchedEffect(model.drawer) { state.pendingOrder = null }

    LaunchedEffect(visible) {
        if (visible) {
            if (SystemClock.uptimeMillis() - state.closedAt > DrawerDimens.KeepPageMillis) {
                // Back to the first page, of the Personal tab.
                state.workTab = false
                if (pagerState.currentPage != 0) pagerState.scrollToPage(0)
            }
        } else {
            state.closedAt = SystemClock.uptimeMillis()
            state.menu = null
            state.pendingOrder = null
            if (!state.voicePending) state.closeSearch()
            drag.cancel()
            // Selection mode on the Apps screen ends with it.
            if (ui.selection?.surface == SelectSurface.APPS) ui.selection = null
        }
    }

    // Built while closed (only when the apps change), not in the first frame of each opening.
    // With tabs too it looks through every app, as Launcher3's search does; the chosen tab's apps
    // come first among equally good matches (the same app in both profiles: this tab's copy).
    val wholeIndex = remember(model.apps, model.settings.hiddenApps) { AppSearch.index(model.apps, model.settings.hiddenApps) }
    val searchIndex = remember(wholeIndex, tabs, onWorkTab) { if (tabs) wholeIndex.sortedBy { it.app.isWork != onWorkTab } else wholeIndex }

    if (!visible) return

    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    if (blur) WindowBlurBehind(progress = { ui.drawer.progress })
    KeyboardDoesNotPan(active = state.searching)

    // Pages fade out and results in when searching; read in draw lambdas, or via derived states.
    val searchFade = animateFloatAsState(if (state.searching) 1f else 0f, tween(220), label = "search")
    // While an app is held with "Add to Home" showing at the top, the pages shrink a little towards
    // the bottom so that bar covers none of their icons.
    // Selection mode's bar sits there too.
    val selection = ui.selection?.takeIf { it.surface == SelectSurface.APPS }
    val makeRoom = animateFloatAsState(if (ui.dnd.drawerApp != null || selection != null) 1f else 0f, tween(200), label = "addToHomeRoom")
    val pagesShown by remember { derivedStateOf { searchFade.value < 1f } }
    val resultsShown by remember { derivedStateOf { searchFade.value > 0f } }
    val dim = if (blur) DrawerDimens.DimWithBlur else DrawerDimens.DimWithoutBlur
    val rise = with(density) { DrawerDimens.Rise.toPx() }

    val folderName = stringResource(R.string.drawer_new_folder)
    val dragAllowed = model.drawerSort == DrawerSort.CUSTOM && !state.searching && state.menu == null && !model.loading && selection == null
    // A tab's moves count in the whole Apps screen's order; the Work tab makes no folders (they
    // would show on the Personal tab).
    val wholeOrder = if (tabs) model.drawer.map { it.id } else null
    SideEffect {
        drag.items = items
        drag.order = wholeOrder
        drag.foldersAllowed = !onWorkTab
        drag.actions = actions
        drag.newFolderName = folderName
        drag.allowed = dragAllowed
        drag.haptics = haptics
        drag.onCommitted = { state.pendingOrder = it }
    }

    fun closeSearch() {
        focusManager.clearFocus()
        state.closeSearch()
    }

    // Selecting happens on the pages: the search and the More options menu close.
    val selecting = selection != null
    LaunchedEffect(selecting) {
        if (selecting) {
            state.menu = null
            if (state.searching) closeSearch()
        }
    }
    // The pages show the tab the selection is on: started from the search's results (which show
    // both tabs' apps), it may be the other one.
    LaunchedEffect(selection) {
        if (selection != null && tabs && selection.workTab != state.workTab) {
            state.workTab = selection.workTab
            state.pendingOrder = null
            drag.cancel()
            pagerState.scrollToPage(0)
        }
    }

    LaunchedEffect(state.focusSearch) {
        if (state.focusSearch) {
            focusRequester.requestFocus()
            keyboard?.show()
            state.focusSearch = false
        }
    }

    BackHandler(enabled = (state.searching || state.menu != null) && !ui.hasOverlay) {
        if (state.menu != null) state.menu = null else closeSearch()
    }

    val currentState by rememberUpdatedState(state)
    val title = stringResource(R.string.drawer_apps_screen)
    // An open folder or a sheet on top is modal: TalkBack can't reach the Apps screen behind it (One
    // UI). A long-press menu isn't: the finger that opened it can still drag the app out. Behind
    // the Apps screen's own More options menu, only the menu (and what closes it) can be reached.
    val covered = ui.folder != null || ui.sheet != null
    val behindMenu = if (state.menu != null) Modifier.clearAndSetSemantics { } else Modifier
    Box(
        modifier
            .fillMaxSize()
            .drawBehind {
                // The scrim over the (blurred) wallpaper, following the open fraction.
                val alpha = (dim + DrawerDimens.SearchDim * searchFade.value) * ui.drawer.progress
                drawRect(Color.Black.copy(alpha = alpha.coerceIn(0f, 1f)))
            }
            .then(if (covered) Modifier.clearAndSetSemantics { } else Modifier.semantics { paneTitle = title })
            .drawerCloseGesture(
                enabled = {
                    val s = currentState
                    ui.drawer.isOpen && !s.searching && s.menu == null && !drag.isDragging && !ui.hasOverlay && ui.selection == null
                },
                onDrag = { dy, travel -> ui.drawer.dragBy(-dy / travel) },
                onEnd = { velocityY, travel -> ui.drawer.release(scope, -velocityY / travel) },
            ),
    ) {
        // Apps rise a little and fade in as the screen opens.
        val opening = Modifier.graphicsLayer {
            val p = ui.drawer.progress
            alpha = ((p - 0.15f) / 0.85f).coerceIn(0f, 1f)
            translationY = (1f - p) * rise
        }

        Column(
            Modifier
                .fillMaxSize()
                .then(behindMenu)
                .windowInsetsPadding(insets)
                .then(opening),
        ) {
            if (tabs) {
                ProfileTabRow(
                    work = onWorkTab,
                    onSelect = { work ->
                        if (work != state.workTab) {
                            state.workTab = work
                            state.pendingOrder = null
                            drag.cancel()
                            scope.launch { pagerState.scrollToPage(0) }
                        }
                    },
                    // Out of the way of "Add to Home" and selection mode's bar, which sit there.
                    enabled = selection == null && !drag.isDragging,
                    modifier = Modifier.graphicsLayer { alpha = 1f - makeRoom.value },
                )
            }
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = if (tabs) DrawerTabDimens.GridTop else DrawerDimens.GridTop)
                    .graphicsLayer {
                        alpha = 1f - searchFade.value
                        val scale = 1f - (1f - AddToHomeScale) * makeRoom.value
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    },
            ) {
                val grid = with(density) {
                    DrawerGrid(
                        width = constraints.maxWidth,
                        height = constraints.maxHeight,
                        columns = columns,
                        rows = rows,
                        sidePadding = DrawerDimens.GridSide.roundToPx(),
                        iconSize = HomeDimens.IconSize.roundToPx(),
                        itemHeight = (HomeDimens.IconSize + HomeDimens.LabelGap).roundToPx() + HomeDimens.LabelLineHeight.roundToPx(),
                    )
                }
                SideEffect { drag.grid = grid }
                if (pagesShown) {
                    DrawerPages(
                        items = drag.display(items),
                        grid = grid,
                        pagerState = pagerState,
                        drag = drag,
                        badgeFor = { item ->
                            when (item) {
                                is DrawerItem.App -> model.badgeFor(item.app)
                                is DrawerItem.FolderItem -> model.badgeFor(item.folder)
                            }
                        },
                        badgeStyle = model.settings.badgeStyle,
                        onAppClick = { app, bounds -> actions.launch(app, bounds) },
                        onAppLongClick = { app, bounds ->
                            ui.popup = AppPopupRequest(app, bounds, ItemSource.Drawer)
                            // Not rearranging (alphabetical order): moving takes the app to the home screen.
                            if (!dragAllowed) ui.dnd.arm(DragItem.App(app), ItemSource.Drawer, bounds)
                        },
                        onFolderClick = { folder, bounds -> ui.folder = FolderRequest(folder.id, bounds, ItemSource.Drawer) },
                        selection = selection,
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { drag.pagesCoordinates = it }
                            .drawerReorderGesture(drag),
                    )
                    DragShadow(drag)
                }
                if (model.loading && items.isEmpty()) {
                    val loading = stringResource(R.string.drawer_loading)
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(36.dp)
                            .semantics { contentDescription = loading },
                    )
                }
            }
            if (onWorkTab && pagesShown) {
                val workApps = remember(model.apps) { model.apps.filter { it.isWork } }
                val paused = workApps.all { it.profilePaused }
                val request = state.workRequest
                LaunchedEffect(request, paused) {
                    if (request == null) return@LaunchedEffect
                    if (request.paused != paused) delay(WorkRequestMillis - (SystemClock.uptimeMillis() - request.at))
                    state.workRequest = null
                }
                WorkAppsButton(
                    paused = paused,
                    enabled = !state.searching && selection == null && request == null,
                    onClick = {
                        state.workRequest = WorkAppsRequest(paused = !paused, at = SystemClock.uptimeMillis())
                        workApps.map { it.user }.distinct().forEach { actions.setWorkAppsPaused(it, !paused) }
                    },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .graphicsLayer { alpha = 1f - searchFade.value },
                )
            }
            DrawerDots(
                pagerState = pagerState,
                pageCount = pageCount,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DrawerDimens.DotsHeight)
                    .graphicsLayer { alpha = 1f - searchFade.value },
            )
            Spacer(Modifier.height(DrawerDimens.BarHeight + DrawerDimens.BarBottom))
        }

        if (state.searching || resultsShown) {
            DrawerSearchResults(
                query = state.query,
                index = searchIndex,
                columns = columns,
                badgeFor = model::badgeFor,
                badgeStyle = model.settings.badgeStyle,
                onLaunch = { app, bounds -> actions.launch(app, bounds) },
                onLongPress = { app, bounds ->
                    ui.popup = AppPopupRequest(app, bounds, ItemSource.Drawer)
                    ui.dnd.arm(DragItem.App(app), ItemSource.Drawer, bounds)
                },
                onSearchStore = actions::drawerSearchStore,
                modifier = Modifier
                    .fillMaxSize()
                    .then(behindMenu)
                    .windowInsetsPadding(insets.union(WindowInsets.ime))
                    // Below the tabs, which stay to switch whose apps come first.
                    .padding(
                        top = 8.dp + if (tabs) DrawerTabDimens.Total else 0.dp,
                        bottom = DrawerDimens.BarHeight + DrawerDimens.BarBottom + 8.dp,
                    )
                    .graphicsLayer { alpha = searchFade.value },
                launchBounds = state.searchBounds,
            )
        }

        if (!selecting) DrawerSearchBar(
            searching = state.searching,
            query = state.query,
            focusRequester = focusRequester,
            onOpenSearch = state::openSearch,
            onCloseSearch = ::closeSearch,
            onVoice = if (!voiceAvailable) null else ({
                try {
                    state.voicePending = true
                    voice.launch(DrawerIntents.voiceSearch())
                } catch (e: ActivityNotFoundException) {
                    state.voicePending = false
                    Toast.makeText(context, R.string.drawer_voice_unavailable, Toast.LENGTH_SHORT).show()
                }
            }),
            onMore = {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                state.menu = DrawerMenuPage.MAIN
            },
            onSubmit = {
                // The keyboard's search key opens the first result, growing out of its icon as a
                // tap does (out of the search pill if the result isn't laid out yet).
                val first = AppSearch.search(searchIndex, state.query.text).firstOrNull()
                if (first != null) actions.launch(first, state.searchBounds.boundsFor(first)) else keyboard?.hide()
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(behindMenu)
                .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom).union(WindowInsets.ime))
                .padding(start = DrawerDimens.BarSide, end = DrawerDimens.BarSide, bottom = DrawerDimens.BarBottom)
                .then(opening)
                .onGloballyPositioned { state.searchBounds.pill = it },
        )

        state.menu?.let { page ->
            DrawerMoreMenu(
                page = page,
                sort = model.drawerSort,
                onDismiss = { state.menu = null },
                onOpenSort = { state.menu = DrawerMenuPage.SORT },
                onSort = { sort ->
                    state.menu = null
                    if (sort != model.drawerSort) actions.drawerSetSort(sort)
                },
                onCleanUp = {
                    state.menu = null
                    actions.drawerCleanUpPages()
                },
                onSettings = {
                    state.menu = null
                    actions.openHomeSettings()
                },
                modifier = Modifier
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(end = DrawerDimens.BarSide, bottom = DrawerDimens.BarBottom + DrawerDimens.BarHeight + 10.dp),
            )
        }
    }
}

/** How small the pages get while "Add to Home" shows (see AppsScreen). */
private const val AddToHomeScale = 0.92f

/** Page dots above the search bar (only with more than one page), read by TalkBack as "Page 1 of 3". */
@Composable
private fun DrawerDots(pagerState: PagerState, pageCount: Int, modifier: Modifier = Modifier) {
    if (pageCount <= 1) {
        Spacer(modifier)
        return
    }
    val description = stringResource(R.string.drawer_page, pagerState.currentPage + 1, pageCount)
    PageIndicator(
        pagerState = pagerState,
        pageCount = pageCount,
        homePage = -1,
        modifier = modifier.semantics { contentDescription = description },
    )
}

/**
 * Swipe down anywhere to close the Apps screen, following the finger. Decided at touch slop in
 * the Initial pass: a mostly-downward move takes the touch from the pages and icons below; a
 * sideways one is left to the pager; a finger that rests for a long press is left to the icon
 * (menu, then drag to rearrange). [onDrag] and [onEnd] get px and px/s plus the travel for a full
 * close (a fraction of this element's height, like opening).
 */
private fun Modifier.drawerCloseGesture(
    enabled: () -> Boolean,
    onDrag: (dy: Float, travel: Float) -> Unit,
    onEnd: (velocityY: Float, travel: Float) -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!enabled()) return@awaitEachGesture
        val slop = viewConfiguration.touchSlop
        val longPress = viewConfiguration.longPressTimeoutMillis
        val travel = (size.height * DrawerDimens.Travel).coerceAtLeast(1f)
        var total = Offset.Zero
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) return@awaitEachGesture
            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!change.pressed || change.isConsumed) return@awaitEachGesture
            if (change.uptimeMillis - down.uptimeMillis >= longPress && total.getDistance() <= slop) return@awaitEachGesture
            total += change.positionChange()
            if (total.getDistance() <= slop) continue
            if (total.y <= 0f || abs(total.y) <= abs(total.x)) return@awaitEachGesture
            change.consume()
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            tracker.addPosition(change.uptimeMillis, change.position)
            onDrag(total.y, travel)
            while (true) {
                val next = awaitPointerEvent(PointerEventPass.Initial)
                val c = next.changes.firstOrNull { it.id == down.id }
                if (c == null || !c.pressed) break
                tracker.addPosition(c.uptimeMillis, c.position)
                onDrag(c.positionChange().y, travel)
                next.changes.forEach { it.consume() }
            }
            onEnd(tracker.calculateVelocity().y, travel)
            return@awaitEachGesture
        }
    }
}
