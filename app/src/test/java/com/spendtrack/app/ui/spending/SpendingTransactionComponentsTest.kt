package com.spendtrack.app.ui.spending

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.testutil.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class SpendingTransactionComponentsTest {

    private val today = LocalDate.of(2026, 12, 16)

    @Test
    fun dateHeadingAndAmountFormatters_handleTodayYesterdayPrivacyAndSigns() {
        assertEquals("Today", formatSpendingDateHeading(today.toEpochDay(), today, Locale.ENGLISH))
        assertEquals("Yesterday", formatSpendingDateHeading(today.minusDays(1).toEpochDay(), today, Locale.ENGLISH))
        assertEquals("14 Dec 2026", formatSpendingDateHeading(today.minusDays(2).toEpochDay(), today, Locale.ENGLISH))
        assertEquals("—", formatSpendingDateHeading(Long.MAX_VALUE, today, Locale.ENGLISH))

        assertEquals("−₹1,480.00", formatTransactionRowAmount(1_480_00L, TransactionType.EXPENSE, amountsHidden = false))
        assertEquals("−₹••••", formatTransactionRowAmount(1_480_00L, TransactionType.EXPENSE, amountsHidden = true))
        assertEquals("+₹78,000.00", formatTransactionRowAmount(78_000_00L, TransactionType.INCOME, amountsHidden = false))
        assertEquals("+₹••••", formatTransactionRowAmount(78_000_00L, TransactionType.INCOME, amountsHidden = true))
        assertEquals("₹5,000.00", formatTransactionRowAmount(5_000_00L, TransactionType.TRANSFER, amountsHidden = false))
        assertEquals("₹••••", formatTransactionRowAmount(5_000_00L, TransactionType.TRANSFER, amountsHidden = true))

        assertEquals("−₹1,200.00", formatSummaryTotalText(-1_200_00L, 0L, isTransferOnly = false, amountsHidden = false))
        assertEquals("+₹2,500.00", formatSummaryTotalText(2_500_00L, 0L, isTransferOnly = false, amountsHidden = false))
        assertEquals("₹5,000.00 transferred", formatSummaryTotalText(0L, 5_000_00L, isTransferOnly = true, amountsHidden = false))
        assertEquals("₹•••• transferred", formatSummaryTotalText(0L, 5_000_00L, isTransferOnly = true, amountsHidden = true))
    }

    @Test
    fun connectedCardPositions_mapSingleFirstMiddleAndLastCleanly() {
        assertEquals(ConnectedCardPosition.SINGLE, connectedCardPosition(index = 0, size = 1))
        assertEquals(ConnectedCardPosition.FIRST, connectedCardPosition(index = 0, size = 3))
        assertEquals(ConnectedCardPosition.MIDDLE, connectedCardPosition(index = 1, size = 3))
        assertEquals(ConnectedCardPosition.LAST, connectedCardPosition(index = 2, size = 3))
    }

    @Test
    fun categoryIconResolution_coversAllCanonicalAndSpecialTransactionTypes() {
        val transfer = TestFixtures.tx(id = 1L, type = TransactionType.TRANSFER)
        assertEquals(SpendingCategoryVisualKey.TRANSFER, resolveCategoryVisualKey(null, transfer))

        val roundoff = TestFixtures.tx(id = 2L, isSettlementRoundoff = true)
        assertEquals(SpendingCategoryVisualKey.ROUNDOFF, resolveCategoryVisualKey(null, roundoff))

        val groceries = CategoryEntity(id = 1L, name = "Groceries")
        assertEquals(SpendingCategoryVisualKey.GROCERIES, resolveCategoryVisualKey(groceries, TestFixtures.tx()))

        val food = CategoryEntity(id = 2L, name = "Food and Dining")
        assertEquals(SpendingCategoryVisualKey.FOOD_DINING, resolveCategoryVisualKey(food, TestFixtures.tx()))

        val salary = CategoryEntity(id = 3L, name = "Salary", isIncomeCategory = true)
        assertEquals(SpendingCategoryVisualKey.SALARY, resolveCategoryVisualKey(salary, TestFixtures.tx(type = TransactionType.INCOME)))
    }
}
