package com.spendtrack.app.domain

import com.spendtrack.app.data.local.TransactionEntity
import java.math.BigDecimal
import java.math.RoundingMode

private fun formatIndianIntegerPart(absRupees: Long): String {
    val rupeeStr = absRupees.toString()
    if (rupeeStr.length <= 3) return rupeeStr
    val lastThree = rupeeStr.takeLast(3)
    val rest = rupeeStr.dropLast(3)
    val sb = StringBuilder(rupeeStr.length + (rest.length / 2) + 1)
    for (i in rest.indices) {
        if (i > 0 && (rest.length - i) % 2 == 0) {
            sb.append(',')
        }
        sb.append(rest[i])
    }
    return sb.append(',').append(lastThree).toString()
}

/**
 * Formats a monetary amount in paise into an Indian currency representation (e.g. ₹1,54,999.99).
 */
fun formatIndianMoney(paise: Long): String {
    val absPaise = kotlin.math.abs(paise)
    val rupees = absPaise / 100
    val remPaise = (absPaise % 100).toInt()
    val paiseStr = if (remPaise < 10) "0$remPaise" else "$remPaise"
    return (if (paise < 0) "−" else "") + "₹" + formatIndianIntegerPart(rupees) + "." + paiseStr
}

/**
 * Formats paise as whole Indian rupees (e.g. ₹1,00,000), optionally rounding to nearest rupee.
 */
fun formatIndianWholeRupees(paise: Long, rounded: Boolean = false): String {
    val absPaise = kotlin.math.abs(paise)
    val wholeRupees = if (rounded) (absPaise + 50L) / 100L else absPaise / 100L
    val sign = if (paise < 0L && wholeRupees > 0L) "−" else ""
    return "${sign}₹${formatIndianIntegerPart(wholeRupees)}"
}

/**
 * Formats paise with Indian grouping, omitting `.00` when the amount is a whole rupee.
 */
const val HIDDEN_AMOUNT_MASK: String = "₹••••"

fun formatIndianTrimmedMoney(paise: Long): String =
    if (paise % 100L == 0L) formatIndianWholeRupees(paise, rounded = false) else formatIndianMoney(paise)

fun formatMaskedMoney(paise: Long, amountsHidden: Boolean): String =
    if (amountsHidden) HIDDEN_AMOUNT_MASK else formatIndianMoney(paise)

fun formatMaskedTrimmedMoney(paise: Long, amountsHidden: Boolean): String =
    if (amountsHidden) HIDDEN_AMOUNT_MASK else formatIndianTrimmedMoney(paise)

fun money(paise: Long): String = formatIndianMoney(paise)

private val ROUND_OFF_DESC_REGEX = Regex(
    """^Settled\s+[−-]?₹[\d,]+(?:\.\d{1,2})?\s+with\s+[−-]?₹[\d,]+(?:\.\d{1,2})?\s+\((.+)\)\s+[—-]\s+[−-]?₹[\d,]+(?:\.\d{1,2})?\s+round-off$"""
)
private val ZERO_CASH_WRITE_OFF_DESC_REGEX = Regex(
    """^Closed pending\s+[−-]?₹[\d,]+(?:\.\d{1,2})?\s+balance\s+\((.+)\)\s+[—-]\s+written off$"""
)
private val GENERATED_RUPEE_AMOUNT_REGEX = Regex("""(?:[−-]\s*)?₹\s*[\d,]+(?:\.\d{1,2})?""")

fun formatMaskedRoundOffNoteWithPayment(
    originalPendingPaise: Long,
    actualSettledPaise: Long,
    personName: String,
    diffPaise: Long,
    amountsHidden: Boolean,
): String {
    val pendingStr = formatMaskedTrimmedMoney(originalPendingPaise, amountsHidden)
    val settledStr = formatMaskedTrimmedMoney(actualSettledPaise, amountsHidden)
    val diffStr = formatMaskedTrimmedMoney(diffPaise, amountsHidden)
    return "Settled $pendingStr with $settledStr ($personName) — $diffStr round-off"
}

fun formatMaskedZeroCashWriteOffNote(
    originalPendingPaise: Long,
    personName: String,
    amountsHidden: Boolean,
): String {
    val pendingStr = formatMaskedTrimmedMoney(originalPendingPaise, amountsHidden)
    return "Closed pending $pendingStr balance ($personName) — written off"
}

fun formatMaskedTransactionDescription(
    description: String,
    isSettlementRoundoff: Boolean = false,
    originalPendingPaise: Long? = null,
    actualSettledPaise: Long? = null,
    linkedPersonName: String? = null,
    hasSettlementMetadata: Boolean = false,
    amountsHidden: Boolean = false,
    fallback: String = "Transaction",
): String {
    if (!amountsHidden) return description.ifBlank { fallback }
    val trimmed = description.trim()
    ROUND_OFF_DESC_REGEX.matchEntire(trimmed)?.let { match ->
        val person = match.groupValues[1].ifBlank { linkedPersonName.orEmpty() }
        val suffix = person.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return "Settled $HIDDEN_AMOUNT_MASK with $HIDDEN_AMOUNT_MASK$suffix — $HIDDEN_AMOUNT_MASK round-off"
    }
    ZERO_CASH_WRITE_OFF_DESC_REGEX.matchEntire(trimmed)?.let { match ->
        val person = match.groupValues[1].ifBlank { linkedPersonName.orEmpty() }
        val suffix = person.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return "Closed pending $HIDDEN_AMOUNT_MASK balance$suffix — written off"
    }
    val hasSystemSettlementContext =
        isSettlementRoundoff || hasSettlementMetadata || originalPendingPaise != null || actualSettledPaise != null
    if (isSettlementRoundoff && trimmed.isBlank()) {
        val personSuffix = linkedPersonName?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return when {
            actualSettledPaise == 0L ->
                "Closed pending $HIDDEN_AMOUNT_MASK balance$personSuffix — written off"
            originalPendingPaise != null && actualSettledPaise != null ->
                "Settled $HIDDEN_AMOUNT_MASK with $HIDDEN_AMOUNT_MASK$personSuffix — $HIDDEN_AMOUNT_MASK round-off"
            else -> fallback
        }
    }
    if (hasSystemSettlementContext && trimmed.isNotEmpty()) {
        return trimmed.replace(GENERATED_RUPEE_AMOUNT_REGEX, HIDDEN_AMOUNT_MASK)
    }
    return description.ifBlank { fallback }
}

fun formatMaskedTransactionTitle(
    transaction: TransactionEntity,
    amountsHidden: Boolean,
    linkedPersonName: String? = null,
    fallback: String = "Transaction",
): String = formatMaskedTransactionDescription(
    description = transaction.description,
    isSettlementRoundoff = transaction.isSettlementRoundoff,
    originalPendingPaise = transaction.originalPendingPaise,
    actualSettledPaise = transaction.actualSettledPaise,
    linkedPersonName = linkedPersonName ?: transaction.sharedWith.takeIf { it.isNotBlank() },
    hasSettlementMetadata = !transaction.settlementGroupId.isNullOrBlank(),
    amountsHidden = amountsHidden,
    fallback = fallback,
)

/**
 * Parses a percentage string (e.g. "1.15" or "7.75%") into exact integer basis points via BigDecimal.
 */
fun parsePercentBps(text: String): Int? =
    parsePaise(text.trim().removeSuffix("%"))?.coerceAtLeast(0L)
        ?.takeIf { it <= Int.MAX_VALUE.toLong() }?.toInt()

/**
 * Formats paise as a plain signed decimal rupee string for form field prefill (e.g. -105L -> "-1.05").
 */
fun formatPaiseInput(paise: Long): String = BigDecimal.valueOf(paise, 2).toPlainString()

/**
 * Parses user-entered monetary text (in Rupees) into exact Long paise without floating-point drift.
 *
 * Examples:
 *   "0" -> 0L
 *   "1" -> 100L
 *   "1.1" -> 110L
 *   "1.15" -> 115L
 *   "10.00" -> 1000L
 *   "1500.50" -> 150050L
 *   "-50.25" -> -5025L
 *
 * Malformed or blank text returns 0L. Amounts outside the Long paise range return null.
 */
fun parsePaise(text: String): Long? {
    val trimmed = text.trim().removePrefix("₹").trim().replace(",", "")
    val amount = trimmed.toBigDecimalOrNull() ?: return 0L
    if (amount <= MIN_ROUNDABLE_RUPEES || amount >= MAX_ROUNDABLE_RUPEES) return null
    if (amount.abs() < HALF_PAISE_IN_RUPEES) return 0L
    return amount.setScale(2, RoundingMode.HALF_UP).unscaledValue().longValueExact()
}

private val HALF_PAISE_IN_RUPEES = BigDecimal("0.005")
private val MIN_ROUNDABLE_RUPEES = BigDecimal.valueOf(Long.MIN_VALUE, 2) - HALF_PAISE_IN_RUPEES
private val MAX_ROUNDABLE_RUPEES = BigDecimal.valueOf(Long.MAX_VALUE, 2) + HALF_PAISE_IN_RUPEES
