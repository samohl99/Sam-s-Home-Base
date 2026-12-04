package com.homebase.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homebase.launcher.AppActions
import com.homebase.launcher.HomePages
import com.homebase.launcher.HomeViewModel
import com.homebase.launcher.R
import com.homebase.launcher.RingPageUi
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.ring.OrbitRing
import com.homebase.launcher.ui.ring.RingState
import kotlinx.coroutines.flow.Flow

/** Kept free above the gesture bar for One UI's page dots and dock (stage 2), measured from your screenshots. */
private val DockAreaHeight = 136.dp

/** Page 1's widget slot: one One UI grid row (your weather widget is 4x1). */
private val WidgetSlotHeight = 104.dp
private val WidgetSlotTopGap = 16.dp

@Composable
fun HomeScreen(viewModel: HomeViewModel, homePresses: Flow<Unit>) {
    val context = LocalContext.current
    val view = LocalView.current
    val pages by viewModel.ringPages.collectAsStateWithLifecycle()
    val allApps by viewModel.allApps.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(pageCount = { HomePages.PAGE_COUNT })
    var menu by remember { mutableStateOf<AppMenuRequest?>(null) }
    var picker by remember { mutableStateOf<PickerRequest?>(null) }

    // Home pressed while already on the home screen: close menus and go back to page 1, like One UI.
    LaunchedEffect(homePresses) {
        homePresses.collect {
            menu = null
            picker = null
            pagerState.animateScrollToPage(0)
        }
    }

    Box(Modifier.fillMaxSize()) {
        HomePager(
            pages = pages,
            pagerState = pagerState,
            onAppClick = { app, bounds -> AppActions.launch(context, view, app, bounds) },
            onAppLongClick = { page, app, bounds ->
                val installed = page.apps.size
                menu = AppMenuRequest(
                    pageId = page.spec.id,
                    app = app,
                    anchor = bounds,
                    canAdd = installed < page.spec.maxApps,
                    canRemove = installed > 1,
                )
            },
            onFrontChanged = { page, app -> viewModel.onFrontChanged(page.spec.id, app.key) },
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars),
        )

        menu?.let { request ->
            TemporaryAppMenu(
                request = request,
                onDismiss = { menu = null },
                onAppInfo = { AppActions.openAppInfo(context, request.app) },
                onReplace = { picker = PickerRequest.Replace(request.pageId, request.app.key) },
                onAdd = { picker = PickerRequest.Add(request.pageId, request.app.key) },
                onRemove = { viewModel.remove(request.pageId, request.app.key) },
                onUninstall = { AppActions.uninstall(context, request.app) },
            )
        }

        picker?.let { request ->
            val onRing = pages.firstOrNull { it.spec.id == request.pageId }?.apps.orEmpty().mapTo(HashSet()) { it.key }
            AppPickerSheet(
                title = stringResource(if (request is PickerRequest.Replace) R.string.picker_replace else R.string.picker_add),
                apps = allApps.orEmpty().filter { it.key !in onRing },
                onPick = { app ->
                    when (request) {
                        is PickerRequest.Replace -> viewModel.replace(request.pageId, request.oldKey, app.key)
                        is PickerRequest.Add -> viewModel.addAfter(request.pageId, request.afterKey, app.key)
                    }
                    picker = null
                },
                onDismiss = { picker = null },
            )
        }
    }
}

/** The three home pages (two rings, then widgets) above the space kept for the dock. */
@Composable
internal fun HomePager(
    pages: List<RingPageUi>,
    pagerState: PagerState,
    onAppClick: (AppEntry, Rect) -> Unit,
    onAppLongClick: (RingPageUi, AppEntry, Rect) -> Unit,
    onFrontChanged: (RingPageUi, AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = HomePages.PAGE_COUNT - 1, // keep every ring's rotation alive
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { pageIndex ->
            val page = pages.firstOrNull { it.spec.id == pageIndex }
            if (page != null) {
                RingPage(
                    page = page,
                    onAppClick = onAppClick,
                    onAppLongClick = { app, bounds -> onAppLongClick(page, app, bounds) },
                    onFrontChanged = { app -> onFrontChanged(page, app) },
                )
            } else {
                WidgetPagePlaceholder()
            }
        }
        Spacer(Modifier.height(DockAreaHeight))
    }
}

@Composable
private fun RingPage(
    page: RingPageUi,
    onAppClick: (AppEntry, Rect) -> Unit,
    onAppLongClick: (AppEntry, Rect) -> Unit,
    onFrontChanged: (AppEntry) -> Unit,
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
            WidgetSlotPlaceholder(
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
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

/** Marks where page 1's widget will go (AppWidgetHost comes with the widget page). */
@Composable
private fun WidgetSlotPlaceholder(modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(
                color = Color.White.copy(alpha = 0.25f),
                cornerRadius = CornerRadius(24.dp.toPx()),
                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))),
            )
        }
        Text(stringResource(R.string.widget_slot), color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
    }
}

/** Page 3, until the One UI widget page is built. */
@Composable
private fun WidgetPagePlaceholder() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.widget_page), color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
    }
}
