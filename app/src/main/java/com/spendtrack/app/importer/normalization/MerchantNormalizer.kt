package com.spendtrack.app.importer.normalization

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

object MerchantNormalizer {
    private val sliceInterestRegex = Regex(
        """^(?:Daily\s+interest\s+cr\.|Interest\s+Cr\.|Interest)\s+for\s+(\d{2}-[A-Za-z]{3}-\d{4})\b""",
        RegexOption.IGNORE_CASE
    )
    private val credRegex = Regex("""\bCRED\b""")
    private val interestInputFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("dd-MMM-yyyy")
        .toFormatter(Locale.ENGLISH)
    private val interestOutputFormatter = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH)

    fun normalize(rawNarration: String): String {
        val trimmed = rawNarration.trim()
        val interestMatch = sliceInterestRegex.find(trimmed)
        if (interestMatch != null) {
            val rawDate = interestMatch.groupValues[1]
            val formattedDate = runCatching {
                LocalDate.parse(rawDate, interestInputFormatter).format(interestOutputFormatter)
            }.getOrDefault(rawDate)
            return "Interest for $formattedDate"
        }

        val upper = rawNarration.uppercase()
        
        if (upper.contains("SWIGGY")) return "Swiggy"
        if (upper.contains("ZOMATO")) return "Zomato"
        if (upper.contains("AMAZONGROCERY")) return "Amazon Grocery"
        if (upper.contains("D MART") || upper.contains("DMART")) return "D-Mart"
        if (upper.contains("PMPML")) return "PMPML"
        if (credRegex.containsMatchIn(upper)) return "CRED"
        if (upper.contains("AMAZON PAY")) return "Amazon Pay"
        
        // Remove UPI prefixes/suffixes roughly
        var normalized = rawNarration
        val upiPattern = Regex("UPI-(?:Debit|Credit)-[a-zA-Z0-9]+-(.*)")
        val match = upiPattern.find(normalized)
        if (match != null) {
            normalized = match.groupValues[1]
        }
        
        // Fallback cleanup
        normalized = normalized.split("-").firstOrNull()?.trim() ?: normalized
        normalized = normalized.split("@").firstOrNull()?.trim() ?: normalized
        
        return normalized.takeIf { it.isNotBlank() } ?: rawNarration
    }
}
