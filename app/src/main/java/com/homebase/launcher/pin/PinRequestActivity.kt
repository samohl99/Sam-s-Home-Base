package com.homebase.launcher.pin

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Bundle
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.os.bundleOf
import com.homebase.launcher.LauncherGraph
import com.homebase.launcher.R
import com.homebase.launcher.data.PinnedShortcuts
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.ShortcutRepository
import com.homebase.launcher.settings.OneUiTheme
import com.homebase.launcher.widgets.WidgetGrid
import com.homebase.launcher.widgets.WidgetHostManager
import com.homebase.launcher.widgets.WidgetOption
import com.homebase.launcher.widgets.WidgetSizeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Other apps' "Add to Home screen" requests (CONFIRM_PIN_SHORTCUT, CONFIRM_PIN_APPWIDGET): Chrome's
 * "Add to Home screen", a WhatsApp chat or contact shortcut, an app's own "Add widget" button.
 * Shows One UI's card with the item and "Cancelar" / "Añadir"; "Añadir" puts it in the first free
 * cells of the grid pages (a new page when they're full) and tells the app it was added.
 *
 * A widget gets an id from Home Base's widget host, bound right away when Home Base may bind
 * widgets, else after the system's "Allow Home Base to create widgets?" dialog. Its setup screen
 * isn't opened: for pinned widgets the app that asked does that once it hears the widget's id.
 */
class PinRequestActivity : ComponentActivity() {

    private val graph by lazy { LauncherGraph.get(this) }
    private val widgets by lazy { WidgetHostManager.getInstance(this) }
    private var request: LauncherApps.PinItemRequest? = null

    /** A widget waiting on the bind dialog (kept across recreation); the card is hidden meanwhile. */
    private var pendingWidget by mutableStateOf<PendingWidget?>(null)

    private val bindWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        onWidgetBound(result.resultCode == Activity.RESULT_OK)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val request = pinRequest(intent)
        if (request == null) {
            finish()
            return
        }
        this.request = request
        pendingWidget = savedInstanceState?.let(PendingWidget::from)?.also { widgets.keepForPin(it.appWidgetId) }
        setContent {
            OneUiTheme {
                val preview by produceState<PinPreview?>(null, request) {
                    value = loadPreview(request)
                    if (value == null) finish()
                }
                val shown = preview
                if (shown != null && pendingWidget == null) {
                    PinRequestCard(shown, onAdd = { add(request) }, onCancel = ::finish)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingWidget?.save(outState)
    }

    /** The request this activity was started for; null when there's none or it was withdrawn. */
    private fun pinRequest(intent: Intent?): LauncherApps.PinItemRequest? = try {
        intent?.let { getSystemService(LauncherApps::class.java)?.getPinItemRequest(it) }?.takeIf { it.isValid }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Unreadable pin request", e)
        null
    }

    private fun add(request: LauncherApps.PinItemRequest) {
        if (pendingWidget != null || isFinishing) return
        when (request.requestType) {
            LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT -> addShortcut(request)
            LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET -> addWidget(request)
            else -> finish()
        }
    }

    private fun addShortcut(request: LauncherApps.PinItemRequest) {
        val info = request.shortcutInfo
        if (info == null) {
            finish()
            return
        }
        val ref = Refs.shortcut(info.`package`, info.id, userSerial(info.userHandle))
        // Marked as being added first: its item is saved before the app's shortcut exists in the
        // system, and mustn't be taken for a gone one meanwhile. Loaded for the home screen after.
        PinnedShortcuts.get(this).whilePinning(ref) {
            PinFlow.placeThenAccept(graph.layout, ref, 1, 1, placeContext()) { request.accept() }
        }
        finish()
    }

    private fun addWidget(request: LauncherApps.PinItemRequest) {
        val info = widgetInfo(request)
        if (info == null) {
            finish()
            return
        }
        val spans = widgets.pinSpans(info)
        val pin = widgets.allocateForPin(info, info.profile, spans.spanX, spans.spanY)
        if (pin == null) {
            failWidget()
            return
        }
        if (pin.bound) {
            placeWidget(request, pin.appWidgetId, spans.spanX, spans.spanY)
            return
        }
        pendingWidget = PendingWidget(pin.appWidgetId, spans.spanX, spans.spanY)
        try {
            bindWidget.launch(widgets.pinBindIntent(pin.appWidgetId, info, info.profile, spans.spanX, spans.spanY))
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No widget bind dialog", e)
            pendingWidget = null
            widgets.deleteWidgetId(pin.appWidgetId)
            failWidget()
        }
    }

    /** Back from "Allow Home Base to create widgets?": [allowed] when the user said yes. */
    private fun onWidgetBound(allowed: Boolean) {
        val pending = pendingWidget ?: return
        pendingWidget = null
        val request = request
        if (allowed && request != null && widgets.isBound(pending.appWidgetId)) {
            placeWidget(request, pending.appWidgetId, pending.spanX, pending.spanY)
        } else {
            widgets.deleteWidgetId(pending.appWidgetId)
            finish()
        }
    }

    /** The widget goes in the layout first, so the unused-id clean-up never frees it; then the app hears its id. */
    private fun placeWidget(request: LauncherApps.PinItemRequest, appWidgetId: Int, spanX: Int, spanY: Int) {
        val accepted = PinFlow.placeThenAccept(graph.layout, Refs.widget(appWidgetId), spanX, spanY, placeContext()) {
            request.accept(bundleOf(AppWidgetManager.EXTRA_APPWIDGET_ID to appWidgetId))
        }
        if (!accepted) widgets.deleteWidgetId(appWidgetId)
        finish()
    }

    private fun failWidget() {
        Toast.makeText(this, R.string.widgets_cant_add, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun placeContext() = PinFlow.context(graph, getString(R.string.drawer_new_folder))

    private fun userSerial(user: UserHandle): Long = getSystemService(UserManager::class.java)?.getSerialNumberForUser(user) ?: 0L

    private fun widgetInfo(request: LauncherApps.PinItemRequest): AppWidgetProviderInfo? = try {
        request.getAppWidgetProviderInfo(this)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Unreadable widget request", e)
        null
    }

    /** What the card shows; null when the request can't be read (then nothing is shown). */
    private suspend fun loadPreview(request: LauncherApps.PinItemRequest): PinPreview? = withContext(Dispatchers.IO) {
        when (request.requestType) {
            LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT -> request.shortcutInfo?.let(::shortcutPreview)
            LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET -> widgetInfo(request)?.let { widgetPreview(it) }
            else -> null
        }
    }

    private fun shortcutPreview(info: ShortcutInfo): PinPreview {
        val repo = ShortcutRepository(this)
        val label = (info.shortLabel ?: info.longLabel)?.toString().orEmpty()
        return PinPreview.Shortcut(label, repo.pinnedIcon(info, info.userHandle, repo.pinnedIconPx()), appIcon(info.`package`, info.userHandle))
    }

    private suspend fun widgetPreview(info: AppWidgetProviderInfo): PinPreview {
        val label = try {
            info.loadLabel(packageManager)
        } catch (e: RuntimeException) {
            null
        } ?: info.provider.className
        val spans = widgets.pinSpans(info)
        val cells = widgets.cells ?: WidgetGrid.DefaultCells
        val density = resources.displayMetrics.density
        val option = WidgetOption(info, info.profile, label, null, WidgetSizeSpec.from(info, density))
        val maxPx = (PREVIEW_MAX_DP * density).toInt()
        return PinPreview.Widget(
            label = label,
            appIcon = appIcon(info.provider.packageName, info.profile),
            preview = widgets.loadPreview(option, maxPx, maxPx),
            spanX = spans.spanX,
            spanY = spans.spanY,
            widthDp = cells.widgetWidthDp(spans.spanX),
            heightDp = cells.widgetHeightDp(spans.spanY),
            info = info,
        )
    }

    /** The icon of [packageName]'s app in [user]'s profile, as the home screen shows it. */
    private fun appIcon(packageName: String, user: UserHandle): ImageBitmap? {
        val serial = userSerial(user)
        return graph.apps.apps.value.orEmpty().firstOrNull { it.packageName == packageName && it.userSerial == serial }?.icon
    }

    /** A widget id waiting on the bind dialog and the cells it gets. */
    private data class PendingWidget(val appWidgetId: Int, val spanX: Int, val spanY: Int) {
        fun save(out: Bundle) {
            out.putIntArray(KEY_PENDING_WIDGET, intArrayOf(appWidgetId, spanX, spanY))
        }

        companion object {
            fun from(saved: Bundle): PendingWidget? =
                saved.getIntArray(KEY_PENDING_WIDGET)?.takeIf { it.size == 3 }?.let { PendingWidget(it[0], it[1], it[2]) }
        }
    }

    private companion object {
        const val TAG = "PinRequestActivity"
        const val KEY_PENDING_WIDGET = "pin.pendingWidget"

        /** Widget previews are loaded at most this big (dp); the card scales them down further. */
        const val PREVIEW_MAX_DP = 296
    }
}
