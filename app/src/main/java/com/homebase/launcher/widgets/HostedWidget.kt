package com.homebase.launcher.widgets

import android.view.ViewGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import com.homebase.launcher.R
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.gestures.LocalTouchClaims
import com.homebase.launcher.ui.gestures.TouchClaims
import com.homebase.launcher.ui.gestures.claimsLongPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A widget on the home screen: the system's view for [appWidgetId] filling this box.
 *
 * Touches: every touch that starts here claims its long press (the widget's menu, not edit mode),
 * and its vertical movement too when the widget holds a list, so lists scroll while a swipe up on
 * any other widget still opens the app drawer. In edit mode the widget's own views get no touches:
 * a tap leaves edit mode and a long press opens the menu.
 *
 * Screen readers and switch users get the widget as one item named after it, whose long press (and
 * "Widget options" action) opens the menu, followed by the widget's own texts and buttons.
 *
 * [onLongPress] gets this box's bounds in window coordinates.
 */
@Composable
internal fun HostedWidget(
    appWidgetId: Int,
    ui: HomeUiState,
    onLongPress: (Rect) -> Unit,
    modifier: Modifier = Modifier,
    host: WidgetHost = rememberWidgetHost(),
) {
    val context = LocalContext.current
    val claims = LocalTouchClaims.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val view = remember(host, context, appWidgetId) { host.view(context, appWidgetId) }
    val touch = remember { TouchHolder() }
    val currentLongPress by rememberUpdatedState(onLongPress)
    var size by remember { mutableStateOf(IntSize.Zero) }

    fun bounds(): Rect = touch.coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
    fun longPress(): Boolean {
        if (!ui.isHomeIdle) return false
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        currentLongPress(bounds())
        return true
    }

    // Tell the widget its size (binder call), once laid out and whenever it changes.
    LaunchedEffect(view, size) {
        if (size != IntSize.Zero) with(density) { view.updateSizeDp(size.width.toDp().value, size.height.toDp().value) }
    }

    val menuLabel = stringResource(R.string.widgets_menu_options)
    val label = widgetLabel(host, appWidgetId, view) ?: stringResource(R.string.widgets_a11y_unnamed)
    Box(
        modifier
            .onGloballyPositioned { touch.coordinates = it }
            .onSizeChanged { size = it }
            .pointerInput(view, claims) { claimTouches(claims, view, touch) },
    ) {
        // The widget itself for TalkBack, Switch Access and Voice Access: its name, and its menu as
        // the long press and as an action. Under the widget's view (first in reading order, no
        // touches of its own), so the widget's own texts and buttons are still read after it. The
        // widget's view itself is no stop of its own (see LauncherAppWidgetHostView).
        Box(
            Modifier
                .matchParentSize()
                .semantics {
                    contentDescription = label
                    onLongClick(label = menuLabel) { longPress() }
                    customActions = listOf(CustomAccessibilityAction(menuLabel) { longPress() })
                },
        )
        AndroidView(
            factory = {
                // A cached view may still sit in a holder that is leaving the composition.
                (view.parent as? ViewGroup)?.removeView(view)
                view
            },
            update = { v ->
                v.onLongPress = {
                    // The rest of this touch is the menu's: no app drawer if the finger then moves.
                    touch.pointer?.let(claims::claimVertical)
                    longPress()
                }
            },
            onRelease = { v -> v.onLongPress = null },
            modifier = Modifier.fillMaxSize(),
        )
        if (ui.editMode) {
            Box(
                Modifier
                    .fillMaxSize()
                    .claimsLongPress(claims)
                    .pointerInput(ui) {
                        detectTapGestures(
                            onTap = { ui.editMode = false },
                            onLongPress = { longPress() },
                        )
                    },
            )
        }
    }
}

/**
 * The widget's name from its app ("Reloj digital"), read off the main thread; null until it's read
 * or when the app gives none. Read again when the widget's app changes or the language does.
 */
@Composable
private fun widgetLabel(host: WidgetHost, appWidgetId: Int, view: LauncherAppWidgetHostView): String? {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val changes by host.changes.collectAsState()
    val info = remember(host, appWidgetId, view, changes) { host.providerInfo(appWidgetId) }
    val label by produceState<String?>(null, info, configuration) {
        value = info?.let {
            withContext(Dispatchers.IO) {
                try {
                    it.loadLabel(context.packageManager)?.takeIf { label -> label.isNotBlank() }
                } catch (e: RuntimeException) {
                    null // the app is being removed or updated
                }
            }
        }
    }
    return label
}

/** Claims each touch's long press, and its vertical movement when the widget scrolls (see TouchClaims). */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.claimTouches(
    claims: TouchClaims,
    view: LauncherAppWidgetHostView,
    touch: TouchHolder,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        touch.pointer = down.id
        claims.claimLongPress(down.id)
        if (view.isScrollable) claims.claimVertical(down.id)
    }
}

private class TouchHolder {
    var coordinates: LayoutCoordinates? = null
    var pointer: PointerId? = null
}
