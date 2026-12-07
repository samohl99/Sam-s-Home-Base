package com.homebase.launcher

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.homebase.launcher.settings.HomeSettingsActivity

/** System screens the home screen opens: the notification panel, wallpaper, themes and settings. */
object SystemActions {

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

    /** One UI's "Wallpaper and style", or whatever wallpaper picker the phone has. */
    fun openWallpaperPicker(context: Context) {
        val samsung = Intent().setClassName(SAMSUNG_WALLPAPER_PACKAGE, SAMSUNG_WALLPAPER_ACTIVITY)
        if (!start(context, samsung, quiet = true)) {
            start(context, Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), null))
        }
    }

    /** Galaxy Themes. */
    fun openThemes(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(THEMES_PACKAGE)
        if (intent == null) {
            Toast.makeText(context, R.string.themes_unavailable, Toast.LENGTH_SHORT).show()
        } else {
            start(context, intent)
        }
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
