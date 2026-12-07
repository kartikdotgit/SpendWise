package com.spendtrack.app.sync

import com.spendtrack.app.data.local.*
import kotlinx.coroutines.flow.first
import java.util.Locale

/**
 * Shared contract for the 13 synced Room entities.
 * Local `Long` primary/foreign keys remain intact; sync uses [syncId] (UUIDv7).
 */
interface SyncableEntity {
    val syncId: String
    val syncStatus: SyncStatus
    val updatedAt: Long
    val serverUpdatedAt: Long?
    val deletedAt: Long?
}

/**
 * Normalizes blank/whitespace-only optional sync keys (`externalKey`, `externalHash`, etc.) to `null`
 * so SQLite and Supabase partial unique indexes never store or index empty strings `""`.
 */
fun String?.nullIfBlank(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

/**
 * Deterministic `externalKey` mappings for seeded default and system categories so
 * multi-device seeding never produces duplicate categories remotely.
 */
object DefaultCategoryKeys {
    private val expenseKeys = mapOf(
        "food" to "default_expense_food",
        "transport" to "default_expense_transport",
        "shopping" to "default_expense_shopping",
        "bills" to "default_expense_bills",
        "other" to "default_expense_other",
        "net settlement round-off" to "system_roundoff_expense",
    )

    private val incomeKeys = mapOf(
        "salary" to "default_income_salary",
        "freelance income" to "default_income_freelance",
        "interest" to "default_income_interest",
        "refunds" to "default_income_refunds",
        "other income" to "default_income_other",
        "other" to "default_income_other_fallback",
        "fd interest" to "system_income_fd_interest",
        "net settlement round-off" to "system_roundoff_income",
    )

    fun externalKeyFor(name: String, isIncomeCategory: Boolean): String? {
        val normalized = name.trim().lowercase(Locale.ROOT)
        return if (isIncomeCategory) incomeKeys[normalized] else expenseKeys[normalized]
    }

    /**
     * Returns an `externalKey` only for canonical default/system categories (for example requiring
     * `isSystemCategory` for `"Net Settlement Round-off"` and excluding unrelated custom entries).
     */
    fun canonicalKeyFor(
        name: String,
        isIncomeCategory: Boolean,
        isSystemFallback: Boolean,
        isSystemCategory: Boolean,
    ): String? {
        val normalized = name.trim().lowercase(Locale.ROOT)
        if (normalized == "net settlement round-off" && !isSystemCategory) return null
        if (normalized == "other" && !isIncomeCategory && !isSystemFallback && !isSystemCategory) {
            return null
        }
        return externalKeyFor(name, isIncomeCategory)
    }
}

/**
 * Executes smart delete:
 * - Never-synced rows (`serverUpdatedAt == null`) are hard-deleted immediately.
 * - Previously-synced rows (`serverUpdatedAt != null`) are soft-deleted as `PENDING_DELETE`
 *   so the cloud tombstone propagates before local cleanup.
 */
suspend inline fun <T : SyncableEntity> smartDeleteEntity(
    table: String,
    entity: T,
    nowEpochMs: Long = System.currentTimeMillis(),
    crossinline hardDelete: suspend (T) -> Unit,
    crossinline softDeleteUpdate: suspend (T) -> Unit,
    crossinline withDeletedStamp: (T, Long, SyncStatus) -> T,
) {
    if (entity.serverUpdatedAt == null) {
        hardDelete(entity)
    } else {
        softDeleteUpdate(withDeletedStamp(entity, nowEpochMs, SyncStatus.PENDING_DELETE))
    }
    SyncCoordinatorProvider.get().onLocalMutation(table)
}

/**
 * Stamps `updatedAt` and transitions `SYNCED -> PENDING_UPDATE` (keeping `PENDING_CREATE`
 * intact) before persisting an update, then notifies [SyncCoordinatorProvider].
 */
suspend inline fun <T : SyncableEntity> stampAndUpdateEntity(
    table: String,
    entity: T,
    nowEpochMs: Long = System.currentTimeMillis(),
    crossinline updateOp: suspend (T) -> Unit,
    crossinline withUpdatedStamp: (T, Long, SyncStatus) -> T,
): T {
    val stamped = withUpdatedStamp(entity, nowEpochMs, entity.syncStatus.nextOnLocalUpdate())
    updateOp(stamped)
    SyncCoordinatorProvider.get().onLocalMutation(table)
    return stamped
}

fun notifySyncMutation(table: String) {
    SyncCoordinatorProvider.get().onLocalMutation(table)
}

/**
 * Resolves an active income category matching [name] (or [fallbackNames] in order),
 * creating [name] as an income category if none exists.
 */
suspend fun SpendTrackDatabase.ensureIncomeCategory(
    name: String,
    fallbackNames: List<String> = emptyList(),
    existingCategories: List<CategoryEntity>? = null,
): CategoryEntity {
    val all = existingCategories ?: categories().observeAll().first()
    val candidates = listOf(name) + fallbackNames
    for (candidate in candidates) {
        all.firstOrNull { it.isIncomeCategory && it.name.equals(candidate, ignoreCase = true) }?.let { return it }
    }
    val newCat = CategoryEntity(
        name = name,
        isIncomeCategory = true,
        externalKey = DefaultCategoryKeys.externalKeyFor(name, isIncomeCategory = true),
    )
    val id = categories().insert(newCat)
    notifySyncMutation(SyncTables.CATEGORIES)
    return newCat.copy(id = id)
}

suspend fun SpendTrackDatabase.updateSyncedAccount(entity: AccountEntity, now: Long = System.currentTimeMillis()) =
    stampAndUpdateEntity(
        table = SyncTables.ACCOUNTS,
        entity = entity,
        nowEpochMs = now,
        updateOp = { accounts().update(it) },
        withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.smartDeleteAccount(entity: AccountEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.ACCOUNTS,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { accounts().delete(it) },
        softDeleteUpdate = { accounts().update(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.updateSyncedCategory(entity: CategoryEntity, now: Long = System.currentTimeMillis()) =
    stampAndUpdateEntity(
        table = SyncTables.CATEGORIES,
        entity = entity,
        nowEpochMs = now,
        updateOp = { categories().update(it) },
        withUpdatedStamp = { e, ts, status ->
            e.copy(
                externalKey = e.externalKey.nullIfBlank(),
                updatedAt = ts,
                syncStatus = status,
            )
        },
    )

suspend fun SpendTrackDatabase.smartDeleteCategory(entity: CategoryEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.CATEGORIES,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { categories().delete(it) },
        softDeleteUpdate = { categories().update(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.updateSyncedTransaction(entity: TransactionEntity, now: Long = System.currentTimeMillis()) =
    stampAndUpdateEntity(
        table = SyncTables.TRANSACTIONS,
        entity = entity,
        nowEpochMs = now,
        updateOp = { transactions().update(it) },
        withUpdatedStamp = { e, ts, status ->
            e.copy(
                externalHash = e.externalHash.nullIfBlank(),
                settlementGroupId = e.settlementGroupId.nullIfBlank(),
                updatedAt = ts,
                syncStatus = status,
            )
        },
    )

suspend fun SpendTrackDatabase.smartDeleteTransaction(entity: TransactionEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.TRANSACTIONS,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { transactions().delete(it) },
        softDeleteUpdate = { transactions().update(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.updateSyncedBudget(entity: BudgetEntity, now: Long = System.currentTimeMillis()) =
    stampAndUpdateEntity(
        table = SyncTables.BUDGETS,
        entity = entity,
        nowEpochMs = now,
        updateOp = { budgets().update(it) },
        withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.smartDeleteBudget(entity: BudgetEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.BUDGETS,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { budgets().delete(it) },
        softDeleteUpdate = { budgets().update(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.updateSyncedLoan(entity: LoanEntity, now: Long = System.currentTimeMillis()) =
    stampAndUpdateEntity(
        table = SyncTables.LOANS,
        entity = entity,
        nowEpochMs = now,
        updateOp = { loans().update(it) },
        withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.smartDeleteLoan(entity: LoanEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.LOANS,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { loans().delete(it) },
        softDeleteUpdate = { loans().update(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.updateSyncedOwed(entity: OwedEntity, now: Long = System.currentTimeMillis()) =
    stampAndUpdateEntity(
        table = SyncTables.OWED,
        entity = entity,
        nowEpochMs = now,
        updateOp = { owed().update(it) },
        withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.smartDeleteOwed(entity: OwedEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.OWED,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { owed().delete(it) },
        softDeleteUpdate = { owed().update(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.smartDeleteOwedBySourceTransaction(transactionId: Long, now: Long = System.currentTimeMillis()) {
    owed().getBySourceTransactionId(transactionId).forEach { smartDeleteOwed(it, now) }
}

suspend fun SpendTrackDatabase.smartDeleteOwedByLinkedTransaction(transactionId: Long, now: Long = System.currentTimeMillis()) {
    owed().getByLinkedTransactionId(transactionId)?.let { smartDeleteOwed(it, now) }
}

suspend fun SpendTrackDatabase.smartDeleteSettlementAllocation(
    entity: SettlementAllocationEntity,
    now: Long = System.currentTimeMillis(),
) = smartDeleteEntity(
    table = SyncTables.SETTLEMENT_ALLOCATIONS,
    entity = entity,
    nowEpochMs = now,
    hardDelete = { settlementAllocations().delete(it) },
    softDeleteUpdate = { settlementAllocations().update(it) },
    withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
)

suspend fun SpendTrackDatabase.smartDeleteSettlementAllocationsByTransaction(
    transactionId: Long,
    now: Long = System.currentTimeMillis(),
) {
    settlementAllocations().getByTransactionId(transactionId).forEach { smartDeleteSettlementAllocation(it, now) }
}

suspend fun SpendTrackDatabase.smartDeleteSettlementAllocationsByOwed(
    owedId: Long,
    now: Long = System.currentTimeMillis(),
) {
    settlementAllocations().getByOwedId(owedId).forEach { smartDeleteSettlementAllocation(it, now) }
}

suspend fun SpendTrackDatabase.updateSyncedPerson(entity: PersonEntity, now: Long = System.currentTimeMillis()) =
    stampAndUpdateEntity(
        table = SyncTables.PEOPLE,
        entity = entity,
        nowEpochMs = now,
        updateOp = { people().update(it) },
        withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.smartDeletePerson(entity: PersonEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.PEOPLE,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { people().delete(it) },
        softDeleteUpdate = { people().update(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.updateSyncedCardPayment(entity: CardPaymentEntity, now: Long = System.currentTimeMillis()) =
    stampAndUpdateEntity(
        table = SyncTables.CARD_PAYMENTS,
        entity = entity,
        nowEpochMs = now,
        updateOp = { cardPayments().update(it) },
        withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.smartDeleteCardPayment(entity: CardPaymentEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.CARD_PAYMENTS,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { cardPayments().delete(it) },
        softDeleteUpdate = { cardPayments().update(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.smartDeleteCardPaymentById(id: Long, now: Long = System.currentTimeMillis()): Boolean {
    val existing = cardPayments().getById(id) ?: return false
    smartDeleteCardPayment(existing, now)
    return true
}

suspend fun SpendTrackDatabase.smartDeleteCardPaymentsByTransaction(transactionId: Long, now: Long = System.currentTimeMillis()) {
    cardPayments().getByTransactionId(transactionId)?.let { smartDeleteCardPayment(it, now) }
}

suspend fun SpendTrackDatabase.smartDeleteCardPaymentsMatching(
    cardId: Long,
    sourceId: Long,
    amountPaise: Long,
    dateEpochDay: Long,
    now: Long = System.currentTimeMillis(),
) {
    cardPayments().observeAll().first()
        .filter {
            it.cardAccountId == cardId &&
                it.sourceAccountId == sourceId &&
                it.amountPaise == amountPaise &&
                it.dateEpochDay == dateEpochDay
        }
        .forEach { smartDeleteCardPayment(it, now) }
}

suspend fun SpendTrackDatabase.updateSyncedFixedDeposit(entity: FixedDepositEntity, now: Long = System.currentTimeMillis()) =
    stampAndUpdateEntity(
        table = SyncTables.FIXED_DEPOSITS,
        entity = entity,
        nowEpochMs = now,
        updateOp = { fixedDeposits().update(it) },
        withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.smartDeleteFixedDeposit(entity: FixedDepositEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.FIXED_DEPOSITS,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { fixedDeposits().delete(it) },
        softDeleteUpdate = { fixedDeposits().update(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.updateSyncedRecurringTransaction(
    entity: RecurringTransactionEntity,
    now: Long = System.currentTimeMillis(),
) = stampAndUpdateEntity(
    table = SyncTables.RECURRING_TRANSACTIONS,
    entity = entity,
    nowEpochMs = now,
    updateOp = { recurringTransactions().update(it) },
    withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
)

suspend fun SpendTrackDatabase.smartDeleteRecurringTransaction(
    entity: RecurringTransactionEntity,
    now: Long = System.currentTimeMillis(),
) = smartDeleteEntity(
    table = SyncTables.RECURRING_TRANSACTIONS,
    entity = entity,
    nowEpochMs = now,
    hardDelete = { recurringTransactions().delete(it) },
    softDeleteUpdate = { recurringTransactions().update(it) },
    withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
)

suspend fun SpendTrackDatabase.smartDeleteRecurringOccurrence(
    entity: RecurringOccurrenceEntity,
    now: Long = System.currentTimeMillis(),
) = smartDeleteEntity(
    table = SyncTables.RECURRING_OCCURRENCES,
    entity = entity,
    nowEpochMs = now,
    hardDelete = { recurringOccurrences().delete(it) },
    softDeleteUpdate = { recurringOccurrences().update(it) },
    withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
)

suspend fun SpendTrackDatabase.smartDeleteRecurringOccurrencesByTransaction(
    transactionId: Long,
    now: Long = System.currentTimeMillis(),
) {
    recurringOccurrences().getByTransactionId(transactionId).forEach { smartDeleteRecurringOccurrence(it, now) }
}

suspend fun SpendTrackDatabase.smartDeleteRecurringOccurrencesForSchedule(
    scheduleId: Long,
    now: Long = System.currentTimeMillis(),
) {
    recurringOccurrences().forSchedule(scheduleId).forEach { smartDeleteRecurringOccurrence(it, now) }
}

suspend fun SpendTrackDatabase.smartDeleteMerchantRule(entity: MerchantRuleEntity, now: Long = System.currentTimeMillis()) =
    smartDeleteEntity(
        table = SyncTables.MERCHANT_RULES,
        entity = entity,
        nowEpochMs = now,
        hardDelete = { merchantRules().delete(it) },
        softDeleteUpdate = { merchantRules().upsert(it) },
        withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
    )

suspend fun SpendTrackDatabase.upsertSyncedMerchantRule(
    normalizedMerchant: String,
    categoryId: Long,
    defaultType: TransactionType,
    now: Long = System.currentTimeMillis(),
) {
    val active = merchantRules().getByMerchant(normalizedMerchant)
    val existingAny = active ?: runCatching { syncQueries().getMerchantRuleIncludingDeleted(normalizedMerchant) }.getOrNull()
    val nextRule = if (existingAny != null) {
        existingAny.copy(
            categoryId = categoryId,
            defaultType = defaultType,
            matchCount = if (existingAny.deletedAt == null) existingAny.matchCount + 1 else 1,
            lastUpdatedAt = now,
            updatedAt = now,
            deletedAt = null,
            syncStatus = existingAny.syncStatus.nextOnLocalUpdate(),
        )
    } else {
        MerchantRuleEntity(
            normalizedMerchant = normalizedMerchant,
            categoryId = categoryId,
            defaultType = defaultType,
            matchCount = 1,
            lastUpdatedAt = now,
            updatedAt = now,
        )
    }
    merchantRules().upsert(nextRule)
    notifySyncMutation(SyncTables.MERCHANT_RULES)
}
