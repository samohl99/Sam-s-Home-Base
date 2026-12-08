package com.homebase.launcher.data

import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [PinnedShortcuts] against a fake system: the system's pins follow the layout (a shortcut taken
 * off the grid is unpinned), shortcuts are loaded for the home screen and loaded again when their
 * app changes them, and nothing is unpinned that the layout or a locked profile may still hold.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PinnedShortcutsTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val source = FakeSource()

    @After
    fun tearDown() = scope.cancel()

    private fun item(id: String, pkg: String, shortcutId: String, serial: Long = 0L, x: Int = 0) =
        GridItem(id, Refs.shortcut(pkg, shortcutId, serial), x, 0)

    private fun start(layout: HomeLayout): Pair<MutableStateFlow<HomeLayout>, PinnedShortcuts> {
        val flow = MutableStateFlow(layout)
        return flow to PinnedShortcuts(flow, source, scope, worker = Dispatchers.Unconfined)
    }

    @Test
    fun shortcutsOnTheGrid_areLoadedForTheHomeScreen() {
        source.publish("com.example.chat", "a", "Ana")
        source.publish("com.example.chat", "b", "Luis")
        source.system[PinKey("com.example.chat", 0L)] = setOf("a", "b")
        val (_, pins) = start(HomeLayout(gridItems = listOf(item("item:1", "com.example.chat", "a"), item("item:2", "com.example.chat", "b", x = 1))))

        val shown = pins.state.value
        assertEquals(setOf(Refs.shortcut("com.example.chat", "a", 0L), Refs.shortcut("com.example.chat", "b", 0L)), shown.keys)
        assertEquals("Ana", shown.getValue(Refs.shortcut("com.example.chat", "a", 0L)).label)
        // Already pinned as the layout has them: no pin calls.
        assertEquals(emptyList<String>(), source.pinCalls)
    }

    @Test
    fun takingAShortcutOff_unpinsIt_andTheHomeScreenDropsIt() {
        source.publish("com.example.chat", "a", "Ana")
        source.publish("com.example.chat", "b", "Luis")
        source.system[PinKey("com.example.chat", 0L)] = setOf("a", "b")
        val (layout, pins) = start(HomeLayout(gridItems = listOf(item("item:1", "com.example.chat", "a"), item("item:2", "com.example.chat", "b", x = 1))))

        layout.value = HomeLayout(gridItems = listOf(item("item:1", "com.example.chat", "a")))
        assertEquals(listOf("com.example.chat#0=[a]"), source.pinCalls)
        assertEquals(setOf(Refs.shortcut("com.example.chat", "a", 0L)), pins.state.value.keys)

        layout.value = HomeLayout()
        assertEquals(listOf("com.example.chat#0=[a]", "com.example.chat#0=[]"), source.pinCalls)
        assertTrue(pins.state.value.isEmpty())
    }

    @Test
    fun aLayoutThatCouldntBeRead_unpinsNothing() {
        source.publish("com.example.chat", "a", "Ana")
        source.system[PinKey("com.example.chat", 0L)] = setOf("a")
        start(HomeLayout(initialized = true, loadFailed = true))
        assertEquals(emptyList<String>(), source.pinCalls)
        assertEquals(setOf("a"), source.system[PinKey("com.example.chat", 0L)])
    }

    @Test
    fun aLockedProfile_isLeftAlone_andItsShortcutsStayShown() {
        source.profiles = listOf(0L, 10L)
        source.publish("com.example.mail", "inbox", "Bandeja", serial = 10L)
        source.system[PinKey("com.example.mail", 10L)] = setOf("inbox", "old")
        val work = item("item:w", "com.example.mail", "inbox", serial = 10L)
        val (layout, pins) = start(HomeLayout(gridItems = listOf(work)))
        // Readable at first: the stray "old" pin is dropped.
        assertEquals(listOf("com.example.mail#10=[inbox]"), source.pinCalls)
        val shownBefore = pins.state.value

        // The work profile is paused: its pins can't be read or loaded.
        source.locked += 10L
        layout.value = HomeLayout(gridItems = listOf(work, item("item:c", "com.example.chat", "a", x = 1)))
        assertEquals(listOf("com.example.mail#10=[inbox]", "com.example.chat#0=[a]"), source.pinCalls)
        assertEquals(shownBefore.getValue(work.ref), pins.state.value[work.ref])
    }

    @Test
    fun withoutShortcutAccess_nothingHappens_untilARefreshCanRead() {
        source.canRead = false
        source.publish("com.example.chat", "a", "Ana")
        val (_, pins) = start(HomeLayout(gridItems = listOf(item("item:1", "com.example.chat", "a"))))
        assertTrue(pins.state.value.isEmpty())
        assertEquals(emptyList<String>(), source.pinCalls)

        // Home Base became the default home.
        source.canRead = true
        pins.refresh()
        assertEquals(listOf("com.example.chat#0=[a]"), source.pinCalls)
        assertEquals("Ana", pins.state.value.values.single().label)
    }

    @Test
    fun anAppChangingItsShortcuts_reloadsThem_andATurnedOffOneShowsAsSuch() {
        source.publish("com.example.chat", "a", "Ana")
        source.system[PinKey("com.example.chat", 0L)] = setOf("a")
        val (_, pins) = start(HomeLayout(gridItems = listOf(item("item:1", "com.example.chat", "a"))))
        val loads = source.loads

        source.publish("com.example.chat", "a", "Ana (trabajo)", enabled = false, disabledMessage = "Chat archivado")
        source.changed("com.example.chat", 0L)
        val shortcut = pins.state.value.values.single()
        assertEquals("Ana (trabajo)", shortcut.label)
        assertFalse(shortcut.enabled)
        assertEquals("Chat archivado", shortcut.disabledMessage)
        assertEquals(loads + 1, source.loads)

        // Another app's change doesn't load anything.
        source.changed("com.example.other", 0L)
        assertEquals(loads + 1, source.loads)
    }

    /** The system's shortcuts and Home Base's pins, as LauncherApps keeps them. */
    private class FakeSource : PinnedShortcuts.Source {
        var canRead = true
        var profiles = listOf(0L)
        val locked = HashSet<Long>()

        /** What Home Base has pinned, by app and profile. */
        val system = HashMap<PinKey, Set<String>>()
        val pinCalls = mutableListOf<String>()
        var loads = 0
        private val published = HashMap<String, PinnedShortcut>()
        private var listener: ((String, Long) -> Unit)? = null

        fun publish(pkg: String, id: String, label: String, serial: Long = 0L, enabled: Boolean = true, disabledMessage: String? = null) {
            val ref = Refs.shortcut(pkg, id, serial)
            published[ref] = PinnedShortcut(ref, pkg, id, Process.myUserHandle(), serial, label, null, enabled = enabled, disabledMessage = disabledMessage)
        }

        fun changed(pkg: String, serial: Long) = listener?.invoke(pkg, serial)

        override fun canRead() = canRead
        override fun profiles() = profiles
        override fun pinned(userSerial: Long): Map<String, Set<String>>? =
            if (userSerial in locked) null else system.filterKeys { it.userSerial == userSerial }.mapKeys { it.key.packageName }

        override fun pin(packageName: String, ids: Set<String>, userSerial: Long) {
            pinCalls += "$packageName#$userSerial=${ids.sorted()}"
            val key = PinKey(packageName, userSerial)
            if (ids.isEmpty()) system.remove(key) else system[key] = ids
        }

        override fun load(packageName: String, ids: Set<String>, userSerial: Long): List<PinnedShortcut>? {
            if (userSerial in locked) return null
            loads++
            val pinned = system[PinKey(packageName, userSerial)].orEmpty()
            // Like a PINNED query: only shortcuts Home Base has pinned come back.
            return ids.filter { it in pinned }.mapNotNull { published[Refs.shortcut(packageName, it, userSerial)] }
        }

        override fun listen(onChanged: (packageName: String, userSerial: Long) -> Unit) {
            listener = onChanged
        }
    }
}
