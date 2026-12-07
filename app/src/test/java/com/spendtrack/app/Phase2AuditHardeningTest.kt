package com.spendtrack.app

import com.spendtrack.app.data.local.*
import com.spendtrack.app.importer.matching.TransferMatcher
import com.spendtrack.app.importer.model.*
import com.spendtrack.app.importer.parser.SliceCreditCardParser
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class Phase2AuditHardeningTest {

    @Test
    fun transferMatcher_setsReviewStatusRemovedOnExcludedCreditLeg() {
        val debit = NormalizedTransaction(
            dateEpochDay = 20000L,
            rawNarration = "UPI TRANSFER OUT",
            normalizedMerchant = "Self Transfer",
            amountPaise = 50000L,
            direction = Direction.DEBIT,
            sourceAccountId = 1L,
            sourceFilename = "bank1.pdf",
            referenceNumber = "REF123",
            transactionType = ImporterTransactionType.TRANSFER,
            parserIdentifier = "test",
            duplicateFingerprint = "fp1"
        )
        val credit = NormalizedTransaction(
            dateEpochDay = 20000L,
            rawNarration = "UPI TRANSFER IN",
            normalizedMerchant = "Self Transfer",
            amountPaise = 50000L,
            direction = Direction.CREDIT,
            sourceAccountId = 2L,
            sourceFilename = "bank2.pdf",
            referenceNumber = "REF123",
            transactionType = ImporterTransactionType.INCOME,
            parserIdentifier = "test",
            duplicateFingerprint = "fp2"
        )

        val matched = TransferMatcher.matchTransfers(listOf(debit, credit))
        assertEquals(2, matched.size)
        val transferLeg = matched.first { it.transactionType == ImporterTransactionType.TRANSFER }
        val excludedLeg = matched.first { it.status == ImportStatus.EXCLUDED }
        assertEquals(2L, transferLeg.destinationAccountId)
        assertEquals(ReviewStatus.REMOVED, excludedLeg.reviewStatus)
    }

    @Test
    fun sliceCreditCardParser_debitWithPaymentInName_isExpenseNotCardPayment() {
        val parser = SliceCreditCardParser()
        val rawText = """
            Spends
            Utility Bill Payment ₹1,500.00
            01 Nov '26
        """.trimIndent()
        val parsed = parser.parse(rawText, sourceFilename = "slice_cc.pdf")
        assertEquals(1, parsed.size)
        assertEquals(Direction.DEBIT, parsed[0].direction)
        assertEquals(ImporterTransactionType.EXPENSE, parsed[0].transactionType)
    }

    @Test
    fun netWorthCalculator_rollsBackPostCutoffCashSettlementsIntoPrevOwed() {
        val today = LocalDate.of(2026, 12, 15)
        val month = YearMonth.of(2026, 12)
        val compareCutoff = NetWorthCalculator.resolveComparisonDate(month, today).toEpochDay()
        val afterCutoff = compareCutoff + 2L

        val bank = AccountEntity(
            id = 1L,
            name = "Main Bank",
            balancePaise = 100_000L
        )
        val settlementTx = TransactionEntity(
            id = 10L,
            dateEpochDay = afterCutoff,
            description = "Settlement from Alex",
            amountPaise = 20_000L,
            categoryId = 0L,
            accountId = 1L,
            type = TransactionType.INCOME,
            recordAsIncome = false
        )
        val settledOwed = OwedEntity(
            id = 20L,
            personName = "Alex",
            amountPaise = 20_000L,
            direction = OwedDirection.OWED_TO_ME,
            dateEpochDay = afterCutoff,
            isSettlement = true,
            linkedTransactionId = 10L
        )
        val originalOwed = OwedEntity(
            id = 21L,
            personName = "Alex",
            amountPaise = 20_000L,
            direction = OwedDirection.OWED_TO_ME,
            dateEpochDay = compareCutoff - 5L,
            isSettlement = false
        )

        val breakdown = NetWorthCalculator.calculate(
            accounts = listOf(bank),
            transactions = listOf(settlementTx),
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = listOf(originalOwed, settledOwed),
            selectedMonth = month,
            todayDate = today
        )

        // Current: 100k cash + 0 owed = 100k.
        // Before cutoff: 80k cash + 20k owed = 100k (no fake Net Worth jump).
        assertEquals(100_000L, breakdown.netWorthPaise)
        assertEquals(100_000L, breakdown.previousNetWorthPaise)
    }
}
