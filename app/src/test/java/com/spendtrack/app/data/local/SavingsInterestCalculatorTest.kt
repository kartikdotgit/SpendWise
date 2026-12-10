package com.spendtrack.app.data.local

import com.spendtrack.app.testutil.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.abs

class SavingsInterestCalculatorTest {

    @Test
    fun sliceAccountPolicy_enforcesMainSliceRoutingAndAtomRestrictions() {
        val hdfc = TestFixtures.account(id = 1L, name = "HDFC Savings", bank = "HDFC")
        val sliceMain = TestFixtures.account(id = 2L, name = "Slice Savings", bank = "Slice", maskedNumber = "9012")
        val sliceAtomName = TestFixtures.account(id = 3L, name = "Slice Atom Secondary", bank = "Slice", maskedNumber = "")
        val sliceAtomPocket = TestFixtures.account(id = 4L, name = "Emergency Atom", bank = "Slice", isSliceAtom = true)
        val card = TestFixtures.account(id = 5L, name = "Slice Credit", bank = "Slice", isCreditCard = true)

        assertTrue(SliceAccountPolicy.isSliceAccount(sliceMain))
        assertTrue(SliceAccountPolicy.isSliceAccount(sliceAtomPocket))
        assertFalse(SliceAccountPolicy.isSliceAccount(card))
        assertFalse(SliceAccountPolicy.isSliceAccount(hdfc))

        assertTrue(SliceAccountPolicy.isMainSliceSavingsAccount(sliceMain))
        assertFalse(SliceAccountPolicy.isMainSliceSavingsAccount(sliceAtomPocket))

        val picked = SliceAccountPolicy.findPrimaryMainSliceAccount(
            listOf(sliceAtomPocket, sliceAtomName, sliceMain, hdfc),
            excludeAccountId = null,
            defaultAccountId = null,
        )
        assertEquals(sliceMain.id, picked?.id)

        val pickedDefault = SliceAccountPolicy.findPrimaryMainSliceAccount(
            listOf(sliceAtomName, sliceMain),
            defaultAccountId = sliceAtomName.id,
        )
        assertEquals(sliceAtomName.id, pickedDefault?.id)

        // Atom receiving restrictions
        assertFalse(SliceAccountPolicy.canReceiveTransaction(sliceAtomPocket, TransactionType.EXPENSE))
        assertFalse(SliceAccountPolicy.canReceiveTransaction(sliceAtomPocket, TransactionType.INCOME, isSystemInterest = false))
        assertTrue(SliceAccountPolicy.canReceiveTransaction(sliceAtomPocket, TransactionType.INCOME, isSystemInterest = true))
        assertFalse(SliceAccountPolicy.canReceiveTransaction(sliceAtomPocket, TransactionType.TRANSFER, sourceAccount = hdfc))
        assertFalse(SliceAccountPolicy.canReceiveTransaction(sliceAtomPocket, TransactionType.TRANSFER, sourceAccount = sliceAtomPocket))
        assertTrue(SliceAccountPolicy.canReceiveTransaction(sliceAtomPocket, TransactionType.TRANSFER, sourceAccount = sliceMain))

        val destsFromMain = SliceAccountPolicy.filterTransferDestinationAccounts(
            listOf(hdfc, sliceMain, sliceAtomPocket),
            sourceAccount = sliceMain,
        )
        assertEquals(listOf(hdfc.id, sliceAtomPocket.id), destsFromMain.map { it.id })

        val destsFromHdfc = SliceAccountPolicy.filterTransferDestinationAccounts(
            listOf(hdfc, sliceMain, sliceAtomPocket),
            sourceAccount = hdfc,
        )
        assertEquals(listOf(sliceMain.id), destsFromHdfc.map { it.id })
    }

    @Test
    fun savingsInterestPeriods_handlesDailyMonthlyAndQuarterlyBoundaries() {
        val date = LocalDate.of(2028, 2, 15) // leap year
        assertEquals(SavingsInterestPeriod(date, date), SavingsInterestPeriods.containing(date, InterestCreditFrequency.DAILY))
        assertEquals(
            SavingsInterestPeriod(LocalDate.of(2028, 2, 1), LocalDate.of(2028, 2, 29)),
            SavingsInterestPeriods.containing(date, InterestCreditFrequency.MONTHLY),
        )
        assertEquals(
            SavingsInterestPeriod(LocalDate.of(2028, 1, 1), LocalDate.of(2028, 3, 31)),
            SavingsInterestPeriods.containing(date, InterestCreditFrequency.QUARTERLY),
        )

        assertEquals(
            LocalDate.of(2026, 12, 7),
            SavingsInterestPeriods.lastCompletedThrough(LocalDate.of(2026, 12, 8), InterestCreditFrequency.DAILY),
        )
        assertEquals(
            LocalDate.of(2026, 11, 30),
            SavingsInterestPeriods.lastCompletedThrough(LocalDate.of(2026, 12, 8), InterestCreditFrequency.MONTHLY),
        )
        assertEquals(
            LocalDate.of(2026, 9, 30),
            SavingsInterestPeriods.lastCompletedThrough(LocalDate.of(2026, 12, 8), InterestCreditFrequency.QUARTERLY),
        )
        assertEquals("Interest for 08-Dec-2026", SavingsInterestPeriods.sliceDailyDescription(LocalDate.of(2026, 12, 8)))
    }

    @Test
    fun rateScheduleAndSliceRepoTransition_resolvesPreAndPostOct2026Rates() {
        val sliceAcc = TestFixtures.account(
            id = 1L,
            name = "Slice Savings",
            bank = "Slice",
            interestRateBps = 525,
            interestCreditFrequency = "DAILY",
        )
        assertEquals(525, SavingsInterestCalculator.effectiveRateBpsForDate(sliceAcc, LocalDate.of(2026, 10, 6)))
        assertEquals(550, SavingsInterestCalculator.effectiveRateBpsForDate(sliceAcc, LocalDate.of(2026, 10, 7)))
        assertEquals(BigDecimal("5.50"), SavingsInterestCalculator.effectiveRatePercentForDate(sliceAcc, LocalDate.of(2026, 10, 8)))

        val updatedSchedule = SavingsInterestCalculator.upsertRateScheduleEntry(
            existingSerialized = "",
            effectiveDate = LocalDate.of(2026, 11, 1),
            annualRateBps = 600,
        )
        val parsed = SavingsInterestCalculator.parseRateSchedule(updatedSchedule)
        assertEquals(3, parsed.size)
        val overridden = sliceAcc.copy(interestRateSchedule = updatedSchedule)
        assertEquals(525, SavingsInterestCalculator.effectiveRateBpsForDate(overridden, LocalDate.of(2026, 10, 6)))
        assertEquals(550, SavingsInterestCalculator.effectiveRateBpsForDate(overridden, LocalDate.of(2026, 10, 15)))
        assertEquals(600, SavingsInterestCalculator.effectiveRateBpsForDate(overridden, LocalDate.of(2026, 11, 1)))

        val creditCard = TestFixtures.account(id = 2L, isCreditCard = true, interestRateBps = 500)
        assertEquals(0, SavingsInterestCalculator.effectiveRateBpsForDate(creditCard, LocalDate.of(2026, 12, 8)))
    }

    @Test
    fun nominalAndSubPaisaInterestMath_respectsThresholdLeapYearsAndBoundedCarryover() {
        // Below ₹0.01 threshold returns 0.00
        assertEquals(
            0L,
            SavingsInterestCalculator.calculateNominalDailyInterestPaise(1_00L, 550, LocalDate.of(2026, 12, 8)),
        )
        // ₹1,00,000 @ 5.50% in non-leap year 2026 (365 days) = 100000 * 5.50 / 36500 = 15.06849 -> 15.07 -> 1507 paise
        assertEquals(
            1507L,
            SavingsInterestCalculator.calculateNominalDailyInterestPaise(100_000_00L, 550, LocalDate.of(2026, 12, 8)),
        )
        // Leap year 2028 (366 days) = 100000 * 5.50 / 36600 = 15.02732 -> 15.03 -> 1503 paise
        assertEquals(
            1503L,
            SavingsInterestCalculator.calculateNominalDailyInterestPaise(100_000_00L, 550, LocalDate.of(2028, 2, 29)),
        )

        // Sub-paisa carryover: 10000 paise (Rs 100) @ 5.00% over 365 days = 1.369863 paise/day -> 500 paise/yr
        var rem = 0.0
        var total = 0L
        for (day in 1..365) {
            val (payout, nextRem) = SavingsInterestCalculator.calculateDailyInterestPaise(
                balancePaise = 10_000L,
                interestRateBps = 500,
                daysInYear = 365,
                subPaisaRemainder = rem,
            )
            assertTrue(abs(nextRem) <= 0.5 + 1e-9)
            total += payout
            rem = nextRem
        }
        assertEquals(500L, total)

        val hdfc = TestFixtures.account(id = 10L, name = "HDFC", bank = "HDFC", interestRateBps = 350)
        val afterExisting = SavingsInterestCalculator.calculateSubPaisaRemainderAfterExistingCredit(
            balancePaise = 100_000_00L,
            account = hdfc,
            accrualDate = LocalDate.of(2026, 12, 1),
            existingAmountPaise = 959L,
        )
        assertTrue(afterExisting in -0.5..0.5)
    }

    @Test
    fun balanceReconstructionPropagationAndDuplicateDetection_workDeterministically() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 2).toEpochDay()
        val d3 = LocalDate.of(2026, 12, 3).toEpochDay()
        val today = LocalDate.of(2026, 12, 4).toEpochDay()

        // Dec 1 EOD = 10,000; Dec 2 expense -2,000 -> 8,000;
        // Dec 3 income +5,000 and legacy incoming transfer +4,000 -> 17,000.
        val txs = listOf(
            TestFixtures.tx(id = 1L, accountId = 1L, dateEpochDay = d2, amountPaise = 2_000L, type = TransactionType.EXPENSE),
            TestFixtures.tx(id = 2L, accountId = 1L, dateEpochDay = d3, amountPaise = 5_000L, type = TransactionType.INCOME),
            TestFixtures.tx(id = 3L, accountId = 1L, destinationAccountId = 1L, dateEpochDay = d3, amountPaise = 1_000L, type = TransactionType.TRANSFER),
            // Legacy single-leg transfer (destinationAccountId = null) must not cause sign inversion
            TestFixtures.tx(id = 4L, accountId = 1L, destinationAccountId = null, dateEpochDay = d3, amountPaise = 4_000L, type = TransactionType.TRANSFER),
        )
        val reconstructed = SavingsInterestCalculator.reconstructDailyBalances(
            currentBalancePaise = 17_000L,
            todayEpochDay = today,
            accountTransactions = txs,
            startEpochDay = d1,
            endEpochDay = d3,
        ).toMutableMap()
        assertEquals(10_000L, reconstructed[d1])
        assertEquals(8_000L, reconstructed[d2])
        assertEquals(17_000L, reconstructed[d3])

        SavingsInterestCalculator.propagateCreditedInterest(reconstructed, postDateEpochDay = d2, throughEpochDay = d3, interestPaise = 150L)
        assertEquals(10_000L, reconstructed[d1])
        assertEquals(8_150L, reconstructed[d2])
        assertEquals(17_150L, reconstructed[d3])

        // Duplicate detection & accrual date parsing
        val stmtInterest = TestFixtures.tx(
            id = 4L,
            accountId = 1L,
            dateEpochDay = d2,
            description = "Interest Cr. for 01-Dec-2026",
            type = TransactionType.INCOME,
            amountPaise = 1500L,
        )
        assertEquals(LocalDate.of(2026, 12, 1), SavingsInterestCalculator.extractAccrualDate(stmtInterest, InterestCreditFrequency.DAILY))
        assertTrue(
            SavingsInterestCalculator.isDuplicateInterest(
                tx = stmtInterest,
                accountId = 1L,
                date = LocalDate.of(2026, 12, 1),
                frequency = InterestCreditFrequency.DAILY,
                periodDescription = "Interest for 01-Dec-2026",
            ),
        )
        assertFalse(
            SavingsInterestCalculator.isDuplicateInterest(
                tx = stmtInterest.copy(type = TransactionType.EXPENSE),
                accountId = 1L,
                date = LocalDate.of(2026, 12, 1),
                frequency = InterestCreditFrequency.DAILY,
                periodDescription = "Interest for 01-Dec-2026",
            ),
        )
        assertNull(SavingsInterestCalculator.parseInterestDate("Salary for Dec 2026"))
    }
}
