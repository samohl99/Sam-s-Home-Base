package com.homebase.launcher.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SettingsStore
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
 * "Double tap to turn off screen" in Home settings, in Spanish on an S26+-sized screen: the switch
 * saves, survives a restart, and asks for Home Base's accessibility service when that's off.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "es-rES-w384dp-h832dp-420dpi")
class DoubleTapToSleepSettingsTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val store = SettingsStore(context)
    private val system = ScreenLockSystem()

    private val saved get() = store.state.value

    private fun str(@StringRes id: Int): String = context.getString(id)

    private fun show() {
        compose.setContent {
            val settings by store.state.collectAsState()
            CompositionLocalProvider(LocalSettingsInsets provides WindowInsets(top = 39.dp, bottom = 17.dp)) {
                OneUiTheme(dark = false) {
                    HomeSettingsApp(
                        settings = settings,
                        status = SettingsStatus(),
                        apps = { MutableStateFlow<List<AppEntry>?>(emptyList()) },
                        onUpdate = store::update,
                        system = system,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun switchRow(): SemanticsNodeInteraction {
        val title = str(R.string.settings_double_tap_sleep)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(title))
        return compose.onNodeWithText(title)
    }

    @Test
    fun isOffByDefault_andSurvivesARestart() {
        assertFalse(HomeSettings().doubleTapToSleep)
        store.update { it.copy(doubleTapToSleep = true) }
        assertTrue(SettingsStore(context).state.value.doubleTapToSleep) // a fresh store reads the saved file
        store.update { it.copy(doubleTapToSleep = false) }
        assertFalse(SettingsStore(context).state.value.doubleTapToSleep)
    }

    @Test
    fun switch_withTheServiceOn_savesWithoutAsking() {
        show()
        assertEquals("Doble toque para apagar la pantalla", str(R.string.settings_double_tap_sleep))
        val row = switchRow()
        row.assertIsOff()
        row.performClick()
        compose.waitForIdle()
        assertTrue(saved.doubleTapToSleep)
        row.assertIsOn()
        assertEquals(0, compose.onAllNodesWithTextCount(str(R.string.double_tap_sleep_access_title)))
        assertTrue(system.calls.isEmpty())

        row.performClick()
        assertFalse(saved.doubleTapToSleep)
    }

    @Test
    fun switch_withTheServiceOff_explainsThenOpensAccessibilitySettings() {
        system.serviceOn = false
        show()
        switchRow().performClick()
        compose.waitForIdle()
        assertTrue(saved.doubleTapToSleep)
        compose.onNodeWithText(str(R.string.double_tap_sleep_access_title)).assertExists()
        compose.onRoot().saveAs("settings_double_tap_sleep_dialog")

        compose.onNodeWithText(str(R.string.settings_access_go)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("openAccessibilitySettings"), system.calls)
        assertTrue(saved.doubleTapToSleep)
        assertEquals(0, compose.onAllNodesWithTextCount(str(R.string.double_tap_sleep_access_title)))
    }

    @Test
    fun switch_withTheServiceOff_cancelled_turnsItBackOff() {
        system.serviceOn = false
        show()
        switchRow().performClick()
        compose.onNodeWithText(str(R.string.settings_cancel)).performClick()
        compose.waitForIdle()
        assertFalse(saved.doubleTapToSleep)
        assertTrue(system.calls.isEmpty())
        switchRow().assertIsOff()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int {
        waitForIdle()
        return onAllNodes(hasText(text)).fetchSemanticsNodes().size
    }
}

/** Settings' system screens, with Home Base's screen-off service on or off. */
private class ScreenLockSystem : SettingsSystem {
    var serviceOn = true
    val calls = mutableListOf<String>()

    override fun screenLockOn(): Boolean = serviceOn

    override fun openAccessibilitySettings() {
        calls += "openAccessibilitySettings"
    }
}
