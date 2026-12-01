package com.spendtrack.app.data.backup

import android.content.Context
import android.util.Log
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.repository.BackupRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

object DailyBackupManager {
    private const val TAG = "DailyBackupManager"
    const val BACKUP_DIR_NAME = "SpendTrack Backups"
    const val RETENTION_DAYS = 30L
    private val backupMutex = Mutex()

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

    /**
     * Resolves the app-private backup directory: filesDir/SpendTrack Backups.
     * Keeping automated backups in internal app storage prevents third-party storage snooping.
     */
    fun getBackupDirectory(context: Context): File {
        val target = File(context.filesDir, BACKUP_DIR_NAME)
        if (!target.exists()) target.mkdirs()
        return target
    }

    /**
     * Executes the daily database backup inside app-private storage:
     * 1. Exports database state via [BackupRepository].
     * 2. Saves JSON to app-private filesDir/SpendTrack Backups/spendtrack-backup-YYYY-MM-DD.json.
     * 3. Prunes backup files older than 30 days.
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

                // Prune backups older than 30 days
                val cutoffDate = today.minusDays(RETENTION_DAYS)
                val prunedCount = pruneOldBackups(targetDir, cutoffDate)
                logI(TAG, "Pruned $prunedCount backups older than $cutoffDate")

                backupFile
            }
        }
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
}
