package com.homebase.launcher.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Which apps sit on each ring, in order, and which one was at the front when the ring last stopped. */
data class SavedRing(val keys: List<String>, val frontKey: String?)

/**
 * Saves each ring page's apps and rotation, so they survive restarts and reboots. Changes show in
 * [state] at once; the disk writes run on [StoreWriter]'s thread, in the order of the changes.
 */
class RingStore(context: Context, private val pageIds: List<Int>) {

    private val prefs = context.getSharedPreferences("rings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<Map<Int, SavedRing>> = _state.asStateFlow()

    /** Keeps the order of [state]'s changes and of their writes the same, from any thread. */
    private val lock = Any()

    /**
     * Changes one ring: [transform] gets the saved ring (null before it's set up) and returns the
     * new one, or null to leave it as it is. The result is worked out first, then saved once.
     */
    fun update(pageId: Int, transform: (SavedRing?) -> SavedRing?) {
        synchronized(lock) {
            val all = _state.value
            val ring = transform(all[pageId])?.takeIf { it != all[pageId] } ?: return
            _state.value = all + (pageId to ring)
            save(mapOf(pageId to ring))
        }
    }

    /**
     * Replaces several rings in one write. With [sync] this also waits until that write (and every
     * one queued before it) is on disk; the app never needs to (see [MoveJournal]).
     */
    fun replace(changes: Map<Int, SavedRing>, sync: Boolean = false) {
        if (changes.isEmpty()) return
        synchronized(lock) {
            _state.value = _state.value + changes
            save(changes.toMap())
        }
        if (sync) StoreWriter.flush()
    }

    /** Queues one write of [rings] (immutable, as they are now), after every write queued before. */
    private fun save(rings: Map<Int, SavedRing>) {
        StoreWriter.write {
            val editor = prefs.edit()
            rings.forEach { (pageId, ring) ->
                editor.putString(appsKey(pageId), ring.keys.joinToString(SEPARATOR))
                editor.putString(frontKey(pageId), ring.frontKey)
            }
            // On disk before the next write starts, so the files change in order (see MoveJournal).
            if (!editor.commit()) Log.w(TAG, "Couldn't save rings ${rings.keys}")
        }
    }

    private fun load(): Map<Int, SavedRing> {
        StoreWriter.flush() // what an earlier store of this file still had to write
        return pageIds.mapNotNull { id ->
            val raw = prefs.getString(appsKey(id), null) ?: return@mapNotNull null
            id to SavedRing(
                keys = raw.split(SEPARATOR).filter { it.isNotEmpty() },
                frontKey = prefs.getString(frontKey(id), null),
            )
        }.toMap()
    }

    private fun appsKey(pageId: Int) = "ring.$pageId.apps"
    private fun frontKey(pageId: Int) = "ring.$pageId.front"

    companion object {
        private const val TAG = "RingStore"
        private const val SEPARATOR = "\n"

        /** [rings] as text, for [MoveJournal]. */
        fun encode(rings: Map<Int, SavedRing>): String = JSONObject().apply {
            rings.forEach { (pageId, ring) ->
                put(
                    pageId.toString(),
                    JSONObject().apply {
                        put("keys", JSONArray(ring.keys))
                        ring.frontKey?.let { put("front", it) }
                    },
                )
            }
        }.toString()

        /** Reads [encode]'s text back; null if it's unreadable. */
        fun decode(text: String): Map<Int, SavedRing>? = try {
            val o = JSONObject(text)
            o.keys().asSequence().associate { id ->
                val r = o.getJSONObject(id)
                val keys = r.getJSONArray("keys").let { a -> List(a.length()) { a.getString(it) } }
                id.toInt() to SavedRing(keys, if (r.has("front")) r.getString("front") else null)
            }
        } catch (e: JSONException) {
            Log.w(TAG, "Unreadable ring journal", e)
            null
        } catch (e: NumberFormatException) {
            Log.w(TAG, "Unreadable ring journal", e)
            null
        }
    }
}
