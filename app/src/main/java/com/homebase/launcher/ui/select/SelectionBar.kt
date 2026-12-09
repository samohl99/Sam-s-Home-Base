package com.homebase.launcher.ui.select

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.ui.CreatedFolder
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.SelectSurface
import com.homebase.launcher.ui.Selection
import com.homebase.launcher.ui.dnd.DragBarHeight
import com.homebase.launcher.ui.drawer.ProfileTabs
import com.homebase.launcher.ui.popup.AnimatedOverlay
import com.homebase.launcher.ui.popup.OneUiEaseIn
import com.homebase.launcher.ui.popup.OneUiEaseOut
import com.homebase.launcher.ui.popup.PopupColors
import com.homebase.launcher.ui.popup.popupColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What selection mode's bar offers, by surface (see [selectionActions]). */
enum class SelectAction(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    CREATE_FOLDER(R.string.popup_picker_create_folder, R.drawable.ic_select_create_folder),
    REMOVE(R.string.popup_remove, R.drawable.ic_popup_remove),
    ADD_TO_HOME(R.string.popup_add_to_home, R.drawable.ic_popup_add_home),
}

/**
 * The bar's buttons for [surface]: on Home, Create folder and Remove (not while the layout is
 * locked, like the app menu's Remove); on the Apps screen, Create folder and Add to Home. On the
 * Apps screen's Work tab ([workTab]) only Add to Home: the Apps screen's folders are on the
 * Personal tab, so the Work tab makes none (as dropping an app on another there makes none).
 */
fun selectionActions(surface: SelectSurface, model: HomeModel, workTab: Boolean = false): List<SelectAction> = when (surface) {
    SelectSurface.HOME -> listOfNotNull(SelectAction.CREATE_FOLDER, SelectAction.REMOVE.takeUnless { model.settings.lockLayout })
    SelectSurface.APPS -> listOfNotNull(SelectAction.CREATE_FOLDER.takeUnless { workTab }, SelectAction.ADD_TO_HOME)
}

/**
 * The bar's buttons for [selection], on its surface and, on the Apps screen, the tab it started on
 * ([Selection.workTab]): the same however many apps are ticked, none included.
 */
fun selectionActions(selection: Selection, model: HomeModel): List<SelectAction> =
    selectionActions(selection.surface, model, workTab = selection.workTab)

/** Whether [action] can act on [selection] now: a folder needs two different apps, the others one. */
fun SelectAction.isEnabled(selection: Selection): Boolean = when (this) {
    SelectAction.CREATE_FOLDER -> selection.keys.size >= 2
    SelectAction.REMOVE, SelectAction.ADD_TO_HOME -> selection.count > 0
}

/**
 * Selection mode's bar ([HomeUiState.selection]), One UI style: a strip at the top, under the
 * status bar, with how many apps are ticked and what can be done with them. It fades in and out
 * with selection mode; the home pages (or the Apps screen's) shrink below it meanwhile, so it
 * covers no icons. Every action ends selection mode.
 *
 * - Create folder: a new folder of the ticked apps (see [HomeActions.folderCreateFromSelection]),
 *   on the Apps screen or on Home's grid pages, which opens to be named. On Home the pages turn to
 *   the page it went on. With no room, One UI's "no space" message. Not on the Apps screen's Work
 *   tab, whose folders would show on the Personal tab (see [ProfileTabs]).
 * - Remove (Home): each ticked app leaves its ring, dock slot, grid cell or folder, as the app
 *   menu's Remove does; a ring keeps its last app.
 * - Add to Home (Apps screen): each ticked app goes in the first free cell of Home's grid pages.
 */
@Composable
fun SelectionLayer(model: HomeModel, ui: HomeUiState, actions: HomeActions, pagerState: PagerState) {
    val context = LocalContext.current
    // Outlives the bar, which leaves as selection mode ends: turning to a new folder's page takes longer.
    val scope = rememberCoroutineScope()
    val currentModel by rememberUpdatedState(model)
    val folderName = stringResource(R.string.popup_folder_name)
    val noSpace = stringResource(R.string.popup_no_space)

    fun act(selection: Selection, action: SelectAction) {
        // The bar fading out still shows the selection that just ended: its buttons do nothing.
        if (ui.selection !== selection || !action.isEnabled(selection)) return
        // Nor does a button this selection doesn't offer (Create folder on the Work tab).
        if (action !in selectionActions(selection, model)) return
        when (action) {
            SelectAction.CREATE_FOLDER -> {
                val created = createFolder(selection, ui, actions, folderName)
                if (created == null) {
                    Toast.makeText(context, noSpace, Toast.LENGTH_SHORT).show()
                } else if (selection.surface == SelectSurface.HOME && created.gridItemId != null) {
                    showGridItem(scope, pagerState, created.gridItemId) { currentModel }
                }
            }
            SelectAction.REMOVE -> removeSelected(selection, ui, actions, model)
            SelectAction.ADD_TO_HOME -> if (!addToHome(selection, ui, actions)) {
                Toast.makeText(context, noSpace, Toast.LENGTH_SHORT).show()
            }
        }
    }

    AnimatedOverlay(
        target = ui.selection,
        enter = tween(200, easing = OneUiEaseOut),
        exit = tween(150, easing = OneUiEaseIn),
    ) { selection, progress ->
        SelectionBar(
            selection = selection,
            actions = selectionActions(selection, model),
            onAction = { action -> act(selection, action) },
            modifier = Modifier.graphicsLayer { alpha = progress() },
        )
    }
}

/**
 * Create folder: ends selection mode (and closes a folder it was ticking in) and makes the folder
 * where the selection is (the Apps screen, or Home's grid pages), then opens it. Null when there
 * was no room for it.
 */
internal fun createFolder(selection: Selection, ui: HomeUiState, actions: HomeActions, name: String): CreatedFolder? {
    ui.selection = null
    ui.folder = null
    val where = if (selection.surface == SelectSurface.APPS) ItemSource.Drawer else selection.items.first().source
    val created = actions.folderCreateFromSelection(name, selection.keys, where) ?: return null
    val at = created.gridItemId?.let { ItemSource.Grid(it) } ?: ItemSource.Drawer
    ui.folder = FolderRequest(created.folderId, selection.anchor, at)
    return created
}

/**
 * Remove: ends selection mode and takes every ticked app off Home, from wherever it was ticked
 * (the app menu's Remove for each). A ring keeps at least one app, as its menu doesn't offer
 * Remove for its last one. A folder's ticked apps leave it together, so a folder whose apps are
 * all ticked goes with them (one at a time, its last app would take its place instead).
 */
internal fun removeSelected(selection: Selection, ui: HomeUiState, actions: HomeActions, model: HomeModel) {
    ui.selection = null
    val ringLeft = model.pages.associateTo(HashMap()) { it.spec.id to it.apps.size }
    val fromFolders = LinkedHashMap<String, MutableSet<String>>()
    selection.items.forEach { (key, source) ->
        when (source) {
            is ItemSource.Ring -> {
                val left = ringLeft[source.pageId] ?: 0
                if (left > 1) {
                    actions.ringRemove(source.pageId, key)
                    ringLeft[source.pageId] = left - 1
                }
            }
            is ItemSource.Dock -> actions.dockSet(source.slot, null)
            is ItemSource.Grid -> actions.gridRemove(source.itemId)
            is ItemSource.InFolder -> fromFolders.getOrPut(source.folderId) { LinkedHashSet() } += key
            ItemSource.Drawer -> Unit
        }
    }
    fromFolders.forEach { (folderId, keys) -> actions.folderRemoveApps(folderId, keys) }
}

/**
 * Add to Home: ends selection mode and puts each ticked app in the first free cell of Home's grid
 * pages. False when one of them found no room.
 */
internal fun addToHome(selection: Selection, ui: HomeUiState, actions: HomeActions): Boolean {
    ui.selection = null
    var placedAll = true
    selection.keys.forEach { key -> if (actions.gridAdd(key) == null) placedAll = false }
    return placedAll
}

/** Turns the home pages to the grid page holding item [gridItemId], once the model and the pager have it. */
private fun showGridItem(scope: CoroutineScope, pagerState: PagerState, gridItemId: String, model: () -> HomeModel) {
    scope.launch {
        val page = withTimeoutOrNull(SHOW_PAGE_WAIT_MILLIS) {
            snapshotFlow { model().layout.gridItems.firstOrNull { it.id == gridItemId }?.page }.filterNotNull().first()
        } ?: return@launch
        val target = HomePages.pagerPageOf(page)
        withTimeoutOrNull(SHOW_PAGE_WAIT_MILLIS) { snapshotFlow { pagerState.pageCount }.first { it > target } } ?: return@launch
        if (pagerState.currentPage != target) pagerState.animateScrollToPage(target)
    }
}

/** How long to wait for a new folder's grid page to show up. */
private const val SHOW_PAGE_WAIT_MILLIS = 3_000L

/**
 * The bar: under the status bar, as high as drag and drop's (the pages make the same room for
 * it), near-opaque and light or dark with the system theme so nothing shows through. The count
 * on the left ("2 selected", read out by TalkBack as it changes), the buttons on the right.
 */
@Composable
internal fun SelectionBar(
    selection: Selection,
    actions: List<SelectAction>,
    onAction: (SelectAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = popupColors()
    val count = selection.count
    val title = if (count == 0) {
        stringResource(R.string.popup_picker_select)
    } else {
        pluralStringResource(R.plurals.popup_picker_selected, count, count)
    }
    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .height(DragBarHeight)
            .background(colors.sheet.copy(alpha = StripAlpha))
            // Touches on the bar never reach the home pages under it.
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(start = 20.dp, end = 8.dp),
        ) {
            BasicText(
                text = title,
                style = TextStyle(color = colors.text, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = 18.sp, stepSize = 0.5.sp),
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            actions.forEach { action ->
                ActionButton(action, enabled = action.isEnabled(selection), colors = colors) { onAction(action) }
            }
        }
    }
}

/** A button of the bar: its icon over its name, like the app menu's buttons; dimmed while it can't act. */
@Composable
private fun ActionButton(action: SelectAction, enabled: Boolean, colors: PopupColors, onClick: () -> Unit) {
    val alpha = if (enabled) 1f else DisabledAlpha
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .width(ButtonWidth)
            .fillMaxHeight()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp),
    ) {
        Icon(
            painterResource(action.icon),
            contentDescription = null,
            tint = colors.icon.copy(alpha = alpha),
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(3.dp))
        BasicText(
            text = stringResource(action.label),
            style = TextStyle(color = colors.text.copy(alpha = alpha), fontSize = 12.sp, lineHeight = 1.2.em, textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
        )
    }
}

private val ButtonWidth = 92.dp
private const val DisabledAlpha = 0.38f
private const val StripAlpha = 0.96f
