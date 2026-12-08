package com.homebase.launcher.data

import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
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
 * A shortcut the system no longer has (its app uninstalled or its data cleared) leaves the grid
 * pages, but not while its profile is locked, the layout couldn't be read, or a pin request is
 * still adding it.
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
        return flow to PinnedShortcuts(flow, source, scope, edit = { transform -> flow.update(transform) }, worker = Dispatchers.Unconfined)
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
        source.publish("com.example.chat", "a", "Ana")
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

    @Test
    fun anUninstalledApp_leavesTheGrid_andItsShortcutsAreNoLongerPinned() {
        source.publish("com.example.chat", "a", "Ana")
        source.publish("com.example.mail", "inbox", "Bandeja")
        source.system[PinKey("com.example.chat", 0L)] = setOf("a")
        source.system[PinKey("com.example.mail", 0L)] = setOf("inbox")
        val mail = item("item:m", "com.example.mail", "inbox")
        // The chat shortcut is alone on the second grid page.
        val chat = item("item:c", "com.example.chat", "a").copy(page = 1)
        val (layout, pins) = start(HomeLayout(initialized = true, gridItems = listOf(mail, chat)))
        assertEquals(2, layout.value.gridPageCount)
        assertEquals(emptyList<String>(), source.pinCalls)

        // The system deletes the app's shortcuts and Home Base's pins of them, then says so.
        source.uninstall("com.example.chat", 0L)
        source.changed("com.example.chat", 0L)

        assertEquals(listOf(mail), layout.value.gridItems)
        assertEquals(1, layout.value.gridPageCount)
        assertEquals(setOf(mail.ref), pins.state.value.keys)
        // One try to pin it again showed it's gone; the mail app's pins were left alone.
        assertEquals(listOf("com.example.chat#0=[a]"), source.pinCalls)

        // No more pin calls for it, however often the home screen refreshes or the layout changes.
        pins.refresh()
        layout.value = HomeLayout(initialized = true, gridItems = listOf(mail.copy(x = 2)))
        source.changed("com.example.chat", 0L)
        assertEquals(listOf("com.example.chat#0=[a]"), source.pinCalls)
        assertEquals(setOf(mail.ref), pins.state.value.keys)
    }

    @Test
    fun clearingAnAppsData_takesItsShortcutsOffTheGrid() {
        source.publish("com.example.chat", "a", "Ana")
        source.publish("com.example.chat", "b", "Luis")
        source.system[PinKey("com.example.chat", 0L)] = setOf("a", "b")
        val a = item("item:1", "com.example.chat", "a")
        val b = item("item:2", "com.example.chat", "b", x = 1)
        val (layout, pins) = start(HomeLayout(initialized = true, gridItems = listOf(a, b)))

        // Storage > Clear data: the app stays installed, its shortcuts (and pins) are deleted.
        // It then publishes "b" again as a dynamic shortcut, which pinning brings back.
        source.uninstall("com.example.chat", 0L)
        source.publish("com.example.chat", "b", "Luis")
        source.changed("com.example.chat", 0L)

        assertEquals(listOf(b), layout.value.gridItems)
        assertEquals(setOf(b.ref), pins.state.value.keys)
        assertEquals(setOf("b"), source.system[PinKey("com.example.chat", 0L)])
    }

    @Test
    fun aLockedProfilesShortcuts_stay_untilItCanBeReadAgain() {
        source.profiles = listOf(0L, 10L)
        source.publish("com.example.mail", "inbox", "Bandeja", serial = 10L)
        source.system[PinKey("com.example.mail", 10L)] = setOf("inbox")
        val work = item("item:w", "com.example.mail", "inbox", serial = 10L)
        val (layout, pins) = start(HomeLayout(initialized = true, gridItems = listOf(work)))

        // The work profile is paused, and its mail app is removed meanwhile.
        source.locked += 10L
        source.uninstall("com.example.mail", 10L)
        source.changed("com.example.mail", 10L)
        pins.refresh()
        assertEquals(listOf(work), layout.value.gridItems)
        assertEquals(emptyList<String>(), source.pinCalls)

        // Turned on again: now it can be seen the shortcut is gone.
        source.locked -= 10L
        pins.refresh()
        assertTrue(layout.value.gridItems.isEmpty())
        assertTrue(pins.state.value.isEmpty())
    }

    @Test
    fun aProfileThatIsntListed_keepsItsShortcuts() {
        // A hidden private space's profile isn't among the profiles Home Base sees: its shortcuts
        // can't be checked, so they're never taken for gone ones.
        source.profiles = listOf(0L)
        val hidden = item("item:p", "com.example.mail", "inbox", serial = 11L)
        val (layout, pins) = start(HomeLayout(initialized = true, gridItems = listOf(hidden)))
        pins.refresh()
        assertEquals(listOf(hidden), layout.value.gridItems)
        assertEquals(emptyList<String>(), source.pinCalls)
    }

    @Test
    fun aLayoutThatCouldntBeRead_keepsShortcutsTheSystemNoLongerHas() {
        val gone = item("item:1", "com.example.chat", "a")
        val (layout, _) = start(HomeLayout(initialized = true, loadFailed = true, gridItems = listOf(gone)))
        assertEquals(listOf(gone), layout.value.gridItems)
        assertEquals(emptyList<String>(), source.pinCalls)
    }

    @Test
    fun aShortcutAPinRequestIsAdding_staysUntilTheSystemPinsIt_andIsCheckedAfterwards() {
        val (layout, pins) = start(HomeLayout(initialized = true))
        val new = item("item:1", "com.example.chat", "new")

        val accepted = pins.whilePinning(new.ref) {
            // As PinFlow does: saved first, so the layout changes (and the pins are checked)
            // before the app's shortcut exists in the system.
            layout.value = HomeLayout(initialized = true, gridItems = listOf(new))
            pins.refresh()
            assertEquals("not taken for a gone shortcut", listOf(new), layout.value.gridItems)
            // The request is accepted: the system makes the shortcut and pins it.
            source.publish("com.example.chat", "new", "Ana")
            source.system[PinKey("com.example.chat", 0L)] = setOf("new")
            true
        }
        assertTrue(accepted)
        assertEquals(listOf(new), layout.value.gridItems)
        assertEquals("Ana", pins.state.value.getValue(new.ref).label)

        // Once the system has pinned it, it's a shortcut like any other: gone when its app is.
        source.uninstall("com.example.chat", 0L)
        source.changed("com.example.chat", 0L)
        assertTrue(layout.value.gridItems.isEmpty())
    }

    @Test
    fun aRefusedPinRequest_doesntProtectTheShortcutLater() {
        val (layout, pins) = start(HomeLayout(initialized = true))
        val ref = Refs.shortcut("com.example.chat", "new", 0L)
        assertFalse(pins.whilePinning(ref) { false })

        // A stray item with that ref (say the process died before the request was answered).
        layout.value = HomeLayout(initialized = true, gridItems = listOf(item("item:1", "com.example.chat", "new")))
        assertTrue(layout.value.gridItems.isEmpty())
    }

    @Test
    fun withoutGone_takesOffOnlyTheGoneShortcuts_andNothingFromAnUnreadableLayout() {
        val a = item("item:1", "com.example.chat", "a")
        val app = GridItem("item:2", "com.example.chat/.Main#0", 1, 0)
        val l = HomeLayout(initialized = true, gridItems = listOf(a, app))
        assertEquals(listOf(app), ShortcutPins.withoutGone(l, setOf(a.ref)).gridItems)
        assertEquals(l, ShortcutPins.withoutGone(l, emptySet()))
        assertEquals(l, ShortcutPins.withoutGone(l, setOf(Refs.shortcut("com.example.other", "x", 0L))))
        val unreadable = l.copy(loadFailed = true)
        assertEquals(unreadable, ShortcutPins.withoutGone(unreadable, setOf(a.ref)))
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

        /** The app is uninstalled or its data cleared: its shortcuts and their pins are deleted. */
        fun uninstall(pkg: String, serial: Long) {
            published.keys.removeAll { Refs.shortcutOf(it)?.let { s -> s.packageName == pkg && s.userSerial == serial } == true }
            system.remove(PinKey(pkg, serial))
        }

        override fun canRead() = canRead
        override fun profiles() = profiles
        override fun pinned(userSerial: Long): Map<String, Set<String>>? =
            if (userSerial in locked) null else system.filterKeys { it.userSerial == userSerial }.mapKeys { it.key.packageName }

        override fun pin(packageName: String, ids: Set<String>, userSerial: Long) {
            pinCalls += "$packageName#$userSerial=${ids.sorted()}"
            val key = PinKey(packageName, userSerial)
            // Like LauncherApps.pinShortcuts: ids the app has no shortcut for are skipped.
            val old = system[key].orEmpty()
            val kept = ids.filterTo(HashSet()) { it in old || Refs.shortcut(packageName, it, userSerial) in published }
            if (kept.isEmpty()) system.remove(key) else system[key] = kept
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
