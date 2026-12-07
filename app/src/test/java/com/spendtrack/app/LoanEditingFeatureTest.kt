package com.spendtrack.app

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.DataHealthAuditor
import com.spendtrack.app.data.repository.FinanceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.LocalDate

class LoanEditingFeatureTest {

    @Test
    fun updateLoanDetails_updatesAllLoanFieldsWithoutMutatingTransactionsOrAccountBalances() = runBlocking {
        val env = createEnvironment()
        val repo = env.repository

        val bankId = env.accountsDao.insert(AccountEntity(name = "HDFC Savings", balancePaise = 250_000_00L))
        val cashId = env.accountsDao.insert(AccountEntity(name = "Wallet", balancePaise = 15_000_00L))
        val catId = env.categoriesDao.insert(CategoryEntity(name = "Bills"))
        val existingTxId = env.transactionsDao.insert(
            TransactionEntity(
                dateEpochDay = LocalDate.of(2026, 11, 10).toEpochDay(),
                description = "Existing Electricity Bill",
                amountPaise = 2_400_00L,
                categoryId = catId,
                accountId = bankId,
                type = TransactionType.EXPENSE,
            )
        )

        val loanId = env.loansDao.insert(
            LoanEntity(
                name = "Car Loan",
                originalPrincipalPaise = 500_000_00L,
                currentOutstandingPaise = 400_000_00L,
                interestRateBps = 925,
                emiPaise = 12_500_00L,
                nextDueEpochDay = LocalDate.of(2026, 12, 15).toEpochDay(),
                remainingTenureMonths = 36,
                principalPaidPaise = 100_000_00L,
                interestPaidPaise = 18_000_00L,
                includeInNetWorth = true,
            )
        )

        val transactionsSnapshotBefore = env.transactionsList.toList()
        val bankBalanceBefore = env.accountsDao.getById(bankId)?.balancePaise
        val cashBalanceBefore = env.accountsDao.getById(cashId)?.balancePaise

        val newDueEpoch = LocalDate.of(2027, 1, 5).toEpochDay()
        val updated = repo.updateLoanDetails(
            loanId = loanId,
            name = "Honda City Car Loan",
            originalPrincipalPaise = 600_000_00L,
            principalPaidPaise = 175_000_00L,
            interestRateBps = 875,
            emiPaise = 14_000_00L,
            nextDueEpochDay = newDueEpoch,
            remainingTenureMonths = 32,
            interestPaidPaise = 22_500_00L,
            includeInNetWorth = false,
            expectedOutstandingPaise = 425_000_00L,
        )

        // All LoanEntity fields persisted accurately
        val persisted = env.loansDao.getById(loanId)
        assertNotNull(persisted)
        assertEquals(updated, persisted)
        assertEquals("Honda City Car Loan", persisted?.name)
        assertEquals(600_000_00L, persisted?.originalPrincipalPaise)
        assertEquals(175_000_00L, persisted?.principalPaidPaise)
        assertEquals(425_000_00L, persisted?.currentOutstandingPaise)
        assertEquals(875, persisted?.interestRateBps)
        assertEquals(14_000_00L, persisted?.emiPaise)
        assertEquals(newDueEpoch, persisted?.nextDueEpochDay)
        assertEquals(32, persisted?.remainingTenureMonths)
        assertEquals(22_500_00L, persisted?.interestPaidPaise)
        assertEquals(false, persisted?.includeInNetWorth)

        // Strict ledger guardrail: zero changes to transactions or account balances
        assertEquals(transactionsSnapshotBefore.size, env.transactionsList.size)
        assertEquals(transactionsSnapshotBefore, env.transactionsList)
        assertNotNull(env.transactionsDao.getById(existingTxId))
        assertEquals(bankBalanceBefore, env.accountsDao.getById(bankId)?.balancePaise)
        assertEquals(cashBalanceBefore, env.accountsDao.getById(cashId)?.balancePaise)

        // Settling to ₹0 outstanding via edit updates outstanding to 0L cleanly, still with zero balance delta
        repo.updateLoanDetails(
            loanId = loanId,
            name = "Honda City Car Loan",
            originalPrincipalPaise = 600_000_00L,
            principalPaidPaise = 600_000_00L,
            interestRateBps = 875,
            emiPaise = 14_000_00L,
            nextDueEpochDay = newDueEpoch,
            remainingTenureMonths = 0,
            interestPaidPaise = 22_500_00L,
            includeInNetWorth = false,
        )
        assertEquals(0L, env.loansDao.getById(loanId)?.currentOutstandingPaise)
        assertEquals(transactionsSnapshotBefore, env.transactionsList)
        assertEquals(bankBalanceBefore, env.accountsDao.getById(bankId)?.balancePaise)
    }

    @Test
    fun updateLoanDetails_rejectsInvalidPrincipalAndPaidAmounts() = runBlocking {
        val env = createEnvironment()
        val repo = env.repository
        val loanId = env.loansDao.insert(
            LoanEntity(
                name = "Education Loan",
                originalPrincipalPaise = 300_000_00L,
                currentOutstandingPaise = 200_000_00L,
                interestRateBps = 750,
                emiPaise = 8_000_00L,
                nextDueEpochDay = LocalDate.of(2026, 12, 20).toEpochDay(),
                remainingTenureMonths = 25,
                principalPaidPaise = 100_000_00L,
                interestPaidPaise = 5_000_00L,
                includeInNetWorth = true,
            )
        )
        val initialLoan = env.loansDao.getById(loanId)

        val invalidCases = listOf(
            // Blank name
            runCatching {
                repo.updateLoanDetails(loanId, "   ", 300_000_00L, 100_000_00L, 750, 8_000_00L, 20000L, 25, 5_000_00L, true)
            },
            // principal <= 0
            runCatching {
                repo.updateLoanDetails(loanId, "Education Loan", 0L, 0L, 750, 8_000_00L, 20000L, 25, 5_000_00L, true)
            },
            runCatching {
                repo.updateLoanDetails(loanId, "Education Loan", -100L, 0L, 750, 8_000_00L, 20000L, 25, 5_000_00L, true)
            },
            // paid < 0
            runCatching {
                repo.updateLoanDetails(loanId, "Education Loan", 300_000_00L, -1L, 750, 8_000_00L, 20000L, 25, 5_000_00L, true)
            },
            // paid > principal
            runCatching {
                repo.updateLoanDetails(loanId, "Education Loan", 300_000_00L, 350_000_00L, 750, 8_000_00L, 20000L, 25, 5_000_00L, true)
            },
            // inconsistent expected outstanding
            runCatching {
                repo.updateLoanDetails(loanId, "Education Loan", 300_000_00L, 100_000_00L, 750, 8_000_00L, 20000L, 25, 5_000_00L, true, expectedOutstandingPaise = 150_000_00L)
            },
        )

        invalidCases.forEach { result ->
            assertTrue("Expected invalid loan update to fail", result.isFailure)
        }
        assertEquals(initialLoan, env.loansDao.getById(loanId))
    }

    @Test
    fun repayLoanStillCreatesTransactionAndUpdatesLoanAndAccount_andBackupAndAuditRemainHealthy() = runBlocking {
        val env = createEnvironment()
        val repo = env.repository
        val backupRepo = BackupRepository(env.database)

        val bankId = env.accountsDao.insert(AccountEntity(name = "SBI Savings", balancePaise = 100_000_00L))
        val loanId = env.loansDao.insert(
            LoanEntity(
                name = "Bike Loan",
                originalPrincipalPaise = 120_000_00L,
                currentOutstandingPaise = 80_000_00L,
                interestRateBps = 1050,
                emiPaise = 5_000_00L,
                nextDueEpochDay = LocalDate.of(2026, 12, 25).toEpochDay(),
                remainingTenureMonths = 16,
                principalPaidPaise = 40_000_00L,
                interestPaidPaise = 3_500_00L,
                includeInNetWorth = true,
            )
        )

        // 1. Metadata-only edit leaves balances and transactions untouched
        val editedLoan = repo.updateLoanDetails(
            loanId = loanId,
            name = "Royal Enfield Loan",
            originalPrincipalPaise = 150_000_00L,
            principalPaidPaise = 50_000_00L,
            interestRateBps = 995,
            emiPaise = 5_500_00L,
            nextDueEpochDay = LocalDate.of(2027, 1, 10).toEpochDay(),
            remainingTenureMonths = 19,
            interestPaidPaise = 4_200_00L,
            includeInNetWorth = false,
        )
        assertEquals(100_000_00L, env.accountsDao.getById(bankId)?.balancePaise)
        assertTrue(env.transactionsList.isEmpty())

        // 2. Backup round-trip preserves all edited LoanEntity fields
        val backupJson = backupRepo.export()
        env.loansDao.clear()
        backupRepo.restore(backupJson)
        val restoredLoan = env.loansDao.observeAll().first().single()
        assertEquals(editedLoan.copy(syncId = restoredLoan.syncId, updatedAt = restoredLoan.updatedAt), restoredLoan)

        // 3. DataHealthAuditor reports zero anomalies after metadata-only edit
        val auditAfterEdit = DataHealthAuditor.analyze(
            accounts = env.accountsList,
            categories = env.categoriesList,
            transactions = env.transactionsList,
            owed = env.owedList,
            settlementAllocations = emptyList(),
            cardPayments = env.cardPaymentsList,
            recurringTransactions = env.recurringTransactionsList,
            recurringOccurrences = env.recurringOccurrencesList,
            today = LocalDate.of(2026, 12, 6),
            fixedDeposits = env.fixedDepositsList,
        )
        assertTrue("Expected zero audit issues after metadata-only loan edit", auditAfterEdit.isHealthy)
        assertEquals(0, auditAfterEdit.totalIssueCount)

        // 4. Repayment mode still records linked transaction and deducts account balance + loan outstanding
        val repayTxId = repo.repayLoan(loanId, bankId, 5_500_00L, LocalDate.of(2026, 12, 6).toEpochDay(), "EMI #1")
        assertTrue(repayTxId > 0L)
        assertEquals(94_500_00L, env.accountsDao.getById(bankId)?.balancePaise)
        val loanAfterRepay = env.loansDao.getById(loanId)
        assertEquals(94_500_00L, loanAfterRepay?.currentOutstandingPaise)
        assertEquals(55_500_00L, loanAfterRepay?.principalPaidPaise)
        val tx = env.transactionsDao.getById(repayTxId)
        assertNotNull(tx)
        assertTrue(tx?.isLoanRepayment == true)
        assertEquals(5_500_00L, tx?.amountPaise)
    }

    @Test
    fun editLoanScreenAndLoanCardLayoutContractsHold() {
        fun readMain(relPath: String): String = listOf(
            java.io.File("src/main/java/com/spendtrack/app/$relPath"),
            java.io.File("app/src/main/java/com/spendtrack/app/$relPath"),
        ).first { it.exists() }.readText()

        val ledgerSource = readMain("ui/screens/LedgerAndLoansScreens.kt")
        val appSource = readMain("ui/SpendTrackApp.kt")

        // Dedicated full-screen Edit Loan route wired in SpendTrackApp
        assertTrue(appSource.contains("EDIT_LOAN"))
        assertTrue(appSource.contains("EditLoanScreen("))
        assertFalse(ledgerSource.contains("LoanManageDialog"))
        assertFalse(ledgerSource.contains("LoanManageMode"))
        assertFalse(ledgerSource.contains("\"Manage Loan\""))
        assertFalse(ledgerSource.contains("\"Summary\""))

        // EditLoanScreen uses Scaffold + TopAppBar + Save Changes bottomBar + Switch + ₹ prefixes
        assertTrue(ledgerSource.contains("fun EditLoanScreen("))
        assertTrue(ledgerSource.contains("TopAppBar("))
        assertTrue(ledgerSource.contains("\"Edit Loan\""))
        assertTrue(ledgerSource.contains("\"Save Changes\""))
        assertTrue(ledgerSource.contains("prefix = { Text(\"₹\") }"))
        assertTrue(ledgerSource.contains("\"Total principal\""))
        assertTrue(ledgerSource.contains("\"Paid so far\""))
        assertTrue(ledgerSource.contains("\"Interest paid\""))
        assertTrue(ledgerSource.contains("role = Role.Switch"))

        // LoanCard splits EMI and Due onto stacked lines without ellipsis, and Repay opens LoanRepaySheet
        assertTrue(ledgerSource.contains("text = \"EMI \${money(loan.emiPaise)}\""))
        assertTrue(ledgerSource.contains("text = \"Due \${formatDdMmmYyyy(loan.nextDueEpochDay)}\""))
        assertTrue(ledgerSource.contains("fun LoanRepaySheet("))
    }

    private class TestEnv(
        val accountsList: MutableList<AccountEntity>,
        val transactionsList: MutableList<TransactionEntity>,
        val categoriesList: MutableList<CategoryEntity>,
        val owedList: MutableList<OwedEntity>,
        val fixedDepositsList: MutableList<FixedDepositEntity>,
        val recurringTransactionsList: MutableList<RecurringTransactionEntity>,
        val recurringOccurrencesList: MutableList<RecurringOccurrenceEntity>,
        val cardPaymentsList: MutableList<CardPaymentEntity>,
        val accountsDao: InMemoryAccountDao,
        val transactionsDao: InMemoryTransactionDao,
        val categoriesDao: InMemoryCategoryDao,
        val loansDao: InMemoryLoanDao,
        val database: SpendTrackDatabase,
        val repository: FinanceRepository,
    )

    private fun createEnvironment(): TestEnv {
        val accountsList = mutableListOf<AccountEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val owedList = mutableListOf<OwedEntity>()
        val loansList = mutableListOf<LoanEntity>()
        val budgetsList = mutableListOf<BudgetEntity>()
        val fixedDepositsList = mutableListOf<FixedDepositEntity>()
        val recurringTransactionsList = mutableListOf<RecurringTransactionEntity>()
        val recurringOccurrencesList = mutableListOf<RecurringOccurrenceEntity>()
        val cardPaymentsList = mutableListOf<CardPaymentEntity>()

        val accountsDao = InMemoryAccountDao(accountsList, transactionsList, fixedDepositsList, recurringTransactionsList)
        val transactionsDao = InMemoryTransactionDao(transactionsList)
        val categoriesDao = InMemoryCategoryDao(categoriesList, transactionsList, budgetsList, recurringTransactionsList)
        val owedDao = InMemoryOwedDao(owedList)
        val loansDao = InMemoryLoanDao(loansList)
        val budgetsDao = InMemoryBudgetDao(budgetsList)
        val fixedDepositsDao = InMemoryFixedDepositDao(fixedDepositsList)
        val recurringDao = InMemoryRecurringTransactionDao(recurringTransactionsList)
        val recurringOccurrencesDao = InMemoryRecurringOccurrenceDao(recurringOccurrencesList)
        val cardPaymentsDao = InMemoryCardPaymentDao(cardPaymentsList)
        val peopleDao = InMemoryPersonDao()
        val importHistoryList = mutableListOf<ImportHistoryEntity>()
        val importHistoryDao = object : ImportHistoryDao {
            override suspend fun insert(history: ImportHistoryEntity): Long = 1L
            override suspend fun insertAll(entities: List<ImportHistoryEntity>) { importHistoryList.addAll(entities) }
            override suspend fun getAll(): List<ImportHistoryEntity> = importHistoryList.toList()
            override suspend fun getByFileHash(hash: String): ImportHistoryEntity? = null
            override suspend fun clear() { importHistoryList.clear() }
        }

        val dummyDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "inTransaction", "isOpen" -> true
                "isWriteAheadLoggingEnabled" -> false
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as SupportSQLiteDatabase

        val dummyHelper = Proxy.newProxyInstance(
            SupportSQLiteOpenHelper::class.java.classLoader,
            arrayOf(SupportSQLiteOpenHelper::class.java),
        ) { _, method, _ ->
            if (method.name == "getWritableDatabase" || method.name == "getReadableDatabase") dummyDb else null
        } as SupportSQLiteOpenHelper

        val mockDb = object : SpendTrackDatabase() {
            override val openHelper: SupportSQLiteOpenHelper = dummyHelper

            init {
                val directExecutor = java.util.concurrent.Executor { it.run() }
                androidx.room.RoomDatabase::class.java.declaredFields.forEach { f ->
                    f.isAccessible = true
                    when (f.name) {
                        "mAllowMainThreadQueries", "allowMainThreadQueries" -> runCatching { f.set(this, true) }
                        "mOpenHelper", "openHelper" -> runCatching { f.set(this, dummyHelper) }
                        "internalTransactionExecutor", "mTransactionExecutor", "transactionExecutor" -> runCatching { f.set(this, directExecutor) }
                        "internalQueryExecutor", "mQueryExecutor", "queryExecutor" -> runCatching { f.set(this, directExecutor) }
                    }
                }
            }

            override fun accounts(): AccountDao = accountsDao
            override fun transactions(): TransactionDao = transactionsDao
            override fun categories(): CategoryDao = categoriesDao
            override fun budgets(): BudgetDao = budgetsDao
            override fun loans(): LoanDao = loansDao
            override fun owed(): OwedDao = owedDao
            override fun cardPayments(): CardPaymentDao = cardPaymentsDao
            override fun fixedDeposits(): FixedDepositDao = fixedDepositsDao
            override fun recurringTransactions(): RecurringTransactionDao = recurringDao
            override fun recurringOccurrences(): RecurringOccurrenceDao = recurringOccurrencesDao
            override fun importHistory(): ImportHistoryDao = importHistoryDao
            override fun people(): PersonDao = peopleDao

            private inline fun <reified DAO : Any> emptyDaoProxy(): DAO =
                Proxy.newProxyInstance(
                    DAO::class.java.classLoader,
                    arrayOf(DAO::class.java),
                ) { _, method, _ ->
                    when (method.name) {
                        "observeAll" -> flowOf(emptyList<Any>())
                        "getAll", "getByTransactionId", "getByOwedId", "getAllLinkedTransactionIds" -> emptyList<Any>()
                        else -> null
                    }
                } as DAO

            private val _pendingDao by lazy { emptyDaoProxy<PendingTransactionDao>() }
            private val _merchantRuleDao by lazy { emptyDaoProxy<MerchantRuleDao>() }
            private val _mutedRuleDao by lazy { emptyDaoProxy<MutedSenderRuleDao>() }
            private val _listenerEventDao by lazy { emptyDaoProxy<ListenerEventLogDao>() }
            private val _settlementAllocationsDao by lazy { emptyDaoProxy<SettlementAllocationDao>() }

            override fun settlementAllocations(): SettlementAllocationDao = _settlementAllocationsDao
            override fun pendingTransactions(): PendingTransactionDao = _pendingDao
            override fun merchantRules(): MerchantRuleDao = _merchantRuleDao
            override fun mutedSenderRules(): MutedSenderRuleDao = _mutedRuleDao
            override fun listenerEventLogs(): ListenerEventLogDao = _listenerEventDao
            override fun syncMetadata(): com.spendtrack.app.sync.SyncMetadataDao = emptyDaoProxy()
            override fun syncQueries(): com.spendtrack.app.sync.SyncQueryDao = emptyDaoProxy()
            override fun inTransaction(): Boolean = true
            override val isOpen: Boolean = true
            @Suppress("OVERRIDE_DEPRECATION")
            override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = dummyHelper
            override fun createInvalidationTracker(): InvalidationTracker =
                InvalidationTracker(this, emptyMap(), emptyMap(), "accounts")
            override fun clearAllTables() {}
        }

        return TestEnv(
            accountsList = accountsList,
            transactionsList = transactionsList,
            categoriesList = categoriesList,
            owedList = owedList,
            fixedDepositsList = fixedDepositsList,
            recurringTransactionsList = recurringTransactionsList,
            recurringOccurrencesList = recurringOccurrencesList,
            cardPaymentsList = cardPaymentsList,
            accountsDao = accountsDao,
            transactionsDao = transactionsDao,
            categoriesDao = categoriesDao,
            loansDao = loansDao,
            database = mockDb,
            repository = FinanceRepository(mockDb),
        )
    }

    private class InMemoryAccountDao(
        private val list: MutableList<AccountEntity>,
        private val transactionsList: List<TransactionEntity>,
        private val fdsList: List<FixedDepositEntity>,
        private val recurringList: List<RecurringTransactionEntity>,
    ) : AccountDao {
        override fun observeAll(): Flow<List<AccountEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: AccountEntity): Long {
            val id = if (entity.id == 0L) (list.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<AccountEntity>) { list.addAll(entities) }
        override suspend fun update(entity: AccountEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: AccountEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun getById(id: Long): AccountEntity? = list.firstOrNull { it.id == id }
        override suspend fun transactionCount(accountId: Long): Int =
            transactionsList.count { it.accountId == accountId || it.destinationAccountId == accountId }
        override suspend fun recurringCount(accountId: Long): Int = recurringList.count { it.accountId == accountId }
    }

    private class InMemoryTransactionDao(private val list: MutableList<TransactionEntity>) : TransactionDao {
        private var nextId = 1L
        override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: TransactionEntity): Long {
            val maxExisting = list.maxOfOrNull { it.id } ?: 0L
            if (nextId <= maxExisting) nextId = maxExisting + 1L
            val id = if (entity.id == 0L) nextId++ else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<TransactionEntity>) { list.addAll(entities) }
        override suspend fun update(entity: TransactionEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: TransactionEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun getById(id: Long): TransactionEntity? = list.firstOrNull { it.id == id }
        override suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity> =
            list.filter { it.originalExpenseId == originalExpenseId }
        override fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> =
            flowOf(list.filter { it.dateEpochDay in startEpochDay..endEpochDay })
        override suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> =
            list.filter { it.dateEpochDay in startEpochDay..endEpochDay }
        override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> =
            flowOf(list.sortedByDescending { it.dateEpochDay }.take(limit))
        override suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity> =
            list.filter { it.deletedAt == null && it.settlementGroupId == groupId }
        override suspend fun getSharedTransactions(): List<TransactionEntity> =
            list.filter { it.deletedAt == null && (it.isShared || it.splitDetails.isNotBlank() || it.sharedWith.isNotBlank()) }
        override suspend fun getEpochDaysByIds(ids: List<Long>): List<TransactionEpochDay> =
            list.filter { it.deletedAt == null && it.id in ids }.map { TransactionEpochDay(it.id, it.dateEpochDay) }
        override suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean) {
            val updated = list.map { if (it.categoryId == categoryId) it.copy(recordAsIncome = recordAsIncome) else it }
            list.clear()
            list.addAll(updated)
        }
    }

    private class InMemoryCategoryDao(
        private val list: MutableList<CategoryEntity>,
        private val txList: List<TransactionEntity>,
        private val budgetList: List<BudgetEntity>,
        private val recurringList: List<RecurringTransactionEntity>,
    ) : CategoryDao {
        override fun observeAll(): Flow<List<CategoryEntity>> = flowOf(list.toList())
        override suspend fun count(): Int = list.size
        override suspend fun insert(entity: CategoryEntity): Long {
            val id = if (entity.id == 0L) (list.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<CategoryEntity>) { list.addAll(entities) }
        override suspend fun update(entity: CategoryEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: CategoryEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun transactionCount(categoryId: Long): Int = txList.count { it.categoryId == categoryId }
        override suspend fun budgetCount(categoryId: Long): Int = budgetList.count { it.categoryId == categoryId }
        override suspend fun recurringCount(categoryId: Long): Int = recurringList.count { it.categoryId == categoryId }
        override suspend fun getById(id: Long): CategoryEntity? = list.firstOrNull { it.id == id }
        override suspend fun getByName(name: String): CategoryEntity? = list.firstOrNull { it.name.equals(name, ignoreCase = true) }
        override suspend fun findByNameAndType(name: String, isIncomeCategory: Boolean): CategoryEntity? =
            list.firstOrNull {
                it.deletedAt == null && it.name.trim().equals(name.trim(), ignoreCase = true) && it.isIncomeCategory == isIncomeCategory
            }
    }

    private class InMemoryOwedDao(private val list: MutableList<OwedEntity>) : OwedDao {
        override fun observeAll(): Flow<List<OwedEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: OwedEntity): Long {
            val id = if (entity.id == 0L) (list.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<OwedEntity>) { list.addAll(entities) }
        override suspend fun update(entity: OwedEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: OwedEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun deleteForTransaction(transactionId: Long) { list.removeAll { it.sourceTransactionId == transactionId } }
        override suspend fun getById(id: Long): OwedEntity? = list.firstOrNull { it.id == id }
        override suspend fun getBySourceTransactionId(transactionId: Long): List<OwedEntity> =
            list.filter { it.sourceTransactionId == transactionId }
        override suspend fun getByPerson(personName: String): List<OwedEntity> =
            list.filter { it.personName.equals(personName, ignoreCase = true) }
        override suspend fun getAll(): List<OwedEntity> = list.filter { it.deletedAt == null }
        override suspend fun getByCompactPersonName(compactName: String): List<OwedEntity> =
            list.filter { it.deletedAt == null && it.personName.replace(" ", "").lowercase() == compactName }
        override suspend fun getByLinkedTransactionId(transactionId: Long): OwedEntity? =
            list.firstOrNull { it.linkedTransactionId == transactionId }
        override suspend fun deleteByLinkedTransactionId(transactionId: Long) {
            list.removeAll { it.linkedTransactionId == transactionId }
        }
        override suspend fun getAllLinkedTransactionIds(): List<Long> = list.mapNotNull { it.linkedTransactionId }
    }

    private class InMemoryLoanDao(private val list: MutableList<LoanEntity>) : LoanDao {
        override fun observeAll(): Flow<List<LoanEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: LoanEntity): Long {
            val id = if (entity.id == 0L) (list.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<LoanEntity>) { list.addAll(entities) }
        override suspend fun update(entity: LoanEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: LoanEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun getById(id: Long): LoanEntity? = list.firstOrNull { it.id == id }
    }

    private class InMemoryBudgetDao(private val list: MutableList<BudgetEntity>) : BudgetDao {
        override fun observeAll(): Flow<List<BudgetEntity>> = flowOf(list.toList())
        override suspend fun forMonth(monthKey: String): List<BudgetEntity> = list.filter { it.monthKey == monthKey }
        override suspend fun latestMonthBefore(monthKey: String): String? = null
        override suspend fun find(categoryId: Long, monthKey: String): BudgetEntity? =
            list.firstOrNull { it.categoryId == categoryId && it.monthKey == monthKey }
        override suspend fun insert(entity: BudgetEntity): Long {
            val id = if (entity.id == 0L) (list.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<BudgetEntity>) { list.addAll(entities) }
        override suspend fun update(entity: BudgetEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: BudgetEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
    }

    private class InMemoryFixedDepositDao(private val list: MutableList<FixedDepositEntity>) : FixedDepositDao {
        override fun observeAll(): Flow<List<FixedDepositEntity>> = flowOf(list.toList())
        override suspend fun getById(id: Long): FixedDepositEntity? = list.firstOrNull { it.id == id }
        override suspend fun getDueActiveDeposits(todayEpochDay: Long): List<FixedDepositEntity> =
            list.filter { it.status == FixedDepositStatus.ACTIVE && it.maturityDateEpochDay <= todayEpochDay }
        override suspend fun insert(entity: FixedDepositEntity): Long {
            val id = if (entity.id == 0L) (list.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<FixedDepositEntity>) { list.addAll(entities) }
        override suspend fun update(entity: FixedDepositEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: FixedDepositEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
        override suspend fun activeCountForAccount(accountId: Long): Int =
            list.count { it.linkedAccountId == accountId && it.status == FixedDepositStatus.ACTIVE }
    }

    private class InMemoryRecurringTransactionDao(private val list: MutableList<RecurringTransactionEntity>) : RecurringTransactionDao {
        override fun observeAll(): Flow<List<RecurringTransactionEntity>> = flowOf(list.toList())
        override suspend fun getById(id: Long): RecurringTransactionEntity? = list.firstOrNull { it.id == id }
        override suspend fun getDueSchedules(todayEpochDay: Long): List<RecurringTransactionEntity> =
            list.filter { it.isEnabled && it.nextOccurrenceEpochDay <= todayEpochDay }
        override suspend fun activeCount(): Int = list.count { it.isEnabled }
        override suspend fun getSharedSchedules(): List<RecurringTransactionEntity> =
            list.filter { it.deletedAt == null && (it.isShared || it.sharedWith.isNotBlank()) }
        override suspend fun insert(entity: RecurringTransactionEntity): Long {
            val id = if (entity.id == 0L) (list.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<RecurringTransactionEntity>) { list.addAll(entities) }
        override suspend fun update(entity: RecurringTransactionEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: RecurringTransactionEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun clear() { list.clear() }
    }

    private class InMemoryRecurringOccurrenceDao(private val list: MutableList<RecurringOccurrenceEntity>) : RecurringOccurrenceDao {
        override suspend fun hasOccurrence(scheduleId: Long, occurrenceEpochDay: Long): Boolean =
            list.any { it.scheduleId == scheduleId && it.occurrenceEpochDay == occurrenceEpochDay }
        override suspend fun insert(entity: RecurringOccurrenceEntity): Long {
            val id = if (entity.id == 0L) (list.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<RecurringOccurrenceEntity>) { list.addAll(entities) }
        override suspend fun update(entity: RecurringOccurrenceEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: RecurringOccurrenceEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun forSchedule(scheduleId: Long): List<RecurringOccurrenceEntity> =
            list.filter { it.scheduleId == scheduleId }
        override suspend fun getAll(): List<RecurringOccurrenceEntity> = list.toList()
        override suspend fun getByTransactionId(transactionId: Long): List<RecurringOccurrenceEntity> =
            list.filter { it.transactionId == transactionId }
        override suspend fun deleteByTransactionId(transactionId: Long) { list.removeAll { it.transactionId == transactionId } }
        override suspend fun deleteForSchedule(scheduleId: Long) { list.removeAll { it.scheduleId == scheduleId } }
        override suspend fun clear() { list.clear() }
    }

    private class InMemoryCardPaymentDao(private val list: MutableList<CardPaymentEntity>) : CardPaymentDao {
        override fun observeAll(): Flow<List<CardPaymentEntity>> = flowOf(list.toList())
        override suspend fun insert(entity: CardPaymentEntity): Long {
            val id = if (entity.id == 0L) (list.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
            list.add(entity.copy(id = id))
            return id
        }
        override suspend fun insertAll(entities: List<CardPaymentEntity>) { list.addAll(entities) }
        override suspend fun update(entity: CardPaymentEntity) {
            val idx = list.indexOfFirst { it.id == entity.id }
            if (idx >= 0) list[idx] = entity
        }
        override suspend fun delete(entity: CardPaymentEntity) { list.removeAll { it.id == entity.id } }
        override suspend fun getById(id: Long): CardPaymentEntity? = list.firstOrNull { it.id == id }
        override suspend fun getByTransactionId(transactionId: Long): CardPaymentEntity? =
            list.firstOrNull { it.transactionId == transactionId }
        override suspend fun deleteById(id: Long): Int = if (list.removeAll { it.id == id }) 1 else 0
        override suspend fun deleteByTransactionId(transactionId: Long) { list.removeAll { it.transactionId == transactionId } }
        override suspend fun deleteMatching(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) {
            list.removeAll { it.cardAccountId == cardId && it.sourceAccountId == sourceId && it.amountPaise == amountPaise && it.dateEpochDay == dateEpochDay }
        }
        override suspend fun clear() { list.clear() }
    }
}
