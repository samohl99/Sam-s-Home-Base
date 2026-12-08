package com.homebase.launcher.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Notification badges and paused apps are announced, not only drawn: TalkBack reads the state
 * description after the app's name ("A1, 3 notificaciones, botón"), on the ring and in the dock.
 * Paused apps (Digital Wellbeing, paused work profile) are drawn grey.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class BadgeSemanticsTest {

    @get:Rule
    val compose = createComposeRule()

    private val a1 = Fixtures.ringA[0]
    private val a2 = Fixtures.ringA[1]
    private val d1 = Fixtures.dockApps[0]
    private val d2 = Fixtures.dockApps[1]

    private fun show(
        settings: HomeSettings = HomeSettings(),
        badges: Map<String, Int> = mapOf(a1.badgeKey to 3, d1.badgeKey to 12),
        paused: Set<AppEntry> = emptySet(),
    ) {
        val pausedKeys = paused.map { it.key }.toSet()
        val model = buildHomeModel(
            apps = Fixtures.allApps.map { if (it.key in pausedKeys) it.copy(paused = true) else it },
            saved = mapOf(
                HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, a1.key),
                HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, Fixtures.ringB[0].key),
            ),
            layout = Fixtures.layout(),
            settings = settings,
            badges = badges,
        )
        val ui = HomeUiState()
        compose.setContent {
            HomeScreenContent(
                model = model,
                ui = ui,
                pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) }),
                actions = RecordingActions(),
                modifier = Modifier
                    .fillMaxSize()
                    .background(Fixtures.Wallpaper)
                    .padding(top = 39.dp, bottom = 17.dp),
            )
        }
        compose.waitForIdle()
    }

    private fun stateOf(label: String): String? =
        compose.onNodeWithContentDescription(label).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    @Test
    fun numberStyle_ringAndDockAppsSayHowMany() {
        show(badges = mapOf(a1.badgeKey to 3, d1.badgeKey to 12, a2.badgeKey to 1))
        assertEquals("3 notifications", stateOf("A1"))
        assertEquals("1 notification", stateOf("A2"))
        assertEquals("12 notifications", stateOf("D1"))
        assertNull("no badge, nothing to add", stateOf("D2"))
        // And the numbers are drawn on the icons.
        compose.onNodeWithContentDescription("A1").assertTextContains("3")
        compose.onNodeWithContentDescription("D1").assertTextContains("12")
    }

    @Test
    @Config(qualifiers = "+es")
    fun spanish() {
        show(badges = mapOf(a1.badgeKey to 3, d1.badgeKey to 1))
        assertEquals("3 notificaciones", stateOf("A1"))
        assertEquals("1 notificación", stateOf("D1"))
    }

    @Test
    fun dotStyle_saysThereAreNotifications_withoutACount() {
        show(settings = HomeSettings(badgeStyle = BadgeStyle.DOT))
        assertEquals("Has notifications", stateOf("A1"))
        assertEquals("Has notifications", stateOf("D1"))
        assertNull(stateOf("A2"))
    }

    @Test
    fun badgesOff_sayNothing() {
        show(settings = HomeSettings(badgeStyle = BadgeStyle.OFF))
        assertNull(stateOf("A1"))
        assertNull(stateOf("D1"))
        val a1Texts = compose.onNodeWithContentDescription("A1").fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertFalse("no number drawn: $a1Texts", "3" in a1Texts)
    }

    @Test
    @Config(qualifiers = "+es")
    fun pausedApps_areGrey_andSaySo() {
        show(paused = setOf(a1, d2))
        compose.onRoot().saveAs("badges_paused_apps")
        assertEquals("En pausa, 3 notificaciones", stateOf("A1"))
        assertEquals("En pausa", stateOf("D2"))
        assertEquals("12 notificaciones", stateOf("D1"))

        assertTrue("A1 is grey", isGrey(iconPixel("A1")))
        assertTrue("D2 is grey", isGrey(iconPixel("D2")))
        assertFalse("A2 keeps its colour", isGrey(iconPixel("A2")))
        assertFalse("D1 keeps its colour", isGrey(iconPixel("D1")))
    }

    /** A pixel inside the icon's coloured square, away from its text and badge. */
    private fun iconPixel(label: String): Int {
        val node = compose.onNodeWithContentDescription(label)
        val image = node.captureToImage().asAndroidBitmap()
        // The icon is the top-centre square of the item, as wide as the dock item's icon or the ring's.
        val iconSide = minOf(image.width, image.height) * 0.6f
        val x = (image.width / 2f - iconSide * 0.3f).toInt()
        val y = (iconSide * 0.25f).toInt()
        return image.getPixel(x, y)
    }

    private fun isGrey(pixel: Int): Boolean {
        val r = AndroidColor.red(pixel)
        val g = AndroidColor.green(pixel)
        val b = AndroidColor.blue(pixel)
        return maxOf(r, g, b) - minOf(r, g, b) < 12
    }
}
