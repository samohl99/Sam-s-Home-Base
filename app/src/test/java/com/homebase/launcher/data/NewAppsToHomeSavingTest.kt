package com.homebase.launcher.data

import android.content.ComponentName
import com.homebase.launcher.HomePages
import com.homebase.launcher.testing.Fixtures
import java.util.concurrent.Executor
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * How "Add new apps to Home screen" saves the apps it has seen: through [StoreWriter], after the
 * layout write that placed a new app, so wherever the process dies a new app ends up on the Home
 * screen exactly once. Until the writes run, it goes by what it has in memory.
 *
 * "The disk" here is each file's SharedPreferences, which only change when a queued write runs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NewAppsToHomeSavingTest {

    private val context = RuntimeEnvironment.getApplication()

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

    private val held = HeldWrites()
    private lateinit var layout: LayoutStore
    private lateinit var rings: RingStore
    private lateinit var settings: SettingsStore
    private lateinit var feature: NewAppsToHome

    /** A newly installed app, in the personal profile. */
    private val newApp = Fixtures.fakeApps("N", 1).single()

    private fun open() {
        layout = LayoutStore(context)
        rings = RingStore(context, HomePages.rings.map { it.id })
        settings = SettingsStore(context)
        feature = NewAppsToHome(context, MutableStateFlow(null), layout, rings, settings)
    }

    @Before
    fun setUp() {
        // The home screen as saved before the test, with the first list of apps already seen.
        StoreWriter.runOn(Runnable::run)
        context.getSharedPreferences(NewAppsToHome.PREFS, 0).edit().clear().commit()
        open()
        layout.update { Fixtures.layout() }
        rings.replace(mapOf(HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, Fixtures.ringA[0].key)))
        feature.onApps(Fixtures.allApps)
        StoreWriter.runOn(held)
    }

    @After
    fun tearDown() {
        StoreWriter.runOn(null)
    }

    /** The process dies now: queued writes are lost, and a new process reads the files. */
    private fun restart() {
        held.queue.clear()
        StoreWriter.runOn(Runnable::run)
        open()
    }

    private fun timesOnGrid(key: String) = layout.state.value.gridItems.count { it.ref == key }

    @Test
    fun theSeenList_isQueuedAfterTheLayoutThatPlacesTheNewApp() {
        feature.onApps(Fixtures.allApps + newApp)
        assertEquals(1, timesOnGrid(newApp.key))
        assertEquals("the layout, then the seen list", 2, held.queue.size)

        // Only the first write reaches the disk: it's the layout with the app placed.
        held.runNext()
        restart()
        assertEquals(1, timesOnGrid(newApp.key))
    }

    @Test
    fun wherever_theProcessDies_theNewAppIsOnHomeExactlyOnce() {
        for (written in 0..2) {
            setUp()
            feature.onApps(Fixtures.allApps + newApp)
            repeat(written) { held.runNext() }

            // The next start sees the same apps installed.
            restart()
            feature.onApps(Fixtures.allApps + newApp)
            assertEquals("after $written writes", 1, timesOnGrid(newApp.key))

            // And it stays seen: taken off Home, it isn't put back.
            layout.update { it.copy(gridItems = emptyList()) }
            feature.onApps(Fixtures.allApps + newApp)
            assertEquals("after $written writes", 0, timesOnGrid(newApp.key))
            tearDown()
        }
    }

    @Test
    fun beforeItsWritesRun_itGoesByWhatItHasSeen() {
        feature.onApps(Fixtures.allApps + newApp)
        assertEquals(1, timesOnGrid(newApp.key))
        layout.update { it.copy(gridItems = emptyList()) }

        // Nothing has reached the disk yet. The same app again, and a second icon of its package
        // (the file would still say neither was seen): neither is put on Home.
        val second = newApp.copy(key = "N0second#0", component = ComponentName(newApp.packageName, "${newApp.packageName}.Second"))
        feature.onApps(Fixtures.allApps + newApp + second)
        assertTrue(layout.state.value.gridItems.isEmpty())
        assertTrue(feature.stillSeen(listOf(newApp.key)).isNotEmpty())

        // Forgotten (uninstalled), still before any write: it's no longer seen.
        feature.forget(setOf(newApp.key, second.key))
        assertTrue(feature.stillSeen(listOf(newApp.key, second.key)).isEmpty())

        // Every change was saved in order: a new start reads the same.
        held.runAll()
        StoreWriter.runOn(Runnable::run)
        open()
        assertTrue(feature.stillSeen(listOf(newApp.key, second.key)).isEmpty())
        assertEquals(Fixtures.allApps.map { it.key }.toSet(), feature.stillSeen(Fixtures.allApps.map { it.key }))
    }
}
