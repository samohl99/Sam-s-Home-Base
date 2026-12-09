package com.homebase.launcher.widgets

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Process
import android.os.UserHandle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.Refs
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.ui.WidgetTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Robolectric's density for "420dpi". */
const val TEST_DENSITY = 2.625f

/** Fake widgets and providers for widget tests (Robolectric can't host real widgets). */
object WidgetFixtures {

    const val CLOCK = 101
    const val WEATHER = 102
    const val NOTES = 103
    const val SEARCH = 104
    const val SLOT_WIDGET = 105

    val clockApp = Fixtures.others[10] // "C11": owns the clock widget
    val gridFolder = Folder(id = "folder:grid", name = "Social", keys = Fixtures.others.drop(14).take(4).map { it.key })

    /** Page 3 as a user might arrange it: a 4 x 2 clock, apps and a folder, two 2 x 2 widgets, a 4 x 1 bar. */
    val pageItems = listOf(
        GridItem("item:clock", Refs.widget(CLOCK), 0, 0, 4, 2),
        GridItem("item:app1", Fixtures.others[11].key, 0, 2),
        GridItem("item:app2", Fixtures.others[12].key, 1, 2),
        GridItem("item:folder", gridFolder.id, 2, 2),
        GridItem("item:app3", Fixtures.others[13].key, 3, 2),
        GridItem("item:weather", Refs.widget(WEATHER), 0, 3, 2, 2),
        GridItem("item:notes", Refs.widget(NOTES), 2, 3, 2, 2),
        GridItem("item:search", Refs.widget(SEARCH), 0, 5, 4, 1),
    )

    fun layout(items: List<GridItem> = pageItems, slotWidgetId: Int? = null): HomeLayout {
        val base = Fixtures.layout(gridItems = items)
        return base.copy(folders = base.folders + (gridFolder.id to gridFolder), slotWidgetId = slotWidgetId)
    }

    /** A provider info as the system would give it (sizes in px at [TEST_DENSITY]). */
    fun providerInfo(
        pkg: String,
        cls: String,
        minWidthDp: Int,
        minHeightDp: Int,
        targetCells: Pair<Int, Int>? = null,
        resizeMode: Int = AppWidgetProviderInfo.RESIZE_BOTH,
        minResizeDp: Pair<Int, Int>? = null,
        configurable: Boolean = false,
        features: Int = 0,
    ) = AppWidgetProviderInfo().apply {
        provider = ComponentName(pkg, cls)
        minWidth = (minWidthDp * TEST_DENSITY).toInt()
        minHeight = (minHeightDp * TEST_DENSITY).toInt()
        minResizeWidth = ((minResizeDp?.first ?: minWidthDp) * TEST_DENSITY).toInt()
        minResizeHeight = ((minResizeDp?.second ?: minHeightDp) * TEST_DENSITY).toInt()
        targetCellWidth = targetCells?.first ?: 0
        targetCellHeight = targetCells?.second ?: 0
        this.resizeMode = resizeMode
        if (configurable) configure = ComponentName(pkg, "$cls.Configure")
        widgetFeatures = features
        widgetCategory = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
    }

    /** The clock on page 3: resizable 2 x 1 .. 4 x 2, reconfigurable, from the app "C11". */
    val clockInfo = providerInfo(
        clockApp.packageName, "test.Clock", 250, 180,
        targetCells = 4 to 2, minResizeDp = 160 to 60, configurable = true,
        features = AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE,
    )

    fun option(info: AppWidgetProviderInfo, label: String, description: String? = null, user: UserHandle = Process.myUserHandle()) =
        WidgetOption(info, user, label, description, WidgetSizeSpec.from(info, TEST_DENSITY))

    /** The picker's apps (generic names, in Spanish). */
    val catalogApps: List<WidgetApp> by lazy {
        val me = Process.myUserHandle()
        listOf(
            WidgetApp(
                "test.calendar", me, "Calendario", icon(0xFF3D7BF7.toInt(), "31"),
                listOf(
                    option(providerInfo("test.calendar", "test.Month", 250, 250, 4 to 4), "Calendario mensual", "Consulta tu mes de un vistazo"),
                    option(providerInfo("test.calendar", "test.Agenda", 250, 110, 4 to 2), "Agenda", "Próximos eventos"),
                    option(providerInfo("test.calendar", "test.Today", 110, 110, 2 to 2), "Hoy"),
                ),
            ),
            WidgetApp(
                "test.notes", me, "Notas", icon(0xFFF2B33D.toInt(), "N"),
                listOf(option(providerInfo("test.notes", "test.Note", 110, 110, 2 to 2), "Nota")),
            ),
            WidgetApp(
                "test.clock", me, "Reloj", icon(0xFF2A2F3A.toInt(), "R"),
                listOf(
                    option(providerInfo("test.clock", "test.Digital", 250, 60, 4 to 1, minResizeDp = 110 to 40), "Reloj digital", "Hora y fecha"),
                    option(providerInfo("test.clock", "test.Dual", 250, 110, 4 to 2, resizeMode = AppWidgetProviderInfo.RESIZE_NONE), "Reloj dual"),
                    option(providerInfo("test.clock", "test.Analog", 110, 110, 2 to 2), "Reloj analógico"),
                ),
            ),
            WidgetApp(
                "test.weather", me, "Tiempo", icon(0xFF4FB3F6.toInt(), "T"),
                listOf(
                    option(providerInfo("test.weather", "test.Forecast", 250, 110, 4 to 2, minResizeDp = 250 to 60), "Previsión", "El tiempo de hoy y de los próximos días"),
                    option(providerInfo("test.weather", "test.Now", 110, 110, 2 to 2, resizeMode = AppWidgetProviderInfo.RESIZE_NONE), "Tiempo actual"),
                ),
            ),
        )
    }

    /** Previews: drawn pictures for most widgets, none (app icon) for a few. */
    fun previewFor(option: WidgetOption): WidgetPreview = when (option.label) {
        "Hoy", "Nota" -> WidgetPreview.None
        else -> WidgetPreview.Image(previewBitmap(option))
    }

    private fun previewBitmap(option: WidgetOption): ImageBitmap {
        val spans = WidgetSizes.spans(option.size, WidgetGrid.DefaultCells)
        val w = (spans.spanX * 120)
        val h = (spans.spanY * 120)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF5C8DF6.toInt(), 0xFF8E6CF0.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 40f, 40f, p)
        p.shader = null
        p.color = 0xFFFFFFFF.toInt()
        p.textSize = 30f
        p.typeface = Typeface.DEFAULT_BOLD
        c.drawText(option.label, 24f, 52f, p)
        p.alpha = 150
        for (i in 0 until spans.spanY * 2) c.drawRoundRect(RectF(24f, 80f + i * 44f, w * 0.75f - i * 20f, 104f + i * 44f), 12f, 12f, p)
        return bitmap.asImageBitmap()
    }

    /** A coloured rounded-square app icon with a short label. */
    fun icon(color: Int, text: String): ImageBitmap {
        val size = 144
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        c.drawRoundRect(RectF(2f, 2f, size - 2f, size - 2f), 48f, 48f, p)
        p.color = 0xFFFFFFFF.toInt()
        p.textSize = 60f
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT_BOLD
        c.drawText(text, size / 2f, size / 2f + 21f, p)
        return bitmap.asImageBitmap()
    }

    // ---- Fake hosted widgets: real LauncherAppWidgetHostViews holding ordinary views ----

    fun fakeView(context: Context, id: Int): LauncherAppWidgetHostView = LauncherAppWidgetHostView(context).apply {
        val content = when (id) {
            CLOCK -> clockContent(context)
            WEATHER -> card(context, 0xFF3F8CE8.toInt(), 0xFF6FB8FF.toInt()) {
                addView(text(context, "Ciudad", 15f, bold = true))
                addView(text(context, "18°", 44f))
                addView(text(context, "Soleado · 22° / 11°", 13f))
            }
            NOTES -> card(context, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()) {
                addView(text(context, "Recordatorios", 15f, bold = true, color = 0xFF111111.toInt()))
                addView(
                    ListView(context).apply {
                        adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, List(12) { "Tarea ${it + 1}" })
                        divider = null
                    },
                    LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT),
                )
            }
            SEARCH -> card(context, 0xF2FFFFFF.toInt(), 0xF2FFFFFF.toInt(), radiusDp = 30f) {
                gravity = Gravity.CENTER_VERTICAL
                addView(text(context, "Buscar", 16f, color = 0xFF6B6B6B.toInt()))
            }
            else -> card(context, 0xFF2E7D6B.toInt(), 0xFF46A58C.toInt()) {
                addView(text(context, "Música", 15f, bold = true))
                addView(text(context, "Sin reproducción", 13f))
            }
        }
        addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun clockContent(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(text(context, "10:08", 64f).apply { gravity = Gravity.CENTER })
        addView(text(context, "lunes, 7 de diciembre", 16f).apply { gravity = Gravity.CENTER })
    }

    private fun card(context: Context, top: Int, bottom: Int, radiusDp: Float = 24f, block: LinearLayout.() -> Unit) =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * TEST_DENSITY).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
                cornerRadius = radiusDp * TEST_DENSITY
            }
            block()
        }

    private fun text(context: Context, s: String, sp: Float, bold: Boolean = false, color: Int = 0xFFFFFFFF.toInt()) = TextView(context).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        if (color == 0xFFFFFFFF.toInt() && sp > 30) setShadowLayer(6f, 0f, 2f, 0x66000000)
    }
}

/** A [WidgetHost] for tests: fake views, a fixed catalog, scriptable placements and removals. */
class FakeWidgetHost(
    private val infos: Map<Int, AppWidgetProviderInfo> = mapOf(WidgetFixtures.CLOCK to WidgetFixtures.clockInfo),
    private val catalog: List<WidgetApp> = WidgetFixtures.catalogApps,
) : WidgetHost {
    private val views = HashMap<Int, LauncherAppWidgetHostView>()
    val placementFlow = MutableStateFlow<List<WidgetPlacement>>(emptyList())
    val changeFlow = MutableStateFlow(0)
    var gone: Set<Int> = emptySet()
    val unusedChecks = mutableListOf<Set<Int>>()

    override fun providerInfo(appWidgetId: Int) = infos[appWidgetId]
    override fun view(context: Context, appWidgetId: Int) = views.getOrPut(appWidgetId) {
        WidgetFixtures.fakeView(context, appWidgetId).apply {
            // As AppWidgetHostView.setAppWidget does on a phone: the view is named after the widget.
            contentDescription = infos[appWidgetId]?.let { runCatching { it.loadLabel(context.packageManager) }.getOrNull() }
        }
    }
    fun viewOf(appWidgetId: Int): LauncherAppWidgetHostView? = views[appWidgetId]
    override val placements: StateFlow<List<WidgetPlacement>> = placementFlow
    override fun placementHandled(placement: WidgetPlacement) {
        placementFlow.value = placementFlow.value - placement
    }
    override val changes: StateFlow<Int> = changeFlow
    override suspend fun goneIds(ids: Set<Int>): Set<Int> = ids.intersect(gone)
    override suspend fun deleteUnused(used: Set<Int>) {
        unusedChecks += used
    }
    override suspend fun loadCatalog(apps: List<AppEntry>): List<WidgetApp> = catalog
    override suspend fun loadPreview(option: WidgetOption, maxWidthPx: Int, maxHeightPx: Int) = WidgetFixtures.previewFor(option)
    override var cells: WidgetCells? = null
    override var slotSizeDp: Pair<Float, Float>? = null
}

/** Records layout and widget calls; the grid always has room. */
class WidgetRecordingActions : RecordingActions() {
    val added = mutableListOf<String>()
    var gridAddResult = true
    /** The grid page each gridAdd asked for (null: the first with room). */
    val gridAddPages = mutableListOf<Int?>()

    override fun gridAdd(ref: String, spanX: Int, spanY: Int, page: Int?): Int? {
        calls += "gridAdd:$ref:${spanX}x$spanY"
        gridAddPages += page
        return if (gridAddResult) page ?: 0 else null
    }
    override fun gridMove(itemId: String, x: Int, y: Int): Boolean {
        calls += "gridMove:$itemId:$x,$y"
        return true
    }
    override fun gridResize(itemId: String, spanX: Int, spanY: Int): Boolean {
        calls += "gridResize:$itemId:${spanX}x$spanY"
        return true
    }
    override fun gridRemove(itemId: String) {
        calls += "gridRemove:$itemId"
    }
    override fun setSlotWidget(appWidgetId: Int?) {
        calls += "setSlotWidget:$appWidgetId"
    }
    override fun widgetAdd(provider: AppWidgetProviderInfo, user: UserHandle, target: WidgetTarget, spanX: Int, spanY: Int) {
        added += "${provider.provider.className}:$target:${spanX}x$spanY"
        calls += "widgetAdd:${provider.provider.className}:$target:${spanX}x$spanY"
    }
    override fun widgetDelete(appWidgetId: Int) {
        calls += "widgetDelete:$appWidgetId"
    }
    override fun widgetReconfigure(appWidgetId: Int) {
        calls += "widgetReconfigure:$appWidgetId"
    }
    override fun openAppInfo(app: AppEntry) {
        calls += "appInfo:${app.label}"
    }
    override fun launch(app: AppEntry, bounds: Rect) {
        launched += app.label
        calls += "launch:${app.label}"
    }
}
