package com.spendtrack.app.ui.charts

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import kotlin.math.abs

private val LineChartTabularStyle = TextStyle(fontFeatureSettings = "tnum")
internal val LineChartYAxisGutterDp = 36.dp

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
 * Renders a smooth cubic spline line-area series with soft vertical gradient fill fading
 * to transparent at [baseline], slim active vertical hairline, and highlighted circular dot.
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
    if (values.isEmpty()) return
    val chartHeight = (baseline - chartTop).coerceAtLeast(1f)
    val safeMax = maxValue.coerceAtLeast(1L)
    val allZero = values.all { it <= 0L }

    val points = values.mapIndexed { index, value ->
        val x = index * slotWidth + slotWidth / 2f
        val fraction = if (allZero) 0f else (value.toFloat() / safeMax.toFloat()).coerceIn(0f, 1f)
        val y = (baseline - (chartHeight * fraction * progress)).coerceIn(chartTop, baseline)
        Offset(x, y)
    }

    if (points.size >= 2) {
        val (linePath, areaPath) = buildLineAreaPaths(points, baseline)
        if (!allZero) {
            drawPath(
                path = areaPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        lineColor.copy(alpha = 0.28f),
                        Color.Transparent,
                    ),
                    startY = chartTop,
                    endY = baseline,
                ),
            )
        }
        drawPath(
            path = linePath,
            color = if (allZero) lineColor.copy(alpha = 0.5f) else lineColor,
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
                color = lineColor.copy(alpha = 0.36f),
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
                radius = 4.6.dp.toPx(),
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
                radius = if (isAnchor) 4.4.dp.toPx() else 3.2.dp.toPx(),
                center = pt,
            )
            drawCircle(
                color = if (hasValue || isAnchor) lineColor else lineColor.copy(alpha = 0.45f),
                radius = if (isAnchor) 3.dp.toPx() else 2.2.dp.toPx(),
                center = pt,
            )
        }
    }
}

/**
 * Unified Smooth Cubic Spline Line-Area Chart shared across Dashboard (Trailing 7 Days)
 * and Spending -> Expenses (Week W1–W5, Month Apr–Mar MMM, Year 5 FY):
 * - Faint dashed horizontal gridlines + dashed average reference line
 * - Right-aligned compact Y-axis ticks (max, mid, average, ₹0)
 * - Plain, unboxed X-axis labels directly below baseline with no pill/circle backdrops
 * - Tap + horizontal scrub inspection with zero vertical layout shift
 */
@Composable
fun SmoothLineAreaChart(
    values: List<Long>,
    xLabels: List<String>,
    averagePaise: Long,
    maxValuePaise: Long,
    selectedIndex: Int?,
    anchorIndex: Int?,
    onTapIndex: (Int) -> Unit,
    onScrubIndex: (Int) -> Unit,
    shouldAnimateEntrance: Boolean,
    entranceAnimKey: String,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 152.dp,
) {
    if (values.isEmpty() || xLabels.size != values.size) return

    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val yAxisGutterPx = with(density) { LineChartYAxisGutterDp.toPx() }

    val animatable = remember(reducedMotion) {
        Animatable(if (shouldAnimateEntrance) 0f else 1f)
    }
    LaunchedEffect(entranceAnimKey, reducedMotion) {
        if (!reducedMotion && shouldAnimateEntrance && animatable.value < 1f) {
            animatable.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = SpendTrackMotion.DurationChart,
                    easing = SpendTrackMotion.DecelEasing,
                ),
            )
        } else if (reducedMotion && animatable.value < 1f) {
            animatable.snapTo(1f)
        }
    }
    val progress = if (reducedMotion) 1f else animatable.value

    val validSelectedIndex = selectedIndex?.takeIf { it in values.indices }
    val activeHighlightIndex = validSelectedIndex ?: anchorIndex?.takeIf { it in values.indices }

    val currentSelected by rememberUpdatedState(validSelectedIndex)
    val currentCount by rememberUpdatedState(values.size)
    val currentOnTap by rememberUpdatedState(onTapIndex)
    val currentOnScrub by rememberUpdatedState(onScrubIndex)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .pointerInput(values, yAxisGutterPx) {
                    val touchSlop = viewConfiguration.touchSlop
                    val holdDelayMs = 130L
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val downTime = down.uptimeMillis
                        val count = currentCount
                        if (count <= 0) return@awaitEachGesture
                        val plotWidth = (size.width - yAxisGutterPx).coerceAtLeast(1f)
                        val slotWidth = plotWidth / count.toFloat()

                        fun indexAt(x: Float): Int =
                            (x.coerceIn(0f, plotWidth - 1f) / slotWidth).toInt().coerceIn(0, count - 1)

                        var scrubbing = false
                        var movedPastSlop = false
                        var lastScrubIdx: Int? = currentSelected
                        var lastElapsed = 0L

                        while (!scrubbing) {
                            val remaining = (holdDelayMs - lastElapsed).coerceAtLeast(1L)
                            val event = withTimeoutOrNull(remaining) { awaitPointerEvent() }
                            if (event == null) {
                                if (downPos.x <= plotWidth) {
                                    scrubbing = true
                                    val idx = indexAt(downPos.x)
                                    if (lastScrubIdx != idx) {
                                        haptics.selection()
                                        lastScrubIdx = idx
                                        currentOnScrub(idx)
                                    }
                                    break
                                }
                                return@awaitEachGesture
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            lastElapsed = change.uptimeMillis - downTime

                            if (!change.pressed) {
                                if (!movedPastSlop && change.position.x <= plotWidth) {
                                    val clicked = indexAt(change.position.x)
                                    haptics.selection()
                                    currentOnTap(clicked)
                                }
                                return@awaitEachGesture
                            }

                            val delta = change.position - downPos
                            if (delta.getDistance() > touchSlop) {
                                movedPastSlop = true
                                if (abs(delta.x) >= abs(delta.y) && downPos.x <= plotWidth) {
                                    scrubbing = true
                                    change.consume()
                                    val idx = indexAt(change.position.x)
                                    if (lastScrubIdx != idx) {
                                        haptics.selection()
                                        lastScrubIdx = idx
                                        currentOnScrub(idx)
                                    }
                                } else {
                                    return@awaitEachGesture
                                }
                            }
                        }

                        while (scrubbing) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            val idx = indexAt(change.position.x)
                            if (lastScrubIdx != idx) {
                                haptics.selection()
                                lastScrubIdx = idx
                                currentOnScrub(idx)
                            }
                        }
                    }
                },
        ) {
            if (size.width <= 0f || size.height <= 0f || values.isEmpty()) return@Canvas

            val chartWidth = (size.width - yAxisGutterPx).coerceAtLeast(1f)
            val slotWidth = chartWidth / values.size
            val chartTop = 12.dp.toPx()
            val baseline = size.height - 6.dp.toPx()
            val plotHeight = (baseline - chartTop).coerceAtLeast(1f)
            val allZero = values.all { it <= 0L }
            val safeMax = maxValuePaise.coerceAtLeast(values.maxOrNull() ?: 0L).coerceAtLeast(1L)

            val yAxisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colors.onSurfaceVariant.copy(alpha = 0.72f).toArgb()
                textSize = 10.sp.toPx()
                textAlign = Paint.Align.RIGHT
                fontFeatureSettings = "tnum"
            }
            val avgAxisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colors.onSurfaceVariant.copy(alpha = 0.56f).toArgb()
                textSize = 9.5.sp.toPx()
                textAlign = Paint.Align.RIGHT
                fontFeatureSettings = "tnum"
            }

            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()), 0f)
            val targetAvgY = if (!allZero && averagePaise > 0L) {
                baseline - (plotHeight * (averagePaise.toFloat() / safeMax.toFloat()).coerceIn(0f, 1f))
            } else {
                null
            }
            val minLabelDistance = 12.dp.toPx()

            val yLevels = listOf(
                chartTop to (if (allZero) 0L else safeMax),
                (chartTop + plotHeight / 2f) to (if (allZero) 0L else safeMax / 2L),
                baseline to 0L,
            )
            yLevels.forEachIndexed { levelIdx, (y, levelValue) ->
                drawLine(
                    color = colors.outlineVariant.copy(alpha = 0.35f),
                    start = Offset(0f, y),
                    end = Offset(chartWidth, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashEffect,
                )
                val showLabel = if (allZero) {
                    levelIdx == 2 // Show only ₹0 on completely empty period
                } else {
                    targetAvgY == null || abs(y - targetAvgY) >= minLabelDistance
                }
                if (showLabel) {
                    drawContext.canvas.nativeCanvas.drawText(
                        SpendingChartsCalculator.formatCompactAxisMoney(levelValue),
                        size.width,
                        y + 3.5.dp.toPx(),
                        yAxisPaint,
                    )
                }
            }

            if (!allZero && averagePaise > 0L) {
                val avgY = (baseline - (plotHeight * (averagePaise.toFloat() / safeMax.toFloat()).coerceIn(0f, 1f)) * progress)
                    .coerceIn(chartTop, baseline)
                drawLine(
                    color = colors.onSurfaceVariant.copy(alpha = 0.24f),
                    start = Offset(0f, avgY),
                    end = Offset(chartWidth, avgY),
                    strokeWidth = 0.9.dp.toPx(),
                    pathEffect = dashEffect,
                )
                drawContext.canvas.nativeCanvas.drawText(
                    SpendingChartsCalculator.formatCompactAxisMoney(averagePaise),
                    size.width,
                    avgY + 3.5.dp.toPx(),
                    avgAxisPaint,
                )
            }

            drawLineAreaSeries(
                values = values,
                maxValue = safeMax,
                slotWidth = slotWidth,
                chartTop = chartTop,
                baseline = baseline,
                progress = progress,
                lineColor = colors.primary,
                surfaceColor = colors.surfaceContainer,
                selectedIndex = validSelectedIndex,
                anchorIndex = anchorIndex?.takeIf { it in values.indices },
            )
        }

        // Plain, unboxed X-axis labels directly beneath the baseline (no circles or pills)
        val count = xLabels.size
        val labelFontSize = when {
            count >= 10 -> 9.5.sp
            count <= 5 && xLabels.any { it.length >= 6 } -> 10.sp
            else -> 11.sp
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = LineChartYAxisGutterDp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            xLabels.forEachIndexed { idx, label ->
                val isActive = activeHighlightIndex == idx
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.Tab,
                        ) {
                            haptics.selection()
                            onTapIndex(idx)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.merge(LineChartTabularStyle).copy(
                            fontSize = labelFontSize,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = if (isActive) colors.primary else colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Visible,
                    )
                }
            }
        }
    }
}
