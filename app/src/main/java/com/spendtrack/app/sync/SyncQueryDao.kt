package com.spendtrack.app.sync

import androidx.room.Dao
import androidx.room.Query
import com.spendtrack.app.data.local.*
import kotlinx.coroutines.flow.Flow

data class IdSyncMapping(
    val id: Long,
    val syncId: String,
)

/**
 * Unfiltered sync queries (including soft-deleted tombstones) used by [com.spendtrack.app.sync.engine.SyncEngine]
 * and [com.spendtrack.app.sync.engine.SyncIdMapper]. App-facing DAOs filter `deletedAt IS NULL`.
 */
@Dao
interface SyncQueryDao {
    @Query(
        """
        SELECT
            (SELECT COUNT(*) FROM accounts WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM categories WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM transactions WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM budgets WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM loans WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM owed WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM settlement_allocations WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM people WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM card_payments WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM fixed_deposits WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM recurring_transactions WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM recurring_occurrences WHERE syncStatus != 'SYNCED') +
            (SELECT COUNT(*) FROM merchant_rules WHERE syncStatus != 'SYNCED')
        """
    )
    fun observePendingCount(): Flow<Int>

    // ID <-> syncId mapping queries
    @Query("SELECT id, syncId FROM accounts")
    suspend fun getAccountMappings(): List<IdSyncMapping>

    @Query("SELECT id, syncId FROM categories")
    suspend fun getCategoryMappings(): List<IdSyncMapping>

    @Query("SELECT id, syncId FROM transactions")
    suspend fun getTransactionMappings(): List<IdSyncMapping>

    @Query("SELECT id, syncId FROM loans")
    suspend fun getLoanMappings(): List<IdSyncMapping>

    @Query("SELECT id, syncId FROM owed")
    suspend fun getOwedMappings(): List<IdSyncMapping>

    @Query("SELECT id, syncId FROM recurring_transactions")
    suspend fun getRecurringTransactionMappings(): List<IdSyncMapping>

    // Dirty rows + syncId / natural-key lookups
    @Query("SELECT * FROM accounts WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE syncId = :syncId LIMIT 1")
    suspend fun getAccountBySyncId(syncId: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE deletedAt IS NULL ORDER BY id ASC")
    suspend fun getActiveAccounts(): List<AccountEntity>

    @Query("SELECT * FROM categories WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyCategories(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE syncId = :syncId LIMIT 1")
    suspend fun getCategoryBySyncId(syncId: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE externalKey = :externalKey ORDER BY (deletedAt IS NULL) DESC, id ASC LIMIT 1")
    suspend fun getCategoryByExternalKey(externalKey: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY id ASC")
    suspend fun getActiveCategories(): List<CategoryEntity>

    @Query("SELECT * FROM transactions WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyTransactions(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE syncId = :syncId LIMIT 1")
    suspend fun getTransactionBySyncId(syncId: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE externalHash = :externalHash ORDER BY (deletedAt IS NULL) DESC, id ASC LIMIT 1")
    suspend fun getTransactionByExternalHash(externalHash: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL AND externalHash IS NOT NULL ORDER BY id ASC")
    suspend fun getActiveTransactionsWithExternalHash(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL AND type != 'TRANSFER' AND categoryId > 0 ORDER BY id ASC")
    suspend fun getActiveNonTransferCategorizedTransactions(): List<TransactionEntity>

    @Query("SELECT * FROM budgets WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyBudgets(): List<BudgetEntity>

    @Query("SELECT * FROM budgets WHERE syncId = :syncId LIMIT 1")
    suspend fun getBudgetBySyncId(syncId: String): BudgetEntity?

    @Query("SELECT * FROM budgets WHERE categoryId = :categoryId AND monthKey = :monthKey ORDER BY (deletedAt IS NULL) DESC, id ASC LIMIT 1")
    suspend fun getBudgetByCategoryAndMonth(categoryId: Long, monthKey: String): BudgetEntity?

    @Query("SELECT * FROM budgets WHERE deletedAt IS NULL ORDER BY id ASC")
    suspend fun getActiveBudgets(): List<BudgetEntity>

    @Query("SELECT * FROM loans WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyLoans(): List<LoanEntity>

    @Query("SELECT * FROM loans WHERE syncId = :syncId LIMIT 1")
    suspend fun getLoanBySyncId(syncId: String): LoanEntity?

    @Query("SELECT * FROM owed WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyOwed(): List<OwedEntity>

    @Query("SELECT * FROM owed WHERE syncId = :syncId LIMIT 1")
    suspend fun getOwedBySyncId(syncId: String): OwedEntity?

    @Query("SELECT * FROM owed WHERE linkedTransactionId = :linkedTransactionId ORDER BY (deletedAt IS NULL) DESC, updatedAt DESC LIMIT 1")
    suspend fun getOwedByLinkedTransactionIncludingDeleted(linkedTransactionId: Long): OwedEntity?

    @Query("SELECT * FROM owed WHERE linkedTransactionId = :linkedTransactionId AND deletedAt IS NULL ORDER BY id ASC LIMIT 1")
    suspend fun getActiveOwedByLinkedTransaction(linkedTransactionId: Long): OwedEntity?

    @Query("SELECT * FROM owed WHERE sourceTransactionId = :sourceTransactionId AND deletedAt IS NULL")
    suspend fun getActiveOwedBySourceTransaction(sourceTransactionId: Long): List<OwedEntity>

    @Query("SELECT * FROM settlement_allocations WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtySettlementAllocations(): List<SettlementAllocationEntity>

    @Query("SELECT * FROM settlement_allocations WHERE syncId = :syncId LIMIT 1")
    suspend fun getSettlementAllocationBySyncId(syncId: String): SettlementAllocationEntity?

    @Query("SELECT * FROM settlement_allocations WHERE settlementTransactionId = :txId AND owedId = :owedId ORDER BY (deletedAt IS NULL) DESC, updatedAt DESC LIMIT 1")
    suspend fun getSettlementAllocationByTxAndOwed(txId: Long, owedId: Long): SettlementAllocationEntity?

    @Query("SELECT * FROM people WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyPeople(): List<PersonEntity>

    @Query("SELECT * FROM people WHERE syncId = :syncId LIMIT 1")
    suspend fun getPersonBySyncId(syncId: String): PersonEntity?

    @Query("SELECT * FROM people WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun getPersonByNormalizedNameIncludingDeleted(normalizedName: String): PersonEntity?

    @Query("SELECT * FROM card_payments WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyCardPayments(): List<CardPaymentEntity>

    @Query("SELECT * FROM card_payments WHERE syncId = :syncId LIMIT 1")
    suspend fun getCardPaymentBySyncId(syncId: String): CardPaymentEntity?

    @Query("SELECT * FROM fixed_deposits WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyFixedDeposits(): List<FixedDepositEntity>

    @Query("SELECT * FROM fixed_deposits WHERE syncId = :syncId LIMIT 1")
    suspend fun getFixedDepositBySyncId(syncId: String): FixedDepositEntity?

    @Query("SELECT * FROM recurring_transactions WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyRecurringTransactions(): List<RecurringTransactionEntity>

    @Query("SELECT * FROM recurring_transactions WHERE syncId = :syncId LIMIT 1")
    suspend fun getRecurringTransactionBySyncId(syncId: String): RecurringTransactionEntity?

    @Query("SELECT * FROM recurring_occurrences WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyRecurringOccurrences(): List<RecurringOccurrenceEntity>

    @Query("SELECT * FROM recurring_occurrences WHERE syncId = :syncId LIMIT 1")
    suspend fun getRecurringOccurrenceBySyncId(syncId: String): RecurringOccurrenceEntity?

    @Query("SELECT * FROM recurring_occurrences WHERE scheduleId = :scheduleId AND occurrenceEpochDay = :occurrenceEpochDay LIMIT 1")
    suspend fun getRecurringOccurrenceByScheduleAndDay(scheduleId: Long, occurrenceEpochDay: Long): RecurringOccurrenceEntity?

    @Query("SELECT * FROM recurring_occurrences WHERE deletedAt IS NULL ORDER BY id ASC")
    suspend fun getActiveRecurringOccurrences(): List<RecurringOccurrenceEntity>

    @Query("SELECT * FROM merchant_rules WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyMerchantRules(): List<MerchantRuleEntity>

    @Query("SELECT * FROM merchant_rules WHERE syncId = :syncId LIMIT 1")
    suspend fun getMerchantRuleBySyncId(syncId: String): MerchantRuleEntity?

    @Query("SELECT * FROM merchant_rules WHERE normalizedMerchant = :normalizedMerchant LIMIT 1")
    suspend fun getMerchantRuleIncludingDeleted(normalizedMerchant: String): MerchantRuleEntity?

    @Query("SELECT * FROM merchant_rules WHERE deletedAt IS NULL")
    suspend fun getActiveMerchantRules(): List<MerchantRuleEntity>
}
