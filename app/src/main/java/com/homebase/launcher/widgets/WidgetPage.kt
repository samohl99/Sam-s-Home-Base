package com.homebase.launcher.widgets

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState

/**
 * Page 3: One UI's standard home page grid holding widgets, apps and folders ([HomeModel.grid]).
 *
 * Placeholder until widget hosting is built.
 */
@Composable
fun WidgetPage(model: HomeModel, ui: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.widget_page), color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
    }
}
