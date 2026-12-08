package com.homebase.launcher.ui.ring

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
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

    /** Where the planet image hides the apps behind it from taps: where it is drawn opaque. */
    @Test
    fun covers_mapsTheScreenToTheImageAsDrawn() {
        // A 100 px image with a solid 20 px square at (10, 10), drawn 200 px wide around (500, 500):
        // the square is on screen from 420 to 460.
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        for (y in 10 until 30) for (x in 10 until 30) bitmap.setPixel(x, y, android.graphics.Color.RED)
        for (x in 50 until 60) bitmap.setPixel(x, 50, android.graphics.Color.argb(100, 255, 255, 255)) // see-through
        val image = bitmap.asImageBitmap()
        val center = androidx.compose.ui.geometry.Offset(500f, 500f)
        fun covers(x: Float, y: Float) = image.covers(androidx.compose.ui.geometry.Offset(x, y), center, sizePx = 200f)

        assertTrue(covers(440f, 440f))
        assertTrue(covers(420.5f, 459.5f))
        assertFalse(covers(419f, 440f))
        assertFalse(covers(461f, 440f))
        assertFalse(covers(500f, 500f)) // transparent
        assertFalse(covers(510f, 501f)) // mostly see-through
        assertFalse(covers(300f, 300f)) // off the image
        assertFalse(covers(700f, 440f))
    }

    /** Page 2's planet hides what is behind its own rings, not only its sphere; the sky around it doesn't. */
    @Test
    fun covers_page2sOwnRings() {
        val image = PlanetImageCache().get(resources, id("planet_2"))!!
        val size = 1000f
        val center = androidx.compose.ui.geometry.Offset(500f, 500f)
        fun covers(x: Float, y: Float) = image.covers(androidx.compose.ui.geometry.Offset(x, y), center, size)
        assertTrue("sphere", covers(500f, 500f))
        // At 0.9 of the width, far right of the sphere (radius 0.2365): the rings' solid bands, and
        // the open gap between two of them.
        assertTrue("rings", covers(900f, 425f))
        assertFalse("gap between the rings", covers(900f, 495f))
        assertFalse("sky above the planet", covers(500f, 100f))
        assertFalse("corner", covers(5f, 995f))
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
