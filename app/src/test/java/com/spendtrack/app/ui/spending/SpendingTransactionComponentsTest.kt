package com.spendtrack.app.ui.spending

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.SplitDetails
import com.spendtrack.app.data.local.SplitMethod
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.SettlementLedgerManager
import com.spendtrack.app.testutil.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test
    fun sharedTransactionBadge_resolvesParticipantsGracefullyWithoutInventingNames() {
        val singleTx = TestFixtures.tx(
            id = 10L,
            isShared = true,
            mySharePaise = 400_00L,
            sharedWith = "Person A",
        )
        assertEquals(listOf("Person A"), resolveSharedTransactionParticipants(singleTx))
        assertEquals("Shared Transaction with Person A", formatSharedTransactionBadgeLabel(singleTx))

        val multiTx = TestFixtures.tx(
            id = 11L,
            isShared = true,
            mySharePaise = 300_00L,
            sharedWith = " Person A , You , person a , Person B , Me , ",
        )
        assertEquals(listOf("Person A", "Person B"), resolveSharedTransactionParticipants(multiTx))
        assertEquals("Shared Transaction with Person A, Person B", formatSharedTransactionBadgeLabel(multiTx))

        val splitOnlyTx = TestFixtures.tx(
            id = 12L,
            isShared = true,
            sharedWith = "",
            splitDetails = SharedExpenseHelper.serialize(
                SplitDetails(
                    payer = "You",
                    splitMethod = SplitMethod.EQUAL,
                    participants = listOf("You", "Ananya", "Rohan"),
                    shares = mapOf("You" to 300_00L, "Ananya" to 300_00L, "Rohan" to 300_00L),
                ),
            ),
        )
        assertEquals(listOf("Ananya", "Rohan"), resolveSharedTransactionParticipants(splitOnlyTx))
        assertEquals("Shared Transaction with Ananya, Rohan", formatSharedTransactionBadgeLabel(splitOnlyTx))

        val owedFallbackTx = TestFixtures.tx(id = 13L, isShared = true, sharedWith = "", splitDetails = "")
        val owedRows = listOf(
            OwedEntity(id = 1L, personName = "Vikram", amountPaise = 200_00L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 13L),
            OwedEntity(id = 2L, personName = "Deleted Person", amountPaise = 100_00L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 13L, deletedAt = 12345L),
            OwedEntity(id = 3L, personName = "Other Tx", amountPaise = 100_00L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 99L),
        )
        assertEquals(listOf("Vikram"), resolveSharedTransactionParticipants(owedFallbackTx, owedRows))
        assertEquals("Shared Transaction with Vikram", formatSharedTransactionBadgeLabel(owedFallbackTx, owedRows))

        val missingMetaTx = TestFixtures.tx(id = 14L, isShared = true, sharedWith = "", splitDetails = "")
        assertEquals(emptyList<String>(), resolveSharedTransactionParticipants(missingMetaTx))
        assertEquals("Shared Transaction", formatSharedTransactionBadgeLabel(missingMetaTx))

        val longNamesTx = TestFixtures.tx(
            id = 15L,
            isShared = true,
            sharedWith = "Alexandria Montgomery-Fitzgerald, Bartholomew Kensington",
        )
        assertEquals(
            "Shared Transaction with Alexandria Montgomery-Fitzgerald, Bartholomew Kensington",
            formatSharedTransactionBadgeLabel(longNamesTx),
        )
    }

    @Test
    fun periodOptionAmountFormatter_respectsPrivacyMaskingAndScopes() {
        assertEquals("₹••••", formatPeriodOptionAmount(12_500_00L, SpendingKindMode.EXPENSE, amountsHidden = true))
        assertEquals("₹••••", formatPeriodOptionAmount(-4_500_00L, SpendingKindMode.ALL, amountsHidden = true))
        assertEquals("₹12,500.00", formatPeriodOptionAmount(12_500_00L, SpendingKindMode.EXPENSE, amountsHidden = false))
        assertEquals("−₹4,500.00", formatPeriodOptionAmount(-4_500_00L, SpendingKindMode.ALL, amountsHidden = false))
        assertEquals("+₹4,500.00", formatPeriodOptionAmount(4_500_00L, SpendingKindMode.ALL, amountsHidden = false))
    }

    @Test
    fun categoryOnlyIconResolution_mapsStandardAndCustomCategoriesWithoutConflictingWithTxResolution() {
        val roundOffCat = CategoryEntity(id = 10L, name = "Net Settlement Round-off", isSystemCategory = true)
        assertEquals(SpendingCategoryVisualKey.ROUNDOFF, resolveCategoryVisualKey(roundOffCat))

        val refundCat = CategoryEntity(id = 11L, name = "Refund", isIncomeCategory = true)
        assertEquals(SpendingCategoryVisualKey.REFUND_RETURN, resolveCategoryVisualKey(refundCat))

        val dividendCat = CategoryEntity(id = 12L, name = "Dividend", isIncomeCategory = true)
        assertEquals(SpendingCategoryVisualKey.INTEREST_SAVINGS, resolveCategoryVisualKey(dividendCat))

        val cashbackCat = CategoryEntity(id = 13L, name = "Cashback", isIncomeCategory = true)
        assertEquals(SpendingCategoryVisualKey.CASHBACK_GIFT, resolveCategoryVisualKey(cashbackCat))

        val customIncome = CategoryEntity(id = 14L, name = "Side Gig", isIncomeCategory = true)
        assertEquals(SpendingCategoryVisualKey.INCOME_GENERIC, resolveCategoryVisualKey(customIncome))

        val customExpense = CategoryEntity(id = 15L, name = "Subscriptions", isIncomeCategory = false)
        assertEquals(SpendingCategoryVisualKey.EXPENSE_GENERIC, resolveCategoryVisualKey(customExpense))
    }

    @Test
    fun amountRangeChipLabelAndSpendingSearch_maskBoundsAndBlockNumericProbingWhenHidden() {
        val custom = TransactionAmountRange(minimumPaise = 1_234L, maximumPaise = 5_678L)
        assertEquals("₹•••• – ₹••••", formatAmountRangeChipLabel(custom, amountsHidden = true))
        assertEquals("₹12.34 – ₹56.78", formatAmountRangeChipLabel(custom, amountsHidden = false))
        assertEquals("From ₹••••", formatAmountRangeChipLabel(TransactionAmountRange(minimumPaise = 1_234L), amountsHidden = true))
        assertEquals("Up to ₹••••", formatAmountRangeChipLabel(TransactionAmountRange(maximumPaise = 5_678L), amountsHidden = true))
        assertEquals("₹•••• – ₹••••", formatAmountRangeChipLabel(TransactionAmountRange(100_00L, 500_00L), amountsHidden = true))

        val roundOff = TestFixtures.tx(
            id = 50L,
            type = TransactionType.EXPENSE,
            amountPaise = 300L,
            dateEpochDay = today.toEpochDay(),
            description = SettlementLedgerManager.buildRoundOffNoteWithPayment(4_000L, 3_700L, "Ava", 300L),
            isSettlementRoundoff = true,
            affectsWalletBalance = false,
            originalPendingPaise = 4_000L,
            actualSettledPaise = 3_700L,
        )
        val hiddenRangePresentation = deriveSpendingPresentation(
            filterState = SpendingFilterState(
                period = SpendingPeriodFilter.AllDates,
                amountRange = custom,
            ),
            transactions = listOf(roundOff),
            categories = emptyList(),
            accounts = emptyList(),
            today = today,
            amountsHidden = true,
        )
        val amountChip = hiddenRangePresentation.activeChips.filterIsInstance<SpendingActiveChip.AmountChip>().single()
        assertEquals("₹•••• – ₹••••", amountChip.label)
        assertEquals("₹•••• – ₹••••", amountChip.displayLabel(amountsHidden = true))
        assertEquals("₹12.34 – ₹56.78", amountChip.displayLabel(amountsHidden = false))

        // While Hide Amounts is active, searching by text ("round-off"/"Ava") works,
        // while numeric queries ("37", "40", "3") cannot be used to infer hidden amounts.
        val hiddenTextSearch = deriveSpendingPresentation(
            filterState = SpendingFilterState(period = SpendingPeriodFilter.AllDates, query = "round-off"),
            transactions = listOf(roundOff),
            categories = emptyList(),
            accounts = emptyList(),
            today = today,
            amountsHidden = true,
        )
        assertEquals(listOf(50L), hiddenTextSearch.finalTransactions.map { it.id })

        listOf("37", "40", "3").forEach { probe ->
            val hiddenNumericSearch = deriveSpendingPresentation(
                filterState = SpendingFilterState(period = SpendingPeriodFilter.AllDates, query = probe),
                transactions = listOf(roundOff),
                categories = emptyList(),
                accounts = emptyList(),
                today = today,
                amountsHidden = true,
            )
            assertTrue("Query '$probe' must not disclose hidden transaction amount", hiddenNumericSearch.finalTransactions.isEmpty())

            val visibleNumericSearch = deriveSpendingPresentation(
                filterState = SpendingFilterState(period = SpendingPeriodFilter.AllDates, query = probe),
                transactions = listOf(roundOff),
                categories = emptyList(),
                accounts = emptyList(),
                today = today,
                amountsHidden = false,
            )
            assertEquals(listOf(50L), visibleNumericSearch.finalTransactions.map { it.id })
        }
    }

    @Test
    fun f01_hiddenPeriodOptionsAndCurrencyQueries_doNotDiscloseHiddenAmounts() {
        val today = LocalDate.of(2026, 12, 18)
        val lunch = TestFixtures.tx(
            id = 1L,
            description = "Lunch",
            amountPaise = 876_543L,
            dateEpochDay = today.toEpochDay(),
        )
        val roundOff = TestFixtures.tx(
            id = 2L,
            description = SettlementLedgerManager.buildRoundOffNoteWithPayment(4000, 3700, "Ava", 300),
            amountPaise = 300L,
            dateEpochDay = today.toEpochDay(),
            isSettlementRoundoff = true,
            originalPendingPaise = 4000L,
            actualSettledPaise = 3700L,
            settlementGroupId = "g-1",
        )
        val rows = listOf(lunch, roundOff)

        listOf("8765.43", "8765", "₹40", "40", "37").forEach { probe ->
            val state = SpendingFilterState(period = SpendingPeriodFilter.AllDates, query = probe)
            val hiddenPres = deriveSpendingPresentation(state, rows, emptyList(), emptyList(), today = today, amountsHidden = true)
            val hiddenOpts = buildSpendingPeriodOptions(state, rows, emptyList(), emptyList(), today = today, amountsHidden = true)
            assertEquals("Hidden summaryCount leaked for '$probe'", 0, hiddenPres.summaryCount)
            assertTrue("Hidden periodOptions leaked for '$probe': ${hiddenOpts.map { it.transactionCount }}", hiddenOpts.all { it.transactionCount == 0 })
        }

        // Legitimate non-financial searches still match in both summary and period options while hidden.
        val lunchState = SpendingFilterState(period = SpendingPeriodFilter.AllDates, query = "Lunch")
        val hiddenLunch = deriveSpendingPresentation(lunchState, rows, emptyList(), emptyList(), today = today, amountsHidden = true)
        val hiddenLunchOpts = buildSpendingPeriodOptions(lunchState, rows, emptyList(), emptyList(), today = today, amountsHidden = true)
        assertEquals(1, hiddenLunch.summaryCount)
        assertEquals(1, hiddenLunchOpts.maxOf { it.transactionCount })

        // Visible mode retains numeric search parity between summary and period counts.
        val visibleNumeric = SpendingFilterState(period = SpendingPeriodFilter.AllDates, query = "8765.43")
        val visPres = deriveSpendingPresentation(visibleNumeric, rows, emptyList(), emptyList(), today = today, amountsHidden = false)
        val visOpts = buildSpendingPeriodOptions(visibleNumeric, rows, emptyList(), emptyList(), today = today, amountsHidden = false)
        assertEquals(1, visPres.summaryCount)
        assertEquals(1, visOpts.maxOf { it.transactionCount })
    }
}
