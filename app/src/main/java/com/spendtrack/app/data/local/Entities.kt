package com.spendtrack.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.PrimaryKey
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.SyncableEntity
import com.spendtrack.app.sync.UuidV7

/** Money is stored in minor units (paise) to avoid floating-point accounting errors. */
@Entity(
    tableName = "accounts",
    indices = [
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val bank: String = "",
    val maskedNumber: String = "",
    val balancePaise: Long = 0,
    val isCreditCard: Boolean = false,
    val creditLimitPaise: Long? = null,
    val statementCycleDay: Int? = null,
    val dueDay: Int? = null,
    val minimumBalancePaise: Long = 0,
    val interestRateBps: Int = 0,
    val interestCalculationMethod: String = "DAILY",
    val interestCreditFrequency: String = "QUARTERLY",
    val lastInterestPostingEpochDay: Long? = null,
    val interestRateSchedule: String = "",
    val isSliceAtom: Boolean = false,
    val parentAccountId: Long? = null,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

@Entity(
    tableName = "categories",
    indices = [
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isIncomeCategory: Boolean = false,
    val isSystemFallback: Boolean = false,
    val isSystemCategory: Boolean = false,
    val colorHex: String? = null,
    val iconName: String? = null,
    val isDisabled: Boolean = false,
    val recordAsIncome: Boolean = true,
    val externalKey: String? = null,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["dateEpochDay"]),
        Index(value = ["accountId"]),
        Index(value = ["destinationAccountId"]),
        Index(value = ["categoryId"]),
        Index(value = ["type"]),
        Index(value = ["originalExpenseId"]),
        Index(value = ["settlementGroupId"]),
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
        Index(value = ["externalHash"])
    ]
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateEpochDay: Long,
    val description: String,
    val amountPaise: Long,
    val categoryId: Long,
    val accountId: Long,
    val type: TransactionType = TransactionType.EXPENSE,
    val isShared: Boolean = false,
    val mySharePaise: Long? = null,
    val sharedWith: String = "",
    val destinationAccountId: Long? = null,
    @ColumnInfo(name = "isExcludedFromReports")
    val isExcludedFromCalculations: Boolean = false,
    val originalExpenseId: Long? = null,
    val isLoanRepayment: Boolean = false,
    val splitDetails: String = "",
    @ColumnInfo(name = "recordAsIncome")
    val recordAsIncome: Boolean = true,
    val keepInAccountBalance: Boolean = false,
    val isStatementVerified: Boolean = false,
    val settlementGroupId: String? = null,
    val isSettlementRoundoff: Boolean = false,
    val affectsWalletBalance: Boolean = true,
    val originalPendingPaise: Long? = null,
    val actualSettledPaise: Long? = null,
    val externalHash: String? = null,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity {
    val isExcludedFromReports: Boolean
        get() = isExcludedFromCalculations
}

enum class TransactionType { EXPENSE, INCOME, TRANSFER }

/** Null allocation evidence means no active allocation. It is distinct from an explicit negative. */
internal enum class WalletEffect {
    CASH, NON_CASH, AMBIGUOUS;

    fun requireKnown(): Boolean {
        check(this != AMBIGUOUS) {
            "Cannot verify whether this settlement affected the wallet. Review the original payment and its links before changing it."
        }
        return this == CASH
    }
}

private fun WalletEffect?.including(row: SettlementAllocationEntity): WalletEffect {
    val effect = if (row.affectedAccountBalance) WalletEffect.CASH else WalletEffect.NON_CASH
    return if (this == null || this == effect) effect else WalletEffect.AMBIGUOUS
}

/** For the active rows returned by getByTransactionId. */
internal fun List<SettlementAllocationEntity>.allocationEffect(): WalletEffect? {
    var effect: WalletEffect? = null
    for (row in this) {
        if (row.deletedAt == null) effect = effect.including(row)
    }
    return effect
}

internal fun List<SettlementAllocationEntity>.allocationEffectsByTransaction(): Map<Long, WalletEffect> {
    val effects = HashMap<Long, WalletEffect>()
    for (row in this) {
        if (row.deletedAt != null) continue
        val id = row.settlementTransactionId
        effects[id] = effects[id].including(row)
    }
    return effects
}

internal fun TransactionEntity.walletEffect(
    allocation: WalletEffect?,
    legacyLinked: Boolean = false,
): WalletEffect = when {
    allocation == WalletEffect.AMBIGUOUS -> WalletEffect.AMBIGUOUS
    !affectsWalletBalance || isSettlementRoundoff ->
        if (allocation == WalletEffect.CASH || keepInAccountBalance) WalletEffect.AMBIGUOUS else WalletEffect.NON_CASH
    allocation == WalletEffect.NON_CASH && keepInAccountBalance -> WalletEffect.AMBIGUOUS
    allocation != null -> allocation
    isExcludedFromCalculations && !isLoanRepayment && !keepInAccountBalance &&
        (originalExpenseId != null || legacyLinked) -> WalletEffect.AMBIGUOUS
    affectsAccountBalance(this) -> WalletEffect.CASH
    else -> WalletEffect.NON_CASH
}

/**
 * Legacy predicate for callers with positive IDs only. When allocations or a linked obligation
 * are available use [walletEffect] to distinguish negative evidence and unresolved legacy links.
 * Non-cash settlement round-offs (`!affectsWalletBalance || isSettlementRoundoff`) never modify wallet balances.
 * Otherwise includes non-excluded entries, loan repayments, kept-balance settlements ([TransactionEntity.keepInAccountBalance]),
 * FIFO settlement links whose ID appears in [settlementTxIds], and shared-expense recoveries (`originalExpenseId != null`).
 */
fun affectsAccountBalance(
    tx: TransactionEntity,
    settlementTxIds: Set<Long> = emptySet(),
): Boolean =
    tx.affectsWalletBalance &&
        !tx.isSettlementRoundoff &&
        (
            !tx.isExcludedFromCalculations ||
                tx.isLoanRepayment ||
                tx.keepInAccountBalance ||
                tx.id in settlementTxIds ||
                (tx.originalExpenseId != null && !tx.isLoanRepayment)
            )

@Entity(
    tableName = "budgets",
    indices = [
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val monthKey: String,
    val limitPaise: Long,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

@Entity(
    tableName = "loans",
    indices = [
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class LoanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val originalPrincipalPaise: Long,
    val currentOutstandingPaise: Long,
    val interestRateBps: Int,
    val emiPaise: Long,
    val nextDueEpochDay: Long,
    val remainingTenureMonths: Int,
    val principalPaidPaise: Long,
    val interestPaidPaise: Long,
    val includeInNetWorth: Boolean = true,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

@Entity(
    tableName = "owed",
    indices = [
        Index(value = ["linkedTransactionId"], unique = false),
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class OwedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personName: String,
    val amountPaise: Long,
    val direction: OwedDirection,
    val note: String = "",
    val sourceTransactionId: Long? = null,
    val originalAmountPaise: Long = 0L,
    val repaidAmountPaise: Long = 0L,
    val linkedTransactionId: Long? = null,
    val isSettlement: Boolean = false,
    val dateEpochDay: Long? = null,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

enum class OwedDirection { OWED_TO_ME, I_OWE }

@Entity(
    tableName = "settlement_allocations",
    indices = [
        Index(value = ["settlementTransactionId"]),
        Index(value = ["owedId"]),
        Index(value = ["settlementTransactionId", "owedId"], unique = false),
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class SettlementAllocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val settlementTransactionId: Long,
    val owedId: Long,
    val appliedPaise: Long,
    val personName: String,
    val direction: OwedDirection,
    val dateEpochDay: Long,
    val affectedAccountBalance: Boolean = true,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

@Entity(
    tableName = "people",
    indices = [
        Index(value = ["normalizedName"], unique = false),
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class PersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val normalizedName: String,
    val isActive: Boolean = true,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

/** A transfer, intentionally separate from transactions so it never becomes spending or income. */
@Entity(
    tableName = "card_payments",
    indices = [
        Index(value = ["transactionId"]),
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class CardPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardAccountId: Long,
    val sourceAccountId: Long,
    val amountPaise: Long,
    val dateEpochDay: Long,
    val transactionId: Long? = null,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

enum class FixedDepositStatus {
    ACTIVE,
    MATURED
}

enum class CompoundingFrequency(val periodsPerYear: Int, val displayName: String) {
    MONTHLY(12, "Monthly"),
    QUARTERLY(4, "Quarterly"),
    HALF_YEARLY(2, "Half-yearly"),
    YEARLY(1, "Yearly")
}

@Entity(
    tableName = "fixed_deposits",
    indices = [
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class FixedDepositEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val linkedAccountId: Long,
    val principalPaise: Long,
    val interestRateBps: Int,
    val startDateEpochDay: Long,
    val maturityDateEpochDay: Long,
    val maturityAmountPaise: Long,
    val description: String = "",
    val status: FixedDepositStatus = FixedDepositStatus.ACTIVE,
    val compoundingFrequency: CompoundingFrequency = CompoundingFrequency.QUARTERLY,
    val isExisting: Boolean = false,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

enum class RecurrenceFrequency(val displayName: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    YEARLY("Yearly")
}

@Entity(
    tableName = "recurring_transactions",
    indices = [
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class RecurringTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val description: String,
    val amountPaise: Long,
    val categoryId: Long,
    val accountId: Long,
    val type: TransactionType = TransactionType.EXPENSE,
    val frequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
    val startDateEpochDay: Long,
    val endDateEpochDay: Long? = null,
    val nextOccurrenceEpochDay: Long,
    val isEnabled: Boolean = true,
    val isShared: Boolean = false,
    val mySharePaise: Long? = null,
    val sharedWith: String = "",
    val destinationAccountId: Long? = null,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

@Entity(
    tableName = "recurring_occurrences",
    indices = [
        Index(value = ["scheduleId", "occurrenceEpochDay"], unique = false),
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class RecurringOccurrenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scheduleId: Long,
    val occurrenceEpochDay: Long,
    val transactionId: Long,
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity
