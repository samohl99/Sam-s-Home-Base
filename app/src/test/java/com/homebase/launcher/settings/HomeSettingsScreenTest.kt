package com.homebase.launcher.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.data.SettingsStore
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Drives the One UI settings screen with a real SettingsStore on a Galaxy S26+-sized screen in
 * Spanish (the owner's language), checks that every control saves, and writes screenshots to
 * app/build/screenshots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "es-rES-w384dp-h832dp-420dpi")
class HomeSettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val store = SettingsStore(context)
    private val system = RecordingSystem()
    private val apps = MutableStateFlow<List<AppEntry>?>(Fixtures.allApps)
    private var status by mutableStateOf(SettingsStatus(isDefaultHome = true, notificationAccess = true, versionName = "0.1-stage1"))
    private lateinit var nav: SettingsNav

    private val saved get() = store.state.value

    private fun str(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun show(dark: Boolean = false, vararg pages: SettingsPage = arrayOf(SettingsPage.MAIN)) {
        compose.setContent {
            nav = rememberSettingsNav(*pages)
            val settings by store.state.collectAsState()
            CompositionLocalProvider(LocalSettingsInsets provides WindowInsets(top = 39.dp, bottom = 17.dp)) {
                OneUiTheme(dark = dark) {
                    HomeSettingsApp(
                        settings = settings,
                        status = status,
                        apps = { apps },
                        onUpdate = store::update,
                        system = system,
                        nav = nav,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun scrollTo(text: String): SemanticsNodeInteraction {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        return compose.onNodeWithText(text)
    }

    // ---- Screenshots ----

    @Test
    fun screenshots_light() {
        status = status.copy(isDefaultHome = false)
        store.update { it.copy(hiddenApps = setOf(Fixtures.others[3].key, Fixtures.others[8].key)) }
        show()
        compose.onRoot().saveAs("settings_1_main_light")
        compose.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp(centerY + 300f, centerY - 500f, durationMillis = 400) }
        compose.waitForIdle()
        compose.onRoot().saveAs("settings_3_main_scrolled_light")
    }

    @Test
    fun screenshots_dark() {
        show(dark = true)
        compose.onRoot().saveAs("settings_2_main_dark")
        compose.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp(centerY + 300f, centerY - 500f, durationMillis = 400) }
        compose.waitForIdle()
        compose.onRoot().saveAs("settings_4_main_scrolled_dark")
    }

    @Test
    fun screenshots_subPages() {
        store.update { it.copy(hiddenApps = setOf(Fixtures.ringA[1].key, Fixtures.others[0].key, Fixtures.dockApps[2].key)) }
        show()
        compose.onNodeWithText(str(R.string.settings_home_grid)).performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("settings_5_grid_home")
        compose.onNodeWithText(str(R.string.settings_cancel)).performClick()
        compose.onNodeWithText(str(R.string.settings_apps_grid)).performClick()
        compose.onNodeWithContentDescription(str(R.string.settings_grid_option, 5, 6)).performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("settings_6_grid_apps")
        compose.onNodeWithText(str(R.string.settings_cancel)).performClick()
        compose.onNodeWithText(str(R.string.settings_hide_apps)).performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("settings_7_hidden_apps")
        compose.onNodeWithContentDescription(str(R.string.settings_navigate_up)).performClick()
        scrollTo(str(R.string.settings_about)).performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("settings_9_about")
    }

    @Test
    fun screenshots_badgesDark() {
        show(dark = true, SettingsPage.MAIN, SettingsPage.BADGES)
        compose.onRoot().saveAs("settings_8_badges_dark")
        compose.onNodeWithText(str(R.string.settings_on)).assertIsOn()
    }

    @Test
    fun appBar_shortSwipeSettlesOpen_longSwipeSettlesCollapsed() {
        show()
        val bigTitle = compose.onNode(hasText(str(R.string.settings_title)) and isHeading())
        val expandedTop = bigTitle.getUnclippedBoundsInRoot().top
        val list = compose.onNode(hasScrollToNodeAction())

        // A short, slow drag leaves the bar part-way; it springs back open.
        list.performTouchInput { swipeUp(centerY, centerY - 50.dp.toPx(), durationMillis = 600) }
        compose.waitForIdle()
        assertEquals(expandedTop, bigTitle.getUnclippedBoundsInRoot().top)

        // Past half-way: it finishes collapsing, the big title scrolls away under the toolbar.
        list.performTouchInput { swipeUp(centerY, centerY - 150.dp.toPx(), durationMillis = 600) }
        compose.waitForIdle()
        val collapsedTop = bigTitle.getUnclippedBoundsInRoot().top
        assertTrue("title should be scrolled up, was $expandedTop now $collapsedTop", collapsedTop < expandedTop - 150.dp)
    }

    // ---- Switches ----

    @Test
    fun lockLayout_andSwipeDown_switchesSaveToStore() {
        show()
        val lock = compose.onNodeWithText(str(R.string.settings_lock_layout))
        lock.assertIsOff()
        lock.performClick()
        assertTrue(saved.lockLayout)
        lock.assertIsOn()

        val swipe = scrollTo(str(R.string.settings_swipe_down))
        assertTrue(saved.swipeDownForNotifications)
        swipe.performClick()
        assertFalse(saved.swipeDownForNotifications)
        swipe.assertIsOff()
    }

    @Test
    fun badges_switchOffAndOn_remembersStyle() {
        show()
        val switch = compose.onNode(hasContentDescription(str(R.string.settings_badges)) and isToggleable())
        switch.assertIsOn()
        compose.onNodeWithText(str(R.string.settings_badges_number)).assertExists() // the summary

        // The style page: pick "without number".
        compose.onNodeWithText(str(R.string.settings_badges)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.settings_badges_dot)).performClick()
        assertEquals(BadgeStyle.DOT, saved.badgeStyle)
        compose.onNodeWithContentDescription(str(R.string.settings_navigate_up)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.settings_badges_dot)).assertExists()

        switch.performClick()
        assertEquals(BadgeStyle.OFF, saved.badgeStyle)
        assertEquals(BadgeStyle.DOT, saved.lastBadgeStyle)
        switch.assertIsOff()

        switch.performClick()
        assertEquals(BadgeStyle.DOT, saved.badgeStyle)
        assertTrue(system.calls.isEmpty()) // access is granted: nothing to ask
    }

    @Test
    fun badges_turnedOnWithoutAccess_explainsThenOpensNotificationAccess() {
        status = status.copy(notificationAccess = false)
        store.update { it.withBadges(false) }
        show()
        compose.onNode(hasContentDescription(str(R.string.settings_badges)) and isToggleable()).performClick()
        compose.waitForIdle()
        assertEquals(BadgeStyle.NUMBER, saved.badgeStyle)
        // The dialog's message (its title is also the title of the access card at the top).
        compose.onNodeWithText(str(R.string.settings_access_message)).assertExists()
        compose.onRoot().saveAs("settings_10_access_dialog")

        compose.onNodeWithText(str(R.string.settings_access_go)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("openNotificationAccess"), system.calls)
        compose.onNodeWithText(str(R.string.settings_access_message)).assertDoesNotExistSafely()
        // Still waiting for access: the row says so (further down now, under the access card that
        // has just come up at the top).
        scrollTo(str(R.string.settings_badges_need_access)).assertExists()
    }

    @Test
    fun badges_accessDialogCancelled_turnsBadgesBackOff() {
        status = status.copy(notificationAccess = false)
        store.update { it.withBadges(false) }
        show()
        compose.onNode(hasContentDescription(str(R.string.settings_badges)) and isToggleable()).performClick()
        compose.onNodeWithText(str(R.string.settings_cancel)).performClick()
        compose.waitForIdle()
        assertEquals(BadgeStyle.OFF, saved.badgeStyle)
        assertTrue(system.calls.isEmpty())
    }

    // ---- Hidden apps ----

    @Test
    fun hiddenApps_selectionSavedWithDone() {
        show()
        compose.onNodeWithText(str(R.string.settings_hide_apps)).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("A2").performClick()
        compose.onNodeWithContentDescription(str(R.string.settings_search)).performTextInput("c7")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("C7").performClick()
        // Picked apps show in the strip at the top.
        compose.onNodeWithContentDescription(str(R.string.settings_unhide_app, "C7")).assertExists()
        assertEquals(emptySet<String>(), saved.hiddenApps) // nothing saved before Done

        compose.onNodeWithText(str(R.string.settings_done)).performClick()
        compose.waitForIdle()
        assertEquals(setOf(Fixtures.ringA[1].key, Fixtures.others[6].key), saved.hiddenApps)
        assertEquals(SettingsPage.MAIN, nav.current)
        compose.onNodeWithText(context.resources.getQuantityString(R.plurals.settings_hidden_count, 2, 2)).assertExists()
    }

    @Test
    fun hiddenApps_unhideFromStrip_backDiscards() {
        store.update { it.copy(hiddenApps = setOf(Fixtures.ringA[0].key, Fixtures.ringB[0].key)) }
        show(false, SettingsPage.MAIN, SettingsPage.HIDDEN_APPS)
        compose.onNodeWithContentDescription(str(R.string.settings_unhide_app, "A1")).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription(str(R.string.settings_unhide_app, "A1")).assertDoesNotExistSafely()

        // Back leaves without saving.
        compose.onNodeWithContentDescription(str(R.string.settings_navigate_up)).performClick()
        compose.waitForIdle()
        assertEquals(setOf(Fixtures.ringA[0].key, Fixtures.ringB[0].key), saved.hiddenApps)

        // Again, with Done.
        compose.onNodeWithText(str(R.string.settings_hide_apps)).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription(str(R.string.settings_unhide_app, "A1")).performClick()
        compose.onNodeWithText(str(R.string.settings_done)).performClick()
        compose.waitForIdle()
        assertEquals(setOf(Fixtures.ringB[0].key), saved.hiddenApps)
    }

    // ---- Grids ----

    @Test
    fun gridPicker_savesOnSave_discardsOnCancel() {
        show()
        compose.onNodeWithText(str(R.string.settings_home_grid)).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription(str(R.string.settings_grid_option, 5, 5)).performClick()
        compose.onNodeWithText(str(R.string.settings_cancel)).performClick()
        compose.waitForIdle()
        assertEquals(4 to 6, saved.gridColumns to saved.gridRows)

        compose.onNodeWithText(str(R.string.settings_home_grid)).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription(str(R.string.settings_grid_option, 5, 6)).performClick()
        compose.onNodeWithText(str(R.string.settings_save)).performClick()
        compose.waitForIdle()
        assertEquals(5 to 6, saved.gridColumns to saved.gridRows)
        assertEquals(4 to 6, saved.drawerColumns to saved.drawerRows)
        compose.onNodeWithText("5x6").assertExists() // the summary on the main page

        compose.onNodeWithText(str(R.string.settings_apps_grid)).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription(str(R.string.settings_grid_option, 4, 5)).performClick()
        compose.onNodeWithText(str(R.string.settings_save)).performClick()
        compose.waitForIdle()
        assertEquals(4 to 5, saved.drawerColumns to saved.drawerRows)
    }

    // ---- Planets ----

    @Test
    fun planetSize_savedWhenReleased_andReset() {
        show()
        scrollTo(str(R.string.settings_planet_reset))
        compose.onNodeWithContentDescription(str(R.string.settings_planet_page, 1))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1.2f) }
        assertEquals(1.2f, saved.planetSizeFor(0))
        assertEquals(1f, saved.planetSizeFor(1))

        // Dragging all the way left: 60%, saved when the finger lifts.
        compose.onNodeWithContentDescription(str(R.string.settings_planet_page, 2))
            .performTouchInput { swipeLeft(centerX, left - 200f, durationMillis = 300) }
        compose.waitForIdle()
        assertEquals(0.6f, saved.planetSizeFor(1))

        compose.onNodeWithText(str(R.string.settings_planet_reset)).performClick()
        assertEquals(emptyMap<Int, Float>(), saved.planetSize)
    }

    // ---- Other rows ----

    @Test
    fun defaultHomeCard_onlyWhenNotDefault_asksForTheRole() {
        status = status.copy(isDefaultHome = false)
        show()
        compose.onNodeWithText(str(R.string.settings_default_home_title)).performClick()
        assertEquals(listOf("requestDefaultHome"), system.calls)
        status = status.copy(isDefaultHome = true)
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.settings_default_home_title)).assertDoesNotExistSafely()
    }

    @Test
    fun about_showsVersion_backReturns_backOnMainCloses() {
        show()
        scrollTo(str(R.string.settings_about)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.settings_version, "0.1-stage1")).assertExists()
        compose.onNodeWithContentDescription(str(R.string.settings_navigate_up)).performClick()
        compose.waitForIdle()
        assertEquals(SettingsPage.MAIN, nav.current)
        compose.onNodeWithContentDescription(str(R.string.settings_navigate_up)).performClick()
        assertEquals(listOf("close"), system.calls)
    }

    private fun SemanticsNodeInteraction.assertDoesNotExistSafely() {
        compose.waitForIdle()
        assertDoesNotExist()
    }
}

/** Records which system screens the settings asked for. */
class RecordingSystem : SettingsSystem {
    val calls = mutableListOf<String>()
    override fun close() {
        calls += "close"
    }
    override fun requestDefaultHome() {
        calls += "requestDefaultHome"
    }
    override fun openNotificationAccess() {
        calls += "openNotificationAccess"
    }
}
