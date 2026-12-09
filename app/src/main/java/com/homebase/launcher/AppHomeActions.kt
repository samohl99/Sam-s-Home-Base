package com.homebase.launcher

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.UserHandle
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.viewModelScope
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.PinnedShortcut
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.WidgetTarget
import com.homebase.launcher.widgets.WidgetHostManager
import com.homebase.launcher.widgets.findActivity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The app's [HomeActions]: layout changes go to [HomeViewModel], the rest to the system. */
class AppHomeActions(
    private val viewModel: HomeViewModel,
    private val context: Context,
    private val view: View,
    /** Where system calls that may take long run (pausing work apps); tests run them when they choose. */
    private val background: CoroutineDispatcher = Dispatchers.IO,
) : HomeActions {

    // ---- Apps ----
    override fun launch(app: AppEntry, bounds: Rect) = AppActions.launch(context, view, app, bounds)
    override fun openAppInfo(app: AppEntry) = AppActions.openAppInfo(context, app)
    override fun uninstall(app: AppEntry) = AppActions.uninstall(context, app)
    override fun setHidden(key: String, hidden: Boolean) = viewModel.setHidden(key, hidden)

    // ---- Rings ----
    override fun ringFrontChanged(pageId: Int, key: String) = viewModel.onFrontChanged(pageId, key)
    override fun ringReplace(pageId: Int, oldKey: String, newKey: String) = viewModel.ringReplace(pageId, oldKey, newKey)
    override fun ringAdd(pageId: Int, afterKey: String?, newKey: String) = viewModel.ringAdd(pageId, afterKey, newKey)
    override fun ringRemove(pageId: Int, key: String) = viewModel.ringRemove(pageId, key)

    // ---- Dock ----
    override fun dockSet(slot: Int, key: String?) = viewModel.dockSet(slot, key)

    // ---- Widget page and slot ----
    override fun gridAdd(ref: String, spanX: Int, spanY: Int, page: Int?) = viewModel.gridAdd(ref, spanX, spanY, page)
    override fun gridMove(itemId: String, x: Int, y: Int) = viewModel.gridMove(itemId, x, y)
    override fun gridResize(itemId: String, spanX: Int, spanY: Int) = viewModel.gridResize(itemId, spanX, spanY)
    override fun gridRemove(itemId: String) = viewModel.gridRemove(itemId)
    override fun removeGridPage(gridPage: Int) {
        // Its widgets' ids are freed once the layout without them is saved.
        viewModel.removeGridPage(gridPage).forEach(widgets::deleteWidgetId)
    }
    override fun setSlotWidget(appWidgetId: Int?) = viewModel.setSlotWidget(appWidgetId)

    // ---- Folders ----
    override fun folderCreate(name: String, keys: List<String>, inDrawer: Boolean) = viewModel.folderCreate(name, keys, inDrawer)
    override fun folderCreateFromSelection(name: String, keys: List<String>, source: ItemSource) =
        viewModel.folderCreateFromSelection(name, keys, source)
    override fun folderRename(folderId: String, name: String) = viewModel.folderRename(folderId, name)
    override fun folderSetColor(folderId: String, color: Int) = viewModel.folderSetColor(folderId, color)
    override fun folderAdd(folderId: String, keys: List<String>) = viewModel.folderAdd(folderId, keys)
    override fun folderRemove(folderId: String, key: String) = viewModel.folderRemove(folderId, key)
    override fun folderRemoveApps(folderId: String, keys: Set<String>) = viewModel.folderRemoveApps(folderId, keys)
    override fun folderDelete(folderId: String) = viewModel.folderDelete(folderId)

    // ---- Apps screen ----
    override fun drawerSetSort(sort: DrawerSort) = viewModel.drawerSetSort(sort)
    override fun drawerMove(ref: String, toIndex: Int) = viewModel.drawerMove(ref, toIndex)

    // ---- App shortcuts and long-press menu (owned by ui/popup) ----
    private val shortcutRepo by lazy { com.homebase.launcher.data.ShortcutRepository(context) }

    override fun shortcutsFor(app: AppEntry) = shortcutRepo.shortcutsFor(app.component, app.user)

    override fun startShortcut(shortcut: android.content.pm.ShortcutInfo, bounds: Rect) {
        val options = if (bounds.isEmpty) {
            null
        } else {
            android.app.ActivityOptions.makeScaleUpAnimation(
                view,
                bounds.left.toInt(),
                bounds.top.toInt(),
                bounds.width.toInt(),
                bounds.height.toInt(),
            ).toBundle()
        }
        val source = android.graphics.Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
        if (!shortcutRepo.start(shortcut, source.takeUnless { bounds.isEmpty }, options)) {
            val label = shortcut.shortLabel ?: shortcut.longLabel ?: ""
            android.widget.Toast.makeText(context, context.getString(R.string.cant_open_app, label), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // ---- Shortcuts other apps pinned to the grid pages ----
    override fun startPinnedShortcut(shortcut: PinnedShortcut, bounds: Rect) {
        val options = if (bounds.isEmpty) {
            null
        } else {
            android.app.ActivityOptions.makeScaleUpAnimation(
                view,
                bounds.left.toInt(),
                bounds.top.toInt(),
                bounds.width.toInt(),
                bounds.height.toInt(),
            ).toBundle()
        }
        val source = android.graphics.Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
        if (!shortcutRepo.startPinned(shortcut, source.takeUnless { bounds.isEmpty }, options)) {
            android.widget.Toast.makeText(context, context.getString(R.string.cant_open_app, shortcut.label), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun shortcutIcon(shortcut: android.content.pm.ShortcutInfo, sizePx: Int) = shortcutRepo.iconFor(shortcut, sizePx)
    override fun hasWidgets(app: AppEntry) = shortcutRepo.hasWidgets(app.packageName, app.user)
    override fun canUninstall(app: AppEntry) = shortcutRepo.canUninstall(app.packageName, app.user)

    // ---- Widgets (owned by widgets/) ----
    private val widgets get() = WidgetHostManager.getInstance(context)
    override fun widgetAdd(provider: AppWidgetProviderInfo, user: UserHandle, target: WidgetTarget, spanX: Int, spanY: Int) {
        context.findActivity()?.let { widgets.startAdd(it, provider, user, target, spanX, spanY) }
    }
    override fun widgetDelete(appWidgetId: Int) = widgets.deleteWidgetId(appWidgetId)
    override fun widgetReconfigure(appWidgetId: Int) {
        context.findActivity()?.let { widgets.startReconfigure(it, appWidgetId) }
    }

    // ---- Apps screen extras (owned by ui/drawer) ----
    override fun drawerCleanUpPages() {
        // The custom order is a gap-free list, so its pages are always full: cleaning up only
        // saves the order as shown as the custom order. Moving the first item to the front does
        // that, and entries that don't show now (hidden apps, folders of hidden apps) keep their
        // places for when they come back.
        viewModel.model.value.drawer.firstOrNull()?.let { viewModel.drawerMove(it.id, 0) }
    }
    override fun drawerSearchStore(query: String) =
        com.homebase.launcher.ui.drawer.DrawerIntents.searchStore(context, query)
    override fun setWorkAppsPaused(user: UserHandle, paused: Boolean) {
        // The system stops or starts the work profile before this call returns: never on the main
        // thread (Launcher3 asks on a helper thread too). The Apps screen follows the broadcasts.
        viewModel.viewModelScope.launch(background) { SystemActions.setWorkAppsPaused(context, user, paused) }
    }

    // ---- Drag and drop (owned by ui/dnd) ----
    override fun moveItem(ref: String, from: com.homebase.launcher.ui.ItemSource, to: com.homebase.launcher.ui.dnd.DropSpot) =
        viewModel.moveItem(ref, from, to)

    // ---- Settings and system ----
    override fun expandNotifications() {
        SystemActions.expandNotifications(context)
    }
    override fun openHomeSettings() = SystemActions.openHomeSettings(context)
    override fun openWallpaperPicker() = SystemActions.openWallpaperPicker(context)
    override fun openThemes() = SystemActions.openThemes(context)
}
