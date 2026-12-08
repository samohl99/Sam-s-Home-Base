package com.homebase.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** The pin sync's bookkeeping as plain functions: what the layout holds, and the pin calls that match it. */
class ShortcutPinsTest {

    private val chat = PinKey("com.example.chat", 0L)
    private val web = PinKey("com.example.browser", 0L)
    private val workMail = PinKey("com.example.mail", 10L)

    @Test
    fun wanted_collectsTheGridPagesShortcuts_byAppAndProfile() {
        val layout = HomeLayout(
            gridItems = listOf(
                GridItem("item:1", Refs.shortcut("com.example.chat", "a", 0L), 0, 0),
                GridItem("item:2", Refs.shortcut("com.example.chat", "b", 0L), 1, 0, page = 1),
                GridItem("item:3", Refs.shortcut("com.example.mail", "inbox", 10L), 2, 0),
                GridItem("item:4", "com.example.chat/.Main#0", 3, 0),
                GridItem("item:5", Refs.widget(3), 0, 1, 2, 2),
                GridItem("item:6", "shortcut:broken", 2, 1),
            ),
        )
        assertEquals(mapOf(chat to setOf("a", "b"), workMail to setOf("inbox")), ShortcutPins.wanted(layout))
    }

    @Test
    fun nothingToDo_whenTheSetsMatch() {
        val sets = mapOf(chat to setOf("a", "b"), web to setOf("x"))
        assertEquals(emptyMap<PinKey, Set<String>>(), ShortcutPins.changes(sets, sets, readable = setOf(0L)))
    }

    @Test
    fun aShortcutTakenOffTheGrid_leavesTheRestOfItsAppPinned() {
        val changes = ShortcutPins.changes(
            wanted = mapOf(chat to setOf("a")),
            pinned = mapOf(chat to setOf("a", "b")),
            readable = setOf(0L),
        )
        assertEquals(mapOf(chat to setOf("a")), changes)
    }

    @Test
    fun anAppsLastShortcutTakenOff_unpinsThemAll() {
        val changes = ShortcutPins.changes(
            wanted = mapOf(chat to setOf("a")),
            pinned = mapOf(chat to setOf("a"), web to setOf("x", "y")),
            readable = setOf(0L),
        )
        assertEquals(mapOf(web to emptySet<String>()), changes)
    }

    @Test
    fun aShortcutInTheLayoutButNotPinned_isPinnedWithTheOthers() {
        // Pinned again after the app was reinstalled, or a pin that was lost.
        val changes = ShortcutPins.changes(
            wanted = mapOf(chat to setOf("a", "b"), web to setOf("x")),
            pinned = mapOf(chat to setOf("a")),
            readable = setOf(0L),
        )
        assertEquals(mapOf(chat to setOf("a", "b"), web to setOf("x")), changes)
    }

    @Test
    fun aProfileThatCantBeRead_isLeftAlone() {
        // The work profile is paused: its pins weren't read, so they look missing; nothing is touched there.
        val changes = ShortcutPins.changes(
            wanted = mapOf(workMail to setOf("inbox"), chat to setOf("a")),
            pinned = mapOf(chat to setOf("a", "old")),
            readable = setOf(0L),
        )
        assertEquals(mapOf(chat to setOf("a")), changes)
    }
}
