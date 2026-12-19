package com.spendtrack.app.importer

import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.domain.formatIndianMoney
import com.spendtrack.app.importer.detector.StatementFormat
import com.spendtrack.app.importer.duplicate.DuplicateDetector
import com.spendtrack.app.importer.matching.TransferMatcher
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportBatch
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.model.ReviewStatus
import com.spendtrack.app.importer.model.StatementFileEntry
import com.spendtrack.app.importer.normalization.MerchantNormalizer
import com.spendtrack.app.importer.reconciliation.Reconciler
import com.spendtrack.app.importer.repository.ImportRepository
import com.spendtrack.app.notifications.*
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import com.spendtrack.app.ui.dashboard.CreditCardBillCalculator
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.spending.NON_CASH_ACCOUNT_FILTER_ID
import com.spendtrack.app.ui.spending.SpendingFilterState
import com.spendtrack.app.ui.spending.SpendingKindMode
import com.spendtrack.app.ui.spending.buildSpendingPeriodOptionsCancellable
import com.spendtrack.app.ui.spending.deriveSpendingPresentationCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/**
 * TEST-07 combined statement, notification, reporting, IR-24..27, and F04 fixture suite.
 *
 * Uses synthetic notification inputs only (zero real notifications or device records).
 * Expected-red cases assert the TRUE invariant and print exact observed diagnostics.
 */
class StatementAndReportingFixturesTest {

    private val day = LocalDate.of(2026, 11, 5).toEpochDay()
    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var financeRepo: FinanceRepository
    private lateinit var importRepo: ImportRepository
    private lateinit var categoriesByKey: Map<String, CategoryEntity>

    @Before
    fun setUp() = runTest {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        financeRepo = FinanceRepository(db)
        importRepo = ImportRepository(db)
        categoriesByKey = TestFixtures.seedStandardCategories(db)
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    private fun importedTx(
        id: String,
        sourceAccountId: Long,
        amountPaise: Long,
        direction: Direction,
        type: ImporterTransactionType,
        merchant: String,
        narration: String = merchant,
        ref: String? = null,
        dateEpochDay: Long = day,
        destinationAccountId: Long? = null,
        balanceAfterPaise: Long? = null,
        filename: String = "stmt.pdf",
    ) = NormalizedTransaction(
        id = id,
        dateEpochDay = dateEpochDay,
        amountPaise = amountPaise,
        direction = direction,
        rawNarration = narration,
        normalizedMerchant = merchant,
        referenceNumber = ref,
        transactionType = type,
        sourceAccountId = sourceAccountId,
        destinationAccountId = destinationAccountId,
        balanceAfterPaise = balanceAfterPaise,
        sourceFilename = filename,
        parserIdentifier = "TEST07_V1",
        duplicateFingerprint = "fp-$id",
        reviewStatus = ReviewStatus.ACCEPTED,
    )

    // --- Passing controls ---

    @Test
    fun control_sw10_twoLegitimateEqualPaymentsWithDistinctReferences_remainDistinct() {
        val existing = listOf(
            TestFixtures.tx(id = 1L, accountId = 1L, dateEpochDay = day, amountPaise = 500_00L, description = "North Cafe", externalHash = "ref:AAA111"),
        )
        val imported = listOf(
            importedTx("n1", 1L, 500_00L, Direction.DEBIT, ImporterTransactionType.EXPENSE, "North Cafe", ref = "BBB222"),
            importedTx("n2", 1L, 500_00L, Direction.DEBIT, ImporterTransactionType.EXPENSE, "North Cafe", ref = "CCC333"),
        )
        val flagged = DuplicateDetector.flagDuplicates(imported, existing)
        // Both distinct-ref equal payments must remain importable (at most 1 may match the unreferenced existing row).
        assertEquals(2, flagged.size)
        assertTrue(flagged.any { it.status == ImportStatus.NEW })
    }

    @Test
    fun control_f03_allocationOnlyRefresh_updatesNonCashConsumersConsistently() {
        val today = LocalDate.of(2026, 12, 8)
        val tx = TestFixtures.tx(
            id = 1L,
            accountId = 1L,
            dateEpochDay = today.toEpochDay(),
            amountPaise = 500L,
            type = TransactionType.INCOME,
            description = "Settlement Receipt",
            isExcludedFromCalculations = true,
            keepInAccountBalance = false,
            originalExpenseId = 99L,
        )
        val filter = SpendingFilterState(kindMode = SpendingKindMode.ALL, selectedAccountIds = setOf(NON_CASH_ACCOUNT_FILTER_ID))
        val noAlloc = deriveSpendingPresentationCancellable(filter, listOf(tx), emptyList(), emptyList(), today = today, isActive = { true })
        val nonCashAlloc = SettlementAllocationEntity(1L, 1L, 2L, 500L, "A", OwedDirection.OWED_TO_ME, today.toEpochDay(), affectedAccountBalance = false)
        val withNonCash = deriveSpendingPresentationCancellable(filter, listOf(tx), emptyList(), emptyList(), today = today, settlementAllocations = listOf(nonCashAlloc), isActive = { true })
        val periodsWithNonCash = buildSpendingPeriodOptionsCancellable(filter, listOf(tx), emptyList(), emptyList(), today = today, settlementAllocations = listOf(nonCashAlloc), isActive = { true })
        val withCash = deriveSpendingPresentationCancellable(
            filter, listOf(tx), emptyList(), emptyList(), today = today, settlementAllocations = listOf(nonCashAlloc.copy(affectedAccountBalance = true)), isActive = { true },
        )

        assertEquals(0, noAlloc.summaryCount)
        assertEquals(1, withNonCash.summaryCount)
        assertEquals(1, periodsWithNonCash.maxOf { it.transactionCount })
        assertEquals(0, withCash.summaryCount)
    }

    @Test
    fun control_f04_signedExtremes_preserveMinFormatAndFlagOverflow() {
        val today = LocalDate.of(2026, 12, 8)
        val prevMonth = YearMonth.from(today).minusMonths(1)
        val cutoff = prevMonth.atEndOfMonth().toEpochDay()
        val mx = Long.MAX_VALUE
        val bank = TestFixtures.account(id = 1L, balancePaise = mx)
        val card = TestFixtures.account(id = 2L, balancePaise = mx, isCreditCard = true)
        val pay = TestFixtures.tx(id = 1L, accountId = 1L, destinationAccountId = 2L, dateEpochDay = today.toEpochDay(), amountPaise = 1L, type = TransactionType.TRANSFER)

        val exact = NetWorthCalculator.reconstructHistoricalAccountsChecked(listOf(bank, card), emptyList(), cutoff)
        assertFalse(exact.needsReview)
        val over = NetWorthCalculator.reconstructHistoricalAccountsChecked(listOf(bank, card), listOf(pay), cutoff)
        assertTrue(over.needsReview)
        val canceled = NetWorthCalculator.reconstructHistoricalAccountsChecked(
            listOf(bank.copy(balancePaise = 0L)),
            listOf(
                TestFixtures.tx(1L, today.toEpochDay(), "A", mx, accountId = 1L, type = TransactionType.EXPENSE),
                TestFixtures.tx(2L, today.toEpochDay(), "B", 100L, accountId = 1L, type = TransactionType.EXPENSE),
                TestFixtures.tx(3L, today.toEpochDay(), "C", 100L, accountId = 1L, type = TransactionType.INCOME),
            ),
            cutoff,
        )
        assertFalse(canceled.needsReview)
        assertEquals(mx, canceled.accounts.single().balancePaise)
        assertEquals("−₹92,23,37,20,36,85,47,758.08", formatIndianMoney(Long.MIN_VALUE))
    }

    @Test
    fun control_ir27_distinguishesNotificationDraftPostingAndNonTransactionNoise() = runTest {
        val hdfcId = db.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", maskedNumber = "9001", balancePaise = 50_000L))
        val draftRepo = NotificationDraftRepository(db, KeywordDictionary.load(null), financeRepo)

        // 1. Non-transaction OTP noise -> zero drafts, zero transactions, balance unchanged.
        val otp = draftRepo.ingestNotification(
            TestFixtures.capturedNotification("HDFC Bank", "Your OTP for Rs 500 txn is 482910. Do not share."),
        )
        assertTrue(otp is CaptureResult.Ignored)
        assertTrue(db.pendingTransactions().observeAll().first().isEmpty())
        assertTrue(db.transactions().observeAll().first().isEmpty())
        assertEquals(50_000L, db.accounts().getById(hdfcId)!!.balancePaise)

        // 2. Genuine debit notification -> pending draft ONLY (no financial posting yet).
        val cap = draftRepo.ingestNotification(
            TestFixtures.capturedNotification("HDFC Bank", "Rs.350.00 debited from A/c XX9001 at Swiggy. Ref 624860450333"),
        ) as CaptureResult.Created
        assertEquals(PendingTransactionStatus.PENDING, cap.draft.status)
        assertTrue(db.transactions().observeAll().first().isEmpty())
        assertEquals(50_000L, db.accounts().getById(hdfcId)!!.balancePaise)

        // 3. Explicit approval -> confirmed transaction AND wallet posting.
        val approved = draftRepo.approveDraft(cap.draft.id) as ApproveResult.Approved
        assertNotNull(db.transactions().getById(approved.transactionId))
        assertEquals(15_000L, db.accounts().getById(hdfcId)!!.balancePaise)
    }

    @Test
    fun control_ir25_distinctRrnsWithin20Seconds_createSeparateDrafts() = runTest {
        val t0 = TestFixtures.FIXED_NOW_MS
        val acc = TestFixtures.account(id = 1L, name = "HDFC", maskedNumber = "9001")
        val existing = PendingTransactionEntity(
            id = 10L, rawTitle = "HDFC", rawText = "Rs 350", sourcePackage = "com.google.android.apps.messaging",
            postedAt = t0, amountPaise = 35_000L, type = TransactionType.EXPENSE, merchantName = "Swiggy",
            matchedAccountId = 1L, utrOrRef = "111111111111", upiReference = "111111111111", status = PendingTransactionStatus.PENDING,
        )
        val second = ParsedTransactionSignal(
            channel = NotificationSourceChannel.BANK_UPI_APP, packageName = "com.phonepe.app", senderLabel = "PhonePe",
            amountPaise = 35_000L, transactionType = TransactionType.EXPENSE, accountLast4 = "9001", resolvedAccountId = 1L,
            destinationAccountId = null, merchantName = "Swiggy", vpa = null, upiReference = "222222222222",
            eventTimestampMs = t0 + 10_000L, confidenceScore = 95, isGenericMerchant = false,
            rawTitle = "PhonePe", rawText = "Paid Rs 350 to Swiggy",
        )
        val decision = DraftFusionEngine.fuse(
            incoming = second, referenceCandidates = emptyList(), fuzzyCandidates = listOf(existing),
            pairedTransferCandidates = emptyList(), oppositeLegCandidates = emptyList(),
            accounts = listOf(acc), categories = categoriesByKey.values.toList(), selfTransferNames = emptySet(),
            resolveCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            resolveFallbackCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            hasSavedMerchantRule = { false }, nowMs = t0 + 10_000L,
        )
        assertTrue(decision is FusionDecision.CreateNew)
    }

    // --- Expected-red counterexamples (assert the TRUE invariant!) ---

    @Test
    fun sw07_cardFirstThenFundedBankPayment_mustCompleteOneEconomicPaymentTo9000Each() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "Bank", balancePaise = 10_000L))
        val cardId = db.accounts().insert(TestFixtures.account(name = "Card", isCreditCard = true, balancePaise = 10_000L))

        val cardOnly = importedTx(
            "cc1", cardId, 1_000L, Direction.CREDIT, ImporterTransactionType.CARD_PAYMENT,
            "Repayment", "BBPS Payment received", filename = "card.pdf",
        )
        importRepo.commitAcceptedBatch(
            ImportBatch(listOf(StatementFileEntry(filename = "card.pdf", format = StatementFormat.ICICI_CREDIT_CARD, fileHash = "h-card")), mapOf("card.pdf" to cardId), listOf(cardOnly)),
            listOf(cardOnly),
        ).getOrThrow()

        val bankLeg = importedTx(
            "bk1", bankId, 1_000L, Direction.DEBIT, ImporterTransactionType.CARD_PAYMENT,
            "Card Payment", "CC BillPay", destinationAccountId = cardId, filename = "bank.pdf",
        )
        importRepo.commitAcceptedBatch(
            ImportBatch(listOf(StatementFileEntry(filename = "bank.pdf", format = StatementFormat.HDFC_SAVINGS, fileHash = "h-bank")), mapOf("bank.pdf" to bankId), listOf(bankLeg)),
            listOf(bankLeg),
        ).getOrThrow()

        val bankAfter = db.accounts().getById(bankId)!!.balancePaise
        val cardAfter = db.accounts().getById(cardId)!!.balancePaise
        assertEquals(
            "SW-07 card-first then bank-funded payment must end at bank=9000, cardDebt=9000 (observed bank=$bankAfter, cardDebt=$cardAfter)",
            listOf(9_000L, 9_000L),
            listOf(bankAfter, cardAfter),
        )
    }

    @Test
    fun ir08_cardFundedCardPayment_mustRejectWithBoth10000Unchanged() = runTest {
        val cardAId = db.accounts().insert(TestFixtures.account(name = "Card A", isCreditCard = true, balancePaise = 10_000L))
        val cardBId = db.accounts().insert(TestFixtures.account(name = "Card B", isCreditCard = true, balancePaise = 10_000L))
        val cardA = db.accounts().getById(cardAId)!!
        val cardB = db.accounts().getById(cardBId)!!

        val debit = importedTx("a1", cardAId, 1_000L, Direction.DEBIT, ImporterTransactionType.EXPENSE, "Card bill pay", "Credit Card BillPay", ref = "CP123456", filename = "a.pdf")
        val credit = importedTx("b1", cardBId, 1_000L, Direction.CREDIT, ImporterTransactionType.CARD_PAYMENT, "Repayment", "Credit Card Repayment", ref = "CP123456", filename = "b.pdf")
        val matched = TransferMatcher.matchTransfers(listOf(debit, credit), mapOf(cardAId to cardA, cardBId to cardB))
        val batchRes = importRepo.commitAcceptedBatch(
            ImportBatch(
                listOf(StatementFileEntry(filename = "a.pdf", format = StatementFormat.ICICI_CREDIT_CARD, fileHash = "ha"), StatementFileEntry(filename = "b.pdf", format = StatementFormat.SLICE_CREDIT_CARD, fileHash = "hb")),
                mapOf("a.pdf" to cardAId, "b.pdf" to cardBId),
                matched,
            ),
            matched,
        )
        val balA = db.accounts().getById(cardAId)!!.balancePaise
        val balB = db.accounts().getById(cardBId)!!.balancePaise
        assertTrue(
            "IR-08 card->card payment must be rejected leaving both 10,000 unchanged (res=$batchRes, cardA=$balA, cardB=$balB)",
            batchRes.isFailure && balA == 10_000L && balB == 10_000L,
        )
    }

    @Test
    fun ir09_staleMissingSourceAccountAtCommit_mustLeaveNoRowHashOrBalanceDelta() = runTest {
        val foodCat = categoriesByKey.getValue("default_expense_food_dining").id
        val staleRow = importedTx("s1", sourceAccountId = 999L, amountPaise = 1_500L, direction = Direction.DEBIT, type = ImporterTransactionType.EXPENSE, merchant = "Swiggy").copy(categoryId = foodCat)
        val res = importRepo.commitAcceptedBatch(
            ImportBatch(listOf(StatementFileEntry(filename = "stale.pdf", format = StatementFormat.HDFC_SAVINGS, fileHash = "h-stale")), mapOf("stale.pdf" to 999L), listOf(staleRow)),
            listOf(staleRow),
        )
        val txCount = db.transactions().observeAll().first().size
        val hashRecorded = importRepo.checkIsAlreadyImported("h-stale")
        assertTrue(
            "IR-09 stale account 999 must fail cleanly with 0 rows and no hash (res=$res, txCount=$txCount, hashRecorded=$hashRecorded)",
            res.isFailure && txCount == 0 && !hashRecorded,
        )
    }

    @Test
    fun sw10_differentMerchantsSameDaySameAmountNoRef_mustNotAutoFlagAsDuplicate() {
        val existing = listOf(
            TestFixtures.tx(id = 1L, accountId = 1L, dateEpochDay = day, amountPaise = 500_00L, description = "Swiggy"),
        )
        val imported = listOf(
            importedTx("dm1", 1L, 500_00L, Direction.DEBIT, ImporterTransactionType.EXPENSE, "Metro Pharmacy", ref = null),
        )
        val flagged = DuplicateDetector.flagDuplicates(imported, existing).single()
        assertNotEquals(
            "SW-10 different merchant ('Metro Pharmacy' vs 'Swiggy') with no ref must not be auto-flagged DUPLICATE (status=${flagged.status})",
            ImportStatus.DUPLICATE,
            flagged.status,
        )
    }

    @Test
    fun sw15_zeroCheckpointComparisons_mustNotClaimSuccessfulReconciliation() {
        val zeroCheckpoints = listOf(
            importedTx("z1", 1L, 1_000L, Direction.DEBIT, ImporterTransactionType.EXPENSE, "Cafe", balanceAfterPaise = null),
        )
        val result = Reconciler.reconcile(zeroCheckpoints)
        assertFalse(
            "SW-15 Reconciler must not label 0 balance checkpoints as successful (result=$result)",
            result.isSuccessful,
        )
    }

    @Test
    fun sw16_partialFileCommit_mustNotRecordUntouchedSiblingFileHash() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 50_000L))
        val acceptedA = importedTx("fa1", bankId, 500L, Direction.DEBIT, ImporterTransactionType.EXPENSE, "Swiggy", filename = "a.pdf")
        val skippedB = importedTx("fb1", bankId, 800L, Direction.DEBIT, ImporterTransactionType.EXPENSE, "Zomato", filename = "b.pdf")
            .copy(reviewStatus = ReviewStatus.REMOVED)
        val batch = ImportBatch(
            files = listOf(
                StatementFileEntry(filename = "a.pdf", format = StatementFormat.HDFC_SAVINGS, fileHash = "hash-a"),
                StatementFileEntry(filename = "b.pdf", format = StatementFormat.HDFC_SAVINGS, fileHash = "hash-b"),
            ),
            accountMappings = mapOf("a.pdf" to bankId, "b.pdf" to bankId),
            transactions = listOf(acceptedA, skippedB),
        )
        importRepo.commitAcceptedBatch(batch, listOf(acceptedA)).getOrThrow()
        assertTrue(importRepo.checkIsAlreadyImported("hash-a"))
        assertFalse(
            "SW-16 untouched sibling file 'b.pdf' must not be marked imported after partial commit",
            importRepo.checkIsAlreadyImported("hash-b"),
        )
    }

    @Test
    fun ir10_unmatchedOwnTransferCredit_mustNotBeCountedAsEarnedIncome() = runTest {
        val sbiId = db.accounts().insert(TestFixtures.account(name = "SBI", bank = "SBI", balancePaise = 10_000L))
        val ownCredit = importedTx(
            "own1", sbiId, 5_000L, Direction.CREDIT, ImporterTransactionType.TRANSFER,
            "Self Transfer Credit", "UPI/CR/626900000001/SELF/HDFC", destinationAccountId = null,
        )
        importRepo.commitAcceptedBatch(
            ImportBatch(listOf(StatementFileEntry(filename = "sbi.pdf", format = StatementFormat.SBI_SAVINGS, fileHash = "h-own")), mapOf("sbi.pdf" to sbiId), listOf(ownCredit)),
            listOf(ownCredit),
        ).getOrThrow()
        val saved = db.transactions().observeAll().first().single()
        assertFalse(
            "IR-10 unmatched own incoming transfer must not be counted as earned income (recordAsIncome=${saved.recordAsIncome}, type=${saved.type}, cat=${saved.categoryId})",
            saved.recordAsIncome,
        )
    }

    @Test
    fun sw08_standalonePaymentVsFundedPayment_mustProduceEqualBillDue80000() {
        val card = TestFixtures.account(id = 2L, name = "Card", isCreditCard = true, balancePaise = 110_000L, statementCycleDay = 1)
        val postSpend = TestFixtures.tx(id = 1L, accountId = 2L, dateEpochDay = LocalDate.of(2026, 12, 5).toEpochDay(), amountPaise = 30_000L, type = TransactionType.EXPENSE)
        val standalonePay = TestFixtures.tx(id = 2L, accountId = 2L, dateEpochDay = LocalDate.of(2026, 12, 6).toEpochDay(), amountPaise = 20_000L, type = TransactionType.INCOME, recordAsIncome = false)
        val fundedPay = TestFixtures.tx(id = 2L, accountId = 1L, destinationAccountId = 2L, dateEpochDay = LocalDate.of(2026, 12, 6).toEpochDay(), amountPaise = 20_000L, type = TransactionType.TRANSFER)
        val today = LocalDate.of(2026, 12, 8)
        val billStandalone = CreditCardBillCalculator.calculatePendingBill(card, listOf(postSpend, standalonePay), today)
        val billFunded = CreditCardBillCalculator.calculatePendingBill(card, listOf(postSpend, fundedPay), today)
        assertEquals(
            "SW-08 standalone payment vs funded payment must yield identical 80,000 due " +
                "(standalone=${billStandalone?.statementAmountPaise}, funded=${billFunded?.statementAmountPaise})",
            listOf(80_000L, 80_000L),
            listOf(billStandalone?.statementAmountPaise, billFunded?.statementAmountPaise),
        )
    }

    @Test
    fun ir26_sliceStatementBoundary_15NovTo14Dec_mustExcludeUnbilled4000Spend() {
        // Exact owner IR-26 fixture: Slice cycle 15 Nov through 14 Dec 2026 inclusive;
        // closed statement 393,300 paise + new-cycle spend 4,000 paise on 15 Dec 2026 = 397,300 current outstanding.
        val sliceCard = TestFixtures.account(
            id = 2L,
            name = "Slice Credit",
            bank = "Slice",
            isCreditCard = true,
            balancePaise = 397_300L,
            statementCycleDay = 15,
        )
        val dec15Spend = TestFixtures.tx(
            id = 1L,
            accountId = 2L,
            dateEpochDay = LocalDate.of(2026, 12, 15).toEpochDay(),
            description = "New cycle spend",
            amountPaise = 4_000L,
            type = TransactionType.EXPENSE,
        )
        val bill = CreditCardBillCalculator.calculatePendingBill(
            account = sliceCard,
            transactions = listOf(dec15Spend),
            todayDate = LocalDate.of(2026, 12, 16),
        )
        assertEquals(
            "IR-26 Slice 15 Nov–14 Dec statement must exclude 4,000 spend on 15 Dec " +
                "(expected=393300, observed=${bill?.statementAmountPaise}, window=${bill?.prevStatementDate}..${bill?.currStatementDate})",
            393_300L,
            bill?.statementAmountPaise,
        )
    }

    @Test
    fun control_ir24_emailSubTextNeverContaminatesMerchantAndKnownAliasesNormalize() {
        val raw = "UPI-Debit-1234567890-STARBUCKS COFFEE-NESF0SLCUPI-ref999"
        val normalized = MerchantNormalizer.normalize(raw)
        val emailSubTextContam = EmailNotificationParser.parse(
            TestFixtures.capturedNotification(
                title = "HDFC Bank",
                text = "Rs 450 debited from A/c XX9001 at Blue Tokai Coffee",
                bigText = "Rs 450.00 debited from A/c XX9001 at Blue Tokai Coffee on 08-12-26. Ref 624860450999.",
                subText = "private.owner@example.com",
                sourcePackage = "com.google.android.gm",
            ),
            listOf(TestFixtures.account(id = 1L, name = "HDFC", bank = "HDFC", maskedNumber = "9001")),
        )
        assertTrue(emailSubTextContam is EmailParseOutcome.Parsed)
        assertFalse((emailSubTextContam as EmailParseOutcome.Parsed).signal.merchantName.contains("private.owner", ignoreCase = true))
        assertEquals(
            "IR-24 MerchantNormalizer extracted contaminated merchant '$normalized' from '$raw'",
            "STARBUCKS COFFEE",
            normalized,
        )
    }

    @Test
    fun ir24_merchantNormalizer_mustNotCorruptHyphenatedMerchantOrPolluteWithRefSuffix() {
        val raw = "UPI-Debit-1234567890-STARBUCKS-COFFEE-HDFC-ref999"
        val normalized = MerchantNormalizer.normalize(raw)
        assertEquals(
            "IR-24 MerchantNormalizer truncated hyphenated merchant '$raw' to '$normalized'",
            "STARBUCKS-COFFEE",
            normalized,
        )
    }

    @Test
    fun control_ir25_crossChannelDuplicateWithin45s_fusesToSingleDraft() = runTest {
        val t0 = TestFixtures.FIXED_NOW_MS
        val acc = TestFixtures.account(id = 1L, name = "HDFC", maskedNumber = "9001")
        val existingSms = PendingTransactionEntity(
            id = 10L, rawTitle = "HDFC Bank", rawText = "Rs 350.00 debited from A/c XX9001 at Swiggy",
            sourcePackage = "com.google.android.apps.messaging", postedAt = t0, amountPaise = 35_000L,
            type = TransactionType.EXPENSE, merchantName = "Swiggy", matchedAccountId = 1L,
            sourceChannels = NotificationSourceChannel.SMS_NOTIFICATION.name, sourceCount = 1,
            status = PendingTransactionStatus.PENDING,
        )
        val appSignal = ParsedTransactionSignal(
            channel = NotificationSourceChannel.BANK_UPI_APP, packageName = "com.phonepe.app", senderLabel = "PhonePe",
            amountPaise = 35_000L, transactionType = TransactionType.EXPENSE, accountLast4 = null, resolvedAccountId = null,
            destinationAccountId = null, merchantName = "Swiggy India", vpa = null, upiReference = null,
            eventTimestampMs = t0 + 45_000L, confidenceScore = 75, isGenericMerchant = false,
            rawTitle = "PhonePe", rawText = "Paid Rs 350 to Swiggy India",
        )
        val decision = DraftFusionEngine.fuse(
            incoming = appSignal, referenceCandidates = emptyList(), fuzzyCandidates = listOf(existingSms),
            pairedTransferCandidates = emptyList(), oppositeLegCandidates = emptyList(),
            accounts = listOf(acc), categories = categoriesByKey.values.toList(), selfTransferNames = emptySet(),
            resolveCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            resolveFallbackCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            hasSavedMerchantRule = { false }, nowMs = t0 + 45_000L,
        )
        assertTrue(
            "IR-25 cross-channel alert for same event (35,000 Swiggy / Swiggy India, 45s apart, missing RRN) " +
                "must fuse rather than creating duplicate draft (decision=$decision)",
            decision is FusionDecision.UpdateExisting,
        )
    }

    @Test
    fun ir27_creditCardBillGenerationReminders_smsAppEmail_mustNotCreateExpenseDrafts() = runTest {
        val coral = TestFixtures.account(id = 2L, name = "ICICI Coral", bank = "ICICI", maskedNumber = "4002", isCreditCard = true, balancePaise = 393_300L)
        val accounts = listOf(coral)
        val samples = listOf(
            "SMS" to TestFixtures.capturedNotification(
                title = "ICICI Bank",
                text = "Your ICICI Bank Credit Card XX4002 bill of Rs 3,933.00 has been generated. Payment due on 02-Jan-2027.",
                sourcePackage = "com.google.android.apps.messaging",
            ),
            "APP" to TestFixtures.capturedNotification(
                title = "slice",
                text = "Your credit card bill of ₹3,933.00 is generated for card ending 4002. Total amount due ₹3,933.00. Pay by 02 Jan.",
                sourcePackage = "indwin.c3.shareapp",
            ),
            "EMAIL" to TestFixtures.capturedNotification(
                title = "ICICI Bank Credit Card",
                text = "Bill generated for your ICICI Bank Credit Card XX4002",
                bigText = "Total amount due is INR 3,933.00 for your ICICI Bank Credit Card XX4002 statement generated on 14-Dec-2026. Due date 02-Jan-2027.",
                sourcePackage = "com.google.android.gm",
            ),
        )
        val createdDrafts = mutableListOf<String>()
        for ((channel, input) in samples) {
            if (channel == "EMAIL") {
                val out = EmailNotificationParser.parse(input, accounts)
                if (out is EmailParseOutcome.Parsed) createdDrafts += "$channel:Parsed(${out.signal.transactionType},${out.signal.amountPaise},${out.signal.merchantName})"
            } else {
                val out = OfflineTransactionParser.parse(input, accounts)
                if (out is ParseOutcome.Parsed) createdDrafts += "$channel:Parsed(${out.transaction.type},${out.transaction.amountPaise},${out.transaction.merchantName})"
            }
        }
        assertTrue(
            "IR-27 credit card bill-generation reminders MUST NOT create expense drafts (observed=$createdDrafts)",
            createdDrafts.isEmpty(),
        )
    }

    @Test
    fun f04_contradictoryAllocationHistory_mustFlagReviewRequired() {
        val today = LocalDate.of(2026, 12, 8)
        val m = YearMonth.from(today).minusMonths(1)
        val cutoff = m.atEndOfMonth().toEpochDay()
        val bank = TestFixtures.account(id = 1L, balancePaise = 5_500L)
        val card = TestFixtures.account(id = 2L, balancePaise = 900L, isCreditCard = true)
        val amb = TestFixtures.tx(
            id = 1L, accountId = 1L, dateEpochDay = today.toEpochDay(), amountPaise = 500L,
            type = TransactionType.INCOME, isExcludedFromCalculations = true, originalExpenseId = 7L,
        )
        val one = SettlementAllocationEntity(1L, 1L, 2L, 250L, "A", OwedDirection.OWED_TO_ME, today.toEpochDay(), true)
        val both = listOf(one, one.copy(id = 2L, affectedAccountBalance = false))
        val hist = NetWorthCalculator.reconstructHistoricalAccountsChecked(listOf(bank, card), listOf(amb), cutoff, both)
        val worth = NetWorthCalculator.calculate(listOf(bank, card), listOf(amb), emptyList(), emptyList(), emptyList(), m, today, settlementAllocations = both)
        assertTrue(
            "F04 contradictory allocation provenance (250 true / 250 false) must mark history & Net Worth as needsReview " +
                "(hist=${hist.accounts.map { it.balancePaise }}, histReview=${hist.needsReview}, worthReview=${worth.needsReview})",
            hist.needsReview && worth.needsReview,
        )
    }
}
