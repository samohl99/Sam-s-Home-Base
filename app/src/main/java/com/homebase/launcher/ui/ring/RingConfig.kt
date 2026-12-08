package com.homebase.launcher.ui.ring

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Every tunable of one orbit ring. Change values here to adjust the look; nothing else needs editing.
 * Fractions are of the ring area's width unless noted.
 */
@Immutable
data class RingConfig(
    /** Image name in res/drawable-nodpi, without ".webp" or ".png". A placeholder sphere is drawn until it exists. */
    val planetDrawable: String,
    /** Planet image width (the whole image, transparent margin included) as a fraction of the area width. */
    val planetScale: Float = 0.80f,
    /**
     * Radius of the planet's sphere as a fraction of the image width, around the image's centre.
     * Apps on the far half of the ring pass behind this circle of the image (and can't be tapped
     * through it) but over the rest of the image: rings, moons or clouds sticking out past the
     * sphere. The placeholder is drawn at this size.
     */
    val planetSphereRadius: Float = 0.24f,
    /** Horizontal radius of the ring. */
    val ringRadius: Float = 0.40f,
    /** How far you look down onto the ring, in degrees: 90 = flat circle, 0 = edge-on line. */
    val viewElevationDeg: Float = 42f,
    /** Turns the whole ring in the screen plane, in degrees; negative lifts the right side. */
    val rollDeg: Float = 0f,
    /** Moves the planet and ring down (positive) or up, as a fraction of the area height. */
    val centerYOffset: Float = 0f,
    /** Icon size of an app beside the front one (One UI's home icons are 60dp); the front app is [frontScale] times this. */
    val iconSize: Dp = 60.dp,
    val frontScale: Float = 1.25f,
    val nearScale: Float = 1.0f,
    val backScale: Float = 0.55f,
    /** How sharply the size boost is focused on the single front app; higher = only the front app grows. */
    val frontFocus: Float = 8f,
    /**
     * Opacity of the app at the very back. Apps on the near half of the ring are opaque; those on
     * the far half fade to this towards the back.
     */
    val backAlpha: Float = 0.80f,
    /** A faint line along the ring. */
    val showOrbit: Boolean = true,
    val orbitColor: Color = Color.White.copy(alpha = 0.22f),
    /** Placeholder sphere colours, light to dark. */
    val placeholderColors: List<Color> = listOf(Color(0xFF9CC8FF), Color(0xFF3D7BE0), Color(0xFF0E2A66)),
)
