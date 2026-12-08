package com.homebase.launcher.data

/**
 * First-run choice of apps for the rings: apps that come with a Galaxy phone first (camera,
 * gallery, the Play Store and other stock Samsung and Google apps), then the rest alphabetically.
 * The dock's apps and work-profile apps are left out. Use long-press > Replace to change any slot.
 */
object DefaultRingApps {

    /** Stock Galaxy apps, in the order they fill the rings (page 1 first). */
    private val stockApps: List<String> = listOf(
        "com.sec.android.app.camera",
        "com.sec.android.gallery3d",
        "com.android.vending",
        "com.google.android.youtube",
        "com.google.android.apps.maps",
        "com.google.android.gm",
        "com.samsung.android.calendar",
        "com.sec.android.app.clockpackage",
        "com.android.settings",
        "com.google.android.apps.photos",
        "com.sec.android.app.myfiles",
        "com.sec.android.app.popupcalculator",
        "com.samsung.android.app.contacts",
        "com.sec.android.app.samsungapps",
    )

    /**
     * Picks apps for each ring that has never been set up ([sizes]: page id to ring size), in
     * page order, without repeats and without the [alreadyUsed] keys.
     */
    fun pick(apps: List<AppEntry>, sizes: List<Pair<Int, Int>>, alreadyUsed: Set<String>): Map<Int, List<String>> {
        val candidates = apps.filter { it.userSerial == 0L }.ifEmpty { apps }
            .filter { it.packageName !in DefaultLayout.dockPackages }
        val stock = stockApps.mapNotNull { pkg -> candidates.firstOrNull { it.packageName == pkg } }
        val queue = (stock + candidates).map { it.key }.distinct().filter { it !in alreadyUsed }
        var next = 0
        return sizes.associate { (pageId, size) ->
            val chosen = queue.drop(next).take(size.coerceAtLeast(0))
            next += chosen.size
            pageId to chosen
        }
    }
}
