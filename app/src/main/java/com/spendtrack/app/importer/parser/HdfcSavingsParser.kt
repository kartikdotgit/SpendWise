package com.spendtrack.app.importer.parser

import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class HdfcSavingsParser : StatementParser {
    override val identifier = "HDFC_SAVINGS_V1"

    private val valueDateRegex = Regex("""^\d{2}/\d{2}/\d{2}$""")
    private val creditCueRegex = Regex(
        """\b(?:CR|CREDIT|CREDITED|DEP|DEPOSIT|SALARY|REFUND|INTEREST|CASHBACK|DIVIDEND)\b""",
        RegexOption.IGNORE_CASE
    )
    private val creditCardCueRegex = Regex("""\bCREDIT\s*CARD\b""", RegexOption.IGNORE_CASE)

    override fun parse(rawText: String, sourceFilename: String): List<NormalizedTransaction> {
        val lines = rawText.lines()
        val transactions = mutableListOf<NormalizedTransaction>()

        val dateRegex = Regex("""^\s*(\d{2}/\d{2}/\d{2})\s+""")
        val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/yy")

        var dateEpochDay: Long = 0
        var amountPaise: Long = 0
        var direction: Direction = Direction.DEBIT
        var referenceNumber: String? = null
        var balanceAfterPaise: Long = 0
        var lastBalance: Long? = null
        var currentNarration = ""
        var inTx = false

        fun inferInitialDirection(narration: String, amountToken: String): Direction {
            if (amountToken.endsWith("Cr", ignoreCase = true)) return Direction.CREDIT
            if (amountToken.endsWith("Dr", ignoreCase = true)) return Direction.DEBIT
            val hasCreditCue = !creditCardCueRegex.containsMatchIn(narration) && creditCueRegex.containsMatchIn(narration)
            return if (hasCreditCue) Direction.CREDIT else Direction.DEBIT
        }

        fun buildTx() {
            if (inTx) {
                val cleanNarration = currentNarration.trim().replace(Regex("""\s+"""), " ")
                transactions.add(
                    NormalizedTransaction(
                        dateEpochDay = dateEpochDay,
                        amountPaise = amountPaise,
                        direction = direction,
                        rawNarration = cleanNarration,
                        normalizedMerchant = "",
                        referenceNumber = referenceNumber,
                        transactionType = ImporterTransactionType.UNKNOWN,
                        sourceAccountId = 0L,
                        balanceAfterPaise = balanceAfterPaise,
                        sourceFilename = sourceFilename,
                        parserIdentifier = identifier,
                        duplicateFingerprint = "${dateEpochDay}_${amountPaise}_${direction.name}_${cleanNarration.hashCode()}"
                    )
                )
            }
        }

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed == "===POSITIONAL===") {
                buildTx()
                inTx = false
                break
            }
            val dateMatch = dateRegex.find(line)
            if (dateMatch != null) {
                val parsedDate = runCatching { LocalDate.parse(dateMatch.groupValues[1], dateFormatter).toEpochDay() }.getOrNull()
                    ?: continue
                val parts = trimmed.split(Regex("""\s+"""))
                if (parts.size >= 4) {
                    buildTx()
                    dateEpochDay = parsedDate
                    val balanceStr = parts.last()
                    val amountStr = parts[parts.size - 2]

                    val valueDateIdx = (parts.size - 3 downTo 1).firstOrNull { valueDateRegex.matches(parts[it]) } ?: -1

                    val refNo = if (valueDateIdx > 2) parts[valueDateIdx - 1] else null
                    val narrationEnd = if (valueDateIdx > 1) (if (refNo != null) valueDateIdx - 1 else valueDateIdx) else parts.size - 2

                    currentNarration = if (narrationEnd > 1) parts.subList(1, narrationEnd).joinToString(" ") else ""

                    balanceAfterPaise = parseAmount(balanceStr)
                    amountPaise = parseAmount(amountStr)

                    val prev = lastBalance
                    direction = when {
                        prev == null -> inferInitialDirection(currentNarration, amountStr)
                        balanceAfterPaise == prev + amountPaise -> Direction.CREDIT
                        balanceAfterPaise == prev - amountPaise -> Direction.DEBIT
                        balanceAfterPaise > prev -> Direction.CREDIT
                        balanceAfterPaise < prev -> Direction.DEBIT
                        else -> inferInitialDirection(currentNarration, amountStr)
                    }
                    lastBalance = balanceAfterPaise
                    referenceNumber = refNo
                    inTx = true
                }
            } else {
                if (trimmed.contains("STATEMENT SUMMARY") ||
                    trimmed.contains("HDFC BANK LIMITED") ||
                    trimmed.startsWith("Page No", ignoreCase = true) ||
                    trimmed.startsWith("*Closing balance", ignoreCase = true) ||
                    trimmed.startsWith("Registered Office Address", ignoreCase = true)) {
                    buildTx()
                    inTx = false
                } else if (inTx && trimmed.isNotBlank()) {
                    currentNarration += " $trimmed"
                }
            }
        }
        buildTx()

        return transactions
    }
    
    private fun parseAmount(str: String): Long {
        val cleanStr = str.replace("Cr", "").replace("Dr", "").trim()
        return parseStatementPaise(cleanStr)
    }
}
