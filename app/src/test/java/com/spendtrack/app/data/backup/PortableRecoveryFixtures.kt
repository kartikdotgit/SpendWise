package com.spendtrack.app.data.backup

import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.sync.SyncMetadataEntity
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

internal object PortableRecoveryFixtures {
    val date: LocalDate = LocalDate.of(2026, 11, 5)
    val day = date.toEpochDay()
    const val bank = 11L
    const val reserve = 12L
    const val category = 21L
    const val transaction = 31L
    const val schedule = 51L
    const val occurrence = 61L
    const val draft = 71L

    fun identity(id: Long) = UUID(0L, id).toString()

    fun read(name: String): String =
        checkNotNull(javaClass.getResource("/recovery/v1/$name.json")).readText()

    fun pending(merchant: String) = PendingTransactionEntity(
        id = draft, rawTitle = merchant, rawText = "Synthetic notification",
        sourcePackage = "test.synthetic", postedAt = 1_790_000_000_000L,
        createdAt = 1_790_000_000_001L, amountPaise = 501L, merchantName = merchant,
        matchedAccountId = bank, suggestedCategoryId = category, notificationKey = "draft-$merchant",
    )

    suspend fun populated(
        db: FakeSpendTrackDatabase = FakeSpendTrackDatabase(),
        transfer: Boolean = false,
    ): FakeSpendTrackDatabase {
        val type = if (transfer) TransactionType.TRANSFER else TransactionType.EXPENSE
        val categoryId = if (transfer) 0L else category
        val destination = reserve.takeIf { transfer }
        db.accounts().insert(AccountEntity(bank, "Fixture wallet", balancePaise = 19_499, syncId = identity(bank)))
        db.accounts().insert(AccountEntity(reserve, "Fixture reserve", balancePaise = 501, syncId = identity(reserve)))
        db.categories().insert(CategoryEntity(category, "Fixture category", syncId = identity(category)))
        db.transactions().insert(TestFixtures.tx(
            id = transaction, dateEpochDay = day, description = "Fixture posting", accountId = bank,
            categoryId = categoryId, amountPaise = 501, type = type, destinationAccountId = destination,
            externalHash = "fixture-posting",
        ).copy(syncId = identity(transaction)))
        db.people().insert(PersonEntity(41, "Fixture Peer", "fixture peer", syncId = identity(41)))
        if (!transfer) {
            db.owed().insert(OwedEntity(
                id = 42, personName = "Fixture Peer", direction = OwedDirection.OWED_TO_ME,
                amountPaise = 300, originalAmountPaise = 300, sourceTransactionId = transaction,
                dateEpochDay = day, syncId = identity(42),
            ))
        }
        db.budgets().insert(BudgetEntity(43, category, "2026-11", 9_000, syncId = identity(43)))
        db.recurringTransactions().insert(RecurringTransactionEntity(
            id = schedule, description = "Fixture schedule", amountPaise = 501, accountId = bank,
            categoryId = categoryId, type = type, destinationAccountId = destination,
            startDateEpochDay = day, nextOccurrenceEpochDay = date.plusMonths(1).toEpochDay(),
            syncId = identity(schedule),
        ))
        db.recurringOccurrences().insert(RecurringOccurrenceEntity(
            occurrence, schedule, day, transaction, syncId = identity(occurrence),
        ))
        db.pendingTransactions().insert(pending("Recovered"))
        return db
    }

    suspend fun current() = JSONObject(BackupRepository(populated()).export())

    /** Reproduce the independent review's volume without quadratic fake DAO publication. */
    fun bulkExpenses(db: FakeSpendTrackDatabase, count: Int) {
        db.transactionsList.clear()
        db.transactionsList.addAll((1L..count.toLong()).map { id ->
            TestFixtures.tx(
                id = id, dateEpochDay = day - (id % 2000), description = "Cafe", amountPaise = 501,
                accountId = bank, categoryId = category,
            ).copy(syncId = identity(id))
        })
        db.recurringTransactionsList.clear()
        db.recurringOccurrencesList.clear()
        db.owedList.clear()
        db.notifyAllFlows()
    }

    suspend fun FakeSpendTrackDatabase.seedRestoreCursor() {
        syncMetadata().upsert(SyncMetadataEntity(tableName = "accounts", lastServerUpdatedAt = 9_000L))
    }
}
