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
    fun testBackupNamingAndDateParsing() {
        val date = LocalDate.of(2026, 11, 21)
        val name = DailyBackupManager.backupFileName(date)
        assertEquals("spendtrack-backup-2026-11-21.json", name)

        val parsed = DailyBackupManager.parseBackupDate(name)
        assertEquals(date, parsed)

        assertNull(DailyBackupManager.parseBackupDate("notes.txt"))
        assertNull(DailyBackupManager.parseBackupDate("backup-invalid-date.json"))
        assertNull(DailyBackupManager.parseBackupDate("spendtrack-backup.json"))
    }

    @Test
    fun testPruneOldBackupsKeepsLast30DaysAndDeletesOlder() {
        val backupDir = tempFolder.newFolder("SpendTrack Backups")
        val today = LocalDate.of(2026, 11, 21)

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

        val cutoff = today.minusDays(DailyBackupManager.RETENTION_DAYS) // Nov 21 - 30 days = Oct 22
        val deletedCount = DailyBackupManager.pruneOldBackups(backupDir, cutoff)

        assertEquals(2, deletedCount)
        assertFalse("45 days old backup should be deleted", file45Days.exists())
        assertFalse("31 days old backup should be deleted", file31Days.exists())

        assertTrue("30 days old backup should be retained", file30Days.exists())
        assertTrue("15 days old backup should be retained", file15Days.exists())
        assertTrue("Today's backup should be retained", fileToday.exists())
        assertTrue("Non-backup files should not be pruned", otherFile.exists())
    }
}
