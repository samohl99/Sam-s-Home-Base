package com.homebase.launcher.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** One UI's "App icon badges" choice. */
enum class BadgeStyle { NUMBER, DOT, OFF }

/** Home screen settings, with One UI's defaults. */
@Immutable
data class HomeSettings(
    val badgeStyle: BadgeStyle = BadgeStyle.NUMBER,
    /** Swipe down anywhere on the home screen to open the notification panel. */
    val swipeDownForNotifications: Boolean = true,
    /** Lock home screen layout: no removing or moving items. */
    val lockLayout: Boolean = false,
    /** App keys hidden from the home and apps screens. */
    val hiddenApps: Set<String> = emptySet(),
    /** Apps screen grid. */
    val drawerColumns: Int = 4,
    val drawerRows: Int = 6,
    /** Widget page (page 3) grid. */
    val gridColumns: Int = 4,
    val gridRows: Int = 6,
    /** Planet size per ring page, as a multiplier of the designed size (1 = as designed). */
    val planetSize: Map<Int, Float> = emptyMap(),
    /** The badge style (NUMBER or DOT) that comes back when "App icon badges" is switched on again. */
    val lastBadgeStyle: BadgeStyle = BadgeStyle.NUMBER,
    /**
     * Double tap an empty area of the home screen to turn the screen off (One UI's "Double tap to
     * turn off screen"). Off by default: it needs Home Base's accessibility service switched on.
     */
    val doubleTapToSleep: Boolean = false,
    /**
     * One UI's "Add new apps to Home screen": a newly installed app also goes in the first free
     * cell of the grid pages (see NewAppsToHome). On by default, as in One UI.
     */
    val addNewAppsToHome: Boolean = true,
    /** One UI's "Show Apps screen button on Home screen": an Apps button after the dock's apps. Off by default. */
    val showAppsButton: Boolean = false,
) {
    fun planetSizeFor(pageId: Int): Float = planetSize[pageId] ?: 1f

    val badgesOn: Boolean get() = badgeStyle != BadgeStyle.OFF

    /** Turns app icon badges on (in [lastBadgeStyle]) or off, remembering the style. */
    fun withBadges(on: Boolean): HomeSettings = when {
        on && !badgesOn -> copy(badgeStyle = lastBadgeStyle.takeIf { it != BadgeStyle.OFF } ?: BadgeStyle.NUMBER)
        !on && badgesOn -> copy(badgeStyle = BadgeStyle.OFF, lastBadgeStyle = badgeStyle)
        else -> this
    }

    /** Shows badges in [style] (NUMBER or DOT), switching them on if needed. */
    fun withBadgeStyle(style: BadgeStyle): HomeSettings =
        if (style == BadgeStyle.OFF) withBadges(false) else copy(badgeStyle = style, lastBadgeStyle = style)

    companion object {
        /** Planet size limits in settings: 60% to 140% of the designed size. */
        const val PLANET_MIN = 0.6f
        const val PLANET_MAX = 1.4f
    }
}

/** Saves [HomeSettings] in SharedPreferences. */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<HomeSettings> = _state.asStateFlow()

    fun update(transform: (HomeSettings) -> HomeSettings) {
        var changed: HomeSettings? = null
        _state.update { old -> transform(old).also { changed = if (it != old) it else null } }
        changed?.let { save(it) }
    }

    private fun save(s: HomeSettings) = prefs.edit {
        putString("badgeStyle", s.badgeStyle.name)
        putBoolean("swipeDown", s.swipeDownForNotifications)
        putBoolean("lockLayout", s.lockLayout)
        putStringSet("hiddenApps", s.hiddenApps)
        putInt("drawerColumns", s.drawerColumns)
        putInt("drawerRows", s.drawerRows)
        putInt("gridColumns", s.gridColumns)
        putInt("gridRows", s.gridRows)
        putString("planetSize", s.planetSize.entries.joinToString(",") { "${it.key}=${it.value}" })
        putString("lastBadgeStyle", s.lastBadgeStyle.name)
        putBoolean("doubleTapToSleep", s.doubleTapToSleep)
        putBoolean("addNewAppsToHome", s.addNewAppsToHome)
        putBoolean("showAppsButton", s.showAppsButton)
    }

    private fun load(): HomeSettings {
        val d = HomeSettings()
        return HomeSettings(
            badgeStyle = runCatching { BadgeStyle.valueOf(prefs.getString("badgeStyle", null)!!) }.getOrDefault(d.badgeStyle),
            swipeDownForNotifications = prefs.getBoolean("swipeDown", d.swipeDownForNotifications),
            lockLayout = prefs.getBoolean("lockLayout", d.lockLayout),
            hiddenApps = prefs.getStringSet("hiddenApps", null)?.toSet() ?: d.hiddenApps,
            drawerColumns = prefs.getInt("drawerColumns", d.drawerColumns),
            drawerRows = prefs.getInt("drawerRows", d.drawerRows),
            gridColumns = prefs.getInt("gridColumns", d.gridColumns),
            gridRows = prefs.getInt("gridRows", d.gridRows),
            planetSize = prefs.getString("planetSize", null).orEmpty().split(',').mapNotNull { entry ->
                val (k, v) = entry.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
                val id = k.toIntOrNull() ?: return@mapNotNull null
                val size = v.toFloatOrNull() ?: return@mapNotNull null
                id to size
            }.toMap(),
            lastBadgeStyle = runCatching { BadgeStyle.valueOf(prefs.getString("lastBadgeStyle", null)!!) }
                .getOrDefault(d.lastBadgeStyle)
                .takeIf { it != BadgeStyle.OFF } ?: BadgeStyle.NUMBER,
            doubleTapToSleep = prefs.getBoolean("doubleTapToSleep", d.doubleTapToSleep),
            addNewAppsToHome = prefs.getBoolean("addNewAppsToHome", d.addNewAppsToHome),
            showAppsButton = prefs.getBoolean("showAppsButton", d.showAppsButton),
        )
    }

    /**
     * Whether the home screen has asked once for notification access (badges need it): that
     * prompt shows one time only, whatever the answer. Not a setting, so not in [HomeSettings].
     */
    var badgeAccessAsked: Boolean
        get() = prefs.getBoolean(BADGE_ACCESS_ASKED, false)
        set(value) = prefs.edit { putBoolean(BADGE_ACCESS_ASKED, value) }

    private companion object {
        const val BADGE_ACCESS_ASKED = "badgeAccessAsked"
    }
}
