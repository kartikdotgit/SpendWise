package com.spendtrack.app.importer.parser

import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.ui.parsePaise
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

open class SliceSavingsBaseParser(override val identifier: String) : StatementParser {

    override fun parse(rawText: String, sourceFilename: String): List<NormalizedTransaction> {
        val trimmed = rawText.trim()
        if (looksLikeCsv(trimmed)) {
            val csvTxs = parseCsv(trimmed, sourceFilename)
            if (csvTxs.isNotEmpty()) return csvTxs
        }
        val lines = rawText.lines()
        val transactions = mutableListOf<NormalizedTransaction>()

        val dateRegex = Regex("""^\s*(\d{2}\s+[A-Za-z]{3}\s+'\d{2})\s+""")

        val dateFormatter = DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("dd MMM ''yy")
            .toFormatter(Locale.ENGLISH)

        var dateEpochDay: Long = 0
        var amountPaise: Long = 0
        var direction: Direction = Direction.DEBIT
        var referenceNumber: String? = null
        var balanceAfterPaise: Long = 0
        var currentNarration = ""
        var inTx = false

        fun classifyParsedRow(cleanNarration: String, defaultDir: Direction): Pair<Direction, ImporterTransactionType> {
            val isInterest = SavingsInterestCalculator.isAutomatedInterestDescription(cleanNarration) ||
                cleanNarration.startsWith("Daily interest cr.", ignoreCase = true)
            return if (isInterest) {
                Direction.CREDIT to ImporterTransactionType.INTEREST
            } else {
                defaultDir to ImporterTransactionType.UNKNOWN
            }
        }

        fun buildTx() {
            if (inTx) {
                val cleanNarration = currentNarration.trim().replace(Regex("""\s+"""), " ")
                val (resolvedDir, resolvedType) = classifyParsedRow(cleanNarration, direction)
                transactions.add(
                    NormalizedTransaction(
                        dateEpochDay = dateEpochDay,
                        amountPaise = amountPaise,
                        direction = resolvedDir,
                        rawNarration = cleanNarration,
                        normalizedMerchant = "",
                        referenceNumber = referenceNumber,
                        transactionType = resolvedType,
                        sourceAccountId = 0L,
                        balanceAfterPaise = balanceAfterPaise,
                        sourceFilename = sourceFilename,
                        parserIdentifier = identifier,
                        duplicateFingerprint = "${dateEpochDay}_${amountPaise}_${resolvedDir.name}_${cleanNarration.hashCode()}"
                    )
                )
            }
        }

        var passedHeader = false

        for (line in lines) {
            if (line.contains("DETAILS") && line.contains("REF NO.") && line.contains("AMOUNT")) {
                passedHeader = true
                continue
            }
            if (!passedHeader) continue

            val dateMatch = dateRegex.find(line)
            if (dateMatch != null && line.contains("₹")) {
                val parsedDate = runCatching { LocalDate.parse(dateMatch.groupValues[1], dateFormatter).toEpochDay() }.getOrNull()
                    ?: continue
                val parts = line.trim().split(Regex("""\s+"""))
                if (parts.size >= 6) {
                    buildTx()
                    dateEpochDay = parsedDate
                    val balanceStr = parts.last()
                    val amountStr = parts[parts.size - 2]

                    balanceAfterPaise = parseAmount(balanceStr)
                    amountPaise = parseAmount(amountStr)

                    direction = if (amountStr.contains("-")) Direction.DEBIT else Direction.CREDIT
                    referenceNumber = parts[parts.size - 3]

                    // Date occupies 3 whitespace tokens (e.g. 05 Sep '26), so narration runs from index 3 to size - 3
                    val narrationEnd = parts.size - 3
                    currentNarration = if (narrationEnd > 3) {
                        parts.subList(3, narrationEnd).joinToString(" ")
                    } else {
                        ""
                    }
                    inTx = true
                }
            } else {
                if (inTx && line.isNotBlank() && !line.contains("Page ") && !line.contains("Opening balance")) {
                    currentNarration += " " + line.trim()
                }
            }
        }
        buildTx()

        return transactions
    }

    private fun looksLikeCsv(text: String): Boolean {
        val header = text.lineSequence().firstOrNull { it.isNotBlank() }?.lowercase(Locale.ENGLISH).orEmpty()
        return header.contains(",") && header.contains("date") && (header.contains("amount") || header.contains("credit"))
    }

    private fun parseCsv(rawText: String, sourceFilename: String): List<NormalizedTransaction> {
        val rows = rawText.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        if (rows.size < 2) return emptyList()
        val dateFormatters = listOf(
            DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd-MMM-yyyy").toFormatter(Locale.ENGLISH),
            DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd MMM ''yy").toFormatter(Locale.ENGLISH),
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd/MM/yyyy").toFormatter(Locale.ENGLISH),
        )
        fun parseCsvDate(raw: String): Long? = dateFormatters.firstNotNullOfOrNull { fmt ->
            runCatching { LocalDate.parse(raw.trim(), fmt).toEpochDay() }.getOrNull()
        }

        val result = mutableListOf<NormalizedTransaction>()
        for (line in rows.drop(1)) {
            val cols = splitCsvLine(line)
            if (cols.size < 3) continue
            val parsedDate = parseCsvDate(cols[0]) ?: continue
            val narration = cols[1].trim().replace(Regex("""\s+"""), " ")
            if (narration.isBlank()) continue
            val ref = if (cols.size >= 5) cols[2].trim().takeIf { it.isNotBlank() } else null
            val amountRaw = if (cols.size >= 5) cols[3] else cols[2]
            val balRaw = cols.lastOrNull()?.takeIf { cols.size >= 4 && it != amountRaw }
            val amtPaise = parseAmount(amountRaw)
            if (amtPaise <= 0L) continue
            val isInterest = SavingsInterestCalculator.isAutomatedInterestDescription(narration) ||
                narration.startsWith("Daily interest cr.", ignoreCase = true)
            val dir = if (isInterest || !amountRaw.contains("-")) Direction.CREDIT else Direction.DEBIT
            val type = if (isInterest) ImporterTransactionType.INTEREST else ImporterTransactionType.UNKNOWN
            val balPaise = balRaw?.let { parseAmount(it) }?.takeIf { balRaw.any(Char::isDigit) }
            result += NormalizedTransaction(
                dateEpochDay = parsedDate,
                amountPaise = amtPaise,
                direction = dir,
                rawNarration = narration,
                normalizedMerchant = "",
                referenceNumber = ref,
                transactionType = type,
                sourceAccountId = 0L,
                balanceAfterPaise = balPaise,
                sourceFilename = sourceFilename,
                parserIdentifier = identifier,
                duplicateFingerprint = "${parsedDate}_${amtPaise}_${dir.name}_${narration.hashCode()}",
            )
        }
        return result
    }

    private fun splitCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (c in line) {
            when {
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> {
                    out += sb.toString()
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
        }
        out += sb.toString()
        return out
    }

    private fun parseAmount(str: String): Long {
        val cleanStr = str.replace("₹", "").replace("-", "").trim()
        return parsePaise(cleanStr)
    }
}

class SliceSavingsParser : SliceSavingsBaseParser("SLICE_SAVINGS_V1")
