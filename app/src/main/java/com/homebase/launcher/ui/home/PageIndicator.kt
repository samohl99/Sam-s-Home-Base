package com.homebase.launcher.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * One UI's page dots: a small house for the main page, a dot for each other page, and with
 * [addPage] a small "+" for edit mode's last page (the one that adds a page); the current page is
 * white, the others dimmed. Follows the swipe smoothly (reads the pager in draw only).
 */
@Composable
fun PageIndicator(pagerState: PagerState, pageCount: Int, modifier: Modifier = Modifier, homePage: Int = 0, addPage: Boolean = false) {
    Canvas(modifier) {
        val spacing = 16.dp.toPx()
        val dot = 3.dp.toPx()
        val total = spacing * (pageCount - 1)
        val startX = center.x - total / 2f
        val current = pagerState.currentPage + pagerState.currentPageOffsetFraction
        for (page in 0 until pageCount) {
            val active = (1f - abs(current - page)).coerceIn(0f, 1f)
            val color = lerp(Inactive, Active, active)
            val c = Offset(startX + spacing * page, center.y)
            when {
                page == homePage -> drawHouse(c, color)
                addPage && page == pageCount - 1 -> drawPlus(c, color)
                else -> drawCircle(color, dot, c)
            }
        }
    }
}

private fun DrawScope.drawHouse(c: Offset, color: Color) {
    val w = 11.dp.toPx()
    val h = 10.dp.toPx()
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

private fun DrawScope.drawPlus(c: Offset, color: Color) {
    val half = 4.5.dp.toPx()
    val stroke = 1.6.dp.toPx()
    drawLine(color, Offset(c.x - half, c.y), Offset(c.x + half, c.y), stroke, StrokeCap.Round)
    drawLine(color, Offset(c.x, c.y - half), Offset(c.x, c.y + half), stroke, StrokeCap.Round)
}

private val Active = Color.White
private val Inactive = Color.White.copy(alpha = 0.45f)
