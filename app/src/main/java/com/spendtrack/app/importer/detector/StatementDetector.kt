package com.spendtrack.app.importer.detector

enum class StatementFormat {
    HDFC_SAVINGS,
    ICICI_SAVINGS,
    ICICI_CREDIT_CARD,
    SLICE_SAVINGS,
    SLICE_CREDIT_CARD,
    SLICE_ATOM,
    SBI_SAVINGS,
    KOTAK_SAVINGS,
    UNSUPPORTED
}

object StatementDetector {
    private val moniesWordRegex = Regex("""\bMONIES\b""")
    private val sliceWordRegex = Regex("""\bSLICE\b""")
    private val hdfcBankRegex = Regex("""\bHDFC\s+BANK\b""")
    private val iciciWordRegex = Regex("""\bICICI\b""")
    private val iciciBankRegex = Regex("""\bICICI\s+BANK\b""")
    private val sbiFullNameRegex = Regex("""\bSTATE\s+BANK\s+OF\s+INDIA\b""")
    private val sbiMarkerRegex = Regex("""\b(?:SBI|SBIN\w*|INB)\b""")
    private val kotakBankRegex = Regex("""\bKOTAK\s+MAHINDRA\s+BANK\b""")
    private val kotakWordRegex = Regex("""\bKOTAK(?:811)?\b""")

    fun detectFormat(extractedText: String): StatementFormat {
        val upperText = extractedText.uppercase()

        // Slice formats — detect first because "SLICE SMALL FINANCE BANK" is a unique
        // issuer identifier that cannot appear as a counterparty in other banks' statements.
        // Other bank names (Kotak, SBI) CAN appear as UPI counterparties in Slice statements,
        // so Slice must be checked before those banks.
        if (upperText.contains("SLICE SMALL FINANCE BANK") ||
            (sliceWordRegex.containsMatchIn(upperText) &&
                (upperText.contains("ACCOUNT SAVINGS") || upperText.contains("ATOM NAME") || upperText.contains("CREDIT CARD STATEMENT")))) {
            if (upperText.contains("ATOM NAME EMERGENCY FUND") || upperText.contains("ATOM NAME")) {
                return StatementFormat.SLICE_ATOM
            }
            if (upperText.contains("CREDIT CARD STATEMENT") || (upperText.contains("SPENDS") && upperText.contains("REFUNDS & REPAYMENTS"))) {
                return StatementFormat.SLICE_CREDIT_CARD
            }
            if (upperText.contains("ACCOUNT SAVINGS") && upperText.contains("INTEREST EARNED") && upperText.contains("TOTAL DEBITS")) {
                return StatementFormat.SLICE_SAVINGS
            }
        }

        // Page-1 Slice Credit Card fallback when graphical Slice header logo has no literal "SLICE" text
        // and the glossary page ("SLICE SMALL FINANCE BANK") wasn't included in the extract.
        if (upperText.contains("CREDIT CARD STATEMENT") &&
            upperText.contains("REFUNDS & REPAYMENTS") &&
            moniesWordRegex.containsMatchIn(upperText) &&
            !iciciBankRegex.containsMatchIn(upperText) &&
            !upperText.contains("ICICIBANK") &&
            !(iciciWordRegex.containsMatchIn(upperText) && upperText.contains("REWARD POINTS"))
        ) {
            return StatementFormat.SLICE_CREDIT_CARD
        }

        // HDFC Savings: "HDFC BANK" + column headers unique to HDFC statements
        if (hdfcBankRegex.containsMatchIn(upperText) && upperText.contains("WITHDRAWAL AMT") && upperText.contains("DEPOSIT AMT")) {
            return StatementFormat.HDFC_SAVINGS
        }

        // ICICI Credit Card / Amazon Pay CC (checked before ICICI Savings so shared keywords don't collide)
        if ((iciciBankRegex.containsMatchIn(upperText) && upperText.contains("CREDIT CARD STATEMENT")) ||
            upperText.contains("AMAZON PAY ICICI BANK CREDIT CARD") ||
            (iciciWordRegex.containsMatchIn(upperText) && upperText.contains("REWARD POINTS"))) {
            return StatementFormat.ICICI_CREDIT_CARD
        }

        // SBI Savings: check before ICICI Savings so counterparty ICICI UPI entries don't misclassify SBI statements,
        // and require word boundaries + exclude statements explicitly belonging to other banks.
        val hasOtherBankHeader = kotakBankRegex.containsMatchIn(upperText) ||
            (kotakWordRegex.containsMatchIn(upperText) && upperText.contains("SAVINGS ACCOUNT TRANSACTIONS")) ||
            hdfcBankRegex.containsMatchIn(upperText) ||
            iciciBankRegex.containsMatchIn(upperText) ||
            upperText.contains("SLICE SMALL FINANCE BANK")
        if (sbiFullNameRegex.containsMatchIn(upperText) &&
            (upperText.contains("STATEMENT OF ACCOUNT") || upperText.contains("TXN DATE") || upperText.contains("VALUE DATE"))) {
            return StatementFormat.SBI_SAVINGS
        }
        if (!hasOtherBankHeader && upperText.contains("STATEMENT OF ACCOUNT") && sbiMarkerRegex.containsMatchIn(upperText)) {
            return StatementFormat.SBI_SAVINGS
        }

        // Kotak Savings: check before ICICI Savings so counterparty ICICI UPI entries + "SAVINGS ACCOUNT" / "DEPOSIT (CR.)" don't collide
        if ((kotakBankRegex.containsMatchIn(upperText) &&
                (upperText.contains("ACCOUNT STATEMENT") || upperText.contains("SAVINGS ACCOUNT TRANSACTIONS") ||
                    upperText.contains("WITHDRAWAL (DR.)") || upperText.contains("DEPOSIT (CR.)"))) ||
            (upperText.contains("SAVINGS ACCOUNT TRANSACTIONS") && upperText.contains("WITHDRAWAL (DR.)") && upperText.contains("DEPOSIT (CR.)")) ||
            (kotakWordRegex.containsMatchIn(upperText) && upperText.contains("SAVINGS ACCOUNT TRANSACTIONS")) ||
            (upperText.contains("KOTAK811") && upperText.contains("SAVINGS") && upperText.contains("ACCOUNT STATEMENT"))) {
            return StatementFormat.KOTAK_SAVINGS
        }

        // ICICI Savings: issuer statement markers, excluding credit card and other bank statements
        if (iciciBankRegex.containsMatchIn(upperText) &&
            !hdfcBankRegex.containsMatchIn(upperText) &&
            !kotakBankRegex.containsMatchIn(upperText) &&
            !sbiFullNameRegex.containsMatchIn(upperText) &&
            (upperText.contains("STATEMENT OF TRANSACTIONS IN SAVING") ||
                upperText.contains("TRANSACTION REMARKS") ||
                upperText.contains("LEGENDS FOR TRANSACTIONS") ||
                upperText.contains("SAVING ACCOUNT") ||
                upperText.contains("SAVINGS ACCOUNT") ||
                Regex("""\bDEPOSIT\b""").containsMatchIn(upperText)) &&
            !upperText.contains("CREDIT CARD STATEMENT")) {
            return StatementFormat.ICICI_SAVINGS
        }

        return StatementFormat.UNSUPPORTED
    }
}
