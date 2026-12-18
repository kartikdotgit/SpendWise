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
import androidx.compose.ui.platform.testTag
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
    if (points.isNotEmpty()) {
        val xs = FloatArray(points.size) { points[it].x }
        val ys = FloatArray(points.size) { points[it].y }
        updateLineAreaPathsFromCoords(xs, ys, baseline, linePath, areaPath)
    }
    return linePath to areaPath
}

private fun updateLineAreaPathsFromCoords(
    xs: FloatArray,
    ys: FloatArray,
    baseline: Float,
    linePath: Path,
    areaPath: Path,
) {
    linePath.rewind()
    areaPath.rewind()
    if (xs.isEmpty()) return

    linePath.moveTo(xs[0], ys[0])
    areaPath.moveTo(xs[0], baseline)
    areaPath.lineTo(xs[0], ys[0])

    for (i in 1 until xs.size) {
        val prevX = xs[i - 1]
        val prevY = ys[i - 1]
        val currX = xs[i]
        val currY = ys[i]
        val midX = (prevX + currX) / 2f
        linePath.cubicTo(midX, prevY, midX, currY, currX, currY)
        areaPath.cubicTo(midX, prevY, midX, currY, currX, currY)
    }

    areaPath.lineTo(xs[xs.lastIndex], baseline)
    areaPath.close()
}

private fun DrawScope.drawLineAreaMarkersFromCoords(
    xs: FloatArray,
    ys: FloatArray,
    values: List<Long>,
    chartTop: Float,
    baseline: Float,
    lineColor: Color,
    surfaceColor: Color,
    selectedIndex: Int?,
    anchorIndex: Int?,
) {
    val activeIdx = selectedIndex ?: anchorIndex
    for (index in xs.indices) {
        val pt = Offset(xs[index], ys[index])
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
        } else if (isAnchor || (activeIdx == null && hasValue) || xs.size == 1) {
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
    entranceAnimKey: Any,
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
    val linePath = remember { Path() }
    val areaPath = remember { Path() }
    val steadyLinePath = remember { Path() }
    val steadyAreaPath = remember { Path() }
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
    val validAnchorIndex = anchorIndex?.takeIf { it in values.indices }
    val activeHighlightIndex = validSelectedIndex ?: validAnchorIndex

    val currentSelectedIndexState = rememberUpdatedState(validSelectedIndex)
    val currentAnchorIndexState = rememberUpdatedState(validAnchorIndex)
    val currentSelected by currentSelectedIndexState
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
                .testTag("SmoothLineAreaChartPlot")
                .pointerInput(yAxisGutterPx) {
                    val touchSlop = viewConfiguration.touchSlop
                    val holdDelayMs = viewConfiguration.longPressTimeoutMillis.coerceAtLeast(350L)
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.isConsumed) return@awaitEachGesture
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
                            var trackedChange = event.changes.getOrNull(0)
                            if (trackedChange == null || trackedChange.id != down.id) {
                                trackedChange = null
                                for (i in event.changes.indices) {
                                    val c = event.changes[i]
                                    if (c.id == down.id) {
                                        trackedChange = c
                                        break
                                    }
                                }
                            }
                            val change = trackedChange ?: break
                            if (change.isConsumed) return@awaitEachGesture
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
                                if (abs(delta.x) > abs(delta.y) * 1.25f && downPos.x <= plotWidth) {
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
                            var trackedChange = event.changes.getOrNull(0)
                            if (trackedChange == null || trackedChange.id != down.id) {
                                trackedChange = null
                                for (i in event.changes.indices) {
                                    val c = event.changes[i]
                                    if (c.id == down.id) {
                                        trackedChange = c
                                        break
                                    }
                                }
                            }
                            val change = trackedChange ?: break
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
                    val pointCount = displayValues.size
                    val xs = FloatArray(pointCount)
                    val targetYs = FloatArray(pointCount)
                    val animYs = FloatArray(pointCount)
                    val maxFloat = safeMax.toFloat()
                    for (index in 0 until pointCount) {
                        xs[index] = index * slotWidth + slotWidth / 2f
                        val fraction = (displayValues[index].toFloat() / maxFloat).coerceIn(0f, 1f)
                        targetYs[index] = (baseline - plotHeight * fraction).coerceIn(chartTop, baseline)
                    }
                    updateLineAreaPathsFromCoords(xs, targetYs, baseline, steadyLinePath, steadyAreaPath)

                    val areaBrush = Brush.verticalGradient(
                        colors = listOf(colors.primary.copy(alpha = 0.28f), Color.Transparent),
                        startY = chartTop,
                        endY = baseline,
                    )
                    val lineStroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val gridStrokePx = 1.dp.toPx()
                    val axisTextOffsetPx = 3.5.dp.toPx()
                    val gridColor = colors.outlineVariant.copy(alpha = 0.35f)
                    val yLevel0 = chartTop
                    val yLevel1 = chartTop + plotHeight / 2f
                    val yLevel2 = baseline
                    val resolvedLineColor = if (amountsHidden) colors.onSurfaceVariant.copy(alpha = 0.45f) else colors.primary
                    val resolvedStrokeColor = if (allZero) resolvedLineColor.copy(alpha = 0.5f) else resolvedLineColor

                    onDrawBehind {
                        // Draw gridlines without allocating List<Float>
                        drawLine(gridColor, Offset(0f, yLevel0), Offset(chartWidth, yLevel0), strokeWidth = gridStrokePx, pathEffect = dashEffect)
                        if (!allZero) {
                            drawContext.canvas.nativeCanvas.drawText(yLabels[0], size.width, yLevel0 + axisTextOffsetPx, yAxisPaint)
                        }
                        drawLine(gridColor, Offset(0f, yLevel1), Offset(chartWidth, yLevel1), strokeWidth = gridStrokePx, pathEffect = dashEffect)
                        if (!allZero) {
                            drawContext.canvas.nativeCanvas.drawText(yLabels[1], size.width, yLevel1 + axisTextOffsetPx, yAxisPaint)
                        }
                        drawLine(gridColor, Offset(0f, yLevel2), Offset(chartWidth, yLevel2), strokeWidth = gridStrokePx, pathEffect = dashEffect)
                        drawContext.canvas.nativeCanvas.drawText(yLabels[2], size.width, yLevel2 + axisTextOffsetPx, yAxisPaint)

                        val progress = if (reducedMotion) 1f else animatable.value
                        val drawLinePath: Path
                        val drawAreaPath: Path
                        val drawYs: FloatArray
                        if (progress >= 0.999f) {
                            drawLinePath = steadyLinePath
                            drawAreaPath = steadyAreaPath
                            drawYs = targetYs
                        } else {
                            for (index in 0 until pointCount) {
                                animYs[index] = (baseline - (baseline - targetYs[index]) * progress).coerceIn(chartTop, baseline)
                            }
                            updateLineAreaPathsFromCoords(xs, animYs, baseline, linePath, areaPath)
                            drawLinePath = linePath
                            drawAreaPath = areaPath
                            drawYs = animYs
                        }

                        if (pointCount >= 2) {
                            if (!allZero) drawPath(drawAreaPath, areaBrush)
                            drawPath(drawLinePath, resolvedStrokeColor, style = lineStroke)
                        }
                        drawLineAreaMarkersFromCoords(
                            xs = xs,
                            ys = drawYs,
                            values = displayValues,
                            chartTop = chartTop,
                            baseline = baseline,
                            lineColor = resolvedLineColor,
                            surfaceColor = colors.surfaceContainer,
                            selectedIndex = currentSelectedIndexState.value,
                            anchorIndex = currentAnchorIndexState.value,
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
