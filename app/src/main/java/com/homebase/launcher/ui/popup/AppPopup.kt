package com.homebase.launcher.ui.popup

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.PickPurpose
import com.homebase.launcher.ui.SheetRequest
import kotlin.math.roundToInt

/**
 * The long-press menu of an app, anchored to its icon.
 *
 * Placeholder: a plain menu until the One UI version is built.
 */
@Composable
fun AppPopup(request: AppPopupRequest, model: HomeModel, ui: HomeUiState, actions: HomeActions) {
    val density = LocalDensity.current
    val anchor = request.anchor
    val app = request.app
    fun dismiss() {
        ui.popup = null
    }
    Box(
        Modifier
            .offset { IntOffset(anchor.left.roundToInt(), anchor.top.roundToInt()) }
            .size(with(density) { anchor.width.toDp() }, with(density) { anchor.height.toDp() }),
    ) {
        DropdownMenu(expanded = true, onDismissRequest = ::dismiss) {
            Text(app.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            MenuItem(R.string.menu_app_info) { dismiss(); actions.openAppInfo(app) }
            when (val source = request.source) {
                is ItemSource.Ring -> {
                    val page = model.pages.firstOrNull { it.spec.id == source.pageId }
                    val max = HomePages.rings.firstOrNull { it.id == source.pageId }?.maxApps ?: 0
                    MenuItem(R.string.menu_replace) { dismiss(); ui.sheet = SheetRequest.PickApp(PickPurpose.RingReplace(source.pageId, app.key)) }
                    if ((page?.apps?.size ?: 0) < max) {
                        MenuItem(R.string.menu_add_next) { dismiss(); ui.sheet = SheetRequest.PickApp(PickPurpose.RingAdd(source.pageId, app.key)) }
                    }
                    if ((page?.apps?.size ?: 0) > 1 && !model.settings.lockLayout) {
                        MenuItem(R.string.menu_remove) { dismiss(); actions.ringRemove(source.pageId, app.key) }
                    }
                }
                is ItemSource.Dock -> {
                    MenuItem(R.string.menu_replace) { dismiss(); ui.sheet = SheetRequest.PickApp(PickPurpose.DockSlot(source.slot)) }
                    if (!model.settings.lockLayout) MenuItem(R.string.menu_remove) { dismiss(); actions.dockSet(source.slot, null) }
                }
                is ItemSource.Grid -> if (!model.settings.lockLayout) MenuItem(R.string.menu_remove) { dismiss(); actions.gridRemove(source.itemId) }
                is ItemSource.InFolder -> MenuItem(R.string.menu_remove) { dismiss(); actions.folderRemove(source.folderId, app.key) }
                ItemSource.Drawer -> MenuItem(R.string.menu_add_to_home) { dismiss(); actions.gridAdd(app.key) }
            }
            MenuItem(R.string.menu_uninstall) { dismiss(); actions.uninstall(app) }
        }
    }
}

@Composable
private fun MenuItem(@StringRes text: Int, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(text)) }, onClick = onClick)
}
