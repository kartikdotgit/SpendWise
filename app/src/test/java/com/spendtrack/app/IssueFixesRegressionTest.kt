package com.spendtrack.app

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingChartsCalculator
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.Locale

class IssueFixesRegressionTest {

    private fun readMainSource(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/$relativePath"),
            File("app/src/main/java/com/spendtrack/app/$relativePath")
        )
        return candidates.first { it.exists() }.readText()
    }

    @Test
    fun testPersonalLedgerConsolidatesMultipleEntriesAndSettledDuplicatesPerPerson() {
        val entries = listOf(
            OwedEntity(id = 1L, personName = "Yash M.", amountPaise = 80_00L, direction = OwedDirection.OWED_TO_ME, note = "Lunch", sourceTransactionId = 10L),
            OwedEntity(id = 2L, personName = "yash m.", amountPaise = 110_00L, direction = OwedDirection.I_OWE, note = "Dinner", sourceTransactionId = 15L),
            OwedEntity(id = 3L, personName = "Yash M.", amountPaise = 0L, direction = OwedDirection.OWED_TO_ME, note = "Coffee", sourceTransactionId = 8L, originalAmountPaise = 50_00L, repaidAmountPaise = 50_00L),
            OwedEntity(id = 4L, personName = "Yash M.", amountPaise = 0L, direction = OwedDirection.I_OWE, note = "Snacks", sourceTransactionId = 9L, originalAmountPaise = 40_00L, repaidAmountPaise = 40_00L),
            OwedEntity(id = 5L, personName = "Riya S.", amountPaise = 0L, direction = OwedDirection.OWED_TO_ME, note = "Cab", originalAmountPaise = 100_00L, repaidAmountPaise = 100_00L),
            OwedEntity(id = 6L, personName = "Riya S.", amountPaise = 0L, direction = OwedDirection.I_OWE, note = "Movie", originalAmountPaise = 200_00L, repaidAmountPaise = 200_00L),
        )

        val consolidated = PersonalLedgerCalculator.consolidateByPerson(entries)
        assertEquals(2, consolidated.size)

        val yash = consolidated[0]
        assertEquals("Yash M.", yash.displayName)
        assertEquals(OwedDirection.I_OWE, yash.netDirection)
        assertEquals(30_00L, yash.netAmountPaise)
        assertEquals(-30_00L, yash.netSignedPaise)
        assertEquals(4, yash.entries.size)
        assertEquals(2, yash.pendingEntryCount)
        assertEquals(2, yash.settledEntryCount)

        val riya = consolidated[1]
        assertEquals("Riya S.", riya.displayName)
        assertNull(riya.netDirection)
        assertEquals(0L, riya.netAmountPaise)
        assertEquals(2, riya.entries.size)
        assertEquals(0, riya.pendingEntryCount)

        val (owedToMe, iOwe) = PersonalLedgerCalculator.calculateTotals(consolidated)
        assertEquals(0L, owedToMe)
        assertEquals(30_00L, iOwe)
    }

    @Test
    fun testPersonalLedgerDetectsEqualSquareOffBalancesAndExcludesSettled() {
        val entries = listOf(
            OwedEntity(id = 1L, personName = "Bikram S.", amountPaise = 0L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 50_00L, repaidAmountPaise = 50_00L),
            OwedEntity(id = 2L, personName = "Asha K.", amountPaise = 60_00L, direction = OwedDirection.OWED_TO_ME, note = "Lunch", originalAmountPaise = 60_00L),
            OwedEntity(id = 3L, personName = "asha k.", amountPaise = 40_00L, direction = OwedDirection.OWED_TO_ME, note = "Auto", originalAmountPaise = 40_00L),
            OwedEntity(id = 4L, personName = "Asha K.", amountPaise = 100_00L, direction = OwedDirection.I_OWE, note = "Movie", originalAmountPaise = 100_00L),
            OwedEntity(id = 5L, personName = "Asha K.", amountPaise = 0L, direction = OwedDirection.I_OWE, note = "Old coffee", originalAmountPaise = 30_00L, repaidAmountPaise = 30_00L),
            OwedEntity(id = 6L, personName = "Charu D.", amountPaise = 120_00L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 120_00L),
            OwedEntity(id = 7L, personName = "Charu D.", amountPaise = 100_00L, direction = OwedDirection.I_OWE, originalAmountPaise = 100_00L),
        )

        val consolidated = PersonalLedgerCalculator.consolidateByPerson(entries)
        assertEquals(3, consolidated.size)

        // Pending/square-off entries appear before fully settled entries
        assertEquals("Charu D.", consolidated[0].displayName)
        assertFalse(consolidated[0].canSquareOff)
        assertEquals(120_00L, consolidated[0].pendingOwedToMePaise)
        assertEquals(100_00L, consolidated[0].pendingIOwePaise)

        val asha = consolidated[1]
        assertEquals("Asha K.", asha.displayName)
        assertEquals(0L, asha.netAmountPaise)
        assertNull(asha.netDirection)
        assertEquals(100_00L, asha.pendingOwedToMePaise)
        assertEquals(100_00L, asha.pendingIOwePaise)
        assertTrue(asha.canSquareOff)
        assertEquals(3, asha.pendingEntryCount)
        assertEquals(1, asha.settledEntryCount)

        val bikram = consolidated[2]
        assertEquals("Bikram S.", bikram.displayName)
        assertEquals(0L, bikram.pendingOwedToMePaise)
        assertEquals(0L, bikram.pendingIOwePaise)
        assertFalse(bikram.canSquareOff)
    }

    @Test
    fun testSliceRepoLinkedRateScheduleNominalFormulaRoundingAndThreshold() {
        val sliceAccount = AccountEntity(
            id = 1L,
            name = "Slice SFB - 7164",
            balancePaise = 396_123L,
            interestRateBps = 550,
            interestCreditFrequency = "DAILY"
        )

        // 5.25% before 7 Oct 2026; 5.50% effective 7 Oct 2026
        assertEquals(525, SavingsInterestCalculator.effectiveRateBpsForDate(sliceAccount, LocalDate.of(2026, 9, 1)))
        assertEquals(525, SavingsInterestCalculator.effectiveRateBpsForDate(sliceAccount, LocalDate.of(2026, 10, 6)))
        assertEquals(550, SavingsInterestCalculator.effectiveRateBpsForDate(sliceAccount, LocalDate.of(2026, 10, 7)))

        // Actual Slice statement checks at 5.25% (HALF_UP vs FLOOR):
        // ₹3,961.23 -> 0.5697 -> ₹0.57 (57p); FLOOR would give 56p
        assertEquals(57L, SavingsInterestCalculator.calculateNominalDailyInterestPaise(396_123L, 525, LocalDate.of(2026, 8, 31)))
        // ₹4,446.37 -> 0.6395 -> ₹0.64 (64p)
        assertEquals(64L, SavingsInterestCalculator.calculateNominalDailyInterestPaise(444_637L, 525, LocalDate.of(2026, 9, 2)))
        // ₹6,387.06 -> 0.9186 -> ₹0.92 (92p)
        assertEquals(92L, SavingsInterestCalculator.calculateNominalDailyInterestPaise(638_706L, 525, LocalDate.of(2026, 9, 5)))
        // ₹5,559.26 -> 0.7996 -> ₹0.80 (80p)
        assertEquals(80L, SavingsInterestCalculator.calculateNominalDailyInterestPaise(555_926L, 525, LocalDate.of(2026, 9, 10)))

        // Below ₹0.01 threshold (< 0.5 paisa): skip posting
        assertEquals(0L, SavingsInterestCalculator.calculateNominalDailyInterestPaise(3_000L, 550, LocalDate.of(2026, 11, 1)))
        // Leap year (2028 has 366 days): ₹100,000 * 5.50% / 366 = 1502.73p -> 1503p vs 365 days -> 1507p
        assertEquals(1503L, SavingsInterestCalculator.calculateNominalDailyInterestPaise(10_000_000L, 550, LocalDate.of(2028, 2, 29)))
    }

    @Test
    fun testSliceReconstructDailyBalancesExcludesDayPlusOneFutureTransactions() {
        val day15 = LocalDate.of(2026, 11, 15).toEpochDay()
        val day16 = LocalDate.of(2026, 11, 16).toEpochDay()
        val day17 = LocalDate.of(2026, 11, 17).toEpochDay()
        val txs = listOf(
            TransactionEntity(id = 1L, dateEpochDay = day17, description = "Day 17 deposit", amountPaise = 500_00L, categoryId = 1L, accountId = 1L, type = TransactionType.INCOME)
        )
        // Balance on day17 (today) includes +₹500 added on day17; day16 EOD must exclude day17.
        val reconstructed = SavingsInterestCalculator.reconstructDailyBalances(
            currentBalancePaise = 1_500_00L,
            todayEpochDay = day17,
            accountTransactions = txs,
            startEpochDay = day15,
            endEpochDay = day17
        )
        assertEquals(1_000_00L, reconstructed[day15])
        assertEquals(1_000_00L, reconstructed[day16])
        assertEquals(1_500_00L, reconstructed[day17])
    }

    @Test
    fun testSpendingYearHeadingUsesFullFinancialYearRangeAndCategorySplitAllPeriodCapitalized() {
        val analytics = SpendingChartsCalculator.computeAnalytics(
            transactions = emptyList(),
            categories = emptyList(),
            period = SpendingChartPeriod.YEAR,
            offset = 0,
            today = LocalDate.of(2026, 11, 26),
            locale = Locale.US
        )
        assertEquals("FY 2022-23 to FY 2026-27", analytics.headerTitle)

        val analyticsCardSource = readMainSource("ui/charts/SpendingAnalyticsCard.kt")
        assertTrue(analyticsCardSource.contains("\"All Period\""))
        assertFalse(analyticsCardSource.contains("\"All period\""))

        val chartsCalcSource = readMainSource("ui/charts/SpendingChartsCalculator.kt")
        assertTrue(chartsCalcSource.contains("FY \$firstStart-\$firstEnd2 to FY \$lastStart-\$lastEnd2"))
    }

    @Test
    fun testSpendTrackAppIssueFixesUiAndLabels() {
        val appSource = listOf(
            "ui/SpendTrackApp.kt",
            "ui/screens/SpendingScreen.kt",
            "ui/screens/LedgerAndLoansScreens.kt",
        ).joinToString("\n", transform = ::readMainSource)

        // Issue 4 + queued request: Excluded & Not counted labels removed from transaction log
        assertFalse(appSource.contains("\"Excluded from calculations\""))
        assertFalse(appSource.contains("\"Not counted as income\""))

        // Issue 5: Empty current week filter prompt and single-tap reveal when < 10 matching past items exist
        assertTrue(appSource.contains("\"No transactions in current week\""))
        assertTrue(appSource.contains("Show Past Transactions (\${visible.size})"))

        // Issue 1: Person ledger consolidation, drill-down screen, and original transaction navigation
        assertTrue(appSource.contains("PersonLedgerDetailScreen("))
        assertTrue(appSource.contains("PersonalLedgerCalculator.consolidateByPerson"))
        assertTrue(appSource.contains("View Original"))
        assertTrue(appSource.contains("onNavigateToOriginalTransaction"))

        // Mutual zero-net square-off flow
        assertTrue(appSource.contains("SquareOffConfirmDialog("))
        assertTrue(appSource.contains("viewModel::squareOffPerson"))
        assertTrue(appSource.contains("\"Square Off\""))
        assertTrue(appSource.contains("\"Square Off Balances\""))
        assertTrue(appSource.contains("\"Ready to Square Off\""))
    }
}
