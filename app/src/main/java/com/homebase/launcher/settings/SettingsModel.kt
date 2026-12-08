package com.homebase.launcher.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/** What the settings screen shows about the phone, read by the activity (off the main thread). */
@Immutable
data class SettingsStatus(
    /** Home Base holds the Home role. Assumed true until known, so the card doesn't flash. */
    val isDefaultHome: Boolean = true,
    /** The user has allowed notification access (needed for badges). Assumed true until known. */
    val notificationAccess: Boolean = true,
    val versionName: String = "",
)

/** System screens the settings open. Do-nothing defaults so tests fake only what they check. */
interface SettingsSystem {
    /** Leaves settings (back from the main page). */
    fun close() {}

    /** Asks to become the default Home app (RoleManager, else Settings > Default apps). */
    fun requestDefaultHome() {}

    /** Opens Home Base's notification access page. */
    fun openNotificationAccess() {}

    /** Whether Home Base's screen-off service is on (needed by double tap to turn off screen). */
    fun screenLockOn(): Boolean = true

    /** Opens Settings > Accessibility, where Home Base's screen-off service is turned on. */
    fun openAccessibilitySettings() {}
}

/** The settings pages. */
enum class SettingsPage { MAIN, HOME_GRID, APPS_GRID, HIDDEN_APPS, BADGES, ABOUT }

/** Which page is open, with the pages under it (back goes down the stack). Survives rotation. */
@Stable
class SettingsNav(initial: List<SettingsPage>) {
    var stack by mutableStateOf(initial.ifEmpty { listOf(SettingsPage.MAIN) })
        private set

    val current: SettingsPage get() = stack.last()

    fun push(page: SettingsPage) {
        if (current != page) stack = stack + page
    }

    /** Goes back one page; false on the main page. */
    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack = stack.dropLast(1)
        return true
    }

    companion object {
        val Saver = listSaver<SettingsNav, String>(
            save = { nav -> nav.stack.map { it.name } },
            restore = { names -> SettingsNav(names.mapNotNull { n -> SettingsPage.entries.firstOrNull { it.name == n } }) },
        )
    }
}

@Composable
fun rememberSettingsNav(vararg start: SettingsPage = arrayOf(SettingsPage.MAIN)): SettingsNav =
    rememberSaveable(saver = SettingsNav.Saver) { SettingsNav(start.toList()) }

/** The grid sizes One UI offers for the Home and Apps screens: columns x rows. */
val GridOptions: List<Pair<Int, Int>> = listOf(4 to 5, 4 to 6, 5 to 5, 5 to 6)

/** Steps of the planet size sliders: 60% to 140% in 5% steps. */
const val PlanetSteps = 16

/** A planet size rounded to whole percent, so 100% is exactly 1 (the designed size). */
fun roundPlanetSize(value: Float): Float = (value * 100f).let { kotlin.math.round(it) / 100f }
