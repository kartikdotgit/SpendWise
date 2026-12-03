package com.spendtrack.app.data.backup

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class DailyBackupManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testBackupPathNamingAndDateParsing() {
        assertEquals("SpendWise Backups", DailyBackupManager.BACKUP_DIR_NAME)
        assertEquals("Documents/SpendWise Backups", DailyBackupManager.mediaStoreRelativePath())

        val date = LocalDate.of(2026, 12, 2)
        val name = DailyBackupManager.backupFileName(date)
        assertEquals("SpendWise_Backup_02-Dec-2026.json", name)

        val parsed = DailyBackupManager.parseBackupDate(name)
        assertEquals(date, parsed)

        assertNull(DailyBackupManager.parseBackupDate("notes.txt"))
        assertNull(DailyBackupManager.parseBackupDate("backup-invalid-date.json"))
        assertNull(DailyBackupManager.parseBackupDate("spendtrack-backup.json"))
        assertNull(DailyBackupManager.parseBackupDate("spendtrack-backup-2026-12-02.json"))
    }

    @Test
    fun testPruneOldBackupsKeepsLast30DaysAndDeletesOlder() {
        val backupDir = tempFolder.newFolder("SpendWise Backups")
        val today = LocalDate.of(2026, 12, 2)

        // Create mock files across different dates:
        // Expired (>30 days old):
        val file45Days = File(backupDir, DailyBackupManager.backupFileName(today.minusDays(45))).apply { writeText("{}") }
        val file31Days = File(backupDir, DailyBackupManager.backupFileName(today.minusDays(31))).apply { writeText("{}") }

        // Kept (<=30 days old):
        val file30Days = File(backupDir, DailyBackupManager.backupFileName(today.minusDays(30))).apply { writeText("{}") }
        val file15Days = File(backupDir, DailyBackupManager.backupFileName(today.minusDays(15))).apply { writeText("{}") }
        val fileToday = File(backupDir, DailyBackupManager.backupFileName(today)).apply { writeText("{}") }

        // Non-backup file (should not be touched):
        val otherFile = File(backupDir, "custom_export.txt").apply { writeText("important") }

        val cutoff = today.minusDays(DailyBackupManager.RETENTION_DAYS) // Dec 2 - 30 days = Nov 2
        val deletedCount = DailyBackupManager.pruneOldBackups(backupDir, cutoff)

        assertEquals(2, deletedCount)
        assertFalse("45 days old backup should be deleted", file45Days.exists())
        assertFalse("31 days old backup should be deleted", file31Days.exists())

        assertTrue("30 days old backup should be retained", file30Days.exists())
        assertTrue("15 days old backup should be retained", file15Days.exists())
        assertTrue("Today's backup should be retained", fileToday.exists())
        assertTrue("Non-backup files should not be pruned", otherFile.exists())
    }

    @Test
    fun testPruneOldBackupsSortsChronologicallyAcrossMonthAndYearBoundaries() {
        val backupDir = tempFolder.newFolder("SpendWise Backups CrossYear")
        // Alphabetically: "01-Jan-2027" < "02-Dec-2026" < "15-Nov-2026" < "31-Dec-2026"
        // Chronologically: 15-Nov-2026 < 02-Dec-2026 < 31-Dec-2026 < 01-Jan-2027
        val nov15 = File(backupDir, DailyBackupManager.backupFileName(LocalDate.of(2026, 11, 15))).apply { writeText("{}") }
        val dec02 = File(backupDir, DailyBackupManager.backupFileName(LocalDate.of(2026, 12, 2))).apply { writeText("{}") }
        val dec31 = File(backupDir, DailyBackupManager.backupFileName(LocalDate.of(2026, 12, 31))).apply { writeText("{}") }
        val jan01 = File(backupDir, DailyBackupManager.backupFileName(LocalDate.of(2027, 1, 1))).apply { writeText("{}") }

        // Keep max 2 newest backups with cutoff 2026-12-01 -> nov15 expired, dec02 trimmed by cap, dec31 & jan01 retained
        val deletedCount = DailyBackupManager.pruneOldBackups(
            directory = backupDir,
            cutoffDate = LocalDate.of(2026, 12, 1),
            maxBackupsToKeep = 2,
        )

        assertEquals(2, deletedCount)
        assertFalse("15-Nov-2026 should be deleted by cutoff", nov15.exists())
        assertFalse("02-Dec-2026 should be deleted by retention cap", dec02.exists())
        assertTrue("31-Dec-2026 must be retained over 02-Dec-2026", dec31.exists())
        assertTrue("01-Jan-2027 must be retained even though it sorts alphabetically first", jan01.exists())
    }
}
