package com.spendtrack.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.domain.checkedAddOrNull
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.ui.animation.ChartAnimationState
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.SmoothLineAreaChart
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import java.math.BigDecimal
import java.math.RoundingMode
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
    val isUnavailable: Boolean = false,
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
    var overflowed = false
    val values: List<Long>
    if (dates.isEmpty()) {
        values = emptyList()
    } else {
        val startEpoch = dates.first().toEpochDay()
        val numDays = dates.size
        val bucketTotals = LongArray(numDays)
        for (t in transactions) {
            if (t.type != TransactionType.EXPENSE || t.isExcludedFromCalculations) continue
            val dayOffset = t.dateEpochDay - startEpoch
            if (dayOffset in 0 until numDays) {
                val rawAmt = t.mySharePaise ?: t.amountPaise
                if (rawAmt < 0L) {
                    overflowed = true
                } else {
                    val next = checkedAddOrNull(bucketTotals[dayOffset.toInt()], rawAmt)
                    if (next == null) overflowed = true else bucketTotals[dayOffset.toInt()] = next
                }
            }
        }
        values = if (overflowed) emptyList() else bucketTotals.asList()
    }
    var checkedTotal: Long? = 0L
    if (!overflowed) {
        for (v in values) {
            checkedTotal = checkedTotal?.let { checkedAddOrNull(it, v) }
        }
    } else {
        checkedTotal = null
    }
    val isUnavailable = overflowed || checkedTotal == null
    val totalPaise = checkedTotal ?: 0L
    val maxValue = if (isUnavailable) 1L else max(values.maxOrNull() ?: 0L, 1L)
    val dailyAveragePaise = if (!isUnavailable && values.isNotEmpty() && totalPaise > 0L) {
        BigDecimal.valueOf(totalPaise)
            .divide(BigDecimal.valueOf(values.size.toLong()), 0, RoundingMode.HALF_UP)
            .longValueExact()
    } else {
        0L
    }
    return DailySpendingSeries(
        dates = dates,
        values = values,
        maxValue = maxValue,
        totalPaise = totalPaise,
        dailyAveragePaise = dailyAveragePaise,
        isCurrentMonth = isCurrentMonth,
        isFutureMonth = isFutureMonth,
        isUnavailable = isUnavailable,
    )
}

@Composable
fun DailyTransactionBarChart(
    transactions: List<TransactionEntity>,
    selectedMonth: YearMonth = YearMonth.now(),
    modifier: Modifier = Modifier,
    precomputedSeries: DailySpendingSeries? = null,
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
    amountsHidden: Boolean = false,
) {
    val chartData = precomputedSeries ?: remember(transactions, selectedMonth) {
        computeDailySpendingSeries(transactions, selectedMonth)
    }

    val dates = chartData.dates
    val values = chartData.values
    val maxValue = chartData.maxValue
    val isCurrentMonth = chartData.isCurrentMonth
    val isFutureMonth = chartData.isFutureMonth
    val totalSpend = chartData.totalPaise

    val labelFormatter = remember { DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()) }
    val monthName = remember(selectedMonth) {
        selectedMonth.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()) + " " + selectedMonth.year
    }

    var selectedIndex by remember(values) { mutableStateOf<Int?>(null) }
    val haptics = rememberSpendTrackHaptics()

    val colors = MaterialTheme.colorScheme
    val isTrueBlackOled = colors.background.luminance() < 0.01f
    val cardBorder = if (isTrueBlackOled) {
        BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.28f))
    } else {
        null
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraExtraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
        border = cardBorder,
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
                Text(
                    text = if (isCurrentMonth) "Trailing 7 Days Spending" else monthName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (dates.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = colors.surfaceContainerHigh,
                    ) {
                        Text(
                            text = "${dates.first().format(labelFormatter)} – ${dates.last().format(labelFormatter)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (chartData.isUnavailable) {
                Text(
                    text = "Unavailable — daily totals exceed supported limits and require review.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            } else if (!isFutureMonth && values.any { it > 0L }) {
                val activeReadoutIndex = selectedIndex?.takeIf { it in values.indices }
                val displayAmount = if (activeReadoutIndex != null) values[activeReadoutIndex] else totalSpend
                val displayDateChip = activeReadoutIndex?.let { dates.getOrNull(it)?.format(labelFormatter) }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = com.spendtrack.app.domain.formatMaskedMoney(displayAmount, amountsHidden),
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (displayDateChip != null) {
                        Surface(
                            onClick = {
                                haptics.selection()
                                selectedIndex = null
                            },
                            shape = RoundedCornerShape(100),
                            color = colors.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = displayDateChip,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Reset selection",
                                    tint = colors.onSecondaryContainer,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(2.dp))
            }

            if (isFutureMonth) {
                Text("No transactions for $monthName", color = colors.onSurfaceVariant)
            } else if (values.all { it == 0L }) {
                Text(
                    text = if (isCurrentMonth) {
                        "No transactions in the last 7 days"
                    } else {
                        "No transactions in the final 7 days of $monthName"
                    },
                    color = colors.onSurfaceVariant,
                )
            } else {
                val shouldAnimate = remember(reducedMotion) {
                    !reducedMotion && ChartAnimationState.shouldAnimate("DailyTransactionBarChart")
                }
                val dayInitials = remember(dates) {
                    dates.map { it.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()) }
                }

                SmoothLineAreaChart(
                    values = values,
                    xLabels = dayInitials,
                    maxValuePaise = maxValue,
                    selectedIndex = selectedIndex,
                    anchorIndex = values.lastIndex,
                    onTapIndex = { clicked ->
                        selectedIndex = if (selectedIndex == clicked) null else clicked
                    },
                    onScrubIndex = { scrubbed ->
                        selectedIndex = scrubbed
                    },
                    shouldAnimateEntrance = shouldAnimate,
                    entranceAnimKey = values,
                    reducedMotion = reducedMotion,
                    chartHeight = 152.dp,
                    amountsHidden = amountsHidden,
                )
            }
        }
    }
}
