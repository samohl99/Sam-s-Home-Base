package com.homebase.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homebase.launcher.AppHomeActions
import com.homebase.launcher.HomePages
import com.homebase.launcher.HomeViewModel
import com.homebase.launcher.R
import com.homebase.launcher.RingPageUi
import com.homebase.launcher.ScreenLockService
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.components.HomeDimens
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
import com.homebase.launcher.widgets.WidgetMenu
import com.homebase.launcher.widgets.WidgetPage
import com.homebase.launcher.widgets.WidgetPicker
import com.homebase.launcher.widgets.WidgetSlot
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow

/** Page 1's widget slot: one One UI grid row (a 4 x 1 widget). */
private val WidgetSlotHeight = 104.dp
private val WidgetSlotTopGap = 16.dp

/** Swiping this fraction of the screen height opens the app drawer fully. */
private const val DrawerTravel = 0.4f

/** Page size in edit mode, as a fraction of the normal page (One UI shrinks pages to show their outline). */
private const val EditPageScale = 0.8f

/** Holding a dragged item this close to a page's left or right edge turns the page. */
private val DragEdgeZone = 24.dp

@Composable
fun HomeScreen(viewModel: HomeViewModel, homePresses: Flow<Unit>) {
    val context = LocalContext.current
    val view = LocalView.current
    val model by viewModel.model.collectAsStateWithLifecycle()
    val actions = remember(viewModel, context, view) { AppHomeActions(viewModel, context, view) }
    val ui = remember { HomeUiState() }
    val pagerState = rememberPagerState(pageCount = { HomePages.PAGE_COUNT })
    val scope = rememberCoroutineScope()

    // Home pressed while on the home screen: close whatever is open, else go back to page 1 (like One UI).
    LaunchedEffect(homePresses) {
        homePresses.collect {
            if (!ui.closeAll(scope)) pagerState.animateScrollToPage(0)
        }
    }

    // Coming back from an app shows the home pages, not the drawer or a menu.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        ui.dnd.cancel()
        ui.drawer.snapClosed()
        ui.popup = null
        ui.widgetMenu = null
        ui.folder = null
        ui.sheet = null
    }

    BackHandler(enabled = ui.hasOverlay || ui.drawer.isOpen || ui.editMode || ui.dnd.isActive) { ui.closeTop(scope) }

    HomeScreenContent(model = model, ui = ui, pagerState = pagerState, actions = actions)
}

/**
 * The whole home screen for a [model]: pages, dots, dock, edit mode, the app drawer and every
 * menu, folder and sheet on top. Stateless apart from [ui], so tests can drive it with fakes.
 */
@Composable
internal fun HomeScreenContent(
    model: HomeModel,
    ui: HomeUiState,
    pagerState: PagerState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    widgetSlot: @Composable (Modifier) -> Unit = { m -> WidgetSlot(model, ui, actions, m) },
    widgetPage: @Composable () -> Unit = { WidgetPage(model, ui, actions, Modifier.fillMaxSize()) },
    /** Double tap to turn off screen: turns it off, or returns false when that isn't allowed yet. */
    lockScreen: () -> Boolean = ScreenLockService::lock,
) {
    val scope = rememberCoroutineScope()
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

    CompositionLocalProvider(LocalTouchClaims provides claims) {
        Box(
            modifier
                .fillMaxSize()
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
                // Before the home gestures: once something is lifted they see none of the touch.
                .dragAndDrop(dnd)
                .homeGestures(claims, gestures),
        ) {
            HomeContent(
                model = model,
                ui = ui,
                pagerState = pagerState,
                actions = actions,
                widgetSlot = widgetSlot,
                widgetPage = widgetPage,
                modifier = Modifier
                    .fillMaxSize()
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

            // Always composed: it draws nothing while closed and keeps its page for the next opening.
            AppDrawer(model, ui, actions, Modifier.fillMaxSize())

            FolderPopupLayer(model, ui, actions)
            ui.widgetMenu?.let { WidgetMenu(it, model, ui, actions) }
            AppPopupLayer(model, ui, actions)
            when (val sheet = ui.sheet) {
                is SheetRequest.PickApp -> AppPickerSheet(sheet, model, ui, actions)
                is SheetRequest.Widgets -> WidgetPicker(sheet, model, ui, actions)
                null -> Unit
            }
            DragLayer(dnd, Modifier.fillMaxSize())
        }
    }
}

/** Home pages, page dots and the dock (or the edit-mode buttons). */
@Composable
internal fun HomeContent(
    model: HomeModel,
    ui: HomeUiState,
    pagerState: PagerState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    widgetSlot: @Composable (Modifier) -> Unit,
    widgetPage: @Composable () -> Unit,
) {
    val edit by animateFloatAsState(if (ui.editMode) 1f else 0f, tween(300), label = "edit")
    // The animated value is read only in draw lambdas; composition follows just these (not every frame).
    val showDock by remember { derivedStateOf { edit < 1f } }
    val showBar by remember { derivedStateOf { edit > 0f } }
    val homeIdle by remember(ui) { derivedStateOf { ui.isHomeIdle } }

    fun open(app: AppEntry, bounds: Rect) {
        if (ui.editMode) ui.editMode = false else actions.launch(app, bounds)
    }

    /** Opens [app]'s menu; moving the finger from here picks the app up (see DragController). */
    fun menu(app: AppEntry, bounds: Rect, source: ItemSource, page: Int?) {
        if (!ui.dnd.allowsLongPress()) return
        ui.popup = AppPopupRequest(app, bounds, source)
        ui.dnd.arm(DragItem.App(app), source, bounds, sourcePage = page)
    }

    val pages = remember { CoordinatesHolder() }
    SideEffect { ui.dnd.pagesBounds = { pages.coordinates?.takeIf { it.isAttached }?.boundsInWindow() } }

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
            dnd = ui.dnd,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned { pages.coordinates = it },
        )
        // A sideways swipe that starts on the dots or the dock turns the page too, following the
        // finger (One UI's dock hands it to the pages). Taps and long presses still reach the dock.
        Column(
            Modifier
                .fillMaxWidth()
                .scrollable(
                    state = pagerState,
                    orientation = Orientation.Horizontal,
                    enabled = homeIdle,
                    reverseDirection = ScrollableDefaults.reverseDirection(LocalLayoutDirection.current, Orientation.Horizontal, false),
                    flingBehavior = PagerDefaults.flingBehavior(pagerState),
                ),
        ) {
            HomePageDots(pagerState, Modifier.fillMaxWidth().height(PageIndicatorHeight))
            Box(Modifier.fillMaxWidth().height(DockHeight)) {
                if (showDock) {
                    Dock(
                        apps = model.dock,
                        badgeFor = model::badgeFor,
                        badgeStyle = model.settings.badgeStyle,
                        onClick = ::open,
                        onLongClick = { slot, app, bounds -> menu(app, bounds, ItemSource.Dock(slot), page = null) },
                        onEmptySlotClick = { slot -> ui.sheet = SheetRequest.PickApp(PickPurpose.DockSlot(slot)) },
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 1f - edit },
                        dnd = ui.dnd,
                    )
                }
                if (showBar) {
                    EditModeBar(
                        onWallpaper = { ui.editMode = false; actions.openWallpaperPicker() },
                        onThemes = { ui.editMode = false; actions.openThemes() },
                        onWidgets = { ui.sheet = SheetRequest.Widgets(WidgetTarget.PAGE) },
                        onSettings = { ui.editMode = false; actions.openHomeSettings() },
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = edit },
                    )
                }
            }
        }
    }
}

/** The page dots; TalkBack reads them as "Page 1 of 3" and says the new page when it changes. */
@Composable
private fun HomePageDots(pagerState: PagerState, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.drawer_page, pagerState.currentPage + 1, HomePages.PAGE_COUNT)
    PageIndicator(
        pagerState = pagerState,
        pageCount = HomePages.PAGE_COUNT,
        modifier = modifier.semantics {
            contentDescription = label
            liveRegion = LiveRegionMode.Polite
        },
    )
}

/**
 * The three home pages (two rings, then the widget page). In edit mode ([editProgress] = 1) each
 * page shrinks inside an outline with its neighbours peeking in, like One UI.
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
    widgetPage: @Composable () -> Unit = {},
    dnd: DragController? = null,
) {
    var fullWidth by remember { mutableIntStateOf(0) }
    // Neighbouring pages peek in by the space the shrunken page leaves free. (Read here, as it's the
    // pager's content padding; the pages themselves read the progress only to draw.)
    val sidePadding = with(LocalDensity.current) { (fullWidth * (1f - EditPageScale) / 2f * editProgress()).toDp() }
    val currentEditProgress by rememberUpdatedState(editProgress)
    val outlined by remember { derivedStateOf { currentEditProgress() > 0f } }

    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = HomePages.PAGE_COUNT - 1, // keep every ring's rotation alive
        contentPadding = PaddingValues(horizontal = sidePadding),
        // While something is dragged, only holding it at an edge turns the page.
        userScrollEnabled = dnd?.isActive != true,
        modifier = modifier.onSizeChanged { fullWidth = it.width },
    ) { pageIndex ->
        Box(
            Modifier
                .fillMaxSize()
                .editModeScale(fullWidth = { fullWidth }),
        ) {
            val page = pages.firstOrNull { it.spec.id == pageIndex }
            if (page != null) {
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
                )
            } else {
                widgetPage()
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
    }
}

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
) {
    val ringState = remember { RingState() }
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
            onAppClick = onAppClick,
            onAppLongClick = onAppLongClick,
            onFrontChanged = { index -> page.apps.getOrNull(index)?.let(onFrontChanged) },
            badgeFor = badgeFor,
            badgeStyle = badgeStyle,
            dragPreview = preview,
            probe = probe,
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
