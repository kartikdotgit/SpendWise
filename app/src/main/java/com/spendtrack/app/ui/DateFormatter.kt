package com.spendtrack.app.ui

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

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
