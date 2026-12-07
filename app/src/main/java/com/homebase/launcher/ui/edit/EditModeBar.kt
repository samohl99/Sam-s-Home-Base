package com.homebase.launcher.ui.edit

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.ui.components.HomeLabelStyle

/** One UI's edit-mode buttons under the shrunken home pages. */
@Composable
fun EditModeBar(
    onWallpaper: () -> Unit,
    onThemes: () -> Unit,
    onWidgets: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        EditButton(R.drawable.ic_edit_wallpaper, R.string.edit_wallpaper, onWallpaper)
        EditButton(R.drawable.ic_edit_themes, R.string.edit_themes, onThemes)
        EditButton(R.drawable.ic_edit_widgets, R.string.edit_widgets, onWidgets)
        EditButton(R.drawable.ic_edit_settings, R.string.edit_settings, onSettings)
    }
}

@Composable
private fun EditButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(84.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(6.dp))
        Text(stringResource(label), style = HomeLabelStyle, textAlign = TextAlign.Center, maxLines = 2)
    }
}
