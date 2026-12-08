package com.homebase.launcher.settings

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R

/** Which grid is being picked: the Home screen's widget page or the Apps screen. */
enum class GridKind { HOME, APPS }

/** S26+ screen proportions (1080 x 2340). */
private const val PhoneAspect = 1080f / 2340f

/**
 * One UI's grid picker: a preview of the screen with the chosen grid, the four grid sizes
 * underneath, and Cancel / Save at the bottom. Nothing is saved until Save.
 */
@Composable
fun GridPickerScreen(
    kind: GridKind,
    columns: Int,
    rows: Int,
    onSave: (columns: Int, rows: Int) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = LocalOneUiColors.current
    var choice by rememberSaveable { mutableStateOf(listOf(columns, rows)) }
    val (c, r) = choice
    val title = stringResource(if (kind == GridKind.HOME) R.string.settings_home_grid else R.string.settings_apps_grid)
    val previewDescription = stringResource(R.string.settings_grid_preview, stringResource(R.string.settings_grid_value, c, r))

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(settingsInsets().asPaddingValues()),
    ) {
        // No expanded title on this screen: a long title ("Cuadrícula de la pantalla Aplicaciones") wraps.
        OneUiToolbar(title = title, onBack = onCancel, titleAlpha = { 1f }, maxLines = 2)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
        ) {
            Crossfade(targetState = c to r, animationSpec = tween(250), label = "gridPreview") { (pc, pr) ->
                GridPreview(
                    kind = kind,
                    columns = pc,
                    rows = pr,
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(PhoneAspect, matchHeightConstraintsFirst = true)
                        .semantics { contentDescription = previewDescription },
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        ) {
            GridOptions.forEach { (optionColumns, optionRows) ->
                GridOption(
                    columns = optionColumns,
                    rows = optionRows,
                    selected = optionColumns == c && optionRows == r,
                    onClick = { choice = listOf(optionColumns, optionRows) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        BottomButtons {
            OneUiTextButton(stringResource(R.string.settings_cancel), onCancel, Modifier.weight(1f), color = colors.text)
            OneUiTextButton(stringResource(R.string.settings_save), { onSave(c, r) }, Modifier.weight(1f), color = colors.text)
        }
    }
}

/** A grid size choice: a small grid drawing over its "4x5" label. */
@Composable
private fun GridOption(columns: Int, rows: Int, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalOneUiColors.current
    val tint = if (selected) colors.accent else colors.secondaryText
    val description = stringResource(R.string.settings_grid_option, columns, rows)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .widthIn(min = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Canvas(Modifier.size(width = 32.dp, height = 44.dp)) {
            val stroke = 1.6.dp.toPx()
            drawRoundRect(tint, cornerRadius = CornerRadius(6.dp.toPx()), style = Stroke(stroke))
            val pad = 5.dp.toPx()
            val cw = (size.width - 2 * pad) / columns
            val ch = (size.height - 2 * pad) / rows
            val dot = minOf(cw, ch) * 0.55f
            for (y in 0 until rows) for (x in 0 until columns) {
                drawRoundRect(
                    tint,
                    topLeft = Offset(pad + x * cw + (cw - dot) / 2f, pad + y * ch + (ch - dot) / 2f),
                    size = Size(dot, dot),
                    cornerRadius = CornerRadius(dot * 0.3f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.settings_grid_value, columns, rows),
            style = OneUiType.rowSummary.copy(fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
            color = if (selected) colors.accent else colors.text,
        )
    }
}

/** Pastel app colours for the preview icons. */
private val PreviewIconColors = listOf(
    Color(0xFF6FB6FF), Color(0xFFFF8A80), Color(0xFF7ED6A5), Color(0xFFFFC96B),
    Color(0xFFB39DFF), Color(0xFF5FD0E0), Color(0xFFFF9EC7), Color(0xFFA7C957),
)

/** A miniature of the Home screen's widget page or the Apps screen with [columns] x [rows] icons. */
@Composable
fun GridPreview(kind: GridKind, columns: Int, rows: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(22.dp))) {
        // Stand-in wallpaper: a night sky that suits the planets.
        drawRect(
            Brush.verticalGradient(
                0f to Color(0xFF101A3E),
                0.55f to Color(0xFF34407E),
                1f to Color(0xFF7A5A9C),
            ),
        )
        val w = size.width
        val h = size.height
        val side = w * 0.05f
        when (kind) {
            GridKind.HOME -> {
                val dockTop = h * 0.865f
                val dotsY = h * 0.835f
                val gridTop = h * 0.075f
                val gridBottom = h * 0.81f
                val cw = (w - 2 * side) / columns
                val ch = (gridBottom - gridTop) / rows
                // A 2-row widget across the top, like a clock-and-weather widget.
                val widgetRows = if (rows >= 5) 2 else 1
                drawRoundRect(
                    Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(side + cw * 0.08f, gridTop + ch * 0.08f),
                    size = Size(w - 2 * side - cw * 0.16f, ch * widgetRows - ch * 0.16f),
                    cornerRadius = CornerRadius(cw * 0.22f),
                )
                var i = 0
                for (y in widgetRows until rows) for (x in 0 until columns) {
                    previewIcon(side + x * cw, gridTop + y * ch, cw, ch, PreviewIconColors[i++ % PreviewIconColors.size], label = true)
                }
                // The widget page (the third) is the one this grid applies to; the house is the main page.
                pageDots(dotsY, count = 3, current = 2, homeIndex = 0)
                val dw = (w - 2 * side) / 4
                for (x in 0 until 4) previewIcon(side + x * dw, dockTop, dw, h * 0.11f, PreviewIconColors[(x + 3) % PreviewIconColors.size], label = false)
            }
            GridKind.APPS -> {
                // Like the Apps screen: the grid from the top, page dots, then the search pill at the bottom.
                drawRect(Color.Black.copy(alpha = 0.45f))
                val gridTop = h * 0.07f
                val gridBottom = h * 0.84f
                val cw = (w - 2 * side) / columns
                val ch = (gridBottom - gridTop) / rows
                var i = 0
                for (y in 0 until rows) for (x in 0 until columns) {
                    previewIcon(side + x * cw, gridTop + y * ch, cw, ch, PreviewIconColors[(i++ * 3) % PreviewIconColors.size], label = true)
                }
                pageDots(h * 0.865f, count = 2, current = 0)
                // Search pill.
                val pillH = h * 0.042f
                drawRoundRect(
                    Color.White.copy(alpha = 0.2f),
                    topLeft = Offset(side * 1.6f, h * 0.9f),
                    size = Size(w - side * 3.2f, pillH),
                    cornerRadius = CornerRadius(pillH / 2f),
                )
            }
        }
    }
}

/** One preview app: a rounded icon centred in its cell and a label line under it. */
private fun DrawScope.previewIcon(left: Float, top: Float, cw: Float, ch: Float, color: Color, label: Boolean) {
    val icon = minOf(cw * 0.62f, ch * (if (label) 0.58f else 0.7f))
    val x = left + (cw - icon) / 2f
    val y = top + (ch - icon * (if (label) 1.32f else 1f)) / 2f
    drawRoundRect(color, topLeft = Offset(x, y), size = Size(icon, icon), cornerRadius = CornerRadius(icon * 0.32f))
    if (label) {
        val lw = icon * 0.8f
        val lh = icon * 0.11f
        drawRoundRect(
            Color.White.copy(alpha = 0.75f),
            topLeft = Offset(left + (cw - lw) / 2f, y + icon + icon * 0.16f),
            size = Size(lw, lh),
            cornerRadius = CornerRadius(lh / 2f),
        )
    }
}

/** Page dots like the real ones: the page at [homeIndex] (if any) is a small house. */
private fun DrawScope.pageDots(y: Float, count: Int, current: Int, homeIndex: Int = -1) {
    val r = size.width * 0.009f
    val gap = r * 5f
    val start = size.width / 2f - gap * (count - 1) / 2f
    for (i in 0 until count) {
        val color = Color.White.copy(alpha = if (i == current) 0.95f else 0.45f)
        val c = Offset(start + i * gap, y)
        if (i == homeIndex) previewHouse(c, r, color) else drawCircle(color, radius = r, center = c)
    }
}

/** The home page indicator's house, sized for dots of radius [r] (the real one: 11 x 10 dp for 3 dp dots). */
private fun DrawScope.previewHouse(c: Offset, r: Float, color: Color) {
    val w = r * 11f / 3f
    val h = r * 10f / 3f
    val roof = h * 0.45f
    val left = c.x - w / 2f
    val top = c.y - h / 2f
    val wall = w * 0.18f
    val path = Path().apply {
        moveTo(c.x, top)
        lineTo(left + w, top + roof)
        lineTo(left + w - wall, top + roof)
        lineTo(left + w - wall, top + h)
        lineTo(left + wall, top + h)
        lineTo(left + wall, top + roof)
        lineTo(left, top + roof)
        close()
    }
    drawPath(path, color)
}
