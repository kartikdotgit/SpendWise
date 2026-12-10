package com.spendtrack.app.importer.classification

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction

object Categorizer {

    fun categorize(transaction: NormalizedTransaction, existingCategories: List<CategoryEntity>): CategoryEntity? {
        if (transaction.transactionType == ImporterTransactionType.TRANSFER ||
            transaction.transactionType == ImporterTransactionType.CARD_PAYMENT
        ) {
            return null
        }

        val isIncome = transaction.direction == Direction.CREDIT ||
            transaction.transactionType == ImporterTransactionType.INCOME ||
            transaction.transactionType == ImporterTransactionType.REFUND ||
            transaction.transactionType == ImporterTransactionType.INTEREST

        val eligibleCategories = existingCategories.filter {
            !it.isDisabled && !it.isSystemCategory && it.isIncomeCategory == isIncome
        }
        if (eligibleCategories.isEmpty()) return null

        val titleLower = transaction.normalizedMerchant.lowercase()
        val rawLower = transaction.rawNarration.lowercase()

        // Strictly direction-aware deterministic rules matching the 19 canonical categories
        val candidates = when {
            isIncome && (transaction.transactionType == ImporterTransactionType.INTEREST ||
                rawLower.contains("interest cr.") || titleLower.startsWith("interest for")) ->
                listOf("Interest")
            isIncome && rawLower.contains("dividend") ->
                listOf("Dividend", "Transfer")
            isIncome && (rawLower.contains("cashback") || rawLower.contains("reward")) ->
                listOf("Cashback", "Refund", "Return")
            isIncome && rawLower.contains("redemption") ->
                listOf("Redemption", "Return", "Transfer")
            isIncome && (transaction.transactionType == ImporterTransactionType.REFUND ||
                rawLower.contains("refund")) ->
                listOf("Refund", "Return", "Refunds")
            isIncome && rawLower.contains("return") ->
                listOf("Return", "Refund")
            isIncome && (rawLower.contains("salary") || rawLower.contains("payroll") || rawLower.contains("stipend")) ->
                listOf("Salary")
            isIncome && (titleLower.contains("sip") || rawLower.contains("mutual fund")) ->
                listOf("Redemption", "Transfer")
            !isIncome && (titleLower.contains("swiggy") || titleLower.contains("zomato") || rawLower.contains("restaurant")) ->
                listOf("Food and Dining", "Food")
            !isIncome && (titleLower.contains("d-mart") || titleLower.contains("grocery") || titleLower.contains("blinkit") || titleLower.contains("zepto") || titleLower.contains("bigbasket")) ->
                listOf("Groceries", "Shopping")
            !isIncome && (titleLower.contains("pmpml") || rawLower.contains("bus") || titleLower.contains("transit") || titleLower.contains("petrol") || titleLower.contains("fuel")) ->
                listOf("Transport")
            !isIncome && titleLower.contains("rent") ->
                listOf("Rent", "Bills and Utilities", "Bills")
            !isIncome && (rawLower.contains("loan") || rawLower.contains("emi")) ->
                listOf("Loan Repayment", "Bills and Utilities")
            !isIncome && (titleLower.contains("electricity") || titleLower.contains("water") || titleLower.contains("broadband") || titleLower.contains("recharge")) ->
                listOf("Bills and Utilities", "Bills")
            !isIncome && (titleLower.contains("sip") || rawLower.contains("mutual fund")) ->
                listOf("Investment", "Other")
            else -> emptyList()
        }

        for (candidateName in candidates) {
            val match = eligibleCategories.firstOrNull { it.name.equals(candidateName, ignoreCase = true) }
            if (match != null) return match
        }

        return null
    }
}
