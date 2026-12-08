package com.homebase.launcher.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.HomeSettings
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
 * The settings this round adds, in Spanish: "Add new apps to Home screen" (on by default), "Show
 * Apps screen button on Home screen" (off by default), the notification access card at the top of
 * the main page while badges wait for access, and About's list of what isn't included.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "es-rES-w384dp-h832dp-420dpi")
class HomeSettingsAdditionsTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val store = SettingsStore(context)
    private val system = RecordingSystem()
    private val apps = MutableStateFlow<List<AppEntry>?>(Fixtures.allApps)
    private var status by mutableStateOf(SettingsStatus(isDefaultHome = true, notificationAccess = true, versionName = "0.1-stage1"))

    private val saved get() = store.state.value

    private fun str(@StringRes id: Int): String = context.getString(id)

    private fun show(vararg pages: SettingsPage = arrayOf(SettingsPage.MAIN)) {
        compose.setContent {
            val nav = rememberSettingsNav(*pages)
            val settings by store.state.collectAsState()
            CompositionLocalProvider(LocalSettingsInsets provides WindowInsets(top = 39.dp, bottom = 17.dp)) {
                OneUiTheme(dark = false) {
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

    private fun switch(@StringRes title: Int): SemanticsNodeInteraction {
        val matcher = hasText(str(title)) and isToggleable()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(matcher)
        return compose.onNode(matcher)
    }

    @Test
    fun defaults_addNewAppsOn_appsButtonOff() {
        assertTrue(HomeSettings().addNewAppsToHome)
        assertFalse(HomeSettings().showAppsButton)
        show()
        switch(R.string.settings_add_new_apps).assertIsOn()
        switch(R.string.settings_show_apps_button).assertIsOff()
        assertEquals("Añadir aplicaciones nuevas a Inicio", str(R.string.settings_add_new_apps))
    }

    @Test
    fun switches_save_andSurviveANewStore() {
        show()
        switch(R.string.settings_add_new_apps).performClick()
        compose.waitForIdle()
        assertFalse(saved.addNewAppsToHome)
        switch(R.string.settings_add_new_apps).assertIsOff()

        switch(R.string.settings_show_apps_button).performClick()
        compose.waitForIdle()
        assertTrue(saved.showAppsButton)
        switch(R.string.settings_show_apps_button).assertIsOn()
        compose.onRoot().saveAs("settings_20_layout_switches")

        // Saved: a new store (the next start) reads them back.
        val again = SettingsStore(context).state.value
        assertFalse(again.addNewAppsToHome)
        assertTrue(again.showAppsButton)
    }

    @Test
    fun badgesWaitingForAccess_cardAtTheTop_opensNotificationAccess() {
        status = status.copy(notificationAccess = false)
        show()
        // Above everything else: the first thing on the main page.
        val title = compose.onNodeWithText(str(R.string.settings_access_title), useUnmergedTree = true)
        val firstRow = compose.onNodeWithText(str(R.string.settings_home_grid), useUnmergedTree = true)
        assertTrue(title.fetchSemanticsNode().boundsInRoot.bottom < firstRow.fetchSemanticsNode().boundsInRoot.top)
        // With what to do when Android says the setting is restricted.
        compose.onNodeWithText(str(R.string.settings_access_restricted_hint), substring = true).assertExists()
        compose.onRoot().saveAs("settings_21_access_card")

        compose.onNodeWithText(str(R.string.settings_access_allow)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("openNotificationAccess"), system.calls)
    }

    @Test
    fun accessCard_onlyWhileBadgesAreOnWithoutAccess() {
        // Access allowed: no card.
        show()
        assertTrue(compose.onAllNodesWithText(str(R.string.settings_access_title)).fetchSemanticsNodes().isEmpty())

        // Badges off: nothing to allow access for.
        status = status.copy(notificationAccess = false)
        store.update { it.withBadges(false) }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText(str(R.string.settings_access_title)).fetchSemanticsNodes().isEmpty())

        // Badges on again, still no access: the card comes back.
        store.update { it.withBadges(true) }
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.settings_access_title)).assertExists()

        // Allowed in Settings meanwhile (the screen re-reads the status on resume): gone.
        status = status.copy(notificationAccess = true)
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText(str(R.string.settings_access_title)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun about_saysWhichOneUiSettingsAreNotIncluded() {
        show(SettingsPage.MAIN, SettingsPage.ABOUT)
        compose.onNode(hasText(str(R.string.settings_about_not_included))).assertExists()
        assertTrue(str(R.string.settings_about_not_included).startsWith("No incluido:"))
        compose.onRoot().saveAs("settings_22_about_not_included")
    }
}
