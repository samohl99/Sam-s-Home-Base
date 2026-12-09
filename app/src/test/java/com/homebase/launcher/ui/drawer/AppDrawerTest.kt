package com.homebase.launcher.ui.drawer

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.content.Intent
import android.os.UserHandle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * The One UI Apps screen on a Galaxy S26+-sized screen (384 x 832 dp) with fake apps: gestures,
 * search, the More options menu, drag to rearrange, and screenshots in app/build/screenshots/.
 *
 * With [Fixtures.model] the custom order is: folder "Tools", A1, A10, A2..A9, B1, B10, B11, B12,
 * B2..B9, C10 on page 1 (24 items), then C11.. on page 2.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class AppDrawerTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val ui = HomeUiState()
    private val actions = DrawerActions()
    private lateinit var scope: CoroutineScope
    private lateinit var state: AppsScreenState

    private fun showDrawer(model: HomeModel = Fixtures.model(), open: Boolean = true, voice: Boolean = true) {
        // A speech recogniser, so the search pill shows its mic.
        if (voice) addRecogniser()
        compose.setContent {
            scope = rememberCoroutineScope()
            state = remember { AppsScreenState() }
            Box(Modifier.fillMaxSize().background(Fixtures.Wallpaper)) {
                AppsScreen(model, ui, actions, Insets, Modifier.fillMaxSize(), state)
            }
        }
        if (open) {
            compose.runOnUiThread { ui.drawer.open(scope) }
        }
        compose.waitForIdle()
    }

    private fun addRecogniser() {
        val recogniser = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply { packageName = "test.voice"; name = "test.voice.Recognize" }
        }
        shadowOf(RuntimeEnvironment.getApplication().packageManager).addResolveInfoForIntent(DrawerIntents.voiceSearch(), recogniser)
    }

    /** A spot on the page grid with no app on it (between rows 1 and 2), in root px. */
    private fun emptySpot(): Offset = with(compose.density) {
        Offset(192.dp.toPx(), (StatusBar + DrawerDimens.GridTop + 108.dp).toPx())
    }

    private fun center(label: String): Offset =
        compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot.center

    /** The middle of [label]'s icon (the item is icon, gap, label from its top). */
    private fun iconCenter(label: String): Offset = with(compose.density) {
        val b = compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
        Offset(b.center.x, b.top + 30.dp.toPx())
    }

    @Test
    fun screenshots() {
        showDrawer()
        compose.onRoot().saveAs("drawer_1_page1")

        compose.onRoot().performTouchInput { swipeLeft(width * 0.85f, width * 0.15f, durationMillis = 200) }
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_2_page2")

        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("c2")
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_3_search_query")

        compose.onNode(hasSetTextAction()).performTextInput("zzz")
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_4_search_no_results")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_5_menu_open")
        compose.onNodeWithText("Sort").performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_6_sort_menu")
        compose.runOnUiThread { state.menu = null }

        compose.runOnUiThread { ui.drawer.dragBy(-0.45f) }
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_7_half_open")
    }

    @Test
    fun dragging_screenshot() {
        showDrawer()
        val from = iconCenter("A2")
        val over = iconCenter("A6")
        compose.onRoot().performTouchInput {
            down(from)
            move(delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(from + Offset(40f, 10f))
            moveTo(over + Offset(10f, 8f), delayMillis = 50)
            move(delayMillis = 400)
        }
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_8_drag_onto_app")
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    @Test
    fun loading_showsSpinner() {
        val model = buildHomeModel(null, emptyMap(), HomeLayout(), HomeSettings(), emptyMap())
        assertTrue(model.loading)
        showDrawer(model)
        compose.onNodeWithContentDescription("Loading apps").assertExists()
        compose.onRoot().saveAs("drawer_9_loading")
    }

    @Test
    fun swipeDown_closesDrawer() {
        showDrawer()
        assertTrue(ui.drawer.isOpen)
        val start = center("A3")
        compose.onRoot().performTouchInput {
            swipe(start, start + Offset(0f, 320.dp.toPx()), durationMillis = 200)
        }
        compose.waitForIdle()
        assertFalse(ui.drawer.isOpen)
        assertEquals(0f, ui.drawer.progress)
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun shortSlowSwipeDown_staysOpen() {
        showDrawer()
        compose.onRoot().performTouchInput {
            val start = emptySpot()
            swipe(start, start + Offset(0f, 40.dp.toPx()), durationMillis = 1500)
        }
        compose.waitForIdle()
        assertTrue(ui.drawer.isOpen)
        assertEquals(1f, ui.drawer.progress)
    }

    @Test
    fun horizontalSwipe_changesPage_staysOpen() {
        showDrawer()
        compose.onNodeWithContentDescription("C11").assertIsNotDisplayed()
        compose.onRoot().performTouchInput {
            val y = emptySpot().y
            swipe(Offset(width * 0.85f, y), Offset(width * 0.1f, y + 30f), durationMillis = 200)
        }
        compose.waitForIdle()
        assertTrue(ui.drawer.isOpen)
        assertEquals(1f, ui.drawer.progress)
        compose.onNodeWithContentDescription("C11").assertIsDisplayed()
        compose.onNodeWithContentDescription("A1").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("Page 2 of 2").assertExists()
    }

    @Test
    fun reopenedSoonAfterClosing_keepsPage() {
        showDrawer()
        compose.onRoot().performTouchInput { swipeLeft(width * 0.85f, width * 0.15f, durationMillis = 200) }
        compose.waitForIdle()
        compose.runOnUiThread { ui.drawer.snapClosed() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("C11").assertDoesNotExist()
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("C11").assertIsDisplayed()
    }

    @Test
    fun tapApp_launchesIt() {
        showDrawer()
        compose.onNodeWithContentDescription("A1").performClick()
        compose.waitForIdle()
        assertEquals(listOf("A1"), actions.launched)
        assertTrue(ui.drawer.isOpen)
    }

    @Test
    fun longPressApp_opensItsMenu_fromTheAppsScreen() {
        showDrawer()
        compose.onNodeWithContentDescription("A2").performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertEquals("A2", ui.popup?.app?.label)
        assertEquals(ItemSource.Drawer, ui.popup?.source)
        assertTrue(actions.launched.isEmpty())
        assertTrue(ui.drawer.isOpen)
    }

    @Test
    fun tapFolder_opensIt() {
        showDrawer()
        compose.onNodeWithContentDescription("Tools").performClick()
        compose.waitForIdle()
        assertEquals(Fixtures.folder.id, ui.folder?.folderId)
        assertEquals(ItemSource.Drawer, ui.folder?.source)
    }

    @Test
    fun search_ignoresAccentsAndCase_andLaunchesResult() {
        val accented = Fixtures.fakeApps("X", 3, hueOffset = 40f).zip(listOf("Cámara", "Configuración", "Galería")) { app, name ->
            app.copy(label = name)
        }
        showDrawer(modelWith(Fixtures.allApps + accented))
        compose.onNodeWithText("Search").performClick()
        compose.waitForIdle()
        assertTrue(state.searching)
        compose.onNode(hasSetTextAction()).performTextInput("CAMARA")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Cámara").assertIsDisplayed()
        compose.onNodeWithContentDescription("Galería").assertDoesNotExist()
        compose.onNodeWithContentDescription("A1").assertDoesNotExist()
        compose.onNodeWithContentDescription("Cámara").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Cámara"), actions.launched)
    }

    @Test
    fun search_noMatch_offersPlayStore() {
        showDrawer()
        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("nothing like this")
        compose.waitForIdle()
        compose.onNodeWithText("No results found").assertIsDisplayed()
        compose.onNodeWithText("Search Play Store").performClick()
        assertEquals(listOf("store:nothing like this"), actions.calls)
    }

    @Test
    fun back_leavesSearch_thenTheMenu() {
        showDrawer()
        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("a1")
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertFalse(state.searching)
        assertEquals("", state.query.text.toString())
        compose.onNodeWithContentDescription("A1").assertIsDisplayed()

        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertNull(state.menu)
    }

    @Test
    fun voiceSearch_startsRecognizer_andFillsQuery() {
        showDrawer()
        compose.onNodeWithContentDescription("Voice search").performClick()
        compose.waitForIdle()
        val started = shadowOf(compose.activity).peekNextStartedActivityForResult()
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, started?.intent?.action)
        val result = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("b12"))
        compose.runOnUiThread { shadowOf(compose.activity).receiveResult(started!!.intent, Activity.RESULT_OK, result) }
        compose.waitForIdle()
        assertTrue(state.searching)
        assertEquals("b12", state.query.text.toString())
        compose.onNodeWithContentDescription("B12").assertIsDisplayed()
    }

    @Test
    fun noSpeechRecogniser_hidesTheMic() {
        showDrawer(voice = false)
        compose.onNodeWithContentDescription("Voice search").assertDoesNotExist()
        compose.onNodeWithContentDescription("More options").assertExists()
    }

    @Test
    fun moreMenu_sortsCleansUpAndOpensSettings() {
        showDrawer()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Sort").performClick()
        compose.onNodeWithText("Alphabetical order").performClick()
        compose.waitForIdle()
        assertNull(state.menu)

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Clean up pages").performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.waitForIdle()
        assertEquals(listOf("sort:ALPHABETICAL", "cleanUp", "openHomeSettings"), actions.calls)
    }

    @Test
    fun moreMenu_tapOutsideCloses_withoutLaunching() {
        showDrawer()
        val a1 = center("A1")
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose.onRoot().performTouchInput { click(a1) }
        compose.waitForIdle()
        assertNull(state.menu)
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun alphabeticalOrder_hasNoCleanUp() {
        showDrawer(Fixtures.model(layout = Fixtures.layout(drawerSort = DrawerSort.ALPHABETICAL)))
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Clean up pages").assertDoesNotExist()
        compose.onNodeWithText("Sort").performClick()
        compose.onNodeWithText("Alphabetical order").performClick()
        assertTrue(actions.calls.isEmpty()) // already alphabetical
    }

    @Test
    fun longPressThenDrag_movesApp_andClosesItsMenu() {
        showDrawer()
        val from = iconCenter("A2")
        // A6's label, below its icon: a move there makes room rather than making a folder.
        val to = with(compose.density) { iconCenter("A6") + Offset(0f, 46.dp.toPx()) }
        compose.onRoot().performTouchInput {
            down(from)
            move(delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(from + Offset(40f, 0f))
            moveTo(to, delayMillis = 50)
            move(delayMillis = 300)
            up()
        }
        compose.waitForIdle()
        assertNull(ui.popup)
        // A2 is index 3 (Tools, A1, A10, A2, ...); A6 is index 7.
        assertEquals(listOf("move:A1#0:7"), actions.calls)
        assertTrue(actions.launched.isEmpty())
        // Shown in its new place right away.
        val a2 = center("A2")
        val a5 = center("A5")
        assertTrue(a2.x > a5.x)
    }

    @Test
    fun dropAppOnApp_makesFolder() {
        showDrawer()
        val from = iconCenter("A2")
        val onto = iconCenter("B1")
        compose.onRoot().performTouchInput {
            down(from)
            move(delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(from + Offset(40f, 0f))
            moveTo(onto, delayMillis = 50)
            move(delayMillis = 200)
            up()
        }
        compose.waitForIdle()
        // B1 is index 11: put A2 beside it, then make the folder (B1 first, like One UI).
        assertEquals(listOf("move:A1#0:11", "folderCreate:Folder:B0#0,A1#0:true"), actions.calls)
    }

    @Test
    fun dropAppOnFolder_addsItToFolder() {
        showDrawer()
        val from = iconCenter("A3")
        val onto = iconCenter("Tools")
        compose.onRoot().performTouchInput {
            down(from)
            move(delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(from + Offset(-40f, 0f))
            moveTo(onto, delayMillis = 50)
            move(delayMillis = 200)
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("folderAdd:${Fixtures.folder.id}:A2#0"), actions.calls)
    }

    /** A touch cancelled mid-drag (a call, the screen turning off) puts the app back instead of dropping it. */
    @Test
    fun cancelledDrag_movesNothing_andMakesNoFolder() {
        showDrawer()
        val before = center("A2")
        val from = iconCenter("A2")
        val ontoApp = iconCenter("B1")
        val roomAt = with(compose.density) { iconCenter("A6") + Offset(0f, 46.dp.toPx()) }
        compose.onRoot().performTouchInput {
            down(from)
            move(delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(from + Offset(40f, 0f))
            // Over A6's label until the others have made room (a lift here would move A2)...
            moveTo(roomAt, delayMillis = 50)
            move(delayMillis = 300)
            // ...then over B1's icon (a lift here would make a folder), and the touch is cancelled.
            moveTo(ontoApp, delayMillis = 50)
            move(delayMillis = 200)
            cancel()
        }
        compose.waitForIdle()
        assertTrue(actions.calls.isEmpty())
        assertTrue(actions.launched.isEmpty())
        // A2 is back in its place, and the next touch works as usual.
        assertEquals(before, center("A2"))
        compose.onNodeWithContentDescription("A3").performClick()
        compose.waitForIdle()
        assertEquals(listOf("A3"), actions.launched)
    }

    @Test
    fun alphabeticalOrder_longPressAndMove_doesNotRearrange() {
        showDrawer(Fixtures.model(layout = Fixtures.layout(drawerSort = DrawerSort.ALPHABETICAL)))
        val from = iconCenter("A2")
        compose.onRoot().performTouchInput {
            down(from)
            move(delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(from + Offset(200f, 0f), delayMillis = 50)
            up()
        }
        compose.waitForIdle()
        assertTrue(actions.calls.isEmpty())
        assertEquals("A2", ui.popup?.app?.label)
    }

    /** Through the real home screen: swipe up opens the Apps screen, swipe down there closes it. */
    @Test
    fun homeScreen_swipeUpOpens_swipeDownCloses() {
        val model = Fixtures.model()
        compose.setContent {
            scope = rememberCoroutineScope()
            HomeScreenContent(
                model = model,
                ui = ui,
                pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) }),
                actions = actions,
                modifier = Modifier.fillMaxSize().background(Fixtures.Wallpaper).padding(top = StatusBar, bottom = GestureBar),
            )
        }
        compose.waitForIdle()
        compose.onRoot().performTouchInput {
            val start = Offset(centerX, 215.dp.toPx())
            swipe(start, start - Offset(0f, 300.dp.toPx()), durationMillis = 200)
        }
        compose.waitForIdle()
        assertTrue(ui.drawer.isOpen)
        compose.onNodeWithContentDescription("C10").assertIsDisplayed()
        compose.onNodeWithText("Search").assertIsDisplayed()

        compose.onRoot().performTouchInput {
            val start = Offset(centerX, 300.dp.toPx())
            swipe(start, start + Offset(0f, 300.dp.toPx()), durationMillis = 200)
        }
        compose.waitForIdle()
        assertFalse(ui.drawer.isVisible)
        assertTrue(actions.calls.none { it == "expandNotifications" })
        compose.onNodeWithText("Search").assertDoesNotExist()
    }

    // ---- The keyboard's search key ----

    /** Like tapping it, the search key opens the first result growing out of its icon. */
    @Test
    fun searchKey_opensTheFirstResult_fromItsIcon() {
        showDrawer()
        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("b1")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("B1").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("B1", "B1"), actions.launched)
        val (tapped, submitted) = actions.launchBounds
        assertFalse(submitted.isEmpty)
        assertEquals(tapped.left, submitted.left, 1f)
        assertEquals(tapped.top, submitted.top, 1f)
        assertEquals(tapped.width, submitted.width, 1f)
        assertEquals(tapped.height, submitted.height, 1f)
    }

    /** When the first result isn't laid out (yet), the app grows out of the search pill, never out of nothing. */
    @Test
    fun searchKey_withoutTheFirstResultOnScreen_opensFromTheSearchPill() {
        showDrawer()
        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("b1")
        compose.waitForIdle()
        // A1 isn't a result at all, so it has no place among them.
        val bounds = state.searchBounds.boundsFor(Fixtures.ringA[0])
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInWindow
        assertFalse(bounds.isEmpty)
        assertTrue(bounds.contains(field.center))
        assertTrue(bounds.width > field.width)
    }

    // ---- Personal and Work tabs ----

    /** Three work apps, W1..W3 (keys "W0#0".."W2#0"), paused with their profile or not. */
    private fun workApps(paused: Boolean = false) =
        Fixtures.fakeApps("W", 3, hueOffset = 300f).map { it.copy(isWork = true, profilePaused = paused, paused = paused) }

    @Test
    fun withoutWorkApps_thereAreNoTabs() {
        showDrawer()
        compose.onNodeWithText("Personal").assertDoesNotExist()
        compose.onNodeWithText("Work").assertDoesNotExist()
        compose.onNodeWithText("Pause work apps").assertDoesNotExist()
    }

    /**
     * Each tab has its own pages; the search looks through both tabs' apps (as before the tabs, and
     * as Launcher3's does), the chosen tab's first among equally good matches.
     */
    @Test
    fun workApps_haveTheirOwnTab_withItsOwnPages_andTheSearchFindsBoth() {
        showDrawer(modelWith(Fixtures.allApps + workApps()))
        compose.onRoot().saveAs("drawer_10_personal_tab")
        compose.onNodeWithText("Personal").assertIsSelected()
        compose.onNodeWithText("Work").assertIsNotSelected()
        compose.onNodeWithContentDescription("A1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tools").assertIsDisplayed()
        compose.onNodeWithContentDescription("W1").assertDoesNotExist()
        compose.onNodeWithText("Pause work apps").assertDoesNotExist()
        // Tools and 45 personal apps: two pages.
        compose.onNodeWithContentDescription("Page 1 of 2").assertExists()

        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_11_work_tab")
        compose.onNodeWithText("Work").assertIsSelected()
        listOf("W1", "W2", "W3").forEach { compose.onNodeWithContentDescription(it).assertIsDisplayed() }
        compose.onNodeWithContentDescription("A1").assertDoesNotExist()
        // The Apps screen's folders stay on the Personal tab; three apps fit on one page.
        compose.onNodeWithContentDescription("Tools").assertDoesNotExist()
        compose.onNodeWithContentDescription("Page 1 of 2").assertDoesNotExist()

        // The search finds both tabs' apps: "1" is in W1 and in A1, B1, C1... The Work tab's come
        // first, so the keyboard's search key opens W1.
        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("1")
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_12_work_tab_search")
        compose.onNodeWithContentDescription("W1").assertIsDisplayed()
        compose.onNodeWithContentDescription("A1").assertIsDisplayed()
        compose.onNodeWithText("No results found").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("W1"), actions.launched)

        // Switching tabs mid-search keeps the query; now the Personal tab's apps come first.
        compose.onNodeWithText("Personal").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("A1").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("W1", "A1"), actions.launched)

        // A work-only app is found from the Personal tab (where the Apps screen opens).
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("w2")
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_14_personal_tab_finds_work_app")
        compose.onNodeWithText("Personal").assertIsSelected()
        compose.onNodeWithContentDescription("W2").assertIsDisplayed()
        compose.onNodeWithText("No results found").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("W1", "A1", "W2"), actions.launched)
    }

    /** The same app in both profiles: the chosen tab's copy is found first. */
    @Test
    fun search_putsTheChosenTabsCopyFirst() {
        val personal = Fixtures.ringA[2]
        val work = personal.copy(key = "A2#10", isWork = true)
        showDrawer(modelWith(Fixtures.allApps + work))
        val index = AppSearch.index(listOf(personal, work), emptySet())
        // Both copies match the same way; the search keeps the index's order among them.
        assertEquals(listOf(personal, work), AppSearch.search(index, "a3"))

        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("a3")
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        assertEquals(listOf(personal.key, work.key), actions.launchedKeys)
    }

    @Test
    fun workTab_pausesWorkApps() {
        showDrawer(modelWith(Fixtures.allApps + workApps()))
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Resume").assertDoesNotExist()
        compose.onNodeWithText("Pause work apps").performClick()
        compose.waitForIdle()
        assertEquals(listOf("workAppsPaused:${Fixtures.ringA[0].user}:true"), actions.calls)
    }

    @Test
    fun pausedWorkApps_canBeResumed() {
        showDrawer(modelWith(Fixtures.allApps + workApps(paused = true)))
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_13_work_tab_paused")
        compose.onNodeWithText("Pause work apps").assertDoesNotExist()
        compose.onNodeWithText("Resume").performClick()
        compose.waitForIdle()
        assertEquals(listOf("workAppsPaused:${Fixtures.ringA[0].user}:false"), actions.calls)
    }

    /** The Apps screen over [model], which the test changes as the system would. */
    private fun showDrawerOver(model: MutableState<HomeModel>) {
        compose.setContent {
            scope = rememberCoroutineScope()
            state = remember { AppsScreenState() }
            Box(Modifier.fillMaxSize().background(Fixtures.Wallpaper)) {
                AppsScreen(model.value, ui, actions, Insets, Modifier.fillMaxSize(), state)
            }
        }
        compose.runOnUiThread { ui.drawer.open(scope) }
        compose.waitForIdle()
    }

    /**
     * After a tap, "Pause work apps" waits (dimmed, taps do nothing) while the system pauses the
     * work profile and the app list follows; then it reads "Resume" and works again.
     */
    @Test
    fun workAppsButton_waitsForTheWorkApps_afterATap() {
        val model = mutableStateOf(modelWith(Fixtures.allApps + workApps()))
        showDrawerOver(model)
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Pause work apps").assertIsEnabled().performClick()
        compose.waitForIdle()
        compose.onRoot().saveAs("drawer_15_work_apps_pausing")
        compose.onNodeWithText("Pause work apps").assertIsNotEnabled().performClick()
        compose.waitForIdle()
        assertEquals(listOf("workAppsPaused:${Fixtures.ringA[0].user}:true"), actions.calls)

        // The profile is paused: the list says so a moment later.
        compose.runOnUiThread { model.value = modelWith(Fixtures.allApps + workApps(paused = true)) }
        compose.waitForIdle()
        compose.onNodeWithText("Pause work apps").assertDoesNotExist()
        compose.onNodeWithText("Resume").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(
            listOf("workAppsPaused:${Fixtures.ringA[0].user}:true", "workAppsPaused:${Fixtures.ringA[0].user}:false"),
            actions.calls,
        )
        compose.onNodeWithText("Resume").assertIsNotEnabled()
    }

    /**
     * When the work apps don't get there (resuming was cancelled at the work profile's lock, or the
     * system refused), the button works again after a few seconds, still saying what it did.
     */
    @Test
    fun workAppsButton_worksAgain_whenTheSystemDoesNothing() {
        val model = mutableStateOf(modelWith(Fixtures.allApps + workApps(paused = true)))
        showDrawerOver(model)
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Resume").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Resume").assertIsNotEnabled()

        compose.mainClock.advanceTimeBy(WorkRequestMillis - 500)
        compose.onNodeWithText("Resume").assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithText("Resume").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(List(2) { "workAppsPaused:${Fixtures.ringA[0].user}:false" }, actions.calls)
    }

    /** Long press, then move: drag [from] to [to] and let go there. */
    private fun dragAndDrop(from: Offset, to: Offset) {
        compose.onRoot().performTouchInput {
            down(from)
            move(delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(from + Offset(40f, 0f))
            moveTo(to, delayMillis = 50)
            move(delayMillis = 300)
            up()
        }
        compose.waitForIdle()
    }

    /**
     * Rearranging the Work tab moves the app in the whole Apps screen's custom order, and an app
     * dropped on another makes no folder there (folders are on the Personal tab).
     */
    @Test
    fun workTab_rearrangesInTheWholeOrder_andMakesNoFolder() {
        showDrawer(modelWith(Fixtures.allApps + workApps()))
        compose.onNodeWithText("Work").performClick()
        compose.waitForIdle()
        dragAndDrop(iconCenter("W1"), iconCenter("W3"))
        // The whole order is Tools, 45 personal apps, W1, W2, W3: W1 goes after W3 at 48 (the tab's 2).
        assertEquals(listOf("move:W0#0:48"), actions.calls)
    }

    /** Rearranging the Personal tab skips the work apps in between, which don't show there. */
    @Test
    fun personalTab_rearrangesInTheWholeOrder() {
        // A work app "A1w" between A10 and A2: Tools, A1, A10, A1w, A2, A3...
        val work = workApps().first().copy(label = "A1w")
        showDrawer(modelWith(Fixtures.allApps + work))
        compose.onNodeWithText("Personal").assertIsSelected()
        val to = with(compose.density) { iconCenter("A6") + Offset(0f, 46.dp.toPx()) }
        dragAndDrop(iconCenter("A2"), to)
        // A2 goes after A6, so before A7: at 8 of the whole order (the tab's 7).
        assertEquals(listOf("move:A1#0:8"), actions.calls)
    }

    private fun modelWith(apps: List<com.homebase.launcher.data.AppEntry>): HomeModel =
        buildHomeModel(apps.sortedBy { it.label }, emptyMap(), Fixtures.layout(), HomeSettings(), emptyMap())

    private class DrawerActions : RecordingActions() {
        /** Where each launched app opened from, in order. */
        val launchBounds = mutableListOf<Rect>()

        /** The keys of the launched apps, in order (two profiles' copies of an app share a name). */
        val launchedKeys = mutableListOf<String>()

        override fun launch(app: AppEntry, bounds: Rect) {
            super.launch(app, bounds)
            launchBounds += bounds
            launchedKeys += app.key
        }
        override fun setWorkAppsPaused(user: UserHandle, paused: Boolean) {
            calls += "workAppsPaused:$user:$paused"
        }
        override fun drawerSetSort(sort: DrawerSort) {
            calls += "sort:$sort"
        }
        override fun drawerMove(ref: String, toIndex: Int) {
            calls += "move:$ref:$toIndex"
        }
        override fun folderCreate(name: String, keys: List<String>, inDrawer: Boolean): String {
            calls += "folderCreate:$name:${keys.joinToString(",")}:$inDrawer"
            return "folder:new"
        }
        override fun folderAdd(folderId: String, keys: List<String>) {
            calls += "folderAdd:$folderId:${keys.joinToString(",")}"
        }
        override fun drawerCleanUpPages() {
            calls += "cleanUp"
        }
        override fun drawerSearchStore(query: String) {
            calls += "store:$query"
        }
    }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
        val Insets = WindowInsets(top = StatusBar, bottom = GestureBar)
    }
}
