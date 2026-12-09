package com.homebase.launcher.widgets

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.StoreWriter
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The widget page frees widget ids nothing uses, but never while part of the saved layout couldn't
 * be read: the widgets in that part would lose their ids for good.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class UnreadableLayoutCleanupTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences(LayoutStore.PREFS, Context.MODE_PRIVATE)
    private val actions = WidgetRecordingActions()
    private val host = FakeWidgetHost()

    /** The layout as LayoutStore reads it back after [WidgetFixtures.layout] was saved and then changed by [edit]. */
    private fun savedAndReadBack(edit: (String) -> String): HomeLayout {
        LayoutStore(context).update { WidgetFixtures.layout() }
        StoreWriter.flush() // saved in the background
        val raw = edit(prefs.getString(LayoutStore.KEY, null)!!)
        prefs.edit().putString(LayoutStore.KEY, raw).commit()
        return LayoutStore(context).state.value
    }

    private fun show(layout: HomeLayout) {
        val model = Fixtures.model(layout = layout)
        val ui = HomeUiState()
        compose.setContent {
            CompositionLocalProvider(LocalWidgetHost provides host) {
                HomeScreenContent(
                    model = model,
                    ui = ui,
                    pagerState = rememberPagerState(initialPage = HomePages.WIDGET_PAGE, pageCount = { HomePages.pageCount(model.layout, ui) }),
                    actions = actions,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fixtures.Wallpaper)
                        .padding(top = 39.dp, bottom = 17.dp),
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aReadableLayout_freesUnusedIds() {
        val layout = savedAndReadBack { it }
        show(layout)
        assertEquals(1, host.unusedChecks.size)
        assertTrue(host.unusedChecks.single().containsAll(listOf(WidgetFixtures.CLOCK, WidgetFixtures.WEATHER, WidgetFixtures.NOTES, WidgetFixtures.SEARCH)))
    }

    @Test
    fun aLayoutWithABadWidgetEntry_freesNothing_butShowsTheRest() {
        val layout = savedAndReadBack { raw ->
            JSONObject(raw).apply { getJSONArray("grid").getJSONObject(0).remove("ref") }.toString()
        }
        assertTrue(layout.loadFailed)
        show(layout)
        compose.onRoot().saveAs("layout_unreadable_widget_entry")
        // The clock's entry couldn't be read, so the clock's id must stay allocated.
        assertTrue(layout.gridItems.none { it.id == "item:clock" })
        assertEquals(emptyList<Set<Int>>(), host.unusedChecks)
        // Widgets the system deleted still leave the page.
        compose.runOnUiThread {
            host.gone = setOf(WidgetFixtures.WEATHER)
            host.changeFlow.value++
        }
        compose.waitForIdle()
        assertTrue("gridRemove:item:weather" in actions.calls)
        assertEquals(emptyList<Set<Int>>(), host.unusedChecks)
    }

    @Test
    fun anUnreadableLayout_freesNothing() {
        val layout = savedAndReadBack { raw -> raw.take(raw.length / 2) }
        assertTrue(layout.initialized && layout.loadFailed)
        show(layout)
        assertEquals(emptyList<Set<Int>>(), host.unusedChecks)
    }
}
