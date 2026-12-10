package com.spendtrack.app.importer.parser

import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.normalization.MerchantNormalizer
import com.spendtrack.app.importer.reconciliation.Reconciler
import com.spendtrack.app.testutil.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    fun sliceParsers_parseSavingsPdf_AtomPdf_andSliceCreditCard() {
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

        // 2. Slice Atom PDF
        val atomPdf = SliceAtomParser().parse(
            TestFixtures.loadResource("slice_atom_synthetic.pdf.txt"),
            "slice_atom.pdf",
        )
        assertEquals(7, atomPdf.size)
        assertTrue(Reconciler.reconcile(atomPdf).isSuccessful)
        assertEquals("SLICE_ATOM_V1", atomPdf.first().parserIdentifier)
        assertEquals(ImporterTransactionType.INTEREST, atomPdf.first().transactionType)
        assertEquals(57L, atomPdf.first().amountPaise)

        // 3. Slice Credit Card PDF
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

    @Test
    fun sliceParsers_stripFooterBoilerplateAndDoNotNormalizeCreditedOrCromaToCred() {
        val sliceSavingsPdf = SliceSavingsParser().parse(
            TestFixtures.loadResource("slice_savings_synthetic.pdf.txt"),
            "slice_savings.pdf",
        )
        val lastInterest = sliceSavingsPdf.last()
        assertEquals("Interest Cr. for 04-Sep-2026", lastInterest.rawNarration)
        assertFalse(lastInterest.rawNarration.contains("Generated on", ignoreCase = true))
        assertFalse(lastInterest.rawNarration.contains("Need help?", ignoreCase = true))
        assertFalse(lastInterest.rawNarration.contains("===POSITIONAL==="))
        assertEquals("Interest for 04-Sep-2026", MerchantNormalizer.normalize(lastInterest.rawNarration))

        val swiggyRow = sliceSavingsPdf[4]
        assertFalse(swiggyRow.rawNarration.contains("01 Sep '26 - 26 Sep '26"))
        assertFalse(swiggyRow.rawNarration.contains("2/2"))

        val atomPdf = SliceAtomParser().parse(
            TestFixtures.loadResource("slice_atom_synthetic.pdf.txt"),
            "slice_atom.pdf",
        )
        assertEquals("Daily interest cr. for 16-Sep-2026", atomPdf.last().rawNarration)
        assertEquals("Interest for 16-Sep-2026", MerchantNormalizer.normalize(atomPdf.last().rawNarration))

        // Narrations with "credited" or "CROMA" must not normalize to "CRED"
        val customSlice = """
            DATE DETAILS REF NO. AMOUNT BALANCE
            01 Sep '26 UPI-Debit-123-CROMA RETAIL-croma@icici 999111 -₹500.00 ₹1,500.00
            02 Sep '26 Cashback credited to account 999222 ₹50.00 ₹1,550.00
            03 Sep '26 Interest Cr. for 02-Sep-2026 999333 ₹0.25 ₹1,550.25
            Generated on 26 Sep '26
            Need help? Contact our support team at support@example.bank.in
            Page 1/1
        """.trimIndent()
        val parsed = SliceSavingsParser().parse(customSlice, "custom_slice.pdf")
        assertEquals(3, parsed.size)
        assertNotEquals("CRED", MerchantNormalizer.normalize(parsed[0].rawNarration))
        assertNotEquals("CRED", MerchantNormalizer.normalize(parsed[1].rawNarration))
        assertEquals("Interest Cr. for 02-Sep-2026", parsed[2].rawNarration)
        assertEquals("Interest for 02-Sep-2026", MerchantNormalizer.normalize(parsed[2].rawNarration))
    }

    @Test
    fun sbiSavingsParser_parsesPagesTwoAndBeyondAndInfersBalanceDeltaDirection() {
        val multiPageSbi = """
            STATEMENT OF ACCOUNT
            State Bank of India
            Opening Balance: 10,000.00
            Txn Date Value Date Description Ref No./Cheque No. Debit Credit Balance
            25 Sep 2026 25 Sep 2026 WDL TFR UPI/DR/111111111111/SWIGGY/ICICI/Order - 500.00 - 9,500.00
            Please do not share your ATM, Debit/Credit card number, PIN/OTP with anyone.
            Page 1 of 2
            STATEMENT OF ACCOUNT
            Txn Date Value Date Description Ref No./Cheque No. Debit Credit Balance
            02 Oct 2026 02 Oct 2026 NEFT UTR9876543210 ACME CORP 5,000.00 14,500.00
            03-Oct-2026 03-Oct-2026 ATM CASH WITHDRAWAL 1,500.00 13,000.00
            **END OF STATEMENT**
        """.trimIndent()

        val parsed = SbiSavingsParser().parse(multiPageSbi, "sbi_multipage.pdf")
        assertEquals(3, parsed.size)
        assertEquals(Direction.DEBIT, parsed[0].direction)
        assertEquals(500_00L, parsed[0].amountPaise)
        assertEquals(Direction.CREDIT, parsed[1].direction)
        assertEquals(5_000_00L, parsed[1].amountPaise)
        assertEquals(14_500_00L, parsed[1].balanceAfterPaise)
        assertEquals(Direction.DEBIT, parsed[2].direction)
        assertEquals(1_500_00L, parsed[2].amountPaise)
        assertEquals(13_000_00L, parsed[2].balanceAfterPaise)
    }

    @Test
    fun multiBankParsers_hardenWordBoundaryCrAndReferenceAndDateFormats() {
        // HDFC: Value Dt == Date extracts refNo cleanly, "CROMA" and "CREDIT CARD PAYMENT" stay DEBIT, page footer doesn't bleed
        val hdfc = """
            Date Narration Chq./Ref.No. Value Dt Withdrawal Amt. Deposit Amt. Closing Balance
            02/09/26 UPI-CROMA ELECTRONICS-croma@icici 0000090010000001 02/09/26 500.00 4,500.00
            03/09/26 CREDIT CARD PAYMENT AUTOPAY 0000090010000002 03/09/26 1,000.00 3,500.00
            HDFC BANK LIMITED
            *Closing balance includes funds earmarked for hold
            Page No .: 1
        """.trimIndent()
        val hdfcParsed = HdfcSavingsParser().parse(hdfc, "hdfc.pdf")
        assertEquals(2, hdfcParsed.size)
        assertEquals(Direction.DEBIT, hdfcParsed[0].direction)
        assertEquals("0000090010000001", hdfcParsed[0].referenceNumber)
        assertFalse(hdfcParsed[0].rawNarration.contains("0000090010000001"))
        assertEquals(Direction.DEBIT, hdfcParsed[1].direction)
        assertFalse(hdfcParsed[1].rawNarration.contains("Closing balance"))

        // ICICI Savings: "CROMA" / "CRED" on row 1 must NOT match "CR" as CREDIT
        val icici = """
            Statement of Transactions in Saving Account
            Date Cheque Number Transaction Remarks Withdrawal Deposit Balance
            1 05.09.2026 UPI/CROMA/croma@icici 1,200.00 8,800.00
            2 06.09.2026 UPI/CRED/cred@axis 500.00 8,300.00
        """.trimIndent()
        val iciciParsed = IciciSavingsParser().parse(icici, "icici.pdf")
        assertEquals(2, iciciParsed.size)
        assertEquals(Direction.DEBIT, iciciParsed[0].direction)
        assertEquals(Direction.DEBIT, iciciParsed[1].direction)

        // ICICI CC: handles glued "25.00CR" and mixed-case "Cr"
        val iciciCc = """
            24/04/2026 13292410001 BBPS Payment received 0 25.00CR
            25/04/2026 13292410002 Refund Merchant 0 100.00 Cr
            26/04/2026 13292410003 CROMA RETAIL 2 500.00
        """.trimIndent()
        val iciciCcParsed = IciciCreditCardParser().parse(iciciCc, "icici_cc.pdf")
        assertEquals(3, iciciCcParsed.size)
        assertEquals(Direction.CREDIT, iciciCcParsed[0].direction)
        assertEquals(ImporterTransactionType.CARD_PAYMENT, iciciCcParsed[0].transactionType)
        assertEquals(Direction.CREDIT, iciciCcParsed[1].direction)
        assertEquals(ImporterTransactionType.REFUND, iciciCcParsed[1].transactionType)
        assertEquals(Direction.DEBIT, iciciCcParsed[2].direction)
        assertEquals(ImporterTransactionType.EXPENSE, iciciCcParsed[2].transactionType)

        // Kotak: single-digit date, DEBIT "INTEREST CHARGE" not classified as INTEREST, ref "811" doesn't strip "KOTAK811", "SELFIE" not TRANSFER
        val kotak = """
            Savings Account Transactions
            1 5/9/2026 KOTAK811/SELFIE STUDIO 811 200.00 - 9,800.00
            2 6-9-2026 INTEREST CHARGE PENALTY REF9002 50.00 - 9,750.00
            CLOSING BALANCE: 9,750.00
        """.trimIndent()
        val kotakParsed = KotakSavingsParser().parse(kotak, "kotak.pdf")
        assertEquals(2, kotakParsed.size)
        assertEquals(ImporterTransactionType.EXPENSE, kotakParsed[0].transactionType)
        assertTrue(kotakParsed[0].rawNarration.contains("KOTAK811"))
        assertEquals(ImporterTransactionType.EXPENSE, kotakParsed[1].transactionType)

        // Slice CC: merchant starting with "Monies" must not abort statement
        val sliceCcMonies = """
            Spends
            Monies Cafe ₹150.00
            12 Sep '26 • UPI
            Swiggy ₹250.00
            13 Sep '26 • UPI
            monies
            Earned 10
        """.trimIndent()
        val sliceCcParsed = SliceCreditCardParser().parse(sliceCcMonies, "slice_cc_monies.pdf")
        assertEquals(2, sliceCcParsed.size)
        assertEquals("Monies Cafe", sliceCcParsed[0].normalizedMerchant)
    }
}
