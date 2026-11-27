package com.spendtrack.app.ui.dashboard

import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.roundToInt

data class TopBudgetItem(
    val categoryId: Long,
    val categoryName: String,
    val spentPaise: Long,
    val budgetPaise: Long,
    val utilization: Double,
    val visualProgress: Float,
    val utilizationPercentageFormatted: String,
)

object TopBudgetsCalculator {

    /**
     * Calculates the category spending for a given category and monthKey.
     * Uses the exact existing spending logic from BudgetsScreen:
     * - TransactionType.EXPENSE only
     * - Matches categoryId and monthKey (from dateEpochDay)
     * - Sums mySharePaise ?: amountPaise (shared expense handling)
     */
    fun calculateCategorySpendingPaise(
        transactions: List<TransactionEntity>,
        categoryId: Long,
        monthKey: String
    ): Long {
        val parsedYm = runCatching { YearMonth.parse(monthKey) }.getOrElse { YearMonth.now() }
        val startEpoch = parsedYm.atDay(1).toEpochDay()
        val endEpoch = parsedYm.atEndOfMonth().toEpochDay()
        var total = 0L
        for (t in transactions) {
            if (t.type == TransactionType.EXPENSE && !t.isExcludedFromCalculations && t.categoryId == categoryId && t.dateEpochDay in startEpoch..endEpoch) {
                total += (t.mySharePaise ?: t.amountPaise)
            }
        }
        return total
    }

    /**
     * Computes the Top Budget Categories for the current month.
     * Active budgets are defined as budgets matching monthKey with limitPaise > 0.
     * Ranking:
     * 1. Highest utilization descending
     * 2. Higher spent amount descending (first tie-breaker)
     * 3. Category name alphabetically ascending (second tie-breaker)
     * Returns up to [limit] items (defaults to 3 for dashboard cards).
     */
    fun calculateTopBudgetCategories(
        budgets: List<BudgetEntity>,
        categories: List<CategoryEntity>,
        transactions: List<TransactionEntity>,
        monthKey: String = YearMonth.now().toString(),
        limit: Int = 3
    ): List<TopBudgetItem> {
        val currentBudgets = budgets.filter { it.monthKey == monthKey && it.limitPaise > 0L }
            .distinctBy { it.categoryId }
        if (currentBudgets.isEmpty()) return emptyList()

        val parsedYm = runCatching { YearMonth.parse(monthKey) }.getOrElse { YearMonth.now() }
        val startEpoch = parsedYm.atDay(1).toEpochDay()
        val endEpoch = parsedYm.atEndOfMonth().toEpochDay()

        val spendingByCategory = HashMap<Long, Long>()
        for (t in transactions) {
            if (t.type == TransactionType.EXPENSE && !t.isExcludedFromCalculations && t.dateEpochDay in startEpoch..endEpoch) {
                val amount = t.mySharePaise ?: t.amountPaise
                spendingByCategory[t.categoryId] = (spendingByCategory[t.categoryId] ?: 0L) + amount
            }
        }

        val categoryMap = categories.associateBy { it.id }
        val items = currentBudgets.mapNotNull { budget ->
            val category = categoryMap[budget.categoryId] ?: return@mapNotNull null
            val spentPaise = spendingByCategory[budget.categoryId] ?: 0L
            val utilization = spentPaise.toDouble() / budget.limitPaise.toDouble()
            val visualProgress = (spentPaise.toFloat() / budget.limitPaise.toFloat()).coerceIn(0f, 1f)
            val percent = (utilization * 100.0).roundToInt()
            val percentFormatted = "$percent%"

            TopBudgetItem(
                categoryId = budget.categoryId,
                categoryName = category.name,
                spentPaise = spentPaise,
                budgetPaise = budget.limitPaise,
                utilization = utilization,
                visualProgress = visualProgress,
                utilizationPercentageFormatted = percentFormatted
            )
        }

        return items.sortedWith(
            compareByDescending<TopBudgetItem> { it.utilization }
                .thenByDescending { it.spentPaise }
                .thenBy { it.categoryName.lowercase(Locale.ROOT) }
        ).let { sorted -> if (limit > 0) sorted.take(limit) else sorted }
    }

    /**
     * Formats currency cleanly without trailing .00 for whole rupees.
     * e.g. 2450_00L -> "₹2,450", 2450_50L -> "₹2,450.50"
     */
    fun formatCompactMoney(paise: Long): String {
        return if (paise % 100L == 0L) {
            "₹" + String.format(Locale.US, "%,d", paise / 100L)
        } else {
            "₹" + String.format(Locale.US, "%,.2f", paise / 100.0)
        }
    }
}
