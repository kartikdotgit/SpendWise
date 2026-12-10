package com.spendtrack.app.sync.engine

import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.sync.nullIfBlank
import com.spendtrack.app.sync.remote.*

internal sealed interface MappedPushRow<E> {
    data class Ready<E>(val entity: E, val dto: SyncRemoteDto, val localId: Long) : MappedPushRow<E>
    data class Deferred<E>(
        val table: String,
        val localId: String,
        val missingColumn: String,
        val missingTargetTable: String,
    ) : MappedPushRow<E> {
        val reason: String
            get() = "table=$table localId=$localId missingFk=$missingColumn targetTable=$missingTargetTable"
    }
}

private fun SyncIdMapper.resolveOptionalSyncId(table: String, localId: Long?): String? =
    if (localId == null || localId <= 0L) null else resolveSyncId(table, localId)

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
        externalKey = e.externalKey.nullIfBlank(),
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
        externalKey = dto.externalKey.nullIfBlank(),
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
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.ACCOUNTS,
                    localId = e.id.toString(),
                    missingColumn = "parentAccountId",
                    missingTargetTable = SyncTables.ACCOUNTS,
                )
        } else {
            null
        }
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
        val accountSyncId = mapper.resolveOptionalSyncId(SyncTables.ACCOUNTS, e.linkedAccountId)
            ?: return MappedPushRow.Deferred(
                table = SyncTables.FIXED_DEPOSITS,
                localId = e.id.toString(),
                missingColumn = "linkedAccountId",
                missingTargetTable = SyncTables.ACCOUNTS,
            )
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
            status = com.spendtrack.app.data.local.parseEnumStrict<FixedDepositStatus>(dto.status, "fixed_deposits.status"),
            compoundingFrequency = com.spendtrack.app.data.local.parseEnumStrict<CompoundingFrequency>(dto.compoundingFrequency, "fixed_deposits.compounding_frequency"),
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
        val categorySyncId = if (e.type == TransactionType.TRANSFER || e.categoryId <= 0L) {
            mapper.resolveOptionalSyncId(SyncTables.CATEGORIES, e.categoryId)
        } else {
            mapper.resolveOptionalSyncId(SyncTables.CATEGORIES, e.categoryId)
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.RECURRING_TRANSACTIONS,
                    localId = e.id.toString(),
                    missingColumn = "categoryId",
                    missingTargetTable = SyncTables.CATEGORIES,
                )
        }
        val accountSyncId = mapper.resolveOptionalSyncId(SyncTables.ACCOUNTS, e.accountId)
            ?: return MappedPushRow.Deferred(
                table = SyncTables.RECURRING_TRANSACTIONS,
                localId = e.id.toString(),
                missingColumn = "accountId",
                missingTargetTable = SyncTables.ACCOUNTS,
            )
        val destSyncId = mapper.resolveOptionalSyncId(SyncTables.ACCOUNTS, e.destinationAccountId)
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
        val categoryId = dto.categorySyncId?.let {
            mapper.resolveLocalId(SyncTables.CATEGORIES, it) ?: return null
        } ?: 0L
        val accountId = mapper.resolveLocalId(SyncTables.ACCOUNTS, dto.accountSyncId) ?: return null
        val destAccountId = dto.destinationAccountSyncId?.let {
            mapper.resolveLocalId(SyncTables.ACCOUNTS, it) ?: return null
        }
        return RecurringTransactionEntity(
            id = existingId,
            description = dto.description,
            amountPaise = dto.amountPaise,
            categoryId = categoryId,
            accountId = accountId,
            type = com.spendtrack.app.data.local.parseEnumStrict<TransactionType>(dto.type, "recurring_transactions.type"),
            frequency = com.spendtrack.app.data.local.parseEnumStrict<RecurrenceFrequency>(dto.frequency, "recurring_transactions.frequency"),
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
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.TRANSACTIONS,
                    localId = e.id.toString(),
                    missingColumn = "categoryId",
                    missingTargetTable = SyncTables.CATEGORIES,
                )
        } else {
            null
        }
        val allowZeroSourceAccount = e.accountId <= 0L && (
            e.isSettlementRoundoff ||
                !e.affectsWalletBalance ||
                (e.type == TransactionType.TRANSFER && e.destinationAccountId != null && e.destinationAccountId > 0L)
            )
        val accountSyncId = if (allowZeroSourceAccount) {
            null
        } else if (e.accountId <= 0L) {
            return MappedPushRow.Deferred(
                table = SyncTables.TRANSACTIONS,
                localId = e.id.toString(),
                missingColumn = "accountId",
                missingTargetTable = SyncTables.ACCOUNTS,
            )
        } else {
            mapper.resolveSyncId(SyncTables.ACCOUNTS, e.accountId)
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.TRANSACTIONS,
                    localId = e.id.toString(),
                    missingColumn = "accountId",
                    missingTargetTable = SyncTables.ACCOUNTS,
                )
        }
        val destSyncId = if (e.destinationAccountId != null && e.destinationAccountId > 0L) {
            mapper.resolveSyncId(SyncTables.ACCOUNTS, e.destinationAccountId)
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.TRANSACTIONS,
                    localId = e.id.toString(),
                    missingColumn = "destinationAccountId",
                    missingTargetTable = SyncTables.ACCOUNTS,
                )
        } else {
            null
        }
        val originalExpSyncId = if (e.originalExpenseId != null && e.originalExpenseId > 0L) {
            val originalExpTable = if (e.isLoanRepayment) SyncTables.LOANS else SyncTables.TRANSACTIONS
            mapper.resolveSyncId(originalExpTable, e.originalExpenseId)
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.TRANSACTIONS,
                    localId = e.id.toString(),
                    missingColumn = "originalExpenseId",
                    missingTargetTable = originalExpTable,
                )
        } else {
            null
        }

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
                settlementGroupId = e.settlementGroupId.nullIfBlank(),
                isSettlementRoundoff = e.isSettlementRoundoff,
                affectsWalletBalance = e.affectsWalletBalance,
                originalPendingPaise = e.originalPendingPaise,
                actualSettledPaise = e.actualSettledPaise,
                externalHash = e.externalHash.nullIfBlank(),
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
    ): TransactionEntity? {
        val categoryId = dto.categorySyncId?.let {
            mapper.resolveLocalId(SyncTables.CATEGORIES, it) ?: return null
        } ?: 0L
        val accountId = dto.accountSyncId?.let {
            mapper.resolveLocalId(SyncTables.ACCOUNTS, it) ?: return null
        } ?: 0L
        val destAccountId = dto.destinationAccountSyncId?.let {
            mapper.resolveLocalId(SyncTables.ACCOUNTS, it) ?: return null
        }
        val originalExpenseId = if (dto.isLoanRepayment) {
            dto.originalExpenseSyncId?.let { mapper.resolveLocalId(SyncTables.LOANS, it) ?: return null }
        } else {
            dto.originalExpenseSyncId?.let { mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) }
        }
        return TransactionEntity(
            id = existingId,
            dateEpochDay = dto.dateEpochDay,
            description = dto.description,
            amountPaise = dto.amountPaise,
            categoryId = categoryId,
            accountId = accountId,
            type = com.spendtrack.app.data.local.parseEnumStrict<TransactionType>(dto.type, "transactions.type"),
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
            settlementGroupId = dto.settlementGroupId.nullIfBlank(),
            isSettlementRoundoff = dto.isSettlementRoundoff,
            affectsWalletBalance = dto.affectsWalletBalance,
            originalPendingPaise = dto.originalPendingPaise,
            actualSettledPaise = dto.actualSettledPaise,
            externalHash = dto.externalHash.nullIfBlank(),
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
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.OWED,
                    localId = e.id.toString(),
                    missingColumn = "sourceTransactionId",
                    missingTargetTable = SyncTables.TRANSACTIONS,
                )
        } else {
            null
        }
        val linkedTxSyncId = if (e.linkedTransactionId != null && e.linkedTransactionId > 0L) {
            mapper.resolveSyncId(SyncTables.TRANSACTIONS, e.linkedTransactionId)
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.OWED,
                    localId = e.id.toString(),
                    missingColumn = "linkedTransactionId",
                    missingTargetTable = SyncTables.TRANSACTIONS,
                )
        } else {
            null
        }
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
    ): OwedEntity? {
        val sourceTxId = dto.sourceTransactionSyncId?.let {
            mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) ?: return null
        }
        val linkedTxId = dto.linkedTransactionSyncId?.let {
            mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) ?: return null
        }
        return OwedEntity(
            id = existingId,
            personName = dto.personName,
            amountPaise = dto.amountPaise,
            direction = com.spendtrack.app.data.local.parseEnumStrict<OwedDirection>(dto.direction, "owed.direction"),
            note = dto.note,
            sourceTransactionId = sourceTxId,
            originalAmountPaise = dto.originalAmountPaise,
            repaidAmountPaise = dto.repaidAmountPaise,
            linkedTransactionId = linkedTxId,
            isSettlement = dto.isSettlement,
            dateEpochDay = dto.dateEpochDay,
            syncId = dto.syncId,
            syncStatus = syncStatus,
            updatedAt = dto.updatedAt,
            serverUpdatedAt = dto.serverUpdatedAt,
            deletedAt = dto.deletedAt,
        )
    }

    // ---------- SETTLEMENT ALLOCATIONS ----------
    fun settlementAllocationToDto(
        e: SettlementAllocationEntity,
        userId: String,
        mapper: SyncIdMapper,
    ): MappedPushRow<SettlementAllocationEntity> {
        val txSyncId = mapper.resolveOptionalSyncId(SyncTables.TRANSACTIONS, e.settlementTransactionId)
            ?: return MappedPushRow.Deferred(
                table = SyncTables.SETTLEMENT_ALLOCATIONS,
                localId = e.id.toString(),
                missingColumn = "settlementTransactionId",
                missingTargetTable = SyncTables.TRANSACTIONS,
            )
        val owedSyncId = mapper.resolveOptionalSyncId(SyncTables.OWED, e.owedId)
            ?: return MappedPushRow.Deferred(
                table = SyncTables.SETTLEMENT_ALLOCATIONS,
                localId = e.id.toString(),
                missingColumn = "owedId",
                missingTargetTable = SyncTables.OWED,
            )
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
            direction = com.spendtrack.app.data.local.parseEnumStrict<OwedDirection>(dto.direction, "settlement_allocations.direction"),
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
        val cardSyncId = mapper.resolveOptionalSyncId(SyncTables.ACCOUNTS, e.cardAccountId)
            ?: return MappedPushRow.Deferred(
                table = SyncTables.CARD_PAYMENTS,
                localId = e.id.toString(),
                missingColumn = "cardAccountId",
                missingTargetTable = SyncTables.ACCOUNTS,
            )
        val sourceSyncId = if (e.sourceAccountId > 0L) {
            mapper.resolveSyncId(SyncTables.ACCOUNTS, e.sourceAccountId)
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.CARD_PAYMENTS,
                    localId = e.id.toString(),
                    missingColumn = "sourceAccountId",
                    missingTargetTable = SyncTables.ACCOUNTS,
                )
        } else {
            null
        }
        val txSyncId = if (e.transactionId != null && e.transactionId > 0L) {
            mapper.resolveSyncId(SyncTables.TRANSACTIONS, e.transactionId)
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.CARD_PAYMENTS,
                    localId = e.id.toString(),
                    missingColumn = "transactionId",
                    missingTargetTable = SyncTables.TRANSACTIONS,
                )
        } else {
            null
        }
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
        val sourceId = dto.sourceAccountSyncId?.let {
            mapper.resolveLocalId(SyncTables.ACCOUNTS, it) ?: return null
        } ?: 0L
        val txId = dto.transactionSyncId?.let {
            mapper.resolveLocalId(SyncTables.TRANSACTIONS, it) ?: return null
        }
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
        val categorySyncId = mapper.resolveOptionalSyncId(SyncTables.CATEGORIES, e.categoryId)
            ?: return MappedPushRow.Deferred(
                table = SyncTables.BUDGETS,
                localId = e.id.toString(),
                missingColumn = "categoryId",
                missingTargetTable = SyncTables.CATEGORIES,
            )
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
        val scheduleSyncId = mapper.resolveOptionalSyncId(SyncTables.RECURRING_TRANSACTIONS, e.scheduleId)
            ?: return MappedPushRow.Deferred(
                table = SyncTables.RECURRING_OCCURRENCES,
                localId = e.id.toString(),
                missingColumn = "scheduleId",
                missingTargetTable = SyncTables.RECURRING_TRANSACTIONS,
            )
        val txSyncId = mapper.resolveOptionalSyncId(SyncTables.TRANSACTIONS, e.transactionId)
            ?: return MappedPushRow.Deferred(
                table = SyncTables.RECURRING_OCCURRENCES,
                localId = e.id.toString(),
                missingColumn = "transactionId",
                missingTargetTable = SyncTables.TRANSACTIONS,
            )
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
                ?: return MappedPushRow.Deferred(
                    table = SyncTables.MERCHANT_RULES,
                    localId = e.normalizedMerchant,
                    missingColumn = "categoryId",
                    missingTargetTable = SyncTables.CATEGORIES,
                )
        } else {
            null
        }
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
    ): MerchantRuleEntity? {
        val categoryId = dto.categorySyncId?.let {
            mapper.resolveLocalId(SyncTables.CATEGORIES, it) ?: return null
        } ?: 0L
        return MerchantRuleEntity(
            normalizedMerchant = dto.normalizedMerchant,
            categoryId = categoryId,
            defaultType = com.spendtrack.app.data.local.parseEnumStrict<TransactionType>(dto.defaultType, "merchant_rules.default_type"),
            matchCount = dto.matchCount,
            lastUpdatedAt = dto.lastUpdatedAt,
            syncId = dto.syncId,
            syncStatus = syncStatus,
            updatedAt = dto.updatedAt,
            serverUpdatedAt = dto.serverUpdatedAt,
            deletedAt = dto.deletedAt,
        )
    }
}
