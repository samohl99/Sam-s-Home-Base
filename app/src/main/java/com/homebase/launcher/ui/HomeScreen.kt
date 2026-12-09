package com.homebase.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homebase.launcher.AppHomeActions
import com.homebase.launcher.HomePages
import com.homebase.launcher.HomeViewModel
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.R
import com.homebase.launcher.RingPageUi
import com.homebase.launcher.ScreenLockService
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.settings.OneUiDialog
import com.homebase.launcher.settings.OneUiTheme
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.ui.components.LocalHomeDarkText
import com.homebase.launcher.ui.components.homeContentColor
import com.homebase.launcher.ui.dnd.DragBarHeight
import com.homebase.launcher.ui.dnd.DragController
import com.homebase.launcher.ui.dnd.DragItem
import com.homebase.launcher.ui.dnd.DragLayer
import com.homebase.launcher.ui.dnd.DragSession
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.DropTarget
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.dragAndDrop
import com.homebase.launcher.ui.dnd.rememberDropTarget
import com.homebase.launcher.ui.drawer.AppDrawer
import com.homebase.launcher.ui.edit.EditModeBar
import com.homebase.launcher.ui.folder.FolderPopupLayer
import com.homebase.launcher.ui.gestures.HomeGestureCallbacks
import com.homebase.launcher.ui.gestures.LocalTouchClaims
import com.homebase.launcher.ui.gestures.TouchClaims
import com.homebase.launcher.ui.gestures.homeGestures
import com.homebase.launcher.ui.home.Dock
import com.homebase.launcher.ui.home.DockHeight
import com.homebase.launcher.ui.home.PageIndicator
import com.homebase.launcher.ui.home.PageIndicatorHeight
import com.homebase.launcher.ui.picker.AppPickerSheet
import com.homebase.launcher.ui.popup.AppPopupLayer
import com.homebase.launcher.ui.ring.OrbitRing
import com.homebase.launcher.ui.ring.RingDragPreview
import com.homebase.launcher.ui.ring.RingProbe
import com.homebase.launcher.ui.ring.RingState
import com.homebase.launcher.ui.select.SelectionLayer
import com.homebase.launcher.widgets.WidgetMenu
import com.homebase.launcher.widgets.WidgetPage
import com.homebase.launcher.widgets.WidgetPicker
import com.homebase.launcher.widgets.WidgetSlot
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Page 1's widget slot: one One UI grid row (a 4 x 1 widget). */
private val WidgetSlotHeight = 104.dp
private val WidgetSlotTopGap = 16.dp

/** Swiping this fraction of the screen height opens the app drawer fully. */
private const val DrawerTravel = 0.4f

/** Page size in edit mode, as a fraction of the normal page (One UI shrinks pages to show their outline). */
private const val EditPageScale = 0.8f

/** How far below the top of the home pages they keep clear while drag and drop's bars show. */
internal val DragRoomClearance = DragBarHeight + 4.dp

/** The pages never shrink below this for the bars (a very short window). */
private const val MinDragRoomScale = 0.5f

/** How long the pages take to shrink for the bars, or to grow back. */
private const val DragRoomMillis = 200

/**
 * How much the home pages shrink, towards their bottom centre, while drag and drop's bars show:
 * enough that their top moves [clearance] px down, below the bars, so the bars cover none of their
 * icons, page 1's widget slot or a grid page's first row (like One UI, whose pages make room for
 * them). [pagesHeight] is the pages' height in px. Edit mode's miniature pages ([editProgress] 1)
 * already sit lower, so they shrink only by what is still missing.
 */
internal fun dragRoomScale(pagesHeight: Float, clearance: Float, editProgress: Float): Float {
    if (pagesHeight <= 0f) return 1f
    val editDrop = (1f - EditPageScale) / 2f * editProgress.coerceIn(0f, 1f)
    return ((pagesHeight - clearance) / (pagesHeight * (1f - editDrop))).coerceIn(MinDragRoomScale, 1f)
}

/** Holding a dragged item this close to a page's left or right edge turns the page. */
private val DragEdgeZone = 24.dp

/**
 * The home screen. [wallpaperDarkIcons] is read as state: the wallpaper wants dark system bar
 * icons (see [SystemBars]). While [askBadgeAccess], a dialog asks for notification access, which
 * badges need ([BadgeAccessPrompt]).
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    homePresses: Flow<Unit>,
    wallpaperDarkIcons: () -> Boolean = { false },
    askBadgeAccess: Boolean = false,
    onAllowBadgeAccess: () -> Unit = {},
    onDismissBadgeAccess: () -> Unit = {},
) {
    val context = LocalContext.current
    val view = LocalView.current
    val model by viewModel.model.collectAsStateWithLifecycle()
    val actions = remember(viewModel, context, view) { AppHomeActions(viewModel, context, view) }
    val ui = remember { HomeUiState() }
    // Two rings, then as many grid pages as there are (and "+" in edit mode).
    val pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) })
    val scope = rememberCoroutineScope()

    // Home pressed while on the home screen: close whatever is open, else go back to page 1 (like One UI).
    LaunchedEffect(homePresses) {
        homePresses.collect {
            if (!ui.closeAll(scope)) pagerState.animateScrollToPage(0)
        }
    }

    // Something opening on top (an app, the uninstall dialog, a call) ends a drag at once, as in
    // Launcher3, so nothing can race the cancel. A drop already made stays made: during its
    // landing, cancel only ends the animation.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        ui.dnd.cancel()
    }

    // Coming back from an app shows the home pages, not the drawer, a menu or selection mode.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        ui.dnd.cancel()
        ui.selection = null
        ui.drawer.snapClosed()
        ui.popup = null
        ui.widgetMenu = null
        ui.folder = null
        ui.sheet = null
    }

    BackHandler(enabled = ui.hasOverlay || ui.drawer.isOpen || ui.editMode || ui.dnd.isActive || ui.selection != null) {
        ui.closeTop(scope)
    }

    val currentAsk by rememberUpdatedState(askBadgeAccess)

    Box(Modifier.fillMaxSize()) {
        HomeScreenContent(
            model = model,
            ui = ui,
            pagerState = pagerState,
            actions = actions,
            wallpaperDarkIcons = wallpaperDarkIcons,
            dimmed = { currentAsk },
        )
        if (askBadgeAccess) BadgeAccessPrompt(onAllow = onAllowBadgeAccess, onDismiss = onDismissBadgeAccess)
    }
}

/**
 * Asks for notification access, which app icon badges need (they're on by default, but only the
 * user can allow it): One UI's dialog, with the settings screen's wording. "Go to Settings"
 * ([onAllow]) opens Home Base's page in Settings; "Cancel" ([onDismiss]), back or a tap outside
 * just closes it.
 */
@Composable
internal fun BadgeAccessPrompt(onAllow: () -> Unit, onDismiss: () -> Unit) {
    OneUiTheme {
        OneUiDialog(
            title = stringResource(R.string.settings_access_title),
            message = stringResource(R.string.settings_access_message),
            dismissText = stringResource(R.string.settings_cancel),
            confirmText = stringResource(R.string.settings_access_go),
            onDismiss = onDismiss,
            onConfirm = onAllow,
        )
    }
}

/** Edit mode asked "Remove page?" for grid page [gridPage], which held the items [itemIds] then. */
@Immutable
internal data class RemovePageAsk(val gridPage: Int, val itemIds: Set<String>)

/**
 * One UI's "Remove page?" for a home page with something on it (edit mode's trash): "Remove"
 * ([onConfirm]) takes the page away with everything on it; "Cancel" ([onDismiss]), back or a tap
 * outside keeps it.
 */
@Composable
private fun RemovePageDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    OneUiTheme {
        OneUiDialog(
            title = stringResource(R.string.home_remove_page_title),
            message = stringResource(R.string.home_remove_page_message),
            dismissText = stringResource(R.string.home_remove_page_cancel),
            confirmText = stringResource(R.string.home_remove_page_confirm),
            onDismiss = onDismiss,
            onConfirm = onConfirm,
        )
    }
}

/**
 * The whole home screen for a [model]: pages, dots, dock, edit mode, the app drawer and every
 * menu, folder and sheet on top. Stateless apart from [ui], so tests can drive it with fakes.
 *
 * [wallpaperDarkIcons] (read as state) says the wallpaper is light: the system bar icons turn
 * dark ([SystemBars]), and so do the home pages' labels, page dots and hints while nothing darkens
 * the wallpaper ([homeDarkText]). [dimmed] says a dialog's scrim covers the screen from outside.
 */
@Composable
internal fun HomeScreenContent(
    model: HomeModel,
    ui: HomeUiState,
    pagerState: PagerState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    widgetSlot: @Composable (Modifier) -> Unit = { m -> WidgetSlot(model, ui, actions, m) },
    /** Grid page `gridPage`; null for the real one ([WidgetPage]). */
    widgetPage: (@Composable (gridPage: Int) -> Unit)? = null,
    /** Double tap to turn off screen: turns it off, or returns false when that isn't allowed yet. */
    lockScreen: () -> Boolean = ScreenLockService::lock,
    wallpaperDarkIcons: () -> Boolean = { false },
    dimmed: () -> Boolean = { false },
) {
    val scope = rememberCoroutineScope()

    // Edit mode's "Remove page?" for a grid page with something on it, or null. It goes when edit
    // mode ends (back, Home, a tap on empty space).
    var removePageAsked by remember { mutableStateOf<RemovePageAsk?>(null) }
    LaunchedEffect(ui) {
        snapshotFlow { ui.editMode }.collect { editing -> if (!editing) removePageAsked = null }
    }
    val asking = removePageAsked?.takeIf { ui.editMode }

    // The wallpaper's choice of dark or light icons and text, and what darkens it: a dialog's scrim
    // from outside ([dimmed]) or "Remove page?".
    val currentWallpaperDark by rememberUpdatedState(wallpaperDarkIcons)
    val currentDimmed by rememberUpdatedState(dimmed)
    val anyDim: () -> Boolean = remember { { currentDimmed() || removePageAsked != null } }
    SystemBars(ui, wallpaperDarkIcons, dimmed = anyDim)
    val darkText by remember(ui) {
        derivedStateOf {
            homeDarkText(
                wallpaperDarkText = currentWallpaperDark(),
                drawerProgress = ui.drawer.progress,
                folderOpen = ui.folder != null,
                sheetOpen = ui.sheet != null,
                dimmed = anyDim(),
            )
        }
    }

    // A widget added from the picker landed on grid page `page` (maybe after its bind and setup
    // screens): like One UI, edit mode and the Apps screen close and the pages turn to show it.
    val onWidgetPlaced: (Int) -> Unit = remember(ui, pagerState, scope) {
        { page -> showPlacedWidget(ui, pagerState, scope, page) }
    }
    val gridPage: @Composable (Int) -> Unit = widgetPage
        ?: { page -> WidgetPage(model, ui, actions, Modifier.fillMaxSize(), gridPage = page, onWidgetPlaced = onWidgetPlaced) }
    val claims = remember { TouchClaims() }
    var heightPx by remember { mutableFloatStateOf(1f) }
    val currentModel by rememberUpdatedState(model)
    val currentActions by rememberUpdatedState(actions)
    val currentLockScreen by rememberUpdatedState(lockScreen)

    // Drag and drop works on this screen's pages, dock and overlays (see DragController).
    val dnd = ui.dnd
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val currentHaptics by rememberUpdatedState(haptics)
    val density = LocalDensity.current
    DisposableEffect(dnd, scope) {
        dnd.bind(scope)
        onDispose { dnd.unbind() }
    }
    SideEffect {
        dnd.model = model
        dnd.actions = actions
        dnd.pager = pagerState
        dnd.haptics = haptics
        dnd.toast = { message -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
        dnd.iconPx = with(density) { HomeDimens.IconSize.toPx() }
        dnd.edgeZonePx = with(density) { DragEdgeZone.toPx() }
    }

    /** Double tap to turn off screen, or, while Home Base's accessibility service is off, where to turn it on. */
    fun doubleTapToSleep() {
        if (currentLockScreen()) return
        Toast.makeText(context, R.string.double_tap_sleep_needs_access, Toast.LENGTH_LONG).show()
        try {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // No accessibility settings screen: the toast says where to go.
        }
    }

    val gestures = remember(ui, scope) {
        object : HomeGestureCallbacks {
            override fun swipesEnabled() = ui.isHomeIdle && !ui.editMode
            override fun pressesEnabled() = ui.isHomeIdle
            override fun onSwipeUp(dy: Float) {
                // Never under a menu or over edit mode; a swipe already moving the Apps screen carries on
                // (once it shows, the home screen is no longer idle).
                if (ui.drawer.isDragging || swipesEnabled()) ui.drawer.dragBy(-dy / (heightPx * DrawerTravel))
            }
            override fun onSwipeUpEnd(velocityY: Float) {
                if (ui.drawer.isDragging) ui.drawer.release(scope, -velocityY / (heightPx * DrawerTravel))
            }
            override fun onSwipeDown() {
                if (swipesEnabled() && currentModel.settings.swipeDownForNotifications) currentActions.expandNotifications()
            }
            override fun onLongPress(position: Offset) {
                if (ui.dnd.isActive) return
                // One UI vibrates as edit mode opens, like any long press.
                if (!ui.editMode) currentHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                ui.editMode = true
            }
            override fun onPinchIn() {
                // A second finger while dragging is ignored.
                if (ui.dnd.isActive) return
                if (!ui.editMode) currentHaptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                ui.editMode = true
            }
            override fun onTap(position: Offset) {
                if (ui.editMode) ui.editMode = false
            }
            override fun doubleTapEnabled() = currentModel.settings.doubleTapToSleep && ui.isHomeIdle && !ui.editMode
            override fun onDoubleTap() = doubleTapToSleep()
        }
    }

    // Under the Apps screen, an open folder, a sheet or "Remove page?", the home pages are out of
    // TalkBack's reach: what's on top is modal, as in One UI. Not under a long-press menu: the
    // finger that opened it can still drag the item onto what's behind.
    val covered by remember(ui) {
        derivedStateOf { ui.folder != null || ui.sheet != null || ui.drawer.isOpen || removePageAsked != null }
    }

    // Edit mode's trash above grid page `page`: a page that shows something asks first
    // (RemovePageDialog); one that looks empty goes at once.
    val onRemovePage: (Int) -> Unit = remember(ui) {
        { page ->
            val now = currentModel
            val layout = now.layout
            val items = layout.gridItemsOn(page)
            // What the page draws: not hidden apps, apps of a profile that isn't listed, or folders
            // all of whose apps are hidden. While the apps load, whatever is saved counts as shown.
            val shown = items.isNotEmpty() && (now.loading || now.grid.any { it.item.page == page })
            when {
                !ui.editMode || ui.dnd.isActive -> Unit
                shown -> removePageAsked = RemovePageAsk(page, items.mapTo(HashSet()) { it.id })
                // An empty page added with "+": it was never saved, it just stops being shown.
                page >= layout.gridPageCount -> ui.minGridPages = (ui.minGridPages - 1).coerceAtLeast(layout.gridPageCount)
                // It looks empty: empty, left between others, or holding only what doesn't show.
                else -> currentActions.removeGridPage(page)
            }
        }
    }

    CompositionLocalProvider(LocalTouchClaims provides claims) {
        Box(
            modifier
                .fillMaxSize()
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
                // Before the home gestures: once something is lifted they see none of the touch.
                .dragAndDrop(dnd)
                .homeGestures(claims, gestures),
        ) {
            // On a light wallpaper the pages' own labels, dots and hints are dark grey (One UI 8);
            // the Apps screen, folders and sheets on top keep their own colours.
            CompositionLocalProvider(LocalHomeDarkText provides darkText) {
                HomeContent(
                    model = model,
                    ui = ui,
                    pagerState = pagerState,
                    actions = actions,
                    widgetSlot = widgetSlot,
                    widgetPage = gridPage,
                    onRemovePage = onRemovePage,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (covered) Modifier.clearAndSetSemantics { } else Modifier)
                        .graphicsLayer {
                            // The home pages sink back and fade as the Apps screen comes up, gone by
                            // 60 % so they don't show through its apps (One UI).
                            val p = ui.drawer.progress
                            alpha = (1f - p / 0.6f).coerceIn(0f, 1f)
                            scaleX = 1f - 0.05f * p
                            scaleY = 1f - 0.05f * p
                        }
                        .windowInsetsPadding(WindowInsets.systemBars),
                )
            }

            // Always composed: it draws nothing while closed and keeps its page for the next opening.
            AppDrawer(model, ui, actions, Modifier.fillMaxSize())

            FolderPopupLayer(model, ui, actions)
            // Selection mode's bar: above the Apps screen and an open folder, whose apps it acts on too.
            SelectionLayer(model, ui, actions, pagerState)
            ui.widgetMenu?.let { WidgetMenu(it, model, ui, actions) }
            AppPopupLayer(model, ui, actions)
            when (val sheet = ui.sheet) {
                is SheetRequest.PickApp -> AppPickerSheet(sheet, model, ui, actions)
                is SheetRequest.Widgets -> WidgetPicker(sheet, model, ui, actions)
                null -> Unit
            }
            asking?.let { ask ->
                RemovePageDialog(
                    onDismiss = { removePageAsked = null },
                    onConfirm = {
                        removePageAsked = null
                        // Where the page's items are now: the pages before it may have moved down meanwhile.
                        val page = currentModel.layout.gridItems.firstOrNull { it.id in ask.itemIds }?.page
                        if (page != null && ui.editMode) currentActions.removeGridPage(page)
                    },
                )
            }
            DragLayer(dnd, Modifier.fillMaxSize())
        }
    }
}

/**
 * Shows a widget that was just placed on grid page [page]: leaves edit mode, closes the Apps
 * screen, and turns the pages to it once the pager has that page (a new page shows up when the
 * saved layout catches up). Not while something is being dragged.
 */
private fun showPlacedWidget(ui: HomeUiState, pagerState: PagerState, scope: CoroutineScope, page: Int) {
    ui.editMode = false
    if (ui.drawer.isVisible) ui.drawer.close(scope)
    if (ui.dnd.isActive) return
    val target = HomePages.pagerPageOf(page)
    scope.launch {
        withTimeoutOrNull(PLACED_PAGE_WAIT_MILLIS) { snapshotFlow { pagerState.pageCount }.first { it > target } } ?: return@launch
        if (!ui.dnd.isActive) pagerState.animateScrollToPage(target)
    }
}

/** How long to wait for a new page holding a just-placed widget to show up in the pager. */
private const val PLACED_PAGE_WAIT_MILLIS = 3_000L

/** The layout and pager page [KeepShownGridPage] saw last (not state: only its SideEffect reads it). */
private class ShownGridPage {
    var layout: HomeLayout? = null
    var page = 0
}

/**
 * Keeps the pages on what they show when grid pages before it go ([LayoutOps.compactGridPages]):
 * when [layout] changes and the items of the grid page showing are on another page now, the pager
 * moves there in the same frame, so nothing seems to move. An item just dropped on an empty page
 * is followed the same way while it settles. When the page showing itself went, the pages stay
 * where they are (the pager keeps the page within its new count). Not while something is being
 * dragged: then only holding it at an edge turns the page. Edit mode's empty "+" pages
 * ([HomeUiState.minGridPages]) shrink with the saved ones, so no extra empty page is left over.
 */
@Composable
private fun KeepShownGridPage(layout: HomeLayout, pagerState: PagerState, ui: HomeUiState) {
    val last = remember { ShownGridPage() }
    val page = pagerState.currentPage
    SideEffect {
        val old = last.layout
        var shown = page
        if (old != null && old !== layout) {
            val dnd = ui.dnd
            val landed = landedItem(dnd.session?.takeIf { dnd.isSettling }, old)
            val to = HomePages.gridPageOf(last.page)?.let { LayoutOps.followedGridPage(old, layout, it, landed) }
            if (to != null && !dnd.isDragging) {
                shown = HomePages.pagerPageOf(to)
                pagerState.requestScrollToPage(shown)
            }
            val gone = old.gridPageCount - layout.gridPageCount
            if (gone > 0 && ui.minGridPages > 0) ui.minGridPages = (ui.minGridPages - gone).coerceAtLeast(0)
        }
        last.layout = layout
        last.page = shown
    }
}

/** Picks, in the new layout, the grid item [session] just dropped (while it settles); nothing without one. */
private fun landedItem(session: DragSession?, old: HomeLayout): (GridItem) -> Boolean {
    if (session == null) return { false }
    val from = session.source
    if (from is ItemSource.Grid) return { item -> item.id == from.itemId }
    // From elsewhere it's a new grid item.
    val ref = session.item.ref
    return { item -> item.ref == ref && old.gridItems.none { it.id == item.id } }
}

/**
 * Home pages, page dots and the dock (or the edit-mode buttons). In edit mode a trash above each
 * grid page that can go calls [onRemovePage] with that grid page.
 */
@Composable
internal fun HomeContent(
    model: HomeModel,
    ui: HomeUiState,
    pagerState: PagerState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    widgetSlot: @Composable (Modifier) -> Unit,
    widgetPage: @Composable (gridPage: Int) -> Unit,
    onRemovePage: (gridPage: Int) -> Unit = {},
) {
    val edit by animateFloatAsState(if (ui.editMode) 1f else 0f, tween(300), label = "edit")
    // The animated value is read only in draw lambdas; composition follows just these (not every frame).
    val showDock by remember { derivedStateOf { edit < 1f } }
    val showBar by remember { derivedStateOf { edit > 0f } }
    // Pages turn from the dots and dock also in selection mode.
    val pagesTurn by remember(ui) { derivedStateOf { ui.isHomeIdle || ui.isSelectingHome } }
    val selection = ui.selection?.takeIf { it.surface == SelectSurface.HOME }
    val scope = rememberCoroutineScope()
    val openApps: () -> Unit = remember(ui, scope) { { if (ui.isHomeIdle) ui.drawer.open(scope) } }

    fun open(app: AppEntry, bounds: Rect) {
        if (ui.editMode) ui.editMode = false else actions.launch(app, bounds)
    }

    /** Opens [app]'s menu; moving the finger from here picks the app up (see DragController). */
    fun menu(app: AppEntry, bounds: Rect, source: ItemSource, page: Int?) {
        if (!ui.dnd.allowsLongPress()) return
        ui.popup = AppPopupRequest(app, bounds, source)
        ui.dnd.arm(DragItem.App(app), source, bounds, sourcePage = page)
    }

    // Grid pages before the one showing may go (emptied): the pages keep showing the same items.
    KeepShownGridPage(model.layout, pagerState, ui)

    val pages = remember { CoordinatesHolder() }
    val clearancePx = with(LocalDensity.current) { DragRoomClearance.toPx() }

    // While drag and drop's bars (or selection mode's bar) show at the top, the pages shrink
    // towards their bottom so the bars cover none of their icons. Drop targets go by where things
    // are on screen, so they follow; one that slides under a still finger is picked up at once.
    val room = remember { Animatable(0f) }
    val makeRoom = ui.dnd.makesRoom || selection != null
    LaunchedEffect(makeRoom) {
        room.animateTo(if (makeRoom) 1f else 0f, tween(DragRoomMillis)) { ui.dnd.targetsMoved() }
        withFrameNanos { } // drawn at the final size
        ui.dnd.targetsMoved()
    }
    SideEffect {
        ui.dnd.pagesBounds = { pages.coordinates?.takeIf { it.isAttached }?.boundsInWindow() }
        ui.dnd.onShrunkPages = { r ->
            val box = pages.coordinates?.takeIf { it.isAttached }?.boundsInWindow()
            if (box == null) {
                r
            } else {
                val scale = dragRoomScale(box.height, clearancePx, edit)
                val origin = Offset(box.center.x, box.bottom)
                Rect(origin + (r.topLeft - origin) * scale, origin + (r.bottomRight - origin) * scale)
            }
        }
    }

    val gridPages = HomePages.gridPages(model.layout, ui)
    val addPage = HomePages.showsAddPage(model.layout, ui)

    Column(modifier) {
        HomePager(
            pages = model.pages,
            pagerState = pagerState,
            onAppClick = ::open,
            onAppLongClick = { page, app, bounds -> menu(app, bounds, ItemSource.Ring(page.spec.id), page.spec.id) },
            onFrontChanged = { page, app -> actions.ringFrontChanged(page.spec.id, app.key) },
            badgeFor = model::badgeFor,
            badgeStyle = model.settings.badgeStyle,
            editProgress = { edit },
            widgetSlot = widgetSlot,
            widgetPage = widgetPage,
            addPageAt = if (addPage) HomePages.pagerPageOf(gridPages) else null,
            // "+": an empty page after the last one (shown until edit mode ends, kept once it holds something).
            onAddPage = { ui.minGridPages = HomePages.gridPages(model.layout, ui) + 1 },
            // The trash: on a saved page that holds something or comes before one that does
            // (unless the layout is locked), or an empty page added with "+". Not on the first grid
            // page while it's the only one and empty.
            removablePage = { page ->
                val layout = model.layout
                if (page >= layout.gridPageCount) {
                    page < ui.minGridPages
                } else {
                    !model.settings.lockLayout && (layout.gridItemsOn(page).isNotEmpty() || layout.gridItems.any { it.page > page })
                }
            },
            pageControls = ui.editMode && !ui.dnd.isActive,
            onRemovePage = onRemovePage,
            dnd = ui.dnd,
            selection = selection,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                // The pages' full area (pages turn at its edges), whatever their size.
                .onGloballyPositioned { pages.coordinates = it }
                .graphicsLayer {
                    val scale = 1f - (1f - dragRoomScale(size.height, clearancePx, edit)) * room.value
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 1f)
                },
        )
        // A sideways swipe that starts on the dots or the dock turns the page too, following the
        // finger (One UI's dock hands it to the pages). Taps and long presses still reach the dock.
        Column(
            Modifier
                .fillMaxWidth()
                .scrollable(
                    state = pagerState,
                    orientation = Orientation.Horizontal,
                    enabled = pagesTurn,
                    reverseDirection = ScrollableDefaults.reverseDirection(LocalLayoutDirection.current, Orientation.Horizontal, false),
                    flingBehavior = PagerDefaults.flingBehavior(pagerState),
                ),
        ) {
            HomePageDots(pagerState, addPage, ui, actions, openApps, Modifier.fillMaxWidth().height(PageIndicatorHeight))
            Box(Modifier.fillMaxWidth().height(DockHeight)) {
                if (showDock) {
                    Dock(
                        apps = model.dock,
                        badgeFor = model::badgeFor,
                        badgeStyle = model.settings.badgeStyle,
                        onClick = ::open,
                        onLongClick = { slot, app, bounds -> menu(app, bounds, ItemSource.Dock(slot), page = null) },
                        onEmptySlotClick = { slot -> ui.sheet = SheetRequest.PickApp(PickPurpose.DockSlot(slot)) },
                        modifier = Modifier
                            // While edit mode's buttons fade out, the dock coming back is on top:
                            // a quick tap on one of its apps opens the app, not a button.
                            .zIndex(if (ui.editMode) 0f else 1f)
                            .fillMaxSize()
                            .graphicsLayer { alpha = 1f - edit },
                        dnd = ui.dnd,
                        // "Show Apps screen button on Home screen": opens the Apps screen.
                        onAppsButton = if (model.settings.showAppsButton) openApps else null,
                        selection = selection,
                    )
                }
                if (showBar) {
                    // Only while in edit mode: fading out, the buttons take no taps and TalkBack
                    // doesn't see them.
                    EditModeBar(
                        onWallpaper = {
                            if (ui.editMode) {
                                ui.editMode = false
                                actions.openWallpaperPicker()
                            }
                        },
                        onThemes = {
                            if (ui.editMode) {
                                ui.editMode = false
                                actions.openThemes()
                            }
                        },
                        // Added widgets go on the grid page showing, if there's room there.
                        onWidgets = {
                            if (ui.editMode) {
                                ui.sheet = SheetRequest.Widgets(WidgetTarget.PAGE, gridPage = HomePages.gridPageOf(pagerState.currentPage))
                            }
                        },
                        onSettings = {
                            if (ui.editMode) {
                                ui.editMode = false
                                actions.openHomeSettings()
                            }
                        },
                        enabled = ui.editMode,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = edit },
                    )
                }
            }
        }
    }
}

/**
 * The page dots, with a "+" for edit mode's add page ([addPage]); TalkBack reads them as
 * "Page 1 of 3" (or "Add page" there) and says the new page when it changes.
 *
 * They are also TalkBack's way into what a long press or a swipe on empty space opens, which has
 * nothing to focus (like Launcher3's home screen actions): while only the home pages show, their
 * actions are "Edit Home screen" (also their long press), "Wallpaper and style", "Widgets",
 * "Settings" and "Apps screen" ([openApps]).
 */
@Composable
private fun HomePageDots(
    pagerState: PagerState,
    addPage: Boolean,
    ui: HomeUiState,
    actions: HomeActions,
    openApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = pagerState.pageCount
    val pages = if (addPage) count - 1 else count
    val label = if (addPage && pagerState.currentPage >= pages) {
        stringResource(R.string.home_add_page)
    } else {
        stringResource(R.string.drawer_page, (pagerState.currentPage + 1).coerceAtMost(pages), pages)
    }
    // Derived, and read only in the semantics below: isHomeIdle reads the Apps screen's progress on
    // every frame while it follows the finger or slides closed, but the dots' semantics update only
    // when this flips, and the dots don't compose again for it.
    val idle by remember(ui) { derivedStateOf { ui.isHomeIdle && !ui.editMode } }
    val editLabel = stringResource(R.string.home_edit_action)
    val wallpaperLabel = stringResource(R.string.edit_wallpaper)
    val widgetsLabel = stringResource(R.string.edit_widgets)
    val settingsLabel = stringResource(R.string.edit_settings)
    val appsLabel = stringResource(R.string.drawer_apps_screen)
    val currentActions by rememberUpdatedState(actions)
    val currentOpenApps by rememberUpdatedState(openApps)
    // Each checks again when TalkBack runs it: only from the plain home pages.
    val openEdit: () -> Boolean = remember(ui) { { ui.isHomeIdle.also { if (it) ui.editMode = true } } }
    val homeActions = remember(ui, pagerState, editLabel, wallpaperLabel, widgetsLabel, settingsLabel, appsLabel) {
        fun whenIdle(action: () -> Unit): Boolean = (ui.isHomeIdle && !ui.editMode).also { if (it) action() }
        listOf(
            CustomAccessibilityAction(editLabel, openEdit),
            CustomAccessibilityAction(wallpaperLabel) { whenIdle { currentActions.openWallpaperPicker() } },
            // Added widgets go on the grid page showing, if there's room there (as from edit mode).
            CustomAccessibilityAction(widgetsLabel) {
                whenIdle { ui.sheet = SheetRequest.Widgets(WidgetTarget.PAGE, gridPage = HomePages.gridPageOf(pagerState.currentPage)) }
            },
            CustomAccessibilityAction(settingsLabel) { whenIdle { currentActions.openHomeSettings() } },
            CustomAccessibilityAction(appsLabel) { whenIdle { currentOpenApps() } },
        )
    }
    PageIndicator(
        pagerState = pagerState,
        pageCount = count,
        addPage = addPage,
        modifier = modifier.semantics {
            contentDescription = label
            liveRegion = LiveRegionMode.Polite
            if (idle) {
                onLongClick(label = editLabel, action = openEdit)
                customActions = homeActions
            }
        },
    )
}

/**
 * The home pages: two rings, then the grid pages ([widgetPage]), and at [addPageAt] edit mode's
 * "+" page. In edit mode ([editProgress] = 1) each page shrinks inside an outline with its
 * neighbours peeking in, like One UI, and above each grid page that can go ([removablePage]) is
 * One UI's trash, which calls [onRemovePage] with that grid page. The trash fades in and out with
 * edit mode and hides while something is dragged; it works only while [pageControls] (in edit
 * mode, not while it fades out).
 */
@Composable
internal fun HomePager(
    pages: List<RingPageUi>,
    pagerState: PagerState,
    onAppClick: (AppEntry, Rect) -> Unit,
    onAppLongClick: (RingPageUi, AppEntry, Rect) -> Unit,
    onFrontChanged: (RingPageUi, AppEntry) -> Unit,
    modifier: Modifier = Modifier,
    badgeFor: (AppEntry) -> Int = { 0 },
    badgeStyle: BadgeStyle = BadgeStyle.NUMBER,
    editProgress: () -> Float = { 0f },
    widgetSlot: @Composable (Modifier) -> Unit = {},
    widgetPage: @Composable (gridPage: Int) -> Unit = {},
    addPageAt: Int? = null,
    onAddPage: () -> Unit = {},
    removablePage: (gridPage: Int) -> Boolean = { false },
    pageControls: Boolean = false,
    onRemovePage: (gridPage: Int) -> Unit = {},
    dnd: DragController? = null,
    /** Selection mode on Home: ring apps get check circles, and a tap ticks or unticks one. */
    selection: Selection? = null,
) {
    var fullWidth by remember { mutableIntStateOf(0) }
    // Neighbouring pages peek in by the space the shrunken page leaves free. (Read here, as it's the
    // pager's content padding; the pages themselves read the progress only to draw.)
    val sidePadding = with(LocalDensity.current) { (fullWidth * (1f - EditPageScale) / 2f * editProgress()).toDp() }
    val currentEditProgress by rememberUpdatedState(editProgress)
    val outlined by remember { derivedStateOf { currentEditProgress() > 0f } }

    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = (pagerState.pageCount - 1).coerceAtLeast(0), // keep every ring's rotation alive
        contentPadding = PaddingValues(horizontal = sidePadding),
        // While something is dragged, only holding it at an edge turns the page.
        userScrollEnabled = dnd?.isActive != true,
        modifier = modifier.onSizeChanged { fullWidth = it.width },
    ) { pageIndex ->
        // A grid page (not a ring, not "+"): edit mode shows its trash above it.
        val gridPage = HomePages.gridPageOf(pageIndex)?.takeIf { pageIndex != addPageAt }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .editModeScale(fullWidth = { fullWidth }),
            ) {
                val page = pages.firstOrNull { it.spec.id == pageIndex }
                if (pageIndex == addPageAt) {
                    AddPage(onAddPage)
                } else if (page != null) {
                    RingPage(
                        page = page,
                        onAppClick = onAppClick,
                        onAppLongClick = { app, bounds -> onAppLongClick(page, app, bounds) },
                        onFrontChanged = { app -> onFrontChanged(page, app) },
                        badgeFor = badgeFor,
                        badgeStyle = badgeStyle,
                        widgetSlot = widgetSlot,
                        dnd = dnd,
                        pageIndex = pageIndex,
                        selection = selection,
                    )
                } else if (gridPage != null) {
                    widgetPage(gridPage)
                }
                if (outlined) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                            .graphicsLayer { alpha = currentEditProgress() }
                            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(28.dp))
                            .border(1.5.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(28.dp)),
                    )
                }
            }
            // Not while something is dragged (it would do nothing then).
            if (outlined && gridPage != null && dnd?.isActive != true && removablePage(gridPage)) {
                RemovePageButton(
                    enabled = pageControls,
                    onClick = { onRemovePage(gridPage) },
                    modifier = Modifier
                        .aboveEditPage(fullWidth = { fullWidth })
                        .graphicsLayer { alpha = currentEditProgress() },
                )
            }
        }
    }
}

/**
 * One UI's trash above a page in edit mode ("Remove page"), centred in the space above the
 * shrunken page; dark grey on a light wallpaper, like the page dots. Not [enabled] (edit mode
 * ending, or something dragged) it takes no taps and TalkBack doesn't see it.
 */
@Composable
private fun RemovePageButton(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.home_remove_page)
    val tint = homeContentColor()
    Box(modifier.then(if (enabled) Modifier else Modifier.clearAndSetSemantics { }), contentAlignment = Alignment.Center) {
        IconButton(
            onClick = { if (enabled) onClick() },
            enabled = enabled,
            colors = IconButtonDefaults.iconButtonColors(contentColor = tint, disabledContentColor = tint),
        ) {
            Icon(painterResource(R.drawable.ic_page_delete), contentDescription = label, modifier = Modifier.size(RemovePageIcon))
        }
    }
}

private val RemovePageIcon = 28.dp

/**
 * Lays the trash's row out over the space edit mode leaves above the shrunken page
 * ([editModeScale] scales the page about its centre), as wide as the page; nothing while the
 * page is full size.
 */
private fun Modifier.aboveEditPage(fullWidth: () -> Int): Modifier = layout { measurable, constraints ->
    val full = fullWidth().coerceAtLeast(constraints.maxWidth)
    val scale = if (full > 0) constraints.maxWidth.toFloat() / full else 1f
    val above = (constraints.maxHeight * (1f - scale) / 2f).roundToInt().coerceAtLeast(0)
    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, above))
    layout(constraints.maxWidth, above) { placeable.place(0, 0) }
}

/** Edit mode's last page: One UI's "+" that adds an empty page after the last one. */
@Composable
private fun AddPage(onAdd: () -> Unit) {
    val label = stringResource(R.string.home_add_page)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(AddPageButton)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.22f))
                .border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                .clickable(role = Role.Button, onClick = onAdd)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_popup_plus), contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
        }
    }
}

private val AddPageButton = 72.dp

/**
 * Lays a page out at full screen width and scales it down to the (narrower) edit-mode page, so
 * edit mode shows a miniature of the real page rather than a re-laid-out one.
 */
private fun Modifier.editModeScale(fullWidth: () -> Int): Modifier = layout { measurable, constraints ->
    val full = fullWidth().coerceAtLeast(constraints.maxWidth)
    val placeable = measurable.measure(Constraints.fixed(full, constraints.maxHeight))
    layout(constraints.maxWidth, constraints.maxHeight) {
        val scale = if (full > 0) constraints.maxWidth.toFloat() / full else 1f
        placeable.placeWithLayer(((constraints.maxWidth - full) / 2f).roundToInt(), 0) {
            scaleX = scale
            scaleY = scale
        }
    }
}

@Composable
private fun RingPage(
    page: RingPageUi,
    onAppClick: (AppEntry, Rect) -> Unit,
    onAppLongClick: (AppEntry, Rect) -> Unit,
    onFrontChanged: (AppEntry) -> Unit,
    badgeFor: (AppEntry) -> Int,
    badgeStyle: BadgeStyle,
    widgetSlot: @Composable (Modifier) -> Unit,
    dnd: DragController? = null,
    pageIndex: Int = page.spec.id,
    selection: Selection? = null,
) {
    val ringState = remember { RingState() }
    val source = ItemSource.Ring(page.spec.id)
    val keys = remember(page.apps) { page.apps.map { it.key } }

    // Restore the saved rotation, and keep the same app in front when apps are added or removed.
    LaunchedEffect(keys) {
        val saved = keys.indexOf(page.frontKey)
        if (saved >= 0 && saved != ringState.frontIndex(keys.size)) ringState.snapTo(saved)
    }

    // Drag and drop: apps dropped here go between the two apps nearest the finger.
    val probe = remember { RingProbe() }
    val target = rememberDropTarget(dnd) { RingDropTarget(probe) }
    SideEffect {
        target.pageId = page.spec.id
        target.pageIndex = pageIndex
        target.maxApps = page.spec.maxApps
        target.keys = keys
    }
    val preview = dnd?.let { ringDragPreview(it, page.spec.id, keys) }

    Column(Modifier.fillMaxSize()) {
        if (page.spec.hasWidgetSlot) {
            widgetSlot(
                Modifier
                    .padding(top = WidgetSlotTopGap)
                    .fillMaxWidth()
                    .height(WidgetSlotHeight)
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            )
        }
        OrbitRing(
            apps = page.apps,
            config = page.spec.config,
            state = ringState,
            onAppClick = { app, bounds -> if (selection != null) selection.toggle(app.key, source) else onAppClick(app, bounds) },
            onAppLongClick = onAppLongClick,
            onFrontChanged = { index -> page.apps.getOrNull(index)?.let(onFrontChanged) },
            badgeFor = badgeFor,
            badgeStyle = badgeStyle,
            dragPreview = preview,
            probe = probe,
            isSelected = selection?.let { s -> { app -> s.isSelected(app.key, source) } },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

/** What ring [pageId] shows of the drag in progress: the app lifted from it, the gap where one would go. */
private fun ringDragPreview(dnd: DragController, pageId: Int, keys: List<String>): RingDragPreview? {
    val session = dnd.session ?: return null
    val spot = (dnd.hover as? Hover.Drop)?.spot as? DropSpot.Ring
    val gap = spot?.takeIf { it.pageId == pageId }?.index
    val ref = session.item.ref
    // An app already on this ring (dragged from elsewhere) moves rather than shows twice.
    val lifted = ref.takeIf { session.source == ItemSource.Ring(pageId) || (gap != null && ref in keys) }
    return if (lifted != null || gap != null) RingDragPreview(lifted, gap) else null
}

/** A ring as a drop target: apps only, while it has room (or the app is already on it). */
private class RingDropTarget(private val probe: RingProbe) : DropTarget(DropTarget.PRIORITY_PAGE) {
    var pageId = 0
    var pageIndex = 0
    var maxApps = 0
    var keys: List<String> = emptyList()

    override val page: Int get() = pageIndex

    override fun bounds() = probe.bounds()

    override fun hoverAt(p: Offset, session: DragSession): Hover {
        if (session.item !is DragItem.App) return Hover.Refuse(R.string.dnd_ring_apps_only)
        val ref = session.item.ref
        val onRing = session.source == ItemSource.Ring(pageId) || ref in keys
        if (!onRing && keys.size >= maxApps) return Hover.Refuse(R.string.dnd_no_room_ring)
        val index = probe.insertIndexAt(p, ref.takeIf { onRing }) ?: return Hover.Refuse(null)
        return Hover.Drop(DropSpot.Ring(pageId, index))
    }

    override fun landing(spot: DropSpot, session: DragSession): Rect? = probe.gapBounds()
}

private class CoordinatesHolder {
    var coordinates: LayoutCoordinates? = null
}
