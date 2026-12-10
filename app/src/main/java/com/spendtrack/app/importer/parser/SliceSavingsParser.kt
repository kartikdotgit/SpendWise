package com.spendtrack.app.importer.parser

import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

open class SliceSavingsBaseParser(override val identifier: String) : StatementParser {

    private val statementPeriodLineRegex = Regex(
        """^\d{1,2}\s+[A-Za-z]{3}\s+'\d{2}\s*-\s*\d{1,2}\s+[A-Za-z]{3}\s+'\d{2}$"""
    )
    private val pageNumberSlashRegex = Regex("""^\d+\s*/\s*\d+$""")
    private val pageFooterRegex = Regex("""^Page\s+\d+(?:\s*/\s*\d+|\s+of\s+\d+)?$""", RegexOption.IGNORE_CASE)
    private val inlineFooterTailRegex = Regex(
        """\s*(?:Generated\s+on\b.*|Need\s+help\?.*|slice\s+small\s+finance\s+bank\s*)$""",
        RegexOption.IGNORE_CASE
    )

    override fun parse(rawText: String, sourceFilename: String): List<NormalizedTransaction> {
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
            val trimmed = line.trim()
            if (trimmed == "===POSITIONAL===") {
                buildTx()
                inTx = false
                break
            }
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
                if (trimmed.isEmpty()) continue
                if (isPageBoundaryFooter(trimmed)) {
                    buildTx()
                    inTx = false
                    continue
                }
                if (isBoilerplateLine(trimmed)) continue
                if (inTx) {
                    val cleanedContinuation = trimmed.replace(inlineFooterTailRegex, "").trim()
                    if (cleanedContinuation.isNotEmpty()) {
                        currentNarration += " $cleanedContinuation"
                    }
                }
            }
        }
        buildTx()

        return transactions
    }

    private fun isPageBoundaryFooter(trimmed: String): Boolean =
        trimmed.startsWith("Generated on", ignoreCase = true) ||
            trimmed.startsWith("Need help?", ignoreCase = true) ||
            trimmed.contains("Contact our support team", ignoreCase = true) ||
            trimmed.equals("slice small finance bank", ignoreCase = true) ||
            pageFooterRegex.matches(trimmed) ||
            trimmed.startsWith("Page ", ignoreCase = true) ||
            trimmed.startsWith("End of statement", ignoreCase = true)

    private fun isBoilerplateLine(trimmed: String): Boolean =
        trimmed.contains("Opening balance", ignoreCase = true) ||
            trimmed.contains("Closing balance", ignoreCase = true) ||
            trimmed.startsWith("This is a computer generated", ignoreCase = true) ||
            trimmed.startsWith("This is a system generated", ignoreCase = true) ||
            pageNumberSlashRegex.matches(trimmed) ||
            statementPeriodLineRegex.matches(trimmed)

    private fun parseAmount(str: String): Long {
        val cleanStr = str.replace("₹", "").replace("-", "").trim()
        return parseStatementPaise(cleanStr)
    }
}

class SliceSavingsParser : SliceSavingsBaseParser("SLICE_SAVINGS_V1")
