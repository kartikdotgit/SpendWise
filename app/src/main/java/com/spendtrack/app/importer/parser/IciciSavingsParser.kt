package com.spendtrack.app.importer.parser

import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.normalization.MerchantNormalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class IciciSavingsParser : StatementParser {
    override val identifier = "ICICI_SAVINGS_V1"

    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.US)
    private val dateRegex = Regex("""^\s*\d+\s+(\d{2}\.\d{2}\.\d{4})\s+""")
    private val amountRegex = Regex("""([\d,]+\.\d{2})\s+([\d,]+\.\d{2})""")
    private val creditCueRegex = Regex(
        """\b(?:CR|CREDIT|CREDITED|DEPOSIT|SALARY|REFUND|CASHBACK|INTEREST|REVERSAL|DIVIDEND)\b""",
        RegexOption.IGNORE_CASE
    )
    private val creditCardCueRegex = Regex("""\bCREDIT\s*CARD\b""", RegexOption.IGNORE_CASE)

    private fun hasCreditCue(narration: String): Boolean =
        !creditCardCueRegex.containsMatchIn(narration) && creditCueRegex.containsMatchIn(narration)

    override fun parse(rawText: String, sourceFilename: String): List<NormalizedTransaction> {
        return parseText(rawText, sourceFilename)
    }

    private fun parseText(rawText: String, sourceFilename: String): List<NormalizedTransaction> {
        val lines = rawText.lines()
        val transactions = mutableListOf<NormalizedTransaction>()

        class TxBuilder {
            var dateEpochDay: Long = 0
            var amountPaise: Long = 0
            var direction: Direction = Direction.DEBIT
            var balanceAfterPaise: Long = 0
            val narrationLines = mutableListOf<String>()
            var lastBalanceInferred: Long? = null

            fun build(): NormalizedTransaction? {
                if (narrationLines.isEmpty()) return null

                var foundMatch = false
                for (i in narrationLines.indices) {
                    val match = amountRegex.find(narrationLines[i])
                    if (match != null) {
                        val amountStr = match.groupValues[1]
                        val balanceStr = match.groupValues[2]

                        val parsedAmt = parseStatementPaise(amountStr)
                        val parsedBal = parseStatementPaise(balanceStr)

                        balanceAfterPaise = parsedBal
                        amountPaise = parsedAmt

                        // Determine direction
                        val fullNarration = narrationLines.joinToString(" ")
                        val isSelf = fullNarration.contains("Self Trans", ignoreCase = true) ||
                                fullNarration.contains("/Self", ignoreCase = true)
                        val isSalary = fullNarration.contains("Salary", ignoreCase = true)

                        val prevBalance = lastBalanceInferred
                        if (prevBalance != null) {
                            direction = when {
                                parsedBal == prevBalance + parsedAmt -> Direction.CREDIT
                                parsedBal == prevBalance - parsedAmt -> Direction.DEBIT
                                parsedBal > prevBalance -> Direction.CREDIT
                                parsedBal < prevBalance -> Direction.DEBIT
                                isSalary || hasCreditCue(fullNarration) -> Direction.CREDIT
                                else -> Direction.DEBIT
                            }
                        } else {
                            // First transaction
                            if (parsedBal == parsedAmt || isSalary || hasCreditCue(fullNarration)) {
                                direction = Direction.CREDIT
                            } else {
                                direction = Direction.DEBIT
                            }
                        }

                        narrationLines[i] = narrationLines[i].replace(match.value, "").trim()
                        foundMatch = true
                        break
                    }
                }

                if (!foundMatch || amountPaise == 0L) {
                    return null
                }

                val cleanNarration = narrationLines.joinToString(" ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()

                // Extract reference number
                var ref: String? = null
                val rrnMatch = Regex("""\b(\d{12})\b""").find(cleanNarration)
                if (rrnMatch != null) {
                    ref = rrnMatch.groupValues[1]
                }

                val isSelf = cleanNarration.contains("Self Trans", ignoreCase = true) ||
                        cleanNarration.contains("/Self", ignoreCase = true)
                val isSalary = cleanNarration.contains("Salary", ignoreCase = true)

                val txType = when {
                    isSelf -> ImporterTransactionType.TRANSFER
                    isSalary -> ImporterTransactionType.INCOME
                    direction == Direction.CREDIT -> ImporterTransactionType.INCOME
                    else -> ImporterTransactionType.EXPENSE
                }

                val normMerchant = MerchantNormalizer.normalize(cleanNarration)

                return NormalizedTransaction(
                    dateEpochDay = dateEpochDay,
                    amountPaise = amountPaise,
                    direction = direction,
                    rawNarration = cleanNarration,
                    normalizedMerchant = normMerchant,
                    referenceNumber = ref,
                    transactionType = txType,
                    sourceAccountId = 0L,
                    balanceAfterPaise = balanceAfterPaise,
                    sourceFilename = sourceFilename,
                    parserIdentifier = identifier,
                    duplicateFingerprint = "${dateEpochDay}_${amountPaise}_${direction.name}_${cleanNarration.hashCode()}"
                )
            }
        }

        var currentTx: TxBuilder? = null
        val bufferedNarration = mutableListOf<String>()
        var passedHeader = false
        var lastBalance: Long? = null

        for (line in lines) {
            if (line.contains("Statement of Transactions") || line.contains("Cheque Number Transaction Remarks")) {
                passedHeader = true
            }
            if (!passedHeader) continue

            val dateMatch = dateRegex.find(line)
            if (dateMatch != null) {
                val parsedDate = runCatching { LocalDate.parse(dateMatch.groupValues[1], dateFormatter).toEpochDay() }.getOrNull()
                    ?: continue
                if (currentTx != null) {
                    if (bufferedNarration.isNotEmpty()) {
                        currentTx.narrationLines.addAll(bufferedNarration)
                    }
                    currentTx.lastBalanceInferred = lastBalance
                    val built = currentTx.build()
                    if (built != null) {
                        transactions.add(built)
                        lastBalance = built.balanceAfterPaise
                    }
                }

                val newTx = TxBuilder()
                newTx.dateEpochDay = parsedDate

                val rest = line.substring(dateMatch.range.last + 1).trim()
                if (rest.isNotBlank()) newTx.narrationLines.add(rest)

                bufferedNarration.clear()
                currentTx = newTx
            } else {
                val trimmed = line.trim()
                if (trimmed.isNotBlank() && !trimmed.startsWith("Legends for transactions") &&
                    !trimmed.contains("Sincerly") && !trimmed.contains("Page No") && !trimmed.contains("www.icici.bank.in")) {
                    bufferedNarration.add(trimmed)
                }
                if (trimmed.startsWith("Sincerly") || trimmed.startsWith("Legends for") || trimmed == "===POSITIONAL===") {
                    break
                }
            }
        }

        if (currentTx != null) {
            currentTx.narrationLines.addAll(bufferedNarration)
            currentTx.lastBalanceInferred = lastBalance
            val built = currentTx.build()
            if (built != null) {
                transactions.add(built)
            }
        }

        return transactions
    }
}
