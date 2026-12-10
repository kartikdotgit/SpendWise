package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.RecordingSyncCoordinator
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

class FinanceRepositoryTransactionsTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var repo: FinanceRepository
    private lateinit var categoriesByKey: Map<String, CategoryEntity>

    @Before
    fun setUp() = runTest {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        repo = FinanceRepository(db)
        categoriesByKey = TestFixtures.seedStandardCategories(db)
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun bankAndCreditCardSignConventions_applyAndReverseCleanlyAcrossTypes() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", balancePaise = 50_000L))
        val cardId = db.accounts().insert(
            TestFixtures.account(name = "ICICI Coral", bank = "ICICI", balancePaise = 10_000L, isCreditCard = true),
        )
        val foodCat = categoriesByKey.getValue("default_expense_food_dining").id
        val salaryCat = categoriesByKey.getValue("default_income_salary").id

        // Bank EXPENSE decreases balance; Bank INCOME increases balance
        val expId = repo.addTransaction(
            TestFixtures.tx(accountId = bankId, categoryId = foodCat, amountPaise = 5_000L, type = TransactionType.EXPENSE),
        )
        val incId = repo.addTransaction(
            TestFixtures.tx(accountId = bankId, categoryId = salaryCat, amountPaise = 12_000L, type = TransactionType.INCOME),
        )
        assertEquals(57_000L, db.accounts().getById(bankId)!!.balancePaise)

        // Card EXPENSE increases card debt; Card INCOME decreases card debt
        repo.addTransaction(
            TestFixtures.tx(accountId = cardId, categoryId = foodCat, amountPaise = 4_000L, type = TransactionType.EXPENSE),
        )
        repo.addTransaction(
            TestFixtures.tx(accountId = cardId, categoryId = categoriesByKey.getValue("default_income_refund").id, amountPaise = 1_500L, type = TransactionType.INCOME),
        )
        assertEquals(12_500L, db.accounts().getById(cardId)!!.balancePaise)

        // Transfer from bank -> bank2 or card reduces bank and reduces card debt (destDelta = -amount on card)
        val transferId = repo.addTransaction(
            TestFixtures.tx(
                accountId = bankId,
                destinationAccountId = cardId,
                categoryId = 0L,
                amountPaise = 2_500L,
                type = TransactionType.TRANSFER,
            ),
        )
        assertEquals(54_500L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(10_000L, db.accounts().getById(cardId)!!.balancePaise)

        // Delete reverses accurately
        repo.deleteTransaction(expId)
        repo.deleteTransaction(incId)
        repo.deleteTransaction(transferId)
        assertEquals(50_000L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(12_500L, db.accounts().getById(cardId)!!.balancePaise)
    }

    @Test
    fun selfTransferAndSliceAtomGuards_rejectDisallowedWrites() = runTest {
        val hdfcId = db.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", balancePaise = 20_000L))
        val sliceMainId = db.accounts().insert(TestFixtures.account(name = "Slice Savings", bank = "Slice", balancePaise = 30_000L))
        val atomId = db.accounts().insert(
            TestFixtures.account(
                name = "Goal Atom",
                bank = "Slice",
                isSliceAtom = true,
                parentAccountId = sliceMainId,
                balancePaise = 5_000L,
            ),
        )
        val foodCat = categoriesByKey.getValue("default_expense_food_dining").id
        val interestCat = categoriesByKey.getValue("default_income_interest").id

        // Self-transfer rejected
        val selfErr = runCatching {
            repo.addTransaction(
                TestFixtures.tx(accountId = hdfcId, destinationAccountId = hdfcId, type = TransactionType.TRANSFER, amountPaise = 1_000L),
            )
        }.exceptionOrNull()
        assertTrue(selfErr is IllegalArgumentException)

        // Direct external expense / income on Slice Atom rejected
        assertTrue(
            runCatching {
                repo.addTransaction(TestFixtures.tx(accountId = atomId, categoryId = foodCat, type = TransactionType.EXPENSE))
            }.exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            runCatching {
                repo.addTransaction(TestFixtures.tx(accountId = atomId, categoryId = interestCat, type = TransactionType.INCOME))
            }.exceptionOrNull() is IllegalArgumentException,
        )
        // Transfer from non-Slice HDFC -> Atom rejected
        assertTrue(
            runCatching {
                repo.addTransaction(
                    TestFixtures.tx(accountId = hdfcId, destinationAccountId = atomId, type = TransactionType.TRANSFER, amountPaise = 1_000L),
                )
            }.exceptionOrNull() is IllegalArgumentException,
        )

        // Transfer from main Slice Savings -> Atom succeeds, and internal system interest on Atom succeeds
        repo.addTransaction(
            TestFixtures.tx(accountId = sliceMainId, destinationAccountId = atomId, type = TransactionType.TRANSFER, amountPaise = 5_000L),
        )
        repo.addTransactionInternal(
            TestFixtures.tx(
                accountId = atomId,
                categoryId = interestCat,
                type = TransactionType.INCOME,
                description = "Interest for 07-Dec-2026",
                amountPaise = 100L,
            ),
            isSystemInterest = true,
        )
        assertEquals(25_000L, db.accounts().getById(sliceMainId)!!.balancePaise)
        assertEquals(10_100L, db.accounts().getById(atomId)!!.balancePaise)
    }

    @Test
    fun affectsAccountBalance_respectsFlagsAndLinkedSettlements() {
        val base = TestFixtures.tx(id = 1L, isExcludedFromCalculations = false)
        assertTrue(affectsAccountBalance(base))

        val excluded = base.copy(isExcludedFromCalculations = true)
        assertEquals(false, affectsAccountBalance(excluded))
        assertEquals(false, affectsAccountBalance(base.copy(affectsWalletBalance = false)))
        assertEquals(false, affectsAccountBalance(base.copy(isSettlementRoundoff = true)))
        assertTrue(affectsAccountBalance(excluded.copy(isLoanRepayment = true)))
        assertTrue(affectsAccountBalance(excluded.copy(keepInAccountBalance = true)))
        assertTrue(affectsAccountBalance(excluded, settlementTxIds = setOf(1L)))
        assertTrue(affectsAccountBalance(excluded.copy(originalExpenseId = 99L)))
    }

    @Test
    fun sharedSplitCreationAndEditReconciliation_preservesRepaidAmountAndRemovesStaleRows() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 100_000L))
        val foodCat = categoriesByKey.getValue("default_expense_food_dining").id
        val split = SplitDetails(
            payer = "You",
            splitMethod = SplitMethod.CUSTOM,
            participants = listOf("You", "Alice", "Bob"),
            shares = mapOf("You" to 4_000L, "Alice" to 3_000L, "Bob" to 3_000L),
        )
        val txId = repo.addTransaction(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = foodCat,
                description = "Dinner",
                amountPaise = 10_000L,
                isShared = true,
                mySharePaise = 4_000L,
                sharedWith = "Alice, Bob",
                splitDetails = SharedExpenseHelper.serialize(split),
            ),
        )
        assertEquals(90_000L, db.accounts().getById(bankId)!!.balancePaise)
        val owedRows = db.owed().getBySourceTransactionId(txId)
        assertEquals(2, owedRows.size)
        val aliceOwed = owedRows.first { it.personName == "Alice" }
        assertEquals(3_000L, aliceOwed.amountPaise)

        // Alice settles ₹10 (1000 paise) partially before user edits total split
        repo.settleOwed(aliceOwed.id, 1_000L, bankId, TestFixtures.FIXED_EPOCH_DAY)

        // Edit shared expense: Alice's share grows to 5000, Bob is removed from participants
        val updatedSplit = SplitDetails(
            payer = "You",
            splitMethod = SplitMethod.CUSTOM,
            participants = listOf("You", "Alice"),
            shares = mapOf("You" to 5_000L, "Alice" to 5_000L),
        )
        val savedTx = db.transactions().getById(txId)!!
        repo.updateTransaction(
            savedTx.copy(
                amountPaise = 10_000L,
                sharedWith = "Alice",
                splitDetails = SharedExpenseHelper.serialize(updatedSplit),
            ),
        )
        val afterOwed = db.owed().getBySourceTransactionId(txId)
        assertEquals(1, afterOwed.size)
        assertEquals("Alice", afterOwed.single().personName)
        assertEquals(1_000L, afterOwed.single().repaidAmountPaise)
        assertEquals(4_000L, afterOwed.single().amountPaise)

        // Un-sharing removes all owed rows derived from this expense
        repo.updateTransaction(db.transactions().getById(txId)!!.copy(isShared = false, splitDetails = "", sharedWith = ""))
        assertTrue(db.owed().getBySourceTransactionId(txId).isEmpty())
    }

    @Test
    fun payCard_createsPairedTransferAndCascadesOnEditAndDelete() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "SBI", bank = "SBI", balancePaise = 80_000L))
        val altBankId = db.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", balancePaise = 50_000L))
        val cardId = db.accounts().insert(TestFixtures.account(name = "Coral Card", isCreditCard = true, balancePaise = 15_000L))

        repo.payCard(cardId = cardId, sourceId = bankId, amountPaise = 10_000L, dateEpochDay = TestFixtures.FIXED_EPOCH_DAY)
        assertEquals(70_000L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(5_000L, db.accounts().getById(cardId)!!.balancePaise)

        val tx = db.transactions().observeAll().first().single()
        val cp = db.cardPayments().getByTransactionId(tx.id)
        assertNotNull(cp)
        assertEquals(10_000L, cp!!.amountPaise)
        assertEquals(bankId, cp.sourceAccountId)

        // Edit amount & source account cascades onto CardPaymentEntity and balances
        repo.updateTransaction(tx.copy(accountId = altBankId, amountPaise = 4_000L))
        assertEquals(80_000L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(46_000L, db.accounts().getById(altBankId)!!.balancePaise)
        assertEquals(11_000L, db.accounts().getById(cardId)!!.balancePaise)
        val updatedCp = db.cardPayments().getByTransactionId(tx.id)!!
        assertEquals(4_000L, updatedCp.amountPaise)
        assertEquals(altBankId, updatedCp.sourceAccountId)

        // Deleting transaction smart-deletes paired CardPaymentEntity and restores balances
        repo.deleteTransaction(tx.id)
        assertEquals(50_000L, db.accounts().getById(altBankId)!!.balancePaise)
        assertEquals(15_000L, db.accounts().getById(cardId)!!.balancePaise)
        assertNull(db.cardPayments().getByTransactionId(tx.id))
    }

    @Test
    fun updateTransaction_preservesStickyStatementVerifiedAndSyncProvenance() = runTest {
        val bankId = db.accounts().insert(
            TestFixtures.account(
                name = "HDFC",
                syncId = "acc-sync-1",
                syncStatus = SyncStatus.SYNCED,
                serverUpdatedAt = 500L,
                updatedAt = 500L,
            ),
        )
        val catId = categoriesByKey.getValue("default_expense_groceries").id
        val insertedId = db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = catId,
                amountPaise = 2_000L,
                isStatementVerified = true,
                externalHash = "stmt-hash-123",
                syncStatus = SyncStatus.SYNCED,
                serverUpdatedAt = 900L,
                updatedAt = 900L,
            ),
        )
        val original = db.transactions().getById(insertedId)!!
        db.clock = { 12_345L }

        // Caller passes stale copy with syncId="stale", isStatementVerified=false, externalHash=""
        repo.updateTransaction(
            original.copy(
                description = "Grocery Store Edited",
                amountPaise = 2_500L,
                isStatementVerified = false,
                externalHash = " ",
                syncId = "caller-overwrite-attempt",
                syncStatus = SyncStatus.PENDING_CREATE,
                serverUpdatedAt = null,
            ),
        )

        val persisted = db.transactions().getById(insertedId)!!
        assertEquals(original.syncId, persisted.syncId)
        assertEquals(900L, persisted.serverUpdatedAt)
        assertEquals(SyncStatus.PENDING_UPDATE, persisted.syncStatus)
        assertTrue(persisted.updatedAt >= original.updatedAt)
        assertEquals("stmt-hash-123", persisted.externalHash)
        assertTrue(persisted.isStatementVerified)
        assertEquals("Grocery Store Edited", persisted.description)
    }

    @Test
    fun smartDelete_softDeletesSyncedRowsOrWhileSyncEnabled_andHardDeletesOfflineOnly() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 10_000L))
        val catId = categoriesByKey.getValue("default_expense_other").id

        // 1. Offline-only & sync disabled -> hard delete
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = false))
        val offlineId = repo.addTransaction(TestFixtures.tx(accountId = bankId, categoryId = catId, amountPaise = 500L))
        repo.deleteTransaction(offlineId)
        assertNull(db.transactionsList.firstOrNull { it.id == offlineId })

        // 2. Local unsynced creation while sync enabled -> soft-deleted as PENDING_DELETE
        val coordinator = RecordingSyncCoordinator(enabled = true)
        SyncCoordinatorProvider.set(coordinator)
        val localWithSyncId = repo.addTransaction(TestFixtures.tx(accountId = bankId, categoryId = catId, amountPaise = 600L))
        repo.deleteTransaction(localWithSyncId)
        val tombstone = db.transactionsList.firstOrNull { it.id == localWithSyncId }
        assertNotNull(tombstone)
        assertNotNull(tombstone!!.deletedAt)
        assertEquals(SyncStatus.PENDING_DELETE, tombstone.syncStatus)
        assertTrue(SyncTables.TRANSACTIONS in coordinator.mutatedTables)

        // 3. Previously synced row even when sync later toggled off -> still soft-deleted as PENDING_DELETE
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = false))
        val syncedId = db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = catId,
                amountPaise = 700L,
                syncStatus = SyncStatus.SYNCED,
                serverUpdatedAt = 555L,
            ),
        )
        repo.deleteTransaction(syncedId)
        val syncedTombstone = db.transactionsList.firstOrNull { it.id == syncedId }
        assertNotNull(syncedTombstone)
        assertNotNull(syncedTombstone!!.deletedAt)
        assertEquals(SyncStatus.PENDING_DELETE, syncedTombstone.syncStatus)
    }

    @Test
    fun deleteTransaction_legacySingleLegTransferDoesNotCauseTwoXDrift_andTwoLegInvariantEnforced() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "Slice", bank = "Slice", balancePaise = 15_000L))
        // Legacy half-legged TRANSFER(destinationAccountId = null) row from pre-2.6.2 import
        val legacyTxId = db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                destinationAccountId = null,
                type = TransactionType.TRANSFER,
                amountPaise = 5_000L,
                description = "Self Transfer",
            ),
        )
        repo.deleteTransaction(legacyTxId)
        // Must not invert and add +5,000 to reach 20,000 (+2x drift)
        assertEquals(10_000L, db.accounts().getById(bankId)!!.balancePaise)

        // New TransactionType.TRANSFER writes must reject missing destinationAccountId
        val missingDstErr = runCatching {
            repo.addTransaction(
                TestFixtures.tx(accountId = bankId, destinationAccountId = null, type = TransactionType.TRANSFER, amountPaise = 1_000L),
            )
        }.exceptionOrNull()
        assertTrue(missingDstErr is IllegalArgumentException)
    }

    @Test
    fun deleteTransaction_detachesChildOriginalExpenseIdPreservingBalance_andRejectsInvalidAmountsAndCategories() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 50_000L))
        val expenseCat = categoriesByKey.getValue("default_expense_food_dining").id
        val incomeCat = categoriesByKey.getValue("default_income_refund").id

        val parentId = repo.addTransaction(
            TestFixtures.tx(accountId = bankId, categoryId = expenseCat, amountPaise = 2_000L, type = TransactionType.EXPENSE),
        )
        val childId = repo.addTransaction(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = incomeCat,
                description = "Partial Refund",
                amountPaise = 1_000L,
                type = TransactionType.INCOME,
                originalExpenseId = parentId,
                isLoanRepayment = false,
                isExcludedFromCalculations = true,
                keepInAccountBalance = false,
                affectsWalletBalance = true,
            ),
        )

        repo.deleteTransaction(parentId)
        val detachedChild = db.transactions().getById(childId)!!
        assertNull(detachedChild.originalExpenseId)
        assertTrue(detachedChild.keepInAccountBalance)
        assertFalse(detachedChild.isLoanRepayment)

        assertTrue(
            runCatching {
                repo.addTransaction(TestFixtures.tx(accountId = bankId, categoryId = expenseCat, amountPaise = 0L))
            }.exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            runCatching {
                repo.addTransaction(TestFixtures.tx(accountId = bankId, categoryId = 99_999L, amountPaise = 500L))
            }.exceptionOrNull() is IllegalStateException,
        )
    }
}
