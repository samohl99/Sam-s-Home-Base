package com.homebase.launcher.data

import android.util.Log
import androidx.annotation.VisibleForTesting
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Writes the home screen's saved data ([LayoutStore], [RingStore] and [MoveJournal]) to disk on
 * one background thread, one write at a time, in the order they were asked for. So a drop, a spin
 * or any other change never waits for the disk (each write ends with an fsync, which can take
 * tens of milliseconds while the phone is busy installing updates or taking photos).
 *
 * The stores change their in-memory state at once on the caller's thread and hand each write the
 * state it saves. Every write goes through one queue in the order the state changed and starts only
 * once the one before it has finished ([InOrderExecutor]), so a write can't be overtaken by an
 * older one, and the disk only ever holds a state the app had: the move journal's order (layout
 * with journal, then rings, then clearing the journal) holds on disk as well.
 */
object StoreWriter {

    private const val TAG = "StoreWriter"

    /**
     * The writer's thread: one daemon thread that stays for the life of the process, like the
     * system's own SharedPreferences writer (an idle thread costs nothing). As it never ends, no
     * new thread takes over while writes wait, and [InOrderExecutor] would keep their order if one did.
     */
    private val background: Executor = InOrderExecutor(
        Executors.newSingleThreadExecutor { task -> Thread(task, "HomeBase-StoreWriter").apply { isDaemon = true } },
    )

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
     * Waits until every write queued so far is done, or [timeoutMillis] has passed. The stores
     * call it before they read the disk, so a store never reads older data than was saved. In the
     * app nothing is queued then (each store is made once per process), so it returns at once.
     * The home screen also calls it when it stops, with a short timeout, as the system does for
     * SharedPreferences writes: a launcher in the background can be killed at any time.
     */
    fun flush(timeoutMillis: Long = FLUSH_TIMEOUT_MILLIS) {
        if (unfinished.get() == 0 || writing === Thread.currentThread()) return
        val done = CountDownLatch(1)
        executor.execute { done.countDown() }
        if (!done.await(timeoutMillis, TimeUnit.MILLISECONDS)) Log.w(TAG, "Saving is taking long")
    }

    /**
     * Test hook: runs writes on [executor] instead of the background thread (for example directly,
     * or held until a test lets them run); null goes back to the background thread.
     */
    @VisibleForTesting
    fun runOn(executor: Executor?) {
        this.executor = executor ?: background
    }

    private const val FLUSH_TIMEOUT_MILLIS = 5_000L
}

/**
 * Hands tasks to [executor] one at a time, each only once the one before it has finished, so they
 * run strictly in the order they came whatever order [executor] would pick. A thread pool alone
 * doesn't promise that: while a ThreadPoolExecutor replaces its worker thread, a task that arrives
 * then can start before the ones already queued.
 */
internal class InOrderExecutor(private val executor: Executor) : Executor {

    private val waiting = ArrayDeque<Runnable>()

    /** The task handed to [executor] and not finished yet; null when nothing is running. */
    private var running: Runnable? = null

    @Synchronized
    override fun execute(command: Runnable) {
        waiting.addLast(
            Runnable {
                try {
                    command.run()
                } finally {
                    next()
                }
            },
        )
        if (running == null) next()
    }

    @Synchronized
    private fun next() {
        val task = waiting.removeFirstOrNull()
        running = task
        if (task != null) executor.execute(task)
    }
}
