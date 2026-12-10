package com.spendtrack.app.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.OutputStream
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
        copyBounded(inputStream, out, maxBytes)
        return out.toByteArray()
    }

    private fun copyBounded(inputStream: InputStream, out: OutputStream, maxBytes: Long, bytesCopied: Int = 0) {
        val buf = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = bytesCopied.toLong()
        while (true) {
            val read = inputStream.read(buf)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("File exceeds maximum allowed size of ${maxBytes / (1024 * 1024)} MB")
            }
            out.write(buf, 0, read)
        }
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

    fun copyValidatedPdf(context: Context, uri: Uri, maxBytes: Long, file: File) {
        val reportedSize = querySizeBytes(context, uri)
        if (reportedSize != null && reportedSize > maxBytes) {
            throw IllegalArgumentException("PDF exceeds maximum allowed size of ${maxBytes / (1024 * 1024)} MB")
        }
        val input = context.contentResolver.openInputStream(uri) ?: error("Unable to open PDF file")
        DataInputStream(input).use { stream ->
            val header = ByteArray(5)
            stream.readFully(header)
            require(hasPdfHeader(header)) { "Selected file is not a valid PDF document" }
            require(maxBytes >= header.size) { "PDF exceeds maximum allowed size of ${maxBytes / (1024 * 1024)} MB" }
            file.outputStream().buffered().use { out ->
                out.write(header)
                copyBounded(stream, out, maxBytes, bytesCopied = header.size)
            }
        }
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
