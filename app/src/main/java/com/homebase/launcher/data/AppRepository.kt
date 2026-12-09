package com.homebase.launcher.data

import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import java.text.Collator
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An app, or a whole profile's apps, gone from the phone for good (see [AppRepository.removals]). */
sealed interface AppRemoval {
    /** [packageName] was uninstalled from the profile with serial [userSerial]. */
    data class Package(val packageName: String, val userSerial: Long) : AppRemoval

    /**
     * A profile (a work profile, a clone, private space) is being removed. Its serial can't be
     * read any more: the profiles that no longer exist are the ones whose serial has no user
     * ([AppPresence.userExists]). The system sends this before it has finished removing the
     * profile, so for a while (seconds, longer for a big profile) the removed one can still be
     * found by its serial: listeners look again later (see HomeViewModel's AppRemovals).
     */
    data object ProfileGone : AppRemoval
}

/**
 * What the system says about apps that are no longer in the app list. Blocking (binder calls):
 * call it off the main thread. Faked in tests.
 */
interface AppPresence {
    /**
     * Whether the user profile with serial [userSerial] still exists. A profile being removed
     * still does until the system has finished removing it; a serial is never given out again.
     */
    fun userExists(userSerial: Long): Boolean

    /**
     * Whether [packageName] is installed in the profile [userSerial]: false only when the system
     * says it isn't (it was uninstalled), null when that can't be told now: the profile is gone,
     * locked or paused (its apps can't be looked up then), or the system didn't answer.
     */
    fun isInstalled(packageName: String, userSerial: Long): Boolean?
}

/** [AppPresence] from LauncherApps and UserManager. */
internal class SystemAppPresence(context: Context) : AppPresence {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    override fun userExists(userSerial: Long): Boolean = userManager.getUserForSerialNumber(userSerial) != null

    override fun isInstalled(packageName: String, userSerial: Long): Boolean? {
        val user = userManager.getUserForSerialNumber(userSerial) ?: return null
        return try {
            when {
                // A locked or paused profile's apps can't all be seen: nothing is decided about them.
                !userManager.isUserUnlocked(user) || userManager.isQuietModeEnabled(user) -> null
                info(packageName, 0, user) != null -> true
                // Still installed for the profile but out of reach for now (on storage that was
                // taken out), like Launcher3 keeps such apps: not gone.
                info(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES, user)?.let { it.flags and ApplicationInfo.FLAG_INSTALLED != 0 } == true -> true
                // Gone, unless it still has a launcher icon (an archived app keeps one).
                else -> launcherApps.getActivityList(packageName, user).isNotEmpty()
            }
        } catch (e: RuntimeException) {
            // A profile going away meanwhile, or the system not answering.
            Log.w(AppRepository.TAG, "Can't tell whether $packageName is installed", e)
            null
        }
    }

    /** [packageName]'s ApplicationInfo in [user]'s profile, or null when the system has none. */
    private fun info(packageName: String, flags: Int, user: UserHandle): ApplicationInfo? = try {
        launcherApps.getApplicationInfo(packageName, flags, user)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

/**
 * Every app with a launcher icon, across the personal and work profiles, kept up to date as apps
 * are installed, updated, removed, paused or unpaused, as work profiles come and go or are paused,
 * and when the phone's language, display density or icon theme changes (names, A-Z order and icon
 * bitmaps depend on them). `null` until the first load finishes. Lives as long as the process
 * (see LauncherGraph), so it never unregisters.
 *
 * Only what changed is read again. A package event reads that package's apps in that profile
 * again; every other app keeps its [AppEntry], icon bitmap included, and a package whose apps look
 * the same as before keeps them too, so the list stays equal and the home screen redraws only what
 * changed (Play Store updates come in bursts). A paused or unpaused app keeps its bitmap: paused
 * apps are drawn grey, not stored grey. Profiles coming, going, being paused or resumed read every
 * profile's list again, still reusing the bitmaps; a new language, density or icon theme decodes
 * every icon again.
 *
 * Apps uninstalled for good (not updated, not paused, not on an SD card taken out) and removed
 * profiles are also announced on [removals], so the home screen can give their places up.
 */
class AppRepository(
    context: Context,
    private val scope: CoroutineScope,
    /** The system's answers about apps no longer listed (faked in tests). */
    val presence: AppPresence = SystemAppPresence(context.applicationContext),
    /** Where apps are read and icons decoded (tests run it in place). */
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    private val context: Context = context.applicationContext
    private val launcherApps = this.context.getSystemService(LauncherApps::class.java)
    private val userManager = this.context.getSystemService(UserManager::class.java)

    private val _apps = MutableStateFlow<List<AppEntry>?>(null)
    val apps: StateFlow<List<AppEntry>?> = _apps.asStateFlow()

    private val _removals = MutableSharedFlow<AppRemoval>(extraBufferCapacity = REMOVALS_BUFFER)

    /**
     * Apps uninstalled for good and profiles removed, as they happen (nothing is replayed: what
     * happened while no one listened is found by checking the saved keys, see HomeViewModel).
     */
    val removals: SharedFlow<AppRemoval> = _removals.asSharedFlow()

    private var loadJob: Job? = null

    /** What the next load reads again. Changed on the main thread only. */
    private var pending = Changes.NONE

    /** Loads that got to the end so far, whether the list changed or not. Main thread only. */
    @VisibleForTesting
    internal var completedLoads = 0
        private set

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            packagesChanged(listOf(packageName), user)
            confirmRemoval(packageName, user)
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) = packagesChanged(listOf(packageName), user)
        override fun onPackageChanged(packageName: String, user: UserHandle) = packagesChanged(listOf(packageName), user)
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            packagesChanged(packageNames.asList(), user)
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            packagesChanged(packageNames.asList(), user)

        // Digital Wellbeing app timers, Modes and "Pause app" suspend packages: their icons are
        // drawn grey, so their bitmaps stay.
        override fun onPackagesSuspended(packageNames: Array<out String>, user: UserHandle) =
            packagesChanged(packageNames.asList(), user, icons = false)
        override fun onPackagesUnsuspended(packageNames: Array<out String>, user: UserHandle) =
            packagesChanged(packageNames.asList(), user, icons = false)
    }

    /** Work profile added, removed, paused or resumed ("Aplicaciones de trabajo"). */
    private val profileReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (isProfileRemoved(intent.action)) _removals.tryEmit(AppRemoval.ProfileGone)
            reload(Changes(allProfiles = true))
        }
    }

    /** The configuration of the last load: app names follow the language, icon bitmaps the density and theme. */
    private var loadedConfig = Configuration(this.context.resources.configuration)

    private val configCallback = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            if (needsReload(loadedConfig, newConfig)) {
                loadedConfig = Configuration(newConfig)
                reload(Changes(allProfiles = true, allIcons = true))
            }
        }

        @Deprecated("Required by ComponentCallbacks; nothing to free")
        override fun onLowMemory() = Unit
    }

    init {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        ContextCompat.registerReceiver(this.context, profileReceiver, profileFilter(), ContextCompat.RECEIVER_NOT_EXPORTED)
        this.context.registerComponentCallbacks(configCallback)
        reload(Changes(allProfiles = true, allIcons = true), debounce = false)
    }

    /** [packageNames] of [user]'s profile changed; [icons]: their icons may have too. */
    private fun packagesChanged(packageNames: Collection<String>, user: UserHandle, icons: Boolean = true) =
        reload(Changes(packages = packageNames.associate { PackageInProfile(it, user) to icons }))

    /** Reads [changes] again (together with any still waiting), shortly: installs fire several callbacks in a row. */
    private fun reload(changes: Changes, debounce: Boolean = true) {
        pending += changes
        loadJob?.cancel()
        loadJob = scope.launch {
            if (debounce) delay(RELOAD_DEBOUNCE_MS)
            val todo = pending
            val previous = _apps.value
            val loaded = withContext(io) { load(previous, todo) }
            // Only now: a load cut short by a newer change leaves its changes to the next one.
            if (pending === todo) pending = Changes.NONE
            _apps.value = loaded
            completedLoads++
        }
    }

    /**
     * [packageName] left [user]'s app list (LauncherApps' onPackageRemoved, which an update never
     * calls): announced on [removals] once the system confirms it's no longer installed there.
     * The serial is read now, while the profile surely still exists.
     */
    private fun confirmRemoval(packageName: String, user: UserHandle) {
        val serial = try {
            userManager.getSerialNumberForUser(user)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't read the profile of removed $packageName", e)
            return
        }
        if (serial < 0) return
        scope.launch {
            val installed = withContext(io) { presence.isInstalled(packageName, serial) }
            if (installed == false) _removals.tryEmit(AppRemoval.Package(packageName, serial))
        }
    }

    /**
     * The app list after [changes], built on [previous] (null: nothing loaded yet, so everything
     * is read). Entries that come out the same as before are [previous]'s own, and [previous]
     * itself is returned when nothing changed. Blocking (binder calls, icon decoding): runs on [io].
     */
    private suspend fun load(previous: List<AppEntry>?, changes: Changes): List<AppEntry> = coroutineScope {
        val metrics = context.resources.displayMetrics
        val icons = IconSource(metrics.densityDpi, (ICON_BITMAP_DP * metrics.density).roundToInt())
        val known = previous.orEmpty().associateBy { it.key }
        val profiles = launcherApps.profiles
        val read = HashMap<UserHandle, Profile>()
        fun profile(user: UserHandle) = read.getOrPut(user) { profileOf(user) }

        if (previous == null || changes.allProfiles) {
            val entries = profiles.flatMap { user ->
                val activities = try {
                    activities(null, user)
                } catch (e: RuntimeException) {
                    // A profile going away meanwhile: its apps stay until the next look.
                    Log.w(TAG, "Can't list the apps of $user", e)
                    return@flatMap previous.orEmpty().filter { it.user == user }.map { CompletableDeferred<AppEntry?>(it) }
                }
                val p = profile(user)
                activities.map { info ->
                    val decode = changes.allIcons || changes.packages[PackageInProfile(info.componentName.packageName, user)] == true
                    async { info.toEntry(p, known, decode, icons) }
                }
            }.awaitAll().filterNotNull().sortedWith(order())
            return@coroutineScope if (previous != null && entries == previous) previous else entries
        }

        // Only the packages that changed; a profile no longer listed has none.
        val failed = HashSet<PackageInProfile>()
        val fresh = ArrayList<Deferred<AppEntry?>>()
        for ((pkg, decode) in changes.packages) {
            if (pkg.user !in profiles) continue
            val activities = try {
                activities(pkg.packageName, pkg.user)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Can't list the apps of ${pkg.packageName} in ${pkg.user}", e)
                failed += pkg
                continue
            }
            val p = profile(pkg.user)
            activities.mapTo(fresh) { info -> async { info.toEntry(p, known, decode, icons) } }
        }
        val replaced = fresh.awaitAll().filterNotNull()
        fun isReplaced(app: AppEntry) = PackageInProfile(app.packageName, app.user).let { it in changes.packages && it !in failed }
        val before = previous.filter(::isReplaced)
        if (before.size == replaced.size && before.toSet() == replaced.toSet()) return@coroutineScope previous
        (previous.filterNot(::isReplaced) + replaced).sortedWith(order())
    }

    /** [user]'s launcher activities (of [packageName] only, unless null), Home Base's own left out. */
    private fun activities(packageName: String?, user: UserHandle): List<LauncherActivityInfo> =
        launcherApps.getActivityList(packageName, user).filter { it.componentName.packageName != context.packageName }

    /** A-Z by name (the phone's language), the personal profile's app first when two have the same name. */
    private fun order(): Comparator<AppEntry> {
        val collator = Collator.getInstance()
        return Comparator<AppEntry> { a, b -> collator.compare(a.label, b.label) }
            .thenBy { it.userSerial }
            .thenBy { it.key }
    }

    private fun profileOf(user: UserHandle): Profile {
        val quiet = isQuiet(user)
        return Profile(user, userManager.getSerialNumberForUser(user), quiet = quiet, work = isWorkProfile(user))
    }

    private fun isQuiet(user: UserHandle): Boolean = try {
        userManager.isQuietModeEnabled(user)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Can't tell whether $user is paused", e)
        false
    }

    /**
     * Whether [user] is a work profile, whose apps go on the Apps screen's Work tab. Android 15
     * and later say what kind of profile it is: only a managed one is work, not a clone (Samsung's
     * Dual Messenger) nor private space. Before Android 15 no public API tells them apart, so
     * every profile other than the phone's own user counts as work (as it does when the system
     * doesn't answer).
     */
    private fun isWorkProfile(user: UserHandle): Boolean {
        if (user == Process.myUserHandle()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val type = try {
                launcherApps.getLauncherUserInfo(user)?.userType
            } catch (e: RuntimeException) {
                Log.w(TAG, "Can't tell what kind of profile $user is", e)
                null
            }
            if (type != null) return type == UserManager.USER_TYPE_PROFILE_MANAGED
        }
        return true
    }

    /**
     * This activity as an app, reusing [known]'s entry (same activity and profile) when nothing
     * about it changed. Its icon is decoded only when [decode] is set or there is no earlier one.
     */
    private fun LauncherActivityInfo.toEntry(profile: Profile, known: Map<String, AppEntry>, decode: Boolean, icons: IconSource): AppEntry? =
        try {
            val key = "${componentName.flattenToShortString()}#${profile.serial}"
            val cached = known[key]
            val entry = AppEntry(
                key = key,
                component = componentName,
                user = profile.user,
                label = label?.toString().orEmpty(),
                icon = if (cached != null && !decode) cached.icon else icons.decode(this, cached?.icon),
                // Like Launcher3: suspended packages and apps of a paused work profile are drawn grey.
                paused = profile.quiet || applicationInfo.flags and ApplicationInfo.FLAG_SUSPENDED != 0,
                isWork = profile.work,
                profilePaused = profile.quiet,
            )
            if (entry == cached) cached else entry
        } catch (e: Exception) {
            Log.w(TAG, "Skipping $componentName", e)
            null
        }

    /** A user profile as one load saw it. */
    private class Profile(val user: UserHandle, val serial: Long, val quiet: Boolean, val work: Boolean)

    /** Icon bitmaps at one density and size. */
    private class IconSource(private val densityDpi: Int, private val sizePx: Int) {
        /** [info]'s icon, or [previous] when it looks exactly the same (so its app stays equal). */
        fun decode(info: LauncherActivityInfo, previous: ImageBitmap?): ImageBitmap {
            // getBadgedIcon adds the work-profile briefcase; the system applies the device's icon shape.
            val bitmap = info.getBadgedIcon(densityDpi).toBitmap(sizePx, sizePx)
            return if (previous != null && bitmap.sameAs(previous.asAndroidBitmap())) previous else bitmap.asImageBitmap()
        }
    }

    /** One package in one profile. */
    private data class PackageInProfile(val packageName: String, val user: UserHandle)

    /** What a load reads again. */
    private class Changes(
        /** Every profile's list of apps (profiles added, removed, paused or resumed). */
        val allProfiles: Boolean = false,
        /** Every icon decoded again (a new language, density or icon theme). */
        val allIcons: Boolean = false,
        /** Packages read again; true when their icons may have changed too (not just paused). */
        val packages: Map<PackageInProfile, Boolean> = emptyMap(),
    ) {
        operator fun plus(other: Changes): Changes = Changes(
            allProfiles = allProfiles || other.allProfiles,
            allIcons = allIcons || other.allIcons,
            packages = (packages.keys + other.packages.keys).associateWith { packages[it] == true || other.packages[it] == true },
        )

        companion object {
            val NONE = Changes()
        }
    }

    internal companion object {
        const val TAG = "AppRepository"

        /** Bitmap size; big enough for the front app on the ring without upscaling. */
        const val ICON_BITMAP_DP = 80

        /** Changes closer together than this are loaded once. */
        const val RELOAD_DEBOUNCE_MS = 300L

        /** Removals waiting for their listener; [removals] never makes a callback wait. */
        private const val REMOVALS_BUFFER = 64

        /**
         * Configuration.diff's bit for a change of the resources' asset paths (ActivityInfo's
         * CONFIG_ASSETS_PATHS, hidden in older SDKs): resource overlays such as an icon theme or
         * icon shape were applied, so the system's app icons may look different.
         */
        private const val CONFIG_ASSETS_PATHS = 0x80000000.toInt()

        /**
         * Configuration.diff's bits taken to leave app icons and names as they are: the screen's
         * orientation, size and layout, keyboards and other input, dark mode (as before; an app
         * with its own dark icon is rare), text size and weight, colour mode, the SIM's country
         * and network, layout direction, grammatical gender, and the window's own configuration
         * (a hidden bit set at every rotation or window change).
         */
        private const val ICON_NEUTRAL_CHANGES =
            ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE or
                ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or ActivityInfo.CONFIG_SCREEN_LAYOUT or
                ActivityInfo.CONFIG_KEYBOARD or ActivityInfo.CONFIG_KEYBOARD_HIDDEN or
                ActivityInfo.CONFIG_NAVIGATION or ActivityInfo.CONFIG_TOUCHSCREEN or
                ActivityInfo.CONFIG_UI_MODE or ActivityInfo.CONFIG_FONT_SCALE or
                ActivityInfo.CONFIG_FONT_WEIGHT_ADJUSTMENT or ActivityInfo.CONFIG_COLOR_MODE or
                ActivityInfo.CONFIG_MCC or ActivityInfo.CONFIG_MNC or ActivityInfo.CONFIG_LAYOUT_DIRECTION or
                // CONFIG_GRAMMATICAL_GENDER (API 34) and the hidden CONFIG_WINDOW_CONFIGURATION.
                0x8000 or 0x20000000

        /**
         * Whether a configuration change ([diff]: Configuration.diff's bits) may have changed the
         * app icons or names, so every icon is decoded again: anything but [ICON_NEUTRAL_CHANGES].
         * A new language or density does, and so do an icon theme or icon shape applied as
         * resource overlays (CONFIG_ASSETS_PATHS). Galaxy Themes may tell of a new theme some
         * other way (a bit of Samsung's own): any bit not known to be harmless reloads too. A
         * reload that finds nothing changed keeps every bitmap and the app list as they were.
         */
        fun needsIconReload(diff: Int): Boolean = diff and ICON_NEUTRAL_CHANGES.inv() != 0

        /** Whether [action] (of [profileFilter]'s broadcasts) says a profile was removed for good ([AppRemoval.ProfileGone]). */
        fun isProfileRemoved(action: String?): Boolean =
            action == Intent.ACTION_MANAGED_PROFILE_REMOVED ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && action == Intent.ACTION_PROFILE_REMOVED)

        /**
         * App names (and their A-Z order) follow the language; icon bitmaps are made for one
         * density, and an icon theme (resource overlays) changes the icons themselves. Any other
         * change that isn't known to leave icons alone reloads them too ([needsIconReload]).
         */
        fun needsReload(loaded: Configuration, now: Configuration): Boolean {
            val diff = loaded.diff(now)
            return loaded.locales != now.locales || loaded.densityDpi != now.densityDpi ||
                diff and CONFIG_ASSETS_PATHS != 0 || needsIconReload(diff)
        }

        fun profileFilter(): IntentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Any kind of profile (work, clone, private space), Android 14+.
                addAction(Intent.ACTION_PROFILE_ADDED)
                addAction(Intent.ACTION_PROFILE_REMOVED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                addAction(Intent.ACTION_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
            }
        }
    }
}
