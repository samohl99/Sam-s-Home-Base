package com.homebase.launcher.badges

import android.os.UserHandle
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.homebase.launcher.LauncherGraph
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Counts notifications per app for icon badges. Runs once the user allows Home Base
 * notification access (Settings > Notifications > Notification access).
 *
 * Every change (posted, removed, re-ranked) asks for a recount; changes that arrive within
 * [BATCH_MS] of each other are counted together, off the main thread, from the full list of
 * active notifications, so the counts can never drift. The result goes to
 * LauncherGraph.badges, keyed by AppEntry.badgeKey; the home screen reads it from there.
 */
class BadgeListenerService : NotificationListenerService() {

    private var worker: CoroutineScope? = null
    private var updates: Channel<Unit>? = null
    private val serials = ConcurrentHashMap<UserHandle, Long>()
    private val userManager by lazy { getSystemService(UserManager::class.java) }

    override fun onListenerConnected() {
        LauncherGraph.get(this).badges.setConnected(true)
        startWorker()
        requestRecount()
    }

    override fun onListenerDisconnected() {
        stopWorker()
        val graph = LauncherGraph.get(this)
        graph.badges.setConnected(false)
        // Android unbinds listeners now and then (updates, low memory); ask to come back while
        // access is still allowed. When the user turned access off, this does nothing.
        val app = applicationContext
        graph.scope.launch(Dispatchers.IO) { BadgeAccess.rebindIfNeeded(app) }
    }

    override fun onDestroy() {
        stopWorker()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) = requestRecount()

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?) = requestRecount()

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = requestRecount()

    private fun requestRecount() {
        updates?.trySend(Unit)
    }

    private fun startWorker() {
        stopWorker()
        val channel = Channel<Unit>(Channel.CONFLATED)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            for (signal in channel) {
                delay(BATCH_MS) // let the rest of a burst arrive...
                channel.tryReceive() // ...this pass covers it
                val counts = readCounts() ?: continue
                ensureActive() // disconnected meanwhile: don't bring back stale counts
                LauncherGraph.get(this@BadgeListenerService).badges.set(counts)
            }
        }
        worker = scope
        updates = channel
    }

    private fun stopWorker() {
        updates?.close()
        updates = null
        worker?.cancel()
        worker = null
    }

    /** Badge counts of every active notification, or null when the system won't say (not connected). */
    private fun readCounts(): Map<String, Int>? {
        val active = try {
            activeNotifications
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't read active notifications", e)
            null
        } ?: return null
        val rankings = try {
            currentRanking
        } catch (e: RuntimeException) {
            null
        }
        val ranking = Ranking()
        val notifications = active.map { sbn ->
            val found = rankings?.getRanking(sbn.key, ranking) == true
            BadgeCounter.from(sbn, serialOf(sbn.user), if (found) ranking else null)
        }
        return BadgeCounter.countByApp(notifications)
    }

    private fun serialOf(user: UserHandle): Long =
        serials.getOrPut(user) { userManager?.getSerialNumberForUser(user) ?: 0L }

    private companion object {
        const val TAG = "BadgeListener"

        /** Notification changes this close together are counted in one pass. */
        const val BATCH_MS = 100L
    }
}
