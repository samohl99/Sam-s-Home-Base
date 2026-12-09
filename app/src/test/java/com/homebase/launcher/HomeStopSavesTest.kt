package com.homebase.launcher

import com.homebase.launcher.data.StoreWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * When the home screen stops (another app opens, the screen turns off), what it still has to save
 * reaches the disk first, as the system does for SharedPreferences writes: a launcher in the
 * background can be killed at any time. A disk that's very slow can't hold it up for long.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class HomeStopSavesTest {

    @After
    fun tearDown() {
        StoreWriter.runOn(null)
    }

    @Test
    fun stoppingTheHomeScreen_waitsForWhatIsStillBeingSaved() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller.pause()
        val saved = AtomicBoolean(false)
        StoreWriter.write {
            Thread.sleep(400) // a slow fsync, still going when the home screen stops
            saved.set(true)
        }
        controller.stop()
        assertTrue("saved once the home screen has stopped", saved.get())
        controller.destroy()
    }

    @Test
    fun stoppingTheHomeScreen_waitsAboutASecondAtMost() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val release = CountDownLatch(1)
        try {
            StoreWriter.write { release.await(10, TimeUnit.SECONDS) } // a disk that hangs
            controller.pause()
            val started = System.nanoTime()
            controller.stop()
            val waitedMs = (System.nanoTime() - started) / 1_000_000
            assertTrue("waited $waitedMs ms", waitedMs in 950L..4_000L)
        } finally {
            release.countDown()
        }
        controller.destroy()
    }
}
