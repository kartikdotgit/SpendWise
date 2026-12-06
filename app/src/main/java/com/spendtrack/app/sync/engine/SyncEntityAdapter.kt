package com.spendtrack.app.sync.engine

import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.sync.remote.*

internal sealed interface MappedPushRow<E> {
    data class Ready<E>(val entity: E, val dto: SyncRemoteDto, val localId: Long) : MappedPushRow<E>
    data class Deferred<E>(val reason: String) : MappedPushRow<E>
}

internal object SyncEntityMapper {

    // ---------- CATEGORIES ----------
    fun categoryToDto(e: CategoryEntity, userId: String): CategoryRemoteDto = CategoryRemoteDto(
        syncId = e.syncId,
        userId = userId,
        name = e.name,
        isIncomeCategory = e.isIncomeCategory,
        isSystemFallback = e.isSystemFallback,
        isSystemCategory = e.isSystemCategory,
        colorHex = e.colorHex,
        iconName = e.iconName,
        isDisabled = e.isDisabled,
        recordAsIncome = e.recordAsIncome,
        externalKey = e.externalKey,
        updatedAt = e.updatedAt,
        deletedAt = e.deletedAt,
    )

    fun categoryFromRemote(
        dto: CategoryRemoteDto,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): CategoryEntity = CategoryEntity(
        id = existingId,
        name = dto.name,
        isIncomeCategory = dto.isIncomeCategory,
        isSystemFallback = dto.isSystemFallback,
        isSystemCategory = dto.isSystemCategory,
        colorHex = dto.colorHex,
        iconName = dto.iconName,
        isDisabled = dto.isDisabled,
        recordAsIncome = dto.recordAsIncome,
        externalKey = dto.externalKey,
        syncId = dto.syncId,
        syncStatus = syncStatus,
        updatedAt = dto.updatedAt,
        serverUpdatedAt = dto.serverUpdatedAt,
        deletedAt = dto.deletedAt,
    )

    // ---------- ACCOUNTS ----------
    fun accountToDto(e: AccountEntity, userId: String, mapper: SyncIdMapper): MappedPushRow<AccountEntity> {
        val parentSyncId = if (e.parentAccountId != null && e.parentAccountId > 0L) {
            mapper.resolveSyncId(SyncTables.ACCOUNTS, e.parentAccountId)
                ?: return MappedPushRow.Deferred("Missing parent account syncId for account=${e.id}")
        } else null
        return MappedPushRow.Ready(
            entity = e,
            localId = e.id,
            dto = AccountRemoteDto(
                syncId = e.syncId,
                userId = userId,
                name = e.name,
                bank = e.bank,
                maskedNumber = e.maskedNumber,
                balancePaise = e.balancePaise,
                isCreditCard = e.isCreditCard,
                creditLimitPaise = e.creditLimitPaise,
                statementCycleDay = e.statementCycleDay,
                dueDay = e.dueDay,
                minimumBalancePaise = e.minimumBalancePaise,
                interestRateBps = e.interestRateBps,
                interestCalculationMethod = e.interestCalculationMethod,
                interestCreditFrequency = e.interestCreditFrequency,
                lastInterestPostingEpochDay = e.lastInterestPostingEpochDay,
                interestRateSchedule = e.interestRateSchedule,
                isSliceAtom = e.isSliceAtom,
                parentAccountSyncId = parentSyncId,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun accountFromRemote(
        dto: AccountRemoteDto,
        mapper: SyncIdMapper,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): AccountEntity = AccountEntity(
        id = existingId,
        name = dto.name,
        bank = dto.bank,
        maskedNumber = dto.maskedNumber,
        balancePaise = dto.balancePaise,
        isCreditCard = dto.isCreditCard,
        creditLimitPaise = dto.creditLimitPaise,
        statementCycleDay = dto.statementCycleDay,
        dueDay = dto.dueDay,
        minimumBalancePaise = dto.minimumBalancePaise,
        interestRateBps = dto.interestRateBps,
        interestCalculationMethod = dto.interestCalculationMethod,
        interestCreditFrequency = dto.interestCreditFrequency,
        lastInterestPostingEpochDay = dto.lastInterestPostingEpochDay,
        interestRateSchedule = dto.interestRateSchedule,
        isSliceAtom = dto.isSliceAtom,
        parentAccountId = mapper.resolveLocalId(SyncTables.ACCOUNTS, dto.parentAccountSyncId),
        syncId = dto.syncId,
        syncStatus = syncStatus,
        updatedAt = dto.updatedAt,
        serverUpdatedAt = dto.serverUpdatedAt,
        deletedAt = dto.deletedAt,
    )

    // ---------- PEOPLE ----------
    fun personToDto(e: PersonEntity, userId: String): PersonRemoteDto = PersonRemoteDto(
        syncId = e.syncId,
        userId = userId,
        name = e.name,
        normalizedName = e.normalizedName,
        isActive = e.isActive,
        updatedAt = e.updatedAt,
        deletedAt = e.deletedAt,
    )

    fun personFromRemote(
        dto: PersonRemoteDto,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): PersonEntity = PersonEntity(
        id = existingId,
        name = dto.name,
        normalizedName = dto.normalizedName,
        isActive = dto.isActive,
        syncId = dto.syncId,
        syncStatus = syncStatus,
        updatedAt = dto.updatedAt,
        serverUpdatedAt = dto.serverUpdatedAt,
        deletedAt = dto.deletedAt,
    )

    // ---------- LOANS ----------
    fun loanToDto(e: LoanEntity, userId: String): LoanRemoteDto = LoanRemoteDto(
        syncId = e.syncId,
        userId = userId,
        name = e.name,
        originalPrincipalPaise = e.originalPrincipalPaise,
        currentOutstandingPaise = e.currentOutstandingPaise,
        interestRateBps = e.interestRateBps,
        emiPaise = e.emiPaise,
        nextDueEpochDay = e.nextDueEpochDay,
        remainingTenureMonths = e.remainingTenureMonths,
        principalPaidPaise = e.principalPaidPaise,
        interestPaidPaise = e.interestPaidPaise,
        includeInNetWorth = e.includeInNetWorth,
        updatedAt = e.updatedAt,
        deletedAt = e.deletedAt,
    )

    fun loanFromRemote(
        dto: LoanRemoteDto,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): LoanEntity = LoanEntity(
        id = existingId,
        name = dto.name,
        originalPrincipalPaise = dto.originalPrincipalPaise,
        currentOutstandingPaise = dto.currentOutstandingPaise,
        interestRateBps = dto.interestRateBps,
        emiPaise = dto.emiPaise,
        nextDueEpochDay = dto.nextDueEpochDay,
        remainingTenureMonths = dto.remainingTenureMonths,
        principalPaidPaise = dto.principalPaidPaise,
        interestPaidPaise = dto.interestPaidPaise,
        includeInNetWorth = dto.includeInNetWorth,
        syncId = dto.syncId,
        syncStatus = syncStatus,
        updatedAt = dto.updatedAt,
        serverUpdatedAt = dto.serverUpdatedAt,
        deletedAt = dto.deletedAt,
    )

    // ---------- FIXED DEPOSITS ----------
    fun fixedDepositToDto(
        e: FixedDepositEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<FixedDepositEntity> {
        val accountSyncId = mapper.resolveSyncId(SyncTables.ACCOUNTS, e.linkedAccountId)
            ?: return MappedPushRow.Deferred("Missing linkedAccount syncId for fd=${e.id}")
        return MappedPushRow.Ready(
            entity = e,
            localId = e.id,
            dto = FixedDepositRemoteDto(
                syncId = e.syncId,
                userId = userId,
                name = e.name,
                linkedAccountSyncId = accountSyncId,
                principalPaise = e.principalPaise,
                interestRateBps = e.interestRateBps,
                startDateEpochDay = e.startDateEpochDay,
                maturityDateEpochDay = e.maturityDateEpochDay,
                maturityAmountPaise = e.maturityAmountPaise,
                description = e.description,
                status = e.status.name,
                compoundingFrequency = e.compoundingFrequency.name,
                isExisting = e.isExisting,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun fixedDepositFromRemote(
        dto: FixedDepositRemoteDto,
        mapper: SyncIdMapper,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): FixedDepositEntity? {
        val linkedAccountId = mapper.resolveLocalId(SyncTables.ACCOUNTS, dto.linkedAccountSyncId) ?: return null
        return FixedDepositEntity(
            id = existingId,
            name = dto.name,
            linkedAccountId = linkedAccountId,
            principalPaise = dto.principalPaise,
            interestRateBps = dto.interestRateBps,
            startDateEpochDay = dto.startDateEpochDay,
            maturityDateEpochDay = dto.maturityDateEpochDay,
            maturityAmountPaise = dto.maturityAmountPaise,
            description = dto.description,
            status = runCatching { FixedDepositStatus.valueOf(dto.status) }.getOrDefault(FixedDepositStatus.ACTIVE),
            compoundingFrequency = runCatching { CompoundingFrequency.valueOf(dto.compoundingFrequency) }.getOrDefault(CompoundingFrequency.QUARTERLY),
            isExisting = dto.isExisting,
            syncId = dto.syncId,
            syncStatus = syncStatus,
            updatedAt = dto.updatedAt,
            serverUpdatedAt = dto.serverUpdatedAt,
            deletedAt = dto.deletedAt,
        )
    }

    // ---------- RECURRING TRANSACTIONS ----------
    fun recurringTransactionToDto(
        e: RecurringTransactionEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<RecurringTransactionEntity> {
        val categorySyncId = mapper.resolveSyncId(SyncTables.CATEGORIES, e.categoryId)
            ?: return MappedPushRow.Deferred("Missing category syncId for recurring=${e.id}")
        val accountSyncId = mapper.resolveSyncId(SyncTables.ACCOUNTS, e.accountId)
            ?: return MappedPushRow.Deferred("Missing account syncId for recurring=${e.id}")
        val destSyncId = if (e.destinationAccountId != null && e.destinationAccountId > 0L) {
            mapper.resolveSyncId(SyncTables.ACCOUNTS, e.destinationAccountId)
                ?: return MappedPushRow.Deferred("Missing destAccount syncId for recurring=${e.id}")
        } else null
        return MappedPushRow.Ready(
            entity = e,
            localId = e.id,
            dto = RecurringTransactionRemoteDto(
                syncId = e.syncId,
                userId = userId,
                description = e.description,
                amountPaise = e.amountPaise,
                categorySyncId = categorySyncId,
                accountSyncId = accountSyncId,
                type = e.type.name,
                frequency = e.frequency.name,
                startDateEpochDay = e.startDateEpochDay,
                endDateEpochDay = e.endDateEpochDay,
                nextOccurrenceEpochDay = e.nextOccurrenceEpochDay,
                isEnabled = e.isEnabled,
                isShared = e.isShared,
                mySharePaise = e.mySharePaise,
                sharedWith = e.sharedWith,
                destinationAccountSyncId = destSyncId,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun recurringTransactionFromRemote(
        dto: RecurringTransactionRemoteDto,
        mapper: SyncIdMapper,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): RecurringTransactionEntity? {
        val categoryId = mapper.resolveLocalId(SyncTables.CATEGORIES, dto.categorySyncId) ?: return null
        val accountId = mapper.resolveLocalId(SyncTables.ACCOUNTS, dto.accountSyncId) ?: return null
        val destAccountId = dto.destinationAccountSyncId?.let { mapper.resolveLocalId(SyncTables.ACCOUNTS, it) }
        return RecurringTransactionEntity(
            id = existingId,
            description = dto.description,
            amountPaise = dto.amountPaise,
            categoryId = categoryId,
            accountId = accountId,
            type = runCatching { TransactionType.valueOf(dto.type) }.getOrDefault(TransactionType.EXPENSE),
            frequency = runCatching { RecurrenceFrequency.valueOf(dto.frequency) }.getOrDefault(RecurrenceFrequency.MONTHLY),
            startDateEpochDay = dto.startDateEpochDay,
            endDateEpochDay = dto.endDateEpochDay,
            nextOccurrenceEpochDay = dto.nextOccurrenceEpochDay,
            isEnabled = dto.isEnabled,
            isShared = dto.isShared,
            mySharePaise = dto.mySharePaise,
            sharedWith = dto.sharedWith,
            destinationAccountId = destAccountId,
            syncId = dto.syncId,
            syncStatus = syncStatus,
            updatedAt = dto.updatedAt,
            serverUpdatedAt = dto.serverUpdatedAt,
            deletedAt = dto.deletedAt,
        )
    }

    // ---------- TRANSACTIONS ----------
    fun transactionToDto(
        e: TransactionEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<TransactionEntity> {
        val categorySyncId = if (e.categoryId > 0L) {
            mapper.resolveSyncId(SyncTables.CATEGORIES, e.categoryId)
                ?: return MappedPushRow.Deferred("Missing category syncId for tx=${e.id}")
        } else null
        val accountSyncId = if (e.accountId > 0L) {
            mapper.resolveSyncId(SyncTables.ACCOUNTS, e.accountId)
                ?: return MappedPushRow.Deferred("Missing account syncId for tx=${e.id}")
        } else null
        val destSyncId = if (e.destinationAccountId != null && e.destinationAccountId > 0L) {
            mapper.resolveSyncId(SyncTables.ACCOUNTS, e.destinationAccountId)
                ?: return MappedPushRow.Deferred("Missing destAccount syncId for tx=${e.id}")
        } else null
        val originalExpSyncId = if (e.originalExpenseId != null && e.originalExpenseId > 0L) {
            val targetTable = if (e.isLoanRepayment) SyncTables.LOANS else SyncTables.TRANSACTIONS
            mapper.resolveSyncId(targetTable, e.originalExpenseId)
                ?: return MappedPushRow.Deferred("Missing originalExpense syncId for tx=${e.id}")
        } else null

        return MappedPushRow.Ready(
            entity = e,
            localId = e.id,
            dto = TransactionRemoteDto(
                syncId = e.syncId,
                userId = userId,
                dateEpochDay = e.dateEpochDay,
                description = e.description,
                amountPaise = e.amountPaise,
                categorySyncId = categorySyncId,
                accountSyncId = accountSyncId,
                type = e.type.name,
                isShared = e.isShared,
                mySharePaise = e.mySharePaise,
                sharedWith = e.sharedWith,
                destinationAccountSyncId = destSyncId,
                isExcludedFromReports = e.isExcludedFromCalculations,
                originalExpenseSyncId = originalExpSyncId,
                isLoanRepayment = e.isLoanRepayment,
                splitDetails = e.splitDetails,
                recordAsIncome = e.recordAsIncome,
                keepInAccountBalance = e.keepInAccountBalance,
                isStatementVerified = e.isStatementVerified,
                settlementGroupId = e.settlementGroupId,
                isSettlementRoundoff = e.isSettlementRoundoff,
                affectsWalletBalance = e.affectsWalletBalance,
                originalPendingPaise = e.originalPendingPaise,
                actualSettledPaise = e.actualSettledPaise,
                externalHash = e.externalHash,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun transactionFromRemote(
        dto: TransactionRemoteDto,
        mapper: SyncIdMapper,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): TransactionEntity {
        val categoryId = dto.categorySyncId?.let { mapper.resolveLocalId(SyncTables.CATEGORIES, it) } ?: 0L
        val accountId = dto.accountSyncId?.let { mapper.resolveLocalId(SyncTables.ACCOUNTS, it) } ?: 0L
        val destAccountId = dto.destinationAccountSyncId?.let { mapper.resolveLocalId(SyncTables.ACCOUNTS, it) }
        val origTable = if (dto.isLoanRepayment) SyncTables.LOANS else SyncTables.TRANSACTIONS
        val originalExpenseId = dto.originalExpenseSyncId?.let { mapper.resolveLocalId(origTable, it) }
        return TransactionEntity(
            id = existingId,
            dateEpochDay = dto.dateEpochDay,
            description = dto.description,
            amountPaise = dto.amountPaise,
            categoryId = categoryId,
            accountId = accountId,
            type = runCatching { TransactionType.valueOf(dto.type) }.getOrDefault(TransactionType.EXPENSE),
            isShared = dto.isShared,
            mySharePaise = dto.mySharePaise,
            sharedWith = dto.sharedWith,
            destinationAccountId = destAccountId,
            isExcludedFromCalculations = dto.isExcludedFromReports,
            originalExpenseId = originalExpenseId,
            isLoanRepayment = dto.isLoanRepayment,
            splitDetails = dto.splitDetails,
            recordAsIncome = dto.recordAsIncome,
            keepInAccountBalance = dto.keepInAccountBalance,
            isStatementVerified = dto.isStatementVerified,
            settlementGroupId = dto.settlementGroupId,
            isSettlementRoundoff = dto.isSettlementRoundoff,
            affectsWalletBalance = dto.affectsWalletBalance,
            originalPendingPaise = dto.originalPendingPaise,
            actualSettledPaise = dto.actualSettledPaise,
            externalHash = dto.externalHash,
            syncId = dto.syncId,
            syncStatus = syncStatus,
            updatedAt = dto.updatedAt,
            serverUpdatedAt = dto.serverUpdatedAt,
            deletedAt = dto.deletedAt,
        )
    }

    // ---------- OWED ----------
    fun owedToDto(
        e: OwedEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<OwedEntity> {
        val srcTxSyncId = if (e.sourceTransactionId != null && e.sourceTransactionId > 0L) {
            mapper.resolveSyncId(SyncTables.TRANSACTIONS, e.sourceTransactionId)
                ?: return MappedPushRow.Deferred("Missing sourceTx syncId for owed=${e.id}")
        } else null
        val linkedTxSyncId = if (e.linkedTransactionId != null && e.linkedTransactionId > 0L) {
            mapper.resolveSyncId(SyncTables.TRANSACTIONS, e.linkedTransactionId)
                ?: return MappedPushRow.Deferred("Missing linkedTx syncId for owed=${e.id}")
        } else null
        return MappedPushRow.Ready(
            entity = e,
            localId = e.id,
            dto = OwedRemoteDto(
                syncId = e.syncId,
                userId = userId,
                personName = e.personName,
                amountPaise = e.amountPaise,
                direction = e.direction.name,
                note = e.note,
                sourceTransactionSyncId = srcTxSyncId,
                originalAmountPaise = e.originalAmountPaise,
                repaidAmountPaise = e.repaidAmountPaise,
                linkedTransactionSyncId = linkedTxSyncId,
                isSettlement = e.isSettlement,
                dateEpochDay = e.dateEpochDay,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun owedFromRemote(
        dto: OwedRemoteDto,
        mapper: SyncIdMapper,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): OwedEntity = OwedEntity(
        id = existingId,
        personName = dto.personName,
        amountPaise = dto.amountPaise,
        direction = runCatching { OwedDirection.valueOf(dto.direction) }.getOrDefault(OwedDirection.OWED_TO_ME),
        note = dto.note,
        sourceTransactionId = dto.sourceTransactionSyncId?.let { mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) },
        originalAmountPaise = dto.originalAmountPaise,
        repaidAmountPaise = dto.repaidAmountPaise,
        linkedTransactionId = dto.linkedTransactionSyncId?.let { mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) },
        isSettlement = dto.isSettlement,
        dateEpochDay = dto.dateEpochDay,
        syncId = dto.syncId,
        syncStatus = syncStatus,
        updatedAt = dto.updatedAt,
        serverUpdatedAt = dto.serverUpdatedAt,
        deletedAt = dto.deletedAt,
    )

    // ---------- SETTLEMENT ALLOCATIONS ----------
    fun settlementAllocationToDto(
        e: SettlementAllocationEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<SettlementAllocationEntity> {
        val txSyncId = mapper.resolveSyncId(SyncTables.TRANSACTIONS, e.settlementTransactionId)
            ?: return MappedPushRow.Deferred("Missing settlementTx syncId for alloc=${e.id}")
        val owedSyncId = mapper.resolveSyncId(SyncTables.OWED, e.owedId)
            ?: return MappedPushRow.Deferred("Missing owed syncId for alloc=${e.id}")
        return MappedPushRow.Ready(
            entity = e,
            localId = e.id,
            dto = SettlementAllocationRemoteDto(
                syncId = e.syncId,
                userId = userId,
                settlementTransactionSyncId = txSyncId,
                owedSyncId = owedSyncId,
                appliedPaise = e.appliedPaise,
                personName = e.personName,
                direction = e.direction.name,
                dateEpochDay = e.dateEpochDay,
                affectedAccountBalance = e.affectedAccountBalance,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun settlementAllocationFromRemote(
        dto: SettlementAllocationRemoteDto,
        mapper: SyncIdMapper,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): SettlementAllocationEntity? {
        val txId = mapper.resolveLocalId(SyncTables.TRANSACTIONS, dto.settlementTransactionSyncId) ?: return null
        val owedId = mapper.resolveLocalId(SyncTables.OWED, dto.owedSyncId) ?: return null
        return SettlementAllocationEntity(
            id = existingId,
            settlementTransactionId = txId,
            owedId = owedId,
            appliedPaise = dto.appliedPaise,
            personName = dto.personName,
            direction = runCatching { OwedDirection.valueOf(dto.direction) }.getOrDefault(OwedDirection.OWED_TO_ME),
            dateEpochDay = dto.dateEpochDay,
            affectedAccountBalance = dto.affectedAccountBalance,
            syncId = dto.syncId,
            syncStatus = syncStatus,
            updatedAt = dto.updatedAt,
            serverUpdatedAt = dto.serverUpdatedAt,
            deletedAt = dto.deletedAt,
        )
    }

    // ---------- CARD PAYMENTS ----------
    fun cardPaymentToDto(
        e: CardPaymentEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<CardPaymentEntity> {
        val cardSyncId = mapper.resolveSyncId(SyncTables.ACCOUNTS, e.cardAccountId)
            ?: return MappedPushRow.Deferred("Missing cardAccount syncId for cardPayment=${e.id}")
        val sourceSyncId = mapper.resolveSyncId(SyncTables.ACCOUNTS, e.sourceAccountId)
            ?: return MappedPushRow.Deferred("Missing sourceAccount syncId for cardPayment=${e.id}")
        val txSyncId = if (e.transactionId != null && e.transactionId > 0L) {
            mapper.resolveSyncId(SyncTables.TRANSACTIONS, e.transactionId)
                ?: return MappedPushRow.Deferred("Missing tx syncId for cardPayment=${e.id}")
        } else null
        return MappedPushRow.Ready(
            entity = e,
            localId = e.id,
            dto = CardPaymentRemoteDto(
                syncId = e.syncId,
                userId = userId,
                cardAccountSyncId = cardSyncId,
                sourceAccountSyncId = sourceSyncId,
                amountPaise = e.amountPaise,
                dateEpochDay = e.dateEpochDay,
                transactionSyncId = txSyncId,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun cardPaymentFromRemote(
        dto: CardPaymentRemoteDto,
        mapper: SyncIdMapper,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): CardPaymentEntity? {
        val cardId = mapper.resolveLocalId(SyncTables.ACCOUNTS, dto.cardAccountSyncId) ?: return null
        val sourceId = mapper.resolveLocalId(SyncTables.ACCOUNTS, dto.sourceAccountSyncId) ?: return null
        val txId = dto.transactionSyncId?.let { mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) }
        return CardPaymentEntity(
            id = existingId,
            cardAccountId = cardId,
            sourceAccountId = sourceId,
            amountPaise = dto.amountPaise,
            dateEpochDay = dto.dateEpochDay,
            transactionId = txId,
            syncId = dto.syncId,
            syncStatus = syncStatus,
            updatedAt = dto.updatedAt,
            serverUpdatedAt = dto.serverUpdatedAt,
            deletedAt = dto.deletedAt,
        )
    }

    // ---------- BUDGETS ----------
    fun budgetToDto(
        e: BudgetEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<BudgetEntity> {
        val categorySyncId = mapper.resolveSyncId(SyncTables.CATEGORIES, e.categoryId)
            ?: return MappedPushRow.Deferred("Missing category syncId for budget=${e.id}")
        return MappedPushRow.Ready(
            entity = e,
            localId = e.id,
            dto = BudgetRemoteDto(
                syncId = e.syncId,
                userId = userId,
                categorySyncId = categorySyncId,
                monthKey = e.monthKey,
                limitPaise = e.limitPaise,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun budgetFromRemote(
        dto: BudgetRemoteDto,
        mapper: SyncIdMapper,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): BudgetEntity? {
        val categoryId = mapper.resolveLocalId(SyncTables.CATEGORIES, dto.categorySyncId) ?: return null
        return BudgetEntity(
            id = existingId,
            categoryId = categoryId,
            monthKey = dto.monthKey,
            limitPaise = dto.limitPaise,
            syncId = dto.syncId,
            syncStatus = syncStatus,
            updatedAt = dto.updatedAt,
            serverUpdatedAt = dto.serverUpdatedAt,
            deletedAt = dto.deletedAt,
        )
    }

    // ---------- RECURRING OCCURRENCES ----------
    fun recurringOccurrenceToDto(
        e: RecurringOccurrenceEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<RecurringOccurrenceEntity> {
        val scheduleSyncId = mapper.resolveSyncId(SyncTables.RECURRING_TRANSACTIONS, e.scheduleId)
            ?: return MappedPushRow.Deferred("Missing schedule syncId for occurrence=${e.id}")
        val txSyncId = mapper.resolveSyncId(SyncTables.TRANSACTIONS, e.transactionId)
            ?: return MappedPushRow.Deferred("Missing tx syncId for occurrence=${e.id}")
        return MappedPushRow.Ready(
            entity = e,
            localId = e.id,
            dto = RecurringOccurrenceRemoteDto(
                syncId = e.syncId,
                userId = userId,
                scheduleSyncId = scheduleSyncId,
                occurrenceEpochDay = e.occurrenceEpochDay,
                transactionSyncId = txSyncId,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun recurringOccurrenceFromRemote(
        dto: RecurringOccurrenceRemoteDto,
        mapper: SyncIdMapper,
        existingId: Long = 0L,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): RecurringOccurrenceEntity? {
        val scheduleId = mapper.resolveLocalId(SyncTables.RECURRING_TRANSACTIONS, dto.scheduleSyncId) ?: return null
        val txId = mapper.resolveLocalId(SyncTables.TRANSACTIONS, dto.transactionSyncId) ?: return null
        return RecurringOccurrenceEntity(
            id = existingId,
            scheduleId = scheduleId,
            occurrenceEpochDay = dto.occurrenceEpochDay,
            transactionId = txId,
            syncId = dto.syncId,
            syncStatus = syncStatus,
            updatedAt = dto.updatedAt,
            serverUpdatedAt = dto.serverUpdatedAt,
            deletedAt = dto.deletedAt,
        )
    }

    // ---------- MERCHANT RULES ----------
    fun merchantRuleToDto(
        e: MerchantRuleEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<MerchantRuleEntity> {
        val catSyncId = if (e.categoryId > 0L) {
            mapper.resolveSyncId(SyncTables.CATEGORIES, e.categoryId)
                ?: return MappedPushRow.Deferred("Missing category syncId for merchantRule=${e.normalizedMerchant}")
        } else null
        return MappedPushRow.Ready(
            entity = e,
            localId = 0L,
            dto = MerchantRuleRemoteDto(
                syncId = e.syncId,
                userId = userId,
                normalizedMerchant = e.normalizedMerchant,
                categorySyncId = catSyncId,
                defaultType = e.defaultType.name,
                matchCount = e.matchCount,
                lastUpdatedAt = e.lastUpdatedAt,
                updatedAt = e.updatedAt,
                deletedAt = e.deletedAt,
            ),
        )
    }

    fun merchantRuleFromRemote(
        dto: MerchantRuleRemoteDto,
        mapper: SyncIdMapper,
        syncStatus: SyncStatus = SyncStatus.SYNCED,
    ): MerchantRuleEntity = MerchantRuleEntity(
        normalizedMerchant = dto.normalizedMerchant,
        categoryId = dto.categorySyncId?.let { mapper.resolveLocalId(SyncTables.CATEGORIES, it) } ?: 0L,
        defaultType = runCatching { TransactionType.valueOf(dto.defaultType) }.getOrDefault(TransactionType.EXPENSE),
        matchCount = dto.matchCount,
        lastUpdatedAt = dto.lastUpdatedAt,
        syncId = dto.syncId,
        syncStatus = syncStatus,
        updatedAt = dto.updatedAt,
        serverUpdatedAt = dto.serverUpdatedAt,
        deletedAt = dto.deletedAt,
    )
}
