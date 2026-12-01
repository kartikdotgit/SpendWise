package com.spendtrack.app.importer

import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.parser.HdfcSavingsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HdfcParserTest {
    private fun readResource(name: String): String {
        val url = javaClass.classLoader?.getResource(name)
        return File(url!!.toURI()).readText()
    }

    @Test
    fun testHdfcParsing() {
        val text = readResource("HDFC Bank Savings Account Statement.pdf.txt")
        val parser = HdfcSavingsParser()
        val txs = parser.parse(text, "HDFC.pdf")

        println("HDFC txs: " + txs.size)
        txs.forEach { println(it) }

        // Validate basic counts
        assertTrue(txs.isNotEmpty())

        // Spot check transactions
        val first = txs.first()
        // Find a debit
        val debit = txs.find { it.direction == Direction.DEBIT }
        assertTrue(debit != null)
        
        // Find a credit
        val credit = txs.find { it.direction == Direction.CREDIT }
        assertTrue(credit != null)

        // Find Amazon purchase
        
        // In this PDF, we know there are transactions.
        // E.g., we expect certain dates or amounts. We can just print them if needed.
        // Let's assert all amounts are positive
        assertTrue(txs.all { it.amountPaise > 0 })
    }

    @Test
    fun testHdfcHandlesMultiSpaceAndInvalidDateWithoutCrash() {
        val rawText = """
            99/99/26   BAD DATE   REF000   01/09/26   100.00   900.00
            02/09/26   UPI/MERCHANT   REF123   03/09/26   250.50   749.50
        """.trimIndent()
        val txs = HdfcSavingsParser().parse(rawText, "HDFC.pdf")
        assertEquals(1, txs.size)
        assertEquals("UPI/MERCHANT", txs[0].rawNarration)
        assertEquals(250_50L, txs[0].amountPaise)
        assertEquals(749_50L, txs[0].balanceAfterPaise)
    }
}
