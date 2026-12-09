package com.homebase.launcher.ui.dnd

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.Refs
import com.homebase.launcher.ui.FolderUi
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.ItemSource

/** Where a dragged item is dropped: what [com.homebase.launcher.ui.HomeActions.moveItem] gets. */
@Immutable
sealed interface DropSpot {
    /**
     * On ring page [pageId], at [index] among the ring's other apps (the ring is a circle, so 0
     * and the number of other apps are the same place).
     */
    data class Ring(val pageId: Int, val index: Int) : DropSpot

    data class Dock(val slot: Int) : DropSpot

    /**
     * On grid page [page] (0 is the first, home page 3) with the item's top-left corner at cell
     * ([x], [y]). An app dropped onto another app makes a folder of the two; onto a folder it joins
     * the folder. A page after the last one makes a new page.
     */
    data class Cell(val x: Int, val y: Int, val page: Int = 0) : DropSpot

    /** Off the home screen (the "Remove" target at the top). */
    data object Remove : DropSpot

    /**
     * Inside open folder [folderId], at [index] among the apps it shows (0 is the first; the
     * dragged app counts once, where it ends up). Only an app of that same folder goes here: it
     * changes places, the apps in between shifting along (One UI's rearranging in a folder).
     */
    data class FolderPos(val folderId: String, val index: Int) : DropSpot
}

/** How a move went. */
enum class MoveResult {
    MOVED,

    /** The target is full (a ring with its maximum of apps). Nothing changed. */
    NO_ROOM,

    /** The target can't take the item, or the item isn't where it was. Nothing changed. */
    REFUSED,
}

/** Something picked up on the home screen or the Apps screen. */
@Immutable
sealed interface DragItem {
    /** Its ref in the layout: an app key, a folder id or a widget ref (see [Refs]). */
    val ref: String

    data class App(val app: AppEntry) : DragItem {
        override val ref: String get() = app.key
    }

    data class Folder(val folder: FolderUi) : DragItem {
        override val ref: String get() = folder.id
    }

    /** A widget of [spanX] x [spanY] cells; [preview] is a picture of it taken when it was picked up. */
    data class Widget(val appWidgetId: Int, val spanX: Int, val spanY: Int, val preview: ImageBitmap?) : DragItem {
        override val ref: String get() = Refs.widget(appWidgetId)
    }

    /**
     * A shortcut another app pinned, as its grid cell shows it ([content]). It moves between grid
     * cells and to Remove only: rings, the dock and folders hold apps.
     */
    data class Shortcut(val content: GridContent.Shortcut) : DragItem {
        override val ref: String get() = content.shortcut.ref
    }
}

/** A drag in progress. */
@Immutable
class DragSession(
    val item: DragItem,
    val source: ItemSource,
    /** The item's icon (or the widget) in window px when it was picked up: where it flies back to. */
    val origin: Rect,
    /** Where the finger holds it, as a fraction of its size (0..1 on each axis). */
    val grab: Offset,
    /** The home page it came from; null for the dock and the Apps screen. */
    val sourcePage: Int?,
    /** It's added, not moved: it came from the Apps screen or one of its folders. */
    val isCopy: Boolean,
    /**
     * Where it flies back to when it can't be dropped or the touch is cancelled: the folder icon
     * for an app from a folder that has closed meanwhile (while the folder is still open, the app
     * goes back into its own cell there).
     */
    val returnTo: Rect = origin,
) {
    val app: AppEntry? get() = (item as? DragItem.App)?.app
}

/** What dropping at the finger would do now. */
@Immutable
sealed interface Hover {
    /** Moves the item to [spot]. [merge]: onto an app (new folder) or into a folder. */
    data class Drop(val spot: DropSpot, val merge: Boolean = false) : Hover

    /** Can't go here: dropping shows [message] (if any) and the item flies back. */
    data class Refuse(@param:StringRes val message: Int?) : Hover

    /** The "Uninstall" target: asks the system to uninstall the app, which flies back meanwhile. */
    data object Uninstall : Hover

    /** The Apps screen's "Add to Home" target: holding the app there takes it to the home screen. */
    data object AddToHome : Hover
}
