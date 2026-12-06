package com.spendtrack.app.sync

/**
 * Isolation boundary for optional cloud sync.
 * All future Supabase / WorkManager sync behavior lives behind this interface inside `com.spendtrack.app.sync`.
 */
interface SyncCoordinator {
    fun onLocalMutation(table: String)
    fun requestImmediateSync()
    fun isEnabled(): Boolean
}

object NoOpSyncCoordinator : SyncCoordinator {
    override fun onLocalMutation(table: String) = Unit
    override fun requestImmediateSync() = Unit
    override fun isEnabled(): Boolean = false
}

/**
 * Process-wide active [SyncCoordinator] holder. Defaults to [NoOpSyncCoordinator] while cloud sync
 * is disabled or unconfigured.
 */
object SyncCoordinatorProvider {
    @Volatile
    private var current: SyncCoordinator = NoOpSyncCoordinator

    // TODO(Milestone 4): Enforce topological push ordering for self-referential AccountEntity.parentAccountId
    //  (push parent accounts before child Slice Atom accounts so foreign-key lookups succeed remotely).

    fun get(): SyncCoordinator = current

    fun set(coordinator: SyncCoordinator) {
        current = coordinator
    }

    fun reset() {
        current = NoOpSyncCoordinator
    }
}

object SyncTables {
    const val ACCOUNTS = "accounts"
    const val CATEGORIES = "categories"
    const val TRANSACTIONS = "transactions"
    const val BUDGETS = "budgets"
    const val LOANS = "loans"
    const val OWED = "owed"
    const val SETTLEMENT_ALLOCATIONS = "settlement_allocations"
    const val PEOPLE = "people"
    const val CARD_PAYMENTS = "card_payments"
    const val FIXED_DEPOSITS = "fixed_deposits"
    const val RECURRING_TRANSACTIONS = "recurring_transactions"
    const val RECURRING_OCCURRENCES = "recurring_occurrences"
    const val MERCHANT_RULES = "merchant_rules"
}
