package com.spendtrack.app.notifications

import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.TransactionType

enum class NotificationSourceChannel(val label: String, val sortOrder: Int) {
    BANK_UPI_APP("App", 0),
    SMS_NOTIFICATION("SMS", 1),
    EMAIL_NOTIFICATION("Email", 2);

    companion object {
        fun canonicalCsv(channels: Collection<NotificationSourceChannel>): String =
            channels.distinct()
                .sortedBy { it.name }
                .joinToString(",") { it.name }

        fun parseCsv(csv: String?): List<NotificationSourceChannel> {
            if (csv.isNullOrBlank()) return emptyList()
            return csv.split(',')
                .mapNotNull { token ->
                    val trimmed = token.trim()
                    if (trimmed.isEmpty()) null
                    else entries.firstOrNull { it.name == trimmed }
                }
                .distinct()
                .sortedBy { it.sortOrder }
        }

        fun displayLabel(csv: String?): String =
            parseCsv(csv).joinToString(" + ") { it.label }
    }
}

data class ParsedTransactionSignal(
    val channel: NotificationSourceChannel,
    val packageName: String,
    val senderLabel: String,
    val amountPaise: Long,
    val transactionType: TransactionType,
    val accountLast4: String? = null,
    val resolvedAccountId: Long? = null,
    val destinationAccountId: Long? = null,
    val merchantName: String,
    val vpa: String? = null,
    val upiReference: String? = null,
    val eventTimestampMs: Long,
    val confidenceScore: Int,
    val isGenericMerchant: Boolean,
    val rawTitle: String = "",
    val rawText: String = "",
    val matchedByLastFour: Boolean = false,
    val extractedAccountSuffixes: List<String> = emptyList(),
    val isDebitLeg: Boolean = false,
    val isCreditLeg: Boolean = false,
    val hasSelfTransferCue: Boolean = false,
    val isRawVpaMerchant: Boolean = false,
    val notificationKey: String? = null,
)

internal object SignalNormalization {
    private val twelveDigitRrnRegex = Regex("""^\d{12}$""")

    fun normalizeUpiReference(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return if (twelveDigitRrnRegex.matches(trimmed)) trimmed else trimmed.uppercase()
    }

    fun isTwelveDigitRrn(raw: String?): Boolean =
        !raw.isNullOrBlank() && twelveDigitRrnRegex.matches(raw.trim())

    fun computeConfidenceScore(
        amountPaise: Long,
        resolvedAccountId: Long?,
        accountLast4: String?,
        upiReference: String?,
        isGenericMerchant: Boolean,
        isRawVpaMerchant: Boolean,
    ): Int {
        var score = 45
        if (amountPaise > 0L) score += 15
        if (resolvedAccountId != null) score += 15 else if (!accountLast4.isNullOrBlank()) score += 8
        if (!upiReference.isNullOrBlank()) score += 15
        if (!isGenericMerchant) {
            score += if (isRawVpaMerchant) 5 else 10
        }
        return score.coerceIn(0, 100)
    }

    fun channelsForEntity(entity: PendingTransactionEntity): Set<NotificationSourceChannel> {
        val parsed = NotificationSourceChannel.parseCsv(entity.sourceChannels)
        if (parsed.isNotEmpty()) return parsed.toSet()
        return buildSet {
            if (entity.sourcePackage.isNotBlank()) {
                add(AllowlistedApps.channelForPackage(entity.sourcePackage))
            }
            entity.secondarySourcePackage?.takeIf { it.isNotBlank() }?.let { sec ->
                add(AllowlistedApps.channelForPackage(sec))
            }
        }
    }
}
