package com.homebase.launcher

import android.content.Context
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The Work tab's "Pause work apps" / "Resume" asks the system to pause or resume the work profile
 * (its quiet mode), and a refusal doesn't crash the home screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkAppsPauseTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val userManager = context.getSystemService(UserManager::class.java)

    private fun workProfile(): UserHandle {
        shadowOf(userManager).addProfile(Process.myUid() / PER_USER_RANGE, WORK_USER, "Work", FLAG_PROFILE or FLAG_MANAGED_PROFILE)
        return UserHandle.getUserHandleForUid(WORK_USER * PER_USER_RANGE)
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

    private companion object {
        const val WORK_USER = 10
        const val PER_USER_RANGE = 100_000

        // UserInfo's flags (a hidden class).
        const val FLAG_MANAGED_PROFILE = 0x20
        const val FLAG_PROFILE = 0x1000
    }
}
