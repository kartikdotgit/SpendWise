package com.spendtrack.app.ui.accounts

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.StandardCategories
import com.spendtrack.app.ui.screens.CategoryDeckRadii
import com.spendtrack.app.ui.screens.deriveCategoriesPresentation
import com.spendtrack.app.ui.screens.partitionAccountsForCarousels
import com.spendtrack.app.ui.screens.resolveCategoryDeckRadii
import com.spendtrack.app.ui.screens.shouldStackCategoriesToolbar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountsAndCategoriesPresentationTest {

    @Test
    fun partitionAccountsForCarousels_separatesCashAndCreditCardsPreservingOrderAndEligibility() {
        val (emptyCash, emptyCards) = partitionAccountsForCarousels(emptyList())
        assertTrue(emptyCash.isEmpty())
        assertTrue(emptyCards.isEmpty())

        val hdfc = AccountEntity(id = 1L, name = "HDFC Savings", isCreditCard = false, balancePaise = 50_000L)
        val sliceAtom = AccountEntity(id = 2L, name = "Slice Atom", isCreditCard = false, isSliceAtom = true, balancePaise = 10_000L)
        val iciciCard = AccountEntity(id = 3L, name = "Amazon ICICI", isCreditCard = true, balancePaise = 4_000L, creditLimitPaise = 1_00_000L)
        val axisCard = AccountEntity(id = 4L, name = "Axis Atlas", isCreditCard = true, balancePaise = 0L)

        val (cash, cards) = partitionAccountsForCarousels(listOf(hdfc, iciciCard, sliceAtom, axisCard))
        assertEquals(listOf(1L, 2L), cash.map { it.id })
        assertEquals(listOf(3L, 4L), cards.map { it.id })
    }

    @Test
    fun deriveCategoriesPresentation_computesCountsLabelsAndActiveSlicesAccurately() {
        val seeded = StandardCategories.ALL.mapIndexed { idx, spec ->
            CategoryEntity(
                id = (idx + 1).toLong(),
                name = spec.name,
                isIncomeCategory = spec.isIncomeCategory,
                isSystemFallback = spec.isSystemFallback,
                isSystemCategory = spec.isSystemCategory,
                recordAsIncome = spec.recordAsIncome,
                externalKey = spec.externalKey,
            )
        } + CategoryEntity(
            id = 99L,
            name = "Disabled Expense",
            isIncomeCategory = false,
            isDisabled = true,
        )

        val presentation = deriveCategoriesPresentation(seeded)
        assertEquals(20, presentation.totalCount)
        assertEquals("20 configured", presentation.configuredBadgeLabel())
        assertEquals(9, presentation.expenseCategories.size)
        assertEquals(9, presentation.incomeCategories.size)
        assertEquals("EXPENSE CATEGORIES (9)", presentation.activeSectionLabel(showIncomeTab = false))
        assertEquals("INCOME CATEGORIES (9)", presentation.activeSectionLabel(showIncomeTab = true))
        assertEquals("Expense (9)", presentation.expenseTabLabel())
        assertEquals("Income (9)", presentation.incomeTabLabel())
        assertEquals(presentation.expenseCategories, presentation.activeCategories(showIncomeTab = false))
        assertEquals(presentation.incomeCategories, presentation.activeCategories(showIncomeTab = true))
    }

    @Test
    fun resolveCategoryDeckRadii_handlesSingleFirstMiddleLastAndPressedMorph() {
        assertEquals(CategoryDeckRadii(28.dp, 28.dp, 28.dp, 28.dp), resolveCategoryDeckRadii(0, 1))
        assertEquals(CategoryDeckRadii(28.dp, 28.dp, 8.dp, 8.dp), resolveCategoryDeckRadii(0, 4))
        assertEquals(CategoryDeckRadii(8.dp, 8.dp, 8.dp, 8.dp), resolveCategoryDeckRadii(1, 4))
        assertEquals(CategoryDeckRadii(8.dp, 8.dp, 8.dp, 8.dp), resolveCategoryDeckRadii(2, 4))
        assertEquals(CategoryDeckRadii(8.dp, 8.dp, 28.dp, 28.dp), resolveCategoryDeckRadii(3, 4))

        val pressed = CategoryDeckRadii(26.dp, 26.dp, 26.dp, 26.dp)
        assertEquals(pressed, resolveCategoryDeckRadii(0, 1, isPressed = true))
        assertEquals(pressed, resolveCategoryDeckRadii(0, 4, isPressed = true))
        assertEquals(pressed, resolveCategoryDeckRadii(1, 4, isPressed = true))
        assertEquals(pressed, resolveCategoryDeckRadii(3, 4, isPressed = true))
    }

    @Test
    fun shouldStackCategoriesToolbar_adaptsWhenHorizontalTabWidthIsInsufficient() {
        val density100 = Density(density = 1f, fontScale = 1f)
        val dock360 = 324.dp // 360dp viewport minus 36dp horizontal dock padding
        val dock412 = 376.dp
        val dock600 = 564.dp

        // Normal 100% font label width (~86px at 1x) fits side-by-side on 360dp (available ~96px)
        assertFalse(shouldStackCategoriesToolbar(requiredSingleLineWidthPx = 86, maxDockContentWidth = dock360, density = density100))
        // Large 150%/200% font label width (~140-180px at 1x) stacks on 360dp and 412dp without shrinking text
        assertTrue(shouldStackCategoriesToolbar(requiredSingleLineWidthPx = 140, maxDockContentWidth = dock360, density = density100))
        assertTrue(shouldStackCategoriesToolbar(requiredSingleLineWidthPx = 140, maxDockContentWidth = dock412, density = density100))
        // Wide 600dp layout fits 180px side-by-side cleanly
        assertFalse(shouldStackCategoriesToolbar(requiredSingleLineWidthPx = 180, maxDockContentWidth = dock600, density = density100))
    }
}
