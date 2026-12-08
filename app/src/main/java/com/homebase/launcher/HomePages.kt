package com.homebase.launcher

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.homebase.launcher.ui.ring.PlanetImageCache
import com.homebase.launcher.ui.ring.RingConfig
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
                // Sphere about as tall as the ring, so the back apps tuck behind it; the PNG's
                // transparent margin overflows the screen edges slightly, the moons stay visible.
                planetScale = 1.12f,
                planetSphereRadius = 0.24f, // the blue planet fills about 48% of its 1024px PNG
                placeholderColors = listOf(Color(0xFF9CD8FF), Color(0xFF2F7BE8), Color(0xFF0B2B6B)),
            ),
        ),
        RingPageSpec(
            id = 1,
            maxApps = 12,
            hasWidgetSlot = false,
            config = RingConfig(
                planetDrawable = "planet_2",
                // Like page 1, the sphere is about as tall as the ring, so the back apps pass behind
                // it; the planet's own rings (about 83% of the PNG wide) still fit across the screen.
                planetScale = 1.12f,
                // Flatter than page 1's ring to bring the back apps down behind the smaller sphere,
                // yet round enough that the 12 apps at the sides only just touch.
                viewElevationDeg = 35f,
                planetSphereRadius = 0.20f, // the purple planet's sphere is about 40% of its PNG
                showOrbit = false, // the planet has its own rings
                // rollDeg = -14f would line the apps up with that planet's own tilted rings.
                placeholderColors = listOf(Color(0xFFF6D7FF), Color(0xFFB26BE0), Color(0xFF4B1F73)),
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
}
