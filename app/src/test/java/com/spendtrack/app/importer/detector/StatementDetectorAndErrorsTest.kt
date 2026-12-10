package com.spendtrack.app.importer.detector

import com.spendtrack.app.data.local.BoundedFileReader
import com.spendtrack.app.importer.ui.ImportViewModel
import com.spendtrack.app.testutil.TestFixtures
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class StatementDetectorAndErrorsTest {

    @Test
    fun detectFormat_identifiesAll8SyntheticBankAndCardStatements() {
        assertEquals(
            StatementFormat.HDFC_SAVINGS,
            StatementDetector.detectFormat(TestFixtures.loadResource("hdfc_savings_synthetic.pdf.txt")),
        )
        assertEquals(
            StatementFormat.ICICI_SAVINGS,
            StatementDetector.detectFormat(TestFixtures.loadResource("icici_savings_synthetic.pdf.txt")),
        )
        assertEquals(
            StatementFormat.ICICI_CREDIT_CARD,
            StatementDetector.detectFormat(TestFixtures.loadResource("icici_amazon_pay_cc_synthetic.pdf.txt")),
        )
        assertEquals(
            StatementFormat.ICICI_CREDIT_CARD,
            StatementDetector.detectFormat(TestFixtures.loadResource("icici_coral_cc_synthetic.pdf.txt")),
        )
        assertEquals(
            StatementFormat.SLICE_SAVINGS,
            StatementDetector.detectFormat(TestFixtures.loadResource("slice_savings_synthetic.pdf.txt")),
        )
        assertEquals(
            StatementFormat.SLICE_CREDIT_CARD,
            StatementDetector.detectFormat(TestFixtures.loadResource("slice_cc_synthetic.pdf.txt")),
        )
        assertEquals(
            StatementFormat.SLICE_ATOM,
            StatementDetector.detectFormat(TestFixtures.loadResource("slice_atom_synthetic.pdf.txt")),
        )
        assertEquals(
            StatementFormat.SBI_SAVINGS,
            StatementDetector.detectFormat(TestFixtures.loadResource("sbi_savings_synthetic.pdf.txt")),
        )
        assertEquals(
            StatementFormat.KOTAK_SAVINGS,
            StatementDetector.detectFormat(TestFixtures.loadResource("kotak_savings_synthetic.pdf.txt")),
        )
        assertEquals(
            StatementFormat.UNSUPPORTED,
            StatementDetector.detectFormat("Random invoice receipt for Rs 500"),
        )
    }

    @Test
    fun detectFormat_prioritizesIssuerMarkersOverUpiCounterparties() {
        // Slice Savings mentioning Kotak & SBI & ICICI counterparties must remain SLICE_SAVINGS
        val sliceWithCounterparties = """
            SLICE SMALL FINANCE BANK ACCOUNT SAVINGS
            INTEREST EARNED Rs 1.00 TOTAL DEBITS Rs 500.00
            02 Sep '26 UPI-Debit-Kotak Mahindra Bank-kotak@kotak -₹100.00
            03 Sep '26 UPI-Debit-State Bank of India-sbi@oksbi -₹200.00
            04 Sep '26 UPI-Debit-ICICI BANK-swiggy@icici -₹200.00
        """.trimIndent()
        assertEquals(StatementFormat.SLICE_SAVINGS, StatementDetector.detectFormat(sliceWithCounterparties))

        // Kotak statement containing "SAVINGS ACCOUNT" and "ICICI" UPI counterparty must remain KOTAK_SAVINGS
        val kotakWithIciciUpi = """
            KOTAK MAHINDRA BANK
            Savings Account Transactions
            1 01/09/2026 UPI/Swiggy@icici/Food 200.00 - 1,000.00
        """.trimIndent()
        assertEquals(StatementFormat.KOTAK_SAVINGS, StatementDetector.detectFormat(kotakWithIciciUpi))

        // SBI statement containing ICICI counterparty must remain SBI_SAVINGS
        val sbiWithIciciUpi = """
            STATE BANK OF INDIA
            STATEMENT OF ACCOUNT
            Txn Date Value Date Description
            28/09/2026 28/09/2026 WDL TFR UPI/DR/123/SWIGGY/ICICI - 350.50 - 9,649.50
        """.trimIndent()
        assertEquals(StatementFormat.SBI_SAVINGS, StatementDetector.detectFormat(sbiWithIciciUpi))

        // ICICI Credit Card with REWARD POINTS never falls into ICICI Savings
        val iciciCcMarker = "ICICI BANK REWARD POINTS 200 STATEMENT OF SPENDS"
        assertEquals(StatementFormat.ICICI_CREDIT_CARD, StatementDetector.detectFormat(iciciCcMarker))

        // Page-1 Slice Credit Card extract (graphical logo without literal "SLICE" or glossary footer)
        val slicePageOneWithoutLiteralSlice = TestFixtures.loadResource("slice_cc_synthetic.pdf.txt")
            .substringBefore("Glossary") + "\nSwiggy@icici UPI"
        assertFalse(slicePageOneWithoutLiteralSlice.uppercase().contains("SLICE"))
        assertEquals(
            StatementFormat.SLICE_CREDIT_CARD,
            StatementDetector.detectFormat(slicePageOneWithoutLiteralSlice),
        )

        // ICICI Bank Credit Card & Amazon Pay CC remain ICICI_CREDIT_CARD even if REFUNDS & REPAYMENTS / MONIES appear
        val iciciWithSliceKeywords = "CREDIT CARD STATEMENT ICICI BANK REFUNDS & REPAYMENTS MONIES AMAZON PAY ICICI BANK CREDIT CARD"
        assertEquals(StatementFormat.ICICI_CREDIT_CARD, StatementDetector.detectFormat(iciciWithSliceKeywords))
    }

    @Test
    fun pdfTextExtractorClassifyFailure_mapsPasswordTooLargeAndUnreadable() {
        val encryptedBytes = ByteArrayOutputStream().use { out ->
            PDDocument().use { doc ->
                doc.addPage(PDPage())
                val ap = AccessPermission()
                val policy = StandardProtectionPolicy("owner123", "user123", ap).apply {
                    encryptionKeyLength = 128
                }
                doc.protect(policy)
                doc.save(out)
            }
            out.toByteArray()
        }
        val pwError = runCatching {
            PDDocument.load(ByteArrayInputStream(encryptedBytes)).close()
        }.exceptionOrNull()!!
        assertTrue(pwError is InvalidPasswordException)

        assertEquals(
            PdfExtractionResult.PasswordProtected,
            PdfTextExtractor.classifyFailure(pwError),
        )
        assertEquals(
            PdfExtractionResult.PasswordProtected,
            PdfTextExtractor.classifyFailure(RuntimeException("wrap", pwError)),
        )
        assertEquals(
            PdfExtractionResult.TooLarge,
            PdfTextExtractor.classifyFailure(IllegalArgumentException("PDF exceeds maximum allowed size of 50 MB")),
        )
        assertEquals(
            PdfExtractionResult.InvalidOrUnreadable,
            PdfTextExtractor.classifyFailure(IllegalArgumentException("Not a valid PDF")),
        )
        assertEquals(
            PdfExtractionResult.InvalidOrUnreadable,
            PdfTextExtractor.classifyFailure(IllegalStateException("corrupt")),
        )
    }

    @Test
    fun boundedFileReader_enforcesByteCapsAndPdfSignature_andImportViewModelFormatsErrors() {
        val small = ByteArrayInputStream("%PDF-1.7\n...".toByteArray())
        val bytes = BoundedFileReader.readBytes(small, maxBytes = 64L)
        assertTrue(BoundedFileReader.hasPdfHeader(bytes))
        assertFalse(BoundedFileReader.hasPdfHeader("PK\u0003\u0004".toByteArray()))
        assertFalse(BoundedFileReader.hasPdfHeader("PDF".toByteArray()))

        val oversized = ByteArrayInputStream(ByteArray(2 * 1024 * 1024 + 10))
        val err = runCatching {
            BoundedFileReader.readBytes(oversized, maxBytes = 2L * 1024 * 1024)
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertTrue(err!!.message!!.contains("exceeds maximum allowed size"))

        val msg = ImportViewModel.buildImportFailureMessage(
            passwordProtectedCount = 1,
            tooLargeCount = 2,
            unreadableCount = 1,
            alreadyImportedCount = 1,
            unsupportedCount = 1,
        )
        assertTrue(msg.contains("1 password-protected PDF"))
        assertTrue(msg.contains("2 file(s) exceed the 50 MB size limit"))
        assertTrue(msg.contains("1 file(s) could not be read"))
        assertTrue(msg.contains("1 file(s) already imported"))
        assertTrue(msg.contains("1 file(s) unsupported format"))
    }

    @Test
    fun detectFormat_usesWordBoundariesAndAvoidsCounterpartyFalsePositives() {
        // "INB" inside "RAINBOW" / "COINBASE" must not match SBI_SAVINGS
        assertEquals(
            StatementFormat.UNSUPPORTED,
            StatementDetector.detectFormat("STATEMENT OF ACCOUNT\nRainbow Enterprises Deposit\nCoinbase Receipt"),
        )
        // "SLICE" inside "SLICER" must not match SLICE_CREDIT_CARD
        assertEquals(
            StatementFormat.UNSUPPORTED,
            StatementDetector.detectFormat("CREDIT CARD STATEMENT\nKitchen Slicer Shop Rs 500"),
        )
        // Kotak statement mentioning SBI UPI counterparty/IFSC must stay KOTAK_SAVINGS
        val kotakWithSbiUpi = """
            Account Statement
            Kotak Mahindra Bank
            Savings Account Transactions
            1 01/09/2026 UPI/SBIN0001234/SBI Transfer 500.00 - 1,500.00
        """.trimIndent()
        assertEquals(StatementFormat.KOTAK_SAVINGS, StatementDetector.detectFormat(kotakWithSbiUpi))
    }
}
