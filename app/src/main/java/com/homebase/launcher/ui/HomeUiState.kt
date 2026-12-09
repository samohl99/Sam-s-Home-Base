package com.homebase.launcher.ui

import android.os.UserHandle
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.dnd.DragController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Where an app (or folder) that was long-pressed or opened lives. */
sealed interface ItemSource {
    data class Ring(val pageId: Int) : ItemSource
    data class Dock(val slot: Int) : ItemSource
    data object Drawer : ItemSource
    data class Grid(val itemId: String) : ItemSource
    data class InFolder(val folderId: String) : ItemSource
}

/** The long-press menu of an app. [anchor] is the icon's bounds in window coordinates. */
@Immutable
data class AppPopupRequest(val app: AppEntry, val anchor: Rect, val source: ItemSource)

/** An open folder. [anchor] is the folder icon's bounds in window coordinates. */
@Immutable
data class FolderRequest(val folderId: String, val anchor: Rect, val source: ItemSource)

/** The long-press menu of a widget; [itemId] is null for the widget in page 1's slot. */
@Immutable
data class WidgetMenuRequest(val itemId: String?, val appWidgetId: Int, val anchor: Rect)

/** Where a new widget goes. */
enum class WidgetTarget { SLOT, PAGE }

/** Why an app is being picked. */
sealed interface PickPurpose {
    data class RingReplace(val pageId: Int, val oldKey: String) : PickPurpose
    data class RingAdd(val pageId: Int, val afterKey: String?) : PickPurpose
    data class DockSlot(val slot: Int) : PickPurpose
    data class FolderAdd(val folderId: String) : PickPurpose
}

/** Full-screen or bottom sheets. */
sealed interface SheetRequest {
    data class PickApp(val purpose: PickPurpose) : SheetRequest

    /**
     * The widget picker; with [packageName] it shows only that app's widgets (from its long-press
     * menu). [gridPage] is the grid page showing when it was opened (0 is home page 3; null on a
     * ring page): a widget added for [WidgetTarget.PAGE] goes there when it has room.
     */
    data class Widgets(
        val target: WidgetTarget = WidgetTarget.PAGE,
        val packageName: String? = null,
        val user: UserHandle? = null,
        val gridPage: Int? = null,
    ) : SheetRequest
}

/** Where "Select" put the icons into selection mode: the home screen or the Apps screen. */
enum class SelectSurface { HOME, APPS }

/** An app ticked in selection mode: [key] where it is ([source]); Home can show an app in several places. */
@Immutable
data class SelectedItem(val key: String, val source: ItemSource)

/**
 * One UI's in-place selection mode, started by "Select" in an app's menu: the apps on [surface]
 * (and in a folder opened there) get check circles where they are, a tap ticks or unticks one
 * instead of opening it, and the selection bar at the top acts on the ticked ones. [first] (the
 * app whose menu it was) starts ticked; [anchor] is its icon's bounds in window coordinates, where
 * a folder made from the selection opens from. [workTab]: it started on the Apps screen's Work
 * tab, where it stays (the tabs can't be switched while selecting), whatever is ticked meanwhile.
 */
@Stable
class Selection(
    val surface: SelectSurface,
    first: SelectedItem,
    val anchor: Rect = Rect.Zero,
    val workTab: Boolean = false,
) {
    private val picked = mutableStateListOf(first)

    /** The ticked apps, in the order they were ticked. */
    val items: List<SelectedItem> get() = picked

    val count: Int get() = picked.size

    /** The different apps ticked (an app ticked in two places counts once). */
    val keys: List<String> get() = picked.map { it.key }.distinct()

    fun isSelected(key: String, source: ItemSource): Boolean = SelectedItem(key, source) in picked

    /** Ticks [key] at [source], or unticks it when it was ticked. */
    fun toggle(key: String, source: ItemSource) {
        val item = SelectedItem(key, source)
        if (!picked.remove(item)) picked += item
    }
}

/**
 * What is open on top of the home pages: the app drawer, edit mode, menus, folders and sheets.
 * Lives as long as the home screen; not saved (a launcher reopens on its plain home pages).
 */
@Stable
class HomeUiState {
    val drawer = DrawerTransition()

    /** Drag and drop of apps, folders and widgets (see [DragController]). */
    val dnd = DragController(this)

    private var editModeState by mutableStateOf(false)

    /** One UI's edit mode (pages shrunk, the Wallpaper / Themes / Widgets / Settings buttons). */
    var editMode: Boolean
        get() = editModeState
        set(value) {
            editModeState = value
            // Pages added with "+" are kept only while editing; one something was put on stays.
            if (!value) minGridPages = 0
        }

    /**
     * Grid pages to show at least: "+" in edit mode adds an empty page after the last one. Reset
     * when edit mode ends; a page that got something on it is saved by then (see
     * [com.homebase.launcher.HomePages.gridPages]).
     */
    var minGridPages by mutableIntStateOf(0)

    /**
     * The grid page the widget being added should go on ([SheetRequest.Widgets.gridPage]), kept
     * while it's bound and set up (system dialogs, its setup screen) until it's placed.
     */
    var pendingWidgetPage: Int? = null
    var popup by mutableStateOf<AppPopupRequest?>(null)
    var widgetMenu by mutableStateOf<WidgetMenuRequest?>(null)
    var folder by mutableStateOf<FolderRequest?>(null)
    var sheet by mutableStateOf<SheetRequest?>(null)

    /** Selection mode ("Select" in an app's menu), or null. Back and Home leave it. */
    var selection by mutableStateOf<Selection?>(null)

    /**
     * Starts selection mode on [surface] with [key] at [source] ticked (see [Selection]), on the
     * Apps screen's Work tab when [workTab]. Edit mode ends: selecting happens on the full-size pages.
     */
    fun startSelection(surface: SelectSurface, key: String, source: ItemSource, anchor: Rect = Rect.Zero, workTab: Boolean = false) {
        editMode = false
        selection = Selection(surface, SelectedItem(key, source), anchor, workTab)
    }

    /** A menu, folder or sheet is open. */
    val hasOverlay: Boolean get() = popup != null || widgetMenu != null || folder != null || sheet != null

    /**
     * Only the home pages are showing, nothing is being dragged and nothing is being selected, so
     * home gestures (swipe up/down, long press, pinch) are live.
     */
    val isHomeIdle: Boolean get() = !hasOverlay && !drawer.isVisible && !dnd.isActive && selection == null

    /**
     * Selection mode is on for the home pages and nothing covers them: the pages still turn (from
     * the dock and dots too), but nothing else of the home screen's own gestures works.
     */
    val isSelectingHome: Boolean
        get() = selection?.surface == SelectSurface.HOME && !hasOverlay && !drawer.isVisible && !dnd.isActive

    /** Closes the top-most open thing (back button). Returns false when nothing was open. */
    fun closeTop(scope: CoroutineScope): Boolean {
        when {
            dnd.isActive -> dnd.cancel()
            sheet != null -> sheet = null
            popup != null -> popup = null
            widgetMenu != null -> widgetMenu = null
            folder != null -> folder = null
            selection != null -> selection = null
            drawer.isOpen -> drawer.close(scope)
            editMode -> editMode = false
            else -> return false
        }
        return true
    }

    /** Closes everything (home button). Returns false when nothing was open. */
    fun closeAll(scope: CoroutineScope): Boolean {
        val anything = hasOverlay || drawer.isVisible || editMode || dnd.isActive || selection != null
        dnd.cancel()
        selection = null
        sheet = null
        popup = null
        widgetMenu = null
        folder = null
        editMode = false
        if (drawer.isVisible) drawer.close(scope)
        return anything
    }
}

/**
 * The app drawer's open fraction: 0 = closed, 1 = fully open. Follows the finger while you swipe,
 * then settles open or closed.
 */
@Stable
class DrawerTransition {
    var progress by mutableFloatStateOf(0f)
        private set

    /** True while open or opening (where it is heading). */
    var isOpen by mutableStateOf(false)
        private set

    var isDragging by mutableStateOf(false)
        private set

    val isVisible: Boolean get() = isOpen || progress > 0f

    private var job: Job? = null

    /** Moves the drawer by [delta] (fraction of the full travel; positive opens). */
    fun dragBy(delta: Float) {
        stop()
        isDragging = true
        progress = (progress + delta).coerceIn(0f, 1f)
    }

    /** Ends a drag; [velocity] is in fractions per second, positive = opening. */
    fun release(scope: CoroutineScope, velocity: Float) {
        isDragging = false
        val open = when {
            velocity > FLING_VELOCITY -> true
            velocity < -FLING_VELOCITY -> false
            else -> progress > 0.5f
        }
        animateTo(scope, if (open) 1f else 0f, velocity)
    }

    fun open(scope: CoroutineScope) = animateTo(scope, 1f, 0f)

    fun close(scope: CoroutineScope) = animateTo(scope, 0f, 0f)

    fun snapClosed() {
        stop()
        isDragging = false
        isOpen = false
        progress = 0f
    }

    private fun stop() {
        job?.cancel()
        job = null
    }

    private fun animateTo(scope: CoroutineScope, target: Float, velocity: Float) {
        stop()
        isOpen = target == 1f
        if (progress == target) return
        job = scope.launch {
            animate(progress, target, velocity, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                progress = value
            }
        }
    }

    companion object {
        /** Faster than this (fractions per second) opens or closes regardless of how far you swiped. */
        const val FLING_VELOCITY = 1.5f
    }
}
