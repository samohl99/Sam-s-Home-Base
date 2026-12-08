package com.homebase.launcher.ui.ring

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource

/**
 * The planet in the middle of a ring: res/drawable-nodpi/<config.planetDrawable>.webp or .png
 * (planet_1.webp and planet_2.webp are in the project), or a simple shaded sphere of the same size
 * if that image is missing. Replacing an image needs no code change.
 *
 * A ring draws it as two [PlanetLayer]s with its back apps between them, so they pass in front of
 * whatever the image has outside its sphere (rings, moons, clouds) and behind the sphere itself.
 *
 * The image comes from [images], decoded once per process and usually ahead of the first frame
 * (HomePages.preloadPlanets), so composing a ring doesn't decode a 2000 px image on the main thread.
 */
@Composable
fun Planet(
    config: RingConfig,
    modifier: Modifier = Modifier,
    images: PlanetImageCache = PlanetImageCache.Shared,
    layer: PlanetLayer = PlanetLayer.Whole,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val resId = remember(config.planetDrawable, resources) {
        planetResId(resources, context.packageName, config.planetDrawable)
    }
    if (resId != 0) {
        val image = remember(images, resId, resources) { images.get(resources, resId) }
        Image(
            // A drawable that isn't a bitmap (a vector put in the image's place) loads the usual way.
            painter = if (image != null) remember(image) { BitmapPainter(image) } else painterResource(resId),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = if (layer == PlanetLayer.Sphere) modifier.clipToSphere(config.planetSphereRadius) else modifier,
        )
    } else if (layer != PlanetLayer.Backdrop) {
        // The placeholder is all sphere.
        PlaceholderPlanet(config, modifier)
    }
}

/** Which part of the planet [Planet] draws. */
enum class PlanetLayer {
    /** All of it. */
    Whole,

    /**
     * The whole image, drawn under the apps behind the planet: its rings, moons and clouds, and
     * its sphere, which [Sphere] then draws again over those apps. Nothing for the placeholder.
     */
    Backdrop,

    /**
     * Only the sphere, drawn over the apps behind the planet and under those in front of it: the
     * image clipped to the circle of RingConfig.planetSphereRadius around its centre (as
     * [Backdrop] has the same pixels under it, the clip's edge leaves no seam), or the placeholder.
     */
    Sphere,
}

/**
 * Clips to the planet's sphere: the circle of [radius] (a fraction of the width) around the
 * centre, where taps don't reach the apps behind the planet (RingGeometry.planetHitRadiusPx).
 * The clip is antialiased, so an app passing behind the sphere's edge isn't cut off jaggedly.
 */
private fun Modifier.clipToSphere(radius: Float): Modifier = drawWithCache {
    val sphere = Path().apply { addOval(Rect(size.center, size.minDimension * radius)) }
    onDrawWithContent { clipPath(sphere) { this@onDrawWithContent.drawContent() } }
}

@Composable
private fun PlaceholderPlanet(config: RingConfig, modifier: Modifier) {
    Canvas(modifier) {
        val r = size.minDimension * config.planetSphereRadius
        val light = Offset(center.x - r * 0.35f, center.y - r * 0.4f)
        drawCircle(
            brush = Brush.radialGradient(config.placeholderColors, center = light, radius = r * 1.5f),
            radius = r,
            center = center,
        )
        drawCircle(
            color = config.placeholderColors.first().copy(alpha = 0.25f),
            radius = r * 1.03f,
            center = center,
            style = Stroke(width = r * 0.05f),
        )
    }
}
