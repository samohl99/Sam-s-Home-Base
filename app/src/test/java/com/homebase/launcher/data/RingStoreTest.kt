package com.homebase.launcher.data

import android.content.Context
import com.homebase.launcher.HomePages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Each ring's apps and the app at its front survive a restart (a fresh store reads the saved file). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RingStoreTest {

    private val context = RuntimeEnvironment.getApplication()
    private val pages = HomePages.rings.map { it.id }
    private val first = pages[0]
    private val second = pages[1]
    private val keys = List(10) { "com.example.app$it/.Main#0" }

    private val prefs = context.getSharedPreferences("rings", Context.MODE_PRIVATE)

    /** What a new store reads from the file (it waits for the writes still queued first). */
    private fun restarted() = RingStore(context, pages).state.value

    @Test
    fun update_savesTheAppsAndTheFrontApp() {
        RingStore(context, pages).update(first) { SavedRing(keys, keys[3]) }
        assertEquals(mapOf(first to SavedRing(keys, keys[3])), restarted())
        assertEquals(keys[3], restarted().getValue(first).frontKey)
    }

    @Test
    fun update_startsFromTheSavedRing() {
        RingStore(context, pages).update(first) { SavedRing(keys, keys[0]) }
        RingStore(context, pages).update(first) { ring -> ring!!.copy(keys = ring.keys + "com.example.new/.Main#0", frontKey = keys[5]) }
        assertEquals(SavedRing(keys + "com.example.new/.Main#0", keys[5]), restarted().getValue(first))
    }

    @Test
    fun update_withNoChange_leavesTheRingAsItIs() {
        val store = RingStore(context, pages)
        store.update(first) { null } // never set up, and still not
        assertEquals(emptyMap<Int, SavedRing>(), restarted())
        assertTrue(store.state.value.isEmpty())

        store.update(first) { SavedRing(keys, keys[1]) }
        val before = store.state.value
        store.update(first) { it } // the same ring
        store.update(first) { null }
        assertSame(before, store.state.value)
        assertEquals(before, restarted())
    }

    @Test
    fun replace_savesSeveralRingsAtOnce_withOrWithoutAFrontApp() {
        val a = SavedRing(keys.take(4), keys[2])
        val b = SavedRing(keys.drop(4), null)
        RingStore(context, pages).replace(mapOf(first to a, second to b))
        assertEquals(mapOf(first to a, second to b), restarted())

        // Waited for until it's on disk, it reads back the same.
        val c = SavedRing(keys.reversed(), keys[9])
        RingStore(context, pages).replace(mapOf(second to c), sync = true)
        assertEquals(c.keys.joinToString("\n"), prefs.getString("ring.$second.apps", null))
        assertEquals(mapOf(first to a, second to c), restarted())
    }
}
