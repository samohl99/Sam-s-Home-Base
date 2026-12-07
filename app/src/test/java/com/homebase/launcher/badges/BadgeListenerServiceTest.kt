package com.homebase.launcher.badges

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Process
import android.os.UserManager
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import com.homebase.launcher.LauncherGraph
import com.homebase.launcher.data.BadgeRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNotificationListenerService

/** The listener with real notifications: what it reads from them and what it publishes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BadgeListenerServiceTest {

    private val context = RuntimeEnvironment.getApplication()
    private val badges: BadgeRepository get() = LauncherGraph.get(context).badges
    private val serial: Long get() = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())

    @Before
    fun reset() {
        badges.setConnected(false)
    }

    private fun notification(
        channel: String = "messages",
        title: String? = "Ana",
        text: String? = "¿Comemos juntos?",
        build: Notification.Builder.() -> Unit = {},
    ): Notification = Notification.Builder(context, channel)
        .setSmallIcon(android.R.drawable.ic_dialog_email)
        .apply { if (title != null) setContentTitle(title) }
        .apply { if (text != null) setContentText(text) }
        .apply(build)
        .build()

    @Suppress("DEPRECATION")
    private fun sbn(n: Notification, pkg: String = "com.chat", id: Int = 1) =
        StatusBarNotification(pkg, pkg, id, null, 10_123, 0, 0, n, Process.myUserHandle(), 0L)

    private fun awaitCounts(expected: Map<String, Int>) {
        val deadline = System.currentTimeMillis() + 5_000
        while (badges.counts.value != expected && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(expected, badges.counts.value)
    }

    @Test
    fun readsWhatTheRulesNeed_fromRealNotifications() {
        val plain = BadgeCounter.from(sbn(notification { setNumber(4) }), 0L, ranking = null)
        assertEquals("com.chat#0", plain.badgeKey)
        assertTrue(plain.hasTitleOrText)
        assertFalse(plain.isGroupSummary)
        assertFalse(plain.isOngoing)
        assertEquals("messages", plain.channelId)
        assertEquals(4, plain.number)
        assertTrue(BadgeCounter.counts(plain))

        val summary = BadgeCounter.from(sbn(notification { setGroup("chats").setGroupSummary(true) }), 0L, null)
        assertTrue(summary.isGroupSummary)
        assertFalse(BadgeCounter.counts(summary))

        val ongoing = BadgeCounter.from(sbn(notification(NotificationChannel.DEFAULT_CHANNEL_ID) { setOngoing(true) }), 0L, null)
        assertTrue(ongoing.isOngoing)
        assertFalse(BadgeCounter.counts(ongoing))

        val empty = BadgeCounter.from(sbn(notification(title = null, text = null)), 0L, null)
        assertFalse(empty.hasTitleOrText)

        // A ranking that doesn't allow badges (a fresh Ranking says no) wins over the notification.
        val blocked = BadgeCounter.from(sbn(notification()), 0L, Ranking())
        assertFalse(blocked.canShowBadge)
        assertEquals("messages", blocked.channelId) // no channel in the ranking: the notification's
    }

    @Test
    fun connected_publishesCountsOfActiveNotifications_andRecountsOnChanges() {
        val controller = Robolectric.buildService(BadgeListenerService::class.java).create()
        val service = controller.get()
        val shadow = Shadow.extract<ShadowNotificationListenerService>(service)
        shadow.addActiveNotification(sbn(notification(), id = 1))
        shadow.addActiveNotification(sbn(notification(title = "Luis"), id = 2))
        shadow.addActiveNotification(sbn(notification { setGroup("g").setGroupSummary(true) }, id = 3))
        shadow.addActiveNotification(sbn(notification(NotificationChannel.DEFAULT_CHANNEL_ID) { setOngoing(true) }, pkg = "com.music"))
        val mailKey = shadow.addActiveNotification(sbn(notification(title = "Factura"), pkg = "com.mail"))

        service.onListenerConnected()
        assertTrue(badges.connected.value)
        awaitCounts(mapOf("com.chat#$serial" to 2, "com.mail#$serial" to 1))

        // The mail is dismissed: the next change triggers a full recount.
        service.cancelNotification(mailKey)
        service.onNotificationRemoved(null, null)
        awaitCounts(mapOf("com.chat#$serial" to 2))

        // A burst of updates is counted together and ends in the same state.
        shadow.addActiveNotification(sbn(notification(title = "Eva"), id = 4))
        repeat(20) { service.onNotificationPosted(null, null) }
        awaitCounts(mapOf("com.chat#$serial" to 3))

        service.onListenerDisconnected()
        assertFalse(badges.connected.value)
        assertTrue(badges.counts.value.isEmpty())
        controller.destroy()
    }

    @Test
    fun disconnectedWhileAccessAllowed_asksToBeBoundAgain() {
        val service = Robolectric.buildService(BadgeListenerService::class.java).create().get()
        val manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(manager).setNotificationListenerAccessGranted(BadgeAccess.component(context), true)
        val before = ShadowNotificationListenerService.getRebindRequestCount()

        service.onListenerConnected()
        service.onListenerDisconnected()

        val deadline = System.currentTimeMillis() + 5_000
        while (ShadowNotificationListenerService.getRebindRequestCount() == before && System.currentTimeMillis() < deadline) {
            shadowOf(context.mainLooper).idle()
            Thread.sleep(10)
        }
        assertEquals(before + 1, ShadowNotificationListenerService.getRebindRequestCount())
    }

    @Test
    fun accessIntents_pointAtHomeBasesListener() {
        val detail = BadgeAccess.detailSettingsIntent(context)
        assertEquals(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, detail.action)
        assertEquals(
            BadgeAccess.component(context).flattenToString(),
            detail.getStringExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME),
        )
        assertEquals(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, BadgeAccess.listSettingsIntent().action)
    }
}
