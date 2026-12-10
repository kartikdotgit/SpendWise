package com.spendtrack.app.importer.parser

import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.normalization.MerchantNormalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

class SbiSavingsParser : StatementParser {
    override val identifier = "SBI_SAVINGS_V1"

    private val dateFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendOptional(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("d-MMM-yyyy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("dd MMM yy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("d MMM yy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("dd-MMM-yy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("d-MMM-yy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("d/M/yyyy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("d-M-yyyy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("dd/MM/yy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("d/M/yy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("dd-MM-yy", Locale.US))
        .appendOptional(DateTimeFormatter.ofPattern("d-M-yy", Locale.US))
        .toFormatter(Locale.US)

    // Regex to detect beginning of transaction: e.g. "25 Sep 2026", "25-Sep-2026", "25/09/2026", "1 Sep 2026"
    private val dateStartRegex = Regex("""^\s*(\d{1,2}(?:[\s-]+[A-Za-z]{3}[\s-]+|[/-]\d{1,2}[/-])\d{2,4})\b""")
    private val openingBalanceRegex = Regex("""(?:Opening\s+Balance|Brought\s+Forward)\s*:?\s*([\d,]+\.\d{2})""", RegexOption.IGNORE_CASE)
    private val creditCueRegex = Regex("""\b(?:DEP\s+TFR|UPI/CR|CR|INTEREST\s+CREDIT|CREDIT|CREDITED|SALARY|REFUND|DEPOSIT|CASHBACK)\b|/CR/""")
    private val debitCueRegex = Regex("""\b(?:WDL\s+TFR|UPI/DR|DR|DEBIT|WITHDRAWAL)\b|/DR/""")
    private val creditCardCueRegex = Regex("""\bCREDIT\s*CARD\b""")
    private val interestCueRegex = Regex("""\b(?:INTEREST\s+CREDIT|INT\.PD|INTEREST)\b""")
    private val selfTransferCueRegex = Regex("""/SELF\b|\bSELF\b|\bTRANSFER\s+TO\s+SELF\b|\bOWN\s+A/?C\b""")
    private val pageFooterRegex = Regex("""^PAGE\s+\d+(?:\s+OF\s+\d+|\s*/\s*\d+)?$""")

    // Amount patterns in SBI statements:
    // 1. Withdrawal line: - <withdrawal> - <balance> (e.g. "- 4,891.04 - 0.00")
    private val withdrawalDashPattern = Regex("""-\s+([\d,]+\.\d{2})\s+-\s+([\d,]+\.\d{2})""")
    // 2. Deposit line: - - <deposit> <balance> (e.g. "- - 4,889.00 4,889.00")
    private val depositDashPattern = Regex("""-\s+-\s+([\d,]+\.\d{2})\s+([\d,]+\.\d{2})""")
    // 3. Fallback: <amount> <balance>
    private val genericTwoAmountsPattern = Regex("""([\d,]+\.\d{2})\s+([\d,]+\.\d{2})""")

    override fun parse(rawText: String, sourceFilename: String): List<NormalizedTransaction> {
        val lines = rawText.lines()
        val transactions = mutableListOf<NormalizedTransaction>()

        class SbiTxCollector {
            var dateEpochDay: Long = 0
            var explicitDirection: Direction? = null
            var amountPaise: Long = 0
            var balanceAfterPaise: Long = 0
            var refNumber: String? = null
            val rawLines = mutableListOf<String>()

            fun build(lastBalancePaise: Long?): Pair<NormalizedTransaction?, Long?> {
                if (rawLines.isEmpty()) return null to lastBalancePaise

                val fullText = rawLines.joinToString(" ")
                val upperText = fullText.uppercase()

                // Parse amounts from the collected lines
                var direction = explicitDirection
                var parsedAmt: Long? = null
                var parsedBal: Long? = null

                for (line in rawLines) {
                    val wMatch = withdrawalDashPattern.find(line)
                    if (wMatch != null) {
                        parsedAmt = parseStatementPaise(wMatch.groupValues[1])
                        parsedBal = parseStatementPaise(wMatch.groupValues[2])
                        direction = Direction.DEBIT
                        break
                    }

                    val dMatch = depositDashPattern.find(line)
                    if (dMatch != null) {
                        parsedAmt = parseStatementPaise(dMatch.groupValues[1])
                        parsedBal = parseStatementPaise(dMatch.groupValues[2])
                        direction = Direction.CREDIT
                        break
                    }
                }

                var usedGenericFallback = false
                if (parsedAmt == null) {
                    // Try generic amount matching from bottom lines
                    for (i in rawLines.indices.reversed()) {
                        val m = genericTwoAmountsPattern.find(rawLines[i])
                        if (m != null) {
                            parsedAmt = parseStatementPaise(m.groupValues[1])
                            parsedBal = parseStatementPaise(m.groupValues[2])
                            usedGenericFallback = true
                            break
                        }
                    }
                }

                if (parsedAmt == null || parsedAmt == 0L || parsedBal == null) {
                    return null to lastBalancePaise
                }

                if (direction == null) {
                    direction = when {
                        lastBalancePaise != null && parsedBal == lastBalancePaise + parsedAmt -> Direction.CREDIT
                        lastBalancePaise != null && parsedBal == lastBalancePaise - parsedAmt -> Direction.DEBIT
                        lastBalancePaise != null && parsedBal > lastBalancePaise -> Direction.CREDIT
                        lastBalancePaise != null && parsedBal < lastBalancePaise -> Direction.DEBIT
                        lastBalancePaise == null && parsedBal == parsedAmt -> Direction.CREDIT
                        !creditCardCueRegex.containsMatchIn(upperText) && creditCueRegex.containsMatchIn(upperText) -> Direction.CREDIT
                        debitCueRegex.containsMatchIn(upperText) -> Direction.DEBIT
                        else -> Direction.DEBIT
                    }
                }

                val finalDirection = direction

                // Extract reference number
                var reference = refNumber
                if (reference == null) {
                    val upiMatch = Regex("""UPI/(?:CR|DR)/(\d{12})/""").find(fullText)
                    if (upiMatch != null) {
                        reference = upiMatch.groupValues[1]
                    } else {
                        val genUpiMatch = Regex("""\b(\d{12})\b""").find(fullText)
                        if (genUpiMatch != null) {
                            reference = genUpiMatch.groupValues[1]
                        }
                    }
                }

                // Determine transaction type
                val txType = when {
                    finalDirection == Direction.CREDIT && interestCueRegex.containsMatchIn(upperText) -> ImporterTransactionType.INTEREST
                    selfTransferCueRegex.containsMatchIn(upperText) -> ImporterTransactionType.TRANSFER
                    finalDirection == Direction.CREDIT && upperText.contains("SALARY") -> ImporterTransactionType.INCOME
                    finalDirection == Direction.CREDIT -> ImporterTransactionType.INCOME
                    else -> ImporterTransactionType.EXPENSE
                }

                val cleanNarration = fullText
                    .replace(withdrawalDashPattern, "")
                    .replace(depositDashPattern, "")
                    .let { if (usedGenericFallback) it.replace(genericTwoAmountsPattern, "") else it }
                    .replace(Regex("""\s+"""), " ")
                    .trim()

                val normalizedMerchant = MerchantNormalizer.normalize(cleanNarration)

                val tx = NormalizedTransaction(
                    dateEpochDay = dateEpochDay,
                    amountPaise = parsedAmt,
                    direction = finalDirection,
                    rawNarration = cleanNarration,
                    normalizedMerchant = normalizedMerchant,
                    referenceNumber = reference,
                    transactionType = txType,
                    sourceAccountId = 0L,
                    balanceAfterPaise = parsedBal,
                    sourceFilename = sourceFilename,
                    parserIdentifier = identifier,
                    duplicateFingerprint = "${dateEpochDay}_${parsedAmt}_${finalDirection.name}_${cleanNarration.hashCode()}"
                )
                return tx to parsedBal
            }
        }

        var currentCollector: SbiTxCollector? = null
        var inTxSection = false
        var lastBalancePaise: Long? = openingBalanceRegex.find(rawText)?.let { parseStatementPaise(it.groupValues[1]) }

        fun flushCurrent() {
            val collector = currentCollector ?: return
            val (tx, nextBal) = collector.build(lastBalancePaise)
            if (tx != null) {
                transactions.add(tx)
                lastBalancePaise = nextBal
            }
            currentCollector = null
        }

        fun isRepeatedPageHeaderOrFooter(upper: String): Boolean =
            upper.contains("PLEASE DO NOT SHARE") ||
                upper.contains("THIS IS A COMPUTER GENERATED") ||
                upper.contains("THIS IS A SYSTEM GENERATED") ||
                pageFooterRegex.matches(upper) ||
                upper.startsWith("PAGE ") ||
                upper.startsWith("STATEMENT OF ACCOUNT") ||
                upper.startsWith("STATE BANK OF INDIA") ||
                upper.startsWith("ACCOUNT NAME") ||
                upper.startsWith("ACCOUNT NUMBER") ||
                upper.startsWith("BRANCH:") ||
                (upper.contains("TXN DATE") && upper.contains("DESCRIPTION"))

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isBlank()) continue
            if (line == "===POSITIONAL===") {
                flushCurrent()
                break
            }

            val upper = line.uppercase()
            if (upper.contains("STATEMENT OF ACCOUNT") || upper.contains("TXN DATE") || upper.contains("VALUE DATE") || upper.contains("DESCRIPTION") || upper.contains("BALANCE")) {
                inTxSection = true
            }

            if (!inTxSection) continue

            // True end-of-statement markers (note: "PLEASE DO NOT SHARE" is a per-page footer, NOT end-of-statement)
            if (upper.contains("**END OF STATEMENT**") ||
                upper.contains("END OF STATEMENT") ||
                ((transactions.isNotEmpty() || currentCollector != null) &&
                    (upper.contains("CLOSING BALANCE") || upper.contains("STATEMENT SUMMARY")))) {
                flushCurrent()
                break
            }

            if (isRepeatedPageHeaderOrFooter(upper)) {
                flushCurrent()
                continue
            }

            val dateMatch = dateStartRegex.find(line)
            if (dateMatch != null) {
                // Parse date
                val dateStr = dateMatch.groupValues[1].replace(Regex("""\s+"""), " ").trim()
                val parsedDate = runCatching { LocalDate.parse(dateStr, dateFormatter) }.getOrNull()

                if (parsedDate != null) {
                    // Finalize previous
                    flushCurrent()

                    currentCollector = SbiTxCollector().apply {
                        dateEpochDay = parsedDate.toEpochDay()
                    }

                    // Check rest of line for narration/amounts
                    var rest = line.substring(dateMatch.range.last + 1).trim()
                    // Strip optional second value date if identical/date-like
                    val secondDateMatch = dateStartRegex.find(rest)
                    if (secondDateMatch != null) {
                        rest = rest.substring(secondDateMatch.range.last + 1).trim()
                    }

                    if (rest.isNotBlank()) {
                        currentCollector?.rawLines?.add(rest)
                    }
                    continue
                }
            }

            // Continuation line for current transaction
            currentCollector?.rawLines?.add(line)
        }

        flushCurrent()

        return transactions
    }
}
