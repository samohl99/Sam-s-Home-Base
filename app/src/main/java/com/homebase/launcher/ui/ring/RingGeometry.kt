package com.homebase.launcher.ui.ring

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Where one app is drawn for a given ring rotation. [depth] is 1 at the front, -1 at the very back.
 * [alpha] is 1 on the near half of the ring and fades to RingConfig.backAlpha at the very back.
 */
data class RingItemTransform(
    val x: Float,
    val y: Float,
    val depth: Float,
    val scale: Float,
    val alpha: Float,
)

/**
 * The ring's shape in pixels, and the maths that place apps on it.
 *
 * Rotation is measured in app slots: position 3.0 means app 3 is at the front (bottom centre),
 * position 3.5 means the ring is halfway between apps 3 and 4.
 */
class RingGeometry(
    val center: Offset,
    val rx: Float,
    val ry: Float,
    val count: Int,
    /** Icon size in px of the front app (the largest an icon gets). */
    val iconMaxPx: Float,
    /** Label height plus gap in px, at front-app size. */
    val labelPx: Float,
    val planetSizePx: Float,
    val planetHitRadiusPx: Float,
    val config: RingConfig,
) {
    private val roll = (config.rollDeg * PI / 180.0).toFloat()
    private val cosRoll = cos(roll)
    private val sinRoll = sin(roll)

    /** Angle between neighbouring apps, radians. */
    val step: Float = if (count > 0) (2 * PI / count).toFloat() else 0f

    /** Rotation (in slots) per pixel of horizontal finger movement at the front of the ring. */
    val slotsPerPx: Float = if (count > 0 && rx > 0f) 1f / (rx * step) else 0f

    fun depth(index: Int, position: Float): Float = cos((index - position) * step)

    fun transform(index: Int, position: Float): RingItemTransform = transformAtAngle((index - position) * step)

    /**
     * Where something [angle] radians round the ring from the front is drawn (positive is towards
     * the next app). Used while dragging, when apps make room at angles between the usual slots.
     */
    fun transformAtAngle(angle: Float): RingItemTransform {
        val lx = rx * sin(angle)
        val ly = ry * cos(angle) // front of the ring is lower on screen
        val depth = cos(angle)
        val t = (depth + 1f) / 2f
        // Opaque from the sides forwards, so the planet doesn't show through an app drawn over it.
        val alpha = lerp(config.backAlpha, 1f, min(1f, depth + 1f))
        val focus = max(0f, depth).pow(config.frontFocus)
        val scale = lerp(config.backScale, config.nearScale, t) + (config.frontScale - config.nearScale) * focus
        return RingItemTransform(
            x = center.x + lx * cosRoll - ly * sinRoll,
            y = center.y + lx * sinRoll + ly * cosRoll,
            depth = depth,
            scale = scale,
            alpha = alpha,
        )
    }

    /** Only apps on the near side of the ring show labels, so the sides and the planet stay clean. */
    fun labelAlpha(depth: Float): Float = ((depth - LABEL_HIDDEN_DEPTH) / (LABEL_SHOWN_DEPTH - LABEL_HIDDEN_DEPTH)).coerceIn(0f, 1f)

    /** Icon size in px for an app with this transform. */
    fun iconPx(t: RingItemTransform): Float = iconMaxPx * t.scale / config.frontScale

    fun iconBounds(t: RingItemTransform): Rect {
        val half = iconPx(t) / 2f
        return Rect(t.x - half, t.y - half, t.x + half, t.y + half)
    }

    /** True if a touch here belongs to the ring (and planet) rather than to page swiping. */
    fun isOnRing(p: Offset): Boolean {
        if (count == 0) return false
        val local = toLocal(p)
        val pad = iconMaxPx * 0.6f + labelPx
        val ex = local.x / (rx + pad)
        val ey = local.y / (ry + pad)
        return ex * ex + ey * ey <= 1f
    }

    /**
     * Index of the app under [p], front-most first, or -1. Apps behind the planet can't be hit
     * through its sphere ([planetHitRadiusPx]), which is drawn over them; they are drawn over the
     * rest of the planet image (its own rings, moons, clouds), so they are hit there.
     */
    fun hitTest(p: Offset, position: Float): Int {
        val hidden = (p - center).getDistance() <= planetHitRadiusPx
        var best = -1
        var bestDepth = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val t = transform(i, position)
            if (hidden && isBehindPlanet(t.depth)) continue
            val r = iconPx(t) / 2f * HIT_SLOP
            val labelReach = labelPx * (t.scale / config.frontScale) * labelAlpha(t.depth)
            val dx = p.x - t.x
            val dy = p.y - t.y
            if (abs(dx) <= r && dy >= -r && dy <= r + labelReach && t.depth > bestDepth) {
                best = i
                bestDepth = t.depth
            }
        }
        return best
    }

    /** The angle round the ring from the front (as in [transformAtAngle]) of the point [p], in (-PI, PI]. */
    fun angleAt(p: Offset): Float {
        val local = toLocal(p)
        if (rx <= 0f || ry <= 0f) return 0f
        return atan2(local.x / rx, local.y / ry)
    }

    /**
     * Where an app dropped at [p] goes when the ring shows [position]: the index in the ring
     * (0 until [count]) of the app it would go in front of (the one after the gap it falls in).
     */
    fun insertionIndexAt(p: Offset, position: Float): Int {
        if (count == 0) return 0
        val u = position + angleAt(p) / step
        return Math.floorMod(ceil(u).toInt(), count)
    }

    private fun toLocal(p: Offset): Offset {
        val dx = p.x - center.x
        val dy = p.y - center.y
        return Offset(dx * cosRoll + dy * sinRoll, -dx * sinRoll + dy * cosRoll)
    }

    companion object {
        /**
         * Whether an app at [depth] is drawn behind the planet's sphere: on the far half of the
         * ring. The two apps at the very sides (depth 0, give or take float rounding) are drawn in
         * front, both of them alike.
         */
        fun isBehindPlanet(depth: Float): Boolean = depth < -SIDE_DEPTH

        private const val SIDE_DEPTH = 1e-3f
        private const val LABEL_HIDDEN_DEPTH = 0.15f
        private const val LABEL_SHOWN_DEPTH = 0.6f
        private const val HIT_SLOP = 1.1f

        /** Sizes the ring for an area, shrinking everything evenly if the area is too short. */
        fun fit(width: Float, height: Float, count: Int, config: RingConfig, iconMaxPx: Float, labelPx: Float): RingGeometry {
            val elevation = (config.viewElevationDeg.coerceIn(1f, 90f) * PI / 180.0).toFloat()
            var rx = config.ringRadius * width
            var ry = rx * sin(elevation)
            var planet = config.planetScale * width
            // Icons and labels keep their size; only the ring (and planet) shrink to fit a short area.
            val maxRy = ((height - iconMaxPx - 2f * labelPx) / 2f).coerceAtLeast(height * 0.05f)
            if (ry > maxRy) {
                val f = maxRy / ry
                rx *= f
                ry *= f
                planet *= f
            }
            planet = min(planet, max(height, 1f) / (2f * config.planetSphereRadius).coerceAtLeast(0.01f))
            return RingGeometry(
                center = Offset(width / 2f, height / 2f + config.centerYOffset * height),
                rx = rx,
                ry = ry,
                count = count,
                iconMaxPx = iconMaxPx,
                labelPx = labelPx,
                planetSizePx = planet,
                planetHitRadiusPx = planet * config.planetSphereRadius,
                config = config,
            )
        }

        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    }
}
