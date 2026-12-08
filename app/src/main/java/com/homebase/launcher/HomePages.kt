package com.homebase.launcher

import android.content.Context
import android.content.res.Resources
import androidx.compose.ui.graphics.Color
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ring.PlanetImageCache
import com.homebase.launcher.ui.ring.RingConfig
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Job

/** One ring home page. [id] is also its position in the pager. */
data class RingPageSpec(val id: Int, val maxApps: Int, val hasWidgetSlot: Boolean, val config: RingConfig)

object HomePages {
    /**
     * Pages 1 and 2 hold rings; from page 3 on come the grid pages, One UI's standard home pages
     * of widgets, apps and folders. This is the pager index of the first grid page.
     */
    const val WIDGET_PAGE = 2

    /** The pager index of grid page [gridPage] (0 is the first). */
    fun pagerPageOf(gridPage: Int): Int = WIDGET_PAGE + gridPage

    /** The grid page shown at pager index [pagerPage], or null for a ring page. */
    fun gridPageOf(pagerPage: Int): Int? = (pagerPage - WIDGET_PAGE).takeIf { it >= 0 }

    /**
     * The grid pages the home screen shows: the saved ones ([HomeLayout.gridPageCount]), or more
     * while empty pages added with "+" in edit mode are kept ([HomeUiState.minGridPages]).
     */
    fun gridPages(layout: HomeLayout, ui: HomeUiState): Int = max(layout.gridPageCount, ui.minGridPages)

    /**
     * Whether a page follows the last grid page: in edit mode One UI's "+" page that adds a page,
     * and while something is dragged an empty page it can be dropped on (that makes a new page).
     * Not after an empty page: one empty page at the end is enough.
     */
    fun hasExtraPage(layout: HomeLayout, ui: HomeUiState): Boolean {
        if (!ui.editMode && !ui.dnd.isActive) return false
        val last = gridPages(layout, ui) - 1
        return layout.gridItems.any { it.page == last }
    }

    /** Whether the extra page ([hasExtraPage]) is the "+" page (edit mode, nothing dragged). */
    fun showsAddPage(layout: HomeLayout, ui: HomeUiState): Boolean = !ui.dnd.isActive && hasExtraPage(layout, ui)

    /** How many pages the home pager has: the rings, the grid pages and the extra page, if any. */
    fun pageCount(layout: HomeLayout, ui: HomeUiState): Int =
        WIDGET_PAGE + gridPages(layout, ui) + if (hasExtraPage(layout, ui)) 1 else 0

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
