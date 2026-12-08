package com.homebase.launcher.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R

/**
 * One UI's "About" page: the app's icon, name and version in the middle of the screen, then which
 * One UI Home settings Home Base leaves out and why.
 */
@Composable
fun AboutScreen(versionName: String, onBack: () -> Unit) {
    val colors = LocalOneUiColors.current
    OneUiScreen(title = stringResource(R.string.settings_about), onBack = onBack, expandable = false) {
        item(key = "about") {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillParentMaxHeight(0.8f)
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
            ) {
                AppIconImage()
                Spacer(Modifier.height(20.dp))
                Text(stringResource(R.string.app_name), style = OneUiType.expandedTitle.copy(fontSize = 28.sp, lineHeight = 34.sp), color = colors.text)
                Spacer(Modifier.height(8.dp))
                if (versionName.isNotEmpty()) {
                    Text(stringResource(R.string.settings_version, versionName), style = OneUiType.rowSummary.copy(fontSize = 15.sp), color = colors.secondaryText)
                    Spacer(Modifier.height(16.dp))
                }
                Text(
                    stringResource(R.string.settings_about_summary),
                    style = OneUiType.rowSummary,
                    color = colors.secondaryText,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                // One UI Home settings left out on purpose, so their absence isn't a surprise.
                Text(
                    stringResource(R.string.settings_about_not_included),
                    style = OneUiType.rowSummary,
                    color = colors.secondaryText,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Home Base's adaptive icon drawn from its two layers (Compose can't load an adaptive icon
 * directly): the 108dp foreground, cropped to One UI's squircle-like icon shape.
 */
@Composable
private fun AppIconImage(size: Int = 88) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(30))
            .background(colorResource(R.color.ic_launcher_background)),
    ) {
        Image(
            painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.requiredSize((size * 108 / 72).dp),
        )
    }
}
