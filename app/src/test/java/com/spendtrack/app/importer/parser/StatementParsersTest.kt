package com.spendtrack.app.importer.parser

import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.reconciliation.Reconciler
import com.spendtrack.app.testutil.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StatementParsersTest {

    @Test
    fun hdfcSavingsParser_parsesMultiPageStatementWithAccurateBalances() {
        val raw = TestFixtures.loadResource("hdfc_savings_synthetic.pdf.txt")
        val parsed = HdfcSavingsParser().parse(raw, "hdfc_savings_synthetic.pdf")

        assertEquals(8, parsed.size)
        assertTrue(Reconciler.reconcile(parsed).isSuccessful)
        val first = parsed[0]
        assertEquals(LocalDate.of(2026, 9, 2).toEpochDay(), first.dateEpochDay)
        assertEquals(483_88L, first.amountPaise)
        assertEquals(Direction.CREDIT, first.direction)
        assertEquals(5_983_88L, first.balanceAfterPaise)

        val swiggy = parsed[3]
        assertEquals(Direction.DEBIT, swiggy.direction)
        assertEquals(350_50L, swiggy.amountPaise)
        assertEquals(4_149_50L, swiggy.balanceAfterPaise)

        val last = parsed.last()
        assertEquals(LocalDate.of(2026, 9, 23).toEpochDay(), last.dateEpochDay)
        assertEquals(600_00L, last.amountPaise)
        assertEquals(Direction.CREDIT, last.direction)
        assertEquals(7_100_00L, last.balanceAfterPaise)
    }

    @Test
    fun iciciSavingsParser_parsesTransactionsAndReconciles() {
        val raw = TestFixtures.loadResource("icici_savings_synthetic.pdf.txt")
        val parsed = IciciSavingsParser().parse(raw, "icici_savings_synthetic.pdf")

        assertEquals(5, parsed.size)
        assertTrue(Reconciler.reconcile(parsed).isSuccessful)
        assertEquals(Direction.CREDIT, parsed[0].direction)
        assertEquals(25_000_00L, parsed[0].amountPaise)
        assertEquals(LocalDate.of(2026, 9, 5).toEpochDay(), parsed[0].dateEpochDay)

        assertEquals(Direction.DEBIT, parsed[2].direction)
        assertEquals(450_00L, parsed[2].amountPaise)
        assertEquals(0L, parsed.last().balanceAfterPaise)
    }

    @Test
    fun iciciCreditCardParser_parsesAmazonPayAndCoralStatementsIncludingCrCredits() {
        val parser = IciciCreditCardParser()

        val amazon = parser.parse(TestFixtures.loadResource("icici_amazon_pay_cc_synthetic.pdf.txt"), "amazon_cc.pdf")
        assertEquals(2, amazon.size)
        assertEquals(270_00L, amazon[0].amountPaise)
        assertEquals(Direction.DEBIT, amazon[0].direction)
        assertEquals(LocalDate.of(2026, 8, 29).toEpochDay(), amazon[0].dateEpochDay)
        assertEquals(1_273_15L, amazon[1].amountPaise)

        val coral = parser.parse(TestFixtures.loadResource("icici_coral_cc_synthetic.pdf.txt"), "coral_cc.pdf")
        assertEquals(2, coral.size)
        val bbpsPayment = coral[0]
        assertEquals(25_00L, bbpsPayment.amountPaise)
        assertEquals(Direction.CREDIT, bbpsPayment.direction)
        assertEquals(ImporterTransactionType.CARD_PAYMENT, bbpsPayment.transactionType)
        val swiggy = coral[1]
        assertEquals(166_00L, swiggy.amountPaise)
        assertEquals(Direction.DEBIT, swiggy.direction)
    }

    @Test
    fun kotakSavingsParser_parsesMixedDatesWithdrawalsDepositsAndInterest() {
        val raw = TestFixtures.loadResource("kotak_savings_synthetic.pdf.txt")
        val parsed = KotakSavingsParser().parse(raw, "kotak_savings_synthetic.pdf")

        assertEquals(10, parsed.size)
        assertTrue(Reconciler.reconcile(parsed).isSuccessful)
        assertEquals(5_000_00L, parsed[0].amountPaise)
        assertEquals(Direction.CREDIT, parsed[0].direction)
        assertEquals(2_500_00L, parsed[1].amountPaise)
        assertEquals(Direction.DEBIT, parsed[1].direction)
        // Row 5 "KOTAK811/DEPOSIT" 811.00 is a deposit (not withdrawn despite "811" matching amount check)
        assertEquals(811_00L, parsed[4].amountPaise)
        assertEquals(Direction.CREDIT, parsed[4].direction)
        assertEquals(LocalDate.of(2026, 9, 8).toEpochDay(), parsed[7].dateEpochDay)
        assertEquals(125_75L, parsed[7].amountPaise)
        assertEquals(Direction.CREDIT, parsed[7].direction)
        // Row 10 multi-line UPI Swiggy
        assertEquals(350_00L, parsed[9].amountPaise)
        assertEquals(Direction.DEBIT, parsed[9].direction)
        assertEquals(53_337_25L, parsed[9].balanceAfterPaise)
    }

    @Test
    fun sbiSavingsParser_parsesTransferDebitsCreditsAndInterest() {
        val raw = TestFixtures.loadResource("sbi_savings_synthetic.pdf.txt")
        val parsed = SbiSavingsParser().parse(raw, "sbi_savings_synthetic.pdf")

        assertEquals(4, parsed.size)
        assertEquals(Direction.CREDIT, parsed[0].direction)
        assertEquals(4_889_00L, parsed[0].amountPaise)
        assertEquals(Direction.DEBIT, parsed[1].direction)
        assertEquals(4_889_00L, parsed[1].amountPaise)
        assertEquals(0L, parsed[1].balanceAfterPaise)
        assertEquals(Direction.DEBIT, parsed[2].direction)
        assertEquals(350_50L, parsed[2].amountPaise)
        assertEquals(Direction.CREDIT, parsed[3].direction)
        assertEquals(150_50L, parsed[3].amountPaise)
    }

    @Test
    fun sliceParsers_parseSavingsPdfAndCsv_AtomPdfAndCsv_andSliceCreditCard() {
        // 1. Slice Savings PDF
        val sliceSavingsPdf = SliceSavingsParser().parse(
            TestFixtures.loadResource("slice_savings_synthetic.pdf.txt"),
            "slice_savings.pdf",
        )
        assertEquals(8, sliceSavingsPdf.size)
        assertTrue(Reconciler.reconcile(sliceSavingsPdf).isSuccessful)
        assertEquals(ImporterTransactionType.INTEREST, sliceSavingsPdf.first().transactionType)
        assertEquals(14L, sliceSavingsPdf.first().amountPaise)
        assertEquals(ImporterTransactionType.INTEREST, sliceSavingsPdf.last().transactionType)
        assertEquals(10L, sliceSavingsPdf.last().amountPaise)

        // 2. Slice Savings CSV with quoted descriptions & mixed dates
        val sliceSavingsCsv = SliceSavingsParser().parse(
            TestFixtures.loadResource("slice_savings_synthetic.csv"),
            "slice_savings.csv",
        )
        assertEquals(4, sliceSavingsCsv.size)
        assertTrue(Reconciler.reconcile(sliceSavingsCsv).isSuccessful)
        assertEquals("UPI-Debit-Swiggy, Sample City", sliceSavingsCsv[1].rawNarration)
        assertEquals(Direction.DEBIT, sliceSavingsCsv[1].direction)
        assertEquals(250_00L, sliceSavingsCsv[1].amountPaise)

        // 3. Slice Atom PDF
        val atomPdf = SliceAtomParser().parse(
            TestFixtures.loadResource("slice_atom_synthetic.pdf.txt"),
            "slice_atom.pdf",
        )
        assertEquals(7, atomPdf.size)
        assertTrue(Reconciler.reconcile(atomPdf).isSuccessful)
        assertEquals("SLICE_ATOM_V1", atomPdf.first().parserIdentifier)
        assertEquals(ImporterTransactionType.INTEREST, atomPdf.first().transactionType)
        assertEquals(57L, atomPdf.first().amountPaise)

        // 4. Slice Atom CSV
        val atomCsv = SliceAtomParser().parse(
            TestFixtures.loadResource("slice_atom_synthetic.csv"),
            "slice_atom.csv",
        )
        assertEquals(3, atomCsv.size)
        assertTrue(Reconciler.reconcile(atomCsv).isSuccessful)
        assertEquals(Direction.DEBIT, atomCsv[2].direction)
        assertEquals(100_00L, atomCsv[2].amountPaise)

        // 5. Slice Credit Card PDF
        val sliceCc = SliceCreditCardParser().parse(
            TestFixtures.loadResource("slice_cc_synthetic.pdf.txt"),
            "slice_cc.pdf",
        )
        assertEquals(6, sliceCc.size)
        val spends = sliceCc.filter { it.direction == Direction.DEBIT }
        val credits = sliceCc.filter { it.direction == Direction.CREDIT }
        assertEquals(4, spends.size)
        assertEquals(2, credits.size)
        assertTrue(credits.any { it.transactionType == ImporterTransactionType.CARD_PAYMENT && it.amountPaise == 210_00L })
        assertTrue(credits.any { it.amountPaise == 50_00L })
    }
}
