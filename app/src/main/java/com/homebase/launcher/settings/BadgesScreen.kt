package com.homebase.launcher.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.ui.components.IconBadge

/**
 * One UI's "App icon badges" page: the on/off bar, a notice when notification access is
 * missing, and the badge style (with number / without number) with small icon previews.
 */
@Composable
fun BadgesScreen(
    settings: HomeSettings,
    status: SettingsStatus,
    onToggle: (Boolean) -> Unit,
    onStyle: (BadgeStyle) -> Unit,
    onAllowAccess: () -> Unit,
    onBack: () -> Unit,
) {
    val on = settings.badgesOn
    // While off, the options show the style that comes back when badges are switched on.
    val style = if (on) settings.badgeStyle else settings.lastBadgeStyle

    OneUiScreen(title = stringResource(R.string.settings_badges), onBack = onBack) {
        cardItem("mainSwitch") { MainSwitchBar(checked = on, onCheckedChange = onToggle) }
        if (on && !status.notificationAccess) {
            cardItem("access") { AccessNotice(onAllowAccess) }
        }
        item(key = "styleHeader") { SubHeader(stringResource(R.string.settings_badges_style)) }
        cardItem("style") {
            RadioRow(
                text = stringResource(R.string.settings_badges_number),
                selected = style == BadgeStyle.NUMBER,
                enabled = on,
                onClick = { onStyle(BadgeStyle.NUMBER) },
                trailing = { BadgePreview(BadgeStyle.NUMBER) },
            )
            RowDivider()
            RadioRow(
                text = stringResource(R.string.settings_badges_dot),
                selected = style == BadgeStyle.DOT,
                enabled = on,
                onClick = { onStyle(BadgeStyle.DOT) },
                trailing = { BadgePreview(BadgeStyle.DOT) },
            )
        }
    }
}

/** One UI's main switch bar at the top of a feature page: "On" / "Off" and the switch. */
@Composable
fun MainSwitchBar(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = OneUiDimens.RowPaddingH, vertical = 16.dp),
    ) {
        Text(
            stringResource(if (checked) R.string.settings_on else R.string.settings_off),
            style = OneUiType.rowTitle.copy(fontWeight = FontWeight.Bold),
            color = colors.text,
            modifier = Modifier.weight(1f),
        )
        OneUiSwitch(checked)
    }
}

@Composable
private fun AccessNotice(onAllow: () -> Unit) {
    val colors = LocalOneUiColors.current
    Column(Modifier.fillMaxWidth().padding(start = OneUiDimens.RowPaddingH, end = 10.dp, top = 18.dp, bottom = 6.dp)) {
        Text(
            stringResource(R.string.settings_badges_need_access),
            style = OneUiType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
            color = colors.text,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.settings_badges_access_summary),
            style = OneUiType.rowSummary,
            color = colors.secondaryText,
            modifier = Modifier.padding(end = 12.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OneUiTextButton(stringResource(R.string.settings_access_allow), onAllow)
        }
    }
}

/** A sample app icon wearing the badge [style], like One UI's option pictures. */
@Composable
private fun BadgePreview(style: BadgeStyle) {
    Box(Modifier.size(46.dp)) {
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .size(38.dp)
                .background(Brush.linearGradient(listOf(Color(0xFF5BC6FF), Color(0xFF2F7BEA))), RoundedCornerShape(12.dp)),
        )
        // Over the icon's top-right corner, as on the home screen.
        val corner = if (style == BadgeStyle.DOT) Modifier.offset(x = (-4).dp, y = 4.dp) else Modifier
        IconBadge(count = 1, style = style, modifier = Modifier.align(Alignment.TopEnd).then(corner))
    }
}
