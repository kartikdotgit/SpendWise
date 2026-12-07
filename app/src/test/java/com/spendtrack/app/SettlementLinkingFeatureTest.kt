package com.spendtrack.app

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.notifications.ApproveResult
import com.spendtrack.app.notifications.CapturedNotificationInput
import com.spendtrack.app.notifications.CaptureResult
import com.spendtrack.app.notifications.KeywordDictionary
import com.spendtrack.app.notifications.NotificationDraftRepository
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import com.spendtrack.app.ui.ledger.SettlementTransactionMatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.Executor

class SettlementLinkingFeatureTest {

    // -------------------------------------------------------------------------
    // 1. Linking existing Income (₹90.00) to Owes you person without mutating bank balance
    // -------------------------------------------------------------------------
    @Test
    fun linkIncomeTransactionToOwesYouPerson_preservesAccountBalanceAndZeroDoubleCount() = runBlocking {
        val db = SettlementTestDatabase()
        val repo = FinanceRepository(db)
        val today = LocalDate.of(2026, 11, 28)

        val sliceId = db.accounts().insert(AccountEntity(name = "Slice SFB - 7164", balancePaise = 100_000L))
        val incomeCatId = db.categories().insert(CategoryEntity(name = "Other income", isIncomeCategory = true))
        val yashId = repo.createPerson("Yash M.")

        // Yash owes ₹90.00
        repo.addOwed(
            OwedEntity(
                personName = "Yash M.",
                amountPaise = 9_000L,
                direction = OwedDirection.OWED_TO_ME,
                note = "Coffee",
                originalAmountPaise = 9_000L
            )
        )

        // Existing auto-drafted/approved UPI repayment +₹90.00 -> bank balance becomes ₹1,090.00
        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.toEpochDay(),
                description = "Yash Sunil Mhaske",
                amountPaise = 9_000L,
                categoryId = incomeCatId,
                accountId = sliceId,
                type = TransactionType.INCOME,
                isExcludedFromCalculations = false
            )
        )
        assertEquals(109_000L, db.accounts().getById(sliceId)!!.balancePaise)
        assertEquals(1, db.transactions().observeAll().first().size)

        // Link existing transaction to Yash M.
        val settlementId = repo.linkTransactionToSettlement(txId, yashId, excludeFromCalculations = true)
        assertTrue(settlementId > 0L)

        // Bank balance MUST NOT be mutated again, and NO duplicate transaction created
        assertEquals(109_000L, db.accounts().getById(sliceId)!!.balancePaise)
        assertEquals(1, db.transactions().observeAll().first().size)

        val linkedTx = db.transactions().getById(txId)!!
        assertTrue(linkedTx.isExcludedFromCalculations)
        assertFalse(linkedTx.keepInAccountBalance)
        assertFalse(linkedTx.recordAsIncome)
        val yashOwed = db.owed().observeAll().first().single { it.personName == "Yash M." }
        assertEquals(0L, yashOwed.amountPaise)
        assertEquals(9_000L, yashOwed.repaidAmountPaise)
        assertEquals(1, db.settlementAllocations().getByTransactionId(txId).size)

        // Yash M. balance is now ₹0.00 (Fully Settled)
        val summary = PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single()
        assertEquals(0L, summary.netAmountPaise)
        assertNull(summary.netDirection)
        assertFalse(summary.canSquareOff)

        // Net Worth: ₹1,090 cash + ₹0 owed = ₹1,090 (matches ₹1,000 initial + ₹90 initial owed!)
        val netWorth = NetWorthCalculator.calculate(
            accounts = db.accounts().observeAll().first(),
            transactions = db.transactions().observeAll().first(),
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = db.owed().observeAll().first(),
            selectedMonth = YearMonth.from(today),
            todayDate = today
        )
        assertEquals(109_000L, netWorth.netWorthPaise)
        assertEquals(0L, netWorth.owedToMeTotalPaise)
    }

    // -------------------------------------------------------------------------
    // 2. Linking existing Expense transaction to You owe person without mutating bank balance
    // -------------------------------------------------------------------------
    @Test
    fun linkExpenseTransactionToYouOwePerson_preservesAccountBalance() = runBlocking {
        val db = SettlementTestDatabase()
        val repo = FinanceRepository(db)
        val today = LocalDate.of(2026, 11, 28)

        val hdfcId = db.accounts().insert(AccountEntity(name = "HDFC Savings", balancePaise = 500_000L))
        val expCatId = db.categories().insert(CategoryEntity(name = "Other"))
        val sanketId = repo.createPerson("Sanket K.")

        repo.addOwed(
            OwedEntity(
                personName = "Sanket K.",
                amountPaise = 25_000L,
                direction = OwedDirection.I_OWE,
                note = "Cab",
                originalAmountPaise = 25_000L
            )
        )

        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.toEpochDay(),
                description = "UPI Sanket Kulkarni",
                amountPaise = 25_000L,
                categoryId = expCatId,
                accountId = hdfcId,
                type = TransactionType.EXPENSE
            )
        )
        assertEquals(475_000L, db.accounts().getById(hdfcId)!!.balancePaise)

        repo.linkTransactionToSettlement(txId, sanketId)

        assertEquals(475_000L, db.accounts().getById(hdfcId)!!.balancePaise)
        assertEquals(1, db.transactions().observeAll().first().size)
        assertTrue(db.transactions().getById(txId)!!.isExcludedFromCalculations)

        val summary = PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single()
        assertEquals(0L, summary.netAmountPaise)
    }

    // -------------------------------------------------------------------------
    // 3. Direction-mismatch and duplicate 1-to-1 link rejection
    // -------------------------------------------------------------------------
    @Test
    fun directionMismatchTransferAndDuplicateLinkAreRejected() = runBlocking {
        val db = SettlementTestDatabase()
        val repo = FinanceRepository(db)
        val today = LocalDate.of(2026, 11, 28).toEpochDay()

        val acc1 = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 100_000L))
        val acc2 = db.accounts().insert(AccountEntity(name = "Slice", balancePaise = 50_000L))
        val catId = db.categories().insert(CategoryEntity(name = "General", isIncomeCategory = false))
        val incomeCatId = db.categories().insert(CategoryEntity(name = "Other income", isIncomeCategory = true))

        val yashId = repo.createPerson("Yash M.")
        val sanketId = repo.createPerson("Sanket K.")
        val settledPersonId = repo.createPerson("Asha R.")

        repo.addOwed(OwedEntity(personName = "Yash M.", amountPaise = 10_000L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 10_000L))
        repo.addOwed(OwedEntity(personName = "Sanket K.", amountPaise = 10_000L, direction = OwedDirection.I_OWE, originalAmountPaise = 10_000L))

        val incomeTxId = repo.addTransaction(TransactionEntity(dateEpochDay = today, description = "Credit", amountPaise = 10_000L, categoryId = incomeCatId, accountId = acc1, type = TransactionType.INCOME))
        val expenseTxId = repo.addTransaction(TransactionEntity(dateEpochDay = today, description = "Debit", amountPaise = 10_000L, categoryId = catId, accountId = acc1, type = TransactionType.EXPENSE))
        val transferTxId = repo.addTransaction(TransactionEntity(dateEpochDay = today, description = "Self", amountPaise = 10_000L, categoryId = 0L, accountId = acc1, destinationAccountId = acc2, type = TransactionType.TRANSFER))

        // Income -> I_OWE rejected
        val incomeToIOwe = runCatching { repo.linkTransactionToSettlement(incomeTxId, sanketId) }
        assertTrue(incomeToIOwe.isFailure)

        // Expense -> OWED_TO_ME rejected
        val expenseToOwedToMe = runCatching { repo.linkTransactionToSettlement(expenseTxId, yashId) }
        assertTrue(expenseToOwedToMe.isFailure)

        // Transfer -> any rejected
        assertTrue(runCatching { repo.linkTransactionToSettlement(transferTxId, yashId) }.isFailure)
        assertTrue(runCatching { repo.linkTransactionToSettlement(transferTxId, sanketId) }.isFailure)

        // Settled / zero-balance person rejected
        assertTrue(runCatching { repo.linkTransactionToSettlement(incomeTxId, settledPersonId) }.isFailure)

        // First valid link succeeds
        repo.linkTransactionToSettlement(incomeTxId, yashId)

        // Duplicate 1-to-1 link on same transaction rejected (even if another person owes you)
        val rohanId = repo.createPerson("Rohan B.")
        repo.addOwed(OwedEntity(personName = "Rohan B.", amountPaise = 10_000L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 10_000L))
        val duplicateLink = runCatching { repo.linkTransactionToSettlement(incomeTxId, rohanId) }
        assertTrue(duplicateLink.isFailure)
        assertTrue(duplicateLink.exceptionOrNull()?.message?.contains("already linked") == true)
    }

    // -------------------------------------------------------------------------
    // 4. Partial settlement math (₹90.00 linked against ₹170.00 = ₹80.00 remaining)
    // -------------------------------------------------------------------------
    @Test
    fun partialSettlementMath_90Against170Leaves80RemainingAndCombinesWithRecordNew() = runBlocking {
        val db = SettlementTestDatabase()
        val repo = FinanceRepository(db)
        val today = LocalDate.of(2026, 11, 28).toEpochDay()

        val sliceId = db.accounts().insert(AccountEntity(name = "Slice SFB", balancePaise = 100_000L))
        val catId = db.categories().insert(CategoryEntity(name = "Other income", isIncomeCategory = true))
        val expenseCatId = db.categories().insert(CategoryEntity(name = "Food", isIncomeCategory = false))
        val yashId = repo.createPerson("Yash M.")

        repo.addOwed(OwedEntity(personName = "Yash M.", amountPaise = 17_000L, direction = OwedDirection.OWED_TO_ME, note = "Dinner", originalAmountPaise = 17_000L))

        val partialTxId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today,
                description = "Yash Sunil Mhaske",
                amountPaise = 9_000L,
                categoryId = catId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )
        repo.linkTransactionToSettlement(partialTxId, yashId)

        val afterPartial = PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single()
        assertEquals(OwedDirection.OWED_TO_ME, afterPartial.netDirection)
        assertEquals(8_000L, afterPartial.netAmountPaise)
        assertEquals(109_000L, db.accounts().getById(sliceId)!!.balancePaise)

        // Subsequent Record New settlement for remaining ₹80.00 settles cleanly to ₹0.00
        repo.settlePersonNet("yash m.", 8_000L, sliceId, today)
        val afterFull = PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single()
        assertEquals(0L, afterFull.netAmountPaise)
        assertNull(afterFull.netDirection)
        assertEquals(117_000L, db.accounts().getById(sliceId)!!.balancePaise)
    }

    // -------------------------------------------------------------------------
    // 5. Atomic unlink restores owed balance & keeps transaction & bank balance intact
    // -------------------------------------------------------------------------
    @Test
    fun atomicUnlinkRestoresOwedBalanceWithoutMutatingTransactionOrAccountBalance() = runBlocking {
        val db = SettlementTestDatabase()
        val repo = FinanceRepository(db)
        val today = LocalDate.of(2026, 11, 28).toEpochDay()

        val sliceId = db.accounts().insert(AccountEntity(name = "Slice SFB", balancePaise = 100_000L))
        val catId = db.categories().insert(CategoryEntity(name = "Other income", isIncomeCategory = true))
        val expenseCatId = db.categories().insert(CategoryEntity(name = "Food", isIncomeCategory = false))
        val yashId = repo.createPerson("Yash M.")

        repo.addOwed(OwedEntity(personName = "Yash M.", amountPaise = 17_000L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 17_000L))
        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today,
                description = "Yash Sunil Mhaske",
                amountPaise = 9_000L,
                categoryId = catId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )

        repo.linkTransactionToSettlement(txId, yashId, excludeFromCalculations = true)
        val txBeforeUnlink = db.transactions().getById(txId)!!
        assertEquals(8_000L, PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single().netAmountPaise)

        val unlinked = repo.unlinkSettlementFromTransaction(txId)
        assertTrue(unlinked)

        // Owed balance restored to ₹170.00; transaction & account balance untouched
        val summaryAfterUnlink = PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single()
        assertEquals(17_000L, summaryAfterUnlink.netAmountPaise)
        val txAfterUnlink = db.transactions().getById(txId)!!
        assertEquals(txBeforeUnlink.amountPaise, txAfterUnlink.amountPaise)
        assertEquals(txBeforeUnlink.dateEpochDay, txAfterUnlink.dateEpochDay)
        assertTrue(txAfterUnlink.isExcludedFromCalculations)
        assertEquals(109_000L, db.accounts().getById(sliceId)!!.balancePaise)

        // Unchecking Exclude from calculations manually afterwards must NOT double-add +₹90.00!
        repo.updateTransaction(db.transactions().getById(txId)!!.copy(isExcludedFromCalculations = false))
        assertEquals(109_000L, db.accounts().getById(sliceId)!!.balancePaise)
    }

    // -------------------------------------------------------------------------
    // 6. Edit sync (amount/date), type change guard, and atomic delete cascade
    // -------------------------------------------------------------------------
    @Test
    fun editSyncUpdatesSettlement_typeChangeBlocked_andDeleteCascadesAtomically() = runBlocking {
        val db = SettlementTestDatabase()
        val repo = FinanceRepository(db)
        val day1 = LocalDate.of(2026, 11, 20).toEpochDay()
        val day2 = LocalDate.of(2026, 11, 25).toEpochDay()

        val sliceId = db.accounts().insert(AccountEntity(name = "Slice SFB", balancePaise = 100_000L))
        val catId = db.categories().insert(CategoryEntity(name = "Other income", isIncomeCategory = true))
        val expenseCatId = db.categories().insert(CategoryEntity(name = "Food", isIncomeCategory = false))
        val yashId = repo.createPerson("Yash M.")

        repo.addOwed(OwedEntity(personName = "Yash M.", amountPaise = 17_000L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 17_000L))
        val txId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = day1,
                description = "Yash Sunil Mhaske",
                amountPaise = 9_000L,
                categoryId = catId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )
        repo.linkTransactionToSettlement(txId, yashId)

        // Edit amount ₹90 -> ₹120 and date day1 -> day2
        val linkedTx = db.transactions().getById(txId)!!
        repo.updateTransaction(linkedTx.copy(amountPaise = 12_000L, dateEpochDay = day2))

        val pairedAllocations = db.settlementAllocations().getByTransactionId(txId)
        assertEquals(1, pairedAllocations.size)
        assertEquals(12_000L, pairedAllocations.single().appliedPaise)
        assertEquals(day2, pairedAllocations.single().dateEpochDay)
        // Bank balance adjusts cleanly by +₹30 delta (109,000 + 3,000 = 112,000)
        assertEquals(112_000L, db.accounts().getById(sliceId)!!.balancePaise)
        // Remaining owed: 170 - 120 = ₹50.00
        assertEquals(5_000L, PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single().netAmountPaise)

        // Unchecking Exclude from calculations while linked keeps bank balance at ₹112,000 (no double-count)
        repo.updateTransaction(db.transactions().getById(txId)!!.copy(isExcludedFromCalculations = false))
        assertEquals(112_000L, db.accounts().getById(sliceId)!!.balancePaise)

        // Changing type to Transfer or Expense while linked must fail
        val currentTx = db.transactions().getById(txId)!!
        assertTrue(runCatching { repo.updateTransaction(currentTx.copy(type = TransactionType.TRANSFER)) }.isFailure)
        assertTrue(runCatching { repo.updateTransaction(currentTx.copy(type = TransactionType.EXPENSE)) }.isFailure)

        // Deleting linked transaction atomically deletes paired allocation, restores ₹170 owed, and reverses ₹120 from bank
        repo.deleteTransaction(txId)
        assertNull(db.transactions().getById(txId))
        assertTrue(db.settlementAllocations().getByTransactionId(txId).isEmpty())
        assertEquals(17_000L, PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single().netAmountPaise)
        assertEquals(100_000L, db.accounts().getById(sliceId)!!.balancePaise)
    }

    // -------------------------------------------------------------------------
    // 7. Smart fuzzy name matcher ("Yash Sunil Mhaske" -> "Yash M.") & exact-amount ranking
    // -------------------------------------------------------------------------
    @Test
    fun smartFuzzyMatcherAnd90DayEligibleTransactionsRanking() = runBlocking {
        val db = SettlementTestDatabase()
        val repo = FinanceRepository(db)
        val today = LocalDate.of(2026, 11, 28)

        val sliceId = db.accounts().insert(AccountEntity(name = "Slice SFB", balancePaise = 100_000L))
        val catId = db.categories().insert(CategoryEntity(name = "Other income", isIncomeCategory = true))
        val expenseCatId = db.categories().insert(CategoryEntity(name = "Food", isIncomeCategory = false))
        val yashId = repo.createPerson("Yash M.")
        repo.createPerson("Rohan K.")

        repo.addOwed(OwedEntity(personName = "Yash M.", amountPaise = 9_000L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 9_000L))
        repo.addOwed(OwedEntity(personName = "Rohan K.", amountPaise = 15_000L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 15_000L))

        // Direct token overlap check
        val yashOverlap = SettlementTransactionMatcher.computeNameOverlap("Yash M.", "Yash Sunil Mhaske")
        assertTrue(yashOverlap.isStrongMatch)
        assertTrue(yashOverlap.allPersonTokensMatched)
        // False-positive guard: single letter "K." must NOT match "Swiggy Kitchen"
        val falsePositiveOverlap = SettlementTransactionMatcher.computeNameOverlap("Rohan K.", "Swiggy Kitchen")
        assertFalse(falsePositiveOverlap.isStrongMatch)
        assertEquals(0, falsePositiveOverlap.score)

        // Transactions:
        // 1. Old (>90 days) -> must be excluded
        repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.minusDays(95).toEpochDay(),
                description = "Yash Sunil Mhaske",
                amountPaise = 9_000L,
                categoryId = catId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )
        // 2. Unrelated amount/name
        val txOtherId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.minusDays(1).toEpochDay(),
                description = "Interest Credit",
                amountPaise = 1_200L,
                categoryId = catId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )
        // 3. Exact amount only
        val txAmountOnlyId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.minusDays(2).toEpochDay(),
                description = "Unknown IMPS",
                amountPaise = 9_000L,
                categoryId = catId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )
        // 3b. Older (>14 days) exact amount only -> should rank behind ±14 day exact amount match
        val txOlderAmountOnlyId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.minusDays(30).toEpochDay(),
                description = "Older IMPS",
                amountPaise = 9_000L,
                categoryId = catId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )
        // 4. Exact amount + fuzzy name overlap ("Yash Sunil Mhaske" -> "Yash M.")
        val txBestId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.minusDays(5).toEpochDay(),
                description = "Yash Sunil Mhaske",
                amountPaise = 9_000L,
                categoryId = catId,
                accountId = sliceId,
                type = TransactionType.INCOME
            )
        )
        // 5. Opposite direction (EXPENSE) -> excluded
        repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.toEpochDay(),
                description = "Yash Sunil Mhaske",
                amountPaise = 9_000L,
                categoryId = expenseCatId,
                accountId = sliceId,
                type = TransactionType.EXPENSE
            )
        )

        val ranked = repo.findEligibleTransactionsForSettlement(yashId, today)
        assertEquals(listOf(txBestId, txAmountOnlyId, txOlderAmountOnlyId, txOtherId), ranked.map { it.transaction.id })
        assertTrue(ranked[0].isBestMatch)
        assertTrue(ranked[0].isExactAmountMatch)
        assertTrue(ranked[0].isNameMatch)
        assertTrue(ranked[0].isHighConfidence)
        assertTrue(ranked[1].isBestMatch) // exact amount within ±14 days
        assertFalse(ranked[1].isHighConfidence) // amount only, no name match
        assertTrue(ranked[2].isBestMatch) // older exact amount
        assertFalse(ranked[3].isBestMatch)
    }

    // -------------------------------------------------------------------------
    // 8. Notification Auto-Draft 1-step Approve & Link (Zero Double-Count)
    // -------------------------------------------------------------------------
    @Test
    fun notificationAutoDraftOneStepApproveAndLink() = runBlocking {
        val db = SettlementTestDatabase()
        val financeRepo = FinanceRepository(db)
        val draftRepo = NotificationDraftRepository(
            database = db,
            dictionary = KeywordDictionary.load(null),
            financeRepository = financeRepo
        )

        val sliceId = db.accounts().insert(AccountEntity(name = "Slice SFB", bank = "Slice", maskedNumber = "7164", balancePaise = 100_000L))
        db.categories().insert(CategoryEntity(name = "Other", isSystemFallback = true))
        db.categories().insert(CategoryEntity(name = "Other income", isIncomeCategory = true))

        val yashId = financeRepo.createPerson("Yash M.")
        financeRepo.addOwed(
            OwedEntity(
                personName = "Yash M.",
                amountPaise = 9_000L,
                direction = OwedDirection.OWED_TO_ME,
                note = "Lunch",
                originalAmountPaise = 9_000L
            )
        )

        val capture = draftRepo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.google.android.apps.nbu.paisa.user",
                postedAt = 1_732_800_000_000L,
                title = "Yash Sunil Mhaske",
                text = "Received ₹90.00 from Yash Sunil Mhaske in Slice SFB A/c XX7164"
            )
        )
        assertTrue(capture is CaptureResult.Created)
        val draft = (capture as CaptureResult.Created).draft
        assertEquals(TransactionType.INCOME, draft.type)
        assertEquals(9_000L, draft.amountPaise)

        // Proactive strong match finds Yash M.
        val match = SettlementTransactionMatcher.findStrongPersonMatch(
            transactionType = draft.type,
            amountPaise = draft.amountPaise,
            description = draft.merchantName,
            people = db.people().observeAll().first(),
            owedEntries = db.owed().observeAll().first()
        )
        assertNotNull(match)
        assertEquals(yashId, match!!.person.id)
        assertTrue(match.isHighConfidence)

        // Approve and link in 1 atomic step
        val approved = draftRepo.approveDraft(draft.id, fallbackDefaultAccountId = sliceId, linkSettlementPersonId = yashId)
        assertTrue(approved is ApproveResult.Approved)
        val txId = (approved as ApproveResult.Approved).transactionId

        // Bank balance updated ONCE (+₹90.00), transaction excluded from Income metrics, Yash settled to ₹0.00
        assertEquals(109_000L, db.accounts().getById(sliceId)!!.balancePaise)
        assertEquals(1, db.transactions().observeAll().first().size)
        val savedTx = db.transactions().getById(txId)!!
        assertTrue(savedTx.isExcludedFromCalculations)
        assertFalse(savedTx.keepInAccountBalance)
        assertFalse(savedTx.recordAsIncome)
        assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single().netAmountPaise)
    }

    // -------------------------------------------------------------------------
    // 9. Room MIGRATION_19_20, version 20 schema, & BackupRepository round-trip
    // -------------------------------------------------------------------------
    @Test
    fun roomMigration19To20AndBackupRoundTripPreserveData() = runBlocking {
        val dbSource = listOf(
            File("src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt"),
            File("app/src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt")
        ).first { it.exists() }.readText()
        val declaredVersion = Regex("""version\s*=\s*(\d+)""").find(dbSource)?.groupValues?.get(1)?.toIntOrNull()
        assertTrue("SpendTrackDatabase must declare version >= 22", declaredVersion != null && declaredVersion >= 22)

        assertEquals(19, DatabaseProvider.MIGRATION_19_20.startVersion)
        assertEquals(20, DatabaseProvider.MIGRATION_19_20.endVersion)
        assertEquals(20, DatabaseProvider.MIGRATION_20_21.startVersion)
        assertEquals(21, DatabaseProvider.MIGRATION_20_21.endVersion)
        assertEquals(21, DatabaseProvider.MIGRATION_21_22.startVersion)
        assertEquals(22, DatabaseProvider.MIGRATION_21_22.endVersion)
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
        DatabaseProvider.MIGRATION_19_20.migrate(fakeSqlite)

        assertTrue(executedSql.any { it.contains("ALTER TABLE `transactions` ADD COLUMN `keepInAccountBalance`") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `owed` ADD COLUMN `linkedTransactionId` INTEGER") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `owed` ADD COLUMN `isSettlement` INTEGER NOT NULL DEFAULT 0") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `owed` ADD COLUMN `dateEpochDay` INTEGER") })
        assertTrue(executedSql.any { it.contains("CREATE UNIQUE INDEX IF NOT EXISTS `index_owed_linkedTransactionId` ON `owed` (`linkedTransactionId`)") })

        // Backup export & restore preserves FIFO allocations, dateEpochDay, recordAsIncome, keepInAccountBalance
        val sourceDb = SettlementTestDatabase()
        val repo = FinanceRepository(sourceDb)
        val accId = sourceDb.accounts().insert(AccountEntity(name = "Slice SFB", balancePaise = 100_000L))
        val catId = sourceDb.categories().insert(CategoryEntity(name = "Other income", isIncomeCategory = true))
        val yashId = repo.createPerson("Yash M.")
        repo.addOwed(OwedEntity(personName = "Yash M.", amountPaise = 9_000L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 9_000L))
        val txId = repo.addTransaction(TransactionEntity(dateEpochDay = 20_100L, description = "Yash Sunil Mhaske", amountPaise = 9_000L, categoryId = catId, accountId = accId, type = TransactionType.INCOME))
        repo.linkTransactionToSettlement(txId, yashId)

        val backupJson = BackupRepository(sourceDb).export()
        val destDb = SettlementTestDatabase()
        BackupRepository(destDb).restore(backupJson)

        val restoredAllocations = destDb.settlementAllocations().getByTransactionId(txId)
        assertEquals(1, restoredAllocations.size)
        assertEquals(20_100L, restoredAllocations.single().dateEpochDay)
        val restoredTx = destDb.transactions().getById(txId)!!
        assertFalse(restoredTx.keepInAccountBalance)
        assertFalse(restoredTx.recordAsIncome)
        assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(destDb.owed().observeAll().first()).single().netAmountPaise)
    }

    // -------------------------------------------------------------------------
    // In-Memory SpendTrackDatabase for Settlement Linking Integration Tests
    // -------------------------------------------------------------------------
    private class SettlementTestDatabase : SpendTrackDatabase() {
        private val _peopleDao = InMemoryPersonDao()
        val accountsList = mutableListOf<AccountEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val owedList = mutableListOf<OwedEntity>()
        val settlementAllocationsList = mutableListOf<SettlementAllocationEntity>()
        val pendingTransactionsList = mutableListOf<PendingTransactionEntity>()
        val merchantRulesList = mutableListOf<MerchantRuleEntity>()
        val mutedRulesList = mutableListOf<MutedSenderRuleEntity>()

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

        private val _owedDao = object : OwedDao {
            override fun observeAll(): Flow<List<OwedEntity>> = flowOf(owedList.toList())
            override suspend fun insert(entity: OwedEntity): Long {
                // Enforce unique non-null linkedTransactionId just like SQLite unique index
                if (entity.linkedTransactionId != null && owedList.any { it.linkedTransactionId == entity.linkedTransactionId }) {
                    throw IllegalStateException("UNIQUE constraint failed: owed.linkedTransactionId")
                }
                val id = if (entity.id == 0L) (owedList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                owedList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<OwedEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: OwedEntity) {
                val idx = owedList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) owedList[idx] = entity
            }
            override suspend fun delete(entity: OwedEntity) { owedList.removeAll { it.id == entity.id } }
            override suspend fun clear() { owedList.clear() }
            override suspend fun deleteForTransaction(transactionId: Long) {
                owedList.removeAll { it.sourceTransactionId == transactionId }
            }
            override suspend fun getById(id: Long): OwedEntity? = owedList.firstOrNull { it.id == id }
            override suspend fun getBySourceTransactionId(transactionId: Long): List<OwedEntity> =
                owedList.filter { it.sourceTransactionId == transactionId }
            override suspend fun getByPerson(personName: String): List<OwedEntity> =
                owedList.filter { it.personName.equals(personName, ignoreCase = true) }
            override suspend fun getAll(): List<OwedEntity> = owedList.filter { it.deletedAt == null }
            override suspend fun getByCompactPersonName(compactName: String): List<OwedEntity> =
                owedList.filter { it.deletedAt == null && it.personName.replace(" ", "").lowercase() == compactName }
            override suspend fun getByLinkedTransactionId(transactionId: Long): OwedEntity? =
                owedList.firstOrNull { it.linkedTransactionId == transactionId }
            override suspend fun deleteByLinkedTransactionId(transactionId: Long) {
                owedList.removeAll { it.linkedTransactionId == transactionId }
            }
            override suspend fun getAllLinkedTransactionIds(): List<Long> =
                owedList.mapNotNull { it.linkedTransactionId }
        }

        private val _pendingDao = object : PendingTransactionDao {
            private val flow = MutableStateFlow<List<PendingTransactionEntity>>(emptyList())
            override fun observeByStatus(status: PendingTransactionStatus): Flow<List<PendingTransactionEntity>> =
                flow.map { list -> list.filter { it.status == status } }
            override fun observeAll(): Flow<List<PendingTransactionEntity>> = flow
            override fun observePendingCount(): Flow<Int> = flow.map { list -> list.count { it.status == PendingTransactionStatus.PENDING } }
            override suspend fun getById(id: Long): PendingTransactionEntity? = pendingTransactionsList.firstOrNull { it.id == id }
            override suspend fun findByUtr(utrOrRef: String): PendingTransactionEntity? = null
            override suspend fun findByReferenceInWindow(amountPaise: Long, upiReference: String, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> = emptyList()
            override suspend fun findCandidatesInWindow(amountPaise: Long, type: TransactionType, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> = emptyList()
            override suspend fun findFusionCandidatesInWindow(amountPaise: Long, type: TransactionType, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> = emptyList()
            override suspend fun findOppositeLegTransferCandidates(amountPaise: Long, oppositeType: TransactionType, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> = emptyList()
            override suspend fun findExactSnapshots(sourcePackage: String, postedAt: Long): List<PendingTransactionEntity> = emptyList()
            override suspend fun insert(entity: PendingTransactionEntity): Long {
                val id = if (entity.id == 0L) (pendingTransactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                pendingTransactionsList.add(entity.copy(id = id))
                flow.value = pendingTransactionsList.toList()
                return id
            }
            override suspend fun insertAll(entities: List<PendingTransactionEntity>) {
                pendingTransactionsList.addAll(entities)
                flow.value = pendingTransactionsList.toList()
            }
            override suspend fun update(entity: PendingTransactionEntity) {
                val idx = pendingTransactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) pendingTransactionsList[idx] = entity
                flow.value = pendingTransactionsList.toList()
            }
            override suspend fun clear() {
                pendingTransactionsList.clear()
                flow.value = emptyList()
            }
        }

        private val _merchantRulesDao = object : MerchantRuleDao {
            override fun observeAll(): Flow<List<MerchantRuleEntity>> = flowOf(merchantRulesList.toList())
            override suspend fun getByMerchant(normalizedMerchant: String): MerchantRuleEntity? =
                merchantRulesList.firstOrNull { it.normalizedMerchant == normalizedMerchant }
            override suspend fun upsert(rule: MerchantRuleEntity) {
                merchantRulesList.removeAll { it.normalizedMerchant == rule.normalizedMerchant }
                merchantRulesList.add(rule)
            }
            override suspend fun insertAll(rules: List<MerchantRuleEntity>) { merchantRulesList.addAll(rules) }
            override suspend fun delete(rule: MerchantRuleEntity) { merchantRulesList.remove(rule) }
            override suspend fun clear() { merchantRulesList.clear() }
        }

        private val _mutedDao = object : MutedSenderRuleDao {
            override fun observeAll(): Flow<List<MutedSenderRuleEntity>> = flowOf(mutedRulesList.toList())
            override suspend fun getAll(): List<MutedSenderRuleEntity> = mutedRulesList.toList()
            override suspend fun insert(rule: MutedSenderRuleEntity): Long {
                val id = (mutedRulesList.maxOfOrNull { it.id } ?: 0L) + 1L
                mutedRulesList.add(rule.copy(id = id))
                return id
            }
            override suspend fun insertAll(rules: List<MutedSenderRuleEntity>) { mutedRulesList.addAll(rules) }
            override suspend fun deleteById(id: Long) { mutedRulesList.removeAll { it.id == id } }
            override suspend fun clear() { mutedRulesList.clear() }
        }

        private val _settlementAllocationsDao = object : SettlementAllocationDao {
            override fun observeAll(): Flow<List<SettlementAllocationEntity>> = flowOf(settlementAllocationsList.toList())
            override suspend fun getAll(): List<SettlementAllocationEntity> = settlementAllocationsList.toList()
            override suspend fun getByTransactionId(transactionId: Long): List<SettlementAllocationEntity> =
                settlementAllocationsList.filter { it.settlementTransactionId == transactionId }
            override suspend fun getByOwedId(owedId: Long): List<SettlementAllocationEntity> =
                settlementAllocationsList.filter { it.owedId == owedId }
            override suspend fun getAllLinkedTransactionIds(): List<Long> =
                settlementAllocationsList.map { it.settlementTransactionId }.distinct()
            override suspend fun insert(entity: SettlementAllocationEntity): Long {
                val id = if (entity.id == 0L) (settlementAllocationsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                settlementAllocationsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<SettlementAllocationEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: SettlementAllocationEntity) {
                val idx = settlementAllocationsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) settlementAllocationsList[idx] = entity
            }
            override suspend fun delete(entity: SettlementAllocationEntity) {
                settlementAllocationsList.removeAll { it.id == entity.id }
            }
            override suspend fun deleteByTransactionId(transactionId: Long) {
                settlementAllocationsList.removeAll { it.settlementTransactionId == transactionId }
            }
            override suspend fun deleteByOwedId(owedId: Long) {
                settlementAllocationsList.removeAll { it.owedId == owedId }
            }
            override suspend fun clear() { settlementAllocationsList.clear() }
        }

        @Suppress("UNCHECKED_CAST")
        private inline fun <reified DAO : Any> emptyDao(): DAO =
            Proxy.newProxyInstance(DAO::class.java.classLoader, arrayOf(DAO::class.java)) { _, method, _ ->
                when (method.name) {
                    "observeAll", "observeRecent" -> flowOf(emptyList<Any>())
                    "getAll", "getRecent", "forMonth", "getDueActiveDeposits", "getDueSchedules", "forSchedule", "getByOwedId", "getAllLinkedTransactionIds" -> emptyList<Any>()
                    "getByTransactionId" -> if (DAO::class.java == CardPaymentDao::class.java) null else emptyList<Any>()
                    "count", "transactionCount", "budgetCount", "recurringCount", "activeCountForAccount", "activeCount" -> 0
                    "hasOccurrence" -> false
                    else -> null
                }
            } as DAO

        override fun accounts(): AccountDao = _accountsDao
        override fun categories(): CategoryDao = _categoriesDao
        override fun transactions(): TransactionDao = _transactionsDao
        override fun budgets(): BudgetDao = emptyDao()
        override fun loans(): LoanDao = emptyDao()
        override fun owed(): OwedDao = _owedDao
        override fun settlementAllocations(): SettlementAllocationDao = _settlementAllocationsDao
        override fun cardPayments(): CardPaymentDao = emptyDao()
        override fun fixedDeposits(): FixedDepositDao = emptyDao()
        override fun recurringTransactions(): RecurringTransactionDao = emptyDao()
        override fun recurringOccurrences(): RecurringOccurrenceDao = emptyDao()
        override fun importHistory(): ImportHistoryDao = emptyDao()
        override fun people(): PersonDao = _peopleDao
        override fun pendingTransactions(): PendingTransactionDao = _pendingDao
        override fun merchantRules(): MerchantRuleDao = _merchantRulesDao
        override fun mutedSenderRules(): MutedSenderRuleDao = _mutedDao
        override fun listenerEventLogs(): ListenerEventLogDao = emptyDao()
        override fun syncMetadata(): com.spendtrack.app.sync.SyncMetadataDao = emptyDao()
        override fun syncQueries(): com.spendtrack.app.sync.SyncQueryDao = emptyDao()

        override fun inTransaction(): Boolean = true
        override val isOpen: Boolean = true
        @Deprecated("Deprecated in RoomDatabase")
        override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = dummyHelper
        override fun createInvalidationTracker(): InvalidationTracker =
            InvalidationTracker(this, emptyMap(), emptyMap(), "accounts", "transactions", "owed", "people")
        @Deprecated("Deprecated in RoomDatabase")
        override fun clearAllTables() {}
    }
}
