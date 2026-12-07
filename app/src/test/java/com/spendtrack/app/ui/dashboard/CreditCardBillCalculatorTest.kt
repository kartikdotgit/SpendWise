package com.spendtrack.app.ui.dashboard

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class CreditCardBillCalculatorTest {

    @Test
    fun testPendingBillReturnsStatementAmountExcludingPostStatementCharges() {
        val card = AccountEntity(
            id = 1L,
            name = "Slice Credit Card",
            isCreditCard = true,
            balancePaise = 697680L, // Total balance ₹6,976.80
            statementCycleDay = 15,
            dueDay = 5
        )

        val today = LocalDate.of(2026, 11, 21) // Nov 21, cycle day is 15th (statement was Nov 15)

        val txns = listOf(
            // Pre-statement spend (Nov 10)
            TransactionEntity(
                id = 101L,
                dateEpochDay = LocalDate.of(2026, 11, 10).toEpochDay(),
                description = "Grocery Store",
                amountPaise = 610080L,
                categoryId = 1L,
                accountId = card.id,
                type = TransactionType.EXPENSE
            ),
            // Post-statement spend (Nov 18, after Nov 15 statement date)
            TransactionEntity(
                id = 102L,
                dateEpochDay = LocalDate.of(2026, 11, 18).toEpochDay(),
                description = "Coffee Shop",
                amountPaise = 87600L, // ₹876.00 unbilled
                categoryId = 1L,
                accountId = card.id,
                type = TransactionType.EXPENSE
            )
        )

        val bill = CreditCardBillCalculator.calculatePendingBill(card, txns, today)
        assertNotNull("Pending bill must be generated for card with unpaid statement balance", bill)
        assertEquals("Statement amount must only be ₹6,100.80 (excluding post-statement ₹876.00)", 610080L, bill!!.statementAmountPaise)
        assertEquals(LocalDate.of(2026, 10, 15), bill.prevStatementDate)
        assertEquals(LocalDate.of(2026, 11, 15), bill.currStatementDate)
    }

    @Test
    fun testPendingBillReturnsNullWhenCardBalanceIsZero() {
        val card = AccountEntity(
            id = 2L,
            name = "Zero Balance Card",
            isCreditCard = true,
            balancePaise = 0L,
            statementCycleDay = 15
        )

        val bill = CreditCardBillCalculator.calculatePendingBill(card, emptyList())
        assertNull("Pending bill must be null when card balance is zero", bill)
    }

    @Test
    fun testPendingBillReturnsNullForNonCreditCard() {
        val account = AccountEntity(
            id = 3L,
            name = "HDFC Bank",
            isCreditCard = false,
            balancePaise = 5000000L
        )

        val bill = CreditCardBillCalculator.calculatePendingBill(account, emptyList())
        assertNull("Pending bill must be null for non-credit-card accounts", bill)
    }

    @Test
    fun testPendingBillFactorsInPostStatementRefunds() {
        val card = AccountEntity(
            id = 4L,
            name = "ICICI Card",
            isCreditCard = true,
            balancePaise = 500000L, // ₹5,000.00
            statementCycleDay = 10
        )

        val today = LocalDate.of(2026, 11, 21)

        val txns = listOf(
            // Post-statement charge: ₹1,500.00
            TransactionEntity(
                id = 201L,
                dateEpochDay = LocalDate.of(2026, 11, 12).toEpochDay(),
                description = "Clothes",
                amountPaise = 150000L,
                categoryId = 1L,
                accountId = card.id,
                type = TransactionType.EXPENSE
            ),
            // Post-statement refund: ₹500.00
            TransactionEntity(
                id = 202L,
                dateEpochDay = LocalDate.of(2026, 11, 14).toEpochDay(),
                description = "Return",
                amountPaise = 50000L,
                categoryId = 1L,
                accountId = card.id,
                type = TransactionType.INCOME
            )
        )
        // Net post-statement = 1500 - 500 = 1000
        // Unpaid statement = 5000 - 1000 = 4000
        val bill = CreditCardBillCalculator.calculatePendingBill(card, txns, today)
        assertNotNull(bill)
        assertEquals(400000L, bill!!.statementAmountPaise)
    }

    @Test
    fun testPendingBillClampsCycleDay31InShortMonths() {
        val card = AccountEntity(
            id = 5L,
            name = "Cycle 31 Card",
            isCreditCard = true,
            balancePaise = 250000L,
            statementCycleDay = 31
        )

        val feb28 = LocalDate.of(2026, 2, 28)
        val febBill = CreditCardBillCalculator.calculatePendingBill(card, emptyList(), feb28)
        assertNotNull(febBill)
        assertEquals(LocalDate.of(2026, 2, 28), febBill!!.currStatementDate)
        assertEquals(LocalDate.of(2026, 1, 31), febBill.prevStatementDate)

        val mar15 = LocalDate.of(2026, 3, 15)
        val marBill = CreditCardBillCalculator.calculatePendingBill(card, emptyList(), mar15)
        assertNotNull(marBill)
        assertEquals(LocalDate.of(2026, 2, 28), marBill!!.currStatementDate)
        assertEquals(LocalDate.of(2026, 1, 31), marBill.prevStatementDate)
    }

    @Test
    fun testCardPaymentScreenHasNavPaddingAndStatementDefault() {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/ui/screens/CardPaymentScreen.kt"),
            File("app/src/main/java/com/spendtrack/app/ui/screens/CardPaymentScreen.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("CardPaymentScreen.kt must exist", file)
        val content = file!!.readText()

        // 1. Navigation bars padding & IME padding present in CardPaymentScreen
        assertTrue("CardPaymentScreen must include navigationBarsPadding()", content.contains(".navigationBarsPadding()"))
        assertTrue("CardPaymentScreen must include imePadding()", content.contains(".imePadding()"))

        // 2. Default payment mode must be STATEMENT
        assertTrue("Payment mode must default to STATEMENT", content.contains("mutableStateOf(CardPaymentMode.STATEMENT)"))

        // 3. Statement amount text must be shown
        assertTrue("Must display Statement Bill Amount", content.contains("\"Statement Bill Amount\""))

        // 4. Button shows exact payment amount
        assertTrue("Pay button must display payment amount", content.contains("\"Pay \${money(amountPaise)}\""))
    }

    @Test
    fun pendingBill_accountsForOutgoingCardTransferAndSettlementFlagAlignment() {
        val card = AccountEntity(
            id = 7L,
            name = "HDFC Card",
            isCreditCard = true,
            balancePaise = 400_000L, // ₹4,000 total debt
            statementCycleDay = 10,
        )
        val today = LocalDate.of(2026, 11, 20)
        val txns = listOf(
            // Outgoing transfer from credit card after statement date (₹1,000 unbilled)
            TransactionEntity(
                id = 10L,
                dateEpochDay = LocalDate.of(2026, 11, 12).toEpochDay(),
                description = "Wallet Top-up",
                amountPaise = 100_000L,
                categoryId = 0L,
                accountId = card.id,
                destinationAccountId = 2L,
                type = TransactionType.TRANSFER,
            ),
            // Settled shared recovery / keepInAccountBalance expense after statement date (₹500 unbilled)
            TransactionEntity(
                id = 11L,
                dateEpochDay = LocalDate.of(2026, 11, 13).toEpochDay(),
                description = "Split dinner (kept in balance)",
                amountPaise = 50_000L,
                categoryId = 1L,
                accountId = card.id,
                type = TransactionType.EXPENSE,
                isExcludedFromCalculations = true,
                keepInAccountBalance = true,
            ),
            // Truly excluded non-balance-affecting entry (must NOT reduce billed statement)
            TransactionEntity(
                id = 12L,
                dateEpochDay = LocalDate.of(2026, 11, 14).toEpochDay(),
                description = "Excluded memorandum",
                amountPaise = 80_000L,
                categoryId = 1L,
                accountId = card.id,
                type = TransactionType.EXPENSE,
                isExcludedFromCalculations = true,
                keepInAccountBalance = false,
            ),
        )

        val bill = CreditCardBillCalculator.calculatePendingBill(card, txns, today)
        assertNotNull(bill)
        // 400_000 - (100_000 transfer + 50_000 keepInBalance) = 250_000
        assertEquals(250_000L, bill!!.statementAmountPaise)
    }
}
