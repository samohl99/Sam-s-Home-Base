package com.homebase.launcher

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.widget.Toast
import com.homebase.launcher.settings.HomeSettingsActivity

/**
 * System screens the home screen opens (the notification panel, wallpaper, themes and settings),
 * and pausing work apps.
 */
object SystemActions {

    /**
     * Pauses ([paused]) or resumes the work profile [user], as the Apps screen's Work tab does on
     * One UI ("Pausar aplicaciones de trabajo" / "Reanudar"). The default home app may do this
     * while it's in front, without any permission. False when it isn't done right away: resuming
     * may first ask for the work profile's lock (the system resumes it once that's entered), or
     * the system refused. The app list follows through the profile broadcasts (AppRepository).
     */
    fun setWorkAppsPaused(context: Context, user: UserHandle, paused: Boolean): Boolean = try {
        context.getSystemService(UserManager::class.java).requestQuietModeEnabled(paused, user)
    } catch (e: RuntimeException) {
        // Not the default home app (SecurityException), or not a profile that can be paused.
        Log.w(TAG, "Can't ${if (paused) "pause" else "resume"} the apps of $user", e)
        false
    }

    /**
     * Pulls down the notification panel, like swiping down on One UI's home screen.
     * There is no public API for this; every third-party launcher uses StatusBarManager's
     * expandNotificationsPanel (allowed with the EXPAND_STATUS_BAR permission).
     */
    @SuppressLint("WrongConstant")
    fun expandNotifications(context: Context): Boolean = try {
        val statusBar = context.getSystemService("statusbar")
        statusBar.javaClass.getMethod("expandNotificationsPanel").invoke(statusBar)
        true
    } catch (e: Exception) {
        Log.w(TAG, "Can't open the notification panel", e)
        false
    }

    fun openHomeSettings(context: Context) {
        start(context, Intent(context, HomeSettingsActivity::class.java))
    }

    /**
     * One UI's "Wallpaper and style": its screen directly, else the wallpaper picker that app
     * offers for "set wallpaper", else whatever wallpaper pickers the phone has.
     */
    fun openWallpaperPicker(context: Context) {
        val samsung = Intent().setClassName(SAMSUNG_WALLPAPER_PACKAGE, SAMSUNG_WALLPAPER_ACTIVITY)
        if (start(context, samsung, quiet = true)) return
        val samsungPicker = Intent(Intent.ACTION_SET_WALLPAPER).setPackage(SAMSUNG_WALLPAPER_PACKAGE)
        if (start(context, samsungPicker, quiet = true)) return
        start(context, Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), null))
    }

    /**
     * Galaxy Themes. It may have no Apps screen icon (no launcher entry), which doesn't mean it
     * is missing: then its main screen is opened directly.
     */
    fun openThemes(context: Context) {
        val intent = themesIntent(context.packageManager)
        if (intent == null || !start(context, intent)) {
            Toast.makeText(context, R.string.themes_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    /** How to open Galaxy Themes, or null if it isn't installed or has nothing to open. */
    @Suppress("DEPRECATION") // the flag-int overloads work on every supported API level
    private fun themesIntent(pm: PackageManager): Intent? {
        try {
            pm.getApplicationInfo(THEMES_PACKAGE, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        pm.getLaunchIntentForPackage(THEMES_PACKAGE)?.let { return it }
        val main = Intent(Intent.ACTION_MAIN).setPackage(THEMES_PACKAGE)
        val activity = pm.queryIntentActivities(main, 0).firstOrNull { it.activityInfo?.exported == true }?.activityInfo
            ?: return null
        return main.setClassName(activity.packageName, activity.name)
    }

    private fun start(context: Context, intent: Intent, quiet: Boolean = false): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        if (!quiet) Log.w(TAG, "Nothing handles $intent", e)
        false
    } catch (e: SecurityException) {
        if (!quiet) Log.w(TAG, "Not allowed to start $intent", e)
        false
    }

    private const val TAG = "SystemActions"
    private const val THEMES_PACKAGE = "com.samsung.android.themestore"

    /** One UI's wallpaper and style screen (part of Settings' wallpaper app). */
    private const val SAMSUNG_WALLPAPER_PACKAGE = "com.samsung.android.app.dressroom"
    private const val SAMSUNG_WALLPAPER_ACTIVITY = "com.samsung.android.app.dressroom.presentation.settings.WallpaperSettingActivity"
}
