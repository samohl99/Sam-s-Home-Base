package com.homebase.launcher.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import kotlin.math.roundToInt

/*
 * Stand-ins until the One UI versions are built from your screenshots: a plain long-press menu
 * (so you can arrange the rings now) and an app picker.
 */

data class AppMenuRequest(val pageId: Int, val app: AppEntry, val anchor: Rect, val canAdd: Boolean, val canRemove: Boolean)

sealed interface PickerRequest {
    val pageId: Int

    data class Replace(override val pageId: Int, val oldKey: String) : PickerRequest
    data class Add(override val pageId: Int, val afterKey: String) : PickerRequest
}

@Composable
fun TemporaryAppMenu(
    request: AppMenuRequest,
    onDismiss: () -> Unit,
    onAppInfo: () -> Unit,
    onReplace: () -> Unit,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
    onUninstall: () -> Unit,
) {
    val density = LocalDensity.current
    val anchor = request.anchor
    Box(
        Modifier
            .offset { IntOffset(anchor.left.roundToInt(), anchor.top.roundToInt()) }
            .size(with(density) { anchor.width.toDp() }, with(density) { anchor.height.toDp() }),
    ) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            Text(
                request.app.label,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            MenuItem(R.string.menu_app_info) { onDismiss(); onAppInfo() }
            MenuItem(R.string.menu_replace) { onDismiss(); onReplace() }
            if (request.canAdd) MenuItem(R.string.menu_add_next) { onDismiss(); onAdd() }
            if (request.canRemove) MenuItem(R.string.menu_remove) { onDismiss(); onRemove() }
            MenuItem(R.string.menu_uninstall) { onDismiss(); onUninstall() }
        }
    }
}

@Composable
private fun MenuItem(@StringRes text: Int, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(text)) }, onClick = onClick)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPickerSheet(title: String, apps: List<AppEntry>, onPick: (AppEntry) -> Unit, onDismiss: () -> Unit) {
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
