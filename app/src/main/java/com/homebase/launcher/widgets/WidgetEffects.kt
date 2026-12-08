package com.homebase.launcher.widgets

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.homebase.launcher.R
import com.homebase.launcher.data.Refs
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.WidgetTarget

/**
 * Places widgets that finished adding (see [WidgetHost.placements]) on [target]: the first free
 * spot of the widget page, or page 1's slot (replacing the widget there). A widget that no longer
 * fits is freed with One UI's "no more room" message.
 */
@Composable
internal fun WidgetPlacementEffect(host: WidgetHost, model: HomeModel, actions: HomeActions, target: WidgetTarget) {
    val context = LocalContext.current
    val placements by host.placements.collectAsState()
    val currentModel by rememberUpdatedState(model)
    val currentActions by rememberUpdatedState(actions)
    LaunchedEffect(placements, target) {
        placements.filter { it.target == target }.forEach { p ->
            host.placementHandled(p)
            when (target) {
                WidgetTarget.PAGE -> if (!currentActions.gridAdd(Refs.widget(p.appWidgetId), p.spanX, p.spanY)) {
                    currentActions.widgetDelete(p.appWidgetId)
                    Toast.makeText(context, R.string.widgets_no_room, Toast.LENGTH_SHORT).show()
                }
                WidgetTarget.SLOT -> {
                    val old = currentModel.layout.slotWidgetId
                    currentActions.setSlotWidget(p.appWidgetId)
                    if (old != null && old != p.appWidgetId) currentActions.widgetDelete(old)
                }
            }
        }
    }
}

/**
 * Removes widget page items whose widgets the system deleted (their app was uninstalled), and once
 * per process frees widget ids nothing uses (left behind by a crash mid-add). Nothing is freed
 * while part of the saved layout couldn't be read
 * ([com.homebase.launcher.data.HomeLayout.loadFailed]): that part may still use some of them.
 */
@Composable
internal fun WidgetPageCleanupEffect(host: WidgetHost, model: HomeModel, actions: HomeActions) {
    val changes by host.changes.collectAsState()
    val currentActions by rememberUpdatedState(actions)
    val widgets = remember(model.grid) {
        model.grid.mapNotNull { g -> (g.content as? GridContent.Widget)?.let { g.item.id to it.appWidgetId } }
    }
    // Only a model built from the saved layout and the loaded apps (never the empty start-up one).
    val ready = !model.loading && model.layout.initialized
    val canFreeUnused = !model.layout.loadFailed
    val used = remember(model.layout) {
        model.layout.gridItems.mapNotNullTo(HashSet()) { Refs.widgetId(it.ref) } + listOfNotNull(model.layout.slotWidgetId)
    }
    LaunchedEffect(widgets, changes, model.apps, ready) {
        if (!ready) return@LaunchedEffect
        val gone = host.goneIds(widgets.mapTo(HashSet()) { it.second })
        widgets.filter { it.second in gone }.forEach { (itemId, _) -> currentActions.gridRemove(itemId) }
        if (canFreeUnused) host.deleteUnused(used)
    }
}

/** Empties page 1's slot when the system deleted its widget (the app was uninstalled). */
@Composable
internal fun WidgetSlotCleanupEffect(host: WidgetHost, model: HomeModel, actions: HomeActions) {
    val changes by host.changes.collectAsState()
    val currentActions by rememberUpdatedState(actions)
    val id = model.layout.slotWidgetId
    val ready = !model.loading && model.layout.initialized
    LaunchedEffect(id, changes, model.apps, ready) {
        if (!ready || id == null) return@LaunchedEffect
        if (id in host.goneIds(setOf(id))) currentActions.setSlotWidget(null)
    }
}
