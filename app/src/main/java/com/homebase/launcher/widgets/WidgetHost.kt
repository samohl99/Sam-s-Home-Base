package com.homebase.launcher.widgets

import android.app.Activity
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.ContextWrapper
import android.os.UserHandle
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.WidgetTarget
import kotlinx.coroutines.flow.StateFlow

/**
 * What the widget composables need from the system's widget host. [WidgetHostManager] in the app;
 * tests provide a fake through [LocalWidgetHost] (Robolectric can't run real widgets).
 */
interface WidgetHost {

    /** The provider of a bound widget, or null when it's gone. Cheap once the widget's view exists. */
    fun providerInfo(appWidgetId: Int): AppWidgetProviderInfo?

    /** The view showing [appWidgetId]; the same view while [context] (the activity) stays the same. */
    fun view(context: Context, appWidgetId: Int): LauncherAppWidgetHostView

    /** Widgets that finished adding (bound and set up) and wait for the widget page or slot to place them. */
    val placements: StateFlow<List<WidgetPlacement>>

    /** [placement] has been placed (or dropped); don't offer it again. */
    fun placementHandled(placement: WidgetPlacement)

    /** Changes whenever widgets or providers may have changed (an app installed, updated or removed). */
    val changes: StateFlow<Int>

    /** Which of [ids] the system no longer knows (their app was uninstalled). Runs off the main thread. */
    suspend fun goneIds(ids: Set<Int>): Set<Int>

    /** Once per process: frees ids the host holds that nothing on the home screen uses ([used]). */
    suspend fun deleteUnused(used: Set<Int>)

    /** Every widget the picker can offer, grouped by app, across the personal and work profiles. */
    suspend fun loadCatalog(apps: List<AppEntry>): List<WidgetApp>

    /** A preview of [option] no bigger than [maxWidthPx] x [maxHeightPx]. Runs off the main thread. */
    suspend fun loadPreview(option: WidgetOption, maxWidthPx: Int, maxHeightPx: Int): WidgetPreview

    /** The widget page's cells, reported by the page once measured (used for sizes in the picker). */
    var cells: WidgetCells?

    /** Page 1's slot size in dp, reported by the slot once measured. */
    var slotSizeDp: Pair<Float, Float>?
}

/** A widget ready to go on the home screen: [spanX] x [spanY] cells on the widget page, or the slot. */
@Immutable
data class WidgetPlacement(val appWidgetId: Int, val target: WidgetTarget, val spanX: Int, val spanY: Int)

/** What the picker shows for a widget. */
sealed interface WidgetPreview {
    /** The provider's preview image (scaled down). */
    data class Image(val bitmap: ImageBitmap) : WidgetPreview

    /** A live preview layout (Android 12's previewLayout, Android 15's generated previews). */
    data class Remote(val views: RemoteViews) : WidgetPreview

    /** No preview: the picker shows the app's icon. */
    data object None : WidgetPreview
}

/** Test hook: a fake [WidgetHost]. Null in the app, which uses [WidgetHostManager]. */
val LocalWidgetHost = staticCompositionLocalOf<WidgetHost?> { null }

/** The widget host for this screen. */
@Composable
fun rememberWidgetHost(): WidgetHost {
    val local = LocalWidgetHost.current
    val context = LocalContext.current
    return local ?: remember(context) { WidgetHostManager.getInstance(context) }
}

/** The activity behind a (possibly wrapped) context, for starting activities for result. */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** [AppWidgetProviderInfo.getProfile] throws for infos without an app (tests); null then. */
internal fun AppWidgetProviderInfo.profileOrNull(): UserHandle? = try {
    profile
} catch (e: RuntimeException) {
    null
}
