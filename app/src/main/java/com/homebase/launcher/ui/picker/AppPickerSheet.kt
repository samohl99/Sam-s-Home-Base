package com.homebase.launcher.ui.picker

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.PickPurpose
import com.homebase.launcher.ui.SheetRequest

/** Choose an app for a ring slot, the dock or a folder. */
@Composable
fun AppPickerSheet(request: SheetRequest.PickApp, model: HomeModel, ui: HomeUiState, actions: HomeActions) {
    val purpose = request.purpose
    val exclude: Set<String> = when (purpose) {
        is PickPurpose.RingReplace -> model.pages.firstOrNull { it.spec.id == purpose.pageId }?.apps.orEmpty().mapTo(HashSet()) { it.key }
        is PickPurpose.RingAdd -> model.pages.firstOrNull { it.spec.id == purpose.pageId }?.apps.orEmpty().mapTo(HashSet()) { it.key }
        is PickPurpose.DockSlot -> model.dock.filterNotNull().mapTo(HashSet()) { it.key }
        is PickPurpose.FolderAdd -> model.folders[purpose.folderId]?.folder?.keys.orEmpty().toSet()
    }
    val title = stringResource(
        when (purpose) {
            is PickPurpose.RingReplace, is PickPurpose.DockSlot -> R.string.picker_replace
            is PickPurpose.RingAdd -> R.string.picker_add
            is PickPurpose.FolderAdd -> R.string.picker_add_to_folder
        },
    )
    val apps = model.apps.filter { it.key !in exclude && it.key !in model.settings.hiddenApps }
    AppPickerList(title, apps, onDismiss = { ui.sheet = null }) { app ->
        when (purpose) {
            is PickPurpose.RingReplace -> actions.ringReplace(purpose.pageId, purpose.oldKey, app.key)
            is PickPurpose.RingAdd -> actions.ringAdd(purpose.pageId, purpose.afterKey, app.key)
            is PickPurpose.DockSlot -> actions.dockSet(purpose.slot, app.key)
            is PickPurpose.FolderAdd -> actions.folderAdd(purpose.folderId, listOf(app.key))
        }
        ui.sheet = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPickerList(title: String, apps: List<AppEntry>, onDismiss: () -> Unit, onPick: (AppEntry) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            items(apps, key = { it.key }) { app ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(app) }
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                ) {
                    Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(app.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
