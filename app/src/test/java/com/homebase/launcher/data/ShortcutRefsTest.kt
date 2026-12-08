package com.homebase.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Refs of shortcuts other apps pinned: "shortcut:<package>/<id>#<userSerial>", read back and saved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShortcutRefsTest {

    @Test
    fun encode_thenDecode_givesTheSameShortcut() {
        val ref = Refs.shortcut("com.android.chrome", "web-shortcut-1", 0L)
        assertEquals("shortcut:com.android.chrome/web-shortcut-1#0", ref)
        assertEquals(ShortcutRef("com.android.chrome", "web-shortcut-1", 0L), Refs.shortcutOf(ref))
    }

    @Test
    fun idsWithSlashesHashesAndColons_surviveTheRoundTrip() {
        // Ids are the app's own strings: chat apps use addresses, browsers URLs.
        listOf(
            ShortcutRef("com.example.chat", "chat-123@s.example.net", 0L),
            ShortcutRef("org.example.browser", "https://example.org/a/b#top", 0L),
            ShortcutRef("com.example", "a/b#c:d", 10L),
            ShortcutRef("com.example", "#", 150L),
        ).forEach { s ->
            val ref = Refs.shortcut(s)
            assertTrue(ref, Refs.isShortcut(ref))
            assertEquals(s, Refs.shortcutOf(ref))
        }
    }

    @Test
    fun aShortcutIsNotAnApp_folderOrWidget() {
        val ref = Refs.shortcut("com.example", "chat", 0L)
        assertTrue(Refs.isShortcut(ref))
        assertFalse(Refs.isApp(ref))
        assertFalse(Refs.isFolder(ref))
        assertFalse(Refs.isWidget(ref))
        // And apps, folders and widgets aren't shortcuts.
        assertTrue(Refs.isApp("com.example/.Main#0"))
        assertFalse(Refs.isShortcut("com.example/.Main#0"))
        assertFalse(Refs.isShortcut("folder:abc"))
        assertFalse(Refs.isShortcut(Refs.widget(7)))
        assertNull(Refs.shortcutOf("com.example/.Main#0"))
    }

    @Test
    fun brokenRefs_decodeToNull() {
        listOf(
            "shortcut:",
            "shortcut:com.example",
            "shortcut:/id#0",
            "shortcut:com.example/#0",
            "shortcut:com.example/id",
            "shortcut:com.example/id#",
            "shortcut:com.example/id#work",
        ).forEach { assertNull(it, Refs.shortcutOf(it)) }
    }

    @Test
    fun aLayoutWithShortcuts_isSavedAndReadBack() {
        val context = RuntimeEnvironment.getApplication()
        val chat = Refs.shortcut("com.example.chat", "chat-123@s.example.net", 0L)
        val work = Refs.shortcut("com.example.mail", "inbox/primary", 10L)
        val layout = HomeLayout(
            initialized = true,
            gridItems = listOf(
                GridItem("item:chat", chat, 0, 0),
                GridItem("item:work", work, 3, 5, page = 1),
                GridItem("item:app", "com.example/.Main#0", 1, 0),
            ),
        )
        LayoutStore(context).update { layout }

        val read = LayoutStore(context).state.value
        assertFalse(read.loadFailed)
        assertEquals(layout, read)
        assertEquals(
            listOf(ShortcutRef("com.example.chat", "chat-123@s.example.net", 0L), ShortcutRef("com.example.mail", "inbox/primary", 10L)),
            read.gridItems.mapNotNull { Refs.shortcutOf(it.ref) },
        )
    }
}
