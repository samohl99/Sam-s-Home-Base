package com.homebase.launcher

import android.content.Context
import android.content.res.Resources
import androidx.compose.ui.graphics.Color
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.ui.ring.PlanetImageCache
import com.homebase.launcher.ui.ring.RingConfig
import kotlin.math.ceil
import kotlin.math.min
import kotlinx.coroutines.Job

/** One ring home page. [id] is also its position in the pager. */
data class RingPageSpec(val id: Int, val maxApps: Int, val hasWidgetSlot: Boolean, val config: RingConfig)

object HomePages {
    /** Pages 1 and 2 hold rings; page 3 is the standard widget page. */
    const val PAGE_COUNT = 3
    const val WIDGET_PAGE = 2

    val rings = listOf(
        RingPageSpec(
            id = 0,
            maxApps = 10,
            hasWidgetSlot = true,
            config = RingConfig(
                planetDrawable = "planet_1",
                // Sphere about as tall as the ring (radius 0.26 of the width), so the back apps
                // tuck behind it.
                planetScale = 0.80f,
                // Seen a little more from above than the default 42 degrees: the clouds and bumps
                // sticking out past the sphere would otherwise hide all of the app at the back.
                viewElevationDeg = 45f,
                // The purple sphere's radius is 658 px of its 2000 px image, measured by fitting
                // a circle to its edge.
                planetSphereRadius = 0.329f,
                placeholderColors = listOf(Color(0xFFD9C8FF), Color(0xFF976DDB), Color(0xFF45306E)),
            ),
        ),
        RingPageSpec(
            id = 1,
            maxApps = 12,
            hasWidgetSlot = false,
            config = RingConfig(
                planetDrawable = "planet_2",
                // Like page 1, the sphere is about as tall as the ring, so the back apps pass behind
                // it; the planet's own rings (92% of the image wide) and its moons fit on screen.
                planetScale = 0.95f,
                // Flatter than page 1's ring to bring the back apps down behind the smaller sphere,
                // yet round enough that the 12 apps at the sides only just touch.
                viewElevationDeg = 35f,
                // The blue sphere's radius is 473 px of its 2000 px image, measured by fitting a
                // circle to its edge.
                planetSphereRadius = 0.2365f,
                showOrbit = false, // the planet has its own rings
                // rollDeg = -14f would line the apps up with that planet's own rings, whose long
                // axis rises 14 degrees to the right.
                placeholderColors = listOf(Color(0xFFC4E6FF), Color(0xFF6694EF), Color(0xFF353B8C)),
            ),
        ),
    )

    /**
     * Starts decoding every page's planet image on background threads. MainActivity calls it
     * before setContent, so the home screen's first frame finds the planets ready instead of
     * decoding them on the main thread (both pages compose up front).
     */
    fun preloadPlanets(context: Context, images: PlanetImageCache = PlanetImageCache.Shared): Job =
        images.preload(context.resources, context.packageName, rings.map { it.config.planetDrawable })

    /**
     * The largest size in px planet image [resId] is decoded at: the most its page draws it on this
     * screen, with the size slider (Planeta de la página N) at HomeSettings.PLANET_MAX. A ring is
     * as wide as the screen, whose shorter side stands for its width: the home screen doesn't turn.
     */
    fun planetDecodeSizePx(resources: Resources, resId: Int): Int {
        val name = resources.getResourceEntryName(resId)
        val scale = rings.filter { it.config.planetDrawable == name }.ifEmpty { rings }.maxOf { it.config.planetScale }
        val metrics = resources.displayMetrics
        return ceil(min(metrics.widthPixels, metrics.heightPixels) * scale * HomeSettings.PLANET_MAX).toInt()
    }
}
