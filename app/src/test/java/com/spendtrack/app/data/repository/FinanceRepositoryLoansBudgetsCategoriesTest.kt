package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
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

class FinanceRepositoryLoansBudgetsCategoriesTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var repo: FinanceRepository

    @Before
    fun setUp() {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        repo = FinanceRepository(db)
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun ensureStarterData_seeds19CategoriesAndCashAccountWithZeroUpdatedAt() = runTest {
        repo.ensureStarterData()

        val categories = db.categories().observeAll().first()
        val accounts = db.accounts().observeAll().first()
        assertEquals(19, categories.size)
        assertEquals(1, accounts.size)
        assertEquals("Cash", accounts.single().name)
        assertEquals(0L, accounts.single().updatedAt)
        assertTrue(categories.all { it.updatedAt == 0L })
        assertTrue(categories.mapNotNull { it.externalKey }.toSet().size == 19)
    }

    @Test
    fun loans_validateUpdateDetails_andReconcileRepayEditAndDelete() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 200_000L))
        val cardId = db.accounts().insert(TestFixtures.account(name = "Card", isCreditCard = true, balancePaise = 0L))
        val loanId = repo.addLoan(
            LoanEntity(
                name = "Home Loan",
                originalPrincipalPaise = 100_000L,
                currentOutstandingPaise = 80_000L,
                interestRateBps = 850,
                emiPaise = 10_000L,
                nextDueEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                remainingTenureMonths = 8,
                principalPaidPaise = 20_000L,
                interestPaidPaise = 5_000L,
            ),
        )

        // Mismatched expectedOutstanding rejected
        assertTrue(
            runCatching {
                repo.updateLoanDetails(
                    loanId = loanId,
                    name = "Home Loan",
                    originalPrincipalPaise = 100_000L,
                    principalPaidPaise = 20_000L,
                    interestRateBps = 850,
                    emiPaise = 10_000L,
                    nextDueEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                    remainingTenureMonths = 8,
                    interestPaidPaise = 5_000L,
                    includeInNetWorth = true,
                    expectedOutstandingPaise = 79_000L,
                )
            }.exceptionOrNull() is IllegalArgumentException,
        )

        // Valid update recalculates outstanding = total - paid
        val updatedLoan = repo.updateLoanDetails(
            loanId = loanId,
            name = "Home Loan Updated",
            originalPrincipalPaise = 120_000L,
            principalPaidPaise = 30_000L,
            interestRateBps = 825,
            emiPaise = 12_000L,
            nextDueEpochDay = TestFixtures.FIXED_EPOCH_DAY + 30L,
            remainingTenureMonths = 9,
            interestPaidPaise = 6_000L,
            includeInNetWorth = false,
        )
        assertEquals(90_000L, updatedLoan.currentOutstandingPaise)

        // Credit card cannot repay loan
        assertTrue(
            runCatching { repo.repayLoan(loanId, cardId, 5_000L, TestFixtures.FIXED_EPOCH_DAY) }
                .exceptionOrNull() is IllegalArgumentException,
        )

        // Repay 15_000 from bank
        val repayTxId = repo.repayLoan(loanId, bankId, 15_000L, TestFixtures.FIXED_EPOCH_DAY, "EMI #1")
        assertEquals(75_000L, db.loans().getById(loanId)!!.currentOutstandingPaise)
        assertEquals(45_000L, db.loans().getById(loanId)!!.principalPaidPaise)
        assertEquals(185_000L, db.accounts().getById(bankId)!!.balancePaise)
        val repayTx = db.transactions().getById(repayTxId)!!
        assertTrue(repayTx.isLoanRepayment)
        assertTrue(repayTx.isExcludedFromCalculations)

        // Editing repayment amount adjusts loan & bank balance delta cleanly
        repo.updateTransaction(repayTx.copy(amountPaise = 20_000L))
        assertEquals(70_000L, db.loans().getById(loanId)!!.currentOutstandingPaise)
        assertEquals(50_000L, db.loans().getById(loanId)!!.principalPaidPaise)
        assertEquals(180_000L, db.accounts().getById(bankId)!!.balancePaise)

        // Deleting repayment restores loan outstanding and bank balance
        repo.deleteTransaction(repayTxId)
        assertEquals(90_000L, db.loans().getById(loanId)!!.currentOutstandingPaise)
        assertEquals(30_000L, db.loans().getById(loanId)!!.principalPaidPaise)
        assertEquals(200_000L, db.accounts().getById(bankId)!!.balancePaise)
    }

    @Test
    fun budgets_saveAndCarryForwardLimitsAcrossMonthsWithoutSpending() = runTest {
        val categories = TestFixtures.seedStandardCategories(db)
        val foodCat = categories.getValue("default_expense_food_dining").id
        val rentCat = categories.getValue("default_expense_rent").id

        repo.saveBudget(foodCat, "2026-10", 500_00L)
        repo.saveBudget(rentCat, "2026-10", 1_500_00L)
        repo.saveBudget(foodCat, "2026-10", 600_00L) // updates existing limit
        assertEquals(600_00L, db.budgets().find(foodCat, "2026-10")!!.limitPaise)

        repo.ensureBudgetMonth("2026-12")
        val decBudgets = db.budgets().forMonth("2026-12")
        assertEquals(2, decBudgets.size)
        assertEquals(600_00L, decBudgets.first { it.categoryId == foodCat }.limitPaise)
        assertEquals(1_500_00L, decBudgets.first { it.categoryId == rentCat }.limitPaise)

        // Calling ensureBudgetMonth when target month already has budgets is a no-op
        repo.saveBudget(foodCat, "2026-12", 800_00L)
        repo.ensureBudgetMonth("2026-12")
        assertEquals(800_00L, db.budgets().find(foodCat, "2026-12")!!.limitPaise)
    }

    @Test
    fun updateCategory_cascadesRecordAsIncomeWhileProtectingSettlementRows() = runTest {
        val cats = TestFixtures.seedStandardCategories(db)
        val accId = db.accounts().insert(TestFixtures.account(balancePaise = 10_000L))
        val refundCat = cats.getValue("default_income_refund")

        val normalIncomeId = db.transactions().insert(
            TestFixtures.tx(
                accountId = accId,
                categoryId = refundCat.id,
                description = "Amazon Refund",
                type = TransactionType.INCOME,
                recordAsIncome = true,
            ),
        )
        val linkedAllocId = db.transactions().insert(
            TestFixtures.tx(
                accountId = accId,
                categoryId = refundCat.id,
                description = "Payment from Bob",
                type = TransactionType.INCOME,
                isExcludedFromCalculations = true,
                keepInAccountBalance = true,
                recordAsIncome = true,
            ),
        )
        val linkedOwedId = db.owed().insert(
            OwedEntity(
                personName = "Bob",
                amountPaise = 0L,
                originalAmountPaise = 1_000L,
                repaidAmountPaise = 1_000L,
                direction = OwedDirection.OWED_TO_ME,
            ),
        )
        db.settlementAllocations().insert(
            SettlementAllocationEntity(
                settlementTransactionId = linkedAllocId,
                owedId = linkedOwedId,
                appliedPaise = 1_000L,
                personName = "Bob",
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                affectedAccountBalance = true,
            ),
        )
        val legacyLinkedId = db.transactions().insert(
            TestFixtures.tx(
                accountId = accId,
                categoryId = refundCat.id,
                description = "Settlement from Alice",
                type = TransactionType.INCOME,
                originalExpenseId = 50L,
                recordAsIncome = true,
            ),
        )

        repo.updateCategory(refundCat.copy(recordAsIncome = false))

        assertFalse(db.transactions().getById(normalIncomeId)!!.recordAsIncome)
        assertTrue(db.transactions().getById(linkedAllocId)!!.recordAsIncome)
        assertTrue(db.transactions().getById(legacyLinkedId)!!.recordAsIncome)
    }

    @Test
    fun deleteCategory_guardsSystemAndDirtyTombstoneRefs_andRemapsCleanRules() = runTest {
        val cats = TestFixtures.seedStandardCategories(db)
        val fallbackExpense = cats.getValue("default_expense_other")
        val roundoffExpense = cats.getValue("system_roundoff_expense")

        // System categories cannot be deleted
        assertFalse(repo.deleteCategory(fallbackExpense))
        assertFalse(repo.deleteCategory(roundoffExpense))

        val accId = db.accounts().insert(TestFixtures.account(balancePaise = 50_000L))
        val customCatId = db.categories().insert(
            CategoryEntity(name = "Custom Hobby", isIncomeCategory = false, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 50L),
        )
        val customCat = db.categories().getById(customCatId)!!

        // Referenced by dirty deleted transaction (tombstone) -> disables instead of soft-deleting
        val dirtyTombstoneTxId = db.transactions().insert(
            TestFixtures.tx(
                accountId = accId,
                categoryId = customCatId,
                syncStatus = SyncStatus.PENDING_DELETE,
                deletedAt = 123L,
                serverUpdatedAt = 50L,
            ),
        )
        assertTrue(repo.deleteCategory(customCat))
        val disabledRow = db.categoriesList.first { it.id == customCatId }
        assertTrue(disabledRow.isDisabled)
        assertNull(disabledRow.deletedAt)
        assertEquals(SyncStatus.PENDING_UPDATE, disabledRow.syncStatus)

        // Once dirty tombstone is acknowledged/removed, active merchant rule is remapped to fallback before soft-delete
        db.transactionsList.removeAll { it.id == dirtyTombstoneTxId }
        db.merchantRules().upsert(
            MerchantRuleEntity(
                normalizedMerchant = "hobby_shop",
                categoryId = customCatId,
                defaultType = TransactionType.EXPENSE,
                lastUpdatedAt = TestFixtures.FIXED_NOW_MS,
            ),
        )
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = true))
        assertTrue(repo.deleteCategory(disabledRow))
        val softDeletedCat = db.categoriesList.first { it.id == customCatId }
        assertNotNull(softDeletedCat.deletedAt)
        assertEquals(SyncStatus.PENDING_DELETE, softDeletedCat.syncStatus)
        assertEquals(fallbackExpense.id, db.merchantRules().getByMerchant("hobby_shop")!!.categoryId)
    }

    @Test
    fun personLifecycle_revivesTombstoneOnReCreate_propagatesRename_andGuardsHistoricalDelete() = runTest {
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = true))
        val aliceId = repo.createPerson("Alice")
        repo.deletePerson(aliceId) // no history -> soft-deleted under sync enabled
        val tombstone = db.peopleList.first { it.id == aliceId }
        assertNotNull(tombstone.deletedAt)
        assertEquals(SyncStatus.PENDING_DELETE, tombstone.syncStatus)

        // Creating again revives tombstone with same id and updated status
        val revivedId = repo.createPerson("  Alice  ")
        assertEquals(aliceId, revivedId)
        val revived = db.people().getById(aliceId)!!
        assertNull(revived.deletedAt)

        // Add shared tx, owed, and recurring tx referencing Alice, then rename -> cascades everywhere
        val accId = db.accounts().insert(TestFixtures.account())
        val cats = TestFixtures.seedStandardCategories(db)
        val foodCat = cats.getValue("default_expense_food_dining").id
        val split = SplitDetails(
            payer = "You",
            splitMethod = SplitMethod.EQUAL,
            participants = listOf("You", "Alice"),
            shares = mapOf("You" to 1_000L, "Alice" to 1_000L),
        )
        val sharedTxId = repo.addTransaction(
            TestFixtures.tx(
                accountId = accId,
                categoryId = foodCat,
                amountPaise = 2_000L,
                isShared = true,
                sharedWith = "Alice",
                splitDetails = SharedExpenseHelper.serialize(split),
            ),
        )
        db.recurringTransactions().insert(
            RecurringTransactionEntity(
                description = "Split Rent",
                amountPaise = 5_000L,
                categoryId = foodCat,
                accountId = accId,
                type = TransactionType.EXPENSE,
                frequency = RecurrenceFrequency.MONTHLY,
                startDateEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                nextOccurrenceEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                isShared = true,
                sharedWith = "Alice",
            ),
        )

        repo.renamePerson(aliceId, "Alice Verma")
        assertEquals("Alice Verma", db.people().getById(aliceId)!!.name)
        assertEquals("Alice Verma", db.transactions().getById(sharedTxId)!!.sharedWith)
        assertEquals("Alice Verma", db.owed().getBySourceTransactionId(sharedTxId).single().personName)
        assertEquals("Alice Verma", db.recurringTransactions().getSharedSchedules().single().sharedWith)

        // Historical delete must throw
        assertTrue(runCatching { repo.deletePerson(aliceId) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun personRevivalClearsPendingDelete_andRenameWorksAlongsideTombstone() = runTest {
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = true))
        val bobId = db.people().insert(
            PersonEntity(
                name = "Bob",
                normalizedName = "bob",
                syncId = "person-bob",
                syncStatus = SyncStatus.PENDING_DELETE,
                deletedAt = 1_000L,
                updatedAt = 1_000L,
                serverUpdatedAt = 500L,
            ),
        )
        val revivedId = repo.createPerson("Bob")
        assertEquals(bobId, revivedId)
        val revived = db.people().getById(bobId)!!
        assertNull(revived.deletedAt)
        assertEquals(SyncStatus.PENDING_UPDATE, revived.syncStatus)

        // Coexisting tombstone with same normalizedName doesn't block renamePerson
        db.people().insert(
            PersonEntity(
                name = "Charlie",
                normalizedName = "charlie",
                syncId = "person-charlie-old",
                syncStatus = SyncStatus.PENDING_DELETE,
                deletedAt = 1_000L,
                updatedAt = 1_000L,
                serverUpdatedAt = 500L,
            ),
        )
        repo.renamePerson(bobId, "Charlie")
        assertEquals("Charlie", db.people().getById(bobId)!!.name)
    }

    @Test
    fun deleteLoan_detachesChildRepaymentsAtomicallyAndNoOpsOnMissing_andCategoryUpdateStampsNow() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 100_000L))
        val loan = LoanEntity(
            name = "Personal Loan",
            originalPrincipalPaise = 50_000L,
            currentOutstandingPaise = 40_000L,
            interestRateBps = 1_000,
            emiPaise = 5_000L,
            nextDueEpochDay = TestFixtures.FIXED_EPOCH_DAY,
            remainingTenureMonths = 8,
            principalPaidPaise = 10_000L,
            interestPaidPaise = 1_000L,
        )
        val loanId = repo.addLoan(loan)
        val savedLoan = db.loans().getById(loanId)!!
        val cats = TestFixtures.seedStandardCategories(db)
        val incCat = cats.getValue("default_income_refund")
        val repayTxId = db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = incCat.id,
                description = "Loan Repayment: Personal Loan",
                amountPaise = 5_000L,
                originalExpenseId = loanId,
                isLoanRepayment = true,
            ),
        )

        repo.deleteLoan(savedLoan)
        assertNull(db.loans().getById(loanId))
        val detachedRepay = db.transactions().getById(repayTxId)!!
        assertNull(detachedRepay.originalExpenseId)

        // Repeating delete on nonexistent loan is safe; updateAccount rejects missing/blank account
        repo.deleteLoan(savedLoan.copy(id = 99_999L))
        assertTrue(runCatching { repo.updateAccount(TestFixtures.account(id = 99_999L, name = "Ghost")) }.exceptionOrNull() is IllegalStateException)

        val linkedTxId = db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = incCat.id,
                type = TransactionType.INCOME,
                amountPaise = 1_000L,
                recordAsIncome = true,
            ),
        )
        val beforeUpdate = System.currentTimeMillis()
        repo.updateCategory(incCat.copy(recordAsIncome = false))
        val updatedTx = db.transactions().getById(linkedTxId)!!
        assertTrue(updatedTx.updatedAt in beforeUpdate..System.currentTimeMillis())
        assertFalse(updatedTx.recordAsIncome)
    }
}
