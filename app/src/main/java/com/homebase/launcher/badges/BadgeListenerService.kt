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
 * A worker keeps what the badge rules need about every active notification, by key. It reads the
 * full list once when the listener connects, then follows the changes the system sends (posted,
 * removed, re-ranked) without asking for the list again. Changes that arrive within [BATCH_MS] of
 * each other are counted together, off the main thread. A change that comes without its
 * notification, or a failed read, makes the next pass read the full list again, so the counts
 * can't drift. The result goes to LauncherGraph.badges, keyed by AppEntry.badgeKey; the home
 * screen reads it from there.
 */
class BadgeListenerService : NotificationListenerService() {

    /** What happened to the active notifications, in the order the system said so. */
    private sealed interface Change {
        /** Read the full list again (on connect, and when a callback didn't say what changed). */
        data object ReadAll : Change

        class Posted(val sbn: StatusBarNotification, val rankingMap: RankingMap?) : Change

        class Removed(val key: String) : Change

        class Reranked(val rankingMap: RankingMap) : Change
    }

    private var worker: CoroutineScope? = null
    private var changes: Channel<Change>? = null
    private val serials = ConcurrentHashMap<UserHandle, Long>()
    private val userManager by lazy { getSystemService(UserManager::class.java) }

    override fun onListenerConnected() {
        LauncherGraph.get(this).badges.setConnected(true)
        startWorker()
        send(Change.ReadAll)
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

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) =
        send(if (sbn == null) Change.ReadAll else Change.Posted(sbn, rankingMap))

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?) =
        send(if (sbn == null) Change.ReadAll else Change.Removed(sbn.key))

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) =
        send(if (rankingMap == null) Change.ReadAll else Change.Reranked(rankingMap))

    private fun send(change: Change) {
        changes?.trySend(change)
    }

    private fun startWorker() {
        stopWorker()
        val channel = Channel<Change>(Channel.UNLIMITED)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            // Only this coroutine touches the map. Null: not read from the system yet (or the read failed).
            var active: HashMap<String, BadgeNotification>? = null
            val ranking = Ranking()
            for (first in channel) {
                delay(BATCH_MS) // let the rest of a burst arrive...
                val batch = ArrayList<Change>().apply { add(first) }
                while (true) batch += channel.tryReceive().getOrNull() ?: break // ...this pass covers it
                val known = active
                if (known == null || batch.any { it is Change.ReadAll }) {
                    // The full list is newer than every change in the batch, so it covers them all.
                    // Null when the read failed: the next pass reads again rather than build on a stale map.
                    active = readAll(ranking)
                } else {
                    batch.forEach { known.applyChange(it, ranking) }
                }
                val counts = BadgeCounter.countByApp((active ?: continue).values)
                ensureActive() // disconnected meanwhile: don't bring back stale counts
                LauncherGraph.get(this@BadgeListenerService).badges.set(counts)
            }
        }
        worker = scope
        changes = channel
    }

    private fun stopWorker() {
        changes?.close()
        changes = null
        worker?.cancel()
        worker = null
    }

    private fun HashMap<String, BadgeNotification>.applyChange(change: Change, ranking: Ranking) {
        when (change) {
            Change.ReadAll -> Unit // handled by the caller
            is Change.Posted -> {
                val sbn = change.sbn
                val rankings = change.rankingMap ?: currentRankingOrNull()
                val found = rankings?.getRanking(sbn.key, ranking) == true
                put(sbn.key, BadgeCounter.from(sbn, serialOf(sbn.user), if (found) ranking else null))
            }
            is Change.Removed -> remove(change.key)
            // The user turned badges off or on for an app or channel: nothing to fetch.
            is Change.Reranked -> replaceAll { key, n ->
                if (change.rankingMap.getRanking(key, ranking)) BadgeCounter.reranked(n, ranking) else n
            }
        }
    }

    /** What the badge rules need about every active notification, or null when the system won't say (not connected). */
    private fun readAll(ranking: Ranking): HashMap<String, BadgeNotification>? {
        val active = try {
            activeNotifications
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't read active notifications", e)
            null
        } ?: return null
        val rankings = currentRankingOrNull()
        val result = HashMap<String, BadgeNotification>(active.size)
        for (sbn in active) {
            val found = rankings?.getRanking(sbn.key, ranking) == true
            result[sbn.key] = BadgeCounter.from(sbn, serialOf(sbn.user), if (found) ranking else null)
        }
        return result
    }

    private fun currentRankingOrNull(): RankingMap? = try {
        currentRanking
    } catch (e: RuntimeException) {
        null
    }

    private fun serialOf(user: UserHandle): Long =
        serials.getOrPut(user) { userManager?.getSerialNumberForUser(user) ?: 0L }

    private companion object {
        const val TAG = "BadgeListener"

        /** Notification changes this close together are counted in one pass. */
        const val BATCH_MS = 100L
    }
}
