package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.affectsAccountBalance
import com.spendtrack.app.ui.ledger.EligibleSettlementTransaction
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import com.spendtrack.app.ui.ledger.SettlementTransactionMatcher
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.Locale

internal data class ReversedSettlementSummary(
    val hadAnyLink: Boolean,
    val hadAffectedBalanceAllocation: Boolean,
    val restoredSourceTransactionIds: Set<Long>,
)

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
            database.accounts().update(account.copy(balancePaise = account.balancePaise + delta))
            newId
        }

        val originalAmt = if (owed.originalAmountPaise > 0L) owed.originalAmountPaise else owed.amountPaise
        val newRepaid = owed.repaidAmountPaise + amountPaise
        val remaining = (owed.amountPaise - amountPaise).coerceAtLeast(0L)

        database.owed().update(owed.copy(amountPaise = remaining, originalAmountPaise = originalAmt, repaidAmountPaise = newRepaid))
        onBalanceHistoryChanged(accountId, dateEpochDay)
        txId
    }

    suspend fun settleOwed(owed: OwedEntity, amountPaise: Long) = database.withTransaction {
        val accounts = database.accounts().observeAll().first()
        val defaultAccount = accounts.firstOrNull { !it.isCreditCard } ?: accounts.firstOrNull()
        if (defaultAccount != null) {
            settleOwed(owed.id, amountPaise, defaultAccount.id)
        } else {
            val remaining = (owed.amountPaise - amountPaise).coerceAtLeast(0)
            if (remaining == 0L) database.owed().delete(owed) else database.owed().update(owed.copy(amountPaise = remaining))
        }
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
        val targetKey = normalizedPersonName.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val allPersonEntries = database.owed().observeAll().first().filter {
            it.personName.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ") == targetKey
        }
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
        database.accounts().update(account.copy(balancePaise = account.balancePaise + delta))

        val majorityDirection = if (isIncoming) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE
        val minorityDirection = if (isIncoming) OwedDirection.I_OWE else OwedDirection.OWED_TO_ME
        var offsetTotal = 0L
        for (entry in openEntries) {
            if (entry.direction == minorityDirection) {
                offsetTotal += entry.amountPaise
                val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
                database.owed().update(
                    entry.copy(
                        amountPaise = 0L,
                        originalAmountPaise = orig,
                        repaidAmountPaise = entry.repaidAmountPaise + entry.amountPaise
                    )
                )
            }
        }
        var remainingReduction = offsetTotal + amountPaise
        for (entry in openEntries.filter { it.direction == majorityDirection }.sortedBy { it.id }) {
            if (remainingReduction <= 0L) break
            val deduct = minOf(entry.amountPaise, remainingReduction)
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            database.owed().update(
                entry.copy(
                    amountPaise = entry.amountPaise - deduct,
                    originalAmountPaise = orig,
                    repaidAmountPaise = entry.repaidAmountPaise + deduct
                )
            )
            remainingReduction -= deduct
        }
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
        }

        onBalanceHistoryChanged(accountId, dateEpochDay)
        txId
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
            database.owed().update(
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
                database.owed().update(
                    owed.copy(
                        amountPaise = nextAmount,
                        originalAmountPaise = orig,
                        repaidAmountPaise = nextRepaid
                    )
                )
            }
        }
        if (allocations.isNotEmpty()) {
            database.settlementAllocations().deleteByTransactionId(transactionId)
        }
        if (legacyLinked != null) {
            database.owed().deleteByLinkedTransactionId(transactionId)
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
        val personEntries = database.owed().observeAll().first().filter {
            normalizePersonName(it.personName) == personKey && !it.isSettlement && it.linkedTransactionId == null
        }
        val txDatesById = database.transactions().observeAll().first().associate { it.id to it.dateEpochDay }
        val minorityDirection = if (targetDirection == OwedDirection.OWED_TO_ME) OwedDirection.I_OWE else OwedDirection.OWED_TO_ME

        var offsetTotal = 0L
        for (entry in personEntries.filter { it.direction == minorityDirection && it.amountPaise > 0L }.sortedBy { it.id }) {
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            val applied = entry.amountPaise
            database.owed().update(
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
            database.owed().update(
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
                    database.transactions().update(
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
            database.transactions().update(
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
            database.transactions().update(
                tx.copy(
                    keepInAccountBalance = true,
                    originalExpenseId = if (tx.originalExpenseId in reversed.restoredSourceTransactionIds) null else tx.originalExpenseId,
                )
            )
        } else if (tx != null && tx.originalExpenseId in reversed.restoredSourceTransactionIds) {
            database.transactions().update(tx.copy(originalExpenseId = null))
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
}
