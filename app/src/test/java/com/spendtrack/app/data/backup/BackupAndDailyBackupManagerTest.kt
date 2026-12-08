package com.spendtrack.app.data.backup

import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.sync.SyncMetadataEntity
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class BackupAndDailyBackupManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun exportAndRestore_preservesSyncIdsAndHashes_clearsMetadata_andStripsApprovedDraftRawText() = runTest {
        val db1 = FakeSpendTrackDatabase()
        val cats = TestFixtures.seedStandardCategories(db1)
        val foodCat = cats.getValue("default_expense_food_dining")
        val accId = db1.accounts().insert(
            TestFixtures.account(name = "HDFC", bank = "HDFC", balancePaise = 25_000L, syncId = "acc-sync-preserved"),
        )
        db1.transactions().insert(
            TestFixtures.tx(
                accountId = accId,
                categoryId = foodCat.id,
                description = "Lunch with Zara",
                amountPaise = 1_500L,
                isShared = true,
                sharedWith = "Zara",
                externalHash = "ext-hash-99",
            ).copy(syncId = "tx-sync-preserved"),
        )
        db1.pendingTransactions().insert(
            PendingTransactionEntity(
                rawTitle = "Secret Pending SMS",
                rawText = "Rs 500 spent on card XX1234",
                sourcePackage = "com.sms",
                postedAt = 100L,
                amountPaise = 50_000L,
                merchantName = "MerchantA",
                status = PendingTransactionStatus.PENDING,
            ),
        )
        db1.pendingTransactions().insert(
            PendingTransactionEntity(
                rawTitle = "Secret Approved SMS",
                rawText = "Rs 800 OTP 9999 spent",
                sourcePackage = "com.sms",
                postedAt = 200L,
                amountPaise = 80_000L,
                merchantName = "MerchantB",
                status = PendingTransactionStatus.APPROVED,
            ),
        )

        val backupRepo1 = BackupRepository(db1)
        val jsonText = backupRepo1.export()

        // Validated bytes & inspection
        val inspection = BackupRepository.inspectBackupText(jsonText)
        assertFalse(inspection.hadTrailingGarbage)
        val validatedBytes = BackupRepository.prepareValidatedUtf8Bytes(jsonText)
        assertTrue(validatedBytes.isNotEmpty())

        // Restore into a second database that has stale sync metadata and zero people
        val db2 = FakeSpendTrackDatabase()
        db2.syncMetadata().upsert(SyncMetadataEntity(tableName = "accounts", lastServerUpdatedAt = 999L))
        val backupRepo2 = BackupRepository(db2)
        backupRepo2.restore(jsonText)

        assertTrue(db2.syncMetadata().getAll().isEmpty())
        assertEquals("acc-sync-preserved", db2.accounts().observeAll().first().single().syncId)
        val restoredTx = db2.transactions().observeAll().first().single()
        assertEquals("tx-sync-preserved", restoredTx.syncId)
        assertEquals("ext-hash-99", restoredTx.externalHash)
        // Non-PENDING draft had rawTitle & rawText stripped on export
        val restoredDrafts = db2.pendingTransactions().observeAll().first().associateBy { it.status }
        assertEquals("Rs 500 spent on card XX1234", restoredDrafts.getValue(PendingTransactionStatus.PENDING).rawText)
        assertEquals("", restoredDrafts.getValue(PendingTransactionStatus.APPROVED).rawTitle)
        assertEquals("", restoredDrafts.getValue(PendingTransactionStatus.APPROVED).rawText)
        // Historical people backfilled from sharedWith
        assertNotNull(db2.people().getByNormalizedName("zara"))
    }

    @Test
    fun restore_detectsTrailingGarbage_enforcesSizeLimit_andPrunesDanglingFks() = runTest {
        val db = FakeSpendTrackDatabase()
        val cats = TestFixtures.seedStandardCategories(db)
        val accId = db.accounts().insert(TestFixtures.account(name = "HDFC"))
        db.transactions().insert(TestFixtures.tx(accountId = accId, categoryId = cats.getValue("default_expense_other").id))
        val backupRepo = BackupRepository(db)
        val baseJson = backupRepo.export()

        // Inject dangling account/category tx (remaps category->fallback, account->0L),
        // dangling budget & FD (pruned), plus trailing garbage bytes.
        val corruptedRoot = JSONObject(baseJson).apply {
            val txs = getJSONArray("transactions")
            txs.put(
                JSONObject().apply {
                    put("id", 999L)
                    put("date", 20000L)
                    put("description", "Dangling")
                    put("amount", 100L)
                    put("category", 8888L) // non-existent category -> fallback Expense Other
                    put("account", 7777L) // non-existent account -> 0L
                    put("type", "EXPENSE")
                    put("shared", false)
                },
            )
            getJSONArray("budgets").put(
                JSONObject().apply {
                    put("id", 555L)
                    put("category", 8888L)
                    put("month", "2026-12")
                    put("limit", 5_000L)
                },
            )
            getJSONArray("fixedDeposits").put(
                JSONObject().apply {
                    put("id", 556L)
                    put("name", "Orphan FD")
                    put("accountId", 7777L)
                    put("principal", 10_000L)
                    put("rate", 700)
                    put("startDate", 20000L)
                    put("maturityDate", 20365L)
                    put("maturityAmount", 10_700L)
                },
            )
        }
        val withGarbage = corruptedRoot.toString(2) + "\nGARBAGE_BYTES"
        val inspectGarbage = BackupRepository.inspectBackupText(withGarbage)
        assertTrue(inspectGarbage.hadTrailingGarbage)
        assertTrue(inspectGarbage.trailingByteCount > 0)

        // Strictly throws without sanitizeTrailingGarbage = true
        assertTrue(
            runCatching { backupRepo.restore(withGarbage, sanitizeTrailingGarbage = false) }
                .exceptionOrNull() is IllegalArgumentException,
        )
        // Succeeds with sanitizeTrailingGarbage = true: remaps tx FKs & prunes dangling budget/FD
        backupRepo.restore(withGarbage, sanitizeTrailingGarbage = true)
        val restoredDangling = db.transactions().observeAll().first().first { it.id == 999L }
        assertEquals(0L, restoredDangling.accountId)
        assertEquals(cats.getValue("default_expense_other").id, restoredDangling.categoryId)
        assertTrue(db.budgets().observeAll().first().isEmpty())
        assertTrue(db.fixedDeposits().observeAll().first().isEmpty())

        // > 25 MB payload rejected before parsing
        val oversized = "{${" ".repeat((25 * 1024 * 1024) + 10)}}"
        assertTrue(
            runCatching { backupRepo.restore(oversized) }.exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun dailyBackupManager_writesDeterministicFiles_skipsExistingWhenAsked_andPrunesByDateAndCount() = runTest {
        val dir = tempFolder.newFolder("daily_backups")
        val db = FakeSpendTrackDatabase()
        TestFixtures.seedStandardCategories(db)
        db.accounts().insert(TestFixtures.account(name = "Wallet"))

        val today = LocalDate.of(2026, 12, 8)
        assertEquals("SpendWise_Backup_08-Dec-2026.json", DailyBackupManager.backupFileName(today))
        assertEquals(today, DailyBackupManager.parseBackupDate("SpendWise_Backup_08-Dec-2026.json"))
        assertNull(DailyBackupManager.parseBackupDate("other_file.json"))

        // Old backup (> 30 days ago) should be pruned when daily backup runs
        val expiredFile = File(dir, DailyBackupManager.backupFileName(today.minusDays(31))).apply { writeText("{}") }
        val retainedOld = File(dir, DailyBackupManager.backupFileName(today.minusDays(5))).apply { writeText("{}") }
        val unrelated = File(dir, "readme.txt").apply { writeText("keep") }

        val created = DailyBackupManager.performDailyBackup(
            context = null,
            database = db,
            today = today,
            customBackupDir = dir,
            skipIfTodayExists = false,
        ).getOrThrow()

        assertTrue(created.exists())
        assertEquals(DailyBackupManager.backupFileName(today), created.name)
        assertFalse(expiredFile.exists())
        assertTrue(retainedOld.exists())
        assertTrue(unrelated.exists())

        // skipIfTodayExists leaves sentinel content untouched
        created.writeText("{\"sentinel\":true}")
        val skipped = DailyBackupManager.performDailyBackup(
            context = null,
            database = db,
            today = today,
            customBackupDir = dir,
            skipIfTodayExists = true,
        ).getOrThrow()
        assertEquals("{\"sentinel\":true}", skipped.readText())

        // maxBackupsToKeep prunes oldest retained entries
        File(dir, DailyBackupManager.backupFileName(today.minusDays(2))).writeText("{}")
        val deletedByCap = DailyBackupManager.pruneOldBackups(dir, cutoffDate = today.minusDays(30), maxBackupsToKeep = 1)
        assertEquals(2, deletedByCap)
        assertTrue(created.exists())
        assertFalse(retainedOld.exists())
    }
}
