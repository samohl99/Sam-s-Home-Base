package com.homebase.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.LauncherUserInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLauncherApps
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * The real app list against Robolectric's LauncherApps: apps installed and removed, apps paused
 * by Digital Wellbeing, a paused work profile, and a language or density change reloading the
 * names (and icons) without any package event. Work profiles are told apart from clones, and a
 * package event reads only that package again, keeping every unchanged entry and bitmap.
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

    /**
     * Runs the main looper past the reload delay. With a repository whose loads run in place
     * (`io = Dispatchers.Unconfined`), any reload on its way has then finished.
     */
    private fun pastReloadDelay() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(AppRepository.RELOAD_DEBOUNCE_MS * 2))

    /** A repository whose loads run on the main thread, in place: done as soon as the looper runs them. */
    private fun inPlaceRepository() = AppRepository(context, scope, io = Dispatchers.Unconfined)

    /** Calls [call] on every LauncherApps callback, on the main thread as the system does. */
    private fun notify(call: LauncherApps.Callback.() -> Unit) {
        Handler(Looper.getMainLooper()).post { callbacks().forEach(call) }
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
        // Loads run in place, so "no reload happened" is known for sure once the looper has run.
        val repository = inPlaceRepository()
        repository.awaitPackages("com.example.alpha")
        val app = RuntimeEnvironment.getApplication()

        // Something LauncherApps doesn't announce, so only a reload shows it.
        install(activity("com.example.beta", "Beta"))
        val loads = repository.completedLoads
        val dark = Configuration(app.resources.configuration).apply {
            uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL
        }
        app.onConfigurationChanged(dark)
        pastReloadDelay()
        assertEquals("dark mode doesn't reload", loads, repository.completedLoads)
        assertEquals("dark mode doesn't change names", listOf("com.example.alpha"), repository.apps.value?.map { it.packageName })

        // The same wait does see a reload when there is one.
        val spanish = Configuration(dark).apply { setLocales(LocaleList(Locale.forLanguageTag("es-ES"))) }
        app.onConfigurationChanged(spanish)
        pastReloadDelay()
        assertEquals(loads + 1, repository.completedLoads)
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

    /** Adds a profile of the phone's user: a work profile ([managed]) or another kind (a clone). */
    private fun addProfile(userId: Int, managed: Boolean): UserHandle {
        val userManager = context.getSystemService(UserManager::class.java)
        val flags = if (managed) FLAG_PROFILE or FLAG_MANAGED_PROFILE else FLAG_PROFILE
        shadowOf(userManager).addProfile(Process.myUid() / PER_USER_RANGE, userId, if (managed) "Work" else "Clone", flags)
        return UserHandle.getUserHandleForUid(userId * PER_USER_RANGE)
    }

    /** Android 15+ says which profile is a work profile: only its apps are work apps, not a clone's. */
    @Test
    @Config(shadows = [ProfileTypeLauncherApps::class])
    fun managedProfile_isWork_cloneAndOwnUserAreNot() {
        val work = addProfile(WORK_USER, managed = true)
        val clone = addProfile(CLONE_USER, managed = false)
        ProfileTypeLauncherApps.types[work] = UserManager.USER_TYPE_PROFILE_MANAGED
        ProfileTypeLauncherApps.types[clone] = UserManager.USER_TYPE_PROFILE_CLONE
        install(activity("com.example.mail", "Mail"))
        install(activity("com.example.office", "Office", user = work))
        install(activity("com.example.chat", "Chat", user = clone))
        val repository = inPlaceRepository()
        val loaded = repository.awaitPackages("com.example.chat", "com.example.mail", "com.example.office")
        assertEquals(listOf(false, false, true), loaded.map { it.isWork })
        assertEquals(listOf(clone, me, work), loaded.map { it.user })
        assertTrue(loaded.none { it.profilePaused })
    }

    /** When the system doesn't say what kind of profile it is (as before Android 15), any other profile is work. */
    @Test
    fun profileOfUnknownKind_countsAsWork() {
        val work = addProfile(WORK_USER, managed = true)
        install(activity("com.example.mail", "Mail"))
        install(activity("com.example.office", "Office", user = work))
        val loaded = inPlaceRepository().awaitPackages("com.example.mail", "com.example.office")
        assertEquals(listOf(false, true), loaded.map { it.isWork })
    }

    /**
     * Pausing the work profile flips only the work apps: they're paused with their profile, keep
     * their bitmaps, and the personal apps keep their very entries.
     */
    @Test
    fun pausingWorkApps_keepsEveryIcon_andThePersonalEntries() {
        val userManager = context.getSystemService(UserManager::class.java)
        val work = addProfile(WORK_USER, managed = true)
        install(activity("com.example.mail", "Mail"))
        install(activity("com.example.office", "Office", user = work))
        val repository = inPlaceRepository()
        val before = repository.awaitPackages("com.example.mail", "com.example.office")

        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(MODIFY_QUIET_MODE)
        userManager.requestQuietModeEnabled(true, work)
        val paused = repository.await("work apps paused") { list -> list[1].profilePaused }
        assertTrue(paused[1].paused)
        assertSame(before[0], paused[0])
        assertSame(before[1].icon, paused[1].icon)
    }

    /**
     * A package event reads only that package again: every other app keeps its very entry (an app
     * gone from LauncherApps without a word stays until it's announced), the package's own icon
     * bitmap is kept while it looks the same, and when nothing changed the list stays the same.
     */
    @Test
    fun packageEvent_readsOnlyThatPackage_andKeepsEverythingUnchanged() {
        install(activity("com.example.alpha", "Alpha"))
        install(activity("com.example.beta", "Beta"))
        val repository = inPlaceRepository()
        val first = repository.awaitPackages("com.example.alpha", "com.example.beta")

        uninstall(launcherApps.getActivityList("com.example.alpha", me).single())
        uninstall(launcherApps.getActivityList("com.example.beta", me).single())
        install(activity("com.example.beta", "Beta", flags = ApplicationInfo.FLAG_SUSPENDED))
        notify { onPackageChanged("com.example.beta", me) }
        val second = repository.await("beta read again") { list -> list.last().paused }
        assertEquals(listOf("com.example.alpha", "com.example.beta"), second.map { it.packageName })
        assertSame(first[0], second[0])
        assertSame(first[1].icon, second[1].icon)

        val loads = repository.completedLoads
        notify { onPackageChanged("com.example.beta", me) }
        pastReloadDelay()
        assertEquals(loads + 1, repository.completedLoads)
        assertSame(second, repository.apps.value)

        // Unsuspended: only the paused flag changes, the bitmap stays.
        uninstall(launcherApps.getActivityList("com.example.beta", me).single())
        install(activity("com.example.beta", "Beta"))
        notify { onPackagesUnsuspended(arrayOf("com.example.beta"), me) }
        val third = repository.await("beta unpaused") { list -> !list.last().paused }
        assertSame(first[0], third[0])
        assertSame(first[1].icon, third[1].icon)

        // Its removal is announced: then it goes.
        notify { onPackageRemoved("com.example.alpha", me) }
        repository.awaitPackages("com.example.beta")
    }

    /** Applying an icon theme (resource overlays) reloads the icons; dark mode doesn't. */
    @Test
    fun iconThemeChange_needsReload() {
        // assetsSeq counts the resource overlays applied; it's a hidden field.
        val loaded = Configuration(context.resources.configuration).apply { ReflectionHelpers.setField(this, "assetsSeq", 1) }
        val themed = Configuration(loaded).apply { ReflectionHelpers.setField(this, "assetsSeq", 2) }
        assertTrue(AppRepository.needsReload(loaded, themed))
        assertFalse(AppRepository.needsReload(loaded, Configuration(loaded)))
        assertFalse(AppRepository.needsReload(loaded, Configuration(loaded).apply { uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL }))
    }

    /**
     * Which Configuration.diff bits decode every icon again: none of those a rotation, a window
     * change, dark mode, a keyboard or text size bring; any bit not known to be harmless does (a
     * theme may be announced by a bit of Samsung's own), as do a language, density or overlay change.
     */
    @Test
    fun needsIconReload_onlyForChangesThatMayChangeIcons() {
        val orientation = 0x80
        val screenLayout = 0x100
        val uiMode = 0x200
        val screenSize = 0x400
        val smallestScreenSize = 0x800
        val windowConfiguration = 0x20000000
        val fontScale = 0x40000000
        val keyboardHidden = 0x20
        assertFalse(AppRepository.needsIconReload(0))
        assertFalse(AppRepository.needsIconReload(orientation))
        assertFalse(AppRepository.needsIconReload(uiMode))
        assertFalse(AppRepository.needsIconReload(screenSize or smallestScreenSize or screenLayout))
        assertFalse(AppRepository.needsIconReload(windowConfiguration))
        // A rotation as the app sees it.
        assertFalse(AppRepository.needsIconReload(orientation or screenSize or smallestScreenSize or screenLayout or windowConfiguration))
        assertFalse(AppRepository.needsIconReload(fontScale or keyboardHidden))

        assertTrue(AppRepository.needsIconReload(0x01000000))
        assertTrue(AppRepository.needsIconReload(0x01000000 or orientation or windowConfiguration))
        assertTrue(AppRepository.needsIconReload(0x80000000.toInt())) // asset paths: overlays
        assertTrue(AppRepository.needsIconReload(0x4)) // language
        assertTrue(AppRepository.needsIconReload(0x1000)) // density
    }

    /** A rotation or a bigger text size reads nothing again. */
    @Test
    fun rotationAndFontScale_dontReload() {
        val loaded = Configuration(context.resources.configuration).apply { orientation = Configuration.ORIENTATION_PORTRAIT }
        val rotated = Configuration(loaded).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
            screenWidthDp = loaded.screenHeightDp
            screenHeightDp = loaded.screenWidthDp
        }
        assertFalse(AppRepository.needsReload(loaded, rotated))
        assertFalse(AppRepository.needsReload(loaded, Configuration(loaded).apply { fontScale = loaded.fontScale * 1.3f }))
    }

    @After
    fun forgetProfileTypes() = ProfileTypeLauncherApps.types.clear()

    private companion object {
        const val CLONE_USER = 11
        const val WORK_USER = 10
        const val PER_USER_RANGE = 100_000
        const val MODIFY_QUIET_MODE = "android.permission.MODIFY_QUIET_MODE"

        // UserInfo's flags (a hidden class).
        const val FLAG_MANAGED_PROFILE = 0x20
        const val FLAG_PROFILE = 0x1000
    }
}

/**
 * Robolectric's LauncherApps, also saying what kind of profile each user is ([types]), as
 * Android 15+ does through getLauncherUserInfo (Robolectric's own says nothing).
 */
@Implements(LauncherApps::class)
class ProfileTypeLauncherApps : ShadowLauncherApps() {

    @Implementation(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    protected fun getLauncherUserInfo(user: UserHandle): LauncherUserInfo? {
        val type = types[user] ?: return null
        // Its constructor is hidden.
        return ReflectionHelpers.callConstructor(
            LauncherUserInfo::class.java,
            ClassParameter.from(String::class.java, type),
            ClassParameter.from(Int::class.javaPrimitiveType, 0),
            ClassParameter.from(Bundle::class.java, Bundle()),
        )
    }

    companion object {
        /** User types (UserManager.USER_TYPE_*) by profile; cleared after each test. */
        val types = HashMap<UserHandle, String>()
    }
}
