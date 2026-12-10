package com.spendtrack.app.data.backup

import android.content.Context
import android.util.Log
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.repository.BackupRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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

    /**
     * Resolves the private internal backup directory (`filesDir/SpendWise Backups`) so unencrypted
     * automatic nightly backups never land in shared external storage.
     */
    fun getBackupDirectory(context: Context): File {
        val target = File(context.filesDir, BACKUP_DIR_NAME)
        if (!target.exists()) target.mkdirs()
        return target
    }

    /**
     * Executes the daily database backup:
     * 1. Exports database state via [BackupRepository].
     * 2. Saves JSON inside private app storage (`filesDir/SpendWise Backups/SpendWise_Backup_<dd-MMM-yyyy>.json`).
     * 3. Prunes backup files older than 30 days using chronological parsed dates.
     */
    suspend fun performDailyBackup(
        context: Context?,
        database: SpendTrackDatabase,
        today: LocalDate = LocalDate.now(),
        customBackupDir: File? = null,
        skipIfTodayExists: Boolean = false,
    ): Result<File> = withContext(Dispatchers.IO) {
        backupMutex.withLock {
            try {
                val fileName = backupFileName(today)
                val targetDir = customBackupDir ?: (context?.let { getBackupDirectory(it) }
                    ?: File(System.getProperty("java.io.tmpdir"), BACKUP_DIR_NAME))
                if (!targetDir.exists()) targetDir.mkdirs()

                val backupFile = File(targetDir, fileName)
                if (skipIfTodayExists && backupFile.isFile && runCatching {
                        !BackupRepository.inspectBackupText(backupFile.readText()).hadTrailingGarbage
                    }.getOrDefault(false)
                ) {
                    return@withLock Result.success(backupFile)
                }

                val backupRepo = BackupRepository(database)
                val jsonContent = backupRepo.export()
                val validatedBytes = BackupRepository.prepareValidatedUtf8Bytes(jsonContent)

                val tempFile = File(targetDir, "$fileName.tmp")
                try {
                    FileOutputStream(tempFile).use { out ->
                        out.write(validatedBytes)
                        out.flush()
                        out.fd.sync()
                    }
                    val writtenText = tempFile.readText(Charsets.UTF_8)
                    val inspection = BackupRepository.inspectBackupText(writtenText)
                    require(!inspection.hadTrailingGarbage) {
                        "Daily backup temp file contained ${inspection.trailingByteCount} trailing bytes"
                    }
                    Files.move(tempFile.toPath(), backupFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
                } finally {
                    if (tempFile.exists()) {
                        tempFile.delete()
                    }
                }
                logI(TAG, "Daily backup written (${backupFile.length()} bytes)")

                // Prune backups older than 30 days chronologically
                val cutoffDate = today.minusDays(RETENTION_DAYS)
                val prunedCount = pruneOldBackups(targetDir, cutoffDate)
                logI(TAG, "Pruned $prunedCount backups older than $cutoffDate")

                Result.success(backupFile)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                Result.failure(t)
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
}
