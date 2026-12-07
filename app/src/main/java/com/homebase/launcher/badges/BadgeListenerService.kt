package com.homebase.launcher.badges

import android.service.notification.NotificationListenerService
import com.homebase.launcher.LauncherGraph

/**
 * Counts notifications per app for icon badges. Runs once the user allows Home Base
 * notification access (Settings > Notifications > Device and app notifications).
 */
class BadgeListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        LauncherGraph.get(this).badges.setConnected(true)
    }

    override fun onListenerDisconnected() {
        LauncherGraph.get(this).badges.setConnected(false)
    }
}
