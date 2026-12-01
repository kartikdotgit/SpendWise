package com.spendtrack.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.animation.ChartAnimationState
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.drawLineAreaSeries
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

data class DailySpendingSeries(
    val dates: List<LocalDate>,
    val values: List<Long>,
    val maxValue: Long,
    val totalPaise: Long,
    val dailyAveragePaise: Long,
    val isCurrentMonth: Boolean,
    val isFutureMonth: Boolean,
)

fun computeDailySpendingSeries(
    transactions: List<TransactionEntity>,
    selectedMonth: YearMonth,
    today: LocalDate = LocalDate.now(),
): DailySpendingSeries {
    val currentMonth = YearMonth.from(today)
    val isCurrentMonth = selectedMonth == currentMonth
    val isFutureMonth = selectedMonth > currentMonth

    val dates = when {
        isCurrentMonth -> (6 downTo 0).map { today.minusDays(it.toLong()) }
        isFutureMonth -> emptyList()
        else -> {
            val lastDay = selectedMonth.atEndOfMonth()
            (6 downTo 0).map { lastDay.minusDays(it.toLong()) }
        }
    }
    val epochDayToAmount = HashMap<Long, Long>()
    val dateSet = dates.mapTo(HashSet()) { it.toEpochDay() }
    for (t in transactions) {
        if (t.type == TransactionType.EXPENSE && !t.isExcludedFromCalculations && t.dateEpochDay in dateSet) {
            epochDayToAmount[t.dateEpochDay] = (epochDayToAmount[t.dateEpochDay] ?: 0L) + (t.mySharePaise ?: t.amountPaise)
        }
    }
    val values = dates.map { date -> epochDayToAmount[date.toEpochDay()] ?: 0L }
    val maxValue = max(values.maxOrNull() ?: 0L, 1L)
    val totalPaise = values.sum()
    val dailyAveragePaise = if (values.isNotEmpty()) totalPaise / values.size else 0L
    return DailySpendingSeries(
        dates = dates,
        values = values,
        maxValue = maxValue,
        totalPaise = totalPaise,
        dailyAveragePaise = dailyAveragePaise,
        isCurrentMonth = isCurrentMonth,
        isFutureMonth = isFutureMonth,
    )
}

@Composable
fun DailyTransactionBarChart(
    transactions: List<TransactionEntity>,
    selectedMonth: YearMonth = YearMonth.now(),
    modifier: Modifier = Modifier,
    precomputedSeries: DailySpendingSeries? = null,
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
) {
    val chartData = precomputedSeries ?: remember(transactions, selectedMonth) {
        computeDailySpendingSeries(transactions, selectedMonth)
    }

    val dates = chartData.dates
    val values = chartData.values
    val maxValue = chartData.maxValue
    val isCurrentMonth = chartData.isCurrentMonth
    val isFutureMonth = chartData.isFutureMonth
    val labelFormatter = remember { DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()) }
    val monthName = remember(selectedMonth) {
        selectedMonth.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()) + " " + selectedMonth.year
    }

    val totalSpend = chartData.totalPaise
    val dailyAvg = chartData.dailyAveragePaise

    var selectedIndex by remember(values) { mutableStateOf<Int?>(null) }
    val haptics = rememberSpendTrackHaptics()

    val primary = MaterialTheme.colorScheme.primary
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val surfaceContainerHighest = MaterialTheme.colorScheme.surfaceContainerHighest
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraExtraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isCurrentMonth) "Trailing 7 Days Spending" else monthName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (dates.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = surfaceContainerHighest.copy(alpha = 0.85f)
                    ) {
                        Text(
                            text = "${dates.first().format(labelFormatter)} – ${dates.last().format(labelFormatter)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (!isFutureMonth && values.any { it > 0L }) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val displayAmount = if (selectedIndex != null && selectedIndex!! in values.indices) {
                        values[selectedIndex!!]
                    } else {
                        totalSpend
                    }
                    val displaySubtitle = if (selectedIndex != null && selectedIndex!! in dates.indices) {
                        dates[selectedIndex!!].format(labelFormatter)
                    } else {
                        null
                    }

                    AnimatedContent(
                        targetState = formatIndianMoney(displayAmount),
                        transitionSpec = { SpendTrackMotion.numberTransition(reducedMotion) },
                        label = "DailyChartAmount"
                    ) { targetMoney ->
                        Text(
                            text = targetMoney,
                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (displaySubtitle != null) {
                        Surface(
                            onClick = { haptics.selection(); selectedIndex = null },
                            shape = RoundedCornerShape(100),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = displaySubtitle,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Reset selection",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(2.dp))
            }

            if (isFutureMonth) {
                Text("No transactions for $monthName", color = onSurfaceVariant)
            } else if (values.all { it == 0L }) {
                Text(
                    if (isCurrentMonth) "No transactions in the last 7 days" else "No transactions in the final 7 days of $monthName",
                    color = onSurfaceVariant
                )
            } else {
                val shouldAnimate = remember(reducedMotion) {
                    !reducedMotion && ChartAnimationState.shouldAnimate("DailyTransactionBarChart")
                }
                val animatable = remember(reducedMotion) { Animatable(if (shouldAnimate) 0f else 1f) }
                val chartKey = remember(values) { values.joinToString(",") }
                LaunchedEffect(chartKey) {
                    if (shouldAnimate && animatable.value < 1f) {
                        animatable.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = SpendTrackMotion.DurationChart,
                                easing = SpendTrackMotion.DecelEasing,
                            ),
                        )
                    }
                }
                val barProgress = animatable.value

                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .pointerInput(values) {
                            detectTapGestures { offset ->
                                val yAxisWidth = 36.dp.toPx()
                                val chartWidth = (size.width - yAxisWidth).coerceAtLeast(1f)
                                val slotWidth = chartWidth / values.size.coerceAtLeast(1)
                                if (offset.x <= chartWidth && values.isNotEmpty()) {
                                    val clickedIndex = (offset.x / slotWidth).toInt().coerceIn(0, values.lastIndex)
                                    haptics.selection()
                                    selectedIndex = if (selectedIndex == clickedIndex) null else clickedIndex
                                }
                            }
                        }
                ) {
                    if (size.width <= 0f || size.height <= 0f || values.isEmpty()) return@Canvas

                    val yAxisWidth = 36.dp.toPx()
                    val chartWidth = (size.width - yAxisWidth).coerceAtLeast(1f)
                    val slotWidth = chartWidth / values.size

                    val baseline = size.height - 24.dp.toPx()
                    val chartTop = 18.dp.toPx()
                    val chartHeight = baseline - chartTop

                    val yAxisPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = onSurfaceVariant.copy(alpha = 0.7f).toArgb()
                        textSize = 10.sp.toPx()
                        textAlign = android.graphics.Paint.Align.RIGHT
                    }
                    val avgAxisPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = onSurfaceVariant.copy(alpha = 0.55f).toArgb()
                        textSize = 9.5.sp.toPx()
                        textAlign = android.graphics.Paint.Align.RIGHT
                    }
                    val dayPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = onSurfaceVariant.toArgb()
                        textSize = 11.sp.toPx()
                        textAlign = android.graphics.Paint.Align.CENTER
                    }
                    val dayActivePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = primary.toArgb()
                        textSize = 11.sp.toPx()
                        textAlign = android.graphics.Paint.Align.CENTER
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }

                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                    val targetAvgY = if (dailyAvg > 0L) {
                        baseline - (chartHeight * (dailyAvg.toFloat() / maxValue.toFloat()))
                    } else null
                    val minLabelDistance = 12.dp.toPx()

                    val yLevels = listOf(
                        Pair(chartTop, maxValue),
                        Pair(chartTop + chartHeight / 2f, maxValue / 2),
                        Pair(baseline, 0L)
                    )
                    yLevels.forEach { (y, value) ->
                        drawLine(
                            color = outlineVariant.copy(alpha = 0.35f),
                            start = androidx.compose.ui.geometry.Offset(0f, y),
                            end = androidx.compose.ui.geometry.Offset(chartWidth, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dashEffect
                        )
                        val collidesWithAvg = targetAvgY != null && kotlin.math.abs(y - targetAvgY) < minLabelDistance
                        if (!collidesWithAvg) {
                            drawContext.canvas.nativeCanvas.drawText(
                                chartBarMoney(value),
                                size.width,
                                y + 3.5.dp.toPx(),
                                yAxisPaint
                            )
                        }
                    }

                    if (dailyAvg > 0L) {
                        val avgY = baseline - (chartHeight * (dailyAvg.toFloat() / maxValue.toFloat())) * barProgress
                        drawLine(
                            color = onSurfaceVariant.copy(alpha = 0.24f),
                            start = androidx.compose.ui.geometry.Offset(0f, avgY),
                            end = androidx.compose.ui.geometry.Offset(chartWidth, avgY),
                            strokeWidth = 0.9.dp.toPx(),
                            pathEffect = dashEffect
                        )
                        drawContext.canvas.nativeCanvas.drawText(
                            chartBarMoney(dailyAvg),
                            size.width,
                            avgY + 3.5.dp.toPx(),
                            avgAxisPaint
                        )
                    }

                    drawLineAreaSeries(
                        values = values,
                        maxValue = maxValue,
                        slotWidth = slotWidth,
                        chartTop = chartTop,
                        baseline = baseline,
                        progress = barProgress,
                        lineColor = primary,
                        surfaceColor = surfaceContainer,
                        selectedIndex = selectedIndex,
                        anchorIndex = if (isCurrentMonth) values.lastIndex else null,
                    )

                    values.indices.forEach { index ->
                        val centerX = index * slotWidth + slotWidth / 2f
                        val isSelected = selectedIndex == index
                        val isToday = index == values.lastIndex

                        val dayLabel = dates[index].dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault())
                        val isHighlighted = isSelected || (selectedIndex == null && isToday)
                        drawContext.canvas.nativeCanvas.drawText(
                            dayLabel,
                            centerX,
                            size.height - 2.dp.toPx(),
                            if (isHighlighted) dayActivePaint else dayPaint
                        )
                    }
                }
            }
        }
    }
}

private fun chartBarMoney(paise: Long): String {
    val rupees = paise / 100.0
    return when {
        rupees >= 100_000 -> {
            val lakhs = rupees / 100_000.0
            if (kotlin.math.abs(lakhs - kotlin.math.round(lakhs)) < 0.05) "₹ " + String.format(Locale.US, "%.0fL", kotlin.math.round(lakhs))
            else "₹ " + String.format(Locale.US, "%.1fL", lakhs)
        }
        rupees >= 1_000 -> {
            val thousands = rupees / 1_000.0
            if (thousands >= 10.0 || kotlin.math.abs(thousands - kotlin.math.round(thousands)) < 0.05) {
                "₹ " + String.format(Locale.US, "%.0fK", kotlin.math.round(thousands))
            } else {
                "₹ " + String.format(Locale.US, "%.1fK", thousands)
            }
        }
        rupees >= 1.0 || rupees == 0.0 -> "₹ " + String.format(Locale.US, "%.0f", kotlin.math.round(rupees))
        else -> "₹ " + String.format(Locale.US, "%.2f", rupees)
    }
}
