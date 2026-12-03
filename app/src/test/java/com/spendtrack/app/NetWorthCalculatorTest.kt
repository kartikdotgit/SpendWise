package com.spendtrack.app

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

class NetWorthCalculatorTest {

    private fun readMainSource(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/$relativePath"),
            File("app/src/main/java/com/spendtrack/app/$relativePath")
        )
        return candidates.first { it.exists() }.readText()
    }

    @Test
    fun testBreakdownComputesAssetsLiabilitiesAndNetWorthConsistently() {
        val accounts = listOf(
            AccountEntity(id = 1L, name = "HDFC Bank", balancePaise = 80_000_00L, minimumBalancePaise = 10_000_00L),
            AccountEntity(id = 2L, name = "Slice SFB", balancePaise = 20_000_00L),
            AccountEntity(id = 3L, name = "ICICI Coral", balancePaise = 15_000_00L, isCreditCard = true),
            AccountEntity(id = 4L, name = "Overpaid Card", balancePaise = -2_000_00L, isCreditCard = true),
        )
        val fds = listOf(
            FixedDepositEntity(
                id = 1L,
                name = "FD 1",
                linkedAccountId = 1L,
                principalPaise = 50_000_00L,
                interestRateBps = 700,
                startDateEpochDay = LocalDate.of(2026, 1, 1).toEpochDay(),
                maturityDateEpochDay = LocalDate.of(2027, 1, 1).toEpochDay(),
                maturityAmountPaise = 53_500_00L,
                status = FixedDepositStatus.ACTIVE
            ),
            FixedDepositEntity(
                id = 2L,
                name = "Matured FD",
                linkedAccountId = 1L,
                principalPaise = 30_000_00L,
                interestRateBps = 650,
                startDateEpochDay = LocalDate.of(2025, 1, 1).toEpochDay(),
                maturityDateEpochDay = LocalDate.of(2026, 2, 1).toEpochDay(),
                maturityAmountPaise = 31_950_00L,
                status = FixedDepositStatus.MATURED
            ),
        )
        val loans = listOf(
            LoanEntity(
                id = 1L, name = "Car Loan", originalPrincipalPaise = 200_000_00L, currentOutstandingPaise = 25_000_00L,
                interestRateBps = 900, emiPaise = 5_000_00L, nextDueEpochDay = LocalDate.of(2026, 12, 5).toEpochDay(),
                remainingTenureMonths = 5, principalPaidPaise = 175_000_00L, interestPaidPaise = 10_000_00L,
                includeInNetWorth = true
            ),
            LoanEntity(
                id = 2L, name = "Excluded Education Loan", originalPrincipalPaise = 100_000_00L, currentOutstandingPaise = 40_000_00L,
                interestRateBps = 800, emiPaise = 2_000_00L, nextDueEpochDay = LocalDate.of(2026, 12, 10).toEpochDay(),
                remainingTenureMonths = 20, principalPaidPaise = 60_000_00L, interestPaidPaise = 5_000_00L,
                includeInNetWorth = false
            ),
        )
        val owed = listOf(
            // Yash net: +800 - 1100 = -300 (You owe 300)
            OwedEntity(id = 1L, personName = "Yash M.", amountPaise = 800_00L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 2L, personName = "yash m.", amountPaise = 1_100_00L, direction = OwedDirection.I_OWE),
            // Riya net: +2,000 (Owed to you 2,000)
            OwedEntity(id = 3L, personName = "Riya S.", amountPaise = 2_000_00L, direction = OwedDirection.OWED_TO_ME),
        )

        val today = LocalDate.of(2026, 11, 26)
        val breakdown = NetWorthCalculator.calculate(
            accounts = accounts,
            transactions = emptyList(),
            fixedDeposits = fds,
            loans = loans,
            owed = owed,
            selectedMonth = YearMonth.of(2026, 11),
            todayDate = today
        )

        assertEquals(100_000_00L, breakdown.cashTotalPaise)
        assertEquals(50_000_00L, breakdown.activeFdPrincipalPaise)
        assertEquals(2_000_00L, breakdown.owedToMeTotalPaise)
        assertEquals(152_000_00L, breakdown.totalAssetsPaise)

        assertEquals(15_000_00L, breakdown.creditCardDuesPaise)
        assertEquals(25_000_00L, breakdown.loansOutstandingPaise)
        assertEquals(300_00L, breakdown.iOweTotalPaise)
        assertEquals(40_300_00L, breakdown.totalLiabilitiesPaise)

        assertEquals(111_700_00L, breakdown.netWorthPaise)
        assertEquals(1, breakdown.excludedLoans.size)
        assertEquals(111_700_00L, breakdown.previousNetWorthPaise)
        assertEquals(0, breakdown.trend.percentage)
        assertTrue(breakdown.trend.isUp)
        assertTrue(breakdown.trend.isPositive)
    }

    @Test
    fun testMonthOverMonthTrendPositiveAndNegativeWithoutRepaymentOrSharedArtifacts() {
        val today = LocalDate.of(2026, 11, 26)
        // Cutoff = 2026-10-26
        val accounts = listOf(
            AccountEntity(id = 1L, name = "Bank", balancePaise = 110_000_00L),
            AccountEntity(id = 2L, name = "Card", balancePaise = 5_000_00L, isCreditCard = true),
        )
        val loans = listOf(
            LoanEntity(
                id = 1L, name = "Bike Loan", originalPrincipalPaise = 50_000_00L, currentOutstandingPaise = 10_000_00L,
                interestRateBps = 900, emiPaise = 2_000_00L, nextDueEpochDay = LocalDate.of(2026, 12, 1).toEpochDay(),
                remainingTenureMonths = 5, principalPaidPaise = 40_000_00L, interestPaidPaise = 2_000_00L,
                includeInNetWorth = true
            )
        )
        // Transactions after Oct 26:
        // 1. +20,000 salary on Nov 1 -> Net worth gained +20,000
        // 2. -5,000 loan repayment on Nov 5 -> Bank -5,000 AND Loan -5,000 (Net worth neutral)
        // 3. +5,000 card spend on Nov 10 -> Card dues +5,000 (Net worth lost -5,000)
        // 4. Shared expense -1,000 (myShare=400, sharedWith="Riya") -> Bank -1,000, Owed +600 (Net worth lost -400)
        // Total Net worth change since Oct 26 = +20,000 - 5,000 - 400 = +14,600
        val txs = listOf(
            TransactionEntity(
                id = 1L, dateEpochDay = LocalDate.of(2026, 11, 1).toEpochDay(),
                description = "Salary", amountPaise = 20_000_00L, categoryId = 1L, accountId = 1L, type = TransactionType.INCOME
            ),
            TransactionEntity(
                id = 2L, dateEpochDay = LocalDate.of(2026, 11, 5).toEpochDay(),
                description = "Loan Repayment", amountPaise = 5_000_00L, categoryId = 0L, accountId = 1L,
                type = TransactionType.EXPENSE, isExcludedFromCalculations = true, originalExpenseId = 1L, isLoanRepayment = true
            ),
            TransactionEntity(
                id = 3L, dateEpochDay = LocalDate.of(2026, 11, 10).toEpochDay(),
                description = "Shopping", amountPaise = 5_000_00L, categoryId = 2L, accountId = 2L, type = TransactionType.EXPENSE
            ),
            TransactionEntity(
                id = 4L, dateEpochDay = LocalDate.of(2026, 11, 15).toEpochDay(),
                description = "Dinner", amountPaise = 1_000_00L, mySharePaise = 400_00L, isShared = true,
                sharedWith = "Riya", categoryId = 2L, accountId = 1L, type = TransactionType.EXPENSE
            ),
        )
        val owed = listOf(
            OwedEntity(id = 1L, personName = "Riya", amountPaise = 600_00L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 4L)
        )

        // Current Net Worth = 110,000 + 600 - 5,000 - 10,000 = 95,600
        // Previous Net Worth on Oct 26:
        //   Bank: 110,000 - 20,000 + 5,000 + 1,000 = 96,000
        //   Card: 5,000 - 5,000 = 0
        //   Loan: 10,000 + 5,000 = 15,000
        //   Owed: 600 - 600 = 0
        //   Prev Net Worth = 96,000 + 0 + 0 - 0 - 15,000 = 81,000
        //   Delta = +14,600 -> +18% (14600 / 81000 = 18.02%)
        val positiveBreakdown = NetWorthCalculator.calculate(
            accounts = accounts,
            transactions = txs,
            fixedDeposits = emptyList(),
            loans = loans,
            owed = owed,
            selectedMonth = YearMonth.of(2026, 11),
            todayDate = today
        )
        assertEquals(95_600_00L, positiveBreakdown.netWorthPaise)
        assertEquals(81_000_00L, positiveBreakdown.previousNetWorthPaise)
        assertEquals(14_600_00L, positiveBreakdown.netWorthDeltaPaise)
        assertTrue(positiveBreakdown.trend.isUp)
        assertTrue(positiveBreakdown.trend.isPositive)
        assertEquals(18, positiveBreakdown.trend.percentage)

        // Decreasing net worth case: large card expense of ₹20,000 after Oct 26
        val dropBreakdown = NetWorthCalculator.calculate(
            accounts = listOf(AccountEntity(id = 1L, name = "Bank", balancePaise = 30_000_00L)),
            transactions = listOf(
                TransactionEntity(
                    id = 99L, dateEpochDay = LocalDate.of(2026, 11, 20).toEpochDay(),
                    description = "Medical", amountPaise = 20_000_00L, categoryId = 2L, accountId = 1L, type = TransactionType.EXPENSE
                )
            ),
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = emptyList(),
            selectedMonth = YearMonth.of(2026, 11),
            todayDate = today
        )
        // Current = 30,000, Prev = 50,000, Delta = -20,000 -> ▼ 40%
        assertEquals(30_000_00L, dropBreakdown.netWorthPaise)
        assertEquals(50_000_00L, dropBreakdown.previousNetWorthPaise)
        assertFalse(dropBreakdown.trend.isUp)
        assertFalse(dropBreakdown.trend.isPositive)
        assertEquals(40, dropBreakdown.trend.percentage)
    }

    @Test
    fun testNetWorthCardUiRemovesWalletBadgeAndAddsBreakdownAndTrend() {
        val appSource = readMainSource("ui/SpendTrackApp.kt")
        val dashboardSource = readMainSource("ui/screens/DashboardScreen.kt")

        // SummaryCard no longer renders the decorative wallet badge on Net Worth
        val summaryCardStart = dashboardSource.indexOf("private fun SummaryCard(")
        val summaryCardEnd = dashboardSource.indexOf("internal fun SmallMetric(")
        assertTrue(summaryCardStart >= 0 && summaryCardEnd > summaryCardStart)
        val summaryCardSource = dashboardSource.substring(summaryCardStart, summaryCardEnd)

        assertFalse(
            "Net Worth SummaryCard must remove AccountBalanceWallet badge",
            summaryCardSource.contains("AccountBalanceWallet")
        )
        assertTrue(
            "Net Worth SummaryCard must provide chevron navigation affordance",
            summaryCardSource.contains("KeyboardArrowRight")
        )
        assertTrue(
            "SummaryCard must render MetricTrendPill",
            summaryCardSource.contains("MetricTrendPill(")
        )
        assertTrue("SpendTrackApp must include NET_WORTH_BREAKDOWN overlay", appSource.contains("NET_WORTH_BREAKDOWN"))
        assertTrue("SpendTrackApp must open NetWorthBreakdownScreen", appSource.contains("NetWorthBreakdownScreen("))

        // Net Worth breakdown screen keeps only "How It's Calculated" section and omits itemized lists
        val breakdownScreen = readMainSource("ui/dashboard/NetWorthBreakdownScreen.kt")
        assertTrue(breakdownScreen.contains("\"How It's Calculated\""))
        assertFalse(breakdownScreen.contains("ExpressiveSectionTitle(\n                title = \"Cash & Bank Accounts\""))
        assertFalse(breakdownScreen.contains("ExpressiveSectionTitle(\n                    title = \"Active Fixed Deposits\""))
        assertFalse(breakdownScreen.contains("ExpressiveSectionTitle(\n                    title = \"Credit Card Dues\""))
        assertFalse(breakdownScreen.contains("ExpressiveSectionTitle(\n                    title = \"Loans\""))
        assertFalse(breakdownScreen.contains("ExpressiveSectionTitle(\n                    title = \"Owed to You\""))
    }

    @Test
    fun testHistoricalAccountsReverseFifoSettlementsSharedRecoveriesAndFdPrincipalMoves() {
        val today = LocalDate.of(2026, 11, 26)
        val cutoff = LocalDate.of(2026, 10, 26).toEpochDay()
        val bank = AccountEntity(id = 1L, name = "Bank", balancePaise = 100_000_00L)

        // Post-cutoff transactions:
        // 1. FIFO linked settlement (+9,000p, isExcluded = true, keepInAccountBalance = false, in settlementAllocations with affectedAccountBalance = true)
        // 2. Excluded-before-linking tx (+3,000p, affectedAccountBalance = false -> MUST NOT reverse)
        // 3. Shared recovery from settleOwed (+5,000p, isExcluded = true, originalExpenseId = 10L, isLoanRepayment = false)
        val txs = listOf(
            TransactionEntity(
                id = 101L,
                dateEpochDay = cutoff + 2,
                description = "Yash M.",
                amountPaise = 9_000L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.INCOME,
                isExcludedFromCalculations = true,
                keepInAccountBalance = false,
            ),
            TransactionEntity(
                id = 102L,
                dateEpochDay = cutoff + 3,
                description = "Excluded Linked",
                amountPaise = 3_000L,
                categoryId = 1L,
                accountId = 1L,
                type = TransactionType.INCOME,
                isExcludedFromCalculations = true,
                keepInAccountBalance = false,
            ),
            TransactionEntity(
                id = 103L,
                dateEpochDay = cutoff + 4,
                description = "Settlement from Riya",
                amountPaise = 5_000L,
                categoryId = 0L,
                accountId = 1L,
                type = TransactionType.INCOME,
                isExcludedFromCalculations = true,
                originalExpenseId = 10L,
                isLoanRepayment = false,
            ),
        )
        val allocations = listOf(
            SettlementAllocationEntity(
                id = 1L,
                settlementTransactionId = 101L,
                owedId = 1L,
                appliedPaise = 9_000L,
                personName = "Yash M.",
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = cutoff + 2,
                affectedAccountBalance = true,
            ),
            SettlementAllocationEntity(
                id = 2L,
                settlementTransactionId = 102L,
                owedId = 2L,
                appliedPaise = 3_000L,
                personName = "Sanket K.",
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = cutoff + 3,
                affectedAccountBalance = false,
            ),
        )
        val fds = listOf(
            // New active FD created after cutoff (-20,000_00L out of bank without tx)
            FixedDepositEntity(
                id = 1L,
                name = "New FD",
                linkedAccountId = 1L,
                principalPaise = 20_000_00L,
                interestRateBps = 700,
                startDateEpochDay = cutoff + 5,
                maturityDateEpochDay = cutoff + 400,
                maturityAmountPaise = 21_400_00L,
                status = FixedDepositStatus.ACTIVE,
                isExisting = false,
            ),
            // Existing FD opened before cutoff that matured after cutoff (+15,000_00L principal back to bank)
            FixedDepositEntity(
                id = 2L,
                name = "Matured Existing FD",
                linkedAccountId = 1L,
                principalPaise = 15_000_00L,
                interestRateBps = 700,
                startDateEpochDay = cutoff - 100,
                maturityDateEpochDay = cutoff + 6,
                maturityAmountPaise = 16_000_00L,
                status = FixedDepositStatus.MATURED,
                isExisting = true,
            ),
        )

        val historical = NetWorthCalculator.reconstructHistoricalAccounts(
            accounts = listOf(bank),
            transactions = txs,
            compareCutoffEpoch = cutoff,
            settlementAllocations = allocations,
            fixedDeposits = fds,
        ).single()

        // 100,000_00 - 90_00 (FIFO) - 50_00 (shared recovery) + 20,000_00 (new FD lock reversed) - 15,000_00 (matured FD principal reversed) = 104,860_00L
        assertEquals(104_860_00L, historical.balancePaise)

        // Verify previousNetWorthPaise also tracks historical FD principal (active 20k - 20k + 15k matured = 15k active at cutoff)
        val breakdown = NetWorthCalculator.calculate(
            accounts = listOf(bank),
            transactions = txs,
            fixedDeposits = fds,
            loans = emptyList(),
            owed = emptyList(),
            selectedMonth = YearMonth.from(today),
            todayDate = today,
            settlementAllocations = allocations,
        )
        // Current net worth = 100,000_00 + 20,000_00 = 120,000_00
        assertEquals(120_000_00L, breakdown.netWorthPaise)
        // Previous net worth = 104,860_00 + 15,000_00 = 119,860_00 (₹140 settlement/recovery net cash difference)
        assertEquals(119_860_00L, breakdown.previousNetWorthPaise)
    }
}
