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
            !it.isDisabled && it.isIncomeCategory == isIncome
        }
        if (eligibleCategories.isEmpty()) return null

        val titleLower = transaction.normalizedMerchant.lowercase()
        val rawLower = transaction.rawNarration.lowercase()

        // Strictly direction-aware deterministic rules (never match across isIncomeCategory)
        val suggestedName = when {
            isIncome && (transaction.transactionType == ImporterTransactionType.INTEREST ||
                rawLower.contains("interest cr.") || titleLower.startsWith("interest for")) -> "Interest"
            isIncome && (transaction.transactionType == ImporterTransactionType.REFUND ||
                rawLower.contains("refund") || rawLower.contains("cashback")) -> "Return"
            !isIncome && (titleLower.contains("swiggy") || titleLower.contains("zomato") || rawLower.contains("restaurant")) -> "Food"
            !isIncome && (titleLower.contains("d-mart") || titleLower.contains("grocery")) -> "Shopping"
            !isIncome && (titleLower.contains("pmpml") || rawLower.contains("bus") || titleLower.contains("transit")) -> "Transport"
            !isIncome && (titleLower.contains("petrol") || titleLower.contains("fuel")) -> "Transport"
            !isIncome && titleLower.contains("rent") -> "Bills"
            titleLower.contains("sip") || rawLower.contains("mutual fund") -> if (isIncome) "Other income" else "Other"
            else -> null
        }

        if (suggestedName != null) {
            val match = eligibleCategories.firstOrNull { it.name.equals(suggestedName, ignoreCase = true) }
            if (match != null) return match
            if (isIncome && suggestedName == "Return") {
                return eligibleCategories.firstOrNull { it.name.equals("Refunds", ignoreCase = true) }
            }
        }

        return null
    }
}
