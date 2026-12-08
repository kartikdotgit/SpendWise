package com.spendtrack.app.importer.ui

import com.spendtrack.app.data.local.*
import com.spendtrack.app.importer.detector.StatementFormat
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportBatch
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.model.ReviewStatus
import com.spendtrack.app.importer.model.StatementFileEntry
import com.spendtrack.app.importer.parser.HdfcSavingsParser
import com.spendtrack.app.importer.parser.SliceSavingsParser
import com.spendtrack.app.importer.repository.ImportRepository
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class ImportRepositoryAndViewModelTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var repo: ImportRepository
    private lateinit var categoriesByKey: Map<String, CategoryEntity>

    @Before
    fun setUp() = runTest {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        repo = ImportRepository(db)
        categoriesByKey = TestFixtures.seedStandardCategories(db)
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun commitAcceptedBatch_handlesExpensesStandaloneCardPaymentsTransfersAndStatementInterest() = runTest {
        val hdfcId = db.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", balancePaise = 50_000L))
        val sliceMainId = db.accounts().insert(
            TestFixtures.account(
                name = "Slice Savings",
                bank = "Slice",
                balancePaise = 100_000_00L,
                interestRateBps = 550,
                interestCreditFrequency = "DAILY",
                syncId = "slice-imp-1",
            ),
        )
        val atomId = db.accounts().insert(
            TestFixtures.account(
                name = "Goal Atom",
                bank = "Slice",
                isSliceAtom = true,
                parentAccountId = sliceMainId,
                balancePaise = 0L,
            ),
        )
        val cardId = db.accounts().insert(TestFixtures.account(name = "Coral", isCreditCard = true, balancePaise = 5_000L))

        val day = LocalDate.of(2026, 9, 5).toEpochDay()
        val interestDay = LocalDate.of(2026, 9, 4).toEpochDay()
        val interestPost = LocalDate.of(2026, 9, 5).toEpochDay()

        val foodCat = categoriesByKey.getValue("default_expense_food_dining").id
        val accepted = listOf(
            // 1. Standalone CC repayment (source = card, direction CREDIT, rawNarration includes repayment -> sourceAccountId 0L)
            NormalizedTransaction(
                dateEpochDay = day,
                amountPaise = 2_000L,
                direction = Direction.CREDIT,
                rawNarration = "BBPS Payment received",
                normalizedMerchant = "BBPS Payment received",
                referenceNumber = "REF1",
                transactionType = ImporterTransactionType.CARD_PAYMENT,
                sourceAccountId = cardId,
                sourceFilename = "coral.pdf",
                parserIdentifier = "ICICI_CC_V1",
                duplicateFingerprint = "fp1",
                reviewStatus = ReviewStatus.ACCEPTED,
            ),
            // 2. Slice main -> Atom transfer
            NormalizedTransaction(
                dateEpochDay = day,
                amountPaise = 10_000L,
                direction = Direction.DEBIT,
                rawNarration = "Add money to atom",
                normalizedMerchant = "Add money to atom",
                referenceNumber = "REF2",
                transactionType = ImporterTransactionType.TRANSFER,
                sourceAccountId = sliceMainId,
                destinationAccountId = atomId,
                sourceFilename = "slice.pdf",
                parserIdentifier = "SLICE_V1",
                duplicateFingerprint = "fp2",
                reviewStatus = ReviewStatus.ACCEPTED,
            ),
            // 3. Statement interest on Slice (should become isStatementVerified = true)
            NormalizedTransaction(
                dateEpochDay = interestPost,
                amountPaise = 1_500L,
                direction = Direction.CREDIT,
                rawNarration = "Interest Cr. for 04-Sep-2026",
                normalizedMerchant = "Interest for 04-Sep-2026",
                referenceNumber = "REF3",
                transactionType = ImporterTransactionType.INTEREST,
                sourceAccountId = sliceMainId,
                sourceFilename = "slice.pdf",
                parserIdentifier = "SLICE_V1",
                duplicateFingerprint = "fp3",
                reviewStatus = ReviewStatus.ACCEPTED,
            ),
            // 4. HDFC expense
            NormalizedTransaction(
                dateEpochDay = day,
                amountPaise = 1_500L,
                direction = Direction.DEBIT,
                rawNarration = "UPI-SWIGGY",
                normalizedMerchant = "Swiggy",
                referenceNumber = "REF4",
                transactionType = ImporterTransactionType.EXPENSE,
                sourceAccountId = hdfcId,
                categoryId = foodCat,
                sourceFilename = "hdfc.pdf",
                parserIdentifier = "HDFC_V1",
                duplicateFingerprint = "fp4",
                reviewStatus = ReviewStatus.ACCEPTED,
            ),
        )

        val batch = ImportBatch(
            files = listOf(
                StatementFileEntry(filename = "coral.pdf", format = StatementFormat.ICICI_CREDIT_CARD, fileHash = "h1"),
                StatementFileEntry(filename = "slice.pdf", format = StatementFormat.SLICE_SAVINGS, fileHash = "h2"),
                StatementFileEntry(filename = "hdfc.pdf", format = StatementFormat.HDFC_SAVINGS, fileHash = "h3"),
            ),
            accountMappings = mapOf("coral.pdf" to cardId, "slice.pdf" to sliceMainId, "hdfc.pdf" to hdfcId),
            transactions = accepted,
        )

        val inserted = repo.commitAcceptedBatch(batch, accepted).getOrThrow()
        assertEquals(4, inserted)

        assertEquals(48_500L, db.accounts().getById(hdfcId)!!.balancePaise)
        assertEquals(3_000L, db.accounts().getById(cardId)!!.balancePaise)
        assertEquals(10_000L, db.accounts().getById(atomId)!!.balancePaise)
        assertEquals(100_000_00L - 10_000L + 1_500L, db.accounts().getById(sliceMainId)!!.balancePaise)
        assertEquals(interestDay, db.accounts().getById(sliceMainId)!!.lastInterestPostingEpochDay)

        val cardPayment = db.cardPayments().observeAll().first().single()
        assertEquals(0L, cardPayment.sourceAccountId) // standalone CC statement repayment
        assertEquals(cardId, cardPayment.cardAccountId)

        val importedInterest = db.transactions().observeAll().first().first {
            it.description == "Interest for 04-Sep-2026"
        }
        assertTrue(importedInterest.isStatementVerified)
        assertEquals(categoriesByKey.getValue("default_income_interest").id, importedInterest.categoryId)

        assertTrue(repo.checkIsAlreadyImported("h1"))
        assertEquals(3, db.importHistory().getAll().size)

        // Second commit with same batch deduplicates cleanly via pre-existing hashes & accruals
        val insertedDup = repo.commitAcceptedBatch(batch, accepted).getOrThrow()
        assertEquals(0, insertedDup)
    }

    @Test
    fun importViewModel_parseStatementText_reviewActions_interestMismatchAndConfirmImport() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val vm = ImportViewModel(
            importRepository = repo,
            parsers = mapOf(
                StatementFormat.HDFC_SAVINGS to HdfcSavingsParser(),
                StatementFormat.SLICE_SAVINGS to SliceSavingsParser(),
            ),
            customScope = scope,
        )

        val sliceId = db.accounts().insert(
            TestFixtures.account(
                name = "Slice Savings",
                bank = "Slice",
                balancePaise = 100_000L,
                interestRateBps = 525,
                interestCreditFrequency = "DAILY",
            ),
        )
        val sliceAcc = db.accounts().getById(sliceId)!!
        val sliceRaw = TestFixtures.loadResource("slice_savings_synthetic.pdf.txt")

        vm.parseStatementText(
            format = StatementFormat.SLICE_SAVINGS,
            text = sliceRaw,
            filename = "slice_savings_synthetic.pdf",
            accountId = sliceId,
            categories = categoriesByKey.values.toList(),
            existingTransactions = emptyList(),
            account = sliceAcc,
        )

        val review = vm.state.value as ImportState.Review
        assertEquals(8, review.batch.transactions.size)

        // Verify Slice interest mismatch calculation runs for accrual days covered by statement EOD balances
        // (row[0] is 31-Aug-2026 before statement start 01-Sep-2026 so EOD is unknown; row[1] is 04-Sep-2026)
        val interestRows = review.batch.transactions.filter { it.transactionType == ImporterTransactionType.INTEREST }
        assertEquals(2, interestRows.size)
        assertNotNull(interestRows[1].calculatedInterestPaise)

        // Review mutations: edit, remove, undo, filter, acceptAllHighConfidence
        val firstTx = review.batch.transactions.first()
        val secondTx = review.batch.transactions[1]
        vm.editTransaction(
            txId = firstTx.id,
            merchant = "Edited Interest",
            amountPaise = firstTx.amountPaise,
            dateEpochDay = firstTx.dateEpochDay,
            type = firstTx.transactionType,
            categoryId = firstTx.categoryId,
            sourceAccountId = sliceId,
            destinationAccountId = null,
        )
        vm.removeTransaction(secondTx.id)
        vm.setReviewFilter(ReviewFilter.REMOVED)
        assertEquals(ReviewFilter.REMOVED, (vm.state.value as ImportState.Review).currentFilter)

        vm.undoStatus(secondTx.id)
        vm.acceptAllOfType(ImporterTransactionType.INTEREST)
        vm.acceptAllHighConfidence()
        val updatedReview = vm.state.value as ImportState.Review
        assertTrue(updatedReview.batch.transactions.all { it.isAccepted })

        // Confirm import using StateFlow reactive await (Dispatchers.IO commit)
        vm.confirmImport(context = null)
        val terminal = withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                vm.state.first { it is ImportState.Success || it is ImportState.Error }
            }
        }
        assertTrue("Expected Success, got $terminal", terminal is ImportState.Success)
        val success = terminal as ImportState.Success
        assertEquals(8, success.importedCount)
        assertTrue(db.transactions().observeAll().first().size >= 8)

        vm.reset()
        assertEquals(ImportState.Idle, vm.state.value)
    }

    @Test
    fun importViewModel_confirmWithoutAccepted_setsError_andDirectRemoveDuplicates() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val vm = ImportViewModel(
            importRepository = repo,
            parsers = mapOf(StatementFormat.HDFC_SAVINGS to HdfcSavingsParser()),
            customScope = TestScope(dispatcher),
        )
        val hdfcId = db.accounts().insert(TestFixtures.account(name = "HDFC"))
        val existingDay = LocalDate.of(2026, 9, 5).toEpochDay()
        db.transactions().insert(
            TestFixtures.tx(accountId = hdfcId, dateEpochDay = existingDay, amountPaise = 350_50L, description = "Swiggy"),
        )
        val existing = db.transactions().observeAll().first()

        vm.parseStatementText(
            format = StatementFormat.HDFC_SAVINGS,
            text = TestFixtures.loadResource("hdfc_savings_synthetic.pdf.txt"),
            filename = "hdfc.pdf",
            accountId = hdfcId,
            categories = categoriesByKey.values.toList(),
            existingTransactions = existing,
        )
        val initial = vm.state.value as ImportState.Review
        assertEquals(1, initial.batch.transactions.count { it.status == ImportStatus.DUPLICATE })

        // Confirm with 0 accepted transactions fails cleanly with ImportState.Error
        vm.confirmImport(context = null)
        assertTrue(vm.state.value is ImportState.Error)

        // removeAllDuplicates moves duplicates to REMOVED
        vm.parseStatementText(
            format = StatementFormat.HDFC_SAVINGS,
            text = TestFixtures.loadResource("hdfc_savings_synthetic.pdf.txt"),
            filename = "hdfc.pdf",
            accountId = hdfcId,
            categories = categoriesByKey.values.toList(),
            existingTransactions = existing,
        )
        vm.removeAllDuplicates()
        val afterRemoveDup = vm.state.value as ImportState.Review
        assertTrue(
            afterRemoveDup.batch.transactions
                .filter { it.status == ImportStatus.DUPLICATE }
                .all { it.reviewStatus == ReviewStatus.REMOVED },
        )
        vm.acceptAllFromAccount(hdfcId)
        val afterAcc = vm.state.value as ImportState.Review
        assertEquals(7, afterAcc.batch.transactions.count { it.isAccepted })
        vm.cancelImport()
        assertEquals(ImportState.Idle, vm.state.value)
    }
}
