package com.spendtrack.app.notifications

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.InMemoryPersonDao
import com.spendtrack.app.data.local.AccountDao
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetDao
import com.spendtrack.app.data.local.CardPaymentDao
import com.spendtrack.app.data.local.CategoryDao
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.FixedDepositDao
import com.spendtrack.app.data.local.ImportHistoryDao
import com.spendtrack.app.data.local.ListenerEventLogDao
import com.spendtrack.app.data.local.ListenerEventLogEntity
import com.spendtrack.app.data.local.LoanDao
import com.spendtrack.app.data.local.MerchantRuleDao
import com.spendtrack.app.data.local.MerchantRuleEntity
import com.spendtrack.app.data.local.MutedSenderRuleDao
import com.spendtrack.app.data.local.MutedSenderRuleEntity
import com.spendtrack.app.data.local.OwedDao
import com.spendtrack.app.data.local.PendingTransactionDao
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.data.local.PersonDao
import com.spendtrack.app.data.local.RecurringOccurrenceDao
import com.spendtrack.app.data.local.RecurringTransactionDao
import com.spendtrack.app.data.local.SettlementAllocationDao
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionDao
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.FinanceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.ZoneId
import java.util.Collections
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

class EmailAndFusionTest {

    private lateinit var db: FusionTestDatabase
    private lateinit var financeRepository: FinanceRepository
    private lateinit var repository: NotificationDraftRepository
    private var missingPreviewTriggered: Boolean = false

    private lateinit var hdfcCard9642: AccountEntity
    private lateinit var hdfcSavings4831: AccountEntity
    private lateinit var slice7164: AccountEntity
    private lateinit var icici4321: AccountEntity
    private lateinit var kotak1017: AccountEntity
    private lateinit var sbi5678: AccountEntity

    private lateinit var catFood: CategoryEntity
    private lateinit var catTransport: CategoryEntity
    private lateinit var catShopping: CategoryEntity
    private lateinit var catOther: CategoryEntity
    private lateinit var catSalary: CategoryEntity
    private lateinit var catOtherIncome: CategoryEntity

    @Before
    fun setUp() {
        db = FusionTestDatabase()
        financeRepository = FinanceRepository(db)
        missingPreviewTriggered = false
        repository = NotificationDraftRepository(
            database = db,
            dictionary = KeywordDictionary.load(null),
            financeRepository = financeRepository,
            selfTransferNamesProvider = { setOf("Kartik Kiran Deshpande") },
            onEmailPreviewMissing = { missingPreviewTriggered = true },
        )

        hdfcCard9642 = AccountEntity(
            id = 1L,
            name = "HDFC Millennia",
            bank = "HDFC",
            maskedNumber = "9642",
            balancePaise = 5_000_00L,
            isCreditCard = true,
            creditLimitPaise = 100_000_00L
        )
        hdfcSavings4831 = AccountEntity(
            id = 2L,
            name = "HDFC Savings",
            bank = "HDFC",
            maskedNumber = "4831",
            balancePaise = 80_000_00L
        )
        slice7164 = AccountEntity(
            id = 3L,
            name = "Slice SFB",
            bank = "Slice",
            maskedNumber = "7164",
            balancePaise = 40_000_00L
        )
        icici4321 = AccountEntity(
            id = 4L,
            name = "ICICI Savings",
            bank = "ICICI",
            maskedNumber = "4321",
            balancePaise = 60_000_00L
        )
        kotak1017 = AccountEntity(
            id = 5L,
            name = "Kotak 811",
            bank = "Kotak",
            maskedNumber = "1017",
            balancePaise = 30_000_00L
        )
        sbi5678 = AccountEntity(
            id = 6L,
            name = "SBI Savings",
            bank = "SBI",
            maskedNumber = "5678",
            balancePaise = 90_000_00L
        )
        db.accountsList.addAll(
            listOf(hdfcCard9642, hdfcSavings4831, slice7164, icici4321, kotak1017, sbi5678)
        )

        catFood = CategoryEntity(id = 1L, name = "Food")
        catTransport = CategoryEntity(id = 2L, name = "Transport")
        catShopping = CategoryEntity(id = 3L, name = "Shopping")
        catOther = CategoryEntity(id = 4L, name = "Other", isSystemFallback = true)
        catSalary = CategoryEntity(id = 5L, name = "Salary", isIncomeCategory = true)
        catOtherIncome = CategoryEntity(id = 6L, name = "Other income", isIncomeCategory = true, isSystemFallback = true)
        db.categoriesList.addAll(listOf(catFood, catTransport, catShopping, catOther, catSalary, catOtherIncome))
    }

    // =========================================================================
    // 1. EmailNotificationParser Tests
    // =========================================================================

    @Test
    fun emailParser_parsesHdfcIciciSliceKotakSbiAndGenericFormats() {
        val t0 = 1_700_100_000_000L

        // HDFC InstaAlerts UPI email
        val hdfcUpi = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn. Check details!",
                bigText = "Dear Customer, Rs. 150.00 has been debited from account **9642 to VPA chaipoint@okhdfcbank CHAI POINT on 05-12-26. Your UPI transaction reference number is 633912345678.",
                subText = "kartik.deshpande@gmail.com"
            ),
            accounts = db.accountsList
        ) as EmailParseOutcome.Parsed
        assertEquals(NotificationSourceChannel.EMAIL_NOTIFICATION, hdfcUpi.signal.channel)
        assertEquals(150_00L, hdfcUpi.signal.amountPaise)
        assertEquals(TransactionType.EXPENSE, hdfcUpi.signal.transactionType)
        assertEquals("9642", hdfcUpi.signal.accountLast4)
        assertEquals(hdfcCard9642.id, hdfcUpi.signal.resolvedAccountId)
        assertEquals("Chai Point", hdfcUpi.signal.merchantName)
        assertEquals("chaipoint@okhdfcbank", hdfcUpi.signal.vpa)
        assertEquals("633912345678", hdfcUpi.signal.upiReference)
        assertFalse(hdfcUpi.signal.isGenericMerchant)

        // HDFC Credit Card ending 4831
        val hdfcCc = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0,
                title = "HDFC Bank InstaAlerts",
                text = "Alert : Update on your HDFC Bank Credit Card",
                bigText = "Dear Customer, Thank you for using your HDFC Bank Card ending 4831 for Rs 1,299.00 at AMAZON PAY INDIA on 05-12-2026.",
                subText = "user@gmail.com"
            ),
            accounts = db.accountsList
        ) as EmailParseOutcome.Parsed
        assertEquals(1_299_00L, hdfcCc.signal.amountPaise)
        assertEquals(hdfcSavings4831.id, hdfcCc.signal.resolvedAccountId)
        assertEquals("Amazon Pay India", hdfcCc.signal.merchantName)

        // ICICI Bank Info: UPI/<ref>/<merchant>
        val iciciDebit = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.microsoft.office.outlook",
                postedAt = t0,
                title = "ICICI Bank",
                text = "Transaction alert for your ICICI Bank Account",
                bigText = "Dear Customer, Your ICICI Bank Account XX4321 has been debited with INR 350.00 on 05-Dec-26. Info: UPI/633955667788/SWIGGY. Available Balance is INR 45,000.00."
            ),
            accounts = db.accountsList
        ) as EmailParseOutcome.Parsed
        assertEquals(350_00L, iciciDebit.signal.amountPaise)
        assertEquals(icici4321.id, iciciDebit.signal.resolvedAccountId)
        assertEquals("Swiggy", iciciDebit.signal.merchantName)
        assertEquals("633955667788", iciciDebit.signal.upiReference)

        // ICICI Credit Card "used for a transaction"
        val iciciCard = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0,
                title = "ICICI Bank Credit Card",
                text = "Transaction alert on ICICI Bank Credit Card",
                bigText = "Dear Customer, Your ICICI Bank Credit Card XX4321 has been used for a transaction of INR 1,450.00 on Dec 05, 2026 at UBER INDIA."
            ),
            accounts = db.accountsList
        ) as EmailParseOutcome.Parsed
        assertEquals(1_450_00L, iciciCard.signal.amountPaise)
        assertEquals(TransactionType.EXPENSE, iciciCard.signal.transactionType)
        assertEquals("Uber India", iciciCard.signal.merchantName)

        // Slice SFB debit & credit
        val sliceDebit = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0,
                title = "slice",
                text = "Payment of ₹120.00 successful",
                bigText = "Hi Kartik, ₹120.00 has been debited from your slice SFB A/c XX7164 towards BLINKIT on 05 Dec 2026. UPI Ref: 633988776655."
            ),
            accounts = db.accountsList
        ) as EmailParseOutcome.Parsed
        assertEquals(120_00L, sliceDebit.signal.amountPaise)
        assertEquals(slice7164.id, sliceDebit.signal.resolvedAccountId)
        assertEquals("Blinkit", sliceDebit.signal.merchantName)
        assertEquals("633988776655", sliceDebit.signal.upiReference)

        val sliceCredit = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "ch.protonmail.android",
                postedAt = t0,
                title = "slice small finance bank",
                text = "You received ₹500.00",
                bigText = "You've received ₹500.00 in your slice SFB account XX7164 from AMIT SHARMA (amit@slc). RRN: 633911223344."
            ),
            accounts = db.accountsList
        ) as EmailParseOutcome.Parsed
        assertEquals(500_00L, sliceCredit.signal.amountPaise)
        assertEquals(TransactionType.INCOME, sliceCredit.signal.transactionType)
        assertEquals("Amit Sharma", sliceCredit.signal.merchantName)
        assertEquals("amit@slc", sliceCredit.signal.vpa)

        // Kotak Bank X1017
        val kotakDebit = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "net.thunderbird.android",
                postedAt = t0,
                title = "Kotak Mahindra Bank",
                text = "Debit Alert: Kotak Bank A/c X1017",
                bigText = "Dear Customer, Rs. 850.00 has been debited from your Kotak Bank A/c X1017 via UPI to VPA zepto@ybl on 05-12-2026. UPI Ref No 633944556677."
            ),
            accounts = db.accountsList
        ) as EmailParseOutcome.Parsed
        assertEquals(850_00L, kotakDebit.signal.amountPaise)
        assertEquals(kotak1017.id, kotakDebit.signal.resolvedAccountId)
        assertEquals("Zepto", kotakDebit.signal.merchantName)
        assertEquals("zepto@ybl", kotakDebit.signal.vpa)
        assertEquals("633944556677", kotakDebit.signal.upiReference)

        // SBI A/c X5678
        val sbiDebit = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.samsung.android.email.provider",
                postedAt = t0,
                title = "State Bank of India",
                text = "SBI UPI Transaction Alert",
                bigText = "Dear Customer, Your A/c X5678 is debited by Rs 640.00 on 05Dec26 transfer to BIGBASKET Ref No 633977889900."
            ),
            accounts = db.accountsList
        ) as EmailParseOutcome.Parsed
        assertEquals(640_00L, sbiDebit.signal.amountPaise)
        assertEquals(sbi5678.id, sbiDebit.signal.resolvedAccountId)
        assertEquals("Bigbasket", sbiDebit.signal.merchantName)
        assertEquals("633977889900", sbiDebit.signal.upiReference)
    }

    @Test
    fun emailParser_stripsSubTextIgnoresGroupSummaryAndRejectsNoise() = runBlocking {
        val t0 = 1_700_110_000_000L

        // 1. EXTRA_SUB_TEXT (user's own email) is stripped and never parsed as VPA or merchant
        val parsed = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn. Check details!",
                bigText = "Dear kartik.personal@gmail.com, Rs. 45.00 has been debited from account **9642 on 05-12-26. Ref 633900001111.",
                subText = "kartik.personal@gmail.com"
            ),
            accounts = db.accountsList
        ) as EmailParseOutcome.Parsed
        assertNull("User's email in EXTRA_SUB_TEXT must never become VPA", parsed.signal.vpa)
        assertFalse(parsed.signal.merchantName.contains("kartik", ignoreCase = true))
        assertTrue(parsed.signal.isGenericMerchant)

        // 2. Notification.FLAG_GROUP_SUMMARY from Gmail is ignored in parser and coordinator
        val summaryIgnored = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0,
                title = "HDFC Bank InstaAlerts",
                text = "2 new messages",
                bigText = "Rs. 500.00 debited from account **9642 to Swiggy",
                isGroupSummary = true
            ),
            accounts = db.accountsList
        )
        assertTrue(summaryIgnored is EmailParseOutcome.Ignored)

        val coordSummary = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "com.google.android.gm",
            postedAt = t0,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = true,
            payload = ExtractedNotificationPayload(
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 500.00 debited from account **9642 to Swiggy",
                hasExplicitBigText = true
            )
        )
        assertTrue(coordSummary is ListenerProcessOutcome.Skipped)
        assertEquals(ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY, (coordSummary as ListenerProcessOutcome.Skipped).outcomeReason)
        assertTrue(db.pendingTransactionsList.isEmpty())

        // 3. Stage 1 noise gate: OTP, statements, bill-ready summaries, promos, KYC/login, failed txns
        val noiseSamples = listOf(
            "OTP Alert" to "482910 is your OTP for Rs. 2,500.00 at Flipkart.",
            "Monthly e-Statement" to "Your HDFC Bank monthly statement for Nov 2026 is ready. Opening balance Rs. 50,000.00.",
            "Credit Card Bill Ready" to "Your HDFC Credit Card bill is ready. Total Amount Due: Rs. 15,240.00. Minimum Amount Due: Rs. 762.00.",
            "Cashback Promo" to "Pre-approved instant loan up to Rs. 5,00,000! Claim your reward now.",
            "KYC Login Alert" to "Re-KYC pending for your ICICI account. New login detected for Rs. 0.",
            "Declined Transaction" to "Transaction of Rs. 999.00 on HDFC Card **9642 declined due to insufficient balance."
        )
        for ((subject, body) in noiseSamples) {
            val outcome = EmailNotificationParser.parse(
                CapturedNotificationInput(
                    sourcePackage = "com.google.android.gm",
                    postedAt = t0,
                    title = "HDFC Bank InstaAlerts",
                    text = subject,
                    bigText = body
                ),
                accounts = db.accountsList
            )
            assertTrue("Expected noise email '$subject' to be ignored but got $outcome", outcome is EmailParseOutcome.Ignored)
        }

        // 4. Missing EXTRA_BIG_TEXT preview on subject-only bank email -> skipped cleanly + sets local flag
        val missingPreviewRes = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn. Check details!",
                bigText = "",
                subText = "user@gmail.com",
                hasExplicitBigText = false
            )
        )
        assertTrue(missingPreviewRes is CaptureResult.Ignored)
        assertTrue("Missing preview flag must be persisted", missingPreviewTriggered)
        assertTrue("Broken draft must not be inserted", db.pendingTransactionsList.isEmpty())
    }

    // =========================================================================
    // 2. DraftFusionEngine & NotificationDraftRepository Integration Tests
    // =========================================================================

    @Test
    fun fusion_soloSubLimitEmailCreatesCompletePendingDraft() = runBlocking {
        val t0 = 1_700_200_000_000L
        val res = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn. Check details!",
                bigText = "Dear Customer, Rs. 20.00 has been debited from account **9642 to VPA chaipoint@okhdfcbank CHAI POINT on 05-12-26. Your UPI transaction reference number is 633900112233.",
                subText = "user@gmail.com"
            )
        )
        assertTrue(res is CaptureResult.Created)
        val draft = (res as CaptureResult.Created).draft
        assertEquals(PendingTransactionStatus.PENDING, draft.status)
        assertEquals(20_00L, draft.amountPaise)
        assertEquals(TransactionType.EXPENSE, draft.type)
        assertEquals("Chai Point", draft.merchantName)
        assertEquals(hdfcCard9642.id, draft.matchedAccountId)
        assertEquals("633900112233", draft.upiReference)
        assertEquals("EMAIL_NOTIFICATION", draft.sourceChannels)
        assertEquals(1, draft.sourceCount)
        assertEquals("Email", AllowlistedApps.sourceProvenanceLabel(draft.sourceChannels, draft.sourcePackage, draft.secondarySourcePackage))
    }

    @Test
    fun fusion_upiPushPlusDelayedEmailAndThreeWaySmsFusionEnrichSingleDraft() = runBlocking {
        val t0 = 1_700_210_000_000L

        // 1. Real-time UPI push: clean merchant "Chai Point", no account, no RRN
        val upiPush = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t0,
                title = "Google Pay",
                text = "Paid ₹150.00 to Chai Point"
            )
        ) as CaptureResult.Created
        assertNull(upiPush.draft.matchedAccountId)
        assertNull(upiPush.draft.upiReference)
        assertEquals("BANK_UPI_APP", upiPush.draft.sourceChannels)

        // 2. Delayed Email arrives 45s later with A/c **9642 and RRN 633912345678
        val delayedEmail = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0 + 45_000L,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn. Check details!",
                bigText = "Dear Customer, Rs. 150.00 has been debited from account **9642 to VPA chaipoint@okhdfcbank on 05-12-26. Your UPI transaction reference number is 633912345678.",
                subText = "kartik@gmail.com"
            )
        ) as CaptureResult.Merged
        assertTrue(delayedEmail.shouldUpdateNotification)
        assertEquals(1, db.pendingTransactionsList.size)
        val fused2 = delayedEmail.draft
        assertEquals("Chai Point", fused2.merchantName) // clean name preserved over raw VPA
        assertEquals(hdfcCard9642.id, fused2.matchedAccountId)
        assertEquals("633912345678", fused2.upiReference)
        assertEquals("633912345678", fused2.utrOrRef)
        assertEquals(t0, fused2.postedAt) // earliest timestamp preserved
        assertEquals("BANK_UPI_APP,EMAIL_NOTIFICATION", fused2.sourceChannels)
        assertEquals(2, fused2.sourceCount)
        assertEquals("App + Email", AllowlistedApps.sourceProvenanceLabel(fused2.sourceChannels, fused2.sourcePackage, fused2.secondarySourcePackage))

        // 3. Delayed SMS arrives 60s later -> 3-way fusion
        val delayedSms = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = t0 + 60_000L,
                title = "AD-HDFCBK",
                text = "Amt Sent Rs.150.00 From HDFC Bank Card **9642 To CHAI POINT On 05/12/26 Ref 633912345678"
            )
        ) as CaptureResult.Merged
        assertEquals(1, db.pendingTransactionsList.size)
        val fused3 = delayedSms.draft
        assertEquals("BANK_UPI_APP,EMAIL_NOTIFICATION,SMS_NOTIFICATION", fused3.sourceChannels)
        assertEquals(3, fused3.sourceCount)
        assertEquals("App + SMS + Email", AllowlistedApps.sourceProvenanceLabel(fused3.sourceChannels, fused3.sourcePackage, fused3.secondarySourcePackage))
    }

    @Test
    fun fusion_lateEmailDoesNotResurrectApprovedOrDismissedDraft() = runBlocking {
        val t0 = 1_700_220_000_000L

        // Case A: Approved UPI draft + late email 3 minutes later
        val approvedDraft = (repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.phonepe.app",
                postedAt = t0,
                title = "PhonePe",
                text = "Paid ₹220.00 to Swiggy via UPI. Ref: 644455566677"
            )
        ) as CaptureResult.Created).draft
        assertTrue(repository.approveDraft(approvedDraft.id, fallbackDefaultAccountId = hdfcSavings4831.id) is ApproveResult.Approved)

        val lateEmailAfterApprove = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0 + 180_000L,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn. Check details!",
                bigText = "Rs. 220.00 has been debited from account **4831 to VPA swiggy@icici SWIGGY on 05-12-26. Ref 644455566677."
            )
        )
        assertTrue(lateEmailAfterApprove is CaptureResult.Merged)
        assertFalse((lateEmailAfterApprove as CaptureResult.Merged).shouldUpdateNotification)
        assertEquals(PendingTransactionStatus.APPROVED, lateEmailAfterApprove.draft.status)
        assertEquals("BANK_UPI_APP,EMAIL_NOTIFICATION", lateEmailAfterApprove.draft.sourceChannels)
        assertEquals(1, db.pendingTransactionsList.count { it.status == PendingTransactionStatus.APPROVED })
        assertEquals(0, db.pendingTransactionsList.count { it.status == PendingTransactionStatus.PENDING })

        // Case B: Dismissed UPI draft + late email 3 minutes later -> stays DISMISSED, rawText stays empty
        val t1 = t0 + 3_600_000L
        val dismissedDraft = (repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t1,
                title = "Google Pay",
                text = "Paid ₹99.00 to Zomato via UPI. Ref: 655566677788"
            )
        ) as CaptureResult.Created).draft
        assertTrue(repository.dismissDraft(dismissedDraft.id))

        val lateEmailAfterDismiss = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t1 + 120_000L,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 99.00 has been debited from account **4831 to VPA zomato@hdfcbank ZOMATO. Ref 655566677788."
            )
        )
        assertTrue(lateEmailAfterDismiss is CaptureResult.Merged)
        assertFalse((lateEmailAfterDismiss as CaptureResult.Merged).shouldUpdateNotification)
        assertEquals(PendingTransactionStatus.DISMISSED, lateEmailAfterDismiss.draft.status)
        assertEquals("", lateEmailAfterDismiss.draft.rawText)
        assertEquals("BANK_UPI_APP,EMAIL_NOTIFICATION", lateEmailAfterDismiss.draft.sourceChannels)
        assertEquals(0, db.pendingTransactionsList.count { it.status == PendingTransactionStatus.PENDING })
    }

    @Test
    fun fusion_backToBackIdenticalAmountsWithDistinctMerchantsOrRrnsNeverFalseMerge() = runBlocking {
        val t0 = 1_700_230_000_000L

        // 1. Different merchants (Chai Point vs Uber) outside +/- 2 min cross-app dedup window
        val first = repository.ingestNotification(
            CapturedNotificationInput("com.google.android.apps.nbu.paisa.user", t0, "Google Pay", "Paid ₹20.00 to Chai Point")
        )
        val second = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0 + 3 * 60_000L,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 20.00 has been debited from account **9642 to VPA uber@axisbank UBER on 05-12-26."
            )
        )
        assertTrue(first is CaptureResult.Created)
        assertTrue(second is CaptureResult.Created)
        assertEquals(2, db.pendingTransactionsList.size)

        // 2. Different 12-digit RRNs even with same merchant
        val t1 = t0 + 3_600_000L
        val rrn1 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t1,
                title = "Google Pay",
                text = "Paid ₹20.00 to Chai Point via UPI. Ref: 611111111111"
            )
        )
        val rrn2 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t1 + 40_000L,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 20.00 debited from account **9642 to VPA chaipoint@okhdfcbank CHAI POINT. UPI Ref 622222222222."
            )
        )
        assertTrue(rrn1 is CaptureResult.Created)
        assertTrue(rrn2 is CaptureResult.Created)
        assertEquals(4, db.pendingTransactionsList.size)

        // 3. Conflicting non-null account IDs (Slice 7164 vs HDFC 9642) never false merge
        val t2 = t1 + 3_600_000L
        val sliceChai = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = t2,
                title = "Slice",
                text = "Paid ₹20.00 to Chai Point"
            )
        )
        val hdfcChai = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t2 + 20_000L,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 20.00 debited from account **9642 to VPA chaipoint@okhdfcbank CHAI POINT on 05-12-26."
            )
        )
        assertTrue(sliceChai is CaptureResult.Created)
        assertTrue(hdfcChai is CaptureResult.Created)
        assertEquals(6, db.pendingTransactionsList.size)
    }

    @Test
    fun fusion_userEditedDraftPreservesEditsWhenLateEmailArrives() = runBlocking {
        val t0 = 1_700_240_000_000L
        val created = (repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t0,
                title = "Google Pay",
                text = "Paid ₹310.00 to Chai Point"
            )
        ) as CaptureResult.Created).draft

        val edited = repository.updatePendingDraftEdits(
            draftId = created.id,
            merchantName = "Office Chai Meeting",
            suggestedCategoryId = catShopping.id,
            updateSuggestedCategory = true,
        )
        assertNotNull(edited)
        assertTrue(edited?.isUserEdited == true)

        val lateEmail = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0 + 45_000L,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 310.00 debited from account **9642 to VPA chaipoint@okhdfcbank CHAI POINT. UPI Ref 677788899900."
            )
        ) as CaptureResult.Merged

        val result = lateEmail.draft
        assertEquals("Office Chai Meeting", result.merchantName)
        assertEquals(catShopping.id, result.suggestedCategoryId)
        assertNull("User-edited draft matchedAccountId should not be overwritten", result.matchedAccountId)
        assertEquals("BANK_UPI_APP,EMAIL_NOTIFICATION", result.sourceChannels)
        assertEquals(2, result.sourceCount)
        assertNotNull(result.lastMergedAtEpochMs)
    }

    @Test
    fun fusion_concurrentIngestionSerializesAndSelfTransferAcrossEmailAndAppPairsCleanly() = runBlocking {
        val t0 = 1_700_250_000_000L

        // Concurrent UPI + SMS + Email arrival -> must fuse into 1 draft cleanly
        val results = coroutineScope {
            listOf(
                async {
                    repository.ingestNotification(
                        CapturedNotificationInput("com.google.android.apps.nbu.paisa.user", t0, "Google Pay", "Paid ₹420.00 to Zomato")
                    )
                },
                async {
                    repository.ingestNotification(
                        CapturedNotificationInput("com.google.android.apps.messaging", t0 + 5_000L, "AD-HDFCBK", "Rs. 420.00 debited from HDFC A/c XX9642 to Zomato. Ref 688811122233")
                    )
                },
                async {
                    repository.ingestNotification(
                        CapturedNotificationInput(
                            sourcePackage = "com.google.android.gm",
                            postedAt = t0 + 30_000L,
                            title = "HDFC Bank InstaAlerts",
                            text = "You have done a UPI txn",
                            bigText = "Rs. 420.00 debited from account **9642 to VPA zomato@hdfcbank ZOMATO. UPI Ref 688811122233."
                        )
                    )
                }
            ).awaitAll()
        }
        assertEquals(1, db.pendingTransactionsList.size)
        val fused = db.pendingTransactionsList.single()
        assertEquals(3, fused.sourceCount)
        assertEquals("BANK_UPI_APP,EMAIL_NOTIFICATION,SMS_NOTIFICATION", fused.sourceChannels)
        assertTrue(results.any { it is CaptureResult.Created })

        // Self-transfer across Email (debit from HDFC 4831) + Slice push (credit to Slice 7164)
        val t1 = t0 + 7_200_000L
        repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t1,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 2,500.00 has been debited from account **4831 to VPA kartik@slc KARTIK KIRAN DESHPANDE on 05-12-26. Ref 699900011122."
            )
        )
        val paired = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = t1 + 15_000L,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹2,500 from KARTIK KIRAN DESHPANDE in your slice bank a/c xx7164. Ref 699900011122"
            )
        )
        assertTrue(paired is CaptureResult.Merged)
        val transferDraft = (paired as CaptureResult.Merged).draft
        assertEquals(TransactionType.TRANSFER, transferDraft.type)
        assertEquals(hdfcSavings4831.id, transferDraft.matchedAccountId)
        assertEquals(slice7164.id, transferDraft.destinationAccountId)
        assertEquals("BANK_UPI_APP,EMAIL_NOTIFICATION", transferDraft.sourceChannels)
        assertEquals(2, db.pendingTransactionsList.size)
    }

    @Test
    fun fusion_emailToggleDisabledAndMutedRuleSuppressEmailAlerts() = runBlocking {
        val t0 = 1_700_260_000_000L
        val skippedToggle = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "com.google.android.gm",
            postedAt = t0,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = false,
            payload = ExtractedNotificationPayload(
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 100.00 debited from account **9642 to Swiggy.",
                hasExplicitBigText = true
            ),
            isEmailNotificationsEnabled = false
        )
        assertTrue(skippedToggle is ListenerProcessOutcome.Skipped)
        assertEquals(ListenerOutcomeReasons.SKIPPED_APP_DISABLED, (skippedToggle as ListenerProcessOutcome.Skipped).outcomeReason)

        // Muted rule on email sender/merchant suppresses email alert
        db.mutedRulesList.add(
            MutedSenderRuleEntity(id = 1L, sourcePackage = "com.google.android.gm", keyword = "Dream11", displayLabel = "Dream11 · Gmail")
        )
        val mutedEmail = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = t0 + 10_000L,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 50.00 debited from account **9642 to Dream11 on 05-12-26."
            )
        )
        assertTrue(mutedEmail is CaptureResult.Ignored)
        assertEquals(RejectionReason.MUTED_BY_USER_RULE, (mutedEmail as CaptureResult.Ignored).reason)
    }

    // =========================================================================
    // 2b. Simultaneous Cross-App Deduplication & Atomic Serialization Tests
    // =========================================================================

    @Test
    fun crossApp_simultaneousNotificationsSerializeMergeMetadataAndReuseSingleNotificationId() = runBlocking {
        val t0 = 1_700_270_000_000L
        data class PostedNotif(
            val draftId: Long,
            val notificationId: Int,
            val isMergedUpdate: Boolean,
            val merchantName: String,
            val accountId: Long?,
            val categoryId: Long?,
            val utr: String?,
        )

        val posted = Collections.synchronizedList(mutableListOf<PostedNotif>())
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)

        // Two simultaneous notifications at the exact same timestamp from different packages:
        // 1) HDFC Bank app: has A/c **4831, truncated merchant "Swiggy...", no UTR, no category (unless matched)
        //    Wait: use an asymmetric pair where Bank app has truncated name "Rahul K..." + A/c **4831 + no UTR + no category,
        //    and UPI app has full name + masked handle "Rahul Kumar (rahul@okaxis)", no account, UTR, or vice-versa.
        val outcomes = coroutineScope {
            val bankAlert = async(Dispatchers.Default) {
                NotificationListenerCoordinator.process(
                    repository = repository,
                    packageName = "com.hdfcbank.android.now",
                    postedAt = t0,
                    isMasterEnabled = true,
                    isPackageEnabled = true,
                    isOngoing = false,
                    isGroupSummary = false,
                    payload = ExtractedNotificationPayload(
                        title = "HDFC Bank",
                        text = "Rs. 349.50 debited from A/c **4831 to RAHUL K... on 06-12-26"
                    ),
                    notificationKey = "0|hdfc|1001",
                    onCaptured = { result ->
                        val active = inFlight.incrementAndGet()
                        maxInFlight.updateAndGet { prev -> maxOf(prev, active) }
                        try {
                            delay(25)
                            NotificationListenerCoordinator.dispatchDraftNotification(result) { draft, notifId, isMerged ->
                                posted.add(
                                    PostedNotif(
                                        draftId = draft.id,
                                        notificationId = notifId,
                                        isMergedUpdate = isMerged,
                                        merchantName = draft.merchantName,
                                        accountId = draft.matchedAccountId,
                                        categoryId = draft.suggestedCategoryId,
                                        utr = draft.utrOrRef,
                                    )
                                )
                            }
                        } finally {
                            inFlight.decrementAndGet()
                        }
                    }
                )
            }
            val upiAlert = async(Dispatchers.Default) {
                NotificationListenerCoordinator.process(
                    repository = repository,
                    packageName = "com.google.android.apps.nbu.paisa.user",
                    postedAt = t0,
                    isMasterEnabled = true,
                    isPackageEnabled = true,
                    isOngoing = false,
                    isGroupSummary = false,
                    payload = ExtractedNotificationPayload(
                        title = "Google Pay",
                        text = "Paid ₹349.50 to Rahul Kumar (rahul@okaxis) via UPI. Ref: 634011223344"
                    ),
                    notificationKey = "0|gpay|2001",
                    onCaptured = { result ->
                        val active = inFlight.incrementAndGet()
                        maxInFlight.updateAndGet { prev -> maxOf(prev, active) }
                        try {
                            delay(25)
                            NotificationListenerCoordinator.dispatchDraftNotification(result) { draft, notifId, isMerged ->
                                posted.add(
                                    PostedNotif(
                                        draftId = draft.id,
                                        notificationId = notifId,
                                        isMergedUpdate = isMerged,
                                        merchantName = draft.merchantName,
                                        accountId = draft.matchedAccountId,
                                        categoryId = draft.suggestedCategoryId,
                                        utr = draft.utrOrRef,
                                    )
                                )
                            }
                        } finally {
                            inFlight.decrementAndGet()
                        }
                    }
                )
            }
            listOf(bankAlert, upiAlert).awaitAll()
        }

        // Strict serialization: notify never overlapped across coroutines
        assertEquals(1, maxInFlight.get())
        assertEquals(1, db.pendingTransactionsList.size)
        val mergedDraft = db.pendingTransactionsList.single()
        assertEquals(349_50L, mergedDraft.amountPaise)
        assertEquals(TransactionType.EXPENSE, mergedDraft.type)
        assertEquals("Rahul Kumar", mergedDraft.merchantName)
        assertEquals(hdfcSavings4831.id, mergedDraft.matchedAccountId)
        assertEquals("634011223344", mergedDraft.utrOrRef)
        assertEquals(2, mergedDraft.sourceCount)
        assertTrue(outcomes.any { it is ListenerProcessOutcome.Handled && it.captureResult is CaptureResult.Created })
        assertTrue(outcomes.any { it is ListenerProcessOutcome.Handled && it.captureResult is CaptureResult.Merged })

        // Notification posted twice in-place on the SAME stable notification ID derived from draft.id.toInt()
        assertEquals(2, posted.size)
        assertEquals(listOf(DraftNotificationHelper.notificationIdForDraft(mergedDraft.id)), posted.map { it.notificationId }.distinct())
        assertEquals(DraftNotificationHelper.notificationIdForDraft(mergedDraft.id), posted[0].notificationId)
        assertFalse(posted[0].isMergedUpdate)
        assertTrue(posted[1].isMergedUpdate)
        assertEquals("Rahul Kumar", posted[1].merchantName)
        assertEquals(hdfcSavings4831.id, posted[1].accountId)
        assertEquals("634011223344", posted[1].utr)
    }

    @Test
    fun crossApp_simultaneousNotificationsWithAsymmetricCategoryAndFormattedMerchantMergeCleanly() = runBlocking {
        val t0 = 1_700_275_000_000L
        val postedNotifIds = Collections.synchronizedList(mutableListOf<Int>())

        // Bank app: different/truncated merchant name ("BUNDL TECH"), has accountId XX9642, no UTR, no category
        // UPI app: clean merchant ("Swiggy"), resolves Food category, has UTR, no accountId
        val results = coroutineScope {
            listOf(
                async(Dispatchers.Default) {
                    NotificationListenerCoordinator.process(
                        repository = repository,
                        packageName = "com.hdfcbank.android.now",
                        postedAt = t0,
                        isMasterEnabled = true,
                        isPackageEnabled = true,
                        isOngoing = false,
                        isGroupSummary = false,
                        payload = ExtractedNotificationPayload(
                            title = "HDFC Bank",
                            text = "Rs. 499.00 debited from A/c **9642 to BUNDL TECH on 06-12-26"
                        ),
                        notificationKey = "0|hdfc|3001",
                        onCaptured = { res ->
                            NotificationListenerCoordinator.dispatchDraftNotification(res) { _, id, _ ->
                                postedNotifIds.add(id)
                            }
                        }
                    )
                },
                async(Dispatchers.Default) {
                    NotificationListenerCoordinator.process(
                        repository = repository,
                        packageName = "com.phonepe.app",
                        postedAt = t0 + 10L,
                        isMasterEnabled = true,
                        isPackageEnabled = true,
                        isOngoing = false,
                        isGroupSummary = false,
                        payload = ExtractedNotificationPayload(
                            title = "PhonePe",
                            text = "Paid ₹499.00 to Swiggy via UPI. Ref: 634099887766"
                        ),
                        notificationKey = "0|phonepe|3002",
                        onCaptured = { res ->
                            NotificationListenerCoordinator.dispatchDraftNotification(res) { _, id, _ ->
                                postedNotifIds.add(id)
                            }
                        }
                    )
                }
            ).awaitAll()
        }

        assertEquals(2, results.size)
        assertEquals(1, db.pendingTransactionsList.size)
        val merged = db.pendingTransactionsList.single()
        assertEquals(hdfcCard9642.id, merged.matchedAccountId)
        assertEquals("634099887766", merged.utrOrRef)
        assertEquals(catFood.id, merged.suggestedCategoryId)
        assertEquals(1, postedNotifIds.distinct().size)
        assertEquals(DraftNotificationHelper.notificationIdForDraft(merged.id), postedNotifIds.singleOrNull() ?: postedNotifIds.first())
        assertEquals(2, postedNotifIds.size)

        // Verify already-resolved accountId, UTR, and categoryId are NOT overwritten on subsequent merge
        val t1 = t0 + 3_600_000L
        val firstWithResolved = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.phonepe.app",
                postedAt = t1,
                title = "PhonePe",
                text = "Paid ₹225.00 to Swiggy via UPI. Ref: 634055443322",
                notificationKey = "0|phonepe|4001"
            )
        ) as CaptureResult.Created
        assertEquals(catFood.id, firstWithResolved.draft.suggestedCategoryId)
        assertEquals("634055443322", firstWithResolved.draft.utrOrRef)

        val secondWithMissingCategory = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.hdfcbank.android.now",
                postedAt = t1 + 500L,
                title = "HDFC Bank",
                text = "Rs. 225.00 debited from A/c **4831 to AMAZON PAY INDIA on 06-12-26",
                notificationKey = "0|hdfc|4002"
            )
        ) as CaptureResult.Merged
        assertEquals(catFood.id, secondWithMissingCategory.draft.suggestedCategoryId)
        assertEquals("634055443322", secondWithMissingCategory.draft.utrOrRef)
        assertEquals(hdfcSavings4831.id, secondWithMissingCategory.draft.matchedAccountId)
    }

    @Test
    fun crossApp_rapidTransactionsWithDifferentNonNullUtrsAreNotMerged() = runBlocking {
        val t0 = 1_700_280_000_000L

        val first = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t0,
                title = "Google Pay",
                text = "Paid ₹150.00 to Chai Point via UPI. Ref: 611111111111",
                notificationKey = "0|gpay|5001"
            )
        )
        val secondDifferentPkg = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.hdfcbank.android.now",
                postedAt = t0 + 500L,
                title = "HDFC Bank",
                text = "Rs. 150.00 debited from A/c **4831 to Chai Point. UPI Ref 622222222222",
                notificationKey = "0|hdfc|5002"
            )
        )
        assertTrue(first is CaptureResult.Created)
        assertTrue(secondDifferentPkg is CaptureResult.Created)
        assertEquals(2, db.pendingTransactionsList.size)
        val ids = db.pendingTransactionsList.map { DraftNotificationHelper.notificationIdForDraft(it.id) }.toSet()
        assertEquals(2, ids.size)
    }

    @Test
    fun crossApp_samePackageDifferentKeysNeverMergeUnlessUtrsMatch() = runBlocking {
        val t0 = 1_700_290_000_000L

        // Same sourcePackage + identical body/amount 2s apart with DIFFERENT notification keys and no UTR -> MUST NOT merge
        val gpay1 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t0,
                title = "Google Pay",
                text = "Paid ₹40.00 to Chai Point",
                notificationKey = "0|gpay|key1"
            )
        )
        val gpay2 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t0 + 2_000L,
                title = "Google Pay",
                text = "Paid ₹40.00 to Chai Point",
                notificationKey = "0|gpay|key2"
            )
        )
        assertTrue(gpay1 is CaptureResult.Created)
        assertTrue(gpay2 is CaptureResult.Created)
        assertEquals(2, db.pendingTransactionsList.size)

        // Same sourcePackage + DIFFERENT notification keys WITH matching UTR -> MUST merge/dedup
        val t1 = t0 + 3_600_000L
        val gpayUtr1 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t1,
                title = "Google Pay",
                text = "Paid ₹85.00 to Chai Point via UPI. Ref: 655500001111",
                notificationKey = "0|gpay|key3"
            )
        )
        val gpayUtr2 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t1 + 3_000L,
                title = "Google Pay",
                text = "Paid ₹85.00 to Chai Point. UPI Ref 655500001111",
                notificationKey = "0|gpay|key4"
            )
        )
        assertTrue(gpayUtr1 is CaptureResult.Created)
        assertTrue(gpayUtr2 is CaptureResult.Merged)
        assertEquals(3, db.pendingTransactionsList.size)
    }

    @Test
    fun crossApp_approvedDraftAndFinalizedTransactionPreventDuplicateSecondaryDraft() = runBlocking {
        val t0 = 1_700_300_000_000L

        // Part A: Approved BANK_UPI_APP draft + delayed secondary alert from a different BANK_UPI_APP without UTR -> no new draft, no notification
        val created = (repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = t0,
                title = "Google Pay",
                text = "Paid ₹275.00 to Chai Point",
                notificationKey = "0|gpay|7001"
            )
        ) as CaptureResult.Created).draft
        assertTrue(repository.approveDraft(created.id, fallbackDefaultAccountId = hdfcSavings4831.id) is ApproveResult.Approved)

        val delayedBankApp = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.hdfcbank.android.now",
                postedAt = t0 + 20_000L,
                title = "HDFC Bank",
                text = "Rs. 275.00 debited from A/c **4831 to CHAI PT*BLR on 06-12-26",
                notificationKey = "0|hdfc|7002"
            )
        )
        assertTrue(delayedBankApp is CaptureResult.Merged)
        assertFalse((delayedBankApp as CaptureResult.Merged).shouldUpdateNotification)
        assertEquals(PendingTransactionStatus.APPROVED, delayedBankApp.draft.status)
        assertEquals(1, db.pendingTransactionsList.size)

        // Part B: Same-day same-amount alert for a DIFFERENT merchant is NOT dropped as ALREADY_FINALIZED,
        // while a finalized transaction with a matching merchant/description token suppresses the duplicate alert.
        val t1 = t0 + 7_200_000L
        val epochDay = Instant.ofEpochMilli(t1).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        financeRepository.addTransaction(
            TransactionEntity(
                dateEpochDay = epochDay,
                description = "Manual Coffee",
                amountPaise = 610_00L,
                categoryId = catFood.id,
                accountId = hdfcSavings4831.id,
                type = TransactionType.EXPENSE
            )
        )

        val differentMerchantSameAmount = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.hdfcbank.android.now",
                postedAt = t1 + 10_000L,
                title = "HDFC Bank",
                text = "Rs. 610.00 debited from A/c **4831 to BLUE TOKAI",
                notificationKey = "0|hdfc|7003"
            )
        )
        assertTrue(differentMerchantSameAmount is CaptureResult.Created)
        assertEquals(2, db.pendingTransactionsList.size)

        financeRepository.addTransaction(
            TransactionEntity(
                dateEpochDay = epochDay,
                description = "Swiggy Instamart",
                amountPaise = 845_00L,
                categoryId = catFood.id,
                accountId = hdfcSavings4831.id,
                type = TransactionType.EXPENSE
            )
        )
        val matchingMerchantAlert = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.hdfcbank.android.now",
                postedAt = t1 + 20_000L,
                title = "HDFC Bank",
                text = "Rs. 845.00 debited from A/c **4831 to SWIGGY",
                notificationKey = "0|hdfc|7004"
            )
        )
        assertTrue(matchingMerchantAlert is CaptureResult.Ignored)
        assertEquals(RejectionReason.ALREADY_FINALIZED, (matchingMerchantAlert as CaptureResult.Ignored).reason)
        assertEquals(2, db.pendingTransactionsList.size)
    }

    // =========================================================================
    // 3. Room v22 -> v23 Migration & Backup Compatibility Tests
    // =========================================================================

    @Test
    fun roomMigration22To23_andBackupRoundTripAndLegacyRestore() = runBlocking {
        val dbSource = listOf(
            File("src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt"),
            File("app/src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt")
        ).first { it.exists() }.readText()
        val declaredVersion = Regex("""version\s*=\s*(\d+)""").find(dbSource)?.groupValues?.get(1)?.toIntOrNull()
        assertTrue("SpendTrackDatabase must declare version >= 25", declaredVersion != null && declaredVersion >= 25)

        val entityFields = PendingTransactionEntity::class.java.declaredFields.map { it.name }.toSet()
        assertTrue(entityFields.contains("upiReference"))
        assertTrue(entityFields.contains("sourceChannels"))
        assertTrue(entityFields.contains("sourceCount"))
        assertTrue(entityFields.contains("lastMergedAtEpochMs"))
        assertTrue(entityFields.contains("isUserEdited"))
        assertTrue(entityFields.contains("notificationKey"))

        assertEquals(24, DatabaseProvider.MIGRATION_24_25.startVersion)
        assertEquals(25, DatabaseProvider.MIGRATION_24_25.endVersion)
        val executedSql24To25 = mutableListOf<String>()
        val fakeSqlite24To25 = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql24To25.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase
        DatabaseProvider.MIGRATION_24_25.migrate(fakeSqlite24To25)
        assertTrue(executedSql24To25.any { it.contains("ADD COLUMN `notificationKey` TEXT") })

        assertEquals(22, DatabaseProvider.MIGRATION_22_23.startVersion)
        assertEquals(23, DatabaseProvider.MIGRATION_22_23.endVersion)
        val executedSql = mutableListOf<String>()
        val fakeSqlite = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase
        DatabaseProvider.MIGRATION_22_23.migrate(fakeSqlite)
        assertTrue(executedSql.any { it.contains("ADD COLUMN `upiReference` TEXT") })
        assertTrue(executedSql.any { it.contains("ADD COLUMN `sourceChannels` TEXT NOT NULL DEFAULT ''") })
        assertTrue(executedSql.any { it.contains("ADD COLUMN `sourceCount` INTEGER NOT NULL DEFAULT 1") })
        assertTrue(executedSql.any { it.contains("ADD COLUMN `lastMergedAtEpochMs` INTEGER") })
        assertTrue(executedSql.any { it.contains("ADD COLUMN `isUserEdited` INTEGER NOT NULL DEFAULT 0") })
        assertTrue(executedSql.any { it.contains("index_pending_transactions_upiReference") })

        // BackupRepository round-trip with new fields
        val srcDb = FusionTestDatabase()
        srcDb.accountsList.add(hdfcCard9642)
        srcDb.categoriesList.add(catFood)
        srcDb.pendingTransactions().insert(
            PendingTransactionEntity(
                id = 10L,
                rawTitle = "Google Pay",
                rawText = "Paid ₹150.00 to Chai Point",
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = 1_700_210_000_000L,
                amountPaise = 150_00L,
                type = TransactionType.EXPENSE,
                merchantName = "Chai Point",
                matchedAccountId = hdfcCard9642.id,
                suggestedCategoryId = catFood.id,
                utrOrRef = "633912345678",
                upiReference = "633912345678",
                sourceChannels = "BANK_UPI_APP,EMAIL_NOTIFICATION",
                sourceCount = 2,
                lastMergedAtEpochMs = 1_700_210_045_000L,
                isUserEdited = true,
                secondarySourcePackage = "com.google.android.gm",
                notificationKey = "0|gpay|backup1",
            )
        )

        val exported = BackupRepository(srcDb).export()
        val destDb = FusionTestDatabase()
        BackupRepository(destDb).restore(exported)
        assertEquals(1, destDb.pendingTransactionsList.size)
        val restored = destDb.pendingTransactionsList.single()
        assertEquals("633912345678", restored.upiReference)
        assertEquals("BANK_UPI_APP,EMAIL_NOTIFICATION", restored.sourceChannels)
        assertEquals(2, restored.sourceCount)
        assertEquals(1_700_210_045_000L, restored.lastMergedAtEpochMs)
        assertTrue(restored.isUserEdited)
        assertEquals("0|gpay|backup1", restored.notificationKey)

        // Legacy v22 JSON backup (without new fields) restores cleanly with safe defaults
        val legacyBackupJson = """
        {
          "format": "spendtrack-backup",
          "version": 1,
          "accounts": [{ "id": 1, "name": "HDFC Millennia", "bank": "HDFC", "masked": "9642", "balance": 500000, "card": true }],
          "categories": [{ "id": 1, "name": "Food", "income": false, "fallback": false }],
          "transactions": [],
          "budgets": [],
          "loans": [],
          "owed": [],
          "cardPayments": [],
          "fixedDeposits": [],
          "recurringTransactions": [],
          "recurringOccurrences": [],
          "pendingTransactions": [
            {
              "id": 7,
              "rawTitle": "AD-HDFCBK",
              "rawText": "Rs. 250.00 debited to Swiggy",
              "sourcePackage": "com.google.android.apps.messaging",
              "postedAt": 1700000000000,
              "amount": 25000,
              "type": "EXPENSE",
              "merchantName": "Swiggy",
              "matchedAccountId": 1,
              "suggestedCategoryId": 1,
              "utrOrRef": "612345678901",
              "status": "PENDING",
              "createdAt": 1700000000100
            }
          ]
        }
        """.trimIndent()
        val legacyDestDb = FusionTestDatabase()
        BackupRepository(legacyDestDb).restore(legacyBackupJson)
        assertEquals(1, legacyDestDb.pendingTransactionsList.size)
        val legacyDraft = legacyDestDb.pendingTransactionsList.single()
        assertEquals("Swiggy", legacyDraft.merchantName)
        assertNull(legacyDraft.upiReference)
        assertEquals("", legacyDraft.sourceChannels)
        assertEquals(1, legacyDraft.sourceCount)
        assertNull(legacyDraft.lastMergedAtEpochMs)
        assertFalse(legacyDraft.isUserEdited)
    }

    // =========================================================================
    // In-Memory SpendTrackDatabase for Email & Fusion Tests
    // =========================================================================
    private class FusionTestDatabase : SpendTrackDatabase() {
        private val _peopleDao = InMemoryPersonDao()
        val accountsList = mutableListOf<AccountEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val pendingTransactionsList = mutableListOf<PendingTransactionEntity>()
        val merchantRulesList = mutableListOf<MerchantRuleEntity>()
        val mutedRulesList = mutableListOf<MutedSenderRuleEntity>()
        val listenerEventLogsList = mutableListOf<ListenerEventLogEntity>()

        private val pendingFlow = MutableStateFlow<List<PendingTransactionEntity>>(emptyList())
        private val rulesFlow = MutableStateFlow<List<MerchantRuleEntity>>(emptyList())
        private val mutedFlow = MutableStateFlow<List<MutedSenderRuleEntity>>(emptyList())
        private val listenerEventsFlow = MutableStateFlow<List<ListenerEventLogEntity>>(emptyList())

        private fun syncPending() {
            pendingFlow.value = pendingTransactionsList.sortedWith(
                compareByDescending<PendingTransactionEntity> { it.postedAt }.thenByDescending { it.id }
            )
        }

        private val dummyDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "inTransaction" -> true
                "isOpen" -> true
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
            arrayOf(SupportSQLiteOpenHelper::class.java)
        ) { _, method, _ ->
            if (method.name == "getWritableDatabase" || method.name == "getReadableDatabase") dummyDb
            else null
        } as SupportSQLiteOpenHelper

        override val openHelper: SupportSQLiteOpenHelper = dummyHelper

        init {
            val directExecutor = Executor { it.run() }
            RoomDatabase::class.java.declaredFields.forEach { f ->
                f.isAccessible = true
                when (f.name) {
                    "mAllowMainThreadQueries", "allowMainThreadQueries" -> runCatching { f.set(this, true) }
                    "mOpenHelper", "openHelper" -> runCatching { f.set(this, dummyHelper) }
                    "internalTransactionExecutor", "mTransactionExecutor", "transactionExecutor" -> runCatching { f.set(this, directExecutor) }
                    "internalQueryExecutor", "mQueryExecutor", "queryExecutor" -> runCatching { f.set(this, directExecutor) }
                }
            }
        }

        private val _accountsDao = object : AccountDao {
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

        private val _categoriesDao = object : CategoryDao {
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

        private val _transactionsDao = object : TransactionDao {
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
            override suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity> =
                transactionsList.filter { it.originalExpenseId == originalExpenseId }
            override fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> =
                flowOf(transactionsList.filter { it.dateEpochDay in startEpochDay..endEpochDay })
            override suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> =
                transactionsList.filter { it.dateEpochDay in startEpochDay..endEpochDay }
            override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> = flowOf(transactionsList.take(limit))
            override suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.settlementGroupId == groupId }
            override suspend fun getSharedTransactions(): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && (it.isShared || it.splitDetails.isNotBlank() || it.sharedWith.isNotBlank()) }
            override suspend fun getEpochDaysByIds(ids: List<Long>): List<com.spendtrack.app.data.local.TransactionEpochDay> =
                transactionsList.filter { it.deletedAt == null && it.id in ids }.map { com.spendtrack.app.data.local.TransactionEpochDay(it.id, it.dateEpochDay) }
            override suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean) {}
        }

        private val _pendingDao = object : PendingTransactionDao {
            override fun observeByStatus(status: PendingTransactionStatus): Flow<List<PendingTransactionEntity>> =
                pendingFlow.map { list -> list.filter { it.status == status } }
            override fun observeAll(): Flow<List<PendingTransactionEntity>> = pendingFlow
            override fun observePendingCount(): Flow<Int> =
                pendingFlow.map { list -> list.count { it.status == PendingTransactionStatus.PENDING } }
            override suspend fun getById(id: Long): PendingTransactionEntity? =
                pendingTransactionsList.firstOrNull { it.id == id }
            override suspend fun findByUtr(utrOrRef: String): PendingTransactionEntity? =
                pendingTransactionsList
                    .filter {
                        (it.status == PendingTransactionStatus.PENDING || it.status == PendingTransactionStatus.APPROVED) &&
                            !it.utrOrRef.isNullOrBlank() &&
                            it.utrOrRef.equals(utrOrRef, ignoreCase = true)
                    }
                    .sortedWith(compareBy<PendingTransactionEntity> { if (it.status == PendingTransactionStatus.PENDING) 0 else 1 }.thenByDescending { it.postedAt })
                    .firstOrNull()
            override suspend fun findByReferenceInWindow(
                amountPaise: Long,
                upiReference: String,
                minPostedAt: Long,
                maxPostedAt: Long
            ): List<PendingTransactionEntity> =
                pendingTransactionsList
                    .filter {
                        it.amountPaise == amountPaise &&
                            it.postedAt in minPostedAt..maxPostedAt &&
                            (
                                (!it.upiReference.isNullOrBlank() && it.upiReference.equals(upiReference, ignoreCase = true)) ||
                                    (!it.utrOrRef.isNullOrBlank() && it.utrOrRef.equals(upiReference, ignoreCase = true))
                                )
                    }
                    .sortedWith(
                        compareBy<PendingTransactionEntity> {
                            when (it.status) {
                                PendingTransactionStatus.PENDING -> 0
                                PendingTransactionStatus.APPROVED -> 1
                                PendingTransactionStatus.DISMISSED -> 2
                            }
                        }.thenByDescending { it.postedAt }
                    )
            override suspend fun findCandidatesInWindow(
                amountPaise: Long,
                type: TransactionType,
                minPostedAt: Long,
                maxPostedAt: Long
            ): List<PendingTransactionEntity> =
                pendingTransactionsList
                    .filter {
                        (it.status == PendingTransactionStatus.PENDING || it.status == PendingTransactionStatus.APPROVED) &&
                            it.amountPaise == amountPaise &&
                            it.type == type &&
                            it.postedAt in minPostedAt..maxPostedAt
                    }
                    .sortedWith(compareBy<PendingTransactionEntity> { if (it.status == PendingTransactionStatus.PENDING) 0 else 1 }.thenByDescending { it.postedAt })
            override suspend fun findFusionCandidatesInWindow(
                amountPaise: Long,
                type: TransactionType,
                minPostedAt: Long,
                maxPostedAt: Long
            ): List<PendingTransactionEntity> =
                pendingTransactionsList
                    .filter {
                        it.amountPaise == amountPaise &&
                            it.type == type &&
                            it.postedAt in minPostedAt..maxPostedAt
                    }
                    .sortedWith(
                        compareBy<PendingTransactionEntity> {
                            when (it.status) {
                                PendingTransactionStatus.PENDING -> 0
                                PendingTransactionStatus.APPROVED -> 1
                                PendingTransactionStatus.DISMISSED -> 2
                            }
                        }.thenByDescending { it.postedAt }
                    )
            override suspend fun findOppositeLegTransferCandidates(
                amountPaise: Long,
                oppositeType: TransactionType,
                minPostedAt: Long,
                maxPostedAt: Long
            ): List<PendingTransactionEntity> =
                pendingTransactionsList
                    .filter {
                        (it.status == PendingTransactionStatus.PENDING || it.status == PendingTransactionStatus.APPROVED) &&
                            it.amountPaise == amountPaise &&
                            it.postedAt in minPostedAt..maxPostedAt &&
                            (
                                it.type == oppositeType ||
                                    (it.type == TransactionType.TRANSFER && (it.matchedAccountId == null || it.destinationAccountId == null))
                                )
                    }
                    .sortedWith(compareBy<PendingTransactionEntity> { if (it.status == PendingTransactionStatus.PENDING) 0 else 1 }.thenByDescending { it.postedAt })
            override suspend fun findExactSnapshots(
                sourcePackage: String,
                postedAt: Long
            ): List<PendingTransactionEntity> =
                pendingTransactionsList.filter { it.sourcePackage == sourcePackage && it.postedAt == postedAt }
            override suspend fun insert(entity: PendingTransactionEntity): Long {
                val id = if (entity.id == 0L) (pendingTransactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                pendingTransactionsList.add(entity.copy(id = id))
                syncPending()
                return id
            }
            override suspend fun insertAll(entities: List<PendingTransactionEntity>) {
                pendingTransactionsList.addAll(entities)
                syncPending()
            }
            override suspend fun update(entity: PendingTransactionEntity) {
                val idx = pendingTransactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) pendingTransactionsList[idx] = entity
                syncPending()
            }
            override suspend fun clear() {
                pendingTransactionsList.clear()
                syncPending()
            }
        }

        private val _merchantRuleDao = object : MerchantRuleDao {
            override fun observeAll(): Flow<List<MerchantRuleEntity>> = rulesFlow
            override suspend fun getByMerchant(normalizedMerchant: String): MerchantRuleEntity? =
                merchantRulesList.firstOrNull { it.normalizedMerchant == normalizedMerchant }
            override suspend fun upsert(rule: MerchantRuleEntity) {
                merchantRulesList.removeAll { it.normalizedMerchant == rule.normalizedMerchant }
                merchantRulesList.add(rule)
                rulesFlow.value = merchantRulesList.toList()
            }
            override suspend fun insertAll(rules: List<MerchantRuleEntity>) {
                rules.forEach { r ->
                    merchantRulesList.removeAll { it.normalizedMerchant == r.normalizedMerchant }
                    merchantRulesList.add(r)
                }
                rulesFlow.value = merchantRulesList.toList()
            }
            override suspend fun delete(rule: MerchantRuleEntity) {
                merchantRulesList.removeAll { it.normalizedMerchant == rule.normalizedMerchant }
                rulesFlow.value = merchantRulesList.toList()
            }
            override suspend fun clear() {
                merchantRulesList.clear()
                rulesFlow.value = emptyList()
            }
        }

        private val _mutedRuleDao = object : MutedSenderRuleDao {
            override fun observeAll(): Flow<List<MutedSenderRuleEntity>> = mutedFlow
            override suspend fun getAll(): List<MutedSenderRuleEntity> = mutedRulesList.toList()
            override suspend fun insert(rule: MutedSenderRuleEntity): Long {
                val id = if (rule.id == 0L) (mutedRulesList.maxOfOrNull { it.id } ?: 0L) + 1L else rule.id
                mutedRulesList.add(rule.copy(id = id))
                mutedFlow.value = mutedRulesList.toList()
                return id
            }
            override suspend fun insertAll(rules: List<MutedSenderRuleEntity>) {
                mutedRulesList.addAll(rules)
                mutedFlow.value = mutedRulesList.toList()
            }
            override suspend fun deleteById(id: Long) {
                mutedRulesList.removeAll { it.id == id }
                mutedFlow.value = mutedRulesList.toList()
            }
            override suspend fun clear() {
                mutedRulesList.clear()
                mutedFlow.value = emptyList()
            }
        }

        private val _listenerEventLogsDao = object : ListenerEventLogDao {
            private fun sorted(limit: Int): List<ListenerEventLogEntity> =
                listenerEventLogsList
                    .sortedWith(compareByDescending<ListenerEventLogEntity> { it.timestamp }.thenByDescending { it.id })
                    .take(limit)

            override fun observeRecent(limit: Int): Flow<List<ListenerEventLogEntity>> =
                listenerEventsFlow.map {
                    it.sortedWith(compareByDescending<ListenerEventLogEntity> { e -> e.timestamp }.thenByDescending { e -> e.id })
                        .take(limit)
                }

            override suspend fun getRecent(limit: Int): List<ListenerEventLogEntity> = sorted(limit)

            override suspend fun insert(entry: ListenerEventLogEntity): Long {
                val id = if (entry.id == 0L) (listenerEventLogsList.maxOfOrNull { it.id } ?: 0L) + 1L else entry.id
                listenerEventLogsList.add(entry.copy(id = id))
                listenerEventsFlow.value = listenerEventLogsList.toList()
                return id
            }

            override suspend fun trimToLatest(maxEntries: Int) {
                val keepIds = sorted(maxEntries).map { it.id }.toSet()
                listenerEventLogsList.removeAll { it.id !in keepIds }
                listenerEventsFlow.value = listenerEventLogsList.toList()
            }

            override suspend fun clear() {
                listenerEventLogsList.clear()
                listenerEventsFlow.value = emptyList()
            }
        }

        @Suppress("UNCHECKED_CAST")
        private inline fun <reified DAO : Any> stubDao(): DAO = Proxy.newProxyInstance(
            DAO::class.java.classLoader,
            arrayOf(DAO::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "observeAll" -> flowOf(emptyList<Any>())
                "getAll", "getByTransactionId", "getByOwedId", "getAllLinkedTransactionIds" -> emptyList<Any>()
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as DAO

        override fun accounts(): AccountDao = _accountsDao
        override fun categories(): CategoryDao = _categoriesDao
        override fun transactions(): TransactionDao = _transactionsDao
        override fun budgets(): BudgetDao = stubDao()
        override fun loans(): LoanDao = stubDao()
        override fun owed(): OwedDao = stubDao()
        override fun settlementAllocations(): SettlementAllocationDao = stubDao()
        override fun cardPayments(): CardPaymentDao = stubDao()
        override fun fixedDeposits(): FixedDepositDao = stubDao()
        override fun recurringTransactions(): RecurringTransactionDao = stubDao()
        override fun recurringOccurrences(): RecurringOccurrenceDao = stubDao()
        override fun importHistory(): ImportHistoryDao = stubDao()
        override fun people(): PersonDao = _peopleDao
        override fun pendingTransactions(): PendingTransactionDao = _pendingDao
        override fun merchantRules(): MerchantRuleDao = _merchantRuleDao
        override fun mutedSenderRules(): MutedSenderRuleDao = _mutedRuleDao
        override fun listenerEventLogs(): ListenerEventLogDao = _listenerEventLogsDao
        override fun syncMetadata(): com.spendtrack.app.sync.SyncMetadataDao = stubDao()
        override fun syncQueries(): com.spendtrack.app.sync.SyncQueryDao = stubDao()

        override fun inTransaction(): Boolean = true
        @Suppress("OVERRIDE_DEPRECATION")
        override val isOpen: Boolean = true
        override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = dummyHelper
        override fun createInvalidationTracker(): InvalidationTracker =
            InvalidationTracker(this, emptyMap(), emptyMap(), "accounts")
        override fun clearAllTables() {}
    }
}
