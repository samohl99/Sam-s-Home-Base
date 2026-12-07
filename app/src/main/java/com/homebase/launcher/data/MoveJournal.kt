package com.homebase.launcher.data

/**
 * Saves a change to the layout and to the rings as one, although they live in two files: a drag
 * from a ring to the dock must neither lose the app nor leave it in both places if the process
 * dies between the two writes.
 *
 * The ring change rides along in the layout file (one synchronous write) until the rings file has
 * it too (a second synchronous write). If the process dies in between, [recover] finishes the job
 * on the next start. Re-applying is harmless: the journal holds whole rings, not edits.
 */
object MoveJournal {

    fun write(layout: LayoutStore, rings: RingStore, newLayout: HomeLayout, ringChanges: Map<Int, SavedRing>) {
        if (ringChanges.isEmpty()) {
            layout.update { newLayout }
            return
        }
        layout.replaceWithJournal(newLayout, RingStore.encode(ringChanges))
        rings.replace(ringChanges, sync = true)
        layout.clearJournal()
    }

    /** Finishes a [write] that was cut short. Call before anything reads [rings]. */
    fun recover(layout: LayoutStore, rings: RingStore) {
        val journal = layout.journal() ?: return
        RingStore.decode(journal)?.let { rings.replace(it, sync = true) }
        layout.clearJournal()
    }
}
