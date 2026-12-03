package com.spendtrack.app.importer

import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.parser.IciciSavingsParser
import com.spendtrack.app.importer.parser.IciciCreditCardParser
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IciciParserTest {
    private fun readResource(name: String): String {
        val url = javaClass.classLoader?.getResource(name)
        return File(url!!.toURI()).readText()
    }

    @Test
    fun testIciciSavingsParsing() {
        val text = readResource("OpTransactionHistory26-09-2026.pdf-23-05-47.pdf.txt")
        val parser = IciciSavingsParser()
        val txs = parser.parse(text, "ICICI.pdf")

        org.junit.Assert.assertEquals(5, txs.size)

        // Tx 0: 05.09.2026 Salary Aug 26 -> ₹24,666.00 Credit, Income
        val tx0 = txs[0]
        org.junit.Assert.assertEquals(2466600L, tx0.amountPaise)
        org.junit.Assert.assertEquals(Direction.CREDIT, tx0.direction)
        org.junit.Assert.assertEquals(com.spendtrack.app.importer.model.ImporterTransactionType.INCOME, tx0.transactionType)
        org.junit.Assert.assertEquals("045758890601", tx0.referenceNumber)
        org.junit.Assert.assertEquals(2466600L, tx0.balanceAfterPaise)
        assertTrue(tx0.rawNarration.contains("Salary Aug 26"))

        // Tx 1: 05.09.2026 Self Trans / SLICE -> ₹24,666.00 Debit, Transfer
        val tx1 = txs[1]
        org.junit.Assert.assertEquals(2466600L, tx1.amountPaise)
        org.junit.Assert.assertEquals(Direction.DEBIT, tx1.direction)
        org.junit.Assert.assertEquals(com.spendtrack.app.importer.model.ImporterTransactionType.TRANSFER, tx1.transactionType)
        org.junit.Assert.assertEquals("624833104171", tx1.referenceNumber)
        org.junit.Assert.assertEquals(0L, tx1.balanceAfterPaise)
        assertTrue(tx1.rawNarration.contains("Self Trans/SLICE"))

        // Tx 2: 14.09.2026 -> ₹15.00 Credit
        val tx2 = txs[2]
        org.junit.Assert.assertEquals(1500L, tx2.amountPaise)
        org.junit.Assert.assertEquals(Direction.CREDIT, tx2.direction)
        org.junit.Assert.assertEquals("144048724525", tx2.referenceNumber)
        org.junit.Assert.assertEquals(1500L, tx2.balanceAfterPaise)

        // Tx 3: 14.09.2026 -> ₹50.00 Credit
        val tx3 = txs[3]
        org.junit.Assert.assertEquals(5000L, tx3.amountPaise)
        org.junit.Assert.assertEquals(Direction.CREDIT, tx3.direction)
        org.junit.Assert.assertEquals("144127656358", tx3.referenceNumber)
        org.junit.Assert.assertEquals(6500L, tx3.balanceAfterPaise)

        // Tx 4: 14.09.2026 Self Trans / SLICE -> ₹65.00 Debit, Transfer
        val tx4 = txs[4]
        org.junit.Assert.assertEquals(6500L, tx4.amountPaise)
        org.junit.Assert.assertEquals(Direction.DEBIT, tx4.direction)
        org.junit.Assert.assertEquals(com.spendtrack.app.importer.model.ImporterTransactionType.TRANSFER, tx4.transactionType)
        org.junit.Assert.assertEquals("144518212298", tx4.referenceNumber)
        org.junit.Assert.assertEquals(0L, tx4.balanceAfterPaise)
        assertTrue(tx4.rawNarration.contains("Self Trans/SLICE"))
    }

    @Test
    fun testCoralCcParsing() {
        val text = readResource("Coral CC Statement.pdf.txt")
        val parser = IciciCreditCardParser()
        val txs = parser.parse(text, "Coral.pdf")

        assertTrue(txs.isNotEmpty())
        assertTrue(txs.all { it.amountPaise > 0 })
    }

    @Test
    fun testAmazonPayCcParsing() {
        val text = readResource("Amazon Pay CC Statement.pdf.txt")
        val parser = IciciCreditCardParser()
        val txs = parser.parse(text, "AmazonPay.pdf")

        assertTrue(txs.isNotEmpty())
        assertTrue(txs.all { it.amountPaise > 0 })
    }

    @Test
    fun testIciciSavingsStopsAtPositionalAndSkipsMalformedDates() {
        val rawText = """
            Statement of Transactions in Saving Account
            1   99.99.2026   BAD/DATE/ROW   100.00   200.00
            2   05.09.2026   UPI/MERCHANT   100.00   900.00
            ===POSITIONAL===
            3   06.09.2026   SHOULD BE IGNORED   50.00   850.00
        """.trimIndent()

        val txs = IciciSavingsParser().parse(rawText, "ICICI.pdf")
        org.junit.Assert.assertEquals(1, txs.size)
        org.junit.Assert.assertEquals(100_00L, txs[0].amountPaise)
        assertTrue(txs[0].rawNarration.contains("UPI/MERCHANT"))
    }

    @Test
    fun testIciciSavingsHandlesMalformedRowsAndUnchangedBalanceSafely() {
        val rawText = """
            Statement of Transactions in Saving Account
            1   05.09.2026   SALARY AUG 26             1000.00   1000.00
            2   06.09.2026   MALFORMED ROW WITHOUT NUMBERS
            3   07.09.2026   ZERO AMOUNT ROW             0.00    1000.00
            4   08.09.2026   ONLY ONE NUMBER           250.00
            5   09.09.2026   UNCHANGED BAL CR           50.00    1000.00
            6   10.09.2026   UNCHANGED BAL DEBIT        25.00    1000.00
            7   11.09.2026   MISMATCHED CREDIT         100.00    1250.00
            8   12.09.2026   MISMATCHED DEBIT          100.00    1100.00
        """.trimIndent()

        val txs = IciciSavingsParser().parse(rawText, "ICICI_MALFORMED.pdf")
        org.junit.Assert.assertEquals(5, txs.size)

        org.junit.Assert.assertEquals(Direction.CREDIT, txs[0].direction)
        org.junit.Assert.assertEquals(Direction.CREDIT, txs[1].direction)
        org.junit.Assert.assertEquals(Direction.DEBIT, txs[2].direction)
        org.junit.Assert.assertEquals(Direction.CREDIT, txs[3].direction)
        org.junit.Assert.assertEquals(Direction.DEBIT, txs[4].direction)
    }

    @Test
    fun testIciciCreditCardSkipsInvalidDatesAndHandlesMultiSpaceColumns() {
        val rawText = """
            STATEMENT OVERVIEW
            31/02/2026   11111111111   IMPOSSIBLE FEBRARY DATE   10   500.00
            00/00/0000   22222222222   ZERO PLACEHOLDER DATE     5    250.00
            15/05/2026   13416647898   UPI-120033722580-SWIGGY   IN   3   166.00
            24/04/2026   13292419188   BBPS   Payment   received   0   25.00 CR
        """.trimIndent()

        val txs = IciciCreditCardParser().parse(rawText, "ICICI_CC.pdf")
        org.junit.Assert.assertEquals(2, txs.size)

        val spend = txs[0]
        org.junit.Assert.assertEquals("13416647898", spend.referenceNumber)
        org.junit.Assert.assertEquals("UPI-120033722580-SWIGGY IN", spend.rawNarration)
        org.junit.Assert.assertEquals(166_00L, spend.amountPaise)
        org.junit.Assert.assertEquals(Direction.DEBIT, spend.direction)
        org.junit.Assert.assertEquals(com.spendtrack.app.importer.model.ImporterTransactionType.EXPENSE, spend.transactionType)

        val repayment = txs[1]
        org.junit.Assert.assertEquals("13292419188", repayment.referenceNumber)
        org.junit.Assert.assertEquals("BBPS Payment received", repayment.rawNarration)
        org.junit.Assert.assertEquals(25_00L, repayment.amountPaise)
        org.junit.Assert.assertEquals(Direction.CREDIT, repayment.direction)
        org.junit.Assert.assertEquals(com.spendtrack.app.importer.model.ImporterTransactionType.CARD_PAYMENT, repayment.transactionType)
    }
}
