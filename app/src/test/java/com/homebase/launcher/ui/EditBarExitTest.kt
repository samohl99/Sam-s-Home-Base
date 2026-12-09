package com.homebase.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Leaving edit mode: for the 300 ms its buttons (Wallpaper and style, Themes, Widgets, Settings)
 * fade out over the dock coming back, a tap on a dock app opens that app, never the button that
 * still shows above it, and TalkBack no longer finds the buttons.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class EditBarExitTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val actions = object : RecordingActions() {
        override fun openWallpaperPicker() {
            calls += "wallpaper"
        }
        override fun openThemes() {
            calls += "themes"
        }
    }

    private fun show() {
        val model = Fixtures.model()
        compose.setContent {
            val pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) })
            HomeScreenContent(
                model = model,
                ui = ui,
                pagerState = pagerState,
                actions = actions,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Fixtures.Wallpaper)
                    .padding(top = 39.dp, bottom = 17.dp),
            )
        }
        compose.waitForIdle()
    }

    /** Opens edit mode (fully), then leaves it and stops [frames] frames into the 300 ms fade. */
    private fun leaveEditMode(frames: Int = 5) {
        compose.mainClock.autoAdvance = true
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.edit_wallpaper)).assertExists()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { ui.editMode = false }
        compose.waitForIdle()
        repeat(frames) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    @Test
    fun aDockTap_whileTheButtonsFadeOut_opensTheApp() {
        show()
        // D1 sits under "Wallpaper and style", D3 under "Widgets".
        leaveEditMode()
        compose.onNodeWithContentDescription("D1").performTouchInput { click(center) }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(listOf("D1"), actions.launched)

        leaveEditMode()
        compose.onNodeWithContentDescription("D3").performTouchInput { click(center) }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(listOf("D1", "D3"), actions.launched)

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(actions.calls.none { it == "wallpaper" || it == "themes" || it == "openHomeSettings" })
        assertNull(ui.sheet)
        assertFalse(ui.editMode)
    }

    @Test
    fun theFadingButtons_areOutOfTalkBacksReach() {
        show()
        leaveEditMode()
        listOf(R.string.edit_wallpaper, R.string.edit_themes, R.string.edit_widgets, R.string.edit_settings).forEach { label ->
            compose.onAllNodesWithText(str(label)).assertCountEquals(0)
        }
        // The dock is back for TalkBack at once.
        compose.onNodeWithContentDescription("D2").assertExists()
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun inEditMode_theButtonsStillWork() {
        show()
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.edit_widgets)).performClick()
        compose.waitForIdle()
        assertTrue(ui.sheet is SheetRequest.Widgets)
        compose.runOnUiThread { ui.sheet = null }
        compose.onNodeWithText(str(R.string.edit_wallpaper)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("wallpaper"), actions.calls)
        assertFalse(ui.editMode)
    }

    private fun str(id: Int): String = RuntimeEnvironment.getApplication().getString(id)
}
