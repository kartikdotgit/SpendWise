package com.spendtrack.app.importer.detector

import android.content.Context
import android.net.Uri
import com.spendtrack.app.data.local.BoundedFileReader
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

sealed interface PdfExtractionResult {
    data class Success(val text: String) : PdfExtractionResult
    data object PasswordProtected : PdfExtractionResult
    data object TooLarge : PdfExtractionResult
    data object InvalidOrUnreadable : PdfExtractionResult
}

object PdfTextExtractor {
    const val MAX_PDF_BYTES = 50L * 1024 * 1024
    private var isInitialized = false

    @Synchronized
    fun init(context: Context) {
        if (!isInitialized) {
            PDFBoxResourceLoader.init(context.applicationContext)
            isInitialized = true
        }
    }

    internal fun classifyFailure(error: Throwable): PdfExtractionResult = when (error) {
        is InvalidPasswordException -> PdfExtractionResult.PasswordProtected
        is IllegalArgumentException -> if (error.message?.contains("exceeds maximum allowed size", ignoreCase = true) == true) {
            PdfExtractionResult.TooLarge
        } else {
            PdfExtractionResult.InvalidOrUnreadable
        }
        else -> if (error.cause is InvalidPasswordException) {
            PdfExtractionResult.PasswordProtected
        } else {
            PdfExtractionResult.InvalidOrUnreadable
        }
    }

    fun extractTextResult(context: Context, uri: Uri): PdfExtractionResult {
        init(context)
        return try {
            val tempPdf = File.createTempFile("statement-", ".pdf", context.cacheDir)
            try {
                BoundedFileReader.copyValidatedPdf(context, uri, MAX_PDF_BYTES, tempPdf)
                val memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(context.cacheDir)
                PDDocument.load(tempPdf, memory).use { document ->
                    val stripper = PDFTextStripper()
                    stripper.sortByPosition = true
                    PdfExtractionResult.Success(stripper.getText(document))
                }
            } finally {
                tempPdf.delete()
            }
        } catch (t: Exception) {
            classifyFailure(t)
        }
    }

    fun extractText(context: Context, uri: Uri): String? =
        (extractTextResult(context, uri) as? PdfExtractionResult.Success)?.text
}
