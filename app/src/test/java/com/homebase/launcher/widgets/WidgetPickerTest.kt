package com.homebase.launcher.widgets

import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.Refs
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/** The widget picker sheet over the real home screen, with a fixed catalog of fake providers. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class WidgetPickerTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val actions = WidgetRecordingActions()
    private val host = FakeWidgetHost()

    private fun show(
        request: SheetRequest.Widgets = SheetRequest.Widgets(WidgetTarget.PAGE),
        layout: HomeLayout = WidgetFixtures.layout(items = emptyList()),
        page: Int = if (request.target == WidgetTarget.SLOT) 0 else HomePages.WIDGET_PAGE,
    ) {
        val model: HomeModel = Fixtures.model(layout = layout)
        ui.sheet = request
        compose.setContent {
            val pagerState = rememberPagerState(initialPage = page, pageCount = { HomePages.pageCount(model.layout, ui) })
            CompositionLocalProvider(LocalWidgetHost provides host) {
                HomeScreenContent(
                    model = model,
                    ui = ui,
                    pagerState = pagerState,
                    actions = actions,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = StatusBar, bottom = GestureBar),
                )
            }
        }
        compose.waitForIdle()
    }

    private fun openApp(label: String) {
        compose.onNodeWithText(label).performClick()
        compose.waitForIdle()
    }

    @Test
    fun screenshots() {
        show()
        compose.onRoot().saveAs("widgets_7_picker_list")
        openApp("Calendario")
        compose.onNodeWithText("Agenda").performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("widgets_8_picker_app_detail")
    }

    @Test
    @Config(qualifiers = "es-w384dp-h832dp-420dpi")
    fun screenshots_spanish() {
        show(SheetRequest.Widgets(WidgetTarget.SLOT))
        compose.onRoot().saveAs("widgets_9_picker_slot_es")
        openApp("Reloj")
        compose.onNodeWithText("Añadir").assertExists()
        compose.onRoot().saveAs("widgets_10_picker_slot_detail_es")
    }

    @Test
    @Config(qualifiers = "w384dp-h832dp-night-420dpi")
    fun screenshot_dark() {
        show()
        compose.onRoot().saveAs("widgets_11_picker_list_dark")
        openApp("Tiempo")
        compose.onNodeWithText("Previsión").performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("widgets_12_picker_app_detail_dark")
    }

    @Test
    fun listShowsAppsWithWidgetCounts() {
        show()
        compose.onNodeWithText("Widgets").assertExists()
        for (app in listOf("Calendario", "Notas", "Reloj", "Tiempo")) compose.onNodeWithText(app).assertExists()
        compose.onAllNodesWithText("3 widgets").assertCountEquals(2)
        compose.onNodeWithText("2 widgets").assertExists()
        compose.onNodeWithText("1 widget").assertExists()
    }

    @Test
    fun searchFiltersByAppOrWidgetNameIgnoringAccents() {
        show()
        compose.onNode(hasSetTextAction()).performTextInput("analogico")
        compose.waitForIdle()
        compose.onNodeWithText("Reloj").assertExists()
        compose.onNodeWithText("1 widget").assertExists()
        compose.onNodeWithText("Calendario").assertDoesNotExist()
        compose.onNodeWithText("Tiempo").assertDoesNotExist()

        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("zzz")
        compose.waitForIdle()
        compose.onNodeWithText("No results found").assertExists()
    }

    @Test
    fun appDetailShowsWidgetsWithSizes() {
        show()
        openApp("Calendario")
        compose.onNodeWithText("Calendario mensual").assertExists()
        compose.onNodeWithText("4 x 4").assertExists()
        compose.onNodeWithText("4 x 2").assertExists()
        compose.onNodeWithText("2 x 2").assertExists()
        compose.onNodeWithText("Consulta tu mes de un vistazo").assertExists()
        // Nothing is selected yet, so there's no Add button.
        compose.onNodeWithText("Add").assertDoesNotExist()

        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Notas").assertExists()
    }

    @Test
    fun selectingAndAddingPlacesTheWidgetAndClosesThePicker() {
        show()
        openApp("Calendario")
        compose.onNodeWithText("Agenda").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()
        assertEquals(listOf("test.Agenda:PAGE:4x2"), actions.added)
        assertNull(ui.sheet)
    }

    @Test
    fun aBigWidgetShrinksToFitWhatIsFree() {
        // Rows 0-2 are taken: a 4 x 4 calendar only fits as 4 x 3 (it can shrink to its minimum, 4 x 3 here).
        val taken = listOf(GridItem("item:clock", Refs.widget(WidgetFixtures.CLOCK), 0, 0, 4, 3))
        show(layout = WidgetFixtures.layout(items = taken))
        openApp("Calendario")
        compose.onNodeWithText("Calendario mensual").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()
        assertEquals(1, actions.added.size)
        assertTrue(actions.added.single(), actions.added.single().startsWith("test.Month:PAGE:4x3"))
    }

    // Since grid pages can be added (F10), a full page no longer refuses the widget: it's added at
    // its preferred size, for a new page (the placement appends one).
    @Test
    fun aFullPageAddsTheWidgetForANewPage() {
        val full = (0 until 6).flatMap { y -> (0 until 4).map { x -> GridItem("item:$x,$y", Fixtures.others[(y * 4 + x) % 24].key, x, y) } }
        show(layout = WidgetFixtures.layout(items = full))
        openApp("Notas")
        // A single widget is selected straight away.
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()
        assertEquals(listOf("test.Note:PAGE:2x2"), actions.added)
        assertNull(ShadowToast.getTextOfLatestToast())
        assertNull(ui.sheet)
    }

    @Test
    fun theSlotOffersOnlyOneRowWidgetsAndAddsThemAt4x1() {
        show(SheetRequest.Widgets(WidgetTarget.SLOT))
        compose.onNodeWithText("One-row widgets for the space above the ring").assertExists()
        compose.onNodeWithText("Reloj").assertExists()
        compose.onNodeWithText("Tiempo").assertExists()
        compose.onNodeWithText("Calendario").assertDoesNotExist()
        compose.onNodeWithText("Notas").assertDoesNotExist()
        compose.onAllNodesWithText("1 widget").assertCountEquals(2)

        openApp("Reloj")
        compose.onNodeWithText("Reloj digital").assertExists()
        compose.onNodeWithText("Reloj dual").assertDoesNotExist()
        compose.onNodeWithText("4 x 1").assertExists()
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()
        assertEquals(listOf("test.Digital:SLOT:4x1"), actions.added)
        assertNull(ui.sheet)
    }

    @Test
    fun anAppsOwnRequestOpensStraightOnItsWidgets() {
        show(SheetRequest.Widgets(WidgetTarget.PAGE, packageName = "test.weather", user = Process.myUserHandle()))
        compose.onNodeWithText("Previsión").assertExists()
        compose.onNodeWithText("Tiempo actual").assertExists()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Calendario").assertDoesNotExist()

        // Back from the app's page closes the picker (there's no list behind it).
        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.waitForIdle()
        assertNull(ui.sheet)
        assertTrue(actions.added.isEmpty())
    }

    @Test
    fun tappingTheDimmedHomeScreenCloses() {
        show()
        // The scrim shows in the strip above the sheet's top edge.
        compose.onRoot().performTouchInput { click(Offset(centerX, (StatusBar + 4.dp).toPx())) }
        compose.waitForIdle()
        assertNull(ui.sheet)
    }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
    }
}
