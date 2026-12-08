package com.homebase.launcher.ui.ring

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.MainActivity
import com.homebase.launcher.R
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.testing.saveAs
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The planet images are decoded once per process, off the main thread when the home screen
 * preloads them, and the ring draws them without decoding anything in its first frame.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class PlanetImagesTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val resources = context.resources
    private val planetNames = HomePages.rings.map { it.config.planetDrawable }
    private fun id(name: String) = planetResId(resources, context.packageName, name)

    /** A cache that decodes the real images at the home screen's sizes and records the thread of every decode. */
    private class RecordingCache {
        val decodedOn: MutableList<Thread> = Collections.synchronizedList(mutableListOf())
        val cache = PlanetImageCache(
            decode = { res, id, size ->
                decodedOn += Thread.currentThread()
                decodeBitmapResource(res, id, size)
            },
            maxSizePx = HomePages::planetDecodeSizePx,
        )
    }

    private val mainThread: Thread get() = Looper.getMainLooper().thread

    @Test
    fun aPlanetIsDecodedOnce_andALaterHomeScreenReusesIt() {
        val recording = RecordingCache()
        val planet1 = id("planet_1")

        val first = recording.cache.get(resources, planet1)
        val again = recording.cache.get(resources, planet1) // a recreated home screen, say

        assertNotNull(first)
        // As wide as page 1 can draw it on this 1008 px wide screen, not the image's 2000 px.
        assertEquals(ceil(1008 * HomePages.rings[0].config.planetScale * HomeSettings.PLANET_MAX).toInt(), first!!.width)
        assertEquals(first.width, first.height)
        assertSame(first, again)
        assertEquals(1, recording.decodedOn.size)
    }

    @Test
    fun preload_decodesEveryPlanetOffTheMainThread() {
        val recording = RecordingCache()

        // A page whose image is missing is skipped: it shows the placeholder sphere.
        runBlocking { recording.cache.preload(resources, context.packageName, planetNames + "planet_missing").join() }

        assertEquals(planetNames.size, recording.decodedOn.size)
        assertTrue(recording.decodedOn.none { it === mainThread })
        for (name in planetNames) assertTrue(name, recording.cache.isDecoded(id(name)))

        // The main thread then gets them without decoding again.
        val image = recording.cache.get(resources, id("planet_2"))
        assertEquals(HomePages.planetDecodeSizePx(resources, id("planet_2")), image!!.width)
        assertEquals(planetNames.size, recording.decodedOn.size)

        // Preloading again (a recreated home screen) decodes nothing.
        runBlocking { recording.cache.preload(resources, context.packageName, planetNames).join() }
        assertEquals(planetNames.size, recording.decodedOn.size)
    }

    @Test
    fun aFrameThatNeedsAPlanetMidDecode_waitsForThatDecodeInsteadOfStartingAnother() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val decodes = AtomicInteger()
        val decoded = ImageBitmap(4, 4)
        val cache = PlanetImageCache(decode = { _, _, _ ->
            decodes.incrementAndGet()
            started.countDown()
            release.await(10, TimeUnit.SECONDS)
            decoded
        })

        val preload = cache.preload(resources, context.packageName, listOf("planet_1"))
        assertTrue(started.await(10, TimeUnit.SECONDS))

        // The first frame asks for the planet while the background decode is still running.
        val drawn = AtomicReference<ImageBitmap?>()
        val frame = thread { drawn.set(cache.get(resources, id("planet_1"))) }
        val deadline = System.currentTimeMillis() + 10_000
        while (frame.state != Thread.State.BLOCKED && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertEquals("the frame waits for the decode under way", Thread.State.BLOCKED, frame.state)

        release.countDown()
        frame.join(10_000)
        runBlocking { preload.join() }

        assertSame(decoded, drawn.get())
        assertEquals(1, decodes.get())
    }

    @Test
    fun theRing_drawsThePreloadedPlanet_withoutDecodingInItsFirstFrame() {
        val recording = RecordingCache()
        runBlocking { recording.cache.preload(resources, context.packageName, planetNames).join() }
        val decodesBefore = recording.decodedOn.size

        compose.setContent {
            Planet(HomePages.rings[0].config, Modifier.size(200.dp).background(Color.Black).testTag("planet"), images = recording.cache)
        }
        compose.onNodeWithTag("planet").saveAs("planet_1_preloaded")
        val shot = compose.onNodeWithTag("planet").captureToImage().asAndroidBitmap()

        assertEquals("nothing decoded while composing", decodesBefore, recording.decodedOn.size)
        // The real image is drawn: its sphere in the middle, nothing over the black in its transparent corner.
        val source = recording.cache.get(resources, id("planet_1"))!!.asAndroidBitmap()
        val expected = Bitmap.createScaledBitmap(source, shot.width, shot.height, true)
        assertSimilar(expected.centreAverage(), shot.centreAverage())
        assertEquals(android.graphics.Color.BLACK, shot.getPixel(2, 2))
    }

    @Test
    fun aMissingPlanet_showsThePlaceholderSphere_andDecodesNothing() {
        val recording = RecordingCache()
        val config = HomePages.rings[0].config.copy(planetDrawable = "planet_missing")

        compose.setContent {
            Planet(config, Modifier.size(200.dp).background(Color.Black).testTag("planet"), images = recording.cache)
        }
        compose.onNodeWithTag("planet").saveAs("planet_placeholder")
        val shot = compose.onNodeWithTag("planet").captureToImage().asAndroidBitmap()

        assertTrue(recording.decodedOn.isEmpty())
        assertFalse(recording.cache.isRequested(id("planet_missing")))
        // The shaded purple sphere of page 1's placeholder colours, with nothing drawn in the corner.
        val centre = shot.centreAverage()
        val green = android.graphics.Color.green(centre)
        assertTrue(Integer.toHexString(centre), android.graphics.Color.blue(centre) > green + 60)
        assertTrue(Integer.toHexString(centre), android.graphics.Color.red(centre) > green + 20)
        assertEquals(android.graphics.Color.BLACK, shot.getPixel(2, 2))
    }

    @Test
    fun theHomeScreen_startsDecodingThePlanetsBeforeItsFirstFrame() {
        val shared = PlanetImageCache.Shared
        shared.clear() // as in a new process
        val ids = planetNames.map { id(it) }
        assertTrue(ids.none { it == 0 })

        // onCreate only: nothing is composed or drawn yet.
        Robolectric.buildActivity(MainActivity::class.java).create()

        assertTrue(ids.all { shared.isRequested(it) })
        // The decodes finish in the background while the main thread does nothing with the planets.
        val deadline = System.currentTimeMillis() + 10_000
        while (!ids.all { shared.isDecoded(it) } && System.currentTimeMillis() < deadline) Thread.sleep(5)
        for (id in ids) assertTrue(shared.isDecoded(id))
    }

    @Test
    fun decode_capsTheLongerSide_keepingTheSquareShapeAndTransparency() {
        for (name in planetNames) {
            val image = decodeBitmapResource(resources, id(name), maxSizePx = 500)!!.asAndroidBitmap()

            assertEquals(name, 500, image.width)
            assertEquals(name, 500, image.height)
            assertEquals(name, Bitmap.Config.ARGB_8888, image.config)
            assertTrue(name, image.hasAlpha())
            assertEquals(name, ColorSpace.get(ColorSpace.Named.SRGB), image.colorSpace)
            // Transparent corners around an opaque sphere in the middle.
            assertEquals(name, 0, android.graphics.Color.alpha(image.getPixel(2, 2)))
            assertEquals(name, 0, android.graphics.Color.alpha(image.getPixel(497, 497)))
            assertEquals(name, 255, android.graphics.Color.alpha(image.getPixel(250, 250)))
        }
    }

    @Test
    fun decode_neverScalesUp() {
        for (name in planetNames) {
            val huge = decodeBitmapResource(resources, id(name), maxSizePx = 10_000)!!
            val uncapped = decodeBitmapResource(resources, id(name))!!

            assertEquals(name, 2000, huge.width)
            assertEquals(name, 2000, huge.height)
            assertEquals(name, 2000, uncapped.width)
        }
    }

    @Test
    fun decode_ofADrawableThatIsntABitmap_isNull() {
        assertNull(decodeBitmapResource(resources, R.drawable.ic_drawer_back, maxSizePx = 500))
    }

    @Test
    fun theSharedCache_decodesEachPlanetAsLargeAsItsPageDrawsIt_andNoLarger() {
        assertDecodedAtDrawnSize(screenWidthPx = 1008)
    }

    /** A QHD+ screen (1440 px wide, like the S26+ at its highest resolution) needs larger images, still under 2000 px. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-560dpi")
    fun theSharedCache_onAQhdScreen_decodesLarger_stillUnderTheImageSize() {
        assertDecodedAtDrawnSize(screenWidthPx = resources.displayMetrics.widthPixels)
        assertTrue(resources.displayMetrics.widthPixels >= 1438)
    }

    private fun assertDecodedAtDrawnSize(screenWidthPx: Int) {
        assertEquals(screenWidthPx, resources.displayMetrics.widthPixels)
        val cache = PlanetImageCache(maxSizePx = HomePages::planetDecodeSizePx)
        for (spec in HomePages.rings) {
            val name = spec.config.planetDrawable
            val image = cache.get(resources, id(name))!!
            // The widest the ring draws it: the whole screen width times planetScale, slider at its maximum.
            val largestDrawn = screenWidthPx * spec.config.planetScale * HomeSettings.PLANET_MAX
            assertTrue("$name: ${image.width} px for $largestDrawn px", image.width >= largestDrawn)
            assertTrue("$name: ${image.width} px for $largestDrawn px", image.width < largestDrawn + 2)
            assertTrue(name, image.width < 2000)
            assertEquals(name, image.width, image.height)
        }
    }

    @Test
    fun aNewScreenSize_decodesThePlanetAgainAtThatSize_otherwiseNever() {
        var screenSize = 300
        val sizes = Collections.synchronizedList(mutableListOf<Int>())
        val cache = PlanetImageCache(
            decode = { _, _, size ->
                sizes += size
                ImageBitmap(size, size)
            },
            maxSizePx = { _, _ -> screenSize },
        )
        val planet = id("planet_1")

        val first = cache.get(resources, planet)
        assertSame(first, cache.get(resources, planet))
        screenSize = 400 // another screen resolution, chosen in the system settings
        val second = cache.get(resources, planet)

        assertEquals(listOf(300, 400), sizes)
        assertEquals(400, second!!.width)
        assertSame(second, cache.get(resources, planet))
    }

    /**
     * A ring draws its planet in two layers with its back apps between them: the whole image under
     * them, and over them only the sphere, the image clipped to the circle of planetSphereRadius
     * with an antialiased edge. The placeholder is all sphere.
     */
    @Test
    fun theSphereLayer_isTheImageClippedToItsSphere() {
        val config = HomePages.rings[1].config // the planet whose own rings reach far past its sphere
        val missing = config.copy(planetDrawable = "planet_missing")
        compose.setContent {
            Column {
                for (layer in PlanetLayer.entries) {
                    Box(Modifier.size(160.dp).background(Color.Black).testTag("image $layer")) {
                        Planet(config, Modifier.fillMaxSize(), layer = layer)
                    }
                }
                Row {
                    for (layer in PlanetLayer.entries) {
                        Box(Modifier.size(80.dp).background(Color.Black).testTag("placeholder $layer")) {
                            Planet(missing, Modifier.fillMaxSize(), layer = layer)
                        }
                    }
                }
            }
        }
        fun shot(tag: String) = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val whole = shot("image Whole")
        val sphere = shot("image Sphere")
        compose.onNodeWithTag("image Sphere").saveAs("planet_2_sphere_layer")
        assertSameImage("the backdrop is the whole image", whole, shot("image Backdrop"))

        val c = whole.width / 2f
        val r = config.planetSphereRadius * whole.width
        fun Bitmap.at(radius: Float, degrees: Int): Int {
            val a = Math.toRadians(degrees.toDouble())
            return getPixel((c + radius * cos(a)).toInt(), (c + radius * sin(a)).toInt())
        }
        val around = 0 until 360 step 3
        for (degrees in around) {
            for (inside in listOf(0.5f * r, r - 3f)) assertSimilar(whole.at(inside, degrees), sphere.at(inside, degrees))
            assertEquals("outside the sphere at $degrees", android.graphics.Color.BLACK, sphere.at(r + 3f, degrees))
        }
        // ...where the whole image has its rings.
        assertTrue(around.count { whole.at(r + 3f, it) != android.graphics.Color.BLACK } > 20)

        // On the edge, pixels are partly the image and partly what is under it (black here).
        fun Int.brightness() = android.graphics.Color.red(this) + android.graphics.Color.green(this) + android.graphics.Color.blue(this)
        val edge = (0 until 360).map { whole.at(r, it) to sphere.at(r, it) }.filter { it.first.brightness() >= 150 }
        val partial = edge.count { (w, s) -> s.brightness().toFloat() / w.brightness() in 0.1f..0.9f }
        assertTrue("$partial of ${edge.size} edge pixels antialiased", edge.size > 100 && partial > edge.size / 4)

        // The placeholder is drawn whole by its sphere layer, and not at all by its backdrop.
        assertSameImage("the placeholder's sphere layer is all of it", shot("placeholder Whole"), shot("placeholder Sphere"))
        val backdrop = shot("placeholder Backdrop")
        val pixels = IntArray(backdrop.width * backdrop.height)
        backdrop.getPixels(pixels, 0, backdrop.width, 0, 0, backdrop.width, backdrop.height)
        assertTrue(pixels.all { it == android.graphics.Color.BLACK })
    }

    /** [actual] is [expected], give or take 1 in each channel (where an image is drawn on the screen can change its rounding). */
    private fun assertSameImage(message: String, expected: Bitmap, actual: Bitmap) {
        assertEquals(message, expected.width, actual.width)
        assertEquals(message, expected.height, actual.height)
        val channels = listOf<(Int) -> Int>(android.graphics.Color::alpha, android.graphics.Color::red, android.graphics.Color::green, android.graphics.Color::blue)
        for (y in 0 until expected.height) for (x in 0 until expected.width) {
            val e = expected.getPixel(x, y)
            val a = actual.getPixel(x, y)
            assertTrue("$message at ($x, $y): ${Integer.toHexString(e)} vs ${Integer.toHexString(a)}", channels.all { abs(it(e) - it(a)) <= 1 })
        }
    }

    /** The average colour of the middle 41 x 41 pixels. */
    private fun Bitmap.centreAverage(): Int {
        var r = 0
        var g = 0
        var b = 0
        var n = 0
        for (y in height / 2 - 20..height / 2 + 20) {
            for (x in width / 2 - 20..width / 2 + 20) {
                val c = getPixel(x, y)
                r += android.graphics.Color.red(c)
                g += android.graphics.Color.green(c)
                b += android.graphics.Color.blue(c)
                n++
            }
        }
        return android.graphics.Color.rgb(r / n, g / n, b / n)
    }

    private fun assertSimilar(expected: Int, actual: Int) {
        val channels = listOf<(Int) -> Int>(android.graphics.Color::alpha, android.graphics.Color::red, android.graphics.Color::green, android.graphics.Color::blue)
        for (channel in channels) {
            assertTrue(
                "expected ${Integer.toHexString(expected)}, was ${Integer.toHexString(actual)}",
                abs(channel(expected) - channel(actual)) <= 10,
            )
        }
    }
}
