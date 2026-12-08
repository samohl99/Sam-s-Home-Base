package com.homebase.launcher.widgets

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.PinnedShortcut
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DragItem
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.Hover
import com.homebase.launcher.ui.dnd.MoveResult
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * Shortcuts other apps pinned ("Add to Home screen"), on page 3 of the real home screen: built
 * into the model from the loaded shortcuts, drawn like apps with their app's badge, opened with a
 * tap, and with their own long-press menu; they move on the grid and to Remove only.
 * Screenshots: app/build/screenshots/pin_*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class PinnedShortcutPageTest {

    @get:Rule
    val compose = createComposeRule()

    private val ui = HomeUiState()
    private val host = FakeWidgetHost()
    private lateinit var actions: ShortcutActions

    private val chatApp = Fixtures.others[5] // "C6"
    private val newsApp = Fixtures.others[6] // "C7"
    private val notesApp = Fixtures.others[7] // "C8"

    private val chat = shortcut(chatApp, "chat-ana", "Ana", hue = 140f, letter = "A")
    private val news = shortcut(newsApp, "news-local", "Noticias", hue = 20f, letter = "N")
    private val archived = shortcut(notesApp, "note-old", "Lista", hue = 260f, letter = "L", enabled = false, disabledMessage = "La nota se ha eliminado")

    /** Page 3: the clock, apps and a folder, the weather widget, and three pinned shortcuts. */
    private val page3 = listOf(
        GridItem("item:clock", Refs.widget(WidgetFixtures.CLOCK), 0, 0, 4, 2),
        GridItem("item:app1", Fixtures.others[11].key, 0, 2),
        GridItem("item:app2", Fixtures.others[12].key, 1, 2),
        GridItem("item:folder", WidgetFixtures.gridFolder.id, 2, 2),
        GridItem("item:chat", chat.ref, 3, 2),
        GridItem("item:weather", Refs.widget(WidgetFixtures.WEATHER), 0, 3, 2, 2),
        GridItem("item:news", news.ref, 2, 3),
        GridItem("item:archived", archived.ref, 3, 3),
    )

    private val loaded = listOf(chat, news, archived).associateBy { it.ref }

    private fun show(
        settings: HomeSettings = HomeSettings(),
        shortcuts: Map<String, PinnedShortcut> = loaded,
        items: List<GridItem> = page3,
    ) {
        val a = ShortcutActions(WidgetFixtures.layout(items), settings, shortcuts)
        actions = a
        compose.setContent {
            val pagerState = rememberPagerState(initialPage = HomePages.WIDGET_PAGE, pageCount = { HomePages.pageCount(a.model.layout, ui) })
            CompositionLocalProvider(LocalWidgetHost provides host) {
                HomeScreenContent(
                    model = a.model,
                    ui = ui,
                    pagerState = pagerState,
                    actions = a,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = StatusBar, bottom = GestureBar),
                )
            }
        }
        compose.waitForIdle()
    }

    // ---- The model ----

    @Test
    fun buildHomeModel_resolvesShortcuts_fromTheLoadedOnes() {
        val gone = Refs.shortcut("test.gone", "x", 0L)
        val orphan = PinnedShortcut(Refs.shortcut("test.uninstalled", "y", 0L), "test.uninstalled", "y", Process.myUserHandle(), 0L, "Sin app", null)
        val layout = WidgetFixtures.layout(page3 + GridItem("item:gone", gone, 0, 5) + GridItem("item:orphan", orphan.ref, 1, 5))
        val model = buildHomeModel(
            apps = Fixtures.allApps,
            saved = emptyMap(),
            layout = layout,
            // The chat app is hidden from the Apps screen: its shortcut still shows.
            settings = HomeSettings(hiddenApps = setOf(chatApp.key)),
            badges = emptyMap(),
            shortcuts = loaded + (orphan.ref to orphan),
        )
        val shortcuts = model.grid.mapNotNull { g -> (g.content as? GridContent.Shortcut)?.let { g.item.id to it } }.toMap()
        // Not loaded (not pinned, or its app gone): not shown, but its cell stays saved.
        assertEquals(setOf("item:chat", "item:news", "item:archived", "item:orphan"), shortcuts.keys)
        assertTrue(model.layout.gridItems.any { it.ref == gone })

        assertEquals(chat, shortcuts.getValue("item:chat").shortcut)
        assertEquals(chatApp, shortcuts.getValue("item:chat").app)
        assertEquals(newsApp, shortcuts.getValue("item:news").app)
        assertNull(shortcuts.getValue("item:orphan").app)
        // Turned off by its app: grey.
        assertTrue(shortcuts.getValue("item:archived").greyed)
        assertFalse(shortcuts.getValue("item:chat").greyed)
        // A shortcut never counts as an app.
        assertTrue(model.grid.none { it.content is GridContent.App && it.item.ref.startsWith("shortcut:") })
    }

    @Test
    fun buildHomeModel_aPausedAppsShortcut_isGrey() {
        val paused = Fixtures.allApps.map { if (it.key == chatApp.key) it.copy(paused = true) else it }
        val model = buildHomeModel(paused, emptyMap(), WidgetFixtures.layout(page3), HomeSettings(), emptyMap(), loaded)
        val content = model.grid.single { it.item.id == "item:chat" }.content as GridContent.Shortcut
        assertTrue(content.greyed)
        assertTrue(content.shortcut.enabled)
    }

    // ---- On page 3 ----

    @Test
    fun screenshots() {
        show()
        compose.onRoot().saveAs("pin_1_page3_shortcuts")
        compose.onNodeWithContentDescription("Ana").performTouchInput { longClick(center) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        compose.onRoot().saveAs("pin_2_shortcut_menu")
    }

    @Test
    fun shortcuts_showWithTheirLabels_andATurnedOffOneSaysSo() {
        show()
        compose.onNodeWithContentDescription("Ana").assertIsDisplayed()
        compose.onNodeWithContentDescription("Noticias").assertIsDisplayed()
        compose.onNodeWithContentDescription("Lista").assertIsDisplayed()
        val state = compose.onNodeWithContentDescription("Lista").fetchSemanticsNode().config.getOrElseNullable(SemanticsProperties.StateDescription) { null }
        assertEquals("Not available", state)
        val chatState = compose.onNodeWithContentDescription("Ana").fetchSemanticsNode().config.getOrElseNullable(SemanticsProperties.StateDescription) { null }
        assertNull(chatState)
    }

    @Test
    fun aShortcutNotLoaded_isNotShown() {
        show(shortcuts = loaded - news.ref)
        compose.onAllNodesWithContentDescription("Noticias").assertCountEquals(0)
        compose.onNodeWithContentDescription("Ana").assertIsDisplayed()
    }

    @Test
    fun tap_opensTheShortcut() {
        show()
        compose.onNodeWithContentDescription("Ana").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(listOf("pinned:chat-ana"), actions.calls.filter { it.startsWith("pinned:") })
        assertTrue(actions.launched.isEmpty())
    }

    @Test
    fun tapOnATurnedOffShortcut_saysWhy_andDoesntOpenIt() {
        show()
        compose.onNodeWithContentDescription("Lista").performTouchInput { click(center) }
        compose.waitForIdle()
        assertTrue(actions.calls.none { it.startsWith("pinned:") })
        assertEquals("La nota se ha eliminado", ShadowToast.getTextOfLatestToast())

        // Without the app's own message, the generic one.
        compose.runOnUiThread { actions.shortcuts = loaded + (archived.ref to archived.copy(disabledMessage = null)) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Lista").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals("Shortcut isn't available", ShadowToast.getTextOfLatestToast())
        assertTrue(actions.calls.none { it.startsWith("pinned:") })
    }

    @Test
    fun tapInEditMode_leavesEditMode_withoutOpening() {
        show()
        compose.runOnUiThread { ui.editMode = true }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Ana").performTouchInput { click(center) }
        compose.waitForIdle()
        assertFalse(ui.editMode)
        assertTrue(actions.calls.none { it.startsWith("pinned:") })
    }

    @Test
    fun longPress_opensTheShortcutsMenu_andRemoveTakesItOff() {
        show()
        compose.onNodeWithContentDescription("Ana").performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertEquals(ItemSource.Grid("item:chat"), ui.popup?.source)
        assertEquals(chatApp, ui.popup?.app)
        assertFalse(ui.editMode)
        // Its own menu: Remove and its app's info; none of an app's options.
        compose.onNodeWithText("Remove").assertIsDisplayed()
        compose.onNodeWithText("App info").assertIsDisplayed()
        for (absent in listOf("Select", "Widgets", "Uninstall")) compose.onAllNodesWithText(absent).assertCountEquals(0)

        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertTrue("gridRemove:item:chat" in actions.calls)
        assertNull(ui.popup)
        compose.onAllNodesWithContentDescription("Ana").assertCountEquals(0)
    }

    @Test
    fun menuAppInfo_opensTheShortcutsApp() {
        show()
        compose.onNodeWithContentDescription("Noticias").performTouchInput { longClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("App info").performClick()
        compose.waitForIdle()
        assertTrue("appInfo:${newsApp.label}" in actions.calls)
    }

    @Test
    fun withTheLayoutLocked_theMenuHasNoRemove() {
        show(settings = HomeSettings(lockLayout = true))
        compose.onNodeWithContentDescription("Ana").performTouchInput { longClick(center) }
        compose.waitForIdle()
        compose.onAllNodesWithText("Remove").assertCountEquals(0)
        compose.onNodeWithText("App info").assertIsDisplayed()
    }

    @Test
    fun longPressOnAShortcutWithoutItsApp_opensEditMode() {
        val orphan = PinnedShortcut(Refs.shortcut("test.uninstalled", "y", 0L), "test.uninstalled", "y", Process.myUserHandle(), 0L, "Sin app", null)
        show(shortcuts = loaded + (orphan.ref to orphan), items = page3 + GridItem("item:orphan", orphan.ref, 0, 5))
        compose.onNodeWithContentDescription("Sin app").performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertNull(ui.popup)
        assertTrue(ui.editMode)
    }

    // ---- Drag and drop ----

    @Test
    fun drag_refusedOnTheDock_movesToAFreeCell() {
        show()
        pressAndHold(iconOf("Ana"))
        moveFinger(finger + Offset(0f, 60f), steps = 4)
        val session = ui.dnd.session
        assertNotNull(session)
        assertTrue(session!!.item is DragItem.Shortcut)
        assertNull(ui.popup) // lifted: the menu closed

        moveFinger(iconOf("D2"))
        assertEquals(Hover.Refuse(null), ui.dnd.hover)
        compose.onRoot().saveAs("pin_3_drag_refused_on_dock")

        // Onto an app: no folder of the two.
        moveFinger(iconOf("C12"))
        assertEquals(Hover.Refuse(null), ui.dnd.hover)
        release()
        assertEquals(page3, actions.layout.gridItems)
        assertTrue(actions.moves.isEmpty())
    }

    @Test
    fun drag_toRemove_takesItOffTheHomeScreen() {
        show()
        pressAndHold(iconOf("Noticias"))
        moveFinger(finger + Offset(0f, 60f), steps = 4)
        // A shortcut has no app to uninstall: only Remove.
        compose.onAllNodesWithText("Uninstall").assertCountEquals(0)
        moveFinger(textCenter("Remove"))
        assertEquals(Hover.Drop(DropSpot.Remove), ui.dnd.hover)
        release()
        assertEquals(listOf(news.ref to DropSpot.Remove), actions.moves)
        assertTrue(actions.layout.gridItems.none { it.ref == news.ref })
    }

    // ---- Helpers ----

    private var finger = Offset.Zero

    private fun pressAndHold(at: Offset) {
        finger = at
        compose.onRoot().performTouchInput { down(at) }
        compose.mainClock.advanceTimeBy(700)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        compose.waitForIdle()
    }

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

    /** The middle of the icon (60 dp at the top) of the only item on screen described as [label]. */
    private fun iconOf(label: String): Offset = with(compose.density) {
        val width = compose.onRoot().fetchSemanticsNode().size.width.toFloat()
        val b: Rect = compose.onAllNodes(hasContentDescription(label)).fetchSemanticsNodes().map { it.boundsInRoot }.single { !it.isEmpty && it.center.x in 0f..width }
        Offset(b.center.x, b.top + 30.dp.toPx())
    }

    private fun textCenter(text: String): Offset =
        compose.onAllNodesWithText(text).fetchSemanticsNodes().first().boundsInRoot.center

    private fun shortcut(
        app: AppEntry,
        id: String,
        label: String,
        hue: Float,
        letter: String,
        enabled: Boolean = true,
        disabledMessage: String? = null,
    ) = PinnedShortcut(
        ref = Refs.shortcut(app.packageName, id, app.userSerial),
        packageName = app.packageName,
        id = id,
        user = app.user,
        userSerial = app.userSerial,
        label = label,
        icon = shortcutIcon(hue, letter),
        activity = app.component,
        enabled = enabled,
        disabledMessage = disabledMessage,
    )

    private fun shortcutIcon(hue: Float, letter: String): ImageBitmap {
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.85f))
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - 4f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = 96f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(letter, size / 2f, size / 2f + 34f, paint)
        return bitmap.asImageBitmap()
    }

    /**
     * Records what the home screen asks for, with a live layout: moves go through [LayoutMoves]
     * and Remove through the same edit as HomeViewModel, so the screen follows them.
     */
    private class ShortcutActions(
        layout: HomeLayout,
        settings: HomeSettings,
        shortcuts: Map<String, PinnedShortcut>,
    ) : RecordingActions() {
        var layout by mutableStateOf(layout)
        var shortcuts by mutableStateOf(shortcuts)
        val settings = settings
        val moves = mutableListOf<Pair<String, DropSpot>>()

        val model: HomeModel
            get() = buildHomeModel(
                apps = Fixtures.allApps,
                saved = mapOf(
                    HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, Fixtures.ringA[0].key),
                    HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, Fixtures.ringB[0].key),
                ),
                layout = layout,
                settings = settings,
                badges = emptyMap(),
                shortcuts = shortcuts,
            )

        override fun startPinnedShortcut(shortcut: PinnedShortcut, bounds: Rect) {
            calls += "pinned:${shortcut.id}"
        }
        override fun openAppInfo(app: AppEntry) {
            calls += "appInfo:${app.label}"
        }
        override fun gridRemove(itemId: String) {
            calls += "gridRemove:$itemId"
            layout = layout.copy(gridItems = layout.gridItems.filterNot { it.id == itemId })
        }
        override fun moveItem(ref: String, from: ItemSource, to: DropSpot): MoveResult {
            val ctx = LayoutMoves.Context(
                shown = Fixtures.allApps.mapTo(HashSet()) { it.key },
                columns = settings.gridColumns,
                rows = settings.gridRows,
                folderName = "Carpeta",
            )
            val rings = mapOf(HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, Fixtures.ringA[0].key))
            return when (val result = LayoutMoves.plan(layout, rings, ref, from, to, ctx)) {
                is LayoutMoves.Result.Failed -> result.reason
                is LayoutMoves.Result.Moved -> {
                    moves += ref to to
                    layout = result.layout
                    MoveResult.MOVED
                }
            }
        }
    }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp
    }
}
