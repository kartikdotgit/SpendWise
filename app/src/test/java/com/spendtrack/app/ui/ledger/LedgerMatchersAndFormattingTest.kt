package com.spendtrack.app.ui.ledger

import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.SplitDetails
import com.spendtrack.app.data.local.SplitMethod
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.resolveLinkedSettlementPersonByTxId
import com.spendtrack.app.ui.screens.computeSharedExpensesPeopleStats
import com.spendtrack.app.testutil.TestFixtures
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.SettlementTransactionMatcher
import com.spendtrack.app.ui.formatDdMmmYyyy
import com.spendtrack.app.ui.formatEpochDate
import com.spendtrack.app.ui.formatFullEpochDate
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.domain.formatIndianTrimmedMoney
import com.spendtrack.app.domain.formatIndianWholeRupees
import com.spendtrack.app.domain.formatPaiseInput
import com.spendtrack.app.domain.money
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.domain.parsePercentBps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

class LedgerMatchersAndFormattingTest {

    @Test
    fun currencyFormatter_returnsFailureWhenRoundedPaiseOverflowsLong() {
        assertEquals(Long.MAX_VALUE, parsePaise("92,233,720,368,547,758.07"))
        assertEquals(Long.MIN_VALUE, parsePaise("-92233720368547758.08"))
        assertNull(parsePaise("92233720368547758.075"))
        assertNull(parsePaise("-92233720368547758.085"))
        assertNull(parsePaise("1e1000000000"))
        assertEquals(0L, parsePaise("0"))
    }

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

    @Test
    fun peopleScreenStats_matchesPersonalLedgerConsolidationAndNormalizesDoubleSpaces() {
        val split = SplitDetails(
            payer = "You",
            splitMethod = SplitMethod.EQUAL,
            participants = listOf("You", "Rohan  Sharma"),
            shares = mapOf("You" to 1_500_00L, "Rohan  Sharma" to 1_500_00L),
        )
        val txns = listOf(
            TestFixtures.tx(
                id = 1L,
                type = TransactionType.EXPENSE,
                amountPaise = 3_000_00L,
                isShared = true,
                mySharePaise = 1_500_00L,
                sharedWith = "Rohan  Sharma",
                splitDetails = SharedExpenseHelper.serialize(split),
            ),
            TestFixtures.tx(
                id = 2L,
                type = TransactionType.EXPENSE,
                amountPaise = 1_000_00L,
                isShared = true,
                mySharePaise = 500_00L,
                sharedWith = "  rohan   SHARMA ",
            ),
        )
        val recurring = listOf(
            RecurringTransactionEntity(
                id = 10L,
                description = "Shared Flat",
                amountPaise = 2_000_00L,
                categoryId = 1L,
                accountId = 1L,
                startDateEpochDay = 100L,
                nextOccurrenceEpochDay = 130L,
                isShared = true,
                sharedWith = "Ananya  Verma",
            ),
        )
        // Legacy linked settlement row + overpayment carry-over + double-spaced person variants
        val owed = listOf(
            OwedEntity(id = 1L, personName = "Rohan  Sharma", amountPaise = 3_000_00L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 2L, personName = "rohan   sharma", amountPaise = 1_200_00L, direction = OwedDirection.OWED_TO_ME, isSettlement = true, linkedTransactionId = 99L),
            OwedEntity(id = 3L, personName = "Meera  Nair", amountPaise = 0L, direction = OwedDirection.OWED_TO_ME),
            OwedEntity(id = 4L, personName = "meera nair", amountPaise = 2_000_00L, direction = OwedDirection.I_OWE, sourceTransactionId = 100L),
        )

        val stats = computeSharedExpensesPeopleStats(txns, owed, recurring)
        val summaries = PersonalLedgerCalculator.consolidateByPerson(owed).associateBy { it.normalizedName }

        // Double-spaced person key resolves identically across transactions, owed, and recurring
        assertEquals(2, stats.txCountByPerson["rohan sharma"])
        assertEquals(summaries.getValue("rohan sharma").netSignedPaise, stats.balanceByPerson["rohan sharma"])
        assertEquals(1_800_00L, stats.balanceByPerson["rohan sharma"]) // 3000 - 1200 (never 3000 + 1200!)
        assertEquals(summaries.getValue("meera nair").netSignedPaise, stats.balanceByPerson["meera nair"])
        assertEquals(-2_000_00L, stats.balanceByPerson["meera nair"])
        assertTrue("rohan sharma" in stats.historyPeopleKeys)
        assertTrue("ananya verma" in stats.historyPeopleKeys)
        assertTrue("meera nair" in stats.historyPeopleKeys)
    }

    @Test
    fun ir04_displayAndHistoricalReconstructionPreferOwedIdentityOverStaleAllocationName() {
        val day1 = LocalDate.of(2026, 10, 25).toEpochDay()
        val day2 = LocalDate.of(2026, 11, 6).toEpochDay()
        val people = listOf(
            PersonEntity(id = 1L, name = "Bea", normalizedName = "bea"),
            PersonEntity(id = 2L, name = "Ava", normalizedName = "ava"),
        )
        val accounts = listOf(TestFixtures.account(id = 1L, balancePaise = 5_000L))
        val dinnerTx = TestFixtures.tx(
            id = 1L, accountId = 1L, type = TransactionType.EXPENSE, dateEpochDay = day1,
            amountPaise = 6_000L, isShared = true, mySharePaise = 2_000L, sharedWith = "Bea",
        )
        val receiptTx = TestFixtures.tx(
            id = 2L, accountId = 1L, type = TransactionType.INCOME, dateEpochDay = day2,
            amountPaise = 1_000L, isExcludedFromCalculations = true, originalExpenseId = 1L, keepInAccountBalance = true,
        )
        val beaOwed = OwedEntity(
            id = 10L, personName = "Bea", amountPaise = 3_000L, originalAmountPaise = 4_000L,
            repaidAmountPaise = 1_000L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 1L, dateEpochDay = day1,
        )
        val newAvaOwed = OwedEntity(
            id = 11L, personName = "Ava", amountPaise = 2_000L, originalAmountPaise = 2_000L,
            repaidAmountPaise = 0L, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day2,
        )
        // Stale pre-FIN-03 allocation text ("Ava") pointing to Bea's owedId=10
        val staleAlloc = SettlementAllocationEntity(
            id = 20L, settlementTransactionId = 2L, owedId = 10L, appliedPaise = 1_000L,
            personName = "Ava", direction = OwedDirection.OWED_TO_ME, dateEpochDay = day2, affectedAccountBalance = true,
        )

        val resolved = resolveLinkedSettlementPersonByTxId(
            owed = listOf(beaOwed, newAvaOwed),
            settlementAllocations = listOf(staleAlloc),
            transactions = listOf(dinnerTx, receiptTx),
            people = people,
        )
        assertEquals("Bea", resolved[2L])

        // Oct 31 cutoff precedes the Nov 6 settlement receipt, so rolling back staleAlloc must restore Bea (+1,000) not Ava.
        val octCutoffBreakdown = NetWorthCalculator.calculate(
            accounts = accounts,
            transactions = listOf(dinnerTx, receiptTx),
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = listOf(beaOwed, newAvaOwed),
            selectedMonth = YearMonth.of(2026, 10),
            todayDate = LocalDate.of(2026, 12, 5),
            settlementAllocations = listOf(staleAlloc),
        )
        assertEquals(4_000L, octCutoffBreakdown.cashTotalPaise)
        assertEquals(4_000L, octCutoffBreakdown.owedToMePeople.first { it.normalizedName == "bea" }.netAmountPaise)
        assertEquals(2_000L, octCutoffBreakdown.owedToMePeople.first { it.normalizedName == "ava" }.netAmountPaise)
        assertEquals(6_000L, octCutoffBreakdown.owedToMeTotalPaise)
        assertEquals(10_000L, octCutoffBreakdown.netWorthPaise)

        val decLiveBreakdown = NetWorthCalculator.calculate(
            accounts = accounts,
            transactions = listOf(dinnerTx, receiptTx),
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = listOf(beaOwed, newAvaOwed),
            selectedMonth = YearMonth.of(2026, 12),
            todayDate = LocalDate.of(2026, 12, 5),
            settlementAllocations = listOf(staleAlloc),
        )
        assertEquals(5_000L, decLiveBreakdown.cashTotalPaise)
        assertEquals(3_000L, decLiveBreakdown.owedToMePeople.first { it.normalizedName == "bea" }.netAmountPaise)
        assertEquals(2_000L, decLiveBreakdown.owedToMePeople.first { it.normalizedName == "ava" }.netAmountPaise)
        assertEquals(5_000L, decLiveBreakdown.owedToMeTotalPaise)
        assertEquals(10_000L, decLiveBreakdown.netWorthPaise)
        assertEquals(10_000L, decLiveBreakdown.previousNetWorthPaise)

        val consolidated = PersonalLedgerCalculator.consolidateByPerson(
            entries = listOf(beaOwed, newAvaOwed),
            allocations = listOf(staleAlloc),
            transactions = listOf(dinnerTx, receiptTx),
        )
        assertEquals(3_000L, consolidated.first { it.normalizedName == "bea" }.netSignedPaise)
        assertEquals(2_000L, consolidated.first { it.normalizedName == "ava" }.netSignedPaise)
    }
}
