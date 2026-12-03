package com.spendtrack.app.data.backup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.repository.BackupRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

object DailyBackupManager {
    private const val TAG = "DailyBackupManager"
    const val BACKUP_DIR_NAME = "SpendWise Backups"
    const val RETENTION_DAYS = 30L
    private val backupMutex = Mutex()

    private val dateFormatter = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH)
    private val parseFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("dd-MMM-yyyy")
        .toFormatter(Locale.ENGLISH)
    private val backupRegex = Regex("""^SpendWise_Backup_(\d{2}-[A-Za-z]{3}-\d{4})\.json$""")

    fun mediaStoreRelativePath(): String {
        val docsDir = Environment.DIRECTORY_DOCUMENTS ?: "Documents"
        return "$docsDir/$BACKUP_DIR_NAME"
    }

    fun backupFileName(date: LocalDate): String = "SpendWise_Backup_${date.format(dateFormatter)}.json"

    fun parseBackupDate(fileName: String): LocalDate? {
        val match = backupRegex.matchEntire(fileName) ?: return null
        return runCatching { LocalDate.parse(match.groupValues[1], parseFormatter) }.getOrNull()
    }

    private fun logI(tag: String, msg: String) {
        if (BuildConfig.DEBUG) {
            runCatching { Log.i(tag, msg) }
        }
    }

    private fun logW(tag: String, msg: String) {
        runCatching { Log.w(tag, msg) }
    }

    /**
     * Resolves the backup directory: Documents/SpendWise Backups on legacy writable storage,
     * falling back to app-specific external Documents/SpendWise Backups (or filesDir) on scoped storage
     * while MediaStore sync writes directly to public Documents/SpendWise Backups.
     */
    fun getBackupDirectory(context: Context): File {
        val publicDocs = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) }.getOrNull()
        val target = if (publicDocs != null) File(publicDocs, BACKUP_DIR_NAME) else null
        if (target != null && (target.exists() || target.mkdirs()) && target.canWrite()) {
            return target
        }
        val fallbackBase = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
        val fallback = File(fallbackBase, BACKUP_DIR_NAME)
        if (!fallback.exists()) fallback.mkdirs()
        return fallback
    }

    /**
     * Executes the daily database backup:
     * 1. Exports database state via [BackupRepository].
     * 2. Saves JSON to Documents/SpendWise Backups/SpendWise_Backup_<dd-MMM-yyyy>.json (via MediaStore on Android 10+ and File storage on legacy/fallback).
     * 3. Prunes backup files older than 30 days using chronological parsed dates.
     */
    suspend fun performDailyBackup(
        context: Context?,
        database: SpendTrackDatabase,
        today: LocalDate = LocalDate.now(),
        customBackupDir: File? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        backupMutex.withLock {
            runCatching {
                val backupRepo = BackupRepository(database)
                val jsonContent = backupRepo.export()

                val fileName = backupFileName(today)
                val targetDir = customBackupDir ?: (context?.let { getBackupDirectory(it) }
                    ?: File(System.getProperty("java.io.tmpdir"), BACKUP_DIR_NAME))
                if (!targetDir.exists()) targetDir.mkdirs()

                val backupFile = File(targetDir, fileName)
                backupFile.writeText(jsonContent, Charsets.UTF_8)
                logI(TAG, "Daily backup written (${backupFile.length()} bytes)")

                if (context != null && customBackupDir == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    saveToMediaStore(context, fileName, jsonContent)
                }

                // Prune backups older than 30 days chronologically
                val cutoffDate = today.minusDays(RETENTION_DAYS)
                val prunedCount = pruneOldBackups(targetDir, cutoffDate)
                logI(TAG, "Pruned $prunedCount backups older than $cutoffDate")

                if (context != null && customBackupDir == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    pruneMediaStore(context, cutoffDate)
                }

                backupFile
            }
        }
    }

    /**
     * Removes backup files in [directory] older than [cutoffDate] (and optionally trims oldest entries beyond [maxBackupsToKeep]),
     * sorting strictly by parsed backup date and file lastModified timestamp rather than alphabetical filename.
     */
    fun pruneOldBackups(
        directory: File,
        cutoffDate: LocalDate,
        maxBackupsToKeep: Int? = null,
    ): Int {
        if (!directory.exists()) return 0
        val datedFiles = directory.listFiles()
            ?.mapNotNull { file -> parseBackupDate(file.name)?.let { file to it } }
            ?.sortedWith(compareBy<Pair<File, LocalDate>>({ it.second }, { it.first.lastModified() }))
            ?: return 0

        var deletedCount = 0
        val retained = mutableListOf<Pair<File, LocalDate>>()
        for (entry in datedFiles) {
            val (file, fileDate) = entry
            if (fileDate.isBefore(cutoffDate)) {
                if (file.delete()) {
                    deletedCount++
                    logI(TAG, "Deleted expired backup: ${file.name}")
                }
            } else {
                retained += entry
            }
        }

        if (maxBackupsToKeep != null && maxBackupsToKeep >= 0 && retained.size > maxBackupsToKeep) {
            val overflow = retained.size - maxBackupsToKeep
            for ((file, _) in retained.take(overflow)) {
                if (file.delete()) {
                    deletedCount++
                    logI(TAG, "Deleted overflow backup: ${file.name}")
                }
            }
        }
        return deletedCount
    }

    private fun saveToMediaStore(context: Context, fileName: String, jsonContent: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val resolver = context.contentResolver
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val relativePath = mediaStoreRelativePath()

            val projection = arrayOf(MediaStore.MediaColumns._ID)
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf(fileName, "%$BACKUP_DIR_NAME%")

            var existingUri: Uri? = null
            resolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                    existingUri = ContentUris.withAppendedId(collection, id)
                }
            }

            val targetUri = existingUri ?: run {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                }
                resolver.insert(collection, values)
            }

            targetUri?.let { uri ->
                resolver.openOutputStream(uri, "wt")?.use { stream ->
                    stream.write(jsonContent.toByteArray(Charsets.UTF_8))
                }
            }
        } catch (e: Exception) {
            logW(TAG, "MediaStore sync skipped (${e::class.java.simpleName})")
        }
    }

    private fun pruneMediaStore(context: Context, cutoffDate: LocalDate) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val resolver = context.contentResolver
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf("%$BACKUP_DIR_NAME%")

            val candidates = mutableListOf<Pair<Long, LocalDate>>()
            resolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol)
                    val date = parseBackupDate(name)
                    if (date != null) {
                        candidates += cursor.getLong(idCol) to date
                    }
                }
            }
            candidates.sortedBy { it.second }
                .filter { it.second.isBefore(cutoffDate) }
                .forEach { (id, _) ->
                    val uri = ContentUris.withAppendedId(collection, id)
                    resolver.delete(uri, null, null)
                }
        } catch (e: Exception) {
            logW(TAG, "MediaStore prune skipped (${e::class.java.simpleName})")
        }
    }
}
