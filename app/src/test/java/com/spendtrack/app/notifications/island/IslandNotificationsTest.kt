package com.spendtrack.app.notifications.island

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.AccountDao
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetDao
import com.spendtrack.app.data.local.CardPaymentDao
import com.spendtrack.app.data.local.CategoryDao
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.FixedDepositDao
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.ImportHistoryDao
import com.spendtrack.app.data.local.ListenerEventLogDao
import com.spendtrack.app.data.local.ListenerEventLogEntity
import com.spendtrack.app.data.local.LoanDao
import com.spendtrack.app.data.local.MerchantRuleDao
import com.spendtrack.app.data.local.MerchantRuleEntity
import com.spendtrack.app.data.local.MutedSenderRuleDao
import com.spendtrack.app.data.local.MutedSenderRuleEntity
import com.spendtrack.app.data.local.OwedDao
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PendingTransactionDao
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.data.local.PersonDao
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.RecurrenceFrequency
import com.spendtrack.app.data.local.RecurringOccurrenceDao
import com.spendtrack.app.data.local.RecurringOccurrenceEntity
import com.spendtrack.app.data.local.RecurringTransactionDao
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.SettlementAllocationDao
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionDao
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.notifications.ActiveNotificationSnapshot
import com.spendtrack.app.notifications.AllowlistedApps
import com.spendtrack.app.notifications.CaptureResult
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.notifications.ExtractedNotificationPayload
import com.spendtrack.app.notifications.KeywordDictionary
import com.spendtrack.app.notifications.NotificationDraftRepository
import com.spendtrack.app.notifications.NotificationListenerCoordinator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.util.concurrent.Executor

class IslandNotificationsTest {

    private fun sampleDraft(
        id: Long,
        amountPaise: Long,
        merchant: String,
        postedAt: Long,
        type: TransactionType = TransactionType.EXPENSE,
        accountId: Long? = 1L,
        destinationAccountId: Long? = null,
        categoryId: Long? = 10L,
        utr: String? = "612345678901",
    ) = PendingTransactionEntity(
        id = id,
        rawTitle = "AD-HDFCBK",
        rawText = "Alert for $merchant",
        sourcePackage = "com.google.android.apps.messaging",
        postedAt = postedAt,
        amountPaise = amountPaise,
        type = type,
        merchantName = merchant,
        matchedAccountId = accountId,
        destinationAccountId = destinationAccountId,
        suggestedCategoryId = categoryId,
        utrOrRef = utr,
        status = PendingTransactionStatus.PENDING,
    )

    @Test
    fun singleIdDraftStateTransitions_coverZeroOneTwoOneZero() {
        val accounts = mapOf(1L to "HDFC Millennia", 2L to "Slice SFB")
        val categories = mapOf(10L to "Dining", 11L to "Food")

        // 0 drafts -> Empty (cancels 700_001)
        assertEquals(
            DraftQueuePresentation.Empty,
            DraftQueuePresentationBuilder.build(emptyList(), accounts, categories, isLocked = false),
        )

        // 1 draft -> single-draft pill on 700_001 (compact chip omits ₹ because icon is ic_notif_rupee)
        val d1 = sampleDraft(id = 11L, amountPaise = 450_00L, merchant = "Swiggy", postedAt = 1_700_000_000_000L)
        val oneState = DraftQueuePresentationBuilder.build(listOf(d1), accounts, categories, isLocked = false)
            as DraftQueuePresentation.Active
        assertEquals(IslandNotificationIds.ID_DRAFT_QUEUE_LIVE, oneState.notificationId)
        assertEquals(1, oneState.draftCount)
        assertFalse(oneState.isMultiDraftQueue)
        assertEquals(11L, oneState.targetDraftId)
        assertEquals("450", oneState.shortCriticalText)
        assertEquals("450", oneState.pillTitle)
        assertFalse(oneState.shortCriticalText.contains("₹"))
        assertFalse(oneState.pillTitle.contains("₹"))
        assertEquals("₹450 · Swiggy", oneState.title)
        assertTrue(oneState.contentText.contains("HDFC Millennia"))
        assertTrue(oneState.contentText.contains("Dining"))
        assertTrue(oneState.showQuickActions)

        // 2 drafts (sorted newest first) -> multi-draft queue on SAME ID 700_001
        val d2 = sampleDraft(id = 12L, amountPaise = 890_00L, merchant = "Zomato", postedAt = 1_700_000_060_000L, categoryId = 11L)
        val twoState = DraftQueuePresentationBuilder.build(listOf(d2, d1), accounts, categories, isLocked = false)
            as DraftQueuePresentation.Active
        assertEquals(IslandNotificationIds.ID_DRAFT_QUEUE_LIVE, twoState.notificationId)
        assertEquals(2, twoState.draftCount)
        assertTrue(twoState.isMultiDraftQueue)
        assertEquals(12L, twoState.targetDraftId)
        assertEquals("2·1,340", twoState.shortCriticalText)
        assertTrue(twoState.shortCriticalText.length <= IslandCompactFormatter.MAX_CHIP_LENGTH)
        assertFalse(twoState.shortCriticalText.contains("₹"))
        assertEquals("2 drafts · ₹1,340", twoState.title)
        assertEquals("Latest: ₹890 · Zomato", twoState.contentText)
        assertEquals("2 new", twoState.pillTitle)
        assertEquals("1,340", twoState.pillSubtitle)
        assertFalse(twoState.pillTitle.contains("₹"))
        assertFalse(twoState.pillSubtitle.contains("₹"))
        assertTrue(twoState.showQuickActions)

        // 2 -> 1 (latest approved/dismissed) -> reverts to single-draft view on 700_001
        val backToOne = DraftQueuePresentationBuilder.build(listOf(d1), accounts, categories, isLocked = false)
            as DraftQueuePresentation.Active
        assertEquals(IslandNotificationIds.ID_DRAFT_QUEUE_LIVE, backToOne.notificationId)
        assertFalse(backToOne.isMultiDraftQueue)
        assertEquals(11L, backToOne.targetDraftId)
        assertEquals("450", backToOne.shortCriticalText)
        assertEquals("₹450 · Swiggy", backToOne.title)

        // 1 -> 0 -> Empty
        assertEquals(
            DraftQueuePresentation.Empty,
            DraftQueuePresentationBuilder.build(emptyList(), accounts, categories, isLocked = false),
        )
    }

    @Test
    fun singleDraftTransfer_formatsAccountRoute() {
        val accounts = mapOf(1L to "HDFC Savings", 2L to "Slice SFB")
        val transferDraft = sampleDraft(
            id = 25L,
            amountPaise = 15_000_00L,
            merchant = "Self Transfer",
            postedAt = 1_700_000_000_000L,
            type = TransactionType.TRANSFER,
            accountId = 1L,
            destinationAccountId = 2L,
            categoryId = null,
        )
        val state = DraftQueuePresentationBuilder.build(listOf(transferDraft), accounts, emptyMap(), isLocked = false)
            as DraftQueuePresentation.Active
        assertTrue(state.contentText.contains("HDFC Savings → Slice SFB"))
    }

    @Test
    fun biometricLockRedactsEveryIslandAndLiveUpdateSurface() {
        val accounts = mapOf(1L to "HDFC Millennia")
        val categories = mapOf(10L to "Dining")
        val d1 = sampleDraft(id = 11L, amountPaise = 450_00L, merchant = "Swiggy", postedAt = 1_700_000_000_000L, utr = "612345678901")
        val d2 = sampleDraft(id = 12L, amountPaise = 890_00L, merchant = "Zomato", postedAt = 1_700_000_060_000L, utr = "612345678902")

        val lockedSingle = DraftQueuePresentationBuilder.build(listOf(d1), accounts, categories, isLocked = true)
            as DraftQueuePresentation.Active
        assertEquals("1 new", lockedSingle.shortCriticalText)
        assertEquals("1 new", lockedSingle.pillTitle)
        assertFalse(lockedSingle.showQuickActions)
        listOf(
            lockedSingle.title,
            lockedSingle.contentText,
            lockedSingle.bigText,
            lockedSingle.shortCriticalText,
            lockedSingle.pillTitle,
            lockedSingle.pillSubtitle,
        ).forEach { field ->
            assertFalse("Sensitive rupee symbol leaked: $field", field.contains("₹"))
            assertFalse("Sensitive amount leaked: $field", field.contains("450"))
            assertFalse("Sensitive merchant leaked: $field", field.contains("Swiggy", ignoreCase = true))
            assertFalse("Sensitive account leaked: $field", field.contains("HDFC", ignoreCase = true))
            assertFalse("Sensitive UTR leaked: $field", field.contains("612345678901"))
        }

        val lockedMulti = DraftQueuePresentationBuilder.build(listOf(d2, d1), accounts, categories, isLocked = true)
            as DraftQueuePresentation.Active
        assertEquals("2 new", lockedMulti.shortCriticalText)
        assertEquals("2 new", lockedMulti.pillTitle)
        assertFalse(lockedMulti.showQuickActions)
        listOf(
            lockedMulti.title,
            lockedMulti.contentText,
            lockedMulti.bigText,
            lockedMulti.shortCriticalText,
            lockedMulti.pillTitle,
            lockedMulti.pillSubtitle,
        ).forEach { field ->
            assertFalse("Sensitive rupee symbol leaked: $field", field.contains("₹"))
            assertFalse("Sensitive total leaked: $field", field.contains("1,340"))
            assertFalse("Sensitive amount leaked: $field", field.contains("890"))
            assertFalse("Sensitive merchant leaked: $field", field.contains("Zomato", ignoreCase = true))
        }
    }

    @Test
    fun islandRoutingPolicy_handlesAutoForceLiveOnlyAndFallbacks() {
        val stockAndroid16Permitted = IslandCapabilityStatus(
            sdkInt = 36,
            supportsAndroidLiveUpdates = true,
            canPostPromotedNotifications = true,
            isXiaomiBrand = false,
            hyperOsVersionName = null,
            hyperOsVersionCode = null,
            hyperOsIncremental = null,
            isHyperOs = false,
            isHyperOsBridgeLikely = false,
            hasHyperOsFocusPermission = false,
            isHyperOsIslandFeatureEnabled = false,
            hyperIslandKitSupported = false,
        )
        assertEquals(
            ResolvedIslandPath.ANDROID_LIVE_UPDATES,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.AUTO, stockAndroid16Permitted),
        )
        assertEquals(
            ResolvedIslandPath.STANDARD_FALLBACK,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.FORCE_HYPEROS_FOCUS, stockAndroid16Permitted),
        )
        assertEquals(
            ResolvedIslandPath.STANDARD_FALLBACK,
            IslandRoutingPolicy.resolvePath(false, IslandEngineMode.AUTO, stockAndroid16Permitted),
        )

        val hyperOs300BridgePermitted = IslandCapabilityStatus(
            sdkInt = 36,
            supportsAndroidLiveUpdates = true,
            canPostPromotedNotifications = true,
            isXiaomiBrand = true,
            hyperOsVersionName = "OS3.0",
            hyperOsVersionCode = 3,
            hyperOsIncremental = "OS3.0.300.0.WNACNXM",
            isHyperOs = true,
            isHyperOsBridgeLikely = true,
            hasHyperOsFocusPermission = true,
            isHyperOsIslandFeatureEnabled = true,
            hyperIslandKitSupported = true,
        )
        assertEquals(
            ResolvedIslandPath.ANDROID_LIVE_UPDATES,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.AUTO, hyperOs300BridgePermitted),
        )
        assertEquals(
            ResolvedIslandPath.HYPEROS_FOCUS,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.FORCE_HYPEROS_FOCUS, hyperOs300BridgePermitted),
        )
        assertEquals(
            ResolvedIslandPath.ANDROID_LIVE_UPDATES,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.LIVE_UPDATES_ONLY, hyperOs300BridgePermitted),
        )

        // HyperOS 3.0.12 (pre-bridge) or Android 15 HyperOS 2 -> uses HyperOS Focus in AUTO
        val hyperOsPreBridge = hyperOs300BridgePermitted.copy(
            sdkInt = 35,
            supportsAndroidLiveUpdates = false,
            canPostPromotedNotifications = false,
            hyperOsVersionName = "OS2.0",
            hyperOsVersionCode = 2,
            hyperOsIncremental = "OS2.0.104.0.VNACNXM",
            isHyperOsBridgeLikely = false,
        )
        assertEquals(
            ResolvedIslandPath.HYPEROS_FOCUS,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.AUTO, hyperOsPreBridge),
        )
        assertEquals(
            ResolvedIslandPath.STANDARD_FALLBACK,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.LIVE_UPDATES_ONLY, hyperOsPreBridge),
        )

        // HyperOS 3.0.300+ when Android 16 promotion permission is revoked -> falls back to HyperOS Focus in AUTO
        val hyperOs300PermRevoked = hyperOs300BridgePermitted.copy(canPostPromotedNotifications = false)
        assertEquals(
            ResolvedIslandPath.HYPEROS_FOCUS,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.AUTO, hyperOs300PermRevoked),
        )
        assertEquals(
            ResolvedIslandPath.STANDARD_FALLBACK,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.LIVE_UPDATES_ONLY, hyperOs300PermRevoked),
        )
    }

    @Test
    fun hyperOsBridgeVersionParser_matches300AndAbove() {
        assertFalse(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(35, 3, "OS3.0.300.0"))
        assertFalse(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(36, 3, "OS3.0.299.0"))
        assertTrue(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(36, 3, "OS3.0.300.0.WNACNXM"))
        assertTrue(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(36, 3, "OS3.1.0.0.WNACNXM"))
        assertTrue(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(36, 4, null))
    }

    @Test
    fun deterministicNotificationIds_haveZeroCollisionsAcrossAllBands() {
        val seen = HashSet<Int>()
        val allIds = buildList {
            for (i in 1L..500L) {
                add(DraftNotificationHelper.notificationIdForDraft(i))
                add(IslandNotificationIds.cardReminderId(i))
                add(IslandNotificationIds.loanReminderId(i))
                add(IslandNotificationIds.fdReminderId(i))
                add(IslandNotificationIds.recurringReminderId(i))
            }
            // Boundary wrap-safety check: large FD / Loan / Recurring IDs must never spill into adjacent bands
            add(IslandNotificationIds.loanReminderId(50_500L))
            add(IslandNotificationIds.fdReminderId(10_500L))
            add(IslandNotificationIds.recurringReminderId(40_500L))
            add(IslandNotificationIds.ID_DRAFT_QUEUE_LIVE)
            add(IslandNotificationIds.ID_PDF_IMPORT_PROGRESS)
            add(IslandNotificationIds.ID_BACKFILL_PROGRESS)
            add(IslandNotificationIds.ID_TEST_INSTANT_PILL)
            add(IslandNotificationIds.ID_TEST_ONGOING_PROGRESS)
        }
        allIds.forEach { id ->
            assertTrue("Duplicate notification ID detected: $id", seen.add(id))
        }
        assertEquals(allIds.size, seen.size)
        assertEquals(2508, seen.size)
        assertEquals(700_003, IslandNotificationIds.ID_BACKFILL_PROGRESS)
        assertEquals(950_042, IslandNotificationIds.fdReminderId(42L))
        assertEquals(960_042, IslandNotificationIds.recurringReminderId(42L))
    }

    @Test
    fun compactIslandFormatter_stripsRupeeAndEnforces7CharBudget() {
        val sampleAmounts = listOf(
            0L to "0",
            450_00L to "450",
            45_50L to "45.50",
            1_250_00L to "1,250",
            9_999_00L to "9,999",
            10_000_00L to "10k",
            12_500_00L to "12.5k",
            99_950_00L to "1L",
            1_50_000_00L to "1.5L",
            25_40_000_00L to "25.4L",
            1_50_00_000_00L to "1.5Cr",
        )
        sampleAmounts.forEach { (paise, expected) ->
            val actual = IslandCompactFormatter.formatCompactRupeeValue(paise)
            assertEquals(expected, actual)
            assertFalse("Compact rupee chip must omit ₹: $actual", actual.contains("₹"))
            assertTrue("Compact chip exceeded 7 chars: $actual", actual.length <= IslandCompactFormatter.MAX_CHIP_LENGTH)
        }

        assertEquals("2·890", IslandCompactFormatter.formatMultiDraftChip(2, 890_00L))
        assertEquals("3·12.5k", IslandCompactFormatter.formatMultiDraftChip(3, 12_500_00L))
        assertEquals("12 new", IslandCompactFormatter.formatMultiDraftChip(12, 12_500_00L))
        assertEquals("HDFC 1d", IslandCompactFormatter.formatCardDueChip("HDFC Millennia", 1L, isLocked = false))
        assertEquals("Due 2d", IslandCompactFormatter.formatCardDueChip("Standard Chartered", 2L, isLocked = false))
        assertEquals("Due now", IslandCompactFormatter.formatCardDueChip("HDFC Millennia", 0L, isLocked = false))
        assertEquals("Due 1d", IslandCompactFormatter.formatCardDueChip("HDFC Millennia", 1L, isLocked = true))
        assertEquals("EMI 1d", IslandCompactFormatter.formatLoanDueChip(1L, isLocked = false))
        assertEquals("EMI now", IslandCompactFormatter.formatLoanDueChip(0L, isLocked = false))
        assertEquals("Due 1d", IslandCompactFormatter.formatLoanDueChip(1L, isLocked = true))
        assertEquals("FD 1d", IslandCompactFormatter.formatFdDueChip(1L, isLocked = false))
        assertEquals("FD now", IslandCompactFormatter.formatFdDueChip(0L, isLocked = false))
        assertEquals("Due 1d", IslandCompactFormatter.formatFdDueChip(1L, isLocked = true))
        assertEquals("Due now", IslandCompactFormatter.formatFdDueChip(0L, isLocked = true))
        assertEquals("SIP 1d", IslandCompactFormatter.formatRecurringDueChip("Nifty 50 SIP", "Investment", 1L, isLocked = false))
        assertEquals("SIP now", IslandCompactFormatter.formatRecurringDueChip("Parag Parikh SIP", null, 0L, isLocked = false))
        assertEquals("Auto 1d", IslandCompactFormatter.formatRecurringDueChip("House Rent", "Bills", 1L, isLocked = false))
        assertEquals("Due now", IslandCompactFormatter.formatRecurringDueChip("House Rent", "Bills", 0L, isLocked = false))
        assertEquals("Due 1d", IslandCompactFormatter.formatRecurringDueChip("Nifty 50 SIP", "Investment", 1L, isLocked = true))
        assertEquals("Due now", IslandCompactFormatter.formatRecurringDueChip("House Rent", "Bills", 0L, isLocked = true))
        assertEquals("2/5", IslandCompactFormatter.formatImportChip(2, 5))

        listOf(
            IslandCompactFormatter.formatFdDueChip(1L, false),
            IslandCompactFormatter.formatFdDueChip(0L, false),
            IslandCompactFormatter.formatFdDueChip(1L, true),
            IslandCompactFormatter.formatRecurringDueChip("Nifty 50 SIP", null, 1L, false),
            IslandCompactFormatter.formatRecurringDueChip("Nifty 50 SIP", null, 0L, false),
            IslandCompactFormatter.formatRecurringDueChip("House Rent", null, 1L, false),
            IslandCompactFormatter.formatRecurringDueChip("House Rent", null, 0L, false),
            IslandCompactFormatter.formatImportChip(2, 5),
        ).forEach { chip ->
            assertFalse("Compact chip must omit ₹: $chip", chip.contains("₹"))
            assertTrue("Compact chip exceeded 7 chars: $chip", chip.length <= IslandCompactFormatter.MAX_CHIP_LENGTH)
        }
    }

    @Test
    fun fdMaturityLifecycle_transitionsCountdownToDismissibleCreditAndRedactsWhenLocked() = runBlocking {
        val db = IslandInMemoryDatabase()
        val accountId = db.accounts().insert(
            AccountEntity(id = 1L, name = "HDFC Savings", bank = "HDFC", balancePaise = 2_00_000_00L)
        )
        val today = LocalDate.of(2026, 12, 6)
        val tomorrow = today.plusDays(1)
        val fdId = db.fixedDeposits().insert(
            FixedDepositEntity(
                id = 7L,
                name = "HDFC Tax Saver",
                linkedAccountId = accountId,
                principalPaise = 1_00_000_00L,
                interestRateBps = 725,
                startDateEpochDay = today.minusDays(364).toEpochDay(),
                maturityDateEpochDay = tomorrow.toEpochDay(),
                maturityAmountPaise = 1_07_250_00L,
                status = FixedDepositStatus.ACTIVE,
            )
        )
        val fd = db.fixedDeposits().getById(fdId)!!

        // Pre-maturity (1 <= daysUntil <= urgentReminderDays)
        val preUnlocked = ReminderPresentationBuilder.buildFdPreMaturity(
            fd = fd,
            today = today,
            urgentReminderDays = 1,
            isLocked = false,
        )
        assertNotNull(preUnlocked)
        preUnlocked!!
        assertEquals(950_007, preUnlocked.notificationId)
        assertEquals("FD 1d", preUnlocked.shortCriticalText)
        assertFalse(preUnlocked.shortCriticalText.contains("₹"))
        assertTrue(preUnlocked.title.contains("HDFC Tax Saver"))
        assertTrue(preUnlocked.text.contains("₹1,07,250"))
        assertFalse(preUnlocked.autoCancel)
        assertNull(preUnlocked.autoTimeoutMs)

        // Biometric redaction on pre-maturity
        val preLocked = ReminderPresentationBuilder.buildFdPreMaturity(
            fd = fd,
            today = today,
            urgentReminderDays = 1,
            isLocked = true,
        )!!
        assertEquals("Due 1d", preLocked.shortCriticalText)
        listOf(preLocked.title, preLocked.text, preLocked.shortCriticalText, preLocked.pillTitle, preLocked.pillSubtitle).forEach { field ->
            assertFalse("FD name leaked when locked: $field", field.contains("HDFC", ignoreCase = true))
            assertFalse("FD amount leaked when locked: $field", field.contains("1,07,250"))
            assertFalse("Rupee symbol leaked when locked: $field", field.contains("₹"))
        }

        // Outside urgent window -> suppressed
        assertNull(
            ReminderPresentationBuilder.buildFdPreMaturity(
                fd = fd,
                today = today.minusDays(1),
                urgentReminderDays = 1,
                isLocked = false,
            )
        )

        // Maturity day: matureDueDepositsWithDetails transitions FD and replaces same ID 950_007
        val repo = FinanceRepository(db)
        val maturedList = repo.matureDueDepositsWithDetails(tomorrow.toEpochDay())
        assertEquals(1, maturedList.size)
        assertEquals(FixedDepositStatus.MATURED, maturedList.first().status)

        val creditUnlocked = ReminderPresentationBuilder.buildFdMaturedCredit(
            fd = maturedList.first(),
            isLocked = false,
        )
        assertEquals(preUnlocked.notificationId, creditUnlocked.notificationId)
        assertEquals("FD now", creditUnlocked.shortCriticalText)
        assertEquals("FD matured & credited", creditUnlocked.title)
        assertTrue(creditUnlocked.text.contains("HDFC Tax Saver"))
        assertTrue(creditUnlocked.text.contains("₹1,07,250"))
        assertTrue(creditUnlocked.autoCancel)
        assertFalse(creditUnlocked.hyperOsOngoing)
        assertEquals(ReminderPresentationBuilder.FD_MATURITY_TIMEOUT_MS, creditUnlocked.autoTimeoutMs)

        val creditLocked = ReminderPresentationBuilder.buildFdMaturedCredit(
            fd = maturedList.first(),
            isLocked = true,
        )
        assertEquals("Due now", creditLocked.shortCriticalText)
        listOf(creditLocked.title, creditLocked.text, creditLocked.shortCriticalText, creditLocked.pillTitle, creditLocked.pillSubtitle).forEach { field ->
            assertFalse("FD name leaked when locked: $field", field.contains("HDFC", ignoreCase = true))
            assertFalse("FD amount leaked when locked: $field", field.contains("1,07,250"))
            assertFalse("Rupee symbol leaked when locked: $field", field.contains("₹"))
        }
    }

    @Test
    fun recurringSipReminders_gateCadencePauseInRoomAndAutoClearOnProcess() = runBlocking {
        val db = IslandInMemoryDatabase()
        val accountId = db.accounts().insert(
            AccountEntity(id = 1L, name = "HDFC Salary", bank = "HDFC", balancePaise = 1_00_000_00L)
        )
        val investCatId = db.categories().insert(
            CategoryEntity(id = 10L, name = "Investment")
        )
        val today = LocalDate.of(2026, 12, 6)
        val tomorrow = today.plusDays(1)

        val dailySchedule = RecurringTransactionEntity(
            id = 1L,
            description = "Daily Coffee",
            amountPaise = 150_00L,
            categoryId = investCatId,
            accountId = accountId,
            frequency = RecurrenceFrequency.DAILY,
            startDateEpochDay = today.toEpochDay(),
            nextOccurrenceEpochDay = tomorrow.toEpochDay(),
            isEnabled = true,
        )
        // Daily cadence must always be skipped
        assertNull(
            ReminderPresentationBuilder.buildRecurringReminder(
                schedule = dailySchedule,
                accountName = "HDFC Salary",
                categoryName = "Investment",
                today = today,
                urgentReminderDays = 1,
                isLocked = false,
            )
        )

        val sipId = db.recurringTransactions().insert(
            RecurringTransactionEntity(
                id = 5L,
                description = "Parag Parikh SIP",
                amountPaise = 5_000_00L,
                categoryId = investCatId,
                accountId = accountId,
                frequency = RecurrenceFrequency.MONTHLY,
                startDateEpochDay = tomorrow.minusMonths(1).toEpochDay(),
                nextOccurrenceEpochDay = tomorrow.toEpochDay(),
                isEnabled = true,
            )
        )
        val sipSchedule = db.recurringTransactions().getById(sipId)!!

        val sipUnlocked = ReminderPresentationBuilder.buildRecurringReminder(
            schedule = sipSchedule,
            accountName = "HDFC Salary",
            categoryName = "Investment",
            today = today,
            urgentReminderDays = 1,
            isLocked = false,
        )!!
        assertEquals(960_005, sipUnlocked.notificationId)
        assertEquals("SIP 1d", sipUnlocked.shortCriticalText)
        assertTrue(sipUnlocked.showPauseAction)
        assertTrue(sipUnlocked.title.contains("Parag Parikh SIP"))
        assertTrue(sipUnlocked.text.contains("₹5,000"))

        val sipDueToday = ReminderPresentationBuilder.buildRecurringReminder(
            schedule = sipSchedule,
            accountName = "HDFC Salary",
            categoryName = "Investment",
            today = tomorrow,
            urgentReminderDays = 1,
            isLocked = false,
        )!!
        assertEquals("SIP now", sipDueToday.shortCriticalText)

        val sipLocked = ReminderPresentationBuilder.buildRecurringReminder(
            schedule = sipSchedule,
            accountName = "HDFC Salary",
            categoryName = "Investment",
            today = today,
            urgentReminderDays = 1,
            isLocked = true,
        )!!
        assertEquals("Due 1d", sipLocked.shortCriticalText)
        assertFalse(sipLocked.showPauseAction)
        listOf(sipLocked.title, sipLocked.text, sipLocked.shortCriticalText, sipLocked.pillTitle, sipLocked.pillSubtitle).forEach { field ->
            assertFalse("SIP description leaked when locked: $field", field.contains("Parag", ignoreCase = true))
            assertFalse("SIP amount leaked when locked: $field", field.contains("5,000"))
            assertFalse("Account leaked when locked: $field", field.contains("HDFC", ignoreCase = true))
            assertFalse("Rupee symbol leaked when locked: $field", field.contains("₹"))
        }

        // Pause broadcast executor updates Room isEnabled = false
        assertTrue(ReminderActionExecutor.pauseRecurring(db, sipId))
        val paused = db.recurringTransactions().getById(sipId)!!
        assertFalse(paused.isEnabled)
        assertNull(
            ReminderPresentationBuilder.buildRecurringReminder(
                schedule = paused,
                accountName = "HDFC Salary",
                categoryName = "Investment",
                today = today,
                urgentReminderDays = 1,
                isLocked = false,
            )
        )

        // Re-enable and process occurrence -> processDueRecurringTransactionsWithDetails returns sipId for auto-clear
        val repo = FinanceRepository(db)
        repo.toggleRecurringTransaction(sipId, true)
        val processed = repo.processDueRecurringTransactionsWithDetails(tomorrow.toEpochDay())
        assertEquals(1, processed.generatedCount)
        assertTrue(processed.processedScheduleIds.contains(sipId))
        assertEquals(
            tomorrow.plusMonths(1).toEpochDay(),
            db.recurringTransactions().getById(sipId)!!.nextOccurrenceEpochDay,
        )
    }

    @Test
    fun activeShadeBackfillBurst_activatesAt3OrMoreDefersQueueAndThrottlesProgress() = runBlocking {
        val db = IslandInMemoryDatabase()
        val accountId = db.accounts().insert(
            AccountEntity(id = 1L, name = "HDFC Savings", bank = "HDFC", maskedNumber = "1234", balancePaise = 50_000_00L)
        )
        db.categories().insert(CategoryEntity(id = 1L, name = "Food"))
        val draftRepo = NotificationDraftRepository(
            database = db,
            dictionary = KeywordDictionary.load(null),
            financeRepository = FinanceRepository(db),
        )
        val nowMs = 1_700_000_000_000L

        fun makeSnapshot(offsetSec: Long, amount: Int, merchant: String) = ActiveNotificationSnapshot(
            packageName = "com.google.android.apps.messaging",
            postedAt = nowMs - offsetSec * 1_000L,
            isOngoing = false,
            isGroupSummary = false,
            category = null,
            payload = ExtractedNotificationPayload(
                title = "AD-HDFCBK",
                text = "Rs.$amount.00 debited from A/c XX1234 at $merchant on 06-12-26. Ref 61234567$offsetSec",
            ),
        )

        // 2 eligible (< 3) -> NOT a burst, no burst progress callbacks
        var burstProgressCalls = 0
        var burstFinishedCalls = 0
        var directCapturedCount = 0
        val smallProcessed = NotificationListenerCoordinator.backfillRecentActiveNotifications(
            repository = draftRepo,
            snapshots = listOf(
                makeSnapshot(10L, 120, "Chai Point"),
                makeSnapshot(20L, 240, "Uber"),
            ),
            nowMs = nowMs,
            isMasterEnabled = true,
            isAllowlisted = { pkg -> AllowlistedApps.isAllowlisted(pkg) },
            isPackageEnabled = { true },
            onCaptured = { directCapturedCount++ },
            onBurstProgress = { _, _ -> burstProgressCalls++ },
            onBurstFinished = { _, _ -> burstFinishedCalls++ },
        )
        assertEquals(2, smallProcessed)
        assertEquals(0, burstProgressCalls)
        assertEquals(0, burstFinishedCalls)
        assertEquals(2, directCapturedCount)

        // 3 eligible (>= 3) -> burst activates, progress runs per item, intermediate onCaptured deferred until finish
        val burstSteps = mutableListOf<Pair<Int, Int>>()
        var finishedCapturedSize = -1
        var deferredOnCapturedDuringLoop = 0
        val burstProcessed = NotificationListenerCoordinator.backfillRecentActiveNotifications(
            repository = draftRepo,
            snapshots = listOf(
                makeSnapshot(30L, 350, "Swiggy"),
                makeSnapshot(40L, 450, "Zomato"),
                makeSnapshot(50L, 550, "Blinkit"),
            ),
            nowMs = nowMs,
            isMasterEnabled = true,
            isAllowlisted = { pkg -> AllowlistedApps.isAllowlisted(pkg) },
            isPackageEnabled = { true },
            onCaptured = { deferredOnCapturedDuringLoop++ },
            onBurstProgress = { step, total ->
                assertEquals("Intermediate onCaptured must be deferred during burst", 0, deferredOnCapturedDuringLoop)
                burstSteps.add(step to total)
            },
            onBurstFinished = { results, total ->
                assertEquals(3, total)
                finishedCapturedSize = results.count { it is CaptureResult.Created }
            },
        )
        assertEquals(3, burstProcessed)
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), burstSteps)
        assertEquals(3, finishedCapturedSize)
        assertEquals(0, deferredOnCapturedDuringLoop)
        assertEquals(5, db.pendingTransactionsList.size)

        // Backfill presentation redaction & throttler checks
        val burstLocked = ReminderPresentationBuilder.buildBackfillBurst(2, 5, isLocked = true)
        assertEquals(IslandNotificationIds.ID_BACKFILL_PROGRESS, burstLocked.notificationId)
        assertEquals("2/5", burstLocked.shortCriticalText)
        assertFalse(burstLocked.title.contains("₹"))

        val throttler = BackfillProgressThrottler(minIntervalMs = 250L)
        assertTrue(throttler.shouldEmit(1, 1_000L))
        assertFalse(throttler.shouldEmit(2, 1_100L))
        assertTrue(throttler.shouldEmit(3, 1_260L))
    }

    @Test
    fun liveAlertActionPlacement_deduplicatesBodyTapOnAndroid16AndStylesHyperOsPills() {
        fun readMain(relPath: String): String = listOf(
            java.io.File("src/main/java/com/spendtrack/app/$relPath"),
            java.io.File("app/src/main/java/com/spendtrack/app/$relPath"),
        ).first { it.exists() }.readText()

        val liveHelperSource = readMain("notifications/island/LiveUpdateNotificationHelper.kt")
        val hyperAdapterSource = readMain("notifications/island/HyperOsIslandAdapter.kt")

        // Android 16 native Live Updates omit redundant body-tap "Open" action and extra single-line BigTextStyle
        assertTrue(liveHelperSource.contains("isRedundantWithBodyTap"))
        assertTrue(liveHelperSource.contains("val nativeActions = actions.filterNot { it.isRedundantWithBodyTap }"))
        assertTrue(liveHelperSource.contains("bigText != contentText || bigText.contains('\\n')"))
        assertFalse(liveHelperSource.contains("Synthetic test pill"))

        // HyperOS Focus orders secondary (Dismiss) left and primary (Open) right with explicit light/dark pill colors
        assertTrue(hyperAdapterSource.contains(".sortedBy { it.isPrimary }"))
        assertTrue(hyperAdapterSource.contains("builder.addHiddenAction(it)"))
        assertTrue(hyperAdapterSource.contains("bgColorDark ="))
        assertTrue(hyperAdapterSource.contains("titleColorDark ="))
    }

    private class IslandInMemoryDatabase : SpendTrackDatabase() {
        val accountsList = mutableListOf<AccountEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val fixedDepositsList = mutableListOf<FixedDepositEntity>()
        val recurringList = mutableListOf<RecurringTransactionEntity>()
        val occurrencesList = mutableListOf<RecurringOccurrenceEntity>()
        val pendingTransactionsList = mutableListOf<PendingTransactionEntity>()
        val peopleList = mutableListOf<PersonEntity>()
        val owedList = mutableListOf<OwedEntity>()
        val merchantRulesList = mutableListOf<MerchantRuleEntity>()
        val mutedRulesList = mutableListOf<MutedSenderRuleEntity>()
        val logsList = mutableListOf<ListenerEventLogEntity>()
        private val pendingFlow = MutableStateFlow<List<PendingTransactionEntity>>(emptyList())

        private val dummyDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "inTransaction", "isOpen" -> true
                "isWriteAheadLoggingEnabled" -> false
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as SupportSQLiteDatabase

        private val dummyHelper = Proxy.newProxyInstance(
            SupportSQLiteOpenHelper::class.java.classLoader,
            arrayOf(SupportSQLiteOpenHelper::class.java),
        ) { _, method, _ ->
            if (method.name == "getWritableDatabase" || method.name == "getReadableDatabase") dummyDb else null
        } as SupportSQLiteOpenHelper

        override val openHelper: SupportSQLiteOpenHelper = dummyHelper

        init {
            val directExecutor = Executor { it.run() }
            RoomDatabase::class.java.declaredFields.forEach { f ->
                f.isAccessible = true
                when (f.name) {
                    "mAllowMainThreadQueries", "allowMainThreadQueries" -> runCatching { f.set(this, true) }
                    "mOpenHelper", "openHelper" -> runCatching { f.set(this, dummyHelper) }
                    "internalTransactionExecutor", "mTransactionExecutor", "transactionExecutor",
                    "internalQueryExecutor", "mQueryExecutor", "queryExecutor" -> runCatching { f.set(this, directExecutor) }
                }
            }
        }

        private inline fun <reified T> stubDao(): T = Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java),
        ) { _, method, _ ->
            when {
                method.returnType == Flow::class.java -> flowOf(emptyList<Any>())
                method.returnType == List::class.java -> emptyList<Any>()
                method.returnType == java.lang.Boolean.TYPE -> false
                method.returnType == java.lang.Integer.TYPE -> 0
                method.returnType == java.lang.Long.TYPE -> 0L
                else -> null
            }
        } as T

        private val _accounts = object : AccountDao {
            override fun observeAll(): Flow<List<AccountEntity>> = flowOf(accountsList.toList())
            override suspend fun insert(entity: AccountEntity): Long {
                val id = if (entity.id == 0L) (accountsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                accountsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<AccountEntity>) { accountsList.addAll(entities) }
            override suspend fun getById(id: Long): AccountEntity? = accountsList.firstOrNull { it.id == id }
            override suspend fun update(entity: AccountEntity) {
                val idx = accountsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) accountsList[idx] = entity
            }
            override suspend fun delete(entity: AccountEntity) { accountsList.removeAll { it.id == entity.id } }
            override suspend fun clear() { accountsList.clear() }
            override suspend fun transactionCount(accountId: Long): Int = 0
            override suspend fun recurringCount(accountId: Long): Int = 0
        }

        private val _categories = object : CategoryDao {
            override fun observeAll(): Flow<List<CategoryEntity>> = flowOf(categoriesList.toList())
            override suspend fun count(): Int = categoriesList.size
            override suspend fun insert(entity: CategoryEntity): Long {
                val id = if (entity.id == 0L) (categoriesList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                categoriesList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<CategoryEntity>) { categoriesList.addAll(entities) }
            override suspend fun update(entity: CategoryEntity) {
                val idx = categoriesList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) categoriesList[idx] = entity
            }
            override suspend fun delete(entity: CategoryEntity) { categoriesList.removeAll { it.id == entity.id } }
            override suspend fun clear() { categoriesList.clear() }
            override suspend fun transactionCount(categoryId: Long): Int = 0
            override suspend fun budgetCount(categoryId: Long): Int = 0
            override suspend fun recurringCount(categoryId: Long): Int = 0
            override suspend fun getById(id: Long): CategoryEntity? = categoriesList.firstOrNull { it.id == id }
            override suspend fun getByName(name: String): CategoryEntity? = categoriesList.firstOrNull { it.name.equals(name, ignoreCase = true) }
            override suspend fun findByNameAndType(name: String, isIncomeCategory: Boolean): CategoryEntity? =
                categoriesList.firstOrNull {
                    it.deletedAt == null && it.name.trim().equals(name.trim(), ignoreCase = true) && it.isIncomeCategory == isIncomeCategory
                }
        }

        private val _transactions = object : TransactionDao {
            override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(transactionsList.toList())
            override suspend fun insert(entity: TransactionEntity): Long {
                val id = if (entity.id == 0L) (transactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                transactionsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<TransactionEntity>) { transactionsList.addAll(entities) }
            override suspend fun update(entity: TransactionEntity) {
                val idx = transactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) transactionsList[idx] = entity
            }
            override suspend fun delete(entity: TransactionEntity) { transactionsList.removeAll { it.id == entity.id } }
            override suspend fun clear() { transactionsList.clear() }
            override suspend fun getById(id: Long): TransactionEntity? = transactionsList.firstOrNull { it.id == id }
            override suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity> = emptyList()
            override fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> = flowOf(emptyList())
            override suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> = emptyList()
            override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> = flowOf(transactionsList.take(limit))
            override suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.settlementGroupId == groupId }
            override suspend fun getSharedTransactions(): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && (it.isShared || it.splitDetails.isNotBlank() || it.sharedWith.isNotBlank()) }
            override suspend fun getEpochDaysByIds(ids: List<Long>): List<com.spendtrack.app.data.local.TransactionEpochDay> =
                transactionsList.filter { it.deletedAt == null && it.id in ids }.map { com.spendtrack.app.data.local.TransactionEpochDay(it.id, it.dateEpochDay) }
            override suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean) {}
        }

        private val _fixedDeposits = object : FixedDepositDao {
            override fun observeAll(): Flow<List<FixedDepositEntity>> = flowOf(fixedDepositsList.toList())
            override suspend fun getById(id: Long): FixedDepositEntity? = fixedDepositsList.firstOrNull { it.id == id }
            override suspend fun getDueActiveDeposits(todayEpochDay: Long): List<FixedDepositEntity> =
                fixedDepositsList.filter { it.status == FixedDepositStatus.ACTIVE && it.maturityDateEpochDay <= todayEpochDay }
            override suspend fun activeCountForAccount(accountId: Long): Int =
                fixedDepositsList.count { it.linkedAccountId == accountId && it.status == FixedDepositStatus.ACTIVE }
            override suspend fun insert(entity: FixedDepositEntity): Long {
                val id = if (entity.id == 0L) (fixedDepositsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                fixedDepositsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<FixedDepositEntity>) { fixedDepositsList.addAll(entities) }
            override suspend fun update(entity: FixedDepositEntity) {
                val idx = fixedDepositsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) fixedDepositsList[idx] = entity
            }
            override suspend fun delete(entity: FixedDepositEntity) { fixedDepositsList.removeAll { it.id == entity.id } }
            override suspend fun clear() { fixedDepositsList.clear() }
        }

        private val _recurring = object : RecurringTransactionDao {
            override fun observeAll(): Flow<List<RecurringTransactionEntity>> = flowOf(recurringList.toList())
            override suspend fun getById(id: Long): RecurringTransactionEntity? = recurringList.firstOrNull { it.id == id }
            override suspend fun getDueSchedules(todayEpochDay: Long): List<RecurringTransactionEntity> =
                recurringList.filter { it.isEnabled && it.nextOccurrenceEpochDay <= todayEpochDay }
            override suspend fun activeCount(): Int = recurringList.count { it.isEnabled }
            override suspend fun getSharedSchedules(): List<RecurringTransactionEntity> =
                recurringList.filter { it.deletedAt == null && (it.isShared || it.sharedWith.isNotBlank()) }
            override suspend fun insert(entity: RecurringTransactionEntity): Long {
                val id = if (entity.id == 0L) (recurringList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                recurringList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<RecurringTransactionEntity>) { recurringList.addAll(entities) }
            override suspend fun update(entity: RecurringTransactionEntity) {
                val idx = recurringList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) recurringList[idx] = entity
            }
            override suspend fun delete(entity: RecurringTransactionEntity) { recurringList.removeAll { it.id == entity.id } }
            override suspend fun clear() { recurringList.clear() }
        }

        private val _occurrences = object : RecurringOccurrenceDao {
            override suspend fun hasOccurrence(scheduleId: Long, occurrenceEpochDay: Long): Boolean =
                occurrencesList.any { it.scheduleId == scheduleId && it.occurrenceEpochDay == occurrenceEpochDay }
            override suspend fun insert(entity: RecurringOccurrenceEntity): Long {
                val id = if (entity.id == 0L) (occurrencesList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                occurrencesList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<RecurringOccurrenceEntity>) { occurrencesList.addAll(entities) }
            override suspend fun update(entity: RecurringOccurrenceEntity) {
                val idx = occurrencesList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) occurrencesList[idx] = entity
            }
            override suspend fun delete(entity: RecurringOccurrenceEntity) { occurrencesList.removeAll { it.id == entity.id } }
            override suspend fun forSchedule(scheduleId: Long): List<RecurringOccurrenceEntity> =
                occurrencesList.filter { it.scheduleId == scheduleId }
            override suspend fun getAll(): List<RecurringOccurrenceEntity> = occurrencesList.toList()
            override suspend fun getByTransactionId(transactionId: Long): List<RecurringOccurrenceEntity> = emptyList()
            override suspend fun deleteByTransactionId(transactionId: Long) {}
            override suspend fun deleteForSchedule(scheduleId: Long) { occurrencesList.removeAll { it.scheduleId == scheduleId } }
            override suspend fun clear() { occurrencesList.clear() }
        }

        private val _pending = object : PendingTransactionDao {
            override fun observeByStatus(status: PendingTransactionStatus): Flow<List<PendingTransactionEntity>> = flowOf(
                pendingTransactionsList.filter { it.status == status }
            )
            override fun observeAll(): Flow<List<PendingTransactionEntity>> = pendingFlow
            override fun observePendingCount(): Flow<Int> = flowOf(pendingTransactionsList.count { it.status == PendingTransactionStatus.PENDING })
            override suspend fun getById(id: Long): PendingTransactionEntity? = pendingTransactionsList.firstOrNull { it.id == id }
            override suspend fun findByUtr(utrOrRef: String): PendingTransactionEntity? =
                pendingTransactionsList.firstOrNull { it.utrOrRef.equals(utrOrRef, ignoreCase = true) }
            override suspend fun findByReferenceInWindow(amountPaise: Long, upiReference: String, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> =
                pendingTransactionsList.filter {
                    it.amountPaise == amountPaise && it.postedAt in minPostedAt..maxPostedAt &&
                        (it.upiReference.equals(upiReference, true) || it.utrOrRef.equals(upiReference, true))
                }
            override suspend fun findCandidatesInWindow(amountPaise: Long, type: TransactionType, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> =
                pendingTransactionsList.filter { it.amountPaise == amountPaise && it.type == type && it.postedAt in minPostedAt..maxPostedAt }
            override suspend fun findFusionCandidatesInWindow(amountPaise: Long, type: TransactionType, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> =
                pendingTransactionsList.filter { it.amountPaise == amountPaise && it.type == type && it.postedAt in minPostedAt..maxPostedAt }
            override suspend fun findOppositeLegTransferCandidates(amountPaise: Long, oppositeType: TransactionType, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> = emptyList()
            override suspend fun findExactSnapshots(sourcePackage: String, postedAt: Long): List<PendingTransactionEntity> =
                pendingTransactionsList.filter { it.sourcePackage == sourcePackage && it.postedAt == postedAt }
            override suspend fun insert(entity: PendingTransactionEntity): Long {
                val id = if (entity.id == 0L) (pendingTransactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                pendingTransactionsList.add(entity.copy(id = id))
                pendingFlow.value = pendingTransactionsList.toList()
                return id
            }
            override suspend fun insertAll(entities: List<PendingTransactionEntity>) { pendingTransactionsList.addAll(entities) }
            override suspend fun update(entity: PendingTransactionEntity) {
                val idx = pendingTransactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) pendingTransactionsList[idx] = entity
                pendingFlow.value = pendingTransactionsList.toList()
            }
            override suspend fun clear() { pendingTransactionsList.clear() }
        }

        private val _people = object : PersonDao {
            override fun observeAll(): Flow<List<PersonEntity>> = flowOf(peopleList.toList())
            override fun observeActive(): Flow<List<PersonEntity>> = flowOf(peopleList.filter { it.isActive })
            override suspend fun getByNormalizedName(normalizedName: String): PersonEntity? = peopleList.firstOrNull { it.normalizedName == normalizedName }
            override suspend fun getById(id: Long): PersonEntity? = peopleList.firstOrNull { it.id == id }
            override suspend fun insert(person: PersonEntity): Long = 1L
            override suspend fun update(person: PersonEntity) {}
            override suspend fun delete(person: PersonEntity) {}
            override suspend fun clear() {}
        }

        private val _owed = object : OwedDao {
            override fun observeAll(): Flow<List<OwedEntity>> = flowOf(owedList.toList())
            override suspend fun insert(entity: OwedEntity): Long = 1L
            override suspend fun insertAll(entities: List<OwedEntity>) {}
            override suspend fun update(entity: OwedEntity) {}
            override suspend fun delete(entity: OwedEntity) {}
            override suspend fun clear() {}
            override suspend fun deleteForTransaction(transactionId: Long) {}
            override suspend fun getById(id: Long): OwedEntity? = null
            override suspend fun getBySourceTransactionId(transactionId: Long): List<OwedEntity> = emptyList()
            override suspend fun getByPerson(personName: String): List<OwedEntity> = emptyList()
            override suspend fun getAll(): List<OwedEntity> = owedList.filter { it.deletedAt == null }
            override suspend fun getByCompactPersonName(compactName: String): List<OwedEntity> =
                owedList.filter { it.deletedAt == null && it.personName.replace(" ", "").lowercase() == compactName }
            override suspend fun getByLinkedTransactionId(transactionId: Long): OwedEntity? = null
            override suspend fun deleteByLinkedTransactionId(transactionId: Long) {}
            override suspend fun getAllLinkedTransactionIds(): List<Long> = emptyList()
        }

        private val _merchantRules = object : MerchantRuleDao {
            override fun observeAll(): Flow<List<MerchantRuleEntity>> = flowOf(merchantRulesList.toList())
            override suspend fun getByMerchant(normalizedMerchant: String): MerchantRuleEntity? =
                merchantRulesList.firstOrNull { it.normalizedMerchant == normalizedMerchant }
            override suspend fun upsert(rule: MerchantRuleEntity) {}
            override suspend fun insertAll(rules: List<MerchantRuleEntity>) {}
            override suspend fun delete(rule: MerchantRuleEntity) {}
            override suspend fun clear() {}
        }

        private val _mutedRules = object : MutedSenderRuleDao {
            override fun observeAll(): Flow<List<MutedSenderRuleEntity>> = flowOf(mutedRulesList.toList())
            override suspend fun getAll(): List<MutedSenderRuleEntity> = mutedRulesList.toList()
            override suspend fun insert(rule: MutedSenderRuleEntity): Long = 1L
            override suspend fun insertAll(rules: List<MutedSenderRuleEntity>) {}
            override suspend fun deleteById(id: Long) {}
            override suspend fun clear() {}
        }

        private val _logs = object : ListenerEventLogDao {
            override fun observeRecent(limit: Int): Flow<List<ListenerEventLogEntity>> = flowOf(logsList.take(limit))
            override suspend fun getRecent(limit: Int): List<ListenerEventLogEntity> = logsList.take(limit)
            override suspend fun insert(entry: ListenerEventLogEntity): Long {
                logsList.add(entry)
                return logsList.size.toLong()
            }
            override suspend fun trimToLatest(maxEntries: Int) {}
            override suspend fun clear() { logsList.clear() }
        }

        override fun accounts(): AccountDao = _accounts
        override fun categories(): CategoryDao = _categories
        override fun transactions(): TransactionDao = _transactions
        override fun budgets(): BudgetDao = stubDao()
        override fun loans(): LoanDao = stubDao()
        override fun owed(): OwedDao = _owed
        override fun settlementAllocations(): SettlementAllocationDao = stubDao()
        override fun cardPayments(): CardPaymentDao = stubDao()
        override fun fixedDeposits(): FixedDepositDao = _fixedDeposits
        override fun recurringTransactions(): RecurringTransactionDao = _recurring
        override fun recurringOccurrences(): RecurringOccurrenceDao = _occurrences
        override fun importHistory(): ImportHistoryDao = stubDao()
        override fun people(): PersonDao = _people
        override fun pendingTransactions(): PendingTransactionDao = _pending
        override fun merchantRules(): MerchantRuleDao = _merchantRules
        override fun mutedSenderRules(): MutedSenderRuleDao = _mutedRules
        override fun listenerEventLogs(): ListenerEventLogDao = _logs
        override fun syncMetadata(): com.spendtrack.app.sync.SyncMetadataDao = stubDao()
        override fun syncQueries(): com.spendtrack.app.sync.SyncQueryDao = stubDao()
        override fun inTransaction(): Boolean = true
        @Deprecated("Test stub")
        override val isOpen: Boolean = true
        @Deprecated("Test stub")
        override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = dummyHelper
        override fun createInvalidationTracker(): InvalidationTracker =
            InvalidationTracker(this, emptyMap(), emptyMap(), "accounts")
        override fun clearAllTables() {}
    }
}
