package com.homebase.launcher

import android.app.NotificationManager
import android.content.ComponentName
import android.provider.Settings
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import com.homebase.launcher.badges.BadgeAccess
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.testing.saveAs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Badges are on by default but count notifications only with notification access, which only the
 * user can allow: the home screen asks once, in a One UI dialog, and "Go to Settings" opens Home
 * Base's own notification access page. The real MainActivity, with Robolectric's notification
 * manager (access not allowed).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class BadgeAccessPromptTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val activity get() = compose.activity
    private val graph get() = LauncherGraph.get(activity)

    private val title = "Allow notification access"

    private fun promptShows(): Boolean = compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()

    private fun waitForPrompt() = compose.waitUntil(5_000) { promptShows() }

    /**
     * Leaves and comes back to the home screen (onPause, onResume), then waits until the access
     * check that onResume starts (off the main thread) has finished and the screen shows its answer.
     */
    private fun comeBack() {
        val checks = activity.badgeAccessChecks
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) { activity.badgeAccessChecks > checks }
        compose.waitForIdle()
    }

    @Test
    fun shouldAsk_onlyWithBadgesOn_noAccess_notAskedBefore() {
        val on = HomeSettings()
        val off = HomeSettings(badgeStyle = BadgeStyle.OFF)
        assertTrue(MainActivity.shouldAskBadgeAccess(on, granted = false, asked = false))
        assertFalse(MainActivity.shouldAskBadgeAccess(on, granted = true, asked = false))
        assertFalse(MainActivity.shouldAskBadgeAccess(on, granted = false, asked = true))
        assertFalse(MainActivity.shouldAskBadgeAccess(off, granted = false, asked = false))
    }

    @Test
    fun goToSettings_opensHomeBasesNotificationAccessPage_andDoesntAskAgain() {
        waitForPrompt()
        compose.onRoot().saveAs("badge_prompt_1_home")
        shadowOf(activity).clearNextStartedActivities()

        compose.onNodeWithText("Go to Settings").performClick()
        compose.waitForIdle()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, started.action)
        assertEquals(
            BadgeAccess.component(activity).flattenToString(),
            started.getStringExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME),
        )
        assertFalse(promptShows())
        assertTrue(graph.settings.badgeAccessAsked)

        // Back from Settings without allowing it: not asked again (Home settings show a card instead).
        comeBack()
        assertFalse(promptShows())
    }

    @Test
    fun cancel_closesIt_leavesBadgesOn_andDoesntAskAgain() {
        waitForPrompt()
        shadowOf(activity).clearNextStartedActivities()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertFalse(promptShows())
        assertNull(shadowOf(activity).nextStartedActivity)
        assertTrue(graph.settings.badgeAccessAsked)
        assertTrue(graph.settings.state.value.badgesOn)

        comeBack()
        assertFalse(promptShows())
    }

    @Test
    fun accessAllowed_noPrompt() {
        waitForPrompt()
        // Allowed some other way (Settings, adb) while the home screen was away.
        val nm = activity.getSystemService(NotificationManager::class.java)
        NotificationManager::class.java
            .getMethod("setNotificationListenerAccessGranted", ComponentName::class.java, Boolean::class.javaPrimitiveType)
            .invoke(nm, BadgeAccess.component(activity), true)
        comeBack()
        compose.waitUntil(5_000) { !promptShows() }
        assertFalse(graph.settings.badgeAccessAsked)
    }
}
