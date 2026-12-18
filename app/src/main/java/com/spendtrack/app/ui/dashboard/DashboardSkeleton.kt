package com.spendtrack.app.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.buildLineAreaPaths
import com.spendtrack.app.ui.components.ExpressiveSkeletonDefaults
import com.spendtrack.app.ui.components.LocalSkeletonShimmerState
import com.spendtrack.app.ui.components.ProvideSkeletonShimmer
import com.spendtrack.app.ui.components.SkeletonPlaceholder
import com.spendtrack.app.ui.components.SkeletonTextLine
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics

/**
 * Material 3 Expressive Dashboard skeleton matching the exact Dashboard geometry,
 * card heights, corner radii, and spacing to guarantee zero layout shift upon hydration.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DashboardSkeleton(
    bottomContentPadding: Dp,
    amountsHidden: Boolean = false,
    onToggleAmountsHidden: () -> Unit = {},
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
) {
    val haptics = rememberSpendTrackHaptics()
    val density = LocalDensity.current
    val dateChipHeight = with(density) { MaterialTheme.typography.labelLarge.lineHeight.toDp() } + 10.dp

    ProvideSkeletonShimmer(reducedMotion = reducedMotion) {
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false,
        ) {
            // 1. Top Chrome: Keep "Dashboard" title & Settings button anchored; pill skeleton for date chip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Dashboard",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        SkeletonPlaceholder(
                            modifier = Modifier
                                .width(196.dp)
                                .height(dateChipHeight),
                            shape = RoundedCornerShape(100),
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val visibilityInteraction = remember { MutableInteractionSource() }
                        FilledTonalIconButton(
                            onClick = {
                                haptics.selection()
                                onToggleAmountsHidden()
                            },
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            interactionSource = visibilityInteraction,
                            modifier = Modifier
                                .size(44.dp)
                                .pressScale(visibilityInteraction),
                        ) {
                            Icon(
                                if (amountsHidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (amountsHidden) "Show amounts" else "Hide amounts",
                            )
                        }
                        val settingsInteraction = remember { MutableInteractionSource() }
                        FilledTonalIconButton(
                            onClick = {
                                haptics.selection()
                                onSettings()
                            },
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            interactionSource = settingsInteraction,
                            modifier = Modifier
                                .size(44.dp)
                                .pressScale(settingsInteraction),
                        ) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                }
            }

            // 2. Hero Net Worth Card Skeleton
            item {
                HeroNetWorthCardSkeleton()
            }

            // 3. 2x2 Sculpted Metric Tiles Grid ("This Month", "Income", "Savings", "Card Dues")
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SmallMetricTileSkeleton(
                        titleWidth = 84.dp,
                        valueWidth = 78.dp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    SmallMetricTileSkeleton(
                        titleWidth = 64.dp,
                        valueWidth = 74.dp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SmallMetricTileSkeleton(
                        titleWidth = 68.dp,
                        valueWidth = 82.dp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    SmallMetricTileSkeleton(
                        titleWidth = 82.dp,
                        valueWidth = 70.dp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }

            // 4. Trailing 7 Days Spending Card Skeleton
            item {
                Trailing7DaysChartSkeleton()
            }

            // 5. Top Budgets Section Skeleton
            item {
                SectionHeaderSkeleton(titleWidth = 108.dp, hasBadge = true)
            }
            item {
                TopBudgetCardSkeleton(titleWidth = 96.dp)
            }

            // 6. Recent Activity Section Skeleton
            item {
                SectionHeaderSkeleton(titleWidth = 128.dp, hasBadge = true)
            }
            items(count = 3, key = { it }) { index ->
                val titleWidths = listOf(132.dp, 112.dp, 146.dp)
                val metaWidths = listOf(164.dp, 142.dp, 154.dp)
                RecentActivityRowSkeleton(
                    titleWidth = titleWidths[index],
                    metaWidth = metaWidths[index],
                )
            }
        }
    }
}

@Composable
private fun HeroNetWorthCardSkeleton(modifier: Modifier = Modifier) {
    val tonalColors = ExpressiveSkeletonDefaults.onHeroTonalColors()
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraExtraLarge,
        colors = CardDefaults.cardColors(
            containerColor = ExpressiveSkeletonDefaults.heroContainerColor(),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SkeletonTextLine(
                    textStyle = MaterialTheme.typography.titleMedium,
                    width = 86.dp,
                    colors = tonalColors,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SkeletonTextLine(
                        textStyle = MaterialTheme.typography.headlineSmall,
                        width = 148.dp,
                        barHeightRatio = 0.72f,
                        shape = RoundedCornerShape(10.dp),
                        colors = tonalColors,
                    )
                    SkeletonPlaceholder(
                        modifier = Modifier
                            .width(54.dp)
                            .height(20.dp),
                        shape = RoundedCornerShape(100),
                        colors = tonalColors,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            SkeletonPlaceholder(
                modifier = Modifier.size(36.dp),
                shape = CircleShape,
                colors = tonalColors,
            )
        }
    }
}

@Composable
private fun SmallMetricTileSkeleton(
    titleWidth: Dp,
    valueWidth: Dp,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SkeletonTextLine(
                textStyle = MaterialTheme.typography.titleMedium,
                width = titleWidth,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SkeletonTextLine(
                    textStyle = MaterialTheme.typography.titleMedium,
                    width = valueWidth,
                    barHeightRatio = 0.72f,
                    shape = RoundedCornerShape(8.dp),
                )
                SkeletonPlaceholder(
                    modifier = Modifier
                        .width(42.dp)
                        .height(18.dp),
                    shape = RoundedCornerShape(100),
                )
            }
        }
    }
}

@Composable
private fun Trailing7DaysChartSkeleton(modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val dateRangePillHeight = with(density) { MaterialTheme.typography.labelSmall.lineHeight.toDp() } + 8.dp
    val neutralColors = ExpressiveSkeletonDefaults.neutralColors()
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val shimmerState = LocalSkeletonShimmerState.current

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraExtraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonTextLine(
                    textStyle = MaterialTheme.typography.titleMedium,
                    width = 164.dp,
                )
                SkeletonPlaceholder(
                    modifier = Modifier
                        .width(96.dp)
                        .height(dateRangePillHeight),
                    shape = RoundedCornerShape(100),
                )
            }

            SkeletonTextLine(
                textStyle = MaterialTheme.typography.titleLarge,
                width = 114.dp,
                barHeightRatio = 0.72f,
                shape = RoundedCornerShape(10.dp),
            )

            // Matches DailyTransactionBarChart's smooth cubic Line-Area Canvas + Y-axis ticks
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .drawWithCache {
                        if (size.width <= 0f || size.height <= 0f) {
                            return@drawWithCache onDrawBehind {}
                        }
                        val yAxisWidth = 36.dp.toPx()
                        val chartWidth = (size.width - yAxisWidth).coerceAtLeast(1f)
                        val chartTop = 12.dp.toPx()
                        val baseline = size.height - 6.dp.toPx()
                        val chartHeight = (baseline - chartTop).coerceAtLeast(1f)
                        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()), 0f)
                        val gridStrokePx = 1.dp.toPx()
                        val gridColor = outlineVariant.copy(alpha = 0.28f)
                        val tickW = 24.dp.toPx()
                        val tickH = 8.dp.toPx()
                        val tickCorner = CornerRadius(tickH / 2f, tickH / 2f)
                        val tickX = size.width - tickW
                        val tickSize = Size(tickW, tickH)
                        val y0 = chartTop
                        val y1 = chartTop + chartHeight / 2f
                        val y2 = baseline

                        val waveFractions = floatArrayOf(0.24f, 0.48f, 0.32f, 0.72f, 0.50f, 0.84f, 0.42f)
                        val slotWidth = chartWidth / waveFractions.size
                        val points = List(waveFractions.size) { idx ->
                            Offset(
                                x = idx * slotWidth + slotWidth / 2f,
                                y = baseline - chartHeight * waveFractions[idx],
                            )
                        }
                        val (linePath, areaPath) = buildLineAreaPaths(points, baseline)
                        val staticWaveBrush = Brush.verticalGradient(
                            colors = listOf(
                                neutralColors.base.copy(alpha = 0.55f),
                                neutralColors.base.copy(alpha = 0.04f),
                            ),
                            startY = chartTop,
                            endY = baseline,
                        )
                        val shimmerSpan = maxOf(chartWidth * 0.75f, 160.dp.toPx())
                        val shimmerTravel = chartWidth + shimmerSpan * 2f
                        val shimmerColors = listOf(
                            neutralColors.base.copy(alpha = 0.38f),
                            neutralColors.highlight.copy(alpha = 0.62f),
                            neutralColors.base.copy(alpha = 0.38f),
                        )
                        val lineStroke = Stroke(
                            width = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        )
                        val lineColor = neutralColors.highlight.copy(alpha = 0.85f)

                        onDrawBehind {
                            drawLine(gridColor, Offset(0f, y0), Offset(chartWidth, y0), strokeWidth = gridStrokePx, pathEffect = dashEffect)
                            drawRoundRect(neutralColors.base, Offset(tickX, y0 - tickH / 2f), tickSize, tickCorner)
                            drawLine(gridColor, Offset(0f, y1), Offset(chartWidth, y1), strokeWidth = gridStrokePx, pathEffect = dashEffect)
                            drawRoundRect(neutralColors.base, Offset(tickX, y1 - tickH / 2f), tickSize, tickCorner)
                            drawLine(gridColor, Offset(0f, y2), Offset(chartWidth, y2), strokeWidth = gridStrokePx, pathEffect = dashEffect)
                            drawRoundRect(neutralColors.base, Offset(tickX, y2 - tickH / 2f), tickSize, tickCorner)

                            val shimmerProgress = shimmerState.value
                            val waveBrush = if (shimmerProgress < 0f) {
                                staticWaveBrush
                            } else {
                                val startX = -shimmerSpan + shimmerTravel * shimmerProgress
                                Brush.linearGradient(
                                    colors = shimmerColors,
                                    start = Offset(startX, chartTop),
                                    end = Offset(startX + shimmerSpan, baseline),
                                )
                            }
                            drawPath(path = areaPath, brush = waveBrush)
                            drawPath(path = linePath, color = lineColor, style = lineStroke)
                        }
                    },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 36.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(7) {
                    SkeletonPlaceholder(
                        modifier = Modifier
                            .width(12.dp)
                            .height(10.dp),
                        shape = RoundedCornerShape(100),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderSkeleton(
    titleWidth: Dp,
    hasBadge: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val badgeHeight = with(density) { MaterialTheme.typography.labelSmall.lineHeight.toDp() } + 6.dp
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SkeletonTextLine(
            textStyle = MaterialTheme.typography.titleMedium,
            width = titleWidth,
        )
        if (hasBadge) {
            SkeletonPlaceholder(
                modifier = Modifier
                    .width(24.dp)
                    .height(badgeHeight),
                shape = RoundedCornerShape(100),
            )
        }
    }
}

@Composable
private fun TopBudgetCardSkeleton(
    titleWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val pillHeight = with(density) { MaterialTheme.typography.labelLarge.lineHeight.toDp() } + 8.dp
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonTextLine(
                    textStyle = MaterialTheme.typography.titleMedium,
                    width = titleWidth,
                )
                SkeletonPlaceholder(
                    modifier = Modifier
                        .width(46.dp)
                        .height(pillHeight),
                    shape = RoundedCornerShape(100),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                SkeletonPlaceholder(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    shape = RoundedCornerShape(100),
                )
            }
            SkeletonTextLine(
                textStyle = MaterialTheme.typography.bodyMedium,
                width = 128.dp,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecentActivityRowSkeleton(
    titleWidth: Dp,
    metaWidth: Dp,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SkeletonPlaceholder(
                modifier = Modifier.size(40.dp),
                shape = MaterialShapes.Cookie9Sided.toShape(),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SkeletonTextLine(
                        textStyle = MaterialTheme.typography.titleMedium,
                        width = titleWidth,
                    )
                    SkeletonTextLine(
                        textStyle = MaterialTheme.typography.titleMedium,
                        width = 72.dp,
                    )
                }
                SkeletonTextLine(
                    textStyle = MaterialTheme.typography.bodySmall,
                    width = metaWidth,
                )
            }
        }
    }
}
