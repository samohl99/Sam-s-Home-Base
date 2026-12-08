package com.homebase.launcher.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.homebase.launcher.R
import kotlin.math.roundToInt
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** The insets settings screens pad for: the real window's, or fixed ones in tests. */
@Composable
fun settingsInsets(): WindowInsets = LocalSettingsInsets.current ?: WindowInsets.safeDrawing

private const val HeaderKey = "oneui:header"

/**
 * A One UI settings screen: a large title in an expanded app bar that collapses into the toolbar
 * as you scroll (snapping open or closed when you let go), the back chevron, then the list.
 *
 * The expanded title is the list's first item, so it scrolls with the content; the toolbar is
 * drawn on top and follows it up until it pins under the status bar. Scroll is only read in
 * layout and draw lambdas, so scrolling never recomposes the screen.
 */
@Composable
fun OneUiScreen(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    expandable: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    bottomBar: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val colors = LocalOneUiColors.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val pad = settingsInsets().asPaddingValues(density)
    val top = pad.calculateTopPadding()
    val bottom = pad.calculateBottomPadding()

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(start = pad.calculateStartPadding(layoutDirection), end = pad.calculateEndPadding(layoutDirection)),
    ) {
        // The big title's area, above the toolbar; the whole app bar is a fraction of the window.
        val titleArea = if (expandable) {
            (maxHeight * OneUiDimens.ExpandedAppBarFraction - top - OneUiDimens.ToolbarHeight).coerceAtLeast(OneUiDimens.ToolbarHeight)
        } else {
            0.dp
        }
        val titleAreaPx = with(density) { titleArea.toPx() }
        val topPx = with(density) { top.toPx() }

        /** How far the app bar has collapsed, 0 (expanded) to 1 (collapsed). */
        fun collapse(): Float = when {
            !expandable -> 1f
            listState.firstVisibleItemIndex > 0 -> 1f
            else -> (listState.firstVisibleItemScrollOffset / titleAreaPx).coerceIn(0f, 1f)
        }

        if (expandable) {
            // Like One UI, a half-collapsed app bar settles open or closed when a swipe ends.
            // Only after the user's own drags: scrolling for accessibility (or tests) is left alone.
            LaunchedEffect(listState, titleAreaPx) {
                var dragged = false
                launch {
                    listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) dragged = true }
                }
                snapshotFlow { listState.isScrollInProgress }.filter { !it }.collect {
                    if (!dragged) return@collect
                    // The drag ended; a fling may follow it. Let it start, and settle after it instead.
                    withFrameNanos { }
                    if (listState.isScrollInProgress) return@collect
                    dragged = false
                    if (listState.firstVisibleItemIndex != 0) return@collect
                    val offset = listState.firstVisibleItemScrollOffset.toFloat()
                    if (offset > 0f && offset < titleAreaPx) {
                        try {
                            listState.animateScrollBy(if (offset < titleAreaPx / 2f) -offset else titleAreaPx - offset)
                        } catch (e: CancellationException) {
                            ensureActive() // the screen is gone: stop; otherwise a new touch took over, which is fine
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    top = top + if (expandable) 0.dp else OneUiDimens.ToolbarHeight,
                    bottom = if (bottomBar == null) bottom + 24.dp else 12.dp,
                ),
            ) {
                if (expandable) {
                    item(key = HeaderKey, contentType = HeaderKey) {
                        Column(Modifier.fillMaxWidth().height(titleArea + OneUiDimens.ToolbarHeight)) {
                            // Centred, a little below the middle of its area, like One UI's expanded app bar.
                            Box(
                                contentAlignment = BiasAlignment(0f, 0.25f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(titleArea)
                                    .padding(horizontal = 28.dp)
                                    .graphicsLayer { alpha = 1f - (collapse() * 1.6f).coerceAtMost(1f) },
                            ) {
                                Text(
                                    text = title,
                                    style = OneUiType.expandedTitle,
                                    color = colors.text,
                                    textAlign = TextAlign.Center,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.semantics { heading() },
                                )
                            }
                        }
                    }
                }
                content()
            }
            if (bottomBar != null) {
                Box(Modifier.fillMaxWidth().background(colors.background).padding(bottom = bottom)) { bottomBar() }
            }
        }

        // Hides content scrolling under the status bar.
        Box(Modifier.fillMaxWidth().height(top).background(colors.background))

        OneUiToolbar(
            title = title,
            onBack = onBack,
            titleAlpha = { if (expandable) ((collapse() - 0.7f) / 0.3f).coerceIn(0f, 1f) else 1f },
            modifier = Modifier.offset {
                val scrolled = if (listState.firstVisibleItemIndex > 0) titleAreaPx else listState.firstVisibleItemScrollOffset.toFloat()
                IntOffset(0, (topPx + (titleAreaPx - scrolled).coerceAtLeast(0f)).roundToInt())
            },
        )
    }
}

/**
 * The toolbar row: back chevron and the small title. A title may wrap to [maxLines] lines (for
 * screens without an expanded title, where a long title would otherwise be cut); the toolbar then
 * grows taller if it has to.
 */
@Composable
fun OneUiToolbar(title: String, onBack: () -> Unit, titleAlpha: () -> Float, modifier: Modifier = Modifier, maxLines: Int = 1) {
    val colors = LocalOneUiColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .then(if (maxLines > 1) Modifier.heightIn(min = OneUiDimens.ToolbarHeight) else Modifier.height(OneUiDimens.ToolbarHeight))
            .background(colors.background)
            .padding(start = 6.dp, end = 16.dp),
    ) {
        BackButton(onBack)
        Spacer(Modifier.width(4.dp))
        Text(
            text = title,
            style = if (maxLines > 1) OneUiType.toolbarTitle.copy(lineHeight = OneUiType.toolbarTitle.fontSize * 1.2f) else OneUiType.toolbarTitle,
            color = colors.text,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).graphicsLayer { alpha = titleAlpha() },
        )
    }
}

@Composable
fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onBack),
    ) {
        Image(
            painterResource(R.drawable.ic_settings_back),
            contentDescription = stringResource(R.string.settings_navigate_up),
            colorFilter = ColorFilter.tint(colors.text),
            modifier = Modifier.size(24.dp),
        )
    }
}

/** A One UI rounded list card. */
@Composable
fun OneUiCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalOneUiColors.current
    Column(
        modifier
            .padding(horizontal = OneUiDimens.CardMargin)
            .fillMaxWidth()
            .clip(RoundedCornerShape(OneUiDimens.CardRadius))
            .background(colors.card),
        content = content,
    )
}

/** A card as one list item, with One UI's gap below it. */
fun LazyListScope.cardItem(key: String, content: @Composable ColumnScope.() -> Unit) {
    item(key = key, contentType = "card") {
        OneUiCard(Modifier.padding(bottom = OneUiDimens.CardGap), content = content)
    }
}

/**
 * One row of a card that spans several list items (long lists such as the app grid):
 * only the first segment has the top corners rounded, only the last the bottom ones.
 */
@Composable
fun CardSegment(first: Boolean, last: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalOneUiColors.current
    val r = OneUiDimens.CardRadius
    val shape = RoundedCornerShape(
        topStart = if (first) r else 0.dp,
        topEnd = if (first) r else 0.dp,
        bottomStart = if (last) r else 0.dp,
        bottomEnd = if (last) r else 0.dp,
    )
    Column(
        modifier
            .padding(horizontal = OneUiDimens.CardMargin)
            .padding(bottom = if (last) OneUiDimens.CardGap else 0.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card),
        content = content,
    )
}

/** The thin line between rows of a card. */
@Composable
fun RowDivider(modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    Box(
        modifier
            .padding(horizontal = OneUiDimens.RowPaddingH)
            .fillMaxWidth()
            .height(1.dp)
            .background(colors.divider),
    )
}

/** Grey category title above a card. */
@Composable
fun SubHeader(text: String, modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    Text(
        text = text,
        style = OneUiType.subheader,
        color = colors.secondaryText,
        modifier = modifier
            .padding(start = OneUiDimens.CardMargin + OneUiDimens.RowPaddingH, end = 24.dp, top = 4.dp, bottom = 10.dp)
            .semantics { heading() },
    )
}

/** Title and optional summary, the text part of every row. */
@Composable
private fun RowText(
    title: String,
    summary: String?,
    summaryAccent: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    titleColor: Color? = null,
    titleStyle: TextStyle = OneUiType.rowTitle,
) {
    val colors = LocalOneUiColors.current
    val alpha = if (enabled) 1f else 0.4f
    Column(modifier.graphicsLayer { this.alpha = alpha }, verticalArrangement = Arrangement.Center) {
        Text(title, style = titleStyle, color = titleColor ?: colors.text)
        if (summary != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                summary,
                style = OneUiType.rowSummary,
                color = if (summaryAccent) colors.accent else colors.secondaryText,
            )
        }
    }
}

/** A row that opens something (or does nothing when [onClick] is null). */
@Composable
fun SettingRow(
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    summary: String? = null,
    summaryAccent: Boolean = true,
    enabled: Boolean = true,
    titleColor: Color? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = OneUiDimens.RowMinHeight)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = OneUiDimens.RowPaddingH, vertical = OneUiDimens.RowPaddingV),
    ) {
        RowText(title, summary, summaryAccent, enabled, Modifier.weight(1f), titleColor)
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            trailing()
        }
    }
}

/** A row with a switch; the whole row toggles it. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    summaryAccent: Boolean = false,
    enabled: Boolean = true,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = OneUiDimens.RowMinHeight)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = OneUiDimens.RowPaddingH, vertical = OneUiDimens.RowPaddingV),
    ) {
        RowText(title, summary, summaryAccent, enabled, Modifier.weight(1f))
        Spacer(Modifier.width(16.dp))
        OneUiSwitch(checked, enabled = enabled)
    }
}

/**
 * One UI's split row: the text opens a page of options, the switch (behind a thin vertical
 * line) turns the feature on or off.
 */
@Composable
fun SplitSwitchRow(
    title: String,
    checked: Boolean,
    onClick: () -> Unit,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    summaryAccent: Boolean = true,
    switchLabel: String = title,
) {
    val colors = LocalOneUiColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = OneUiDimens.RowMinHeight),
    ) {
        RowText(
            title = title,
            summary = summary,
            summaryAccent = summaryAccent,
            enabled = true,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clickable(role = Role.Button, onClick = onClick)
                .padding(start = OneUiDimens.RowPaddingH, end = 16.dp, top = OneUiDimens.RowPaddingV, bottom = OneUiDimens.RowPaddingV),
        )
        Box(Modifier.width(1.dp).height(30.dp).background(colors.divider))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxHeight()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .semantics { contentDescription = switchLabel }
                .padding(start = 18.dp, end = OneUiDimens.RowPaddingH),
        ) {
            OneUiSwitch(checked)
        }
    }
}

/** A radio option row. */
@Composable
fun RadioRow(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LocalOneUiColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = OneUiDimens.RowMinHeight)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = OneUiDimens.RowPaddingH, vertical = 12.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
    ) {
        OneUiRadio(selected)
        Spacer(Modifier.width(18.dp))
        Text(text, style = OneUiType.rowTitle, color = colors.text, modifier = Modifier.weight(1f))
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/** One UI's switch (drawing only; the row owns the toggle). */
@Composable
fun OneUiSwitch(checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = LocalOneUiColors.current
    val position by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 700f), label = "switch")
    val track by animateColorAsState(if (checked) colors.accent else colors.switchTrackOff, label = "track")
    val thumb = if (checked) Color.White else colors.switchThumbOff
    Canvas(
        modifier
            .size(width = 44.dp, height = 24.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
    ) {
        val h = size.height
        drawRoundRect(track, cornerRadius = CornerRadius(h / 2f))
        val inset = 3.dp.toPx()
        val r = h / 2f - inset
        val x = inset + r + position * (size.width - 2 * (inset + r))
        drawCircle(Color.Black.copy(alpha = 0.12f), radius = r + 0.6.dp.toPx(), center = Offset(x, h / 2f + 0.6.dp.toPx()))
        drawCircle(thumb, radius = r, center = Offset(x, h / 2f))
    }
}

/** One UI's radio button. */
@Composable
fun OneUiRadio(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    val dot by animateFloatAsState(if (selected) 1f else 0f, label = "radio")
    Canvas(modifier.size(22.dp)) {
        val stroke = 2.dp.toPx()
        val c = if (selected) colors.accent else colors.secondaryText
        drawCircle(c, radius = size.minDimension / 2f - stroke / 2f, style = Stroke(stroke))
        if (dot > 0f) drawCircle(colors.accent, radius = size.minDimension * 0.24f * dot)
    }
}

/** One UI's round checkbox (selection mode). */
@Composable
fun OneUiCheckbox(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    val fill by animateColorAsState(if (checked) colors.accent else colors.card, label = "check")
    Canvas(modifier.size(22.dp)) {
        val r = size.minDimension / 2f
        drawCircle(fill, radius = r)
        if (!checked) {
            drawCircle(colors.secondaryText, radius = r - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        } else {
            val path = Path().apply {
                moveTo(size.width * 0.28f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.67f)
                lineTo(size.width * 0.73f, size.height * 0.36f)
            }
            drawPath(path, Color.White, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** The seek bar's thumb radius; the track is inset by this much at each end. */
val SliderThumbRadius = 10.dp

/**
 * One UI's seek bar: a thin rounded track, blue up to a round blue thumb. [steps] is the number
 * of equal intervals the value snaps to (0 = continuous). Changes come in [onValueChange] while
 * dragging; [onValueChangeFinished] when the finger lifts.
 */
@Composable
fun OneUiSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    label: String,
    stateText: String,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    onValueChangeFinished: () -> Unit = {},
) {
    val colors = LocalOneUiColors.current
    val currentChange by rememberUpdatedState(onValueChange)
    val currentFinished by rememberUpdatedState(onValueChangeFinished)
    val thumbRadius = SliderThumbRadius
    val span = valueRange.endInclusive - valueRange.start

    fun snap(v: Float): Float {
        val f = ((v - valueRange.start) / span).coerceIn(0f, 1f)
        if (steps <= 0) return valueRange.start + f * span
        val step = (f * steps).roundToInt()
        return valueRange.start + span * step / steps
    }

    fun valueAt(x: Float, width: Float, radiusPx: Float): Float {
        val f = ((x - radiusPx) / (width - 2 * radiusPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
        return snap(valueRange.start + f * span)
    }

    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .semantics {
                contentDescription = label
                stateDescription = stateText
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, (steps - 1).coerceAtLeast(0))
                setProgress { target ->
                    currentChange(snap(target))
                    currentFinished()
                    true
                }
            }
            .pointerInput(valueRange, steps) {
                val r = thumbRadius.toPx()
                detectTapGestures { pos ->
                    currentChange(valueAt(pos.x, size.width.toFloat(), r))
                    currentFinished()
                }
            }
            .pointerInput(valueRange, steps) {
                val r = thumbRadius.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { pos -> currentChange(valueAt(pos.x, size.width.toFloat(), r)) },
                    onDragEnd = { currentFinished() },
                    onDragCancel = { currentFinished() },
                ) { change, _ ->
                    change.consume()
                    currentChange(valueAt(change.position.x, size.width.toFloat(), r))
                }
            },
    ) {
        val r = thumbRadius.toPx()
        val trackH = 4.dp.toPx()
        val cy = size.height / 2f
        val left = r
        val right = size.width - r
        val x = left + fraction * (right - left)
        drawRoundRect(colors.sliderTrack, topLeft = Offset(left, cy - trackH / 2f), size = Size(right - left, trackH), cornerRadius = CornerRadius(trackH / 2f))
        drawRoundRect(colors.accent, topLeft = Offset(left, cy - trackH / 2f), size = Size(x - left, trackH), cornerRadius = CornerRadius(trackH / 2f))
        drawCircle(colors.accent, radius = r, center = Offset(x, cy))
    }
}

/** A text button (dialogs, cards, bottom bars). */
@Composable
fun OneUiTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = LocalOneUiColors.current.accent,
    enabled: Boolean = true,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
    ) {
        Text(text, style = OneUiType.button, color = color, textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** One UI's bottom bar of text buttons (Cancel / Save, Done). */
@Composable
fun BottomButtons(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp),
        content = content,
    )
}

/**
 * One UI's pop-up dialog: a rounded card at the bottom of the screen (within thumb reach) over a
 * dimmed screen, with text buttons. Drawn inside the screen rather than in its own window.
 */
@Composable
fun OneUiDialog(
    title: String,
    message: String,
    dismissText: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalOneUiColors.current
    val pad = settingsInsets().asPaddingValues()
    BackHandler(onBack = onDismiss)
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .padding(pad),
    ) {
        Column(
            Modifier
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .fillMaxWidth()
                .shadow(8.dp, RoundedCornerShape(OneUiDimens.CardRadius))
                .clip(RoundedCornerShape(OneUiDimens.CardRadius))
                .background(colors.card)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .semantics { paneTitle = title }
                .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp),
        ) {
            Text(title, style = OneUiType.dialogTitle, color = colors.text)
            Spacer(Modifier.height(12.dp))
            Text(message, style = OneUiType.dialogBody, color = colors.text)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth()) {
                OneUiTextButton(dismissText, onDismiss, Modifier.weight(1f))
                OneUiTextButton(confirmText, onConfirm, Modifier.weight(1f))
            }
        }
    }
}

/** A placeholder box while something loads. */
@Composable
fun LoadingText(text: String, modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    Text(
        text,
        style = OneUiType.rowSummary.copy(fontWeight = FontWeight.Normal),
        color = colors.secondaryText,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(24.dp),
    )
}
