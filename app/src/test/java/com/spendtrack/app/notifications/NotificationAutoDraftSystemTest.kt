package com.spendtrack.app.notifications

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.InMemoryPersonDao
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.ui.formatIndianMoney
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.util.concurrent.Executor
import kotlin.math.abs

class NotificationAutoDraftSystemTest {

    private lateinit var db: InMemoryDraftDatabase
    private lateinit var repository: NotificationDraftRepository
    private lateinit var financeRepository: FinanceRepository

    private lateinit var sliceAccount: AccountEntity
    private lateinit var hdfcSavings: AccountEntity
    private lateinit var hdfcCard: AccountEntity
    private lateinit var iciciSavings: AccountEntity
    private lateinit var kotakSavings: AccountEntity

    private lateinit var catFood: CategoryEntity
    private lateinit var catTransport: CategoryEntity
    private lateinit var catBills: CategoryEntity
    private lateinit var catShopping: CategoryEntity
    private lateinit var catOther: CategoryEntity
    private lateinit var catSalary: CategoryEntity
    private lateinit var catRefunds: CategoryEntity
    private lateinit var catInterest: CategoryEntity
    private lateinit var catOtherIncome: CategoryEntity

    @Before
    fun setUp() {
        db = InMemoryDraftDatabase()
        financeRepository = FinanceRepository(db)
        repository = NotificationDraftRepository(
            database = db,
            dictionary = KeywordDictionary.load(null),
            financeRepository = financeRepository
        )

        sliceAccount = AccountEntity(
            id = 1L,
            name = "Slice SFB",
            bank = "Slice",
            maskedNumber = "7164",
            balancePaise = 50_000_00L
        )
        hdfcSavings = AccountEntity(
            id = 2L,
            name = "HDFC Savings",
            bank = "HDFC",
            maskedNumber = "1234",
            balancePaise = 100_000_00L
        )
        hdfcCard = AccountEntity(
            id = 3L,
            name = "HDFC Millennia",
            bank = "HDFC",
            maskedNumber = "9642",
            balancePaise = 10_000_00L,
            isCreditCard = true,
            creditLimitPaise = 200_000_00L
        )
        iciciSavings = AccountEntity(
            id = 4L,
            name = "ICICI Savings",
            bank = "ICICI",
            maskedNumber = "4321",
            balancePaise = 75_000_00L
        )
        kotakSavings = AccountEntity(
            id = 5L,
            name = "Kotak 811",
            bank = "Kotak",
            maskedNumber = "5588",
            balancePaise = 40_000_00L
        )
        db.accountsList.addAll(listOf(sliceAccount, hdfcSavings, hdfcCard, iciciSavings, kotakSavings))

        catFood = CategoryEntity(id = 1L, name = "Food")
        catTransport = CategoryEntity(id = 2L, name = "Transport")
        catBills = CategoryEntity(id = 3L, name = "Bills")
        catShopping = CategoryEntity(id = 4L, name = "Shopping")
        catOther = CategoryEntity(id = 5L, name = "Other", isSystemFallback = true)
        catSalary = CategoryEntity(id = 6L, name = "Salary", isIncomeCategory = true)
        catRefunds = CategoryEntity(id = 7L, name = "Refunds", isIncomeCategory = true)
        catInterest = CategoryEntity(id = 8L, name = "Interest", isIncomeCategory = true)
        catOtherIncome = CategoryEntity(id = 9L, name = "Other income", isIncomeCategory = true)
        db.categoriesList.addAll(
            listOf(catFood, catTransport, catBills, catShopping, catOther, catSalary, catRefunds, catInterest, catOtherIncome)
        )
    }

    // =========================================================================
    // PHASE 1: Allowlist, Noise Filter, BigDecimal Amount, Classification, Merchant, Account Matching
    // =========================================================================

    @Test
    fun phase1_nonAllowlistedPackagesRejectedImmediately() {
        val socialPackages = listOf(
            "com.whatsapp",
            "org.telegram.messenger",
            "com.instagram.android",
            "com.Slack",
            "com.facebook.orca"
        )
        for (pkg in socialPackages) {
            val outcome = OfflineTransactionParser.parse(
                CapturedNotificationInput(
                    sourcePackage = pkg,
                    postedAt = 1_700_000_000_000L,
                    title = "Friend",
                    text = "Paid ₹500 to Swiggy"
                ),
                accounts = db.accountsList
            )
            assertTrue("Package $pkg must be rejected", outcome is ParseOutcome.Ignored)
            assertEquals(RejectionReason.NON_ALLOWLISTED_PACKAGE, (outcome as ParseOutcome.Ignored).reason)
        }
    }

    @Test
    fun phase1_bigTextPreferredOverTruncatedText() {
        val outcome = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = 1_700_000_000_000L,
                title = "AD-SLICEB",
                text = "Rs. 450.00 debited from Slice SFB A/c XX7164...",
                bigText = "Rs. 450.00 debited from Slice SFB A/c XX7164 on 20-11-26 to SWIGGY INDIA. UPI Ref 612345678901. Avl Bal Rs. 49,550.00"
            ),
            accounts = db.accountsList
        )
        assertTrue(outcome is ParseOutcome.Parsed)
        val tx = (outcome as ParseOutcome.Parsed).transaction
        assertEquals("Swiggy India", tx.merchantName)
        assertEquals("612345678901", tx.utrOrRef)
        assertEquals(450_00L, tx.amountPaise)
        assertEquals(sliceAccount.id, tx.matchedAccountId)
    }

    @Test
    fun phase1_bigDecimalIndianCommasAndAvlBalExclusion() {
        val outcome = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.android.mms",
                postedAt = 1_700_000_000_000L,
                title = "AD-HDFCBK",
                text = "INR 1,23,456.50 spent on HDFC Bank Credit Card XX9642 at AMAZON PAY INDIA on 20-11-26. Avl Lmt INR 76,543.50"
            ),
            accounts = db.accountsList
        )
        assertTrue(outcome is ParseOutcome.Parsed)
        val tx = (outcome as ParseOutcome.Parsed).transaction
        assertEquals(BigDecimal("123456.50"), tx.amountBigDecimal)
        assertEquals(123_456_50L, tx.amountPaise)
        assertEquals(TransactionType.EXPENSE, tx.type)
        assertEquals(hdfcCard.id, tx.matchedAccountId)
        assertEquals("Amazon Pay India", tx.merchantName)
    }

    @Test
    fun phase1_bankSmsAndUpiNotificationsAcrossProviders() {
        // 1. Slice SFB debit SMS
        val sliceDebit = parseSuccess(
            pkg = "indwin.c3.shareapp",
            title = "Slice SFB",
            text = "Rs. 249.15 debited from Slice SFB A/c XX7164 on 20-11-26 to ZOMATO. UPI Ref 601122334455. Avl Bal Rs. 15,000.00"
        )
        assertEquals(BigDecimal("249.15"), sliceDebit.amountBigDecimal)
        assertEquals(249_15L, sliceDebit.amountPaise)
        assertEquals(TransactionType.EXPENSE, sliceDebit.type)
        assertEquals("Zomato", sliceDebit.merchantName)
        assertEquals(sliceAccount.id, sliceDebit.matchedAccountId)
        assertEquals("601122334455", sliceDebit.utrOrRef)

        // 2. HDFC Savings SMS with *1234 and "Not you"
        val hdfcDebit = parseSuccess(
            pkg = "com.google.android.apps.messaging",
            title = "JD-HDFCBK",
            text = "Amt Sent Rs.450.00 From HDFC Bank A/C *1234 To TEA STALL on 20-11-26 Ref 612345678901. Not You? Call 18002586161"
        )
        assertEquals(450_00L, hdfcDebit.amountPaise)
        assertEquals(TransactionType.EXPENSE, hdfcDebit.type)
        assertEquals("Tea Stall", hdfcDebit.merchantName)
        assertEquals(hdfcSavings.id, hdfcDebit.matchedAccountId)
        assertEquals("612345678901", hdfcDebit.utrOrRef)

        // 3. ICICI Bank SMS with Info: UPI/.../UBER and semicolon UPI- prefix fallback
        val iciciWithInfo = parseSuccess(
            pkg = "com.csam.icici.bank.imobile",
            title = "ICICI Bank",
            text = "ICICI Bank Acct ending 4321 debited for Rs 780.00 on 20-Nov-26; UPI-UBER INDIA SYSTEMS credited. Info: UPI/612345678999/UBER."
        )
        assertEquals(780_00L, iciciWithInfo.amountPaise)
        assertEquals(TransactionType.EXPENSE, iciciWithInfo.type)
        assertEquals("Uber", iciciWithInfo.merchantName)
        assertEquals(iciciSavings.id, iciciWithInfo.matchedAccountId)
        assertEquals("612345678999", iciciWithInfo.utrOrRef)

        val iciciWithPrefix = parseSuccess(
            pkg = "com.csam.icici.bank.imobile",
            title = "ICICI Bank",
            text = "ICICI Bank Acct XX4321 debited for Rs 420.00 on 20-Nov-26; UPI-UBER INDIA SYSTEMS credited. Info: UPI/612345678998."
        )
        assertEquals(420_00L, iciciWithPrefix.amountPaise)
        assertEquals("Uber India Systems", iciciWithPrefix.merchantName)
        assertEquals(iciciSavings.id, iciciWithPrefix.matchedAccountId)
        assertEquals("612345678998", iciciWithPrefix.utrOrRef)

        // 4. Kotak Bank SMS with @slc VPA handle
        val kotakDebit = parseSuccess(
            pkg = "com.msf.kbank.mobile",
            title = "Kotak",
            text = "Sent Rs.320.00 from Kotak Bank AC X5588 to swiggy@slc on 20-11-26.UPI Ref 655443322110.Not you?"
        )
        assertEquals(320_00L, kotakDebit.amountPaise)
        assertEquals(TransactionType.EXPENSE, kotakDebit.type)
        assertEquals("Swiggy", kotakDebit.merchantName)
        assertEquals(kotakSavings.id, kotakDebit.matchedAccountId)
        assertEquals("655443322110", kotakDebit.utrOrRef)

        // 5. GPay
        val gpay = parseSuccess(
            pkg = "com.google.android.apps.nbu.paisa.user",
            title = "Google Pay",
            text = "Paid ₹180.00 to CHAI POINT@okaxis via UPI. Ref: 699887766554"
        )
        assertEquals(180_00L, gpay.amountPaise)
        assertEquals(TransactionType.EXPENSE, gpay.type)
        assertEquals("Chai Point", gpay.merchantName)
        assertEquals("699887766554", gpay.utrOrRef)

        // 6. PhonePe with Mr. prefix & ALL CAPS
        val phonePe = parseSuccess(
            pkg = "com.phonepe.app",
            title = "PhonePe",
            text = "Money sent! ₹500.00 paid to Mr. RAJESH KUMAR via UPI"
        )
        assertEquals(500_00L, phonePe.amountPaise)
        assertEquals(TransactionType.EXPENSE, phonePe.type)
        assertEquals("Rajesh Kumar", phonePe.merchantName)

        // 7. SuperMoney
        val superMoney = parseSuccess(
            pkg = "money.super.payments",
            title = "SuperMoney",
            text = "Paid ₹399.00 to NETFLIX INDIA on SuperMoney"
        )
        assertEquals(399_00L, superMoney.amountPaise)
        assertEquals(TransactionType.EXPENSE, superMoney.type)
        assertEquals("Netflix India", superMoney.merchantName)

        // 8. BHIM with @ybl VPA
        val bhim = parseSuccess(
            pkg = "in.org.npci.upiapp",
            title = "BHIM",
            text = "Paid Rs. 1,200.00 to rahul.k@ybl via UPI. UTR: 432198765432"
        )
        assertEquals(1_200_00L, bhim.amountPaise)
        assertEquals("Rahul K", bhim.merchantName)
        assertEquals("432198765432", bhim.utrOrRef)
    }

    @Test
    fun phase1_incomeAndTransferClassification() {
        // Income: Salary credited
        val salary = parseSuccess(
            pkg = "com.google.android.apps.messaging",
            title = "AD-HDFCBK",
            text = "Your HDFC Bank A/c XX1234 is credited for INR 85,000.00 by ACME TECH SALARY on 30-11-26. Avl Bal INR 1,85,000.00"
        )
        assertEquals(TransactionType.INCOME, salary.type)
        assertEquals(85_000_00L, salary.amountPaise)
        assertEquals(hdfcSavings.id, salary.matchedAccountId)

        // Income: Cashback / Refund
        val cashback = parseSuccess(
            pkg = "com.dreamplug.androidapp",
            title = "CRED",
            text = "Received ₹75.00 cashback from CRED"
        )
        assertEquals(TransactionType.INCOME, cashback.type)
        assertEquals(75_00L, cashback.amountPaise)

        // Income: Interest Cr
        val interest = parseSuccess(
            pkg = "indwin.c3.shareapp",
            title = "Slice SFB",
            text = "Interest Cr. Rs. 14.50 credited to Slice SFB A/c XX7164"
        )
        assertEquals(TransactionType.INCOME, interest.type)
        assertEquals(14_50L, interest.amountPaise)
        assertEquals(sliceAccount.id, interest.matchedAccountId)

        // Transfer: CC repayment
        val ccRepay = parseSuccess(
            pkg = "com.google.android.apps.messaging",
            title = "AD-HDFCBK",
            text = "Paid ₹10,000.00 from HDFC XX1234 towards Credit Card XX9642 payment. Ref 677889900112"
        )
        assertEquals(TransactionType.TRANSFER, ccRepay.type)
        assertEquals(10_000_00L, ccRepay.amountPaise)
        assertEquals(hdfcSavings.id, ccRepay.matchedAccountId)
        assertEquals(hdfcCard.id, ccRepay.destinationAccountId)

        // Transfer: Self transfer matching own account name
        val selfTransfer = parseSuccess(
            pkg = "com.phonepe.app",
            title = "PhonePe",
            text = "Self transfer of ₹5,000.00 from HDFC XX1234 to ICICI Savings"
        )
        assertEquals(TransactionType.TRANSFER, selfTransfer.type)
        assertEquals(5_000_00L, selfTransfer.amountPaise)
        assertEquals(hdfcSavings.id, selfTransfer.matchedAccountId)
        assertEquals(iciciSavings.id, selfTransfer.destinationAccountId)
    }

    @Test
    fun phase1_rejectsOtpPromoMandateAndFailedAlerts() {
        val noiseSamples = listOf(
            "482910 is your OTP for transaction of Rs. 2,500.00 at Amazon. Do not share." to RejectionReason.OTP_OR_AUTH,
            "Use one time password 991204 to verify your login." to RejectionReason.OTP_OR_AUTH,
            "Your verification code is 771122 for HDFC NetBanking." to RejectionReason.OTP_OR_AUTH,
            "Your login code is 334455." to RejectionReason.OTP_OR_AUTH,
            "Pre-approved personal loan of Rs. 5,00,000! Apply now." to RejectionReason.PROMOTIONAL_OFFER,
            "Win up to ₹500 cashback offer on PhonePe! Pay now." to RejectionReason.PROMOTIONAL_OFFER,
            "Congratulations! You are eligible for a credit card limit increase up to Rs. 3,00,000." to RejectionReason.PROMOTIONAL_OFFER,
            "Rahul has requested ₹450 on Google Pay. Tap to pay." to RejectionReason.PAYMENT_REQUEST_OR_MANDATE,
            "UPI collect request of Rs. 1,200 from Airtel." to RejectionReason.PAYMENT_REQUEST_OR_MANDATE,
            "UPI mandate created for Rs. 499.00 towards Netflix." to RejectionReason.PAYMENT_REQUEST_OR_MANDATE,
            "Payment of Rs. 450.00 to Swiggy failed due to insufficient balance." to RejectionReason.FAILED_OR_REVERSED,
            "Transaction of INR 1,200.00 on Card XX9642 declined." to RejectionReason.FAILED_OR_REVERSED,
            "UPI payment of Rs. 300 unsuccessful." to RejectionReason.FAILED_OR_REVERSED,
            "Rs. 500.00 transaction reversed without credit." to RejectionReason.FAILED_OR_REVERSED,
            "Avl Bal in A/c XX7164 is Rs. 15,000.00" to RejectionReason.NOT_A_TRANSACTION
        )

        for ((text, expectedReason) in noiseSamples) {
            val outcome = OfflineTransactionParser.parse(
                CapturedNotificationInput(
                    sourcePackage = "com.google.android.apps.messaging",
                    postedAt = 1_700_000_000_000L,
                    title = "Alert",
                    text = text
                ),
                accounts = db.accountsList
            )
            assertTrue("Expected Ignored for: $text", outcome is ParseOutcome.Ignored)
            assertEquals("Wrong reason for: $text", expectedReason, (outcome as ParseOutcome.Ignored).reason)
        }
    }

    @Test
    fun phase1_neverAutoWritesSilentlyToMainLedger() = runBlocking {
        val result = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = 1_700_000_000_000L,
                title = "Google Pay",
                text = "Paid ₹250.00 to Swiggy via UPI. Ref: 612345678901"
            )
        )
        assertTrue(result is CaptureResult.Created)
        assertEquals(1, db.pendingTransactionsList.size)
        assertEquals(PendingTransactionStatus.PENDING, db.pendingTransactionsList[0].status)
        assertEquals(0, db.transactionsList.size)
        assertEquals(50_000_00L, db.accountsList.first { it.id == sliceAccount.id }.balancePaise)
    }

    // =========================================================================
    // PHASE 2: Duplicate Merger, Two-Tier Auto-Categorization, Learning Loop, Muted Rules
    // =========================================================================

    @Test
    fun phase2_upiAndBankSmsMergedWithinTimeWindowAndByUtr() = runBlocking {
        val baseTime = 1_700_000_000_000L

        // 1. GPay arrives first: cleaner merchant name, no account last-4 digits
        val first = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = baseTime,
                title = "Google Pay",
                text = "Paid ₹450.00 to Swiggy via UPI. Ref: 612345678901"
            )
        )
        assertTrue(first is CaptureResult.Created)

        // 2. Bank SMS arrives 90 seconds later: has XX7164 account suffix and raw narration
        val second = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = baseTime + 90_000L,
                title = "AD-SLICEB",
                text = "Rs. 450.00 debited from Slice SFB A/c XX7164 on 20-11-26 to SWIGGY INDIA PVT LTD. UPI Ref 612345678901. Avl Bal Rs. 49,550.00"
            )
        )
        assertTrue(second is CaptureResult.Merged)
        assertEquals(1, db.pendingTransactionsList.size)

        val merged = (second as CaptureResult.Merged).draft
        assertTrue(second.shouldUpdateNotification)
        assertEquals("Swiggy", merged.merchantName) // UPI human-readable name preferred
        assertEquals(sliceAccount.id, merged.matchedAccountId) // Bank SMS last-4 preserved
        assertEquals("612345678901", merged.utrOrRef)
        assertTrue(merged.rawText.contains("Paid ₹450.00 to Swiggy"))
        assertTrue(merged.rawText.contains("Slice SFB A/c XX7164"))

        // 3. Delayed alert with same UTR even 10 minutes later still merges without duplicating
        val delayedSameUtr = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 10 * 60_000L,
                title = "Slice",
                text = "Debit of Rs. 450.00 from XX7164. UTR 612345678901."
            )
        )
        assertTrue(delayedSameUtr is CaptureResult.Merged)
        assertEquals(1, db.pendingTransactionsList.size)
    }

    @Test
    fun phase2_bankSmsFirstThenUpiMergesCleanerMerchant() = runBlocking {
        val baseTime = 1_700_000_000_000L

        // Bank SMS arrives first with generic/ugly narration + XX1234
        val sms = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = baseTime,
                title = "AD-HDFCBK",
                text = "Amt Sent Rs.299.00 From HDFC Bank A/C *1234 To ZOMATO ONLINE@okaxis on 20-11-26"
            )
        )
        assertTrue(sms is CaptureResult.Created)
        assertEquals(hdfcSavings.id, (sms as CaptureResult.Created).draft.matchedAccountId)

        // PhonePe notification arrives 60s later with cleaner merchant "Zomato"
        val phonePe = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.phonepe.app",
                postedAt = baseTime + 60_000L,
                title = "PhonePe",
                text = "Paid ₹299.00 to Zomato via UPI. Ref: 688899900011"
            )
        )
        assertTrue(phonePe is CaptureResult.Merged)
        assertEquals(1, db.pendingTransactionsList.size)
        val merged = (phonePe as CaptureResult.Merged).draft
        assertEquals("Zomato", merged.merchantName)
        assertEquals(hdfcSavings.id, merged.matchedAccountId)
        assertEquals("688899900011", merged.utrOrRef)
    }

    @Test
    fun phase2_approvedDraftPreventsDuplicateWhenLateBankSmsArrives() = runBlocking {
        val baseTime = 1_700_000_000_000L
        val created = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = baseTime,
                title = "Google Pay",
                text = "Paid ₹150.00 to Rapido via UPI. Ref: 611122233344"
            )
        ) as CaptureResult.Created

        val approved = repository.approveDraft(created.draft.id, fallbackDefaultAccountId = hdfcSavings.id)
        assertTrue(approved is ApproveResult.Approved)

        val lateSms = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = baseTime + 120_000L,
                title = "AD-SLICEB",
                text = "Rs. 150.00 debited from Slice SFB A/c XX7164 to RAPIDO. UPI Ref 611122233344"
            )
        )
        assertTrue(lateSms is CaptureResult.Merged)
        val merged = (lateSms as CaptureResult.Merged).draft
        assertFalse(lateSms.shouldUpdateNotification)
        assertEquals(PendingTransactionStatus.APPROVED, merged.status)
        assertEquals(1, db.pendingTransactionsList.size)
        assertEquals(1, db.transactionsList.size)
    }

    @Test
    fun phase2_twoTierCategorizationAndLearningLoopOverride() = runBlocking {
        // Tier 2 keyword fallback: Swiggy -> Food, Uber -> Transport, Netflix -> Bills, Myntra -> Shopping, Unknown -> null
        val swiggy = repository.ingestNotification(
            CapturedNotificationInput("com.google.android.apps.nbu.paisa.user", 1_700_000_000_000L, "Google Pay", "Paid ₹220.00 to Swiggy")
        ) as CaptureResult.Created
        assertEquals(catFood.id, swiggy.draft.suggestedCategoryId)

        val uber = repository.ingestNotification(
            CapturedNotificationInput("com.google.android.apps.nbu.paisa.user", 1_700_001_000_000L, "Google Pay", "Paid ₹180.00 to Uber")
        ) as CaptureResult.Created
        assertEquals(catTransport.id, uber.draft.suggestedCategoryId)

        val netflix = repository.ingestNotification(
            CapturedNotificationInput("money.super.payments", 1_700_002_000_000L, "SuperMoney", "Paid ₹499.00 to Netflix")
        ) as CaptureResult.Created
        assertEquals(catBills.id, netflix.draft.suggestedCategoryId)

        val myntra = repository.ingestNotification(
            CapturedNotificationInput("com.phonepe.app", 1_700_003_000_000L, "PhonePe", "Paid ₹1,299.00 to Myntra")
        ) as CaptureResult.Created
        assertEquals(catShopping.id, myntra.draft.suggestedCategoryId)

        val unknown = repository.ingestNotification(
            CapturedNotificationInput("com.phonepe.app", 1_700_004_000_000L, "PhonePe", "Paid ₹300.00 to Local Kirana Shop")
        ) as CaptureResult.Created
        assertNull(unknown.draft.suggestedCategoryId)

        // User edits Uber draft and chooses Bills instead of Transport -> Tier 1 rule overrides Tier 2 next time
        val editResult = repository.approveDraftWithEditedTransaction(
            uber.draft.id,
            TransactionEntity(
                dateEpochDay = 19680L,
                description = "Uber",
                amountPaise = 180_00L,
                categoryId = catBills.id,
                accountId = hdfcSavings.id,
                type = TransactionType.EXPENSE
            )
        )
        assertTrue(editResult is ApproveResult.Approved)

        val learnedRule = db.merchantRules().getByMerchant("uber")
        assertNotNull(learnedRule)
        assertEquals(catBills.id, learnedRule!!.categoryId)
        assertEquals(1, learnedRule.matchCount)

        // Next Uber alert must use Tier 1 Bills instead of Tier 2 Transport
        val secondUber = repository.ingestNotification(
            CapturedNotificationInput("com.google.android.apps.nbu.paisa.user", 1_700_010_000_000L, "Google Pay", "Paid ₹210.00 to Uber")
        ) as CaptureResult.Created
        assertEquals(catBills.id, secondUber.draft.suggestedCategoryId)

        // Approving second Uber increments matchCount to 2
        repository.approveDraft(secondUber.draft.id, hdfcSavings.id)
        assertEquals(2, db.merchantRules().getByMerchant("uber")?.matchCount)
    }

    @Test
    fun phase2_mutedSenderRuleSuppressesFutureAlertsUntilUnmuted() = runBlocking {
        val noisy = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.phonepe.app",
                postedAt = 1_700_000_000_000L,
                title = "PhonePe",
                text = "Paid ₹99.00 to Dream11 Gaming"
            )
        ) as CaptureResult.Created

        val muted = repository.ignoreSimilarAlerts(
            draftId = noisy.draft.id,
            keyword = "Dream11",
            sourcePackage = "com.phonepe.app"
        )
        assertTrue(muted)
        assertEquals(PendingTransactionStatus.DISMISSED, db.pendingTransactions().getById(noisy.draft.id)?.status)
        assertEquals(1, db.mutedRulesList.size)

        // Subsequent matching alert is suppressed
        val suppressed = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.phonepe.app",
                postedAt = 1_700_010_000_000L,
                title = "PhonePe",
                text = "Paid ₹199.00 to Dream11 Gaming"
            )
        )
        assertTrue(suppressed is CaptureResult.Ignored)
        assertEquals(RejectionReason.MUTED_BY_USER_RULE, (suppressed as CaptureResult.Ignored).reason)
        assertEquals(1, db.pendingTransactionsList.size)

        // Unmuting restores capture
        repository.deleteMutedRule(db.mutedRulesList.first())
        val allowedAgain = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.phonepe.app",
                postedAt = 1_700_020_000_000L,
                title = "PhonePe",
                text = "Paid ₹199.00 to Dream11 Gaming"
            )
        )
        assertTrue(allowedAgain is CaptureResult.Created)
    }

    // =========================================================================
    // PHASE 3: BroadcastReceiver Idempotency, Battery Optimization, Sandbox Isolation, Manifest/UI
    // =========================================================================

    @Test
    fun phase3_draftActionExecutorSaveAndDismissIdempotency() = runBlocking {
        val created = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = 1_700_000_000_000L,
                title = "AD-SLICEB",
                text = "Rs. 500.00 debited from Slice SFB A/c XX7164 to Swiggy"
            )
        ) as CaptureResult.Created
        val draftId = created.draft.id
        val startingBalance = db.accountsList.first { it.id == sliceAccount.id }.balancePaise

        // First Save writes ledger entry & deducts balance once
        val firstSave = DraftActionExecutor.execute(
            action = DraftActionReceiver.ACTION_SAVE_DRAFT,
            draftId = draftId,
            repository = repository,
            fallbackDefaultAccountId = sliceAccount.id
        )
        assertTrue(firstSave is DraftActionOutcome.Saved)
        assertEquals(1, db.transactionsList.size)
        assertEquals(startingBalance - 500_00L, db.accountsList.first { it.id == sliceAccount.id }.balancePaise)

        // Duplicate Save is a no-op
        val secondSave = DraftActionExecutor.execute(
            action = DraftActionReceiver.ACTION_SAVE_DRAFT,
            draftId = draftId,
            repository = repository,
            fallbackDefaultAccountId = sliceAccount.id
        )
        assertEquals(DraftActionOutcome.AlreadyHandledOrIgnored, secondSave)
        assertEquals(1, db.transactionsList.size)
        assertEquals(startingBalance - 500_00L, db.accountsList.first { it.id == sliceAccount.id }.balancePaise)

        // Dismiss after Save is also a no-op
        val dismissAfterSave = DraftActionExecutor.execute(
            action = DraftActionReceiver.ACTION_DISMISS_DRAFT,
            draftId = draftId,
            repository = repository
        )
        assertEquals(DraftActionOutcome.AlreadyHandledOrIgnored, dismissAfterSave)
        assertEquals(PendingTransactionStatus.APPROVED, db.pendingTransactions().getById(draftId)?.status)

        // Second draft: Dismiss twice, then Save after Dismiss -> all idempotent
        val created2 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = 1_700_020_000_000L,
                title = "AD-SLICEB",
                text = "Rs. 200.00 debited from Slice SFB A/c XX7164 to Zomato"
            )
        ) as CaptureResult.Created
        val firstDismiss = DraftActionExecutor.execute(DraftActionReceiver.ACTION_DISMISS_DRAFT, created2.draft.id, repository)
        assertEquals(DraftActionOutcome.Dismissed, firstDismiss)
        val secondDismiss = DraftActionExecutor.execute(DraftActionReceiver.ACTION_DISMISS_DRAFT, created2.draft.id, repository)
        assertEquals(DraftActionOutcome.AlreadyHandledOrIgnored, secondDismiss)
        val saveAfterDismiss = DraftActionExecutor.execute(DraftActionReceiver.ACTION_SAVE_DRAFT, created2.draft.id, repository)
        assertEquals(DraftActionOutcome.AlreadyHandledOrIgnored, saveAfterDismiss)
        assertEquals(1, db.transactionsList.size)
    }

    @Test
    fun phase3_batteryOptimizationStateChecks() {
        assertTrue(BatteryOptimizationChecker.isIgnoringBatteryOptimizations("com.spendtrack.app") { true })
        assertFalse(BatteryOptimizationChecker.isIgnoringBatteryOptimizations("com.spendtrack.app") { false })
        assertFalse(BatteryOptimizationChecker.isIgnoringBatteryOptimizations("com.spendtrack.app") { error("No service") })
    }

    @Test
    fun phase3_testParserSandboxIsStrictlyIsolatedAndReportsMatchSource() = runBlocking {
        // Teach Tier 1 rule for Rapido -> Bills
        db.merchantRules().upsert(
            MerchantRuleEntity(
                normalizedMerchant = "rapido",
                categoryId = catBills.id,
                defaultType = TransactionType.EXPENSE,
                matchCount = 3,
                lastUpdatedAt = 1_700_000_000_000L
            )
        )

        val initialAccounts = db.accountsList.toList()
        val initialTxCount = db.transactionsList.size
        val initialDraftCount = db.pendingTransactionsList.size
        val initialRuleCount = db.merchantRulesList.size
        val initialMutedCount = db.mutedRulesList.size

        // 1. Learned Rule match
        val learnedRes = repository.evaluateSandbox(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = 1_700_000_000_000L,
                title = "Google Pay",
                text = "Paid ₹85.00 to Rapido via UPI. Ref: 654321987654"
            )
        )
        assertTrue(learnedRes.isParsed)
        assertEquals(CategoryMatchSource.LEARNED_RULE, learnedRes.categoryMatchSource)
        assertEquals(catBills.id, learnedRes.suggestedCategory?.id)
        assertEquals("654321987654", learnedRes.utrOrRef)

        // 2. Keyword Map match
        val keywordRes = repository.evaluateSandbox(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = 1_700_000_000_000L,
                title = "AD-SLICEB",
                text = "Rs. 320.00 debited from Slice SFB A/c XX7164 to SWIGGY INDIA. UPI Ref 611223344556"
            )
        )
        assertTrue(keywordRes.isParsed)
        assertEquals(CategoryMatchSource.KEYWORD_DICTIONARY, keywordRes.categoryMatchSource)
        assertEquals(catFood.id, keywordRes.suggestedCategory?.id)
        assertEquals(sliceAccount.id, keywordRes.matchedAccount?.id)

        // 3. Ignored OTP alert
        val otpRes = repository.evaluateSandbox(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = 1_700_000_000_000L,
                title = "AD-HDFCBK",
                text = "123456 is your OTP for Rs. 500 transaction"
            )
        )
        assertFalse(otpRes.isParsed)
        assertEquals(RejectionReason.OTP_OR_AUTH, otpRes.rejectionReason)

        // Verify zero mutations across all DB tables
        assertEquals(initialAccounts, db.accountsList)
        assertEquals(initialTxCount, db.transactionsList.size)
        assertEquals(initialDraftCount, db.pendingTransactionsList.size)
        assertEquals(initialRuleCount, db.merchantRulesList.size)
        assertEquals(initialMutedCount, db.mutedRulesList.size)
    }

    @Test
    fun globalRules_manifestOfflineAndComponentsDeclared() {
        val manifest = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).first { it.exists() }.readText()

        assertFalse("App must NEVER declare QUERY_ALL_PACKAGES permission", manifest.contains("android.permission.QUERY_ALL_PACKAGES"))
        assertTrue(manifest.contains("android.permission.INTERNET"))
        assertTrue(manifest.contains("android.permission.ACCESS_NETWORK_STATE"))
        assertTrue(manifest.contains("SpendWiseNotificationListenerService"))
        assertTrue(manifest.contains("BIND_NOTIFICATION_LISTENER_SERVICE"))
        assertTrue(manifest.contains("DraftActionReceiver"))

        val screensSource = listOf(
            File("src/main/java/com/spendtrack/app/ui/notifications/NotificationDraftScreens.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/notifications/NotificationDraftScreens.kt")
        ).first { it.exists() }.readText()

        assertTrue(screensSource.contains("Notification Auto-Draft"))
        assertTrue(screensSource.contains("Capture Status"))
        assertTrue(screensSource.contains("Quick Actions and Tools"))
        assertTrue(screensSource.contains("Background Reliability"))
        assertTrue(screensSource.contains("Allowed Apps"))
        assertTrue(screensSource.contains("Muted Senders"))
        assertTrue(screensSource.contains("Test Parser Sandbox"))
        assertTrue(screensSource.contains("Recent Listener Events"))
        assertTrue(screensSource.contains("WindowInsets.statusBars"))
        assertTrue(screensSource.contains("Refresh"))
        assertTrue(screensSource.contains("Clear"))
    }

    @Test
    fun task1_task3_exactLiveSliceAlertWithCurlyQuoteAndAccountCleanup() = runBlocking {
        val exactSliceInput = CapturedNotificationInput(
            sourcePackage = "indwin.c3.shareapp",
            postedAt = 1_700_000_000_000L,
            title = "UPI payment received!",
            text = "You\u2019ve got ₹1 from TUSHAR NITENDRA BISEN in your slice bank a/c xx7164. Avl. Bal. ₹333.45",
            bigText = "You\u2019ve got ₹1 from TUSHAR NITENDRA BISEN in your slice bank a/c xx7164. Avl. Bal. ₹333.45"
        )

        // 1. Direct parser verification
        val outcome = OfflineTransactionParser.parse(exactSliceInput, accounts = db.accountsList)
        assertTrue("Expected Parsed outcome but got $outcome", outcome is ParseOutcome.Parsed)
        val tx = (outcome as ParseOutcome.Parsed).transaction
        assertEquals("₹1.00", formatIndianMoney(tx.amountPaise))
        assertEquals(BigDecimal("1.00"), tx.amountBigDecimal)
        assertEquals(100L, tx.amountPaise)
        assertEquals(TransactionType.INCOME, tx.type)
        assertEquals("Tushar Nitendra Bisen", tx.merchantName)
        assertEquals(sliceAccount.id, tx.matchedAccountId)

        // 2. Test Parser Sandbox verification
        val sandbox = repository.evaluateSandbox(exactSliceInput)
        assertTrue(sandbox.isParsed)
        assertEquals("₹1.00", formatIndianMoney(sandbox.amountPaise!!))
        assertEquals(TransactionType.INCOME, sandbox.type)
        assertEquals("Tushar Nitendra Bisen", sandbox.cleanedMerchant)
        assertEquals("Slice SFB", sandbox.matchedAccount?.name)
        assertEquals("7164", sandbox.matchedAccount?.maskedNumber)

        // 3. Even without "received" in title, body "You’ve got ₹1 ..." classifies as Income
        val bodyOnlySlice = exactSliceInput.copy(title = "Slice")
        val bodyOnlyOutcome = OfflineTransactionParser.parse(bodyOnlySlice, accounts = db.accountsList)
        assertTrue(bodyOnlyOutcome is ParseOutcome.Parsed)
        val bodyOnlyTx = (bodyOnlyOutcome as ParseOutcome.Parsed).transaction
        assertEquals(TransactionType.INCOME, bodyOnlyTx.type)
        assertEquals(100L, bodyOnlyTx.amountPaise)
        assertEquals("Tushar Nitendra Bisen", bodyOnlyTx.merchantName)
        assertEquals(sliceAccount.id, bodyOnlyTx.matchedAccountId)
    }

    @Test
    fun task3_trailingStopMarkersAndIncomeCuesWithSmartQuotes() {
        val cases = listOf(
            "You\u2019ve got ₹250 from PRIYA VERMA into your slice bank a/c xx7164." to ("Priya Verma" to TransactionType.INCOME),
            "Got ₹500 from RAHUL SHARMA to your HDFC bank a/c xx1234." to ("Rahul Sharma" to TransactionType.INCOME),
            "Payment received ₹1,200 from ACME TECH SOLUTIONS via UPI." to ("Acme Tech Solutions" to TransactionType.INCOME),
            "Paid ₹450 to SWIGGY INDIA from your HDFC Bank A/c xx1234" to ("Swiggy India" to TransactionType.EXPENSE),
            "Paid ₹199 to ZOMATO via Razorpay" to ("Zomato" to TransactionType.EXPENSE)
        )
        for ((text, expected) in cases) {
            val parsed = parseSuccess(
                pkg = "indwin.c3.shareapp",
                title = "Alert",
                text = text
            )
            assertEquals("Merchant mismatch for: $text", expected.first, parsed.merchantName)
            assertEquals("Type mismatch for: $text", expected.second, parsed.type)
        }
    }

    @Test
    fun task1_sliceAndMajorIndianAppsAllowlistedInCodeAndManifest() {
        val requiredPackages = listOf(
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.google.android.apps.nbu.paisa.user",
            "com.phonepe.app",
            "net.one97.paytm",
            "in.org.npci.upiapp",
            "com.dreamplug.androidapp",
            "money.super.payments",
            "indwin.c3.shareapp",
            "in.amazon.mShop.android.shopping"
        )
        val manifest = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).first { it.exists() }.readText()

        for (pkg in requiredPackages) {
            assertTrue("AllowlistedApps must include $pkg", AllowlistedApps.isAllowlisted(pkg))
            assertTrue("AndroidManifest <queries> must include $pkg", manifest.contains(pkg))
        }
        val sliceSpec = AllowlistedApps.specFor("indwin.c3.shareapp")
        assertNotNull(sliceSpec)
        assertEquals("Slice", sliceSpec!!.displayName)
        assertEquals(AppCategory.UPI, sliceSpec.category)
        assertEquals("Slice", sliceSpec.bankHint)

        // Custom user allowlisted package support
        assertFalse(AllowlistedApps.isAllowlisted("com.example.custombank"))
        assertTrue(AllowlistedApps.isAllowlisted("com.example.custombank", setOf("com.example.custombank")))
    }

    @Test
    fun task5_backToBackSameAppAlertsNeverMergeAndNeverSwallowApproved() = runBlocking {
        val baseTime = 1_700_000_000_000L

        // 1. First ₹1 Slice credit arrives -> creates Draft #1 (PENDING)
        val slice1 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹1 from Mr Nilesh Dadabhau Adhal in your slice bank a/c xx7164. Avl. Bal. ₹15,174.33"
            )
        )
        assertTrue(slice1 is CaptureResult.Created)
        val draft1 = (slice1 as CaptureResult.Created).draft
        assertEquals(PendingTransactionStatus.PENDING, draft1.status)

        // 2. Identical Slice re-post within 15s (OS re-post) -> DeduplicatedNoChange (no duplicate)
        val repostWithin15s = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 8_000L,
                title = "UPI payment received!",
                text = "You've got ₹1 from Mr Nilesh Dadabhau Adhal in your slice bank a/c xx7164. Avl. Bal. ₹15,174.33"
            )
        )
        assertTrue(repostWithin15s is CaptureResult.DeduplicatedNoChange)
        assertEquals(1, db.pendingTransactionsList.size)

        // 3. Second distinct ₹1 Slice credit 2 minutes later -> creates separate Draft #2 (PENDING)
        val slice2 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 2 * 60_000L,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹1 from TUSHAR NITENDRA BISEN in your slice bank a/c xx7164. Avl. Bal. ₹15,175.33"
            )
        )
        assertTrue(slice2 is CaptureResult.Created)
        assertEquals(2, db.pendingTransactionsList.size)
        assertEquals(2, db.pendingTransactionsList.count { it.status == PendingTransactionStatus.PENDING })

        // 4. Approve Draft #1 -> 3rd same-package Slice ₹1 alert (even identical text, 4 min later) MUST NOT swallow into APPROVED
        val approved = repository.approveDraft(draft1.id, fallbackDefaultAccountId = sliceAccount.id)
        assertTrue(approved is ApproveResult.Approved)

        val slice3AfterApprove = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 4 * 60_000L,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹1 from Mr Nilesh Dadabhau Adhal in your slice bank a/c xx7164. Avl. Bal. ₹15,176.33"
            )
        )
        assertTrue(slice3AfterApprove is CaptureResult.Created)
        assertEquals(PendingTransactionStatus.PENDING, (slice3AfterApprove as CaptureResult.Created).draft.status)
        assertEquals(3, db.pendingTransactionsList.size)
    }

    @Test
    fun task5_crossPackageSlice282AndBankSmsMergeCleanlyWhileConflictsDoNot() = runBlocking {
        val baseTime = 1_700_000_000_000L

        // 1. Slice sends clean merchant without account suffix or UTR
        val sliceAlert = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime,
                title = "Slice",
                text = "Paid ₹282.00 to Blue Tokai Coffee"
            )
        )
        assertTrue(sliceAlert is CaptureResult.Created)
        assertNull((sliceAlert as CaptureResult.Created).draft.utrOrRef)
        assertEquals("Blue Tokai Coffee", sliceAlert.draft.merchantName)

        // 2. Bank SMS arrives 12 seconds later with XX7164 account suffix and UTR
        val bankSms = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = baseTime + 12_000L,
                title = "AD-SLICEB",
                text = "Slice SFB A/c XX7164 debited for Rs. 282.00 on 01-12-26. UPI Ref 699887766554. Avl Bal Rs. 14,892.33"
            )
        )
        assertTrue(bankSms is CaptureResult.Merged)
        assertTrue((bankSms as CaptureResult.Merged).shouldUpdateNotification)
        assertEquals(1, db.pendingTransactionsList.size)
        assertEquals("Blue Tokai Coffee", bankSms.draft.merchantName)
        assertEquals(sliceAccount.id, bankSms.draft.matchedAccountId)
        assertEquals("699887766554", bankSms.draft.utrOrRef)

        // 3. Different cross-package alert with different UTR creates a new draft (never merges across conflicting UTRs)
        val distinctSms = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.phonepe.app",
                postedAt = baseTime + 20_000L,
                title = "PhonePe",
                text = "Paid ₹282.00 to Blue Tokai Coffee via UPI. Ref: 600011122233"
            )
        )
        assertTrue(distinctSms is CaptureResult.Created)
        assertEquals(2, db.pendingTransactionsList.size)

        // 4. Conflicting meaningful merchant outside +/- 2 min cross-app window on null-UTR alert does not merge either
        val differentMerchantGpay = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = baseTime + 3 * 60_000L,
                title = "Google Pay",
                text = "Paid ₹282.00 to Zomato"
            )
        )
        assertTrue(differentMerchantGpay is CaptureResult.Created)
        assertEquals(3, db.pendingTransactionsList.size)

        // 5. Conflicting matchedAccountId (HDFC *1234 vs Slice XX7164) with same merchant & amount in its own window does not merge
        val window5Base = baseTime + 20 * 60_000L
        val sliceChai = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = window5Base,
                title = "Slice",
                text = "Paid ₹185.00 to Chai Point"
            )
        ) as CaptureResult.Created
        assertEquals(sliceAccount.id, sliceChai.draft.matchedAccountId)

        val hdfcConflictSms = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = window5Base + 10_000L,
                title = "AD-HDFCBK",
                text = "Amt Sent Rs.185.00 From HDFC Bank A/C *1234 To Chai Point"
            )
        )
        assertTrue(hdfcConflictSms is CaptureResult.Created)
        assertEquals(5, db.pendingTransactionsList.size)

        // 6. Cross-package APPROVED draft merges once per secondary package and never swallows a 2nd alert from that package
        val window6Base = baseTime + 40 * 60_000L
        val sliceDraft6 = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = window6Base,
                title = "Slice",
                text = "Paid ₹282.00 to Blue Tokai Coffee"
            )
        ) as CaptureResult.Created
        assertTrue(repository.approveDraft(sliceDraft6.draft.id, fallbackDefaultAccountId = sliceAccount.id) is ApproveResult.Approved)

        val firstSmsOnApproved = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = window6Base + 5_000L,
                title = "AD-SLICEB",
                text = "Rs. 282.00 debited from Slice SFB A/c XX7164 to Blue Tokai Coffee."
            )
        )
        assertTrue(firstSmsOnApproved is CaptureResult.Merged)
        assertFalse((firstSmsOnApproved as CaptureResult.Merged).shouldUpdateNotification)

        val repeatedSecondSms = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = window6Base + 25_000L,
                title = "AD-SLICEB",
                text = "Rs. 282.00 debited from Slice SFB A/c XX7164 to Blue Tokai Coffee."
            )
        )
        assertTrue(repeatedSecondSms is CaptureResult.Created)
        assertEquals(PendingTransactionStatus.PENDING, (repeatedSecondSms as CaptureResult.Created).draft.status)
        assertEquals(7, db.pendingTransactionsList.size)
    }

    @Test
    fun task5_fifteenMinuteActiveShadeBackfillSkipsInvalidAndIsIdempotent() = runBlocking {
        val baseTime = 1_700_000_000_000L
        val nowMs = baseTime + 25 * 60_000L
        val notifiedResults = mutableListOf<CaptureResult>()

        val snapshots = listOf(
            // Non-allowlisted -> skipped
            ActiveNotificationSnapshot(
                packageName = "com.whatsapp",
                postedAt = nowMs - 2 * 60_000L,
                isOngoing = false,
                isGroupSummary = false,
                category = android.app.Notification.CATEGORY_MESSAGE,
                payload = ExtractedNotificationPayload(title = "Friend", text = "Paid ₹250.00 to Swiggy")
            ),
            // Ongoing allowlisted -> skipped
            ActiveNotificationSnapshot(
                packageName = "com.google.android.apps.nbu.paisa.user",
                postedAt = nowMs - 60_000L,
                isOngoing = true,
                isGroupSummary = false,
                category = android.app.Notification.CATEGORY_SERVICE,
                payload = ExtractedNotificationPayload(title = "GPay", text = "Paid ₹100.00 to Uber")
            ),
            // Stale allowlisted (20 mins ago > 15 mins window) -> skipped
            ActiveNotificationSnapshot(
                packageName = "indwin.c3.shareapp",
                postedAt = nowMs - 20 * 60_000L,
                isOngoing = false,
                isGroupSummary = false,
                category = null,
                payload = ExtractedNotificationPayload(
                    title = "UPI payment received!",
                    text = "You\u2019ve got ₹1 from Old Sender in your slice bank a/c xx7164."
                )
            ),
            // System category -> skipped
            ActiveNotificationSnapshot(
                packageName = "com.google.android.apps.messaging",
                postedAt = nowMs - 90_000L,
                isOngoing = false,
                isGroupSummary = false,
                category = android.app.Notification.CATEGORY_PROGRESS,
                payload = ExtractedNotificationPayload(title = "Messages", text = "Sending ₹500.00 to Test")
            ),
            // Recent missed allowlisted Slice alert (5 mins ago <= 15 mins) -> captured!
            ActiveNotificationSnapshot(
                packageName = "indwin.c3.shareapp",
                postedAt = nowMs - 5 * 60_000L,
                isOngoing = false,
                isGroupSummary = false,
                category = null,
                payload = ExtractedNotificationPayload(
                    title = "UPI payment received!",
                    text = "You\u2019ve got ₹1 from Mr Nilesh Dadabhau Adhal in your slice bank a/c xx7164. Avl. Bal. ₹15,174.33"
                )
            )
        )

        val firstPassProcessed = NotificationListenerCoordinator.backfillRecentActiveNotifications(
            repository = repository,
            snapshots = snapshots,
            nowMs = nowMs,
            isMasterEnabled = true,
            isAllowlisted = { pkg -> AllowlistedApps.isAllowlisted(pkg) },
            isPackageEnabled = { true },
            onCaptured = { result -> notifiedResults.add(result) }
        )
        assertEquals(1, firstPassProcessed)
        assertEquals(1, db.pendingTransactionsList.size)
        assertEquals(1, notifiedResults.size)
        val createdDraft = db.pendingTransactionsList.first()
        assertEquals("Nilesh Dadabhau Adhal", createdDraft.merchantName)

        // Second pass on exact same active notifications -> 100% idempotent (0 new drafts, 0 re-notifications)
        val secondPassProcessed = NotificationListenerCoordinator.backfillRecentActiveNotifications(
            repository = repository,
            snapshots = snapshots,
            nowMs = nowMs + 10_000L,
            isMasterEnabled = true,
            isAllowlisted = { pkg -> AllowlistedApps.isAllowlisted(pkg) },
            isPackageEnabled = { true },
            onCaptured = { result -> notifiedResults.add(result) }
        )
        assertEquals(0, secondPassProcessed)
        assertEquals(1, db.pendingTransactionsList.size)
        assertEquals(1, notifiedResults.size)

        // Even after draft approval, lingering active notification in shade does NOT create a duplicate
        val approve = repository.approveDraft(createdDraft.id, fallbackDefaultAccountId = sliceAccount.id)
        assertTrue(approve is ApproveResult.Approved)

        val thirdPassAfterApprove = NotificationListenerCoordinator.backfillRecentActiveNotifications(
            repository = repository,
            snapshots = snapshots,
            nowMs = nowMs + 60_000L,
            isMasterEnabled = true,
            isAllowlisted = { pkg -> AllowlistedApps.isAllowlisted(pkg) },
            isPackageEnabled = { true },
            onCaptured = { result -> notifiedResults.add(result) }
        )
        assertEquals(0, thirdPassAfterApprove)
        assertEquals(1, db.pendingTransactionsList.size)
        assertEquals(1, db.transactionsList.size)
    }

    @Test
    fun task5_systemCategoriesAndRedactedPayloadsProduceExplicitSkipReasons() = runBlocking {
        val baseTime = 1_700_000_000_000L
        val systemCategories = listOf(
            android.app.Notification.CATEGORY_SERVICE,
            android.app.Notification.CATEGORY_PROGRESS,
            android.app.Notification.CATEGORY_TRANSPORT,
            android.app.Notification.CATEGORY_SYSTEM,
            android.app.Notification.CATEGORY_ALARM,
            android.app.Notification.CATEGORY_CALL
        )

        systemCategories.forEachIndexed { idx, category ->
            val outcome = NotificationListenerCoordinator.process(
                repository = repository,
                packageName = "com.google.android.apps.messaging",
                postedAt = baseTime + idx * 1_000L,
                isMasterEnabled = true,
                isPackageEnabled = true,
                isOngoing = false,
                isGroupSummary = false,
                payload = ExtractedNotificationPayload(title = "App", text = "Paid ₹500.00 to Swiggy"),
                category = category
            )
            assertTrue(outcome is ListenerProcessOutcome.Skipped)
            assertEquals(ListenerOutcomeReasons.systemCategory(category), (outcome as ListenerProcessOutcome.Skipped).outcomeReason)
        }
        assertEquals(0, db.pendingTransactionsList.size)

        val blankPayloadOutcome = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "indwin.c3.shareapp",
            postedAt = baseTime + 20_000L,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = false,
            payload = ExtractedNotificationPayload(title = "", text = "", bigText = "", subText = "")
        )
        assertTrue(blankPayloadOutcome is ListenerProcessOutcome.Skipped)
        assertEquals(
            ListenerOutcomeReasons.SKIPPED_EMPTY_REDACTED,
            (blankPayloadOutcome as ListenerProcessOutcome.Skipped).outcomeReason
        )
        val events = repository.recentListenerEvents.first()
        assertEquals(ListenerOutcomeReasons.SKIPPED_EMPTY_REDACTED, events.first().outcomeReason)
    }

    @Test
    fun task5_rebindReceiverAndOfflineManifestGuardsAndStateFlowsWork() {
        val manifestFile = listOf(
            java.io.File("src/main/AndroidManifest.xml"),
            java.io.File("app/src/main/AndroidManifest.xml")
        ).firstOrNull { it.exists() } ?: error("AndroidManifest.xml not found")
        val manifestText = manifestFile.readText()
        assertTrue(manifestText.contains("android.permission.RECEIVE_BOOT_COMPLETED"))
        assertTrue(manifestText.contains(".notifications.ListenerRebindReceiver"))
        assertTrue(manifestText.contains("android.intent.action.MY_PACKAGE_REPLACED"))
        assertTrue(manifestText.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(manifestText.contains("android.permission.INTERNET"))
        assertTrue(manifestText.contains("android.permission.ACCESS_NETWORK_STATE"))
        assertFalse(manifestText.contains("RECEIVE_SENSITIVE_NOTIFICATIONS"))

        SpendWiseNotificationListenerService.setListenerBoundForTest(true, 1_700_000_000_000L)
        assertTrue(SpendWiseNotificationListenerService.isListenerBound.value)
        assertEquals(1_700_000_000_000L, SpendWiseNotificationListenerService.lastConnectedAtMs.value)
        SpendWiseNotificationListenerService.setListenerBoundForTest(false, null)
        assertFalse(SpendWiseNotificationListenerService.isListenerBound.value)
        assertNull(SpendWiseNotificationListenerService.lastConnectedAtMs.value)
    }

    @Test
    fun task2_recentListenerEventsLoggingGroupSafetyAndRingBufferCap() = runBlocking {
        val baseTime = 1_700_000_000_000L

        // 1. Package disabled in allowlist is skipped and logged without creating draft
        val appDisabled = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "com.phonepe.app",
            postedAt = baseTime + 1_000L,
            isMasterEnabled = true,
            isPackageEnabled = false,
            isOngoing = false,
            isGroupSummary = false,
            payload = null
        )
        assertTrue(appDisabled is ListenerProcessOutcome.Skipped)
        assertEquals(ListenerOutcomeReasons.SKIPPED_APP_DISABLED, (appDisabled as ListenerProcessOutcome.Skipped).outcomeReason)
        assertEquals(0, db.pendingTransactionsList.size)

        // 2. Master toggle off is skipped and logged
        val masterOff = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "indwin.c3.shareapp",
            postedAt = baseTime + 2_000L,
            isMasterEnabled = false,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = false,
            payload = null
        )
        assertEquals(ListenerOutcomeReasons.SKIPPED_MASTER_TOGGLE_OFF, (masterOff as ListenerProcessOutcome.Skipped).outcomeReason)

        // 3. True multi-item group summary is skipped and logged
        val trueSummary = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "com.google.android.apps.messaging",
            postedAt = baseTime + 3_000L,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = true,
            payload = ExtractedNotificationPayload(
                title = "Messages",
                text = "2 new messages",
                bigText = "2 new messages",
                textLines = listOf("Msg 1", "Msg 2")
            )
        )
        assertEquals(ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY, (trueSummary as ListenerProcessOutcome.Skipped).outcomeReason)
        assertEquals(0, db.pendingTransactionsList.size)

        // 4. ANY notification with FLAG_GROUP_SUMMARY (even single-transaction Slice) is ignored and logged
        val sliceSummary = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "indwin.c3.shareapp",
            postedAt = baseTime + 3_500L,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = true,
            payload = ExtractedNotificationPayload(
                title = "UPI payment received!",
                text = "You\u2019ve got ₹1 from TUSHAR NITENDRA BISEN in your slice bank a/c xx7164. Avl. Bal. ₹333.45",
                bigText = "You\u2019ve got ₹1 from TUSHAR NITENDRA BISEN in your slice bank a/c xx7164. Avl. Bal. ₹333.45"
            )
        )
        assertTrue(sliceSummary is ListenerProcessOutcome.Skipped)
        assertEquals(ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY, (sliceSummary as ListenerProcessOutcome.Skipped).outcomeReason)
        assertEquals(0, db.pendingTransactionsList.size)

        // 4b. Non-summary Slice alert saves draft cleanly
        val sliceLive = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "indwin.c3.shareapp",
            postedAt = baseTime + 4_000L,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = false,
            payload = ExtractedNotificationPayload(
                title = "UPI payment received!",
                text = "You\u2019ve got ₹1 from TUSHAR NITENDRA BISEN in your slice bank a/c xx7164. Avl. Bal. ₹333.45",
                bigText = "You\u2019ve got ₹1 from TUSHAR NITENDRA BISEN in your slice bank a/c xx7164. Avl. Bal. ₹333.45"
            )
        )
        assertTrue(sliceLive is ListenerProcessOutcome.Handled)
        assertEquals(ListenerOutcomeReasons.SAVED_DRAFT, (sliceLive as ListenerProcessOutcome.Handled).outcomeReason)
        assertEquals(1, db.pendingTransactionsList.size)
        val savedDraft = db.pendingTransactionsList.first()
        assertEquals("Tushar Nitendra Bisen", savedDraft.merchantName)
        assertEquals(TransactionType.INCOME, savedDraft.type)
        assertEquals(100L, savedDraft.amountPaise)
        assertEquals(sliceAccount.id, savedDraft.matchedAccountId)

        // 5. Noise filter (OTP) is skipped and logged
        val otpNoise = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "com.google.android.apps.messaging",
            postedAt = baseTime + 5_000L,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = false,
            payload = ExtractedNotificationPayload(
                title = "AD-HDFCBK",
                text = "482910 is your OTP for Rs. 500 transaction"
            )
        )
        assertTrue((otpNoise as ListenerProcessOutcome.Handled).outcomeReason.startsWith("Skipped: Noise filter"))

        // 6. Complementary bank SMS merges and logs Merged Draft
        val mergedAlert = NotificationListenerCoordinator.process(
            repository = repository,
            packageName = "com.google.android.apps.messaging",
            postedAt = baseTime + 6_000L,
            isMasterEnabled = true,
            isPackageEnabled = true,
            isOngoing = false,
            isGroupSummary = false,
            payload = ExtractedNotificationPayload(
                title = "AD-SLICEB",
                text = "Slice SFB A/c XX7164 credited for Rs. 1.00. UPI Ref 699001122334."
            )
        )
        assertEquals(ListenerOutcomeReasons.MERGED_DRAFT, (mergedAlert as ListenerProcessOutcome.Handled).outcomeReason)

        val recent = repository.recentListenerEvents.first()
        assertEquals(7, recent.size)
        assertEquals(ListenerOutcomeReasons.MERGED_DRAFT, recent[0].outcomeReason)
        assertEquals(ListenerOutcomeReasons.SAVED_DRAFT, recent[2].outcomeReason)
        assertEquals(ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY, recent[3].outcomeReason)
        assertEquals(ListenerOutcomeReasons.SKIPPED_GROUP_SUMMARY, recent[4].outcomeReason)
        assertEquals(ListenerOutcomeReasons.SKIPPED_MASTER_TOGGLE_OFF, recent[5].outcomeReason)
        assertEquals(ListenerOutcomeReasons.SKIPPED_APP_DISABLED, recent[6].outcomeReason)

        // 7. Ring buffer caps at 20 events
        for (i in 1..20) {
            repository.recordListenerEvent(
                packageName = "com.whatsapp",
                outcomeReason = ListenerOutcomeReasons.SKIPPED_NOT_ALLOWLISTED,
                timestamp = baseTime + 10_000L + i * 1_000L
            )
        }
        val capped = repository.getRecentListenerEvents()
        assertEquals(20, capped.size)
        assertEquals(baseTime + 30_000L, capped.first().timestamp)
        assertEquals(baseTime + 11_000L, capped.last().timestamp)

        // 8. Clear empties the log
        repository.clearListenerEvents()
        assertTrue(repository.getRecentListenerEvents().isEmpty())
    }

    @Test
    fun task2_databaseMigration17To18CreatesListenerEventLogsTable() {
        assertEquals(17, DatabaseProvider.MIGRATION_17_18.startVersion)
        assertEquals(18, DatabaseProvider.MIGRATION_17_18.endVersion)
        val executedSql = mutableListOf<String>()
        val fakeSqlite = java.lang.reflect.Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase
        DatabaseProvider.MIGRATION_17_18.migrate(fakeSqlite)
        assertTrue(executedSql.any { it.contains("listener_event_logs") })
        assertTrue(executedSql.any { it.contains("index_listener_event_logs_timestamp") })
    }

    @Test
    fun auditMustFix_distinctUtrNoCollisionMissingTransferNeedsAttentionAndParserHardening() = runBlocking {
        // 1. Distinct UTRs with same amount/type within 5-minute window must NOT merge (#2)
        val t0 = 1_700_000_000_000L
        val d1 = repository.ingestNotification(
            CapturedNotificationInput("com.phonepe.app", t0, "PhonePe", "Paid ₹50.00 to Chai Point. UTR: 111111111111")
        )
        val d2 = repository.ingestNotification(
            CapturedNotificationInput("com.phonepe.app", t0 + 90_000L, "PhonePe", "Paid ₹50.00 to Bakery. UTR: 222222222222")
        )
        assertTrue(d1 is CaptureResult.Created)
        assertTrue(d2 is CaptureResult.Created)
        assertEquals(2, db.pendingTransactionsList.size)

        // 2. approveDraft / DraftActionExecutor reject TRANSFER with missing destination (#7)
        val missingDestTransfer = db.pendingTransactions().insert(
            PendingTransactionEntity(
                rawTitle = "AD-HDFCBK",
                rawText = "Transferred ₹1,000.00 to own account",
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = t0 + 120_000L,
                amountPaise = 100_000L,
                type = TransactionType.TRANSFER,
                merchantName = "Own Account",
                matchedAccountId = hdfcSavings.id,
                destinationAccountId = null
            )
        )
        val transferApprove = repository.approveDraft(missingDestTransfer, hdfcSavings.id)
        assertTrue("Transfer without destination must require user review", transferApprove is ApproveResult.NeedsAttention)
        val receiverOutcome = DraftActionExecutor.execute(
            action = DraftActionReceiver.ACTION_SAVE_DRAFT,
            draftId = missingDestTransfer,
            repository = repository,
            fallbackDefaultAccountId = hdfcSavings.id
        )
        assertTrue(receiverOutcome is DraftActionOutcome.NeedsEdit)
        assertEquals(PendingTransactionStatus.PENDING, db.pendingTransactions().getById(missingDestTransfer)?.status)

        // Also when zero accounts exist at all, approveDraft returns NeedsAttention instead of crashing (#7)
        val savedAccounts = db.accountsList.toList()
        db.accountsList.clear()
        val firstDraftId = (d1 as CaptureResult.Created).draft.id
        assertTrue(repository.approveDraft(firstDraftId, null) is ApproveResult.NeedsAttention)
        db.accountsList.addAll(savedAccounts)

        // 3. Parser hardening (#8):
        // (a) Refund with "paid"/"charged" must classify as INCOME
        val refundPaid = parseSuccess(
            pkg = "com.google.android.apps.messaging",
            title = "AD-HDFCBK",
            text = "Refund of Rs. 450.00 processed for order paid at Swiggy on A/c XX1234"
        )
        assertEquals(TransactionType.INCOME, refundPaid.type)
        assertEquals(450_00L, refundPaid.amountPaise)

        // (b) Two-suffix incoming transfer ("in A/c X from A/c Y") keeps source=Y, destination=X
        val incomingTwoSuffix = parseSuccess(
            pkg = "com.google.android.apps.messaging",
            title = "AD-ICICIB",
            text = "Received ₹5,000.00 in ICICI A/c XX4321 from HDFC A/c XX1234. Ref 677889900222"
        )
        assertEquals(TransactionType.TRANSFER, incomingTwoSuffix.type)
        assertEquals(hdfcSavings.id, incomingTwoSuffix.matchedAccountId)
        assertEquals(iciciSavings.id, incomingTwoSuffix.destinationAccountId)

        // (c) Merchant substring ("HDFC Ergo") must not false-match user's "HDFC" account into TRANSFER
        val hdfcShortAcc = AccountEntity(id = 99L, name = "HDFC", bank = "HDFC", maskedNumber = "8888", balancePaise = 10_000_00L)
        val insuranceOutcome = OfflineTransactionParser.parse(
            CapturedNotificationInput("com.google.android.apps.nbu.paisa.user", t0, "Google Pay", "Paid ₹2,500.00 to HDFC Ergo via UPI. Ref: 788990011223"),
            accounts = listOf(hdfcShortAcc)
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.EXPENSE, insuranceOutcome.transaction.type)
        assertNull(insuranceOutcome.transaction.destinationAccountId)

        // (d) Balance prefix longer than 45 chars must still be skipped
        val longBalancePrefix = parseSuccess(
            pkg = "com.google.android.apps.messaging",
            title = "AD-HDFCBK",
            text = "Available Balance in your HDFC Bank Account XX1234 as of today is Rs. 49,550.00; Paid Rs. 320.00 to Zomato"
        )
        assertEquals(320_00L, longBalancePrefix.amountPaise)
        assertEquals("Zomato", longBalancePrefix.merchantName)

        // (e) "Auto debit" must not match Transport via "auto" keyword in merchant_keywords.json
        val dict = KeywordDictionary.load(null)
        val matchedCat = dict.matchCategory("SBI Card Auto Debit", "SBI Card Auto Debit", TransactionType.EXPENSE, db.categoriesList)
        assertNotEquals(catTransport.id, matchedCat?.id)
    }

    private fun parseSuccess(pkg: String, title: String, text: String): ParsedNotificationTransaction {
        val outcome = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = pkg,
                postedAt = 1_700_000_000_000L,
                title = title,
                text = text
            ),
            accounts = db.accountsList
        )
        assertTrue("Expected Parsed for [$pkg] $text but got $outcome", outcome is ParseOutcome.Parsed)
        return (outcome as ParseOutcome.Parsed).transaction
    }

    @Test
    fun phase3_dismissDraftAndMuteRuleScrubRawNotificationBody() = runBlocking {
        val first = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = 1_700_000_000_000L,
                title = "AD-HDFCBK",
                text = "Rs. 300.00 debited from A/c XX1234 to Zomato"
            )
        ) as CaptureResult.Created
        assertTrue(first.draft.rawText.contains("XX1234"))

        assertTrue(repository.dismissDraft(first.draft.id))
        val dismissed = db.pendingTransactions().getById(first.draft.id)!!
        assertEquals(PendingTransactionStatus.DISMISSED, dismissed.status)
        assertEquals("", dismissed.rawTitle)
        assertEquals("", dismissed.rawText)

        val second = repository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.phonepe.app",
                postedAt = 1_700_010_000_000L,
                title = "PhonePe",
                text = "Paid ₹99.00 to PromoApp"
            )
        ) as CaptureResult.Created
        assertTrue(repository.ignoreSimilarAlerts(second.draft.id, "PromoApp", "com.phonepe.app"))
        val mutedDraft = db.pendingTransactions().getById(second.draft.id)!!
        assertEquals("", mutedDraft.rawTitle)
        assertEquals("", mutedDraft.rawText)
    }

    // =========================================================================
    // SELF-TRANSFER DETECTION & OPPOSITE-LEG PAIRING (v19)
    // =========================================================================

    private fun createSelfTransferEnv(): Triple<InMemoryDraftDatabase, AccountEntity, AccountEntity> {
        val localDb = InMemoryDraftDatabase()
        val hdfcBank9642 = AccountEntity(
            id = 10L,
            name = "HDFC Bank - 9642",
            bank = "HDFC",
            maskedNumber = "9642",
            balancePaise = 25_000_00L
        )
        val slice7164 = AccountEntity(
            id = 11L,
            name = "Slice SFB - 7164",
            bank = "Slice",
            maskedNumber = "7164",
            balancePaise = 10_000_00L
        )
        localDb.accountsList.addAll(listOf(hdfcBank9642, slice7164))
        localDb.categoriesList.addAll(
            listOf(
                CategoryEntity(id = 1L, name = "Food"),
                CategoryEntity(id = 5L, name = "Other", isSystemFallback = true),
                CategoryEntity(id = 9L, name = "Other income", isIncomeCategory = true),
            )
        )
        return Triple(localDb, hdfcBank9642, slice7164)
    }

    @Test
    fun selfTransfer_exact424PmScenario_collapsesBothOrdersWithAndWithoutSelfNames() = runBlocking {
        val baseTime = 1_700_050_000_000L
        val hdfcDebitSms = CapturedNotificationInput(
            sourcePackage = "com.android.mms",
            postedAt = baseTime,
            title = "AD-HDFCBK",
            text = "Sent Rs.2.00 From HDFC Bank A/C *9642 To KARTIK KIRAN DESHPANDE On 01/12/26 Ref 133602714152. Not You? Call 18002586161"
        )
        val sliceCreditPush = CapturedNotificationInput(
            sourcePackage = "indwin.c3.shareapp",
            postedAt = baseTime + 12_000L,
            title = "UPI payment received!",
            text = "You\u2019ve got ₹2 from KARTIK KIRAN DESHPANDE in your slice bank a/c xx7164. Avl. Bal. ₹335.45"
        )

        val selfNameConfigs = listOf(emptySet(), setOf("Kartik Kiran Deshpande"))
        for (selfNames in selfNameConfigs) {
            // Order 1: HDFC SMS debit first, then Slice push credit
            val (db1, hdfc1, slice1) = createSelfTransferEnv()
            val repo1 = NotificationDraftRepository(db1, KeywordDictionary.load(null), FinanceRepository(db1))
            val r1a = repo1.ingestNotification(hdfcDebitSms, selfTransferNames = selfNames)
            assertTrue(r1a is CaptureResult.Created)
            val r1b = repo1.ingestNotification(sliceCreditPush, selfTransferNames = selfNames)
            assertTrue("Expected Merged in order 1 for selfNames=$selfNames but got $r1b", r1b is CaptureResult.Merged)
            assertTrue((r1b as CaptureResult.Merged).shouldUpdateNotification)
            assertEquals(1, db1.pendingTransactionsList.size)

            val paired1 = db1.pendingTransactionsList.single()
            assertEquals(PendingTransactionStatus.PENDING, paired1.status)
            assertEquals(TransactionType.TRANSFER, paired1.type)
            assertEquals(200L, paired1.amountPaise)
            assertEquals(hdfc1.id, paired1.matchedAccountId)
            assertEquals(slice1.id, paired1.destinationAccountId)
            assertNull(paired1.suggestedCategoryId)
            assertEquals("133602714152", paired1.utrOrRef)
            assertEquals("Messages + Slice", AllowlistedApps.mergedSourceDisplayName(paired1.sourcePackage, paired1.secondarySourcePackage))
            assertTrue(paired1.rawText.contains("HDFC Bank A/C *9642"))
            assertTrue(paired1.rawText.contains("slice bank a/c xx7164"))

            // Order 2: Slice push credit first, then HDFC SMS debit
            val (db2, hdfc2, slice2) = createSelfTransferEnv()
            val repo2 = NotificationDraftRepository(db2, KeywordDictionary.load(null), FinanceRepository(db2))
            val r2a = repo2.ingestNotification(sliceCreditPush, selfTransferNames = selfNames)
            assertTrue(r2a is CaptureResult.Created)
            val r2b = repo2.ingestNotification(hdfcDebitSms, selfTransferNames = selfNames)
            assertTrue("Expected Merged in order 2 for selfNames=$selfNames but got $r2b", r2b is CaptureResult.Merged)
            assertTrue((r2b as CaptureResult.Merged).shouldUpdateNotification)
            assertEquals(1, db2.pendingTransactionsList.size)

            val paired2 = db2.pendingTransactionsList.single()
            assertEquals(PendingTransactionStatus.PENDING, paired2.status)
            assertEquals(TransactionType.TRANSFER, paired2.type)
            assertEquals(200L, paired2.amountPaise)
            assertEquals(hdfc2.id, paired2.matchedAccountId)
            assertEquals(slice2.id, paired2.destinationAccountId)
            assertNull(paired2.suggestedCategoryId)
            assertEquals("133602714152", paired2.utrOrRef)
            assertEquals("Slice + Messages", AllowlistedApps.mergedSourceDisplayName(paired2.sourcePackage, paired2.secondarySourcePackage))
            assertTrue(paired2.rawText.contains("slice bank a/c xx7164"))
            assertTrue(paired2.rawText.contains("HDFC Bank A/C *9642"))
        }
    }

    @Test
    fun selfTransfer_singleLegViaSelfNameAndOwnAccountStringThenMissingLegPairs() = runBlocking {
        val baseTime = 1_700_060_000_000L
        val (localDb, hdfc, slice) = createSelfTransferEnv()
        val repo = NotificationDraftRepository(localDb, KeywordDictionary.load(null), FinanceRepository(localDb))

        // 1. Token-aware self-name matching (honorifics, partial >= 70%, single-word exact)
        assertTrue(OfflineTransactionParser.matchesSelfTransferName("Mr. KARTIK KIRAN DESHPANDE", setOf("Kartik Kiran Deshpande")))
        assertTrue(OfflineTransactionParser.matchesSelfTransferName("Kartik Deshpande", setOf("Kartik Kiran Deshpande")))
        assertFalse(OfflineTransactionParser.matchesSelfTransferName("Kartik Sharma", setOf("Kartik Kiran Deshpande")))
        assertFalse(OfflineTransactionParser.matchesSelfTransferName("Kartik Kumar", setOf("Kartik")))
        assertTrue(OfflineTransactionParser.matchesSelfTransferName("Kartik", setOf("Kartik")))
        assertFalse(OfflineTransactionParser.matchesSelfTransferName("Kartik Deshpande Pvt Ltd", setOf("Kartik Deshpande")))

        // 2. Single-leg debit via selfTransferNames -> From = HDFC, To = null
        val singleDebitOutcome = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.android.mms",
                postedAt = baseTime,
                title = "AD-HDFCBK",
                text = "Sent Rs.2.00 From HDFC Bank A/C *9642 To KARTIK KIRAN DESHPANDE Ref 133602714152"
            ),
            accounts = localDb.accountsList,
            selfTransferNames = setOf("Kartik Kiran Deshpande")
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.TRANSFER, singleDebitOutcome.transaction.type)
        assertEquals(hdfc.id, singleDebitOutcome.transaction.matchedAccountId)
        assertNull(singleDebitOutcome.transaction.destinationAccountId)
        assertTrue(singleDebitOutcome.transaction.isDebitLeg)

        // 3. Single-leg credit via own-account merchant string ("HDFC Bank A/c XX9642") -> TRANSFER To = HDFC, From = null
        val ownAcctCreditInput = CapturedNotificationInput(
            sourcePackage = "com.google.android.apps.messaging",
            postedAt = baseTime + 100_000L,
            title = "AD-HDFCBK",
            text = "Rs.2.00 credited to HDFC Bank A/c XX9642 on 01-12-26"
        )
        val createdOwnCredit = repo.ingestNotification(ownAcctCreditInput) as CaptureResult.Created
        assertEquals(TransactionType.TRANSFER, createdOwnCredit.draft.type)
        assertNull(createdOwnCredit.draft.matchedAccountId)
        assertEquals(hdfc.id, createdOwnCredit.draft.destinationAccountId)

        // Single-leg TRANSFER missing From must require user edit rather than falling back to default account
        val incompleteApprove = repo.approveDraft(createdOwnCredit.draft.id, fallbackDefaultAccountId = slice.id)
        assertTrue(incompleteApprove is ApproveResult.NeedsAttention)
        assertEquals(0, localDb.transactionsList.size)

        // 4. Missing debit leg arrives from Slice SFB - 7164 within ±5 min -> pairs and fills From = Slice SFB - 7164
        val sliceDebitInput = CapturedNotificationInput(
            sourcePackage = "indwin.c3.shareapp",
            postedAt = baseTime + 115_000L,
            title = "Slice SFB",
            text = "Rs.2.00 debited from Slice SFB A/c XX7164 to Kartik Kiran Deshpande. UPI Ref 600112233445"
        )
        val paired = repo.ingestNotification(sliceDebitInput, selfTransferNames = setOf("Kartik Kiran Deshpande"))
        assertTrue(paired is CaptureResult.Merged)
        val mergedDraft = (paired as CaptureResult.Merged).draft
        assertEquals(TransactionType.TRANSFER, mergedDraft.type)
        assertEquals(slice.id, mergedDraft.matchedAccountId)
        assertEquals(hdfc.id, mergedDraft.destinationAccountId)
        assertEquals("600112233445", mergedDraft.utrOrRef)
    }

    @Test
    fun selfTransfer_antiFalsePositiveGuardsAndApprovedCandidateBehavior() = runBlocking {
        val baseTime = 1_700_070_000_000L
        val (localDb, hdfc, slice) = createSelfTransferEnv()
        val repo = NotificationDraftRepository(localDb, KeywordDictionary.load(null), FinanceRepository(localDb))

        // 1. Coincidental ₹200 Swiggy expense + ₹200 Yash Sunil Mhaske income within 5 min NEVER pair
        val swiggyExpense = repo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.android.mms",
                postedAt = baseTime,
                title = "AD-HDFCBK",
                text = "Sent Rs.200.00 From HDFC Bank A/C *9642 To Swiggy On 01/12/26 Ref 911111111111"
            )
        )
        val yashIncome = repo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 30_000L,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹200 from YASH SUNIL MHASKE in your slice bank a/c xx7164."
            )
        )
        assertTrue(swiggyExpense is CaptureResult.Created)
        assertTrue(yashIncome is CaptureResult.Created)
        assertEquals(2, localDb.pendingTransactionsList.size)
        assertEquals(TransactionType.EXPENSE, localDb.pendingTransactionsList[0].type)
        assertEquals(TransactionType.INCOME, localDb.pendingTransactionsList[1].type)

        // 2. Conflicting UTRs on opposite legs NEVER pair even with same name
        val debitWithUtr1 = repo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.android.mms",
                postedAt = baseTime + 600_000L,
                title = "AD-HDFCBK",
                text = "Sent Rs.500.00 From HDFC Bank A/C *9642 To KARTIK KIRAN DESHPANDE Ref 111111111111"
            )
        )
        val creditWithUtr2 = repo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 620_000L,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹500 from KARTIK KIRAN DESHPANDE in your slice bank a/c xx7164. Ref 222222222222"
            )
        )
        assertTrue(debitWithUtr1 is CaptureResult.Created)
        assertTrue(creditWithUtr2 is CaptureResult.Created)
        assertEquals(4, localDb.pendingTransactionsList.size)

        // 3. If opposite-leg candidate is already APPROVED, incoming leg creates a pre-filled TRANSFER without mutating approved draft
        val leg1Approved = repo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.android.mms",
                postedAt = baseTime + 1_200_000L,
                title = "AD-HDFCBK",
                text = "Sent Rs.750.00 From HDFC Bank A/C *9642 To KARTIK KIRAN DESHPANDE Ref 333333333333"
            )
        ) as CaptureResult.Created
        assertTrue(repo.approveDraft(leg1Approved.draft.id, fallbackDefaultAccountId = hdfc.id) is ApproveResult.Approved)

        val leg2AfterApproval = repo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 1_220_000L,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹750 from KARTIK KIRAN DESHPANDE in your slice bank a/c xx7164."
            )
        )
        assertTrue(leg2AfterApproval is CaptureResult.Created)
        val createdTransfer = (leg2AfterApproval as CaptureResult.Created).draft
        assertEquals(TransactionType.TRANSFER, createdTransfer.type)
        assertEquals(hdfc.id, createdTransfer.matchedAccountId)
        assertEquals(slice.id, createdTransfer.destinationAccountId)
        // Approved leg 1 stayed untouched as EXPENSE/APPROVED
        val preservedApproved = localDb.pendingTransactions().getById(leg1Approved.draft.id)!!
        assertEquals(PendingTransactionStatus.APPROVED, preservedApproved.status)
        assertEquals(TransactionType.EXPENSE, preservedApproved.type)
    }

    @Test
    fun selfTransfer_approvingPairedTransferUpdatesBothBalancesAndMigration18To19Valid() = runBlocking {
        val baseTime = 1_700_080_000_000L
        val (localDb, hdfc, slice) = createSelfTransferEnv()
        val repo = NotificationDraftRepository(localDb, KeywordDictionary.load(null), FinanceRepository(localDb))

        val r1 = repo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.android.mms",
                postedAt = baseTime,
                title = "AD-HDFCBK",
                text = "Sent Rs.2.00 From HDFC Bank A/C *9642 To KARTIK KIRAN DESHPANDE Ref 133602714152"
            )
        ) as CaptureResult.Created
        val r2 = repo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 10_000L,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹2 from KARTIK KIRAN DESHPANDE in your slice bank a/c xx7164."
            )
        ) as CaptureResult.Merged

        assertEquals(r1.draft.id, r2.draft.id)
        val approved = repo.approveDraft(r2.draft.id)
        assertTrue(approved is ApproveResult.Approved)

        val savedTx = localDb.transactionsList.single()
        assertEquals(TransactionType.TRANSFER, savedTx.type)
        assertEquals(200L, savedTx.amountPaise)
        assertEquals(0L, savedTx.categoryId)
        assertEquals(hdfc.id, savedTx.accountId)
        assertEquals(slice.id, savedTx.destinationAccountId)
        assertEquals(25_000_00L - 200L, localDb.accounts().getById(hdfc.id)!!.balancePaise)
        assertEquals(10_000_00L + 200L, localDb.accounts().getById(slice.id)!!.balancePaise)

        // Room v18 -> v19 migration, entity columns, & schema version checks
        val dbSource = listOf(
            File("src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt"),
            File("app/src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt")
        ).first { it.exists() }.readText()
        val declaredVersion = Regex("""version\s*=\s*(\d+)""").find(dbSource)?.groupValues?.get(1)?.toIntOrNull()
        assertTrue("SpendTrackDatabase must declare version >= 19", declaredVersion != null && declaredVersion >= 19)
        val entityFields = PendingTransactionEntity::class.java.declaredFields.map { it.name }.toSet()
        assertTrue(entityFields.contains("destinationAccountId"))
        assertTrue(entityFields.contains("secondarySourcePackage"))

        assertEquals(18, DatabaseProvider.MIGRATION_18_19.startVersion)
        assertEquals(19, DatabaseProvider.MIGRATION_18_19.endVersion)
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
        DatabaseProvider.MIGRATION_18_19.migrate(fakeSqlite)
        assertTrue(executedSql.any { it.contains("ALTER TABLE `pending_transactions` ADD COLUMN `secondarySourcePackage` TEXT") })

        // Preferences parser & compact source badge helper checks
        assertEquals(
            setOf("Kartik Kiran Deshpande", "Kartik Deshpande"),
            NotificationAutoDraftPreferences.parseSelfTransferNames(" Kartik  Kiran Deshpande , Kartik Deshpande ")
        )
        assertEquals("Messages", AllowlistedApps.compactDisplayName("com.android.mms"))
        assertEquals("Messages + Slice", AllowlistedApps.mergedSourceDisplayName("com.android.mms", "indwin.c3.shareapp"))
    }

    @Test
    fun selfTransfer_uiContractsSettingsTitleCaseAndDraftCardRouteLabels() {
        val screensSource = listOf(
            File("src/main/java/com/spendtrack/app/ui/notifications/NotificationDraftScreens.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/notifications/NotificationDraftScreens.kt")
        ).first { it.exists() }.readText()
        val addTxSource = listOf(
            File("src/main/java/com/spendtrack/app/ui/transactions/AddTransactionScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/transactions/AddTransactionScreen.kt")
        ).first { it.exists() }.readText()
        val appSource = listOf(
            File("src/main/java/com/spendtrack/app/ui/SpendTrackApp.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/SpendTrackApp.kt")
        ).first { it.exists() }.readText()

        assertTrue(screensSource.contains("Self-Transfer Detection"))
        assertTrue(screensSource.contains("Your Name (Self-Transfer Detection)"))
        assertTrue(screensSource.contains("weight(1f, fill = false)"))
        assertTrue(screensSource.contains("softWrap = false"))
        assertTrue(screensSource.contains("Select source →"))
        assertTrue(screensSource.contains("→ Select destination"))
        assertTrue(screensSource.contains("From Account"))
        assertTrue(screensSource.contains("To Account"))
        assertTrue(addTxSource.contains("Select source account"))
        assertTrue(addTxSource.contains("Select destination account"))
        assertTrue(appSource.contains("draftRequiresEditorBeforeApproval"))
    }

    // =========================================================================
    // In-Memory SpendTrackDatabase for Notification Draft Integration Tests
    // =========================================================================
    private class InMemoryDraftDatabase : SpendTrackDatabase() {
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
            override suspend fun getEpochDaysByIds(ids: List<Long>): List<TransactionEpochDay> =
                transactionsList.filter { it.deletedAt == null && it.id in ids }.map { TransactionEpochDay(it.id, it.dateEpochDay) }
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
        override val isOpen: Boolean = true
        override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = dummyHelper
        override fun createInvalidationTracker(): InvalidationTracker =
            InvalidationTracker(this, emptyMap(), emptyMap(), "accounts")
        override fun clearAllTables() {}
    }
}
