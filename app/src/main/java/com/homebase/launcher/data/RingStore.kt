package com.homebase.launcher.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Which apps sit on each ring, in order, and which one was at the front when the ring last stopped. */
data class SavedRing(val keys: List<String>, val frontKey: String?)

/** Saves each ring page's apps and rotation, so they survive restarts and reboots. */
class RingStore(context: Context, private val pageIds: List<Int>) {

    private val prefs = context.getSharedPreferences("rings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<Map<Int, SavedRing>> = _state.asStateFlow()

    fun update(pageId: Int, transform: (SavedRing?) -> SavedRing) {
        _state.update { all ->
            val ring = transform(all[pageId])
            prefs.edit {
                putString(appsKey(pageId), ring.keys.joinToString(SEPARATOR))
                putString(frontKey(pageId), ring.frontKey)
            }
            all + (pageId to ring)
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

    private companion object {
        const val SEPARATOR = "\n"
    }
}
