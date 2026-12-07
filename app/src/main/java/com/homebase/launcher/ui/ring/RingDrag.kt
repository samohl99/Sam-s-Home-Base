package com.homebase.launcher.ui.ring

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * What a drag shows on a ring: the app [liftedKey] picked up from it (its place stays empty), and
 * the [gap] the others open where a dragged app would go: an index among the ring's apps other
 * than the lifted one, as in [com.homebase.launcher.ui.dnd.DropSpot.Ring]. Null [gap]: no app
 * hovers over this ring.
 */
@Immutable
data class RingDragPreview(val liftedKey: String?, val gap: Int?)

/**
 * Lets drag and drop ask a ring where things are; [OrbitRing] fills it in as it's laid out.
 * Window coordinates in and out. Not snapshot state: read it from event handlers only.
 */
class RingProbe {
    internal var geometry: RingGeometry? = null
    internal var coordinates: LayoutCoordinates? = null
    internal var keys: List<String> = emptyList()
    internal var gapTurn: Float? = null
    internal var position: () -> Float = { 0f }

    /** The ring's area in the window, or null when it isn't laid out. */
    fun bounds(): Rect? = coordinates?.takeIf { it.isAttached }?.boundsInWindow()

    /**
     * Where an app dropped at [window] goes: an index among the ring's apps other than
     * [liftedKey] (the one dragged from this ring, if any). Worked out on the ring as it is laid
     * out without a gap, so the answer doesn't flip back and forth as the others make room.
     */
    fun insertIndexAt(window: Offset, liftedKey: String?): Int? {
        val g = geometry ?: return null
        val c = coordinates?.takeIf { it.isAttached } ?: return null
        val n = keys.size
        if (n == 0) return 0
        val at = g.insertionIndexAt(c.windowToLocal(window), position().roundToInt().toFloat())
        val k = keys.indexOf(liftedKey)
        return when {
            k < 0 -> at
            at == k || at == (k + 1) % n -> k // its own place
            at > k -> at - 1
            else -> at
        }
    }

    /** The window bounds of the icon spot in the gap (where a dropped app lands), if there's a gap. */
    fun gapBounds(): Rect? {
        val g = geometry ?: return null
        val c = coordinates?.takeIf { it.isAttached } ?: return null
        val turn = gapTurn ?: return null
        val r = g.iconBounds(g.transformAtAngle(turn * TWO_PI))
        return Rect(c.localToWindow(r.topLeft), c.localToWindow(r.bottomRight))
    }
}

/**
 * Where each app sits while dragging, in turns from the front (1 = all the way round): the apps
 * other than the lifted one, evenly spaced with a gap at [gapTurn]. Without a gap everyone stays
 * where they are. The front app stays at the front, so the ring never seems to spin; if the
 * lifted app was the front one, the app after it slides into its place unless the gap is there.
 */
@Immutable
internal class RingDragTargets(val turns: Map<String, Float>, val gapTurn: Float?) {
    companion object {
        fun of(keys: List<String>, front: Int, preview: RingDragPreview): RingDragTargets {
            val n = keys.size
            if (n == 0) return RingDragTargets(emptyMap(), if (preview.gap != null) 0f else null)
            val gap = preview.gap
                ?: return RingDragTargets(keys.withIndex().associate { (i, k) -> k to (i - front).toFloat() / n }, null)
            val lifted = keys.indexOf(preview.liftedKey)
            val liftedWasFront = lifted >= 0 && lifted == front
            val start = if (liftedWasFront) (front + 1) % n else front
            // The other apps going round from the front slot, and in ring order.
            val round = (0 until n).map { keys[(start + it) % n] }.filter { it != preview.liftedKey }
            val others = keys.filter { it != preview.liftedKey }
            val m = round.size
            var at = if (m == 0) 0 else Math.floorMod(gap - others.indexOf(round[0]), m)
            // A gap just before the front app opens behind it rather than pushing it aside.
            if (at == 0 && !liftedWasFront && m > 0) at = m
            val slots = (m + 1).toFloat()
            val turns = HashMap<String, Float>()
            round.forEachIndexed { t, key -> turns[key] = (t + if (t >= at) 1 else 0) / slots }
            if (lifted >= 0) turns[keys[lifted]] = at / slots
            return RingDragTargets(turns, at / slots)
        }
    }
}

/** The animated turns of [RingDragTargets]; inactive (and unused) when nothing is dragged here. */
@Stable
internal class RingDragAnimation {
    val turns = HashMap<String, Animatable<Float, AnimationVector1D>>()
    val gap = Animatable(0f)
    var active by mutableStateOf(false)
        private set
    private var gapShown = false

    /** Glides to [targets], or back to the ring's still layout at [position] when null. */
    suspend fun animate(targets: RingDragTargets?, keys: List<String>, position: Float) {
        if (targets == null && !active) return
        val n = keys.size
        fun still(i: Int) = if (n == 0) 0f else (i - position) / n
        val goal = targets?.turns ?: keys.withIndex().associate { (i, k) -> k to still(i) }
        if (!active) {
            turns.clear()
            keys.forEachIndexed { i, k -> turns[k] = Animatable(still(i)) }
            active = true
        }
        turns.keys.retainAll(keys.toSet())
        keys.forEachIndexed { i, k -> if (k !in turns) turns[k] = Animatable(goal[k] ?: still(i)) }
        val gapTurn = targets?.gapTurn
        if (gapTurn != null && !gapShown) gap.snapTo(gapTurn)
        gapShown = gapTurn != null
        coroutineScope {
            goal.forEach { (k, t) ->
                val a = turns[k] ?: return@forEach
                launch { a.animateTo(nearest(a.value, t), DragSpring) }
            }
            if (gapTurn != null) launch { gap.animateTo(nearest(gap.value, gapTurn), DragSpring) }
        }
        if (targets == null) active = false
    }

    /** [target] plus whole turns, as close to [current] as possible (the short way round). */
    private fun nearest(current: Float, target: Float): Float = target + (current - target).roundToInt()

    private companion object {
        val DragSpring = spring<Float>(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
    }
}

/** The empty spot in a ring where a dragged app would land: a faint rounded square, not announced. */
@Composable
internal fun GapMarker(size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(30)
    Box(
        modifier
            .size(size)
            .background(Color.White.copy(alpha = 0.22f), shape)
            .border(1.5.dp, Color.White.copy(alpha = 0.7f), shape),
    )
}

private const val TWO_PI = (2 * PI).toFloat()
