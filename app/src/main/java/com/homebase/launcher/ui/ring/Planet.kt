package com.homebase.launcher.ui.ring

import android.annotation.SuppressLint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource

/**
 * The planet in the middle of a ring: res/drawable-nodpi/<config.planetDrawable>.png if it is in
 * the project, otherwise a simple shaded sphere of the same size. Dropping the PNG in needs no code change.
 */
@SuppressLint("DiscouragedApi") // looked up by name so the app builds before the PNGs are added
@Composable
fun Planet(config: RingConfig, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val resId = remember(config.planetDrawable, resources) {
        resources.getIdentifier(config.planetDrawable, "drawable", context.packageName)
    }
    if (resId != 0) {
        Image(
            painter = painterResource(resId),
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
