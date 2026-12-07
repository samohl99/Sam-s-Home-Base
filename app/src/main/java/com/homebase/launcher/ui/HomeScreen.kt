package com.homebase.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homebase.launcher.AppHomeActions
import com.homebase.launcher.HomePages
import com.homebase.launcher.HomeViewModel
import com.homebase.launcher.RingPageUi
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.drawer.AppDrawer
import com.homebase.launcher.ui.edit.EditModeBar
import com.homebase.launcher.ui.folder.FolderPopup
import com.homebase.launcher.ui.gestures.HomeGestureCallbacks
import com.homebase.launcher.ui.gestures.LocalTouchClaims
import com.homebase.launcher.ui.gestures.TouchClaims
import com.homebase.launcher.ui.gestures.homeGestures
import com.homebase.launcher.ui.home.Dock
import com.homebase.launcher.ui.home.DockHeight
import com.homebase.launcher.ui.home.PageIndicator
import com.homebase.launcher.ui.home.PageIndicatorHeight
import com.homebase.launcher.ui.picker.AppPickerSheet
import com.homebase.launcher.ui.popup.AppPopup
import com.homebase.launcher.ui.ring.OrbitRing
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
        ui.drawer.snapClosed()
        ui.popup = null
        ui.widgetMenu = null
        ui.folder = null
    }

    BackHandler(enabled = ui.hasOverlay || ui.drawer.isOpen || ui.editMode) { ui.closeTop(scope) }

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
) {
    val scope = rememberCoroutineScope()
    val claims = remember { TouchClaims() }
    var heightPx by remember { mutableFloatStateOf(1f) }
    val currentModel by rememberUpdatedState(model)
    val currentActions by rememberUpdatedState(actions)

    val gestures = remember(ui, scope) {
        object : HomeGestureCallbacks {
            override fun swipesEnabled() = ui.isHomeIdle && !ui.editMode
            override fun pressesEnabled() = ui.isHomeIdle
            override fun onSwipeUp(dy: Float) = ui.drawer.dragBy(-dy / (heightPx * DrawerTravel))
            override fun onSwipeUpEnd(velocityY: Float) = ui.drawer.release(scope, -velocityY / (heightPx * DrawerTravel))
            override fun onSwipeDown() {
                if (currentModel.settings.swipeDownForNotifications) currentActions.expandNotifications()
            }
            override fun onLongPress(position: Offset) {
                ui.editMode = true
            }
            override fun onPinchIn() {
                ui.editMode = true
            }
            override fun onTap(position: Offset) {
                if (ui.editMode) ui.editMode = false
            }
        }
    }

    CompositionLocalProvider(LocalTouchClaims provides claims) {
        Box(
            modifier
                .fillMaxSize()
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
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

            ui.folder?.let { FolderPopup(it, model, ui, actions) }
            ui.widgetMenu?.let { WidgetMenu(it, model, ui, actions) }
            ui.popup?.let { AppPopup(it, model, ui, actions) }
            when (val sheet = ui.sheet) {
                is SheetRequest.PickApp -> AppPickerSheet(sheet, model, ui, actions)
                is SheetRequest.Widgets -> WidgetPicker(sheet, model, ui, actions)
                null -> Unit
            }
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

    fun open(app: AppEntry, bounds: Rect) {
        if (ui.editMode) ui.editMode = false else actions.launch(app, bounds)
    }

    Column(modifier) {
        HomePager(
            pages = model.pages,
            pagerState = pagerState,
            onAppClick = ::open,
            onAppLongClick = { page, app, bounds -> ui.popup = AppPopupRequest(app, bounds, ItemSource.Ring(page.spec.id)) },
            onFrontChanged = { page, app -> actions.ringFrontChanged(page.spec.id, app.key) },
            badgeFor = model::badgeFor,
            badgeStyle = model.settings.badgeStyle,
            editProgress = { edit },
            widgetSlot = widgetSlot,
            widgetPage = widgetPage,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        PageIndicator(pagerState, HomePages.PAGE_COUNT, Modifier.fillMaxWidth().height(PageIndicatorHeight))
        Box(Modifier.fillMaxWidth().height(DockHeight)) {
            if (edit < 1f) {
                Dock(
                    apps = model.dock,
                    badgeFor = model::badgeFor,
                    badgeStyle = model.settings.badgeStyle,
                    onClick = ::open,
                    onLongClick = { slot, app, bounds -> ui.popup = AppPopupRequest(app, bounds, ItemSource.Dock(slot)) },
                    onEmptySlotClick = { slot -> ui.sheet = SheetRequest.PickApp(PickPurpose.DockSlot(slot)) },
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 1f - edit },
                )
            }
            if (edit > 0f) {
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
) {
    var fullWidth by remember { mutableIntStateOf(0) }
    val edit = editProgress()
    // Neighbouring pages peek in by the space the shrunken page leaves free.
    val sidePadding = with(LocalDensity.current) { (fullWidth * (1f - EditPageScale) / 2f * edit).toDp() }

    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = HomePages.PAGE_COUNT - 1, // keep every ring's rotation alive
        contentPadding = PaddingValues(horizontal = sidePadding),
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
                )
            } else {
                widgetPage()
            }
            if (edit > 0f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                        .graphicsLayer { alpha = edit }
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
) {
    val ringState = remember { RingState() }
    val keys = remember(page.apps) { page.apps.map { it.key } }

    // Restore the saved rotation, and keep the same app in front when apps are added or removed.
    LaunchedEffect(keys) {
        val saved = keys.indexOf(page.frontKey)
        if (saved >= 0 && saved != ringState.frontIndex(keys.size)) ringState.snapTo(saved)
    }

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
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}
