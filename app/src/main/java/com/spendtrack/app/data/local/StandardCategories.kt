package com.spendtrack.app.data.local

import com.spendtrack.app.sync.nullIfBlank
import java.util.Locale

internal data class StandardCategorySpec(
    val name: String,
    val externalKey: String,
    val isIncomeCategory: Boolean,
    val isSystemFallback: Boolean = false,
    val isSystemCategory: Boolean = false,
    val recordAsIncome: Boolean = true,
)

/**
 * Single canonical source of truth for SpendWise's 19 standardized categories
 * (10 Expense + 9 Income), including legacy name/key aliases for migration & sync reconciliation.
 */
internal object StandardCategories {
    val ALL: List<StandardCategorySpec> = listOf(
        // Expense (10)
        StandardCategorySpec(
            name = "Other",
            externalKey = "default_expense_other",
            isIncomeCategory = false,
            isSystemFallback = true,
        ),
        StandardCategorySpec(
            name = "Bills and Utilities",
            externalKey = "default_expense_bills_utilities",
            isIncomeCategory = false,
        ),
        StandardCategorySpec(
            name = "Food and Dining",
            externalKey = "default_expense_food_dining",
            isIncomeCategory = false,
        ),
        StandardCategorySpec(
            name = "Groceries",
            externalKey = "default_expense_groceries",
            isIncomeCategory = false,
        ),
        StandardCategorySpec(
            name = "Investment",
            externalKey = "default_expense_investment",
            isIncomeCategory = false,
        ),
        StandardCategorySpec(
            name = "Loan Repayment",
            externalKey = "default_expense_loan_repayment",
            isIncomeCategory = false,
        ),
        StandardCategorySpec(
            name = "Net Settlement Round-off",
            externalKey = "system_roundoff_expense",
            isIncomeCategory = false,
            isSystemCategory = true,
        ),
        StandardCategorySpec(
            name = "Rent",
            externalKey = "default_expense_rent",
            isIncomeCategory = false,
        ),
        StandardCategorySpec(
            name = "Shopping",
            externalKey = "default_expense_shopping",
            isIncomeCategory = false,
        ),
        StandardCategorySpec(
            name = "Transport",
            externalKey = "default_expense_transport",
            isIncomeCategory = false,
        ),

        // Income (9)
        StandardCategorySpec(
            name = "Cashback",
            externalKey = "default_income_cashback",
            isIncomeCategory = true,
            recordAsIncome = true,
        ),
        StandardCategorySpec(
            name = "Dividend",
            externalKey = "default_income_dividend",
            isIncomeCategory = true,
            recordAsIncome = true,
        ),
        StandardCategorySpec(
            name = "Interest",
            externalKey = "default_income_interest",
            isIncomeCategory = true,
            recordAsIncome = true,
        ),
        StandardCategorySpec(
            name = "Net Settlement Round-off",
            externalKey = "system_roundoff_income",
            isIncomeCategory = true,
            isSystemCategory = true,
            recordAsIncome = true,
        ),
        StandardCategorySpec(
            name = "Redemption",
            externalKey = "default_income_redemption",
            isIncomeCategory = true,
            recordAsIncome = false,
        ),
        StandardCategorySpec(
            name = "Refund",
            externalKey = "default_income_refund",
            isIncomeCategory = true,
            recordAsIncome = true,
        ),
        StandardCategorySpec(
            name = "Return",
            externalKey = "default_income_return",
            isIncomeCategory = true,
            recordAsIncome = false,
        ),
        StandardCategorySpec(
            name = "Salary",
            externalKey = "default_income_salary",
            isIncomeCategory = true,
            recordAsIncome = true,
        ),
        StandardCategorySpec(
            name = "Transfer",
            externalKey = "default_income_transfer",
            isIncomeCategory = true,
            isSystemFallback = true,
            recordAsIncome = true,
        ),
    )

    val NON_SYSTEM_STARTER: List<StandardCategorySpec> = ALL.filterNot { it.isSystemCategory }
    val SYSTEM_ROUNDOFF: List<StandardCategorySpec> = ALL.filter { it.isSystemCategory }

    private val specsByNormalizedNameAndType: Map<Pair<String, Boolean>, StandardCategorySpec> =
        ALL.associateBy { normalizeName(it.name) to it.isIncomeCategory }

    private val specsByExternalKey: Map<String, StandardCategorySpec> =
        ALL.associateBy { it.externalKey }

    private val legacyNameAliases: Map<Pair<String, Boolean>, String> = mapOf(
        ("food" to false) to "default_expense_food_dining",
        ("bills" to false) to "default_expense_bills_utilities",
        ("refunds" to true) to "default_income_refund",
        ("fd interest" to true) to "default_income_interest",
    )

    private val legacyExternalKeyAliases: Map<String, String> = mapOf(
        "default_expense_food" to "default_expense_food_dining",
        "default_expense_bills" to "default_expense_bills_utilities",
        "default_income_refunds" to "default_income_refund",
        "system_income_fd_interest" to "default_income_interest",
    )

    /** Legacy category names removed during 19-category consolidation and their target canonical keys. */
    val legacyRemovalTargetByNameAndType: Map<Pair<String, Boolean>, String> = mapOf(
        ("food" to false) to "default_expense_food_dining",
        ("bills" to false) to "default_expense_bills_utilities",
        ("refunds" to true) to "default_income_refund",
        ("fd interest" to true) to "default_income_interest",
        ("freelance" to true) to "default_income_transfer",
        ("freelance income" to true) to "default_income_transfer",
        ("other income" to true) to "default_income_transfer",
    )

    fun normalizeName(name: String): String =
        name.trim().replace(Regex("""\s+"""), " ").lowercase(Locale.ROOT)

    fun findSpec(name: String, isIncomeCategory: Boolean): StandardCategorySpec? =
        specsByNormalizedNameAndType[normalizeName(name) to isIncomeCategory]

    fun findSpecByExternalKey(externalKey: String?): StandardCategorySpec? {
        val canonicalKey = normalizeExternalKey(externalKey) ?: return null
        return specsByExternalKey[canonicalKey]
    }

    fun normalizeExternalKey(externalKey: String?): String? {
        val clean = externalKey.nullIfBlank() ?: return null
        return legacyExternalKeyAliases[clean] ?: clean
    }

    internal fun equivalentExternalKeys(canonicalKey: String): List<String> =
        listOf(canonicalKey) + legacyExternalKeyAliases.filterValues { it == canonicalKey }.keys

    fun externalKeyFor(name: String, isIncomeCategory: Boolean): String? {
        val key = normalizeName(name) to isIncomeCategory
        return specsByNormalizedNameAndType[key]?.externalKey ?: legacyNameAliases[key]
    }

    fun canonicalKeyFor(
        name: String,
        isIncomeCategory: Boolean,
        isSystemFallback: Boolean,
        isSystemCategory: Boolean,
    ): String? {
        val normalized = normalizeName(name)
        if (normalized == "net settlement round-off" && !isSystemCategory) return null
        if (normalized == "other" && !isSystemFallback && !isSystemCategory) return null
        return externalKeyFor(normalized, isIncomeCategory)
    }

    fun isCanonicalExternalKey(externalKey: String?): Boolean {
        val normalized = normalizeExternalKey(externalKey) ?: return false
        return normalized in specsByExternalKey
    }

    private val orphanFoodKeywords = listOf(
        "swiggy", "zomato", "dosa", "thali", "snacks", "restaurant", "cafe", "coffee",
        "chai", "tea", "starbucks", "dominos", "pizza", "mcdonald", "kfc", "burger",
        "subway", "haldiram", "biryani", "idli", "bakery", "sweets", "dhaba", "canteen",
        "eatery", "dining", "lunch", "dinner", "breakfast", "food", "meal",
    )

    fun looksLikeFoodDescription(text: String): Boolean {
        val normalized = normalizeName(text)
        if (normalized.isEmpty()) return false
        return orphanFoodKeywords.any { normalized.contains(it) }
    }
}
