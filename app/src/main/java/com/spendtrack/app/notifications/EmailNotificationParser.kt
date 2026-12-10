package com.spendtrack.app.notifications

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.TransactionType
import java.math.BigDecimal
import java.util.Locale

sealed class EmailParseOutcome {
    data class Parsed(val signal: ParsedTransactionSignal) : EmailParseOutcome()
    data class MissingPreview(val detail: String) : EmailParseOutcome()
    data class Ignored(val reason: RejectionReason, val detail: String) : EmailParseOutcome()
}

/**
 * 100% offline parser for Indian bank/card/UPI transaction email notifications
 * (Gmail, Outlook, Samsung Email, K-9/Thunderbird, Proton Mail, Yahoo Mail).
 * Never reads or parses EXTRA_SUB_TEXT (user's own email address) as a VPA or merchant.
 */
object EmailNotificationParser {

    // Stage 1: Hard noise filters
    private val otpAuthRegex = Regex(
        """\b(?:otp|one[\s-]?time\s+password|verification\s+code|login\s+code|passcode|auth(?:entication)?\s+code|security\s+code|mpin)\b""",
        RegexOption.IGNORE_CASE
    )
    private val statementRegex = Regex(
        """\b(?:e-?statement|monthly\s+statement|account\s+statement|credit\s+card\s+statement|consolidated\s+statement|annual\s+statement|statement\s+(?:for|is\s+ready|generated|period)|view\s+your\s+statement|download\s+(?:your\s+)?statement)\b""",
        RegexOption.IGNORE_CASE
    )
    private val billSummaryRegex = Regex(
        """\b(?:bill\s+is\s+ready|e-?bill\s+(?:is\s+)?ready|bill\s+generated|statement\s+generated|total\s+amount\s+due|minimum\s+amount\s+due|payment\s+due\s+on|due\s+date\s+is|bill\s+summary)\b""",
        RegexOption.IGNORE_CASE
    )
    private val promoRegex = Regex(
        """\b(?:pre[\s-]?approved|win\s+up\s*to|cashback\s+offer|apply\s+now|limit\s+increase|instant\s+loan|get\s+up\s*to|avail\s+(?:now|offer)|unlock\s+offer|exclusive\s+offer|upgrade\s+your\s+card|flat\s+\d+%\s+off|zero\s+processing\s+fee|claim\s+(?:now|your\s+reward)|special\s+offer|refer\s+(?:&|and)\s+earn|congratulations|unsubscribe|promotional)\b""",
        RegexOption.IGNORE_CASE
    )
    private val kycLoginAlertRegex = Regex(
        """\b(?:re-?kyc|ckyc|kyc\s+(?:update|pending|completed|verification)|pan\s+(?:update|link)|aadhaar\s+link|new\s+login|logged\s+in|sign[\s-]?in\s+alert|password\s+(?:changed|reset)|device\s+registered|mpin\s+changed|pin\s+changed|profile\s+updated)\b""",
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

    // Stage 2: Financial sender & subject cues
    private val financialSenderCueRegex = Regex(
        """\b(?:hdfc(?:\s*bank)?|instaalerts?|icici(?:\s*bank)?|slice(?:\s*sfb|\s*small\s*finance|\s*card)?|kotak(?:\s*mahindra|\s*bank|\s*811)?|sbi|state\s+bank\s+of\s+india|axis(?:\s*bank)?|idfc(?:\s*first)?|federal(?:\s*bank)?|yes\s*bank|indusind|rbl|hsbc|citi(?:bank)?|standard\s+chartered|bank\s+of\s+baroda|pnb|canara\s*bank|union\s+bank|indian\s+bank|au\s*(?:small\s+finance|bank)|jupiter|fi\s+money|onecard|amex|american\s+express|rupay)\b""",
        RegexOption.IGNORE_CASE
    )
    private val financialSubjectCueRegex = Regex(
        """\b(?:transaction\s+alert|txn\s+alert|debit\s+alert|credit\s+alert|upi\s+txn|upi\s+transaction|payment\s+alert|card\s+alert|update\s+on\s+your\s+[^.\n]*card|spent\s+on|debited|credited|imps|neft|rtgs|you\s+have\s+done\s+a\s+upi|money\s+received|payment\s+received|payment\s+successful|spent\s+at|used\s+for\s+a\s+transaction)\b""",
        RegexOption.IGNORE_CASE
    )

    // Direction cues
    private val explicitTransferRegex = Regex(
        """\b(?:self[\s-]?transfer|to\s+self|own\s+a/?c|own\s+account|cc\s+repayment|credit\s+card\s+(?:bill\s+)?payment|card\s+bill\s+payment|billpay\s+to\s+own\s+card|repayment\s+towards\s+(?:credit\s+)?card|paid\s+towards\s+[^.]*credit\s+card|transferred\s+to\s+own)\b""",
        RegexOption.IGNORE_CASE
    )
    private val refundCreditCueRegex = Regex(
        """\b(?:refund(?:ed)?|credited\s+back|cashback|reversed\s+[^.\n]*\bcredited|credited\s+[^.\n]*\breversal)\b""",
        RegexOption.IGNORE_CASE
    )
    private val expenseCueRegex = Regex(
        """\b(?:debited|debit\s+alert|spent|sent\s+to|sent|amt\s+sent|withdrawn|charged|auto[\s-]?debited|autopay\s+debited|trf\s+to|used\s+for(?:\s+a\s+transaction)?|was\s+used\s+for|thank\s+you\s+for\s+using)\b""",
        RegexOption.IGNORE_CASE
    )
    private val genericExpenseCueRegex = Regex("""\b(?:paid|purchase)\b""", RegexOption.IGNORE_CASE)

    private val incomeCueRegex = Regex(
        """\b(?:credited|credit\s+alert|received\s+from|received|refund(?:ed)?|cashback|deposited|interest\s+cr\.?|interest\s+credited|money\s+received|you've\s+got|you\s+have\s+received|payment\s+received)\b""",
        RegexOption.IGNORE_CASE
    )
    private val nonTransferIncomeCueRegex = Regex(
        """\b(?:interest(?:\s+cr\.?|\s+credited)?|cashback|refund(?:ed)?|salary|dividend|reimbursement|bonus)\b""",
        RegexOption.IGNORE_CASE
    )

    // Email extraction regexes
    private val emailAddressRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val hdfcVpaWithNameRegex = Regex(
        """\bto\s+VPA\s+([A-Za-z0-9._-]+@[A-Za-z0-9.-]+)\s+(?!on\s+\d|via\b|ref\b|rrn\b|utr\b|upi\b)([A-Za-z][^\r\n.;]*?)(?=\s+on\s+\d|\s*\.\s*Your|\s*UPI|\s*Ref|[.;|\n]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val vpaOnlyRegex = Regex(
        """\b(?:to|from)\s+VPA\s+([A-Za-z0-9._-]+@[A-Za-z0-9.-]+)\b""",
        RegexOption.IGNORE_CASE
    )
    private val fromNameWithParenVpaRegex = Regex(
        """\bfrom\s+([A-Za-z][A-Za-z0-9\s.&'-]{1,48}?)\s*\(\s*([A-Za-z0-9._-]+@[A-Za-z0-9.-]+)\s*\)""",
        RegexOption.IGNORE_CASE
    )
    private val infoUpiRegex = Regex(
        """\bInfo\s*:\s*(?:UPI|IMPS|NEFT)/([^\r\n.;]+)""",
        RegexOption.IGNORE_CASE
    )
    private val infoSimpleRegex = Regex(
        """\bInfo\s*:\s*([^\r\n.;]+)""",
        RegexOption.IGNORE_CASE
    )
    private val merchantAtOnRegex = Regex(
        """\b(?:at|towards|to|transfer\s+to|trf\s+to)\s+(?!your\b|a/?c\b|acct?\b|account\b|card\b|vpa\b|upi/|block\b|check\b|view\b|know\b|report\b|manage\b|₹|rs\.?|inr|\d{4}\b)([^\r\n.;]+?)(?=\s+on\s+(?:\d{1,2}[-/\s]?(?:\d{1,2}|[A-Za-z]{3})|[A-Za-z]{3}\s+\d{1,2})|\s+via\s+|\s+ref\b|\s+rrn\b|\s+utr\b|\s+upi\s+ref|\s+avl\b|[.;|\n]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val creditFromMerchantRegex = Regex(
        """\b(?:from|by\s+(?:NEFT|IMPS|RTGS)\s+from)\s+(?!your\b|a/?c\b|acct?\b|account\b|hdfc\b|icici\b|kotak\b|sbi\b|slice\b|axis\b)([^\r\n.;]+?)(?=\s+on\s+\d|\s+ref\b|\s+rrn\b|\s+utr\b|\s+upi\s+ref|[.;|\n]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val cardSpendCueRegex = Regex(
        """\b(?:credit\s+card|debit\s+card|card\s+ending|spent\s+on\s+[^.]*card)\b""",
        RegexOption.IGNORE_CASE
    )
    private val twelveDigitRefRegex = Regex("""\b(\d{12})\b""")
    private val rrnExplicitRegex = Regex(
        """\b(?:upi\s+transaction\s+reference\s+(?:number|no\.?)\s+(?:is\s+)?|upi\s*ref(?:\s*no\.?)?|rrn|utr|ref(?:\s*no\.?|\s*#)?|reference(?:\s*no\.?)?)\s*[:#\-]?\s*([A-Z0-9]{6,24})\b""",
        RegexOption.IGNORE_CASE
    )

    fun parse(
        input: CapturedNotificationInput,
        accounts: List<AccountEntity>,
        checkPackageAllowlist: Boolean = true,
        customAllowlistedPackages: Set<String> = emptySet(),
        selfTransferNames: Set<String> = emptySet(),
    ): EmailParseOutcome {
        if (checkPackageAllowlist && !AllowlistedApps.isAllowlisted(input.sourcePackage, customAllowlistedPackages)) {
            return EmailParseOutcome.Ignored(
                RejectionReason.NON_ALLOWLISTED_PACKAGE,
                "Package ${input.sourcePackage} is not on the allowlist"
            )
        }
        if (input.isGroupSummary) {
            return EmailParseOutcome.Ignored(
                RejectionReason.NOT_A_TRANSACTION,
                "Email group summary ignored"
            )
        }

        // Collect user's own email addresses from EXTRA_SUB_TEXT and strip them completely
        val subTextRaw = OfflineTransactionParser.normalizeText(input.subText).trim()
        val ignoredEmails = buildSet {
            emailAddressRegex.findAll(subTextRaw).forEach { add(it.value.lowercase(Locale.ROOT)) }
        }

        fun stripSubTextAndEmails(value: String): String {
            var cleaned = OfflineTransactionParser.normalizeText(value).trim()
            if (subTextRaw.isNotBlank() && subTextRaw.contains('@')) {
                cleaned = cleaned.replace(subTextRaw, " ", ignoreCase = true)
            }
            for (addr in ignoredEmails) {
                cleaned = cleaned.replace(addr, " ", ignoreCase = true)
            }
            return cleaned.replace(Regex("""[ \t]+"""), " ").trim()
        }

        val sender = stripSubTextAndEmails(input.title)
        val subject = stripSubTextAndEmails(input.text)
        val bodyPreview = stripSubTextAndEmails(input.bigText)
        val effectiveBody = when {
            bodyPreview.isNotBlank() && !bodyPreview.equals(subject, ignoreCase = true) ->
                if (subject.isNotBlank()) "$subject\n$bodyPreview" else bodyPreview
            bodyPreview.isNotBlank() -> bodyPreview
            else -> subject
        }
        val combinedNoSub = listOf(sender, subject, bodyPreview)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")

        if (combinedNoSub.isBlank()) {
            return EmailParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "Empty email notification")
        }

        // Stage 1: Hard noise gate
        if (otpAuthRegex.containsMatchIn(combinedNoSub)) {
            return EmailParseOutcome.Ignored(RejectionReason.OTP_OR_AUTH, "Email matched OTP or verification code")
        }
        if (kycLoginAlertRegex.containsMatchIn(combinedNoSub)) {
            return EmailParseOutcome.Ignored(RejectionReason.OTP_OR_AUTH, "Email matched KYC or login alert")
        }
        if (statementRegex.containsMatchIn(combinedNoSub)) {
            return EmailParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "Email matched monthly or e-statement")
        }
        if (billSummaryRegex.containsMatchIn(combinedNoSub)) {
            return EmailParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "Email matched bill-ready summary")
        }
        if (promoRegex.containsMatchIn(combinedNoSub)) {
            return EmailParseOutcome.Ignored(RejectionReason.PROMOTIONAL_OFFER, "Email matched promotional offer")
        }
        if (requestMandateRegex.containsMatchIn(combinedNoSub) || OfflineTransactionParser.isScheduledMandate(combinedNoSub)) {
            return EmailParseOutcome.Ignored(RejectionReason.PAYMENT_REQUEST_OR_MANDATE, "Email matched payment request or mandate")
        }
        if (failedRegex.containsMatchIn(combinedNoSub) ||
            (reversedWordRegex.containsMatchIn(combinedNoSub) && !reversalCreditCueRegex.containsMatchIn(combinedNoSub))
        ) {
            return EmailParseOutcome.Ignored(RejectionReason.FAILED_OR_REVERSED, "Email matched failed or declined alert")
        }

        // Stage 2: Financial sender / subject cue check
        val hasFinancialSender = financialSenderCueRegex.containsMatchIn(sender)
        val hasFinancialSubject = financialSubjectCueRegex.containsMatchIn(subject) ||
            financialSenderCueRegex.containsMatchIn(subject)
        val hasFinancialBodyCue = financialSenderCueRegex.containsMatchIn(bodyPreview) &&
            financialSubjectCueRegex.containsMatchIn(bodyPreview)

        if (!hasFinancialSender && !hasFinancialSubject && !hasFinancialBodyCue) {
            return EmailParseOutcome.Ignored(
                RejectionReason.NOT_A_TRANSACTION,
                "Email lacks financial sender or transaction alert cues"
            )
        }

        // Strip standard email addresses (e.g. alerts@hdfcbank.net, user@gmail.com) before extracting amount/VPA/merchant
        val textWithoutEmails = emailAddressRegex.replace(combinedNoSub, " ")
        val bodyWithoutEmails = emailAddressRegex.replace(effectiveBody, " ")

        val parsedAmount: BigDecimal? = OfflineTransactionParser.extractAmount(bodyWithoutEmails)
            ?: OfflineTransactionParser.extractAmount(textWithoutEmails)

        val hasTransactionSubjectCue = financialSubjectCueRegex.containsMatchIn(subject) ||
            (hasFinancialSender && subject.isNotBlank())
        if (parsedAmount == null) {
            if (!input.hasExplicitBigText && hasTransactionSubjectCue && (hasFinancialSender || hasFinancialSubject)) {
                return EmailParseOutcome.MissingPreview(
                    "Recognized bank transaction email subject arrived without body preview or amount"
                )
            }
            return EmailParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "No valid transaction amount found in email")
        }

        val amountPaise = OfflineTransactionParser.toExactPaise(parsedAmount)
            ?: return EmailParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "Parsed email amount out of valid range")

        // Unambiguous direction check
        val hasExplicitTransfer = explicitTransferRegex.containsMatchIn(textWithoutEmails)
        val isRefundCredit = refundCreditCueRegex.containsMatchIn(textWithoutEmails)
        val hasExplicitExpenseCue = expenseCueRegex.containsMatchIn(textWithoutEmails)
        val hasExpenseCue = hasExplicitExpenseCue || genericExpenseCueRegex.containsMatchIn(textWithoutEmails)
        val hasIncomeCue = incomeCueRegex.containsMatchIn(textWithoutEmails)
        val hasPotentialInternalSliceTransferCue = accounts.any { it.isSliceAtom && !it.isCreditCard } &&
            Regex("""\bslice\b""", RegexOption.IGNORE_CASE).containsMatchIn(textWithoutEmails) &&
            Regex("""\b(?:transfer(?:red)?|moved|added)\b""", RegexOption.IGNORE_CASE).containsMatchIn(textWithoutEmails)

        if (!hasExplicitTransfer && !isRefundCredit && !hasExpenseCue && !hasIncomeCue && !hasPotentialInternalSliceTransferCue) {
            return EmailParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "Email direction is ambiguous")
        }

        val isCreditLeg = isRefundCredit || (!hasExplicitExpenseCue && hasIncomeCue)
        val isDebitLeg = !isCreditLeg && hasExpenseCue

        // Extract reference, VPA, and merchant
        val rawRef = extractEmailReference(textWithoutEmails)
        val normalizedRef = SignalNormalization.normalizeUpiReference(rawRef)
        val suffixes = OfflineTransactionParser.extractAccountSuffixes(textWithoutEmails)
        val merchantResult = extractEmailMerchant(
            bodyText = bodyWithoutEmails,
            subjectText = emailAddressRegex.replace(subject, " "),
            senderText = emailAddressRegex.replace(sender, " "),
            isCredit = isCreditLeg,
            ignoredEmails = ignoredEmails,
        )

        val externalAccounts = accounts.filterNot { it.isSliceAtom }
        val isCardSpendCue = cardSpendCueRegex.containsMatchIn(textWithoutEmails)
        val prefersCardSource = isCardSpendCue && !hasExplicitTransfer
        val accountMatchResult = OfflineTransactionParser.matchAccounts(
            combinedText = textWithoutEmails,
            merchantName = merchantResult.merchantName,
            sourcePackage = input.sourcePackage,
            suffixes = suffixes,
            accounts = externalAccounts,
            prefersCardSource = prefersCardSource,
            allowSliceAtom = false,
        )

        val isNonTransferIncome = nonTransferIncomeCueRegex.containsMatchIn(textWithoutEmails)
        val matchesSelfName = OfflineTransactionParser.matchesSelfTransferName(merchantResult.merchantName, selfTransferNames)
        val ownCounterpartyMatch = if (!isNonTransferIncome) {
            OfflineTransactionParser.findOwnAccountInMerchantString(merchantResult.merchantName, externalAccounts, allowSliceAtom = false)
        } else null

        val internalSliceTransfer = OfflineTransactionParser.resolveInternalSliceSelfTransfer(
            combinedText = textWithoutEmails,
            cleanedMerchant = merchantResult.merchantName,
            sourcePackage = input.sourcePackage,
            accounts = accounts,
            externalMatch = accountMatchResult,
            hasExplicitTransfer = hasExplicitTransfer,
            matchesSelfName = matchesSelfName,
            isNonTransferIncome = isNonTransferIncome,
            isRefundCredit = isRefundCredit,
        )

        val hasSelfTransferCue = hasExplicitTransfer ||
            matchesSelfName ||
            ownCounterpartyMatch != null ||
            internalSliceTransfer != null ||
            merchantResult.merchantName.equals("Self", ignoreCase = true) ||
            merchantResult.merchantName.equals("Self Transfer", ignoreCase = true)

        val txType = when {
            internalSliceTransfer != null -> TransactionType.TRANSFER
            hasSelfTransferCue -> TransactionType.TRANSFER
            accountMatchResult.destinationAccountId != null &&
                accountMatchResult.destinationAccountId != accountMatchResult.sourceAccountId -> TransactionType.TRANSFER
            isCreditLeg -> TransactionType.INCOME
            isDebitLeg -> TransactionType.EXPENSE
            else -> return EmailParseOutcome.Ignored(RejectionReason.NOT_A_TRANSACTION, "Ambiguous email transaction type")
        }

        val finalMatchedAccountId: Long?
        val finalDestinationId: Long?
        if (internalSliceTransfer != null) {
            finalMatchedAccountId = internalSliceTransfer.sourceAccountId
            finalDestinationId = internalSliceTransfer.destinationAccountId
        } else if (txType == TransactionType.TRANSFER) {
            if (accountMatchResult.sourceAccountId != null &&
                accountMatchResult.destinationAccountId != null &&
                accountMatchResult.sourceAccountId != accountMatchResult.destinationAccountId
            ) {
                finalMatchedAccountId = accountMatchResult.sourceAccountId
                finalDestinationId = accountMatchResult.destinationAccountId
            } else if (isCreditLeg && !isDebitLeg) {
                finalMatchedAccountId = null
                finalDestinationId = accountMatchResult.sourceAccountId ?: accountMatchResult.destinationAccountId
            } else {
                finalMatchedAccountId = accountMatchResult.sourceAccountId ?: accountMatchResult.destinationAccountId
                finalDestinationId = null
            }
        } else {
            finalMatchedAccountId = accountMatchResult.sourceAccountId
            finalDestinationId = null
        }

        val senderLabel = sender.ifBlank { AllowlistedApps.compactDisplayName(input.sourcePackage) }
        val confidence = SignalNormalization.computeConfidenceScore(
            amountPaise = amountPaise,
            resolvedAccountId = finalMatchedAccountId ?: finalDestinationId,
            accountLast4 = suffixes.firstOrNull(),
            upiReference = normalizedRef,
            isGenericMerchant = merchantResult.isGeneric,
            isRawVpaMerchant = merchantResult.isRawVpaOnly,
        )

        return EmailParseOutcome.Parsed(
            ParsedTransactionSignal(
                channel = NotificationSourceChannel.EMAIL_NOTIFICATION,
                packageName = input.sourcePackage,
                senderLabel = senderLabel,
                amountPaise = amountPaise,
                transactionType = txType,
                accountLast4 = suffixes.firstOrNull(),
                resolvedAccountId = finalMatchedAccountId,
                destinationAccountId = finalDestinationId,
                merchantName = merchantResult.merchantName,
                vpa = merchantResult.vpa,
                upiReference = normalizedRef,
                eventTimestampMs = input.postedAt,
                confidenceScore = confidence,
                isGenericMerchant = merchantResult.isGeneric,
                rawTitle = sender,
                rawText = effectiveBody.ifBlank { sender },
                matchedByLastFour = accountMatchResult.matchedByLastFour,
                extractedAccountSuffixes = suffixes,
                isDebitLeg = isDebitLeg,
                isCreditLeg = isCreditLeg,
                hasSelfTransferCue = hasSelfTransferCue,
                isRawVpaMerchant = merchantResult.isRawVpaOnly,
                notificationKey = input.notificationKey,
            )
        )
    }

    private fun extractEmailReference(text: String): String? {
        for (match in rrnExplicitRegex.findAll(text)) {
            val candidate = match.groupValues[1].trim()
            if (candidate.length >= 6 && candidate.any(Char::isDigit) && !candidate.equals("number", ignoreCase = true)) {
                return candidate
            }
        }
        OfflineTransactionParser.extractUtrOrRef(text)?.let { return it }
        // Fallback: bare 12-digit RRN in UPI context
        if (text.contains("UPI", ignoreCase = true)) {
            twelveDigitRefRegex.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    private data class EmailMerchantResult(
        val merchantName: String,
        val vpa: String?,
        val isGeneric: Boolean,
        val isRawVpaOnly: Boolean,
    )

    private fun extractEmailMerchant(
        bodyText: String,
        subjectText: String,
        senderText: String,
        isCredit: Boolean,
        ignoredEmails: Set<String>,
    ): EmailMerchantResult {
        val searchText = listOf(bodyText, subjectText).filter { it.isNotBlank() }.joinToString("\n")
        val extractedVpa = OfflineTransactionParser.extractUpiVpa(searchText, ignoredEmails)

        // 1. HDFC InstaAlerts pattern: "to VPA chaipoint@okhdfcbank CHAI POINT on 05-12-26"
        hdfcVpaWithNameRegex.find(searchText)?.let { match ->
            val vpa = match.groupValues[1].trim().takeIf { !isEmailLike(it, ignoredEmails) }
            val trailingName = OfflineTransactionParser.cleanMerchantName(match.groupValues[2].trim())
            if (trailingName.isNotBlank() && !isNoiseEmailMerchant(trailingName)) {
                return EmailMerchantResult(
                    merchantName = trailingName,
                    vpa = vpa ?: extractedVpa,
                    isGeneric = false,
                    isRawVpaOnly = false,
                )
            }
        }

        // 2. Credit pattern: "from AMIT SHARMA (amit@slc)"
        fromNameWithParenVpaRegex.find(searchText)?.let { match ->
            val cleanName = OfflineTransactionParser.cleanMerchantName(match.groupValues[1].trim())
            val vpa = match.groupValues[2].trim().takeIf { !isEmailLike(it, ignoredEmails) }
            if (cleanName.isNotBlank() && !isNoiseEmailMerchant(cleanName)) {
                return EmailMerchantResult(
                    merchantName = cleanName,
                    vpa = vpa ?: extractedVpa,
                    isGeneric = false,
                    isRawVpaOnly = false,
                )
            }
        }

        // 3. ICICI Info: UPI/<ref>/<MERCHANT>
        infoUpiRegex.find(searchText)?.let { match ->
            val segments = match.groupValues[1].split('/')
                .map { it.trim() }
                .filter { seg ->
                    seg.isNotBlank() &&
                        !seg.all(Char::isDigit) &&
                        seg.uppercase(Locale.ROOT) !in setOf("UPI", "P2M", "P2P", "IMPS", "NEFT", "TRANSFER")
                }
            val candidate = segments.lastOrNull()
            if (!candidate.isNullOrBlank()) {
                val cleaned = OfflineTransactionParser.cleanMerchantName(candidate)
                if (cleaned.isNotBlank() && !isNoiseEmailMerchant(cleaned)) {
                    return EmailMerchantResult(
                        merchantName = cleaned,
                        vpa = extractedVpa,
                        isGeneric = false,
                        isRawVpaOnly = candidate.contains('@') && !candidate.contains(' '),
                    )
                }
            }
        }

        // 4. "at <MERCHANT> on <date>" / "towards <MERCHANT>" / "transfer to <MERCHANT>"
        merchantAtOnRegex.find(searchText)?.let { match ->
            val raw = match.groupValues[1].trim()
            val cleaned = OfflineTransactionParser.cleanMerchantName(raw)
            if (cleaned.isNotBlank() && !isNoiseEmailMerchant(cleaned)) {
                return EmailMerchantResult(
                    merchantName = cleaned,
                    vpa = extractedVpa,
                    isGeneric = false,
                    isRawVpaOnly = raw.contains('@') && !raw.contains(' '),
                )
            }
        }

        // 5. Credit "from <SENDER>"
        if (isCredit) {
            creditFromMerchantRegex.find(searchText)?.let { match ->
                val raw = match.groupValues[1].trim()
                val cleaned = OfflineTransactionParser.cleanMerchantName(raw)
                if (cleaned.isNotBlank() && !isNoiseEmailMerchant(cleaned)) {
                    return EmailMerchantResult(
                        merchantName = cleaned,
                        vpa = extractedVpa,
                        isGeneric = false,
                        isRawVpaOnly = raw.contains('@') && !raw.contains(' '),
                    )
                }
            }
        }

        // 6. Info: <MERCHANT>
        infoSimpleRegex.find(searchText)?.let { match ->
            val raw = match.groupValues[1].trim()
            val cleaned = OfflineTransactionParser.cleanMerchantName(raw)
            if (cleaned.isNotBlank() && !isNoiseEmailMerchant(cleaned)) {
                return EmailMerchantResult(
                    merchantName = cleaned,
                    vpa = extractedVpa,
                    isGeneric = false,
                    isRawVpaOnly = raw.contains('@') && !raw.contains(' '),
                )
            }
        }

        // 7. VPA-only ("to VPA zepto@ybl")
        val vpaOnly = vpaOnlyRegex.find(searchText)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { !isEmailLike(it, ignoredEmails) }
            ?: extractedVpa
        if (!vpaOnly.isNullOrBlank()) {
            val cleaned = OfflineTransactionParser.cleanMerchantName(vpaOnly)
            if (cleaned.isNotBlank() && !isNoiseEmailMerchant(cleaned)) {
                return EmailMerchantResult(
                    merchantName = cleaned,
                    vpa = vpaOnly,
                    isGeneric = false,
                    isRawVpaOnly = true,
                )
            }
        }

        // 8. Generic fallback (never expose sender bank name as non-generic merchant)
        val genericLabel = if (searchText.contains("UPI", ignoreCase = true)) {
            "UPI Payment"
        } else {
            OfflineTransactionParser.cleanMerchantName(senderText)
                .takeIf { it.isNotBlank() && !financialSenderCueRegex.containsMatchIn(it) }
                ?: "Transaction"
        }
        return EmailMerchantResult(
            merchantName = genericLabel,
            vpa = vpaOnly,
            isGeneric = true,
            isRawVpaOnly = false,
        )
    }

    private fun isEmailLike(value: String, ignoredEmails: Set<String>): Boolean {
        val lower = value.lowercase(Locale.ROOT)
        if (lower in ignoredEmails) return true
        return emailAddressRegex.matches(value)
    }

    private fun isNoiseEmailMerchant(cleaned: String): Boolean {
        val lower = cleaned.lowercase(Locale.ROOT)
        if (lower in setOf(
                "upi", "imps", "neft", "rtgs", "account", "a/c", "ac", "your account",
                "card", "credit card", "debit card", "transaction", "payment", "vpa",
                "hdfc", "hdfc bank", "icici", "icici bank", "kotak", "kotak bank", "sbi", "slice", "axis", "axis bank"
            )
        ) return true
        return OfflineTransactionParser.isGenericMerchantLabel(cleaned)
    }
}
