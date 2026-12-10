package com.spendtrack.app.importer.pipeline

import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.importer.classification.Categorizer
import com.spendtrack.app.importer.duplicate.DuplicateDetector
import com.spendtrack.app.importer.matching.TransferMatcher
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.model.ReviewStatus
import com.spendtrack.app.importer.normalization.MerchantNormalizer
import com.spendtrack.app.importer.reconciliation.Reconciler
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ImportPipelineHelpersTest {

    private fun nTx(
        dateEpochDay: Long = TestFixtures.FIXED_EPOCH_DAY,
        amountPaise: Long = 10_000L,
        direction: Direction = Direction.DEBIT,
        rawNarration: String = "Sample",
        normalizedMerchant: String = MerchantNormalizer.normalize(rawNarration),
        referenceNumber: String? = null,
        transactionType: ImporterTransactionType = ImporterTransactionType.UNKNOWN,
        sourceAccountId: Long = 1L,
        balanceAfterPaise: Long? = null,
    ) = NormalizedTransaction(
        dateEpochDay = dateEpochDay,
        amountPaise = amountPaise,
        direction = direction,
        rawNarration = rawNarration,
        normalizedMerchant = normalizedMerchant,
        referenceNumber = referenceNumber,
        transactionType = transactionType,
        sourceAccountId = sourceAccountId,
        balanceAfterPaise = balanceAfterPaise,
        sourceFilename = "stmt.pdf",
        parserIdentifier = "TEST",
        duplicateFingerprint = "${dateEpochDay}_${amountPaise}_${direction.name}_$sourceAccountId",
    )

    @Test
    fun merchantNormalizer_normalizesSliceInterestMerchantsAndUpiStrings() {
        assertEquals("Interest for 31-Aug-2026", MerchantNormalizer.normalize("Daily interest cr. for 31-aug-2026"))
        assertEquals("Interest for 04-Sep-2026", MerchantNormalizer.normalize("Interest Cr. for 04-Sep-2026"))
        assertEquals("Swiggy", MerchantNormalizer.normalize("UPI-Debit-123-SWIGGY-swiggy@icici"))
        assertEquals("Zomato", MerchantNormalizer.normalize("UPI/ZOMATO/Dinner"))
        assertEquals("Amazon Grocery", MerchantNormalizer.normalize("AMAZONGROCERY MUMBAI"))
        assertEquals("D-Mart", MerchantNormalizer.normalize("D MART SAMPLE CITY"))
        assertEquals("PMPML", MerchantNormalizer.normalize("PMPML BUS TICKET"))
        assertEquals("CRED", MerchantNormalizer.normalize("CRED Club Payment"))
        assertEquals("Amazon Pay", MerchantNormalizer.normalize("UPI-AMAZON PAY-amazon@axisbank"))
        assertEquals("Alice Sharma", MerchantNormalizer.normalize("UPI-Debit-Ref99-Alice Sharma-alice@okaxis"))
    }

    @Test
    fun categorizer_mapsDirectionsStrictlyAgainst19CanonicalCategories() = runTest {
        val db = FakeSpendTrackDatabase()
        val cats = TestFixtures.seedStandardCategories(db).values.toList()

        // Transfers & Card Payments never receive a category
        assertNull(Categorizer.categorize(nTx(transactionType = ImporterTransactionType.TRANSFER), cats))
        assertNull(Categorizer.categorize(nTx(transactionType = ImporterTransactionType.CARD_PAYMENT), cats))

        // Income routes
        assertEquals(
            "Interest",
            Categorizer.categorize(
                nTx(direction = Direction.CREDIT, rawNarration = "Interest Cr. for 04-Sep-2026", transactionType = ImporterTransactionType.INTEREST),
                cats,
            )?.name,
        )
        assertEquals(
            "Dividend",
            Categorizer.categorize(nTx(direction = Direction.CREDIT, rawNarration = "INFOSYS DIVIDEND CR"), cats)?.name,
        )
        assertEquals(
            "Cashback",
            Categorizer.categorize(nTx(direction = Direction.CREDIT, rawNarration = "Promo Cashback Reward"), cats)?.name,
        )
        assertEquals(
            "Redemption",
            Categorizer.categorize(nTx(direction = Direction.CREDIT, rawNarration = "ACME MF REDEMPTION"), cats)?.name,
        )
        assertEquals(
            "Refund",
            Categorizer.categorize(nTx(direction = Direction.CREDIT, rawNarration = "Merchant Refund", transactionType = ImporterTransactionType.REFUND), cats)?.name,
        )
        assertEquals(
            "Salary",
            Categorizer.categorize(nTx(direction = Direction.CREDIT, rawNarration = "ACME LABS PAYROLL SALARY"), cats)?.name,
        )

        // Expense routes (and SIP distinguishes debit Investment vs credit Redemption)
        assertEquals(
            "Food and Dining",
            Categorizer.categorize(nTx(direction = Direction.DEBIT, rawNarration = "UPI-SWIGGY ORDER"), cats)?.name,
        )
        assertEquals(
            "Groceries",
            Categorizer.categorize(nTx(direction = Direction.DEBIT, rawNarration = "BLINKIT QUICK"), cats)?.name,
        )
        assertEquals(
            "Transport",
            Categorizer.categorize(nTx(direction = Direction.DEBIT, rawNarration = "PMPML TRANSIT"), cats)?.name,
        )
        assertEquals(
            "Rent",
            Categorizer.categorize(nTx(direction = Direction.DEBIT, rawNarration = "Monthly House Rent"), cats)?.name,
        )
        assertEquals(
            "Loan Repayment",
            Categorizer.categorize(nTx(direction = Direction.DEBIT, rawNarration = "Home Loan EMI"), cats)?.name,
        )
        assertEquals(
            "Bills and Utilities",
            Categorizer.categorize(nTx(direction = Direction.DEBIT, rawNarration = "Broadband Bill"), cats)?.name,
        )
        assertEquals(
            "Investment",
            Categorizer.categorize(nTx(direction = Direction.DEBIT, rawNarration = "Mutual Fund SIP"), cats)?.name,
        )
    }

    @Test
    fun duplicateDetector_flagsExactPossibleAndInterestAccrualMismatches() {
        val accrual = LocalDate.of(2026, 9, 4)
        val postDay = accrual.plusDays(1).toEpochDay()
        val existing = listOf(
            TestFixtures.tx(id = 1L, accountId = 10L, dateEpochDay = 20700L, amountPaise = 350_00L, description = "Swiggy"),
            TestFixtures.tx(
                id = 2L,
                accountId = 10L,
                dateEpochDay = postDay,
                amountPaise = 14L,
                description = "Interest for 04-Sep-2026",
                type = TransactionType.INCOME,
            ),
        )

        val candidates = listOf(
            // Exact duplicate (same account, day, amount)
            nTx(sourceAccountId = 10L, dateEpochDay = 20700L, amountPaise = 350_00L, rawNarration = "Swiggy"),
            // Same DB row already consumed by the exact match -> NEW
            nTx(sourceAccountId = 10L, dateEpochDay = 20701L, amountPaise = 350_00L, rawNarration = "Swiggy"),
            // Same accrual interest with 1 paisa mismatch
            nTx(
                sourceAccountId = 10L,
                dateEpochDay = postDay,
                amountPaise = 15L,
                direction = Direction.CREDIT,
                rawNarration = "Interest Cr. for 04-Sep-2026",
                transactionType = ImporterTransactionType.INTEREST,
            ),
            // Different account with same amount -> NEW
            nTx(sourceAccountId = 20L, dateEpochDay = 20700L, amountPaise = 350_00L, rawNarration = "Swiggy"),
        )

        val flagged = DuplicateDetector.flagDuplicates(candidates, existing)
        assertEquals(ImportStatus.DUPLICATE, flagged[0].status)
        assertEquals(ImportStatus.NEW, flagged[1].status)
        assertEquals(ImportStatus.DUPLICATE, flagged[2].status)
        assertEquals(1L, flagged[2].interestMismatchPaise)
        assertEquals(ImportStatus.NEW, flagged[3].status)
    }

    @Test
    fun transferMatcher_pairsCrossAccountTransfersAndRefusesUnrelatedEqualAmounts() {
        val pairDebit = nTx(
            sourceAccountId = 1L,
            dateEpochDay = 20700L,
            amountPaise = 10_000_00L,
            direction = Direction.DEBIT,
            rawNarration = "UPI-SELF TRANSFER-999111",
            referenceNumber = "999111",
        )
        val pairCredit = nTx(
            sourceAccountId = 2L,
            dateEpochDay = 20701L,
            amountPaise = 10_000_00L,
            direction = Direction.CREDIT,
            rawNarration = "UPI-Credit-Self",
            referenceNumber = "999111",
        )
        // Equal amount across accounts on same day WITHOUT transfer/card/ref cue must NOT pair
        val unrelatedDebit = nTx(
            sourceAccountId = 1L,
            dateEpochDay = 20705L,
            amountPaise = 500_00L,
            direction = Direction.DEBIT,
            rawNarration = "Swiggy Dinner",
        )
        val unrelatedCredit = nTx(
            sourceAccountId = 2L,
            dateEpochDay = 20705L,
            amountPaise = 500_00L,
            direction = Direction.CREDIT,
            rawNarration = "Refund from Merchant",
        )

        val matched = TransferMatcher.matchTransfers(listOf(pairDebit, pairCredit, unrelatedDebit, unrelatedCredit))
        assertEquals(ImporterTransactionType.TRANSFER, matched[0].transactionType)
        assertEquals(2L, matched[0].destinationAccountId)
        assertEquals(ImportStatus.EXCLUDED, matched[1].status)
        assertEquals(ReviewStatus.REMOVED, matched[1].reviewStatus)

        assertEquals(ImporterTransactionType.UNKNOWN, matched[2].transactionType)
        assertNull(matched[2].destinationAccountId)
        assertEquals(ImportStatus.NEW, matched[3].status)

        val cromaDebit = unrelatedDebit.copy(
            rawNarration = "CROMA retail purchase",
            normalizedMerchant = MerchantNormalizer.normalize("CROMA retail purchase"),
        )
        val creditedIncome = unrelatedCredit.copy(
            rawNarration = "Cashback credited to account",
            normalizedMerchant = MerchantNormalizer.normalize("Cashback credited to account"),
        )
        val noFalseCredPair = TransferMatcher.matchTransfers(listOf(cromaDebit, creditedIncome))
        assertTrue(noFalseCredPair.all { it.transactionType != ImporterTransactionType.TRANSFER })
        assertTrue(noFalseCredPair.all { it.status == ImportStatus.NEW })
    }

    @Test
    fun reconciler_countsBalanceStepMismatches() {
        val ok = Reconciler.reconcile(
            listOf(
                nTx(amountPaise = 500L, direction = Direction.CREDIT, balanceAfterPaise = 1_500L),
                nTx(amountPaise = 200L, direction = Direction.DEBIT, balanceAfterPaise = 1_300L),
            ),
        )
        assertTrue(ok.isSuccessful)
        assertEquals(0, ok.failureCount)

        val broken = Reconciler.reconcile(
            listOf(
                nTx(amountPaise = 500L, direction = Direction.CREDIT, balanceAfterPaise = 1_500L),
                nTx(amountPaise = 200L, direction = Direction.DEBIT, balanceAfterPaise = 1_400L),
            ),
        )
        assertFalse(broken.isSuccessful)
        assertEquals(1, broken.failureCount)
    }

    @Test
    fun merchantNormalizer_handlesInterestTrailingTextAndStrictCredWordBoundary() {
        assertEquals(
            "Interest for 04-Sep-2026",
            MerchantNormalizer.normalize("Interest Cr. for 04-Sep-2026 trailing info"),
        )
        assertEquals(
            "Interest for 16-Sep-2026",
            MerchantNormalizer.normalize("Daily interest cr. for 16-Sep-2026 Generated on 26 Sep '26"),
        )
        assertNotEquals("CRED", MerchantNormalizer.normalize("Amount credited to account"))
        assertNotEquals("CRED", MerchantNormalizer.normalize("CROMA RETAIL STORE"))
        assertNotEquals("CRED", MerchantNormalizer.normalize("Interest cr. for 04-Sep-2026"))
        assertEquals("CRED", MerchantNormalizer.normalize("UPI-CRED-cred@axisbank"))
    }

    @Test
    fun duplicateDetector_distinguishesDirectionDestinationAndConsumesOneToOne() {
        val day = LocalDate.of(2026, 9, 5).toEpochDay()
        val existing = listOf(
            TestFixtures.tx(id = 1L, accountId = 10L, dateEpochDay = day, amountPaise = 350_00L, description = "Swiggy", type = TransactionType.EXPENSE),
            TestFixtures.tx(
                id = 2L,
                accountId = 10L,
                destinationAccountId = 20L,
                dateEpochDay = day,
                amountPaise = 1_000_00L,
                description = "Transfer",
                type = TransactionType.TRANSFER,
            ),
        )

        val candidates = listOf(
            // Same-day refund of same amount as existing expense -> NEW
            nTx(
                sourceAccountId = 10L,
                dateEpochDay = day,
                amountPaise = 350_00L,
                direction = Direction.CREDIT,
                rawNarration = "Refund from Swiggy",
                transactionType = ImporterTransactionType.REFUND,
            ),
            // Two identical same-day expenses when DB only has one -> first DUPLICATE, second NEW
            nTx(
                sourceAccountId = 10L,
                dateEpochDay = day,
                amountPaise = 350_00L,
                direction = Direction.DEBIT,
                rawNarration = "Swiggy",
                transactionType = ImporterTransactionType.EXPENSE,
            ),
            nTx(
                sourceAccountId = 10L,
                dateEpochDay = day,
                amountPaise = 350_00L,
                direction = Direction.DEBIT,
                rawNarration = "Swiggy",
                transactionType = ImporterTransactionType.EXPENSE,
            ),
            // Transfer to DIFFERENT destinationAccountId (30L vs 20L) -> NEW
            NormalizedTransaction(
                dateEpochDay = day,
                amountPaise = 1_000_00L,
                direction = Direction.DEBIT,
                rawNarration = "Transfer to Axis",
                normalizedMerchant = "Transfer",
                referenceNumber = null,
                transactionType = ImporterTransactionType.TRANSFER,
                sourceAccountId = 10L,
                destinationAccountId = 30L,
                sourceFilename = "stmt.pdf",
                parserIdentifier = "TEST",
                duplicateFingerprint = "fp-dst",
            ),
        )

        val flagged = DuplicateDetector.flagDuplicates(candidates, existing)
        assertEquals(ImportStatus.NEW, flagged[0].status)
        assertEquals(ImportStatus.DUPLICATE, flagged[1].status)
        assertEquals(ImportStatus.NEW, flagged[2].status)
        assertEquals(ImportStatus.NEW, flagged[3].status)

        // Exact match on Day 2 must not be starved by earlier Day 1 fuzzy candidate
        val singleDay2Existing = listOf(
            TestFixtures.tx(id = 3L, accountId = 10L, dateEpochDay = day + 1L, amountPaise = 500_00L, description = "Cafe", type = TransactionType.EXPENSE),
        )
        val orderTest = DuplicateDetector.flagDuplicates(
            listOf(
                nTx(sourceAccountId = 10L, dateEpochDay = day, amountPaise = 500_00L, direction = Direction.DEBIT, rawNarration = "Cafe", transactionType = ImporterTransactionType.EXPENSE),
                nTx(sourceAccountId = 10L, dateEpochDay = day + 1L, amountPaise = 500_00L, direction = Direction.DEBIT, rawNarration = "Cafe", transactionType = ImporterTransactionType.EXPENSE),
            ),
            singleDay2Existing,
        )
        assertEquals(ImportStatus.NEW, orderTest[0].status)
        assertEquals(ImportStatus.DUPLICATE, orderTest[1].status)

        // Without an exact candidate, the fuzzy pass also consumes each DB row once.
        val fuzzyOnly = DuplicateDetector.flagDuplicates(
            listOf(candidates[1].copy(dateEpochDay = day - 1L), candidates[2].copy(dateEpochDay = day - 1L)),
            listOf(existing.first()),
        )
        assertEquals(ImportStatus.POSSIBLE_DUPLICATE, fuzzyOnly[0].status)
        assertEquals(ImportStatus.NEW, fuzzyOnly[1].status)
    }

    @Test
    fun transferMatcher_excludesInterestPreservesCardPaymentAndBlocksDisallowedSliceAtom() {
        val day = LocalDate.of(2026, 9, 5).toEpochDay()
        val hdfc = TestFixtures.account(id = 1L, name = "HDFC", bank = "HDFC")
        val sliceMain = TestFixtures.account(id = 2L, name = "Slice Savings", bank = "Slice")
        val sliceAtom = TestFixtures.account(id = 3L, name = "Goal Atom", bank = "Slice", isSliceAtom = true, parentAccountId = 2L)
        val sliceCard = TestFixtures.account(id = 4L, name = "Slice CC", bank = "Slice", isCreditCard = true)
        val accountsById = listOf(hdfc, sliceMain, sliceAtom, sliceCard).associateBy { it.id }

        // 1. INTEREST row must never match a transfer even if amount/date/cue match
        val bankDebit = nTx(
            sourceAccountId = 1L,
            dateEpochDay = day,
            amountPaise = 14L,
            direction = Direction.DEBIT,
            rawNarration = "NEFT Transfer fee",
            transactionType = ImporterTransactionType.EXPENSE,
        )
        val sliceInterest = nTx(
            sourceAccountId = 2L,
            dateEpochDay = day,
            amountPaise = 14L,
            direction = Direction.CREDIT,
            rawNarration = "Interest Cr. for 04-Sep-2026",
            transactionType = ImporterTransactionType.INTEREST,
        )
        val afterInterest = TransferMatcher.matchTransfers(listOf(bankDebit, sliceInterest), accountsById)
        assertEquals(ImporterTransactionType.EXPENSE, afterInterest[0].transactionType)
        assertEquals(ImportStatus.NEW, afterInterest[1].status)

        // 2. Bank debit + Card payment credit preserves CARD_PAYMENT
        val cardBankDebit = nTx(
            sourceAccountId = 2L,
            dateEpochDay = day,
            amountPaise = 210_00L,
            direction = Direction.DEBIT,
            rawNarration = "UPI-Debit-slice small finance-ccrepayments@slc-CCPayments",
            transactionType = ImporterTransactionType.UNKNOWN,
        )
        val cardCredit = nTx(
            sourceAccountId = 4L,
            dateEpochDay = day,
            amountPaise = 210_00L,
            direction = Direction.CREDIT,
            rawNarration = "Repayment",
            transactionType = ImporterTransactionType.CARD_PAYMENT,
        )
        val afterCard = TransferMatcher.matchTransfers(listOf(cardBankDebit, cardCredit), accountsById)
        assertEquals(ImporterTransactionType.CARD_PAYMENT, afterCard[0].transactionType)
        assertEquals(4L, afterCard[0].destinationAccountId)
        assertEquals(ImportStatus.EXCLUDED, afterCard[1].status)

        // 3. Disallowed HDFC -> Slice Atom does NOT pair, while Slice Main -> Slice Atom DOES pair
        val hdfcTransferDebit = nTx(
            sourceAccountId = 1L,
            dateEpochDay = day,
            amountPaise = 484_00L,
            direction = Direction.DEBIT,
            rawNarration = "UPI-SELF TRANSFER-691515003",
            referenceNumber = "691515003",
        )
        val sliceMainDebit = nTx(
            sourceAccountId = 2L,
            dateEpochDay = day,
            amountPaise = 484_00L,
            direction = Direction.DEBIT,
            rawNarration = "Add money to Emergency fund atom",
            referenceNumber = "691515003",
        )
        val atomCredit = nTx(
            sourceAccountId = 3L,
            dateEpochDay = day,
            amountPaise = 484_00L,
            direction = Direction.CREDIT,
            rawNarration = "Add money",
            referenceNumber = "691515003",
        )
        val afterAtom = TransferMatcher.matchTransfers(listOf(hdfcTransferDebit, sliceMainDebit, atomCredit), accountsById)
        assertEquals(ImporterTransactionType.UNKNOWN, afterAtom[0].transactionType)
        assertNull(afterAtom[0].destinationAccountId)
        assertEquals(ImporterTransactionType.TRANSFER, afterAtom[1].transactionType)
        assertEquals(3L, afterAtom[1].destinationAccountId)
        assertEquals(ImportStatus.EXCLUDED, afterAtom[2].status)
    }
}
