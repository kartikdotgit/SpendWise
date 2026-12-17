package com.spendtrack.app.ui.transactions

import com.spendtrack.app.data.local.CategoryEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class AddTransactionFormHelpersTest {

    @Test
    fun filterSelectableCategories_filtersByTypeAndPreservesExistingDisabledInEditMode() {
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Groceries", isIncomeCategory = false, isDisabled = false),
            CategoryEntity(id = 2L, name = "Legacy Transport", isIncomeCategory = false, isDisabled = true),
            CategoryEntity(id = 3L, name = "Unused Expense", isIncomeCategory = false, isDisabled = true),
            CategoryEntity(id = 4L, name = "Salary", isIncomeCategory = true, isDisabled = false),
            CategoryEntity(id = 5L, name = "Old Bonus", isIncomeCategory = true, isDisabled = true),
        )

        val newExpense = filterSelectableCategories(categories, isIncome = false, initialCategoryId = null)
        assertEquals(listOf(1L), newExpense.map { it.id })

        val editLegacyExpense = filterSelectableCategories(categories, isIncome = false, initialCategoryId = 2L)
        assertEquals(listOf(1L, 2L), editLegacyExpense.map { it.id })

        val newIncome = filterSelectableCategories(categories, isIncome = true, initialCategoryId = null)
        assertEquals(listOf(4L), newIncome.map { it.id })

        val editDisabledIncome = filterSelectableCategories(categories, isIncome = true, initialCategoryId = 5L)
        assertEquals(listOf(4L, 5L), editDisabledIncome.map { it.id })
    }

    @Test
    fun resolveCategoryIndex_resolvesDirectIdNameFallbackAndDefault() {
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Groceries", isIncomeCategory = false),
            CategoryEntity(id = 2L, name = "Other", isIncomeCategory = false),
            CategoryEntity(id = 3L, name = "Salary", isIncomeCategory = true),
            CategoryEntity(id = 4L, name = "OTHER", isIncomeCategory = true),
        )

        assertEquals(1, resolveCategoryIndex(categories, isIncome = false, initialCategoryId = 2L))
        // Fallback by case-insensitive name when switching from expense id=2 ("Other") to income
        assertEquals(1, resolveCategoryIndex(categories, isIncome = true, initialCategoryId = 2L))
        assertEquals(0, resolveCategoryIndex(categories, isIncome = false, initialCategoryId = 999L))
        assertEquals(0, resolveCategoryIndex(emptyList(), isIncome = false, initialCategoryId = null))
    }

    @Test
    fun formatTxAmountDisplay_respectsPrivacyMasking() {
        assertEquals("₹1,250.50", formatTxAmountDisplay(125_050L, amountsHidden = false))
        assertEquals("₹••••", formatTxAmountDisplay(125_050L, amountsHidden = true))
        assertEquals("₹0.00", formatTxAmountDisplay(0L, amountsHidden = false))
        assertEquals("₹••••", formatTxAmountDisplay(0L, amountsHidden = true))
    }
}
