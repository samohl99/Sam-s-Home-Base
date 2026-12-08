package com.homebase.launcher.ui.drawer

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.settings.HiddenAppsScreen
import com.homebase.launcher.settings.LocalSettingsInsets
import com.homebase.launcher.settings.OneUiTheme
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.ui.picker.AppGridSheet
import com.homebase.launcher.ui.popup.pickerCell
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The app picker and Settings > Hide apps search like the Apps screen: accents and case ignored,
 * and names starting with the query (or with a word starting with it) before other matches.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class AppSearchScreensTest {

    @get:Rule
    val compose = createComposeRule()

    /** Alphabetical, like HomeModel.apps. "ar" is inside "Cámara" but starts a word of "Mis Archivos". */
    private val apps: List<AppEntry> = Fixtures.fakeApps("X", 5).zip(
        listOf("Ajustes", "Cámara", "Galería", "Mis Archivos", "Teléfono"),
    ) { app, label -> app.copy(label = label) }

    /** True if [first] comes before [second] in a grid read row by row. */
    private fun before(first: Offset, second: Offset): Boolean =
        first.y < second.y - 1f || (kotlin.math.abs(first.y - second.y) <= 1f && first.x < second.x)

    @Test
    fun appPicker_ranksNamesStartingWithTheQueryFirst() {
        compose.setContent { AppGridSheet(title = "Add app", apps = apps, onDismiss = {}) }
        compose.onNode(hasSetTextAction()).performTextInput("AR")
        compose.waitForIdle()
        val archivos = compose.onNode(pickerCell("Mis Archivos")).fetchSemanticsNode().boundsInRoot.center
        val camara = compose.onNode(pickerCell("Cámara")).fetchSemanticsNode().boundsInRoot.center
        // Alphabetically Cámara would come first.
        assertTrue(before(archivos, camara))
        compose.onAllNodes(pickerCell("Ajustes")).assertCountEquals(0)
    }

    @Test
    fun hiddenApps_ranksNamesStartingWithTheQueryFirst() {
        compose.setContent {
            CompositionLocalProvider(LocalSettingsInsets provides WindowInsets(top = 39.dp, bottom = 17.dp)) {
                OneUiTheme(dark = false) {
                    HiddenAppsScreen(apps = { MutableStateFlow(apps) }, hidden = emptySet(), onDone = {}, onBack = {})
                }
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("ar")
        compose.waitForIdle()
        val archivos = compose.onNodeWithContentDescription("Mis Archivos").fetchSemanticsNode().boundsInRoot.center
        val camara = compose.onNodeWithContentDescription("Cámara").fetchSemanticsNode().boundsInRoot.center
        assertTrue(before(archivos, camara))
        compose.onNodeWithContentDescription("Galería").assertDoesNotExist()
    }
}
