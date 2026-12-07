package com.homebase.launcher.settings

import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings survive a restart, and the badge on/off helpers keep the chosen style. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsStoreTest {

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun everySettingIsSavedAndLoadedBack() {
        val changed = HomeSettings(
            badgeStyle = BadgeStyle.OFF,
            lastBadgeStyle = BadgeStyle.DOT,
            swipeDownForNotifications = false,
            lockLayout = true,
            hiddenApps = setOf("a/.Main#0", "b/.Main#10"),
            drawerColumns = 5,
            drawerRows = 5,
            gridColumns = 5,
            gridRows = 6,
            planetSize = mapOf(0 to 1.2f, 1 to 0.65f),
        )
        SettingsStore(context).update { changed }
        assertEquals(changed, SettingsStore(context).state.value) // a fresh store reads the saved file
    }

    @Test
    fun badgesOffAndOn_keepsTheStyle() {
        val dot = HomeSettings().withBadgeStyle(BadgeStyle.DOT)
        assertEquals(BadgeStyle.DOT, dot.badgeStyle)
        val off = dot.withBadges(false)
        assertFalse(off.badgesOn)
        assertEquals(BadgeStyle.DOT, off.lastBadgeStyle)
        assertEquals(BadgeStyle.DOT, off.withBadges(true).badgeStyle)
        // Already in the asked state: nothing changes.
        assertEquals(dot, dot.withBadges(true))
        assertEquals(off, off.withBadges(false))
        assertTrue(HomeSettings().badgesOn) // One UI's default: badges with number
    }

    @Test
    fun planetSizesRoundToWholePercent_soDesignedSizeIsExactlyOne() {
        assertEquals(1f, roundPlanetSize(0.6f + 0.8f * 8 / 16))
        assertEquals(1.2f, roundPlanetSize(1.2000000476f))
        assertEquals(0.65f, roundPlanetSize(0.6499999f))
    }
}
