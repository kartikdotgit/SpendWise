package com.spendtrack.app.importer.ui

import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.importer.detector.StatementFormat
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportBatch
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.model.ReviewStatus
import com.spendtrack.app.importer.model.StatementFileEntry
import com.spendtrack.app.importer.parser.HdfcSavingsParser
import com.spendtrack.app.importer.parser.IciciCreditCardParser
import com.spendtrack.app.importer.parser.SbiSavingsParser
import com.spendtrack.app.importer.parser.SliceAtomParser
import com.spendtrack.app.importer.parser.SliceCreditCardParser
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        val cardCredit = db.transactions().getById(cardPayment.transactionId!!)!!
        assertEquals(TransactionType.INCOME, cardCredit.type)
        assertEquals(cardId, cardCredit.accountId)
        assertNull(cardCredit.destinationAccountId)
        assertFalse(cardCredit.recordAsIncome)
        assertTrue(db.transactions().observeAll().first().filter { it.type == TransactionType.TRANSFER }.all {
            it.accountId > 0L && it.destinationAccountId != null && it.destinationAccountId != it.accountId
        })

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

        val financeRepo = FinanceRepository(db)
        financeRepo.updateTransaction(cardCredit.copy(amountPaise = 2_500L))
        assertEquals(2_500L, db.accounts().getById(cardId)!!.balancePaise)
        assertEquals(2_500L, db.cardPayments().observeAll().first().single().amountPaise)
        financeRepo.deleteTransaction(cardCredit.id)
        assertEquals(5_000L, db.accounts().getById(cardId)!!.balancePaise)
        assertTrue(db.cardPayments().observeAll().first().isEmpty())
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

    @Test
    fun unmatchedIncomingCreditTransfer_importsAsIncomeAndDeletesWithZeroDriftAndAccurateDailyBalance() = runTest {
        val financeRepo = FinanceRepository(db)
        val initialBal = 10_000_00L
        val sbiId = db.accounts().insert(
            TestFixtures.account(name = "SBI Savings", bank = "SBI", balancePaise = initialBal, syncId = "sbi-c9"),
        )
        val d1 = LocalDate.of(2026, 9, 24).toEpochDay()
        val d2 = LocalDate.of(2026, 9, 25).toEpochDay()
        val today = LocalDate.of(2026, 9, 26).toEpochDay()

        val incomingTransfer = NormalizedTransaction(
            dateEpochDay = d2,
            amountPaise = 488_900L,
            direction = Direction.CREDIT,
            rawNarration = "DEP TFR UPI/CR/626900000001/AARAVM/HDFC/Self",
            normalizedMerchant = "Self Transfer Credit",
            referenceNumber = "626900000001",
            transactionType = ImporterTransactionType.TRANSFER,
            sourceAccountId = sbiId,
            destinationAccountId = null,
            sourceFilename = "sbi.pdf",
            parserIdentifier = "SBI_SAVINGS_V1",
            duplicateFingerprint = "fp-sbi-in",
            reviewStatus = ReviewStatus.ACCEPTED,
        )
        val batch = ImportBatch(
            files = listOf(StatementFileEntry(filename = "sbi.pdf", format = StatementFormat.SBI_SAVINGS, fileHash = "h-sbi-c9")),
            accountMappings = mapOf("sbi.pdf" to sbiId),
            transactions = listOf(incomingTransfer),
        )

        val inserted = repo.commitAcceptedBatch(batch, listOf(incomingTransfer)).getOrThrow()
        assertEquals(1, inserted)
        assertEquals(initialBal + 488_900L, db.accounts().getById(sbiId)!!.balancePaise)

        val savedTx = db.transactions().observeAll().first().single()
        assertEquals(TransactionType.INCOME, savedTx.type)
        assertNull(savedTx.destinationAccountId)
        assertEquals(categoriesByKey.getValue("default_income_transfer").id, savedTx.categoryId)

        // Daily balance reconstruction must show pre-transfer day d1 = initialBal, d2 = initialBal + 488_900L
        val dailyBalances = SavingsInterestCalculator.reconstructDailyBalances(
            currentBalancePaise = db.accounts().getById(sbiId)!!.balancePaise,
            todayEpochDay = today,
            accountTransactions = listOf(savedTx),
            startEpochDay = d1,
            endEpochDay = d2,
        )
        assertEquals(initialBal, dailyBalances[d1])
        assertEquals(initialBal + 488_900L, dailyBalances[d2])

        // Delete round-trip must leave exact 0 balance drift
        financeRepo.deleteTransaction(savedTx.id)
        assertEquals(initialBal, db.accounts().getById(sbiId)!!.balancePaise)
    }

    @Test
    fun bankToCardMatchedImport_persistsCardPaymentEntity_andSliceAtomTargetDoesNotAbortBatch() = runTest {
        val sliceMainId = db.accounts().insert(
            TestFixtures.account(
                name = "Slice Savings",
                bank = "Slice",
                balancePaise = 100_000_00L,
                interestRateBps = 525,
                interestCreditFrequency = "DAILY",
                syncId = "slice-main-c9",
            ),
        )
        val sliceAtomId = db.accounts().insert(
            TestFixtures.account(
                name = "Emergency Atom",
                bank = "Slice",
                isSliceAtom = true,
                parentAccountId = sliceMainId,
                balancePaise = 400_000L,
                interestRateBps = 525,
                interestCreditFrequency = "DAILY",
                syncId = "slice-atom-c9",
            ),
        )
        val hdfcId = db.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", balancePaise = 50_000_00L, syncId = "hdfc-c9"))
        val sliceCardId = db.accounts().insert(TestFixtures.account(name = "Slice Card", bank = "Slice", isCreditCard = true, balancePaise = 50_000L, syncId = "card-c9"))

        val vm = ImportViewModel(
            importRepository = repo,
            parsers = mapOf(
                StatementFormat.SLICE_SAVINGS to SliceSavingsParser(),
                StatementFormat.SLICE_CREDIT_CARD to SliceCreditCardParser(),
                StatementFormat.HDFC_SAVINGS to HdfcSavingsParser(),
                StatementFormat.SLICE_ATOM to SliceAtomParser(),
            ),
            customScope = TestScope(StandardTestDispatcher(testScheduler)),
        )

        // 1. Bank debit + Slice CC repayment in same batch must preserve CARD_PAYMENT and persist CardPaymentEntity
        // 2. HDFC transfer debit of same amount as Slice Atom credit must NOT auto-pair into Slice Atom and abort the batch
        val sliceMainText = """
            DATE DETAILS REF NO. AMOUNT BALANCE
            02 Sep '26 UPI-Debit-145656570004-slice small finance-NESF0SLCUPI-ccrepayments@slc-CCPayments 202609020004 -₹210.00 ₹9,790.00
        """.trimIndent()
        val sliceCcText = """
            Refunds & repayments
            Repayment ₹210.00
            2 Sep '26
            End of Statement
        """.trimIndent()
        val hdfcText = """
            Date Narration Chq./Ref.No. Value Dt Withdrawal Amt. Deposit Amt. Closing Balance
            02/09/26 UPI-SELF TRANSFER-999888 0000090010000009 02/09/26 50.00 49,950.00
        """.trimIndent()
        val atomInterestOnlyText = """
            DATE DETAILS REF NO. AMOUNT BALANCE
            02 Sep '26 Daily interest cr. for 01-Sep-2026 690492002 ₹50.00 ₹4,050.00
        """.trimIndent()

        val files = listOf(
            StatementFileEntry(filename = "slice_main.pdf", format = StatementFormat.SLICE_SAVINGS, fileHash = "hm1", rawText = sliceMainText),
            StatementFileEntry(filename = "slice_cc.pdf", format = StatementFormat.SLICE_CREDIT_CARD, fileHash = "hm2", rawText = sliceCcText),
            StatementFileEntry(filename = "hdfc.pdf", format = StatementFormat.HDFC_SAVINGS, fileHash = "hm3", rawText = hdfcText),
            StatementFileEntry(filename = "atom.pdf", format = StatementFormat.SLICE_ATOM, fileHash = "hm4", rawText = atomInterestOnlyText),
        )
        val mappings = mapOf(
            "slice_main.pdf" to sliceMainId,
            "slice_cc.pdf" to sliceCardId,
            "hdfc.pdf" to hdfcId,
            "atom.pdf" to sliceAtomId,
        )
        vm.seedAccountMappingForTest(files, mappings)
        vm.confirmAccountMapping(
            context = null,
            categories = categoriesByKey.values.toList(),
            existingTransactions = emptyList(),
            accounts = listOf(sliceMainId, sliceAtomId, hdfcId, sliceCardId).mapNotNull { db.accounts().getById(it) },
        )

        val review = withContext(Dispatchers.Default) {
            withTimeout(5_000L) { vm.state.first { it is ImportState.Review } as ImportState.Review }
        }
        val bankToCard = review.batch.transactions.first { it.sourceAccountId == sliceMainId }
        assertEquals(ImporterTransactionType.CARD_PAYMENT, bankToCard.transactionType)
        assertEquals(sliceCardId, bankToCard.destinationAccountId)
        assertTrue(review.batch.transactions.none { it.sourceAccountId == hdfcId && it.destinationAccountId == sliceAtomId })

        vm.acceptAllHighConfidence()
        vm.confirmImport(context = null)
        val terminal = withContext(Dispatchers.Default) {
            withTimeout(5_000L) { vm.state.first { it is ImportState.Success || it is ImportState.Error } }
        }
        assertTrue("Expected Success, got $terminal", terminal is ImportState.Success)

        val cp = db.cardPayments().observeAll().first().single()
        assertEquals(sliceMainId, cp.sourceAccountId)
        assertEquals(sliceCardId, cp.cardAccountId)
        assertEquals(210_00L, cp.amountPaise)

        // Direct external income/expense into Slice Atom in commitAcceptedBatch else branch must still be rejected
        val directExternalAtomIncome = NormalizedTransaction(
            dateEpochDay = LocalDate.of(2026, 9, 5).toEpochDay(),
            amountPaise = 10_000L,
            direction = Direction.CREDIT,
            rawNarration = "Salary",
            normalizedMerchant = "Salary",
            referenceNumber = null,
            transactionType = ImporterTransactionType.INCOME,
            sourceAccountId = sliceAtomId,
            sourceFilename = "bad.pdf",
            parserIdentifier = "TEST",
            duplicateFingerprint = "bad-atom",
            reviewStatus = ReviewStatus.ACCEPTED,
        )
        val badResult = repo.commitAcceptedBatch(
            ImportBatch(
                files = listOf(StatementFileEntry(filename = "bad.pdf", format = StatementFormat.SLICE_ATOM, fileHash = "hbad")),
                accountMappings = mapOf("bad.pdf" to sliceAtomId),
                transactions = listOf(directExternalAtomIncome),
            ),
            listOf(directExternalAtomIncome),
        )
        assertTrue(badResult.isFailure)
    }

    @Test
    fun annotateSliceInterestMismatches_sortsReverseChronologicalEodCorrectly() = runTest {
        val vm = ImportViewModel(
            importRepository = repo,
            parsers = emptyMap(),
            customScope = TestScope(StandardTestDispatcher(testScheduler)),
        )
        val sliceAcc = TestFixtures.account(name = "Slice", bank = "Slice", interestRateBps = 525, interestCreditFrequency = "DAILY")
        val d4 = LocalDate.of(2026, 9, 4).toEpochDay()
        val d5 = LocalDate.of(2026, 9, 5).toEpochDay()
        // Reverse-chronological order:
        // d5 interest posted, then d4 evening spend (EOD bal = 100,000_00L), then d4 morning deposit (intraday bal = 200,000_00L)
        val reversed = listOf(
            NormalizedTransaction(
                dateEpochDay = d5,
                amountPaise = 14_38L,
                direction = Direction.CREDIT,
                rawNarration = "Interest Cr. for 04-Sep-2026",
                normalizedMerchant = "Interest for 04-Sep-2026",
                referenceNumber = null,
                transactionType = ImporterTransactionType.INTEREST,
                sourceAccountId = 1L,
                balanceAfterPaise = 100_014_38L,
                sourceFilename = "s.pdf",
                parserIdentifier = "SLICE",
                duplicateFingerprint = "1",
            ),
            NormalizedTransaction(
                dateEpochDay = d4,
                amountPaise = 100_000_00L,
                direction = Direction.DEBIT,
                rawNarration = "Evening withdrawal",
                normalizedMerchant = "Withdrawal",
                referenceNumber = null,
                transactionType = ImporterTransactionType.EXPENSE,
                sourceAccountId = 1L,
                balanceAfterPaise = 100_000_00L,
                sourceFilename = "s.pdf",
                parserIdentifier = "SLICE",
                duplicateFingerprint = "2",
            ),
            NormalizedTransaction(
                dateEpochDay = d4,
                amountPaise = 200_000_00L,
                direction = Direction.CREDIT,
                rawNarration = "Morning deposit",
                normalizedMerchant = "Deposit",
                referenceNumber = null,
                transactionType = ImporterTransactionType.INCOME,
                sourceAccountId = 1L,
                balanceAfterPaise = 200_000_00L,
                sourceFilename = "s.pdf",
                parserIdentifier = "SLICE",
                duplicateFingerprint = "3",
            ),
        )
        val annotated = vm.annotateSliceInterestMismatches(reversed, sliceAcc)
        val expectedOnEod = SavingsInterestCalculator.calculateNominalDailyInterestPaise(100_000_00L, 525, LocalDate.of(2026, 9, 4))
        assertEquals(expectedOnEod, annotated.first().calculatedInterestPaise)
    }

    @Test
    fun importViewModel_keysDuplicateDisplayFilenamesSeparatelyByFileKey() = runTest {
        val hdfcId = db.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", balancePaise = 50_000_00L))
        val sbiId = db.accounts().insert(TestFixtures.account(name = "SBI", bank = "SBI", balancePaise = 50_000_00L))
        val vm = ImportViewModel(
            importRepository = repo,
            parsers = mapOf(
                StatementFormat.HDFC_SAVINGS to HdfcSavingsParser(),
                StatementFormat.SBI_SAVINGS to SbiSavingsParser(),
            ),
            customScope = TestScope(StandardTestDispatcher(testScheduler)),
        )
        val file1 = StatementFileEntry(
            filename = "statement.pdf",
            fileKey = "content://downloads/dirA/statement.pdf",
            format = StatementFormat.HDFC_SAVINGS,
            fileHash = "hashA",
            rawText = TestFixtures.loadResource("hdfc_savings_synthetic.pdf.txt"),
        )
        val file2 = StatementFileEntry(
            filename = "statement.pdf",
            fileKey = "content://downloads/dirB/statement.pdf",
            format = StatementFormat.SBI_SAVINGS,
            fileHash = "hashB",
            rawText = TestFixtures.loadResource("sbi_savings_synthetic.pdf.txt"),
        )
        vm.seedAccountMappingForTest(listOf(file1, file2), mapOf(file1.fileKey to hdfcId, file2.fileKey to sbiId))
        vm.updateAccountMapping(file2.fileKey, sbiId)
        vm.confirmAccountMapping(
            context = null,
            categories = categoriesByKey.values.toList(),
            existingTransactions = emptyList(),
            accounts = listOfNotNull(db.accounts().getById(hdfcId), db.accounts().getById(sbiId)),
        )
        val review = withContext(Dispatchers.Default) {
            withTimeout(5_000L) { vm.state.first { it is ImportState.Review } as ImportState.Review }
        }
        assertEquals(8, review.batch.transactions.count { it.sourceAccountId == hdfcId })
        assertEquals(4, review.batch.transactions.count { it.sourceAccountId == sbiId })
    }

    @Test
    fun importScreenHelpers_renderTypesFilterCategoriesAndValidateTransferDestinations() = runTest {
        val hdfc = TestFixtures.account(id = 1L, name = "HDFC", bank = "HDFC")
        val sliceMain = TestFixtures.account(id = 2L, name = "Slice Savings", bank = "Slice")
        val sliceAtom = TestFixtures.account(id = 3L, name = "Goal Atom", bank = "Slice", isSliceAtom = true, parentAccountId = 2L)
        val sliceCard = TestFixtures.account(id = 4L, name = "Slice Card", bank = "Slice", isCreditCard = true)
        val accounts = listOf(hdfc, sliceMain, sliceAtom, sliceCard)

        val baseTx = NormalizedTransaction(
            dateEpochDay = TestFixtures.FIXED_EPOCH_DAY,
            amountPaise = 500_00L,
            direction = Direction.CREDIT,
            rawNarration = "Sample",
            normalizedMerchant = "Sample",
            referenceNumber = null,
            transactionType = ImporterTransactionType.UNKNOWN,
            sourceAccountId = 1L,
            sourceFilename = "s.pdf",
            parserIdentifier = "TEST",
            duplicateFingerprint = "fp",
        )

        // UNKNOWN CREDIT -> resolves to INCOME in EditTransactionDialog, "+" positive sign in Review
        assertEquals(ImporterTransactionType.INCOME, resolveInitialEditTransactionType(baseTx))
        assertEquals("+" to true, resolveReviewDisplaySign(baseTx))

        // UNKNOWN DEBIT -> resolves to EXPENSE in EditTransactionDialog, "-" negative sign in Review
        val unknownDebit = baseTx.copy(direction = Direction.DEBIT)
        assertEquals(ImporterTransactionType.EXPENSE, resolveInitialEditTransactionType(unknownDebit))
        assertEquals("-" to false, resolveReviewDisplaySign(unknownDebit))

        // INTEREST & CARD_PAYMENT render as INCOME / TRANSFER respectively in toggle (never EXPENSE)
        assertEquals(
            ImporterTransactionType.INCOME,
            normalizeEditTransactionTypeForToggle(ImporterTransactionType.INTEREST, Direction.CREDIT),
        )
        assertEquals(
            ImporterTransactionType.TRANSFER,
            normalizeEditTransactionTypeForToggle(ImporterTransactionType.CARD_PAYMENT, Direction.CREDIT),
        )

        // Edited EXPENSE with stale CREDIT direction still renders negative
        assertEquals(
            "-" to false,
            resolveReviewDisplaySign(baseTx.copy(transactionType = ImporterTransactionType.EXPENSE, direction = Direction.CREDIT, isEdited = true)),
        )

        // Category dropdown excludes disabled and system categories (like Net Settlement Round-off)
        val cats = categoriesByKey.values.toMutableList()
        cats += CategoryEntity(id = 999L, name = "Disabled Income", isIncomeCategory = true, isDisabled = true)
        val selectableIncome = filterImportEditableCategories(cats, isIncome = true)
        assertTrue(selectableIncome.none { it.isDisabled || it.isSystemCategory })
        assertTrue(selectableIncome.any { it.name == "Interest" })
        val selectableExpense = filterImportEditableCategories(cats, isIncome = false)
        assertTrue(selectableExpense.none { it.isDisabled || it.isSystemCategory })

        // TRANSFER validation rejects null, self, and disallowed Slice Atom destinations
        assertNotNull(validateEditTransactionSave(500_00L, ImporterTransactionType.TRANSFER, hdfc.id, null, accounts))
        assertNotNull(validateEditTransactionSave(500_00L, ImporterTransactionType.TRANSFER, hdfc.id, hdfc.id, accounts))
        assertNotNull(validateEditTransactionSave(500_00L, ImporterTransactionType.TRANSFER, hdfc.id, sliceAtom.id, accounts))
        assertNull(validateEditTransactionSave(500_00L, ImporterTransactionType.TRANSFER, sliceMain.id, sliceAtom.id, accounts))
        assertNull(validateEditTransactionSave(500_00L, ImporterTransactionType.TRANSFER, hdfc.id, sliceMain.id, accounts))

        // Standalone CARD_PAYMENT on credit card is valid; bank CARD_PAYMENT requires card destination
        assertNull(validateEditTransactionSave(210_00L, ImporterTransactionType.CARD_PAYMENT, sliceCard.id, null, accounts))
        assertNotNull(validateEditTransactionSave(210_00L, ImporterTransactionType.CARD_PAYMENT, hdfc.id, null, accounts))
        assertNull(validateEditTransactionSave(210_00L, ImporterTransactionType.CARD_PAYMENT, hdfc.id, sliceCard.id, accounts))
        assertNotNull(validateEditTransactionSave(210_00L, ImporterTransactionType.CARD_PAYMENT, hdfc.id, sliceMain.id, accounts))
    }
}
