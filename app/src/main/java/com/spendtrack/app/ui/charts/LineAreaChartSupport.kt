package com.spendtrack.app.ui.charts

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Builds smooth, monotone-safe stroke and closed area paths for a line-area chart.
 * Horizontal midpoint Bezier control points guarantee no overshoot below [baseline].
 */
internal fun buildLineAreaPaths(
    points: List<Offset>,
    baseline: Float,
): Pair<Path, Path> {
    val linePath = Path()
    val areaPath = Path()
    if (points.isEmpty()) return linePath to areaPath

    linePath.moveTo(points.first().x, points.first().y)
    areaPath.moveTo(points.first().x, baseline)
    areaPath.lineTo(points.first().x, points.first().y)

    for (i in 1 until points.size) {
        val prev = points[i - 1]
        val curr = points[i]
        val midX = (prev.x + curr.x) / 2f
        linePath.cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
        areaPath.cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
    }

    areaPath.lineTo(points.last().x, baseline)
    areaPath.close()
    return linePath to areaPath
}

/**
 * Renders a single-color smooth line area series with subtle gradient fill,
 * point markers, and a selection halo + guide line when a bucket is focused.
 */
internal fun DrawScope.drawLineAreaSeries(
    values: List<Long>,
    maxValue: Long,
    slotWidth: Float,
    chartTop: Float,
    baseline: Float,
    progress: Float,
    lineColor: Color,
    surfaceColor: Color,
    selectedIndex: Int?,
    anchorIndex: Int? = null,
) {
    if (values.isEmpty() || maxValue <= 0L) return
    val chartHeight = (baseline - chartTop).coerceAtLeast(1f)

    val points = values.mapIndexed { index, value ->
        val x = index * slotWidth + slotWidth / 2f
        val fraction = (value.toFloat() / maxValue.toFloat()).coerceIn(0f, 1f)
        val y = (baseline - (chartHeight * fraction * progress)).coerceIn(chartTop, baseline)
        Offset(x, y)
    }

    if (points.size >= 2) {
        val (linePath, areaPath) = buildLineAreaPaths(points, baseline)
        drawPath(
            path = areaPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    lineColor.copy(alpha = 0.28f),
                    lineColor.copy(alpha = 0.02f),
                ),
                startY = chartTop,
                endY = baseline,
            ),
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(
                width = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }

    val activeIdx = selectedIndex ?: anchorIndex
    points.forEachIndexed { index, pt ->
        val isSelected = selectedIndex == index
        val isAnchor = selectedIndex == null && anchorIndex == index
        val hasValue = values[index] > 0L

        if (isSelected) {
            drawLine(
                color = lineColor.copy(alpha = 0.35f),
                start = Offset(pt.x, chartTop),
                end = Offset(pt.x, baseline),
                strokeWidth = 1.dp.toPx(),
            )
            drawCircle(
                color = lineColor.copy(alpha = 0.20f),
                radius = 7.dp.toPx(),
                center = pt,
            )
            drawCircle(
                color = surfaceColor,
                radius = 4.5.dp.toPx(),
                center = pt,
            )
            drawCircle(
                color = lineColor,
                radius = 3.2.dp.toPx(),
                center = pt,
            )
        } else if (isAnchor || (activeIdx == null && hasValue) || points.size == 1) {
            drawCircle(
                color = surfaceColor,
                radius = if (isAnchor) 4.dp.toPx() else 3.2.dp.toPx(),
                center = pt,
            )
            drawCircle(
                color = if (hasValue || isAnchor) lineColor else lineColor.copy(alpha = 0.45f),
                radius = if (isAnchor) 2.8.dp.toPx() else 2.2.dp.toPx(),
                center = pt,
            )
        }
    }
}
