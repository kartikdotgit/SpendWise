package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.allocationEffect
import com.spendtrack.app.data.local.walletEffect
import com.spendtrack.app.sync.*
import com.spendtrack.app.domain.EligibleSettlementTransaction
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.domain.SettlementTransactionMatcher
import com.spendtrack.app.domain.formatMaskedRoundOffNoteWithPayment
import com.spendtrack.app.domain.formatMaskedZeroCashWriteOffNote
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

internal data class SettlementLinks(
    val allocations: List<SettlementAllocationEntity>,
    val legacy: OwedEntity?,
    val affectedWallet: Boolean,
    val carries: List<OwedEntity>,
    val allocatedOwedById: Map<Long, OwedEntity> = emptyMap(),
    val personName: String? = null,
) {
    val originRows = carries + listOfNotNull(legacy)
    val isLinked get() = allocations.isNotEmpty() || originRows.isNotEmpty()
    val hasUnverifiedAllocationTarget get() = allocations.any { it.owedId !in allocatedOwedById }
}

// Make the effect self-contained when report visibility changes or allocation evidence goes away.
internal fun TransactionEntity.withWalletEffect(cash: Boolean) = copy(
    affectsWalletBalance = cash,
    keepInAccountBalance = cash && isExcludedFromCalculations,
)

internal sealed class LegacySettlementTarget {
    abstract val personName: String
    abstract val direction: OwedDirection

    data class SourceExpenseTarget(
        override val personName: String,
        override val direction: OwedDirection,
        val sourceTransactionId: Long,
        val matchedOwedIds: List<Long>,
    ) : LegacySettlementTarget()

    data class NamedPersonFallbackTarget(
        override val personName: String,
        val normalizedPersonName: String,
        override val direction: OwedDirection,
    ) : LegacySettlementTarget()
}

internal object LegacySettlementFallbackResolver {
    fun resolve(
        tx: TransactionEntity,
        allocationsForTx: List<SettlementAllocationEntity>,
        linkedOwedForTx: OwedEntity?,
        owed: List<OwedEntity>,
        people: List<PersonEntity>,
        normalizePersonName: (String) -> String,
    ): LegacySettlementTarget? {
        if (allocationsForTx.any { it.deletedAt == null } || linkedOwedForTx?.takeIf { it.deletedAt == null } != null) {
            return null
        }
        if (!tx.isExcludedFromCalculations || tx.isLoanRepayment || tx.isSettlementRoundoff || tx.amountPaise <= 0L) {
            return null
        }
        if (tx.type != TransactionType.INCOME && tx.type != TransactionType.EXPENSE) {
            return null
        }

        val expectedDirection = if (tx.type == TransactionType.INCOME) {
            OwedDirection.OWED_TO_ME
        } else {
            OwedDirection.I_OWE
        }
        val activeOwed = owed.filter { it.deletedAt == null }

        // Tier 1: Exact originalExpenseId match against legacy settled IOU rows.
        val sourceExpenseId = tx.originalExpenseId
        if (sourceExpenseId != null) {
            val candidates = activeOwed.filter {
                !it.isSettlement &&
                    it.sourceTransactionId == sourceExpenseId &&
                    it.direction == expectedDirection &&
                    it.repaidAmountPaise > 0L
            }
            if (candidates.isNotEmpty()) {
                val parsedName = extractPersonNameFromPrefixes(
                    description = tx.description,
                    prefixes = if (tx.type == TransactionType.INCOME) TIER1_INCOME_PREFIXES else TIER1_EXPENSE_PREFIXES,
                )
                val parsedKey = parsedName?.let(normalizePersonName)?.takeIf { it.isNotBlank() }
                if (parsedKey != null) {
                    val matched = candidates.filter { normalizePersonName(it.personName) == parsedKey }
                    if (matched.isNotEmpty()) {
                        return LegacySettlementTarget.SourceExpenseTarget(
                            personName = matched.first().personName,
                            direction = expectedDirection,
                            sourceTransactionId = sourceExpenseId,
                            matchedOwedIds = matched.map { it.id },
                        )
                    }
                }
                val distinctKeys = candidates.map { normalizePersonName(it.personName) }.distinct()
                if (distinctKeys.size == 1) {
                    return LegacySettlementTarget.SourceExpenseTarget(
                        personName = candidates.first().personName,
                        direction = expectedDirection,
                        sourceTransactionId = sourceExpenseId,
                        matchedOwedIds = candidates.map { it.id },
                    )
                }
            }
        }

        // Tier 2: Guarded pre-v22 Net / Single settlement prefix matching an existing person in People/Owed.
        val tier2Name = extractPersonNameFromPrefixes(
            description = tx.description,
            prefixes = if (tx.type == TransactionType.INCOME) TIER2_INCOME_PREFIXES else TIER2_EXPENSE_PREFIXES,
        ) ?: return null
        val targetKey = normalizePersonName(tier2Name)
        if (targetKey.isBlank()) return null

        val matchingPeopleNames = people
            .filter {
                it.deletedAt == null &&
                    (it.normalizedName == targetKey || normalizePersonName(it.name) == targetKey) &&
                    it.name.isNotBlank()
            }
            .map { it.name.trim() }
        val matchingOwedNames = activeOwed
            .filter { normalizePersonName(it.personName) == targetKey && it.personName.isNotBlank() }
            .map { it.personName.trim() }

        val canonicalName = matchingPeopleNames.firstOrNull()
            ?: matchingOwedNames.firstOrNull()
            ?: return null

        val hasSettledCandidate = activeOwed.any {
            normalizePersonName(it.personName) == targetKey &&
                it.direction == expectedDirection &&
                !it.isSettlement &&
                it.repaidAmountPaise > 0L
        }
        if (!hasSettledCandidate) return null

        return LegacySettlementTarget.NamedPersonFallbackTarget(
            personName = canonicalName,
            normalizedPersonName = targetKey,
            direction = expectedDirection,
        )
    }

    private fun extractPersonNameFromPrefixes(description: String, prefixes: List<String>): String? {
        val trimmed = description.trim()
        val matchedPrefix = prefixes.firstOrNull { trimmed.startsWith(it, ignoreCase = true) } ?: return null
        return trimmed.substring(matchedPrefix.length).substringBefore(':').trim().takeIf { it.isNotBlank() }
    }

    private val TIER1_INCOME_PREFIXES = listOf("Settlement from ", "Payment from ")
    private val TIER1_EXPENSE_PREFIXES = listOf("Settlement to ", "Payment to ")
    private val TIER2_INCOME_PREFIXES = listOf("Net Settlement from ", "Settlement from ")
    private val TIER2_EXPENSE_PREFIXES = listOf("Net Settlement to ", "Settlement to ")
}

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

    // Serialize the lookup with all wallet, allocation, obligation and paired writes.
    // Look up before validating the *current* outstanding, which may now be zero.
    suspend fun confirm(command: SettlementCommand): SettlementRoundOffResult = database.withTransaction {
        command.verify()
        val prior = database.syncQueries().getTransactionBySyncId(command.syncId)
        if (prior != null) {
            if (prior.deletedAt != null) throw SettlementReversedException()
            val adjustment = prior.settlementGroupId?.let { group ->
                database.transactions().getBySettlementGroupId(group).single { it.isSettlementRoundoff }
            }
            return@withTransaction SettlementRoundOffResult(
                cashTransactionId = prior.id.takeUnless { prior.isSettlementRoundoff },
                roundOffTransactionId = if (prior.isSettlementRoundoff) prior.id else adjustment?.id,
                settlementGroupId = prior.settlementGroupId,
            )
        }
        with(command) {
            if (roundOff) {
                when (val to = target) {
                    is SettlementTarget.Owed -> settleOwedWithRoundOff(to.id, amountPaise, accountId, dateEpochDay, note, command)
                    is SettlementTarget.Person -> settlePersonWithRoundOff(to.normalizedName, amountPaise, accountId, dateEpochDay, note, command)
                }
            } else {
                val account = requireNotNull(accountId) { "Choose an account for payment" }
                val id = when (val to = target) {
                    is SettlementTarget.Owed -> settleOwed(to.id, amountPaise, account, dateEpochDay, note, command)
                    is SettlementTarget.Person -> settlePersonNet(to.normalizedName, amountPaise, account, dateEpochDay, note, command)
                }
                SettlementRoundOffResult(id, null, null)
            }
        }
    }

    suspend fun settleOwed(
        owedId: Long,
        amountPaise: Long,
        accountId: Long,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
        command: SettlementCommand? = null,
    ): Long = post(SettlementTarget.Owed(owedId), amountPaise, accountId, dateEpochDay, settlementNote, false, command)
        .cashTransactionId!!

    suspend fun settleOwed(owed: OwedEntity, amountPaise: Long) = database.withTransaction {
        val accounts = database.accounts().observeAll().first()
        val account = accounts.firstOrNull { !it.isCreditCard && !it.isSliceAtom }
            ?: accounts.firstOrNull { !it.isSliceAtom }
        requireNotNull(account) { "Choose an account for payment" }
        settleOwed(owed.id, amountPaise, account.id)
    }

    suspend fun settlePersonNet(
        normalizedPersonName: String,
        amountPaise: Long,
        accountId: Long,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
        command: SettlementCommand? = null,
    ): Long = post(SettlementTarget.Person(normalizedPersonName), amountPaise, accountId, dateEpochDay, settlementNote, false, command)
        .cashTransactionId!!

    suspend fun settlePersonWithRoundOff(
        normalizedPersonName: String,
        actualAmountPaise: Long,
        accountId: Long?,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
        command: SettlementCommand? = null,
    ) = post(SettlementTarget.Person(normalizedPersonName), actualAmountPaise, accountId, dateEpochDay, settlementNote, true, command)

    suspend fun settleOwedWithRoundOff(
        owedId: Long,
        actualAmountPaise: Long,
        accountId: Long?,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
        command: SettlementCommand? = null,
    ) = post(SettlementTarget.Owed(owedId), actualAmountPaise, accountId, dateEpochDay, settlementNote, true, command)

    private data class Outstanding(
        val name: String,
        val direction: OwedDirection,
        val amount: Long,
        val open: List<OwedEntity>,
    )

    private suspend fun outstanding(target: SettlementTarget): Outstanding {
        if (target is SettlementTarget.Owed) {
            val row = requireNotNull(database.owed().getById(target.id)) { "Owed record not found" }
            require(row.amountPaise > 0 && verifyPrincipal(row)) { "This entry is not an open obligation." }
            return Outstanding(row.personName, row.direction, row.amountPaise, listOf(row))
        }
        val key = normalizePersonName((target as SettlementTarget.Person).normalizedName)
        // Use the same whitespace and Unicode normalization as the preview, including on SQLite.
        val entries = database.owed().getAll().filter { normalizePersonName(it.personName) == key }
        require(entries.none { it.amountPaise < 0 }) { "Invalid outstanding principal" }
        val open = entries.filter { it.amountPaise > 0 && verifyPrincipal(it) }
        val origins = entries.filter { it.amountPaise > 0L }.mapNotNull { it.linkedTransactionId }
            .distinct().mapNotNull { database.transactions().getById(it) }
        val summary = PersonalLedgerCalculator.consolidateByPerson(entries, transactions = origins).singleOrNull()
        require(summary?.netDirection != null) { "Person balance is already settled" }
        val name = database.people().getByNormalizedName(key)?.name?.trim()?.ifBlank { null } ?: summary.displayName
        return Outstanding(name, summary.netDirection, summary.netAmountPaise, open)
    }

    private suspend fun post(
        target: SettlementTarget, amount: Long, account: Long?, day: Long, note: String,
        roundOff: Boolean, command: SettlementCommand?,
    ): SettlementRoundOffResult = database.withTransaction {
        val balance = outstanding(target)
        val incoming = balance.direction == OwedDirection.OWED_TO_ME
        command?.checkDirection(incoming)
        require(amount > 0 || (roundOff && amount == 0L)) { "Settlement amount must be positive" }
        require(roundOff || amount <= balance.amount) { "Settlement amount cannot exceed the outstanding balance" }
        require(amount != 0L || balance.amount <= QUICK_CLOSE_MAX_PAISE) {
            "Zero-cash write-off is only allowed for balances up to ₹10"
        }
        val adjustment = roundOff && amount != balance.amount
        val covered = minOf(amount, balance.amount)
        val cash = if (amount > 0) plan(balance.open, balance.direction, covered) else null
        val waiver = if (adjustment && amount < balance.amount) {
            plan(cash?.remaining ?: balance.open, balance.direction, balance.amount - amount)
        } else null
        // Explicit over-rounding covers only the outstanding principal. Its opposite
        // adjustment is recorded by the group, never as new carry or fictitious repayment.
        val group = if (adjustment && amount > 0) UUID.randomUUID().toString() else null
        val syncId = command?.syncId ?: UuidV7.generate()
        val cashId = cash?.let {
            val single = if (target is SettlementTarget.Owed) balance.open.single() else null
            val prefix = if (single == null) "Net Settlement" else "Settlement"
            val fromTo = if (incoming) "from" else "to"
            val suffix = single?.note?.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
            val description = note.ifBlank { "$prefix $fromTo ${balance.name}$suffix" }
            val id = insertCashSettlementEntry(
                syncId, requireNotNull(account) { "Choose an account for payment" }, day,
                if (adjustment) description.trim() else description, amount, balance.amount,
                incoming, group, single?.sourceTransactionId,
            )
            applyPlan(it, id, balance.name, day, true)
            id
        }
        val adjustmentId = if (adjustment) {
            val id = insertRoundOffEntry(
                if (cashId == null) syncId else UuidV7.generate(), balance.name, day,
                incoming, balance.amount, amount, group,
            )
            if (waiver != null) applyPlan(waiver, id, balance.name, day, false)
            id
        } else null
        if (cashId != null) onBalanceHistoryChanged(account, day)
        SettlementRoundOffResult(cashId, adjustmentId, group)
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
            updatedAt = 0L,
        )
        val id = database.categories().insert(entity)
        notifySyncMutation(SyncTables.CATEGORIES)
        return entity.copy(id = id)
    }

    private suspend fun insertCashSettlementEntry(
        syncId: String,
        accountId: Long,
        dateEpochDay: Long,
        description: String,
        actualAmountPaise: Long,
        originalPendingPaise: Long,
        isIncoming: Boolean,
        groupId: String?,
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
        val balance = Math.addExact(account.balancePaise, delta)
        val insertedCashId = database.transactions().insert(
            TransactionEntity(
                syncId = syncId,
                dateEpochDay = dateEpochDay,
                description = description,
                amountPaise = actualAmountPaise,
                categoryId = 0L,
                accountId = account.id,
                type = cashType,
                isExcludedFromCalculations = true,
                originalExpenseId = originalExpenseId,
                recordAsIncome = groupId == null,
                keepInAccountBalance = true,
                settlementGroupId = groupId,
                isSettlementRoundoff = false,
                affectsWalletBalance = true,
                originalPendingPaise = originalPendingPaise.takeIf { groupId != null },
                actualSettledPaise = actualAmountPaise.takeIf { groupId != null },
            )
        )
        notifySyncMutation(SyncTables.TRANSACTIONS)
        database.updateSyncedAccount(account.copy(balancePaise = balance))
        return insertedCashId
    }

    private suspend fun insertRoundOffEntry(
        syncId: String,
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
                syncId = syncId,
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

    private data class Reduction(val after: OwedEntity, val applied: Long)
    private data class Plan(val reductions: List<Reduction>, val remaining: List<OwedEntity>, val excess: Long)

    private fun checkedOriginal(row: OwedEntity): Long {
        require(row.amountPaise >= 0 && row.repaidAmountPaise >= 0) { "Negative settlement principal" }
        val total = Math.addExact(row.amountPaise, row.repaidAmountPaise)
        require(row.originalAmountPaise == 0L || row.originalAmountPaise == total) {
            "Outstanding and repaid amounts do not match the original obligation."
        }
        return total
    }

    // Positive = receipt / receivable. Negative = payment / payable. Offset the opposite
    // side first, then apply that offset plus the payment in stable date and ID order.
    private suspend fun plan(
        open: List<OwedEntity>, direction: OwedDirection, amount: Long, allowCarry: Boolean = false,
    ): Plan {
        require(amount > 0 && open.distinctBy { it.id }.size == open.size)
        val reductions = mutableListOf<Reduction>()
        val remaining = mutableListOf<OwedEntity>()
        var budget = amount
        var signed = 0L
        fun reduce(row: OwedEntity, applied: Long) {
            val after = row.copy(
                amountPaise = row.amountPaise - applied,
                originalAmountPaise = checkedOriginal(row),
                repaidAmountPaise = Math.addExact(row.repaidAmountPaise, applied),
            )
            if (after.amountPaise > 0) remaining += after
            if (applied == 0L) return
            reductions += Reduction(after, applied)
            signed = Math.addExact(signed, row.direction.signed(applied))
        }
        val (majority, minority) = open.partition { it.direction == direction }
        for (row in minority.sortedBy { it.id }) {
            budget = Math.addExact(budget, row.amountPaise)
            reduce(row, row.amountPaise)
        }
        val sources = majority.filter { it.dateEpochDay == null }.mapNotNull { it.sourceTransactionId }.distinct()
        val dates = sources.chunked(900).flatMap { database.transactions().getEpochDaysByIds(it) }
            .associate { it.id to it.dateEpochDay }
        for (row in majority.sortedWith(compareBy<OwedEntity> {
            it.dateEpochDay ?: dates[it.sourceTransactionId] ?: Long.MAX_VALUE
        }.thenBy { it.id })) {
            val applied = minOf(row.amountPaise, budget)
            reduce(row, applied)
            budget -= applied
        }
        require(budget == 0L || allowCarry) { "The payment cannot be matched to outstanding obligations." }
        require(Math.addExact(signed, direction.signed(budget)) == direction.signed(amount)) {
            "The settlement does not reconcile with the selected obligations."
        }
        return Plan(reductions, remaining, budget)
    }

    private fun OwedDirection.signed(amount: Long) = if (this == OwedDirection.OWED_TO_ME) amount else Math.negateExact(amount)

    private suspend fun applyPlan(plan: Plan, txId: Long, personName: String, day: Long, cash: Boolean) {
        // Write allocation before updating the obligation so mid-plan allocation faults interrupt prior to owed mutation.
        for ((row, applied) in plan.reductions) {
            upsertSettlementAllocation(txId, row.id, applied, personName, row.direction, day, cash)
            database.updateSyncedOwed(row)
        }
    }

    private suspend fun upsertSettlementAllocation(
        settlementTransactionId: Long,
        owedId: Long,
        appliedPaise: Long,
        personName: String,
        direction: OwedDirection,
        dateEpochDay: Long,
        affectedAccountBalance: Boolean,
    ) {
        val activeExisting = database.settlementAllocations()
            .getByTransactionId(settlementTransactionId)
            .firstOrNull { it.deletedAt == null && it.owedId == owedId }
        if (activeExisting != null) {
            database.updateSyncedSettlementAllocation(
                activeExisting.copy(
                    appliedPaise = appliedPaise,
                    personName = personName,
                    direction = direction,
                    dateEpochDay = dateEpochDay,
                    affectedAccountBalance = affectedAccountBalance,
                )
            )
            return
        }

        val tombstone = database.syncQueries().getSettlementAllocationByTxAndOwed(settlementTransactionId, owedId)
        if (tombstone != null) {
            val now = System.currentTimeMillis()
            database.settlementAllocations().update(
                tombstone.copy(
                    appliedPaise = appliedPaise,
                    personName = personName,
                    direction = direction,
                    dateEpochDay = dateEpochDay,
                    affectedAccountBalance = affectedAccountBalance,
                    deletedAt = null,
                    updatedAt = now,
                    syncStatus = tombstone.syncStatus.nextOnRevive(tombstone.serverUpdatedAt),
                )
            )
            notifySyncMutation(SyncTables.SETTLEMENT_ALLOCATIONS)
            return
        }

        database.settlementAllocations().insert(
            SettlementAllocationEntity(
                settlementTransactionId = settlementTransactionId,
                owedId = owedId,
                appliedPaise = appliedPaise,
                personName = personName,
                direction = direction,
                dateEpochDay = dateEpochDay,
                affectedAccountBalance = affectedAccountBalance,
            )
        )
        notifySyncMutation(SyncTables.SETTLEMENT_ALLOCATIONS)
    }

    suspend fun squareOffPersonBalances(normalizedPersonName: String): Int = database.withTransaction {
        val targetKey = normalizePersonName(normalizedPersonName)
        val allOwed = database.owed().observeAll().first()
        val owedById = allOwed.associateBy { it.id }
        val allPersonEntries = allOwed.filter {
            normalizePersonName(it.personName) == targetKey
        }
        val personOwedIds = allPersonEntries.mapTo(HashSet()) { it.id }
        val hasLinkedSettlements = allPersonEntries.any { it.isSettlement || it.linkedTransactionId != null } ||
            database.settlementAllocations().getAll().any { alloc ->
                alloc.owedId in personOwedIds ||
                    normalizePersonName(owedById[alloc.owedId]?.personName ?: alloc.personName) == targetKey
            }
        require(!hasLinkedSettlements) {
            "Square off is unavailable when linked settlements exist for this person"
        }
        val openEntries = allPersonEntries.filter { it.amountPaise > 0L }
        require(PersonalLedgerCalculator.consolidateByPerson(openEntries).singleOrNull()?.canSquareOff == true) {
            "Square off is only available when equal pending amounts are owed to you and by you"
        }

        for (entry in openEntries) {
            requireEditableObligation(entry)
            val orig = checkedOriginal(entry)
            database.updateSyncedOwed(
                entry.copy(
                    amountPaise = 0L,
                    originalAmountPaise = orig,
                    repaidAmountPaise = orig
                )
            )
        }
        openEntries.size
    }

    private suspend fun getSettlementCarryOverRows(
        tx: TransactionEntity,
        allocations: List<SettlementAllocationEntity>,
        allocatedOwedById: Map<Long, OwedEntity> = emptyMap(),
    ): List<OwedEntity> {
        val plainOwed = database.owed().getBySourceTransactionId(tx.id)
        require(plainOwed.none { it.isSettlement || it.linkedTransactionId != null }) { UNVERIFIED }
        if (tx.type != TransactionType.EXPENSE || !tx.isShared) return plainOwed

        // Shared expenses also own split IOUs, which take their date from the expense.
        val allocatedPersonKeys = allocations.mapTo(HashSet()) { alloc ->
            normalizePersonName(allocatedOwedById[alloc.owedId]?.personName ?: alloc.personName)
        }
        return plainOwed.filter {
            it.dateEpochDay != null &&
                it.direction == OwedDirection.OWED_TO_ME &&
                normalizePersonName(it.personName) in allocatedPersonKeys
        }
    }

    // A same-direction historical link is a deduction, not an IOU. Only a proven
    // opposite-direction excess may participate as principal. Never rely on the memo.
    private suspend fun verifyPrincipal(row: OwedEntity): Boolean {
        checkedOriginal(row)
        val id = row.linkedTransactionId ?: row.sourceTransactionId
        if (id == null) {
            require(!row.isSettlement) { UNVERIFIED }
            return true
        }
        val origin = requireNotNull(database.transactions().getById(id)) { UNVERIFIED }
        if (origin.isShared && row.linkedTransactionId == null && row.dateEpochDay == null && !row.isSettlement) {
            return true // ordinary split
        }
        val links = settlementLinks(origin)
        require(links.originRows.singleOrNull()?.id == row.id) { UNVERIFIED }
        return verifyOrigin(origin, links, row)
    }

    private suspend fun verifyOrigin(tx: TransactionEntity, links: SettlementLinks, row: OwedEntity): Boolean {
        val direction = requireNotNull(SettlementTransactionMatcher.requiredDirectionForTransactionType(tx.type)) { UNVERIFIED }
        require(tx.amountPaise > 0 && !tx.isLoanRepayment && !tx.isSettlementRoundoff &&
            tx.settlementGroupId == null && row.originalAmountPaise in 0..tx.amountPaise) { UNVERIFIED }
        checkedOriginal(row)
        val dependents = database.settlementAllocations().getByOwedId(row.id)
        if (row.direction == direction) {
            require(row.isSettlement && row.linkedTransactionId == tx.id && row.sourceTransactionId == null &&
                row.amountPaise == tx.amountPaise && row.repaidAmountPaise == 0L &&
                links.allocations.isEmpty() && dependents.isEmpty()) { UNVERIFIED }
            return false
        }
        require(PersonalLedgerCalculator.isPrincipal(row, tx) && row.originalAmountPaise > 0L) { UNVERIFIED }
        val key = normalizePersonName(row.personName)
        val targets = HashSet<Long>()
        var paid = 0L
        for (allocation in links.allocations) {
            val target = requireNotNull(database.owed().getById(allocation.owedId)) { UNVERIFIED }
            require(target.id != row.id && targets.add(target.id) && target.direction == allocation.direction &&
                normalizePersonName(target.personName) == key &&
                allocation.appliedPaise in 1..target.repaidAmountPaise) { UNVERIFIED }
            checkedOriginal(target)
            val backed = database.settlementAllocations().getByOwedId(target.id)
                .fold(0L) { sum, link -> Math.addExact(sum, link.appliedPaise) }
            require(backed <= target.repaidAmountPaise) { UNVERIFIED }
            paid = Math.addExact(paid, allocation.direction.signed(allocation.appliedPaise))
        }
        // The created opposite principal accounts for exactly the unallocated part of this payment.
        require(Math.subtractExact(paid, row.direction.signed(row.originalAmountPaise)) ==
            direction.signed(tx.amountPaise)) { UNVERIFIED }
        var consumed = 0L
        val payments = HashSet<Long>()
        for (allocation in dependents) {
            val id = allocation.settlementTransactionId
            require(id != tx.id && payments.add(id) && allocation.direction == row.direction &&
                allocation.appliedPaise > 0L &&
                database.transactions().getById(id) != null) { UNVERIFIED }
            consumed = Math.addExact(consumed, allocation.appliedPaise)
        }
        require(consumed == row.repaidAmountPaise) { UNVERIFIED }
        return true
    }

    // Must run in the same writer transaction as the edit, unlink or deletion.
    internal suspend fun checkOriginChange(tx: TransactionEntity, links: SettlementLinks, edit: TransactionEntity? = null) {
        if (links.originRows.isEmpty()) {
            // A missing carry must not turn an incomplete inverse into a full wallet reversal.
            if (links.allocations.isNotEmpty() && !tx.isSettlementRoundoff && tx.settlementGroupId == null) {
                val direction = requireNotNull(SettlementTransactionMatcher.requiredDirectionForTransactionType(tx.type)) { UNVERIFIED }
                val applied = links.allocations.fold(0L) { total, link ->
                    Math.addExact(total, link.direction.signed(link.appliedPaise))
                }
                require(applied == direction.signed(tx.amountPaise)) { UNVERIFIED }
            }
            return
        }
        val row = requireNotNull(links.originRows.singleOrNull()) { UNVERIFIED }
        val carry = verifyOrigin(tx, links, row)
        if (edit != null) {
            require(edit.isShared == tx.isShared && !edit.isLoanRepayment && !edit.isSettlementRoundoff &&
                edit.type == tx.type && edit.destinationAccountId == tx.destinationAccountId) { UNVERIFIED }
            if (edit.amountPaise == tx.amountPaise && edit.accountId == tx.accountId &&
                edit.dateEpochDay == tx.dateEpochDay && edit.splitDetails == tx.splitDetails &&
                edit.mySharePaise == tx.mySharePaise && edit.sharedWith == tx.sharedWith) return
            require(carry && !tx.isShared) { UNVERIFIED }
        }
        require(row.repaidAmountPaise == 0L && database.settlementAllocations().getByOwedId(row.id).isEmpty()) {
            "A later settlement uses this overpayment. Reverse the dependent settlements first."
        }
    }

    internal suspend fun requireEditableObligation(row: OwedEntity) {
        val source = row.sourceTransactionId?.let { database.transactions().getById(it) }
        require(!row.isSettlement && row.linkedTransactionId == null &&
            (row.sourceTransactionId == null || (source?.isShared == true && row.dateEpochDay == null))) {
            "This balance belongs to a payment. Change the original transaction after reversing dependent settlements."
        }
    }

    internal suspend fun settlementLinks(tx: TransactionEntity): SettlementLinks {
        val allocations = database.settlementAllocations().getByTransactionId(tx.id)
        val allocatedOwedById = HashMap<Long, OwedEntity>(allocations.size)
        for (alloc in allocations) {
            if (alloc.owedId !in allocatedOwedById) {
                database.owed().getById(alloc.owedId)?.let { allocatedOwedById[alloc.owedId] = it }
            }
        }
        val linked = database.owed().getAllByLinkedTransactionId(tx.id)
        check(linked.size <= 1) { "Multiple settlement links prevent a safe wallet reversal." }
        val carries = getSettlementCarryOverRows(tx, allocations, allocatedOwedById)
        val cash = tx.walletEffect(allocations.allocationEffect(), linked.isNotEmpty() || carries.isNotEmpty()).requireKnown()
        if (cash && (allocations.isNotEmpty() || linked.isNotEmpty() || carries.isNotEmpty() || tx.keepInAccountBalance)) {
            check(database.accounts().getById(tx.accountId) != null) {
                "The original settlement wallet is unavailable. Review the payment before changing it."
            }
        }
        val resolvedPersonName = if (allocations.any { it.owedId !in allocatedOwedById }) {
            null
        } else {
            val authoritativeNames = (allocations.mapNotNull { allocatedOwedById[it.owedId]?.personName } +
                (carries + listOfNotNull(linked.singleOrNull())).map { it.personName })
                .map { it.trim() }
                .filter { it.isNotBlank() }
            if (authoritativeNames.isEmpty()) {
                null
            } else {
                val distinctKeys = authoritativeNames.map(normalizePersonName).distinct()
                check(distinctKeys.size == 1) {
                    "Cannot resolve a single counterparty for this settlement. Review the linked obligations."
                }
                val key = distinctKeys.single()
                database.people().getByNormalizedName(key)?.name?.trim()?.takeIf { it.isNotBlank() }
                    ?: authoritativeNames.first()
            }
        }
        return SettlementLinks(
            allocations = allocations,
            legacy = linked.singleOrNull(),
            affectedWallet = cash,
            carries = carries,
            allocatedOwedById = allocatedOwedById,
            personName = resolvedPersonName,
        )
    }

    // A split or an IOU can also be removed from the other end of the relationship.
    internal suspend fun removeAllocationsForOwed(owedId: Long) {
        val removed = database.settlementAllocations().getByOwedId(owedId)
        for (id in removed.map { it.settlementTransactionId }.distinct()) {
            val tx = requireNotNull(database.transactions().getById(id)) { UNVERIFIED }
            val links = settlementLinks(tx)
            require(links.originRows.isEmpty() && links.allocations.none { allocation ->
                val row = requireNotNull(database.owed().getById(allocation.owedId)) { UNVERIFIED }
                row.linkedTransactionId != null || row.sourceTransactionId != null && row.dateEpochDay != null
            }) { "Reverse the linked overpayment settlement before removing this obligation." }
            val preserved = tx.withWalletEffect(links.affectedWallet)
            if (preserved != tx) database.updateSyncedTransaction(preserved)
        }
        removed.forEach { database.smartDeleteSettlementAllocation(it) }
    }

    internal suspend fun reverseSettlementAllocationsForTransaction(
        tx: TransactionEntity,
        links: SettlementLinks,
    ): Boolean {
        checkOriginChange(tx, links)
        if (links.allocations.isEmpty() && links.originRows.isEmpty()) {
            return reverseLegacyUnallocatedSettlement(tx)
        }
        for (alloc in links.allocations) {
            val owed = database.owed().getById(alloc.owedId)
            check(owed != null && owed.direction == alloc.direction && alloc.appliedPaise in 1..owed.repaidAmountPaise) {
                "Cannot verify the allocation for this wallet payment. Review the original settlement."
            }
            if (owed.linkedTransactionId != null || owed.sourceTransactionId != null && owed.dateEpochDay != null) {
                require(verifyPrincipal(owed)) { UNVERIFIED }
            }
            restoreOwedRepayment(owed, alloc.appliedPaise)
            database.smartDeleteSettlementAllocation(alloc)
        }
        links.originRows.forEach { database.smartDeleteOwed(it) }
        return true
    }

    private suspend fun reverseLegacyUnallocatedSettlement(targetTx: TransactionEntity): Boolean {
        if (!targetTx.isExcludedFromCalculations || targetTx.isLoanRepayment ||
            targetTx.isSettlementRoundoff || !targetTx.affectsWalletBalance || SettlementCommand.isReceipt(targetTx.syncId)
        ) return false
        val allOwed = database.owed().observeAll().first()
        val people = database.people().observeAll().first()
        val fallback = LegacySettlementFallbackResolver.resolve(
            tx = targetTx,
            allocationsForTx = emptyList(),
            linkedOwedForTx = null,
            owed = allOwed,
            people = people,
            normalizePersonName = normalizePersonName,
        ) ?: return false

        val candidateRows = when (fallback) {
            is LegacySettlementTarget.SourceExpenseTarget -> allOwed.filter {
                it.deletedAt == null && it.id in fallback.matchedOwedIds && it.repaidAmountPaise > 0L
            }
            is LegacySettlementTarget.NamedPersonFallbackTarget -> allOwed.filter {
                it.deletedAt == null &&
                    normalizePersonName(it.personName) == fallback.normalizedPersonName &&
                    it.direction == fallback.direction &&
                    !it.isSettlement &&
                    it.repaidAmountPaise > 0L
            }
        }.sortedByDescending { it.id }

        // Matching text identifies candidates, never a cash movement. Do not consume a
        // repayment belonging to a different, allocated receipt.
        check(targetTx.keepInAccountBalance) {
            "Cannot verify the wallet effect of this legacy payment from its description."
        }
        var remainingToRestore = targetTx.amountPaise
        for (owed in candidateRows) {
            if (remainingToRestore == 0L) break
            val allocated = database.settlementAllocations().getByOwedId(owed.id)
                .fold(0L) { total, row -> Math.addExact(total, row.appliedPaise) }
            val restorePaise = minOf(owed.repaidAmountPaise - allocated, remainingToRestore)
            if (restorePaise <= 0L) continue
            requireEditableObligation(owed)
            restoreOwedRepayment(owed, restorePaise)
            remainingToRestore -= restorePaise
        }
        if (remainingToRestore == targetTx.amountPaise && targetTx.originalExpenseId == null) return false
        check(remainingToRestore == 0L) { "Cannot verify the full repayment for this wallet settlement." }
        return true
    }

    private suspend fun restoreOwedRepayment(owed: OwedEntity, restorePaise: Long) {
        val orig = checkedOriginal(owed)
        require(restorePaise in 1..owed.repaidAmountPaise) { UNVERIFIED }
        val nextRepaid = owed.repaidAmountPaise - restorePaise
        val nextAmount = Math.addExact(owed.amountPaise, restorePaise)
        database.updateSyncedOwed(
            owed.copy(
                amountPaise = nextAmount,
                originalAmountPaise = orig,
                repaidAmountPaise = nextRepaid,
            )
        )
    }

    internal suspend fun allocateSettlementFifo(
        tx: TransactionEntity,
        personName: String,
        targetDirection: OwedDirection,
        affectedAccountBalance: Boolean,
    ): Long? {
        val balance = outstanding(SettlementTarget.Person(personName))
        require(balance.direction == targetDirection) { "Settlement direction changed. Review the balance." }
        val allocation = plan(balance.open, targetDirection, tx.amountPaise, allowCarry = true)
        val remaining = allocation.excess
        require(remaining == (tx.amountPaise - balance.amount).coerceAtLeast(0L)) {
            "Cannot verify the excess payment against the outstanding obligations."
        }
        applyPlan(allocation, tx.id, personName, tx.dateEpochDay, affectedAccountBalance)
        if (remaining > 0L) {
            val minorityDirection = if (targetDirection == OwedDirection.OWED_TO_ME) OwedDirection.I_OWE else OwedDirection.OWED_TO_ME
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
                    sourceTransactionId = tx.id,
                    originalAmountPaise = remaining,
                    repaidAmountPaise = 0L,
                    linkedTransactionId = null,
                    isSettlement = false,
                    dateEpochDay = tx.dateEpochDay,
                )
            )
            notifySyncMutation(SyncTables.OWED)
        }
        return allocation.reductions.firstNotNullOfOrNull { (row, _) ->
            row.sourceTransactionId.takeIf { row.direction == targetDirection }
        }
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

        val links = settlementLinks(tx)
        check(!links.hasUnverifiedAllocationTarget) {
            "Cannot verify the allocation for this wallet payment. Review the original settlement."
        }
        val linkedTx = tx.copy(
            isExcludedFromCalculations = excludeFromCalculations,
            recordAsIncome = if (tx.type == TransactionType.INCOME) false else tx.recordAsIncome,
        ).withWalletEffect(links.affectedWallet)
        val existingLinkedPerson = links.personName
        if (existingLinkedPerson != null) {
            require(normalizePersonName(existingLinkedPerson) == person.normalizedName) {
                "Transaction is already linked to $existingLinkedPerson"
            }
            if (linkedTx != tx) {
                checkOriginChange(tx, links, linkedTx)
                database.updateSyncedTransaction(linkedTx)
            }
            return links.allocations.firstOrNull()?.id ?: links.originRows.single().id
        }
        require(tx.originalExpenseId == null && !tx.isSettlementRoundoff) {
            "Review the original wallet settlement before linking this transaction."
        }

        val direction = requireNotNull(SettlementTransactionMatcher.requiredDirectionForTransactionType(tx.type))
        val source = allocateSettlementFifo(
            tx = tx,
            personName = person.name,
            targetDirection = direction,
            affectedAccountBalance = links.affectedWallet,
        )
        val updated = linkedTx.copy(originalExpenseId = source)
        if (updated != tx) database.updateSyncedTransaction(updated)
        return database.settlementAllocations().getByTransactionId(tx.id).firstOrNull()?.id
            ?: database.owed().getByLinkedTransactionId(tx.id)?.id
            ?: tx.id
    }

    suspend fun unlinkTransactionFromSettlement(transactionId: Long): Boolean = database.withTransaction {
        val tx = database.transactions().getById(transactionId) ?: return@withTransaction false
        val links = settlementLinks(tx)
        if (!reverseSettlementAllocationsForTransaction(tx, links)) return@withTransaction false
        val detached = tx.copy(originalExpenseId = null).withWalletEffect(links.affectedWallet)
        if (detached != tx) database.updateSyncedTransaction(detached)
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
        val origins = personEntries.mapNotNull { it.linkedTransactionId }.distinct().mapNotNull { database.transactions().getById(it) }
        val summary = PersonalLedgerCalculator.consolidateByPerson(personEntries, transactions = origins).firstOrNull()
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
        private const val UNVERIFIED = "Cannot verify the original payment and its allocations. Review this settlement before changing it."
        const val SETTLEMENT_ROUNDOFF_CATEGORY_NAME = "Net Settlement Round-off"
        const val QUICK_CLOSE_MAX_PAISE = 1_000L
        const val LARGE_ROUNDOFF_WARNING_PAISE = 5_000L

        fun buildRoundOffNoteWithPayment(
            originalPendingPaise: Long,
            actualSettledPaise: Long,
            personName: String,
            diffPaise: Long,
        ): String = formatMaskedRoundOffNoteWithPayment(
            originalPendingPaise = originalPendingPaise,
            actualSettledPaise = actualSettledPaise,
            personName = personName,
            diffPaise = diffPaise,
            amountsHidden = false,
        )

        fun buildZeroCashWriteOffNote(
            originalPendingPaise: Long,
            personName: String,
        ): String = formatMaskedZeroCashWriteOffNote(
            originalPendingPaise = originalPendingPaise,
            personName = personName,
            amountsHidden = false,
        )
    }
}
