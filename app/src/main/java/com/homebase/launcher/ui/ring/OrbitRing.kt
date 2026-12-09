package com.homebase.launcher.ui.ring

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.components.CheckCircle
import com.homebase.launcher.ui.components.IconBadge
import com.homebase.launcher.ui.components.PausedIconFilter
import com.homebase.launcher.ui.components.itemStateDescription
import com.homebase.launcher.ui.gestures.LocalTouchClaims
import com.homebase.launcher.ui.popup.popupColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filterNotNull

/**
 * Apps on a tilted ring around a planet. Still until dragged; a horizontal drag that starts on
 * the ring spins it with inertia and snaps one app to the front. Front apps are bigger, back apps
 * smaller and behind the planet. Touches that start off the ring, or that move vertically, are
 * left alone so the pager and the home screen's swipes (drawer, notifications) still get them.
 *
 * Drawn bottom to top (see [zIndexAt] and the layout's placement):
 * - the whole planet image ([PlanetLayer.Backdrop]): its rings, moons, clouds and sphere;
 * - the far half of the orbit line, and the apps on the far half of the ring, farthest first;
 * - the planet's sphere again ([PlanetLayer.Sphere]), which hides those apps where they pass behind it;
 * - the near half of the orbit line, and the apps on the near half (the two at the very sides
 *   included), nearest last.
 * So the ring runs inside anything the image has outside its sphere: a back app shows over the
 * art's own rings or clouds, and only the sphere hides it. The gap a dragged app would drop into
 * is drawn at its place in this order too, like an app there.
 *
 * App bounds passed to the callbacks are in window coordinates.
 *
 * In selection mode ([isSelected] not null, it says which apps are ticked) every app has a check
 * circle, a tap calls [onAppClick] (which ticks or unticks it) and a long press does nothing; the
 * ring still spins.
 */
@Composable
fun OrbitRing(
    apps: List<AppEntry>,
    config: RingConfig,
    state: RingState,
    onAppClick: (AppEntry, Rect) -> Unit,
    onAppLongClick: (AppEntry, Rect) -> Unit,
    onFrontChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    badgeFor: (AppEntry) -> Int = { 0 },
    badgeStyle: BadgeStyle = BadgeStyle.NUMBER,
    dragPreview: RingDragPreview? = null,
    probe: RingProbe? = null,
    isSelected: ((AppEntry) -> Boolean)? = null,
) {
    val scope = rememberCoroutineScope()
    val claims = LocalTouchClaims.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val holder = remember { GeometryHolder() }
    var pressed by remember { mutableIntStateOf(-1) }

    val currentApps by rememberUpdatedState(apps)
    val currentClick by rememberUpdatedState(onAppClick)
    val currentLongClick by rememberUpdatedState(onAppLongClick)
    val currentFrontChanged by rememberUpdatedState(onFrontChanged)
    val selecting = isSelected != null
    val currentSelecting by rememberUpdatedState(selecting)

    val iconMaxDp = config.iconSize * config.frontScale
    val itemWidthDp = iconMaxDp * 1.45f
    val iconMaxPx = with(density) { iconMaxDp.toPx() }
    val labelPx = with(density) { (LabelGap + LabelLineHeight.toDp()).toPx() }

    fun boundsInWindow(index: Int): Rect? {
        val g = holder.geometry ?: return null
        if (index !in 0 until g.count) return null
        val c = holder.coordinates?.takeIf { it.isAttached } ?: return null
        val r = g.iconBounds(g.transform(index, state.position))
        // Through every layer above the ring: edit mode draws the whole page at 80%.
        return Rect(c.localToWindow(r.topLeft), c.localToWindow(r.bottomRight))
    }

    fun click(index: Int) {
        val app = currentApps.getOrNull(index) ?: return
        currentClick(app, boundsInWindow(index) ?: Rect.Zero)
    }

    fun longClick(index: Int) {
        val app = currentApps.getOrNull(index) ?: return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        currentLongClick(app, boundsInWindow(index) ?: Rect.Zero)
    }

    fun release(velocity: Float) {
        state.release(scope, velocity, currentApps.size) { front -> currentFrontChanged(front) }
    }

    // ---- Drag and drop: apps glide apart to show where a dragged app would go ----
    val keys = remember(apps) { apps.map { it.key } }
    val drag = remember { RingDragAnimation() }
    // The front is read only while something is dragged here (the ring can't spin then).
    val front = if (dragPreview != null) state.frontIndex(keys.size) else 0
    val targets = remember(dragPreview, keys, front) { dragPreview?.let { RingDragTargets.of(keys, front, it) } }
    if (probe != null) {
        probe.keys = keys
        probe.gapTurn = targets?.gapTurn
        probe.position = { state.position }
    }
    LaunchedEffect(targets, keys) { drag.animate(targets, keys, state.position) }
    val liftedKey = dragPreview?.liftedKey

    fun turnOf(index: Int): Float? = if (drag.active) keys.getOrNull(index)?.let { drag.turns[it]?.value } else null

    // Screen readers go round the ring from the app at the front (then the one to its right, round
    // the back and in from the left), not by rows on screen. Taken from the front where the ring
    // last stopped (settled, or turned to its saved app), never from a frame of a spin.
    val count = apps.size
    var settledFront by remember(state) { mutableIntStateOf(state.frontIndex(count)) }
    LaunchedEffect(state, count) {
        snapshotFlow { state.position.takeIf { !state.isAnimating && it == floor(it) } }
            .filterNotNull()
            .collect { settledFront = Math.floorMod(it.toInt(), count.coerceAtLeast(1)) }
    }

    Layout(
        modifier = modifier
            .onGloballyPositioned {
                holder.coordinates = it
                probe?.coordinates = it
            }
            .semantics { isTraversalGroup = true }
            .pointerInput(state) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val geo = holder.geometry ?: return@awaitEachGesture
                    if (!geo.isOnRing(down.position)) return@awaitEachGesture

                    // A finger on a spinning ring stops it, like a hand on a wheel; that touch doesn't launch.
                    val wasSpinning = state.isAnimating
                    state.stop()
                    val hit = if (wasSpinning) -1 else geo.hitTest(down.position, state.position)
                    // A long press on an app opens its menu, not edit mode; nor does stopping a spinning ring.
                    if (hit >= 0 || wasSpinning) claims.claimLongPress(down.id)
                    pressed = hit
                    try {
                        val decision = if (hit >= 0) {
                            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                awaitDecision(down, viewConfiguration.touchSlop)
                            } ?: Decision(Outcome.LongPress)
                        } else {
                            awaitDecision(down, viewConfiguration.touchSlop)
                        }
                        when (decision.outcome) {
                            Outcome.Tap -> if (hit >= 0) click(hit) else if (wasSpinning) release(0f)
                            Outcome.LongPress -> {
                                pressed = -1
                                // Selecting: a long press neither opens the menu nor picks the app up.
                                if (!currentSelecting) longClick(hit)
                                consumeUntilUp()
                            }
                            Outcome.Drag -> {
                                pressed = -1
                                val tracker = VelocityTracker()
                                tracker.addPointerInputChange(down)
                                decision.change?.let { tracker.addPointerInputChange(it) }
                                state.dragBy(-decision.dx * geo.slotsPerPx)
                                val completed = horizontalDrag(down.id) { change ->
                                    tracker.addPointerInputChange(change)
                                    state.dragBy(-change.positionChange().x * geo.slotsPerPx)
                                    change.consume()
                                }
                                val maxV = viewConfiguration.maximumFlingVelocity
                                val vx = if (completed) tracker.calculateVelocity().x.coerceIn(-maxV, maxV) else 0f
                                release(-vx * geo.slotsPerPx)
                            }
                            Outcome.Cancel -> if (wasSpinning) release(0f)
                        }
                    } finally {
                        pressed = -1
                    }
                }
            },
        content = {
            if (config.showOrbit) {
                OrbitArc(holder, config, back = true, Modifier.layoutId(OrbitBackId))
                OrbitArc(holder, config, back = false, Modifier.layoutId(OrbitFrontId))
            }
            Planet(config, Modifier.fillMaxSize().layoutId(PlanetBackdropId), layer = PlanetLayer.Backdrop)
            Planet(config, Modifier.fillMaxSize().layoutId(PlanetSphereId), layer = PlanetLayer.Sphere)
            if (dragPreview?.gap != null) GapMarker(iconMaxDp, Modifier.layoutId(GapId))
            apps.forEachIndexed { index, app ->
                key(app.key) {
                    val badge = badgeFor(app)
                    val itemState = itemStateDescription(badge, badgeStyle, app.paused)
                    val selected = isSelected?.invoke(app)
                    RingItem(
                        app = app,
                        iconSizeDp = iconMaxDp,
                        itemWidthDp = itemWidthDp,
                        pressed = pressed == index,
                        badge = badge,
                        badgeStyle = badgeStyle,
                        selected = selected,
                        labelAlpha = {
                            holder.geometry?.let { g ->
                                val turn = turnOf(index)
                                g.labelAlpha(if (turn != null) cos(turn * TWO_PI) else g.depth(index, state.position))
                            } ?: 1f
                        },
                        modifier = Modifier
                            .layoutId(index)
                            .semantics(mergeDescendants = true) {
                                contentDescription = app.label
                                traversalIndex = Math.floorMod(index - settledFront, count).toFloat()
                                if (itemState != null) stateDescription = itemState
                                onClick { click(index); true }
                                if (selected != null) {
                                    role = Role.Checkbox
                                    toggleableState = ToggleableState(selected)
                                } else {
                                    role = Role.Button
                                    onLongClick { longClick(index); true }
                                }
                            },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val geo = RingGeometry.fit(width.toFloat(), height.toFloat(), apps.size, config, iconMaxPx, labelPx)
        holder.geometry = geo
        probe?.geometry = geo
        val planetPx = geo.planetSizePx.roundToInt()
        val full = Constraints.fixed(width, height)

        val placeables = measurables.map { m ->
            val id = m.layoutId
            id to when (id) {
                OrbitBackId, OrbitFrontId -> m.measure(full)
                PlanetBackdropId, PlanetSphereId -> m.measure(Constraints.fixed(planetPx, planetPx))
                GapId -> m.measure(Constraints.fixed(iconMaxPx.roundToInt(), iconMaxPx.roundToInt()))
                else -> m.measure(Constraints())
            }
        }

        layout(width, height) {
            val position = state.position // read here so spinning only re-places, never recomposes
            placeables.forEach { (id, p) ->
                when (id) {
                    PlanetBackdropId, PlanetSphereId -> p.place(
                        (geo.center.x - p.width / 2f).roundToInt(),
                        (geo.center.y - p.height / 2f).roundToInt(),
                        zIndex = if (id == PlanetBackdropId) BackdropZ else SphereZ,
                    )
                    OrbitBackId -> p.place(0, 0, zIndex = OrbitBackZ)
                    OrbitFrontId -> p.place(0, 0, zIndex = OrbitFrontZ)
                    GapId -> {
                        val t = geo.transformAtAngle(drag.gap.value * TWO_PI)
                        val s = t.scale / config.frontScale
                        val left = t.x - p.width / 2f
                        val top = t.y - p.height / 2f
                        val x = floor(left).toInt()
                        val y = floor(top).toInt()
                        p.placeWithLayer(x, y, zIndex = zIndexAt(t.depth)) {
                            translationX = left - x
                            translationY = top - y
                            scaleX = s
                            scaleY = s
                            alpha = t.alpha
                        }
                    }
                    is Int -> {
                        val turn = turnOf(id)
                        val t = if (turn != null) geo.transformAtAngle(turn * TWO_PI) else geo.transform(id, position)
                        val lifted = liftedKey != null && keys.getOrNull(id) == liftedKey
                        val z = zIndexAt(t.depth)
                        val left = t.x - p.width / 2f
                        val top = t.y - iconMaxPx / 2f
                        val x = floor(left).toInt()
                        val y = floor(top).toInt()
                        val s = t.scale / config.frontScale
                        p.placeWithLayer(x, y, zIndex = z) {
                            translationX = left - x
                            translationY = top - y
                            scaleX = s
                            scaleY = s
                            // The app picked up from here leaves its place empty while it's dragged.
                            alpha = if (lifted) 0f else t.alpha
                            transformOrigin = TransformOrigin(0.5f, (iconMaxPx / 2f) / p.height)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The zIndex of an app (or the drop gap) at [depth]: on the far half of the ring between the
 * planet's backdrop and its sphere (-2 to -1), on the near half over the whole planet (1 to 2);
 * nearer is higher.
 */
private fun zIndexAt(depth: Float): Float = if (RingGeometry.isBehindPlanet(depth)) -1f + depth else 1f + depth

/** The whole planet image, under everything else. */
private const val BackdropZ = -3f

/** The far half of the orbit line: over the backdrop, under the back apps that run along it. */
private const val OrbitBackZ = -2.5f

/** The planet's sphere: over the back apps, under the front ones. */
private const val SphereZ = 0f

/** The near half of the orbit line: over the sphere, under the front apps. */
private const val OrbitFrontZ = 0.5f

/** Geometry from the last layout pass, shared with gesture handling and drawing (not snapshot state). */
private class GeometryHolder {
    var geometry: RingGeometry? = null

    /** The ring's layout, to map icon bounds into the window (through any scaled layers above it). */
    var coordinates: LayoutCoordinates? = null
}

@Composable
private fun RingItem(
    app: AppEntry,
    iconSizeDp: Dp,
    itemWidthDp: Dp,
    pressed: Boolean,
    labelAlpha: () -> Float,
    modifier: Modifier = Modifier,
    badge: Int = 0,
    badgeStyle: BadgeStyle = BadgeStyle.NUMBER,
    selected: Boolean? = null,
) {
    val pressScale by animateFloatAsState(if (pressed) 0.9f else 1f, label = "press")
    Column(modifier.width(itemWidthDp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(iconSizeDp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                },
        ) {
            Image(
                bitmap = app.icon,
                contentDescription = null,
                colorFilter = if (app.paused) PausedIconFilter else null,
                modifier = Modifier.fillMaxSize(),
            )
            if (badge > 0) IconBadge(badge, badgeStyle, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp))
            if (selected != null) {
                CheckCircle(selected, popupColors(), Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-4).dp))
            }
        }
        Spacer(Modifier.height(LabelGap))
        Text(
            text = app.label,
            style = LabelStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.graphicsLayer { alpha = labelAlpha() },
        )
    }
}

@Composable
private fun OrbitArc(holder: GeometryHolder, config: RingConfig, back: Boolean, modifier: Modifier) {
    Canvas(modifier.fillMaxSize()) {
        val g = holder.geometry ?: return@Canvas
        rotate(degrees = config.rollDeg, pivot = g.center) {
            drawArc(
                color = if (back) config.orbitColor.copy(alpha = config.orbitColor.alpha * 0.6f) else config.orbitColor,
                startAngle = if (back) 180f else 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(g.center.x - g.rx, g.center.y - g.ry),
                size = Size(2f * g.rx, 2f * g.ry),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
    }
}

private enum class Outcome { Tap, LongPress, Drag, Cancel }

private class Decision(val outcome: Outcome, val change: PointerInputChange? = null, val dx: Float = 0f)

/**
 * Follows one finger until it lifts (tap) or moves past touch slop. Mostly-horizontal movement
 * becomes a ring drag and is consumed; mostly-vertical movement is left for the parent.
 */
private suspend fun AwaitPointerEventScope.awaitDecision(down: PointerInputChange, touchSlop: Float): Decision {
    var total = Offset.Zero
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id } ?: return Decision(Outcome.Cancel)
        if (change.changedToUpIgnoreConsumed()) {
            return Decision(if (change.isConsumed) Outcome.Cancel else Outcome.Tap)
        }
        if (change.isConsumed) return Decision(Outcome.Cancel)
        val delta = change.positionChange()
        total += delta
        if (total.getDistance() > touchSlop) {
            return if (abs(total.x) >= abs(total.y)) {
                change.consume()
                Decision(Outcome.Drag, change, delta.x)
            } else {
                Decision(Outcome.Cancel)
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.consumeUntilUp() {
    do {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}

private const val OrbitBackId = "orbitBack"
private const val OrbitFrontId = "orbitFront"
private const val PlanetBackdropId = "planetBackdrop"
private const val PlanetSphereId = "planetSphere"
private const val GapId = "gap"
private const val TWO_PI = (2 * PI).toFloat()

/** Space between a ring app's icon and its label, at front-app size (tests measure with it). */
internal val LabelGap = 4.dp

/** Line height of a ring app's label (tests measure with it). */
internal val LabelLineHeight = 17.sp
private val LabelStyle = TextStyle(
    color = Color.White,
    fontSize = 13.sp, // One UI home label size
    lineHeight = LabelLineHeight,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.6f), offset = Offset(0f, 1f), blurRadius = 4f),
)
