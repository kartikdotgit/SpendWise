package com.spendtrack.app.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Insert
import androidx.room.Update
import androidx.room.Delete
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE deletedAt IS NULL AND isCreditCard = 0 AND isSliceAtom = 0 AND (name LIKE '%slice%' OR bank LIKE '%slice%')")
    suspend fun getMainSliceAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE parentAccountId = :parentId AND deletedAt IS NULL")
    suspend fun getChildren(parentId: Long): List<AccountEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM accounts WHERE deletedAt IS NULL)")
    suspend fun hasAccounts(): Boolean

    @Query("SELECT * FROM accounts WHERE deletedAt IS NULL ORDER BY isCreditCard ASC, name ASC")
    suspend fun getAll(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE deletedAt IS NULL ORDER BY isCreditCard ASC, name ASC")
    fun observeAll(): Flow<List<AccountEntity>>
    @Insert suspend fun insert(entity: AccountEntity): Long
    @Insert suspend fun insertAll(entities: List<AccountEntity>)
    @Query("SELECT * FROM accounts WHERE id = :id AND deletedAt IS NULL") suspend fun getById(id: Long): AccountEntity?
    @Update suspend fun update(entity: AccountEntity)
    @Delete suspend fun delete(entity: AccountEntity)
    @Query("DELETE FROM accounts") suspend fun clear()
    @Query("SELECT COUNT(*) FROM transactions WHERE deletedAt IS NULL AND (accountId = :accountId OR destinationAccountId = :accountId)") suspend fun transactionCount(accountId: Long): Int
    @Query("SELECT COUNT(*) FROM recurring_transactions WHERE deletedAt IS NULL AND (accountId = :accountId OR destinationAccountId = :accountId)") suspend fun recurringCount(accountId: Long): Int
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE deletedAt IS NULL AND isIncomeCategory = 1 AND (name COLLATE NOCASE IN (:names) OR TRIM(externalKey) IN (:externalKeys)) ORDER BY isSystemFallback DESC, name ASC")
    suspend fun findIncomeCategories(names: List<String>, externalKeys: List<String>): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL AND isIncomeCategory = :isIncome AND id != :excludedId ORDER BY isSystemFallback DESC, name ASC")
    suspend fun getByDirectionExcluding(isIncome: Boolean, excludedId: Long): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY isSystemFallback DESC, name ASC")
    suspend fun getAll(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY isSystemFallback DESC, name ASC")
    fun observeAll(): Flow<List<CategoryEntity>>
    @Query("SELECT COUNT(*) FROM categories WHERE deletedAt IS NULL") suspend fun count(): Int
    @Insert suspend fun insert(entity: CategoryEntity): Long
    @Insert suspend fun insertAll(entities: List<CategoryEntity>)
    @Update suspend fun update(entity: CategoryEntity)
    @Delete suspend fun delete(entity: CategoryEntity)
    @Query("DELETE FROM categories") suspend fun clear()
    @Query("SELECT COUNT(*) FROM transactions WHERE deletedAt IS NULL AND categoryId = :categoryId") suspend fun transactionCount(categoryId: Long): Int
    @Query("SELECT COUNT(*) FROM budgets WHERE deletedAt IS NULL AND categoryId = :categoryId") suspend fun budgetCount(categoryId: Long): Int
    @Query("SELECT COUNT(*) FROM recurring_transactions WHERE deletedAt IS NULL AND categoryId = :categoryId") suspend fun recurringCount(categoryId: Long): Int
    @Query("SELECT * FROM categories WHERE id = :id AND deletedAt IS NULL") suspend fun getById(id: Long): CategoryEntity?
    @Query("SELECT * FROM categories WHERE name = :name AND deletedAt IS NULL LIMIT 1") suspend fun getByName(name: String): CategoryEntity?
    @Query("SELECT * FROM categories WHERE deletedAt IS NULL AND LOWER(TRIM(name)) = LOWER(TRIM(:name)) AND isIncomeCategory = :isIncomeCategory LIMIT 1")
    suspend fun findByNameAndType(name: String, isIncomeCategory: Boolean): CategoryEntity?
}

data class TransactionEpochDay(
    val id: Long,
    val dateEpochDay: Long,
)

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL AND type = 'TRANSFER' AND accountId = :sourceId AND destinationAccountId = :cardId AND amountPaise = :amountPaise AND dateEpochDay BETWEEN :startDay AND :endDay ORDER BY dateEpochDay DESC, id DESC")
    suspend fun findCardPaymentTransfers(sourceId: Long, cardId: Long, amountPaise: Long, startDay: Long, endDay: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL ORDER BY dateEpochDay DESC, id DESC")
    suspend fun getAll(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL ORDER BY dateEpochDay DESC, id DESC")
    fun observeAll(): Flow<List<TransactionEntity>>
    @Insert suspend fun insert(entity: TransactionEntity): Long
    @Insert suspend fun insertAll(entities: List<TransactionEntity>)
    @Update suspend fun update(entity: TransactionEntity)
    @Delete suspend fun delete(entity: TransactionEntity)
    @Query("DELETE FROM transactions") suspend fun clear()
    @Query("SELECT * FROM transactions WHERE id = :id AND deletedAt IS NULL") suspend fun getById(id: Long): TransactionEntity?
    @Query("SELECT * FROM transactions WHERE originalExpenseId = :originalExpenseId AND deletedAt IS NULL ORDER BY dateEpochDay DESC, id DESC")
    suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity>
    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL AND dateEpochDay BETWEEN :startEpochDay AND :endEpochDay ORDER BY dateEpochDay DESC, id DESC")
    fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL AND dateEpochDay BETWEEN :startEpochDay AND :endEpochDay ORDER BY dateEpochDay DESC, id DESC")
    suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity>
    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL ORDER BY dateEpochDay DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransactionEntity>>
    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL AND settlementGroupId = :groupId")
    suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity>
    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL AND (isShared = 1 OR splitDetails != '' OR sharedWith != '')")
    suspend fun getSharedTransactions(): List<TransactionEntity>
    @Query("SELECT id, dateEpochDay FROM transactions WHERE deletedAt IS NULL AND id IN (:ids)")
    suspend fun getEpochDaysByIds(ids: List<Long>): List<TransactionEpochDay>
    @Query(
        """
        UPDATE transactions
        SET recordAsIncome = :recordAsIncome,
            updatedAt = :nowMs,
            syncStatus = CASE WHEN syncStatus = 'PENDING_CREATE' THEN 'PENDING_CREATE' ELSE 'PENDING_UPDATE' END
        WHERE categoryId = :categoryId
          AND deletedAt IS NULL
          AND id NOT IN (SELECT settlementTransactionId FROM settlement_allocations WHERE deletedAt IS NULL)
          AND id NOT IN (SELECT linkedTransactionId FROM owed WHERE linkedTransactionId IS NOT NULL AND deletedAt IS NULL)
          AND (originalExpenseId IS NULL OR isLoanRepayment = 1)
        """
    )
    suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean, nowMs: Long)
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets WHERE deletedAt IS NULL ORDER BY monthKey DESC")
    fun observeAll(): Flow<List<BudgetEntity>>
    @Query("SELECT * FROM budgets WHERE deletedAt IS NULL ORDER BY monthKey DESC")
    suspend fun getAll(): List<BudgetEntity>
    @Query("SELECT * FROM budgets WHERE monthKey = :monthKey AND deletedAt IS NULL")
    suspend fun forMonth(monthKey: String): List<BudgetEntity>
    @Query("SELECT DISTINCT monthKey FROM budgets WHERE monthKey < :monthKey AND deletedAt IS NULL ORDER BY monthKey DESC LIMIT 1")
    suspend fun latestMonthBefore(monthKey: String): String?
    @Query("SELECT * FROM budgets WHERE categoryId = :categoryId AND monthKey = :monthKey AND deletedAt IS NULL LIMIT 1")
    suspend fun find(categoryId: Long, monthKey: String): BudgetEntity?
    @Insert suspend fun insert(entity: BudgetEntity): Long
    @Insert suspend fun insertAll(entities: List<BudgetEntity>)
    @Update suspend fun update(entity: BudgetEntity)
    @Delete suspend fun delete(entity: BudgetEntity)
    @Query("DELETE FROM budgets") suspend fun clear()
}

@Dao
interface LoanDao {
    @Query("SELECT * FROM loans WHERE deletedAt IS NULL ORDER BY nextDueEpochDay ASC")
    fun observeAll(): Flow<List<LoanEntity>>
    @Query("SELECT * FROM loans WHERE deletedAt IS NULL ORDER BY nextDueEpochDay ASC")
    suspend fun getAll(): List<LoanEntity>
    @Insert suspend fun insert(entity: LoanEntity): Long
    @Insert suspend fun insertAll(entities: List<LoanEntity>)
    @Update suspend fun update(entity: LoanEntity)
    @Delete suspend fun delete(entity: LoanEntity)
    @Query("DELETE FROM loans") suspend fun clear()
    @Query("SELECT * FROM loans WHERE id = :id AND deletedAt IS NULL") suspend fun getById(id: Long): LoanEntity?
}

@Dao
interface OwedDao {
    @Query("SELECT * FROM owed WHERE linkedTransactionId = :transactionId AND deletedAt IS NULL")
    suspend fun getAllByLinkedTransactionId(transactionId: Long): List<OwedEntity>

    @Query("SELECT * FROM owed WHERE deletedAt IS NULL ORDER BY personName ASC")
    fun observeAll(): Flow<List<OwedEntity>>
    @Insert suspend fun insert(entity: OwedEntity): Long
    @Insert suspend fun insertAll(entities: List<OwedEntity>)
    @Update suspend fun update(entity: OwedEntity)
    @Delete suspend fun delete(entity: OwedEntity)
    @Query("DELETE FROM owed") suspend fun clear()
    @Query("DELETE FROM owed WHERE sourceTransactionId = :transactionId") suspend fun deleteForTransaction(transactionId: Long)
    @Query("SELECT * FROM owed WHERE deletedAt IS NULL")
    suspend fun getAll(): List<OwedEntity>
    @Query("SELECT * FROM owed WHERE deletedAt IS NULL AND LOWER(REPLACE(personName, ' ', '')) = :compactName")
    suspend fun getByCompactPersonName(compactName: String): List<OwedEntity>
    @Query("SELECT * FROM owed WHERE id = :id AND deletedAt IS NULL") suspend fun getById(id: Long): OwedEntity?
    @Query("SELECT * FROM owed WHERE sourceTransactionId = :transactionId AND deletedAt IS NULL") suspend fun getBySourceTransactionId(transactionId: Long): List<OwedEntity>
    @Query("SELECT * FROM owed WHERE personName = :personName AND deletedAt IS NULL") suspend fun getByPerson(personName: String): List<OwedEntity>
    @Query("SELECT * FROM owed WHERE linkedTransactionId = :transactionId AND deletedAt IS NULL LIMIT 1") suspend fun getByLinkedTransactionId(transactionId: Long): OwedEntity?
    @Query("DELETE FROM owed WHERE linkedTransactionId = :transactionId") suspend fun deleteByLinkedTransactionId(transactionId: Long)
    @Query("SELECT linkedTransactionId FROM owed WHERE linkedTransactionId IS NOT NULL AND deletedAt IS NULL") suspend fun getAllLinkedTransactionIds(): List<Long>
}

@Dao
interface SettlementAllocationDao {
    @Query("SELECT * FROM settlement_allocations WHERE deletedAt IS NULL ORDER BY dateEpochDay DESC, id DESC")
    fun observeAll(): Flow<List<SettlementAllocationEntity>>
    @Query("SELECT * FROM settlement_allocations WHERE deletedAt IS NULL ORDER BY dateEpochDay DESC, id DESC")
    suspend fun getAll(): List<SettlementAllocationEntity>
    @Query("SELECT * FROM settlement_allocations WHERE settlementTransactionId = :transactionId AND deletedAt IS NULL ORDER BY id ASC")
    suspend fun getByTransactionId(transactionId: Long): List<SettlementAllocationEntity>
    @Query("SELECT * FROM settlement_allocations WHERE owedId = :owedId AND deletedAt IS NULL ORDER BY id ASC")
    suspend fun getByOwedId(owedId: Long): List<SettlementAllocationEntity>
    @Query("SELECT DISTINCT settlementTransactionId FROM settlement_allocations WHERE deletedAt IS NULL")
    suspend fun getAllLinkedTransactionIds(): List<Long>
    @Insert suspend fun insert(entity: SettlementAllocationEntity): Long
    @Insert suspend fun insertAll(entities: List<SettlementAllocationEntity>)
    @Update suspend fun update(entity: SettlementAllocationEntity)
    @Delete suspend fun delete(entity: SettlementAllocationEntity)
    @Query("DELETE FROM settlement_allocations WHERE settlementTransactionId = :transactionId")
    suspend fun deleteByTransactionId(transactionId: Long)
    @Query("DELETE FROM settlement_allocations WHERE owedId = :owedId")
    suspend fun deleteByOwedId(owedId: Long)
    @Query("DELETE FROM settlement_allocations")
    suspend fun clear()
}

@Dao
interface PersonDao {
    @Query("SELECT * FROM people WHERE deletedAt IS NULL ORDER BY isActive DESC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<PersonEntity>>
    @Query("SELECT * FROM people WHERE isActive = 1 AND deletedAt IS NULL ORDER BY name COLLATE NOCASE ASC")
    fun observeActive(): Flow<List<PersonEntity>>
    @Query("SELECT * FROM people WHERE normalizedName = :normalizedName AND deletedAt IS NULL LIMIT 1")
    suspend fun getByNormalizedName(normalizedName: String): PersonEntity?
    @Query("SELECT * FROM people WHERE id = :id AND deletedAt IS NULL")
    suspend fun getById(id: Long): PersonEntity?
    @Insert suspend fun insert(person: PersonEntity): Long
    @Update suspend fun update(person: PersonEntity)
    @Delete suspend fun delete(person: PersonEntity)
    @Query("DELETE FROM people") suspend fun clear()
}

@Dao
interface CardPaymentDao {
    @Query("SELECT * FROM card_payments WHERE deletedAt IS NULL AND cardAccountId = :cardId AND sourceAccountId = :sourceId AND amountPaise = :amountPaise AND dateEpochDay = :dateEpochDay")
    suspend fun findMatching(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long): List<CardPaymentEntity>

    @Query("SELECT * FROM card_payments WHERE deletedAt IS NULL ORDER BY dateEpochDay DESC, id DESC")
    suspend fun getAll(): List<CardPaymentEntity>

    @Query("SELECT * FROM card_payments WHERE deletedAt IS NULL ORDER BY dateEpochDay DESC, id DESC")
    fun observeAll(): Flow<List<CardPaymentEntity>>
    @Insert suspend fun insert(entity: CardPaymentEntity): Long
    @Insert suspend fun insertAll(entities: List<CardPaymentEntity>)
    @Update suspend fun update(entity: CardPaymentEntity)
    @Delete suspend fun delete(entity: CardPaymentEntity)
    @Query("SELECT * FROM card_payments WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun getById(id: Long): CardPaymentEntity?
    @Query("SELECT * FROM card_payments WHERE transactionId = :transactionId AND deletedAt IS NULL LIMIT 1")
    suspend fun getByTransactionId(transactionId: Long): CardPaymentEntity?
    @Query("DELETE FROM card_payments WHERE id = :id")
    suspend fun deleteById(id: Long): Int
    @Query("DELETE FROM card_payments WHERE transactionId = :transactionId")
    suspend fun deleteByTransactionId(transactionId: Long)
    @Query("DELETE FROM card_payments WHERE cardAccountId = :cardId AND sourceAccountId = :sourceId AND amountPaise = :amountPaise AND dateEpochDay = :dateEpochDay")
    suspend fun deleteMatching(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long)
    @Query("DELETE FROM card_payments") suspend fun clear()
}

@Dao
interface FixedDepositDao {
    @Query("SELECT * FROM fixed_deposits WHERE deletedAt IS NULL ORDER BY status ASC, maturityDateEpochDay ASC")
    suspend fun getAll(): List<FixedDepositEntity>

    @Query("SELECT * FROM fixed_deposits WHERE deletedAt IS NULL ORDER BY status ASC, maturityDateEpochDay ASC")
    fun observeAll(): Flow<List<FixedDepositEntity>>
    @Query("SELECT * FROM fixed_deposits WHERE id = :id AND deletedAt IS NULL") suspend fun getById(id: Long): FixedDepositEntity?
    @Query("SELECT * FROM fixed_deposits WHERE status = 'ACTIVE' AND maturityDateEpochDay <= :todayEpochDay AND deletedAt IS NULL")
    suspend fun getDueActiveDeposits(todayEpochDay: Long): List<FixedDepositEntity>
    @Query("SELECT COUNT(*) FROM fixed_deposits WHERE linkedAccountId = :accountId AND status = 'ACTIVE' AND deletedAt IS NULL")
    suspend fun activeCountForAccount(accountId: Long): Int
    @Insert suspend fun insert(entity: FixedDepositEntity): Long
    @Insert suspend fun insertAll(entities: List<FixedDepositEntity>)
    @Update suspend fun update(entity: FixedDepositEntity)
    @Delete suspend fun delete(entity: FixedDepositEntity)
    @Query("DELETE FROM fixed_deposits") suspend fun clear()
}

@Dao
interface RecurringTransactionDao {
    @Query("SELECT * FROM recurring_transactions WHERE deletedAt IS NULL ORDER BY isEnabled DESC, nextOccurrenceEpochDay ASC, id DESC")
    suspend fun getAll(): List<RecurringTransactionEntity>

    @Query("SELECT * FROM recurring_transactions WHERE deletedAt IS NULL ORDER BY isEnabled DESC, nextOccurrenceEpochDay ASC, id DESC")
    fun observeAll(): Flow<List<RecurringTransactionEntity>>

    @Query("SELECT * FROM recurring_transactions WHERE id = :id AND deletedAt IS NULL")
    suspend fun getById(id: Long): RecurringTransactionEntity?

    @Query("SELECT * FROM recurring_transactions WHERE isEnabled = 1 AND nextOccurrenceEpochDay <= :todayEpochDay AND deletedAt IS NULL ORDER BY nextOccurrenceEpochDay ASC, id ASC")
    suspend fun getDueSchedules(todayEpochDay: Long): List<RecurringTransactionEntity>

    @Query("SELECT COUNT(*) FROM recurring_transactions WHERE isEnabled = 1 AND deletedAt IS NULL")
    suspend fun activeCount(): Int

    @Query("SELECT * FROM recurring_transactions WHERE deletedAt IS NULL AND (isShared = 1 OR sharedWith != '')")
    suspend fun getSharedSchedules(): List<RecurringTransactionEntity>

    @Insert suspend fun insert(entity: RecurringTransactionEntity): Long
    @Insert suspend fun insertAll(entities: List<RecurringTransactionEntity>)
    @Update suspend fun update(entity: RecurringTransactionEntity)
    @Delete suspend fun delete(entity: RecurringTransactionEntity)
    @Query("DELETE FROM recurring_transactions") suspend fun clear()
}

@Dao
interface RecurringOccurrenceDao {
    @Query("SELECT COUNT(*) > 0 FROM recurring_occurrences WHERE scheduleId = :scheduleId AND occurrenceEpochDay = :occurrenceEpochDay AND deletedAt IS NULL")
    suspend fun hasOccurrence(scheduleId: Long, occurrenceEpochDay: Long): Boolean

    @Insert suspend fun insert(entity: RecurringOccurrenceEntity): Long
    @Insert suspend fun insertAll(entities: List<RecurringOccurrenceEntity>)
    @Update suspend fun update(entity: RecurringOccurrenceEntity)
    @Delete suspend fun delete(entity: RecurringOccurrenceEntity)
    @Query("SELECT * FROM recurring_occurrences WHERE scheduleId = :scheduleId AND deletedAt IS NULL ORDER BY occurrenceEpochDay ASC")
    suspend fun forSchedule(scheduleId: Long): List<RecurringOccurrenceEntity>
    @Query("SELECT * FROM recurring_occurrences WHERE deletedAt IS NULL")
    suspend fun getAll(): List<RecurringOccurrenceEntity>
    @Query("SELECT * FROM recurring_occurrences WHERE transactionId = :transactionId AND deletedAt IS NULL")
    suspend fun getByTransactionId(transactionId: Long): List<RecurringOccurrenceEntity>
    @Query("DELETE FROM recurring_occurrences WHERE transactionId = :transactionId")
    suspend fun deleteByTransactionId(transactionId: Long)
    @Query("DELETE FROM recurring_occurrences WHERE scheduleId = :scheduleId")
    suspend fun deleteForSchedule(scheduleId: Long)
    @Query("DELETE FROM recurring_occurrences")
    suspend fun clear()
}
