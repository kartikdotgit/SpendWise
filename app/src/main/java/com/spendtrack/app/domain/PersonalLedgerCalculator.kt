package com.spendtrack.app.domain

import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import java.util.Locale

/**
 * Consolidated summary of all Personal Ledger entries for one person.
 * Net balance is positive when the person owes the user, negative when the user owes them,
 * and zero when all balances cancel out cleanly.
 */
data class PersonLedgerSummary(
    val normalizedName: String,
    val displayName: String,
    val netSignedPaise: Long,
    val netDirection: OwedDirection?,
    val netAmountPaise: Long,
    val entries: List<OwedEntity>,
    val pendingEntryCount: Int,
    val settledEntryCount: Int,
    val pendingOwedToMePaise: Long = 0L,
    val pendingIOwePaise: Long = 0L,
    val settledLinkedOwedToMePaise: Long = 0L,
    val settledLinkedIOwePaise: Long = 0L,
    val hasLinkedSettlements: Boolean = false,
    val needsReview: Boolean = false,
) {
    val canSquareOff: Boolean
        get() = pendingOwedToMePaise > 0L && pendingOwedToMePaise == pendingIOwePaise && !hasLinkedSettlements
}

object PersonalLedgerCalculator {

    private val MULTI_WHITESPACE_REGEX = Regex("\\s+")

    fun normalizePersonKey(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return ""
        var needsCollapse = false
        var prevSpace = false
        for (i in 0 until trimmed.length) {
            val c = trimmed[i]
            if (c == ' ') {
                if (prevSpace) {
                    needsCollapse = true
                    break
                }
                prevSpace = true
            } else if (c.isWhitespace() || c <= ' ') {
                needsCollapse = true
                break
            } else {
                prevSpace = false
            }
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        return if (needsCollapse) MULTI_WHITESPACE_REGEX.replace(lower, " ") else lower
    }

    // v2.6.1 stored excess as an opposite-direction linked IOU with original principal.
    // Older deduction-only rows have no principal or match the payment direction. A row-only
    // projection can identify the writer shape, but a writer must also prove the origin.
    internal fun isPrincipal(row: OwedEntity, origin: TransactionEntity? = null): Boolean {
        if (!row.isSettlement && row.linkedTransactionId == null) return true
        if (!row.isSettlement || row.linkedTransactionId == null || row.sourceTransactionId != null ||
            row.originalAmountPaise <= 0 || row.repaidAmountPaise !in 0..row.originalAmountPaise ||
            row.amountPaise != row.originalAmountPaise - row.repaidAmountPaise
        ) return false
        if (origin == null) return true
        val paid = SettlementTransactionMatcher.requiredDirectionForTransactionType(origin.type)
        return origin.id == row.linkedTransactionId && paid != null && row.direction != paid &&
            !origin.isLoanRepayment && !origin.isSettlementRoundoff
    }

    private fun List<OwedEntity>.total(direction: OwedDirection) =
        fold(0L) { total, row ->
            if (row.direction == direction && row.amountPaise > 0L) Math.addExact(total, row.amountPaise) else total
        }

    // Keep corrupt or out-of-range data inspectable without offering a wrapped payment.
    // Commands and callers that need an exact amount use the throwing calculation below.
    internal fun forDisplay(
        entries: List<OwedEntity>,
        allocations: List<SettlementAllocationEntity> = emptyList(),
        transactions: List<TransactionEntity> = emptyList(),
    ): List<PersonLedgerSummary> = try {
        consolidateByPerson(entries, allocations, transactions)
    } catch (_: ArithmeticException) {
        entries.filter { it.deletedAt == null }.groupBy { normalizePersonKey(it.personName) }.map { (key, rows) ->
            try {
                consolidateByPerson(rows, allocations, transactions).single()
            } catch (_: ArithmeticException) {
                PersonLedgerSummary(key, rows.first().personName, 0L, null, 0L, rows, 0, 0, needsReview = true)
            }
        }
    }

    fun consolidateByPerson(
        entries: List<OwedEntity>,
        allocations: List<SettlementAllocationEntity> = emptyList(),
        transactions: List<TransactionEntity> = emptyList(),
    ): List<PersonLedgerSummary> {
        if (entries.isEmpty()) return emptyList()
        val linkedIds = entries.mapNotNullTo(HashSet()) { it.linkedTransactionId }
        val origins = if (linkedIds.isEmpty()) emptyMap() else transactions.filter { it.id in linkedIds && it.deletedAt == null }.associateBy { it.id }
        val activeEntries = entries.filter { it.deletedAt == null }
        val owedKeysById = activeEntries.associate { it.id to normalizePersonKey(it.personName) }
        val allocatedPeopleKeys = allocations.filter { it.deletedAt == null }.mapTo(HashSet()) {
            owedKeysById[it.owedId] ?: normalizePersonKey(it.personName)
        }

        return activeEntries
            .groupBy { normalizePersonKey(it.personName) }
            .map { (normalizedKey, groupEntries) ->
                val displayName = groupEntries
                    .map { it.personName.trim() }
                    .firstOrNull { it.isNotBlank() }
                    ?: "Unknown"

                fun principal(row: OwedEntity) = isPrincipal(row, origins[row.linkedTransactionId])
                val (iouEntries, settlementEntries) = groupEntries.partition(::principal)
                val pendingOwedToMe = iouEntries.total(OwedDirection.OWED_TO_ME)
                val pendingIOwe = iouEntries.total(OwedDirection.I_OWE)
                val settledLinkedOwedToMe = settlementEntries.total(OwedDirection.OWED_TO_ME)
                val settledLinkedIOwe = settlementEntries.total(OwedDirection.I_OWE)
                val netSigned = Math.subtractExact(
                    Math.subtractExact(pendingOwedToMe, settledLinkedOwedToMe),
                    Math.subtractExact(pendingIOwe, settledLinkedIOwe),
                )
                val direction = when {
                    netSigned > 0L -> OwedDirection.OWED_TO_ME
                    netSigned < 0L -> OwedDirection.I_OWE
                    else -> null
                }
                val sortedEntries = groupEntries.sortedWith(
                    compareByDescending<OwedEntity> { principal(it) && it.amountPaise > 0L }
                        .thenByDescending { it.isSettlement || it.linkedTransactionId != null }
                        .thenByDescending { it.dateEpochDay ?: Long.MIN_VALUE }
                        .thenByDescending { it.id }
                )

                val hasLinked = groupEntries.any { it.isSettlement || it.linkedTransactionId != null } || normalizedKey in allocatedPeopleKeys
                val rawPendingCount = iouEntries.count { it.amountPaise > 0L }
                val effectivePendingCount = if (netSigned == 0L && hasLinked) 0 else rawPendingCount
                val effectiveSettledCount = if (netSigned == 0L && hasLinked) {
                    groupEntries.size
                } else {
                    iouEntries.count { it.amountPaise <= 0L } + settlementEntries.size
                }

                PersonLedgerSummary(
                    normalizedName = normalizedKey,
                    displayName = displayName,
                    netSignedPaise = netSigned,
                    netDirection = direction,
                    netAmountPaise = if (netSigned < 0L) Math.negateExact(netSigned) else netSigned,
                    entries = sortedEntries,
                    pendingEntryCount = effectivePendingCount,
                    settledEntryCount = effectiveSettledCount,
                    pendingOwedToMePaise = pendingOwedToMe,
                    pendingIOwePaise = pendingIOwe,
                    settledLinkedOwedToMePaise = settledLinkedOwedToMe,
                    settledLinkedIOwePaise = settledLinkedIOwe,
                    hasLinkedSettlements = hasLinked,
                )
            }
            .sortedWith(
                compareByDescending<PersonLedgerSummary> { it.netAmountPaise > 0L || it.canSquareOff }
                    .thenByDescending { it.netAmountPaise }
                    .thenBy { it.displayName.lowercase(Locale.ROOT) }
            )
    }

    /**
     * Filters out fully settled (₹0.00) person summaries while preserving unsettled and square-off entries.
     */
    fun filterActive(summaries: List<PersonLedgerSummary>): List<PersonLedgerSummary> =
        summaries.filter { it.needsReview || it.netAmountPaise > 0L || it.canSquareOff }

    /**
     * Computes top-level summary totals ("Owed to you", "You owe") from consolidated person net balances.
     */
    fun calculateTotals(summaries: List<PersonLedgerSummary>): Pair<Long, Long> {
        val owedToMe = summaries.filter { it.netSignedPaise > 0L }.fold(0L) { sum, item -> Math.addExact(sum, item.netSignedPaise) }
        val iOwe = summaries.filter { it.netSignedPaise < 0L }.fold(0L) { sum, item -> Math.subtractExact(sum, item.netSignedPaise) }
        return owedToMe to iOwe
    }

    internal fun calculateTotalsOrNull(summaries: List<PersonLedgerSummary>): Pair<Long, Long>? =
        if (summaries.any { it.needsReview }) null else checkedOrNull { calculateTotals(summaries) }
}
