package com.homebase.launcher.pin

import android.util.Log
import com.homebase.launcher.LauncherGraph
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.LayoutStore

/** Placing what another app asked to pin, in the order that keeps it from being lost. */
internal object PinFlow {

    private const val TAG = "PinFlow"

    /**
     * Saves [ref] in the first free [spanX] x [spanY] area of the grid pages
     * ([LayoutOps.placePinned]: a new page when they're full), then tells the app with [accept].
     *
     * Saving first means the item is in the layout before the system pins it: the pin sync
     * (PinnedShortcuts reads the system's pins, then the layout) and the widget clean-up (which
     * frees ids the layout doesn't use) can never undo it. For a shortcut, run this inside
     * PinnedShortcuts.whilePinning: until the system pins it, its saved item has no shortcut in
     * the system and would otherwise be taken for a gone one. When [accept] says no (the app withdrew
     * its request meanwhile), the item is taken out again. A shortcut already on the grid pages
     * isn't placed twice, but the request is still accepted. Returns whether it was accepted.
     */
    fun placeThenAccept(
        layout: LayoutStore,
        ref: String,
        spanX: Int,
        spanY: Int,
        ctx: LayoutMoves.Context,
        accept: () -> Boolean,
    ): Boolean {
        var placed: GridItem? = null
        layout.update { l ->
            // The transform can run again when another change lands first: only its last run counts.
            placed = null
            LayoutOps.placePinned(l, ref, spanX, spanY, ctx)?.also { placed = it.item }?.layout ?: l
        }
        val accepted = try {
            accept()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Couldn't accept the request for $ref", e)
            false
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Couldn't accept the request for $ref", e)
            false
        }
        if (!accepted) placed?.let { item -> layout.update { l -> LayoutOps.gridRemove(l, item.id) } }
        return accepted
    }

    /** What placing needs to know, as the home screen has it now: the grid pages' size. */
    fun context(graph: LauncherGraph, folderName: String): LayoutMoves.Context {
        val settings = graph.settings.state.value
        val shown = graph.apps.apps.value.orEmpty().mapNotNullTo(HashSet()) { app -> app.key.takeIf { it !in settings.hiddenApps } }
        return LayoutMoves.Context(shown = shown, columns = settings.gridColumns, rows = settings.gridRows, folderName = folderName)
    }
}
