package com.homebase.launcher

import android.content.Context
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.view.View
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.homebase.launcher.data.StoreWriter
import java.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The Work tab's "Pause work apps" / "Resume" asks the system to pause or resume the work profile
 * (its quiet mode), and a refusal doesn't crash the home screen. The home screen asks off the main
 * thread: the system stops or starts the profile before that call returns.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkAppsPauseTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val userManager = context.getSystemService(UserManager::class.java)
    private val viewModels = ViewModelStore()

    @Before
    fun setUp() {
        // The home screen's stores save at once, as in HomeViewModelTest.
        StoreWriter.runOn(Runnable::run)
    }

    @After
    fun tearDown() {
        viewModels.clear()
        StoreWriter.runOn(null)
    }

    private fun workProfile(): UserHandle {
        shadowOf(userManager).addProfile(Process.myUid() / PER_USER_RANGE, WORK_USER, "Work", FLAG_PROFILE or FLAG_MANAGED_PROFILE)
        return UserHandle.getUserHandleForUid(WORK_USER * PER_USER_RANGE)
    }

    /** The home screen's actions as HomeScreen makes them, or asking the system on [background]. */
    private fun homeActions(background: CoroutineDispatcher? = null): AppHomeActions {
        val factory = ViewModelProvider.AndroidViewModelFactory(RuntimeEnvironment.getApplication())
        val viewModel = ViewModelProvider(viewModels, factory)[HomeViewModel::class.java]
        val view = View(context)
        return if (background == null) AppHomeActions(viewModel, context, view) else AppHomeActions(viewModel, context, view, background)
    }

    @Test
    fun pausesAndResumesTheWorkProfile() {
        // Allowed, as for the default home app while it's in front.
        val work = workProfile()

        assertTrue(SystemActions.setWorkAppsPaused(context, work, paused = true))
        assertTrue(userManager.isQuietModeEnabled(work))

        assertTrue(SystemActions.setWorkAppsPaused(context, work, paused = false))
        assertFalse(userManager.isQuietModeEnabled(work))
    }

    @Test
    fun aRefusal_changesNothing_andDoesntCrash() {
        val work = workProfile()
        // Not allowed (not the default home app): the system throws, the button just does nothing.
        shadowOf(userManager).enforcePermissionChecks(true)
        assertFalse(SystemActions.setWorkAppsPaused(context, work, paused = true))
        assertFalse(userManager.isQuietModeEnabled(work))
    }

    /**
     * The tap returns at once: the system is asked on the background dispatcher, never on the
     * thread that tapped (the main thread on the phone).
     */
    @Test
    fun theHomeScreen_asksOnTheBackgroundDispatcher_notInTheTap() {
        val work = workProfile()
        val background = StandardTestDispatcher()
        val actions = homeActions(background)

        actions.setWorkAppsPaused(work, paused = true)
        assertFalse(userManager.isQuietModeEnabled(work))
        background.scheduler.advanceUntilIdle()
        assertTrue(userManager.isQuietModeEnabled(work))

        actions.setWorkAppsPaused(work, paused = false)
        assertTrue(userManager.isQuietModeEnabled(work))
        background.scheduler.advanceUntilIdle()
        assertFalse(userManager.isQuietModeEnabled(work))
    }

    /** As the phone makes them, the actions get the work apps paused from a background thread. */
    @Test
    fun byDefault_theRequestGoesThroughFromABackgroundThread() {
        val work = workProfile()
        homeActions().setWorkAppsPaused(work, paused = true)
        val deadline = System.currentTimeMillis() + 5_000
        while (!userManager.isQuietModeEnabled(work)) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out waiting for the work profile to pause")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(5)
        }
    }

    private companion object {
        const val WORK_USER = 10
        const val PER_USER_RANGE = 100_000

        // UserInfo's flags (a hidden class).
        const val FLAG_MANAGED_PROFILE = 0x20
        const val FLAG_PROFILE = 0x1000
    }
}
