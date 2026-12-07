package com.homebase.launcher.widgets

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.os.UserHandle
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetTarget
import java.text.Collator
import java.text.Normalizer

/** One widget the picker offers: a provider in one user profile. */
@Immutable
data class WidgetOption(
    val info: AppWidgetProviderInfo,
    /** The profile the provider runs in (personal or work). */
    val user: UserHandle,
    val label: String,
    val description: String?,
    val size: WidgetSizeSpec,
) {
    val provider: ComponentName get() = info.provider
    val packageName: String get() = info.provider.packageName

    /** Stable id: "package/.Provider#user". */
    val key: String get() = "${info.provider.flattenToShortString()}#${user.hashCode()}"
}

/** An app with widgets, as the picker lists it. */
@Immutable
data class WidgetApp(
    val packageName: String,
    val user: UserHandle,
    val label: String,
    val icon: ImageBitmap?,
    val widgets: List<WidgetOption>,
) {
    val key: String get() = "$packageName#${user.hashCode()}"
}

/** An app's name and icon, for apps with widgets but no launcher icon. */
data class AppLabel(val label: String, val icon: ImageBitmap?)

/** Listing, grouping and filtering the picker's widgets. Plain functions, so tests can check them. */
object WidgetCatalog {

    /** Whether a provider belongs in the home screen's picker. */
    fun showsInPicker(widgetCategory: Int, widgetFeatures: Int): Boolean =
        widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 &&
            widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0

    /**
     * Groups [options] by app, apps in alphabetical order (by the device's language rules), each
     * app's widgets by name then size. Names and icons come from [apps] (the home screen's apps),
     * else from [fallback] (apps without a launcher icon), else the package name.
     */
    fun group(
        options: List<WidgetOption>,
        apps: List<AppEntry>,
        cells: WidgetCells = WidgetGrid.DefaultCells,
        fallback: (packageName: String, user: UserHandle) -> AppLabel? = { _, _ -> null },
    ): List<WidgetApp> {
        val collator = Collator.getInstance()
        val byApp = apps.groupBy { it.packageName to it.user }
        return options
            .groupBy { it.packageName to it.user }
            .map { (key, widgets) ->
                val (pkg, user) = key
                val entry = byApp[key]?.minByOrNull { it.label }
                val label = entry?.let { AppLabel(it.label, it.icon) } ?: fallback(pkg, user) ?: AppLabel(pkg, null)
                val sorted = widgets.sortedWith { a, b ->
                    val byName = collator.compare(a.label, b.label)
                    if (byName != 0) byName else area(a, cells).compareTo(area(b, cells))
                }
                WidgetApp(pkg, user, label.label, label.icon, sorted)
            }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    private fun area(option: WidgetOption, cells: WidgetCells): Int =
        WidgetSizes.spans(option.size, cells).let { it.spanX * it.spanY }

    /** What a picker request shows: one app's widgets, and only one-row widgets for the slot. */
    fun forRequest(apps: List<WidgetApp>, request: SheetRequest.Widgets, cells: WidgetCells): List<WidgetApp> {
        val scoped = request.packageName?.let { pkg ->
            apps.filter { it.packageName == pkg && (request.user == null || it.user == request.user) }
        } ?: apps
        return forTarget(scoped, request.target, cells)
    }

    /** Leaves out widgets that can't go to [target] (the slot takes one-row widgets only). */
    fun forTarget(apps: List<WidgetApp>, target: WidgetTarget, cells: WidgetCells): List<WidgetApp> = when (target) {
        WidgetTarget.PAGE -> apps
        WidgetTarget.SLOT -> apps.mapNotNull { app ->
            val fitting = app.widgets.filter { WidgetSizes.fitsSlot(WidgetSizes.spans(it.size, cells)) }
            if (fitting.isEmpty()) null else app.copy(widgets = fitting)
        }
    }

    /**
     * Search: apps whose name matches keep all their widgets; otherwise only widgets whose name
     * matches. Case and accents are ignored ("calendario" finds "Calendário").
     */
    fun filter(apps: List<WidgetApp>, query: String): List<WidgetApp> {
        val q = normalize(query.trim())
        if (q.isEmpty()) return apps
        return apps.mapNotNull { app ->
            if (normalize(app.label).contains(q)) {
                app
            } else {
                val matching = app.widgets.filter { normalize(it.label).contains(q) }
                if (matching.isEmpty()) null else app.copy(widgets = matching)
            }
        }
    }

    private val diacritics = Regex("\\p{Mn}+")

    /** Lower case without accents, for matching. */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(diacritics, "").lowercase()
}
