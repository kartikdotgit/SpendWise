package com.spendtrack.app.ui.charts

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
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
    updateLineAreaPaths(points, baseline, linePath, areaPath)
    return linePath to areaPath
}

private fun updateLineAreaPaths(points: List<Offset>, baseline: Float, linePath: Path, areaPath: Path) {
    linePath.rewind()
    areaPath.rewind()
    if (points.isEmpty()) return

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
}

/**
 * Renders a smooth cubic spline line-area series with soft vertical gradient fill fading
 * to transparent at [baseline], slim active vertical hairline, and highlighted circular dot.
 */
private fun DrawScope.drawLineAreaMarkers(
    points: List<Offset>,
    values: List<Long>,
    chartTop: Float,
    baseline: Float,
    lineColor: Color,
    surfaceColor: Color,
    selectedIndex: Int?,
    anchorIndex: Int?,
) {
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
 * - Faint dashed horizontal gridlines
 * - Right-aligned compact Y-axis ticks (max, mid, ₹0)
 * - Plain, unboxed X-axis labels directly below baseline with no pill/circle backdrops
 * - Tap + horizontal scrub inspection with zero vertical layout shift
 */
@Composable
fun SmoothLineAreaChart(
    values: List<Long>,
    xLabels: List<String>,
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
    amountsHidden: Boolean = false,
) {
    if (values.isEmpty() || xLabels.size != values.size) return

    val haptics = rememberSpendTrackHaptics()
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val yAxisGutterPx = with(density) { LineChartYAxisGutterDp.toPx() }
    val fontFamilyResolver = LocalFontFamilyResolver.current
    val labelFontFamily = MaterialTheme.typography.labelSmall.fontFamily
    val resolvedAxisTypeface by remember(fontFamilyResolver, labelFontFamily) {
        fontFamilyResolver.resolve(
            fontFamily = labelFontFamily,
            fontWeight = FontWeight.Normal,
            fontStyle = FontStyle.Normal,
            fontSynthesis = FontSynthesis.All,
        )
    }
    val axisTypeface = resolvedAxisTypeface as? Typeface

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
    val linePath = remember { Path() }
    val areaPath = remember { Path() }
    val axisColor = colors.onSurfaceVariant.copy(alpha = 0.72f)
    val yAxisPaint = remember(density, axisColor, axisTypeface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = axisColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            textAlign = Paint.Align.RIGHT
            fontFeatureSettings = "tnum"
            if (axisTypeface != null) typeface = axisTypeface
        }
    }
    val dashEffect = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()), 0f) }
    }
    val displayValues = remember(values, amountsHidden) {
        if (amountsHidden) List(values.size) { 0L } else values
    }
    val allZero = remember(displayValues, amountsHidden) {
        amountsHidden || displayValues.all { it <= 0L }
    }
    val safeMax = remember(displayValues, maxValuePaise, amountsHidden) {
        if (amountsHidden) 1L
        else maxValuePaise.coerceAtLeast(displayValues.maxOrNull() ?: 0L).coerceAtLeast(1L)
    }
    val yLabels = remember(safeMax, amountsHidden) {
        if (amountsHidden) {
            listOf("••••", "••••", com.spendtrack.app.domain.HIDDEN_AMOUNT_MASK)
        } else {
            listOf(safeMax, safeMax / 2L, 0L).map(SpendingChartsCalculator::formatCompactAxisMoney)
        }
    }


    val validSelectedIndex = selectedIndex?.takeIf { it in values.indices }
    val activeHighlightIndex = validSelectedIndex ?: anchorIndex?.takeIf { it in values.indices }

    val currentSelected by rememberUpdatedState(validSelectedIndex)
    val currentCount by rememberUpdatedState(values.size)
    val currentOnTap by rememberUpdatedState(onTapIndex)
    val currentOnScrub by rememberUpdatedState(onScrubIndex)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                if (amountsHidden) {
                    stateDescription = "Chart amounts hidden"
                }
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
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
                }
                .drawWithCache {
                    if (size.width <= 0f || size.height <= 0f || values.isEmpty()) {
                        return@drawWithCache onDrawBehind {}
                    }

                    val chartWidth = (size.width - yAxisGutterPx).coerceAtLeast(1f)
                    val slotWidth = chartWidth / values.size
                    val chartTop = 12.dp.toPx()
                    val baseline = size.height - 6.dp.toPx()
                    val plotHeight = (baseline - chartTop).coerceAtLeast(1f)
                    val points = displayValues.mapIndexed { index, value ->
                        val x = index * slotWidth + slotWidth / 2f
                        val fraction = (value.toFloat() / safeMax.toFloat()).coerceIn(0f, 1f)
                        val y = (baseline - plotHeight * fraction * progress).coerceIn(chartTop, baseline)
                        Offset(x, y)
                    }
                    updateLineAreaPaths(points, baseline, linePath, areaPath)
                    val areaBrush = Brush.verticalGradient(
                        colors = listOf(colors.primary.copy(alpha = 0.28f), Color.Transparent),
                        startY = chartTop,
                        endY = baseline,
                    )
                    val lineStroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val yLevels = listOf(chartTop, chartTop + plotHeight / 2f, baseline)
                    val resolvedLineColor = if (amountsHidden) colors.onSurfaceVariant.copy(alpha = 0.45f) else colors.primary

                    onDrawBehind {
                        yLevels.forEachIndexed { index, y ->
                            drawLine(
                                color = colors.outlineVariant.copy(alpha = 0.35f),
                                start = Offset(0f, y),
                                end = Offset(chartWidth, y),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = dashEffect,
                            )
                            if (!allZero || index == 2) {
                                drawContext.canvas.nativeCanvas.drawText(
                                    yLabels[index], size.width, y + 3.5.dp.toPx(), yAxisPaint,
                                )
                            }
                        }

                        if (points.size >= 2) {
                            if (!allZero) drawPath(areaPath, areaBrush)
                            drawPath(linePath, if (allZero) resolvedLineColor.copy(alpha = 0.5f) else resolvedLineColor, style = lineStroke)
                        }
                        drawLineAreaMarkers(
                            points = points,
                            values = displayValues,
                            chartTop = chartTop,
                            baseline = baseline,
                            lineColor = resolvedLineColor,
                            surfaceColor = colors.surfaceContainer,
                            selectedIndex = validSelectedIndex,
                            anchorIndex = anchorIndex?.takeIf { it in values.indices },
                        )
                    }
                },
        )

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
