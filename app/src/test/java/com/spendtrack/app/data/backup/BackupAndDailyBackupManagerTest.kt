package com.spendtrack.app.data.backup

import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncMetadataEntity
import com.spendtrack.app.sync.engine.SyncExecutionLock
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.RecordingSyncCoordinator
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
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

        val existing = "{\"format\":\"spendtrack-backup\",\"version\":1,\"sentinel\":true}"
        created.writeText(existing)
        val skipped = DailyBackupManager.performDailyBackup(
            context = null,
            database = db,
            today = today,
            customBackupDir = dir,
            skipIfTodayExists = true,
        ).getOrThrow()
        assertEquals(existing, skipped.readText())

        created.writeText("{\"format\":\"spendtrack-backup\",\"version\":1,")
        val repaired = DailyBackupManager.performDailyBackup(
            context = null,
            database = db,
            today = today,
            customBackupDir = dir,
            skipIfTodayExists = true,
        ).getOrThrow()
        assertFalse(BackupRepository.inspectBackupText(repaired.readText()).hadTrailingGarbage)
        assertEquals("Wallet", JSONObject(repaired.readText()).getJSONArray("accounts").getJSONObject(0).getString("name"))

        // maxBackupsToKeep prunes oldest retained entries
        File(dir, DailyBackupManager.backupFileName(today.minusDays(2))).writeText("{}")
        val deletedByCap = DailyBackupManager.pruneOldBackups(dir, cutoffDate = today.minusDays(30), maxBackupsToKeep = 1)
        assertEquals(2, deletedByCap)
        assertTrue(created.exists())
        assertFalse(retainedOld.exists())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun restore_preservesStandaloneCardPayments_validatesOriginalLinksAndDrafts_backfillsRecurringPeople_andSerializesMutex() = runTest {
        val db1 = FakeSpendTrackDatabase()
        val cats = TestFixtures.seedStandardCategories(db1)
        val foodCat = cats.getValue("default_expense_food_dining")
        val bankId = db1.accounts().insert(TestFixtures.account(name = "HDFC", bank = "HDFC", balancePaise = 40_000L))
        val cardId = db1.accounts().insert(TestFixtures.account(name = "Coral", bank = "ICICI", balancePaise = 5_000L, isCreditCard = true))
        val loanId = db1.loans().insert(
            LoanEntity(
                name = "Bike Loan",
                originalPrincipalPaise = 100_000L,
                currentOutstandingPaise = 80_000L,
                interestRateBps = 900,
                emiPaise = 4_000L,
                nextDueEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                remainingTenureMonths = 20,
                principalPaidPaise = 20_000L,
                interestPaidPaise = 2_000L,
            ),
        )
        val parentTxId = db1.transactions().insert(
            TestFixtures.tx(accountId = bankId, categoryId = foodCat.id, description = "Dinner", amountPaise = 2_000L),
        )
        // Valid child tx link, valid loan repayment link, and standalone CardPayment(sourceAccountId = 0L)
        val childTxId = db1.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = foodCat.id,
                description = "Recovery",
                type = TransactionType.INCOME,
                amountPaise = 1_000L,
                originalExpenseId = parentTxId,
                isLoanRepayment = false,
            ),
        )
        val loanRepayId = db1.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = foodCat.id,
                description = "Loan Repayment: Bike Loan",
                amountPaise = 4_000L,
                originalExpenseId = loanId,
                isLoanRepayment = true,
            ),
        )
        db1.cardPayments().insert(
            CardPaymentEntity(
                cardAccountId = cardId,
                sourceAccountId = 0L,
                amountPaise = 2_500L,
                dateEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                transactionId = null,
            ),
        )
        db1.recurringTransactions().insert(
            RecurringTransactionEntity(
                description = "Shared Flat",
                amountPaise = 6_000L,
                categoryId = foodCat.id,
                accountId = bankId,
                startDateEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                nextOccurrenceEpochDay = TestFixtures.FIXED_EPOCH_DAY,
                isShared = true,
                sharedWith = "Kavya, Dev",
            ),
        )

        val validJson = BackupRepository(db1).export()
        val jsonObj = JSONObject(validJson).apply {
            // Inject an invalid non-loan originalExpenseId pointing to loanId -> must be nulled on restore
            val txs = getJSONArray("transactions")
            txs.put(
                JSONObject().apply {
                    put("id", 9001L)
                    put("date", TestFixtures.FIXED_EPOCH_DAY)
                    put("description", "Dangling Orig")
                    put("amount", 500L)
                    put("category", foodCat.id)
                    put("account", bankId)
                    put("type", "EXPENSE")
                    put("shared", false)
                    put("originalExpenseId", 77777L)
                    put("isLoanRepayment", false)
                },
            )
            // Duplicate normalized people name in backup JSON must not fail v28 restore
            getJSONArray("people").put(JSONObject().apply { put("id", 801L); put("name", "  Kavya  "); put("active", true) })
            getJSONArray("people").put(JSONObject().apply { put("id", 802L); put("name", "kavya"); put("active", true) })
        }

        // Concurrency test: cancelSyncWorkBeforeRestore runs before syncMutex lock, restore waits until lock released
        val coordinator = RecordingSyncCoordinator(enabled = true)
        SyncCoordinatorProvider.set(coordinator)
        try {
            val db2 = FakeSpendTrackDatabase()
            db2.accounts().insert(TestFixtures.account(name = "PreExisting", syncId = "pre-exist"))
            db2.syncMetadata().upsert(SyncMetadataEntity("accounts", 999L, 999L))

            val cancelStarted = CompletableDeferred<Unit>()
            val repo = BackupRepository(
                database = db2,
                cancelSyncWorkBeforeRestore = {
                    coordinator.cancelAll()
                    cancelStarted.complete(Unit)
                },
            )
            SyncExecutionLock.mutex.lock()
            val restoreJob = try {
                async { repo.restore(jsonObj.toString(2)) }.also {
                    cancelStarted.await()
                    assertFalse(it.isCompleted)
                    assertEquals("PreExisting", db2.accounts().observeAll().first().single().name)
                    assertEquals(999L, db2.syncMetadata().getByTable("accounts")?.lastServerUpdatedAt)
                }
            } finally {
                SyncExecutionLock.mutex.unlock()
            }
            restoreJob.await()

            assertTrue(coordinator.cancelCalls >= 1)
            assertTrue(coordinator.periodicChecks >= 1)
            assertTrue(db2.syncMetadata().getAll().isEmpty())
            assertEquals(2, db2.accounts().observeAll().first().size)
            assertEquals(1, db2.cardPayments().observeAll().first().size)
            assertEquals(0L, db2.cardPayments().observeAll().first().single().sourceAccountId)

            val restoredTxs = db2.transactions().observeAll().first().associateBy { it.id }
            assertEquals(parentTxId, restoredTxs.getValue(childTxId).originalExpenseId)
            assertEquals(loanId, restoredTxs.getValue(loanRepayId).originalExpenseId)
            assertNull(restoredTxs.getValue(9001L).originalExpenseId)

            val restoredPeopleNames = db2.people().observeAll().first().map { it.normalizedName }.toSet()
            assertTrue("kavya" in restoredPeopleNames)
            assertTrue("dev" in restoredPeopleNames)

            // Reject negative pending transaction amount
            val negPending = JSONObject(validJson).apply {
                put(
                    "pendingTransactions",
                    JSONArray().put(
                        JSONObject().apply {
                            put("id", 50L)
                            put("postedAt", 100L)
                            put("amount", -500L)
                            put("type", "EXPENSE")
                            put("status", "PENDING")
                        },
                    ),
                )
            }.toString()
            assertTrue(runCatching { repo.restore(negPending) }.exceptionOrNull() is IllegalArgumentException)

            // Reject unknown enum without wiping existing DB state
            val badEnum = JSONObject(validJson).apply {
                put(
                    "owed",
                    JSONArray().put(
                        JSONObject().apply {
                            put("id", 71L)
                            put("person", "Alex")
                            put("amount", 100L)
                            put("direction", "MYSTERY_DIRECTION")
                        },
                    ),
                )
            }.toString()
            assertTrue(runCatching { repo.restore(badEnum) }.exceptionOrNull() is SyncInvalidEnumException)
            // Previous valid state preserved intact when enum validation rejected restore
            assertEquals(2, db2.accounts().observeAll().first().size)
        } finally {
            SyncCoordinatorProvider.reset()
        }
    }

    @Test
    fun dailyBackupManager_rethrowsCancellationAndLeavesNoTempArtifacts() = runTest {
        val dir = tempFolder.newFolder("atomic_backups")
        val db = FakeSpendTrackDatabase()
        TestFixtures.seedStandardCategories(db)
        db.accounts().insert(TestFixtures.account(name = "Wallet"))

        val cancelledJob = kotlinx.coroutines.Job().apply { cancel(CancellationException("test cancel")) }
        var caughtCancel: Throwable? = null
        try {
            kotlinx.coroutines.withContext(cancelledJob) {
                DailyBackupManager.performDailyBackup(
                    context = null,
                    database = db,
                    today = LocalDate.of(2026, 12, 9),
                    customBackupDir = dir,
                )
            }
        } catch (c: CancellationException) {
            caughtCancel = c
        }
        assertTrue(caughtCancel is CancellationException)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }
}
