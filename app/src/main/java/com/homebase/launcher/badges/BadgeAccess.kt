package com.homebase.launcher.badges

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import com.homebase.launcher.LauncherGraph

/** Notification access for app icon badges: is it allowed, where to allow it, and keeping the listener bound. */
object BadgeAccess {

    private const val TAG = "BadgeAccess"

    fun component(context: Context) = ComponentName(context, BadgeListenerService::class.java)

    /** True once the user has allowed Home Base notification access. A binder call: not on the main thread. */
    fun isGranted(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(component(context)) == true

    /** Home Base's own page in Settings > Notifications > Notification access (Android 11+). */
    fun detailSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())

    /** The list of every app's notification access, for phones without the detail page. */
    fun listSettingsIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    /**
     * Asks the system to bind the listener again when access is allowed but it isn't connected
     * (Android unbinds listeners now and then, e.g. after an app update). Call off the main thread.
     */
    fun rebindIfNeeded(context: Context) {
        if (LauncherGraph.get(context).badges.connected.value) return
        if (!isGranted(context)) return
        try {
            NotificationListenerService.requestRebind(component(context))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't rebind the notification listener", e)
        }
    }
}
