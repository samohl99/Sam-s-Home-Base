package com.homebase.launcher.data

import android.content.Context
import com.homebase.launcher.HomePages
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The stores' disk writes run on [StoreWriter]'s thread, not on the thread that changes them (a
 * drop on the main thread), in the order of the changes. Every point the process could die at
 * leaves a disk the next start reads (with [MoveJournal.recover]) without losing or doubling an app.
 *
 * "The disk" here is each file's SharedPreferences, which only change when a queued write runs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoreWriterTest {

    private val context = RuntimeEnvironment.getApplication()
    private val layoutFile = context.getSharedPreferences(LayoutStore.PREFS, Context.MODE_PRIVATE)
    private val ringsFile = context.getSharedPreferences("rings", Context.MODE_PRIVATE)
    private val pages = HomePages.rings.map { it.id }
    private val ring = pages[0]

    private val ringApps = List(6) { "a$it" }
    private val before = HomeLayout(initialized = true, dock = listOf("d0", null, "d2", "d3"))

    /** Moving "a3" from the ring to the dock's empty slot: the layout and the ring change together. */
    private val after = before.copy(dock = listOf("d0", "a3", "d2", "d3"))
    private val ringAfter = SavedRing(ringApps - "a3", "a0")

    /** Writes wait here until the test runs them; dropping them is the process dying. */
    private class HeldWrites : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            queue.addLast(command)
        }
        fun runNext() = queue.removeFirst().run()
        fun runAll() {
            while (queue.isNotEmpty()) runNext()
        }
    }

    /**
     * A pool that starts the newest task first. A ThreadPoolExecutor does that now and then: while
     * its worker thread is being replaced, a task that arrives starts before the queued ones.
     */
    private class NewestFirst : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            queue.addLast(command)
        }
        fun runAll() {
            while (queue.isNotEmpty()) queue.removeLast().run()
        }
    }

    private val held = HeldWrites()
    private lateinit var layout: LayoutStore
    private lateinit var rings: RingStore

    @Before
    fun setUp() {
        // The home screen as saved before the test, written straight away.
        StoreWriter.runOn(Runnable::run)
        layout = LayoutStore(context).apply { update { before } }
        rings = RingStore(context, pages).apply { replace(mapOf(ring to SavedRing(ringApps, "a0"))) }
        StoreWriter.runOn(held)
    }

    @After
    fun tearDown() {
        StoreWriter.runOn(null)
    }

    /** The process dies now: queued writes are lost, and a new process reads the files. */
    private fun restart(): Pair<HomeLayout, Map<Int, SavedRing>> {
        held.queue.clear()
        StoreWriter.runOn(Runnable::run)
        val l = LayoutStore(context)
        val r = RingStore(context, pages)
        MoveJournal.recover(l, r)
        return l.state.value to r.state.value
    }

    /** How many times [key] shows on the home screen (ring and dock). */
    private fun countOf(key: String, l: HomeLayout, r: Map<Int, SavedRing>): Int =
        l.dock.count { it == key } + r.values.sumOf { ring -> ring.keys.count { it == key } }

    private fun savedDock(): String? = layoutFile.getString(LayoutStore.KEY, null)
    private fun savedRing(): String? = ringsFile.getString("ring.$ring.apps", null)
    private fun savedJournal(): String? = layoutFile.getString("layout.v1.ringJournal", null)

    @Test
    fun aMove_showsAtOnce_butNothingIsWrittenOnTheCallersThread() {
        val dockOnDisk = savedDock()
        val ringOnDisk = savedRing()
        MoveJournal.write(layout, rings, after, mapOf(ring to ringAfter))

        assertEquals(after, layout.state.value)
        assertEquals(ringAfter, rings.state.value.getValue(ring))
        assertEquals("layout + journal, rings, clear the journal", 3, held.queue.size)
        assertEquals(dockOnDisk, savedDock())
        assertEquals(ringOnDisk, savedRing())
        assertNull(savedJournal())

        held.runAll()
        StoreWriter.runOn(Runnable::run)
        assertEquals(after, LayoutStore(context).state.value)
        assertEquals(ringAfter, RingStore(context, pages).state.value.getValue(ring))
        assertNull(savedJournal())
    }

    @Test
    fun theProcessDyingAfterTheFirstWrite_theNextStartFinishesTheMove() {
        MoveJournal.write(layout, rings, after, mapOf(ring to ringAfter))
        held.runNext() // the layout and the journal reach the disk, the rings don't
        assertNotNull(savedJournal())
        assertTrue("the rings file still has the app", "a3" in savedRing().orEmpty().lines())

        val (l, r) = restart()
        assertEquals(after, l)
        assertEquals(ringAfter, r.getValue(ring))
        assertEquals(1, countOf("a3", l, r))
        assertNull("recovered, the journal goes", savedJournal())
        assertEquals((ringApps - "a3").joinToString("\n"), savedRing())
    }

    @Test
    fun wherever_theProcessDies_noAppIsLostOrDoubled() {
        for (written in 0..3) {
            setUp()
            MoveJournal.write(layout, rings, after, mapOf(ring to ringAfter))
            repeat(written) { held.runNext() }

            val (l, r) = restart()
            assertEquals("after $written writes", 1, countOf("a3", l, r))
            assertEquals("after $written writes", if (written == 0) before else after, l)
            assertNull(savedJournal())
            tearDown()
        }
    }

    @Test
    fun aQueuedWrite_isFollowedByTheNewerChange_soTheNewestStateIsSaved() {
        layout.update { it.copy(drawerSort = DrawerSort.ALPHABETICAL) }
        rings.update(ring) { it!!.copy(frontKey = "a2") }
        // Newer changes while those writes still wait.
        layout.update { it.copy(drawerOrder = listOf("a5", "a1")) }
        rings.update(ring) { it!!.copy(frontKey = "a4") }
        assertEquals(4, held.queue.size)

        held.runAll()
        StoreWriter.runOn(Runnable::run)
        assertEquals(layout.state.value, LayoutStore(context).state.value)
        assertEquals(listOf("a5", "a1"), LayoutStore(context).state.value.drawerOrder)
        assertEquals("a4", RingStore(context, pages).state.value.getValue(ring).frontKey)
    }

    @Test
    fun aWriteQueuedBeforeAMove_neverPutsThatMoveOnDiskWithoutItsJournal() {
        // A change still waiting to be written when the move happens.
        layout.update { it.copy(drawerSort = DrawerSort.ALPHABETICAL) }
        MoveJournal.write(layout, rings, after, mapOf(ring to ringAfter))
        held.runNext() // only the earlier change gets written

        val (l, r) = restart()
        assertEquals("the earlier change, not the move's dock", before.copy(drawerSort = DrawerSort.ALPHABETICAL), l)
        assertEquals("a3", r.getValue(ring).keys[3])
        assertEquals(1, countOf("a3", l, r))
    }

    @Test
    fun writesRunOnTheWritersOwnThread_andAFlushWaitsForThem() {
        StoreWriter.runOn(null)
        var thread: Thread? = null
        StoreWriter.write {
            Thread.sleep(50)
            thread = Thread.currentThread()
        }
        StoreWriter.flush()
        assertNotNull("done once flush returns", thread)
        assertNotEquals(Thread.currentThread(), thread)
        assertEquals("HomeBase-StoreWriter", thread!!.name)

        // A failing write doesn't stop the ones after it.
        StoreWriter.write { error("disk full") }
        layout.update { it.copy(drawerSort = DrawerSort.ALPHABETICAL) }
        assertEquals(DrawerSort.ALPHABETICAL, LayoutStore(context).state.value.drawerSort)
    }

    @Test
    fun aFlushWithATimeout_stopsWaitingThen_andTheWritesStillRunLater() {
        layout.update { it.copy(drawerSort = DrawerSort.ALPHABETICAL) } // held: it can't finish yet
        val started = System.nanoTime()
        StoreWriter.flush(timeoutMillis = 200)
        val waitedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("waited $waitedMs ms", waitedMs in 200L..3_000L)
        assertTrue(DrawerSort.ALPHABETICAL.name !in savedDock().orEmpty())

        held.runAll()
        assertTrue(DrawerSort.ALPHABETICAL.name in savedDock().orEmpty())
    }

    @Test
    fun aMovesWrites_runInOrder_evenOnAPoolThatWouldStartTheNewestFirst() {
        val writes = listOf("layout + journal", "rings", "clear the journal")
        val ran = mutableListOf<String>()
        // Such a pool on its own runs them backwards: the rings would reach the disk before the journal.
        val pool = NewestFirst()
        writes.forEach { w -> pool.execute { ran += w } }
        pool.runAll()
        assertEquals(writes.reversed(), ran)

        ran.clear()
        val inOrder = InOrderExecutor(pool)
        writes.forEach { w -> inOrder.execute { ran += w } }
        assertEquals("one write at a time goes to the pool", 1, pool.queue.size)
        pool.runAll()
        assertEquals(writes, ran)

        // One that fails doesn't hold up the ones after it.
        ran.clear()
        inOrder.execute { error("disk full") }
        inOrder.execute { ran += "next" }
        runCatching { pool.runAll() }
        pool.runAll()
        assertEquals(listOf("next"), ran)
    }

    @Test
    fun writesQueuedRightAfterTheThreadWentIdle_keepTheirOrder() {
        // The pool shape that can start a newer task first: one thread that ends when idle (here
        // after a microsecond, so its thread comes and goes all the time).
        val pool = ThreadPoolExecutor(1, 1, 1L, TimeUnit.MICROSECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
        val inOrder = InOrderExecutor(pool)
        try {
            repeat(20_000) { round ->
                val ran = Collections.synchronizedList(ArrayList<Int>())
                val done = CountDownLatch(3)
                repeat(3) { n ->
                    inOrder.execute {
                        ran += n
                        done.countDown()
                    }
                }
                assertTrue("round $round finished", done.await(5, TimeUnit.SECONDS))
                assertEquals("round $round", listOf(0, 1, 2), ran.toList())
                // Let the thread go idle and end before the next burst.
                val until = System.nanoTime() + 2_000
                while (System.nanoTime() < until) Thread.onSpinWait()
            }
        } finally {
            pool.shutdown()
        }
    }
}
