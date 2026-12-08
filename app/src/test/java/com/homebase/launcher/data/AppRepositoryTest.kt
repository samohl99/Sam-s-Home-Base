package com.homebase.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Pair
import java.time.Duration
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLauncherApps
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * The real app list against Robolectric's LauncherApps: apps installed and removed, apps paused
 * by Digital Wellbeing, a paused work profile, and a language or density change reloading the
 * names (and icons) without any package event.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppRepositoryTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val me: UserHandle = Process.myUserHandle()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @After
    fun tearDown() = scope.cancel()

    /** A launcher activity as LauncherApps returns it (its constructor is hidden). */
    private fun activity(pkg: String, label: String, user: UserHandle = me, flags: Int = 0): LauncherActivityInfo {
        val app = ApplicationInfo().apply {
            packageName = pkg
            this.flags = flags
            enabled = true
        }
        val info = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.Main"
            nonLocalizedLabel = label
            applicationInfo = app
            enabled = true
        }
        val states = ReflectionHelpers.callConstructor(
            Class.forName("android.content.pm.IncrementalStatesInfo"),
            ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            ClassParameter.from(Float::class.javaPrimitiveType, 1f),
            ClassParameter.from(Long::class.javaPrimitiveType, 0L),
        )
        val internal = ReflectionHelpers.callConstructor(
            Class.forName("android.content.pm.LauncherActivityInfoInternal"),
            ClassParameter.from(ActivityInfo::class.java, info),
            ClassParameter.from(states.javaClass, states),
            ClassParameter.from(UserHandle::class.java, user),
            ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        return ReflectionHelpers.callConstructor(
            LauncherActivityInfo::class.java,
            ClassParameter.from(Context::class.java, context),
            ClassParameter.from(internal.javaClass, internal),
        )
    }

    private fun install(info: LauncherActivityInfo) = shadowOf(launcherApps).addActivity(info.user, info)

    /** Removes [info] from what LauncherApps lists, without telling anyone (the shadow has no call for it). */
    private fun uninstall(info: LauncherActivityInfo) {
        val list = ReflectionHelpers.getStaticField<Any>(ShadowLauncherApps::class.java, "activityList")
        // A Guava Multimap: call it through its public interface.
        Class.forName("com.google.common.collect.Multimap").getMethod("remove", Any::class.java, Any::class.java).invoke(list, info.user, info)
    }

    /** Runs the main looper (callbacks, the reload's delay) until the list matches, or fails after 5 s. */
    private fun AppRepository.await(what: String, done: (List<AppEntry>) -> Boolean): List<AppEntry> {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            apps.value?.let { if (done(it)) return it }
            Thread.sleep(5)
        }
        throw AssertionError("$what: ${apps.value?.map { it.packageName }}")
    }

    /**
     * Waits for exactly these apps, in this order. Robolectric's LauncherActivityInfo names every
     * app after its package, so packages are listed in A-Z order.
     */
    private fun AppRepository.awaitPackages(vararg packages: String): List<AppEntry> =
        await("expected ${packages.toList()}") { list -> list.map { it.packageName } == packages.toList() }

    /** Lets the main looper run past the reload delay, so nothing more is on its way. */
    private fun settle() = repeat(10) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        Thread.sleep(30) // the load itself runs on Dispatchers.IO, in real time
    }

    private fun callbacks(): List<LauncherApps.Callback> =
        ReflectionHelpers.getStaticField<List<Pair<LauncherApps.Callback, Handler>>>(ShadowLauncherApps::class.java, "callbacks")
            .map { it.first }

    @Test
    fun loadsAppsSortedByName_andFollowsInstallsAndRemovals() {
        install(activity("com.example.zeta", "Zeta"))
        install(activity("com.example.alpha", "Alpha"))
        val repository = AppRepository(context, scope)
        val first = repository.awaitPackages("com.example.alpha", "com.example.zeta")
        assertEquals("com.example.alpha/.Main#0", first[0].key)
        assertFalse(first[0].paused)

        install(activity("com.example.mail", "Mail"))
        shadowOf(launcherApps).notifyPackageAdded("com.example.mail")
        repository.awaitPackages("com.example.alpha", "com.example.mail", "com.example.zeta")

        val zeta = launcherApps.getActivityList("com.example.zeta", me).single()
        uninstall(zeta)
        shadowOf(launcherApps).notifyPackageRemoved("com.example.zeta")
        repository.awaitPackages("com.example.alpha", "com.example.mail")
    }

    @Test
    fun suspendedApps_arePaused_andUnsuspendingReloads() {
        install(activity("com.example.game", "Game", flags = ApplicationInfo.FLAG_SUSPENDED))
        install(activity("com.example.mail", "Mail"))
        val repository = AppRepository(context, scope)
        val loaded = repository.awaitPackages("com.example.game", "com.example.mail")
        assertEquals(listOf(true, false), loaded.map { it.paused })

        // The app timer ends: Digital Wellbeing unsuspends the package, and only says so through this callback.
        uninstall(launcherApps.getActivityList("com.example.game", me).single())
        install(activity("com.example.game", "Game"))
        Handler(Looper.getMainLooper()).post { callbacks().forEach { it.onPackagesUnsuspended(arrayOf("com.example.game"), me) } }
        repository.await("game no longer paused") { list -> list.none { it.paused } }

        uninstall(launcherApps.getActivityList("com.example.mail", me).single())
        install(activity("com.example.mail", "Mail", flags = ApplicationInfo.FLAG_SUSPENDED))
        Handler(Looper.getMainLooper()).post { callbacks().forEach { it.onPackagesSuspended(arrayOf("com.example.mail"), me) } }
        repository.await("mail paused") { list -> list.single { it.packageName == "com.example.mail" }.paused }
    }

    @Test
    fun languageOrDensityChange_reloads_otherChangesDont() {
        install(activity("com.example.alpha", "Alpha"))
        val repository = AppRepository(context, scope)
        repository.awaitPackages("com.example.alpha")
        val app = RuntimeEnvironment.getApplication()

        // Something LauncherApps doesn't announce, so only a reload shows it.
        install(activity("com.example.beta", "Beta"))
        val dark = Configuration(app.resources.configuration).apply {
            uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL
        }
        app.onConfigurationChanged(dark)
        settle()
        assertEquals("dark mode doesn't change names", listOf("com.example.alpha"), repository.apps.value?.map { it.packageName })

        val spanish = Configuration(dark).apply { setLocales(LocaleList(Locale.forLanguageTag("es-ES"))) }
        app.onConfigurationChanged(spanish)
        repository.awaitPackages("com.example.alpha", "com.example.beta")

        install(activity("com.example.gamma", "Gamma"))
        app.onConfigurationChanged(Configuration(spanish).apply { densityDpi = spanish.densityDpi + 80 })
        repository.awaitPackages("com.example.alpha", "com.example.beta", "com.example.gamma")
    }

    @Test
    fun pausedWorkProfile_greysItsApps() {
        val userManager = context.getSystemService(UserManager::class.java)
        shadowOf(userManager).addProfile(Process.myUid() / PER_USER_RANGE, WORK_USER, "Work", FLAG_PROFILE or FLAG_MANAGED_PROFILE)
        val work = UserHandle.getUserHandleForUid(WORK_USER * PER_USER_RANGE)
        install(activity("com.example.mail", "Mail"))
        install(activity("com.example.office", "Office", user = work))
        val repository = AppRepository(context, scope)
        val loaded = repository.awaitPackages("com.example.mail", "com.example.office")
        assertEquals(work, loaded[1].user)
        assertFalse(loaded[1].paused)

        // "Aplicaciones de trabajo" turned off: the system pauses the profile and broadcasts it.
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(MODIFY_QUIET_MODE)
        userManager.requestQuietModeEnabled(true, work)
        val paused = repository.await("work apps paused") { list -> list.any { it.paused } }
        assertEquals(listOf(false, true), paused.map { it.paused })

        userManager.requestQuietModeEnabled(false, work)
        repository.await("work apps back") { list -> list.none { it.paused } }
    }

    @Test
    fun profileRemoved_reloads() {
        install(activity("com.example.mail", "Mail"))
        val repository = AppRepository(context, scope)
        repository.awaitPackages("com.example.mail")

        install(activity("com.example.office", "Office"))
        context.sendBroadcast(Intent(Intent.ACTION_MANAGED_PROFILE_REMOVED))
        repository.awaitPackages("com.example.mail", "com.example.office")
    }

    private companion object {
        const val WORK_USER = 10
        const val PER_USER_RANGE = 100_000
        const val MODIFY_QUIET_MODE = "android.permission.MODIFY_QUIET_MODE"

        // UserInfo's flags (a hidden class).
        const val FLAG_MANAGED_PROFILE = 0x20
        const val FLAG_PROFILE = 0x1000
    }
}
