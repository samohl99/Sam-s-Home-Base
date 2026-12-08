package com.homebase.launcher.ui.ring

import android.annotation.SuppressLint
import android.content.res.Resources
import android.graphics.ImageDecoder
import android.util.TypedValue
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.homebase.launcher.HomePages
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The planet images, decoded once per process and kept. Each is a 2000 px WebP, decoded no larger
 * than [maxSizePx] (for [Shared]: the largest its page can draw it on this screen, see
 * HomePages.planetDecodeSizePx). On a FHD+ screen that is about 1210 and 1440 px, 6 and 8 MB,
 * instead of 16 MB each at full size. The home screen starts [preload] on background threads
 * before its first frame (see HomePages.preloadPlanets). The first frame then finds them ready, or
 * waits only for the rest of a decode already under way; a decode is never done twice. A recreated
 * home screen (after a dark mode switch, say) reuses them. Only a new screen size (another screen
 * resolution in the system settings) decodes an image again, at the size that screen needs.
 *
 * Without a preload, [get] decodes on the calling thread, as painterResource would, so the planet
 * is always drawn in the first frame it is composed in: there is never a placeholder flash.
 */
class PlanetImageCache(
    private val decode: (Resources, Int, Int) -> ImageBitmap? = ::decodeBitmapResource,
    /** The largest size in px to decode image resId at, for the screen of these resources. */
    private val maxSizePx: (Resources, Int) -> Int = { _, _ -> Int.MAX_VALUE },
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private class Entry(val sizePx: Int, val image: Lazy<ImageBitmap?>)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val entries = ConcurrentHashMap<Int, Entry>()

    private fun entry(resources: Resources, resId: Int): Lazy<ImageBitmap?> {
        val size = maxSizePx(resources, resId)
        return entries.compute(resId) { _, old ->
            old?.takeIf { it.sizePx == size }
                ?: Entry(size, lazy(LazyThreadSafetyMode.SYNCHRONIZED) { decode(resources, resId, size) })
        }!!.image
    }

    /**
     * Image [resId], or null if it isn't a bitmap (an XML drawable, say). Decodes it on this thread
     * unless it is already decoded; if a [preload] is decoding it, waits for that instead.
     */
    fun get(resources: Resources, resId: Int): ImageBitmap? = entry(resources, resId).value

    /** Starts decoding the drawables named [names] on background threads; the job ends when all are done. */
    fun preload(resources: Resources, packageName: String, names: List<String>): Job {
        val pending = names
            .map { planetResId(resources, packageName, it) }
            .filter { it != 0 }
            .distinct()
            .map { entry(resources, it) }
            .filterNot { it.isInitialized() }
        return scope.launch {
            for (image in pending) {
                launch {
                    // A failure here is left for the home screen's own decode, which fails the
                    // same way it would without the preload.
                    try {
                        image.value
                    } catch (ignored: Exception) {
                    }
                }
            }
        }
    }

    /** Whether [resId] has been decoded (or found not to be a bitmap). */
    fun isDecoded(resId: Int): Boolean = entries[resId]?.image?.isInitialized() == true

    /** Whether a [preload] or a [get] has asked for [resId]. */
    fun isRequested(resId: Int): Boolean = entries.containsKey(resId)

    /** Forgets every image, as in a new process. */
    @VisibleForTesting
    fun clear() = entries.clear()

    companion object {
        /** The process's planet images, shared by every home screen the process shows. */
        val Shared = PlanetImageCache(maxSizePx = HomePages::planetDecodeSizePx)
    }
}

/**
 * The id of drawable [name] (res/drawable-nodpi/planet_1.webp for "planet_1"), or 0 if there is
 * none. Looked up by name so a page whose image is missing (or renamed) still builds and shows the
 * placeholder sphere; res/raw/keep.xml keeps planet_* through resource shrinking.
 */
@SuppressLint("DiscouragedApi")
fun planetResId(resources: Resources, packageName: String, name: String): Int =
    resources.getIdentifier(name, "drawable", packageName)

/**
 * Decodes bitmap resource [resId] (a PNG or WebP) at most [maxSizePx] on its longer side, keeping
 * its aspect ratio, alpha and colour space; a smaller image keeps its own size. A WebP is decoded
 * straight to the smaller size, so the full-size image never sits in memory. Null for drawables
 * that aren't bitmaps (an XML vector put in the image's place, say), which the caller loads the
 * usual way.
 */
internal fun decodeBitmapResource(resources: Resources, resId: Int, maxSizePx: Int = Int.MAX_VALUE): ImageBitmap? {
    val value = TypedValue()
    resources.getValue(resId, value, true)
    val file = value.string?.toString()
    if (file == null || file.endsWith(".xml")) return null
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resources, resId)) { decoder, info, _ ->
        // A plain bitmap, as BitmapFactory gives: prepareToDraw below uploads it to the GPU.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longer = max(info.size.width, info.size.height)
        if (longer > maxSizePx) {
            val scale = maxSizePx.toFloat() / longer
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }
    // Starts the upload to the GPU now, off the first frame's critical path.
    bitmap.prepareToDraw()
    return bitmap.asImageBitmap()
}
