package com.spendtrack.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.spendtrack.app.sync.SyncMetadataDao
import com.spendtrack.app.sync.SyncMetadataEntity
import com.spendtrack.app.sync.SyncQueryDao

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        BudgetEntity::class,
        LoanEntity::class,
        OwedEntity::class,
        CardPaymentEntity::class,
        FixedDepositEntity::class,
        RecurringTransactionEntity::class,
        RecurringOccurrenceEntity::class,
        ImportHistoryEntity::class,
        PersonEntity::class,
        PendingTransactionEntity::class,
        MerchantRuleEntity::class,
        MutedSenderRuleEntity::class,
        ListenerEventLogEntity::class,
        SettlementAllocationEntity::class,
        SyncMetadataEntity::class
    ],
    version = 29,
    exportSchema = true,
)
@TypeConverters(SpendTrackConverters::class)
abstract class SpendTrackDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun categories(): CategoryDao
    abstract fun transactions(): TransactionDao
    abstract fun budgets(): BudgetDao
    abstract fun loans(): LoanDao
    abstract fun owed(): OwedDao
    abstract fun settlementAllocations(): SettlementAllocationDao
    abstract fun cardPayments(): CardPaymentDao
    abstract fun fixedDeposits(): FixedDepositDao
    abstract fun recurringTransactions(): RecurringTransactionDao
    abstract fun recurringOccurrences(): RecurringOccurrenceDao
    abstract fun importHistory(): ImportHistoryDao
    abstract fun people(): PersonDao
    abstract fun pendingTransactions(): PendingTransactionDao
    abstract fun merchantRules(): MerchantRuleDao
    abstract fun mutedSenderRules(): MutedSenderRuleDao
    abstract fun listenerEventLogs(): ListenerEventLogDao
    abstract fun syncMetadata(): SyncMetadataDao
    abstract fun syncQueries(): SyncQueryDao
}
