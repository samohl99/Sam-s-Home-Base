package com.homebase.launcher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Notification counts per app, fed by the notification listener (see badges/BadgeListenerService).
 * Keys are [AppEntry.badgeKey]: "package#userSerial".
 */
class BadgeRepository {

    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val counts: StateFlow<Map<String, Int>> = _counts.asStateFlow()

    /** True while the listener is connected, i.e. the user has given Home Base notification access. */
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /** Counts and connection change together, so counts never land after a disconnect cleared them. */
    private val lock = Any()

    /** Publishes new counts; ignored while disconnected (a count that was in flight when the listener went away). */
    fun set(counts: Map<String, Int>) = synchronized(lock) {
        if (_connected.value) _counts.value = counts
    }

    fun setConnected(connected: Boolean) = synchronized(lock) {
        _connected.value = connected
        if (!connected) _counts.value = emptyMap()
    }
}
