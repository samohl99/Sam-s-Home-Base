package com.homebase.launcher.data

/**
 * First-run choice of apps for the rings: common apps first, then the rest alphabetically.
 * The dock's apps are left out. Use long-press > Replace to change any slot.
 */
object DefaultRingApps {

    private val preferredByPage: Map<Int, List<String>> = mapOf(
        0 to listOf(
            "com.microsoft.office.outlook",
            "com.linkedin.android",
            "com.google.android.apps.photos",
            "com.google.android.apps.maps",
            "com.android.vending",
            "com.sec.android.app.voicenote",
            "com.nianticlabs.pokemongo",
            "com.sec.android.gallery3d",
            "com.google.android.youtube",
            "com.sec.android.app.camera",
        ),
        1 to listOf(
            "com.google.android.gm",
            "com.google.android.apps.translate",
            "com.spotify.music",
            "com.adobe.lrmobile",
            "com.whatsapp",
            "com.reddit.frontpage",
            "com.samsung.android.fmm",
            "com.google.android.apps.youtube.music",
            "com.netflix.mediaclient",
            "com.android.settings",
            "com.sec.android.app.clockpackage",
            "com.samsung.android.calendar",
        ),
    )

    /** Picks apps for each ring that has never been set up, in page order, without repeats. */
    fun pick(apps: List<AppEntry>, sizes: List<Pair<Int, Int>>, alreadyUsed: Set<String>): Map<Int, List<String>> {
        val personal = apps.filter { it.userSerial == 0L }.ifEmpty { apps }
        val used = alreadyUsed.toMutableSet()
        val fallback = personal.filter { it.packageName !in DefaultLayout.dockPackages }
        return sizes.associate { (pageId, size) ->
            val preferred = preferredByPage[pageId].orEmpty()
                .mapNotNull { pkg -> personal.firstOrNull { it.component.packageName == pkg } }
            val chosen = (preferred + fallback).map { it.key }.distinct().filter { it !in used }.take(size)
            used += chosen
            pageId to chosen
        }
    }
}
