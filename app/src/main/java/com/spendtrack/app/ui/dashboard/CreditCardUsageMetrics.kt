package com.spendtrack.app.ui.dashboard

import com.spendtrack.app.data.local.AccountEntity
import kotlin.math.roundToInt

/**
 * Pure calculation utilities for credit card limit utilization and the 30% recommended usage stop.
 */
data class CreditCardUsageSummary(
    val usedPaise: Long,
    val limitPaise: Long,
    val recommendedLimitPaise: Long,
    val progress: Float,
    val utilizationPercent: Float,
    val utilizationPercentRounded: Int,
    val isOverRecommended: Boolean,
    val hasConfiguredLimit: Boolean,
    val cardCount: Int = 1,
)

object CreditCardUsageCalculator {
    const val RECOMMENDED_STOP_FRACTION = 0.30f
    const val RECOMMENDED_STOP_PERCENT = 30

    fun calculate(usedPaise: Long, limitPaise: Long, cardCount: Int = 1): CreditCardUsageSummary {
        val safeUsed = usedPaise.coerceAtLeast(0L)
        val safeLimit = limitPaise.coerceAtLeast(0L)
        if (safeLimit <= 0L) {
            return CreditCardUsageSummary(
                usedPaise = safeUsed,
                limitPaise = 0L,
                recommendedLimitPaise = 0L,
                progress = 0f,
                utilizationPercent = 0f,
                utilizationPercentRounded = 0,
                isOverRecommended = false,
                hasConfiguredLimit = false,
                cardCount = cardCount,
            )
        }
        val pctFloat = ((safeUsed.toDouble() / safeLimit.toDouble()) * 100.0).toFloat()
        val recommendedPaise = (safeLimit * RECOMMENDED_STOP_PERCENT) / 100L
        return CreditCardUsageSummary(
            usedPaise = safeUsed,
            limitPaise = safeLimit,
            recommendedLimitPaise = recommendedPaise,
            progress = (safeUsed.toFloat() / safeLimit.toFloat()).coerceIn(0f, 1f),
            utilizationPercent = pctFloat,
            utilizationPercentRounded = pctFloat.roundToInt(),
            // Exact integer cross-multiplication avoids 30.0% rounding false positives
            isOverRecommended = safeUsed * 100L > safeLimit * RECOMMENDED_STOP_PERCENT.toLong(),
            hasConfiguredLimit = true,
            cardCount = cardCount,
        )
    }

    fun calculateForCard(account: AccountEntity): CreditCardUsageSummary {
        return calculate(
            usedPaise = account.balancePaise,
            limitPaise = account.creditLimitPaise ?: 0L,
            cardCount = 1,
        )
    }

    fun calculateCombined(accounts: List<AccountEntity>): CreditCardUsageSummary {
        val creditCards = accounts.filter { it.isCreditCard }
        val totalUsed = creditCards.sumOf { it.balancePaise.coerceAtLeast(0L) }
        val totalLimit = creditCards.sumOf { (it.creditLimitPaise ?: 0L).coerceAtLeast(0L) }
        return calculate(
            usedPaise = totalUsed,
            limitPaise = totalLimit,
            cardCount = creditCards.size,
        )
    }
}
