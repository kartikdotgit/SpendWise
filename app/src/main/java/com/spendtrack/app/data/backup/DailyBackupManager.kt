package com.spendtrack.app.data.backup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.repository.BackupRepository
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

object DailyBackupManager {
    private const val TAG = "DailyBackupManager"
    const val BACKUP_DIR_NAME = "SpendTrack Backups"
    const val RETENTION_DAYS = 30L

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val backupRegex = Regex("""spendtrack-backup-(\d{4}-\d{2}-\d{2})\.json""")

    fun backupFileName(date: LocalDate): String = "spendtrack-backup-${date.format(dateFormatter)}.json"

    fun parseBackupDate(fileName: String): LocalDate? {
        val match = backupRegex.find(fileName) ?: return null
        return runCatching { LocalDate.parse(match.groupValues[1], dateFormatter) }.getOrNull()
    }

    private fun logI(tag: String, msg: String) {
        runCatching { Log.i(tag, msg) }
    }

    private fun logW(tag: String, msg: String) {
        runCatching { Log.w(tag, msg) }
    }

    /**
     * Resolves the primary directory for backups: Documents/SpendTrack Backups.
     * Falls back to app-specific external Documents folder if public storage cannot be created.
     */
    fun getBackupDirectory(context: Context): File {
        val publicDocs = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) }.getOrNull()
        val target = if (publicDocs != null) File(publicDocs, BACKUP_DIR_NAME) else null
        if (target != null && (target.exists() || target.mkdirs())) {
            return target
        }
        val fallback = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), BACKUP_DIR_NAME)
        if (!fallback.exists()) fallback.mkdirs()
        return fallback
    }

    /**
     * Executes the daily database backup:
     * 1. Exports database state via [BackupRepository].
     * 2. Saves JSON to ~/Documents/SpendTrack Backups/spendtrack-backup-YYYY-MM-DD.json.
     * 3. Syncs with MediaStore on Android 10+ for system file manager visibility.
     * 4. Prunes backup files older than 30 days.
     */
    suspend fun performDailyBackup(
        context: Context?,
        database: SpendTrackDatabase,
        today: LocalDate = LocalDate.now(),
        customBackupDir: File? = null
    ): Result<File> = runCatching {
        val backupRepo = BackupRepository(database)
        val jsonContent = backupRepo.export()

        val fileName = backupFileName(today)
        val targetDir = customBackupDir ?: (context?.let { getBackupDirectory(it) }
            ?: File(System.getProperty("java.io.tmpdir"), BACKUP_DIR_NAME))
        if (!targetDir.exists()) targetDir.mkdirs()

        val backupFile = File(targetDir, fileName)
        backupFile.writeText(jsonContent, Charsets.UTF_8)
        logI(TAG, "Daily backup written to ${backupFile.absolutePath} (${backupFile.length()} bytes)")

        // Sync with MediaStore on Android Q+ if writing to public Documents
        if (context != null && customBackupDir == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveToMediaStore(context, fileName, jsonContent)
        }

        // Prune backups older than 30 days
        val cutoffDate = today.minusDays(RETENTION_DAYS)
        val prunedCount = pruneOldBackups(targetDir, cutoffDate)
        logI(TAG, "Pruned $prunedCount backups older than $cutoffDate")

        if (context != null && customBackupDir == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pruneMediaStore(context, cutoffDate)
        }

        backupFile
    }

    /**
     * Removes backup files in [directory] older than [cutoffDate].
     */
    fun pruneOldBackups(directory: File, cutoffDate: LocalDate): Int {
        if (!directory.exists()) return 0
        var deletedCount = 0
        directory.listFiles()?.forEach { file ->
            val fileDate = parseBackupDate(file.name)
            if (fileDate != null && fileDate.isBefore(cutoffDate)) {
                if (file.delete()) {
                    deletedCount++
                    logI(TAG, "Deleted expired backup: ${file.name}")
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
            val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_DIR_NAME"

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
            logW(TAG, "MediaStore sync skipped: ${e.message}")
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

            resolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol)
                    val date = parseBackupDate(name)
                    if (date != null && date.isBefore(cutoffDate)) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(collection, id)
                        resolver.delete(uri, null, null)
                    }
                }
            }
        } catch (e: Exception) {
            logW(TAG, "MediaStore prune skipped: ${e.message}")
        }
    }
}
