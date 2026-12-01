package com.spendtrack.app.ui.charts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.formatIndianMoney
import kotlin.math.abs

private val HeatmapTabularStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable
internal fun ExpensesHeatmapSection(
    heatmap: SpendingHeatmapData,
    selectedCoord: HeatmapCoord?,
    onSelectCoord: (HeatmapCoord?) -> Unit,
    shouldAnimateEntrance: Boolean,
    isDark: Boolean,
    reducedMotion: Boolean,
) {
    val hapticFeedback = LocalHapticFeedback.current
    val density = LocalDensity.current

    val selectedColumn = selectedCoord?.let { heatmap.columns.getOrNull(it.columnIndex) }
    val selectedCell = selectedCoord?.let { coord ->
        selectedColumn?.cells?.getOrNull(coord.rowIndex)?.takeIf { !it.isSpacer }
    }

    val animatable = remember(reducedMotion) {
        Animatable(if (shouldAnimateEntrance) 0f else 1f)
    }
    val animKey = remember(heatmap.period, heatmap.headerTitle, heatmap.totalExpensePaise) {
        "${heatmap.period}-${heatmap.headerTitle}-${heatmap.totalExpensePaise}"
    }
    LaunchedEffect(animKey, reducedMotion) {
        if (!reducedMotion && shouldAnimateEntrance && animatable.value < 1f) {
            animatable.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = SpendTrackMotion.DurationChart,
                    easing = SpendTrackMotion.EaseOut,
                ),
            )
        }
    }
    val chartProgress = if (reducedMotion) 1f else animatable.value

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. Live Focus Banner (updates on tap or drag-scrub)
        HeatmapFocusBanner(
            heatmap = heatmap,
            selectedColumn = selectedColumn,
            selectedCell = selectedCell,
            isDark = isDark,
            reducedMotion = reducedMotion,
            onClearSelection = {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelectCoord(null)
            },
        )

        // 2. Multi-Column Vertical Block Heatmap Grid
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val canvasWidthPx = with(density) { maxWidth.toPx() }
            val rowCount = heatmap.rowLabels.size.coerceAtLeast(1)
            val colCount = heatmap.columns.size.coerceAtLeast(1)
            val geometry = remember(heatmap.period, colCount, rowCount, canvasWidthPx, density.density) {
                computeHeatmapGridGeometry(
                    period = heatmap.period,
                    columnCount = colCount,
                    rowCount = rowCount,
                    totalWidthPx = canvasWidthPx,
                    density = density.density,
                )
            }
            val canvasHeightDp = with(density) { geometry.totalHeightPx.toDp() }

            val currentHeatmap by rememberUpdatedState(heatmap)
            val currentGeometry by rememberUpdatedState(geometry)
            val currentSelectedCoord by rememberUpdatedState(selectedCoord)
            val currentOnTapSelect by rememberUpdatedState<(HeatmapCoord?) -> Unit> { hit ->
                if (hit == null) {
                    if (currentSelectedCoord != null) {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectCoord(null)
                    }
                } else if (hit == currentSelectedCoord) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelectCoord(null)
                } else {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelectCoord(hit)
                }
            }
            val currentOnScrubSelect by rememberUpdatedState<(HeatmapCoord) -> Unit> { hit ->
                if (hit != currentSelectedCoord) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelectCoord(hit)
                }
            }
            val currentOnScrubStartHaptic by rememberUpdatedState<() -> Unit> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }

            val primaryTextColor = if (isDark) {
                SpendWiseHeatmapTokens.TextPrimaryDark
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val secondaryTextColor = if (isDark) {
                SpendWiseHeatmapTokens.TextSecondaryDark
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            val accentColor = if (isDark) {
                SpendWiseHeatmapTokens.PrimaryAccent
            } else {
                SpendWiseHeatmapTokens.PrimaryAccentLight
            }
            val activeBandFill = if (isDark) {
                SpendWiseHeatmapTokens.ActivePillDark.copy(alpha = 0.28f)
            } else {
                SpendWiseHeatmapTokens.ActivePillLight.copy(alpha = 0.65f)
            }
            val activeBandBorder = if (isDark) {
                SpendWiseHeatmapTokens.PrimaryAccent.copy(alpha = 0.42f)
            } else {
                SpendWiseHeatmapTokens.PrimaryAccentLight.copy(alpha = 0.35f)
            }
            val selectedBlockRingColor = if (isDark) {
                SpendWiseHeatmapTokens.InkLight
            } else {
                SpendWiseHeatmapTokens.ActivePillContentLight
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(canvasHeightDp)
                    .pointerInput(heatmap.period, heatmap.headerTitle, colCount, rowCount) {
                        val touchSlop = viewConfiguration.touchSlop
                        val holdDelayMs = 150L
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downPos = down.position
                            val downTime = down.uptimeMillis
                            var scrubbing = false
                            var movedPastSlop = false

                            fun scrubAt(pos: Offset, forceStartHaptic: Boolean) {
                                val hit = hitTestHeatmapGrid(
                                    x = pos.x,
                                    y = pos.y,
                                    geometry = currentGeometry,
                                    columns = currentHeatmap.columns,
                                    isDragScrub = true,
                                )
                                if (hit != null && hit != currentSelectedCoord) {
                                    currentOnScrubSelect(hit)
                                } else if (forceStartHaptic && hit != null) {
                                    currentOnScrubStartHaptic()
                                }
                            }

                            var lastElapsed = 0L
                            while (!scrubbing) {
                                val remaining = (holdDelayMs - lastElapsed).coerceAtLeast(1L)
                                val event = withTimeoutOrNull(remaining) { awaitPointerEvent() }
                                if (event == null) {
                                    // Long-hold without moving past slop -> lock into 2D scrub mode
                                    scrubbing = true
                                    scrubAt(downPos, forceStartHaptic = true)
                                    break
                                }
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                lastElapsed = change.uptimeMillis - downTime

                                if (!change.pressed) {
                                    if (!movedPastSlop) {
                                        val hit = hitTestHeatmapGrid(
                                            x = change.position.x,
                                            y = change.position.y,
                                            geometry = currentGeometry,
                                            columns = currentHeatmap.columns,
                                            isDragScrub = false,
                                        )
                                        currentOnTapSelect(hit)
                                    }
                                    return@awaitEachGesture
                                }

                                val delta = change.position - downPos
                                val dist = delta.getDistance()
                                if (dist > touchSlop) {
                                    movedPastSlop = true
                                    if (abs(delta.x) >= abs(delta.y)) {
                                        scrubbing = true
                                        change.consume()
                                        scrubAt(change.position, forceStartHaptic = true)
                                    } else {
                                        // Vertical flick/scroll -> yield to parent LazyColumn
                                        return@awaitEachGesture
                                    }
                                }
                            }

                            while (scrubbing) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                scrubAt(change.position, forceStartHaptic = false)
                            }
                        }
                    },
            ) {
                if (size.width <= 0f || size.height <= 0f || heatmap.columns.isEmpty()) return@Canvas

                val geom = geometry
                val selectedColIdx = selectedCell?.columnIndex
                val selectedRowIdx = selectedCell?.rowIndex

                val colHeaderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    textAlign = android.graphics.Paint.Align.CENTER
                    textSize = when (heatmap.period) {
                        SpendingChartPeriod.YEAR -> 9.5.dp.toPx()
                        SpendingChartPeriod.MONTH -> 10.5.dp.toPx()
                        SpendingChartPeriod.WEEK -> 10.5.dp.toPx()
                    }
                }
                val rowAxisPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    textAlign = android.graphics.Paint.Align.RIGHT
                    textSize = 9.5.dp.toPx()
                }
                val miniLabelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    textAlign = android.graphics.Paint.Align.CENTER
                    typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                }

                // A. Column Headers (top)
                heatmap.columns.forEach { col ->
                    val isColHighlighted = selectedColIdx == col.columnIndex || (selectedColIdx == null && col.isCurrent)
                    colHeaderPaint.color = if (isColHighlighted) {
                        accentColor.toArgb()
                    } else {
                        secondaryTextColor.toArgb()
                    }
                    colHeaderPaint.typeface = if (isColHighlighted) {
                        android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                    } else {
                        android.graphics.Typeface.DEFAULT
                    }

                    val centerX = geom.columnCenterX(col.columnIndex)
                    val maxHeaderW = (geom.colSlotWidthPx - 2.dp.toPx()).coerceAtLeast(10f)
                    val baseHeaderSize = when (heatmap.period) {
                        SpendingChartPeriod.YEAR -> 9.5.dp.toPx()
                        else -> 10.5.dp.toPx()
                    }
                    colHeaderPaint.textSize = baseHeaderSize
                    val measuredW = colHeaderPaint.measureText(col.label)
                    if (measuredW > maxHeaderW && measuredW > 0f) {
                        colHeaderPaint.textSize = (baseHeaderSize * (maxHeaderW / measuredW)).coerceAtLeast(7.dp.toPx())
                    }

                    val fm = colHeaderPaint.fontMetrics
                    val headerCenterY = geom.colHeaderHeightPx / 2f - (fm.ascent + fm.descent) / 2f
                    drawContext.canvas.nativeCanvas.drawText(col.label, centerX, headerCenterY, colHeaderPaint)

                    if (col.isCurrent && selectedColIdx == null) {
                        drawCircle(
                            color = accentColor,
                            radius = 1.6.dp.toPx(),
                            center = Offset(centerX, geom.colHeaderHeightPx - 1.5.dp.toPx()),
                        )
                    }
                }

                // B. Row Axis Labels (left gutter)
                val rowAxisX = geom.rowAxisWidthPx - 2.dp.toPx()
                heatmap.rowLabels.forEachIndexed { rowIdx, rowLabel ->
                    val isRowHighlighted = selectedRowIdx == rowIdx
                    rowAxisPaint.color = if (isRowHighlighted) {
                        primaryTextColor.toArgb()
                    } else {
                        secondaryTextColor.copy(alpha = 0.78f).toArgb()
                    }
                    rowAxisPaint.typeface = if (isRowHighlighted) {
                        android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                    } else {
                        android.graphics.Typeface.DEFAULT
                    }
                    val rowTop = geom.gridTopPx + rowIdx * (geom.blockHeightPx + geom.rowGapPx)
                    val rowCenterY = rowTop + geom.blockHeightPx / 2f
                    val fm = rowAxisPaint.fontMetrics
                    drawContext.canvas.nativeCanvas.drawText(
                        rowLabel,
                        rowAxisX,
                        rowCenterY - (fm.ascent + fm.descent) / 2f,
                        rowAxisPaint,
                    )
                }

                // C. Active Vertical Column Highlight Enclosure
                if (selectedColIdx != null) {
                    val band = geom.columnBandRect(selectedColIdx)
                    val bandRadius = CornerRadius(geom.cornerRadiusPx + 3.dp.toPx(), geom.cornerRadiusPx + 3.dp.toPx())
                    drawRoundRect(
                        color = activeBandFill,
                        topLeft = band.topLeft,
                        size = band.size,
                        cornerRadius = bandRadius,
                    )
                    drawRoundRect(
                        color = activeBandBorder,
                        topLeft = band.topLeft,
                        size = band.size,
                        cornerRadius = bandRadius,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }

                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                val baseMiniSizePx = when (heatmap.period) {
                    SpendingChartPeriod.WEEK -> 10.5.dp.toPx()
                    SpendingChartPeriod.MONTH -> 8.2.dp.toPx()
                    SpendingChartPeriod.YEAR -> 9.0.dp.toPx()
                }
                val totalCols = heatmap.columns.size.coerceAtLeast(1)

                fun drawCellBlock(cell: HeatmapBlockCell, isSelectedCell: Boolean) {
                    if (cell.isSpacer) return

                    val colAlpha = when {
                        selectedColIdx == null -> 1f
                        cell.columnIndex == selectedColIdx -> 1f
                        else -> 0.44f
                    }
                    val staggerStart = if (totalCols > 1) {
                        (cell.columnIndex.toFloat() / (totalCols - 1).toFloat()) * 0.35f
                    } else {
                        0f
                    }
                    val animAlpha = if (chartProgress >= 0.999f) {
                        1f
                    } else {
                        ((chartProgress - staggerStart) / 0.65f).coerceIn(0f, 1f)
                    }
                    val effectiveAlpha = colAlpha * animAlpha
                    if (effectiveAlpha <= 0.01f) return

                    val rect = geom.blockRect(cell.columnIndex, cell.rowIndex)
                    val corner = CornerRadius(geom.cornerRadiusPx, geom.cornerRadiusPx)
                    val scale = when {
                        isSelectedCell -> 1.06f
                        chartProgress < 0.999f -> 0.95f + 0.05f * animAlpha
                        else -> 1f
                    }

                    val fillColor = when (cell.status) {
                        HeatmapCellStatus.ACTIVE -> SpendWiseHeatmapTokens.tierColor(cell.tier)
                        HeatmapCellStatus.ZERO_ELAPSED -> if (isDark) {
                            SpendWiseHeatmapTokens.ZeroElapsedFillDark
                        } else {
                            SpendWiseHeatmapTokens.ZeroElapsedFillLight
                        }
                        HeatmapCellStatus.FUTURE_UNELAPSED -> if (isDark) {
                            SpendWiseHeatmapTokens.FutureUnelapsedFillDark
                        } else {
                            SpendWiseHeatmapTokens.FutureUnelapsedFillLight
                        }
                        HeatmapCellStatus.SPACER -> Color.Transparent
                    }

                    withTransform({
                        scale(scaleX = scale, scaleY = scale, pivot = rect.center)
                    }) {
                        // 1. Peak Rim Guardrail Glow (t >= 0.85): 0 0 10px rgba(155, 168, 255, 0.35)
                        if (cell.hasPeakRim) {
                            val glowPasses = listOf(
                                3.8.dp.toPx() to 0.07f,
                                2.3.dp.toPx() to 0.12f,
                                1.1.dp.toPx() to 0.20f,
                            )
                            glowPasses.forEach { (expandPx, layerAlpha) ->
                                val glowRect = Rect(
                                    left = rect.left - expandPx,
                                    top = rect.top - expandPx,
                                    right = rect.right + expandPx,
                                    bottom = rect.bottom + expandPx,
                                )
                                drawRoundRect(
                                    color = SpendWiseHeatmapTokens.PeakGlowColor.copy(
                                        alpha = layerAlpha * effectiveAlpha,
                                    ),
                                    topLeft = glowRect.topLeft,
                                    size = glowRect.size,
                                    cornerRadius = CornerRadius(
                                        geom.cornerRadiusPx + expandPx,
                                        geom.cornerRadiusPx + expandPx,
                                    ),
                                )
                            }
                        }

                        // 2. Block Fill
                        drawRoundRect(
                            color = fillColor.copy(alpha = effectiveAlpha),
                            topLeft = rect.topLeft,
                            size = rect.size,
                            cornerRadius = corner,
                        )

                        // 3. Semantic Border / Peak Rim Guardrail
                        when {
                            cell.hasPeakRim -> {
                                drawRoundRect(
                                    color = SpendWiseHeatmapTokens.PeakRimColor.copy(alpha = effectiveAlpha),
                                    topLeft = rect.topLeft,
                                    size = rect.size,
                                    cornerRadius = corner,
                                    style = Stroke(width = 1.5.dp.toPx()),
                                )
                            }

                            cell.status == HeatmapCellStatus.ZERO_ELAPSED -> {
                                val borderColor = if (isDark) {
                                    SpendWiseHeatmapTokens.ZeroElapsedBorderDark
                                } else {
                                    SpendWiseHeatmapTokens.ZeroElapsedBorderLight
                                }
                                drawRoundRect(
                                    color = borderColor.copy(alpha = effectiveAlpha),
                                    topLeft = rect.topLeft,
                                    size = rect.size,
                                    cornerRadius = corner,
                                    style = Stroke(width = 1.dp.toPx()),
                                )
                            }

                            cell.status == HeatmapCellStatus.FUTURE_UNELAPSED -> {
                                val borderColor = if (isDark) {
                                    SpendWiseHeatmapTokens.FutureUnelapsedBorderDark
                                } else {
                                    SpendWiseHeatmapTokens.FutureUnelapsedBorderLight
                                }
                                drawRoundRect(
                                    color = borderColor.copy(alpha = effectiveAlpha),
                                    topLeft = rect.topLeft,
                                    size = rect.size,
                                    cornerRadius = corner,
                                    style = Stroke(width = 1.dp.toPx(), pathEffect = dashEffect),
                                )
                            }

                            !isDark && cell.tier == 1 -> {
                                drawRoundRect(
                                    color = SpendWiseHeatmapTokens.Tier1BorderLight.copy(alpha = effectiveAlpha),
                                    topLeft = rect.topLeft,
                                    size = rect.size,
                                    cornerRadius = corner,
                                    style = Stroke(width = 0.8.dp.toPx()),
                                )
                            }
                        }

                        // 4. Active Selected Block Ring
                        if (isSelectedCell) {
                            val ringOffset = if (cell.hasPeakRim) 1.6.dp.toPx() else 0f
                            val ringRect = Rect(
                                left = rect.left - ringOffset,
                                top = rect.top - ringOffset,
                                right = rect.right + ringOffset,
                                bottom = rect.bottom + ringOffset,
                            )
                            drawRoundRect(
                                color = selectedBlockRingColor,
                                topLeft = ringRect.topLeft,
                                size = ringRect.size,
                                cornerRadius = CornerRadius(
                                    geom.cornerRadiusPx + ringOffset,
                                    geom.cornerRadiusPx + ringOffset,
                                ),
                                style = Stroke(width = 1.8.dp.toPx()),
                            )
                        }

                        // 5. Inner Mini-Label with Auto WCAG Luminance Ink (#121526 on light / #F2F4FF on dark)
                        if (cell.miniLabel.isNotEmpty()) {
                            val inkBase = SpendWiseHeatmapTokens.autoWcagInk(fillColor)
                            val inkAlpha = when (cell.status) {
                                HeatmapCellStatus.ACTIVE -> 1.0f
                                HeatmapCellStatus.ZERO_ELAPSED -> 0.58f
                                HeatmapCellStatus.FUTURE_UNELAPSED -> 0.34f
                                HeatmapCellStatus.SPACER -> 0f
                            } * effectiveAlpha

                            miniLabelPaint.color = inkBase.copy(alpha = inkAlpha).toArgb()
                            miniLabelPaint.textSize = baseMiniSizePx
                            val maxLabelWidth = (rect.width - 3.dp.toPx()).coerceAtLeast(6f)
                            val measured = miniLabelPaint.measureText(cell.miniLabel)
                            if (measured > maxLabelWidth && measured > 0f) {
                                miniLabelPaint.textSize =
                                    (baseMiniSizePx * (maxLabelWidth / measured)).coerceAtLeast(6.dp.toPx())
                            }
                            val fm = miniLabelPaint.fontMetrics
                            val baselineY = rect.center.y - (fm.ascent + fm.descent) / 2f
                            drawContext.canvas.nativeCanvas.drawText(
                                cell.miniLabel,
                                rect.center.x,
                                baselineY,
                                miniLabelPaint,
                            )
                        }

                        // Subtle today marker dot when current cell has no spend yet
                        if (cell.isCurrent && !isSelectedCell && heatmap.period == SpendingChartPeriod.WEEK) {
                            val dotColor = if (cell.status == HeatmapCellStatus.ACTIVE) {
                                SpendWiseHeatmapTokens.autoWcagInk(fillColor).copy(alpha = 0.72f * effectiveAlpha)
                            } else {
                                accentColor.copy(alpha = 0.85f * effectiveAlpha)
                            }
                            drawCircle(
                                color = dotColor,
                                radius = 1.4.dp.toPx(),
                                center = Offset(rect.center.x, rect.bottom - 4.5.dp.toPx()),
                            )
                        }
                    }
                }

                // Draw non-selected blocks first, then selected block last so its glow/scale renders cleanly on top
                heatmap.columns.forEach { col ->
                    col.cells.forEach { cell ->
                        val isSelected = selectedCell != null &&
                            cell.columnIndex == selectedCell.columnIndex &&
                            cell.rowIndex == selectedCell.rowIndex
                        if (!isSelected) {
                            drawCellBlock(cell, isSelectedCell = false)
                        }
                    }
                }
                if (selectedCell != null) {
                    drawCellBlock(selectedCell, isSelectedCell = true)
                }
            }
        }

        // 3. Compact 5-Tier Indigo & Empty-State Legend Strip
        HeatmapLegendStrip(isDark = isDark)
    }
}

@Composable
private fun HeatmapFocusBanner(
    heatmap: SpendingHeatmapData,
    selectedColumn: HeatmapColumn?,
    selectedCell: HeatmapBlockCell?,
    isDark: Boolean,
    reducedMotion: Boolean,
    onClearSelection: () -> Unit,
) {
    val containerColor = if (isDark) {
        SpendWiseHeatmapTokens.SecondaryDark
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val borderColor by animateColorAsState(
        targetValue = when {
            selectedCell != null && isDark -> SpendWiseHeatmapTokens.PrimaryAccent.copy(alpha = 0.42f)
            selectedCell != null -> SpendWiseHeatmapTokens.PrimaryAccentLight.copy(alpha = 0.40f)
            isDark -> Color(0xFF2C3042)
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        },
        animationSpec = if (reducedMotion) snap() else tween(SpendTrackMotion.DurationFast, easing = SpendTrackMotion.EaseOut),
        label = "FocusBannerBorder",
    )
    val primaryText = if (isDark) SpendWiseHeatmapTokens.TextPrimaryDark else MaterialTheme.colorScheme.onSurface
    val secondaryText = if (isDark) SpendWiseHeatmapTokens.TextSecondaryDark else MaterialTheme.colorScheme.onSurfaceVariant
    val accentPillBg = if (isDark) SpendWiseHeatmapTokens.ActivePillDark else SpendWiseHeatmapTokens.ActivePillLight
    val accentPillText = if (isDark) SpendWiseHeatmapTokens.TextPrimaryDark else SpendWiseHeatmapTokens.ActivePillContentLight
    val subWellBg = if (isDark) SpendWiseHeatmapTokens.CanvasDark else MaterialTheme.colorScheme.surfaceContainerLow

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = SpendTrackMotion.sizeSpec(reducedMotion)),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (selectedCell != null && selectedColumn != null) {
                val shareText = SpendingChartsCalculator.formatPercentExact(
                    amountPaise = selectedCell.amountPaise,
                    totalPaise = heatmap.totalExpensePaise,
                )
                val tierText = SpendWiseHeatmapTokens.tierLabel(selectedCell)

                // Row 1: Date/Period + Intensity Tier pill + Clear Selection
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = selectedCell.fullLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IntensityTierBadge(
                        cell = selectedCell,
                        label = tierText,
                        isDark = isDark,
                    )
                    Surface(
                        onClick = onClearSelection,
                        shape = CircleShape,
                        color = accentPillBg,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Clear selection",
                            tint = accentPillText,
                            modifier = Modifier
                                .padding(4.dp)
                                .size(13.dp),
                        )
                    }
                }

                // Row 2: Exact en-IN ₹ amount + % share
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatIndianMoney(selectedCell.amountPaise),
                        style = MaterialTheme.typography.titleLarge.merge(HeatmapTabularStyle),
                        fontWeight = FontWeight.Bold,
                        color = primaryText,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Surface(
                        shape = CircleShape,
                        color = accentPillBg,
                    ) {
                        Text(
                            text = "$shareText share",
                            style = MaterialTheme.typography.labelSmall.merge(HeatmapTabularStyle),
                            fontWeight = FontWeight.SemiBold,
                            color = accentPillText,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }

                HorizontalDivider(
                    color = if (isDark) Color(0xFF2E3244) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )

                // Row 3: Column Subtotal + Column Context
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${selectedColumn.label} Subtotal: ${formatIndianMoney(selectedColumn.subtotalPaise)}",
                        style = MaterialTheme.typography.labelSmall.merge(HeatmapTabularStyle),
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDark) SpendWiseHeatmapTokens.PrimaryAccent else SpendWiseHeatmapTokens.PrimaryAccentLight,
                        maxLines = 1,
                        softWrap = false,
                    )
                    val colShare = SpendingChartsCalculator.formatPercentExact(
                        amountPaise = selectedColumn.subtotalPaise,
                        totalPaise = heatmap.totalExpensePaise,
                    )
                    Text(
                        text = "$colShare of period",
                        style = MaterialTheme.typography.labelSmall.merge(HeatmapTabularStyle),
                        color = secondaryText,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else {
                // Resting Period Summary Banner
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Period Spend · ${heatmap.headerTitle}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = CircleShape,
                        color = subWellBg,
                    ) {
                        Text(
                            text = "Tap or scrub",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (isDark) SpendWiseHeatmapTokens.PrimaryAccent else SpendWiseHeatmapTokens.PrimaryAccentLight,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    AnimatedContent(
                        targetState = formatIndianMoney(heatmap.totalExpensePaise),
                        transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
                        label = "HeatmapPeriodTotal",
                    ) { amountText ->
                        Text(
                            text = amountText,
                            style = MaterialTheme.typography.titleLarge.merge(HeatmapTabularStyle),
                            fontWeight = FontWeight.Bold,
                            color = primaryText,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (heatmap.peakCell != null) {
                        Surface(
                            shape = CircleShape,
                            color = accentPillBg,
                        ) {
                            Text(
                                text = "Peak · ${SpendingChartsCalculator.formatCompactAxisMoney(heatmap.periodMaxPaise)}",
                                style = MaterialTheme.typography.labelSmall.merge(HeatmapTabularStyle),
                                fontWeight = FontWeight.SemiBold,
                                color = accentPillText,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                HorizontalDivider(
                    color = if (isDark) Color(0xFF2E3244) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (heatmap.peakCell != null) {
                            "Peak: ${heatmap.peakCell.fullLabel}"
                        } else {
                            "No expenses recorded for ${heatmap.headerTitle}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (heatmap.peakCell != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatIndianMoney(heatmap.peakCell.amountPaise),
                            style = MaterialTheme.typography.labelSmall.merge(HeatmapTabularStyle),
                            fontWeight = FontWeight.SemiBold,
                            color = primaryText,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IntensityTierBadge(
    cell: HeatmapBlockCell,
    label: String,
    isDark: Boolean,
) {
    val swatchFill = when (cell.status) {
        HeatmapCellStatus.ACTIVE -> SpendWiseHeatmapTokens.tierColor(cell.tier)
        HeatmapCellStatus.ZERO_ELAPSED -> if (isDark) {
            SpendWiseHeatmapTokens.ZeroElapsedFillDark
        } else {
            SpendWiseHeatmapTokens.ZeroElapsedFillLight
        }
        HeatmapCellStatus.FUTURE_UNELAPSED -> if (isDark) {
            SpendWiseHeatmapTokens.FutureUnelapsedFillDark
        } else {
            SpendWiseHeatmapTokens.FutureUnelapsedFillLight
        }
        HeatmapCellStatus.SPACER -> Color.Transparent
    }
    val swatchBorder = when {
        cell.hasPeakRim -> SpendWiseHeatmapTokens.PeakRimColor
        cell.status == HeatmapCellStatus.ZERO_ELAPSED -> if (isDark) {
            SpendWiseHeatmapTokens.ZeroElapsedBorderDark
        } else {
            SpendWiseHeatmapTokens.ZeroElapsedBorderLight
        }
        cell.status == HeatmapCellStatus.FUTURE_UNELAPSED -> if (isDark) {
            SpendWiseHeatmapTokens.FutureUnelapsedBorderDark
        } else {
            SpendWiseHeatmapTokens.FutureUnelapsedBorderLight
        }
        else -> swatchFill
    }

    val badgeBg = if (isDark) SpendWiseHeatmapTokens.CanvasDark else MaterialTheme.colorScheme.surfaceContainerLow
    val badgeText = if (isDark) SpendWiseHeatmapTokens.TextPrimaryDark else MaterialTheme.colorScheme.onSurface

    Surface(
        shape = CircleShape,
        color = badgeBg,
        border = if (cell.hasPeakRim) {
            androidx.compose.foundation.BorderStroke(1.dp, SpendWiseHeatmapTokens.PeakRimColor.copy(alpha = 0.65f))
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 7.dp, height = 10.dp)
                    .clip(RoundedCornerShape(2.5.dp))
                    .background(swatchFill)
                    .border(1.dp, swatchBorder, RoundedCornerShape(2.5.dp)),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = badgeText,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun HeatmapLegendStrip(isDark: Boolean) {
    val labelColor = if (isDark) SpendWiseHeatmapTokens.TextSecondaryDark else MaterialTheme.colorScheme.onSurfaceVariant
    val zeroFill = if (isDark) SpendWiseHeatmapTokens.ZeroElapsedFillDark else SpendWiseHeatmapTokens.ZeroElapsedFillLight
    val zeroBorder = if (isDark) SpendWiseHeatmapTokens.ZeroElapsedBorderDark else SpendWiseHeatmapTokens.ZeroElapsedBorderLight
    val futureFill = if (isDark) SpendWiseHeatmapTokens.FutureUnelapsedFillDark else SpendWiseHeatmapTokens.FutureUnelapsedFillLight
    val futureBorder = if (isDark) SpendWiseHeatmapTokens.FutureUnelapsedBorderDark else SpendWiseHeatmapTokens.FutureUnelapsedBorderLight

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Left: 5-tier SpendWise Indigo scale (Less -> More)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Less",
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                maxLines = 1,
                softWrap = false,
            )
            SpendWiseHeatmapTokens.IndigoTiers.forEachIndexed { idx, tierColor ->
                val isPeakTier = idx == SpendWiseHeatmapTokens.IndigoTiers.lastIndex
                val swatchModifier = Modifier
                    .size(width = 8.dp, height = 12.dp)
                    .clip(RoundedCornerShape(2.5.dp))
                    .background(tierColor)
                Box(
                    modifier = when {
                        isPeakTier -> swatchModifier.border(
                            1.dp,
                            SpendWiseHeatmapTokens.PeakRimColor,
                            RoundedCornerShape(2.5.dp),
                        )
                        !isDark && idx == 0 -> swatchModifier.border(
                            0.75.dp,
                            SpendWiseHeatmapTokens.Tier1BorderLight,
                            RoundedCornerShape(2.5.dp),
                        )
                        else -> swatchModifier
                    },
                )
            }
            Text(
                text = "More",
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                maxLines = 1,
                softWrap = false,
            )
        }

        // Right: Empty state swatches (₹0 Elapsed + Future)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 8.dp, height = 12.dp)
                        .clip(RoundedCornerShape(2.5.dp))
                        .background(zeroFill)
                        .border(1.dp, zeroBorder, RoundedCornerShape(2.5.dp)),
                )
                Text(
                    text = "₹0",
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Canvas(modifier = Modifier.size(width = 8.dp, height = 12.dp)) {
                    val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                    drawRoundRect(color = futureFill, cornerRadius = corner)
                    drawRoundRect(
                        color = futureBorder,
                        cornerRadius = corner,
                        style = Stroke(
                            width = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()), 0f),
                        ),
                    )
                }
                Text(
                    text = "Future",
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
