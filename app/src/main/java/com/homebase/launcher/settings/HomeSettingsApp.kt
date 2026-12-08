package com.homebase.launcher.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.data.HomeSettings
import java.text.NumberFormat
import kotlinx.coroutines.flow.StateFlow

/**
 * The whole Home screen settings UI: the main page and its sub-pages. Stateless apart from
 * navigation: it shows [settings] and [status] and writes changes through [onUpdate], so tests
 * drive it with a real SettingsStore and fake system actions.
 *
 * [apps] is only asked for when the hidden apps page opens (loading every icon is not free).
 */
@Composable
fun HomeSettingsApp(
    settings: HomeSettings,
    status: SettingsStatus,
    apps: () -> StateFlow<List<AppEntry>?>,
    onUpdate: ((HomeSettings) -> HomeSettings) -> Unit,
    system: SettingsSystem,
    modifier: Modifier = Modifier,
    nav: SettingsNav = rememberSettingsNav(),
) {
    var askAccess by rememberSaveable { mutableStateOf(false) }
    var askScreenLock by rememberSaveable { mutableStateOf(false) }
    val saveable = rememberSaveableStateHolder()
    // A page that was closed opens fresh next time: unsaved picks (grid, hidden apps) are dropped.
    LaunchedEffect(nav.stack) {
        SettingsPage.entries.forEach { if (it !in nav.stack) saveable.removeState(it.name) }
    }

    fun setBadges(on: Boolean) {
        onUpdate { it.withBadges(on) }
        if (on && !status.notificationAccess) askAccess = true
    }

    fun setBadgeStyle(style: BadgeStyle) {
        val wasOn = settings.badgesOn
        onUpdate { it.withBadgeStyle(style) }
        if (!wasOn && !status.notificationAccess) askAccess = true
    }

    /** Double tap to turn off screen needs Home Base's accessibility service: asks for it when it's off. */
    fun setDoubleTapToSleep(on: Boolean) {
        onUpdate { it.copy(doubleTapToSleep = on) }
        if (on && !system.screenLockOn()) askScreenLock = true
    }

    BackHandler(enabled = nav.stack.size > 1) { nav.pop() }

    Box(modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = nav.stack,
            contentKey = { it.size to it.last() },
            transitionSpec = {
                val forward = targetState.size >= initialState.size
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(320)) { w -> dir * w / 5 } + fadeIn(tween(220, delayMillis = 60)))
                    .togetherWith(slideOutHorizontally(tween(320)) { w -> -dir * w / 5 } + fadeOut(tween(160)))
            },
            label = "settingsPage",
        ) { stack ->
            val page = stack.last()
            saveable.SaveableStateProvider(page.name) {
                when (page) {
                    SettingsPage.MAIN -> MainSettingsPage(
                        settings = settings,
                        status = status,
                        onUpdate = onUpdate,
                        onBadges = ::setBadges,
                        onDoubleTapToSleep = ::setDoubleTapToSleep,
                        onOpen = nav::push,
                        system = system,
                    )
                    SettingsPage.HOME_GRID -> GridPickerScreen(
                        kind = GridKind.HOME,
                        columns = settings.gridColumns,
                        rows = settings.gridRows,
                        onSave = { c, r -> onUpdate { it.copy(gridColumns = c, gridRows = r) }; nav.pop() },
                        onCancel = { nav.pop() },
                    )
                    SettingsPage.APPS_GRID -> GridPickerScreen(
                        kind = GridKind.APPS,
                        columns = settings.drawerColumns,
                        rows = settings.drawerRows,
                        onSave = { c, r -> onUpdate { it.copy(drawerColumns = c, drawerRows = r) }; nav.pop() },
                        onCancel = { nav.pop() },
                    )
                    SettingsPage.HIDDEN_APPS -> HiddenAppsScreen(
                        apps = apps,
                        hidden = settings.hiddenApps,
                        onDone = { keys -> onUpdate { it.copy(hiddenApps = keys) }; nav.pop() },
                        onBack = { nav.pop() },
                    )
                    SettingsPage.BADGES -> BadgesScreen(
                        settings = settings,
                        status = status,
                        onToggle = ::setBadges,
                        onStyle = ::setBadgeStyle,
                        onAllowAccess = system::openNotificationAccess,
                        onBack = { nav.pop() },
                    )
                    SettingsPage.ABOUT -> AboutScreen(versionName = status.versionName, onBack = { nav.pop() })
                }
            }
        }

        if (askAccess) {
            OneUiDialog(
                title = stringResource(R.string.settings_access_title),
                message = stringResource(R.string.settings_access_message),
                dismissText = stringResource(R.string.settings_cancel),
                confirmText = stringResource(R.string.settings_access_go),
                onDismiss = {
                    askAccess = false
                    onUpdate { it.withBadges(false) } // badges can't work without access
                },
                onConfirm = {
                    askAccess = false
                    system.openNotificationAccess()
                },
            )
        }

        if (askScreenLock) {
            OneUiDialog(
                title = stringResource(R.string.double_tap_sleep_access_title),
                message = stringResource(R.string.double_tap_sleep_access_message),
                dismissText = stringResource(R.string.settings_cancel),
                confirmText = stringResource(R.string.settings_access_go),
                onDismiss = {
                    askScreenLock = false
                    onUpdate { it.copy(doubleTapToSleep = false) } // it can't work without the service
                },
                onConfirm = {
                    askScreenLock = false
                    system.openAccessibilitySettings()
                },
            )
        }
    }
}

/** The main page, in One UI's order and grouping. */
@Composable
private fun MainSettingsPage(
    settings: HomeSettings,
    status: SettingsStatus,
    onUpdate: ((HomeSettings) -> HomeSettings) -> Unit,
    onBadges: (Boolean) -> Unit,
    onDoubleTapToSleep: (Boolean) -> Unit,
    onOpen: (SettingsPage) -> Unit,
    system: SettingsSystem,
) {
    val gridHome = stringResource(R.string.settings_grid_value, settings.gridColumns, settings.gridRows)
    val gridApps = stringResource(R.string.settings_grid_value, settings.drawerColumns, settings.drawerRows)
    val hiddenCount = settings.hiddenApps.size
    val badgeSummary = when {
        !settings.badgesOn -> null
        !status.notificationAccess -> stringResource(R.string.settings_badges_need_access)
        settings.badgeStyle == BadgeStyle.DOT -> stringResource(R.string.settings_badges_dot)
        else -> stringResource(R.string.settings_badges_number)
    }

    OneUiScreen(title = stringResource(R.string.settings_title), onBack = system::close) {
        if (!status.isDefaultHome) {
            cardItem("defaultHome") {
                ActionCard(
                    title = stringResource(R.string.settings_default_home_title),
                    summary = stringResource(R.string.settings_default_home_summary),
                    button = stringResource(R.string.settings_default_home_button),
                    onClick = system::requestDefaultHome,
                )
            }
        }
        // Badges are on (the default) but can't show until notification access is allowed.
        if (settings.badgesOn && !status.notificationAccess) {
            cardItem("notificationAccess") {
                ActionCard(
                    title = stringResource(R.string.settings_access_title),
                    summary = stringResource(R.string.settings_badges_access_summary) + "\n\n" +
                        stringResource(R.string.settings_access_restricted_hint),
                    button = stringResource(R.string.settings_access_allow),
                    onClick = system::openNotificationAccess,
                )
            }
        }
        cardItem("grids") {
            SettingRow(
                title = stringResource(R.string.settings_home_grid),
                summary = gridHome,
                onClick = { onOpen(SettingsPage.HOME_GRID) },
            )
            RowDivider()
            SettingRow(
                title = stringResource(R.string.settings_apps_grid),
                summary = gridApps,
                onClick = { onOpen(SettingsPage.APPS_GRID) },
            )
        }
        cardItem("layout") {
            SwitchRow(
                title = stringResource(R.string.settings_show_apps_button),
                checked = settings.showAppsButton,
                onCheckedChange = { on -> onUpdate { it.copy(showAppsButton = on) } },
            )
            RowDivider()
            SwitchRow(
                title = stringResource(R.string.settings_lock_layout),
                summary = stringResource(R.string.settings_lock_layout_summary),
                checked = settings.lockLayout,
                onCheckedChange = { on -> onUpdate { it.copy(lockLayout = on) } },
            )
            RowDivider()
            SwitchRow(
                title = stringResource(R.string.settings_add_new_apps),
                checked = settings.addNewAppsToHome,
                onCheckedChange = { on -> onUpdate { it.copy(addNewAppsToHome = on) } },
            )
            RowDivider()
            SettingRow(
                title = stringResource(R.string.settings_hide_apps),
                summary = if (hiddenCount > 0) pluralStringResource(R.plurals.settings_hidden_count, hiddenCount, hiddenCount) else null,
                onClick = { onOpen(SettingsPage.HIDDEN_APPS) },
            )
        }
        cardItem("notifications") {
            SplitSwitchRow(
                title = stringResource(R.string.settings_badges),
                summary = badgeSummary,
                checked = settings.badgesOn,
                onClick = { onOpen(SettingsPage.BADGES) },
                onCheckedChange = onBadges,
            )
            RowDivider()
            SwitchRow(
                title = stringResource(R.string.settings_swipe_down),
                summary = stringResource(R.string.settings_swipe_down_summary),
                checked = settings.swipeDownForNotifications,
                onCheckedChange = { on -> onUpdate { it.copy(swipeDownForNotifications = on) } },
            )
            RowDivider()
            SwitchRow(
                title = stringResource(R.string.settings_double_tap_sleep),
                summary = stringResource(R.string.settings_double_tap_sleep_summary),
                checked = settings.doubleTapToSleep,
                onCheckedChange = onDoubleTapToSleep,
            )
        }
        item(key = "planetsHeader") { SubHeader(stringResource(R.string.settings_planets)) }
        cardItem("planets") {
            HomePages.rings.forEachIndexed { i, ring ->
                if (i > 0) RowDivider()
                PlanetSizeRow(
                    pageNumber = ring.id + 1,
                    saved = settings.planetSizeFor(ring.id),
                    onSave = { size -> onUpdate { it.copy(planetSize = it.planetSize + (ring.id to size)) } },
                )
            }
            RowDivider()
            SettingRow(
                title = stringResource(R.string.settings_planet_reset),
                titleColor = LocalOneUiColors.current.accent,
                enabled = settings.planetSize.values.any { it != 1f },
                onClick = { onUpdate { it.copy(planetSize = emptyMap()) } },
            )
        }
        cardItem("about") {
            SettingRow(title = stringResource(R.string.settings_about), onClick = { onOpen(SettingsPage.ABOUT) })
        }
    }
}

/**
 * A card at the top of the main page asking for something Home Base needs: being the default Home
 * (while another app is), notification access (while badges are on without it). One tap on the
 * card or its [button] opens the system screen for it ([onClick]).
 */
@Composable
private fun ActionCard(title: String, summary: String, button: String, onClick: () -> Unit) {
    val colors = LocalOneUiColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = OneUiDimens.RowPaddingH, end = 12.dp, top = 18.dp, bottom = 6.dp),
    ) {
        Text(
            title,
            style = OneUiType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
            color = colors.text,
            modifier = Modifier.padding(end = 10.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            summary,
            style = OneUiType.rowSummary,
            color = colors.secondaryText,
            modifier = Modifier.padding(end = 10.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
            OneUiTextButton(button, onClick)
        }
    }
}

/**
 * A planet's size: title, the size in percent and a slider. The value follows the finger and
 * is saved when the finger lifts (not on every frame of the drag).
 */
@Composable
private fun PlanetSizeRow(pageNumber: Int, saved: Float, onSave: (Float) -> Unit) {
    val colors = LocalOneUiColors.current
    var value by remember(saved) { mutableFloatStateOf(saved) }
    val locale = LocalConfiguration.current.locales[0]
    val percent = remember(value, locale) { NumberFormat.getPercentInstance(locale).format(value.toDouble()) }
    val title = stringResource(R.string.settings_planet_page, pageNumber)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = OneUiDimens.RowPaddingH, end = OneUiDimens.RowPaddingH, top = OneUiDimens.RowPaddingV, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = OneUiType.rowTitle, color = colors.text, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(percent, style = OneUiType.rowSummary, color = colors.accent)
        }
        Spacer(Modifier.height(4.dp))
        OneUiSlider(
            value = value,
            onValueChange = { value = roundPlanetSize(it) },
            onValueChangeFinished = { if (value != saved) onSave(value) },
            valueRange = HomeSettings.PLANET_MIN..HomeSettings.PLANET_MAX,
            steps = PlanetSteps,
            label = title,
            stateText = percent,
            // The track lines up with the text; the thumb may stick out at the ends, as in One UI.
            modifier = Modifier.layout { measurable, constraints ->
                val extra = SliderThumbRadius.roundToPx()
                val width = constraints.maxWidth + 2 * extra
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
            },
        )
    }
}
