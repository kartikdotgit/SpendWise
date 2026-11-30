package com.spendtrack.app

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.EffectiveInterestRate
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.SavingsInterestPeriods
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

class SliceSfbInterestEngineTest {

    @Test
    fun testVerifiedStatementCheckpoints_5_25Percent() {
        val rate525 = BigDecimal("5.25")

        // 04 Apr 2026: Rs 16,702.00 -> Rs 2.40
        assertEquals(
            BigDecimal("2.40"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("16702.00"),
                annualRatePercent = rate525,
                accrualDate = LocalDate.of(2026, 4, 4)
            )
        )
        assertEquals(
            240L,
            SavingsInterestCalculator.calculateNominalDailyInterestPaise(
                eodBalancePaise = 16702_00L,
                annualRateBps = 525,
                date = LocalDate.of(2026, 4, 4)
            )
        )

        // 06 Apr 2026: Rs 16,454.46 -> Rs 2.37
        assertEquals(
            BigDecimal("2.37"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("16454.46"),
                annualRatePercent = rate525,
                accrualDate = LocalDate.of(2026, 4, 6)
            )
        )

        // 08 May 2026 HALF_UP lower boundary: Rs 4,553.57 -> 0.6549655... -> Rs 0.65
        assertEquals(
            BigDecimal("0.65"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("4553.57"),
                annualRatePercent = rate525,
                accrualDate = LocalDate.of(2026, 5, 8)
            )
        )

        // 09 May 2026 HALF_UP upper boundary: Rs 4,554.22 -> 0.6550590... -> Rs 0.66
        assertEquals(
            BigDecimal("0.66"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("4554.22"),
                annualRatePercent = rate525,
                accrualDate = LocalDate.of(2026, 5, 9)
            )
        )
    }

    @Test
    fun testVerifiedStatementCheckpoints_5_50Percent() {
        val rate550 = BigDecimal("5.50")

        // 07 Oct 2026: Rs 13,681.27 -> Rs 2.06
        assertEquals(
            BigDecimal("2.06"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("13681.27"),
                annualRatePercent = rate550,
                accrualDate = LocalDate.of(2026, 10, 7)
            )
        )

        // 08 Oct 2026: Rs 13,906.60 -> Rs 2.10
        assertEquals(
            BigDecimal("2.10"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("13906.60"),
                annualRatePercent = rate550,
                accrualDate = LocalDate.of(2026, 10, 8)
            )
        )

        // 15 Oct 2026: Rs 17,809.81 -> Rs 2.68
        assertEquals(
            BigDecimal("2.68"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("17809.81"),
                annualRatePercent = rate550,
                accrualDate = LocalDate.of(2026, 10, 15)
            )
        )

        // 26 Nov 2026: Rs 531.32 -> Rs 0.08
        assertEquals(
            BigDecimal("0.08"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("531.32"),
                annualRatePercent = rate550,
                accrualDate = LocalDate.of(2026, 11, 26)
            )
        )
    }

    @Test
    fun testMinimumPostingCutoffAndNonPositiveBalances() {
        // 30 Jul 2026: Rs 0.52 @ 5.25% -> 0.00007479... -> Rs 0.00 (no entry posted)
        assertEquals(
            BigDecimal("0.00"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("0.52"),
                annualRatePercent = BigDecimal("5.25"),
                accrualDate = LocalDate.of(2026, 7, 30)
            )
        )
        assertEquals(
            0L,
            SavingsInterestCalculator.calculateNominalDailyInterestPaise(
                eodBalancePaise = 52L,
                annualRateBps = 525,
                date = LocalDate.of(2026, 7, 30)
            )
        )

        // Zero and negative EOD balances must return 0.00
        assertEquals(
            BigDecimal("0.00"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal.ZERO,
                annualRatePercent = BigDecimal("5.50"),
                accrualDate = LocalDate.of(2026, 11, 26)
            )
        )
        assertEquals(
            BigDecimal("0.00"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = BigDecimal("-5000.00"),
                annualRatePercent = BigDecimal("5.50"),
                accrualDate = LocalDate.of(2026, 11, 26)
            )
        )
        assertEquals(
            0L,
            SavingsInterestCalculator.calculateNominalDailyInterestPaise(
                eodBalancePaise = -500_00L,
                annualRateBps = 550,
                date = LocalDate.of(2026, 11, 26)
            )
        )
    }

    @Test
    fun testRateHistoryTransitionAndFutureRateDoesNotMutatePast() {
        val defaultHistory = SavingsInterestCalculator.defaultSliceRateSchedule()
        assertEquals(BigDecimal("5.25"), SavingsInterestCalculator.resolveEffectiveRatePercent(defaultHistory, LocalDate.of(2026, 4, 4)))
        assertEquals(BigDecimal("5.25"), SavingsInterestCalculator.resolveEffectiveRatePercent(defaultHistory, LocalDate.of(2026, 10, 6)))
        assertEquals(BigDecimal("5.50"), SavingsInterestCalculator.resolveEffectiveRatePercent(defaultHistory, LocalDate.of(2026, 10, 7)))
        assertEquals(BigDecimal("5.50"), SavingsInterestCalculator.resolveEffectiveRatePercent(defaultHistory, LocalDate.of(2026, 11, 26)))

        // Future rate change effective 01 Feb 2027 applies forward only
        val extendedHistory = defaultHistory + EffectiveInterestRate(
            effectiveFrom = LocalDate.of(2027, 2, 1),
            annualRatePercent = BigDecimal("5.75")
        )
        assertEquals(BigDecimal("5.25"), SavingsInterestCalculator.resolveEffectiveRatePercent(extendedHistory, LocalDate.of(2026, 10, 6)))
        assertEquals(BigDecimal("5.50"), SavingsInterestCalculator.resolveEffectiveRatePercent(extendedHistory, LocalDate.of(2026, 10, 7)))
        assertEquals(BigDecimal("5.50"), SavingsInterestCalculator.resolveEffectiveRatePercent(extendedHistory, LocalDate.of(2027, 1, 31)))
        assertEquals(BigDecimal("5.75"), SavingsInterestCalculator.resolveEffectiveRatePercent(extendedHistory, LocalDate.of(2027, 2, 1)))

        val sliceAccount = AccountEntity(
            id = 1L,
            name = "Slice SFB",
            bank = "Slice Small Finance Bank",
            balancePaise = 10000_00L,
            interestRateSchedule = SavingsInterestCalculator.serializeRateSchedule(extendedHistory)
        )
        assertEquals(BigDecimal("5.25"), SavingsInterestCalculator.effectiveRatePercentForDate(sliceAccount, LocalDate.of(2026, 10, 6)))
        assertEquals(BigDecimal("5.50"), SavingsInterestCalculator.effectiveRatePercentForDate(sliceAccount, LocalDate.of(2026, 10, 7)))
        assertEquals(BigDecimal("5.75"), SavingsInterestCalculator.effectiveRatePercentForDate(sliceAccount, LocalDate.of(2027, 2, 1)))
    }

    @Test
    fun testLeapYear366DayBasis_2028Vs2026() {
        val balance = BigDecimal("100000.00")
        val rate = BigDecimal("5.50")

        // 2026 has 365 days -> 100000 * 5.50 / 36500 = 15.068493... -> 15.07
        assertEquals(
            BigDecimal("15.07"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = balance,
                annualRatePercent = rate,
                accrualDate = LocalDate.of(2026, 2, 28)
            )
        )

        // 2028 is a leap year (366 days) -> 100000 * 5.50 / 36600 = 15.027322... -> 15.03
        assertEquals(
            BigDecimal("15.03"),
            SavingsInterestCalculator.calculateNominalDailyInterestRupees(
                eodBalanceRupees = balance,
                annualRatePercent = rate,
                accrualDate = LocalDate.of(2028, 2, 29)
            )
        )
    }

    @Test
    fun testNarrationAndStrictEodWithSignedBalances() {
        assertEquals(
            "Interest for 29-Nov-2026",
            SavingsInterestPeriods.sliceDailyDescription(LocalDate.of(2026, 11, 29))
        )
        assertEquals(
            LocalDate.of(2026, 11, 29),
            SavingsInterestCalculator.parseInterestDate("Interest for 29-Nov-2026")
        )
        assertEquals(
            LocalDate.of(2026, 11, 26),
            SavingsInterestCalculator.parseInterestDate("Interest Cr. for 26-Nov-2026")
        )
        assertTrue(SavingsInterestCalculator.isAutomatedInterestDescription("Interest for 29-Nov-2026"))
        assertTrue(SavingsInterestCalculator.isAutomatedInterestDescription("Interest Cr. for 26-Nov-2026"))
        assertEquals(
            "Interest for 29-Nov-2026",
            com.spendtrack.app.importer.normalization.MerchantNormalizer.normalize("Interest Cr. for 29-Nov-2026")
        )
        assertEquals(
            "Interest for 31-Aug-2026",
            com.spendtrack.app.importer.normalization.MerchantNormalizer.normalize("Daily interest cr. for 31-Aug-2026")
        )

        val t = LocalDate.of(2026, 11, 25).toEpochDay()
        val tPlus1 = LocalDate.of(2026, 11, 26).toEpochDay()
        // Current balance as of T+1 is Rs 1,500 after a Rs 1,000 income on T+1 and a Rs 300 expense on T
        val txs = listOf(
            TransactionEntity(id = 1L, dateEpochDay = t, description = "UPI", amountPaise = 300_00L, categoryId = 1L, accountId = 1L, type = TransactionType.EXPENSE),
            TransactionEntity(id = 2L, dateEpochDay = tPlus1, description = "Salary", amountPaise = 1000_00L, categoryId = 2L, accountId = 1L, type = TransactionType.INCOME)
        )
        val eodMap = SavingsInterestCalculator.reconstructDailyBalances(
            currentBalancePaise = 1500_00L,
            todayEpochDay = tPlus1,
            accountTransactions = txs,
            startEpochDay = t,
            endEpochDay = tPlus1
        )
        // EOD(T) excludes T+1 income
        assertEquals(500_00L, eodMap[t])
        assertEquals(1500_00L, eodMap[tPlus1])

        // Signed negative balance preserved (no clamping to 0)
        val negTxs = listOf(
            TransactionEntity(id = 3L, dateEpochDay = tPlus1, description = "Deposit", amountPaise = 1000_00L, categoryId = 2L, accountId = 1L, type = TransactionType.INCOME)
        )
        val negMap = SavingsInterestCalculator.reconstructDailyBalances(
            currentBalancePaise = 400_00L,
            todayEpochDay = tPlus1,
            accountTransactions = negTxs,
            startEpochDay = t,
            endEpochDay = tPlus1
        )
        assertEquals(-600_00L, negMap[t])
    }

    @Test
    fun testSliceFormulaUsesBigDecimalAndDynamicYearLengthInSource() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/data/local/SavingsInterestCalculator.kt"),
            File("app/src/main/java/com/spendtrack/app/data/local/SavingsInterestCalculator.kt")
        )
        val source = candidates.first { it.exists() }.readText()
        assertTrue(source.contains("Year.of(accrualDate.year).length()"))
        assertTrue(source.contains("fun calculateNominalDailyInterestRupees"))
        assertFalse(source.contains("subPaisaRemainder = 0.0\n    ): Long"))
    }
}
