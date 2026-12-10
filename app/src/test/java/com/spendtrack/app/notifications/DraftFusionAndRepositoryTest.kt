package com.spendtrack.app.notifications

import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class DraftFusionAndRepositoryTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var financeRepo: FinanceRepository
    private lateinit var draftRepo: NotificationDraftRepository
    private lateinit var categoriesByKey: Map<String, CategoryEntity>

    @Before
    fun setUp() = runTest {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        financeRepo = FinanceRepository(db)
        draftRepo = NotificationDraftRepository(
            database = db,
            dictionary = KeywordDictionary.load(null),
            financeRepository = financeRepo,
            selfTransferNamesProvider = { setOf("aarav mehta") },
        )
        categoriesByKey = TestFixtures.seedStandardCategories(db)
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    private fun signal(
        channel: NotificationSourceChannel,
        packageName: String,
        amountPaise: Long = 35_000L,
        type: TransactionType = TransactionType.EXPENSE,
        merchantName: String = "Swiggy",
        upiReference: String? = null,
        resolvedAccountId: Long? = null,
        destinationAccountId: Long? = null,
        postedAt: Long = TestFixtures.FIXED_NOW_MS,
        isGeneric: Boolean = false,
        isDebitLeg: Boolean = type == TransactionType.EXPENSE,
        isCreditLeg: Boolean = type == TransactionType.INCOME,
        hasSelfCue: Boolean = false,
        notificationKey: String? = null,
    ) = ParsedTransactionSignal(
        channel = channel,
        packageName = packageName,
        senderLabel = AllowlistedApps.displayName(packageName),
        amountPaise = amountPaise,
        transactionType = type,
        accountLast4 = null,
        resolvedAccountId = resolvedAccountId,
        destinationAccountId = destinationAccountId,
        merchantName = merchantName,
        vpa = null,
        upiReference = upiReference,
        eventTimestampMs = postedAt,
        confidenceScore = SignalNormalization.computeConfidenceScore(amountPaise, resolvedAccountId, null, upiReference, isGeneric, false),
        isGenericMerchant = isGeneric,
        rawTitle = packageName,
        rawText = "$merchantName $amountPaise",
        isDebitLeg = isDebitLeg,
        isCreditLeg = isCreditLeg,
        hasSelfTransferCue = hasSelfCue,
        notificationKey = notificationKey,
    )

    @Test
    fun draftFusionEngine_fusesByRrn_upgradesMerchant_preventsApprovedResurrection_andPairsTransferLegs() = runTest {
        val cats = categoriesByKey.values.toList()
        val acc = TestFixtures.account(id = 1L, name = "HDFC", maskedNumber = "9001")
        val accs = listOf(acc)
        val foodCat = categoriesByKey.getValue("default_expense_food_dining")
        val t0 = TestFixtures.FIXED_NOW_MS

        // Existing SMS draft with generic merchant "UPI Payment" + RRN 624860450004
        val existingSmsDraft = PendingTransactionEntity(
            id = 10L,
            rawTitle = "HDFC Bank",
            rawText = "Rs 350 debited Ref 624860450004",
            sourcePackage = "com.google.android.apps.messaging",
            postedAt = t0,
            amountPaise = 35_000L,
            type = TransactionType.EXPENSE,
            merchantName = "UPI Payment",
            matchedAccountId = acc.id,
            utrOrRef = "624860450004",
            upiReference = "624860450004",
            sourceChannels = NotificationSourceChannel.SMS_NOTIFICATION.name,
            sourceCount = 1,
            status = PendingTransactionStatus.PENDING,
        )

        // Incoming GPay signal with cleaner merchant "Swiggy" + same RRN fuses & upgrades merchant
        val gpaySignal = signal(
            channel = NotificationSourceChannel.BANK_UPI_APP,
            packageName = "com.google.android.apps.nbu.paisa.user",
            merchantName = "Swiggy",
            upiReference = "624860450004",
            postedAt = t0 + 15_000L,
        )
        val mergeDecision = DraftFusionEngine.fuse(
            incoming = gpaySignal,
            referenceCandidates = listOf(existingSmsDraft),
            fuzzyCandidates = emptyList(),
            pairedTransferCandidates = emptyList(),
            oppositeLegCandidates = emptyList(),
            accounts = accs,
            categories = cats,
            selfTransferNames = setOf("aarav mehta"),
            resolveCategorySuggestion = { m, _, _ ->
                if (m == "Swiggy") CategorySuggestion(foodCat.id, foodCat.name, CategoryMatchSource.KEYWORD_DICTIONARY)
                else CategorySuggestion(null, null, CategoryMatchSource.NONE)
            },
            resolveFallbackCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            hasSavedMerchantRule = { false },
            nowMs = t0 + 15_000L,
        )
        assertTrue(mergeDecision is FusionDecision.UpdateExisting)
        val mergedDraft = (mergeDecision as FusionDecision.UpdateExisting).updated
        assertEquals("Swiggy", mergedDraft.merchantName)
        assertEquals(2, mergedDraft.sourceCount)
        assertEquals(PendingTransactionStatus.PENDING, mergedDraft.status)
        assertEquals(foodCat.id, mergedDraft.suggestedCategoryId)

        // Already APPROVED draft with same RRN must attach provenance WITHOUT resurrecting to PENDING
        val approvedExisting = mergedDraft.copy(status = PendingTransactionStatus.APPROVED)
        val emailSignal = signal(
            channel = NotificationSourceChannel.EMAIL_NOTIFICATION,
            packageName = "com.google.android.gm",
            merchantName = "Swiggy Limited",
            upiReference = "624860450004",
            postedAt = t0 + 45_000L,
        )
        val nonResurrectDecision = DraftFusionEngine.fuse(
            incoming = emailSignal,
            referenceCandidates = listOf(approvedExisting),
            fuzzyCandidates = emptyList(),
            pairedTransferCandidates = emptyList(),
            oppositeLegCandidates = emptyList(),
            accounts = accs,
            categories = cats,
            selfTransferNames = setOf("aarav mehta"),
            resolveCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            resolveFallbackCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            hasSavedMerchantRule = { false },
            nowMs = t0 + 45_000L,
        )
        assertTrue(nonResurrectDecision is FusionDecision.UpdateExisting)
        val updatedApproved = (nonResurrectDecision as FusionDecision.UpdateExisting).updated
        assertEquals(PendingTransactionStatus.APPROVED, updatedApproved.status)
        assertFalse(nonResurrectDecision.shouldUpdateNotification)

        // Two drafts with DIFFERENT 12-digit RRNs within 20s must NOT fuzzy-merge
        val diffRrnSignal = signal(
            channel = NotificationSourceChannel.BANK_UPI_APP,
            packageName = "com.phonepe.app",
            merchantName = "Swiggy",
            upiReference = "999999999999",
            postedAt = t0 + 10_000L,
        )
        val separateDecision = DraftFusionEngine.fuse(
            incoming = diffRrnSignal,
            referenceCandidates = emptyList(),
            fuzzyCandidates = listOf(existingSmsDraft),
            pairedTransferCandidates = emptyList(),
            oppositeLegCandidates = emptyList(),
            accounts = accs,
            categories = cats,
            selfTransferNames = emptySet(),
            resolveCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            resolveFallbackCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            hasSavedMerchantRule = { false },
            nowMs = t0 + 10_000L,
        )
        assertTrue(separateDecision is FusionDecision.CreateNew)

        // Opposite-leg self-transfer pairing: existing debit leg (HDFC -> ?) + incoming credit leg (? -> SBI)
        val hdfcDebitPending = PendingTransactionEntity(
            id = 20L,
            rawTitle = "HDFC Bank",
            rawText = "Rs 5000 debited for Self Transfer",
            sourcePackage = "com.google.android.apps.messaging",
            postedAt = t0,
            amountPaise = 500_000L,
            type = TransactionType.EXPENSE,
            merchantName = "Aarav Mehta",
            matchedAccountId = 1L,
            status = PendingTransactionStatus.PENDING,
        )
        val sbiCreditLeg = signal(
            channel = NotificationSourceChannel.SMS_NOTIFICATION,
            packageName = "com.android.mms",
            amountPaise = 500_000L,
            type = TransactionType.INCOME,
            merchantName = "Self Transfer",
            resolvedAccountId = 2L,
            postedAt = t0 + 25_000L,
            isDebitLeg = false,
            isCreditLeg = true,
            hasSelfCue = true,
        )
        val transferPairDecision = DraftFusionEngine.fuse(
            incoming = sbiCreditLeg,
            referenceCandidates = emptyList(),
            fuzzyCandidates = emptyList(),
            pairedTransferCandidates = emptyList(),
            oppositeLegCandidates = listOf(hdfcDebitPending),
            accounts = listOf(acc, TestFixtures.account(id = 2L, name = "SBI", bank = "SBI")),
            categories = cats,
            selfTransferNames = setOf("aarav mehta"),
            resolveCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            resolveFallbackCategorySuggestion = { _, _, _ -> CategorySuggestion(null, null, CategoryMatchSource.NONE) },
            hasSavedMerchantRule = { false },
            nowMs = t0 + 25_000L,
        )
        assertTrue(transferPairDecision is FusionDecision.UpdateExisting)
        val pairedTransfer = (transferPairDecision as FusionDecision.UpdateExisting).updated
        assertEquals(TransactionType.TRANSFER, pairedTransfer.type)
        assertEquals(1L, pairedTransfer.matchedAccountId)
        assertEquals(2L, pairedTransfer.destinationAccountId)
    }

    @Test
    fun editedDraftUsesLedgerDateAndRetainsOriginalSnapshot() = runTest {
        val accountId = db.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", maskedNumber = "9001"))
        val alert = TestFixtures.capturedNotification("HDFC Bank", "Rs 150 spent at North Cafe from A/c XX9001")
        val draft = (draftRepo.ingestNotification(alert) as CaptureResult.Created).draft
        val zone = ZoneId.systemDefault()
        val originalDate = Instant.ofEpochMilli(alert.postedAt).atZone(zone).toLocalDate()
        val editedDay = originalDate.minusDays(3).toEpochDay()
        val approved = draftRepo.approveDraftWithEditedTransaction(
            draftId = draft.id,
            editedTransaction = TransactionEntity(
                dateEpochDay = editedDay,
                amountPaise = draft.amountPaise,
                description = draft.merchantName,
                accountId = accountId,
                categoryId = categoriesByKey.getValue("default_expense_food_dining").id,
            ),
        ) as ApproveResult.Approved

        assertEquals(editedDay, Instant.ofEpochMilli(approved.draft.postedAt).atZone(zone).toLocalDate().toEpochDay())
        assertTrue(draftRepo.hasCapturedNotificationSnapshot(alert.sourcePackage, alert.postedAt, alert.preferredBody))
    }

    @Test
    fun finalizedMerchantMatchRequiresMoreThanGenericCafeOrHotelToken() = runTest {
        val accountId = db.accounts().insert(
            TestFixtures.account(name = "HDFC Savings", bank = "HDFC", maskedNumber = "9001", balancePaise = 100_000L)
        )
        val postedAt = TestFixtures.FIXED_NOW_MS
        val day = Instant.ofEpochMilli(postedAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        val foodCategoryId = categoriesByKey.getValue("default_expense_food_dining").id
        for ((generic, amount) in listOf("Cafe" to 12_500L, "Hotel" to 25_000L)) {
            financeRepo.addTransaction(
                TransactionEntity(
                    dateEpochDay = day,
                    description = "North $generic",
                    amountPaise = amount,
                    categoryId = foodCategoryId,
                    accountId = accountId,
                )
            )
            val result = draftRepo.ingestNotification(
                TestFixtures.capturedNotification(
                    "HDFC Bank",
                    "Rs ${amount / 100} spent at $generic from A/c XX9001",
                ),
            )
            assertTrue("Capture lost for $generic: $result", result is CaptureResult.Created)
        }
    }

    @Test
    fun notificationDraftRepository_ingestsDedupsMutesEditsApprovesAndDismisses() = runTest {
        val hdfcId = db.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", maskedNumber = "9001", balancePaise = 100_000L))
        val sliceMain = db.accounts().insert(TestFixtures.account(name = "Slice Savings", bank = "Slice", maskedNumber = "0333", balancePaise = 50_000L))
        val atomId = db.accounts().insert(TestFixtures.account(name = "Emergency", bank = "Slice", isSliceAtom = true, parentAccountId = sliceMain))
        val foodCat = categoriesByKey.getValue("default_expense_food_dining")

        // 1. Ingest alert -> Created
        val alert1 = TestFixtures.capturedNotification(
            title = "HDFC Bank",
            text = "Rs.350.00 spent on HDFC A/c XX9001 at Swiggy on 08-12-26. Ref 624860450111.",
            postedAt = TestFixtures.FIXED_NOW_MS,
        )
        val cap1 = draftRepo.ingestNotification(alert1) as CaptureResult.Created
        assertEquals(350_00L, cap1.draft.amountPaise)
        assertEquals("Swiggy", cap1.draft.merchantName)
        assertEquals(hdfcId, cap1.draft.matchedAccountId)

        // 2. Edit user draft -> sets isUserEdited = true; approve -> credits/debits account & creates tx
        val updated = draftRepo.updatePendingDraftEdits(
            draftId = cap1.draft.id,
            merchantName = "Swiggy Instamart",
            suggestedCategoryId = categoriesByKey.getValue("default_expense_groceries").id,
            updateSuggestedCategory = true,
        )!!
        assertTrue(updated.isUserEdited)

        val approve = draftRepo.approveDraft(cap1.draft.id) as ApproveResult.Approved
        assertEquals(65_000L, db.accounts().getById(hdfcId)!!.balancePaise)
        val tx = db.transactions().getById(approve.transactionId)!!
        assertEquals("Swiggy Instamart", tx.description)
        assertNotNull(db.merchantRules().getByMerchant("swiggy instamart"))

        // 3. Unbacked finalized transaction suppresses duplicate notification alerts
        financeRepo.addTransaction(
            TestFixtures.tx(
                accountId = hdfcId,
                categoryId = foodCat.id,
                dateEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                description = "Zomato",
                amountPaise = 200_00L,
            ),
        )
        val dupAlert = draftRepo.ingestNotification(
            TestFixtures.capturedNotification(
                title = "HDFC Bank",
                text = "Rs.200.00 debited from HDFC A/c XX9001 to Zomato. Ref 624860450222.",
                postedAt = TestFixtures.FIXED_NOW_MS + 60_000L,
            ),
        )
        assertEquals(RejectionReason.ALREADY_FINALIZED, (dupAlert as CaptureResult.Ignored).reason)

        // 4. Slice Atom guard on manual draft edit approval
        val atomDraftId = db.pendingTransactions().insert(
            PendingTransactionEntity(
                rawTitle = "Test",
                rawText = "Rs 100 spent",
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = TestFixtures.FIXED_NOW_MS,
                amountPaise = 10_000L,
                type = TransactionType.EXPENSE,
                merchantName = "Shop",
                matchedAccountId = atomId,
                status = PendingTransactionStatus.PENDING,
            ),
        )
        val atomErr = draftRepo.approveDraft(atomDraftId)
        assertTrue(atomErr is ApproveResult.NeedsAttention)

        // 5. ignoreSimilarAlerts mutes future matching alerts and clears raw PII from dismissed draft
        assertTrue(draftRepo.ignoreSimilarAlerts(atomDraftId, keyword = "PromoCard", sourcePackage = "com.google.android.apps.messaging"))
        val dismissed = db.pendingTransactions().getById(atomDraftId)!!
        assertEquals(PendingTransactionStatus.DISMISSED, dismissed.status)
        assertEquals("", dismissed.rawTitle)
        assertEquals("", dismissed.rawText)

        val mutedOutcome = draftRepo.ingestNotification(
            TestFixtures.capturedNotification(
                title = "PromoCard Alert",
                text = "Rs 999 debited from A/c XX9001 for PromoCard fee",
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = TestFixtures.FIXED_NOW_MS + 120_000L,
            ),
        )
        assertEquals(RejectionReason.MUTED_BY_USER_RULE, (mutedOutcome as CaptureResult.Ignored).reason)

        // Non-matching alert from same package passes
        val createdNonMuted = draftRepo.ingestNotification(
            TestFixtures.capturedNotification(
                title = "HDFC Bank",
                text = "Rs 550.00 debited from A/c XX9001 at D-Mart",
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = TestFixtures.FIXED_NOW_MS + 180_000L,
            ),
        )
        assertTrue(createdNonMuted is CaptureResult.Created)
        assertNull(db.transactions().observeAll().first().firstOrNull { it.description == "PromoCard Alert" })
    }
}
