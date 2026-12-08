package com.spendtrack.app.testutil

import com.spendtrack.app.data.local.*
import com.spendtrack.app.notifications.CapturedNotificationInput
import com.spendtrack.app.sync.SyncStatus
import java.io.File
import java.time.LocalDate
import java.util.Locale

/**
 * Canonical deterministic test fixtures, builders, and resource loaders.
 */
object TestFixtures {
    val FIXED_TODAY: LocalDate = LocalDate.of(2026, 12, 8)
    val FIXED_EPOCH_DAY: Long = FIXED_TODAY.toEpochDay()
    const val FIXED_NOW_MS: Long = 1_796_700_000_000L
    val FIXED_LOCALE: Locale = Locale.ROOT

    fun loadResource(name: String): String {
        val url = requireNotNull(TestFixtures::class.java.classLoader?.getResource(name)) {
            "Missing test resource: $name"
        }
        return File(url.toURI()).readText(Charsets.UTF_8)
    }

    suspend fun seedStandardCategories(
        db: FakeSpendTrackDatabase,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
        serverUpdatedAt: Long? = 100L,
    ): Map<String, CategoryEntity> {
        val byKey = linkedMapOf<String, CategoryEntity>()
        for (spec in StandardCategories.ALL) {
            val entity = CategoryEntity(
                name = spec.name,
                isIncomeCategory = spec.isIncomeCategory,
                isSystemFallback = spec.isSystemFallback,
                isSystemCategory = spec.isSystemCategory,
                recordAsIncome = spec.recordAsIncome,
                externalKey = spec.externalKey,
                syncStatus = syncStatus,
                updatedAt = 0L,
                serverUpdatedAt = serverUpdatedAt,
            )
            val id = db.categories().insert(entity)
            byKey[spec.externalKey] = entity.copy(id = id)
        }
        return byKey
    }

    fun account(
        id: Long = 0L,
        name: String = "HDFC Savings",
        bank: String = "HDFC",
        maskedNumber: String = "0001",
        balancePaise: Long = 100_000_00L,
        isCreditCard: Boolean = false,
        creditLimitPaise: Long? = null,
        statementCycleDay: Int? = null,
        dueDay: Int? = null,
        minimumBalancePaise: Long = 0L,
        interestRateBps: Int = 0,
        interestCreditFrequency: String = "QUARTERLY",
        lastInterestPostingEpochDay: Long? = null,
        interestRateSchedule: String = "",
        isSliceAtom: Boolean = false,
        parentAccountId: Long? = null,
        syncId: String = "acc-${name.lowercase(Locale.ROOT).replace(" ", "-")}-$id",
        syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
        updatedAt: Long = FIXED_NOW_MS,
        serverUpdatedAt: Long? = null,
        deletedAt: Long? = null,
    ) = AccountEntity(
        id = id,
        name = name,
        bank = bank,
        maskedNumber = maskedNumber,
        balancePaise = balancePaise,
        isCreditCard = isCreditCard,
        creditLimitPaise = creditLimitPaise,
        statementCycleDay = statementCycleDay,
        dueDay = dueDay,
        minimumBalancePaise = minimumBalancePaise,
        interestRateBps = interestRateBps,
        interestCreditFrequency = interestCreditFrequency,
        lastInterestPostingEpochDay = lastInterestPostingEpochDay,
        interestRateSchedule = interestRateSchedule,
        isSliceAtom = isSliceAtom,
        parentAccountId = parentAccountId,
        syncId = syncId,
        syncStatus = syncStatus,
        updatedAt = updatedAt,
        serverUpdatedAt = serverUpdatedAt,
        deletedAt = deletedAt,
    )

    fun tx(
        id: Long = 0L,
        dateEpochDay: Long = FIXED_EPOCH_DAY,
        description: String = "Sample Expense",
        amountPaise: Long = 10_000L,
        categoryId: Long = 1L,
        accountId: Long = 1L,
        type: TransactionType = TransactionType.EXPENSE,
        isShared: Boolean = false,
        mySharePaise: Long? = null,
        sharedWith: String = "",
        destinationAccountId: Long? = null,
        isExcludedFromCalculations: Boolean = false,
        originalExpenseId: Long? = null,
        isLoanRepayment: Boolean = false,
        splitDetails: String = "",
        recordAsIncome: Boolean = true,
        keepInAccountBalance: Boolean = false,
        isStatementVerified: Boolean = false,
        settlementGroupId: String? = null,
        isSettlementRoundoff: Boolean = false,
        affectsWalletBalance: Boolean = true,
        originalPendingPaise: Long? = null,
        actualSettledPaise: Long? = null,
        externalHash: String? = null,
        syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
        updatedAt: Long = FIXED_NOW_MS,
        serverUpdatedAt: Long? = null,
        deletedAt: Long? = null,
    ) = TransactionEntity(
        id = id,
        dateEpochDay = dateEpochDay,
        description = description,
        amountPaise = amountPaise,
        categoryId = categoryId,
        accountId = accountId,
        type = type,
        isShared = isShared,
        mySharePaise = mySharePaise,
        sharedWith = sharedWith,
        destinationAccountId = destinationAccountId,
        isExcludedFromCalculations = isExcludedFromCalculations,
        originalExpenseId = originalExpenseId,
        isLoanRepayment = isLoanRepayment,
        splitDetails = splitDetails,
        recordAsIncome = recordAsIncome,
        keepInAccountBalance = keepInAccountBalance,
        isStatementVerified = isStatementVerified,
        settlementGroupId = settlementGroupId,
        isSettlementRoundoff = isSettlementRoundoff,
        affectsWalletBalance = affectsWalletBalance,
        originalPendingPaise = originalPendingPaise,
        actualSettledPaise = actualSettledPaise,
        externalHash = externalHash,
        syncStatus = syncStatus,
        updatedAt = updatedAt,
        serverUpdatedAt = serverUpdatedAt,
        deletedAt = deletedAt,
    )

    fun capturedNotification(
        title: String,
        text: String,
        sourcePackage: String = "com.google.android.apps.messaging",
        postedAt: Long = FIXED_NOW_MS,
        bigText: String = "",
        subText: String = "",
        isGroupSummary: Boolean = false,
        hasExplicitBigText: Boolean = bigText.isNotBlank(),
        notificationKey: String? = null,
    ) = CapturedNotificationInput(
        sourcePackage = sourcePackage,
        postedAt = postedAt,
        title = title,
        text = text,
        bigText = bigText,
        subText = subText,
        isGroupSummary = isGroupSummary,
        hasExplicitBigText = hasExplicitBigText,
        notificationKey = notificationKey,
    )
}
