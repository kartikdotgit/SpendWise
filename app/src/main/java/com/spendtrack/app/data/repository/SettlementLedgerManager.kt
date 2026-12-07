package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.affectsAccountBalance
import com.spendtrack.app.sync.*
import com.spendtrack.app.ui.formatIndianTrimmedMoney
import com.spendtrack.app.ui.ledger.EligibleSettlementTransaction
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import com.spendtrack.app.ui.ledger.SettlementTransactionMatcher
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

internal data class ReversedSettlementSummary(
    val hadAnyLink: Boolean,
    val hadAffectedBalanceAllocation: Boolean,
    val restoredSourceTransactionIds: Set<Long>,
)

data class SettlementRoundOffResult(
    val cashTransactionId: Long?,
    val roundOffTransactionId: Long?,
    val settlementGroupId: String?,
)

enum class SettlementDeleteMode {
    STANDARD,
    LINKED_SINGLE,
    PAIR_ALLOW_BOTH_OR_SELECTED,
    PAIR_ATOMIC_ONLY,
}

data class SettlementDeletePolicy(
    val mode: SettlementDeleteMode,
    val pairedSibling: TransactionEntity?,
    val isOverpaymentPair: Boolean,
)

data class SettleUpRoundOffUiState(
    val diffPaise: Long,
    val differsFromPending: Boolean,
    val isOverpayment: Boolean,
    val effectiveToggleEnabled: Boolean,
    val isToggleLocked: Boolean,
    val isSmallDiffSuggested: Boolean,
    val showLargeGapWarning: Boolean,
    val isRoundOffExpense: Boolean,
)

object SettlementRoundOffPolicy {
    fun computeSettleUpUiState(
        pendingPaise: Long,
        enteredPaise: Long,
        userToggleEnabled: Boolean,
        isIncoming: Boolean,
    ): SettleUpRoundOffUiState {
        val diffPaise = kotlin.math.abs(enteredPaise - pendingPaise)
        val differsFromPending = enteredPaise > 0L && enteredPaise != pendingPaise
        val isOverpayment = enteredPaise > pendingPaise
        val effectiveToggleEnabled = if (!differsFromPending) false else if (isOverpayment) true else userToggleEnabled
        val isSmallDiffSuggested = differsFromPending && diffPaise <= SettlementLedgerManager.QUICK_CLOSE_MAX_PAISE
        val showLargeGapWarning = differsFromPending && effectiveToggleEnabled && diffPaise > SettlementLedgerManager.LARGE_ROUNDOFF_WARNING_PAISE
        val isRoundOffExpense = if (isIncoming) enteredPaise < pendingPaise else enteredPaise > pendingPaise
        return SettleUpRoundOffUiState(
            diffPaise = diffPaise,
            differsFromPending = differsFromPending,
            isOverpayment = isOverpayment,
            effectiveToggleEnabled = effectiveToggleEnabled,
            isToggleLocked = isOverpayment,
            isSmallDiffSuggested = isSmallDiffSuggested,
            showLargeGapWarning = showLargeGapWarning,
            isRoundOffExpense = isRoundOffExpense,
        )
    }

    fun isOverpaymentSettlementPair(
        tx: TransactionEntity,
        pairedSibling: TransactionEntity?,
    ): Boolean {
        if (pairedSibling == null) return false
        val actual = tx.actualSettledPaise ?: pairedSibling.actualSettledPaise ?: return false
        val pending = tx.originalPendingPaise ?: pairedSibling.originalPendingPaise ?: return false
        return actual > pending
    }

    fun resolveDeletePolicy(
        tx: TransactionEntity,
        allTransactions: List<TransactionEntity>,
        linkedPersonName: String?,
    ): SettlementDeletePolicy {
        val groupId = tx.settlementGroupId?.takeIf { it.isNotBlank() }
        val pairedSibling = groupId?.let { gid ->
            allTransactions.firstOrNull { it.id != tx.id && it.settlementGroupId == gid }
        }
        val isOverpaymentPair = isOverpaymentSettlementPair(tx, pairedSibling)
        val mode = when {
            pairedSibling != null && isOverpaymentPair -> SettlementDeleteMode.PAIR_ATOMIC_ONLY
            pairedSibling != null -> SettlementDeleteMode.PAIR_ALLOW_BOTH_OR_SELECTED
            linkedPersonName != null || tx.isSettlementRoundoff -> SettlementDeleteMode.LINKED_SINGLE
            else -> SettlementDeleteMode.STANDARD
        }
        return SettlementDeletePolicy(
            mode = mode,
            pairedSibling = pairedSibling,
            isOverpaymentPair = isOverpaymentPair,
        )
    }

    fun resolvePersonGroupRoundOffTransactions(
        personOwedIds: Set<Long>,
        personLinkedTxIds: Set<Long>,
        allocations: List<SettlementAllocationEntity>,
        transactions: List<TransactionEntity>,
    ): List<TransactionEntity> {
        val txMap = transactions.associateBy { it.id }
        val knownPersonTxIds = HashSet<Long>(personLinkedTxIds)
        allocations.forEach { alloc ->
            if (alloc.owedId in personOwedIds) {
                knownPersonTxIds += alloc.settlementTransactionId
            }
        }
        val groupIds = knownPersonTxIds.mapNotNullTo(HashSet()) { txId ->
            txMap[txId]?.settlementGroupId?.takeIf { it.isNotBlank() }
        }
        if (groupIds.isEmpty()) return emptyList()
        return transactions.filter { it.isSettlementRoundoff && it.settlementGroupId in groupIds }
    }

    fun applyRoundOffEditRestrictions(
        previous: TransactionEntity,
        editedDescription: String,
        editedDateEpochDay: Long,
    ): TransactionEntity = previous.copy(
        description = editedDescription.trim(),
        dateEpochDay = editedDateEpochDay,
    )
}

/**
 * Collaborator owning Personal Ledger settlements, FIFO allocations, net settlements,
 * square-offs, and transaction-to-settlement linking/unlinking.
 */
internal class SettlementLedgerManager(
    private val database: SpendTrackDatabase,
    private val ensurePerson: suspend (String) -> Unit,
    private val normalizePersonName: (String) -> String,
    private val onBalanceHistoryChanged: suspend (Long?, Long) -> Unit,
) {

    suspend fun settleOwed(
        owedId: Long,
        amountPaise: Long,
        accountId: Long,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
    ): Long = database.withTransaction {
        val owed = database.owed().getById(owedId) ?: error("Owed record not found")
        require(!owed.isSettlement && owed.linkedTransactionId == null) {
            "Linked settlement entries cannot be settled directly"
        }
        require(amountPaise > 0) { "Settlement amount must be positive" }
        require(amountPaise <= owed.amountPaise) { "Settlement amount ($amountPaise) cannot exceed outstanding balance (${owed.amountPaise})" }
        val account = database.accounts().getById(accountId) ?: error("Account not found")

        val isIncoming = owed.direction == OwedDirection.OWED_TO_ME
        val transactionType = if (isIncoming) TransactionType.INCOME else TransactionType.EXPENSE
        require(SliceAccountPolicy.canReceiveTransaction(account, transactionType, isSystemInterest = false)) {
            "Slice Atom pockets cannot be used for external settlements"
        }

        val delta = when {
            account.isCreditCard && isIncoming -> -amountPaise
            account.isCreditCard -> amountPaise
            isIncoming -> amountPaise
            else -> -amountPaise
        }

        val desc = when {
            settlementNote.isNotBlank() -> settlementNote
            isIncoming -> "Settlement from ${owed.personName}${if (owed.note.isNotBlank()) ": ${owed.note}" else ""}"
            else -> "Settlement to ${owed.personName}${if (owed.note.isNotBlank()) ": ${owed.note}" else ""}"
        }

        val existingLinked = if (owed.sourceTransactionId != null) {
            database.transactions().getByOriginalExpenseId(owed.sourceTransactionId)
                .firstOrNull { it.dateEpochDay == dateEpochDay && it.amountPaise == amountPaise && it.accountId == accountId && it.description == desc }
        } else null

        val txId = if (existingLinked != null) {
            existingLinked.id
        } else {
            val transaction = TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = desc,
                amountPaise = amountPaise,
                categoryId = 0L,
                accountId = accountId,
                type = transactionType,
                isExcludedFromCalculations = true,
                originalExpenseId = owed.sourceTransactionId
            )
            val newId = database.transactions().insert(transaction)
            notifySyncMutation(SyncTables.TRANSACTIONS)
            database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise + delta))
            newId
        }

        val originalAmt = if (owed.originalAmountPaise > 0L) owed.originalAmountPaise else owed.amountPaise
        val newRepaid = owed.repaidAmountPaise + amountPaise
        val remaining = (owed.amountPaise - amountPaise).coerceAtLeast(0L)

        database.updateSyncedOwed(owed.copy(amountPaise = remaining, originalAmountPaise = originalAmt, repaidAmountPaise = newRepaid))
        onBalanceHistoryChanged(accountId, dateEpochDay)
        txId
    }

    suspend fun settleOwed(owed: OwedEntity, amountPaise: Long) = database.withTransaction {
        val accounts = database.accounts().observeAll().first()
        val defaultAccount = accounts.firstOrNull { !it.isCreditCard && !it.isSliceAtom }
            ?: accounts.firstOrNull { !it.isSliceAtom }
        if (defaultAccount != null) {
            settleOwed(owed.id, amountPaise, defaultAccount.id)
        } else {
            val remaining = (owed.amountPaise - amountPaise).coerceAtLeast(0)
            if (remaining == 0L) database.smartDeleteOwed(owed) else database.updateSyncedOwed(owed.copy(amountPaise = remaining))
        }
    }

    private suspend fun getOwedForNormalizedPerson(normalizedKey: String): List<OwedEntity> {
        val compactKey = normalizedKey.replace(" ", "")
        return database.owed().getByCompactPersonName(compactKey).filter {
            normalizePersonName(it.personName) == normalizedKey
        }
    }

    private suspend fun loadSourceTxDates(entries: List<OwedEntity>): Map<Long, Long> {
        val ids = entries.mapNotNull { it.sourceTransactionId }.distinct()
        if (ids.isEmpty()) return emptyMap()
        return database.transactions().getEpochDaysByIds(ids).associate { it.id to it.dateEpochDay }
    }

    suspend fun settlePersonNet(
        normalizedPersonName: String,
        amountPaise: Long,
        accountId: Long,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
    ): Long = database.withTransaction {
        require(amountPaise > 0L) { "Settlement amount must be positive" }
        val account = database.accounts().getById(accountId) ?: error("Account not found")
        val targetKey = normalizePersonName(normalizedPersonName)
        val allPersonEntries = getOwedForNormalizedPerson(targetKey)
        val openEntries = allPersonEntries.filter {
            !it.isSettlement && it.linkedTransactionId == null && it.amountPaise > 0L
        }
        val netSigned = PersonalLedgerCalculator.consolidateByPerson(allPersonEntries)
            .firstOrNull()?.netSignedPaise ?: 0L
        require(netSigned != 0L) { "Person balance is already settled" }
        val absNet = kotlin.math.abs(netSigned)
        require(amountPaise <= absNet) { "Settlement amount ($amountPaise) cannot exceed net balance ($absNet)" }

        val isIncoming = netSigned > 0L
        val displayName = database.people().getByNormalizedName(targetKey)?.name?.trim()?.takeIf { it.isNotBlank() }
            ?: allPersonEntries.firstOrNull { it.personName.isNotBlank() }?.personName?.trim()
            ?: normalizedPersonName
        val transactionType = if (isIncoming) TransactionType.INCOME else TransactionType.EXPENSE
        require(SliceAccountPolicy.canReceiveTransaction(account, transactionType, isSystemInterest = false)) {
            "Slice Atom pockets cannot be used for external settlements"
        }
        val delta = when {
            account.isCreditCard && isIncoming -> -amountPaise
            account.isCreditCard -> amountPaise
            isIncoming -> amountPaise
            else -> -amountPaise
        }
        val desc = when {
            settlementNote.isNotBlank() -> settlementNote
            isIncoming -> "Net Settlement from $displayName"
            else -> "Net Settlement to $displayName"
        }

        val txId = database.transactions().insert(
            TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = desc,
                amountPaise = amountPaise,
                categoryId = 0L,
                accountId = accountId,
                type = transactionType,
                isExcludedFromCalculations = true,
                keepInAccountBalance = true,
            )
        )
        notifySyncMutation(SyncTables.TRANSACTIONS)
        database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise + delta))

        val majorityDirection = if (isIncoming) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE
        val minorityDirection = if (isIncoming) OwedDirection.I_OWE else OwedDirection.OWED_TO_ME
        val txDatesById = loadSourceTxDates(openEntries)
        val offsetTotal = offsetOpenMinorityEntries(
            openEntries = openEntries,
            minorityDirection = minorityDirection,
            settlementTxId = txId,
            personName = displayName,
            dateEpochDay = dateEpochDay,
            affectedAccountBalance = true,
        )
        val totalReduction = offsetTotal + amountPaise
        val allocated = allocateOpenMajorityEntriesFifo(
            openEntries = openEntries,
            majorityDirection = majorityDirection,
            budgetPaise = totalReduction,
            settlementTxId = txId,
            personName = displayName,
            dateEpochDay = dateEpochDay,
            affectedAccountBalance = true,
            txDatesById = txDatesById,
        )
        val remainingReduction = (totalReduction - allocated).coerceAtLeast(0L)
        if (remainingReduction > 0L) {
            database.owed().insert(
                OwedEntity(
                    personName = displayName,
                    amountPaise = 0L,
                    direction = majorityDirection,
                    note = desc,
                    originalAmountPaise = remainingReduction,
                    repaidAmountPaise = remainingReduction,
                    isSettlement = true,
                    dateEpochDay = dateEpochDay
                )
            )
            notifySyncMutation(SyncTables.OWED)
        }

        onBalanceHistoryChanged(accountId, dateEpochDay)
        txId
    }

    internal suspend fun ensureSystemRoundOffCategories() {
        ensureRoundOffCategory(isIncome = false)
        ensureRoundOffCategory(isIncome = true)
    }

    private suspend fun ensureRoundOffCategory(isIncome: Boolean): CategoryEntity {
        val existing = database.categories().findByNameAndType(SETTLEMENT_ROUNDOFF_CATEGORY_NAME, isIncome)
        if (existing != null) {
            val expectedKey = DefaultCategoryKeys.externalKeyFor(SETTLEMENT_ROUNDOFF_CATEGORY_NAME, isIncome)
            return if (!existing.isSystemCategory || existing.isDisabled || existing.externalKey != expectedKey) {
                val upgraded = existing.copy(isSystemCategory = true, isDisabled = false, externalKey = expectedKey)
                database.updateSyncedCategory(upgraded)
                upgraded
            } else {
                existing
            }
        }
        val entity = CategoryEntity(
            name = SETTLEMENT_ROUNDOFF_CATEGORY_NAME,
            isIncomeCategory = isIncome,
            isSystemFallback = false,
            isSystemCategory = true,
            isDisabled = false,
            recordAsIncome = true,
            externalKey = DefaultCategoryKeys.externalKeyFor(SETTLEMENT_ROUNDOFF_CATEGORY_NAME, isIncome),
        )
        val id = database.categories().insert(entity)
        notifySyncMutation(SyncTables.CATEGORIES)
        return entity.copy(id = id)
    }

    /**
     * Closes a person's pending balance to ₹0 with optional round-off or zero-cash write-off.
     * Supports all 6 accounting cases (friend owes me / I owe friend x underpayment / zero-cash / overpayment)
     * while guaranteeing the non-cash round-off entry never alters any wallet balance.
     */
    suspend fun settlePersonWithRoundOff(
        normalizedPersonName: String,
        actualAmountPaise: Long,
        accountId: Long?,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
    ): SettlementRoundOffResult = database.withTransaction {
        require(actualAmountPaise >= 0L) { "Settlement amount cannot be negative" }
        val targetKey = normalizePersonName(normalizedPersonName)
        val allPersonEntries = getOwedForNormalizedPerson(targetKey)
        val netSigned = PersonalLedgerCalculator.consolidateByPerson(allPersonEntries)
            .firstOrNull()?.netSignedPaise ?: 0L
        require(netSigned != 0L) { "Person balance is already settled" }
        val originalPending = kotlin.math.abs(netSigned)

        if (actualAmountPaise == originalPending) {
            val chosenAccountId = requireNotNull(accountId) { "Choose an account for payment" }
            val txId = settlePersonNet(
                normalizedPersonName = normalizedPersonName,
                amountPaise = actualAmountPaise,
                accountId = chosenAccountId,
                dateEpochDay = dateEpochDay,
                settlementNote = settlementNote,
            )
            return@withTransaction SettlementRoundOffResult(
                cashTransactionId = txId,
                roundOffTransactionId = null,
                settlementGroupId = null,
            )
        }

        if (actualAmountPaise > 0L) {
            requireNotNull(accountId) { "Choose an account for payment" }
        } else {
            require(originalPending <= QUICK_CLOSE_MAX_PAISE) {
                "Zero-cash write-off is only allowed for balances up to ₹10"
            }
        }

        val isIncoming = netSigned > 0L
        val displayName = database.people().getByNormalizedName(targetKey)?.name?.trim()?.takeIf { it.isNotBlank() }
            ?: allPersonEntries.firstOrNull { it.personName.isNotBlank() }?.personName?.trim()
            ?: normalizedPersonName
        val openEntries = allPersonEntries.filter {
            !it.isSettlement && it.linkedTransactionId == null && it.amountPaise > 0L
        }
        val txDatesById = loadSourceTxDates(openEntries)
        val majorityDirection = if (isIncoming) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE
        val minorityDirection = if (isIncoming) OwedDirection.I_OWE else OwedDirection.OWED_TO_ME
        val groupId = if (actualAmountPaise > 0L) UUID.randomUUID().toString() else null

        var cashTxId: Long? = null
        var remainingToAllocate = originalPending
        var minorityOffsetApplied = false

        if (actualAmountPaise > 0L) {
            val insertedCashId = insertCashSettlementEntry(
                accountId = requireNotNull(accountId),
                dateEpochDay = dateEpochDay,
                description = if (settlementNote.isNotBlank()) settlementNote.trim()
                else if (isIncoming) "Net Settlement from $displayName"
                else "Net Settlement to $displayName",
                actualAmountPaise = actualAmountPaise,
                originalPendingPaise = originalPending,
                isIncoming = isIncoming,
                groupId = requireNotNull(groupId),
                originalExpenseId = null,
            )
            cashTxId = insertedCashId

            val offsetTotal = offsetOpenMinorityEntries(
                openEntries = openEntries,
                minorityDirection = minorityDirection,
                settlementTxId = insertedCashId,
                personName = displayName,
                dateEpochDay = dateEpochDay,
                affectedAccountBalance = true,
            )
            minorityOffsetApplied = true

            val cashCoveredNet = minOf(actualAmountPaise, originalPending)
            val allocatedMajority = allocateOpenMajorityEntriesFifo(
                openEntries = openEntries,
                majorityDirection = majorityDirection,
                budgetPaise = offsetTotal + cashCoveredNet,
                settlementTxId = insertedCashId,
                personName = displayName,
                dateEpochDay = dateEpochDay,
                affectedAccountBalance = true,
                txDatesById = txDatesById,
            )
            remainingToAllocate = (originalPending - cashCoveredNet).coerceAtLeast(0L)
            if (allocatedMajority < offsetTotal + cashCoveredNet) {
                val unbacked = (offsetTotal + cashCoveredNet) - allocatedMajority
                // Fallback only if legacy unlinked settlement rows existed without open IOUs.
                val existingIouRemaining = openEntries.count { it.direction == majorityDirection }
                if (existingIouRemaining == 0 && unbacked > 0L) {
                    database.owed().insert(
                        OwedEntity(
                            personName = displayName,
                            amountPaise = 0L,
                            direction = majorityDirection,
                            note = if (settlementNote.isNotBlank()) settlementNote.trim()
                            else if (isIncoming) "Net Settlement from $displayName"
                            else "Net Settlement to $displayName",
                            originalAmountPaise = unbacked,
                            repaidAmountPaise = unbacked,
                            isSettlement = true,
                            dateEpochDay = dateEpochDay,
                        )
                    )
                }
            }
        }

        val roundOffTxId = insertRoundOffEntry(
            displayName = displayName,
            dateEpochDay = dateEpochDay,
            isIncoming = isIncoming,
            originalPendingPaise = originalPending,
            actualSettledPaise = actualAmountPaise,
            groupId = groupId,
        )

        if (actualAmountPaise == 0L || actualAmountPaise < originalPending) {
            val offsetTotal = if (!minorityOffsetApplied) {
                offsetOpenMinorityEntries(
                    openEntries = openEntries,
                    minorityDirection = minorityDirection,
                    settlementTxId = roundOffTxId,
                    personName = displayName,
                    dateEpochDay = dateEpochDay,
                    affectedAccountBalance = false,
                )
            } else {
                0L
            }
            val refreshedEntries = database.owed().observeAll().first().filter {
                normalizePersonName(it.personName) == targetKey &&
                    !it.isSettlement &&
                    it.linkedTransactionId == null &&
                    it.amountPaise > 0L
            }
            allocateOpenMajorityEntriesFifo(
                openEntries = refreshedEntries,
                majorityDirection = majorityDirection,
                budgetPaise = offsetTotal + remainingToAllocate,
                settlementTxId = roundOffTxId,
                personName = displayName,
                dateEpochDay = dateEpochDay,
                affectedAccountBalance = false,
                txDatesById = txDatesById,
            )
        }

        if (actualAmountPaise > 0L && accountId != null) {
            onBalanceHistoryChanged(accountId, dateEpochDay)
        }
        SettlementRoundOffResult(
            cashTransactionId = cashTxId,
            roundOffTransactionId = roundOffTxId,
            settlementGroupId = groupId,
        )
    }

    /**
     * Settles a single [OwedEntity] to ₹0 with optional round-off or zero-cash write-off.
     */
    suspend fun settleOwedWithRoundOff(
        owedId: Long,
        actualAmountPaise: Long,
        accountId: Long?,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
    ): SettlementRoundOffResult = database.withTransaction {
        require(actualAmountPaise >= 0L) { "Settlement amount cannot be negative" }
        val owed = database.owed().getById(owedId) ?: error("Owed record not found")
        require(!owed.isSettlement && owed.linkedTransactionId == null) {
            "Linked settlement entries cannot be settled directly"
        }
        require(owed.amountPaise > 0L) { "Owed entry is already settled" }
        val originalPending = owed.amountPaise

        if (actualAmountPaise == originalPending) {
            val chosenAccountId = requireNotNull(accountId) { "Choose an account for payment" }
            val txId = settleOwed(owedId, actualAmountPaise, chosenAccountId, dateEpochDay, settlementNote)
            return@withTransaction SettlementRoundOffResult(
                cashTransactionId = txId,
                roundOffTransactionId = null,
                settlementGroupId = null,
            )
        }

        if (actualAmountPaise > 0L) {
            requireNotNull(accountId) { "Choose an account for payment" }
        } else {
            require(originalPending <= QUICK_CLOSE_MAX_PAISE) {
                "Zero-cash write-off is only allowed for balances up to ₹10"
            }
        }

        val isIncoming = owed.direction == OwedDirection.OWED_TO_ME
        val displayName = owed.personName.trim().ifBlank { "Person" }
        val groupId = if (actualAmountPaise > 0L) UUID.randomUUID().toString() else null
        var cashTxId: Long? = null

        if (actualAmountPaise > 0L) {
            val insertedCashId = insertCashSettlementEntry(
                accountId = requireNotNull(accountId),
                dateEpochDay = dateEpochDay,
                description = when {
                    settlementNote.isNotBlank() -> settlementNote.trim()
                    isIncoming -> "Settlement from $displayName${if (owed.note.isNotBlank()) ": ${owed.note}" else ""}"
                    else -> "Settlement to $displayName${if (owed.note.isNotBlank()) ": ${owed.note}" else ""}"
                },
                actualAmountPaise = actualAmountPaise,
                originalPendingPaise = originalPending,
                isIncoming = isIncoming,
                groupId = requireNotNull(groupId),
                originalExpenseId = owed.sourceTransactionId,
            )
            cashTxId = insertedCashId
            val cashApplied = minOf(actualAmountPaise, originalPending)
            database.settlementAllocations().insert(
                SettlementAllocationEntity(
                    settlementTransactionId = insertedCashId,
                    owedId = owed.id,
                    appliedPaise = cashApplied,
                    personName = displayName,
                    direction = owed.direction,
                    dateEpochDay = dateEpochDay,
                    affectedAccountBalance = true,
                )
            )
        }

        val roundOffTxId = insertRoundOffEntry(
            displayName = displayName,
            dateEpochDay = dateEpochDay,
            isIncoming = isIncoming,
            originalPendingPaise = originalPending,
            actualSettledPaise = actualAmountPaise,
            groupId = groupId,
        )

        if (actualAmountPaise < originalPending) {
            val roundOffApplied = originalPending - actualAmountPaise
            database.settlementAllocations().insert(
                SettlementAllocationEntity(
                    settlementTransactionId = roundOffTxId,
                    owedId = owed.id,
                    appliedPaise = roundOffApplied,
                    personName = displayName,
                    direction = owed.direction,
                    dateEpochDay = dateEpochDay,
                    affectedAccountBalance = false,
                )
            )
        }

        val orig = if (owed.originalAmountPaise > 0L) owed.originalAmountPaise else originalPending
        database.updateSyncedOwed(
            owed.copy(
                amountPaise = 0L,
                originalAmountPaise = orig,
                repaidAmountPaise = owed.repaidAmountPaise + originalPending,
            )
        )

        if (actualAmountPaise > 0L && accountId != null) {
            onBalanceHistoryChanged(accountId, dateEpochDay)
        }
        SettlementRoundOffResult(
            cashTransactionId = cashTxId,
            roundOffTransactionId = roundOffTxId,
            settlementGroupId = groupId,
        )
    }

    private suspend fun insertCashSettlementEntry(
        accountId: Long,
        dateEpochDay: Long,
        description: String,
        actualAmountPaise: Long,
        originalPendingPaise: Long,
        isIncoming: Boolean,
        groupId: String,
        originalExpenseId: Long?,
    ): Long {
        val account = database.accounts().getById(accountId) ?: error("Account not found")
        val cashType = if (isIncoming) TransactionType.INCOME else TransactionType.EXPENSE
        require(SliceAccountPolicy.canReceiveTransaction(account, cashType, isSystemInterest = false)) {
            "Slice Atom pockets cannot be used for external settlements"
        }
        val delta = when {
            account.isCreditCard && isIncoming -> -actualAmountPaise
            account.isCreditCard -> actualAmountPaise
            isIncoming -> actualAmountPaise
            else -> -actualAmountPaise
        }
        val insertedCashId = database.transactions().insert(
            TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = description,
                amountPaise = actualAmountPaise,
                categoryId = 0L,
                accountId = account.id,
                type = cashType,
                isExcludedFromCalculations = true,
                originalExpenseId = originalExpenseId,
                recordAsIncome = false,
                keepInAccountBalance = true,
                settlementGroupId = groupId,
                isSettlementRoundoff = false,
                affectsWalletBalance = true,
                originalPendingPaise = originalPendingPaise,
                actualSettledPaise = actualAmountPaise,
            )
        )
        notifySyncMutation(SyncTables.TRANSACTIONS)
        database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise + delta))
        return insertedCashId
    }

    private suspend fun insertRoundOffEntry(
        displayName: String,
        dateEpochDay: Long,
        isIncoming: Boolean,
        originalPendingPaise: Long,
        actualSettledPaise: Long,
        groupId: String?,
    ): Long {
        val diffPaise = kotlin.math.abs(actualSettledPaise - originalPendingPaise)
        val isRoundOffIncome = if (isIncoming) {
            actualSettledPaise > originalPendingPaise
        } else {
            actualSettledPaise < originalPendingPaise
        }
        val roundOffCategory = ensureRoundOffCategory(isIncome = isRoundOffIncome)
        val roundOffDesc = if (actualSettledPaise == 0L) {
            buildZeroCashWriteOffNote(originalPendingPaise, displayName)
        } else {
            buildRoundOffNoteWithPayment(originalPendingPaise, actualSettledPaise, displayName, diffPaise)
        }
        return database.transactions().insert(
            TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = roundOffDesc,
                amountPaise = diffPaise,
                categoryId = roundOffCategory.id,
                accountId = 0L,
                type = if (isRoundOffIncome) TransactionType.INCOME else TransactionType.EXPENSE,
                isExcludedFromCalculations = false,
                recordAsIncome = true,
                keepInAccountBalance = false,
                settlementGroupId = groupId,
                isSettlementRoundoff = true,
                affectsWalletBalance = false,
                originalPendingPaise = originalPendingPaise,
                actualSettledPaise = actualSettledPaise,
            )
        ).also { notifySyncMutation(SyncTables.TRANSACTIONS) }
    }

    private suspend fun offsetOpenMinorityEntries(
        openEntries: List<OwedEntity>,
        minorityDirection: OwedDirection,
        settlementTxId: Long,
        personName: String,
        dateEpochDay: Long,
        affectedAccountBalance: Boolean,
    ): Long {
        var offsetTotal = 0L
        for (entry in openEntries.filter { it.direction == minorityDirection && it.amountPaise > 0L }.sortedBy { it.id }) {
            val applied = entry.amountPaise
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else applied
            database.updateSyncedOwed(
                entry.copy(
                    amountPaise = 0L,
                    originalAmountPaise = orig,
                    repaidAmountPaise = entry.repaidAmountPaise + applied,
                )
            )
            database.settlementAllocations().insert(
                SettlementAllocationEntity(
                    settlementTransactionId = settlementTxId,
                    owedId = entry.id,
                    appliedPaise = applied,
                    personName = personName,
                    direction = entry.direction,
                    dateEpochDay = dateEpochDay,
                    affectedAccountBalance = affectedAccountBalance,
                )
            )
            notifySyncMutation(SyncTables.SETTLEMENT_ALLOCATIONS)
            offsetTotal += applied
        }
        return offsetTotal
    }

    private suspend fun allocateOpenMajorityEntriesFifo(
        openEntries: List<OwedEntity>,
        majorityDirection: OwedDirection,
        budgetPaise: Long,
        settlementTxId: Long,
        personName: String,
        dateEpochDay: Long,
        affectedAccountBalance: Boolean,
        txDatesById: Map<Long, Long>,
    ): Long {
        var remaining = budgetPaise
        var allocated = 0L
        val sortedMajority = openEntries
            .filter { it.direction == majorityDirection && it.amountPaise > 0L }
            .sortedWith(
                compareBy<OwedEntity> { it.dateEpochDay ?: it.sourceTransactionId?.let { src -> txDatesById[src] } ?: Long.MAX_VALUE }
                    .thenBy { it.id }
            )
        for (entry in sortedMajority) {
            if (remaining <= 0L) break
            val deduct = minOf(entry.amountPaise, remaining)
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            val nextRepaid = entry.repaidAmountPaise + deduct
            val nextAmount = (orig - nextRepaid).coerceAtLeast(0L)
            database.updateSyncedOwed(
                entry.copy(
                    amountPaise = nextAmount,
                    originalAmountPaise = orig,
                    repaidAmountPaise = nextRepaid,
                )
            )
            database.settlementAllocations().insert(
                SettlementAllocationEntity(
                    settlementTransactionId = settlementTxId,
                    owedId = entry.id,
                    appliedPaise = deduct,
                    personName = personName,
                    direction = majorityDirection,
                    dateEpochDay = dateEpochDay,
                    affectedAccountBalance = affectedAccountBalance,
                )
            )
            notifySyncMutation(SyncTables.SETTLEMENT_ALLOCATIONS)
            allocated += deduct
            remaining -= deduct
        }
        return allocated
    }

    suspend fun squareOffPersonBalances(normalizedPersonName: String): Int = database.withTransaction {
        val targetKey = normalizedPersonName.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val allPersonEntries = database.owed().observeAll().first().filter {
            it.personName.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ") == targetKey
        }
        val hasLinkedSettlements = allPersonEntries.any { it.isSettlement || it.linkedTransactionId != null } ||
            database.settlementAllocations().getAll().any { normalizePersonName(it.personName) == targetKey }
        require(!hasLinkedSettlements) {
            "Square off is unavailable when linked settlements exist for this person"
        }
        val openEntries = allPersonEntries.filter { it.amountPaise > 0L }
        val owedToMe = openEntries.filter { it.direction == OwedDirection.OWED_TO_ME }.sumOf { it.amountPaise }
        val iOwe = openEntries.filter { it.direction == OwedDirection.I_OWE }.sumOf { it.amountPaise }
        require(owedToMe > 0L && owedToMe == iOwe) {
            "Square off is only available when equal pending amounts are owed to you and by you"
        }

        for (entry in openEntries) {
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            database.updateSyncedOwed(
                entry.copy(
                    amountPaise = 0L,
                    originalAmountPaise = orig,
                    repaidAmountPaise = entry.repaidAmountPaise + entry.amountPaise
                )
            )
        }
        openEntries.size
    }

    internal suspend fun reverseSettlementAllocationsForTransaction(transactionId: Long): ReversedSettlementSummary {
        val allocations = database.settlementAllocations().getByTransactionId(transactionId)
        val legacyLinked = database.owed().getByLinkedTransactionId(transactionId)
        if (allocations.isEmpty() && legacyLinked == null) {
            return ReversedSettlementSummary(false, false, emptySet())
        }
        val restoredSources = hashSetOf<Long>()
        var affectedBalance = false
        for (alloc in allocations) {
            if (alloc.affectedAccountBalance) affectedBalance = true
            database.owed().getById(alloc.owedId)?.let { owed ->
                owed.sourceTransactionId?.let { restoredSources += it }
                val nextRepaid = (owed.repaidAmountPaise - alloc.appliedPaise).coerceAtLeast(0L)
                val orig = if (owed.originalAmountPaise > 0L) owed.originalAmountPaise
                else (owed.amountPaise + owed.repaidAmountPaise)
                val nextAmount = (orig - nextRepaid).coerceAtLeast(0L)
                database.updateSyncedOwed(
                    owed.copy(
                        amountPaise = nextAmount,
                        originalAmountPaise = orig,
                        repaidAmountPaise = nextRepaid
                    )
                )
            }
        }
        if (allocations.isNotEmpty()) {
            database.smartDeleteSettlementAllocationsByTransaction(transactionId)
        }
        if (legacyLinked != null) {
            database.smartDeleteOwedByLinkedTransaction(transactionId)
        }
        return ReversedSettlementSummary(
            hadAnyLink = true,
            hadAffectedBalanceAllocation = affectedBalance,
            restoredSourceTransactionIds = restoredSources,
        )
    }

    internal suspend fun allocateSettlementFifo(
        tx: TransactionEntity,
        personName: String,
        targetDirection: OwedDirection,
        affectedAccountBalance: Boolean,
    ): Long? {
        val personKey = normalizePersonName(personName)
        val personEntries = getOwedForNormalizedPerson(personKey).filter {
            !it.isSettlement && it.linkedTransactionId == null
        }
        val txDatesById = loadSourceTxDates(personEntries)
        val minorityDirection = if (targetDirection == OwedDirection.OWED_TO_ME) OwedDirection.I_OWE else OwedDirection.OWED_TO_ME

        var offsetTotal = 0L
        for (entry in personEntries.filter { it.direction == minorityDirection && it.amountPaise > 0L }.sortedBy { it.id }) {
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            val applied = entry.amountPaise
            database.updateSyncedOwed(
                entry.copy(
                    amountPaise = 0L,
                    originalAmountPaise = orig,
                    repaidAmountPaise = entry.repaidAmountPaise + applied
                )
            )
            database.settlementAllocations().insert(
                SettlementAllocationEntity(
                    settlementTransactionId = tx.id,
                    owedId = entry.id,
                    appliedPaise = applied,
                    personName = personName,
                    direction = entry.direction,
                    dateEpochDay = tx.dateEpochDay,
                    affectedAccountBalance = affectedAccountBalance,
                )
            )
            notifySyncMutation(SyncTables.SETTLEMENT_ALLOCATIONS)
            offsetTotal += applied
        }

        var remaining = offsetTotal + tx.amountPaise
        val allocatedSourceIds = mutableListOf<Long>()
        val openMajorityEntries = personEntries
            .filter { it.direction == targetDirection && it.amountPaise > 0L }
            .sortedWith(
                compareBy<OwedEntity> { it.dateEpochDay ?: it.sourceTransactionId?.let { src -> txDatesById[src] } ?: Long.MAX_VALUE }
                    .thenBy { it.id }
            )
        for (entry in openMajorityEntries) {
            if (remaining <= 0L) break
            val deduct = minOf(entry.amountPaise, remaining)
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            val nextRepaid = entry.repaidAmountPaise + deduct
            val nextAmount = (orig - nextRepaid).coerceAtLeast(0L)
            database.updateSyncedOwed(
                entry.copy(
                    amountPaise = nextAmount,
                    originalAmountPaise = orig,
                    repaidAmountPaise = nextRepaid
                )
            )
            database.settlementAllocations().insert(
                SettlementAllocationEntity(
                    settlementTransactionId = tx.id,
                    owedId = entry.id,
                    appliedPaise = deduct,
                    personName = personName,
                    direction = targetDirection,
                    dateEpochDay = tx.dateEpochDay,
                    affectedAccountBalance = affectedAccountBalance,
                )
            )
            notifySyncMutation(SyncTables.SETTLEMENT_ALLOCATIONS)
            entry.sourceTransactionId?.let { allocatedSourceIds += it }
            remaining -= deduct
        }

        if (remaining > 0L) {
            val note = tx.description.trim().ifBlank {
                if (targetDirection == OwedDirection.OWED_TO_ME) "Excess settlement from $personName"
                else "Advance settlement to $personName"
            }
            database.owed().insert(
                OwedEntity(
                    personName = personName,
                    amountPaise = remaining,
                    direction = minorityDirection,
                    note = note,
                    sourceTransactionId = null,
                    originalAmountPaise = remaining,
                    repaidAmountPaise = 0L,
                    linkedTransactionId = tx.id,
                    isSettlement = true,
                    dateEpochDay = tx.dateEpochDay,
                )
            )
        }
        return allocatedSourceIds.distinct().singleOrNull() ?: allocatedSourceIds.firstOrNull()
    }

    suspend fun linkTransactionToSettlement(
        transactionId: Long,
        personId: Long,
        excludeFromCalculations: Boolean = true,
    ): Long = database.withTransaction {
        linkTransactionToSettlementInternal(transactionId, personId, excludeFromCalculations)
    }

    internal suspend fun linkTransactionToSettlementInternal(
        transactionId: Long,
        personId: Long,
        excludeFromCalculations: Boolean,
    ): Long {
        val tx = database.transactions().getById(transactionId)
            ?: throw IllegalArgumentException("Transaction not found")
        require(tx.type != TransactionType.TRANSFER) {
            "Transfer transactions cannot be linked to a Personal Ledger settlement"
        }
        require(!tx.isLoanRepayment) {
            "Loan repayment transactions cannot be linked to a Personal Ledger settlement"
        }
        require(tx.amountPaise > 0L) {
            "Transaction amount must be positive"
        }
        val person = database.people().getById(personId)
            ?: throw IllegalArgumentException("Person not found")

        val existingAllocations = database.settlementAllocations().getByTransactionId(transactionId)
        val existingLink = database.owed().getByLinkedTransactionId(transactionId)
        val existingLinkedPerson = existingAllocations.firstOrNull()?.personName ?: existingLink?.personName
        if (existingLinkedPerson != null) {
            if (normalizePersonName(existingLinkedPerson) == person.normalizedName) {
                if (tx.isExcludedFromCalculations != excludeFromCalculations || tx.keepInAccountBalance) {
                database.updateSyncedTransaction(
                        tx.copy(
                            isExcludedFromCalculations = excludeFromCalculations,
                            keepInAccountBalance = false,
                            recordAsIncome = if (tx.type == TransactionType.INCOME) false else tx.recordAsIncome,
                        )
                    )
                }
                return existingAllocations.firstOrNull()?.id ?: existingLink?.id ?: tx.id
            }
            throw IllegalArgumentException("Transaction is already linked to $existingLinkedPerson")
        }

        val allOwed = database.owed().observeAll().first()
        val personEntries = allOwed.filter {
            normalizePersonName(it.personName) == person.normalizedName
        }
        val summary = PersonalLedgerCalculator.consolidateByPerson(personEntries).firstOrNull()
        require(summary != null && summary.netDirection != null && summary.netAmountPaise > 0L) {
            "${person.name} has no open balance to settle"
        }
        val requiredTxType = SettlementTransactionMatcher.requiredTransactionTypeForDirection(summary.netDirection)
        require(tx.type == requiredTxType) {
            if (summary.netDirection == OwedDirection.OWED_TO_ME) {
                "Direction mismatch: ${person.name} owes you, so only Income transactions can be linked"
            } else {
                "Direction mismatch: you owe ${person.name}, so only Expense transactions can be linked"
            }
        }

        val wasAlreadyAppliedToBalance = affectsAccountBalance(tx)
        val singleSourceExpenseId = allocateSettlementFifo(
            tx = tx,
            personName = person.name,
            targetDirection = summary.netDirection,
            affectedAccountBalance = wasAlreadyAppliedToBalance,
        )

        val updatedRecordAsIncome = if (tx.type == TransactionType.INCOME) false else tx.recordAsIncome
        val resolvedOriginalExpenseId = tx.originalExpenseId ?: singleSourceExpenseId
        if (tx.isExcludedFromCalculations != excludeFromCalculations ||
            tx.keepInAccountBalance ||
            tx.recordAsIncome != updatedRecordAsIncome ||
            tx.originalExpenseId != resolvedOriginalExpenseId
        ) {
                database.updateSyncedTransaction(
                tx.copy(
                    isExcludedFromCalculations = excludeFromCalculations,
                    keepInAccountBalance = false,
                    recordAsIncome = updatedRecordAsIncome,
                    originalExpenseId = resolvedOriginalExpenseId,
                )
            )
        }
        return database.settlementAllocations().getByTransactionId(tx.id).firstOrNull()?.id
            ?: database.owed().getByLinkedTransactionId(tx.id)?.id
            ?: tx.id
    }

    suspend fun unlinkTransactionFromSettlement(transactionId: Long): Boolean = database.withTransaction {
        val reversed = reverseSettlementAllocationsForTransaction(transactionId)
        if (!reversed.hadAnyLink) return@withTransaction false
        val tx = database.transactions().getById(transactionId)
        if (tx != null && tx.isExcludedFromCalculations && reversed.hadAffectedBalanceAllocation) {
            database.updateSyncedTransaction(
                tx.copy(
                    keepInAccountBalance = true,
                    originalExpenseId = if (tx.originalExpenseId in reversed.restoredSourceTransactionIds) null else tx.originalExpenseId,
                )
            )
        } else if (tx != null && tx.originalExpenseId in reversed.restoredSourceTransactionIds) {
            database.updateSyncedTransaction(tx.copy(originalExpenseId = null))
        }
        true
    }

    suspend fun findEligibleTransactionsForSettlement(
        personId: Long,
        today: LocalDate = LocalDate.now(),
    ): List<EligibleSettlementTransaction> {
        val person = database.people().getById(personId) ?: return emptyList()
        val personEntries = database.owed().observeAll().first().filter {
            normalizePersonName(it.personName) == person.normalizedName
        }
        val summary = PersonalLedgerCalculator.consolidateByPerson(personEntries).firstOrNull()
            ?: return emptyList()
        val linkedIds = (database.settlementAllocations().getAllLinkedTransactionIds() +
            database.owed().getAllLinkedTransactionIds()).toSet()
        val cutoffEpoch = today.minusDays(SettlementTransactionMatcher.LOOKBACK_DAYS).toEpochDay()
        val recentTxns = database.transactions().getDateRange(cutoffEpoch, Long.MAX_VALUE)
        return SettlementTransactionMatcher.findEligibleTransactions(
            personSummary = summary,
            transactions = recentTxns,
            linkedTransactionIds = linkedIds,
            today = today,
        )
    }

    companion object {
        const val SETTLEMENT_ROUNDOFF_CATEGORY_NAME = "Net Settlement Round-off"
        const val QUICK_CLOSE_MAX_PAISE = 1_000L
        const val LARGE_ROUNDOFF_WARNING_PAISE = 5_000L

        fun buildRoundOffNoteWithPayment(
            originalPendingPaise: Long,
            actualSettledPaise: Long,
            personName: String,
            diffPaise: Long,
        ): String =
            "Settled ${formatIndianTrimmedMoney(originalPendingPaise)} with ${formatIndianTrimmedMoney(actualSettledPaise)} ($personName) — ${formatIndianTrimmedMoney(diffPaise)} round-off"

        fun buildZeroCashWriteOffNote(
            originalPendingPaise: Long,
            personName: String,
        ): String =
            "Closed pending ${formatIndianTrimmedMoney(originalPendingPaise)} balance ($personName) — written off"
    }
}
