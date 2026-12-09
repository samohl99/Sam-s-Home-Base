package com.homebase.launcher.data

import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import java.text.Collator
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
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
 * and when the phone's language or display density changes (names, A-Z order and icon bitmaps
 * depend on them). `null` until the first load finishes. Lives as long as the process
 * (see LauncherGraph), so it never unregisters.
 *
 * Apps uninstalled for good (not updated, not paused, not on an SD card taken out) and removed
 * profiles are also announced on [removals], so the home screen can give their places up.
 */
class AppRepository(
    context: Context,
    private val scope: CoroutineScope,
    /** The system's answers about apps no longer listed (faked in tests). */
    val presence: AppPresence = SystemAppPresence(context.applicationContext),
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

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            reload()
            confirmRemoval(packageName, user)
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()

        // Digital Wellbeing app timers, Modes and "Pause app" suspend packages: their icons go grey.
        override fun onPackagesSuspended(packageNames: Array<out String>, user: UserHandle) = reload()
        override fun onPackagesUnsuspended(packageNames: Array<out String>, user: UserHandle) = reload()
    }

    /** Work profile added, removed, paused or resumed ("Aplicaciones de trabajo"). */
    private val profileReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (isProfileRemoved(intent.action)) _removals.tryEmit(AppRemoval.ProfileGone)
            reload()
        }
    }

    /** The configuration of the last load: app names follow the language, icon bitmaps the density. */
    private var loadedConfig = Configuration(this.context.resources.configuration)

    private val configCallback = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            if (needsReload(loadedConfig, newConfig)) {
                loadedConfig = Configuration(newConfig)
                reload()
            }
        }

        @Deprecated("Required by ComponentCallbacks; nothing to free")
        override fun onLowMemory() = Unit
    }

    init {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        ContextCompat.registerReceiver(this.context, profileReceiver, profileFilter(), ContextCompat.RECEIVER_NOT_EXPORTED)
        this.context.registerComponentCallbacks(configCallback)
        reload(debounce = false)
    }

    private fun reload(debounce: Boolean = true) {
        loadJob?.cancel()
        loadJob = scope.launch {
            if (debounce) delay(RELOAD_DEBOUNCE_MS) // installs fire several callbacks in a row
            _apps.value = loadAll()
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

    private suspend fun loadAll(): List<AppEntry> = withContext(Dispatchers.IO) {
        val metrics = context.resources.displayMetrics
        val iconPx = (ICON_BITMAP_DP * metrics.density).roundToInt()
        val ownPackage = context.packageName
        val collator = Collator.getInstance()
        coroutineScope {
            launcherApps.profiles.flatMap { user ->
                val serial = userManager.getSerialNumberForUser(user)
                val quiet = isQuiet(user)
                launcherApps.getActivityList(null, user)
                    .filter { it.componentName.packageName != ownPackage }
                    .map { info -> async { info.toEntry(user, serial, quiet, metrics.densityDpi, iconPx) } }
            }.awaitAll()
        }.filterNotNull().sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    private fun isQuiet(user: UserHandle): Boolean = try {
        userManager.isQuietModeEnabled(user)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Can't tell whether $user is paused", e)
        false
    }

    private fun LauncherActivityInfo.toEntry(user: UserHandle, serial: Long, quietUser: Boolean, densityDpi: Int, iconPx: Int): AppEntry? =
        try {
            AppEntry(
                key = "${componentName.flattenToShortString()}#$serial",
                component = componentName,
                user = user,
                label = label?.toString().orEmpty(),
                // getBadgedIcon adds the work-profile briefcase; the system applies the device's icon shape.
                icon = getBadgedIcon(densityDpi).toBitmap(iconPx, iconPx).asImageBitmap(),
                // Like Launcher3: suspended packages and apps of a paused work profile are drawn grey.
                paused = quietUser || applicationInfo.flags and ApplicationInfo.FLAG_SUSPENDED != 0,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Skipping $componentName", e)
            null
        }

    internal companion object {
        const val TAG = "AppRepository"

        /** Bitmap size; big enough for the front app on the ring without upscaling. */
        const val ICON_BITMAP_DP = 80

        /** Changes closer together than this are loaded once. */
        const val RELOAD_DEBOUNCE_MS = 300L

        /** Removals waiting for their listener; [removals] never makes a callback wait. */
        private const val REMOVALS_BUFFER = 64

        /** Whether [action] (of [profileFilter]'s broadcasts) says a profile was removed for good ([AppRemoval.ProfileGone]). */
        fun isProfileRemoved(action: String?): Boolean =
            action == Intent.ACTION_MANAGED_PROFILE_REMOVED ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && action == Intent.ACTION_PROFILE_REMOVED)

        /** App names (and their A-Z order) follow the language; icon bitmaps are made for one density. */
        fun needsReload(loaded: Configuration, now: Configuration): Boolean =
            loaded.locales != now.locales || loaded.densityDpi != now.densityDpi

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
