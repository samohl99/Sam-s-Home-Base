package com.homebase.launcher.ui.ring

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/**
 * Rotation of one ring, in app slots (see [RingGeometry]). It only changes while you drag,
 * then coasts with inertia and snaps so one app sits exactly at the front.
 */
@Stable
class RingState(initialPosition: Float = 0f) {

    var position by mutableFloatStateOf(initialPosition)
        private set

    var isAnimating by mutableStateOf(false)
        private set

    private var job: Job? = null

    /** Stops any coasting, e.g. when a finger lands on a spinning ring. */
    fun stop() {
        job?.cancel()
        job = null
        isAnimating = false
    }

    fun dragBy(deltaSlots: Float) {
        position += deltaSlots
    }

    /** Puts app [index] at the front without animating (restoring a saved rotation). */
    fun snapTo(index: Int) {
        stop()
        position = index.toFloat()
    }

    fun frontIndex(count: Int): Int = if (count <= 0) 0 else Math.floorMod(position.roundToInt(), count)

    /**
     * Lets go of the ring with [velocity] (slots per second): it coasts, slowing down, and ends
     * exactly on an app. [onSettled] gets the index of the app now at the front.
     */
    fun release(scope: CoroutineScope, velocity: Float, count: Int, onSettled: (Int) -> Unit) {
        stop()
        if (count <= 0) return
        val v = velocity.coerceIn(-MAX_SLOTS_PER_SECOND, MAX_SLOTS_PER_SECOND)
        val target = snapTarget(position, v)
        val spec = settleSpec(target - position, v)
        job = scope.launch {
            val myJob = coroutineContext.job
            isAnimating = true
            try {
                animate(initialValue = position, targetValue = target, initialVelocity = v, animationSpec = spec) { value, _ ->
                    position = value
                }
                position = wrap(target, count)
                onSettled(frontIndex(count))
            } finally {
                if (job === myJob) {
                    job = null
                    isAnimating = false
                }
            }
        }
    }

    companion object {
        /** Coasting friction: a release at v slots/s travels about v / FRICTION slots. */
        const val FRICTION = 2.6f
        private const val MAX_SLOTS_PER_SECOND = 40f
        private const val MIN_RATE = 2.5f
        private const val MAX_RATE = 30f

        /** The app slot the ring will stop on. */
        fun snapTarget(position: Float, velocity: Float): Float = (position + velocity / FRICTION).roundToInt().toFloat()

        /**
         * A critically damped spring with rate = v / distance moves exactly like exponential
         * friction that comes to rest on the target, so flings feel natural and still snap.
         */
        fun settleSpec(distance: Float, velocity: Float): AnimationSpec<Float> =
            if (abs(distance) > 0.01f && abs(velocity) > 0.5f && sign(distance) == sign(velocity)) {
                val rate = (abs(velocity) / abs(distance)).coerceIn(MIN_RATE, MAX_RATE)
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = rate * rate)
            } else {
                spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
            }

        fun wrap(position: Float, count: Int): Float {
            val m = position % count
            return if (m < 0) m + count else m
        }
    }
}
