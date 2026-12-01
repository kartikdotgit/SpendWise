package com.spendtrack.app.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Reads Storage Access Framework (SAF) streams with strict byte caps and optional PDF signature validation
 * to prevent local OOM crashes or malformed non-PDF inputs.
 */
object BoundedFileReader {

    fun querySizeBytes(context: Context, uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val colIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (colIdx < 0 || cursor.isNull(colIdx)) null else cursor.getLong(colIdx)
        }
    }.getOrNull()

    fun readBytes(inputStream: InputStream, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = inputStream.read(buf)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("File exceeds maximum allowed size of ${maxBytes / (1024 * 1024)} MB")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    fun readUtf8Text(context: Context, uri: Uri, maxBytes: Long): String {
        val reportedSize = querySizeBytes(context, uri)
        if (reportedSize != null && reportedSize > maxBytes) {
            throw IllegalArgumentException("File exceeds maximum allowed size of ${maxBytes / (1024 * 1024)} MB")
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            String(readBytes(stream, maxBytes), Charsets.UTF_8)
        } ?: error("Unable to read file")
    }

    fun readValidatedPdfBytes(context: Context, uri: Uri, maxBytes: Long): ByteArray {
        val reportedSize = querySizeBytes(context, uri)
        if (reportedSize != null && reportedSize > maxBytes) {
            throw IllegalArgumentException("PDF exceeds maximum allowed size of ${maxBytes / (1024 * 1024)} MB")
        }
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            readBytes(stream, maxBytes)
        } ?: error("Unable to open PDF file")
        require(hasPdfHeader(bytes)) { "Selected file is not a valid PDF document" }
        return bytes
    }

    internal fun hasPdfHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 5) return false
        return bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[4] == '-'.code.toByte()
    }
}
