package com.spendtrack.app.data.backup

import com.spendtrack.app.data.backup.PortableRecoveryFixtures.bank
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.current
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.date
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.draft
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.identity
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.pending
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.populated
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.read
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.reserve
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.seedRestoreCursor
import com.spendtrack.app.data.backup.PortableRecoveryFixtures.transaction
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.notifications.DraftActionExecutor
import com.spendtrack.app.notifications.DraftActionOutcome
import com.spendtrack.app.notifications.DraftActionReceiver
import com.spendtrack.app.notifications.NotificationDraftRepository
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.engine.SyncEngine
import com.spendtrack.app.sync.remote.AccountRemoteDto
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.FakeSyncRemoteTransport
import com.spendtrack.app.testutil.RecordingSyncCoordinator
import com.spendtrack.app.testutil.TestSyncEnvironment
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PortableRecoveryTest {
    @get:Rule val temp = TemporaryFolder()

    @Before
    fun isolateSync() = SyncCoordinatorProvider.reset()

    @After
    fun resetSync() = SyncCoordinatorProvider.reset()

    @Test
    fun control_currentV1PreservesThePortableGraph() = runTest {
        val original = current()
        val restored = FakeSpendTrackDatabase()
        BackupRepository(restored).restore(original.toString())
        assertEquals(Json.parseToJsonElement(original.toString()),
            Json.parseToJsonElement(BackupRepository(restored).export()))
        assertEquals(transaction, restored.owed().getAll().single().sourceTransactionId)
        assertEquals(transaction, restored.recurringOccurrences().getAll().single().transactionId)
        assertEquals("draft-Recovered", restored.pendingTransactions().getById(draft)?.notificationKey)
    }

    @Test
    fun control_historicalV1WritersRemainSupported() = runTest {
        for (tag in listOf("2f603a4", "v2.0", "v2.1", "v2.5.0", "v2.6.0")) {
            val db = populated()
            BackupRepository(db).restore(read(tag))
            val account = db.accounts().getAll().single()
            assertEquals(tag, 41L, account.id)
            assertEquals(tag, 15_000L, account.balancePaise)
            assertEquals(tag, "DAILY", account.interestCalculationMethod)
            assertTrue(tag, account.syncId.isNotBlank())
            if (tag == "v2.6.0") {
                assertEquals("00000000-0000-4000-8000-000000000041", account.syncId)
            }
            assertTrue(tag, db.transactions().getAll().isEmpty())
        }
    }

    @Test
    fun control_explicitEmptyBackupCanReplaceAPopulatedLedger() = runTest {
        val db = populated().apply { seedRestoreCursor() }
        BackupRepository(db).restore(read("empty"))
        assertEquals(Json.parseToJsonElement(read("empty")),
            Json.parseToJsonElement(BackupRepository(db).export()))
        assertTrue(db.syncMetadata().getAll().isEmpty())
    }

    @Test
    fun control_malformedTruncatedUnsupportedAndMistypedRowsLeaveStateUnchanged() = runTest {
        val valid = current()
        val text = valid.toString()
        val invalid = mapOf(
            "malformed" to "not JSON",
            "truncated" to text.dropLast(1),
            "format" to JSONObject(text).put("format", "other-format").toString(),
            "version" to JSONObject(text).put("version", 2).toString(),
            "row type" to JSONObject(text).put("transactions", JSONArray().put(42)).toString(),
        )
        for ((name, payload) in invalid) assertRejectedUnchanged(name, payload)
    }

    @Test
    fun control_duplicateLocalPrimaryIdRejectsReplacement() = runTest {
        val root = current()
        val accounts = root.getJSONArray("accounts")
        accounts.put(JSONObject(accounts.getJSONObject(0).toString()).put("syncId", identity(100)))
        assertRejectedUnchanged("duplicate account primary ID", root.toString())
    }

    @Test
    fun sw02_duplicateSyncIdentityCannotSilentlyChangeAccountIdentity() = runTest {
        val root = current()
        val accounts = root.getJSONArray("accounts")
        accounts.getJSONObject(1).put("syncId", accounts.getJSONObject(0).getString("syncId"))
        assertRejectedUnchanged("duplicate account sync ID", root.toString())
    }

    @Test
    fun control_insertionFailureAfterReplacementBeginsRollsBackFakeDatabase() = runTest {
        val db = populated().apply { seedRestoreCursor() }
        val before = db.captureSnapshot()
        val candidate = current()
        val candidateAccounts = candidate.getJSONArray("accounts")
        (0 until candidateAccounts.length()).map(candidateAccounts::getJSONObject)
            .single { it.getLong("id") == bank }.put("name", "Replacement wallet")
        db.beforeTransactionInsert = {
            assertTrue(db.inTransaction())
            assertEquals("Replacement wallet", db.accountsList.first { account -> account.id == bank }.name)
            assertTrue(db.owedList.isEmpty())
            assertTrue(db.metadataStore.isEmpty())
            throw InjectedInsertFailure()
        }

        val failure = runCatching { BackupRepository(db).restore(candidate.toString()) }.exceptionOrNull()
        assertEquals(before, db.captureSnapshot())
        assertTrue("Expected injected failure, got $failure", failure is InjectedInsertFailure)
    }

    @Test
    fun sw02_headerOnlyReplacementLeavesAllRowsUnchanged() = runTest {
        assertRejectedUnchanged("header only", read("header-only"))
    }

    @Test
    fun sw02_missingRequiredCollectionLeavesAllRowsUnchanged() = runTest {
        val root = current().apply { remove("transactions") }
        assertRejectedUnchanged("missing transactions", root.toString())
    }

    @Test
    fun sw02_mistypedCollectionLeavesAllRowsUnchanged() = runTest {
        assertRejectedUnchanged("owed is an object", current().put("owed", JSONObject()).toString())
    }

    @Test
    fun sw02_invalidReferenceCannotSilentlyPruneExistingRelationships() = runTest {
        val root = current()
        root.getJSONArray("recurringOccurrences").getJSONObject(0).put("scheduleId", 999L)
        assertRejectedUnchanged("occurrence points to missing schedule", root.toString())
    }

    @Test
    fun ir01_transferScheduleOccurrenceAndPostingRoundTripTogether() = runTest {
        val original = populated(transfer = true)
        val text = BackupRepository(original).export()
        val target = FakeSpendTrackDatabase()
        BackupRepository(target).restore(text)
        val actual = JSONObject(BackupRepository(target).export())
        val exported = JSONObject(text)
        val posting = target.transactions().getById(transaction)
        assertNotNull("The already-posted transfer must survive with the same ID", posting)
        assertEquals(TransactionType.TRANSFER, posting!!.type)
        assertEquals(bank, posting.accountId)
        assertEquals(reserve, posting.destinationAccountId)
        val collections = listOf("recurringTransactions", "recurringOccurrences", "transactions")
        val counts = collections.map { actual.getJSONArray(it).length() }
        assertEquals("schedule/occurrence/posting counts", listOf(1, 1, 1), counts)
        for (key in collections) {
            assertEquals(key, Json.parseToJsonElement(exported.getJSONArray(key).toString()),
                Json.parseToJsonElement(actual.getJSONArray(key).toString()))
        }
        val schedule = target.recurringTransactions().getAll().single()
        val finance = FinanceRepository(target)
        assertEquals(1, finance.processDueRecurringTransactions(schedule.nextOccurrenceEpochDay))
        assertEquals(0, finance.processDueRecurringTransactions(schedule.nextOccurrenceEpochDay))
        assertEquals(2, target.recurringOccurrences().getAll().size)
    }

    @Test
    fun control_restoreByteBoundaryIsInclusiveAndCountsUtf8() = runTest {
        val limit = BackupRepository.MAX_BACKUP_BYTES.toInt()
        require(limit == 26_214_400)
        val prefix = read("empty").trimEnd().dropLast(1) + ",\"note\":\""
        val suffix = "\"}"
        for (size in listOf(limit - 1, limit, limit + 1)) {
            val padding = size - prefix.toByteArray().size - suffix.toByteArray().size
            val payload = prefix + "é".repeat(padding / 2) + "a".repeat(padding % 2) + suffix
            assertEquals(size, payload.toByteArray(Charsets.UTF_8).size)
            assertTrue(payload.length < limit)
            val db = FakeSpendTrackDatabase()
            val result = runCatching { BackupRepository(db).restore(payload) }
            if (size <= limit) result.getOrThrow()
            else assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("maximum allowed size"))
        }
    }

    @Test
    fun sw22_successfulDailyExportIsRecoverable() = runTest {
        val source = populated()
        PortableRecoveryFixtures.bulkExpenses(source, 50_000)
        val result = DailyBackupManager.performDailyBackup(null, source, date, temp.newFolder())
        verifyRecoveryOrCapacityRejection(result, source.transactions().getAll().size)
    }

    @Test
    fun sw22_retentionKeepsLastRecoverableBackupWhenReplacementExceedsCapacity() = runTest {
        val dir = temp.newFolder()
        val source = populated()
        val old = DailyBackupManager.performDailyBackup(
            null, source, date.minusDays(DailyBackupManager.RETENTION_DAYS + 1), dir,
        ).getOrThrow()
        val original = old.readBytes()
        val db = FakeSpendTrackDatabase()
        BackupRepository(db).restore(old.readText())
        assertEquals(listOf(transaction), db.transactions().getAll().map { it.id })

        // Two-byte characters make the new posting exceed 25 MiB without a quadratic fake insert.
        val tx = source.transactions().getById(transaction)!!
        source.transactions().update(tx.copy(description = "é".repeat(13_107_201)))
        val next = DailyBackupManager.performDailyBackup(null, source, date, dir)
        val newRecovery = recoveryFailure(next)
        assertTrue(
            "Prior recovery lost: oldExists=${old.exists()}, newBytes=${next.getOrNull()?.length()}, " +
                "newRestoreFailure=${newRecovery?.message}, writerFailure=${next.exceptionOrNull()?.message}",
            old.exists() || (next.isSuccess && newRecovery == null),
        )
        if (old.exists()) assertArrayEquals(original, old.readBytes())
    }

    @Test
    fun sw04_postRestoreScheduledSyncKeepsRemoteRowsOutUntilExplicitRejoin() = runTest {
        val coordinator = RecordingSyncCoordinator(enabled = true)
        SyncCoordinatorProvider.set(coordinator)
        val db = populated().apply { seedRestoreCursor() }
        val source = populated()
        source.accounts().getAll().forEach {
            source.accounts().update(it.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 9_000L))
        }
        source.seedRestoreCursor()
        val env = TestSyncEnvironment(userId = "synthetic-owner", lastSyncedUserId = "synthetic-owner")
        val transport = FakeSyncRemoteTransport().apply {
            seedRemote(SyncTables.ACCOUNTS, AccountRemoteDto(
                syncId = identity(900), userId = "synthetic-owner", name = "Remote only",
                balancePaise = 33_000, updatedAt = 100L, serverUpdatedAt = 100L,
            ))
        }
        BackupRepository(db, cancelSyncWorkBeforeRestore = { coordinator.cancelAll() })
            .restore(BackupRepository(source).export())
        assertEquals(setOf(identity(bank), identity(reserve)), db.accounts().getAll().map { it.syncId }.toSet())
        val evidence = "cancel=${coordinator.cancelCalls}, reschedule=${coordinator.periodicChecks}, " +
            "metadata=${db.syncMetadata().getAll()}, initialPull=${env.initialPullCompleted}, " +
            "rowStatus=${db.accounts().getAll().map { it.syncStatus }}"
        // Exercise the worker's engine path as a normal periodic invocation when scheduled by restore.
        val outcome = if (coordinator.periodicChecks > 0) SyncEngine(db, transport, env, clock = { 10_000L }).syncNow()
            else null
        assertEquals(
            "$evidence; outcome=$outcome; remote pulls=${transport.pullCalls.size}; pushes=${transport.upsertCalls.size}",
            setOf(identity(bank), identity(reserve)), db.accounts().getAll().map { it.syncId }.toSet(),
        )
        assertTrue("Unreviewed restore reached the transport: $outcome", transport.pullCalls.isEmpty())
        assertTrue(transport.upsertCalls.isEmpty())
    }

    @Test
    fun ir13_queuedSaveCannotApproveDifferentRestoredDraftWithSameLocalId() = runTest {
        val db = populated()
        val original = pending("Before restore")
        db.pendingTransactions().update(original)
        val queuedId = original.id
        BackupRepository(db).restore(current().toString())
        val replacement = db.pendingTransactions().getById(queuedId)!!
        assertNotEquals(original.notificationKey, replacement.notificationKey)
        assertEquals(PendingTransactionStatus.PENDING, replacement.status)
        val before = db.captureSnapshot()

        val outcome = DraftActionExecutor.execute(
            DraftActionReceiver.ACTION_SAVE_DRAFT, queuedId, NotificationDraftRepository(db),
        )
        val after = db.captureSnapshot()
        assertEquals(
            "old=${original.notificationKey}, restored=${replacement.notificationKey}, outcome=$outcome, " +
                "status=${after.pendingTransactions.single().status}, " +
                "wallet=${before.accounts.single { it.id == bank }.balancePaise}→${after.accounts.single { it.id == bank }.balancePaise}, " +
                "transactions=${before.transactions.map { it.id }}→${after.transactions.map { it.id }}",
            listOf(true, DraftActionOutcome.AlreadyHandledOrIgnored), listOf(before == after, outcome),
        )
    }

    private suspend fun assertRejectedUnchanged(name: String, text: String) {
        val db = populated().apply { seedRestoreCursor() }
        val before = db.captureSnapshot()
        val result = runCatching { BackupRepository(db).restore(text) }
        val after = db.captureSnapshot()
        val rejection = result.exceptionOrNull()
        val rejected = rejection is IllegalArgumentException || rejection is JSONException ||
            rejection is IllegalStateException
        val counts = listOf(after.accounts.size, after.transactions.size, after.owed.size, after.categories.size,
            after.recurringTransactions.size, after.recurringOccurrences.size, after.budgets.size,
            after.people.size, after.pendingTransactions.size, after.metadata.size)
        assertEquals(
            "$name: accepted=${result.isSuccess}, rejection=$rejection, post-rows(account/tx/owed/category/schedule/occurrence/" +
                "budget/person/draft/metadata)=$counts",
            listOf(true, true), listOf(rejected, before == after),
        )
    }

    private suspend fun verifyRecoveryOrCapacityRejection(result: Result<java.io.File>, expectedRows: Int) {
        val file = result.getOrElse {
            assertTrue("Unexpected writer failure: $it", it.message.orEmpty().contains("size", ignoreCase = true))
            return
        }
        val db = FakeSpendTrackDatabase()
        val failure = runCatching { BackupRepository(db).restore(file.readText()) }.exceptionOrNull()
        assertNull("Writer reported success at ${file.length()} UTF-8 bytes, but restore rejected it: $failure", failure)
        assertEquals(expectedRows, db.transactions().getAll().size)
    }

    private suspend fun recoveryFailure(result: Result<java.io.File>): Throwable? =
        result.getOrNull()?.let { file ->
            runCatching { BackupRepository(FakeSpendTrackDatabase()).restore(file.readText()) }.exceptionOrNull()
        }

    private class InjectedInsertFailure : RuntimeException()
}
