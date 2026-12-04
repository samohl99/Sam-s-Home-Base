package com.homebase.launcher.ui

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.RingPageUi
import com.homebase.launcher.data.AppEntry
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Drives the real pager + rings with fake apps on a Galaxy S26+-sized screen (384 x 832 dp),
 * checks the gesture rules, and writes screenshots to app/build/screenshots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")
class HomePagerTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var pagerState: PagerState
    private lateinit var scope: CoroutineScope
    private val clicked = mutableListOf<String>()
    private val longClicked = mutableListOf<String>()
    private val fronts = mutableMapOf<Int, String>()

    private fun showHome() {
        val pages = HomePages.rings.map { spec ->
            val prefix = if (spec.id == 0) "A" else "B"
            RingPageUi(spec, fakeApps(prefix, spec.maxApps), frontKey = null)
        }
        compose.setContent {
            pagerState = rememberPagerState(pageCount = { HomePages.PAGE_COUNT })
            scope = rememberCoroutineScope()
            Column(Modifier.fillMaxSize().background(SunsetWallpaper)) {
                Spacer(Modifier.height(39.dp)) // status bar
                HomePager(
                    pages = pages,
                    pagerState = pagerState,
                    onAppClick = { app, _ -> clicked += app.label },
                    onAppLongClick = { _, app, _ -> longClicked += app.label },
                    onFrontChanged = { page, app -> fronts[page.spec.id] = app.label },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                Spacer(Modifier.height(17.dp)) // gesture bar
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun screenshots() {
        showHome()
        compose.onRoot().saveAs("1_page1_ring")
        compose.onNodeWithContentDescription("A1").performTouchInput { swipeLeft(centerX, centerX - 140f, durationMillis = 250) }
        compose.waitForIdle()
        compose.onRoot().saveAs("2_page1_after_spin")
        compose.runOnUiThread { scope.launch { pagerState.scrollToPage(1) } }
        compose.waitForIdle()
        compose.onRoot().saveAs("3_page2_ring")
    }

    @Test
    fun horizontalDragOnRing_spinsRing_notPages() {
        showHome()
        compose.onNodeWithContentDescription("A1").performTouchInput { swipeLeft(centerX, centerX - 400f, durationMillis = 200) }
        compose.waitForIdle()
        assertEquals(0, pagerState.currentPage)
        assertNotEquals("A1", fronts[0])
    }

    @Test
    fun horizontalSwipeOffRing_changesPage_notRing() {
        showHome()
        // Starts in the widget slot above the ring.
        compose.onRoot().performTouchInput {
            val y = (39 + 16 + 52).dp.toPx()
            swipe(Offset(width * 0.85f, y), Offset(width * 0.1f, y), durationMillis = 200)
        }
        compose.waitForIdle()
        assertEquals(1, pagerState.currentPage)
        assertNull(fronts[0])
    }

    @Test
    fun verticalSwipeOnRing_doesNotSpin() {
        showHome()
        compose.onNodeWithContentDescription("A1").performTouchInput { swipeUp(centerY, centerY - 300f, durationMillis = 200) }
        compose.waitForIdle()
        assertNull(fronts[0])
        assertEquals(0, pagerState.currentPage)
    }

    @Test
    fun tapLaunches_longPressOpensMenu() {
        showHome()
        compose.onNodeWithContentDescription("A1").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(listOf("A1"), clicked)
        compose.onNodeWithContentDescription("A1").performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertEquals(listOf("A1"), longClicked)
        assertEquals(listOf("A1"), clicked) // the long press didn't also launch
    }

    private fun SemanticsNodeInteraction.saveAs(name: String) {
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmap = captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun fakeApps(prefix: String, count: Int): List<AppEntry> = (0 until count).map { i ->
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.HSVToColor(floatArrayOf(i * 360f / count, 0.55f, 0.95f))
        canvas.drawRoundRect(RectF(4f, 4f, size - 4f, size - 4f), 64f, 64f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = 72f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("$prefix${i + 1}", size / 2f, size / 2f + 26f, paint)
        AppEntry(
            key = "$prefix$i",
            component = ComponentName("test.$prefix$i", "test.$prefix$i.Main"),
            user = Process.myUserHandle(),
            label = "$prefix${i + 1}",
            icon = bitmap.asImageBitmap(),
        )
    }

    private companion object {
        val SunsetWallpaper = Brush.verticalGradient(
            0f to Color(0xFF3B4A63),
            0.45f to Color(0xFF8A7F78),
            0.5f to Color(0xFFE0A15A),
            0.55f to Color(0xFF4F5560),
            1f to Color(0xFF1F1E1A),
        )
    }
}
