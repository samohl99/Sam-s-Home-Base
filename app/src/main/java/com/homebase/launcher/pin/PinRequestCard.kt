package com.homebase.launcher.pin

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.util.Log
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.homebase.launcher.R
import com.homebase.launcher.settings.LocalOneUiColors
import com.homebase.launcher.settings.OneUiDimens
import com.homebase.launcher.settings.OneUiTextButton
import com.homebase.launcher.settings.OneUiType
import com.homebase.launcher.ui.components.HomeDimens
import com.homebase.launcher.ui.components.ShortcutIconImage
import com.homebase.launcher.ui.popup.OneUiEaseOut
import com.homebase.launcher.widgets.WidgetPreview
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** What the "Add to Home screen" card shows of the item an app asked to pin. */
@Immutable
internal sealed interface PinPreview {
    val label: String

    /** A shortcut: its icon, badged with its app's ([appIcon]), and its name. */
    data class Shortcut(override val label: String, val icon: ImageBitmap?, val appIcon: ImageBitmap?) : PinPreview

    /**
     * A widget of [spanX] x [spanY] cells, shown at its real size on the home screen ([widthDp] x
     * [heightDp]) scaled down to fit. [info] lays out a live [WidgetPreview.Remote] preview.
     */
    data class Widget(
        override val label: String,
        val appIcon: ImageBitmap?,
        val preview: WidgetPreview,
        val spanX: Int,
        val spanY: Int,
        val widthDp: Float,
        val heightDp: Float,
        val info: AppWidgetProviderInfo?,
    ) : PinPreview
}

/** The widest and tallest a widget preview gets on the card. */
private val PreviewMaxWidth = 280.dp
private val PreviewMaxHeight = 200.dp

/**
 * One UI's "Añadir a pantalla Inicio" card: a rounded card at the bottom of the screen (within
 * thumb reach, like One UI's pop-ups) over a dim, with the item's preview and name, and
 * "Cancelar" / "Añadir". A tap on the dim cancels too.
 */
@Composable
internal fun PinRequestCard(preview: PinPreview, onAdd: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    val title = stringResource(R.string.pin_title)
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(250, easing = OneUiEaseOut)) }
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = appear.value }
            .background(colors.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onCancel)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            Modifier
                .padding(OneUiDimens.CardMargin)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .graphicsLayer { translationY = (1f - appear.value) * 48.dp.toPx() }
                .shadow(8.dp, RoundedCornerShape(OneUiDimens.CardRadius))
                .clip(RoundedCornerShape(OneUiDimens.CardRadius))
                .background(colors.card)
                // Taps on the card don't reach the dim.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .semantics { paneTitle = title }
                .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp),
        ) {
            Text(title, style = OneUiType.dialogTitle, color = colors.text)
            Spacer(Modifier.height(16.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.background)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
            ) {
                when (preview) {
                    is PinPreview.Shortcut -> ShortcutPreview(preview)
                    is PinPreview.Widget -> WidgetPreviewColumn(preview)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                OneUiTextButton(stringResource(R.string.pin_cancel), onCancel, Modifier.weight(1f))
                OneUiTextButton(stringResource(R.string.pin_add), onAdd, Modifier.weight(1f))
            }
        }
    }
}

/** The shortcut as it will look on the home screen: icon over its name. */
@Composable
private fun ShortcutPreview(preview: PinPreview.Shortcut) {
    val colors = LocalOneUiColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        ShortcutIconImage(preview.icon, preview.appIcon, greyed = false, modifier = Modifier.size(HomeDimens.IconSize))
        Spacer(Modifier.height(10.dp))
        Text(
            preview.label,
            style = OneUiType.rowSummary,
            color = colors.text,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The widget's preview, then its name and size in cells. */
@Composable
private fun WidgetPreviewColumn(preview: PinPreview.Widget) {
    val colors = LocalOneUiColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        WidgetPreviewBox(preview)
        Spacer(Modifier.height(12.dp))
        Text(
            preview.label,
            style = OneUiType.rowSummary,
            color = colors.text,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(R.string.pin_widget_size, preview.spanX, preview.spanY),
            style = OneUiType.rowSummary,
            color = colors.secondaryText,
            textAlign = TextAlign.Center,
        )
    }
}

private val previewExecutor = Dispatchers.Default.asExecutor()

/** The widget at its real size, scaled down to fit the card; its app's icon when it has no preview. */
@Composable
private fun WidgetPreviewBox(preview: PinPreview.Widget) {
    val width = preview.widthDp.coerceAtLeast(1f).dp
    val height = preview.heightDp.coerceAtLeast(1f).dp
    val scale = min(1f, min(PreviewMaxWidth / width, PreviewMaxHeight / height))
    Box(Modifier.size(width * scale, height * scale), contentAlignment = Alignment.Center) {
        when (val p = preview.preview) {
            is WidgetPreview.Image -> Image(p.bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            is WidgetPreview.Remote -> RemotePreview(p, preview.info, width, height, scale)
            WidgetPreview.None -> AppIconOrBlank(preview.appIcon, 56.dp)
        }
        // A picture: the card takes the touches, the preview's views get none.
        Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
    }
}

@Composable
private fun AppIconOrBlank(icon: ImageBitmap?, size: Dp) {
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Box(Modifier.size(size).background(Color.Gray.copy(alpha = 0.3f), RoundedCornerShape(30)))
    }
}

/** A live RemoteViews preview, laid out at the widget's real size and scaled down. */
@Composable
private fun RemotePreview(preview: WidgetPreview.Remote, info: AppWidgetProviderInfo?, width: Dp, height: Dp, scale: Float) {
    AndroidView(
        factory = { ctx ->
            AppWidgetHostView(ctx).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                setExecutor(previewExecutor)
                try {
                    setAppWidget(View.NO_ID, info)
                    updateAppWidget(preview.views)
                } catch (e: RuntimeException) {
                    Log.w("PinRequestCard", "Preview of ${info?.provider} failed", e)
                }
            }
        },
        modifier = Modifier
            .requiredSize(width, height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    )
}
