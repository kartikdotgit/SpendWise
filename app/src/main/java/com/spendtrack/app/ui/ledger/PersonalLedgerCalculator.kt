package com.spendtrack.app.ui.ledger

import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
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
) {
    val canSquareOff: Boolean
        get() = pendingOwedToMePaise > 0L && pendingOwedToMePaise == pendingIOwePaise
}

object PersonalLedgerCalculator {

    fun normalizePersonKey(name: String): String =
        name.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    /**
     * Groups all [OwedEntity] ledger records by normalized person name and computes one net balance per person.
     */
    fun consolidateByPerson(entries: List<OwedEntity>): List<PersonLedgerSummary> {
        if (entries.isEmpty()) return emptyList()

        return entries
            .groupBy { normalizePersonKey(it.personName) }
            .map { (normalizedKey, groupEntries) ->
                val displayName = groupEntries
                    .map { it.personName.trim() }
                    .firstOrNull { it.isNotBlank() }
                    ?: "Unknown"

                val pendingOwedToMe = groupEntries
                    .filter { it.amountPaise > 0L && it.direction == OwedDirection.OWED_TO_ME }
                    .sumOf { it.amountPaise }
                val pendingIOwe = groupEntries
                    .filter { it.amountPaise > 0L && it.direction == OwedDirection.I_OWE }
                    .sumOf { it.amountPaise }
                val netSigned = pendingOwedToMe - pendingIOwe
                val direction = when {
                    netSigned > 0L -> OwedDirection.OWED_TO_ME
                    netSigned < 0L -> OwedDirection.I_OWE
                    else -> null
                }
                val sortedEntries = groupEntries.sortedWith(
                    compareByDescending<OwedEntity> { it.amountPaise > 0L }
                        .thenByDescending { it.id }
                )

                PersonLedgerSummary(
                    normalizedName = normalizedKey,
                    displayName = displayName,
                    netSignedPaise = netSigned,
                    netDirection = direction,
                    netAmountPaise = abs(netSigned),
                    entries = sortedEntries,
                    pendingEntryCount = groupEntries.count { it.amountPaise > 0L },
                    settledEntryCount = groupEntries.count { it.amountPaise <= 0L },
                    pendingOwedToMePaise = pendingOwedToMe,
                    pendingIOwePaise = pendingIOwe,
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
