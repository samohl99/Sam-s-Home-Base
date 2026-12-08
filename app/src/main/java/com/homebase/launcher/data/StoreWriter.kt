package com.homebase.launcher.data

import android.util.Log
import androidx.annotation.VisibleForTesting
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Writes the home screen's saved data ([LayoutStore], [RingStore] and [MoveJournal]) to disk on
 * one background thread, one write at a time, in the order they were asked for. So a drop, a spin
 * or any other change never waits for the disk (each write ends with an fsync, which can take
 * tens of milliseconds while the phone is busy installing updates or taking photos).
 *
 * The stores change their in-memory state at once on the caller's thread and hand each write the
 * state it saves. As every write goes through this one queue in the order the state changed, a
 * write can't be overtaken by an older one, and the disk only ever holds a state the app had: the
 * move journal's order (layout with journal, then rings, then clearing the journal) holds on disk
 * as well.
 */
object StoreWriter {

    private const val TAG = "StoreWriter"

    /** One thread at most, which ends when there's nothing to write (writes keep their order). */
    private val background: Executor = ThreadPoolExecutor(1, 1, 10L, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
        Thread(task, "HomeBase-StoreWriter").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    @Volatile
    private var executor: Executor = background

    /** The thread running a write right now (so [flush] never waits for itself). */
    @Volatile
    private var writing: Thread? = null

    /** Writes queued and not done yet. */
    private val unfinished = AtomicInteger()

    /** Queues [write] after every write queued before it. A write that fails is logged, not retried. */
    fun write(write: () -> Unit) {
        unfinished.incrementAndGet()
        executor.execute {
            writing = Thread.currentThread()
            try {
                write()
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't save", e)
            } finally {
                writing = null
                unfinished.decrementAndGet()
            }
        }
    }

    /**
     * Waits until every write queued so far is done. The stores call it before they read the disk,
     * so a store never reads older data than was saved. In the app nothing is queued then (each
     * store is made once per process), so it returns at once.
     */
    fun flush() {
        if (unfinished.get() == 0 || writing === Thread.currentThread()) return
        val done = CountDownLatch(1)
        executor.execute { done.countDown() }
        if (!done.await(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS)) Log.w(TAG, "Saving is taking long")
    }

    /**
     * Test hook: runs writes on [executor] instead of the background thread (for example directly,
     * or held until a test lets them run); null goes back to the background thread.
     */
    @VisibleForTesting
    fun runOn(executor: Executor?) {
        this.executor = executor ?: background
    }

    private const val FLUSH_TIMEOUT_SECONDS = 5L
}
