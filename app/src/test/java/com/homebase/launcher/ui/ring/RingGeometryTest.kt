package com.homebase.launcher.ui.ring

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingGeometryTest {

    private val config = RingConfig(planetDrawable = "planet_1")
    private val geo = RingGeometry.fit(
        width = 1080f, height = 1400f, count = 10, config = config, iconMaxPx = 200f, labelPx = 50f,
    )

    @Test
    fun frontAppIsBottomCentreAndLargest() {
        val front = geo.transform(0, position = 0f)
        assertEquals(geo.center.x, front.x, 0.01f)
        assertTrue(front.y > geo.center.y)
        assertEquals(1f, front.depth, 1e-4f)
        assertEquals(config.frontScale, front.scale, 1e-4f)
        for (i in 1 until 10) assertTrue(geo.transform(i, 0f).scale < front.scale)
    }

    @Test
    fun backAppIsTopCentreSmallestAndBehind() {
        val back = geo.transform(5, position = 0f)
        assertEquals(geo.center.x, back.x, 0.01f)
        assertTrue(back.y < geo.center.y)
        assertEquals(-1f, back.depth, 1e-4f)
        assertEquals(config.backScale, back.scale, 1e-4f)
    }

    @Test
    fun position_putsThatAppAtTheFront() {
        assertEquals(1f, geo.transform(7, position = 7f).depth, 1e-4f)
        assertEquals(1f, geo.transform(2, position = 12f).depth, 1e-4f) // wraps around
    }

    @Test
    fun draggingRightMovesTheFrontAppRight() {
        val dx = 30f
        val moved = geo.transform(0, position = -dx * geo.slotsPerPx)
        assertEquals(geo.center.x + dx, moved.x, 1f)
    }

    @Test
    fun tapOnFrontAppHitsIt_tapOnPlanetCentreHitsNothingBehind() {
        val front = geo.transform(3, position = 3f)
        assertEquals(3, geo.hitTest(Offset(front.x, front.y), position = 3f))
        val back = geo.transform(8, position = 3f)
        assertTrue(back.depth < 0f)
        assertEquals(-1, geo.hitTest(geo.center, position = 3f))
    }

    @Test
    fun theTwoSideApps_areBothInFrontOfThePlanet() {
        // 12 apps put two exactly at the sides, where float rounding makes one depth a hair below 0.
        val twelve = RingGeometry.fit(1080f, 1400f, count = 12, config, iconMaxPx = 200f, labelPx = 50f)
        val right = twelve.transform(3, position = 0f)
        val left = twelve.transform(9, position = 0f)
        assertEquals(0f, right.depth, 1e-6f)
        assertEquals(0f, left.depth, 1e-6f)
        assertFalse(RingGeometry.isBehindPlanet(right.depth))
        assertFalse(RingGeometry.isBehindPlanet(left.depth))
        assertTrue(RingGeometry.isBehindPlanet(twelve.depth(4, position = 0f)))
        assertFalse(RingGeometry.isBehindPlanet(twelve.depth(2, position = 0f)))
        // So a tap on the planet's art over a side app still opens it, like one on the far side's mirror.
        assertEquals(3, twelve.hitTest(Offset(right.x, right.y), position = 0f, onPlanetArt = true))
        assertEquals(9, twelve.hitTest(Offset(left.x, left.y), position = 0f, onPlanetArt = true))
    }

    @Test
    fun planetArt_hidesBackAppsFromTaps_outsideTheSphereToo() {
        val twelve = RingGeometry.fit(1080f, 1400f, count = 12, config, iconMaxPx = 200f, labelPx = 50f)
        // An app at the back right, well outside the sphere (where a planet's own rings might be).
        val back = twelve.transform(4, position = 0f)
        val p = Offset(back.x, back.y)
        assertTrue(back.depth < 0f)
        assertTrue((p - twelve.center).getDistance() > twelve.planetHitRadiusPx)
        assertEquals(4, twelve.hitTest(p, position = 0f)) // open sky there: it shows, so it opens
        assertEquals(-1, twelve.hitTest(p, position = 0f, onPlanetArt = true)) // the art hides it
        // Apps in front of the planet are drawn over its art, and open wherever they are.
        val front = twelve.transform(0, position = 0f)
        assertEquals(0, twelve.hitTest(Offset(front.x, front.y), position = 0f, onPlanetArt = true))
    }

    @Test
    fun ringAreaCoversRingButNotFarCorners() {
        assertTrue(geo.isOnRing(geo.center))
        val front = geo.transform(0, 0f)
        assertTrue(geo.isOnRing(Offset(front.x, front.y)))
        assertFalse(geo.isOnRing(Offset(5f, 5f)))
        assertFalse(geo.isOnRing(Offset(geo.center.x, geo.center.y - geo.ry - 400f)))
    }

    @Test
    fun shortAreaShrinksRingToFit() {
        val small = RingGeometry.fit(1080f, 500f, 10, config, iconMaxPx = 200f, labelPx = 50f)
        assertTrue(small.ry < geo.ry)
        assertTrue(2 * small.ry + 200f + 100f <= 500.5f)
        assertEquals(geo.rx / geo.ry, small.rx / small.ry, 1e-3f) // same tilt, just smaller
    }
}

class RingStateTest {

    @Test
    fun snapTargetRoundsToAnApp() {
        assertEquals(3f, RingState.snapTarget(2.6f, 0f))
        assertEquals(2f, RingState.snapTarget(2.4f, 0f))
    }

    @Test
    fun flingCarriesFurtherWhenFaster() {
        val slow = RingState.snapTarget(0f, 3f)
        val fast = RingState.snapTarget(0f, 15f)
        assertTrue(fast > slow)
        assertTrue(RingState.snapTarget(0f, -15f) < 0f)
    }

    @Test
    fun wrapKeepsPositionInRange() {
        assertEquals(2f, RingState.wrap(12f, 10))
        assertEquals(8f, RingState.wrap(-2f, 10))
    }
}
