package com.spendtrack.app

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.DataHealthAuditor
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.importer.model.*
import com.spendtrack.app.importer.repository.ImportRepository
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingChartsCalculator
import com.spendtrack.app.ui.computeDailySpendingSeries
import com.spendtrack.app.ui.dashboard.TopBudgetsCalculator
import com.spendtrack.app.ui.spending.DateFilterType
import com.spendtrack.app.ui.spending.TransactionDateFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.Executor

class ImportedTransactionMutationTest {

    private lateinit var fakeDb: MutationTestSpendTrackDatabase
    private lateinit var financeRepo: FinanceRepository
    private lateinit var importRepo: ImportRepository

    @Before
    fun setUp() {
        fakeDb = MutationTestSpendTrackDatabase()
        financeRepo = FinanceRepository(fakeDb)
        importRepo = ImportRepository(fakeDb)

        // Seed accounts
        fakeDb.accountsList.add(
            AccountEntity(id = 1L, name = "ICICI Savings", bank = "ICICI", balancePaise = 100000L, isCreditCard = false)
        )
        fakeDb.accountsList.add(
            AccountEntity(id = 2L, name = "HDFC Savings", bank = "HDFC", balancePaise = 200000L, isCreditCard = false)
        )
        fakeDb.accountsList.add(
            AccountEntity(id = 3L, name = "ICICI Coral Card", bank = "ICICI", balancePaise = 50000L, isCreditCard = true)
        )

        // Seed categories
        fakeDb.categoriesList.add(CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false))
        fakeDb.categoriesList.add(CategoryEntity(id = 2L, name = "Transport", isIncomeCategory = false))
        fakeDb.categoriesList.add(CategoryEntity(id = 3L, name = "Shopping", isIncomeCategory = false))
        fakeDb.categoriesList.add(CategoryEntity(id = 4L, name = "Other", isIncomeCategory = false, isSystemFallback = true))
        fakeDb.categoriesList.add(CategoryEntity(id = 5L, name = "Salary", isIncomeCategory = true))
        fakeDb.categoriesList.add(CategoryEntity(id = 6L, name = "Other income", isIncomeCategory = true))
    }

    private suspend fun importSampleTransaction(
        dateEpochDay: Long = LocalDate.of(2026, 5, 15).toEpochDay(),
        merchant: String = "SWIGGY IN",
        amountPaise: Long = 16600L,
        direction: Direction = Direction.DEBIT,
        type: ImporterTransactionType = ImporterTransactionType.EXPENSE,
        sourceAccountId: Long = 1L,
        categoryId: Long? = 1L,
        destinationAccountId: Long? = null
    ): Long {
        val tx = NormalizedTransaction(
            dateEpochDay = dateEpochDay,
            amountPaise = amountPaise,
            direction = direction,
            rawNarration = merchant,
            normalizedMerchant = merchant,
            referenceNumber = null,
            transactionType = type,
            sourceAccountId = sourceAccountId,
            destinationAccountId = destinationAccountId,
            sourceFilename = "statement.pdf",
            parserIdentifier = "test_parser",
            duplicateFingerprint = "fingerprint_${System.nanoTime()}",
            categoryId = categoryId,
            reviewStatus = ReviewStatus.ACCEPTED
        )
        val fileEntry = StatementFileEntry(
            uri = null,
            filename = "statement.pdf",
            format = com.spendtrack.app.importer.detector.StatementFormat.ICICI_SAVINGS,
            fileHash = "hash1"
        )
        val batch = ImportBatch(
            files = listOf(fileEntry),
            accountMappings = mapOf("statement.pdf" to sourceAccountId),
            transactions = listOf(tx)
        )
        val result = importRepo.commitAcceptedBatch(batch, listOf(tx))
        assertTrue("Import must succeed", result.isSuccess)
        return fakeDb.transactionsList.last().id
    }

    // -------------------------------------------------------------------------
    // TEST A: Import a transaction -> edit merchant -> save -> verify persisted
    // -------------------------------------------------------------------------
    @Test
    fun testA_importTransaction_editMerchant_persisted() = runBlocking {
        val txId = importSampleTransaction(merchant = "SWIGGY IN")
        val original = fakeDb.transactions().getById(txId)
        assertNotNull(original)
        assertEquals("SWIGGY IN", original!!.description)

        val updated = original.copy(description = "ZOMATO RESTAURANT")
        financeRepo.updateTransaction(updated)

        val persisted = fakeDb.transactions().getById(txId)
        assertNotNull(persisted)
        assertEquals("ZOMATO RESTAURANT", persisted!!.description)
        assertEquals(original.amountPaise, persisted.amountPaise)
    }

    // -------------------------------------------------------------------------
    // TEST B: Import a transaction -> edit amount -> save -> verify persisted & balance updated
    // -------------------------------------------------------------------------
    @Test
    fun testB_importTransaction_editAmount_persisted() = runBlocking {
        // Initial Account 1 balance = 100,000. After importing 16,600 expense: 100,000 - 16,600 = 83,400.
        val txId = importSampleTransaction(amountPaise = 16600L)
        val accAfterImport = fakeDb.accounts().getById(1L)!!
        assertEquals(83400L, accAfterImport.balancePaise)

        // Edit amount to 25,000
        val original = fakeDb.transactions().getById(txId)!!
        financeRepo.updateTransaction(original.copy(amountPaise = 25000L))

        val persisted = fakeDb.transactions().getById(txId)!!
        assertEquals(25000L, persisted.amountPaise)

        // Account balance should now reflect 100,000 - 25,000 = 75,000
        val accAfterEdit = fakeDb.accounts().getById(1L)!!
        assertEquals(75000L, accAfterEdit.balancePaise)
    }

    // -------------------------------------------------------------------------
    // TEST C: Import a transaction -> edit category -> save -> verify persisted
    // -------------------------------------------------------------------------
    @Test
    fun testC_importTransaction_editCategory_persisted() = runBlocking {
        val txId = importSampleTransaction(categoryId = 1L) // Food
        val original = fakeDb.transactions().getById(txId)!!
        assertEquals(1L, original.categoryId)

        financeRepo.updateTransaction(original.copy(categoryId = 3L)) // Shopping

        val persisted = fakeDb.transactions().getById(txId)!!
        assertEquals(3L, persisted.categoryId)
    }

    // -------------------------------------------------------------------------
    // TEST D: Import a transaction -> edit account -> save -> verify persisted & balances updated
    // -------------------------------------------------------------------------
    @Test
    fun testD_importTransaction_editAccount_persisted() = runBlocking {
        // Imported on Account 1 (ICICI Savings, initial 100,000)
        val txId = importSampleTransaction(amountPaise = 20000L, sourceAccountId = 1L)
        assertEquals(80000L, fakeDb.accounts().getById(1L)!!.balancePaise)
        assertEquals(200000L, fakeDb.accounts().getById(2L)!!.balancePaise)

        // Move to Account 2 (HDFC Savings, initial 200,000)
        val original = fakeDb.transactions().getById(txId)!!
        financeRepo.updateTransaction(original.copy(accountId = 2L))

        val persisted = fakeDb.transactions().getById(txId)!!
        assertEquals(2L, persisted.accountId)

        // Account 1 restored to 100,000, Account 2 debited to 180,000
        assertEquals(100000L, fakeDb.accounts().getById(1L)!!.balancePaise)
        assertEquals(180000L, fakeDb.accounts().getById(2L)!!.balancePaise)
    }

    // -------------------------------------------------------------------------
    // TEST E: Import a transaction -> edit date -> save -> verify persisted
    // -------------------------------------------------------------------------
    @Test
    fun testE_importTransaction_editDate_persisted() = runBlocking {
        val initialDate = LocalDate.of(2026, 5, 15).toEpochDay()
        val newDate = LocalDate.of(2026, 5, 20).toEpochDay()
        val txId = importSampleTransaction(dateEpochDay = initialDate)

        val original = fakeDb.transactions().getById(txId)!!
        financeRepo.updateTransaction(original.copy(dateEpochDay = newDate))

        val persisted = fakeDb.transactions().getById(txId)!!
        assertEquals(newDate, persisted.dateEpochDay)
    }

    // -------------------------------------------------------------------------
    // TEST F: Import a transaction -> delete -> verify DAO contains zero matching transaction
    // -------------------------------------------------------------------------
    @Test
    fun testF_importTransaction_delete_persisted() = runBlocking {
        // Initial Account 1 balance = 100,000
        val txId = importSampleTransaction(amountPaise = 16600L, sourceAccountId = 1L)
        assertEquals(83400L, fakeDb.accounts().getById(1L)!!.balancePaise)
        assertEquals(1, fakeDb.transactionsList.size)

        financeRepo.deleteTransaction(txId)

        assertEquals("Transaction must be deleted from Room", 0, fakeDb.transactionsList.size)
        assertNull("getById must return null", fakeDb.transactions().getById(txId))
        // Account balance must be restored
        assertEquals(100000L, fakeDb.accounts().getById(1L)!!.balancePaise)
    }

    // -------------------------------------------------------------------------
    // TEST G: Import multiple transactions -> edit one -> delete another -> verify
    // -------------------------------------------------------------------------
    @Test
    fun testG_importMultiple_editOne_deleteAnother() = runBlocking {
        val tx1Id = importSampleTransaction(merchant = "Merchant 1", amountPaise = 10000L)
        val tx2Id = importSampleTransaction(merchant = "Merchant 2", amountPaise = 20000L)
        val tx3Id = importSampleTransaction(merchant = "Merchant 3", amountPaise = 30000L)
        assertEquals(3, fakeDb.transactionsList.size)

        // Edit tx1
        val tx1 = fakeDb.transactions().getById(tx1Id)!!
        financeRepo.updateTransaction(tx1.copy(description = "Merchant 1 Edited"))

        // Delete tx2
        financeRepo.deleteTransaction(tx2Id)

        // Verify tx1 remains and is edited
        val persisted1 = fakeDb.transactions().getById(tx1Id)
        assertNotNull(persisted1)
        assertEquals("Merchant 1 Edited", persisted1!!.description)

        // Verify tx2 is absent
        val persisted2 = fakeDb.transactions().getById(tx2Id)
        assertNull(persisted2)

        // Verify tx3 remains unchanged
        val persisted3 = fakeDb.transactions().getById(tx3Id)
        assertNotNull(persisted3)
        assertEquals("Merchant 3", persisted3!!.description)
        assertEquals(30000L, persisted3.amountPaise)

        assertEquals(2, fakeDb.transactionsList.size)
    }

    // -------------------------------------------------------------------------
    // TEST H: Perform edit -> delete -> edit on different imported transactions sequentially
    // -------------------------------------------------------------------------
    @Test
    fun testH_sequentialEditDeleteEdit() = runBlocking {
        val tx1Id = importSampleTransaction(merchant = "Seq 1", amountPaise = 5000L)
        val tx2Id = importSampleTransaction(merchant = "Seq 2", amountPaise = 10000L)
        val tx3Id = importSampleTransaction(merchant = "Seq 3", amountPaise = 15000L)

        // 1. Edit tx1
        val tx1 = fakeDb.transactions().getById(tx1Id)!!
        financeRepo.updateTransaction(tx1.copy(amountPaise = 7500L))

        // 2. Delete tx2
        financeRepo.deleteTransaction(tx2Id)

        // 3. Edit tx3
        val tx3 = fakeDb.transactions().getById(tx3Id)!!
        financeRepo.updateTransaction(tx3.copy(description = "Seq 3 Updated"))

        assertEquals(2, fakeDb.transactionsList.size)
        assertEquals(7500L, fakeDb.transactions().getById(tx1Id)!!.amountPaise)
        assertNull(fakeDb.transactions().getById(tx2Id))
        assertEquals("Seq 3 Updated", fakeDb.transactions().getById(tx3Id)!!.description)
    }

    // -------------------------------------------------------------------------
    // TEST I: Verify dashboard/transaction lists refresh correctly after update & delete
    // -------------------------------------------------------------------------
    @Test
    fun testI_dashboardAndListsRefreshCorrectly() = runBlocking {
        val mayMonth = YearMonth.of(2026, 5)
        val may15 = LocalDate.of(2026, 5, 15).toEpochDay()
        val tx1Id = importSampleTransaction(dateEpochDay = may15, merchant = "Food item", amountPaise = 10000L, categoryId = 1L)
        val tx2Id = importSampleTransaction(dateEpochDay = may15, merchant = "Transport item", amountPaise = 5000L, categoryId = 2L)

        // Initial filter
        val filter = TransactionDateFilter(type = DateFilterType.ALL_DATES)
        val list1 = TransactionDateFilter.filterTransactions(
            transactions = fakeDb.transactionsList,
            categoryFilter = null,
            dateFilter = filter,
            categories = fakeDb.categoriesList,
            accounts = fakeDb.accountsList
        )
        assertEquals(2, list1.size)

        // Top budgets calculation
        val spentCat1 = TopBudgetsCalculator.calculateCategorySpendingPaise(fakeDb.transactionsList, 1L, mayMonth.toString())
        assertEquals(10000L, spentCat1)

        // Delete tx1
        financeRepo.deleteTransaction(tx1Id)

        val listAfterDelete = TransactionDateFilter.filterTransactions(
            transactions = fakeDb.transactionsList,
            categoryFilter = null,
            dateFilter = filter,
            categories = fakeDb.categoriesList,
            accounts = fakeDb.accountsList
        )
        assertEquals(1, listAfterDelete.size)
        assertEquals(tx2Id, listAfterDelete[0].id)

        // Recalculate spending after delete
        val spentAfterDelete = TopBudgetsCalculator.calculateCategorySpendingPaise(fakeDb.transactionsList, 1L, mayMonth.toString())
        assertEquals(0L, spentAfterDelete)

        // Update tx2 amount
        val tx2 = fakeDb.transactions().getById(tx2Id)!!
        financeRepo.updateTransaction(tx2.copy(amountPaise = 8000L))

        val spentCat2 = TopBudgetsCalculator.calculateCategorySpendingPaise(fakeDb.transactionsList, 2L, mayMonth.toString())
        assertEquals(8000L, spentCat2)
    }

    // -------------------------------------------------------------------------
    // TEST J: Verify no exception occurs when an imported transaction has nullable/missing category or account metadata
    // -------------------------------------------------------------------------
    @Test
    fun testJ_noExceptionOnNullableOrMissingMetadata() = runBlocking {
        // Case 1: Imported transfer with NULL destinationAccountId (single statement self transfer)
        val transferId = importSampleTransaction(
            merchant = "Self Transfer",
            amountPaise = 15000L,
            direction = Direction.DEBIT,
            type = ImporterTransactionType.TRANSFER,
            sourceAccountId = 1L,
            categoryId = 0L,
            destinationAccountId = null
        )
        val importedTransfer = fakeDb.transactions().getById(transferId)!!
        assertEquals(TransactionType.TRANSFER, importedTransfer.type)
        assertNull("destinationAccountId must be null", importedTransfer.destinationAccountId)

        // Edit the transfer without destinationAccountId - MUST NOT CRASH
        financeRepo.updateTransaction(importedTransfer.copy(description = "Self Transfer Edited"))
        assertEquals("Self Transfer Edited", fakeDb.transactions().getById(transferId)!!.description)

        // Delete the transfer without destinationAccountId - MUST NOT CRASH
        financeRepo.deleteTransaction(transferId)
        assertNull(fakeDb.transactions().getById(transferId))

        // Case 2: Imported transaction with categoryId = 0L (Uncategorized)
        val uncategorizedId = importSampleTransaction(
            merchant = "Unknown Store",
            amountPaise = 5000L,
            categoryId = 0L,
            sourceAccountId = 1L
        )
        val uncatTx = fakeDb.transactions().getById(uncategorizedId)!!
        assertEquals(0L, uncatTx.categoryId)

        // Edit merchant & amount - MUST NOT CRASH
        financeRepo.updateTransaction(uncatTx.copy(description = "Known Store", amountPaise = 6000L))
        val updatedUncat = fakeDb.transactions().getById(uncategorizedId)!!
        assertEquals("Known Store", updatedUncat.description)

        // Delete - MUST NOT CRASH
        financeRepo.deleteTransaction(uncategorizedId)
        assertNull(fakeDb.transactions().getById(uncategorizedId))

        // Case 3: Transaction referencing nonexistent account (e.g. account 999L deleted)
        val orphanTx = TransactionEntity(
            id = 9999L,
            dateEpochDay = LocalDate.now().toEpochDay(),
            description = "Orphan",
            amountPaise = 1000L,
            categoryId = 0L,
            accountId = 999L,
            type = TransactionType.EXPENSE
        )
        fakeDb.transactionsList.add(orphanTx)

        // Update orphan - MUST NOT CRASH
        financeRepo.updateTransaction(orphanTx.copy(description = "Orphan Updated"))
        assertEquals("Orphan Updated", fakeDb.transactions().getById(9999L)!!.description)

        // Delete orphan - MUST NOT CRASH
        financeRepo.deleteTransaction(9999L)
        assertNull(fakeDb.transactions().getById(9999L))
    }

    @Test
    fun testCardPaymentImport_guardsExcludedBalancesAndRejectsSelfTransfersInRepair() = runBlocking {
        val payDate = LocalDate.of(2026, 11, 10).toEpochDay()
        val bankBefore = fakeDb.accounts().getById(1L)!!.balancePaise // 100,000
        val cardBefore = fakeDb.accounts().getById(3L)!!.balancePaise // 50,000

        // 1. Standalone CC statement import (destinationAccountId = null, sourceAccountId = card 3L):
        //    must NOT set CardPaymentEntity.sourceAccountId = 3L and must NOT emit self-transfers in audit/repair
        val standaloneCardPay = NormalizedTransaction(
            dateEpochDay = payDate,
            amountPaise = 10_000L,
            direction = Direction.CREDIT,
            rawNarration = "BBPS Payment received",
            normalizedMerchant = "BBPS Payment received",
            referenceNumber = "13292419188",
            transactionType = ImporterTransactionType.CARD_PAYMENT,
            sourceAccountId = 3L,
            destinationAccountId = null,
            sourceFilename = "card.pdf",
            parserIdentifier = "ICICI_CC_V1",
            duplicateFingerprint = "cc_pay_1",
            reviewStatus = ReviewStatus.ACCEPTED,
        )
        // 2. Excluded CARD_PAYMENT (from bank 1L -> card 3L, isExcludedFromCalculations = true):
        //    must NOT mutate bank 1L or card 3L balances
        val excludedLinkedCardPay = NormalizedTransaction(
            dateEpochDay = payDate + 1,
            amountPaise = 20_000L,
            direction = Direction.DEBIT,
            rawNarration = "Excluded Card Pay",
            normalizedMerchant = "Excluded Card Pay",
            referenceNumber = null,
            transactionType = ImporterTransactionType.CARD_PAYMENT,
            sourceAccountId = 1L,
            destinationAccountId = 3L,
            sourceFilename = "bank.pdf",
            parserIdentifier = "ICICI_V1",
            duplicateFingerprint = "bank_pay_2",
            isExcludedFromCalculations = true,
            reviewStatus = ReviewStatus.ACCEPTED,
        )

        val batch = ImportBatch(
            files = listOf(
                StatementFileEntry(null, "card.pdf", com.spendtrack.app.importer.detector.StatementFormat.ICICI_CREDIT_CARD, "h_card"),
                StatementFileEntry(null, "bank.pdf", com.spendtrack.app.importer.detector.StatementFormat.ICICI_SAVINGS, "h_bank"),
            ),
            accountMappings = mapOf("card.pdf" to 3L, "bank.pdf" to 1L),
            transactions = listOf(standaloneCardPay, excludedLinkedCardPay),
        )
        val res = importRepo.commitAcceptedBatch(batch, listOf(standaloneCardPay, excludedLinkedCardPay))
        assertTrue(res.isSuccess)

        // Standalone credit card payment updated card by -10,000 ONLY (excluded payment touched neither account)
        assertEquals(bankBefore, fakeDb.accounts().getById(1L)!!.balancePaise)
        assertEquals(cardBefore - 10_000L, fakeDb.accounts().getById(3L)!!.balancePaise)
        val standaloneCp = fakeDb.cardPaymentsList.first { it.amountPaise == 10_000L }
        assertEquals(3L, standaloneCp.cardAccountId)
        assertEquals(0L, standaloneCp.sourceAccountId)

        // Add legacy corrupted self-referential CardPaymentEntity and verify DataHealthAuditor/repairDataHealth reject it
        fakeDb.cardPayments().insert(
            CardPaymentEntity(cardAccountId = 3L, sourceAccountId = 3L, amountPaise = 5_000L, dateEpochDay = payDate + 2)
        )
        val audit = DataHealthAuditor.analyze(
            accounts = fakeDb.accountsList,
            categories = fakeDb.categoriesList,
            transactions = fakeDb.transactionsList,
            owed = fakeDb.owedList,
            settlementAllocations = emptyList(),
            cardPayments = fakeDb.cardPaymentsList,
            recurringTransactions = emptyList(),
            recurringOccurrences = emptyList(),
            fixedDeposits = emptyList(),
        )
        assertTrue("Standalone and self-referential card payments must not ask to synthesize self-transfers", audit.unpairedCardPayments.isEmpty())

        val repairSummary = financeRepo.repairDataHealth(LocalDate.of(2026, 11, 20))
        assertEquals(0, repairSummary.cardPaymentsPaired)
        assertTrue(fakeDb.transactionsList.none { it.type == TransactionType.TRANSFER && it.accountId == it.destinationAccountId })
    }

    @Test
    fun test_updateTransaction_preservesSyncMetadataAndUpdatesBudgetsAndCharts() = runBlocking {
        val billsCatId = fakeDb.categories().insert(CategoryEntity(name = "Bills", isIncomeCategory = false))
        val shoppingCatId = 3L
        val mayDate = LocalDate.of(2026, 5, 15)
        fakeDb.budgetsList += BudgetEntity(id = 1L, categoryId = billsCatId, monthKey = "2026-05", limitPaise = 50_000L)
        fakeDb.budgetsList += BudgetEntity(id = 2L, categoryId = shoppingCatId, monthKey = "2026-05", limitPaise = 50_000L)

        val txId = financeRepo.addTransaction(
            TransactionEntity(
                dateEpochDay = mayDate.toEpochDay(),
                description = "Utility Bill",
                amountPaise = 12_000L,
                categoryId = billsCatId,
                accountId = 1L,
                type = TransactionType.EXPENSE,
                externalHash = "bills-hash-1",
                syncId = "orig-tx-sync-id",
                syncStatus = SyncStatus.SYNCED,
                updatedAt = 4_000L,
                serverUpdatedAt = 5_000L,
            )
        )

        // Caller constructs a new TransactionEntity without sync metadata
        financeRepo.updateTransaction(
            TransactionEntity(
                id = txId,
                dateEpochDay = mayDate.toEpochDay(),
                description = "Reassigned Purchase",
                amountPaise = 12_000L,
                categoryId = shoppingCatId,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            )
        )

        val persisted = fakeDb.transactions().getById(txId)!!
        assertEquals("orig-tx-sync-id", persisted.syncId)
        assertEquals(SyncStatus.PENDING_UPDATE, persisted.syncStatus)
        assertEquals(5_000L, persisted.serverUpdatedAt)
        assertEquals("bills-hash-1", persisted.externalHash)
        assertEquals(shoppingCatId, persisted.categoryId)

        assertEquals(0L, TopBudgetsCalculator.calculateCategorySpendingPaise(fakeDb.transactionsList, billsCatId, "2026-05"))
        assertEquals(12_000L, TopBudgetsCalculator.calculateCategorySpendingPaise(fakeDb.transactionsList, shoppingCatId, "2026-05"))

        val donut = SpendingChartsCalculator.computeCategoryDonutData(
            transactions = fakeDb.transactionsList,
            categories = fakeDb.categoriesList,
            period = SpendingChartPeriod.MONTH,
            offset = 0,
            today = mayDate,
        )
        assertEquals(12_000L, donut.expenseTotalPaise)
        assertTrue(donut.expenseSplits.none { it.categoryId == billsCatId })
        assertEquals(12_000L, donut.expenseSplits.single { it.categoryId == shoppingCatId }.amountPaise)
    }

    @Test
    fun test_deleteTransaction_recalculatesBudgetsChartsAndAccountBalance() = runBlocking {
        val billsCatId = fakeDb.categories().insert(CategoryEntity(name = "Bills", isIncomeCategory = false))
        val mayDate = LocalDate.of(2026, 5, 15)
        fakeDb.budgetsList += BudgetEntity(id = 1L, categoryId = billsCatId, monthKey = "2026-05", limitPaise = 50_000L)

        val txId = financeRepo.addTransaction(
            TransactionEntity(
                dateEpochDay = mayDate.toEpochDay(),
                description = "Wrong Bill",
                amountPaise = 18_000L,
                categoryId = billsCatId,
                accountId = 1L,
                type = TransactionType.EXPENSE,
            )
        )
        assertEquals(82_000L, fakeDb.accounts().getById(1L)!!.balancePaise)
        assertEquals(18_000L, TopBudgetsCalculator.calculateCategorySpendingPaise(fakeDb.transactionsList, billsCatId, "2026-05"))

        financeRepo.deleteTransaction(txId)

        val activeTxs = fakeDb.transactionsList.filter { it.deletedAt == null }
        assertTrue(activeTxs.isEmpty())
        assertEquals(100_000L, fakeDb.accounts().getById(1L)!!.balancePaise)
        assertEquals(0L, TopBudgetsCalculator.calculateCategorySpendingPaise(activeTxs, billsCatId, "2026-05"))
        assertEquals(0L, computeDailySpendingSeries(activeTxs, YearMonth.of(2026, 5), mayDate).totalPaise)
        assertEquals(
            0L,
            SpendingChartsCalculator.computeCategoryDonutData(
                transactions = activeTxs,
                categories = fakeDb.categoriesList,
                period = SpendingChartPeriod.MONTH,
                offset = 0,
                today = mayDate,
            ).expenseTotalPaise
        )
    }

    // -------------------------------------------------------------------------
    // In-Memory Test Database
    // -------------------------------------------------------------------------
    class MutationTestSpendTrackDatabase : SpendTrackDatabase() {
        private val _peopleDao = InMemoryPersonDao()
        val accountsList = mutableListOf<AccountEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val cardPaymentsList = mutableListOf<CardPaymentEntity>()
        val importHistoryList = mutableListOf<ImportHistoryEntity>()
        val owedList = mutableListOf<OwedEntity>()
        val budgetsList = mutableListOf<BudgetEntity>()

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
                val id = if (entity.id == 0L) (accountsList.size + 1).toLong() else entity.id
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

        private val _transactionsDao = object : TransactionDao {
            override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(transactionsList.toList())
            override suspend fun insert(entity: TransactionEntity): Long {
                val id = if (entity.id == 0L) (transactionsList.size + 1).toLong() else entity.id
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
            override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> =
                flowOf(transactionsList.sortedByDescending { it.dateEpochDay }.take(limit))
            override suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.settlementGroupId == groupId }
            override suspend fun getSharedTransactions(): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && (it.isShared || it.splitDetails.isNotBlank() || it.sharedWith.isNotBlank()) }
            override suspend fun getEpochDaysByIds(ids: List<Long>): List<TransactionEpochDay> =
                transactionsList.filter { it.deletedAt == null && it.id in ids }.map { TransactionEpochDay(it.id, it.dateEpochDay) }
            override suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean) {
                val updated = transactionsList.map { if (it.categoryId == categoryId) it.copy(recordAsIncome = recordAsIncome) else it }
                transactionsList.clear()
                transactionsList.addAll(updated)
            }
        }

        private val _cardPaymentsDao = object : CardPaymentDao {
            override fun observeAll(): Flow<List<CardPaymentEntity>> = flowOf(cardPaymentsList.toList())
            override suspend fun insert(entity: CardPaymentEntity): Long {
                val id = if (entity.id == 0L) (cardPaymentsList.size + 1).toLong() else entity.id
                cardPaymentsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<CardPaymentEntity>) { cardPaymentsList.addAll(entities) }
            override suspend fun update(entity: CardPaymentEntity) {
                val idx = cardPaymentsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) cardPaymentsList[idx] = entity
            }
            override suspend fun delete(entity: CardPaymentEntity) {
                cardPaymentsList.removeAll { it.id == entity.id }
            }
            override suspend fun getById(id: Long): CardPaymentEntity? =
                cardPaymentsList.firstOrNull { it.id == id }
            override suspend fun getByTransactionId(transactionId: Long): CardPaymentEntity? =
                cardPaymentsList.firstOrNull { it.transactionId == transactionId }
            override suspend fun deleteById(id: Long): Int =
                if (cardPaymentsList.removeAll { it.id == id }) 1 else 0
            override suspend fun deleteByTransactionId(transactionId: Long) {
                cardPaymentsList.removeAll { it.transactionId == transactionId }
            }
            override suspend fun deleteMatching(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) {
                cardPaymentsList.removeAll { it.cardAccountId == cardId && it.sourceAccountId == sourceId && it.amountPaise == amountPaise && it.dateEpochDay == dateEpochDay }
            }
            override suspend fun clear() { cardPaymentsList.clear() }
        }

        private val _importHistoryDao = object : ImportHistoryDao {
            override suspend fun insert(history: ImportHistoryEntity): Long {
                val id = if (history.id == 0L) (importHistoryList.size + 1).toLong() else history.id
                importHistoryList.add(history.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<ImportHistoryEntity>) {
                importHistoryList.addAll(entities)
            }
            override suspend fun getAll(): List<ImportHistoryEntity> = importHistoryList.toList()
            override suspend fun getByFileHash(hash: String): ImportHistoryEntity? =
                importHistoryList.firstOrNull { it.fileHash == hash }
            override suspend fun clear() {
                importHistoryList.clear()
            }
        }

        private val _categoriesDao = object : CategoryDao {
            override fun observeAll(): Flow<List<CategoryEntity>> = flowOf(categoriesList.toList())
            override suspend fun count(): Int = categoriesList.size
            override suspend fun insert(entity: CategoryEntity): Long {
                val id = if (entity.id == 0L) (categoriesList.size + 1).toLong() else entity.id
                categoriesList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<CategoryEntity>) { categoriesList.addAll(entities) }
            override suspend fun update(entity: CategoryEntity) {}
            override suspend fun delete(entity: CategoryEntity) {}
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

        private val _owedDao = object : OwedDao {
            override fun observeAll(): Flow<List<OwedEntity>> = flowOf(owedList.toList())
            override suspend fun insert(entity: OwedEntity): Long {
                val id = if (entity.id == 0L) (owedList.size + 1).toLong() else entity.id
                owedList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<OwedEntity>) { owedList.addAll(entities) }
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

        private val _budgetDao = object : BudgetDao {
            override fun observeAll(): Flow<List<BudgetEntity>> = flowOf(budgetsList.toList())
            override suspend fun forMonth(monthKey: String): List<BudgetEntity> = budgetsList.filter { it.monthKey == monthKey }
            override suspend fun latestMonthBefore(monthKey: String): String? = null
            override suspend fun find(categoryId: Long, monthKey: String): BudgetEntity? = budgetsList.find { it.categoryId == categoryId && it.monthKey == monthKey }
            override suspend fun insert(entity: BudgetEntity): Long {
                val id = if (entity.id == 0L) (budgetsList.size + 1).toLong() else entity.id
                budgetsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<BudgetEntity>) { budgetsList.addAll(entities) }
            override suspend fun update(entity: BudgetEntity) {}
            override suspend fun delete(entity: BudgetEntity) {}
            override suspend fun clear() { budgetsList.clear() }
        }

        override fun accounts(): AccountDao = _accountsDao
        override fun transactions(): TransactionDao = _transactionsDao
        override fun cardPayments(): CardPaymentDao = _cardPaymentsDao
        override fun importHistory(): ImportHistoryDao = _importHistoryDao
        override fun people(): PersonDao = _peopleDao
        override fun categories(): CategoryDao = _categoriesDao
        override fun owed(): OwedDao = _owedDao
        override fun settlementAllocations(): SettlementAllocationDao = _settlementAllocationsDao
        override fun budgets(): BudgetDao = _budgetDao

        @Suppress("UNCHECKED_CAST")
        private inline fun <reified DAO : Any> createEmptyDao(): DAO {
            return Proxy.newProxyInstance(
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
        }

        private val _loansDao by lazy { createEmptyDao<LoanDao>() }
        private val _settlementAllocationsDao by lazy { createEmptyDao<SettlementAllocationDao>() }
        private val _fixedDepositsDao by lazy { createEmptyDao<FixedDepositDao>() }
        private val _recurringTransactionsDao by lazy { createEmptyDao<RecurringTransactionDao>() }
        private val _recurringOccurrencesDao by lazy { createEmptyDao<RecurringOccurrenceDao>() }
        private val _pendingTransactionsDao by lazy { createEmptyDao<PendingTransactionDao>() }
        private val _merchantRulesDao by lazy { createEmptyDao<MerchantRuleDao>() }
        private val _mutedSenderRulesDao by lazy { createEmptyDao<MutedSenderRuleDao>() }
        private val _listenerEventLogDao by lazy { createEmptyDao<ListenerEventLogDao>() }

        override fun loans(): LoanDao = _loansDao
        override fun fixedDeposits(): FixedDepositDao = _fixedDepositsDao
        override fun recurringTransactions(): RecurringTransactionDao = _recurringTransactionsDao
        override fun recurringOccurrences(): RecurringOccurrenceDao = _recurringOccurrencesDao
        override fun pendingTransactions(): PendingTransactionDao = _pendingTransactionsDao
        override fun merchantRules(): MerchantRuleDao = _merchantRulesDao
        override fun mutedSenderRules(): MutedSenderRuleDao = _mutedSenderRulesDao
        override fun listenerEventLogs(): ListenerEventLogDao = _listenerEventLogDao
        override fun syncMetadata(): com.spendtrack.app.sync.SyncMetadataDao = createEmptyDao()
        override fun syncQueries(): com.spendtrack.app.sync.SyncQueryDao = createEmptyDao()

        override fun inTransaction(): Boolean = true
        override val isOpen: Boolean = true

        override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper {
            throw UnsupportedOperationException()
        }

        override fun createInvalidationTracker(): InvalidationTracker {
            return InvalidationTracker(this, emptyMap(), emptyMap(), "accounts")
        }

        override fun clearAllTables() {}
    }
}
