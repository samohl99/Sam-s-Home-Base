package com.homebase.launcher.data

import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Every app with a launcher icon, across the personal and work profiles, kept up to date as apps
 * are installed, updated, removed, paused or unpaused, as work profiles come and go or are paused,
 * and when the phone's language or display density changes (names, A-Z order and icon bitmaps
 * depend on them). `null` until the first load finishes. Lives as long as the process
 * (see LauncherGraph), so it never unregisters.
 */
class AppRepository(context: Context, private val scope: CoroutineScope) {

    private val context: Context = context.applicationContext
    private val launcherApps = this.context.getSystemService(LauncherApps::class.java)
    private val userManager = this.context.getSystemService(UserManager::class.java)

    private val _apps = MutableStateFlow<List<AppEntry>?>(null)
    val apps: StateFlow<List<AppEntry>?> = _apps.asStateFlow()

    private var loadJob: Job? = null

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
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
        override fun onReceive(context: Context, intent: Intent) = reload()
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
