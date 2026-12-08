package com.spendtrack.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class FixedDepositAndRecurringSchedulerTest {

    private inline fun <T> withRootLocale(block: () -> T): T {
        val prev = Locale.getDefault()
        return try {
            Locale.setDefault(Locale.ROOT)
            block()
        } finally {
            Locale.setDefault(prev)
        }
    }

    @Test
    fun fixedDepositCalculator_handlesCompoundingFrequenciesAndTenureBoundaries() {
        val start = LocalDate.of(2026, 1, 15)
        val oneYearEnd = LocalDate.of(2027, 1, 15)
        val principal = 100_000_00L // Rs 1,00,000.00
        val rateBps = 775 // 7.75%

        val quarterly = FixedDepositCalculator.calculateMaturityAmountPaise(
            principalPaise = principal,
            interestRateBps = rateBps,
            startDateEpochDay = start.toEpochDay(),
            maturityDateEpochDay = oneYearEnd.toEpochDay(),
            frequency = CompoundingFrequency.QUARTERLY,
        )
        // 100000 * (1 + 0.0775 / 4)^4 = 107978.1577... Rs -> 10797816 paise
        assertEquals(107_978_16L, quarterly)

        val monthly = FixedDepositCalculator.calculateMaturityAmountPaise(
            principalPaise = principal,
            interestRateBps = rateBps,
            startDateEpochDay = start.toEpochDay(),
            maturityDateEpochDay = oneYearEnd.toEpochDay(),
            frequency = CompoundingFrequency.MONTHLY,
        )
        val yearly = FixedDepositCalculator.calculateMaturityAmountPaise(
            principalPaise = principal,
            interestRateBps = rateBps,
            startDateEpochDay = start.toEpochDay(),
            maturityDateEpochDay = oneYearEnd.toEpochDay(),
            frequency = CompoundingFrequency.YEARLY,
        )
        assertEquals(107_750_00L, yearly)
        assertEquals(true, monthly > quarterly && quarterly > yearly)

        // Tenure boundary: exact month vs plus 1 day snaps to exact months
        assertEquals(1.0, FixedDepositCalculator.calculateTenureYears(start.toEpochDay(), oneYearEnd.toEpochDay()), 1e-9)
        assertEquals(
            1.0,
            FixedDepositCalculator.calculateTenureYears(start.toEpochDay(), oneYearEnd.plusDays(1).toEpochDay()),
            1e-9,
        )
        // Sub-month short FD uses exact day/365
        assertEquals(
            15.0 / 365.0,
            FixedDepositCalculator.calculateTenureYears(start.toEpochDay(), start.plusDays(15).toEpochDay()),
            1e-9,
        )
        // Zero / invalid guards
        assertEquals(principal, FixedDepositCalculator.calculateMaturityAmountPaise(principal, 0, start.toEpochDay(), oneYearEnd.toEpochDay()))
        assertEquals(principal, FixedDepositCalculator.calculateMaturityAmountPaise(principal, 700, oneYearEnd.toEpochDay(), start.toEpochDay()))
        assertEquals(0L, FixedDepositCalculator.calculateEstimatedInterestPaise(0L, 700, start.toEpochDay(), oneYearEnd.toEpochDay()))
    }

    @Test
    fun fixedDepositCalculator_formatMaturityAmount_roundsHalfUpWholeRupees() {
        assertEquals("₹1,07,978", FixedDepositCalculator.formatMaturityAmount(107_978_49L))
        assertEquals("₹1,07,979", FixedDepositCalculator.formatMaturityAmount(107_978_50L))
        assertEquals("₹0", FixedDepositCalculator.formatMaturityAmount(-500L))
    }

    @Test
    fun recurringScheduler_preservesMonthlyDay31AndLeapFeb29Anchors() {
        val jan31 = LocalDate.of(2026, 1, 31)
        val feb28 = RecurringTransactionScheduler.calculateNextOccurrence(jan31, jan31, RecurrenceFrequency.MONTHLY)
        assertEquals(LocalDate.of(2026, 2, 28), feb28)
        val mar31 = RecurringTransactionScheduler.calculateNextOccurrence(jan31, feb28, RecurrenceFrequency.MONTHLY)
        assertEquals(LocalDate.of(2026, 3, 31), mar31)
        val apr30 = RecurringTransactionScheduler.calculateNextOccurrence(jan31, mar31, RecurrenceFrequency.MONTHLY)
        assertEquals(LocalDate.of(2026, 4, 30), apr30)

        val leapStart = LocalDate.of(2028, 2, 29)
        val y2029 = RecurringTransactionScheduler.calculateNextOccurrence(leapStart, leapStart, RecurrenceFrequency.YEARLY)
        val y2030 = RecurringTransactionScheduler.calculateNextOccurrence(leapStart, y2029, RecurrenceFrequency.YEARLY)
        val y2031 = RecurringTransactionScheduler.calculateNextOccurrence(leapStart, y2030, RecurrenceFrequency.YEARLY)
        val y2032 = RecurringTransactionScheduler.calculateNextOccurrence(leapStart, y2031, RecurrenceFrequency.YEARLY)
        assertEquals(LocalDate.of(2029, 2, 28), y2029)
        assertEquals(LocalDate.of(2030, 2, 28), y2030)
        assertEquals(LocalDate.of(2031, 2, 28), y2031)
        assertEquals(LocalDate.of(2032, 2, 29), y2032)

        assertEquals(
            LocalDate.of(2026, 12, 9),
            RecurringTransactionScheduler.calculateNextOccurrence(jan31, LocalDate.of(2026, 12, 8), RecurrenceFrequency.DAILY),
        )
        assertEquals(
            LocalDate.of(2026, 12, 15),
            RecurringTransactionScheduler.calculateNextOccurrence(jan31, LocalDate.of(2026, 12, 8), RecurrenceFrequency.WEEKLY),
        )
    }

    @Test
    fun recurringScheduler_formatsOrdinalsAndEndDatesDeterministically() = withRootLocale {
        assertEquals(
            "Repeats daily",
            RecurringTransactionScheduler.formatRecurrenceSummary(RecurrenceFrequency.DAILY, LocalDate.of(2026, 12, 1)),
        )
        assertEquals(
            "Repeats monthly on the 11th",
            RecurringTransactionScheduler.formatRecurrenceSummary(RecurrenceFrequency.MONTHLY, LocalDate.of(2026, 12, 11)),
        )
        assertEquals(
            "Repeats monthly on the 21st",
            RecurringTransactionScheduler.formatRecurrenceSummary(RecurrenceFrequency.MONTHLY, LocalDate.of(2026, 12, 21)),
        )
        assertEquals(
            "Repeats monthly on the 22nd",
            RecurringTransactionScheduler.formatRecurrenceSummary(RecurrenceFrequency.MONTHLY, LocalDate.of(2026, 12, 22)),
        )
        assertEquals(
            "Repeats monthly on the 23rd until 31 Dec 2027",
            RecurringTransactionScheduler.formatRecurrenceSummary(
                RecurrenceFrequency.MONTHLY,
                LocalDate.of(2026, 12, 23),
                LocalDate.of(2027, 12, 31),
            ),
        )
    }
}
