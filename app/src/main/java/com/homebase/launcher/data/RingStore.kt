package com.homebase.launcher.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Which apps sit on each ring, in order, and which one was at the front when the ring last stopped. */
data class SavedRing(val keys: List<String>, val frontKey: String?)

/** Saves each ring page's apps and rotation, so they survive restarts and reboots. */
class RingStore(context: Context, private val pageIds: List<Int>) {

    private val prefs = context.getSharedPreferences("rings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<Map<Int, SavedRing>> = _state.asStateFlow()

    /**
     * Changes one ring: [transform] gets the saved ring (null before it's set up) and returns the
     * new one, or null to leave it as it is. The result is worked out first, then saved once.
     */
    fun update(pageId: Int, transform: (SavedRing?) -> SavedRing?) {
        var changed: SavedRing? = null
        _state.update { all ->
            val ring = transform(all[pageId])?.takeIf { it != all[pageId] }
            changed = ring
            if (ring == null) all else all + (pageId to ring)
        }
        changed?.let { ring ->
            prefs.edit {
                putString(appsKey(pageId), ring.keys.joinToString(SEPARATOR))
                putString(frontKey(pageId), ring.frontKey)
            }
        }
    }

    /**
     * Replaces several rings in one write. With [sync] the write reaches the disk before this
     * returns (see [MoveJournal]); otherwise it's saved in the background like [update].
     */
    fun replace(changes: Map<Int, SavedRing>, sync: Boolean = false) {
        if (changes.isEmpty()) return
        _state.update { all -> all + changes }
        val editor = prefs.edit()
        changes.forEach { (pageId, ring) ->
            editor.putString(appsKey(pageId), ring.keys.joinToString(SEPARATOR))
            editor.putString(frontKey(pageId), ring.frontKey)
        }
        if (sync) {
            if (!editor.commit()) Log.w(TAG, "Couldn't save rings ${changes.keys}")
        } else {
            editor.apply()
        }
    }

    private fun load(): Map<Int, SavedRing> = pageIds.mapNotNull { id ->
        val raw = prefs.getString(appsKey(id), null) ?: return@mapNotNull null
        id to SavedRing(
            keys = raw.split(SEPARATOR).filter { it.isNotEmpty() },
            frontKey = prefs.getString(frontKey(id), null),
        )
    }.toMap()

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
