package com.homebase.launcher.ui.drawer

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.util.Log
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.net.toUri
import java.util.function.Consumer
import kotlin.math.ceil
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Whether the system draws cross-window blur now (Android 12+; off on some GPUs, in power
 * saving and with "reduce transparency and blur"). Follows changes while composed.
 */
@Composable
internal fun rememberCrossWindowBlurEnabled(): Boolean {
    val view = LocalView.current
    var enabled by remember { mutableStateOf(false) }
    DisposableEffect(view) {
        val windowManager = view.context.getSystemService(WindowManager::class.java)
        val listener = Consumer<Boolean> { enabled = it }
        // Called right away with the current state, then on every change (main thread).
        val added = windowManager != null && runCatching {
            windowManager.addCrossWindowBlurEnabledListener(view.context.mainExecutor, listener)
        }.isSuccess
        onDispose {
            if (added) runCatching { windowManager.removeCrossWindowBlurEnabledListener(listener) }
        }
    }
    return enabled
}

/**
 * Blurs the wallpaper behind the home screen's window while the Apps screen is open, stronger as
 * [progress] (0..1) grows. The radius changes in a few steps, not every frame: each change is a
 * window relayout. Turned off when this leaves the composition (the Apps screen closed).
 *
 * Uses blur-behind (FLAG_BLUR_BEHIND) because background blur only shows on translucent,
 * floating windows, and the home screen's window is neither.
 */
@Composable
internal fun WindowBlurBehind(progress: () -> Float) {
    val view = LocalView.current
    val window = remember(view) { view.context.findActivity()?.window } ?: return
    val maxRadius = with(LocalDensity.current) { DrawerDimens.MaxBlur.roundToPx() }
    LaunchedEffect(window, maxRadius) {
        snapshotFlow { blurStep(progress()) }
            .distinctUntilChanged()
            .collect { step -> window.setBlurBehind(maxRadius * step / BLUR_STEPS) }
    }
    DisposableEffect(window) {
        onDispose { window.setBlurBehind(0) }
    }
}

/** 0 when closed, then 1..[BLUR_STEPS] as the screen opens. */
internal fun blurStep(progress: Float): Int =
    if (progress <= 0f) 0 else ceil(progress.coerceAtMost(1f) * BLUR_STEPS).toInt().coerceIn(1, BLUR_STEPS)

private const val BLUR_STEPS = 4

private fun Window.setBlurBehind(radius: Int) {
    val current = attributes
    val flags = if (radius > 0) {
        current.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
    } else {
        current.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
    }
    if (flags == current.flags && current.blurBehindRadius == radius) return
    attributes = WindowManager.LayoutParams().apply {
        copyFrom(current)
        this.flags = flags
        blurBehindRadius = radius
    }
}

/**
 * While [active], the window doesn't pan for the keyboard: the search bar moves above it by
 * itself (it pads for the IME insets), so the blurred background and pages stay put.
 */
@Composable
internal fun KeyboardDoesNotPan(active: Boolean) {
    val view = LocalView.current
    val window = remember(view) { view.context.findActivity()?.window } ?: return
    DisposableEffect(window, active) {
        if (!active) return@DisposableEffect onDispose {}
        val previous = window.attributes.softInputMode
        window.setSoftInputMode(
            (previous and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
        )
        onDispose { window.setSoftInputMode(previous) }
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Intents the Apps screen starts. */
object DrawerIntents {
    private const val TAG = "DrawerIntents"
    private const val PLAY_STORE = "com.android.vending"

    /** The system's speech recogniser, returning one best match. */
    fun voiceSearch(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)

    /** Whether something can answer [voiceSearch] (visible thanks to the manifest's <queries>). */
    fun canSearchByVoice(context: Context): Boolean =
        context.packageManager.queryIntentActivities(voiceSearch(), 0).isNotEmpty()

    /** The recognised text of a [voiceSearch] result, if any. */
    fun voiceResult(data: Intent?): String? =
        data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    /** Play Store's search for [query]; the web version when the Play Store app is missing. */
    fun searchStore(context: Context, query: String) {
        val q = Uri.encode(query.trim())
        val app = Intent(Intent.ACTION_VIEW, "market://search?q=$q&c=apps".toUri()).setPackage(PLAY_STORE)
        val web = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/search?q=$q&c=apps".toUri())
        if (!start(context, app)) start(context, web)
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Nothing handles $intent", e)
        false
    }
}
