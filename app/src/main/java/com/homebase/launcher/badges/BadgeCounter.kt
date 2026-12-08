package com.homebase.launcher.badges

import android.app.Notification
import android.app.NotificationChannel
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import com.homebase.launcher.data.AppEntry

/** What the badge rules need to know about one active notification. */
data class BadgeNotification(
    val packageName: String,
    /** Serial number of the notification's user profile (0 = personal), as in [AppEntry.badgeKey]. */
    val userSerial: Long,
    /** The app and channel allow icon badges (the user can turn them off per app or channel). */
    val canShowBadge: Boolean = true,
    /** A group summary only stands for its children, which are counted themselves. */
    val isGroupSummary: Boolean = false,
    val hasTitleOrText: Boolean = true,
    /** Ongoing ("can't swipe away") notification, e.g. a running timer or a foreground service. */
    val isOngoing: Boolean = false,
    val channelId: String? = null,
) {
    val badgeKey: String get() = AppEntry.badgeKey(packageName, userSerial)
}

/**
 * Launcher3's rules for which notifications put a badge on an app icon, and the counting.
 * Pure functions, so they are tested with plain data.
 */
object BadgeCounter {

    /** NotificationChannel.DEFAULT_CHANNEL_ID: the legacy "Miscellaneous" channel of apps without channels. */
    const val MISCELLANEOUS_CHANNEL: String = NotificationChannel.DEFAULT_CHANNEL_ID

    /** Whether [n] counts toward its app's badge (Launcher3's NotificationListener.shouldBeFilteredOut, negated). */
    fun counts(n: BadgeNotification): Boolean = when {
        !n.canShowBadge -> false
        // Ongoing notifications on the legacy channel are usually services nobody wants a badge for.
        n.isOngoing && n.channelId == MISCELLANEOUS_CHANNEL -> false
        n.isGroupSummary -> false
        !n.hasTitleOrText -> false
        else -> true
    }

    /**
     * Badge counts by [AppEntry.badgeKey]: one per notification that counts, like One UI's "Show
     * with number" (Notification.number is ignored). Apps with nothing to count are left out.
     */
    fun countByApp(notifications: Iterable<BadgeNotification>): Map<String, Int> {
        val result = HashMap<String, Int>()
        for (n in notifications) {
            if (counts(n)) result.merge(n.badgeKey, 1, Int::plus)
        }
        return result
    }

    /**
     * [n] with what [ranking] (the notification's new ranking) says about badges: the user can turn
     * them off per app or channel, and an app can move a notification to another channel.
     */
    fun reranked(n: BadgeNotification, ranking: Ranking): BadgeNotification =
        n.copy(canShowBadge = ranking.canShowBadge(), channelId = ranking.channel?.id ?: n.channelId)

    /**
     * Reads what the rules need from a posted notification. [ranking] is the notification's
     * current ranking, or null when the system has none for it yet.
     */
    fun from(sbn: StatusBarNotification, userSerial: Long, ranking: Ranking?): BadgeNotification {
        val notification = sbn.notification
        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)
        return BadgeNotification(
            packageName = sbn.packageName,
            userSerial = userSerial,
            canShowBadge = ranking?.canShowBadge() ?: true,
            isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            hasTitleOrText = !title.isNullOrEmpty() || !text.isNullOrEmpty(),
            isOngoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
            channelId = ranking?.channel?.id ?: notification.channelId,
        )
    }
}
