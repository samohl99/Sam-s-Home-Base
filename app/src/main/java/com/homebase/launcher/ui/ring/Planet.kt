package com.homebase.launcher.ui.ring

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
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
 * The image comes from [images], decoded once per process and usually ahead of the first frame
 * (HomePages.preloadPlanets), so composing a ring doesn't decode a 2000 px image on the main thread.
 */
@Composable
fun Planet(
    config: RingConfig,
    modifier: Modifier = Modifier,
    images: PlanetImageCache = PlanetImageCache.Shared,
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
            modifier = modifier,
        )
    } else {
        PlaceholderPlanet(config, modifier)
    }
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
