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
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt

/**
 * A shortcut another app pinned to the grid pages ("Add to Home screen": a Chrome page, a
 * WhatsApp chat, a contact), as the home screen shows it. [ref] is its place in the layout
 * ([Refs.shortcut]); [activity] is the app activity it belongs to, whose icon badges it.
 * A shortcut the app turned off ([enabled] false) shows grey, and tapping it says [disabledMessage].
 */
@Immutable
data class PinnedShortcut(
    val ref: String,
    val packageName: String,
    val id: String,
    val user: UserHandle,
    val userSerial: Long,
    val label: String,
    val icon: ImageBitmap?,
    val activity: ComponentName? = null,
    val enabled: Boolean = true,
    val disabledMessage: String? = null,
)

/**
 * What an app's long-press menu needs from the system: its app shortcuts (and their icons),
 * whether it has widgets, and whether it can be uninstalled. Also the shortcuts pinned to the
 * grid pages ([pinnedIds], [loadPinned], [pin], [startPinned]).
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

    // ---- Shortcuts pinned to the grid pages ----

    /**
     * Ids of the shortcuts Home Base has pinned in [user]'s profile, by package. Null when they
     * can't be read now (Home Base isn't the default home, or the profile is locked or paused).
     */
    fun pinnedIds(user: UserHandle): Map<String, Set<String>>? {
        val query = LauncherApps.ShortcutQuery()
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY)
        val found = pinnedQuery(query, user, "pinned shortcuts") ?: return null
        return found.groupBy({ it.`package` }, { it.id }).mapValues { (_, ids) -> ids.toSet() }
    }

    /**
     * The pinned shortcuts [ids] of [packageName] in [user]'s profile (serial [userSerial]) as the
     * grid pages show them, icons [iconPx] square. Ids that aren't pinned are left out. Null when
     * they can't be read now.
     */
    fun loadPinned(packageName: String, ids: Collection<String>, user: UserHandle, userSerial: Long, iconPx: Int): List<PinnedShortcut>? {
        val query = LauncherApps.ShortcutQuery()
            .setPackage(packageName)
            .setShortcutIds(ids.toList())
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        val found = pinnedQuery(query, user, "shortcuts of $packageName") ?: return null
        return found.map { s ->
            PinnedShortcut(
                ref = Refs.shortcut(s.`package`, s.id, userSerial),
                packageName = s.`package`,
                id = s.id,
                user = user,
                userSerial = userSerial,
                label = (s.shortLabel ?: s.longLabel)?.toString().orEmpty(),
                icon = pinnedIcon(s, user, iconPx),
                activity = s.activity,
                enabled = s.isEnabled,
                disabledMessage = s.disabledMessage?.toString()?.takeIf { it.isNotBlank() },
            )
        }
    }

    /**
     * [shortcut]'s icon for the home screen, [sizePx] square. Like One UI, a work shortcut gets
     * the work profile's briefcase.
     */
    fun pinnedIcon(shortcut: ShortcutInfo, user: UserHandle, sizePx: Int): ImageBitmap? = try {
        launcherApps.getShortcutIconDrawable(shortcut, context.resources.displayMetrics.densityDpi)
            ?.let { context.packageManager.getUserBadgedIcon(it, user) }
            ?.toBitmap(sizePx, sizePx)
            ?.asImageBitmap()
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalStateException) {
        null
    } catch (e: IllegalArgumentException) {
        null // zero-sized drawable
    }

    /** The size pinned shortcut icons are loaded at: the same as app icons (see AppRepository). */
    fun pinnedIconPx(): Int = (AppRepository.ICON_BITMAP_DP * context.resources.displayMetrics.density).roundToInt()

    /**
     * Makes [ids] the shortcuts of [packageName] Home Base keeps pinned in [user]'s profile; an
     * empty list unpins them all (the call replaces the set). False when it can't be done now.
     */
    fun pin(packageName: String, ids: Collection<String>, user: UserHandle): Boolean = try {
        launcherApps.pinShortcuts(packageName, ids.toList(), user)
        true
    } catch (e: SecurityException) {
        Log.w(TAG, "Not allowed to pin shortcuts of $packageName", e)
        false
    } catch (e: IllegalStateException) {
        Log.w(TAG, "Profile locked; can't pin shortcuts of $packageName", e)
        false
    }

    /** Starts the pinned [shortcut] zooming out of [sourceBounds]. False (and logged) if it can't start. */
    fun startPinned(shortcut: PinnedShortcut, sourceBounds: Rect?, options: Bundle?): Boolean = try {
        launcherApps.startShortcut(shortcut.packageName, shortcut.id, sourceBounds, options, shortcut.user)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Shortcut ${shortcut.id} of ${shortcut.packageName} is gone or disabled", e)
        false
    } catch (e: IllegalStateException) {
        Log.w(TAG, "Profile locked; can't start ${shortcut.id}", e)
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "Not allowed to start ${shortcut.id}", e)
        false
    }

    /** [query]'s pinned shortcuts in [user]'s profile, or null when they can't be read now. */
    private fun pinnedQuery(query: LauncherApps.ShortcutQuery, user: UserHandle, what: String): List<ShortcutInfo>? {
        if (!canReadShortcuts()) return null
        return try {
            launcherApps.getShortcuts(query, user)
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to read $what", e)
            null
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Profile locked; can't read $what", e)
            null
        }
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
