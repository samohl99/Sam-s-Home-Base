package com.homebase.launcher.ui.folder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.components.AppIcon

/**
 * An open folder over a dimmed background. Tap outside to close.
 *
 * Placeholder until the One UI version is built.
 */
@Composable
fun FolderPopup(request: FolderRequest, model: HomeModel, ui: HomeUiState, actions: HomeActions) {
    val folder = model.folders[request.folderId]
    if (folder == null) {
        LaunchedEffect(request) { ui.folder = null } // the folder was deleted
        return
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(remember { MutableInteractionSource() }, indication = null) { ui.folder = null },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(340.dp)
                .background(Color(0xF0202124), RoundedCornerShape(28.dp))
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .padding(20.dp),
        ) {
            Text(folder.folder.name, color = Color.White, fontSize = 20.sp, modifier = Modifier.padding(bottom = 16.dp))
            LazyVerticalGrid(columns = GridCells.Fixed(4), modifier = Modifier.fillMaxWidth()) {
                items(folder.apps, key = { it.key }) { app ->
                    AppIcon(
                        app = app,
                        onClick = { bounds -> actions.launch(app, bounds) },
                        onLongClick = { bounds -> ui.popup = AppPopupRequest(app, bounds, ItemSource.InFolder(folder.id)) },
                        modifier = Modifier.padding(vertical = 8.dp),
                        badge = model.badgeFor(app),
                        badgeStyle = model.settings.badgeStyle,
                    )
                }
            }
        }
    }
}
