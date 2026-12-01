package com.spendtrack.app.notifications

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.TransactionType
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class CapturedNotificationInput(
    val sourcePackage: String,
    val postedAt: Long,
    val title: String,
    val text: String,
    val bigText: String = "",
    val subText: String = "",
) {
    val preferredBody: String
        get() = bigText.trim().ifBlank { text.trim() }
}

enum class RejectionReason(val label: String) {
    NON_ALLOWLISTED_PACKAGE("Package not allowlisted"),
    APP_DISABLED_IN_SETTINGS("App disabled in allowlist"),
    MUTED_BY_USER_RULE("Muted by user rule"),
    OTP_OR_AUTH("OTP or verification code"),
    PROMOTIONAL_OFFER("Promotional offer"),
    PAYMENT_REQUEST_OR_MANDATE("Payment request or unexecuted mandate"),
    FAILED_OR_REVERSED("Failed or declined alert"),
    NOT_A_TRANSACTION("No valid transaction amount or cue"),
}

data class ParsedNotificationTransaction(
    val rawTitle: String,
    val rawText: String,
    val sourcePackage: String,
    val postedAt: Long,
    val amountBigDecimal: BigDecimal,
    val amountPaise: Long,
    val type: TransactionType,
    val merchantName: String,
    val matchedAccountId: Long?,
    val destinationAccountId: Long?,
    val matchedByLastFour: Boolean,
    val extractedAccountSuffixes: List<String>,
    val utrOrRef: String?,
    val isDebitLeg: Boolean = false,
    val isCreditLeg: Boolean = false,
    val hasSelfTransferCue: Boolean = false,
)

sealed class ParseOutcome {
    data class Parsed(val transaction: ParsedNotificationTransaction) : ParseOutcome()
    data class Ignored(val reason: RejectionReason, val detail: String) : ParseOutcome()
}

/**
 * 100% offline regex parser for Indian bank SMS, banking app, and UPI notifications.
 * Uses [BigDecimal] and exact integer paise—never Double or Float.
 */
object OfflineTransactionParser {

    private val MAX_PAISE_BD = BigDecimal(Long.MAX_VALUE)

    // Hard Noise Filters
    private val otpAuthRegex = Regex(
        """\b(?:otp|one[\s-]?time\s+password|verification\s+code|login\s+code|passcode|auth(?:entication)?\s+code|security\s+code|mpin)\b""",
        RegexOption.IGNORE_CASE
    )
    private val promoRegex = Regex(
        """\b(?:pre[\s-]?approved|win\s+up\s*to|cashback\s+offer|apply\s+now|limit\s+increase|instant\s+loan|get\s+up\s*to|avail\s+(?:now|offer)|unlock\s+offer|exclusive\s+offer|upgrade\s+your\s+card|flat\s+\d+%\s+off|zero\s+processing\s+fee|claim\s+(?:now|your\s+reward))\b""",
        RegexOption.IGNORE_CASE
    )
    private val requestMandateRegex = Regex(
        """\b(?:requested\s*(?:₹|rs\.?|inr|\d)|has\s+requested|collect\s+request|payment\s+request|mandate\s+(?:created|registered|approved|modified|paused|revoked|set\s*up)|autopay\s+(?:created|registered|set\s*up|paused)|approve\s+to\s+pay|awaiting\s+(?:your\s+)?approval|request\s+to\s+pay)\b|requested\s*₹""",
        RegexOption.IGNORE_CASE
    )
    private val failedRegex = Regex(
        """\b(?:failed|declined|unsuccessful|insufficient\s+balance|reversed\s+without\s+credit|could\s+not\s+be\s+processed|transaction\s+rejected|payment\s+rejected|timed\s+out)\b""",
        RegexOption.IGNORE_CASE
    )
    private val reversedWordRegex = Regex("""\breversed\b""", RegexOption.IGNORE_CASE)
    private val reversalCreditCueRegex = Regex("""\b(?:credited|refund(?:ed)?)\b""", RegexOption.IGNORE_CASE)

    // Amount Parsing
    private val currencyAmountRegex = Regex(
        """(?:₹|Rs\.?|INR)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    private val unprefixedTxAmountRegex = Regex(
        """\b(?:debited|credited|spent|paid|received|sent)\s+(?:by|for|of|with)\s+([0-9][0-9,]*(?:\.[0-9]{1,2})?)\b(?!\s*%)""",
        RegexOption.IGNORE_CASE
    )
    private val balanceKeywordRegex = Regex(
        """\b(?:avl\.?\s*bal(?:ance)?|available\s+bal(?:ance)?|curr(?:ent)?\s+bal(?:ance)?|closing\s+bal(?:ance)?|total\s+bal(?:ance)?|bal(?:ance)?|avl\.?\s*lmt|available\s+lmt|available\s+limit|credit\s+limit)\b""",
        RegexOption.IGNORE_CASE
    )
    private val balanceBreakVerbRegex = Regex(
        """\b(?:debited|credited|spent|paid|received|sent|refund(?:ed)?|charged|withdrawn)\b|₹|\brs\.?|\binr\b""",
        RegexOption.IGNORE_CASE
    )

    // Transaction Cue & Type Classification
    private val anyTxCueRegex = Regex(
        """\b(?:debited|debit|spent|paid|sent|withdrawn|charged|purchase|auto[\s-]?debited|autopay\s+debited|credited|credit|received|refund(?:ed)?|cashback|deposited|interest\s+cr\.?|interest\s+credited|self[\s-]?transfer|cc\s+repayment|credit\s+card\s+(?:bill\s+)?payment|billpay|trf\s+to|transferred|you've\s+got|payment\s+received)\b|\bgot\s*(?:₹|(?:rs\.?|inr)(?=\s|\d))""",
        RegexOption.IGNORE_CASE
    )
    private val explicitTransferRegex = Regex(
        """\b(?:self[\s-]?transfer|to\s+self|own\s+a/?c|own\s+account|cc\s+repayment|credit\s+card\s+(?:bill\s+)?payment|card\s+bill\s+payment|billpay\s+to\s+own\s+card|repayment\s+towards\s+(?:credit\s+)?card|paid\s+towards\s+[^.]*credit\s+card|transferred\s+to\s+own)\b""",
        RegexOption.IGNORE_CASE
    )
    private val refundCreditCueRegex = Regex(
        """\b(?:refund(?:ed)?|credited\s+back|cashback|reversed\s+[^.\n]*\bcredited|credited\s+[^.\n]*\breversal)\b""",
        RegexOption.IGNORE_CASE
    )
    private val nonTransferIncomeCueRegex = Regex(
        """\b(?:interest(?:\s+cr\.?|\s+credited)?|cashback|refund(?:ed)?|salary|dividend|reimbursement|bonus)\b""",
        RegexOption.IGNORE_CASE
    )
    private val selfNameHonorificTokens = setOf("mr", "mrs", "ms", "miss", "shri", "smt", "dr", "er")
    private val businessCounterpartyTokens = setOf(
        "pvt", "ltd", "llp", "inc", "corp", "enterprises", "enterprise", "traders",
        "store", "stores", "mart", "india", "technologies", "tech", "solutions",
        "services", "agency", "ventures", "foods", "restaurant", "cafe", "hotel"
    )
    private val expenseCueRegex = Regex(
        """\b(?:debited|spent|paid\s+to|paid|sent\s+to|sent|amt\s+sent|withdrawn|charged|purchase|auto[\s-]?debited|autopay\s+debited|trf\s+to)\b""",
        RegexOption.IGNORE_CASE
    )
    private val incomeCueRegex = Regex(
        """\b(?:credited|received\s+from|received|refund(?:ed)?|cashback|deposited|interest\s+cr\.?|interest\s+credited|money\s+received|you've\s+got|payment\s+received)\b|\bgot\s*(?:₹|(?:rs\.?|inr)(?=\s|\d))""",
        RegexOption.IGNORE_CASE
    )

    // Account Suffix Extraction
    private val accountSuffixPattern1 = Regex(
        """(?:a/?c|acct?|account|card)?\s*(?:no\.?|number)?\s*(?:xx+|x(?=\d{4})|\*+|•+|ending(?:\s+with)?|last\s+4\s+digits?)\s*[-:]?\s*(\d{4})\b""",
        RegexOption.IGNORE_CASE
    )
    private val accountSuffixPattern2 = Regex("""\b(?:xx+|x(?=\d{4})|\*+|•+)(\d{4})\b""", RegexOption.IGNORE_CASE)
    private val accountSuffixPattern3 = Regex("""\bending\s+(?:with\s+)?(\d{4})\b""", RegexOption.IGNORE_CASE)

    // UTR / Ref Extraction
    private val utrPatterns = listOf(
        Regex(
            """\b(?:utr|rrn|upi\s*ref(?:\s*no\.?)?|ref(?:\s*no\.?|\s*#)?|txn\s*(?:id|no\.?|ref)|reference(?:\s*no\.?)?)\s*[:#\-]?\s*([A-Z0-9]{6,24})\b""",
            RegexOption.IGNORE_CASE
        ),
        Regex("""\bUPI/(?:P2M|P2P/)?(\d{8,18})\b""", RegexOption.IGNORE_CASE)
    )

    // Merchant Extraction
    private val dltSenderIdRegex = Regex("""^[A-Z]{2}-[A-Z0-9]{4,9}(?:-[A-Z])?$""")
    private val genericTitles = setOf(
        "google pay", "gpay", "phonepe", "paytm", "bhim", "cred", "supermoney", "super.money",
        "slice", "slice sfb", "amazon pay", "hdfc bank", "hdfc", "icici bank", "icici", "kotak bank", "kotak",
        "sbi", "yono sbi", "axis bank", "axis", "messages", "google messages",
        "transaction alert", "debit alert", "credit alert", "payment alert", "bank alert",
        "upi payment", "upi payment received", "payment received", "payment successful", "money sent", "money received"
    )
    private val sourceAccountFollowingFromRegex = Regex(
        """^(?:your\s+)?(?:(?:[A-Za-z0-9]+\s+){0,2}(?:a/?c|acct?|account|card|sfb|wallet)|(?:hdfc|icici|kotak|sbi|axis|slice)(?:\s+bank)?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val accountDestinationFollowingToRegex = Regex(
        """^(?:your\s+(?:a/?c|acct?|account|bank|card)|(?:a/?c|acct?|account)\s*(?:no|xx|\*|\d))""",
        RegexOption.IGNORE_CASE
    )
    private val ignoredForByTargetRegex = Regex(
        """^(?:₹|rs\.?|inr|\d|your\s+(?:a/?c|acct?|account|card)|(?:a/?c|acct?|account|card|transaction|txn|payment|upi)\b)""",
        RegexOption.IGNORE_CASE
    )
    private val merchantStopRegex = Regex(
        """(?:\bon\s+(?:date\s+)?\d{1,2}[-/\s]?(?:\d{1,2}|[A-Za-z]{3})\b|\b(?:in|to|into|from)\s+your\b|\bvia(?:\s+|$)|\bin\s+(?:slice|hdfc|icici|kotak|sbi|axis)(?:\s+(?:bank|sfb|upi|a/?c|acct?|account))?\b|\b(?:on|in|via|using)\s+(?:google\s+pay|gpay|phonepe|paytm|bhim|cred|supermoney|super\.money|slice(?:\s+sfb|\s+upi|\s+bank)?|amazon\s+pay)\b|\b(?:ref(?:\s*no\.?)?|utr|rrn|upi\s*ref|upi\s*id|txn\s*(?:id|no\.?)|upi\b|avl\.?\s*bal|available\s+bal|avl\.?\s*lmt|available\s+limit|not\s+you|if\s+not\s+u|call\s+\d|helpline|to\s+block|using\s+(?:hdfc|icici|kotak|sbi|axis|slice|your|a/?c|card|credit\s+card|debit\s+card|bank)|debited\s+from|credited\s+to\s+your)\b|(?<!\b(?:Mr|Mrs|Ms|Dr|St|Sr|Jr|Pvt|Ltd|Co))\.(?=\s|$)|[;|\n])""",
        RegexOption.IGNORE_CASE
    )
    private val merchantMarkers = listOf(
        Regex("""\b(?:paid\s+to|sent\s+to|trf\s+to|transferred\s+to|payment\s+to|spent\s+at|purchase\s+at|charged\s+at)\s+""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:received\s+from|money\s+received\s+from)\s+""", RegexOption.IGNORE_CASE),
        Regex("""\bInfo\s*:\s*""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:to|at|from|towards)\s+""", RegexOption.IGNORE_CASE),
        Regex("""\bon\s+(?!(?:date\s+)?\d{1,2}[-/\s]?(?:\d{1,2}|[A-Za-z]{3})\b)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:by|for)\s+""", RegexOption.IGNORE_CASE),
    )
    private val semicolonCreditedMerchantRegex = Regex(
        """[;,]\s*([^.;]+?)\s+(?:credited|debited)\b""",
        RegexOption.IGNORE_CASE
    )
    private val vpaHandleRegex = Regex("""@[A-Za-z0-9._-]+""")
    private val prefixStripRegex = Regex(
        """^(?:UPI[-/:]?|IMPS[-/:]?|NEFT[-/:]?|VPA\s+|Mr\.?\s+|Mrs\.?\s+|Ms\.?\s+|Shri\s+|Smt\.?\s+)""",
        RegexOption.IGNORE_CASE
    )
    private val trailingNoiseWordRegex = Regex(
        """\s+\b(?:credited|debited|via|using|on|to|from)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val bankHints = listOf("HDFC", "ICICI", "KOTAK", "SBI", "AXIS", "SLICE")

    internal fun normalizeText(text: String): String {
        if (text.isEmpty()) return text
        return text
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('\u02BC', '\'')
            .replace('\u2032', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace('\u00A0', ' ')
            .replace('\u202F', ' ')
    }

    internal fun hasSingleTransactionSignal(input: CapturedNotificationInput): Boolean {
        val rawTitle = normalizeText(input.title).trim()
        val rawBody = normalizeText(input.preferredBody).trim()
        val subText = normalizeText(input.subText).trim()
        val combinedText = listOf(rawTitle, rawBody, subText)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")
        if (combinedText.isBlank()) return false
        return anyTxCueRegex.containsMatchIn(combinedText) &&
            (extractAmount(rawBody.ifBlank { rawTitle }) ?: extractAmount(combinedText)) != null
    }

    fun parse(
        input: CapturedNotificationInput,
        accounts: List<AccountEntity>,
        checkPackageAllowlist: Boolean = true,
        customAllowlistedPackages: Set<String> = emptySet(),
        selfTransferNames: Set<String> = emptySet(),
    ): ParseOutcome {
        if (checkPackageAllowlist && !AllowlistedApps.isAllowlisted(input.sourcePackage, customAllowlistedPackages)) {
            return ParseOutcome.Ignored(
                RejectionReason.NON_ALLOWLISTED_PACKAGE,
                "Package ${input.sourcePackage} is not on the allowlist"
            )
        }

        val rawTitle = normalizeText(input.title).trim()
        val rawBody = normalizeText(input.preferredBody).trim()
        val subText = normalizeText(input.subText).trim()
        val combinedText = listOf(rawTitle, rawBody, subText)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")

        if (combinedText.isBlank()) {
            return ParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "Notification text is empty")
        }

        // 1. Hard noise filters FIRST
        if (otpAuthRegex.containsMatchIn(combinedText)) {
            return ParseOutcome.Ignored(RejectionReason.OTP_OR_AUTH, "Matched OTP / authentication pattern")
        }
        if (promoRegex.containsMatchIn(combinedText)) {
            return ParseOutcome.Ignored(RejectionReason.PROMOTIONAL_OFFER, "Matched promotional offer pattern")
        }
        if (requestMandateRegex.containsMatchIn(combinedText)) {
            return ParseOutcome.Ignored(
                RejectionReason.PAYMENT_REQUEST_OR_MANDATE,
                "Matched payment request or unexecuted mandate"
            )
        }
        if (failedRegex.containsMatchIn(combinedText) ||
            (reversedWordRegex.containsMatchIn(combinedText) && !reversalCreditCueRegex.containsMatchIn(combinedText))
        ) {
            return ParseOutcome.Ignored(RejectionReason.FAILED_OR_REVERSED, "Matched failed or declined transaction alert")
        }

        // 2. Transaction cue check + Amount extraction via BigDecimal
        if (!anyTxCueRegex.containsMatchIn(combinedText)) {
            return ParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "No transaction direction keyword found")
        }
        val parsedAmount = extractAmount(rawBody.ifBlank { rawTitle })
            ?: extractAmount(combinedText)
            ?: return ParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "No valid transaction amount found")

        val amountPaise = toExactPaise(parsedAmount)
            ?: return ParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "Parsed amount out of valid range")

        // 3. Extract UTR / Ref and Account suffixes
        val utrOrRef = extractUtrOrRef(combinedText)
        val suffixes = extractAccountSuffixes(combinedText)

        // 4. Extract & clean merchant/counterparty
        val rawMerchant = extractRawMerchant(rawBody, rawTitle)
        val cleanedMerchant = cleanMerchantName(rawMerchant)
            .ifBlank { fallbackMerchantFromTitle(rawTitle) }
            .ifBlank { "Transaction" }

        // 5. Match accounts, detect self-transfers, & place single-leg accounts by leg direction
        val isCardSpendCue = Regex("""\b(?:spent|charged|purchase)\s+(?:on|using)\s+[^.]*card\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(combinedText)
        val prefersCardSource = isCardSpendCue && !explicitTransferRegex.containsMatchIn(combinedText)

        val accountMatchResult = matchAccounts(
            combinedText = combinedText,
            merchantName = cleanedMerchant,
            sourcePackage = input.sourcePackage,
            suffixes = suffixes,
            accounts = accounts,
            prefersCardSource = prefersCardSource
        )

        val isRefundCredit = refundCreditCueRegex.containsMatchIn(combinedText)
        val hasExpenseCue = expenseCueRegex.containsMatchIn(combinedText)
        val hasIncomeCue = incomeCueRegex.containsMatchIn(combinedText)
        val isCreditLeg = isRefundCredit || (!hasExpenseCue && hasIncomeCue)
        val isDebitLeg = !isCreditLeg && hasExpenseCue

        val isNonTransferIncome = nonTransferIncomeCueRegex.containsMatchIn(combinedText)
        val matchesSelfName = matchesSelfTransferName(cleanedMerchant, selfTransferNames)
        val ownCounterpartyMatch = if (!isNonTransferIncome) {
            findOwnAccountInMerchantString(cleanedMerchant, accounts)
        } else {
            null
        }
        val singleMatchedAccount = accountMatchResult.sourceAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
        val isCreditFromOwnAccount = isCreditLeg &&
            !isDebitLeg &&
            !isNonTransferIncome &&
            accountMatchResult.destinationAccountId == null &&
            singleMatchedAccount != null &&
            isAccountPrecededByFrom(combinedText, singleMatchedAccount)
        val hasExplicitTransfer = explicitTransferRegex.containsMatchIn(combinedText) ||
            cleanedMerchant.equals("Self", ignoreCase = true) ||
            cleanedMerchant.equals("Self Transfer", ignoreCase = true)
        val hasSelfTransferCue = hasExplicitTransfer ||
            matchesSelfName ||
            ownCounterpartyMatch != null ||
            isCreditFromOwnAccount

        val type = classifyType(
            combinedText = combinedText,
            cleanedMerchant = cleanedMerchant,
            accounts = accounts,
            sourceAccountId = accountMatchResult.sourceAccountId,
            destinationAccountId = accountMatchResult.destinationAccountId,
            selfTransferNames = selfTransferNames,
            hasSelfTransferCue = hasSelfTransferCue,
        )

        var finalMatchedAccountId: Long? = accountMatchResult.sourceAccountId
        var finalDestinationId: Long? = null

        if (type == TransactionType.TRANSFER) {
            val resolvedDst = accountMatchResult.destinationAccountId ?: resolveTransferDestination(
                combinedText = combinedText,
                cleanedMerchant = cleanedMerchant,
                sourceAccountId = accountMatchResult.sourceAccountId,
                accounts = accounts
            )
            if (accountMatchResult.sourceAccountId != null && resolvedDst != null && accountMatchResult.sourceAccountId != resolvedDst) {
                finalMatchedAccountId = accountMatchResult.sourceAccountId
                finalDestinationId = resolvedDst
            } else {
                val singleAccountId = accountMatchResult.sourceAccountId ?: resolvedDst
                val singleAccount = singleAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
                if (singleAccount != null && isCreditLeg && !isDebitLeg) {
                    if (isAccountPrecededByFrom(combinedText, singleAccount)) {
                        // e.g. "You've got ₹2.00 from HDFC Bank A/c XX9642" -> HDFC is source (From)
                        finalMatchedAccountId = singleAccount.id
                        finalDestinationId = resolveCreditDestinationFromPackage(
                            sourcePackage = input.sourcePackage,
                            accounts = accounts,
                            excludeAccountId = singleAccount.id
                        )
                    } else {
                        // Single-leg credit transfer: known account goes to destination (To), From stays null
                        finalMatchedAccountId = null
                        finalDestinationId = singleAccount.id
                    }
                } else {
                    // Single-leg debit transfer (or neutral): known account goes to source (From), To stays null
                    finalMatchedAccountId = singleAccountId
                    finalDestinationId = null
                }
            }
        }

        return ParseOutcome.Parsed(
            ParsedNotificationTransaction(
                rawTitle = rawTitle,
                rawText = rawBody.ifBlank { rawTitle },
                sourcePackage = input.sourcePackage,
                postedAt = input.postedAt,
                amountBigDecimal = parsedAmount.setScale(2, RoundingMode.HALF_UP),
                amountPaise = amountPaise,
                type = type,
                merchantName = cleanedMerchant,
                matchedAccountId = finalMatchedAccountId,
                destinationAccountId = finalDestinationId,
                matchedByLastFour = accountMatchResult.matchedByLastFour,
                extractedAccountSuffixes = suffixes,
                utrOrRef = utrOrRef,
                isDebitLeg = isDebitLeg,
                isCreditLeg = isCreditLeg,
                hasSelfTransferCue = hasSelfTransferCue,
            )
        )
    }

    private fun isBalancePreceded(text: String, matchStart: Int): Boolean {
        val windowStart = (matchStart - 110).coerceAtLeast(0)
        val window = text.substring(windowStart, matchStart)
        val lastBalMatch = balanceKeywordRegex.findAll(window).lastOrNull() ?: return false
        val tail = window.substring(lastBalMatch.range.last + 1)
        if (tail.length > 75) return false
        if (tail.contains('\n') || tail.contains(';') || tail.contains('|')) return false
        if (balanceBreakVerbRegex.containsMatchIn(tail)) return false
        return true
    }

    internal fun extractAmount(text: String): BigDecimal? {
        for (match in currencyAmountRegex.findAll(text)) {
            if (isBalancePreceded(text, match.range.first)) continue
            val bd = parsePositiveBigDecimal(match.groupValues[1]) ?: continue
            return bd
        }
        for (match in unprefixedTxAmountRegex.findAll(text)) {
            val bd = parsePositiveBigDecimal(match.groupValues[1]) ?: continue
            return bd
        }
        return null
    }

    private fun parsePositiveBigDecimal(rawNumber: String): BigDecimal? {
        val cleaned = rawNumber.replace(",", "").trim()
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned)
            if (bd > BigDecimal.ZERO) bd else null
        } catch (_: Exception) {
            null
        }
    }

    private fun toExactPaise(amount: BigDecimal): Long? {
        return try {
            val scaled = amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP)
            if (scaled <= BigDecimal.ZERO || scaled > MAX_PAISE_BD) null else scaled.longValueExact()
        } catch (_: ArithmeticException) {
            null
        }
    }

    internal fun extractUtrOrRef(text: String): String? {
        for (pattern in utrPatterns) {
            for (match in pattern.findAll(text)) {
                val candidate = match.groupValues[1].trim()
                if (candidate.length >= 6 && candidate.any(Char::isDigit) &&
                    !candidate.equals("number", ignoreCase = true)
                ) {
                    return candidate
                }
            }
        }
        return null
    }

    internal fun extractAccountSuffixes(text: String): List<String> {
        val seen = LinkedHashSet<String>()
        listOf(accountSuffixPattern1, accountSuffixPattern2, accountSuffixPattern3).forEach { regex ->
            regex.findAll(text).forEach { match ->
                val digits = match.groupValues[1]
                if (digits.length == 4 && digits.all(Char::isDigit)) {
                    seen.add(digits)
                }
            }
        }
        return seen.toList()
    }

    private data class AccountMatchResult(
        val sourceAccountId: Long?,
        val destinationAccountId: Long?,
        val matchedByLastFour: Boolean
    )

    private fun matchAccounts(
        combinedText: String,
        merchantName: String,
        sourcePackage: String,
        suffixes: List<String>,
        accounts: List<AccountEntity>,
        prefersCardSource: Boolean
    ): AccountMatchResult {
        if (accounts.isEmpty()) return AccountMatchResult(null, null, false)

        val matchedBySuffix = suffixes.mapNotNull { suffix ->
            val candidates = accounts.filter { acc ->
                val accDigits = acc.maskedNumber.filter(Char::isDigit).takeLast(4)
                accDigits == suffix || Regex("""\b$suffix\b""").containsMatchIn(acc.name)
            }
            pickBestAccountCandidate(candidates, combinedText, sourcePackage, prefersCardSource)
        }.distinctBy { it.id }

        if (matchedBySuffix.isNotEmpty()) {
            val ordered = orderTransferAccountsByTextCue(combinedText, matchedBySuffix)
            val src = ordered.first().id
            val dst = ordered.getOrNull(1)?.id
            return AccountMatchResult(src, dst, matchedByLastFour = true)
        }

        // Bank/app name fallback when no 4-digit suffix matched
        val detectedBanks = bankHints.filter { hint ->
            Regex("""\b$hint\b""", RegexOption.IGNORE_CASE).containsMatchIn(combinedText)
        }.ifEmpty {
            listOfNotNull(AllowlistedApps.specFor(sourcePackage)?.bankHint)
        }

        for (bankHint in detectedBanks) {
            val candidates = accounts.filter { acc ->
                acc.bank.contains(bankHint, ignoreCase = true) ||
                    acc.name.contains(bankHint, ignoreCase = true)
            }
            val chosen = pickBestAccountCandidate(candidates, combinedText, sourcePackage, prefersCardSource)
            if (chosen != null) {
                return AccountMatchResult(chosen.id, null, matchedByLastFour = false)
            }
        }

        // If merchant itself names another own account (e.g. transfer without suffixes)
        val selfDest = findOwnAccountMentioned(merchantName, accounts, excludeId = null)
        if (selfDest != null) {
            return AccountMatchResult(null, selfDest.id, matchedByLastFour = false)
        }

        return AccountMatchResult(null, null, matchedByLastFour = false)
    }

    private fun pickBestAccountCandidate(
        candidates: List<AccountEntity>,
        combinedText: String,
        sourcePackage: String,
        prefersCard: Boolean
    ): AccountEntity? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        val mentionsCreditCard = prefersCard ||
            Regex("""\bcredit\s+card\b""", RegexOption.IGNORE_CASE).containsMatchIn(combinedText)
        val cardFiltered = if (mentionsCreditCard) {
            candidates.filter { it.isCreditCard }.ifEmpty { candidates }
        } else {
            candidates.filter { !it.isCreditCard }.ifEmpty { candidates }
        }
        if (cardFiltered.size == 1) return cardFiltered.first()

        val bankMatches = bankHints.filter { hint ->
            Regex("""\b$hint\b""", RegexOption.IGNORE_CASE).containsMatchIn(combinedText)
        }.ifEmpty { listOfNotNull(AllowlistedApps.specFor(sourcePackage)?.bankHint) }

        for (hint in bankMatches) {
            val narrow = cardFiltered.filter {
                it.bank.contains(hint, ignoreCase = true) || it.name.contains(hint, ignoreCase = true)
            }
            if (narrow.isNotEmpty()) return narrow.first()
        }
        return cardFiltered.first()
    }

    private fun resolveTransferDestination(
        combinedText: String,
        cleanedMerchant: String,
        sourceAccountId: Long?,
        accounts: List<AccountEntity>
    ): Long? {
        val creditCardMatch = if (Regex("""\b(?:cc\s+repayment|credit\s+card|own\s+card)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(combinedText)
        ) {
            val cards = accounts.filter { it.isCreditCard && it.id != sourceAccountId }
            val byBank = cards.firstOrNull { card ->
                bankHints.any { hint ->
                    Regex("""\b$hint\b""", RegexOption.IGNORE_CASE).containsMatchIn(combinedText) &&
                        (card.name.contains(hint, ignoreCase = true) || card.bank.contains(hint, ignoreCase = true))
                }
            }
            byBank ?: if (cards.size == 1) cards.first() else null
        } else null

        return creditCardMatch?.id ?: findOwnAccountMentioned(cleanedMerchant, accounts, excludeId = sourceAccountId)?.id
    }

    private fun accountFourDigits(account: AccountEntity): String? {
        val digits = account.maskedNumber.filter(Char::isDigit).takeLast(4)
        if (digits.length == 4) return digits
        return Regex("""\b(\d{4})\b""").find(account.name)?.groupValues?.getOrNull(1)
    }

    private fun orderTransferAccountsByTextCue(
        combinedText: String,
        matchedAccounts: List<AccountEntity>
    ): List<AccountEntity> {
        if (matchedAccounts.size < 2) return matchedAccounts
        val first = matchedAccounts[0]
        val second = matchedAccounts[1]
        val d1 = accountFourDigits(first) ?: return matchedAccounts
        val d2 = accountFourDigits(second) ?: return matchedAccounts

        val incomingReversed = Regex(
            """\b(?:credited\s+to|received\s+(?:in|into)|deposited\s+(?:in|into)|to|in|into)\b[^\n.;]{0,45}\b(?:xx+|x|\*|•+|ending\s+(?:with\s+)?|a/?c[^\d]{0,12})?${Regex.escape(d1)}\b[^\n.;]{0,60}\bfrom\b[^\n.;]{0,45}\b(?:xx+|x|\*|•+|ending\s+(?:with\s+)?|a/?c[^\d]{0,12})?${Regex.escape(d2)}\b""",
            RegexOption.IGNORE_CASE
        )
        val acctCreditedFrom = Regex(
            """${Regex.escape(d1)}\b[^\n.;]{0,45}\b(?:credited|received|deposited)\b[^\n.;]{0,60}\bfrom\b[^\n.;]{0,45}\b(?:xx+|x|\*|•+|ending\s+(?:with\s+)?|a/?c[^\d]{0,12})?${Regex.escape(d2)}\b""",
            RegexOption.IGNORE_CASE
        )
        return if (incomingReversed.containsMatchIn(combinedText) || acctCreditedFrom.containsMatchIn(combinedText)) {
            listOf(second, first) + matchedAccounts.drop(2)
        } else {
            matchedAccounts
        }
    }

    private val accountBoilerplateTokens = setOf(
        "a/c", "ac", "acct", "account", "bank", "sfb", "card", "credit", "debit",
        "savings", "current", "salary", "wallet", "upi", "my", "own", "self"
    )

    private fun findOwnAccountMentioned(
        text: String,
        accounts: List<AccountEntity>,
        excludeId: Long?,
        hasExplicitTransfer: Boolean = false
    ): AccountEntity? {
        val normText = text.trim().lowercase(Locale.ROOT)
        if (normText.length < 3) return null
        val textTokens = normText.split(Regex("""\s+""")).filter { it.isNotBlank() }
        return accounts.firstOrNull { acc ->
            if (acc.id == excludeId) return@firstOrNull false
            val accName = acc.name.trim().lowercase(Locale.ROOT)
            if (accName == "cash" || accName.length < 3) return@firstOrNull false
            if (normText == accName) return@firstOrNull true
            val boundary = Regex("""\b${Regex.escape(accName)}\b""")
            if (!boundary.containsMatchIn(normText)) return@firstOrNull false
            val accTokens = accName.split(Regex("""\s+""")).filter { it.isNotBlank() }
            val extraTokens = textTokens.filter { it !in accTokens.toSet() }
            hasExplicitTransfer ||
                accTokens.size >= 2 ||
                accTokens.any { it in accountBoilerplateTokens } ||
                (extraTokens.isNotEmpty() && extraTokens.all { it in accountBoilerplateTokens })
        }
    }

    internal fun normalizePersonTokens(name: String): List<String> {
        val cleaned = normalizeText(name)
            .lowercase(Locale.ROOT)
            .replace(Regex("""[._\-,/]"""), " ")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .trim()
            .replace(Regex("""\s+"""), " ")
        if (cleaned.isBlank()) return emptyList()
        val rawTokens = cleaned.split(' ').filter { it.isNotBlank() }
        val withoutHonorifics = rawTokens.dropWhile { it in selfNameHonorificTokens }
        return withoutHonorifics.ifEmpty { rawTokens }
    }

    internal fun matchesSelfTransferName(
        merchantName: String,
        selfTransferNames: Set<String>
    ): Boolean {
        if (selfTransferNames.isEmpty() || merchantName.isBlank()) return false
        val merchantTokens = normalizePersonTokens(merchantName)
        if (merchantTokens.isEmpty()) return false
        val merchantTokenSet = merchantTokens.toSet()

        for (alias in selfTransferNames) {
            val aliasTokens = normalizePersonTokens(alias)
            if (aliasTokens.isEmpty()) continue
            if (aliasTokens.size == 1) {
                if (merchantTokens == aliasTokens) return true
                continue
            }
            if (merchantTokens == aliasTokens) return true
            val aliasTokenSet = aliasTokens.toSet()
            val hasUnmatchedCorporateToken = merchantTokens.any {
                it in businessCounterpartyTokens && it !in aliasTokenSet
            }
            if (hasUnmatchedCorporateToken) continue

            val overlapCount = (merchantTokenSet intersect aliasTokenSet).size
            if (overlapCount >= 2) {
                val minOverlapRatio = overlapCount.toDouble() / minOf(merchantTokens.size, aliasTokens.size).toDouble()
                val maxOverlapRatio = overlapCount.toDouble() / maxOf(merchantTokens.size, aliasTokens.size).toDouble()
                if (minOverlapRatio >= 0.70 && (maxOverlapRatio >= 0.65 || merchantTokens.size <= 3)) {
                    return true
                }
            }
        }
        return false
    }

    internal fun findOwnAccountInMerchantString(
        merchantName: String,
        accounts: List<AccountEntity>
    ): AccountEntity? {
        if (merchantName.isBlank() || accounts.isEmpty()) return null
        val normMerchant = merchantName.trim().lowercase(Locale.ROOT)
        if (normMerchant == "transaction" || normMerchant == "merchant") return null

        findOwnAccountMentioned(merchantName, accounts, excludeId = null, hasExplicitTransfer = false)?.let {
            return it
        }

        val suffixesInMerchant = extractAccountSuffixes(merchantName)
            .ifEmpty { Regex("""\b(\d{4})\b""").findAll(merchantName).map { it.groupValues[1] }.toList() }
        if (suffixesInMerchant.isEmpty()) return null

        val hasAccountCue = Regex("""\b(?:a/?c|ac|acct|account|bank|card|sfb)\b|xx|\*""", RegexOption.IGNORE_CASE)
            .containsMatchIn(merchantName)
        if (!hasAccountCue) return null

        return accounts.firstOrNull { acc ->
            val accDigits = accountFourDigits(acc) ?: return@firstOrNull false
            if (accDigits !in suffixesInMerchant) return@firstOrNull false
            val bankToken = acc.bank.trim().lowercase(Locale.ROOT).takeIf { it.length >= 3 }
            val nameTokens = acc.name.trim().lowercase(Locale.ROOT)
                .split(Regex("""[\s\-]+"""))
                .filter { it.length >= 3 && it !in accountBoilerplateTokens && !it.all(Char::isDigit) }
            (bankToken != null && normMerchant.contains(bankToken)) ||
                nameTokens.any { token -> Regex("""\b${Regex.escape(token)}\b""").containsMatchIn(normMerchant) }
        }
    }

    private fun isAccountPrecededByFrom(combinedText: String, account: AccountEntity): Boolean {
        val digits = accountFourDigits(account) ?: return false
        val fromAccountRegex = Regex(
            """\bfrom\b(?:(?!\b(?:in|into|to)\b)[^\n.;]){0,45}\b(?:xx+|x|\*|•+)?${Regex.escape(digits)}\b""",
            RegexOption.IGNORE_CASE
        )
        return fromAccountRegex.containsMatchIn(combinedText)
    }

    private fun resolveCreditDestinationFromPackage(
        sourcePackage: String,
        accounts: List<AccountEntity>,
        excludeAccountId: Long
    ): Long? {
        val bankHint = AllowlistedApps.specFor(sourcePackage)?.bankHint ?: return null
        val matches = accounts.filter {
            it.id != excludeAccountId &&
                !it.isCreditCard &&
                (it.bank.contains(bankHint, ignoreCase = true) || it.name.contains(bankHint, ignoreCase = true))
        }
        return if (matches.size == 1) matches.first().id else null
    }

    private fun classifyType(
        combinedText: String,
        cleanedMerchant: String,
        accounts: List<AccountEntity>,
        sourceAccountId: Long?,
        destinationAccountId: Long?,
        selfTransferNames: Set<String> = emptySet(),
        hasSelfTransferCue: Boolean = false,
    ): TransactionType {
        if (hasSelfTransferCue || explicitTransferRegex.containsMatchIn(combinedText)) {
            return TransactionType.TRANSFER
        }
        if (cleanedMerchant.equals("Self", ignoreCase = true) ||
            cleanedMerchant.equals("Self Transfer", ignoreCase = true) ||
            matchesSelfTransferName(cleanedMerchant, selfTransferNames)
        ) {
            return TransactionType.TRANSFER
        }
        if (destinationAccountId != null && destinationAccountId != sourceAccountId) {
            return TransactionType.TRANSFER
        }
        if (findOwnAccountMentioned(cleanedMerchant, accounts, excludeId = sourceAccountId, hasExplicitTransfer = false) != null) {
            return TransactionType.TRANSFER
        }
        if (!nonTransferIncomeCueRegex.containsMatchIn(combinedText) &&
            findOwnAccountInMerchantString(cleanedMerchant, accounts) != null
        ) {
            return TransactionType.TRANSFER
        }

        // Explicit refunds / reversals-with-credit count as income even if original purchase verb ("paid"/"charged") is present
        if (refundCreditCueRegex.containsMatchIn(combinedText)) {
            return TransactionType.INCOME
        }
        // Check expense first because bank UPI SMS often writes "debited from A/c ... and credited to Merchant"
        if (expenseCueRegex.containsMatchIn(combinedText)) {
            return TransactionType.EXPENSE
        }
        if (incomeCueRegex.containsMatchIn(combinedText)) {
            return TransactionType.INCOME
        }
        return TransactionType.EXPENSE
    }

    private fun extractRawMerchant(rawBody: String, rawTitle: String): String {
        val sources = listOf(rawBody, rawTitle).filter { it.isNotBlank() }
        for (source in sources) {
            // Check Info: UPI/P2M/123456/MERCHANT format explicitly if present
            val infoUpiMatch = Regex("""\bInfo\s*:\s*(?:UPI|IMPS|NEFT)/([^\r\n.;]+)""", RegexOption.IGNORE_CASE).find(source)
            if (infoUpiMatch != null) {
                val segments = infoUpiMatch.groupValues[1].split('/')
                    .map { it.trim() }
                    .filter { seg ->
                        seg.isNotBlank() &&
                            !seg.all(Char::isDigit) &&
                            !seg.equals("UPI", ignoreCase = true) &&
                            !seg.equals("P2M", ignoreCase = true) &&
                            !seg.equals("P2P", ignoreCase = true) &&
                            !seg.equals("IMPS", ignoreCase = true) &&
                            !seg.equals("NEFT", ignoreCase = true)
                    }
                val candidate = segments.lastOrNull()
                if (!candidate.isNullOrBlank()) {
                    val cleaned = cleanMerchantName(candidate)
                    if (cleaned.isNotBlank()) return candidate
                }
            }

            // Check semicolon-separated "; <Merchant> credited/debited" (e.g. ICICI SMS)
            val semiMatch = semicolonCreditedMerchantRegex.find(source)
            if (semiMatch != null) {
                val candidate = semiMatch.groupValues[1].trim()
                if (!sourceAccountFollowingFromRegex.containsMatchIn(candidate)) {
                    val cleaned = cleanMerchantName(candidate)
                    if (cleaned.isNotBlank()) return candidate
                }
            }

            // Search markers in priority order
            for (marker in merchantMarkers) {
                for (match in marker.findAll(source)) {
                    val tail = source.substring(match.range.last + 1).trimStart()
                    if (tail.isEmpty()) continue
                    val markerText = match.value.trim().lowercase(Locale.ROOT)
                    if (markerText == "from" && sourceAccountFollowingFromRegex.containsMatchIn(tail)) continue
                    if (markerText == "to" && accountDestinationFollowingToRegex.containsMatchIn(tail)) continue
                    if ((markerText == "for" || markerText == "by") && ignoredForByTargetRegex.containsMatchIn(tail)) continue

                    val slice = sliceBeforeStopMarker(tail)
                    val cleaned = cleanMerchantName(slice)
                    if (cleaned.isNotBlank() && !isNoiseOnlyMerchant(cleaned)) {
                        return slice
                    }
                }
            }
        }
        return ""
    }

    private fun sliceBeforeStopMarker(text: String): String {
        val stopMatch = merchantStopRegex.find(text)
        return if (stopMatch != null) {
            text.substring(0, stopMatch.range.first).trim()
        } else {
            text.trim()
        }
    }

    private fun fallbackMerchantFromTitle(rawTitle: String): String {
        val trimmed = rawTitle.trim()
        if (trimmed.isBlank()) return ""
        if (dltSenderIdRegex.matches(trimmed)) return ""
        val normalizedTitleKey = trimmed.trimEnd('!', '.', ':').trim().lowercase(Locale.ROOT)
        if (genericTitles.contains(trimmed.lowercase(Locale.ROOT)) || genericTitles.contains(normalizedTitleKey)) return ""
        // Ignore titles that are just amounts or full sentences containing currency/otp/etc.
        if (currencyAmountRegex.containsMatchIn(trimmed) && anyTxCueRegex.containsMatchIn(trimmed)) return ""
        return cleanMerchantName(trimmed)
    }

    private fun isNoiseOnlyMerchant(cleaned: String): Boolean {
        val lower = cleaned.lowercase(Locale.ROOT)
        return lower in setOf(
            "upi", "imps", "neft", "rtgs", "account", "a/c", "ac", "your account", "card", "credit card",
            "gpay", "google pay", "phonepe", "paytm", "bhim", "supermoney", "amazon pay"
        )
    }

    internal fun cleanMerchantName(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.trim()

        // Strip prefixes like UPI-, Mr, Mrs repeatedly
        var prev: String
        do {
            prev = text
            text = prefixStripRegex.replace(text, "").trim()
        } while (text != prev)

        // Remove VPA handles (@okaxis, @ybl, @slc, etc.)
        text = vpaHandleRegex.replace(text, "")

        // Remove trailing action/preposition words
        do {
            prev = text
            text = trailingNoiseWordRegex.replace(text, "").trim()
        } while (text != prev)

        // Trim surrounding noise punctuation
        text = text.trim(' ', '-', ':', '.', ',', '/', '*', ';', '\'', '"')
        if (text.isBlank()) return ""

        // If VPA local-part uses dots/underscores without spaces (e.g. "rahul.k"), turn into words
        if (!text.contains(' ') && (text.contains('.') || text.contains('_'))) {
            text = text.replace('.', ' ').replace('_', ' ')
        }

        text = text.replace(Regex("""\s+"""), " ").trim()
        if (text.isBlank()) return ""

        // Normalize ALL CAPS or all lowercase into clean Title Case
        val hasLower = text.any(Char::isLowerCase)
        val hasUpper = text.any(Char::isUpperCase)
        if (!hasLower || !hasUpper) {
            text = toTitleCase(text)
        }
        return text
    }

    internal fun toTitleCase(text: String): String {
        return text.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                if (word.contains('-')) {
                    word.split('-').joinToString("-") { part ->
                        part.lowercase(Locale.ROOT).replaceFirstChar { ch ->
                            if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                        }
                    }
                } else {
                    word.lowercase(Locale.ROOT).replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                    }
                }
            }
    }
}
