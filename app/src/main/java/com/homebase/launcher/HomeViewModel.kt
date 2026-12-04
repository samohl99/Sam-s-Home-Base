package com.homebase.launcher

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.AppRepository
import com.homebase.launcher.data.DefaultRingApps
import com.homebase.launcher.data.RingStore
import com.homebase.launcher.data.SavedRing
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What one ring page shows: its installed apps in ring order and the app that was last at the front. */
data class RingPageUi(val spec: RingPageSpec, val apps: List<AppEntry>, val frontKey: String?)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AppRepository(application, viewModelScope)
    private val store = RingStore(application, HomePages.rings.map { it.id })

    /** All launchable apps, alphabetical; null while loading. */
    val allApps: StateFlow<List<AppEntry>?> = repository.apps

    val ringPages: StateFlow<List<RingPageUi>> = combine(repository.apps, store.state) { apps, saved ->
        val byKey = apps.orEmpty().associateBy { it.key }
        HomePages.rings.map { spec ->
            val ring = saved[spec.id]
            RingPageUi(
                spec = spec,
                // Uninstalled apps drop out; their keys stay saved in case the app comes back.
                apps = ring?.keys.orEmpty().mapNotNull { byKey[it] }.take(spec.maxApps),
                frontKey = ring?.frontKey,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HomePages.rings.map { RingPageUi(it, emptyList(), null) })

    init {
        viewModelScope.launch {
            val apps = repository.apps.filterNotNull().first { it.isNotEmpty() }
            val saved = store.state.value
            val missing = HomePages.rings.filter { it.id !in saved }
            if (missing.isEmpty()) return@launch
            val used = saved.values.flatMap { it.keys }.toSet()
            val picks = DefaultRingApps.pick(apps, missing.map { it.id to it.maxApps }, used)
            picks.forEach { (pageId, keys) -> store.update(pageId) { SavedRing(keys, keys.firstOrNull()) } }
        }
    }

    fun onFrontChanged(pageId: Int, key: String) {
        store.update(pageId) { ring -> (ring ?: SavedRing(emptyList(), null)).copy(frontKey = key) }
    }

    fun replace(pageId: Int, oldKey: String, newKey: String) {
        store.update(pageId) { ring ->
            val r = ring ?: SavedRing(emptyList(), null)
            val keys = r.keys.map { if (it == oldKey) newKey else it }.distinct()
            r.copy(keys = keys, frontKey = if (r.frontKey == oldKey) newKey else r.frontKey)
        }
    }

    fun addAfter(pageId: Int, afterKey: String, newKey: String) {
        val max = HomePages.rings.first { it.id == pageId }.maxApps
        store.update(pageId) { ring ->
            val r = ring ?: SavedRing(emptyList(), null)
            if (newKey in r.keys || installedCount(r) >= max) return@update r
            val keys = r.keys.toMutableList()
            keys.add(keys.indexOf(afterKey) + 1, newKey)
            r.copy(keys = keys)
        }
    }

    fun remove(pageId: Int, key: String) {
        store.update(pageId) { ring ->
            val r = ring ?: SavedRing(emptyList(), null)
            val keys = r.keys - key
            r.copy(keys = keys, frontKey = if (r.frontKey == key) null else r.frontKey)
        }
    }

    private fun installedCount(ring: SavedRing): Int {
        val installed = repository.apps.value.orEmpty().mapTo(HashSet()) { it.key }
        return ring.keys.count { it in installed }
    }

    override fun onCleared() {
        repository.close()
    }
}
