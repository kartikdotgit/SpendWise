package com.spendtrack.app.sync

import androidx.room.Dao
import androidx.room.Query
import com.spendtrack.app.data.local.*

/**
 * Unfiltered sync queries (including soft-deleted tombstones) used by the future SyncEngine.
 * App-facing DAOs filter `deletedAt IS NULL`.
 */
@Dao
interface SyncQueryDao {
    @Query("SELECT * FROM accounts WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE syncId = :syncId LIMIT 1")
    suspend fun getAccountBySyncId(syncId: String): AccountEntity?

    @Query("SELECT * FROM categories WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyCategories(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE syncId = :syncId LIMIT 1")
    suspend fun getCategoryBySyncId(syncId: String): CategoryEntity?

    @Query("SELECT * FROM transactions WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyTransactions(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE syncId = :syncId LIMIT 1")
    suspend fun getTransactionBySyncId(syncId: String): TransactionEntity?

    @Query("SELECT * FROM budgets WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyBudgets(): List<BudgetEntity>

    @Query("SELECT * FROM budgets WHERE syncId = :syncId LIMIT 1")
    suspend fun getBudgetBySyncId(syncId: String): BudgetEntity?

    @Query("SELECT * FROM loans WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyLoans(): List<LoanEntity>

    @Query("SELECT * FROM loans WHERE syncId = :syncId LIMIT 1")
    suspend fun getLoanBySyncId(syncId: String): LoanEntity?

    @Query("SELECT * FROM owed WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyOwed(): List<OwedEntity>

    @Query("SELECT * FROM owed WHERE syncId = :syncId LIMIT 1")
    suspend fun getOwedBySyncId(syncId: String): OwedEntity?

    @Query("SELECT * FROM settlement_allocations WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtySettlementAllocations(): List<SettlementAllocationEntity>

    @Query("SELECT * FROM settlement_allocations WHERE syncId = :syncId LIMIT 1")
    suspend fun getSettlementAllocationBySyncId(syncId: String): SettlementAllocationEntity?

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

    @Query("SELECT * FROM merchant_rules WHERE syncStatus != 'SYNCED'")
    suspend fun getDirtyMerchantRules(): List<MerchantRuleEntity>

    @Query("SELECT * FROM merchant_rules WHERE syncId = :syncId LIMIT 1")
    suspend fun getMerchantRuleBySyncId(syncId: String): MerchantRuleEntity?

    @Query("SELECT * FROM merchant_rules WHERE normalizedMerchant = :normalizedMerchant LIMIT 1")
    suspend fun getMerchantRuleIncludingDeleted(normalizedMerchant: String): MerchantRuleEntity?
}
