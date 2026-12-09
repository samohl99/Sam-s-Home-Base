package com.homebase.launcher.ui

import android.appwidget.AppWidgetProviderInfo
import android.content.pm.ShortcutInfo
import android.os.UserHandle
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import com.homebase.launcher.RingPageUi
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.PinnedShortcut
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.MoveResult

/** A folder with its installed apps resolved, in folder order. */
@Immutable
data class FolderUi(val folder: Folder, val apps: List<AppEntry>) {
    val id: String get() = folder.id
}

/** One cell of the apps screen. */
@Immutable
sealed interface DrawerItem {
    /** App key or folder id. */
    val id: String
    val label: String

    @Immutable
    data class App(val app: AppEntry) : DrawerItem {
        override val id: String get() = app.key
        override val label: String get() = app.label
    }

    @Immutable
    data class FolderItem(val folder: FolderUi) : DrawerItem {
        override val id: String get() = folder.id
        override val label: String get() = folder.folder.name
    }
}

/** What a widget page grid item shows. */
@Immutable
sealed interface GridContent {
    data class App(val app: AppEntry) : GridContent
    data class FolderContent(val folder: FolderUi) : GridContent
    data class Widget(val appWidgetId: Int) : GridContent

    /**
     * A shortcut another app pinned ("Add to Home screen"). [app] is the app it belongs to, when
     * installed: its icon badges the shortcut, and while it's paused the shortcut is grey too.
     */
    data class Shortcut(val shortcut: PinnedShortcut, val app: AppEntry?) : GridContent {
        /** Drawn grey: the app turned it off, or the app is paused. */
        val greyed: Boolean get() = !shortcut.enabled || app?.paused == true
    }
}

@Immutable
data class GridItemUi(val item: GridItem, val content: GridContent)

/** A folder just made: its id, and its widget page item ([gridItemId]; null in the Apps screen). */
@Immutable
data class CreatedFolder(val folderId: String, val gridItemId: String?)

/**
 * Everything the home screen shows, built by HomeViewModel (and by hand in tests).
 * Composables read this and call [HomeActions]; they never touch stores directly.
 */
@Immutable
data class HomeModel(
    val pages: List<RingPageUi> = emptyList(),
    /** Dock apps by slot; null = empty slot. */
    val dock: List<AppEntry?> = List(HomeLayout.DOCK_SLOTS) { null },
    /** Every launchable app, alphabetical (hidden apps included, for settings and pickers). */
    val apps: List<AppEntry> = emptyList(),
    /** The apps screen in display order: hidden apps and apps inside drawer folders left out. */
    val drawer: List<DrawerItem> = emptyList(),
    /** Every folder by id, with installed apps resolved. */
    val folders: Map<String, FolderUi> = emptyMap(),
    /**
     * The grid pages' items with their content resolved (hidden and missing apps, and shortcuts
     * that aren't pinned, left out).
     */
    val grid: List<GridItemUi> = emptyList(),
    val layout: HomeLayout = HomeLayout(),
    val settings: HomeSettings = HomeSettings(),
    /** Notification counts by [AppEntry.badgeKey]. */
    val badges: Map<String, Int> = emptyMap(),
    /** Apps are still loading. */
    val loading: Boolean = false,
) {
    val drawerSort: DrawerSort get() = layout.drawerSort

    /** Badge count to show on [app]'s icon (0 when badges are off). */
    fun badgeFor(app: AppEntry): Int =
        if (settings.badgeStyle == BadgeStyle.OFF) 0 else badges[app.badgeKey] ?: 0

    /** Sum of badges of a folder's apps. */
    fun badgeFor(folder: FolderUi): Int = folder.apps.sumOf { badgeFor(it) }

    fun app(key: String): AppEntry? = apps.firstOrNull { it.key == key }
}

/**
 * Everything the home screen can ask for. Every method has a do-nothing default so tests can
 * fake only what they check. The app's implementation is HomeViewModel + AppActions
 * (see HomeScreen).
 */
interface HomeActions {
    // ---- Apps ----
    fun launch(app: AppEntry, bounds: Rect) {}
    fun openAppInfo(app: AppEntry) {}
    fun uninstall(app: AppEntry) {}
    /** Hides or shows an app on the home and apps screens. */
    fun setHidden(key: String, hidden: Boolean) {}

    // ---- App shortcuts (long-press menu) ----
    /** The app's shortcuts, manifest and dynamic, sorted by rank. Empty unless Home Base is the default home. */
    fun shortcutsFor(app: AppEntry): List<ShortcutInfo> = emptyList()
    fun startShortcut(shortcut: ShortcutInfo, bounds: Rect) {}

    // ---- Shortcuts other apps pinned to the grid pages ----
    /** Opens a pinned shortcut, zooming out of its icon at [bounds]. */
    fun startPinnedShortcut(shortcut: PinnedShortcut, bounds: Rect) {}

    // ---- Rings (pages 1 and 2) ----
    fun ringFrontChanged(pageId: Int, key: String) {}
    fun ringReplace(pageId: Int, oldKey: String, newKey: String) {}
    /** Adds [newKey] after [afterKey] (or at the end). Ignored when the ring is full. */
    fun ringAdd(pageId: Int, afterKey: String?, newKey: String) {}
    fun ringRemove(pageId: Int, key: String) {}

    // ---- Dock ----
    fun dockSet(slot: Int, key: String?) {}

    // ---- Grid pages (page 3 on) and page 1's widget slot ----
    /**
     * Places [ref] on grid page [page] when it has room there, else in the first free spot of the
     * grid pages, on a new page when they're all full (like One UI). Returns the grid page it went
     * on (0 is the first, home page 3), or null when nothing was placed.
     */
    fun gridAdd(ref: String, spanX: Int = 1, spanY: Int = 1, page: Int? = null): Int? = null
    fun gridMove(itemId: String, x: Int, y: Int): Boolean = false
    fun gridResize(itemId: String, spanX: Int, spanY: Int): Boolean = false
    /** Takes an item off its grid page; a page it leaves empty goes, the pages after it moving down one. */
    fun gridRemove(itemId: String) {}
    /**
     * Takes grid page [gridPage] (0 is the first, home page 3) away with everything on it, the
     * pages after it moving down one (One UI's "Remove page" in edit mode). Its widgets are freed
     * and its home screen folders deleted. Does nothing while the home screen layout is locked.
     */
    fun removeGridPage(gridPage: Int) {}
    fun setSlotWidget(appWidgetId: Int?) {}

    // ---- Folders ----
    /**
     * Creates a folder and places it in the apps screen ([inDrawer]) or on the grid pages. Returns
     * its id, or "" when nothing could be made.
     */
    fun folderCreate(name: String, keys: List<String>, inDrawer: Boolean): String = ""
    /**
     * "Select > Create folder" from the menu of an app at [source]: the folder goes to the Apps
     * screen when [source] is the Apps screen or one of its folders, else to the grid pages, and
     * the apps leave that screen's other folders (ring and dock apps stay where they are). Null
     * when nothing could be made.
     */
    fun folderCreateFromSelection(name: String, keys: List<String>, source: ItemSource): CreatedFolder? = null
    fun folderRename(folderId: String, name: String) {}
    fun folderSetColor(folderId: String, color: Int) {}
    fun folderAdd(folderId: String, keys: List<String>) {}
    /** Takes an app out of a folder; a folder left with one app is dissolved (like One UI). */
    fun folderRemove(folderId: String, key: String) {}
    /**
     * Takes [keys] out of folder [folderId] at once (selection mode's Remove): a folder left with
     * one app is dissolved, one left with none goes.
     */
    fun folderRemoveApps(folderId: String, keys: Set<String>) {}
    fun folderDelete(folderId: String) {}

    // ---- Apps screen ----
    fun drawerSetSort(sort: DrawerSort) {}
    /** Moves an app or folder to [toIndex] in the custom order. */
    fun drawerMove(ref: String, toIndex: Int) {}

    // ---- Apps screen extras (owned by ui/drawer) ----
    /**
     * "Clean up pages" in the apps screen's menu: closes the gaps in the custom order, so every
     * page is filled before the next one starts.
     */
    fun drawerCleanUpPages() {}
    /** Opens the app store's search for [query] (the apps screen's search found no app). */
    fun drawerSearchStore(query: String) {}
    /**
     * Pauses ([paused]) or resumes the apps of the work profile [user] (the Apps screen's Work
     * tab). The apps list follows once the system has done it ([AppEntry.profilePaused]).
     */
    fun setWorkAppsPaused(user: UserHandle, paused: Boolean) {}

    // ---- Long-press menu and folder extras (owned by ui/popup, ui/folder) ----
    /** [shortcut]'s icon as a [sizePx] square bitmap, or null. Blocking (binder call): call it off the main thread. */
    fun shortcutIcon(shortcut: ShortcutInfo, sizePx: Int): androidx.compose.ui.graphics.ImageBitmap? = null
    /** Whether [app]'s package has home screen widgets (the menu's "Widgets" button). Blocking: call it off the main thread. */
    fun hasWidgets(app: AppEntry): Boolean = false
    /** Whether [app] can be uninstalled: not preinstalled, or an updated system app. Blocking: call it off the main thread. */
    fun canUninstall(app: AppEntry): Boolean = false

    // ---- Widget extras (owned by widgets/) ----
    /**
     * Adds [provider]'s widget (running in [user]'s profile) to the grid pages or page 1's slot at
     * [spanX] x [spanY] cells: binds it (asking the user once), runs its setup screen if it has one,
     * and once that's done the grid pages or slot place it.
     */
    fun widgetAdd(provider: AppWidgetProviderInfo, user: UserHandle, target: WidgetTarget, spanX: Int, spanY: Int) {}
    /** Frees a widget's id in the widget host, once the widget is off the home screen. */
    fun widgetDelete(appWidgetId: Int) {}
    /** Opens a reconfigurable widget's own settings screen. */
    fun widgetReconfigure(appWidgetId: Int) {}

    // ---- Drag and drop (owned by ui/dnd) ----
    /**
     * Moves [ref] (an app key, folder id or widget ref) from [from] to [to] in one step, saved so
     * it's never lost or doubled. Apps from the Apps screen (or its folders) are added, not moved.
     */
    fun moveItem(ref: String, from: ItemSource, to: DropSpot): MoveResult = MoveResult.REFUSED

    // ---- Settings and system ----
    fun expandNotifications() {}
    fun openHomeSettings() {}
    fun openWallpaperPicker() {}
    fun openThemes() {}
}
