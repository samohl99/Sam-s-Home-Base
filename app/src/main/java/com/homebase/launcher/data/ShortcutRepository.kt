package com.homebase.launcher.data

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.os.Bundle
import android.os.UserHandle
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

/**
 * What an app's long-press menu needs from the system: its app shortcuts (and their icons),
 * whether it has widgets, and whether it can be uninstalled.
 *
 * Every query here is a binder call: call them off the main thread.
 */
class ShortcutRepository(context: Context) {

    private val context: Context = context.applicationContext
    private val launcherApps = this.context.getSystemService(LauncherApps::class.java)

    /**
     * Only the default home app may read other apps' shortcuts. False while Home Base is
     * opened as an ordinary app (One UI Home still the default).
     */
    fun canReadShortcuts(): Boolean = try {
        launcherApps.hasShortcutHostPermission()
    } catch (e: SecurityException) {
        false
    } catch (e: IllegalStateException) {
        false // the profile is locked
    }

    /**
     * The shortcuts [component] publishes (manifest and dynamic), in the order its menu shows
     * them: see [ShortcutOrder.forMenu]. Empty when Home Base isn't the default home.
     */
    fun shortcutsFor(component: ComponentName, user: UserHandle): List<ShortcutInfo> {
        if (!canReadShortcuts()) return emptyList()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(component.packageName)
            .setActivity(component)
            // Pinned shortcuts are the ones already placed on a home screen; menus show published ones only.
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
        val found = try {
            launcherApps.getShortcuts(query, user).orEmpty()
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to read shortcuts of $component", e)
            emptyList()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Profile locked; no shortcuts for $component", e)
            emptyList()
        }
        return ShortcutOrder.forMenu(
            found.filter { it.isEnabled },
            isManifest = { it.isDeclaredInManifest },
            rank = { it.rank },
        )
    }

    /** The shortcut's icon, drawn into a [sizePx] square (adaptive icons get the system's icon shape). */
    fun iconFor(shortcut: ShortcutInfo, sizePx: Int): ImageBitmap? = try {
        launcherApps.getShortcutIconDrawable(shortcut, context.resources.displayMetrics.densityDpi)
            ?.toBitmap(sizePx, sizePx)
            ?.asImageBitmap()
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalStateException) {
        null
    } catch (e: IllegalArgumentException) {
        null // zero-sized drawable
    }

    /** Starts [shortcut] zooming out of [sourceBounds]. False (and logged) if it can't start. */
    fun start(shortcut: ShortcutInfo, sourceBounds: Rect?, options: Bundle?): Boolean = try {
        launcherApps.startShortcut(shortcut, sourceBounds, options)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Shortcut ${shortcut.id} of ${shortcut.`package`} is gone or disabled", e)
        false
    } catch (e: IllegalStateException) {
        Log.w(TAG, "Profile locked; can't start ${shortcut.id}", e)
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "Not allowed to start ${shortcut.id}", e)
        false
    }

    /** Whether [packageName] offers widgets for the home screen (One UI's menu shows "Widgets" then). */
    fun hasWidgets(packageName: String, user: UserHandle): Boolean = try {
        AppWidgetManager.getInstance(context)
            .getInstalledProvidersForPackage(packageName, user)
            .any { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
    } catch (e: SecurityException) {
        false
    } catch (e: IllegalStateException) {
        false
    }

    /**
     * Whether the menu offers "Uninstall": apps the user installed, and updates of preinstalled
     * apps (the system dialog then offers to uninstall the updates). Plain system apps can't be.
     */
    fun canUninstall(packageName: String, user: UserHandle): Boolean = try {
        val flags = launcherApps.getApplicationInfo(packageName, 0, user).flags
        flags and ApplicationInfo.FLAG_SYSTEM == 0 || flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
    } catch (e: PackageManager.NameNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    private companion object {
        const val TAG = "ShortcutRepository"
    }
}

/** How a long-press menu picks and orders an app's shortcuts (as Launcher3 and One UI do). */
object ShortcutOrder {
    /** One UI shows at most this many shortcuts in an app's menu. */
    const val MAX_SHORTCUTS = 4

    /**
     * Manifest shortcuts first, then dynamic ones, each by rank; at most [max]. When there are
     * too many, dynamic shortcuts give way first.
     */
    fun <T> forMenu(shortcuts: List<T>, isManifest: (T) -> Boolean, rank: (T) -> Int, max: Int = MAX_SHORTCUTS): List<T> =
        shortcuts
            .sortedWith(compareBy<T>({ if (isManifest(it)) 0 else 1 }, { rank(it) }))
            .take(max)
}
