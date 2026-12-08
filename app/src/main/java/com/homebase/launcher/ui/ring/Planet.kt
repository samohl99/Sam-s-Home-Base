package com.homebase.launcher.ui.ring

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import kotlin.math.floor
import kotlin.math.min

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
    val resId = rememberPlanetResId(config)
    if (resId != 0) {
        val image = rememberImage(resId, images)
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
private fun rememberPlanetResId(config: RingConfig): Int {
    val context = LocalContext.current
    val resources = LocalResources.current
    return remember(config.planetDrawable, resources) {
        planetResId(resources, context.packageName, config.planetDrawable)
    }
}

/**
 * The image [Planet] draws for [config], from [images]: null for the placeholder sphere, or for a
 * drawable that isn't a bitmap.
 */
@Composable
internal fun rememberPlanetImage(config: RingConfig, images: PlanetImageCache = PlanetImageCache.Shared): ImageBitmap? =
    rememberImage(rememberPlanetResId(config), images)

@Composable
private fun rememberImage(resId: Int, images: PlanetImageCache): ImageBitmap? {
    val resources = LocalResources.current
    return remember(images, resId, resources) { if (resId != 0) images.get(resources, resId) else null }
}

/**
 * Whether this planet image, drawn as [Planet] draws it (fitted into a square of [sizePx] centred
 * on [center]), covers [p]: it is mostly opaque there (its sphere, rings, moons or clouds), so an
 * app behind the planet doesn't show through at that point.
 */
internal fun ImageBitmap.covers(p: Offset, center: Offset, sizePx: Float): Boolean {
    if (width <= 0 || height <= 0 || sizePx <= 0f) return false
    val scale = min(sizePx / width, sizePx / height)
    val x = floor((p.x - center.x) / scale + width / 2f).toInt()
    val y = floor((p.y - center.y) / scale + height / 2f).toInt()
    if (x !in 0 until width || y !in 0 until height) return false
    val pixel = IntArray(1)
    readPixels(pixel, startX = x, startY = y, width = 1, height = 1)
    return pixel[0] ushr 24 >= COVERING_ALPHA
}

/** The opacity (of 255) from which the planet image hides what is behind it. */
private const val COVERING_ALPHA = 128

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
