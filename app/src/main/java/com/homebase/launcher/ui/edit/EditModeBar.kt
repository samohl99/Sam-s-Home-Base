package com.homebase.launcher.ui.edit

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.ui.components.HomeLabelStyle

/**
 * One UI's edit-mode buttons under the shrunken home pages: four equal columns, icons in a line
 * at the top and the labels under them.
 *
 * Not [enabled] (fading out as edit mode ends) they take no taps and TalkBack doesn't see them,
 * so a quick tap on the dock coming back under them never opens one of them instead.
 */
@Composable
fun EditModeBar(
    onWallpaper: () -> Unit,
    onThemes: () -> Unit,
    onWidgets: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier
            .then(if (enabled) Modifier else Modifier.clearAndSetSemantics { })
            .padding(start = 8.dp, end = 8.dp, top = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        EditButton(R.drawable.ic_edit_wallpaper, R.string.edit_wallpaper, enabled, onWallpaper)
        EditButton(R.drawable.ic_edit_themes, R.string.edit_themes, enabled, onThemes)
        EditButton(R.drawable.ic_edit_widgets, R.string.edit_widgets, enabled, onWidgets)
        EditButton(R.drawable.ic_edit_settings, R.string.edit_settings, enabled, onSettings)
    }
}

/** The label's style: the home screen's, with a line height that shrinks along with the text. */
private val EditLabelStyle = HomeLabelStyle.copy(lineHeight = (HomeDimens.LabelLineHeight.value / HomeDimens.LabelFontSize.value).em)

@Composable
private fun RowScope.EditButton(@DrawableRes icon: Int, @StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 8.dp),
    ) {
        Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(6.dp))
        // Long labels ("Fondos de pantalla y estilo") take a third line; with a large font they
        // shrink a little to fit rather than being cut off.
        BasicText(
            text = stringResource(label),
            style = EditLabelStyle,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = HomeDimens.LabelFontSize, stepSize = 0.5.sp),
        )
    }
}
