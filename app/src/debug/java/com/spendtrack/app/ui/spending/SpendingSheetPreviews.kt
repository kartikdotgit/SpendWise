package com.spendtrack.app.ui.spending

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.theme.SpendTrackTheme
import java.time.LocalDate

private val previewAccounts = listOf(
    AccountEntity(id = 1L, name = "HDFC Savings", bank = "HDFC", maskedNumber = "4821", balancePaise = 85_000_00L),
    AccountEntity(id = 2L, name = "ICICI Coral", bank = "ICICI", maskedNumber = "9012", isCreditCard = true, balancePaise = 14_200_00L),
    AccountEntity(id = 3L, name = "Cash Wallet", bank = "Wallet", balancePaise = 4_000_00L),
)

private val previewFilterState = SpendingFilterState(
    kindMode = SpendingKindMode.EXPENSE,
    selectedAccountIds = setOf(1L),
    amountRange = SpendingAmountPreset.BETWEEN_100_500.range,
    includeRoundOffs = true,
)

private fun previewPeriodOptions(today: LocalDate): List<PeriodOptionSummary> {
    val currentMonth = SpendingPeriodFilter.default()
    val currentYear = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.YEAR, 0)
    return listOf(
        PeriodOptionSummary(
            id = "p0",
            label = currentMonth.headerTitle(today),
            subtitle = "This month",
            filter = currentMonth,
            transactionCount = 18,
            totalAmountPaise = 14_580_00L,
            isSelected = true,
        ),
        PeriodOptionSummary(
            id = "p1",
            label = "Last 7 Days",
            subtitle = "7 days to today",
            filter = SpendingPeriodFilter.Last7Days,
            transactionCount = 5,
            totalAmountPaise = 3_240_00L,
            isSelected = false,
        ),
        PeriodOptionSummary(
            id = "p2",
            label = "Last 30 Days",
            subtitle = "Rolling 30 days",
            filter = SpendingPeriodFilter.Last30Days,
            transactionCount = 22,
            totalAmountPaise = 16_920_00L,
            isSelected = false,
        ),
        PeriodOptionSummary(
            id = "p3",
            label = "This Week",
            subtitle = "Weekly",
            filter = SpendingPeriodFilter.ChartBucket(SpendingChartPeriod.WEEK, 0),
            transactionCount = 4,
            totalAmountPaise = 2_180_00L,
            isSelected = false,
        ),
        PeriodOptionSummary(
            id = "p4",
            label = currentYear.headerTitle(today),
            subtitle = "Financial year",
            filter = currentYear,
            transactionCount = 124,
            totalAmountPaise = 1_48_900_00L,
            isSelected = false,
        ),
        PeriodOptionSummary(
            id = "p5",
            label = "All Dates",
            subtitle = "Complete history",
            filter = SpendingPeriodFilter.AllDates,
            transactionCount = 210,
            totalAmountPaise = 2_35_000_00L,
            isSelected = false,
        ),
    )
}

@Composable
private fun FiltersSheetPreviewHost(
    darkTheme: Boolean,
    trueBlack: Boolean,
) {
    SpendTrackTheme(
        darkTheme = darkTheme,
        dynamicColor = false,
        trueBlack = trueBlack,
    ) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            SpendingFiltersSheetContent(
                filterState = previewFilterState,
                accounts = previewAccounts,
                accountMatchCounts = mapOf(1L to 12, 2L to 6, 3L to 2, NON_CASH_ACCOUNT_FILTER_ID to 1),
                matchingTransactionCount = 12,
                hasRoundOffs = true,
                expenseScopeCount = 18,
                onSelectKindMode = {},
                onToggleAccount = {},
                onAmountRangeChange = {},
                onIncludeRoundOffsChange = {},
                onResetSecondaryFilters = {},
                onDismiss = {},
            )
        }
    }
}

@Composable
private fun PeriodSheetPreviewHost(
    darkTheme: Boolean,
    trueBlack: Boolean,
) {
    val today = LocalDate.of(2026, 12, 17)
    SpendTrackTheme(
        darkTheme = darkTheme,
        dynamicColor = false,
        trueBlack = trueBlack,
    ) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            SpendingPeriodSheetContent(
                options = previewPeriodOptions(today),
                currentPeriod = SpendingPeriodFilter.default(),
                kindMode = SpendingKindMode.EXPENSE,
                hasActiveSecondaryOrSearchFilters = false,
                amountsHidden = false,
                today = today,
                onSelectPeriod = {},
                onOpenCustomRange = {},
                onDismiss = {},
            )
        }
    }
}

@Preview(name = "Filters Sheet · Light", widthDp = 392, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun FiltersSheetLightPreview() = FiltersSheetPreviewHost(darkTheme = false, trueBlack = false)

@Preview(name = "Filters Sheet · Dark", widthDp = 392, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FiltersSheetDarkPreview() = FiltersSheetPreviewHost(darkTheme = true, trueBlack = false)

@Preview(name = "Filters Sheet · OLED", widthDp = 392, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FiltersSheetOledPreview() = FiltersSheetPreviewHost(darkTheme = true, trueBlack = true)

@Preview(name = "Period Sheet · Light", widthDp = 392, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun PeriodSheetLightPreview() = PeriodSheetPreviewHost(darkTheme = false, trueBlack = false)

@Preview(name = "Period Sheet · Dark", widthDp = 392, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PeriodSheetDarkPreview() = PeriodSheetPreviewHost(darkTheme = true, trueBlack = false)

@Preview(name = "Period Sheet · OLED", widthDp = 392, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PeriodSheetOledPreview() = PeriodSheetPreviewHost(darkTheme = true, trueBlack = true)
