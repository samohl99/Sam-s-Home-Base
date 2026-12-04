package com.homebase.launcher.data

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.compose.ui.graphics.asImageBitmap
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
 * Every app with a launcher icon, across the personal and work profiles, kept up to date
 * as apps are installed, updated or removed. `null` until the first load finishes.
 */
class AppRepository(private val context: Context, private val scope: CoroutineScope) {

    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    private val _apps = MutableStateFlow<List<AppEntry>?>(null)
    val apps: StateFlow<List<AppEntry>?> = _apps.asStateFlow()

    private var loadJob: Job? = null

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    init {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        reload(debounce = false)
    }

    fun close() {
        launcherApps.unregisterCallback(callback)
        loadJob?.cancel()
    }

    private fun reload(debounce: Boolean = true) {
        loadJob?.cancel()
        loadJob = scope.launch {
            if (debounce) delay(300) // installs fire several callbacks in a row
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
                launcherApps.getActivityList(null, user)
                    .filter { it.componentName.packageName != ownPackage }
                    .map { info -> async { info.toEntry(user, serial, metrics.densityDpi, iconPx) } }
            }.awaitAll()
        }.filterNotNull().sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    private fun LauncherActivityInfo.toEntry(user: UserHandle, serial: Long, densityDpi: Int, iconPx: Int): AppEntry? =
        try {
            AppEntry(
                key = "${componentName.flattenToShortString()}#$serial",
                component = componentName,
                user = user,
                label = label?.toString().orEmpty(),
                // getBadgedIcon adds the work-profile briefcase; the system applies the device's icon shape.
                icon = getBadgedIcon(densityDpi).toBitmap(iconPx, iconPx).asImageBitmap(),
            )
        } catch (e: Exception) {
            Log.w(TAG, "Skipping $componentName", e)
            null
        }

    private companion object {
        const val TAG = "AppRepository"

        /** Bitmap size; big enough for the front app on the ring without upscaling. */
        const val ICON_BITMAP_DP = 80
    }
}
