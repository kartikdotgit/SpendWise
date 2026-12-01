package com.spendtrack.app.ui

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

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
fun formatIndianTrimmedMoney(paise: Long): String =
    if (paise % 100L == 0L) formatIndianWholeRupees(paise, rounded = false) else formatIndianMoney(paise)

fun money(paise: Long): String = formatIndianMoney(paise)

/**
 * Parses a percentage string (e.g. "1.15" or "7.75%") into exact integer basis points via BigDecimal.
 */
fun parsePercentBps(text: String): Int =
    parsePaise(text.trim().removeSuffix("%")).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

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
 * Malformed or blank text safely returns 0L.
 */
fun parsePaise(text: String): Long {
    val trimmed = text.trim().removePrefix("₹").trim().replace(",", "")
    if (trimmed.isEmpty()) return 0L
    return try {
        val bd = BigDecimal(trimmed)
        bd.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
    } catch (_: Exception) {
        0L
    }
}

/**
 * Formats an epoch-day integer into a localized "d MMM yyyy" string.
 *
 * If the input epochDay is invalid or out of range, safely returns "—"
 * without throwing an exception or re-running the failing date operation.
 */
fun formatEpochDate(epochDay: Long): String = try {
    val d = LocalDate.ofEpochDay(epochDay)
    "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())} ${d.year}"
} catch (_: Exception) {
    "—"
}

/**
 * Formats an epoch-day integer with the full month name (e.g. "26 November 2026").
 */
fun formatFullEpochDate(epochDay: Long): String = try {
    val d = LocalDate.ofEpochDay(epochDay)
    "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${d.year}"
} catch (_: Exception) {
    "—"
}

private val ddMmmYyyyFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH)

/**
 * Formats an epoch-day integer into "dd-MMM-yyyy" (e.g. "26-Nov-2026").
 */
fun formatDdMmmYyyy(epochDay: Long): String = try {
    LocalDate.ofEpochDay(epochDay).format(ddMmmYyyyFormatter)
} catch (_: Exception) {
    "—"
}

