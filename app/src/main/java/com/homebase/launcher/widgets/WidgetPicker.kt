package com.homebase.launcher.widgets

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.SheetRequest

/**
 * One UI's widget picker (from edit mode's Widgets button or an app's long-press menu).
 *
 * Placeholder until widget hosting is built.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetPicker(request: SheetRequest.Widgets, model: HomeModel, ui: HomeUiState, actions: HomeActions) {
    ModalBottomSheet(onDismissRequest = { ui.sheet = null }) {
        Text(stringResource(R.string.edit_widgets), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(24.dp))
    }
}
