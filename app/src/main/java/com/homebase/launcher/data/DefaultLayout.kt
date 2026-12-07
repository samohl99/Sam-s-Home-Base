package com.homebase.launcher.data

/**
 * First-run dock apps and app drawer folders, like a fresh Galaxy: Messages, Notes, Phone and
 * Chrome in the dock, and "Google" and "Samsung" folders in the apps screen.
 */
object DefaultLayout {

    /** Per dock slot, the first installed app wins. */
    private val dockCandidates: List<List<String>> = listOf(
        listOf("com.samsung.android.messaging", "com.google.android.apps.messaging"),
        listOf("com.samsung.android.app.notes", "com.google.android.keep"),
        listOf("com.samsung.android.dialer", "com.google.android.dialer"),
        listOf("com.android.chrome", "com.sec.android.app.sbrowser"),
    )

    val dockPackages: Set<String> = dockCandidates.flatten().toSet()

    private val googleFolder = listOf(
        "com.google.android.googlequicksearchbox",
        "com.android.chrome",
        "com.google.android.gm",
        "com.google.android.apps.maps",
        "com.google.android.youtube",
        "com.google.android.apps.docs",
        "com.google.android.apps.youtube.music",
        "com.google.android.apps.tachyon",
        "com.google.android.apps.photos",
        "com.google.android.videos",
        "com.google.android.apps.subscriptions.red",
    )

    private val samsungFolder = listOf(
        "com.sec.android.app.sbrowser",
        "com.samsung.android.oneconnect",
        "com.sec.android.app.shealth",
        "com.samsung.android.spay",
        "com.samsung.android.app.watchmanager",
        "com.samsung.android.voc",
        "com.samsung.android.game.gamehome",
        "com.sec.android.app.myfiles",
        "com.samsung.android.app.tips",
        "com.samsung.android.arzone",
        "com.samsung.android.smartswitchassistant",
        "com.sec.android.app.popupcalculator",
        "com.sec.android.app.voicenote",
    )

    /** Personal-profile apps only; the work profile keeps its own apps. */
    private fun personal(apps: List<AppEntry>) = apps.filter { it.userSerial == 0L }.ifEmpty { apps }

    fun dock(apps: List<AppEntry>): List<String?> {
        val mine = personal(apps)
        return dockCandidates.map { candidates ->
            candidates.firstNotNullOfOrNull { pkg -> mine.firstOrNull { it.packageName == pkg }?.key }
        }
    }

    /** Folder name to app keys; folders with fewer than two installed apps are skipped. */
    fun drawerFolders(apps: List<AppEntry>): List<Pair<String, List<String>>> {
        val mine = personal(apps)
        fun keys(pkgs: List<String>) = pkgs.mapNotNull { pkg -> mine.firstOrNull { it.packageName == pkg }?.key }
        return listOf("Google" to keys(googleFolder), "Samsung" to keys(samsungFolder)).filter { it.second.size >= 2 }
    }
}
