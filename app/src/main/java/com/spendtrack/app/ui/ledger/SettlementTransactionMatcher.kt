package com.spendtrack.app.ui.ledger

import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import java.time.LocalDate
import java.util.Locale

data class NameOverlapResult(
    val fullMatches: Int,
    val initialMatches: Int,
    val prefixMatches: Int,
    val allPersonTokensMatched: Boolean,
    val allTargetTokensMatched: Boolean,
    val score: Int,
) {
    val isStrongMatch: Boolean
        get() = fullMatches >= 1 && (
            allPersonTokensMatched ||
                allTargetTokensMatched ||
                fullMatches >= 2
            )
}

data class EligibleSettlementTransaction(
    val transaction: TransactionEntity,
    val score: Int,
    val isExactAmountMatch: Boolean,
    val isNameMatch: Boolean,
    val isBestMatch: Boolean,
    val matchReason: String? = null,
) {
    val isHighConfidence: Boolean
        get() = isNameMatch
}

data class EligibleSettlementPerson(
    val person: PersonEntity,
    val summary: PersonLedgerSummary,
    val score: Int,
    val isExactAmountMatch: Boolean,
    val isNameMatch: Boolean,
    val isBestMatch: Boolean,
    val matchReason: String? = null,
) {
    val isHighConfidence: Boolean
        get() = isNameMatch
}

object SettlementTransactionMatcher {

    const val LOOKBACK_DAYS: Long = 90L
    const val RECENCY_WINDOW_DAYS: Long = 14L

    private val STOP_WORDS = setOf(
        "upi", "imps", "neft", "rtgs", "paid", "to", "from", "by", "via",
        "received", "sent", "transfer", "payment", "repayment", "settlement",
        "net", "tx", "ref", "utr", "inr", "rs", "mr", "mrs", "ms", "dr",
        "okaxis", "okicici", "okhdfcbank", "oksbi", "ybl", "ibl", "axl", "paytm"
    )

    fun tokenizeName(raw: String): List<String> =
        raw.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() && it !in STOP_WORDS && it.any(Char::isLetter) }

    /**
     * Computes fuzzy token overlap between a Personal Ledger [personName] (e.g. "Yash M.")
     * and a transaction/draft description (e.g. "Yash Sunil Mhaske").
     *
     * Requires at least one full token match (length >= 2) before counting single-letter initials
     * so single letters like "M." cannot falsely match unrelated words like "Mart".
     */
    fun computeNameOverlap(personName: String, transactionText: String): NameOverlapResult {
        val personTokens = tokenizeName(personName)
        val targetTokens = tokenizeName(transactionText)
        if (personTokens.isEmpty() || targetTokens.isEmpty()) {
            return NameOverlapResult(0, 0, 0, false, false, 0)
        }

        val usedTargetIndices = mutableSetOf<Int>()
        val matchedPersonIndices = mutableSetOf<Int>()
        var fullMatches = 0
        var initialMatches = 0
        var prefixMatches = 0

        // Pass 1: exact token matches (length >= 2)
        personTokens.forEachIndexed { pIdx, pTok ->
            if (pTok.length >= 2) {
                val tIdx = targetTokens.indices.firstOrNull { idx ->
                    idx !in usedTargetIndices && targetTokens[idx] == pTok
                }
                if (tIdx != null) {
                    usedTargetIndices += tIdx
                    matchedPersonIndices += pIdx
                    fullMatches++
                }
            }
        }

        // Pass 2: prefix matches (length >= 3, e.g. "shubh" <-> "shubhankar")
        personTokens.forEachIndexed { pIdx, pTok ->
            if (pIdx !in matchedPersonIndices && pTok.length >= 3) {
                val tIdx = targetTokens.indices.firstOrNull { idx ->
                    idx !in usedTargetIndices &&
                        targetTokens[idx].length >= 3 &&
                        (targetTokens[idx].startsWith(pTok) || pTok.startsWith(targetTokens[idx]))
                }
                if (tIdx != null) {
                    usedTargetIndices += tIdx
                    matchedPersonIndices += pIdx
                    prefixMatches++
                    fullMatches++
                }
            }
        }

        // Pass 3: single-letter initial matches only when at least one full token already matched
        if (fullMatches >= 1) {
            personTokens.forEachIndexed { pIdx, pTok ->
                if (pIdx !in matchedPersonIndices) {
                    val tIdx = targetTokens.indices.firstOrNull { idx ->
                        if (idx in usedTargetIndices) return@firstOrNull false
                        val tTok = targetTokens[idx]
                        (pTok.length == 1 && tTok.startsWith(pTok)) ||
                            (tTok.length == 1 && pTok.startsWith(tTok))
                    }
                    if (tIdx != null) {
                        usedTargetIndices += tIdx
                        matchedPersonIndices += pIdx
                        initialMatches++
                    }
                }
            }
        }

        if (fullMatches == 0) {
            return NameOverlapResult(0, 0, 0, false, false, 0)
        }

        val allPersonMatched = matchedPersonIndices.size == personTokens.size
        val allTargetMatched = usedTargetIndices.size == targetTokens.size
        val score = (fullMatches * 400) +
            (initialMatches * 200) +
            (prefixMatches * 150) +
            (if (allPersonMatched || allTargetMatched) 500 else 0)

        return NameOverlapResult(
            fullMatches = fullMatches,
            initialMatches = initialMatches,
            prefixMatches = prefixMatches,
            allPersonTokensMatched = allPersonMatched,
            allTargetTokensMatched = allTargetMatched,
            score = score,
        )
    }

    fun requiredTransactionTypeForDirection(direction: OwedDirection): TransactionType = when (direction) {
        OwedDirection.OWED_TO_ME -> TransactionType.INCOME
        OwedDirection.I_OWE -> TransactionType.EXPENSE
    }

    fun requiredDirectionForTransactionType(type: TransactionType): OwedDirection? = when (type) {
        TransactionType.INCOME -> OwedDirection.OWED_TO_ME
        TransactionType.EXPENSE -> OwedDirection.I_OWE
        TransactionType.TRANSFER -> null
    }

    /**
     * Ranks unlinked transactions from the last 90 days matching [personSummary]'s open direction.
     */
    fun findEligibleTransactions(
        personSummary: PersonLedgerSummary?,
        transactions: List<TransactionEntity>,
        linkedTransactionIds: Set<Long>,
        today: LocalDate = LocalDate.now(),
    ): List<EligibleSettlementTransaction> {
        val direction = personSummary?.netDirection ?: return emptyList()
        if (personSummary.netAmountPaise <= 0L) return emptyList()

        val requiredType = requiredTransactionTypeForDirection(direction)
        val cutoffEpochDay = today.minusDays(LOOKBACK_DAYS).toEpochDay()

        return transactions
            .asSequence()
            .filter { tx ->
                tx.id > 0L &&
                    tx.id !in linkedTransactionIds &&
                    tx.type == requiredType &&
                    !tx.isLoanRepayment &&
                    tx.originalExpenseId == null &&
                    tx.amountPaise > 0L &&
                    tx.dateEpochDay >= cutoffEpochDay
            }
            .map { tx ->
                val exactAmount = tx.amountPaise == personSummary.netAmountPaise
                val withinBalanceBonus = if (tx.amountPaise <= personSummary.netAmountPaise) 50 else 0
                val recencyBonus = if (kotlin.math.abs(today.toEpochDay() - tx.dateEpochDay) <= RECENCY_WINDOW_DAYS) 200 else 0
                val nameOverlap = computeNameOverlap(personSummary.displayName, tx.description)
                val totalScore = (if (exactAmount) 1000 else 0) + withinBalanceBonus + recencyBonus + nameOverlap.score
                val isStrongName = nameOverlap.isStrongMatch
                val isBest = exactAmount || isStrongName
                val reason = when {
                    exactAmount && isStrongName -> "Exact amount · Name match"
                    exactAmount -> "Exact amount"
                    isStrongName -> "Name match"
                    else -> null
                }
                EligibleSettlementTransaction(
                    transaction = tx,
                    score = totalScore,
                    isExactAmountMatch = exactAmount,
                    isNameMatch = isStrongName,
                    isBestMatch = isBest,
                    matchReason = reason,
                )
            }
            .sortedWith(
                compareByDescending<EligibleSettlementTransaction> { it.isBestMatch }
                    .thenByDescending { it.score }
                    .thenByDescending { it.transaction.dateEpochDay }
                    .thenByDescending { it.transaction.id }
            )
            .toList()
    }

    /**
     * Lists open Personal Ledger people whose net direction matches [transactionType]
     * (`Income` -> `Owes you`; `Expense` -> `You owe`), ranked by best match against [amountPaise] & [description].
     */
    fun findMatchingPeopleForTransaction(
        transactionType: TransactionType,
        amountPaise: Long,
        description: String,
        people: List<PersonEntity>,
        owedEntries: List<OwedEntity>,
    ): List<EligibleSettlementPerson> {
        val requiredDirection = requiredDirectionForTransactionType(transactionType) ?: return emptyList()
        if (owedEntries.isEmpty() || people.isEmpty()) return emptyList()

        val peopleByNormalizedName = people.associateBy { it.normalizedName }
        val activeSummaries = PersonalLedgerCalculator.consolidateByPerson(owedEntries)
            .filter { it.netDirection == requiredDirection && it.netAmountPaise > 0L }

        return activeSummaries
            .mapNotNull { summary ->
                val person = peopleByNormalizedName[summary.normalizedName] ?: return@mapNotNull null
                val exactAmount = amountPaise > 0L && amountPaise == summary.netAmountPaise
                val withinBalanceBonus = if (amountPaise in 1L..summary.netAmountPaise) 50 else 0
                val nameOverlap = computeNameOverlap(summary.displayName, description)
                val totalScore = (if (exactAmount) 1000 else 0) + withinBalanceBonus + nameOverlap.score
                val isStrongName = nameOverlap.isStrongMatch
                val isBest = exactAmount || isStrongName
                val reason = when {
                    exactAmount && isStrongName -> "Exact amount · Name match"
                    exactAmount -> "Exact amount match"
                    isStrongName -> "Name match"
                    else -> null
                }
                EligibleSettlementPerson(
                    person = person,
                    summary = summary,
                    score = totalScore,
                    isExactAmountMatch = exactAmount,
                    isNameMatch = isStrongName,
                    isBestMatch = isBest,
                    matchReason = reason,
                )
            }
            .sortedWith(
                compareByDescending<EligibleSettlementPerson> { it.isBestMatch }
                    .thenByDescending { it.score }
                    .thenByDescending { it.summary.netAmountPaise }
                    .thenBy { it.summary.displayName.lowercase(Locale.ROOT) }
            )
    }

    /**
     * Returns the single strongest open-ledger person match for a transaction or pending draft,
     * requiring an exact amount match OR strong name-token match in the matching direction.
     */
    fun findStrongPersonMatch(
        transactionType: TransactionType,
        amountPaise: Long,
        description: String,
        people: List<PersonEntity>,
        owedEntries: List<OwedEntity>,
    ): EligibleSettlementPerson? =
        findMatchingPeopleForTransaction(
            transactionType = transactionType,
            amountPaise = amountPaise,
            description = description,
            people = people,
            owedEntries = owedEntries,
        ).firstOrNull { it.isBestMatch }
}
