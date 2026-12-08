package com.homebase.launcher.widgets

import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Bundle
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.util.LruCache
import android.util.SizeF
import android.widget.RemoteViews
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.ActivityCompat
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.WidgetTarget
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Home Base's widget host: one [AppWidgetHost] for the process (like [com.homebase.launcher.LauncherGraph]),
 * the views of placed widgets, and the add flow (bind, permission dialog, the widget's setup
 * screen). A pending add is kept here and in preferences, not in Compose state, so it survives the
 * home screen going to the background while the system or the widget's app shows its screens.
 *
 * Results come back through [onActivityResult] (MainActivity forwards them). Widgets that finish
 * adding are offered in [placements]; the widget page or slot places them through HomeActions.
 */
class WidgetHostManager @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE) internal constructor(
    context: Context,
) : WidgetHost {

    private val appContext: Context = context.applicationContext
    private val appWidgetManager = AppWidgetManager.getInstance(appContext)
    private val launcherApps = appContext.getSystemService(LauncherApps::class.java)
    private val userManager = appContext.getSystemService(UserManager::class.java)
    private val prefs = appContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    /** Widgets inflate their layouts off the main thread (applied on it). */
    private val inflateExecutor = Dispatchers.Default.asExecutor()

    private val host = Host(appContext)

    /** Views of placed widgets by id; recreated when the activity (their context) changes. */
    private val views = HashMap<Int, LauncherAppWidgetHostView>()

    /**
     * Ids this process allocated or handed to the home screen (a pending add restored after the
     * process died, a placement): never orphans, even before the home screen's model has them.
     */
    private val sessionIds = HashSet<Int>()

    private val previewCache = LruCache<String, WidgetPreview>(48)

    private var pending: PendingAdd? = loadPending()?.also { sessionIds += it.appWidgetId }
    private var listening = false
    private var unusedChecked = false

    private val _placements = MutableStateFlow<List<WidgetPlacement>>(emptyList())
    override val placements: StateFlow<List<WidgetPlacement>> = _placements.asStateFlow()

    private val _changes = MutableStateFlow(0)
    override val changes: StateFlow<Int> = _changes.asStateFlow()

    override var cells: WidgetCells? = null
    override var slotSizeDp: Pair<Float, Float>? = null

    private inner class Host(context: Context) : AppWidgetHost(context, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?) =
            LauncherAppWidgetHostView(context).apply { setExecutor(inflateExecutor) }

        override fun onProvidersChanged() {
            previewCache.evictAll()
            changed()
        }

        override fun onProviderChanged(appWidgetId: Int, appWidget: AppWidgetProviderInfo?) {
            super.onProviderChanged(appWidgetId, appWidget)
            changed()
        }

        override fun onAppWidgetRemoved(appWidgetId: Int) {
            super.onAppWidgetRemoved(appWidgetId)
            views.remove(appWidgetId)
            changed()
        }
    }

    private fun changed() = _changes.update { it + 1 }

    // ---- Lifecycle (MainActivity) ----

    /** From the activity's onStart: widgets get updates while the home screen is visible. */
    fun startListening() {
        if (listening) return
        try {
            host.startListening()
            listening = true
        } catch (e: Exception) {
            // Too many large widgets can overflow the binder (TransactionTooLarge); keep the home screen up.
            Log.w(TAG, "Widget host can't start listening", e)
        }
        changed() // things may have changed while we weren't listening (apps uninstalled)
    }

    /** From the activity's onStop. */
    fun stopListening() {
        if (!listening) return
        listening = false
        try {
            host.stopListening()
        } catch (e: Exception) {
            Log.w(TAG, "Widget host can't stop listening", e)
        }
    }

    /** From the activity's onDestroy: drops views made with that activity. */
    fun releaseViews(activity: Activity) {
        views.values.removeAll { it.context === activity }
    }

    // ---- Views ----

    override fun providerInfo(appWidgetId: Int): AppWidgetProviderInfo? =
        views[appWidgetId]?.appWidgetInfo ?: try {
            appWidgetManager.getAppWidgetInfo(appWidgetId)
        } catch (e: Exception) {
            Log.w(TAG, "No info for widget $appWidgetId", e)
            null
        }

    override fun view(context: Context, appWidgetId: Int): LauncherAppWidgetHostView {
        views[appWidgetId]?.takeIf { it.context === context }?.let { return it }
        val info = providerInfo(appWidgetId)
        val view = try {
            host.createView(context, appWidgetId, info) as LauncherAppWidgetHostView
        } catch (e: Exception) {
            Log.w(TAG, "Can't create widget $appWidgetId", e)
            LauncherAppWidgetHostView(context).apply { setAppWidget(appWidgetId, info) }
        }
        views[appWidgetId] = view
        return view
    }

    /** Frees a widget's id once it's off the home screen. */
    fun deleteWidgetId(appWidgetId: Int) {
        views.remove(appWidgetId)
        try {
            host.deleteAppWidgetId(appWidgetId)
        } catch (e: Exception) {
            Log.w(TAG, "Can't delete widget $appWidgetId", e)
        }
    }

    override fun placementHandled(placement: WidgetPlacement) {
        _placements.update { it - placement }
    }

    override suspend fun goneIds(ids: Set<Int>): Set<Int> {
        if (ids.isEmpty()) return emptySet()
        val alive = withContext(Dispatchers.IO) {
            try {
                host.appWidgetIds.toHashSet()
            } catch (e: Exception) {
                Log.w(TAG, "Can't list widgets", e)
                null
            }
        } ?: return emptySet()
        // The system frees the ids of an uninstalled provider's widgets; during app updates they stay.
        return ids.filterTo(HashSet()) { it !in alive }
    }

    override suspend fun deleteUnused(used: Set<Int>) {
        if (unusedChecked) return
        unusedChecked = true
        val keep = used + sessionIds + listOfNotNull(pending?.appWidgetId) + _placements.value.map { it.appWidgetId }
        withContext(Dispatchers.IO) {
            val all = try {
                host.appWidgetIds
            } catch (e: Exception) {
                Log.w(TAG, "Can't list widgets", e)
                return@withContext
            }
            all.filter { it !in keep }.forEach { id ->
                Log.i(TAG, "Freeing unused widget $id")
                try {
                    host.deleteAppWidgetId(id)
                } catch (e: Exception) {
                    Log.w(TAG, "Can't delete widget $id", e)
                }
            }
        }
    }

    // ---- Adding a widget ----

    /**
     * Adds [info]'s widget (running in [user]'s profile) to [target] at [spanX] x [spanY]: allocates
     * an id, binds it (asking the user once if Home Base isn't allowed yet), runs the widget's setup
     * screen if it has one, then offers it in [placements]. Failures free the id.
     */
    fun startAdd(activity: Activity, info: AppWidgetProviderInfo, user: UserHandle, target: WidgetTarget, spanX: Int, spanY: Int) {
        pending?.let { cancel(it) } // an add that never came back
        val id = try {
            host.allocateAppWidgetId()
        } catch (e: Exception) {
            Log.w(TAG, "Can't allocate a widget id", e)
            toast(R.string.widgets_cant_add)
            return
        }
        sessionIds += id
        val add = PendingAdd(id, info.provider, userManager.getSerialNumberForUser(user), target, spanX, spanY)
        setPending(add)
        val options = sizeOptions(target, spanX, spanY)
        val bound = try {
            appWidgetManager.bindAppWidgetIdIfAllowed(id, user, info.provider, options)
        } catch (e: Exception) {
            Log.w(TAG, "Can't bind ${info.provider}", e)
            false
        }
        if (bound) {
            configureOrPlace(activity, add)
            return
        }
        // Ask the user (the system's "Allow Home Base to create widgets?" dialog).
        val intent = bindIntent(id, info, user, options)
        try {
            ActivityCompat.startActivityForResult(activity, intent, REQUEST_BIND, null)
        } catch (e: Exception) {
            Log.w(TAG, "Can't ask to bind ${info.provider}", e)
            fail(add)
        }
    }

    /** The system's "Allow Home Base to create widgets?" dialog for binding [appWidgetId] to [info]'s widget. */
    private fun bindIntent(appWidgetId: Int, info: AppWidgetProviderInfo, user: UserHandle, options: Bundle): Intent =
        Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, user)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, options)

    // ---- Widgets other apps ask to pin (an app's own "Add widget" button; see PinRequestActivity) ----

    /** The cells a pinned widget gets on the grid pages: its provider's target cells or min size, like the picker. */
    fun pinSpans(info: AppWidgetProviderInfo): WidgetSpans =
        WidgetSizes.spans(WidgetSizeSpec.from(info, appContext.resources.displayMetrics.density), cells ?: WidgetGrid.DefaultCells)

    /** A widget id for an app's pin request; [bound] is false until the user allows Home Base to bind it. */
    data class PinnedWidgetId(val appWidgetId: Int, val bound: Boolean)

    /**
     * For an app's request to pin [info]'s widget (running in [user]'s profile) at [spanX] x [spanY]
     * cells: a new widget id, bound when Home Base may bind widgets already (else [pinBindIntent]
     * asks the user). Null when no id could be had. The widget's setup screen isn't started: for
     * pinned widgets the app that asked does that. The id is never freed as unused while the
     * process lives; the caller saves it in the layout or deletes it ([deleteWidgetId]).
     */
    fun allocateForPin(info: AppWidgetProviderInfo, user: UserHandle, spanX: Int, spanY: Int): PinnedWidgetId? {
        val id = try {
            host.allocateAppWidgetId()
        } catch (e: Exception) {
            Log.w(TAG, "Can't allocate a widget id", e)
            return null
        }
        sessionIds += id
        val bound = try {
            appWidgetManager.bindAppWidgetIdIfAllowed(id, user, info.provider, sizeOptions(WidgetTarget.PAGE, spanX, spanY))
        } catch (e: Exception) {
            Log.w(TAG, "Can't bind ${info.provider}", e)
            false
        }
        return PinnedWidgetId(id, bound)
    }

    /**
     * Keeps [appWidgetId] (from [allocateForPin], still waiting on the bind dialog) from being
     * freed as unused, in a process started again while the dialog showed.
     */
    fun keepForPin(appWidgetId: Int) {
        sessionIds += appWidgetId
    }

    /** The system's "Allow Home Base to create widgets?" dialog for a pinned widget's [appWidgetId] (start it for a result). */
    fun pinBindIntent(appWidgetId: Int, info: AppWidgetProviderInfo, user: UserHandle, spanX: Int, spanY: Int): Intent =
        bindIntent(appWidgetId, info, user, sizeOptions(WidgetTarget.PAGE, spanX, spanY))

    /** Whether [appWidgetId] is bound to a widget (after the bind dialog said yes). */
    fun isBound(appWidgetId: Int): Boolean = try {
        appWidgetManager.getAppWidgetInfo(appWidgetId) != null
    } catch (e: Exception) {
        false
    }

    /** Opens a placed widget's own settings screen (reconfigurable widgets). */
    fun startReconfigure(activity: Activity, appWidgetId: Int) {
        try {
            host.startAppWidgetConfigureActivityForResult(activity, appWidgetId, 0, REQUEST_RECONFIGURE, null)
        } catch (e: Exception) {
            Log.w(TAG, "Can't open settings of widget $appWidgetId", e)
            toast(R.string.widgets_cant_open_settings)
        }
    }

    /** MainActivity forwards activity results here; true when the result was a widget's. */
    fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        when (requestCode) {
            REQUEST_BIND -> {
                val add = pending ?: return true
                if (resultCode == Activity.RESULT_OK) configureOrPlace(activity, add) else cancel(add)
            }
            REQUEST_CONFIGURE -> {
                val add = pending ?: return true
                val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, add.appWidgetId) ?: add.appWidgetId
                if (resultCode == Activity.RESULT_OK && id == add.appWidgetId) complete(add) else cancel(add)
            }
            REQUEST_RECONFIGURE -> Unit // the widget stays either way
            else -> return false
        }
        return true
    }

    private fun configureOrPlace(activity: Activity, add: PendingAdd) {
        val info = try {
            appWidgetManager.getAppWidgetInfo(add.appWidgetId)
        } catch (e: Exception) {
            null
        }
        if (info == null) {
            fail(add)
            return
        }
        if (!needsConfigure(info.configure != null, info.widgetFeatures)) {
            complete(add)
            return
        }
        try {
            host.startAppWidgetConfigureActivityForResult(activity, add.appWidgetId, 0, REQUEST_CONFIGURE, null)
        } catch (e: Exception) {
            Log.w(TAG, "Can't start setup of ${info.provider}", e)
            fail(add)
        }
    }

    private fun complete(add: PendingAdd) {
        // Placing it saves it in the layout before the home screen's model has it, so the check for
        // unused ids may still run with the older model (after the process died behind the setup screen).
        sessionIds += add.appWidgetId
        setPending(null)
        _placements.update { it + WidgetPlacement(add.appWidgetId, add.target, add.spanX, add.spanY) }
    }

    private fun cancel(add: PendingAdd) {
        setPending(null)
        deleteWidgetId(add.appWidgetId)
    }

    private fun fail(add: PendingAdd) {
        cancel(add)
        toast(R.string.widgets_cant_add)
    }

    /** The size the widget will show at, so it can lay itself out right from the start. */
    private fun sizeOptions(target: WidgetTarget, spanX: Int, spanY: Int): Bundle {
        val (w, h) = when (target) {
            WidgetTarget.SLOT -> slotSizeDp ?: (cells ?: WidgetGrid.DefaultCells).let { it.widgetWidthDp(WidgetGrid.SLOT_COLUMNS) to it.widgetHeightDp(1) }
            WidgetTarget.PAGE -> (cells ?: WidgetGrid.DefaultCells).let { it.widgetWidthDp(spanX) to it.widgetHeightDp(spanY) }
        }
        return Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w.roundToInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w.roundToInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h.roundToInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h.roundToInt())
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(w, h)))
        }
    }

    private fun toast(@StringRes text: Int) {
        Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show()
    }

    // ---- Picker data ----

    override suspend fun loadCatalog(apps: List<AppEntry>): List<WidgetApp> = withContext(Dispatchers.IO) {
        val pm = appContext.packageManager
        val metrics = appContext.resources.displayMetrics
        val options = launcherApps.profiles.flatMap { user ->
            val providers = try {
                appWidgetManager.getInstalledProvidersForProfile(user)
            } catch (e: Exception) {
                Log.w(TAG, "Can't list widgets of $user", e)
                emptyList()
            }
            providers
                .filter { WidgetCatalog.showsInPicker(it.widgetCategory, it.widgetFeatures) }
                .mapNotNull { info ->
                    try {
                        WidgetOption(
                            info = info,
                            user = user,
                            label = info.loadLabel(pm)?.toString().orEmpty().ifBlank { info.provider.shortClassName },
                            description = info.loadDescription(appContext)?.toString()?.takeIf { it.isNotBlank() },
                            size = WidgetSizeSpec.from(info, metrics.density),
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "Skipping widget ${info.provider}", e)
                        null
                    }
                }
        }
        val iconPx = (48 * metrics.density).roundToInt()
        WidgetCatalog.group(options, apps, cells ?: WidgetGrid.DefaultCells) { pkg, user ->
            try {
                val ai = launcherApps.getApplicationInfo(pkg, 0, user)
                val icon = pm.getUserBadgedIcon(pm.getApplicationIcon(ai), user)
                AppLabel(pm.getApplicationLabel(ai).toString(), icon.toBitmap(iconPx, iconPx).asImageBitmap())
            } catch (e: Exception) {
                null
            }
        }
    }

    override suspend fun loadPreview(option: WidgetOption, maxWidthPx: Int, maxHeightPx: Int): WidgetPreview {
        previewCache.get(option.key)?.let { return it }
        val preview = withContext(Dispatchers.IO) {
            try {
                generatedPreview(option) ?: layoutPreview(option.info) ?: imagePreview(option.info, maxWidthPx, maxHeightPx) ?: WidgetPreview.None
            } catch (e: Exception) {
                Log.w(TAG, "No preview for ${option.provider}", e)
                WidgetPreview.None
            }
        }
        previewCache.put(option.key, preview)
        return preview
    }

    /** Android 15+: a preview the app generated from its real widget. */
    private fun generatedPreview(option: WidgetOption): WidgetPreview? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        if (option.info.generatedPreviewCategories and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN == 0) return null
        return appWidgetManager.getWidgetPreview(option.provider, option.user, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
            ?.let { WidgetPreview.Remote(it) }
    }

    /** Android 12+: a layout the app ships as its preview (inflated by the picker, off the main thread). */
    private fun layoutPreview(info: AppWidgetProviderInfo): WidgetPreview? =
        info.previewLayout.takeIf { it != 0 }?.let { WidgetPreview.Remote(RemoteViews(info.provider.packageName, it)) }

    private fun imagePreview(info: AppWidgetProviderInfo, maxWidthPx: Int, maxHeightPx: Int): WidgetPreview? {
        val drawable = info.loadPreviewImage(appContext, appContext.resources.displayMetrics.densityDpi) ?: return null
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxWidthPx
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxHeightPx
        val scale = min(1f, min(maxWidthPx / w.toFloat(), maxHeightPx / h.toFloat()))
        val bitmap = drawable.toBitmap((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
        return WidgetPreview.Image(bitmap.asImageBitmap())
    }

    // ---- Pending add, kept across process death ----

    private data class PendingAdd(
        val appWidgetId: Int,
        val provider: ComponentName,
        val userSerial: Long,
        val target: WidgetTarget,
        val spanX: Int,
        val spanY: Int,
    )

    private fun setPending(add: PendingAdd?) {
        pending = add
        prefs.edit {
            if (add == null) {
                remove(KEY_PENDING)
            } else {
                putString(KEY_PENDING, listOf(add.appWidgetId, add.provider.flattenToString(), add.userSerial, add.target.name, add.spanX, add.spanY).joinToString("|"))
            }
        }
    }

    private fun loadPending(): PendingAdd? {
        val parts = prefs.getString(KEY_PENDING, null)?.split('|') ?: return null
        return try {
            PendingAdd(
                appWidgetId = parts[0].toInt(),
                provider = ComponentName.unflattenFromString(parts[1])!!,
                userSerial = parts[2].toLong(),
                target = WidgetTarget.valueOf(parts[3]),
                spanX = parts[4].toInt(),
                spanY = parts[5].toInt(),
            )
        } catch (e: Exception) {
            Log.w(TAG, "Dropping unreadable pending widget", e)
            null
        }
    }

    companion object {
        private const val TAG = "WidgetHost"

        /** Our AppWidgetHost id; any fixed number unique within the app. */
        const val HOST_ID = 1024

        const val REQUEST_BIND = 0x5701
        const val REQUEST_CONFIGURE = 0x5702
        const val REQUEST_RECONFIGURE = 0x5703

        private const val KEY_PENDING = "pending"

        /**
         * Whether a newly bound widget needs its setup screen: it has one, unless it says the setup
         * is optional (Android 12's configuration_optional, which also requires reconfigurable).
         */
        fun needsConfigure(hasConfigure: Boolean, widgetFeatures: Int): Boolean {
            if (!hasConfigure) return false
            val reconfigurable = widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
            val optional = widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
            return !(reconfigurable && optional)
        }

        /** Whether a placed widget offers "Widget settings". */
        fun isReconfigurable(info: AppWidgetProviderInfo): Boolean =
            info.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0

        // Holds only the application context, which lives as long as the process anyway.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: WidgetHostManager? = null

        fun getInstance(context: Context): WidgetHostManager {
            val app = context.applicationContext
            return instance?.takeIf { it.appContext === app } ?: synchronized(this) {
                instance?.takeIf { it.appContext === app } ?: WidgetHostManager(app).also { instance = it }
            }
        }
    }
}
