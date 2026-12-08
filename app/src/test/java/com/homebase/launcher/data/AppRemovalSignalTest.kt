package com.homebase.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowUserManager.UserState

/**
 * [AppRepository.removals] against Robolectric's LauncherApps: only an app the system confirms
 * uninstalled is announced (not one that's still there, as after an update), and a removed
 * profile is; [SystemAppPresence] decides nothing about a profile it can't look into.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppRemovalSignalTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val me: UserHandle = Process.myUserHandle()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @After
    fun tearDown() = scope.cancel()

    /** The phone's user is unlocked (Robolectric starts it in no state at all). */
    private fun unlocked(state: UserState = UserState.STATE_RUNNING_UNLOCKED) = shadowOf(userManager).setUserState(me, state)

    /** A repository whose removals are collected into the returned list. */
    private fun listen(): MutableList<AppRemoval> {
        unlocked()
        val repository = AppRepository(context, scope, io = Dispatchers.Unconfined)
        val got = mutableListOf<AppRemoval>()
        scope.launch { repository.removals.collect { got += it } }
        return got
    }

    private fun idle() = repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }

    private fun installed(pkg: String) = shadowOf(launcherApps).addApplicationInfo(me, pkg, ApplicationInfo().apply { packageName = pkg })

    @Test
    fun anUninstall_isAnnounced_withItsProfile() {
        val got = listen()
        shadowOf(launcherApps).notifyPackageRemoved("com.example.trial")
        idle()
        assertEquals(listOf(AppRemoval.Package("com.example.trial", userManager.getSerialNumberForUser(me))), got)
    }

    @Test
    fun anAppTheSystemStillHas_isNotAnnounced() {
        installed("com.example.mail")
        val got = listen()
        shadowOf(launcherApps).notifyPackageRemoved("com.example.mail")
        idle()
        assertTrue(got.isEmpty())
    }

    @Test
    fun aRemovedProfile_isAnnounced_otherProfileChangesAreNot() {
        val got = listen()
        context.sendBroadcast(Intent(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE))
        idle()
        assertTrue(got.isEmpty())
        context.sendBroadcast(Intent(Intent.ACTION_MANAGED_PROFILE_REMOVED))
        idle()
        assertEquals(listOf(AppRemoval.ProfileGone), got)
        assertTrue(AppRepository.isProfileRemoved(Intent.ACTION_PROFILE_REMOVED))
        assertFalse(AppRepository.isProfileRemoved(Intent.ACTION_PROFILE_ADDED))
    }

    @Test
    fun systemPresence_answersOnlyForAProfileItCanLookInto() {
        unlocked()
        val presence = SystemAppPresence(context)
        val serial = userManager.getSerialNumberForUser(me)
        installed("com.example.mail")
        assertTrue(presence.userExists(serial))
        assertEquals(true, presence.isInstalled("com.example.mail", serial))
        assertEquals(false, presence.isInstalled("com.example.trial", serial))

        // A profile that's gone: it no longer exists, and nothing is said about its apps.
        assertFalse(presence.userExists(4242))
        assertNull(presence.isInstalled("com.example.mail", 4242))

        // Locked (its apps can't all be seen): undecided, so nothing is taken off.
        unlocked(UserState.STATE_RUNNING_LOCKED)
        assertNull(presence.isInstalled("com.example.trial", serial))
    }
}
