package com.homebase.launcher.ui.drawer

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.dp
import com.homebase.launcher.ui.AppPopupRequest
import com.homebase.launcher.ui.DrawerItem
import com.homebase.launcher.ui.FolderRequest
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.components.AppIcon
import com.homebase.launcher.ui.folder.FolderIcon

/**
 * The apps screen, opened by swiping up on the home screen. Its open fraction is
 * [HomeUiState.drawer]; swipe down closes it.
 *
 * Placeholder: a plain scrolling grid until the One UI version is built.
 */
@Composable
fun AppDrawer(model: HomeModel, ui: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .graphicsLayer { alpha = ui.drawer.progress }
            .background(Color.Black.copy(alpha = 0.55f))
            .pointerInput(Unit) {
                val tracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = { tracker.resetTracking() },
                    onVerticalDrag = { change, dy ->
                        tracker.addPointerInputChange(change)
                        ui.drawer.dragBy(-dy / (size.height * 0.4f))
                    },
                    onDragEnd = { ui.drawer.release(scope, -tracker.calculateVelocity().y / (size.height * 0.4f)) },
                    onDragCancel = { ui.drawer.release(scope, 0f) },
                )
            }
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(model.settings.drawerColumns),
            contentPadding = PaddingValues(top = 24.dp, bottom = 24.dp),
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        ) {
            items(model.drawer, key = { it.id }) { item ->
                Box(Modifier.padding(vertical = 10.dp)) {
                    when (item) {
                        is DrawerItem.App -> AppIcon(
                            app = item.app,
                            onClick = { bounds -> actions.launch(item.app, bounds) },
                            onLongClick = { bounds -> ui.popup = AppPopupRequest(item.app, bounds, ItemSource.Drawer) },
                            badge = model.badgeFor(item.app),
                            badgeStyle = model.settings.badgeStyle,
                        )
                        is DrawerItem.FolderItem -> FolderIcon(
                            folder = item.folder,
                            onClick = { bounds -> ui.folder = FolderRequest(item.folder.id, bounds, ItemSource.Drawer) },
                            onLongClick = null,
                            badge = model.badgeFor(item.folder),
                            badgeStyle = model.settings.badgeStyle,
                        )
                    }
                }
            }
        }
    }
}
