package com.spendtrack.app.testutil

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.util.Locale
import java.util.concurrent.Executor

/**
 * Single pure-JVM Room v28 contract fake for all SpendWise unit tests.
 *
 * Enforces:
 * - Active `deletedAt IS NULL` filtering and exact SQL ordering across all 19 DAOs.
 * - Unfiltered tombstone visibility in [SyncQueryDao] for sync revival/dirty tracking.
 * - Room v28 uniqueness (`syncId`, `categories.externalKey`, `transactions.externalHash`,
 *   `budgets.(categoryId, monthKey)`, `merchant_rules.normalizedMerchant`) while allowing non-unique
 *   tombstones on `people.normalizedName`, `recurring_occurrences.(scheduleId, occurrenceEpochDay)`,
 *   `owed.linkedTransactionId`, and `settlement_allocations.(settlementTransactionId, owedId)`.
 * - Transactional rollback across nested or top-level `withTransaction` failures.
 * - Reactive [MutableStateFlow] emissions on every mutation and rollback.
 */
class FakeSpendTrackDatabase(
    var clock: () -> Long = { 1_796_700_000_000L },
    supportSqliteDb: FakeSupportSqliteDb = FakeSupportSqliteDb(),
) : SpendTrackDatabase() {

    private val directExecutor = Executor { it.run() }
    private val openHelperInstance: SupportSQLiteOpenHelper = supportSqliteDb.asOpenHelper()

    // Canonical backing stores (unfiltered, including tombstones)
    val accountsList = mutableListOf<AccountEntity>()
    val categoriesList = mutableListOf<CategoryEntity>()
    val transactionsList = mutableListOf<TransactionEntity>()
    val budgetsList = mutableListOf<BudgetEntity>()
    val loansList = mutableListOf<LoanEntity>()
    val owedList = mutableListOf<OwedEntity>()
    val allocationsList = mutableListOf<SettlementAllocationEntity>()
    val peopleList = mutableListOf<PersonEntity>()
    val cardPaymentsList = mutableListOf<CardPaymentEntity>()
    val fixedDepositsList = mutableListOf<FixedDepositEntity>()
    val recurringTransactionsList = mutableListOf<RecurringTransactionEntity>()
    val recurringOccurrencesList = mutableListOf<RecurringOccurrenceEntity>()
    val importHistoryList = mutableListOf<ImportHistoryEntity>()
    val pendingTransactionsList = mutableListOf<PendingTransactionEntity>()
    val merchantRulesList = mutableListOf<MerchantRuleEntity>()
    val mutedSenderRulesList = mutableListOf<MutedSenderRuleEntity>()
    val listenerEventLogsList = mutableListOf<ListenerEventLogEntity>()
    val metadataStore = linkedMapOf<String, SyncMetadataEntity>()

    // Reactive flows
    private val accountsFlow = MutableStateFlow<List<AccountEntity>>(emptyList())
    private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
    private val transactionsFlow = MutableStateFlow<List<TransactionEntity>>(emptyList())
    private val budgetsFlow = MutableStateFlow<List<BudgetEntity>>(emptyList())
    private val loansFlow = MutableStateFlow<List<LoanEntity>>(emptyList())
    private val owedFlow = MutableStateFlow<List<OwedEntity>>(emptyList())
    private val allocationsFlow = MutableStateFlow<List<SettlementAllocationEntity>>(emptyList())
    private val peopleFlow = MutableStateFlow<List<PersonEntity>>(emptyList())
    private val peopleActiveFlow = MutableStateFlow<List<PersonEntity>>(emptyList())
    private val cardPaymentsFlow = MutableStateFlow<List<CardPaymentEntity>>(emptyList())
    private val fixedDepositsFlow = MutableStateFlow<List<FixedDepositEntity>>(emptyList())
    private val recurringTransactionsFlow = MutableStateFlow<List<RecurringTransactionEntity>>(emptyList())
    private val pendingTransactionsFlow = MutableStateFlow<List<PendingTransactionEntity>>(emptyList())
    private val merchantRulesFlow = MutableStateFlow<List<MerchantRuleEntity>>(emptyList())
    private val mutedSenderRulesFlow = MutableStateFlow<List<MutedSenderRuleEntity>>(emptyList())
    private val listenerEventLogsFlow = MutableStateFlow<List<ListenerEventLogEntity>>(emptyList())
    private val syncMetadataFlow = MutableStateFlow<List<SyncMetadataEntity>>(emptyList())
    private val pendingSyncCountFlow = MutableStateFlow(0)

    internal var beforeTransactionInsert: (TransactionEntity) -> Unit = {}

    // Transaction / rollback state
    internal data class Snapshot(
        val accounts: List<AccountEntity>,
        val categories: List<CategoryEntity>,
        val transactions: List<TransactionEntity>,
        val budgets: List<BudgetEntity>,
        val loans: List<LoanEntity>,
        val owed: List<OwedEntity>,
        val allocations: List<SettlementAllocationEntity>,
        val people: List<PersonEntity>,
        val cardPayments: List<CardPaymentEntity>,
        val fixedDeposits: List<FixedDepositEntity>,
        val recurringTransactions: List<RecurringTransactionEntity>,
        val recurringOccurrences: List<RecurringOccurrenceEntity>,
        val importHistory: List<ImportHistoryEntity>,
        val pendingTransactions: List<PendingTransactionEntity>,
        val merchantRules: List<MerchantRuleEntity>,
        val mutedSenderRules: List<MutedSenderRuleEntity>,
        val listenerEventLogs: List<ListenerEventLogEntity>,
        val metadata: Map<String, SyncMetadataEntity>,
        val autoIncHighWater: Map<List<*>, Long>,
    )

    private val autoIncHighWater = java.util.IdentityHashMap<List<*>, Long>()
    private var rootSnapshot: Snapshot? = null
    private val txSuccessStack = ArrayDeque<Boolean>()
    private var anyNestedFailed = false

    internal fun captureSnapshot() = Snapshot(
        accounts = accountsList.toList(),
        categories = categoriesList.toList(),
        transactions = transactionsList.toList(),
        budgets = budgetsList.toList(),
        loans = loansList.toList(),
        owed = owedList.toList(),
        allocations = allocationsList.toList(),
        people = peopleList.toList(),
        cardPayments = cardPaymentsList.toList(),
        fixedDeposits = fixedDepositsList.toList(),
        recurringTransactions = recurringTransactionsList.toList(),
        recurringOccurrences = recurringOccurrencesList.toList(),
        importHistory = importHistoryList.toList(),
        pendingTransactions = pendingTransactionsList.toList(),
        merchantRules = merchantRulesList.toList(),
        mutedSenderRules = mutedSenderRulesList.toList(),
        listenerEventLogs = listenerEventLogsList.toList(),
        metadata = LinkedHashMap(metadataStore),
        autoIncHighWater = java.util.IdentityHashMap(autoIncHighWater),
    )

    private fun restoreSnapshot(s: Snapshot) {
        accountsList.clear(); accountsList.addAll(s.accounts)
        categoriesList.clear(); categoriesList.addAll(s.categories)
        transactionsList.clear(); transactionsList.addAll(s.transactions)
        budgetsList.clear(); budgetsList.addAll(s.budgets)
        loansList.clear(); loansList.addAll(s.loans)
        owedList.clear(); owedList.addAll(s.owed)
        allocationsList.clear(); allocationsList.addAll(s.allocations)
        peopleList.clear(); peopleList.addAll(s.people)
        cardPaymentsList.clear(); cardPaymentsList.addAll(s.cardPayments)
        fixedDepositsList.clear(); fixedDepositsList.addAll(s.fixedDeposits)
        recurringTransactionsList.clear(); recurringTransactionsList.addAll(s.recurringTransactions)
        recurringOccurrencesList.clear(); recurringOccurrencesList.addAll(s.recurringOccurrences)
        importHistoryList.clear(); importHistoryList.addAll(s.importHistory)
        pendingTransactionsList.clear(); pendingTransactionsList.addAll(s.pendingTransactions)
        merchantRulesList.clear(); merchantRulesList.addAll(s.merchantRules)
        mutedSenderRulesList.clear(); mutedSenderRulesList.addAll(s.mutedSenderRules)
        listenerEventLogsList.clear(); listenerEventLogsList.addAll(s.listenerEventLogs)
        metadataStore.clear(); metadataStore.putAll(s.metadata)
        autoIncHighWater.clear(); autoIncHighWater.putAll(s.autoIncHighWater)
        notifyAllFlows()
    }

    fun notifyAllFlows() {
        accountsFlow.value = accountsList.filter { it.deletedAt == null }.sortedWith(compareBy<AccountEntity> { it.isCreditCard }.thenBy { it.name })
        categoriesFlow.value = categoriesList.filter { it.deletedAt == null }.sortedWith(compareByDescending<CategoryEntity> { it.isSystemFallback }.thenBy { it.name })
        transactionsFlow.value = transactionsList.filter { it.deletedAt == null }.sortedWith(compareByDescending<TransactionEntity> { it.dateEpochDay }.thenByDescending { it.id })
        budgetsFlow.value = budgetsList.filter { it.deletedAt == null }.sortedByDescending { it.monthKey }
        loansFlow.value = loansList.filter { it.deletedAt == null }.sortedBy { it.nextDueEpochDay }
        owedFlow.value = owedList.filter { it.deletedAt == null }.sortedBy { it.personName }
        allocationsFlow.value = allocationsList.filter { it.deletedAt == null }.sortedWith(compareByDescending<SettlementAllocationEntity> { it.dateEpochDay }.thenByDescending { it.id })
        peopleFlow.value = peopleList.filter { it.deletedAt == null }.sortedWith(compareByDescending<PersonEntity> { it.isActive }.thenBy { it.name.lowercase(Locale.ROOT) })
        peopleActiveFlow.value = peopleList.filter { it.deletedAt == null && it.isActive }.sortedBy { it.name.lowercase(Locale.ROOT) }
        cardPaymentsFlow.value = cardPaymentsList.filter { it.deletedAt == null }.sortedWith(compareByDescending<CardPaymentEntity> { it.dateEpochDay }.thenByDescending { it.id })
        fixedDepositsFlow.value = fixedDepositsList.filter { it.deletedAt == null }.sortedWith(compareBy<FixedDepositEntity> { it.status.name }.thenBy { it.maturityDateEpochDay })
        recurringTransactionsFlow.value = recurringTransactionsList.filter { it.deletedAt == null }.sortedWith(compareByDescending<RecurringTransactionEntity> { it.isEnabled }.thenBy { it.nextOccurrenceEpochDay }.thenByDescending { it.id })
        pendingTransactionsFlow.value = pendingTransactionsList.sortedWith(compareByDescending<PendingTransactionEntity> { it.postedAt }.thenByDescending { it.id })
        merchantRulesFlow.value = merchantRulesList.filter { it.deletedAt == null }.sortedWith(compareByDescending<MerchantRuleEntity> { it.matchCount }.thenByDescending { it.lastUpdatedAt })
        mutedSenderRulesFlow.value = mutedSenderRulesList.sortedWith(compareByDescending<MutedSenderRuleEntity> { it.createdAt }.thenByDescending { it.id })
        listenerEventLogsFlow.value = listenerEventLogsList.sortedWith(compareByDescending<ListenerEventLogEntity> { it.timestamp }.thenByDescending { it.id })
        syncMetadataFlow.value = metadataStore.values.sortedBy { it.tableName }
        recomputePendingSyncCount()
    }

    private fun recomputePendingSyncCount() {
        pendingSyncCountFlow.value =
            accountsList.count { it.syncStatus != SyncStatus.SYNCED } +
            categoriesList.count { it.syncStatus != SyncStatus.SYNCED } +
            transactionsList.count { it.syncStatus != SyncStatus.SYNCED } +
            budgetsList.count { it.syncStatus != SyncStatus.SYNCED } +
            loansList.count { it.syncStatus != SyncStatus.SYNCED } +
            owedList.count { it.syncStatus != SyncStatus.SYNCED } +
            allocationsList.count { it.syncStatus != SyncStatus.SYNCED } +
            peopleList.count { it.syncStatus != SyncStatus.SYNCED } +
            cardPaymentsList.count { it.syncStatus != SyncStatus.SYNCED } +
            fixedDepositsList.count { it.syncStatus != SyncStatus.SYNCED } +
            recurringTransactionsList.count { it.syncStatus != SyncStatus.SYNCED } +
            recurringOccurrencesList.count { it.syncStatus != SyncStatus.SYNCED } +
            merchantRulesList.count { it.syncStatus != SyncStatus.SYNCED }
    }

    private fun nextId(tableList: List<*>, existingIds: List<Long>, requestedId: Long): Long {
        val currentHigh = maxOf(autoIncHighWater[tableList] ?: 0L, existingIds.maxOrNull() ?: 0L)
        val assigned = if (requestedId == 0L) currentHigh + 1L else requestedId
        autoIncHighWater[tableList] = maxOf(currentHigh, assigned)
        return assigned
    }

    private fun <T : SyncableEntity> checkUniqueSyncIdOnInsert(list: List<T>, syncId: String, table: String) {
        check(list.none { it.syncId == syncId }) {
            "UNIQUE constraint failed: $table.syncId ($syncId)"
        }
    }

    private fun <T : SyncableEntity> checkUniqueSyncIdOnUpdate(
        list: List<T>,
        syncId: String,
        currentKey: Any,
        keyOf: (T) -> Any,
        table: String,
    ) {
        check(list.none { keyOf(it) != currentKey && it.syncId == syncId }) {
            "UNIQUE constraint failed: $table.syncId ($syncId)"
        }
    }

    // RoomDatabase overrides (zero reflection)
    override val queryExecutor: Executor get() = directExecutor
    override val transactionExecutor: Executor get() = directExecutor
    override val openHelper: SupportSQLiteOpenHelper get() = openHelperInstance
    @Deprecated("Deprecated in RoomDatabase")
    override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = openHelperInstance
    override fun createInvalidationTracker(): InvalidationTracker =
        InvalidationTracker(this, emptyMap(), emptyMap(), "accounts", "categories", "transactions", "sync_metadata")
    override fun assertNotMainThread() {}
    override fun assertNotSuspendingTransaction() {}
    override val isOpen: Boolean = true
    override fun inTransaction(): Boolean = txSuccessStack.isNotEmpty()

    @Deprecated("Deprecated in RoomDatabase")
    override fun beginTransaction() {
        if (txSuccessStack.isEmpty()) {
            rootSnapshot = captureSnapshot()
            anyNestedFailed = false
        }
        txSuccessStack.addLast(false)
    }

    @Deprecated("Deprecated in RoomDatabase")
    override fun setTransactionSuccessful() {
        check(txSuccessStack.isNotEmpty()) { "Not in transaction" }
        txSuccessStack.removeLast()
        txSuccessStack.addLast(true)
    }

    @Deprecated("Deprecated in RoomDatabase")
    override fun endTransaction() {
        check(txSuccessStack.isNotEmpty()) { "Not in transaction" }
        val succeeded = txSuccessStack.removeLast()
        if (!succeeded) {
            anyNestedFailed = true
        }
        if (txSuccessStack.isEmpty()) {
            val snap = rootSnapshot
            rootSnapshot = null
            val failed = anyNestedFailed || !succeeded
            anyNestedFailed = false
            if (failed && snap != null) {
                restoreSnapshot(snap)
            }
        }
    }

    @Deprecated("Deprecated in RoomDatabase")
    override fun clearAllTables() {
        accountsList.clear()
        categoriesList.clear()
        transactionsList.clear()
        budgetsList.clear()
        loansList.clear()
        owedList.clear()
        allocationsList.clear()
        peopleList.clear()
        cardPaymentsList.clear()
        fixedDepositsList.clear()
        recurringTransactionsList.clear()
        recurringOccurrencesList.clear()
        importHistoryList.clear()
        pendingTransactionsList.clear()
        merchantRulesList.clear()
        mutedSenderRulesList.clear()
        listenerEventLogsList.clear()
        metadataStore.clear()
        notifyAllFlows()
    }

    // ---------- 1. AccountDao ----------
    private val _accounts = object : AccountDao {
        override suspend fun getMainSliceAccounts(): List<AccountEntity> =
            accountsFlow.value.filter(SliceAccountPolicy::isMainSliceSavingsAccount)

        override suspend fun getChildren(parentId: Long): List<AccountEntity> =
            accountsFlow.value.filter { it.parentAccountId == parentId }

        override suspend fun hasAccounts(): Boolean =
            accountsFlow.value.isNotEmpty()

        override suspend fun getAll(): List<AccountEntity> = accountsFlow.value

        override fun observeAll(): Flow<List<AccountEntity>> = accountsFlow
        override suspend fun insert(entity: AccountEntity): Long {
            val id = nextId(accountsList, accountsList.map { it.id }, entity.id)
            check(accountsList.none { it.id == id }) { "PRIMARY KEY constraint failed: accounts.id ($id)" }
            checkUniqueSyncIdOnInsert(accountsList, entity.syncId, "accounts")
            accountsList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<AccountEntity>) { entities.forEach { insert(it) } }
        override suspend fun getById(id: Long): AccountEntity? =
            accountsList.firstOrNull { it.id == id && it.deletedAt == null }
        override suspend fun update(entity: AccountEntity) {
            val idx = accountsList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(accountsList, entity.syncId, entity.id, { it.id }, "accounts")
                accountsList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: AccountEntity) {
            accountsList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun clear() {
            accountsList.clear()
            notifyAllFlows()
        }
        override suspend fun transactionCount(accountId: Long): Int =
            transactionsList.count { it.deletedAt == null && (it.accountId == accountId || it.destinationAccountId == accountId) }
        override suspend fun recurringCount(accountId: Long): Int =
            recurringTransactionsList.count { it.deletedAt == null && (it.accountId == accountId || it.destinationAccountId == accountId) }
    }

    // ---------- 2. CategoryDao ----------
    private val _categories = object : CategoryDao {
        override suspend fun findIncomeCategories(names: List<String>, externalKeys: List<String>): List<CategoryEntity> =
            categoriesFlow.value.filter { c -> c.isIncomeCategory && (names.any { it.equals(c.name, ignoreCase = true) } || c.externalKey?.trim() in externalKeys) }

        override suspend fun getByDirectionExcluding(isIncome: Boolean, excludedId: Long): List<CategoryEntity> =
            categoriesFlow.value.filter { it.isIncomeCategory == isIncome && it.id != excludedId }

        override suspend fun getAll(): List<CategoryEntity> = categoriesFlow.value

        override fun observeAll(): Flow<List<CategoryEntity>> = categoriesFlow
        override suspend fun count(): Int = categoriesList.count { it.deletedAt == null }
        override suspend fun insert(entity: CategoryEntity): Long {
            val id = nextId(categoriesList, categoriesList.map { it.id }, entity.id)
            check(categoriesList.none { it.id == id }) { "PRIMARY KEY constraint failed: categories.id ($id)" }
            checkUniqueSyncIdOnInsert(categoriesList, entity.syncId, "categories")
            categoriesList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<CategoryEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: CategoryEntity) {
            val idx = categoriesList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(categoriesList, entity.syncId, entity.id, { it.id }, "categories")
                categoriesList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: CategoryEntity) {
            categoriesList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun clear() {
            categoriesList.clear()
            notifyAllFlows()
        }
        override suspend fun transactionCount(categoryId: Long): Int =
            transactionsList.count { it.deletedAt == null && it.categoryId == categoryId }
        override suspend fun budgetCount(categoryId: Long): Int =
            budgetsList.count { it.deletedAt == null && it.categoryId == categoryId }
        override suspend fun recurringCount(categoryId: Long): Int =
            recurringTransactionsList.count { it.deletedAt == null && it.categoryId == categoryId }
        override suspend fun getById(id: Long): CategoryEntity? =
            categoriesList.firstOrNull { it.id == id && it.deletedAt == null }
        override suspend fun getByName(name: String): CategoryEntity? =
            categoriesList.firstOrNull { it.name == name && it.deletedAt == null }
        override suspend fun findByNameAndType(name: String, isIncomeCategory: Boolean): CategoryEntity? =
            categoriesList.firstOrNull {
                it.deletedAt == null &&
                    it.name.trim().equals(name.trim(), ignoreCase = true) &&
                    it.isIncomeCategory == isIncomeCategory
            }
    }

    // ---------- 3. TransactionDao ----------
    private val _transactions = object : TransactionDao {
        override suspend fun findCardPaymentTransfers(sourceId: Long, cardId: Long, amountPaise: Long, startDay: Long, endDay: Long): List<TransactionEntity> =
            transactionsFlow.value.filter { it.type == TransactionType.TRANSFER && it.accountId == sourceId && it.destinationAccountId == cardId && it.amountPaise == amountPaise && it.dateEpochDay in startDay..endDay }

        override suspend fun getAll(): List<TransactionEntity> = transactionsFlow.value

        override fun observeAll(): Flow<List<TransactionEntity>> = transactionsFlow
        override suspend fun insert(entity: TransactionEntity): Long {
            beforeTransactionInsert(entity)
            val id = nextId(transactionsList, transactionsList.map { it.id }, entity.id)
            check(transactionsList.none { it.id == id }) { "PRIMARY KEY constraint failed: transactions.id ($id)" }
            checkUniqueSyncIdOnInsert(transactionsList, entity.syncId, "transactions")
            transactionsList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<TransactionEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: TransactionEntity) {
            val idx = transactionsList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(transactionsList, entity.syncId, entity.id, { it.id }, "transactions")
                transactionsList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: TransactionEntity) {
            transactionsList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun clear() {
            transactionsList.clear()
            notifyAllFlows()
        }
        override suspend fun getById(id: Long): TransactionEntity? =
            transactionsList.firstOrNull { it.id == id && it.deletedAt == null }
        override suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity> =
            transactionsList
                .filter { it.originalExpenseId == originalExpenseId && it.deletedAt == null }
                .sortedWith(compareByDescending<TransactionEntity> { it.dateEpochDay }.thenByDescending { it.id })
        override fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> =
            transactionsFlow.map { list -> list.filter { it.dateEpochDay in startEpochDay..endEpochDay } }
        override suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> =
            transactionsList
                .filter { it.deletedAt == null && it.dateEpochDay in startEpochDay..endEpochDay }
                .sortedWith(compareByDescending<TransactionEntity> { it.dateEpochDay }.thenByDescending { it.id })
        override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> =
            transactionsFlow.map { it.take(limit) }
        override suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity> =
            transactionsList.filter { it.deletedAt == null && it.settlementGroupId == groupId }
        override suspend fun getSharedTransactions(): List<TransactionEntity> =
            transactionsList.filter {
                it.deletedAt == null && (it.isShared || it.splitDetails != "" || it.sharedWith != "")
            }
        override suspend fun getEpochDaysByIds(ids: List<Long>): List<TransactionEpochDay> {
            val idSet = ids.toHashSet()
            return transactionsList
                .filter { it.deletedAt == null && it.id in idSet }
                .map { TransactionEpochDay(it.id, it.dateEpochDay) }
        }
        override suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean, nowMs: Long) {
            val allocatedTxIds = allocationsList.filter { it.deletedAt == null }.mapTo(HashSet()) { it.settlementTransactionId }
            val linkedOwedTxIds = owedList.filter { it.deletedAt == null }.mapNotNullTo(HashSet()) { it.linkedTransactionId }
            var changed = false
            for (i in transactionsList.indices) {
                val tx = transactionsList[i]
                if (tx.categoryId == categoryId &&
                    tx.deletedAt == null &&
                    tx.id !in allocatedTxIds &&
                    tx.id !in linkedOwedTxIds &&
                    (tx.originalExpenseId == null || tx.isLoanRepayment)
                ) {
                    transactionsList[i] = tx.copy(
                        recordAsIncome = recordAsIncome,
                        updatedAt = nowMs,
                        syncStatus = tx.syncStatus.nextOnLocalUpdate(),
                    )
                    changed = true
                }
            }
            if (changed) notifyAllFlows()
        }
    }

    // ---------- 4. BudgetDao ----------
    private val _budgets = object : BudgetDao {
        override fun observeAll(): Flow<List<BudgetEntity>> = budgetsFlow
        override suspend fun getAll(): List<BudgetEntity> =
            budgetsList.filter { it.deletedAt == null }.sortedByDescending { it.monthKey }
        override suspend fun forMonth(monthKey: String): List<BudgetEntity> =
            budgetsList.filter { it.monthKey == monthKey && it.deletedAt == null }
        override suspend fun latestMonthBefore(monthKey: String): String? =
            budgetsList.asSequence()
                .filter { it.deletedAt == null && it.monthKey < monthKey }
                .map { it.monthKey }
                .maxOrNull()
        override suspend fun find(categoryId: Long, monthKey: String): BudgetEntity? =
            budgetsList.firstOrNull { it.categoryId == categoryId && it.monthKey == monthKey && it.deletedAt == null }
        override suspend fun insert(entity: BudgetEntity): Long {
            val id = nextId(budgetsList, budgetsList.map { it.id }, entity.id)
            check(budgetsList.none { it.id == id }) { "PRIMARY KEY constraint failed: budgets.id ($id)" }
            checkUniqueSyncIdOnInsert(budgetsList, entity.syncId, "budgets")
            budgetsList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<BudgetEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: BudgetEntity) {
            val idx = budgetsList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(budgetsList, entity.syncId, entity.id, { it.id }, "budgets")
                budgetsList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: BudgetEntity) {
            budgetsList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun clear() {
            budgetsList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 5. LoanDao ----------
    private val _loans = object : LoanDao {
        override fun observeAll(): Flow<List<LoanEntity>> = loansFlow
        override suspend fun getAll(): List<LoanEntity> =
            loansList.filter { it.deletedAt == null }.sortedBy { it.nextDueEpochDay }
        override suspend fun insert(entity: LoanEntity): Long {
            val id = nextId(loansList, loansList.map { it.id }, entity.id)
            check(loansList.none { it.id == id }) { "PRIMARY KEY constraint failed: loans.id ($id)" }
            checkUniqueSyncIdOnInsert(loansList, entity.syncId, "loans")
            loansList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<LoanEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: LoanEntity) {
            val idx = loansList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(loansList, entity.syncId, entity.id, { it.id }, "loans")
                loansList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: LoanEntity) {
            loansList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun clear() {
            loansList.clear()
            notifyAllFlows()
        }
        override suspend fun getById(id: Long): LoanEntity? =
            loansList.firstOrNull { it.id == id && it.deletedAt == null }
    }

    // ---------- 6. OwedDao ----------
    private val _owed = object : OwedDao {
        override suspend fun getAllByLinkedTransactionId(transactionId: Long): List<OwedEntity> =
            owedFlow.value.filter { it.linkedTransactionId == transactionId }

        override fun observeAll(): Flow<List<OwedEntity>> = owedFlow
        override suspend fun insert(entity: OwedEntity): Long {
            val id = nextId(owedList, owedList.map { it.id }, entity.id)
            check(owedList.none { it.id == id }) { "PRIMARY KEY constraint failed: owed.id ($id)" }
            checkUniqueSyncIdOnInsert(owedList, entity.syncId, "owed")
            // Room v27: index_owed_linkedTransactionId is NON-UNIQUE
            owedList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<OwedEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: OwedEntity) {
            val idx = owedList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(owedList, entity.syncId, entity.id, { it.id }, "owed")
                owedList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: OwedEntity) {
            owedList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun clear() {
            owedList.clear()
            notifyAllFlows()
        }
        override suspend fun deleteForTransaction(transactionId: Long) {
            owedList.removeAll { it.sourceTransactionId == transactionId }
            notifyAllFlows()
        }
        override suspend fun getAll(): List<OwedEntity> =
            owedList.filter { it.deletedAt == null }
        override suspend fun getByCompactPersonName(compactName: String): List<OwedEntity> =
            owedList.filter {
                it.deletedAt == null &&
                    it.personName.replace(" ", "").lowercase(Locale.ROOT) == compactName
            }
        override suspend fun getById(id: Long): OwedEntity? =
            owedList.firstOrNull { it.id == id && it.deletedAt == null }
        override suspend fun getBySourceTransactionId(transactionId: Long): List<OwedEntity> =
            owedList.filter { it.sourceTransactionId == transactionId && it.deletedAt == null }
        override suspend fun getByPerson(personName: String): List<OwedEntity> =
            owedList.filter { it.personName == personName && it.deletedAt == null }
        override suspend fun getByLinkedTransactionId(transactionId: Long): OwedEntity? =
            owedList.firstOrNull { it.linkedTransactionId == transactionId && it.deletedAt == null }
        override suspend fun deleteByLinkedTransactionId(transactionId: Long) {
            owedList.removeAll { it.linkedTransactionId == transactionId }
            notifyAllFlows()
        }
        override suspend fun getAllLinkedTransactionIds(): List<Long> =
            owedList.filter { it.deletedAt == null }.mapNotNull { it.linkedTransactionId }
    }

    // ---------- 7. SettlementAllocationDao ----------
    private val _settlementAllocations = object : SettlementAllocationDao {
        override fun observeAll(): Flow<List<SettlementAllocationEntity>> = allocationsFlow
        override suspend fun getAll(): List<SettlementAllocationEntity> =
            allocationsList
                .filter { it.deletedAt == null }
                .sortedWith(compareByDescending<SettlementAllocationEntity> { it.dateEpochDay }.thenByDescending { it.id })
        override suspend fun getByTransactionId(transactionId: Long): List<SettlementAllocationEntity> =
            allocationsList
                .filter { it.settlementTransactionId == transactionId && it.deletedAt == null }
                .sortedBy { it.id }
        override suspend fun getByOwedId(owedId: Long): List<SettlementAllocationEntity> =
            allocationsList
                .filter { it.owedId == owedId && it.deletedAt == null }
                .sortedBy { it.id }
        override suspend fun getAllLinkedTransactionIds(): List<Long> =
            allocationsList.filter { it.deletedAt == null }.map { it.settlementTransactionId }.distinct()
        override suspend fun insert(entity: SettlementAllocationEntity): Long {
            val id = nextId(allocationsList, allocationsList.map { it.id }, entity.id)
            check(allocationsList.none { it.id == id }) { "PRIMARY KEY constraint failed: settlement_allocations.id ($id)" }
            checkUniqueSyncIdOnInsert(allocationsList, entity.syncId, "settlement_allocations")
            // Room v27: index_settlement_allocations_settlementTransactionId_owedId is NON-UNIQUE
            allocationsList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<SettlementAllocationEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: SettlementAllocationEntity) {
            val idx = allocationsList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(allocationsList, entity.syncId, entity.id, { it.id }, "settlement_allocations")
                allocationsList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: SettlementAllocationEntity) {
            allocationsList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun deleteByTransactionId(transactionId: Long) {
            allocationsList.removeAll { it.settlementTransactionId == transactionId }
            notifyAllFlows()
        }
        override suspend fun deleteByOwedId(owedId: Long) {
            allocationsList.removeAll { it.owedId == owedId }
            notifyAllFlows()
        }
        override suspend fun clear() {
            allocationsList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 8. PersonDao ----------
    private val _people = object : PersonDao {
        override fun observeAll(): Flow<List<PersonEntity>> = peopleFlow
        override fun observeActive(): Flow<List<PersonEntity>> = peopleActiveFlow
        override suspend fun getByNormalizedName(normalizedName: String): PersonEntity? =
            peopleList.firstOrNull { it.normalizedName == normalizedName && it.deletedAt == null }
        override suspend fun getById(id: Long): PersonEntity? =
            peopleList.firstOrNull { it.id == id && it.deletedAt == null }
        override suspend fun insert(person: PersonEntity): Long {
            val id = nextId(peopleList, peopleList.map { it.id }, person.id)
            check(peopleList.none { it.id == id }) { "PRIMARY KEY constraint failed: people.id ($id)" }
            checkUniqueSyncIdOnInsert(peopleList, person.syncId, "people")
            peopleList += person.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun update(person: PersonEntity) {
            val idx = peopleList.indexOfFirst { it.id == person.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(peopleList, person.syncId, person.id, { it.id }, "people")
                peopleList[idx] = person
                notifyAllFlows()
            }
        }
        override suspend fun delete(person: PersonEntity) {
            peopleList.removeAll { it.id == person.id }
            notifyAllFlows()
        }
        override suspend fun clear() {
            peopleList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 9. CardPaymentDao ----------
    private val _cardPayments = object : CardPaymentDao {
        override suspend fun findMatching(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long): List<CardPaymentEntity> =
            cardPaymentsFlow.value.filter { it.cardAccountId == cardId && it.sourceAccountId == sourceId && it.amountPaise == amountPaise && it.dateEpochDay == dateEpochDay }

        override suspend fun getAll(): List<CardPaymentEntity> = cardPaymentsFlow.value

        override fun observeAll(): Flow<List<CardPaymentEntity>> = cardPaymentsFlow
        override suspend fun insert(entity: CardPaymentEntity): Long {
            val id = nextId(cardPaymentsList, cardPaymentsList.map { it.id }, entity.id)
            check(cardPaymentsList.none { it.id == id }) { "PRIMARY KEY constraint failed: card_payments.id ($id)" }
            checkUniqueSyncIdOnInsert(cardPaymentsList, entity.syncId, "card_payments")
            cardPaymentsList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<CardPaymentEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: CardPaymentEntity) {
            val idx = cardPaymentsList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(cardPaymentsList, entity.syncId, entity.id, { it.id }, "card_payments")
                cardPaymentsList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: CardPaymentEntity) {
            cardPaymentsList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun getById(id: Long): CardPaymentEntity? =
            cardPaymentsList.firstOrNull { it.id == id && it.deletedAt == null }
        override suspend fun getByTransactionId(transactionId: Long): CardPaymentEntity? =
            cardPaymentsList.firstOrNull { it.transactionId == transactionId && it.deletedAt == null }
        override suspend fun deleteById(id: Long): Int {
            val removed = cardPaymentsList.count { it.id == id }
            if (removed > 0) {
                cardPaymentsList.removeAll { it.id == id }
                notifyAllFlows()
            }
            return removed
        }
        override suspend fun deleteByTransactionId(transactionId: Long) {
            if (cardPaymentsList.removeAll { it.transactionId == transactionId }) {
                notifyAllFlows()
            }
        }
        override suspend fun deleteMatching(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) {
            if (cardPaymentsList.removeAll {
                    it.cardAccountId == cardId &&
                        it.sourceAccountId == sourceId &&
                        it.amountPaise == amountPaise &&
                        it.dateEpochDay == dateEpochDay
                }
            ) {
                notifyAllFlows()
            }
        }
        override suspend fun clear() {
            cardPaymentsList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 10. FixedDepositDao ----------
    private val _fixedDeposits = object : FixedDepositDao {
        override suspend fun getAll(): List<FixedDepositEntity> = fixedDepositsFlow.value

        override fun observeAll(): Flow<List<FixedDepositEntity>> = fixedDepositsFlow
        override suspend fun getById(id: Long): FixedDepositEntity? =
            fixedDepositsList.firstOrNull { it.id == id && it.deletedAt == null }
        override suspend fun getDueActiveDeposits(todayEpochDay: Long): List<FixedDepositEntity> =
            fixedDepositsList.filter {
                it.status == FixedDepositStatus.ACTIVE &&
                    it.maturityDateEpochDay <= todayEpochDay &&
                    it.deletedAt == null
            }
        override suspend fun activeCountForAccount(accountId: Long): Int =
            fixedDepositsList.count {
                it.linkedAccountId == accountId &&
                    it.status == FixedDepositStatus.ACTIVE &&
                    it.deletedAt == null
            }
        override suspend fun insert(entity: FixedDepositEntity): Long {
            val id = nextId(fixedDepositsList, fixedDepositsList.map { it.id }, entity.id)
            check(fixedDepositsList.none { it.id == id }) { "PRIMARY KEY constraint failed: fixed_deposits.id ($id)" }
            checkUniqueSyncIdOnInsert(fixedDepositsList, entity.syncId, "fixed_deposits")
            fixedDepositsList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<FixedDepositEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: FixedDepositEntity) {
            val idx = fixedDepositsList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(fixedDepositsList, entity.syncId, entity.id, { it.id }, "fixed_deposits")
                fixedDepositsList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: FixedDepositEntity) {
            fixedDepositsList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun clear() {
            fixedDepositsList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 11. RecurringTransactionDao ----------
    private val _recurringTransactions = object : RecurringTransactionDao {
        override suspend fun getAll(): List<RecurringTransactionEntity> = recurringTransactionsFlow.value

        override fun observeAll(): Flow<List<RecurringTransactionEntity>> = recurringTransactionsFlow
        override suspend fun getById(id: Long): RecurringTransactionEntity? =
            recurringTransactionsList.firstOrNull { it.id == id && it.deletedAt == null }
        override suspend fun getDueSchedules(todayEpochDay: Long): List<RecurringTransactionEntity> =
            recurringTransactionsList
                .filter { it.isEnabled && it.nextOccurrenceEpochDay <= todayEpochDay && it.deletedAt == null }
                .sortedWith(compareBy<RecurringTransactionEntity> { it.nextOccurrenceEpochDay }.thenBy { it.id })
        override suspend fun activeCount(): Int =
            recurringTransactionsList.count { it.isEnabled && it.deletedAt == null }
        override suspend fun getSharedSchedules(): List<RecurringTransactionEntity> =
            recurringTransactionsList.filter { it.deletedAt == null && (it.isShared || it.sharedWith != "") }
        override suspend fun insert(entity: RecurringTransactionEntity): Long {
            val id = nextId(recurringTransactionsList, recurringTransactionsList.map { it.id }, entity.id)
            check(recurringTransactionsList.none { it.id == id }) { "PRIMARY KEY constraint failed: recurring_transactions.id ($id)" }
            checkUniqueSyncIdOnInsert(recurringTransactionsList, entity.syncId, "recurring_transactions")
            recurringTransactionsList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<RecurringTransactionEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: RecurringTransactionEntity) {
            val idx = recurringTransactionsList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(recurringTransactionsList, entity.syncId, entity.id, { it.id }, "recurring_transactions")
                recurringTransactionsList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: RecurringTransactionEntity) {
            recurringTransactionsList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun clear() {
            recurringTransactionsList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 12. RecurringOccurrenceDao ----------
    private val _recurringOccurrences = object : RecurringOccurrenceDao {
        override suspend fun hasOccurrence(scheduleId: Long, occurrenceEpochDay: Long): Boolean =
            recurringOccurrencesList.any {
                it.scheduleId == scheduleId && it.occurrenceEpochDay == occurrenceEpochDay && it.deletedAt == null
            }
        override suspend fun insert(entity: RecurringOccurrenceEntity): Long {
            val id = nextId(recurringOccurrencesList, recurringOccurrencesList.map { it.id }, entity.id)
            check(recurringOccurrencesList.none { it.id == id }) { "PRIMARY KEY constraint failed: recurring_occurrences.id ($id)" }
            checkUniqueSyncIdOnInsert(recurringOccurrencesList, entity.syncId, "recurring_occurrences")
            recurringOccurrencesList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<RecurringOccurrenceEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: RecurringOccurrenceEntity) {
            val idx = recurringOccurrencesList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                checkUniqueSyncIdOnUpdate(recurringOccurrencesList, entity.syncId, entity.id, { it.id }, "recurring_occurrences")
                recurringOccurrencesList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun delete(entity: RecurringOccurrenceEntity) {
            recurringOccurrencesList.removeAll { it.id == entity.id }
            notifyAllFlows()
        }
        override suspend fun forSchedule(scheduleId: Long): List<RecurringOccurrenceEntity> =
            recurringOccurrencesList
                .filter { it.scheduleId == scheduleId && it.deletedAt == null }
                .sortedBy { it.occurrenceEpochDay }
        override suspend fun getAll(): List<RecurringOccurrenceEntity> =
            recurringOccurrencesList.filter { it.deletedAt == null }
        override suspend fun getByTransactionId(transactionId: Long): List<RecurringOccurrenceEntity> =
            recurringOccurrencesList.filter { it.transactionId == transactionId && it.deletedAt == null }
        override suspend fun deleteByTransactionId(transactionId: Long) {
            if (recurringOccurrencesList.removeAll { it.transactionId == transactionId }) {
                notifyAllFlows()
            }
        }
        override suspend fun deleteForSchedule(scheduleId: Long) {
            if (recurringOccurrencesList.removeAll { it.scheduleId == scheduleId }) {
                notifyAllFlows()
            }
        }
        override suspend fun clear() {
            recurringOccurrencesList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 13. ImportHistoryDao ----------
    private val _importHistory = object : ImportHistoryDao {
        override suspend fun insert(history: ImportHistoryEntity): Long {
            val id = nextId(importHistoryList, importHistoryList.map { it.id }, history.id)
            importHistoryList += history.copy(id = id)
            return id
        }
        override suspend fun insertAll(entities: List<ImportHistoryEntity>) { entities.forEach { insert(it) } }
        override suspend fun getAll(): List<ImportHistoryEntity> = importHistoryList.toList()
        override suspend fun getByFileHash(hash: String): ImportHistoryEntity? =
            importHistoryList.firstOrNull { it.fileHash == hash }
        override suspend fun clear() { importHistoryList.clear() }
    }

    // ---------- 14. PendingTransactionDao ----------
    private fun statusRank(status: PendingTransactionStatus): Int = when (status) {
        PendingTransactionStatus.PENDING -> 0
        PendingTransactionStatus.APPROVED -> 1
        PendingTransactionStatus.DISMISSED -> 2
    }

    private val _pendingTransactions = object : PendingTransactionDao {
        override fun observeByStatus(status: PendingTransactionStatus): Flow<List<PendingTransactionEntity>> =
            pendingTransactionsFlow.map { list -> list.filter { it.status == status } }
        override fun observeAll(): Flow<List<PendingTransactionEntity>> = pendingTransactionsFlow
        override fun observePendingCount(): Flow<Int> =
            pendingTransactionsFlow.map { list -> list.count { it.status == PendingTransactionStatus.PENDING } }
        override suspend fun getPendingCount(): Int =
            pendingTransactionsList.count { it.status == PendingTransactionStatus.PENDING }
        override suspend fun getPendingDraftSummary(): PendingDraftSummary? {
            val pending = pendingTransactionsList.filter { it.status == PendingTransactionStatus.PENDING }
            val latest = pending.maxWithOrNull(
                compareBy<PendingTransactionEntity> { it.postedAt }.thenBy { it.id },
            ) ?: return null
            val label = latest.merchantName.trim().ifBlank {
                latest.matchedAccountId?.let { accounts().getById(it)?.name }.orEmpty()
            }
            return PendingDraftSummary(latest.id, label, latest.amountPaise, pending.size)
        }
        override suspend fun getById(id: Long): PendingTransactionEntity? =
            pendingTransactionsList.firstOrNull { it.id == id }
        override suspend fun findByUtr(utrOrRef: String): PendingTransactionEntity? =
            pendingTransactionsList
                .filter {
                    (it.status == PendingTransactionStatus.PENDING || it.status == PendingTransactionStatus.APPROVED) &&
                        it.utrOrRef != null &&
                        it.utrOrRef.equals(utrOrRef, ignoreCase = true)
                }
                .sortedWith(compareBy<PendingTransactionEntity> { statusRank(it.status) }.thenByDescending { it.postedAt })
                .firstOrNull()
        override suspend fun findByReferenceInWindow(
            amountPaise: Long,
            upiReference: String,
            minPostedAt: Long,
            maxPostedAt: Long,
        ): List<PendingTransactionEntity> {
            val target = upiReference.lowercase(Locale.ROOT)
            return pendingTransactionsList
                .filter {
                    it.amountPaise == amountPaise &&
                        it.postedAt in minPostedAt..maxPostedAt &&
                        (it.upiReference?.trim()?.lowercase(Locale.ROOT) == target ||
                            it.utrOrRef?.trim()?.lowercase(Locale.ROOT) == target)
                }
                .sortedWith(compareBy<PendingTransactionEntity> { statusRank(it.status) }.thenByDescending { it.postedAt })
        }
        override suspend fun findCandidatesInWindow(
            amountPaise: Long,
            type: TransactionType,
            minPostedAt: Long,
            maxPostedAt: Long,
        ): List<PendingTransactionEntity> =
            pendingTransactionsList
                .filter {
                    (it.status == PendingTransactionStatus.PENDING || it.status == PendingTransactionStatus.APPROVED) &&
                        it.amountPaise == amountPaise &&
                        it.type == type &&
                        it.postedAt in minPostedAt..maxPostedAt
                }
                .sortedWith(compareBy<PendingTransactionEntity> { statusRank(it.status) }.thenByDescending { it.postedAt })
        override suspend fun findFusionCandidatesInWindow(
            amountPaise: Long,
            type: TransactionType,
            minPostedAt: Long,
            maxPostedAt: Long,
        ): List<PendingTransactionEntity> =
            pendingTransactionsList
                .filter {
                    it.amountPaise == amountPaise &&
                        it.type == type &&
                        it.postedAt in minPostedAt..maxPostedAt
                }
                .sortedWith(compareBy<PendingTransactionEntity> { statusRank(it.status) }.thenByDescending { it.postedAt })
        override suspend fun findOppositeLegTransferCandidates(
            amountPaise: Long,
            oppositeType: TransactionType,
            minPostedAt: Long,
            maxPostedAt: Long,
        ): List<PendingTransactionEntity> =
            pendingTransactionsList
                .filter {
                    (it.status == PendingTransactionStatus.PENDING || it.status == PendingTransactionStatus.APPROVED) &&
                        it.amountPaise == amountPaise &&
                        (it.type == oppositeType || (it.type == TransactionType.TRANSFER && (it.matchedAccountId == null || it.destinationAccountId == null))) &&
                        it.postedAt in minPostedAt..maxPostedAt
                }
                .sortedWith(compareBy<PendingTransactionEntity> { statusRank(it.status) }.thenByDescending { it.postedAt })
        override suspend fun findExactSnapshots(
            sourcePackage: String,
            postedAt: Long,
        ): List<PendingTransactionEntity> =
            pendingTransactionsList.filter { it.sourcePackage == sourcePackage && it.postedAt == postedAt }
        override suspend fun hasSnapshotDigest(digest: String): Boolean =
            pendingTransactionsList.any { it.snapshotDigests?.contains(digest) == true }

        override suspend fun insert(entity: PendingTransactionEntity): Long {
            val id = nextId(pendingTransactionsList, pendingTransactionsList.map { it.id }, entity.id)
            pendingTransactionsList += entity.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(entities: List<PendingTransactionEntity>) { entities.forEach { insert(it) } }
        override suspend fun update(entity: PendingTransactionEntity) {
            val idx = pendingTransactionsList.indexOfFirst { it.id == entity.id }
            if (idx >= 0) {
                pendingTransactionsList[idx] = entity
                notifyAllFlows()
            }
        }
        override suspend fun clear() {
            pendingTransactionsList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 15. MerchantRuleDao ----------
    private val _merchantRules = object : MerchantRuleDao {
        override suspend fun getByCategoryId(categoryId: Long): List<MerchantRuleEntity> =
            merchantRulesFlow.value.filter { it.categoryId == categoryId }

        override suspend fun getAll(): List<MerchantRuleEntity> = merchantRulesFlow.value

        override fun observeAll(): Flow<List<MerchantRuleEntity>> = merchantRulesFlow
        override suspend fun getByMerchant(normalizedMerchant: String): MerchantRuleEntity? =
            merchantRulesList.firstOrNull { it.normalizedMerchant == normalizedMerchant && it.deletedAt == null }
        override suspend fun upsert(rule: MerchantRuleEntity) {
            checkUniqueSyncIdOnUpdate(
                merchantRulesList,
                rule.syncId,
                rule.normalizedMerchant,
                { it.normalizedMerchant },
                "merchant_rules",
            )
            merchantRulesList.removeAll { it.normalizedMerchant == rule.normalizedMerchant }
            merchantRulesList += rule
            notifyAllFlows()
        }
        override suspend fun insertAll(rules: List<MerchantRuleEntity>) { rules.forEach { upsert(it) } }
        override suspend fun delete(rule: MerchantRuleEntity) {
            merchantRulesList.removeAll { it.normalizedMerchant == rule.normalizedMerchant }
            notifyAllFlows()
        }
        override suspend fun clear() {
            merchantRulesList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 16. MutedSenderRuleDao ----------
    private val _mutedSenderRules = object : MutedSenderRuleDao {
        override fun observeAll(): Flow<List<MutedSenderRuleEntity>> = mutedSenderRulesFlow
        override suspend fun getAll(): List<MutedSenderRuleEntity> =
            mutedSenderRulesList.sortedWith(compareByDescending<MutedSenderRuleEntity> { it.createdAt }.thenByDescending { it.id })
        override suspend fun insert(rule: MutedSenderRuleEntity): Long {
            val id = nextId(mutedSenderRulesList, mutedSenderRulesList.map { it.id }, rule.id)
            mutedSenderRulesList += rule.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun insertAll(rules: List<MutedSenderRuleEntity>) { rules.forEach { insert(it) } }
        override suspend fun deleteById(id: Long) {
            if (mutedSenderRulesList.removeAll { it.id == id }) {
                notifyAllFlows()
            }
        }
        override suspend fun clear() {
            mutedSenderRulesList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 17. ListenerEventLogDao ----------
    private val _listenerEventLogs = object : ListenerEventLogDao {
        override fun observeRecent(limit: Int): Flow<List<ListenerEventLogEntity>> =
            listenerEventLogsFlow.map { it.take(limit) }
        override suspend fun getRecent(limit: Int): List<ListenerEventLogEntity> =
            listenerEventLogsList
                .sortedWith(compareByDescending<ListenerEventLogEntity> { it.timestamp }.thenByDescending { it.id })
                .take(limit)
        override suspend fun insert(entry: ListenerEventLogEntity): Long {
            val id = nextId(listenerEventLogsList, listenerEventLogsList.map { it.id }, entry.id)
            listenerEventLogsList += entry.copy(id = id)
            notifyAllFlows()
            return id
        }
        override suspend fun trimToLatest(maxEntries: Int) {
            val keepIds = listenerEventLogsList
                .sortedWith(compareByDescending<ListenerEventLogEntity> { it.timestamp }.thenByDescending { it.id })
                .take(maxEntries)
                .mapTo(HashSet()) { it.id }
            listenerEventLogsList.removeAll { it.id !in keepIds }
            notifyAllFlows()
        }
        override suspend fun clear() {
            listenerEventLogsList.clear()
            notifyAllFlows()
        }
    }

    // ---------- 18. SyncMetadataDao ----------
    private val _syncMetadata = object : SyncMetadataDao {
        override suspend fun getByTable(tableName: String): SyncMetadataEntity? = metadataStore[tableName]
        override suspend fun getAll(): List<SyncMetadataEntity> = metadataStore.values.sortedBy { it.tableName }
        override fun observeAll(): Flow<List<SyncMetadataEntity>> = syncMetadataFlow
        override suspend fun upsert(metadata: SyncMetadataEntity) {
            metadataStore[metadata.tableName] = metadata
            notifyAllFlows()
        }
        override suspend fun clear() {
            metadataStore.clear()
            notifyAllFlows()
        }
    }

    // ---------- 19. SyncQueryDao ----------
    private val _syncQueries = object : SyncQueryDao {
        override suspend fun hasDirtyCategoryReferences(categoryId: Long): Boolean =
            getDirtyTransactions().any { it.categoryId == categoryId } ||
                getDirtyBudgets().any { it.categoryId == categoryId } ||
                getDirtyRecurringTransactions().any { it.categoryId == categoryId }

        override fun observePendingCount(): Flow<Int> = pendingSyncCountFlow

        override suspend fun getAccountMappings(): List<IdSyncMapping> =
            accountsList.map { IdSyncMapping(it.id, it.syncId) }
        override suspend fun getCategoryMappings(): List<IdSyncMapping> =
            categoriesList.map { IdSyncMapping(it.id, it.syncId) }
        override suspend fun getTransactionMappings(): List<IdSyncMapping> =
            transactionsList.map { IdSyncMapping(it.id, it.syncId) }
        override suspend fun getLoanMappings(): List<IdSyncMapping> =
            loansList.map { IdSyncMapping(it.id, it.syncId) }
        override suspend fun getOwedMappings(): List<IdSyncMapping> =
            owedList.map { IdSyncMapping(it.id, it.syncId) }
        override suspend fun getRecurringTransactionMappings(): List<IdSyncMapping> =
            recurringTransactionsList.map { IdSyncMapping(it.id, it.syncId) }

        override suspend fun getDirtyAccounts(): List<AccountEntity> =
            accountsList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<AccountEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getAccountBySyncId(syncId: String): AccountEntity? =
            accountsList.firstOrNull { it.syncId == syncId }

        override suspend fun getAccountBySyncIds(syncIds: List<String>): List<AccountEntity> =
            accountsList.filter { it.syncId in syncIds }
        override suspend fun getActiveAccounts(): List<AccountEntity> =
            accountsList.filter { it.deletedAt == null }.sortedBy { it.id }

        override suspend fun getDirtyCategories(): List<CategoryEntity> =
            categoriesList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<CategoryEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getCategoryBySyncId(syncId: String): CategoryEntity? =
            categoriesList.firstOrNull { it.syncId == syncId }

        override suspend fun getCategoryBySyncIds(syncIds: List<String>): List<CategoryEntity> =
            categoriesList.filter { it.syncId in syncIds }
        override suspend fun getCategoryByExternalKey(externalKey: String): CategoryEntity? =
            categoriesList
                .filter { it.externalKey == externalKey }
                .sortedWith(compareByDescending<CategoryEntity> { it.deletedAt == null }.thenBy { it.id })
                .firstOrNull()
        override suspend fun getActiveCategories(): List<CategoryEntity> =
            categoriesList.filter { it.deletedAt == null }.sortedBy { it.id }

        override suspend fun getDirtyTransactions(): List<TransactionEntity> =
            transactionsList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<TransactionEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getTransactionBySyncId(syncId: String): TransactionEntity? =
            transactionsList.firstOrNull { it.syncId == syncId }

        override suspend fun getTransactionBySyncIds(syncIds: List<String>): List<TransactionEntity> =
            transactionsList.filter { it.syncId in syncIds }
        override suspend fun getTransactionByExternalHash(externalHash: String): TransactionEntity? =
            transactionsList
                .filter { it.externalHash == externalHash }
                .sortedWith(compareByDescending<TransactionEntity> { it.deletedAt == null }.thenBy { it.id })
                .firstOrNull()
        override suspend fun getActiveTransactionsWithExternalHash(): List<TransactionEntity> =
            transactionsList.filter { it.deletedAt == null && it.externalHash != null }.sortedBy { it.id }
        override suspend fun getActiveNonTransferCategorizedTransactions(): List<TransactionEntity> =
            transactionsList.filter { it.deletedAt == null && it.type != TransactionType.TRANSFER && it.categoryId > 0L }.sortedBy { it.id }

        override suspend fun getDirtyBudgets(): List<BudgetEntity> =
            budgetsList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<BudgetEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getBudgetBySyncId(syncId: String): BudgetEntity? =
            budgetsList.firstOrNull { it.syncId == syncId }

        override suspend fun getBudgetBySyncIds(syncIds: List<String>): List<BudgetEntity> =
            budgetsList.filter { it.syncId in syncIds }
        override suspend fun getBudgetByCategoryAndMonth(categoryId: Long, monthKey: String): BudgetEntity? =
            budgetsList
                .filter { it.categoryId == categoryId && it.monthKey == monthKey }
                .sortedWith(compareByDescending<BudgetEntity> { it.deletedAt == null }.thenBy { it.id })
                .firstOrNull()
        override suspend fun getActiveBudgets(): List<BudgetEntity> =
            budgetsList.filter { it.deletedAt == null }.sortedBy { it.id }

        override suspend fun getDirtyLoans(): List<LoanEntity> =
            loansList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<LoanEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getLoanBySyncId(syncId: String): LoanEntity? =
            loansList.firstOrNull { it.syncId == syncId }

        override suspend fun getLoanBySyncIds(syncIds: List<String>): List<LoanEntity> =
            loansList.filter { it.syncId in syncIds }

        override suspend fun getDirtyOwed(): List<OwedEntity> =
            owedList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<OwedEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getOwedBySyncId(syncId: String): OwedEntity? =
            owedList.firstOrNull { it.syncId == syncId }

        override suspend fun getOwedBySyncIds(syncIds: List<String>): List<OwedEntity> =
            owedList.filter { it.syncId in syncIds }
        override suspend fun getOwedByLinkedTransactionIncludingDeleted(linkedTransactionId: Long): OwedEntity? =
            owedList
                .filter { it.linkedTransactionId == linkedTransactionId }
                .sortedWith(compareByDescending<OwedEntity> { it.deletedAt == null }.thenByDescending { it.updatedAt })
                .firstOrNull()
        override suspend fun getActiveOwedByLinkedTransaction(linkedTransactionId: Long): OwedEntity? =
            owedList
                .filter { it.linkedTransactionId == linkedTransactionId && it.deletedAt == null }
                .sortedBy { it.id }
                .firstOrNull()
        override suspend fun getActiveOwedBySourceTransaction(sourceTransactionId: Long): List<OwedEntity> =
            owedList.filter { it.sourceTransactionId == sourceTransactionId && it.deletedAt == null }

        override suspend fun getDirtySettlementAllocations(): List<SettlementAllocationEntity> =
            allocationsList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<SettlementAllocationEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getSettlementAllocationBySyncId(syncId: String): SettlementAllocationEntity? =
            allocationsList.firstOrNull { it.syncId == syncId }

        override suspend fun getSettlementAllocationBySyncIds(syncIds: List<String>): List<SettlementAllocationEntity> =
            allocationsList.filter { it.syncId in syncIds }
        override suspend fun getSettlementAllocationByTxAndOwed(txId: Long, owedId: Long): SettlementAllocationEntity? =
            allocationsList
                .filter { it.settlementTransactionId == txId && it.owedId == owedId }
                .sortedWith(compareByDescending<SettlementAllocationEntity> { it.deletedAt == null }.thenByDescending { it.updatedAt })
                .firstOrNull()

        override suspend fun getDirtyPeople(): List<PersonEntity> =
            peopleList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<PersonEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getPersonBySyncId(syncId: String): PersonEntity? =
            peopleList.firstOrNull { it.syncId == syncId }

        override suspend fun getPersonBySyncIds(syncIds: List<String>): List<PersonEntity> =
            peopleList.filter { it.syncId in syncIds }
        override suspend fun getPersonByNormalizedNameIncludingDeleted(normalizedName: String): PersonEntity? =
            peopleList
                .filter { it.normalizedName == normalizedName }
                .sortedWith(
                    compareByDescending<PersonEntity> { it.deletedAt == null }
                        .thenByDescending { it.updatedAt }
                        .thenBy { it.id }
                )
                .firstOrNull()

        override suspend fun getDirtyCardPayments(): List<CardPaymentEntity> =
            cardPaymentsList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<CardPaymentEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getCardPaymentBySyncId(syncId: String): CardPaymentEntity? =
            cardPaymentsList.firstOrNull { it.syncId == syncId }

        override suspend fun getCardPaymentBySyncIds(syncIds: List<String>): List<CardPaymentEntity> =
            cardPaymentsList.filter { it.syncId in syncIds }

        override suspend fun getDirtyFixedDeposits(): List<FixedDepositEntity> =
            fixedDepositsList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<FixedDepositEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getFixedDepositBySyncId(syncId: String): FixedDepositEntity? =
            fixedDepositsList.firstOrNull { it.syncId == syncId }

        override suspend fun getFixedDepositBySyncIds(syncIds: List<String>): List<FixedDepositEntity> =
            fixedDepositsList.filter { it.syncId in syncIds }

        override suspend fun getDirtyRecurringTransactions(): List<RecurringTransactionEntity> =
            recurringTransactionsList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<RecurringTransactionEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getRecurringTransactionBySyncId(syncId: String): RecurringTransactionEntity? =
            recurringTransactionsList.firstOrNull { it.syncId == syncId }

        override suspend fun getRecurringTransactionBySyncIds(syncIds: List<String>): List<RecurringTransactionEntity> =
            recurringTransactionsList.filter { it.syncId in syncIds }

        override suspend fun getDirtyRecurringOccurrences(): List<RecurringOccurrenceEntity> =
            recurringOccurrencesList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<RecurringOccurrenceEntity> { it.deletedAt != null }.thenBy { it.id })
        override suspend fun getRecurringOccurrenceBySyncId(syncId: String): RecurringOccurrenceEntity? =
            recurringOccurrencesList.firstOrNull { it.syncId == syncId }

        override suspend fun getRecurringOccurrenceBySyncIds(syncIds: List<String>): List<RecurringOccurrenceEntity> =
            recurringOccurrencesList.filter { it.syncId in syncIds }
        override suspend fun getRecurringOccurrenceByScheduleAndDay(scheduleId: Long, occurrenceEpochDay: Long): RecurringOccurrenceEntity? =
            recurringOccurrencesList
                .filter { it.scheduleId == scheduleId && it.occurrenceEpochDay == occurrenceEpochDay }
                .sortedWith(
                    compareByDescending<RecurringOccurrenceEntity> { it.deletedAt == null }
                        .thenByDescending { it.updatedAt }
                        .thenBy { it.id }
                )
                .firstOrNull()
        override suspend fun getActiveRecurringOccurrences(): List<RecurringOccurrenceEntity> =
            recurringOccurrencesList.filter { it.deletedAt == null }.sortedBy { it.id }

        override suspend fun getDirtyMerchantRules(): List<MerchantRuleEntity> =
            merchantRulesList
                .filter { it.syncStatus != SyncStatus.SYNCED }
                .sortedWith(compareByDescending<MerchantRuleEntity> { it.deletedAt != null }.thenBy { it.normalizedMerchant })
        override suspend fun getMerchantRuleBySyncId(syncId: String): MerchantRuleEntity? =
            merchantRulesList.firstOrNull { it.syncId == syncId }

        override suspend fun getMerchantRuleBySyncIds(syncIds: List<String>): List<MerchantRuleEntity> =
            merchantRulesList.filter { it.syncId in syncIds }
        override suspend fun getMerchantRuleIncludingDeleted(normalizedMerchant: String): MerchantRuleEntity? =
            merchantRulesList.firstOrNull { it.normalizedMerchant == normalizedMerchant }
        override suspend fun getActiveMerchantRules(): List<MerchantRuleEntity> =
            merchantRulesList.filter { it.deletedAt == null }
    }

    override fun accounts(): AccountDao = _accounts
    override fun categories(): CategoryDao = _categories
    override fun transactions(): TransactionDao = _transactions
    override fun budgets(): BudgetDao = _budgets
    override fun loans(): LoanDao = _loans
    override fun owed(): OwedDao = _owed
    override fun settlementAllocations(): SettlementAllocationDao = _settlementAllocations
    override fun cardPayments(): CardPaymentDao = _cardPayments
    override fun fixedDeposits(): FixedDepositDao = _fixedDeposits
    override fun recurringTransactions(): RecurringTransactionDao = _recurringTransactions
    override fun recurringOccurrences(): RecurringOccurrenceDao = _recurringOccurrences
    override fun importHistory(): ImportHistoryDao = _importHistory
    override fun people(): PersonDao = _people
    override fun pendingTransactions(): PendingTransactionDao = _pendingTransactions
    override fun merchantRules(): MerchantRuleDao = _merchantRules
    override fun mutedSenderRules(): MutedSenderRuleDao = _mutedSenderRules
    override fun listenerEventLogs(): ListenerEventLogDao = _listenerEventLogs
    override fun syncMetadata(): SyncMetadataDao = _syncMetadata
    override fun syncQueries(): SyncQueryDao = _syncQueries
}
