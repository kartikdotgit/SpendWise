package com.spendtrack.app.notifications

import com.spendtrack.app.data.local.*
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAndEmailParsersTest {

    @Test
    fun allowlistedAppsAndSignalNormalization_routeChannelsAndScoreConfidence() {
        assertTrue(AllowlistedApps.isAllowlisted("com.google.android.apps.messaging"))
        assertTrue(AllowlistedApps.isAllowlisted("com.google.android.apps.nbu.paisa.user"))
        assertTrue(AllowlistedApps.isAllowlisted("com.google.android.gm"))
        assertFalse(AllowlistedApps.isAllowlisted("com.whatsapp"))
        assertTrue(AllowlistedApps.isAllowlisted("com.custom.bank", setOf("com.custom.bank")))

        assertEquals(NotificationSourceChannel.SMS_NOTIFICATION, AllowlistedApps.channelForPackage("com.google.android.apps.messaging"))
        assertEquals(NotificationSourceChannel.EMAIL_NOTIFICATION, AllowlistedApps.channelForPackage("com.google.android.gm"))
        assertEquals(NotificationSourceChannel.BANK_UPI_APP, AllowlistedApps.channelForPackage("com.phonepe.app"))

        val csv = NotificationSourceChannel.canonicalCsv(
            listOf(NotificationSourceChannel.SMS_NOTIFICATION, NotificationSourceChannel.BANK_UPI_APP, NotificationSourceChannel.SMS_NOTIFICATION),
        )
        assertEquals("App + SMS", NotificationSourceChannel.displayLabel(csv))

        assertEquals("624833100001", SignalNormalization.normalizeUpiReference(" 624833100001 "))
        assertEquals("UTR99AB12", SignalNormalization.normalizeUpiReference(" utr99ab12 "))
        assertNull(SignalNormalization.normalizeUpiReference("   "))
        assertTrue(SignalNormalization.isTwelveDigitRrn("624833100001"))
        assertFalse(SignalNormalization.isTwelveDigitRrn("UTR123456"))

        val fullScore = SignalNormalization.computeConfidenceScore(
            amountPaise = 250_00L,
            resolvedAccountId = 1L,
            accountLast4 = "9001",
            upiReference = "624833100001",
            isGenericMerchant = false,
            isRawVpaMerchant = false,
        )
        val genericScore = SignalNormalization.computeConfidenceScore(
            amountPaise = 250_00L,
            resolvedAccountId = null,
            accountLast4 = null,
            upiReference = null,
            isGenericMerchant = true,
            isRawVpaMerchant = false,
        )
        assertEquals(100, fullScore)
        assertEquals(60, genericScore)
    }

    @Test
    fun offlineTransactionParser_enforcesNoiseGatesAndParsesBankCardAndUpiAlerts() {
        val hdfc = TestFixtures.account(id = 1L, name = "HDFC Savings", bank = "HDFC", maskedNumber = "9001")
        val card = TestFixtures.account(id = 2L, name = "ICICI Coral", bank = "ICICI", maskedNumber = "4002", isCreditCard = true)
        val sbi = TestFixtures.account(id = 3L, name = "SBI Savings", bank = "SBI", maskedNumber = "7788")
        val accounts = listOf(hdfc, card, sbi)

        // Noise gates
        assertTrue(
            OfflineTransactionParser.parse(
                TestFixtures.capturedNotification("WhatsApp", "Paid Rs 500", sourcePackage = "com.whatsapp"),
                accounts,
            ) is ParseOutcome.Ignored,
        )
        val otpOutcome = OfflineTransactionParser.parse(
            TestFixtures.capturedNotification("HDFC Bank", "Your OTP for Rs 500 txn is 482910. Do not share."),
            accounts,
        )
        assertEquals(RejectionReason.OTP_OR_AUTH, (otpOutcome as ParseOutcome.Ignored).reason)

        val promoOutcome = OfflineTransactionParser.parse(
            TestFixtures.capturedNotification("CRED", "Win up to Rs 1000 cashback offer! Apply now"),
            accounts,
        )
        assertEquals(RejectionReason.PROMOTIONAL_OFFER, (promoOutcome as ParseOutcome.Ignored).reason)

        val mandateOutcome = OfflineTransactionParser.parse(
            TestFixtures.capturedNotification(
                "PhonePe",
                "Swiggy requested Rs 450.00 on PhonePe. Approve to pay.",
                sourcePackage = "com.phonepe.app",
            ),
            accounts,
        )
        assertEquals(RejectionReason.PAYMENT_REQUEST_OR_MANDATE, (mandateOutcome as ParseOutcome.Ignored).reason)

        val failedOutcome = OfflineTransactionParser.parse(
            TestFixtures.capturedNotification("HDFC Bank", "Rs 500.00 transaction declined due to insufficient balance"),
            accounts,
        )
        assertEquals(RejectionReason.FAILED_OR_REVERSED, (failedOutcome as ParseOutcome.Ignored).reason)

        // Reversal with explicit credited cue IS parsed as income
        val reversalCredit = OfflineTransactionParser.parse(
            TestFixtures.capturedNotification(
                "HDFC Bank",
                "Rs 320.50 reversed and credited back to A/c XX9001 for order 12345. Ref 624833100009 Avl Bal Rs 9,500.00",
            ),
            accounts,
        ) as ParseOutcome.Parsed
        assertEquals(320_50L, reversalCredit.transaction.amountPaise)
        assertEquals(TransactionType.INCOME, reversalCredit.transaction.type)
        assertEquals(hdfc.id, reversalCredit.transaction.matchedAccountId)

        // Credit card spend routes to Coral Card
        val ccSpend = OfflineTransactionParser.parse(
            TestFixtures.capturedNotification(
                "ICICI Bank",
                "INR 1,273.15 spent on ICICI Bank Credit Card ending 4002 at Sample Supermart on 08-Dec-26. Avl Limit Rs 88,000",
            ),
            accounts,
        ) as ParseOutcome.Parsed
        assertEquals(1_273_15L, ccSpend.transaction.amountPaise)
        assertEquals(TransactionType.EXPENSE, ccSpend.transaction.type)
        assertEquals(card.id, ccSpend.transaction.matchedAccountId)

        // Self transfer & Slice Atom internal transfer detection
        val sliceMain = TestFixtures.account(id = 4L, name = "Slice Savings", bank = "Slice", maskedNumber = "0333")
        val sliceAtom = TestFixtures.account(
            id = 5L,
            name = "Emergency Fund",
            bank = "Slice",
            isSliceAtom = true,
            parentAccountId = sliceMain.id,
        )
        val atomTransfer = OfflineTransactionParser.parse(
            TestFixtures.capturedNotification(
                "slice",
                "Rs.484.00 transferred from Slice A/c XX0333 to Emergency Fund atom. Ref 691515003001",
                sourcePackage = "indwin.c3.shareapp",
            ),
            listOf(sliceMain, sliceAtom),
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.TRANSFER, atomTransfer.transaction.type)
        assertEquals(sliceMain.id, atomTransfer.transaction.matchedAccountId)
        assertEquals(sliceAtom.id, atomTransfer.transaction.destinationAccountId)
    }

    @Test
    fun emailNotificationParser_ignoresNoiseAndSubTextAndParsesHdfcAndCardEmails() {
        val hdfc = TestFixtures.account(id = 1L, name = "HDFC", bank = "HDFC", maskedNumber = "9001")
        val coral = TestFixtures.account(id = 2L, name = "ICICI Coral", bank = "ICICI", maskedNumber = "4002", isCreditCard = true)
        val accounts = listOf(hdfc, coral)

        // Email group summary & e-statement ignored
        assertTrue(
            EmailNotificationParser.parse(
                TestFixtures.capturedNotification("HDFC Bank", "Your monthly statement is ready", sourcePackage = "com.google.android.gm"),
                accounts,
            ) is EmailParseOutcome.Ignored,
        )

        // Missing preview detection when Gmail hides body (e.g. only "1 new message")
        val hiddenPreview = EmailNotificationParser.parse(
            TestFixtures.capturedNotification(
                title = "HDFC Bank InstaAlerts",
                text = "You have a new message",
                bigText = "",
                subText = "owner.personal@example.com",
                sourcePackage = "com.google.android.gm",
            ),
            accounts,
        )
        assertTrue(hiddenPreview is EmailParseOutcome.MissingPreview || hiddenPreview is EmailParseOutcome.Ignored)

        // HDFC VPA email: subText contains owner's email address and must NEVER become merchant/VPA
        val parsedHdfc = EmailNotificationParser.parse(
            TestFixtures.capturedNotification(
                title = "HDFC Bank InstaAlerts",
                text = "Alert: Update on your HDFC Bank A/c XX9001",
                bigText = "Dear Customer, Rs.350.00 has been debited from account 9001 to VPA swiggy@icici Swiggy Instamart on 08-12-26. UPI transaction reference number is 624860450004.",
                subText = "myprivateaddress@gmail.com",
                sourcePackage = "com.google.android.gm",
            ),
            accounts,
        ) as EmailParseOutcome.Parsed
        assertEquals(350_00L, parsedHdfc.signal.amountPaise)
        assertEquals(TransactionType.EXPENSE, parsedHdfc.signal.transactionType)
        assertEquals(hdfc.id, parsedHdfc.signal.resolvedAccountId)
        assertEquals("swiggy@icici", parsedHdfc.signal.vpa)
        assertEquals("624860450004", parsedHdfc.signal.upiReference)
        assertFalse(parsedHdfc.signal.merchantName.contains("myprivateaddress", ignoreCase = true))

        // ICICI card spend email
        val parsedCard = EmailNotificationParser.parse(
            TestFixtures.capturedNotification(
                title = "ICICI Bank Credit Card",
                text = "Transaction alert for your ICICI Bank Credit Card",
                bigText = "Your ICICI Bank Credit Card XX4002 has been used for a transaction of INR 2,150.00 at Amazon India on Dec 08, 2026.",
                subText = "myprivateaddress@gmail.com",
                sourcePackage = "com.google.android.gm",
            ),
            accounts,
        ) as EmailParseOutcome.Parsed
        assertEquals(215_000L, parsedCard.signal.amountPaise)
        assertEquals(TransactionType.EXPENSE, parsedCard.signal.transactionType)
        assertEquals(coral.id, parsedCard.signal.resolvedAccountId)
    }

    @Test
    fun creditCuesWinOverGenericPurchaseWordingAndUpcomingMandatesAreIgnored() {
        val accounts = listOf(TestFixtures.account(id = 1L, name = "HDFC Savings", bank = "HDFC", maskedNumber = "9001"))
        val credit = "Rs 650 credited to A/c XX9001 for a purchase you paid last week."
        val debit = "Rs 650 debited from A/c XX9001 and credited to North Cafe."
        val mandate = "Per RBI guidelines, Rs 650 will be debited from A/c XX9001 tomorrow for your AutoPay mandate."
        val sms = { body: String ->
            OfflineTransactionParser.parse(TestFixtures.capturedNotification("HDFC Bank", body), accounts)
        }
        val email = { body: String ->
            EmailNotificationParser.parse(
                TestFixtures.capturedNotification(
                    title = "HDFC Bank InstaAlerts",
                    text = "Transaction alert",
                    bigText = body,
                    sourcePackage = "com.google.android.gm",
                ),
                accounts,
            )
        }

        assertEquals(TransactionType.INCOME, (sms(credit) as ParseOutcome.Parsed).transaction.type)
        assertEquals(TransactionType.INCOME, (email(credit) as EmailParseOutcome.Parsed).signal.transactionType)
        assertEquals(TransactionType.EXPENSE, (sms(debit) as ParseOutcome.Parsed).transaction.type)
        assertEquals(TransactionType.EXPENSE, (email(debit) as EmailParseOutcome.Parsed).signal.transactionType)
        assertEquals(RejectionReason.PAYMENT_REQUEST_OR_MANDATE, (sms(mandate) as ParseOutcome.Ignored).reason)
        assertEquals(RejectionReason.PAYMENT_REQUEST_OR_MANDATE, (email(mandate) as EmailParseOutcome.Ignored).reason)
    }

    @Test
    fun merchantCategoryMatcher_resolvesTier1LearnedRulesBeforeTier2Keywords() = runTest {
        val db = FakeSpendTrackDatabase()
        val cats = TestFixtures.seedStandardCategories(db).values.toList()
        val dict = KeywordDictionary.load(null)
        val matcher = MerchantCategoryMatcher(dict)

        // Tier 2 dictionary matches "swiggy" even with "via Google Pay" tail stripped
        val swiggySuggestion = matcher.resolveSuggestion(
            merchantName = "Swiggy",
            rawText = "Paid Rs 250 to Swiggy via Google Pay",
            type = TransactionType.EXPENSE,
            categories = cats,
            merchantRuleDao = db.merchantRules(),
        )
        assertEquals(CategoryMatchSource.KEYWORD_DICTIONARY, swiggySuggestion.source)
        assertEquals("Food and Dining", swiggySuggestion.categoryName)

        // Save Tier 1 learned rule overriding Swiggy -> Groceries
        val groceriesCat = cats.first { it.name == "Groceries" && !it.isIncomeCategory }
        db.merchantRules().upsert(
            MerchantRuleEntity(
                normalizedMerchant = MerchantRuleNormalizer.normalizeKey("Swiggy"),
                categoryId = groceriesCat.id,
                defaultType = TransactionType.EXPENSE,
                lastUpdatedAt = TestFixtures.FIXED_NOW_MS,
            ),
        )
        val learnedSuggestion = matcher.resolveSuggestion(
            merchantName = "Swiggy",
            rawText = "Paid Rs 250 to Swiggy",
            type = TransactionType.EXPENSE,
            categories = cats,
            merchantRuleDao = db.merchantRules(),
        )
        assertEquals(CategoryMatchSource.LEARNED_RULE, learnedSuggestion.source)
        assertEquals(groceriesCat.id, learnedSuggestion.categoryId)

        // Transfer learned rule returns learnedType = TRANSFER with null category
        db.merchantRules().upsert(
            MerchantRuleEntity(
                normalizedMerchant = "brokerage",
                categoryId = 0L,
                defaultType = TransactionType.TRANSFER,
                lastUpdatedAt = TestFixtures.FIXED_NOW_MS,
            ),
        )
        val transferSuggestion = matcher.resolveSuggestion(
            merchantName = "Brokerage",
            rawText = "Paid Brokerage",
            type = TransactionType.EXPENSE,
            categories = cats,
            merchantRuleDao = db.merchantRules(),
        )
        assertEquals(CategoryMatchSource.LEARNED_RULE, transferSuggestion.source)
        assertEquals(TransactionType.TRANSFER, transferSuggestion.learnedType)
        assertNull(transferSuggestion.categoryId)
    }
}
