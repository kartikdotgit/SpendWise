package com.spendtrack.app.notifications

import android.app.Notification
import androidx.biometric.BiometricManager.Authenticators
import androidx.work.ListenableWorker
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.notifications.island.ReminderActionExecutor
import com.spendtrack.app.reminders.ReminderLeadTimes
import com.spendtrack.app.reminders.ReminderWorker
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import com.spendtrack.app.ui.security.BiometricAuthHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class ListenerCoordinatorAndActionsTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var draftRepo: NotificationDraftRepository

    @Before
    fun setUp() = runTest {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        TestFixtures.seedStandardCategories(db)
        db.accounts().insert(TestFixtures.account(name = "HDFC Savings", bank = "HDFC", maskedNumber = "9001", balancePaise = 50_000L))
        draftRepo = NotificationDraftRepository(database = db, dictionary = KeywordDictionary.load(null))
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun notificationListenerCoordinator_enforcesAllGatesAndLogsRecentEvents() = runTest {
        val smsPkg = "com.google.android.apps.messaging"
        val emailPkg = "com.google.android.gm"
        val validPayload = ExtractedNotificationPayload(
            title = "HDFC Bank",
            text = "Rs 400.00 debited from HDFC A/c XX9001 at Swiggy Ref 624860450999",
        )

        // 1. Master toggle off
        val rMasterOff = NotificationListenerCoordinator.process(
            repository = draftRepo,
            packageName = smsPkg,
            postedAt = TestFixtures.FIXED_NOW_MS,
            isMasterEnabled = false,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = false,
            payload = validPayload,
        )
        assertEquals(ListenerOutcomeReasons.SKIPPED_MASTER_TOGGLE_OFF, (rMasterOff as ListenerProcessOutcome.Skipped).outcomeReason)

        // 2. Email notifications disabled blocks Gmail even when package toggle is true
        val rEmailOff = NotificationListenerCoordinator.process(
            repository = draftRepo,
            packageName = emailPkg,
            postedAt = TestFixtures.FIXED_NOW_MS + 1,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = false,
            payload = validPayload,
            isEmailNotificationsEnabled = false,
        )
        assertEquals(ListenerOutcomeReasons.SKIPPED_APP_DISABLED, (rEmailOff as ListenerProcessOutcome.Skipped).outcomeReason)

        // 3. Ongoing, System category, Group summary, Empty/Redacted
        val rOngoing = NotificationListenerCoordinator.process(
            repository = draftRepo, packageName = smsPkg, postedAt = TestFixtures.FIXED_NOW_MS + 2,
            isMasterEnabled = true, isPackageEnabled = true, isOngoing = true, isGroupSummary = false, payload = validPayload,
        )
        assertEquals(ListenerOutcomeReasons.SKIPPED_ONGOING, (rOngoing as ListenerProcessOutcome.Skipped).outcomeReason)

        val rProgress = NotificationListenerCoordinator.process(
            repository = draftRepo, packageName = smsPkg, postedAt = TestFixtures.FIXED_NOW_MS + 3,
            isMasterEnabled = true, isPackageEnabled = true, isOngoing = false, isGroupSummary = false,
            payload = validPayload, category = Notification.CATEGORY_PROGRESS,
        )
        assertEquals(
            ListenerOutcomeReasons.systemCategory(Notification.CATEGORY_PROGRESS),
            (rProgress as ListenerProcessOutcome.Skipped).outcomeReason,
        )

        val rGroup = NotificationListenerCoordinator.process(
            repository = draftRepo, packageName = smsPkg, postedAt = TestFixtures.FIXED_NOW_MS + 4,
            isMasterEnabled = true, isPackageEnabled = true, isOngoing = false, isGroupSummary = true, payload = validPayload,
        )
        assertEquals(ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY, (rGroup as ListenerProcessOutcome.Skipped).outcomeReason)

        val rEmpty = NotificationListenerCoordinator.process(
            repository = draftRepo, packageName = smsPkg, postedAt = TestFixtures.FIXED_NOW_MS + 5,
            isMasterEnabled = true, isPackageEnabled = true, isOngoing = false, isGroupSummary = false, payload = null,
        )
        assertEquals(ListenerOutcomeReasons.SKIPPED_EMPTY_REDACTED, (rEmpty as ListenerProcessOutcome.Skipped).outcomeReason)

        // 4. Valid capture triggers callback with SAVED_DRAFT, and repost records MERGED/DUPLICATE
        val capturedCallbacks = mutableListOf<CaptureResult>()
        val rSaved = NotificationListenerCoordinator.process(
            repository = draftRepo, packageName = smsPkg, postedAt = TestFixtures.FIXED_NOW_MS + 10,
            isMasterEnabled = true, isPackageEnabled = true, isOngoing = false, isGroupSummary = false,
            payload = validPayload, onCaptured = { capturedCallbacks += it },
        ) as ListenerProcessOutcome.Handled
        assertEquals(ListenerOutcomeReasons.SAVED_DRAFT, rSaved.outcomeReason)
        assertEquals(1, capturedCallbacks.size)
        assertEquals(7, draftRepo.getRecentListenerEvents().size)
    }

    @Test
    fun inboxStyleLinesCaptureSameAmountAlertsAndBackfillSkipsDismissedSnapshots() = runTest {
        val pkg = "com.google.android.apps.messaging"
        val now = TestFixtures.FIXED_NOW_MS
        val firstAlert = "Rs 250 spent at North Cafe from A/c XX9001"
        val secondAlert = "Rs 250 spent at River Hotel from A/c XX9001"
        val payload = ExtractedNotificationPayload(
            title = "Messages",
            text = "2 new messages",
            textLines = listOf(firstAlert, "A non-transactional message", secondAlert),
        )
        val captured = mutableListOf<CaptureResult>()
        NotificationListenerCoordinator.process(
            repository = draftRepo,
            packageName = pkg,
            postedAt = now,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = true,
            payload = payload,
            notificationKey = "inbox",
            onCaptured = { captured += it },
        )

        val drafts = captured.filterIsInstance<CaptureResult.Created>().map { it.draft }
        assertEquals(2, drafts.size)
        assertEquals(setOf(firstAlert, secondAlert), drafts.map { it.rawText }.toSet())
        assertTrue(draftRepo.dismissDraft(drafts.first().id))
        val dismissed = requireNotNull(db.pendingTransactions().getById(drafts.first().id))
        assertEquals("", dismissed.rawText)
        assertTrue(requireNotNull(dismissed.snapshotDigests).matches(Regex("[0-9a-f]{64}")))
        assertTrue(draftRepo.hasCapturedNotificationSnapshot(pkg, now, firstAlert))
        assertFalse(draftRepo.hasCapturedNotificationSnapshot(pkg, now + 1, firstAlert))
        assertFalse(draftRepo.hasCapturedNotificationSnapshot(pkg, now, "Rs 250 spent at another shop"))

        // A partially handled bundle still backfills only its new line.
        val newAlert = "Rs 125 spent at Metro from A/c XX9001"
        val backfillPayload = payload.copy(textLines = listOf(firstAlert, secondAlert, newAlert))
        val backfilled = NotificationListenerCoordinator.backfillRecentActiveNotifications(
            repository = draftRepo,
            snapshots = listOf(ActiveNotificationSnapshot(pkg, now, false, true, null, backfillPayload, "inbox")),
            nowMs = now,
            isMasterEnabled = true,
            isAllowlisted = { it == pkg },
            isPackageEnabled = { true },
        )
        assertEquals(1, backfilled)
        assertEquals(setOf(secondAlert, newAlert), draftRepo.pendingDrafts.first().map { it.rawText }.toSet())
    }

    @Test
    fun legacyDraftNotificationIdsStayWithinTheirBand() {
        assertEquals(600_001, DraftNotificationHelper.notificationIdForDraft(1))
        assertEquals(699_999, DraftNotificationHelper.notificationIdForDraft(99_999))
        assertEquals(600_001, DraftNotificationHelper.notificationIdForDraft(100_000))
        listOf(Long.MIN_VALUE, 0L, 100_001L, Int.MAX_VALUE.toLong(), Long.MAX_VALUE).forEach {
            assertTrue(DraftNotificationHelper.notificationIdForDraft(it) in 600_001..699_999)
        }
    }

    @Test
    fun receiverActionsCannotSaveOrDismissWhenAppLockIsEnabled() = runTest {
        val created = draftRepo.ingestNotification(
            TestFixtures.capturedNotification("HDFC Bank", "Rs 125 spent at Metro from A/c XX9001"),
        ) as CaptureResult.Created
        for (action in listOf(DraftActionReceiver.ACTION_SAVE_DRAFT, DraftActionReceiver.ACTION_DISMISS_DRAFT)) {
            val outcome = DraftActionExecutor.execute(action, created.draft.id, draftRepo, isAppLockEnabled = { true })
            assertEquals(DraftActionOutcome.BlockedByAppLock, outcome)
        }
        assertEquals(PendingTransactionStatus.PENDING, db.pendingTransactions().getById(created.draft.id)?.status)
        assertTrue(db.transactions().observeAll().first().isEmpty())
    }

    @Test
    fun unlockAuthenticatorsAllowCredentialsOnLegacyAndWeakBiometricDevices() {
        assertEquals(
            true to Authenticators.BIOMETRIC_WEAK,
            BiometricAuthHelper.resolvePromptAuthenticators(true, sdkInt = 26),
        )
        assertEquals(
            true to (Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL),
            BiometricAuthHelper.resolvePromptAuthenticators(true, sdkInt = 30, hasStrong = false),
        )
        assertEquals(
            false to Authenticators.BIOMETRIC_STRONG,
            BiometricAuthHelper.resolvePromptAuthenticators(false, sdkInt = 29),
        )
    }

    @Test
    fun reminderLeadDayCatchesUpOnceAfterSkippingMultipleDays() {
        val leadTimes = ReminderLeadTimes(10, 5)
        assertEquals(5L, ReminderWorker.latestReminderLeadDay(leadTimes, 120, 117, 108))
        assertEquals(null, ReminderWorker.latestReminderLeadDay(leadTimes, 120, 118, 117))
        assertEquals(10L, ReminderWorker.latestReminderLeadDay(leadTimes, 120, 110, 109))
    }

    @Test
    fun backfillRecentActiveNotifications_filtersStaleSkipsCapturedSnapshotsAndReportsBurst() = runTest {
        val smsPkg = "com.google.android.apps.messaging"
        val now = TestFixtures.FIXED_NOW_MS
        val existingBody = "Rs 100.00 debited from A/c XX9001 at Zomato"

        // Pre-seed already captured notification snapshot at exact timestamp
        db.pendingTransactions().insert(
            PendingTransactionEntity(
                rawTitle = "HDFC Bank",
                rawText = existingBody,
                sourcePackage = smsPkg,
                postedAt = now - 5_000L,
                amountPaise = 10_000L,
                merchantName = "Zomato",
                status = PendingTransactionStatus.PENDING,
            ),
        )

        val snapshots = listOf(
            // Expired beyond maxAgeMs -> ignored
            ActiveNotificationSnapshot(smsPkg, now - 1_000_000L, false, false, null, ExtractedNotificationPayload("HDFC", "Rs 50 paid")),
            // Already captured snapshot -> skipped without re-processing
            ActiveNotificationSnapshot(smsPkg, now - 5_000L, false, false, null, ExtractedNotificationPayload("HDFC Bank", existingBody)),
            // 3 valid eligible recent notifications -> crosses BACKFILL_BURST_THRESHOLD (3)
            ActiveNotificationSnapshot(smsPkg, now - 3_000L, false, false, null, ExtractedNotificationPayload("HDFC", "Rs 200 spent at Swiggy Ref 611111111111")),
            ActiveNotificationSnapshot(smsPkg, now - 2_000L, false, false, null, ExtractedNotificationPayload("HDFC", "Rs 300 spent at BigBasket Ref 622222222222")),
            ActiveNotificationSnapshot(smsPkg, now - 1_000L, false, false, null, ExtractedNotificationPayload("HDFC", "Rs 400 spent at Metro Ref 633333333333")),
        )

        val progressSteps = mutableListOf<Pair<Int, Int>>()
        var burstFinishedResults: List<CaptureResult> = emptyList()
        val processedCount = NotificationListenerCoordinator.backfillRecentActiveNotifications(
            repository = draftRepo,
            snapshots = snapshots,
            nowMs = now,
            isMasterEnabled = true,
            isAllowlisted = { it == smsPkg },
            isPackageEnabled = { true },
            maxAgeMs = 60_000L,
            onBurstProgress = { cur, tot -> progressSteps += cur to tot },
            onBurstFinished = { res, _ -> burstFinishedResults = res },
        )

        assertEquals(3, processedCount)
        assertEquals(listOf(1 to 4, 2 to 4, 3 to 4, 4 to 4), progressSteps)
        assertEquals(3, burstFinishedResults.size)
        assertEquals(4, db.pendingTransactions().observePendingCount().first())
    }

    @Test
    fun draftActionExecutor_andReminderActionExecutor_areIdempotentAndSafe() = runTest {
        val hdfcId = db.accounts().observeAll().first().first().id
        val draftId1 = db.pendingTransactions().insert(
            PendingTransactionEntity(
                rawTitle = "Alert",
                rawText = "Rs 250 paid at Cafe",
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = TestFixtures.FIXED_NOW_MS,
                amountPaise = 25_000L,
                type = TransactionType.EXPENSE,
                merchantName = "Cafe",
                matchedAccountId = hdfcId,
            ),
        )

        // First Save succeeds, repeated Save is idempotently ignored
        val save1 = DraftActionExecutor.execute(DraftActionReceiver.ACTION_SAVE_DRAFT, draftId1, draftRepo)
        assertTrue(save1 is DraftActionOutcome.Saved)
        val save2 = DraftActionExecutor.execute(DraftActionReceiver.ACTION_SAVE_DRAFT, draftId1, draftRepo)
        assertEquals(DraftActionOutcome.AlreadyHandledOrIgnored, save2)

        // Incomplete transfer returns NeedsEdit without throwing
        val transferDraftId = db.pendingTransactions().insert(
            PendingTransactionEntity(
                rawTitle = "Alert",
                rawText = "Transfer",
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = TestFixtures.FIXED_NOW_MS,
                amountPaise = 10_000L,
                type = TransactionType.TRANSFER,
                merchantName = "Self",
                matchedAccountId = hdfcId,
                destinationAccountId = null,
            ),
        )
        assertTrue(
            DraftActionExecutor.execute(DraftActionReceiver.ACTION_SAVE_DRAFT, transferDraftId, draftRepo)
                is DraftActionOutcome.NeedsEdit,
        )

        // Dismiss once -> Dismissed; Dismiss twice -> AlreadyHandledOrIgnored
        assertEquals(
            DraftActionOutcome.Dismissed,
            DraftActionExecutor.execute(DraftActionReceiver.ACTION_DISMISS_DRAFT, transferDraftId, draftRepo),
        )
        assertEquals(
            DraftActionOutcome.AlreadyHandledOrIgnored,
            DraftActionExecutor.execute(DraftActionReceiver.ACTION_DISMISS_DRAFT, transferDraftId, draftRepo),
        )

        // ReminderActionExecutor pauses recurring schedule idempotently
        val schedId = FinanceRepository(db).addRecurringTransaction(
            RecurringTransactionEntity(
                description = "Netflix",
                amountPaise = 649_00L,
                categoryId = 1L,
                accountId = hdfcId,
                frequency = RecurrenceFrequency.MONTHLY,
                startDateEpochDay = TestFixtures.FIXED_EPOCH_DAY + 5,
                nextOccurrenceEpochDay = TestFixtures.FIXED_EPOCH_DAY + 5,
                isEnabled = true,
            ),
            todayEpochDay = TestFixtures.FIXED_EPOCH_DAY,
        )
        assertTrue(ReminderActionExecutor.pauseRecurring(db, schedId))
        assertFalse(db.recurringTransactions().getById(schedId)!!.isEnabled)
        assertFalse(ReminderActionExecutor.pauseRecurring(db, 9999L))
    }

    @Test
    fun reminderWorker_computesClampedDueDates_andRetriesOnlyOnCriticalStepFailure() = runTest {
        assertEquals("7 and 1 days before due date", ReminderLeadTimes(7, 1).summary())

        // Due day 31 in Feb 2026 clips cleanly to Feb 28
        assertEquals(
            LocalDate.of(2026, 2, 28),
            ReminderWorker.computeNextDueDate(31, LocalDate.of(2026, 2, 15)),
        )
        // Due day 5 already past on Feb 10 rolls to Mar 5
        assertEquals(
            LocalDate.of(2026, 3, 5),
            ReminderWorker.computeNextDueDate(5, LocalDate.of(2026, 2, 10)),
        )

        // Critical task throws -> Result.retry(); non-critical widget/reminder failure -> Result.success()
        val retryRes = ReminderWorker.runDailyTasks(
            onMatureDeposits = {},
            onRecurringTransactions = { error("DB failure") },
            onSavingsInterest = {},
            onDailyBackup = {},
            onUpdateWidgets = {},
            onSendReminders = {},
        )
        assertEquals(ListenableWorker.Result.retry(), retryRes)

        val okDespiteWidgetErr = ReminderWorker.runDailyTasks(
            onMatureDeposits = {},
            onRecurringTransactions = {},
            onSavingsInterest = {},
            onDailyBackup = {},
            onUpdateWidgets = { error("widget fail") },
            onSendReminders = { error("notif fail") },
        )
        assertEquals(ListenableWorker.Result.success(), okDespiteWidgetErr)
    }
}
