package com.spendtrack.app.ui.ledger

import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.testutil.TestFixtures
import com.spendtrack.app.ui.formatDdMmmYyyy
import com.spendtrack.app.ui.formatEpochDate
import com.spendtrack.app.ui.formatFullEpochDate
import com.spendtrack.app.ui.formatIndianMoney
import com.spendtrack.app.ui.formatIndianTrimmedMoney
import com.spendtrack.app.ui.formatIndianWholeRupees
import com.spendtrack.app.ui.formatPaiseInput
import com.spendtrack.app.ui.money
import com.spendtrack.app.ui.parsePaise
import com.spendtrack.app.ui.parsePercentBps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class LedgerMatchersAndFormattingTest {

    @Test
    fun personalLedgerCalculator_consolidatesLinkedSettlementsDirectionsSquareOffAndTotals() {
        assertEquals("rohan sharma", PersonalLedgerCalculator.normalizePersonKey("  Rohan   SHARMA "))

        val entries = listOf(
            // Rohan: owed 1,000, settled 400 -> net OWED_TO_ME 600
            OwedEntity(id = 1L, personName = "Rohan  Sharma", amountPaise = 1_000_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 100L),
            OwedEntity(id = 2L, personName = "rohan sharma", amountPaise = 400_00L, direction = OwedDirection.OWED_TO_ME, isSettlement = true, linkedTransactionId = 50L, dateEpochDay = 105L),
            // Meera: IOUs on both sides cancel out (500 == 500), NO linked settlements -> canSquareOff = true
            OwedEntity(id = 3L, personName = "Meera", amountPaise = 500_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 100L),
            OwedEntity(id = 4L, personName = "Meera", amountPaise = 500_00L, direction = OwedDirection.I_OWE, dateEpochDay = 101L),
            // Vikram: I owe 900, settled 1,200 (over-settled flip -> OWED_TO_ME 300)
            OwedEntity(id = 5L, personName = "Vikram", amountPaise = 900_00L, direction = OwedDirection.I_OWE, dateEpochDay = 90L),
            OwedEntity(id = 6L, personName = "Vikram", amountPaise = 1_200_00L, direction = OwedDirection.I_OWE, isSettlement = true, linkedTransactionId = 51L, dateEpochDay = 95L),
            // Kabir: I owe 400 pure
            OwedEntity(id = 7L, personName = "Kabir", amountPaise = 400_00L, direction = OwedDirection.I_OWE, dateEpochDay = 80L),
            // Settled via linked tx -> 0 balance, NOT canSquareOff -> excluded from filterActive
            OwedEntity(id = 8L, personName = "Zoya", amountPaise = 200_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = 80L),
            OwedEntity(id = 9L, personName = "Zoya", amountPaise = 200_00L, direction = OwedDirection.OWED_TO_ME, isSettlement = true, linkedTransactionId = 52L, dateEpochDay = 85L),
        )

        val summaries = PersonalLedgerCalculator.consolidateByPerson(entries)
        assertEquals(listOf("Rohan  Sharma", "Kabir", "Vikram", "Meera", "Zoya"), summaries.map { it.displayName })

        val rohan = summaries.first { it.normalizedName == "rohan sharma" }
        assertEquals(600_00L, rohan.netSignedPaise)
        assertEquals(OwedDirection.OWED_TO_ME, rohan.netDirection)
        assertEquals(1, rohan.pendingEntryCount)
        assertEquals(1, rohan.settledEntryCount)

        val meera = summaries.first { it.normalizedName == "meera" }
        assertEquals(0L, meera.netAmountPaise)
        assertNull(meera.netDirection)
        assertTrue(meera.canSquareOff)

        val vikram = summaries.first { it.normalizedName == "vikram" }
        assertEquals(OwedDirection.OWED_TO_ME, vikram.netDirection)
        assertEquals(300_00L, vikram.netAmountPaise)

        val zoya = summaries.first { it.normalizedName == "zoya" }
        assertEquals(0, zoya.pendingEntryCount)
        assertEquals(2, zoya.settledEntryCount)
        assertFalse(zoya.canSquareOff)

        val active = PersonalLedgerCalculator.filterActive(summaries)
        assertEquals(listOf("rohan sharma", "kabir", "vikram", "meera"), active.map { it.normalizedName })

        val (totalOwedToMe, totalIOwe) = PersonalLedgerCalculator.calculateTotals(summaries)
        assertEquals(900_00L, totalOwedToMe) // Rohan 600 + Vikram 300
        assertEquals(400_00L, totalIOwe) // Kabir 400
    }

    @Test
    fun loanRepaymentHistoryCalculator_matchesByLoanIdOrLegacyPrefixAndExtractsNotes() {
        val homeLoan = LoanEntity(
            id = 7L,
            name = "Home Loan",
            originalPrincipalPaise = 1_000_000_00L,
            currentOutstandingPaise = 800_000_00L,
            interestRateBps = 850,
            emiPaise = 20_000_00L,
            nextDueEpochDay = 100L,
            remainingTenureMonths = 48,
            principalPaidPaise = 200_000_00L,
            interestPaidPaise = 50_000_00L,
        )
        val txns = listOf(
            // Direct ID match
            TestFixtures.tx(id = 1L, isLoanRepayment = true, originalExpenseId = 7L, description = "Loan Repayment: Home Loan — Bonus prepay", dateEpochDay = 200L),
            // Legacy prefix without originalExpenseId
            TestFixtures.tx(id = 2L, isLoanRepayment = false, originalExpenseId = null, description = "Loan Repayment: Home Loan", dateEpochDay = 150L),
            // Legacy prefix with note
            TestFixtures.tx(id = 3L, isLoanRepayment = true, originalExpenseId = null, description = "Loan Repayment: Home Loan — April EMI", dateEpochDay = 210L),
            // Different loan ID -> excluded
            TestFixtures.tx(id = 4L, isLoanRepayment = true, originalExpenseId = 8L, description = "Loan Repayment: Car Loan", dateEpochDay = 220L),
            // Prefix collision ("Home Loan Plus") without originalExpenseId -> excluded
            TestFixtures.tx(id = 5L, isLoanRepayment = true, originalExpenseId = null, description = "Loan Repayment: Home Loan Plus", dateEpochDay = 230L),
        )

        val history = LoanRepaymentHistoryCalculator.repaymentsForLoan(homeLoan, txns)
        assertEquals(listOf(3L, 1L, 2L), history.map { it.transaction.id })
        assertEquals(listOf("April EMI", "Bonus prepay", ""), history.map { it.note })
    }

    @Test
    fun settlementTransactionMatcher_scoresTokenOverlapEligibleTxnsAndStrongPersonMatches() {
        val today = TestFixtures.FIXED_TODAY
        val todayEpoch = today.toEpochDay()
        val staleEpoch = today.minusDays(SettlementTransactionMatcher.LOOKBACK_DAYS + 1L).toEpochDay()

        // Single-letter initial without full match must NOT match unrelated words
        val weak = SettlementTransactionMatcher.computeNameOverlap("M.", "UPI transfer to Mart")
        assertEquals(0, weak.score)
        assertFalse(weak.isStrongMatch)

        // Full token + initial ("Yash M." vs "UPI PAID TO YASH SUNIL MHASKE") -> Pass 1 + Pass 3
        val strong = SettlementTransactionMatcher.computeNameOverlap("Yash M.", "UPI PAID TO YASH SUNIL MHASKE")
        assertTrue(strong.isStrongMatch)
        assertEquals(1, strong.fullMatches)
        assertEquals(1, strong.initialMatches)
        assertTrue(strong.allPersonTokensMatched)

        // Prefix token >= 3 ("Shubh" vs "Shubhankar")
        val prefix = SettlementTransactionMatcher.computeNameOverlap("Shubh", "Shubhankar")
        assertEquals(1, prefix.prefixMatches)
        assertTrue(prefix.isStrongMatch)

        val owed = listOf(
            OwedEntity(id = 1L, personName = "Yash M.", amountPaise = 1_500_00L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = todayEpoch - 2),
            OwedEntity(id = 2L, personName = "Riya", amountPaise = 800_00L, direction = OwedDirection.I_OWE, dateEpochDay = todayEpoch - 2),
        )
        val summaries = PersonalLedgerCalculator.consolidateByPerson(owed)
        val yashSummary = summaries.first { it.normalizedName == "yash m." }

        val txns = listOf(
            // Exact amount + strong name within 14d
            TestFixtures.tx(id = 10L, type = TransactionType.INCOME, amountPaise = 1_500_00L, description = "UPI from Yash Mhaske", dateEpochDay = todayEpoch - 1),
            // Exact amount only, older (>14d, <=90d)
            TestFixtures.tx(id = 11L, type = TransactionType.INCOME, amountPaise = 1_500_00L, description = "IMPS Transfer", dateEpochDay = todayEpoch - 30),
            // Wrong direction (EXPENSE cannot settle OWED_TO_ME)
            TestFixtures.tx(id = 12L, type = TransactionType.EXPENSE, amountPaise = 1_500_00L, description = "Yash Mhaske", dateEpochDay = todayEpoch - 1),
            // Already linked -> excluded
            TestFixtures.tx(id = 13L, type = TransactionType.INCOME, amountPaise = 1_500_00L, description = "Yash", dateEpochDay = todayEpoch - 1),
            // Stale (>90d) -> excluded
            TestFixtures.tx(id = 14L, type = TransactionType.INCOME, amountPaise = 1_500_00L, description = "Yash", dateEpochDay = staleEpoch),
        )

        val eligible = SettlementTransactionMatcher.findEligibleTransactions(
            personSummary = yashSummary,
            transactions = txns,
            linkedTransactionIds = setOf(13L),
            today = today,
        )
        assertEquals(listOf(10L, 11L), eligible.map { it.transaction.id })
        assertEquals("Exact amount · Name match", eligible[0].matchReason)
        assertTrue(eligible[0].isHighConfidence)
        assertEquals("Exact amount", eligible[1].matchReason)

        val people = listOf(
            PersonEntity(id = 1L, name = "Yash M.", normalizedName = "yash m."),
            PersonEntity(id = 2L, name = "Riya", normalizedName = "riya"),
        )
        assertTrue(
            SettlementTransactionMatcher.findMatchingPeopleForTransaction(
                transactionType = TransactionType.TRANSFER,
                amountPaise = 1_500_00L,
                description = "Yash",
                people = people,
                owedEntries = owed,
            ).isEmpty()
        )
        val bestMatch = SettlementTransactionMatcher.findStrongPersonMatch(
            transactionType = TransactionType.EXPENSE,
            amountPaise = 800_00L,
            description = "Paid Riya",
            people = people,
            owedEntries = owed,
        )
        assertNotNull(bestMatch)
        assertEquals("riya", bestMatch!!.person.normalizedName)
        assertEquals("Exact amount · Name match", bestMatch.matchReason)
    }

    @Test
    fun currencyFormatter_formatsIndianGroupingParsesPaiseWithoutDriftAndHandlesDatesSafely() {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            assertEquals("₹1,54,999.99", formatIndianMoney(154_999_99L))
            assertEquals("−₹1,00,000.05", formatIndianMoney(-100_000_05L))
            assertEquals("₹0.00", money(0L))
            assertEquals("₹1,000", formatIndianWholeRupees(999_60L, rounded = true))
            assertEquals("₹999", formatIndianWholeRupees(999_60L, rounded = false))
            assertEquals("₹0", formatIndianWholeRupees(-10L, rounded = false))
            assertEquals("₹2,450", formatIndianTrimmedMoney(2_450_00L))
            assertEquals("₹2,450.50", formatIndianTrimmedMoney(2_450_50L))

            assertEquals(775, parsePercentBps(" 7.75% "))
            assertEquals("-1.05", formatPaiseInput(-105L))
            assertEquals(150_050L, parsePaise(" ₹1,500.50 "))
            assertEquals(110L, parsePaise("1.1"))
            assertEquals(102L, parsePaise("1.015")) // HALF_UP
            assertEquals(0L, parsePaise("   "))
            assertEquals(0L, parsePaise("abc"))

            val epoch = LocalDate.of(2026, 11, 26).toEpochDay()
            assertEquals("26 Nov 2026", formatEpochDate(epoch))
            assertEquals("26 November 2026", formatFullEpochDate(epoch))
            assertEquals("26-Nov-2026", formatDdMmmYyyy(epoch))
            assertEquals("—", formatEpochDate(Long.MAX_VALUE))
            assertEquals("—", formatFullEpochDate(Long.MIN_VALUE))
            assertEquals("—", formatDdMmmYyyy(Long.MAX_VALUE))
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
