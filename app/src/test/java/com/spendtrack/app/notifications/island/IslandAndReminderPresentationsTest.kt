package com.spendtrack.app.notifications.island

import com.spendtrack.app.data.local.*
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.notifications.NotificationSourceChannel
import com.spendtrack.app.testutil.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class IslandAndReminderPresentationsTest {

    private fun capabilityStatus(
        sdkInt: Int = 36,
        supportsLiveUpdates: Boolean = sdkInt >= 36,
        canPostPromoted: Boolean = true,
        isXiaomiBrand: Boolean = false,
        isHyperOs: Boolean = false,
        isBridgeLikely: Boolean = false,
        hasFocusPermission: Boolean = false,
        isIslandFeatureEnabled: Boolean = false,
        hyperIslandKitSupported: Boolean = false,
    ) = IslandCapabilityStatus(
        sdkInt = sdkInt,
        supportsAndroidLiveUpdates = supportsLiveUpdates,
        canPostPromotedNotifications = canPostPromoted,
        isXiaomiBrand = isXiaomiBrand,
        hyperOsVersionName = null,
        hyperOsVersionCode = null,
        hyperOsIncremental = null,
        isHyperOs = isHyperOs,
        isHyperOsBridgeLikely = isBridgeLikely,
        hasHyperOsFocusPermission = hasFocusPermission,
        isHyperOsIslandFeatureEnabled = isIslandFeatureEnabled,
        hyperIslandKitSupported = hyperIslandKitSupported,
    )

    @Test
    fun islandCompactFormatter_respects7CharChipLimitAcrossRupeeScalesAndDueChips() {
        val values = listOf(0L, 14L, 35_050L, 150_000L, 1_500_000L, 12_345_600L, 10_000_000_00L)
        for (paise in values) {
            val formatted = IslandCompactFormatter.formatCompactRupeeValue(paise)
            assertTrue("Expected <=7 chars for $paise, got '$formatted'", formatted.length <= IslandCompactFormatter.MAX_CHIP_LENGTH)
            assertFalse(formatted.contains('₹'))
        }
        assertEquals("0.14", IslandCompactFormatter.formatCompactRupeeValue(14L))
        assertEquals("1,500", IslandCompactFormatter.formatCompactRupeeValue(150_000L))
        assertEquals("15k", IslandCompactFormatter.formatCompactRupeeValue(1_500_000L))
        assertEquals("1.2L", IslandCompactFormatter.formatCompactRupeeValue(12_345_600L))
        assertEquals("1Cr", IslandCompactFormatter.formatCompactRupeeValue(1_000_000_000L))

        assertEquals("2·350", IslandCompactFormatter.formatMultiDraftChip(2, 35_000L))
        assertEquals("3 new", IslandCompactFormatter.formatCountNewChip(3))
        assertEquals("SBI 2d", IslandCompactFormatter.formatCardDueChip("SBI Cashback", 2L, isLocked = false))
        assertEquals("Due 2d", IslandCompactFormatter.formatCardDueChip("SBI Cashback", 2L, isLocked = true))
        assertEquals("Due now", IslandCompactFormatter.formatCardDueChip("SBI Cashback", 0L, isLocked = false))
        assertEquals("EMI 3d", IslandCompactFormatter.formatLoanDueChip(3L, isLocked = false))
        assertEquals("FD 1d", IslandCompactFormatter.formatFdDueChip(1L, isLocked = false))
        assertEquals("SIP now", IslandCompactFormatter.formatRecurringDueChip("Nifty 50 Mutual Fund", null, 0L, isLocked = false))
        assertEquals("Auto 4d", IslandCompactFormatter.formatRecurringDueChip("House Rent", "Rent", 4L, isLocked = false))
        assertEquals("Due 4d", IslandCompactFormatter.formatRecurringDueChip("Nifty 50 SIP", null, 4L, isLocked = true))
        assertEquals("2/5", IslandCompactFormatter.formatImportChip(2, 5))
    }

    @Test
    fun islandNotificationIds_remainStrictlyDisjointAcrossAllSubsystems() {
        val allIds = setOf(
            DraftNotificationHelper.notificationIdForDraft(1L),
            DraftNotificationHelper.notificationIdForDraft(2L),
            IslandNotificationIds.ID_DRAFT_QUEUE_LIVE,
            IslandNotificationIds.ID_PDF_IMPORT_PROGRESS,
            IslandNotificationIds.ID_BACKFILL_PROGRESS,
            IslandNotificationIds.ID_TEST_INSTANT_PILL,
            IslandNotificationIds.ID_TEST_ONGOING_PROGRESS,
            IslandNotificationIds.cardReminderId(1L),
            IslandNotificationIds.loanReminderId(1L),
            IslandNotificationIds.fdReminderId(1L),
            IslandNotificationIds.recurringReminderId(1L),
        )
        assertEquals(11, allIds.size)
    }

    @Test
    fun draftQueueAndHelperPresentations_maskSensitiveFieldsWhenLockedAndFormatTransfers() {
        assertEquals(DraftQueuePresentation.Empty, DraftQueuePresentationBuilder.build(emptyList()))

        val singleTransfer = PendingTransactionEntity(
            id = 42L,
            rawTitle = "HDFC Bank",
            rawText = "Transfer",
            sourcePackage = "com.google.android.apps.messaging",
            secondarySourcePackage = "com.google.android.apps.nbu.paisa.user",
            sourceChannels = NotificationSourceChannel.canonicalCsv(
                listOf(NotificationSourceChannel.SMS_NOTIFICATION, NotificationSourceChannel.BANK_UPI_APP),
            ),
            sourceCount = 2,
            postedAt = TestFixtures.FIXED_NOW_MS,
            amountPaise = 500_000L,
            type = TransactionType.TRANSFER,
            merchantName = "Self Transfer",
            matchedAccountId = 1L,
            destinationAccountId = 2L,
            utrOrRef = "624833100001",
        )
        val unlockedQueue = DraftQueuePresentationBuilder.build(
            pendingDrafts = listOf(singleTransfer),
            accountNamesById = mapOf(1L to "HDFC", 2L to "Slice"),
            isLocked = false,
        ) as DraftQueuePresentation.Active
        assertFalse(unlockedQueue.isMultiDraftQueue)
        assertTrue(unlockedQueue.contentText.contains("HDFC → Slice"))
        assertTrue(unlockedQueue.bigText.contains("Ref: 624833100001"))
        assertTrue(unlockedQueue.showQuickActions)
        assertEquals(IslandNotificationIds.ID_DRAFT_QUEUE_LIVE, unlockedQueue.notificationId)

        // Locked hides amount, merchant, and quick actions
        val second = singleTransfer.copy(id = 43L, merchantName = "Swiggy", amountPaise = 25_000L)
        val lockedMulti = DraftQueuePresentationBuilder.build(
            pendingDrafts = listOf(singleTransfer, second),
            isLocked = true,
        ) as DraftQueuePresentation.Active
        assertTrue(lockedMulti.isMultiDraftQueue)
        assertTrue(lockedMulti.isLocked)
        assertFalse(lockedMulti.showQuickActions)
        assertFalse(lockedMulti.title.contains("Self Transfer"))
        assertFalse(lockedMulti.contentText.contains("HDFC"))
        assertEquals("2 new", lockedMulti.pillTitle)

        // Legacy per-draft presentation builder respects lock state
        val helperLocked = DraftNotificationHelper.buildPresentation(singleTransfer, "HDFC", null, "SMS", isMergedUpdate = true, isLocked = true)
        assertFalse(helperLocked.showQuickActions)
        val helperUnlocked = DraftNotificationHelper.buildPresentation(singleTransfer, "HDFC", null, "SMS", isMergedUpdate = true, isLocked = false)
        assertTrue(helperUnlocked.showQuickActions)
        assertEquals("Updated · SMS", helperUnlocked.subText)
    }

    @Test
    fun islandRoutingPolicy_routesHyperOsBridgeVsFocusVsLiveUpdates() {
        assertTrue(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(36, 3, "OS3.0.300.1"))
        assertTrue(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(36, 3, "OS3.1.0.0"))
        assertTrue(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(36, 4, null))
        assertFalse(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(35, 4, "OS4.0.0"))
        assertFalse(IslandRoutingPolicy.isHyperOsNativeLiveUpdateBridge(36, 3, "OS3.0.250.0"))

        // Disabled always falls back
        assertEquals(
            ResolvedIslandPath.STANDARD_FALLBACK,
            IslandRoutingPolicy.resolvePath(false, IslandEngineMode.AUTO, capabilityStatus()),
        )
        // AUTO on Android 16 non-Xiaomi with permission -> Live Updates
        assertEquals(
            ResolvedIslandPath.ANDROID_LIVE_UPDATES,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.AUTO, capabilityStatus()),
        )
        // AUTO on HyperOS without bridge but with HyperIsland kit -> HYPEROS_FOCUS
        assertEquals(
            ResolvedIslandPath.HYPEROS_FOCUS,
            IslandRoutingPolicy.resolvePath(
                true,
                IslandEngineMode.AUTO,
                capabilityStatus(isXiaomiBrand = true, isHyperOs = true, isBridgeLikely = false, hyperIslandKitSupported = true),
            ),
        )
        // AUTO on HyperOS WITH native Android 16 bridge -> ANDROID_LIVE_UPDATES
        assertEquals(
            ResolvedIslandPath.ANDROID_LIVE_UPDATES,
            IslandRoutingPolicy.resolvePath(
                true,
                IslandEngineMode.AUTO,
                capabilityStatus(isXiaomiBrand = true, isHyperOs = true, isBridgeLikely = true, hyperIslandKitSupported = true),
            ),
        )
        val hyperOsBridge = capabilityStatus(
            isXiaomiBrand = true, isHyperOs = true, isBridgeLikely = true, hyperIslandKitSupported = true,
        )
        assertEquals(
            ResolvedIslandPath.HYPEROS_FOCUS,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.FORCE_HYPEROS_FOCUS, hyperOsBridge),
        )
        assertEquals(
            ResolvedIslandPath.ANDROID_LIVE_UPDATES,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.LIVE_UPDATES_ONLY, hyperOsBridge),
        )
        // FORCE_HYPEROS_FOCUS on non-Xiaomi -> fallback
        assertEquals(
            ResolvedIslandPath.STANDARD_FALLBACK,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.FORCE_HYPEROS_FOCUS, capabilityStatus(isXiaomiBrand = false)),
        )
        // LIVE_UPDATES_ONLY without permission -> fallback
        assertEquals(
            ResolvedIslandPath.STANDARD_FALLBACK,
            IslandRoutingPolicy.resolvePath(true, IslandEngineMode.LIVE_UPDATES_ONLY, capabilityStatus(canPostPromoted = false)),
        )
    }

    @Test
    fun reminderPresentationBuilder_andBackfillProgressThrottler_behaveDeterministically() {
        val today = LocalDate.of(2026, 12, 8)
        val activeFd = FixedDepositEntity(
            id = 7L,
            name = "HDFC TaxSaver",
            linkedAccountId = 1L,
            principalPaise = 100_000_00L,
            interestRateBps = 750,
            startDateEpochDay = today.minusYears(1).toEpochDay(),
            maturityDateEpochDay = today.plusDays(2).toEpochDay(),
            maturityAmountPaise = 107_500_00L,
            status = FixedDepositStatus.ACTIVE,
        )
        assertNull(ReminderPresentationBuilder.buildFdPreMaturity(activeFd, today, urgentReminderDays = 1, isLocked = false))
        val pre = ReminderPresentationBuilder.buildFdPreMaturity(activeFd, today, urgentReminderDays = 3, isLocked = false)
        assertNotNull(pre)
        assertEquals("FD 2d", pre!!.shortCriticalText)

        val maturedCredit = ReminderPresentationBuilder.buildFdMaturedCredit(
            activeFd.copy(status = FixedDepositStatus.MATURED),
            isLocked = true,
        )
        assertTrue(maturedCredit.isMaturedCredit)
        assertTrue(maturedCredit.autoCancel)
        assertEquals(ReminderPresentationBuilder.FD_MATURITY_TIMEOUT_MS, maturedCredit.autoTimeoutMs)

        // DAILY recurring schedule never triggers notification; MONTHLY SIP within urgent window does
        val dailySched = RecurringTransactionEntity(
            id = 1L, description = "Coffee", amountPaise = 50_00L, categoryId = 1L, accountId = 1L,
            frequency = RecurrenceFrequency.DAILY, startDateEpochDay = today.toEpochDay(), nextOccurrenceEpochDay = today.toEpochDay(),
        )
        assertNull(ReminderPresentationBuilder.buildRecurringReminder(dailySched, "HDFC", "Food", today, 3, isLocked = false))

        val sipSched = dailySched.copy(
            id = 2L, description = "Nifty SIP", frequency = RecurrenceFrequency.MONTHLY,
            nextOccurrenceEpochDay = today.plusDays(1).toEpochDay(),
        )
        val sipPres = ReminderPresentationBuilder.buildRecurringReminder(sipSched, "HDFC", "Investment", today, 3, isLocked = false)!!
        assertEquals("SIP 1d", sipPres.shortCriticalText)
        assertTrue(sipPres.showPauseAction)

        // Backfill burst & throttling
        val burst = ReminderPresentationBuilder.buildBackfillBurst(currentStep = 2, totalSteps = 4, isLocked = false)
        assertEquals(50, burst.percent)
        assertEquals("2/4", burst.shortCriticalText)

        val throttler = BackfillProgressThrottler(minIntervalMs = 250L)
        assertTrue(throttler.shouldEmit(1, 1_000L))
        assertFalse(throttler.shouldEmit(2, 1_100L))
        assertTrue(throttler.shouldEmit(3, 1_250L))
    }
}
