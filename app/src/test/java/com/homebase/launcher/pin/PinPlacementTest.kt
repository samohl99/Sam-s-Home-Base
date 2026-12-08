package com.homebase.launcher.pin

import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.MoveResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Where "Add to Home screen" puts what another app pins, and the order of saving and accepting
 * that keeps it from being lost ([PinFlow]); how a pinned shortcut then moves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PinPlacementTest {

    private val apps = List(30) { "a$it" }
    private val ctx = LayoutMoves.Context(shown = apps.toSet(), columns = 4, rows = 6, folderName = "Carpeta")
    private val chat = Refs.shortcut("com.example.chat", "chat-1", 0L)

    /** [pages] grid pages, every cell taken by an app. */
    private fun fullPages(pages: Int): HomeLayout {
        var n = 0
        val items = (0 until pages).flatMap { page ->
            (0 until 6).flatMap { y -> (0 until 4).map { x -> GridItem("item:${n++}", "a${n % 30}", x, y, page = page) } }
        }
        return HomeLayout(initialized = true, gridItems = items)
    }

    @Test
    fun aShortcut_goesInTheFirstFreeCell() {
        val l = HomeLayout(
            initialized = true,
            gridItems = listOf(GridItem("item:w", Refs.widget(1), 0, 0, 4, 2), GridItem("item:a", "a0", 0, 2)),
        )
        val placed = LayoutOps.placePinned(l, chat, 1, 1, ctx) { "item:new" }
        assertNotNull(placed)
        assertEquals(GridItem("item:new", chat, 1, 2, 1, 1, 0), placed!!.item)
        assertEquals(l.gridItems + placed.item, placed.layout.gridItems)
    }

    @Test
    fun onAFullPage_aNewPageIsAppended() {
        val l = fullPages(1)
        assertEquals(1, l.gridPageCount)
        val placed = LayoutOps.placePinned(l, chat, 1, 1, ctx) { "item:new" }!!
        assertEquals(GridItem("item:new", chat, 0, 0, 1, 1, 1), placed.item)
        assertEquals(2, placed.layout.gridPageCount)
    }

    @Test
    fun aWidget_onFullPages_goesOnANewPageAtItsSize() {
        val l = fullPages(2)
        val placed = LayoutOps.placePinned(l, Refs.widget(42), 4, 2, ctx) { "item:w" }!!
        assertEquals(GridItem("item:w", Refs.widget(42), 0, 0, 4, 2, 2), placed.item)
        assertEquals(3, placed.layout.gridPageCount)
    }

    @Test
    fun aWidget_skipsPagesWithoutRoomForItsSize() {
        // Page 1 has one free cell, too small for a 2 x 2 widget; page 2 is empty but for one app.
        val first = fullPages(1).gridItems.dropLast(1)
        val l = HomeLayout(initialized = true, gridItems = first + GridItem("item:b", "a1", 0, 0, page = 1))
        val placed = LayoutOps.placePinned(l, Refs.widget(5), 2, 2, ctx) { "item:w" }!!
        assertEquals(GridItem("item:w", Refs.widget(5), 1, 0, 2, 2, 1), placed.item)
    }

    @Test
    fun aShortcutAlreadyOnTheGrid_isNotPlacedTwice() {
        val l = HomeLayout(initialized = true, gridItems = listOf(GridItem("item:chat", chat, 2, 3, page = 1)))
        assertNull(LayoutOps.placePinned(l, chat, 1, 1, ctx))
        // Another shortcut of the same app is.
        assertNotNull(LayoutOps.placePinned(l, Refs.shortcut("com.example.chat", "chat-2", 0L), 1, 1, ctx))
    }

    @Test
    fun placeThenAccept_savesBeforeAccepting_andKeepsItWhenAccepted() {
        val store = LayoutStore(RuntimeEnvironment.getApplication())
        store.update { HomeLayout(initialized = true) }
        var seenWhenAccepting: List<String>? = null
        val accepted = PinFlow.placeThenAccept(store, chat, 1, 1, ctx) {
            seenWhenAccepting = store.state.value.gridItems.map { it.ref }
            true
        }
        assertTrue(accepted)
        // The pin sync and the widget clean-up only ever see the item in the layout once it's pinned.
        assertEquals(listOf(chat), seenWhenAccepting)
        assertEquals(listOf(chat), store.state.value.gridItems.map { it.ref })
        // And it's on disk.
        assertEquals(listOf(chat), LayoutStore(RuntimeEnvironment.getApplication()).state.value.gridItems.map { it.ref })
    }

    @Test
    fun placeThenAccept_takesTheItemOutAgain_whenTheRequestWasWithdrawn() {
        val store = LayoutStore(RuntimeEnvironment.getApplication())
        val before = HomeLayout(initialized = true, gridItems = listOf(GridItem("item:a", "a0", 0, 0)))
        store.update { before }
        assertFalse(PinFlow.placeThenAccept(store, Refs.widget(9), 2, 2, ctx) { false })
        assertEquals(before, store.state.value)
        // An accept that throws (the request went stale) counts as a no.
        assertFalse(PinFlow.placeThenAccept(store, chat, 1, 1, ctx) { throw IllegalStateException("gone") })
        assertEquals(before, store.state.value)
    }

    @Test
    fun placeThenAccept_forAShortcutAlreadyThere_acceptsWithoutASecondCopy() {
        val store = LayoutStore(RuntimeEnvironment.getApplication())
        val before = HomeLayout(initialized = true, gridItems = listOf(GridItem("item:chat", chat, 0, 0)))
        store.update { before }
        var asked = false
        assertTrue(PinFlow.placeThenAccept(store, chat, 1, 1, ctx) { asked = true; true })
        assertTrue(asked)
        assertEquals(before, store.state.value)
        // A refused second request doesn't take the first copy away.
        assertFalse(PinFlow.placeThenAccept(store, chat, 1, 1, ctx) { false })
        assertEquals(before, store.state.value)
    }

    @Test
    fun aPinnedShortcut_movesOnTheGridAndToRemove_only() {
        val rings = mapOf(1 to SavedRing(listOf("a0", "a1"), "a0"))
        val l = HomeLayout(
            initialized = true,
            dock = listOf("a5", null, null, null),
            folders = mapOf("folder:f" to com.homebase.launcher.data.Folder("folder:f", "F", 0, listOf("a6", "a7"))),
            gridItems = listOf(
                GridItem("item:chat", chat, 0, 0),
                GridItem("item:app", "a2", 1, 0),
                GridItem("item:folder", "folder:f", 2, 0),
            ),
        )
        val from = ItemSource.Grid("item:chat")
        fun plan(to: DropSpot) = LayoutMoves.plan(l, rings, chat, from, to, ctx)
        val refused = LayoutMoves.Result.Failed(MoveResult.REFUSED)

        // Not onto a ring, the dock, an app (no folder of the two) or a folder.
        assertEquals(refused, plan(DropSpot.Ring(1, 0)))
        assertEquals(refused, plan(DropSpot.Dock(1)))
        assertEquals(refused, plan(DropSpot.Cell(1, 0)))
        assertEquals(refused, plan(DropSpot.Cell(2, 0)))

        // To a free cell (on this page or a new one), and off the home screen.
        val moved = plan(DropSpot.Cell(3, 4)) as LayoutMoves.Result.Moved
        assertEquals(GridItem("item:chat", chat, 3, 4), moved.layout.gridItems.single { it.ref == chat })
        val newPage = plan(DropSpot.Cell(0, 0, page = 1)) as LayoutMoves.Result.Moved
        assertEquals(1, newPage.layout.gridItems.single { it.ref == chat }.page)
        val removed = plan(DropSpot.Remove) as LayoutMoves.Result.Moved
        assertTrue(removed.layout.gridItems.none { it.ref == chat })
        assertEquals(l.folders, removed.layout.folders)

        // And an app dropped onto the shortcut doesn't join it.
        assertEquals(refused, LayoutMoves.plan(l, rings, "a0", ItemSource.Ring(1), DropSpot.Cell(0, 0), ctx))
    }
}
