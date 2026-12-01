package com.spendtrack.app.importer.detector

import android.content.Context
import android.net.Uri
import com.spendtrack.app.data.local.BoundedFileReader
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream

object PdfTextExtractor {
    const val MAX_PDF_BYTES = 50L * 1024 * 1024
    private var isInitialized = false

    fun init(context: Context) {
        if (!isInitialized) {
            PDFBoxResourceLoader.init(context)
            isInitialized = true
        }
    }

    fun extractText(context: Context, uri: Uri): String? {
        init(context)
        return runCatching {
            val bytes = BoundedFileReader.readValidatedPdfBytes(context, uri, MAX_PDF_BYTES)
            ByteArrayInputStream(bytes).use { pdfStream ->
                PDDocument.load(pdfStream).use { document ->
                    val stripper = PDFTextStripper()
                    stripper.sortByPosition = true
                    stripper.getText(document)
                }
            }
        }.getOrNull()
    }
}
