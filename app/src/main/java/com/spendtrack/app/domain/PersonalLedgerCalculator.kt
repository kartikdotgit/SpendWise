package com.spendtrack.app.domain

import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import java.util.Locale
import kotlin.math.abs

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

    /**
     * Groups all [OwedEntity] ledger records by normalized person name and computes one net balance per person.
     * Linked settlement rows (`isSettlement == true || linkedTransactionId != null`) reduce the owed total of their
     * corresponding direction without mutating original IOU records, allowing safe edit-sync and unlink reversal.
     */
    fun consolidateByPerson(
        entries: List<OwedEntity>,
        allocations: List<SettlementAllocationEntity> = emptyList(),
    ): List<PersonLedgerSummary> {
        if (entries.isEmpty()) return emptyList()
        val allocatedPeopleKeys = allocations.mapTo(HashSet()) { normalizePersonKey(it.personName) }

        return entries
            .groupBy { normalizePersonKey(it.personName) }
            .map { (normalizedKey, groupEntries) ->
                val displayName = groupEntries
                    .map { it.personName.trim() }
                    .firstOrNull { it.isNotBlank() }
                    ?: "Unknown"

                val iouEntries = groupEntries.filter { !it.isSettlement && it.linkedTransactionId == null }
                val settlementEntries = groupEntries.filter { it.isSettlement || it.linkedTransactionId != null }

                val pendingOwedToMe = iouEntries
                    .filter { it.amountPaise > 0L && it.direction == OwedDirection.OWED_TO_ME }
                    .sumOf { it.amountPaise }
                val pendingIOwe = iouEntries
                    .filter { it.amountPaise > 0L && it.direction == OwedDirection.I_OWE }
                    .sumOf { it.amountPaise }

                val settledLinkedOwedToMe = settlementEntries
                    .filter { it.direction == OwedDirection.OWED_TO_ME && it.amountPaise > 0L }
                    .sumOf { it.amountPaise }
                val settledLinkedIOwe = settlementEntries
                    .filter { it.direction == OwedDirection.I_OWE && it.amountPaise > 0L }
                    .sumOf { it.amountPaise }

                val netSigned = (pendingOwedToMe - settledLinkedOwedToMe) - (pendingIOwe - settledLinkedIOwe)
                val direction = when {
                    netSigned > 0L -> OwedDirection.OWED_TO_ME
                    netSigned < 0L -> OwedDirection.I_OWE
                    else -> null
                }
                val sortedEntries = groupEntries.sortedWith(
                    compareByDescending<OwedEntity> { !it.isSettlement && it.linkedTransactionId == null && it.amountPaise > 0L }
                        .thenByDescending { it.isSettlement || it.linkedTransactionId != null }
                        .thenByDescending { it.dateEpochDay ?: Long.MIN_VALUE }
                        .thenByDescending { it.id }
                )

                val hasLinked = settlementEntries.isNotEmpty() || normalizedKey in allocatedPeopleKeys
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
                    netAmountPaise = abs(netSigned),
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
        summaries.filter { it.netAmountPaise > 0L || it.canSquareOff }

    /**
     * Computes top-level summary totals ("Owed to you", "You owe") from consolidated person net balances.
     */
    fun calculateTotals(summaries: List<PersonLedgerSummary>): Pair<Long, Long> {
        val owedToMe = summaries.filter { it.netSignedPaise > 0L }.sumOf { it.netSignedPaise }
        val iOwe = summaries.filter { it.netSignedPaise < 0L }.sumOf { -it.netSignedPaise }
        return owedToMe to iOwe
    }
}
