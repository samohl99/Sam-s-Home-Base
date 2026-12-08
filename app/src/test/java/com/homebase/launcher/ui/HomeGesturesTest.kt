package com.homebase.launcher.ui

import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.dnd.DragAndDropTest
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.LiveLayoutActions
import com.homebase.launcher.widgets.FakeWidgetHost
import com.homebase.launcher.widgets.LocalWidgetHost
import com.homebase.launcher.widgets.WidgetFixtures
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * Home-level gestures through the real home screen on an S26+-sized screen: what a long press
 * followed by a move does, sideways swipes on the dock and dots, long presses on placeholders and
 * page-3 folders, the page dots for TalkBack, the dock without an app, edit mode's crossfade and
 * double tap to turn off the screen. Screenshots: app/build/screenshots/gestures_*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class HomeGesturesTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val ui = HomeUiState()
    private val host = FakeWidgetHost()
    private val haptics = RecordingHaptics()
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private var actions: RecordingActions = RecordingActions()

    /** Times the screen was turned off by a double tap; [screenOffWorks] says whether that's allowed. */
    private var screenOffs = 0
    private var screenOffWorks = true

    private fun show(
        layout: HomeLayout = Fixtures.layout(),
        settings: HomeSettings = HomeSettings(),
        page: Int = 0,
        live: LiveLayoutActions? = null,
    ) {
        val fixed = Fixtures.model(layout = layout, settings = settings)
        if (live != null) actions = live
        compose.setContent {
            pagerState = rememberPagerState(initialPage = page, pageCount = { HomePages.pageCount((live?.model ?: fixed).layout, ui) })
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWidgetHost provides host, LocalHapticFeedback provides haptics) {
                HomeScreenContent(
                    model = live?.model ?: fixed,
                    ui = ui,
                    pagerState = pagerState,
                    actions = actions,
                    lockScreen = {
                        if (screenOffWorks) screenOffs++
                        screenOffWorks
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = StatusBar, bottom = GestureBar),
                )
            }
        }
        compose.waitForIdle()
    }

    // ---- Fingers ----

    private var finger = Offset.Zero

    /** Puts a finger down on [at] and keeps it still past the long-press timeout. */
    private fun pressAndHold(at: Offset) {
        finger = at
        compose.onRoot().performTouchInput { down(at) }
        compose.mainClock.advanceTimeBy(700)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        compose.waitForIdle()
    }

    /** Slides the held finger to [to] in small steps, like a real finger. */
    private fun moveFinger(to: Offset, steps: Int = 12) {
        val from = finger
        compose.onRoot().performTouchInput {
            for (i in 1..steps) moveTo(from + (to - from) * (i / steps.toFloat()), delayMillis = 16)
        }
        finger = to
        compose.waitForIdle()
    }

    private fun release() {
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    private fun longPressAt(at: Offset) {
        pressAndHold(at)
        release()
    }

    /** Two taps on [at], [gapMillis] apart (from the first lifting to the second going down). */
    private fun tapTwice(at: Offset, gapMillis: Long) {
        compose.onRoot().performTouchInput {
            click(at)
            advanceEventTime(gapMillis)
            click(at)
        }
        compose.waitForIdle()
    }

    // ---- Where things are (root px) ----

    private val rootWidth: Float get() = compose.onRoot().fetchSemanticsNode().size.width.toFloat()

    /** Empty space on page 1, between the widget slot and the ring (as HomeScreenTest). */
    private val emptySpace: Offset get() = with(compose.density) { Offset(rootWidth / 2f, 215.dp.toPx()) }

    /** The bounds of the only item described as [label] on screen (pages off screen are composed too). */
    private fun boundsOf(label: String): Rect {
        val width = rootWidth
        val onScreen = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes()
            .map { it.boundsInRoot }
            .filter { !it.isEmpty && it.center.x in 0f..width }
        check(onScreen.size == 1) { "$label on screen: $onScreen" }
        return onScreen.single()
    }

    private fun textCenter(text: String): Offset =
        compose.onAllNodesWithText(text).fetchSemanticsNodes().single().boundsInRoot.center

    /** The middle of a ring app's icon (the item is the icon, 1.45 times as wide, then the label). */
    private fun ringIcon(label: String): Offset {
        val b = boundsOf(label)
        return Offset(b.center.x, b.top + b.width / 1.45f / 2f)
    }

    private fun str(id: Int, vararg args: Any): String = context.getString(id, *args)

    // Two ring pages and the fixture layout's one grid page.
    private fun pageLabel(page: Int) = str(R.string.drawer_page, page, 3)

    // ---- F01, F16: a long press, then the finger moves ----

    @Test
    fun longPressOnEmptySpace_thenMovingUp_staysInEditMode_withoutTheAppsScreen() {
        show()
        pressAndHold(emptySpace)
        assertTrue(ui.editMode)
        // One UI vibrates as edit mode opens (like every other long press).
        assertEquals(listOf(HapticFeedbackType.LongPress), haptics.types)

        moveFinger(emptySpace - Offset(0f, with(compose.density) { 300.dp.toPx() }))
        assertEquals(0f, ui.drawer.progress)
        release()
        assertTrue(ui.editMode)
        assertFalse(ui.drawer.isVisible)
    }

    @Test
    fun longPressOnEmptySpace_thenMovingDown_leavesTheNotificationPanelClosed() {
        show()
        pressAndHold(emptySpace)
        assertTrue(ui.editMode)
        moveFinger(emptySpace + Offset(0f, with(compose.density) { 300.dp.toPx() }))
        release()
        assertTrue(actions.calls.none { it == "expandNotifications" })
        assertTrue(ui.editMode)
    }

    @Test
    fun longPressOnAnApp_thenMovingUp_keepsTheAppsScreenClosed() {
        show()
        pressAndHold(ringIcon("A1"))
        assertEquals("A1", ui.popup?.app?.label)
        moveFinger(finger - Offset(0f, with(compose.density) { 250.dp.toPx() }))
        assertEquals(0f, ui.drawer.progress)
        release()
        assertFalse(ui.drawer.isVisible)
        assertTrue(actions.calls.none { it == "expandNotifications" })
    }

    @Test
    fun quickSwipesStillOpenTheAppsScreenAndTheNotificationPanel() {
        show()
        val up = with(compose.density) { 160.dp.toPx() }
        compose.onRoot().performTouchInput { swipe(emptySpace, emptySpace - Offset(0f, up), durationMillis = 150) }
        compose.waitForIdle()
        assertTrue(ui.drawer.isOpen)
        compose.runOnUiThread { ui.drawer.snapClosed() }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipe(emptySpace, emptySpace + Offset(0f, up * 2), durationMillis = 200) }
        compose.waitForIdle()
        assertEquals(listOf("expandNotifications"), actions.calls)
    }

    @Test
    fun pinchIn_opensEditMode_withAHapticTick() {
        show()
        val y = emptySpace.y
        val cx = rootWidth / 2f
        val far = with(compose.density) { 120.dp.toPx() }
        val near = with(compose.density) { 30.dp.toPx() }
        compose.onRoot().performTouchInput {
            down(0, Offset(cx - far, y))
            down(1, Offset(cx + far, y))
            for (i in 1..10) {
                val d = far + (near - far) * i / 10f
                updatePointerTo(0, Offset(cx - d, y))
                updatePointerTo(1, Offset(cx + d, y))
                move()
            }
            up(0)
            up(1)
        }
        compose.waitForIdle()
        assertTrue(ui.editMode)
        assertEquals(listOf(HapticFeedbackType.GestureThresholdActivate), haptics.types)
    }

    // ---- F03: sideways swipes on the dock and the dots ----

    @Test
    fun sidewaysSwipeOnTheDock_turnsThePage_withoutLaunchingOrAMenu() {
        show()
        val y = boundsOf("D1").center.y
        compose.onRoot().performTouchInput { swipe(Offset(width * 0.85f, y), Offset(width * 0.1f, y), durationMillis = 200) }
        compose.waitForIdle()
        assertEquals(1, pagerState.currentPage)
        assertTrue(actions.launched.isEmpty())
        assertNull(ui.popup)
        assertFalse(ui.editMode)

        // And back: the swipe follows the finger both ways.
        compose.onRoot().performTouchInput { swipe(Offset(width * 0.1f, y), Offset(width * 0.85f, y), durationMillis = 200) }
        compose.waitForIdle()
        assertEquals(0, pagerState.currentPage)

        // Dock apps still open with a tap.
        compose.onNodeWithContentDescription("D1").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(listOf("D1"), actions.launched)
    }

    @Test
    fun sidewaysSwipeOnThePageDots_turnsThePage() {
        show()
        val y = compose.onNodeWithContentDescription(pageLabel(1)).fetchSemanticsNode().boundsInRoot.center.y
        compose.onRoot().performTouchInput { swipe(Offset(width * 0.85f, y), Offset(width * 0.1f, y), durationMillis = 200) }
        compose.waitForIdle()
        assertEquals(1, pagerState.currentPage)
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun sidewaysSwipeOnTheDock_doesNothingWhileTheAppsScreenIsOpen() {
        show()
        val y = boundsOf("D1").center.y
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipe(Offset(width * 0.85f, y), Offset(width * 0.1f, y), durationMillis = 200) }
        compose.waitForIdle()
        assertEquals(0, pagerState.currentPage)
    }

    // ---- F44: the page dots for TalkBack ----

    @Test
    fun pageDots_sayWhichPageShows_andAnnounceTheNewOne() {
        show()
        val dots = compose.onNodeWithContentDescription(pageLabel(1)).fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, dots.config.getOrNull(SemanticsProperties.LiveRegion))
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(HomePages.WIDGET_PAGE) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(pageLabel(3)).assertExists()
        assertTrue(compose.onAllNodesWithContentDescription(pageLabel(1)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "es-rES-w384dp-h832dp-420dpi")
    fun pageDots_speakSpanish() {
        show()
        compose.onNodeWithContentDescription("Página 1 de 3").assertExists()
    }

    // ---- F17: the dock without an app ----

    @Test
    fun dockWithAnEmptySlot_showsNoPlaceholder_andCentresTheOtherAppsEvenly() {
        val dock = Fixtures.dockApps.map { it.key }.toMutableList<String?>().apply { this[1] = null }
        show(layout = Fixtures.layout().copy(dock = dock))
        compose.onRoot().saveAs("gestures_1_dock_three_apps")

        // No dashed "+" box: the empty slot isn't on screen at all.
        assertTrue(compose.onAllNodesWithContentDescription(str(R.string.dock_add_app)).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithContentDescription("D2").fetchSemanticsNodes().isEmpty())
        // Three apps share the dock's width evenly, the middle one in the middle of the screen.
        val dp = compose.density.density
        val centres = listOf("D1", "D3", "D4").map { boundsOf(it).center.x / dp }
        val cell = (384f - 2 * 12f) / 3f
        centres.forEachIndexed { i, x -> assertEquals(12f + cell * (i + 0.5f), x, 1f) }
        assertEquals(192f, centres[1], 1f)

        // TalkBack can still fill the slot: the dock's apps offer "Add app to dock".
        val node = compose.onNodeWithContentDescription("D1").fetchSemanticsNode()
        val add = node.config[SemanticsActions.CustomActions].single { it.label == str(R.string.dock_add_app) }
        compose.runOnUiThread { add.action() }
        compose.waitForIdle()
        assertEquals(SheetRequest.PickApp(PickPurpose.DockSlot(1)), ui.sheet)
    }

    @Test
    fun emptyDock_showsNothing_butTalkBackCanAddAnApp() {
        show(layout = Fixtures.layout().copy(dock = List(HomeLayout.DOCK_SLOTS) { null }))
        Fixtures.dockApps.forEach { app ->
            assertTrue(compose.onAllNodesWithContentDescription(app.label).fetchSemanticsNodes().isEmpty())
        }
        compose.onNodeWithContentDescription(str(R.string.dock_add_app)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(SheetRequest.PickApp(PickPurpose.DockSlot(0)), ui.sheet)
    }

    @Test
    fun whileDragging_theEmptyDockSlotTakesAnApp() {
        val dock = Fixtures.dockApps.map { it.key }.toMutableList<String?>().apply { this[1] = null }
        val live = LiveLayoutActions(layout = WidgetFixtures.layout(DragAndDropTest.Page3).copy(dock = dock))
        show(live = live)
        val dockY = boundsOf("D1").center.y
        pressAndHold(ringIcon("A1"))
        // Over the second of four equal slots: the empty one shows again while something is dragged.
        val slot1 = with(compose.density) { Offset((12.dp + 90.dp * 1.5f).toPx(), dockY) }
        moveFinger(slot1, steps = 20)
        assertEquals(Hover.Drop(DropSpot.Dock(1)), ui.dnd.hover)
        compose.onRoot().saveAs("gestures_2_dock_drag_into_empty_slot")
        release()
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        assertEquals(Fixtures.ringA[0].key, live.layout.dock[1])
        assertNull(ui.dnd.session)
    }

    // ---- F07: long press on placeholders and page-3 folders ----

    @Test
    fun longPressOnTheEmptyWidgetSlot_opensEditMode_notThePicker() {
        show()
        longPressAt(textCenter(str(R.string.widgets_slot_add)))
        assertTrue(ui.editMode)
        assertNull(ui.sheet)
        assertEquals(listOf(HapticFeedbackType.LongPress), haptics.types)
    }

    @Test
    fun longPressOnTheEmptyPageHint_opensEditMode_notThePicker() {
        show(page = HomePages.WIDGET_PAGE)
        longPressAt(textCenter(str(R.string.widgets_page_empty)))
        assertTrue(ui.editMode)
        assertNull(ui.sheet)
        assertEquals(listOf(HapticFeedbackType.LongPress), haptics.types)
    }

    @Test
    fun tapsOnThePlaceholders_stillOpenThePicker() {
        show()
        compose.onRoot().performTouchInput { click(textCenter(str(R.string.widgets_slot_add))) }
        compose.waitForIdle()
        assertEquals(SheetRequest.Widgets(WidgetTarget.SLOT), ui.sheet)
        assertFalse(ui.editMode)
    }

    @Test
    fun longPressOnAPage3Folder_opensEditMode_notTheFolder() {
        show(layout = WidgetFixtures.layout(), page = HomePages.WIDGET_PAGE)
        longPressAt(boundsOf("Social").let { Offset(it.center.x, it.top + with(compose.density) { 30.dp.toPx() }) })
        assertTrue(ui.editMode)
        assertNull(ui.folder)
        assertNull(ui.sheet)
        assertEquals(listOf(HapticFeedbackType.LongPress), haptics.types)
    }

    @Test
    fun page3Folder_longPressThenMove_stillPicksItUp() {
        val live = LiveLayoutActions()
        show(live = live, page = HomePages.WIDGET_PAGE)
        pressAndHold(boundsOf("Social").let { Offset(it.center.x, it.top + with(compose.density) { 30.dp.toPx() }) })
        assertTrue(ui.editMode)
        // Page 3 is shrunk in edit mode: aim at free cell (3, 5) as it shows now.
        val target = editModePoint(gridPoint(3.5f, 5.5f))
        moveFinger(target, steps = 20)
        assertEquals(Hover.Drop(DropSpot.Cell(3, 5)), ui.dnd.hover)
        release()
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        val folder = live.layout.gridItems.single { it.id == "item:folder" }
        assertEquals(3 to 5, folder.x to folder.y)
    }

    /** The point at grid position (x, y) of page 3 (cell corners at whole numbers), in screen px, as WidgetPageTest. */
    private fun gridPoint(x: Float, y: Float): Offset = with(compose.density) {
        val cellW = (384.dp - 24.dp) / 4
        val pageTop = StatusBar + 4.dp
        val cellH = (832.dp - StatusBar - GestureBar - 32.dp - 104.dp - 8.dp) / 6
        Offset((12.dp + cellW * x).toPx(), (pageTop + cellH * y).toPx())
    }

    /** Where [p] (on a full-size page) shows in edit mode: pages shrink to 80 % around their middle. */
    private fun editModePoint(p: Offset): Offset = with(compose.density) {
        val middle = Offset(192.dp.toPx(), (StatusBar + (832.dp - StatusBar - GestureBar - 32.dp - 104.dp) / 2).toPx())
        middle + (p - middle) * 0.8f
    }

    // ---- F41: edit mode's crossfade is unchanged ----

    @Test
    fun editMode_crossfadesDockAndButtons_thenShowsOnlyTheButtons() {
        show()
        val wallpaper = str(R.string.edit_wallpaper)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { ui.editMode = true }
        frames(150)
        // Halfway: both show, fading into each other.
        compose.onNodeWithContentDescription("D1").assertExists()
        assertEquals(1, compose.onAllNodesWithText(wallpaper).fetchSemanticsNodes().size)
        frames(400)
        assertTrue(compose.onAllNodesWithContentDescription("D1").fetchSemanticsNodes().isEmpty())
        assertEquals(1, compose.onAllNodesWithText(wallpaper).fetchSemanticsNodes().size)
        compose.onRoot().saveAs("gestures_3_edit_mode")

        compose.runOnUiThread { ui.editMode = false }
        frames(600)
        compose.onNodeWithContentDescription("D1").assertExists()
        assertTrue(compose.onAllNodesWithText(wallpaper).fetchSemanticsNodes().isEmpty())
        compose.mainClock.autoAdvance = true
    }

    /** Runs [millis] of frames one by one (with the clock paused), so animations step as on a phone. */
    private fun frames(millis: Long) {
        repeat((millis / 16).toInt()) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }

    // ---- F34: double tap to turn off the screen ----

    @Test
    fun doubleTapOnEmptySpace_withTheSettingOn_turnsTheScreenOff() {
        show(settings = HomeSettings(doubleTapToSleep = true))
        tapTwice(emptySpace, gapMillis = 100)
        assertEquals(1, screenOffs)
        assertFalse(ui.editMode)
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun doubleTap_withTheSettingOff_doesNothing() {
        show()
        tapTwice(emptySpace, gapMillis = 100)
        assertEquals(0, screenOffs)
    }

    @Test
    fun slowTaps_farApartTaps_andTapsOnApps_areNotDoubleTaps() {
        show(settings = HomeSettings(doubleTapToSleep = true))
        tapTwice(emptySpace, gapMillis = 600)
        compose.onRoot().performTouchInput {
            click(emptySpace)
            advanceEventTime(100)
            click(emptySpace + Offset(0f, 150.dp.toPx()))
        }
        compose.waitForIdle()
        assertEquals(0, screenOffs)

        // A ring app's taps open it; they don't turn the screen off.
        compose.mainClock.advanceTimeBy(1000)
        tapTwice(ringIcon("A1"), gapMillis = 100)
        assertEquals(0, screenOffs)
        assertEquals(listOf("A1", "A1"), actions.launched)
    }

    @Test
    fun doubleTapInEditMode_onlyLeavesIt() {
        show(settings = HomeSettings(doubleTapToSleep = true))
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        tapTwice(emptySpace, gapMillis = 100)
        assertFalse(ui.editMode)
        assertEquals(0, screenOffs)
    }

    @Test
    fun doubleTap_withoutTheAccessibilityService_saysWhereToTurnItOn() {
        screenOffWorks = false
        show(settings = HomeSettings(doubleTapToSleep = true))
        tapTwice(emptySpace, gapMillis = 100)
        assertEquals(str(R.string.double_tap_sleep_needs_access), ShadowToast.getTextOfLatestToast())
        val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertNotNull(opened)
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, opened.action)
    }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
    }
}

/** Records every haptic the home screen plays. */
private class RecordingHaptics : HapticFeedback {
    val types = mutableListOf<HapticFeedbackType>()

    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        types += hapticFeedbackType
    }
}
