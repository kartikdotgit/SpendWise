package com.spendtrack.app.importer.parser

import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

class IciciCreditCardParser : StatementParser {
    override val identifier = "ICICI_CC_V1"

    private val dateRegex = Regex("""^\s*(\d{2}/\d{2}/\d{4})\s+""")
    private val trailingAmountRegex = Regex("""([\d,]+\.\d{2})(?:\s*(CR))?\s*$""", RegexOption.IGNORE_CASE)
    private val integerTokenRegex = Regex("""^-?\d+$""")
    private val whitespaceRegex = Regex("""\s+""")
    private val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")
        .withResolverStyle(ResolverStyle.STRICT)

    override fun parse(rawText: String, sourceFilename: String): List<NormalizedTransaction> {
        val lines = rawText.lines()
        val transactions = mutableListOf<NormalizedTransaction>()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed == "===POSITIONAL===") break
            val dateMatch = dateRegex.find(trimmed)
            if (dateMatch != null) {
                val dateStr = dateMatch.groupValues[1]
                val dateEpochDay = runCatching {
                    LocalDate.parse(dateStr, dateFormatter).toEpochDay()
                }.getOrNull() ?: continue

                val amountMatch = trailingAmountRegex.find(trimmed) ?: continue
                val amountPaise = parseAmount(amountMatch.groupValues[1])
                if (amountPaise <= 0L) continue
                val isCr = amountMatch.groupValues[2].equals("CR", ignoreCase = true)
                val direction = if (isCr) Direction.CREDIT else Direction.DEBIT

                val prefixParts = trimmed.substring(0, amountMatch.range.first).trim().split(whitespaceRegex)
                if (prefixParts.size >= 3) {
                    val refNo = prefixParts[1]
                    val narrationEnd = if (prefixParts.size > 3 && integerTokenRegex.matches(prefixParts.last())) {
                        prefixParts.size - 1
                    } else {
                        prefixParts.size
                    }
                    val narration = prefixParts.subList(2, narrationEnd).joinToString(" ")
                    if (narration.isBlank()) continue

                    val type = when {
                        direction == Direction.CREDIT && (narration.contains("Payment", true) || narration.contains("Auto Debit", true)) -> ImporterTransactionType.CARD_PAYMENT
                        direction == Direction.CREDIT -> ImporterTransactionType.REFUND
                        else -> ImporterTransactionType.EXPENSE
                    }

                    transactions.add(
                        NormalizedTransaction(
                            dateEpochDay = dateEpochDay,
                            amountPaise = amountPaise,
                            direction = direction,
                            rawNarration = narration,
                            normalizedMerchant = "",
                            referenceNumber = refNo,
                            transactionType = type,
                            sourceAccountId = 0L,
                            balanceAfterPaise = null,
                            sourceFilename = sourceFilename,
                            parserIdentifier = identifier,
                            duplicateFingerprint = "${dateEpochDay}_${amountPaise}_${direction.name}_${narration.hashCode()}"
                        )
                    )
                }
            }
        }

        return transactions
    }
    
    private fun parseAmount(str: String): Long {
        val cleanStr = str.replace("CR", "").trim()
        return parseStatementPaise(cleanStr)
    }
}
