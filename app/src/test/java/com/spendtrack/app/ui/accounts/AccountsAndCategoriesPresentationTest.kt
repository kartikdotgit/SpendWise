package com.spendtrack.app.ui.accounts

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.ui.screens.partitionAccountsForCarousels
import org.junit.Assert.assertEquals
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
}
