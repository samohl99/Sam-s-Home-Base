package com.homebase.launcher

import androidx.compose.ui.geometry.Offset
import com.homebase.launcher.ui.ring.RingGeometry
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ring pages as tuned for a Galaxy S26+ (384 dp wide), in dp: the back apps pass behind each planet. */
class HomePagesTest {

    /** The ring area's height on page 1 (under the widget slot) and page 2. */
    private val heights = mapOf(0 to 576f, 1 to 696f)

    private fun geometry(spec: RingPageSpec) =
        RingGeometry.fit(384f, heights.getValue(spec.id), spec.maxApps, spec.config, iconMaxPx = 75f, labelPx = 21f)

    @Test
    fun eachRingIsAboutAsTallAsItsPlanetsSphere() {
        for (spec in HomePages.rings) {
            val g = geometry(spec)
            val ratio = g.ry / g.planetHitRadiusPx
            assertTrue("page ${spec.id + 1}: ring height / sphere radius = $ratio", ratio in 0.9f..1.1f)
        }
    }

    @Test
    fun theAppAtTheBackIsPartlyHiddenBehindThePlanet() {
        for (spec in HomePages.rings) {
            val g = geometry(spec)
            val back = spec.maxApps / 2
            val t = g.transform(back, position = 0f)
            val bounds = g.iconBounds(t)
            // The icon's lower edge is inside the sphere, its top edge outside: partly behind it.
            val lowerEdge = Offset(t.x, bounds.bottom)
            val upperEdge = Offset(t.x, bounds.top)
            assertTrue("page ${spec.id + 1}", (lowerEdge - g.center).getDistance() < g.planetHitRadiusPx)
            assertTrue("page ${spec.id + 1}", (upperEdge - g.center).getDistance() > g.planetHitRadiusPx)
            // A tap on the part behind the planet doesn't reach it.
            assertNotEquals(back, g.hitTest(Offset(t.x, bounds.bottom - 2f), position = 0f))
        }
    }
}
