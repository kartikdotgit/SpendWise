package com.spendtrack.app

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.notifications.*
import com.spendtrack.app.ui.notifications.draftRequiresEditorBeforeApproval
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.util.concurrent.Executor

class SliceAtomFeatureTest {

    private lateinit var db: InMemorySliceAtomDatabase
    private lateinit var financeRepository: FinanceRepository
    private lateinit var draftRepository: NotificationDraftRepository

    private lateinit var sliceAtomPocket: AccountEntity
    private lateinit var secondSliceAtomPocket: AccountEntity
    private lateinit var mainSliceSavings: AccountEntity
    private lateinit var sliceCreditCard: AccountEntity
    private lateinit var hdfcSavings: AccountEntity

    private lateinit var catFood: CategoryEntity
    private lateinit var catOther: CategoryEntity
    private lateinit var catInterest: CategoryEntity
    private lateinit var catOtherIncome: CategoryEntity

    @Before
    fun setUp() {
        db = InMemorySliceAtomDatabase()
        financeRepository = FinanceRepository(db)
        draftRepository = NotificationDraftRepository(
            database = db,
            dictionary = KeywordDictionary.load(null),
            financeRepository = financeRepository,
            selfTransferNamesProvider = { setOf("Kartik Kiran Deshpande") }
        )

        // Intentionally insert Slice Atom pockets BEFORE the main Slice savings account to prove
        // resolution ordering cannot cause external alerts to land in a Slice Atom pocket.
        sliceAtomPocket = AccountEntity(
            id = 1L,
            name = "Slice Atom Emergency Fund",
            bank = "Slice",
            maskedNumber = "7164",
            balancePaise = 25_000_00L,
            interestRateBps = 550,
            interestCreditFrequency = InterestCreditFrequency.DAILY.name,
            isSliceAtom = true,
            parentAccountId = 3L
        )
        secondSliceAtomPocket = AccountEntity(
            id = 2L,
            name = "Slice Atom Travel Fund",
            bank = "Slice",
            maskedNumber = "9012",
            balancePaise = 10_000_00L,
            isSliceAtom = true,
            parentAccountId = 3L
        )
        mainSliceSavings = AccountEntity(
            id = 3L,
            name = "Slice SFB",
            bank = "Slice",
            maskedNumber = "7164",
            balancePaise = 50_000_00L,
            interestRateBps = 550,
            interestCreditFrequency = InterestCreditFrequency.DAILY.name,
            isSliceAtom = false,
            parentAccountId = null
        )
        sliceCreditCard = AccountEntity(
            id = 4L,
            name = "Slice Credit Card",
            bank = "Slice",
            maskedNumber = "8888",
            balancePaise = 2_000_00L,
            isCreditCard = true,
            creditLimitPaise = 100_000_00L
        )
        hdfcSavings = AccountEntity(
            id = 5L,
            name = "HDFC Savings",
            bank = "HDFC",
            maskedNumber = "4831",
            balancePaise = 80_000_00L
        )
        db.seedAccounts(
            listOf(sliceAtomPocket, secondSliceAtomPocket, mainSliceSavings, sliceCreditCard, hdfcSavings)
        )

        catFood = CategoryEntity(id = 1L, name = "Food")
        catOther = CategoryEntity(id = 2L, name = "Other", isSystemFallback = true)
        catInterest = CategoryEntity(id = 3L, name = "Interest", isIncomeCategory = true)
        catOtherIncome = CategoryEntity(id = 4L, name = "Other income", isIncomeCategory = true, isSystemFallback = true)
        db.seedCategories(listOf(catFood, catOther, catInterest, catOtherIncome))
    }

    // =========================================================================
    // 1. External Slice Alerts & Parser Resolution
    // =========================================================================

    @Test
    fun externalSliceCreditsAndDebits_alwaysResolveToMainSliceNeverAtom() {
        val accounts = db.accountsList.toList()
        val baseTime = 1_733_500_000_000L

        // 1. Slice app external UPI credit (with both Atom and Main matching last4 7164)
        val sliceAppCredit = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹1,500 from RAHUL SHARMA in your slice bank a/c xx7164. Ref 611122233344"
            ),
            accounts = accounts
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.INCOME, sliceAppCredit.transaction.type)
        assertEquals(mainSliceSavings.id, sliceAppCredit.transaction.matchedAccountId)

        // 2. Slice app external UPI debit
        val sliceAppDebit = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 1_000L,
                title = "Slice SFB",
                text = "Rs. 249.00 debited from Slice SFB A/c XX7164 on 06-12-26 to ZOMATO. UPI Ref 611122233345"
            ),
            accounts = accounts
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.EXPENSE, sliceAppDebit.transaction.type)
        assertEquals(mainSliceSavings.id, sliceAppDebit.transaction.matchedAccountId)

        // 3. BHIM external Slice credit
        val bhimCredit = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "in.org.npci.upiapp",
                postedAt = baseTime + 2_000L,
                title = "BHIM",
                text = "Received ₹750.00 in Slice SFB A/c XX7164 from AMIT VERMA. UPI Ref 611122233346"
            ),
            accounts = accounts
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.INCOME, bhimCredit.transaction.type)
        assertEquals(mainSliceSavings.id, bhimCredit.transaction.matchedAccountId)

        // 4. Google Pay external Slice debit
        val gpayDebit = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = baseTime + 3_000L,
                title = "Google Pay",
                text = "Paid ₹320.00 to Swiggy using Slice SFB **7164. UPI Ref 611122233347"
            ),
            accounts = accounts
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.EXPENSE, gpayDebit.transaction.type)
        assertEquals(mainSliceSavings.id, gpayDebit.transaction.matchedAccountId)

        // 5. SMS external Slice credit
        val smsCredit = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = baseTime + 4_000L,
                title = "AD-SLICEB",
                text = "Rs. 1,250.00 credited to Slice SFB A/c XX7164 on 06-12-26 from SOURAV. UPI Ref 611122233348"
            ),
            accounts = accounts
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.INCOME, smsCredit.transaction.type)
        assertEquals(mainSliceSavings.id, smsCredit.transaction.matchedAccountId)

        // 6. Email external Slice credit
        val emailCredit = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = baseTime + 5_000L,
                title = "slice small finance bank",
                text = "You received ₹500.00",
                bigText = "You've received ₹500.00 in your slice SFB account XX7164 from AMIT SHARMA (amit@slc). RRN: 611122233349."
            ),
            accounts = accounts
        ) as EmailParseOutcome.Parsed
        assertEquals(TransactionType.INCOME, emailCredit.signal.transactionType)
        assertEquals(mainSliceSavings.id, emailCredit.signal.resolvedAccountId)
        assertNull(emailCredit.signal.destinationAccountId)
    }

    @Test
    fun externalSliceCredit_whenOnlySliceAtomExists_returnsNullMatchedAccountId() {
        val atomOnlyAccounts = listOf(sliceAtomPocket, sliceCreditCard, hdfcSavings)
        val baseTime = 1_733_510_000_000L

        val sliceAppCredit = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹1,500 from RAHUL SHARMA in your slice bank a/c xx7164. Ref 622233344455"
            ),
            accounts = atomOnlyAccounts
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.INCOME, sliceAppCredit.transaction.type)
        assertNull("Slice Atom must never absorb external Slice credits", sliceAppCredit.transaction.matchedAccountId)

        val emailCredit = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = baseTime + 1_000L,
                title = "slice small finance bank",
                text = "You received ₹500.00",
                bigText = "You've received ₹500.00 in your slice SFB account XX7164 from AMIT SHARMA (amit@slc). RRN: 622233344456."
            ),
            accounts = atomOnlyAccounts
        ) as EmailParseOutcome.Parsed
        assertNull("Email parser must not resolve external credit to Slice Atom", emailCredit.signal.resolvedAccountId)
    }

    @Test
    fun externalHdfcToSliceSelfTransfer_andCorporateAtomMerchant_handledSafely() {
        val accounts = db.accountsList.toList()
        val baseTime = 1_733_520_000_000L

        // External HDFC -> Slice self-transfer must land on Main Slice, never Slice Atom
        val hdfcToVpaSelfEmail = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = baseTime,
                title = "HDFC Bank InstaAlerts",
                text = "You have done a UPI txn",
                bigText = "Rs. 2,500.00 has been debited from account **4831 to VPA kartik@slc KARTIK KIRAN DESHPANDE on 06-12-26. Ref 633344455566."
            ),
            accounts = accounts,
            selfTransferNames = setOf("Kartik Kiran Deshpande")
        ) as EmailParseOutcome.Parsed
        assertEquals(TransactionType.TRANSFER, hdfcToVpaSelfEmail.signal.transactionType)
        assertEquals(hdfcSavings.id, hdfcToVpaSelfEmail.signal.resolvedAccountId)
        assertNotEquals(sliceAtomPocket.id, hdfcToVpaSelfEmail.signal.destinationAccountId)

        val hdfcToExplicitSliceEmail = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = baseTime + 1_000L,
                title = "HDFC Bank InstaAlerts",
                text = "Funds Transfer Alert",
                bigText = "Rs. 2,500.00 debited from HDFC Bank account **4831 to Slice SFB account XX7164 on 06-12-26. Ref 633344455568."
            ),
            accounts = accounts,
            selfTransferNames = setOf("Kartik Kiran Deshpande")
        ) as EmailParseOutcome.Parsed
        assertEquals(TransactionType.TRANSFER, hdfcToExplicitSliceEmail.signal.transactionType)
        assertEquals(hdfcSavings.id, hdfcToExplicitSliceEmail.signal.resolvedAccountId)
        assertEquals(mainSliceSavings.id, hdfcToExplicitSliceEmail.signal.destinationAccountId)

        // Corporate merchant "Atom Technologies" must NOT be confused with a Slice Atom internal transfer
        val atomTechCredit = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 2_000L,
                title = "Slice SFB",
                text = "Rs. 999.00 credited to Slice SFB A/c XX7164 from ATOM TECHNOLOGIES PVT LTD. Ref 633344455567"
            ),
            accounts = accounts
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.INCOME, atomTechCredit.transaction.type)
        assertEquals(mainSliceSavings.id, atomTechCredit.transaction.matchedAccountId)
        assertNull(atomTechCredit.transaction.destinationAccountId)
    }

    // =========================================================================
    // 2. Internal Slice Self-Transfers & Fusion Pairing
    // =========================================================================

    @Test
    fun internalSliceSelfTransfers_mainToAtomAndAtomToMain_resolveCleanly() {
        val accounts = db.accountsList.toList()
        val baseTime = 1_733_530_000_000L

        // Push / SMS: Main Slice -> Slice Atom Emergency Fund
        val mainToAtom = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime,
                title = "slice",
                text = "Rs. 5,000.00 transferred from Slice SFB A/c XX7164 to Slice Atom Emergency Fund. Ref 644455566677"
            ),
            accounts = accounts
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.TRANSFER, mainToAtom.transaction.type)
        assertEquals(mainSliceSavings.id, mainToAtom.transaction.matchedAccountId)
        assertEquals(sliceAtomPocket.id, mainToAtom.transaction.destinationAccountId)

        // Push / SMS: Slice Atom Emergency Fund -> Main Slice
        val atomToMain = OfflineTransactionParser.parse(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = baseTime + 5_000L,
                title = "slice",
                text = "Rs. 2,000.00 withdrawn from Slice Atom Emergency Fund to Slice SFB A/c XX7164. Ref 644455566678"
            ),
            accounts = accounts
        ) as ParseOutcome.Parsed
        assertEquals(TransactionType.TRANSFER, atomToMain.transaction.type)
        assertEquals(sliceAtomPocket.id, atomToMain.transaction.matchedAccountId)
        assertEquals(mainSliceSavings.id, atomToMain.transaction.destinationAccountId)

        // Email: Internal Main Slice -> Slice Atom Travel Fund
        val emailInternalTransfer = EmailNotificationParser.parse(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.gm",
                postedAt = baseTime + 10_000L,
                title = "slice small finance bank",
                text = "Transfer to Slice Atom Travel Fund successful",
                bigText = "Hi Kartik, ₹3,000.00 moved from slice SFB A/c XX7164 to Slice Atom Travel Fund. Ref 644455566679."
            ),
            accounts = accounts
        ) as EmailParseOutcome.Parsed
        assertEquals(TransactionType.TRANSFER, emailInternalTransfer.signal.transactionType)
        assertEquals(mainSliceSavings.id, emailInternalTransfer.signal.resolvedAccountId)
        assertEquals(secondSliceAtomPocket.id, emailInternalTransfer.signal.destinationAccountId)
    }

    @Test
    fun fusionOppositeLegPairing_allowsMainSliceToAtom_andBlocksNonSliceToAtom() = runBlocking {
        val t0 = 1_733_540_000_000L

        // Leg 1: Main Slice debit for internal Slice Atom Emergency Fund transfer
        val leg1 = draftRepository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = t0,
                title = "AD-SLICEB",
                text = "Rs. 4,000.00 debited from Slice SFB A/c XX7164 to Slice Atom Emergency Fund. Ref 655566677788"
            )
        )
        assertTrue(leg1 is CaptureResult.Created)
        val firstDraft = (leg1 as CaptureResult.Created).draft
        assertEquals(TransactionType.TRANSFER, firstDraft.type)
        assertEquals(mainSliceSavings.id, firstDraft.matchedAccountId)
        assertEquals(sliceAtomPocket.id, firstDraft.destinationAccountId)

        // Separate scenario: Non-Slice HDFC debit mentioning Slice Atom Emergency Fund must NOT set Slice Atom as destination
        val hdfcDebit = draftRepository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.messaging",
                postedAt = t0 + 300_000L,
                title = "AD-HDFCBK",
                text = "Rs. 4,000.00 debited from HDFC A/c XX4831 to Slice Atom Emergency Fund. Ref 655566677789"
            )
        ) as CaptureResult.Created
        assertNotEquals(
            "HDFC cannot transfer directly into a Slice Atom pocket",
            sliceAtomPocket.id,
            hdfcDebit.draft.destinationAccountId
        )

        // Leg 1b: Simulated pre-existing Main Slice debit + incoming internal Slice Atom credit notification
        // with matching amount & UTR pairs cleanly into TRANSFER(Main Slice -> Slice Atom).
        val standaloneMainDebitId = db.pendingTransactions().insert(
            PendingTransactionEntity(
                amountPaise = 1_200_00L,
                type = TransactionType.EXPENSE,
                merchantName = "Slice Transfer",
                matchedAccountId = mainSliceSavings.id,
                sourcePackage = "com.google.android.apps.messaging",
                rawTitle = "AD-SLICEB",
                rawText = "Rs. 1,200.00 debited from Slice SFB A/c XX7164",
                postedAt = t0 + 600_000L,
                utrOrRef = "655566677790"
            )
        )
        val pairedSecondLeg = draftRepository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = t0 + 610_000L,
                title = "slice",
                text = "Rs. 1,200.00 transferred from Slice SFB A/c XX7164 to Slice Atom Emergency Fund. Ref 655566677790"
            )
        )
        assertTrue("Expected second leg to fuse/pair into standalone Main Slice debit", pairedSecondLeg is CaptureResult.Merged)
        val fusedAtomTransfer = (pairedSecondLeg as CaptureResult.Merged).draft
        assertEquals(standaloneMainDebitId, fusedAtomTransfer.id)
        assertEquals(TransactionType.TRANSFER, fusedAtomTransfer.type)
        assertEquals(mainSliceSavings.id, fusedAtomTransfer.matchedAccountId)
        assertEquals(sliceAtomPocket.id, fusedAtomTransfer.destinationAccountId)

        // Verify HDFC debit + external Slice credit pairs HDFC -> Main Slice, NEVER HDFC -> Slice Atom
        db.pendingTransactions().clear()
        val standaloneHdfcDebitId = db.pendingTransactions().insert(
            PendingTransactionEntity(
                amountPaise = 1_200_00L,
                type = TransactionType.EXPENSE,
                merchantName = "HDFC Transfer",
                matchedAccountId = hdfcSavings.id,
                sourcePackage = "com.google.android.apps.messaging",
                rawTitle = "AD-HDFCBK",
                rawText = "Rs. 1,200.00 debited from HDFC XX4831",
                postedAt = t0 + 700_000L,
                utrOrRef = "655566677791"
            )
        )
        val externalSliceCreditPairing = draftRepository.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = t0 + 705_000L,
                title = "UPI payment received!",
                text = "You\u2019ve got ₹1,200 from KARTIK KIRAN DESHPANDE in your slice bank a/c xx7164. Ref 655566677791"
            )
        )
        assertTrue(externalSliceCreditPairing is CaptureResult.Merged)
        val pairedHdfcTransfer = (externalSliceCreditPairing as CaptureResult.Merged).draft
        assertEquals(standaloneHdfcDebitId, pairedHdfcTransfer.id)
        assertEquals(TransactionType.TRANSFER, pairedHdfcTransfer.type)
        assertEquals(hdfcSavings.id, pairedHdfcTransfer.matchedAccountId)
        assertEquals(mainSliceSavings.id, pairedHdfcTransfer.destinationAccountId)
        assertNotEquals(sliceAtomPocket.id, pairedHdfcTransfer.destinationAccountId)
    }

    // =========================================================================
    // 3. Policy, Repository, Interest Engine & Draft Guardrails
    // =========================================================================

    @Test
    fun policyAndRepository_enforceSliceAtomTransactionRules() = runBlocking {
        // Policy direct matrix
        assertTrue(
            SliceAccountPolicy.canReceiveTransaction(
                target = sliceAtomPocket,
                type = TransactionType.TRANSFER,
                sourceAccount = mainSliceSavings,
                isSystemInterest = false
            )
        )
        assertTrue(
            SliceAccountPolicy.canReceiveTransaction(
                target = sliceAtomPocket,
                type = TransactionType.INCOME,
                sourceAccount = null,
                isSystemInterest = true
            )
        )
        assertFalse(
            SliceAccountPolicy.canReceiveTransaction(
                target = sliceAtomPocket,
                type = TransactionType.INCOME,
                sourceAccount = null,
                isSystemInterest = false
            )
        )
        assertFalse(
            SliceAccountPolicy.canReceiveTransaction(
                target = sliceAtomPocket,
                type = TransactionType.EXPENSE,
                sourceAccount = null,
                isSystemInterest = false
            )
        )
        assertFalse(
            SliceAccountPolicy.canReceiveTransaction(
                target = sliceAtomPocket,
                type = TransactionType.TRANSFER,
                sourceAccount = hdfcSavings,
                isSystemInterest = false
            )
        )
        assertFalse(
            SliceAccountPolicy.canReceiveTransaction(
                target = sliceAtomPocket,
                type = TransactionType.TRANSFER,
                sourceAccount = sliceCreditCard,
                isSystemInterest = false
            )
        )
        assertFalse(
            SliceAccountPolicy.canReceiveTransaction(
                target = sliceAtomPocket,
                type = TransactionType.TRANSFER,
                sourceAccount = secondSliceAtomPocket,
                isSystemInterest = false
            )
        )
        assertFalse(
            SliceAccountPolicy.canReceiveTransaction(
                target = sliceAtomPocket,
                type = TransactionType.TRANSFER,
                sourceAccount = sliceAtomPocket,
                isSystemInterest = false
            )
        )

        val today = LocalDate.of(2026, 12, 6).toEpochDay()

        // 1. Repository allows Main Slice -> Slice Atom TRANSFER
        val validTransferId = financeRepository.addTransaction(
            TransactionEntity(
                amountPaise = 2_000_00L,
                type = TransactionType.TRANSFER,
                categoryId = catOther.id,
                accountId = mainSliceSavings.id,
                destinationAccountId = sliceAtomPocket.id,
                dateEpochDay = today,
                description = "Top up Slice Atom"
            )
        )
        assertTrue(validTransferId > 0L)
        assertEquals(48_000_00L, db.accounts().getById(mainSliceSavings.id)!!.balancePaise)
        assertEquals(27_000_00L, db.accounts().getById(sliceAtomPocket.id)!!.balancePaise)

        // 2. Repository allows automated system-generated Slice interest credit
        val interestTxId = financeRepository.postSavingsInterest(
            accountId = sliceAtomPocket.id,
            amountPaise = 4_00L,
            postingDateEpochDay = today
        )
        assertTrue(interestTxId > 0L)
        assertEquals(27_004_00L, db.accounts().getById(sliceAtomPocket.id)!!.balancePaise)

        // 3. Repository rejects external INCOME, EXPENSE, and non-Slice / Atom->Atom TRANSFER into Slice Atom
        assertIllegalArgument {
            financeRepository.addTransaction(
                TransactionEntity(
                    amountPaise = 500_00L,
                    type = TransactionType.INCOME,
                    categoryId = catOtherIncome.id,
                    accountId = sliceAtomPocket.id,
                    dateEpochDay = today,
                    description = "External credit"
                )
            )
        }
        assertIllegalArgument {
            financeRepository.addTransaction(
                TransactionEntity(
                    amountPaise = 500_00L,
                    type = TransactionType.EXPENSE,
                    categoryId = catFood.id,
                    accountId = sliceAtomPocket.id,
                    dateEpochDay = today,
                    description = "Direct spend"
                )
            )
        }
        assertIllegalArgument {
            financeRepository.addTransaction(
                TransactionEntity(
                    amountPaise = 500_00L,
                    type = TransactionType.TRANSFER,
                    categoryId = catOther.id,
                    accountId = hdfcSavings.id,
                    destinationAccountId = sliceAtomPocket.id,
                    dateEpochDay = today,
                    description = "HDFC to Atom"
                )
            )
        }
        assertIllegalArgument {
            financeRepository.addTransaction(
                TransactionEntity(
                    amountPaise = 500_00L,
                    type = TransactionType.TRANSFER,
                    categoryId = catOther.id,
                    accountId = secondSliceAtomPocket.id,
                    destinationAccountId = sliceAtomPocket.id,
                    dateEpochDay = today,
                    description = "Atom to Atom"
                )
            )
        }

        // 4. Draft approval guardrails reject invalid Slice Atom drafts with NeedsAttention
        val invalidDraftId = db.pendingTransactions().insert(
            PendingTransactionEntity(
                amountPaise = 900_00L,
                type = TransactionType.INCOME,
                merchantName = "External Sender",
                matchedAccountId = sliceAtomPocket.id,
                sourcePackage = "indwin.c3.shareapp",
                rawTitle = "Slice SFB",
                rawText = "Credited ₹900",
                postedAt = 1_733_550_000_000L
            )
        )
        val invalidDraft = db.pendingTransactions().getById(invalidDraftId)!!
        assertTrue(draftRequiresEditorBeforeApproval(invalidDraft, db.accountsList))
        val approveResult = draftRepository.approveDraft(invalidDraftId, fallbackDefaultAccountId = mainSliceSavings.id)
        assertTrue("Invalid Slice Atom income draft must require review", approveResult is ApproveResult.NeedsAttention)
    }

    @Test
    fun uiAccountSelectorsAndParentAutoLinking_followSliceAtomPolicy() = runBlocking {
        val accounts = db.accountsList.toList()

        // Income & Expense account pickers exclude Slice Atom pockets
        val incomePickers = SliceAccountPolicy.filterIncomeAccounts(accounts).map { it.id }
        assertFalse(incomePickers.contains(sliceAtomPocket.id))
        assertFalse(incomePickers.contains(secondSliceAtomPocket.id))
        assertTrue(incomePickers.contains(mainSliceSavings.id))

        val expensePickers = SliceAccountPolicy.filterExpenseAccounts(accounts).map { it.id }
        assertFalse(expensePickers.contains(sliceAtomPocket.id))
        assertTrue(expensePickers.contains(mainSliceSavings.id))

        // Transfer destination picker shows Slice Atom ONLY when source is Main Slice savings
        val fromMainSliceDestinations = SliceAccountPolicy.filterTransferDestinationAccounts(accounts, mainSliceSavings).map { it.id }
        assertTrue(fromMainSliceDestinations.contains(sliceAtomPocket.id))
        assertTrue(fromMainSliceDestinations.contains(secondSliceAtomPocket.id))
        assertTrue(fromMainSliceDestinations.contains(hdfcSavings.id))

        val fromHdfcDestinations = SliceAccountPolicy.filterTransferDestinationAccounts(accounts, hdfcSavings).map { it.id }
        assertFalse(fromHdfcDestinations.contains(sliceAtomPocket.id))
        assertFalse(fromHdfcDestinations.contains(secondSliceAtomPocket.id))
        assertTrue(fromHdfcDestinations.contains(mainSliceSavings.id))

        val fromAtomDestinations = SliceAccountPolicy.filterTransferDestinationAccounts(accounts, sliceAtomPocket).map { it.id }
        assertFalse(fromAtomDestinations.contains(secondSliceAtomPocket.id))
        assertTrue(fromAtomDestinations.contains(mainSliceSavings.id))

        // Toggling Mark as Slice Atom via FinanceRepository.updateAccount auto-links parentAccountId;
        // toggling off clears parentAccountId.
        val convertedAccountId = financeRepository.addAccount(
            name = "Slice Goal House",
            isCreditCard = false,
            openingPaise = 0L,
            maskedNumber = "",
            bank = "Slice",
            isSliceAtom = false
        )
        val created = db.accounts().getById(convertedAccountId)!!
        assertFalse(created.isSliceAtom)
        assertNull(created.parentAccountId)

        financeRepository.updateAccount(created.copy(isSliceAtom = true, parentAccountId = null))
        val linkedAtom = db.accounts().getById(convertedAccountId)!!
        assertTrue(linkedAtom.isSliceAtom)
        assertEquals(mainSliceSavings.id, linkedAtom.parentAccountId)

        financeRepository.updateAccount(linkedAtom.copy(isSliceAtom = false))
        val unlinkedMain = db.accounts().getById(convertedAccountId)!!
        assertFalse(unlinkedMain.isSliceAtom)
        assertNull(unlinkedMain.parentAccountId)
    }

    // =========================================================================
    // 4. Room Schema, MIGRATION_23_24 & BackupRepository Preservation
    // =========================================================================

    @Test
    fun roomMigration23To24_andBackupRoundTrip_preserveSliceAtomFields() = runBlocking {
        // Verify SpendTrackDatabase declares version >= 24 and DatabaseProvider registers MIGRATION_23_24
        val dbSource = listOf(
            File("src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt"),
            File("app/src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt"),
        ).first { it.exists() }.readText()
        val declaredVersion = Regex("""version\s*=\s*(\d+)""").find(dbSource)?.groupValues?.get(1)?.toIntOrNull()
        assertNotNull(declaredVersion)
        assertTrue("Database version must include v24+, was $declaredVersion", declaredVersion!! >= 24)

        val providerSource = listOf(
            File("src/main/java/com/spendtrack/app/data/local/DatabaseProvider.kt"),
            File("app/src/main/java/com/spendtrack/app/data/local/DatabaseProvider.kt"),
        ).first { it.exists() }.readText()
        assertTrue(providerSource.contains("MIGRATION_23_24"))

        // Execute MIGRATION_23_24 against a mock SupportSQLiteDatabase and verify non-destructive SQL
        assertEquals(23, DatabaseProvider.MIGRATION_23_24.startVersion)
        assertEquals(24, DatabaseProvider.MIGRATION_23_24.endVersion)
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
        DatabaseProvider.MIGRATION_23_24.migrate(fakeSqlite)

        assertTrue(
            executedSql.any {
                it.contains("ALTER TABLE `accounts` ADD COLUMN `isSliceAtom` INTEGER NOT NULL DEFAULT 0")
            }
        )
        assertTrue(
            executedSql.any {
                it.contains("ALTER TABLE `accounts` ADD COLUMN `parentAccountId` INTEGER DEFAULT NULL")
            }
        )

        // BackupRepository export + restore round-trip preserves isSliceAtom and parentAccountId
        val backupJson = BackupRepository(db).export()
        val restoredDb = InMemorySliceAtomDatabase()
        BackupRepository(restoredDb).restore(backupJson)

        val restoredAtom = restoredDb.accountsList.first { it.id == sliceAtomPocket.id }
        val restoredMain = restoredDb.accountsList.first { it.id == mainSliceSavings.id }
        assertTrue(restoredAtom.isSliceAtom)
        assertEquals(mainSliceSavings.id, restoredAtom.parentAccountId)
        assertFalse(restoredMain.isSliceAtom)
        assertNull(restoredMain.parentAccountId)

        // Legacy backup JSON (without isSliceAtom / parentAccountId keys) restores cleanly with safe defaults
        val legacyJson = """
            {
              "format": "spendtrack-backup",
              "version": 1,
              "accounts": [
                {
                  "id": 10,
                  "name": "Slice SFB",
                  "bank": "Slice",
                  "masked": "7164",
                  "balance": 120000,
                  "card": false
                }
              ],
              "categories": [],
              "transactions": [],
              "budgets": [],
              "loans": [],
              "owed": [],
              "cardPayments": [],
              "fixedDeposits": [],
              "recurringTransactions": [],
              "recurringOccurrences": []
            }
        """.trimIndent()
        val legacyRestoredDb = InMemorySliceAtomDatabase()
        BackupRepository(legacyRestoredDb).restore(legacyJson)
        val legacyAccount = legacyRestoredDb.accountsList.single()
        assertEquals(10L, legacyAccount.id)
        assertEquals(120000L, legacyAccount.balancePaise)
        assertFalse(legacyAccount.isSliceAtom)
        assertNull(legacyAccount.parentAccountId)
    }

    private suspend fun assertIllegalArgument(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException to be thrown")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    private class InMemorySliceAtomDatabase : SpendTrackDatabase() {
        private val _peopleDao = InMemoryPersonDao()
        val accountsList = mutableListOf<AccountEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val pendingTransactionsList = mutableListOf<PendingTransactionEntity>()
        val merchantRulesList = mutableListOf<MerchantRuleEntity>()
        val mutedRulesList = mutableListOf<MutedSenderRuleEntity>()
        val listenerEventLogsList = mutableListOf<ListenerEventLogEntity>()

        private val accountsFlow = MutableStateFlow<List<AccountEntity>>(emptyList())
        private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
        private val transactionsFlow = MutableStateFlow<List<TransactionEntity>>(emptyList())
        private val pendingFlow = MutableStateFlow<List<PendingTransactionEntity>>(emptyList())
        private val rulesFlow = MutableStateFlow<List<MerchantRuleEntity>>(emptyList())
        private val mutedFlow = MutableStateFlow<List<MutedSenderRuleEntity>>(emptyList())
        private val listenerEventsFlow = MutableStateFlow<List<ListenerEventLogEntity>>(emptyList())

        fun seedAccounts(items: List<AccountEntity>) {
            accountsList.clear()
            accountsList.addAll(items)
            accountsFlow.value = accountsList.toList()
        }

        fun seedCategories(items: List<CategoryEntity>) {
            categoriesList.clear()
            categoriesList.addAll(items)
            categoriesFlow.value = categoriesList.toList()
        }

        private fun syncAccounts() {
            accountsFlow.value = accountsList.toList()
        }

        private fun syncCategories() {
            categoriesFlow.value = categoriesList.toList()
        }

        private fun syncTransactions() {
            transactionsFlow.value = transactionsList.toList()
        }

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
            override fun observeAll(): Flow<List<AccountEntity>> = accountsFlow
            override suspend fun insert(entity: AccountEntity): Long {
                val id = if (entity.id == 0L) (accountsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                accountsList.add(entity.copy(id = id))
                syncAccounts()
                return id
            }
            override suspend fun insertAll(entities: List<AccountEntity>) {
                accountsList.addAll(entities)
                syncAccounts()
            }
            override suspend fun getById(id: Long): AccountEntity? = accountsList.firstOrNull { it.id == id }
            override suspend fun update(entity: AccountEntity) {
                val idx = accountsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) accountsList[idx] = entity
                syncAccounts()
            }
            override suspend fun delete(entity: AccountEntity) {
                accountsList.removeAll { it.id == entity.id }
                syncAccounts()
            }
            override suspend fun clear() {
                accountsList.clear()
                syncAccounts()
            }
            override suspend fun transactionCount(accountId: Long): Int =
                transactionsList.count { it.accountId == accountId || it.destinationAccountId == accountId }
            override suspend fun recurringCount(accountId: Long): Int = 0
        }

        private val _categoriesDao = object : CategoryDao {
            override fun observeAll(): Flow<List<CategoryEntity>> = categoriesFlow
            override suspend fun count(): Int = categoriesList.size
            override suspend fun insert(entity: CategoryEntity): Long {
                val id = if (entity.id == 0L) (categoriesList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                categoriesList.add(entity.copy(id = id))
                syncCategories()
                return id
            }
            override suspend fun insertAll(entities: List<CategoryEntity>) {
                categoriesList.addAll(entities)
                syncCategories()
            }
            override suspend fun update(entity: CategoryEntity) {
                val idx = categoriesList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) categoriesList[idx] = entity
                syncCategories()
            }
            override suspend fun delete(entity: CategoryEntity) {
                categoriesList.removeAll { it.id == entity.id }
                syncCategories()
            }
            override suspend fun clear() {
                categoriesList.clear()
                syncCategories()
            }
            override suspend fun transactionCount(categoryId: Long): Int =
                transactionsList.count { it.categoryId == categoryId }
            override suspend fun budgetCount(categoryId: Long): Int = 0
            override suspend fun recurringCount(categoryId: Long): Int = 0
            override suspend fun getById(id: Long): CategoryEntity? = categoriesList.firstOrNull { it.id == id }
            override suspend fun getByName(name: String): CategoryEntity? =
                categoriesList.firstOrNull { it.name.equals(name, ignoreCase = true) }
            override suspend fun findByNameAndType(name: String, isIncomeCategory: Boolean): CategoryEntity? =
                categoriesList.firstOrNull {
                    it.deletedAt == null && it.name.trim().equals(name.trim(), ignoreCase = true) && it.isIncomeCategory == isIncomeCategory
                }
        }

        private val _transactionsDao = object : TransactionDao {
            override fun observeAll(): Flow<List<TransactionEntity>> = transactionsFlow
            override suspend fun insert(entity: TransactionEntity): Long {
                val id = if (entity.id == 0L) (transactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                transactionsList.add(entity.copy(id = id))
                syncTransactions()
                return id
            }
            override suspend fun insertAll(entities: List<TransactionEntity>) {
                transactionsList.addAll(entities)
                syncTransactions()
            }
            override suspend fun update(entity: TransactionEntity) {
                val idx = transactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) transactionsList[idx] = entity
                syncTransactions()
            }
            override suspend fun delete(entity: TransactionEntity) {
                transactionsList.removeAll { it.id == entity.id }
                syncTransactions()
            }
            override suspend fun clear() {
                transactionsList.clear()
                syncTransactions()
            }
            override suspend fun getById(id: Long): TransactionEntity? = transactionsList.firstOrNull { it.id == id }
            override suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity> =
                transactionsList.filter { it.originalExpenseId == originalExpenseId }
            override fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> =
                transactionsFlow.map { list -> list.filter { it.dateEpochDay in startEpochDay..endEpochDay } }
            override suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> =
                transactionsList.filter { it.dateEpochDay in startEpochDay..endEpochDay }
            override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> =
                transactionsFlow.map { it.take(limit) }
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

        @Deprecated("Deprecated in Java")
        override fun inTransaction(): Boolean = true
        override val isOpen: Boolean = true
        @Deprecated("Deprecated in Java")
        override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = dummyHelper
        override fun createInvalidationTracker(): InvalidationTracker =
            InvalidationTracker(this, emptyMap(), emptyMap(), "accounts")
        override fun clearAllTables() {}
    }
}
