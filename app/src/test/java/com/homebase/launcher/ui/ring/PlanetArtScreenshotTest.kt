package com.homebase.launcher.ui.ring

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The planet art on the real home screen, saved as app/build/screenshots/planetart_*.png to judge
 * by eye: both ring pages at the planet-size slider's minimum, default and maximum, spun so a back
 * app sits on the sphere's top edge, and on a QHD+ screen for sharpness.
 *
 * Every shot is also checked pixel by pixel against the ring's geometry: the apps on the near half
 * of the ring (the two at the very sides included) are drawn opaque over the whole planet; the
 * apps on the far half are drawn over the planet image outside its sphere (its own rings, moons
 * and clouds) and hidden where they pass behind the sphere (the screen shows the planet image's
 * own pixels there). Taps reach an app wherever it shows, and not through the sphere.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class PlanetArtScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val resources = context.resources
    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private val actions = RecordingActions()

    /**
     * The shown page's planet-size slider (Planeta de la página N); the other page keeps its
     * designed size. (With both at the maximum, page 2's own rings reach into page 1.)
     */
    private var planetSize by mutableFloatStateOf(1f)

    /** The home screen on ring page [page] (0 or 1). */
    private fun showHome(page: Int) {
        compose.setContent {
            val model = remember(planetSize) {
                Fixtures.model(settings = HomeSettings(planetSize = mapOf(page to planetSize)))
            }
            val ui = remember { HomeUiState() }
            pagerState = rememberPagerState(pageCount = { HomePages.pageCount(model.layout, ui) })
            scope = rememberCoroutineScope()
            HomeScreenContent(
                model = model,
                ui = ui,
                pagerState = pagerState,
                actions = actions,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Fixtures.Wallpaper)
                    .padding(top = StatusBar, bottom = GestureBar),
            )
        }
        compose.waitForIdle()
        if (page != 0) {
            compose.runOnUiThread { scope.launch { pagerState.scrollToPage(page) } }
            compose.waitForIdle()
        }
    }

    private fun appsOn(page: Int): List<AppEntry> = if (page == 0) Fixtures.ringA else Fixtures.ringB

    /**
     * Page [page]'s ring as laid out on screen with no rotation: the ring's centre comes from where
     * the front and back apps are drawn, its size and the planet's from RingGeometry.
     */
    private fun ringOnScreen(page: Int, planetSize: Float): RingGeometry {
        val spec = HomePages.rings[page]
        val config = spec.config.copy(planetScale = spec.config.planetScale * planetSize)
        val apps = appsOn(page)
        val density = resources.displayMetrics.density
        val iconMaxPx = config.iconSize.value * config.frontScale * density
        val labelPx = with(compose.density) { (LabelGap + LabelLineHeight.toDp()).toPx() } // as OrbitRing measures it
        // The front app is drawn at full size, the back one scaled about its icon's centre.
        val front = bounds(apps[0])
        val back = bounds(apps[apps.size / 2])
        val frontY = front.top + iconMaxPx / 2f
        val backY = back.top + config.backScale / config.frontScale * iconMaxPx / 2f
        val centre = Offset(front.center.x, (frontY + backY) / 2f)
        val width = compose.onRoot().fetchSemanticsNode().size.width.toFloat()
        // Sizes don't depend on the area's height while the ring and planet fit in it, as they do here.
        val fitted = RingGeometry.fit(width, 4f * width, apps.size, config, iconMaxPx, labelPx)
        assertEquals("page ${page + 1}: ring height on screen", fitted.ry, (frontY - backY) / 2f, 1.5f)
        assertEquals("page ${page + 1}: ring centred", width / 2f, centre.x, 1f)
        return RingGeometry(
            center = centre,
            rx = fitted.rx,
            ry = fitted.ry,
            count = apps.size,
            iconMaxPx = iconMaxPx,
            labelPx = labelPx,
            planetSizePx = fitted.planetSizePx,
            planetHitRadiusPx = fitted.planetHitRadiusPx,
            config = config,
        )
    }

    private fun bounds(app: AppEntry): Rect = compose.onNodeWithContentDescription(app.label).fetchSemanticsNode().boundsInRoot

    /** The planet image the screen draws for page [page]. */
    private fun planetImage(page: Int): Bitmap {
        val name = HomePages.rings[page].config.planetDrawable
        return PlanetImageCache.Shared.get(resources, planetResId(resources, context.packageName, name))!!.asAndroidBitmap()
    }

    /**
     * What [assertDrawnInDepthOrder] saw of the apps on the far half of the ring: how many icon
     * samples the sphere hides, and per app, how many show it over the planet image's own opaque
     * art outside the sphere (where the art's colour is clearly not the app's).
     */
    private class Depths(val hiddenBySphere: Int, val shownOverArt: Map<String, Int>)

    /** Takes the shot, saves it, and checks the depth order of every app. */
    private fun shoot(name: String, page: Int, geo: RingGeometry, position: Float = 0f): Depths {
        val shot = compose.onRoot().captureToImage().asAndroidBitmap()
        shot.saveAs(name)
        return assertDrawnInDepthOrder(name, shot, geo, appsOn(page), position, planetImage(page))
    }

    /**
     * Samples each app's icon (its plain coloured part, not its text or badge) where no app drawn
     * above it covers it. Apps on the near half of the ring must show their own colour. Apps on
     * the far half must show the planet image's own pixels inside the sphere, and their own colour
     * (at their own opacity, over whatever is under them) outside it. A few pixels either side of
     * the sphere's edge, where it is antialiased, are left out.
     */
    private fun assertDrawnInDepthOrder(name: String, shot: Bitmap, geo: RingGeometry, apps: List<AppEntry>, position: Float, planet: Bitmap): Depths {
        var hiddenBySphere = 0
        val shownOverArt = mutableMapOf<String, Int>()
        val transforms = apps.indices.map { geo.transform(it, position) }
        fun coveredByAnAppAbove(p: Offset, depth: Float) = transforms.any { o ->
            val s = geo.iconPx(o)
            val label = if (geo.labelAlpha(o.depth) > 0f) geo.labelPx * o.scale / geo.config.frontScale else 0f
            o.depth > depth && abs(p.x - o.x) <= 0.725f * s && p.y >= o.y - s / 2f && p.y <= o.y + s / 2f + label
        }
        val grid = listOf(0.2f, 0.35f, 0.5f, 0.65f, 0.8f)
        for ((index, app) in apps.withIndex()) {
            val t = transforms[index]
            val size = geo.iconPx(t)
            val icon = app.icon.asAndroidBitmap()
            val base = icon.getPixel(icon.width / 2, (icon.height * 0.2f).toInt())
            for (v in grid) for (u in grid) {
                if (u > 0.7f && v < 0.3f) continue // where a badge goes
                if (!icon.isPlain(u, v, base)) continue
                val p = Offset(t.x + (u - 0.5f) * size, t.y + (v - 0.5f) * size)
                if (coveredByAnAppAbove(p, t.depth)) continue
                val onScreen = shot.average(p, radius = 2)
                val fromCentre = (p - geo.center).getDistance()
                if (!RingGeometry.isBehindPlanet(t.depth)) {
                    // The near half, down to the two apps at the very sides, is opaque over the whole planet.
                    assertClose("$name: ${app.label} (depth ${t.depth}) is drawn over the planet at ($u, $v)", base, onScreen, tolerance = 20)
                } else if (fromCentre < geo.planetHitRadiusPx - SphereEdgePx) {
                    val art = planet.averageAt(p, geo)
                    if (android.graphics.Color.alpha(art) < 255) continue // the sphere's own antialiased limb
                    // Within 2 px, for the rounding of where the planet is placed (its cloud edges are sharp).
                    val shifts = (-2..2).flatMap { dx -> (-2..2).map { dy -> Offset(dx.toFloat(), dy.toFloat()) } }
                    assertTrue(
                        "$name: ${app.label} is hidden by the sphere at ($u, $v): expected ${Integer.toHexString(art)}, was ${Integer.toHexString(onScreen)}",
                        shifts.any { isClose(planet.averageAt(p + it, geo), onScreen, tolerance = 30) },
                    )
                    hiddenBySphere++
                } else if (fromCentre > geo.planetHitRadiusPx + SphereEdgePx) {
                    // Drawn over the planet's art (or the sky): what is under it shows through only as much as it fades.
                    val seeThrough = ((1f - t.alpha) * 255).roundToInt()
                    assertClose("$name: ${app.label} (depth ${t.depth}) shows over the art at ($u, $v)", base, onScreen, tolerance = seeThrough + 12)
                    val art = planet.averageAt(p, geo)
                    if (android.graphics.Color.alpha(art) == 255 && !isClose(art, base, tolerance = seeThrough + 40)) {
                        shownOverArt.merge(app.label, 1, Int::plus)
                    }
                }
            }
        }
        return Depths(hiddenBySphere, shownOverArt)
    }

    /** The planet image's colour where the screen shows [p], averaged like [average]. */
    private fun Bitmap.averageAt(p: Offset, geo: RingGeometry): Int {
        val drawn = geo.planetSizePx.roundToInt()
        val left = (geo.center.x - drawn / 2f).roundToInt()
        val top = (geo.center.y - drawn / 2f).roundToInt()
        val scale = width.toFloat() / drawn
        return average(Offset((p.x - left) * scale, (p.y - top) * scale), radius = (2 * scale).roundToInt().coerceAtLeast(1))
    }

    /** True if the icon around ([u], [v]) (fractions of its size) is all [base]: inside its shape, away from its text. */
    private fun Bitmap.isPlain(u: Float, v: Float, base: Int): Boolean {
        val x = (u * width).toInt()
        val y = (v * height).toInt()
        for (dy in -6..6) for (dx in -6..6) if (getPixel(x + dx, y + dy) != base) return false
        return true
    }

    /** Checks that every app on page [page]'s ring, label included, is inside the screen's width. */
    private fun assertRingFitsTheScreen(page: Int) {
        val width = compose.onRoot().fetchSemanticsNode().size.width
        for (app in appsOn(page)) {
            val b = bounds(app)
            assertTrue("${app.label}: $b", b.left >= 0f && b.right <= width)
        }
    }

    /** The planet image's opaque part (the sphere with its rings, moons and clouds) as drawn on screen. */
    private fun artOnScreen(page: Int, geo: RingGeometry): Rect {
        val planet = planetImage(page)
        val pixels = IntArray(planet.width * planet.height)
        planet.getPixels(pixels, 0, planet.width, 0, 0, planet.width, planet.height)
        var l = planet.width
        var t = planet.height
        var r = 0
        var b = 0
        for (y in 0 until planet.height) for (x in 0 until planet.width) {
            if (pixels[y * planet.width + x] ushr 24 > 32) {
                l = min(l, x)
                r = max(r, x)
                t = min(t, y)
                b = max(b, y)
            }
        }
        val drawn = geo.planetSizePx
        val scale = drawn / planet.width
        val left = geo.center.x - drawn / 2f
        val top = geo.center.y - drawn / 2f
        return Rect(left + l * scale, top + t * scale, left + (r + 1) * scale, top + (b + 1) * scale)
    }

    private fun sliderShots(page: Int) {
        showHome(page)
        for (size in listOf(HomeSettings.PLANET_MIN, 1f, HomeSettings.PLANET_MAX)) {
            compose.runOnUiThread { planetSize = size }
            compose.waitForIdle()
            val geo = ringOnScreen(page, size)
            val depths = shoot("planetart_p${page + 1}_slider${(size * 100).roundToInt().toString().padStart(3, '0')}", page, geo)
            if (size >= 1f) assertTrue("page ${page + 1} at $size: the back app tucks behind the sphere", depths.hiddenBySphere > 0)
            if (size == 1f) {
                // The back apps that used to be hidden by what sticks out past the sphere show over it.
                for (label in ShownOverArt.getValue(page)) {
                    assertTrue("page ${page + 1}: $label shows over the planet's art ${depths.shownOverArt}", (depths.shownOverArt[label] ?: 0) > 0)
                }
            }
            assertRingFitsTheScreen(page)
            if (size == 1f) {
                // At the designed size, the whole planet (with its own rings and moons on page 2) is on screen.
                val art = artOnScreen(page, geo)
                val width = compose.onRoot().fetchSemanticsNode().size.width
                assertTrue("page ${page + 1}: $art", art.left >= 0f && art.right <= width && art.top >= 0f)
            }
        }
    }

    @Test
    fun page1_atEachPlanetSize() = sliderShots(page = 0)

    @Test
    fun page2_atEachPlanetSize() = sliderShots(page = 1)

    /**
     * Spun a quarter of an app on, with the finger still down: the app that was at the back now
     * sits on the sphere's top edge, its lower part behind the planet.
     */
    private fun spunShot(page: Int) {
        showHome(page)
        val geo = ringOnScreen(page, 1f)
        val front = bounds(appsOn(page)[0]).center
        val quarterSlot = 0.25f / geo.slotsPerPx
        compose.onRoot().performTouchInput {
            down(front)
            moveBy(Offset(-quarterSlot, 0f))
        }
        compose.waitForIdle()
        val depths = shoot("planetart_p${page + 1}_spun", page, geo, position = 0.25f)
        compose.onRoot().performTouchInput { up() }
        assertTrue("page ${page + 1} spun: an app tucks behind the sphere", depths.hiddenBySphere > 0)
        // The planet's hit area matches the sphere drawn: that app's icon straddles its edge.
        val back = geo.transform(appsOn(page).size / 2, position = 0.25f)
        assertEquals(geo.planetHitRadiusPx, (Offset(back.x, back.y) - geo.center).getDistance(), geo.iconPx(back) / 2f)
    }

    @Test
    fun page1_spunSoABackAppSitsOnTheSpheresTopEdge() = spunShot(page = 0)

    @Test
    fun page2_spunSoABackAppSitsOnTheSpheresTopEdge() = spunShot(page = 1)

    /**
     * Page 2 at rest: the app at the back right (B5) is drawn over the planet's own solid rings, as
     * the app ring runs inside them, so a tap on it there opens it. The app at the very back (B7)
     * passes behind the sphere: a tap on it there doesn't reach it, one on its top above the
     * sphere does. The app at the right side (B4) is drawn over everything, and opens over the rings too.
     */
    @Test
    fun page2_backAppsShowAndOpenOverThePlanetsRings_butNotThroughItsSphere() {
        val page = 1
        showHome(page)
        val geo = ringOnScreen(page, 1f)
        val planet = planetImage(page)
        val apps = appsOn(page)
        val shot = compose.onRoot().captureToImage().asAndroidBitmap()
        fun onArt(p: Offset) = android.graphics.Color.alpha(planet.averageAt(p, geo)) == 255
        fun fromCentre(p: Offset) = (p - geo.center).getDistance()

        /** Points on app [label]'s icon (where other apps may be drawn over it), nearest its centre first. */
        fun pointsOn(label: String): List<Offset> {
            val icon = geo.iconBounds(geo.transform(apps.indexOfFirst { it.label == label }, 0f))
            return (0..40).flatMap { i -> (0..40).map { j -> Offset(icon.left + icon.width * i / 40f, icon.top + icon.height * j / 40f) } }
                .sortedBy { (it - icon.center).getDistance() }
        }
        fun index(label: String) = apps.indexOfFirst { it.label == label }

        // B5 is over the rings for the most part, outside the sphere, and opens there.
        assertTrue(RingGeometry.isBehindPlanet(geo.depth(index("B5"), 0f)))
        val b5 = pointsOn("B5").filter { geo.hitTest(it, 0f) == index("B5") }
        val b5OnRings = b5.filter { fromCentre(it) > geo.planetHitRadiusPx + SphereEdgePx && onArt(it) }
        assertTrue("B5 is mostly over the rings: ${b5OnRings.size} of ${b5.size} points", b5OnRings.size > b5.size / 2)
        // It shows there: its icon's colour, not the rings'.
        val b5Colour = apps[index("B5")].icon.asAndroidBitmap().let { it.getPixel(it.width / 2, it.height / 5) }
        assertTrue(b5OnRings.count { isClose(b5Colour, shot.average(it, radius = 1), tolerance = 40) } > b5OnRings.size / 2)
        compose.onRoot().performTouchInput { click(b5OnRings.first()) }
        compose.waitForIdle()
        assertEquals(listOf("B5"), actions.launched)

        // B7, at the very back, straddles the sphere's top edge: hidden below it, showing above it.
        val b7 = pointsOn("B7")
        val behindSphere = b7.first { fromCentre(it) < geo.planetHitRadiusPx - SphereEdgePx }
        assertEquals(-1, geo.hitTest(behindSphere, 0f))
        compose.onRoot().performTouchInput { click(behindSphere) }
        compose.waitForIdle()
        assertEquals(listOf("B5"), actions.launched)
        val aboveSphere = b7.first { fromCentre(it) > geo.planetHitRadiusPx + SphereEdgePx && geo.hitTest(it, 0f) == index("B7") }
        compose.onRoot().performTouchInput { click(aboveSphere) }
        compose.waitForIdle()
        assertEquals(listOf("B5", "B7"), actions.launched)

        // B4, at the right side, is drawn over the rings, so it opens where it is over them too.
        assertEquals(0f, geo.depth(index("B4"), 0f), 1e-6f)
        val b4OnRings = pointsOn("B4").first { onArt(it) && geo.hitTest(it, 0f) == index("B4") }
        compose.onRoot().performTouchInput { click(b4OnRings) }
        compose.waitForIdle()
        assertEquals(listOf("B5", "B7", "B4"), actions.launched)
    }

    /**
     * A QHD+ screen (1440 x 3120, as the S26+ at its highest resolution) for sharpness: the planet
     * image is decoded at least as large as it is drawn, so it is only ever scaled down.
     */
    private fun qhdShot(page: Int) {
        showHome(page)
        val geo = ringOnScreen(page, 1f)
        assertTrue(resources.displayMetrics.widthPixels >= 1438)
        val planet = planetImage(page)
        val largest = resources.displayMetrics.widthPixels * HomePages.rings[page].config.planetScale * HomeSettings.PLANET_MAX
        assertTrue("decoded ${planet.width} px, drawn up to $largest px", planet.width >= largest && planet.width < 2000)
        assertTrue(shoot("planetart_qhd_p${page + 1}", page, geo).hiddenBySphere > 0)
        // The planet at the screen's own pixels, to judge its sharpness.
        val shot = compose.onRoot().captureToImage().asAndroidBitmap()
        val half = (geo.planetSizePx / 2f).roundToInt()
        val left = (geo.center.x - half).roundToInt().coerceAtLeast(0)
        val top = (geo.center.y - half).roundToInt().coerceAtLeast(0)
        Bitmap.createBitmap(shot, left, top, min(2 * half, shot.width - left), min(2 * half, shot.height - top))
            .saveAs("planetart_qhd_p${page + 1}_crop")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-560dpi")
    fun page1_onAQhdScreen() = qhdShot(page = 0)

    @Test
    @Config(qualifiers = "w411dp-h891dp-560dpi")
    fun page2_onAQhdScreen() = qhdShot(page = 1)

    /** The sphere radius each page is configured with matches its image: opaque inside, open sky just outside. */
    @Test
    fun eachPagesSphereRadius_matchesItsImage() {
        for (spec in HomePages.rings) {
            val name = spec.config.planetDrawable
            val image = decodeBitmapResource(resources, planetResId(resources, context.packageName, name))!!.asAndroidBitmap()
            val c = image.width / 2f
            val r = spec.config.planetSphereRadius * image.width
            fun alphaAt(radius: Float, degrees: Int): Int {
                val a = Math.toRadians(degrees.toDouble())
                return image.getPixel((c + radius * cos(a)).toInt(), (c + radius * sin(a)).toInt()) ushr 24
            }
            val around = 0 until 360 step 5
            assertTrue("$name: sphere opaque at 0.9 r", around.all { alphaAt(0.9f * r, it) == 255 })
            val clear = around.count { alphaAt(1.1f * r, it) < 16 }
            assertTrue("$name: only $clear of 72 directions clear at 1.1 r", clear >= 7)
        }
    }

    private fun isClose(expected: Int, actual: Int, tolerance: Int): Boolean {
        val channels = listOf<(Int) -> Int>(android.graphics.Color::red, android.graphics.Color::green, android.graphics.Color::blue)
        return channels.all { abs(it(expected) - it(actual)) <= tolerance }
    }

    private fun assertClose(message: String, expected: Int, actual: Int, tolerance: Int) {
        assertTrue("$message: expected ${Integer.toHexString(expected)}, was ${Integer.toHexString(actual)}", isClose(expected, actual, tolerance))
    }

    /** The average colour (and opacity) of the square of side 2 * [radius] + 1 around [p]. */
    private fun Bitmap.average(p: Offset, radius: Int): Int {
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        var n = 0
        val cx = p.x.roundToInt()
        val cy = p.y.roundToInt()
        for (y in cy - radius..cy + radius) for (x in cx - radius..cx + radius) {
            if (x !in 0 until width || y !in 0 until height) continue
            val c = getPixel(x, y)
            a += android.graphics.Color.alpha(c)
            r += android.graphics.Color.red(c)
            g += android.graphics.Color.green(c)
            b += android.graphics.Color.blue(c)
            n++
        }
        // Off the bitmap (beyond the planet image's edge) is transparent.
        return if (n == 0) android.graphics.Color.TRANSPARENT else android.graphics.Color.argb(a / n, r / n, g / n, b / n)
    }

    private companion object {
        val StatusBar = 39.dp
        val GestureBar = 17.dp

        /** How far either side of the sphere's edge the depth checks leave out (its antialiasing, the samples' size). */
        const val SphereEdgePx = 4f

        /**
         * Per page, back apps at rest that are partly over the planet's own art outside its sphere:
         * page 1's clouds and bumps on the sphere's top edge, page 2's rings at the back right.
         */
        val ShownOverArt = mapOf(0 to listOf("A5", "A6"), 1 to listOf("B5", "B6"))
    }
}
