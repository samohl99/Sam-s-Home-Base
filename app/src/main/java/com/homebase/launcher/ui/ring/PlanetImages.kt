package com.homebase.launcher.ui.ring

import android.annotation.SuppressLint
import android.content.res.Resources
import android.graphics.drawable.BitmapDrawable
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.res.ResourcesCompat
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The planet images, decoded once per process and kept. Each is a 1024 px PNG (4 MB once
 * decoded) that takes 10-30 ms to decode, so the home screen starts [preload] on background
 * threads before its first frame (see HomePages.preloadPlanets). The first frame then finds them
 * ready, or waits only for the rest of a decode already under way; a decode is never done twice.
 * A recreated home screen (after a dark mode switch, say) reuses them.
 *
 * Without a preload, [get] decodes on the calling thread, as painterResource would, so the planet
 * is always drawn in the first frame it is composed in: there is never a placeholder flash.
 */
class PlanetImageCache(
    private val decode: (Resources, Int) -> ImageBitmap? = ::decodeBitmapResource,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val entries = ConcurrentHashMap<Int, Lazy<ImageBitmap?>>()

    private fun entry(resources: Resources, resId: Int): Lazy<ImageBitmap?> =
        entries.computeIfAbsent(resId) { lazy(LazyThreadSafetyMode.SYNCHRONIZED) { decode(resources, resId) } }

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
    fun isDecoded(resId: Int): Boolean = entries[resId]?.isInitialized() == true

    /** Whether a [preload] or a [get] has asked for [resId]. */
    fun isRequested(resId: Int): Boolean = entries.containsKey(resId)

    /** Forgets every image, as in a new process. */
    @VisibleForTesting
    fun clear() = entries.clear()

    companion object {
        /** The process's planet images, shared by every home screen the process shows. */
        val Shared = PlanetImageCache()
    }
}

/**
 * The id of drawable [name] (res/drawable-nodpi/planet_1.png for "planet_1"), or 0 if there is
 * none. Looked up by name so a page whose image is missing (or renamed) still builds and shows the
 * placeholder sphere; res/raw/keep.xml keeps planet_* through resource shrinking.
 */
@SuppressLint("DiscouragedApi")
fun planetResId(resources: Resources, packageName: String, name: String): Int =
    resources.getIdentifier(name, "drawable", packageName)

/**
 * Decodes like painterResource (ImageBitmap.imageResource): through the framework's drawable
 * loader, so the bitmap and its density are the same. Null for drawables that aren't bitmaps.
 */
internal fun decodeBitmapResource(resources: Resources, resId: Int): ImageBitmap? {
    val bitmap = (ResourcesCompat.getDrawable(resources, resId, null) as? BitmapDrawable)?.bitmap ?: return null
    // Starts the upload to the GPU now, off the first frame's critical path.
    bitmap.prepareToDraw()
    return bitmap.asImageBitmap()
}
