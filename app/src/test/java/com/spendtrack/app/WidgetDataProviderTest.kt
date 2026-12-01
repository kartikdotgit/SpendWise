package com.spendtrack.app

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.SizeMode
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.ui.dashboard.TopBudgetsCalculator
import com.spendtrack.app.widget.SpendTrackGeminiActionWidget
import com.spendtrack.app.widget.SpendTrackQuickActionWidget
import com.spendtrack.app.widget.SpendTrackWidget
import com.spendtrack.app.widget.WidgetBudgetItem
import com.spendtrack.app.widget.WidgetDataProvider
import com.spendtrack.app.widget.WidgetSnapshot
import com.spendtrack.app.widget.WidgetTransaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WidgetDataProviderTest {

    @Test
    fun testFormatMoney() {
        assertEquals("₹0", WidgetDataProvider.formatMoney(0L))
        assertEquals("₹500", WidgetDataProvider.formatMoney(50000L))
        assertEquals("₹1,250", WidgetDataProvider.formatMoney(125000L))
        assertEquals("₹10,000", WidgetDataProvider.formatMoney(1000000L))
        assertEquals("₹1,00,000", WidgetDataProvider.formatMoney(100000_00L))
        assertEquals("₹1,00,000", TopBudgetsCalculator.formatCompactMoney(100000_00L))
        assertEquals("₹••••", WidgetDataProvider.formatMoney(1000000L, isLocked = true))
    }

    @Test
    fun testFormatCompactMoney() {
        assertEquals("₹450", WidgetDataProvider.formatCompactMoney(45000L))
        assertEquals("₹15.5K", WidgetDataProvider.formatCompactMoney(1550000L))
        assertEquals("₹1.5L", WidgetDataProvider.formatCompactMoney(15000000L))
        assertEquals("₹2.5Cr", WidgetDataProvider.formatCompactMoney(2500000000L))
        assertEquals("₹••••", WidgetDataProvider.formatCompactMoney(2500000000L, isLocked = true))
        assertEquals("−₹450", WidgetDataProvider.formatCompactMoney(-45000L))
        assertEquals("−₹15.5K", WidgetDataProvider.formatCompactMoney(-1550000L))
        assertEquals("−₹1.5L", WidgetDataProvider.formatCompactMoney(-15000000L))
        assertEquals("−₹2.5Cr", WidgetDataProvider.formatCompactMoney(-2500000000L))
    }

    @Test
    fun testWidgetSnapshotDefaults() {
        val snapshot = WidgetSnapshot(
            todaySpentPaise = 45000L,
            monthSpentPaise = 1500000L,
            netWorthPaise = 50000000L,
            topBudgetName = "Groceries",
            topBudgetPercentFormatted = "45%",
            topBudgetProgress = 0.45f
        )
        assertEquals(45000L, snapshot.todaySpentPaise)
        assertEquals(1500000L, snapshot.monthSpentPaise)
        assertEquals(50000000L, snapshot.netWorthPaise)
        assertEquals("Groceries", snapshot.topBudgetName)
        assertEquals("45%", snapshot.topBudgetPercentFormatted)
        assertEquals(0.45f, snapshot.topBudgetProgress, 0.001f)
    }

    @Test
    fun testWidgetBreakpoints() {
        val widget = SpendTrackWidget()
        assertTrue(widget.sizeMode is SizeMode.Responsive)
        val responsive = widget.sizeMode as SizeMode.Responsive
        val sizes = responsive.sizes
        assertTrue(sizes.contains(DpSize(100.dp, 100.dp)))
        assertTrue(sizes.contains(DpSize(220.dp, 100.dp)))
        assertTrue(sizes.contains(DpSize(220.dp, 220.dp)))
        assertTrue(sizes.contains(DpSize(240.dp, 300.dp)))
    }

    @Test
    fun testWidgetTopBudgetsSupportsAtLeastThreeBudgetsAndOverBudgetState() {
        val monthKey = "2026-11"
        val epoch = LocalDate.of(2026, 11, 10).toEpochDay()
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Dining"),
            CategoryEntity(id = 2L, name = "Groceries"),
            CategoryEntity(id = 3L, name = "Travel"),
            CategoryEntity(id = 4L, name = "Utilities")
        )
        val budgets = listOf(
            BudgetEntity(id = 1L, categoryId = 1L, monthKey = monthKey, limitPaise = 4000_00L),
            BudgetEntity(id = 2L, categoryId = 2L, monthKey = monthKey, limitPaise = 10000_00L),
            BudgetEntity(id = 3L, categoryId = 3L, monthKey = monthKey, limitPaise = 5000_00L),
            BudgetEntity(id = 4L, categoryId = 4L, monthKey = monthKey, limitPaise = 2000_00L)
        )
        val transactions = listOf(
            TransactionEntity(id = 1L, description = "Lunch", accountId = 1L, categoryId = 1L, amountPaise = 4800_00L, type = TransactionType.EXPENSE, dateEpochDay = epoch),
            TransactionEntity(id = 2L, description = "Mart", accountId = 1L, categoryId = 2L, amountPaise = 8000_00L, type = TransactionType.EXPENSE, dateEpochDay = epoch),
            TransactionEntity(id = 3L, description = "Cab", accountId = 1L, categoryId = 3L, amountPaise = 2500_00L, type = TransactionType.EXPENSE, dateEpochDay = epoch),
            TransactionEntity(id = 4L, description = "Power", accountId = 1L, categoryId = 4L, amountPaise = 500_00L, type = TransactionType.EXPENSE, dateEpochDay = epoch)
        )

        val topForWidgets = TopBudgetsCalculator.calculateTopBudgetCategories(
            budgets = budgets,
            categories = categories,
            transactions = transactions,
            monthKey = monthKey,
            limit = 4
        )
        assertEquals(4, topForWidgets.size)
        assertTrue(topForWidgets.size >= 3)

        val widgetItems = topForWidgets.map {
            WidgetBudgetItem(
                categoryName = it.categoryName,
                spentPaise = it.spentPaise,
                budgetPaise = it.budgetPaise,
                progress = it.visualProgress,
                percentFormatted = it.utilizationPercentageFormatted,
                isOverBudget = it.spentPaise > it.budgetPaise
            )
        }
        assertEquals("Dining", widgetItems[0].categoryName)
        assertTrue(widgetItems[0].isOverBudget)
        assertEquals("120%", widgetItems[0].percentFormatted)
        assertEquals("Groceries", widgetItems[1].categoryName)
        assertFalse(widgetItems[1].isOverBudget)
        assertEquals("Travel", widgetItems[2].categoryName)
    }

    @Test
    fun testQuickActionWidgetSizeMode() {
        val widget = SpendTrackQuickActionWidget()
        assertTrue(widget.sizeMode is SizeMode.Exact)
    }

    @Test
    fun testGeminiActionWidgetBreakpoints() {
        val widget = SpendTrackGeminiActionWidget()
        assertTrue(widget.sizeMode is SizeMode.Responsive)
        val responsive = widget.sizeMode as SizeMode.Responsive
        val sizes = responsive.sizes
        assertTrue(sizes.contains(SpendTrackGeminiActionWidget.COMPACT))
        assertTrue(sizes.contains(SpendTrackGeminiActionWidget.STANDARD))
        assertTrue(sizes.contains(SpendTrackGeminiActionWidget.EXPANDED))
    }

    @Test
    fun testWidgetTransactionModel() {
        val tx = WidgetTransaction(
            id = 1L,
            description = "Coffee",
            categoryName = "Food",
            amountPaise = 15000L,
            isExpense = true,
            dateText = "Today"
        )
        assertEquals(1L, tx.id)
        assertEquals("Coffee", tx.description)
        assertEquals("Food", tx.categoryName)
        assertEquals(15000L, tx.amountPaise)
        assertTrue(tx.isExpense)
        assertEquals("Today", tx.dateText)
    }
}
