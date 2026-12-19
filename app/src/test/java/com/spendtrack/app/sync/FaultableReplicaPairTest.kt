package com.spendtrack.app.sync

import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.data.repository.SettlementCommand
import com.spendtrack.app.data.repository.SettlementReversedException
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.sync.engine.SyncOutcome
import com.spendtrack.app.sync.engine.SyncRuntimeStatus
import com.spendtrack.app.sync.remote.*
import com.spendtrack.app.testutil.*
import com.spendtrack.app.ui.ledger.SettlementRetryTokenCache
import com.spendtrack.app.ui.ledger.SettlementSubmissionFingerprint
import com.spendtrack.app.ui.transactions.inferInitialSplitDetails
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/**
 * TEST-05 faultable replica pair and Astra Phase 4.3C identity/command counterexamples.
 *
 * Passing tests establish harness integrity, pagination/ack boundaries, and existing FIN-01/02/26
 * protections. Expected-red counterexamples assert the TRUE invariant and remain red until the
 * controlling implementation batch is separately authorized.
 */
class FaultableReplicaPairTest {
    private val day = LocalDate.of(2026, 11, 5).toEpochDay()

    @Before
    fun setUp() {
        SyncCoordinatorProvider.reset()
        SyncRuntimeStatus.reset()
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
        SyncRuntimeStatus.reset()
    }

    // --- Harness integrity and positive controls ---

    @Test
    fun control_harnessDistinguishesMissingIdentityFromCleanSync() = runTest {
        val pair = FaultableReplicaPair()
        pair.transport.seedVisible(
            SyncTables.PEOPLE,
            PersonRemoteDto(syncId = "p-expected-1", userId = "u1", name = "Ava", normalizedName = "ava", updatedAt = 10L, serverUpdatedAt = 110L),
            PersonRemoteDto(syncId = "p-expected-2", userId = "u1", name = "Ben", normalizedName = "ben", updatedAt = 11L, serverUpdatedAt = 111L),
        )
        val outcome = pair.syncB()
        assertTrue(outcome is SyncOutcome.Success)

        val snap = pair.snapshotB()
        assertTrue(snap.missingActiveIdentities(mapOf(SyncTables.PEOPLE to setOf("p-expected-1", "p-expected-2"))).isEmpty())
        val missingCheck = snap.missingActiveIdentities(
            mapOf(SyncTables.PEOPLE to setOf("p-expected-1", "p-expected-2", "p-missing-3")),
        )
        assertEquals(mapOf(SyncTables.PEOPLE to setOf("p-missing-3")), missingCheck)
        assertEquals("u1", snap.activeUserId)
        assertEquals(111L, snap.cursors[SyncTables.PEOPLE])
        assertTrue(snap.dirtySyncIds[SyncTables.PEOPLE].orEmpty().isEmpty())
        assertTrue(pair.transport.events.any { it.replica == "B" && it.kind == "PULL_RESP" && it.table == SyncTables.PEOPLE })
    }

    @Test
    fun control_pageSizes_499_500_501_preserveAllIdentitiesAndAdvanceCursorIdempotently() = runTest {
        for (size in listOf(499, 500, 501)) {
            val pair = FaultableReplicaPair()
            val expectedIds = (1..size).map { "p-${it.toString().padStart(4, '0')}" }.toSet()
            val dtos = (1..size).map { i ->
                PersonRemoteDto(
                    syncId = "p-${i.toString().padStart(4, '0')}",
                    userId = "u1",
                    name = "Person $i",
                    normalizedName = "person $i",
                    updatedAt = 100L + i,
                    serverUpdatedAt = 100L + i,
                )
            }.toTypedArray()
            pair.transport.seedVisible(SyncTables.PEOPLE, *dtos)

            assertTrue("size=$size first pull", pair.syncB() is SyncOutcome.Success)
            val afterFirst = pair.snapshotB()
            assertTrue("size=$size missing=${afterFirst.missingActiveIdentities(mapOf(SyncTables.PEOPLE to expectedIds))}",
                afterFirst.missingActiveIdentities(mapOf(SyncTables.PEOPLE to expectedIds)).isEmpty())
            assertEquals("size=$size cursor", 100L + size, afterFirst.cursors[SyncTables.PEOPLE])
            assertTrue("size=$size dirty", afterFirst.dirtySyncIds[SyncTables.PEOPLE].orEmpty().isEmpty())

            // Second clean pass moves no identities and leaves server untouched.
            val beforeEvents = pair.transport.events.size
            assertTrue("size=$size second pull", pair.syncB() is SyncOutcome.Success)
            val afterSecond = pair.snapshotB()
            assertEquals(afterFirst.activeSyncIds[SyncTables.PEOPLE], afterSecond.activeSyncIds[SyncTables.PEOPLE])
            assertEquals(afterFirst.cursors[SyncTables.PEOPLE], afterSecond.cursors[SyncTables.PEOPLE])
            assertTrue(pair.transport.events.drop(beforeEvents).none { it.kind == "PUSH_REQ" })
        }
    }

    @Test
    fun control_partialAcknowledgement_retainsUnackedDirtyRowsAndConvergesOnRetry() = runTest {
        val pair = FaultableReplicaPair()
        val p1 = pair.replicaA.people().insert(PersonEntity(name = "Ava", normalizedName = "ava", syncId = "p-1", syncStatus = SyncStatus.PENDING_CREATE, updatedAt = 200L))
        val p2 = pair.replicaA.people().insert(PersonEntity(name = "Ben", normalizedName = "ben", syncId = "p-2", syncStatus = SyncStatus.PENDING_CREATE, updatedAt = 201L))
        assertTrue(p1 > 0 && p2 > 0)

        // Omit acknowledgement for the second row even though server wrote both rows.
        pair.transport.ackFilter = { _, table, row, _ -> !(table == SyncTables.PEOPLE && row.syncId == "p-2") }
        val first = pair.syncA()
        val mid = pair.snapshotA()
        assertTrue("partial ack must keep p-2 dirty (first=$first, dirty=${mid.dirtySyncIds[SyncTables.PEOPLE]})",
            "p-2" in mid.dirtySyncIds[SyncTables.PEOPLE].orEmpty())
        assertFalse("p-1 acked must be clean", "p-1" in mid.dirtySyncIds[SyncTables.PEOPLE].orEmpty())
        assertTrue(pair.transport.events.any { it.kind == "PARTIAL_ACK" && it.table == SyncTables.PEOPLE })

        pair.transport.ackFilter = null
        assertTrue(pair.syncA() is SyncOutcome.Success)
        assertTrue(pair.snapshotA().dirtySyncIds[SyncTables.PEOPLE].orEmpty().isEmpty())
        assertTrue(pair.syncB() is SyncOutcome.Success)
        assertEquals(setOf("p-1", "p-2"), pair.snapshotB().activeSyncIds[SyncTables.PEOPLE])
    }

    @Test
    fun control_fin01_savedCommandReplayAndReversal_preserveSingleReceipt() = runTest {
        val db = FakeSpendTrackDatabase()
        val repo = FinanceRepository(db)
        db.accounts().insert(AccountEntity(1, "Bank", balancePaise = 100_000, syncId = "acc-1"))
        db.people().insert(PersonEntity(1, "Ava", "ava", syncId = "p-1"))
        db.owed().insert(OwedEntity(1, "Ava", amountPaise = 4_000, originalAmountPaise = 4_000, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day, syncId = "o-1"))

        val oracle = MoneyOracle(Paise(bank = 100_000, due = 4_000))
        val cache = SettlementRetryTokenCache()
        val fp = SettlementSubmissionFingerprint(SettlementTarget.Person("ava"), OwedDirection.OWED_TO_ME, 1_000, 1, 100_000, 4_000, false)
        val cmd = cache.commandFor(fp, day + 1)
        cache.markAttemptDispatched()
        val first = repo.confirmSettlement(cmd)
        val expectedOne = oracle.post("r1", Paise.settlement(1_000))

        // Changed intent while uncertain is refused.
        for (bad in listOf(
            fp.copy(amountPaise = 999),
            fp.copy(accountId = 2),
            fp.copy(direction = OwedDirection.I_OWE),
            fp.copy(roundOff = true),
            fp.copy(target = SettlementTarget.Owed(1)),
        )) {
            assertTrue(runCatching { cache.commandFor(bad, day + 2) }.exceptionOrNull() is IllegalStateException)
        }

        // Intact saver across day change and refreshed balances replays receipt 1 exactly once.
        val restored = SettlementRetryTokenCache.restoreState(cache.saveState())
        val replayCmd = restored.commandFor(fp.copy(accountBalancePaise = 101_000, pendingAmountPaise = 3_000), day + 2)
        val replay = repo.confirmSettlement(replayCmd)
        assertEquals(first.cashTransactionId, replay.cashTransactionId)
        assertEquals(expectedOne.bank, db.accounts().getById(1)!!.balancePaise)
        assertEquals(expectedOne.due, db.owed().getById(1)!!.amountPaise)
        assertEquals(1, db.settlementAllocations().getAll().size)

        // Deliberate second equal receipt creates receipt 2 -> 102,000 / 2,000.
        restored.clear()
        val secondCmd = restored.commandFor(fp.copy(accountBalancePaise = 101_000, pendingAmountPaise = 3_000), day + 2)
        val second = repo.confirmSettlement(secondCmd)
        assertNotEquals(first.cashTransactionId, second.cashTransactionId)
        val expectedTwo = oracle.post("r2", Paise.settlement(1_000))
        assertEquals(expectedTwo.bank, db.accounts().getById(1)!!.balancePaise)
        assertEquals(expectedTwo.due, db.owed().getById(1)!!.amountPaise)
        assertEquals(2, db.settlementAllocations().getAll().size)

        // Reverse receipt 1 and refuse its replay.
        repo.deleteTransaction(first.cashTransactionId!!)
        val expectedReversed = oracle.reverse("r1")
        assertEquals(expectedReversed.bank, db.accounts().getById(1)!!.balancePaise)
        assertEquals(expectedReversed.due, db.owed().getById(1)!!.amountPaise)
        assertTrue(runCatching { repo.confirmSettlement(cmd) }.exceptionOrNull() is SettlementReversedException)
        assertEquals(1, db.settlementAllocations().getAll().size)
    }

    @Test
    fun control_fin02_and_fin26_preserveNonCashProvenanceAndCarryForwardAcrossReplicaPair() = runTest {
        SyncCoordinatorProvider.set(RecordingSyncCoordinator(enabled = true))
        val pair = FaultableReplicaPair()
        val cats = TestFixtures.seedStandardCategories(pair.replicaA, syncStatus = SyncStatus.PENDING_CREATE)
        val foodId = cats.getValue("default_expense_food_dining").id
        val bankId = pair.replicaA.accounts().insert(TestFixtures.account(name = "Bank", balancePaise = 100_000))
        val repoA = FinanceRepository(pair.replicaA)
        pair.replicaA.people().insert(PersonEntity(1, "Rowan", "rowan", syncId = "p-rowan"))

        // FIN-02: excluded non-cash receipt linked to shared source leaves bank untouched.
        val dinnerId = repoA.addTransaction(
            TestFixtures.tx(accountId = bankId, categoryId = foodId, dateEpochDay = day, amountPaise = 6_000, isShared = true, mySharePaise = 2_000, sharedWith = "Rowan"),
        )
        val cashAfterDinner = pair.replicaA.accounts().getById(bankId)!!.balancePaise
        val nonCashId = repoA.addTransaction(
            TestFixtures.tx(accountId = bankId, categoryId = 0, type = TransactionType.INCOME, dateEpochDay = day + 1, amountPaise = 1_000, isExcludedFromCalculations = true, keepInAccountBalance = false),
        )
        val owedDinnerId = pair.replicaA.owed().getBySourceTransactionId(dinnerId).single().id
        repoA.linkTransactionToSettlement(nonCashId, 1, excludeFromCalculations = true)
        assertEquals(cashAfterDinner, pair.replicaA.accounts().getById(bankId)!!.balancePaise)
        assertFalse(pair.replicaA.settlementAllocations().getByTransactionId(nonCashId).single().affectedAccountBalance)
        assertEquals(3_000L, pair.replicaA.owed().getById(owedDinnerId)!!.amountPaise)

        // FIN-26: overpayment carry-forward then net settlement on top of clean balance.
        val extraOwed1 = repoA.addOwed(OwedEntity(personName = "Rowan", amountPaise = 2_050, originalAmountPaise = 2_050, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day))
        assertTrue(extraOwed1 > 0L)
        val cashBeforePay = pair.replicaA.accounts().getById(bankId)!!.balancePaise
        val linkedCash = repoA.addTransaction(TestFixtures.tx(accountId = bankId, categoryId = 0, type = TransactionType.INCOME, dateEpochDay = day + 1, amountPaise = 10_000))
        repoA.linkTransactionToSettlement(linkedCash, 1, excludeFromCalculations = true)
        assertEquals(cashBeforePay + 10_000L, pair.replicaA.accounts().getById(bankId)!!.balancePaise)
        assertEquals(-4_950L, pair.snapshotA().signedDuePaise)

        repoA.addOwed(OwedEntity(personName = "Rowan", amountPaise = 10_000, originalAmountPaise = 10_000, direction = OwedDirection.I_OWE, dateEpochDay = day + 1))
        repoA.addOwed(OwedEntity(personName = "Rowan", amountPaise = 70_000, originalAmountPaise = 70_000, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day + 1))
        assertEquals(55_050L, pair.snapshotA().signedDuePaise)
        repoA.settlePersonNet("rowan", 55_050L, bankId, day + 2)
        assertEquals(cashBeforePay + 65_050L, pair.replicaA.accounts().getById(bankId)!!.balancePaise)
        assertEquals(0L, pair.snapshotA().signedDuePaise)

        // Sync A -> B and confirm both replicas agree on exact balances, non-cash allocation flag, and zero due.
        assertTrue(pair.syncA() is SyncOutcome.Success)
        assertTrue(pair.syncB() is SyncOutcome.Success)
        val snapA = pair.snapshotA()
        val snapB = pair.snapshotB()
        assertEquals(snapA.accountBalancesPaise, snapB.accountBalancesPaise)
        assertEquals(0L, snapB.signedDuePaise)
        assertEquals(snapA.allocationAppliedBySyncId, snapB.allocationAppliedBySyncId)
        val nonCashSyncId = pair.replicaA.settlementAllocations().getByTransactionId(nonCashId).single().syncId
        assertFalse(pair.replicaB.syncQueries().getSettlementAllocationBySyncId(nonCashSyncId)!!.affectedAccountBalance)
    }

    @Test
    fun control_uninterruptedSw01Baseline_recordsIndependentRowsAndObservedBalances() = runTest {
        // Documents §5 uninterrupted baseline: both rows survive, current LWW gives 7,000 when remote
        // edits at 150 (local wins) and 8,000 when remote edits at 250 (remote wins).
        for (remoteUpdatedAt in listOf(150L, 250L)) {
            val pair = seedSw01Pair(remoteUpdatedAt = remoteUpdatedAt)
            assertTrue(pair.syncA() is SyncOutcome.Success)
            val snap = pair.snapshotA()
            val expectedTxIds = setOf("tx-local-1000", "tx-remote-2000")
            assertTrue(snap.missingActiveIdentities(mapOf(SyncTables.TRANSACTIONS to expectedTxIds)).isEmpty())
            val observedBank = snap.accountBalancesPaise.getValue("acc-shared")
            if (remoteUpdatedAt == 150L) {
                assertEquals(7_000L, observedBank)
            } else {
                // Keep exact baseline observation documented; the true invariant is asserted in the red test below.
                assertEquals(8_000L, observedBank)
            }
        }
    }

    // --- Expected-red counterexamples (assert the TRUE invariant!) ---

    @Test
    fun sw01_ir06_interruptedPullAfterAccountPage_mustConvergeTo7000WithBothExpenses() = runTest {
        val pair = seedSw01Pair(remoteUpdatedAt = 150L)
        pair.transport.onPullPage = { replica, table, _, _, _, _ ->
            if (replica == "A" && table == SyncTables.TRANSACTIONS) {
                throw IllegalStateException("Simulated transient pull interruption after account page commit")
            }
        }
        val first = pair.syncA()
        assertTrue("Expected RetryableFailure, got $first", first is SyncOutcome.RetryableFailure)
        val mid = pair.snapshotA()
        assertTrue("Account cursor committed before interruption", mid.cursors[SyncTables.ACCOUNTS] != null)

        pair.transport.onPullPage = null
        val second = pair.syncA()
        assertTrue("Expected Success on retry, got $second", second is SyncOutcome.Success)
        val finalSnap = pair.snapshotA()
        val bothTxIds = setOf("tx-local-1000", "tx-remote-2000")
        assertTrue(
            "Both expense rows must survive retry, missing=${finalSnap.missingActiveIdentities(mapOf(SyncTables.TRANSACTIONS to bothTxIds))}",
            finalSnap.missingActiveIdentities(mapOf(SyncTables.TRANSACTIONS to bothTxIds)).isEmpty(),
        )
        val bank = finalSnap.accountBalancesPaise.getValue("acc-shared")
        assertEquals(
            "SW-01/IR-06 interrupted pull (remote updatedAt=150): opening 10,000 - 1,000 - 2,000 = 7,000; " +
                "observed bank=$bank, cursors=${finalSnap.cursors}, dirty=${finalSnap.dirtySyncIds}, events=${pair.transport.events.size}",
            7_000L,
            bank,
        )
    }

    @Test
    fun sw01_ir06_remoteWinnerAt250_mustStillConserveBothUncoveredDebitsTo7000() = runTest {
        val pair = seedSw01Pair(remoteUpdatedAt = 250L)
        assertTrue(pair.syncA() is SyncOutcome.Success)
        val snap = pair.snapshotA()
        assertTrue(snap.missingActiveIdentities(mapOf(SyncTables.TRANSACTIONS to setOf("tx-local-1000", "tx-remote-2000"))).isEmpty())
        val bank = snap.accountBalancesPaise.getValue("acc-shared")
        assertEquals(
            "SW-01/IR-06 remote winner (updatedAt=250): both 1,000 and 2,000 debits are present; opening 10,000 -> 7,000; " +
                "observed bank=$bank, remoteBalance=${(pair.transport.visibleRows[SyncTables.ACCOUNTS]?.get("acc-shared") as AccountRemoteDto).balancePaise}",
            7_000L,
            bank,
        )
    }

    @Test
    fun sw05_delayedEarlierCommitBelowPersistedCursor_mustBeRecoveredOnNextSync() = runTest {
        val pair = FaultableReplicaPair()
        // Row at serverUpdatedAt=200 commits and is visible first, advancing B's cursor to 200.
        pair.transport.seedVisible(
            SyncTables.PEOPLE,
            PersonRemoteDto(syncId = "p-later", userId = "u1", name = "Later", normalizedName = "later", updatedAt = 200L, serverUpdatedAt = 200L),
        )
        // Earlier-stamped row at serverUpdatedAt=150 was in flight and not yet visible at pull time.
        pair.transport.stageHiddenCommit(
            SyncTables.PEOPLE,
            PersonRemoteDto(syncId = "p-delayed-earlier", userId = "u1", name = "Delayed", normalizedName = "delayed", updatedAt = 150L, serverUpdatedAt = 150L),
            committedServerTs = 150L,
        )
        assertTrue(pair.syncB() is SyncOutcome.Success)
        val cursorAfterFirst = pair.snapshotB().cursors[SyncTables.PEOPLE]
        assertEquals(200L, cursorAfterFirst)

        // Now the earlier-stamped row becomes visible on the server.
        assertEquals(1, pair.transport.revealHiddenCommits(SyncTables.PEOPLE))
        assertTrue(pair.syncB() is SyncOutcome.Success)
        val afterSecond = pair.snapshotB()
        val missing = afterSecond.missingActiveIdentities(mapOf(SyncTables.PEOPLE to setOf("p-later", "p-delayed-earlier")))
        assertTrue(
            "SW-05 delayed earlier commit (sts=150) became visible after cursor=$cursorAfterFirst; missing=$missing, " +
                "cursorNow=${afterSecond.cursors[SyncTables.PEOPLE]}",
            missing.isEmpty(),
        )
    }

    @Test
    fun control_sw05_equalStampAcross500RowPageBoundary_recoversAll501Identities() = runTest {
        val pair = FaultableReplicaPair()
        val expected = (1..501).map { "eq-${it.toString().padStart(4, '0')}" }.toSet()
        val rows = (1..501).map { i ->
            PersonRemoteDto(
                syncId = "eq-${i.toString().padStart(4, '0')}",
                userId = "u1",
                name = "Equal $i",
                normalizedName = "equal $i",
                updatedAt = 500L,
                serverUpdatedAt = 500L,
            )
        }.toTypedArray()
        pair.transport.seedVisible(SyncTables.PEOPLE, *rows)

        assertTrue(pair.syncB() is SyncOutcome.Success)
        val snap = pair.snapshotB()
        val missing = snap.missingActiveIdentities(mapOf(SyncTables.PEOPLE to expected))
        assertTrue("SW-05 equal-stamp 501 rows: missing=$missing cursor=${snap.cursors[SyncTables.PEOPLE]}", missing.isEmpty())
    }

    @Test
    fun sw05_equalStampLateRowWithSameServerTsAsCursor_mustBeRecoveredOnNextSync() = runTest {
        val pair = FaultableReplicaPair()
        pair.transport.seedVisible(
            SyncTables.PEOPLE,
            PersonRemoteDto(syncId = "p-a", userId = "u1", name = "First", normalizedName = "first", updatedAt = 500L, serverUpdatedAt = 500L),
        )
        assertTrue(pair.syncB() is SyncOutcome.Success)
        assertEquals(500L, pair.snapshotB().cursors[SyncTables.PEOPLE])

        // A second row commits with the exact same serverUpdatedAt=500 and syncId="p-z" (> "p-a").
        pair.transport.seedVisible(
            SyncTables.PEOPLE,
            PersonRemoteDto(syncId = "p-z", userId = "u1", name = "Late Equal Stamp", normalizedName = "late equal stamp", updatedAt = 500L, serverUpdatedAt = 500L),
        )
        assertTrue(pair.syncB() is SyncOutcome.Success)
        val snap = pair.snapshotB()
        val missing = snap.missingActiveIdentities(mapOf(SyncTables.PEOPLE to setOf("p-a", "p-z")))
        assertTrue("SW-05 late row sharing cursor sts=500: missing=$missing cursor=${snap.cursors[SyncTables.PEOPLE]}", missing.isEmpty())
    }

    @Test
    fun ir07_equalStampInFlightEdit_mustStayDirtyAndPushUpdatedPayload() = runTest {
        verifyIr07InFlightEdit(mode = "same-stamp", editedUpdatedAt = 500L)
    }

    @Test
    fun ir07_backwardClockInFlightEdit_mustStayDirtyAndPushUpdatedPayload() = runTest {
        verifyIr07InFlightEdit(mode = "backward-clock", editedUpdatedAt = 400L)
    }

    private suspend fun verifyIr07InFlightEdit(mode: String, editedUpdatedAt: Long) {
        val pair = FaultableReplicaPair()
        val cats = TestFixtures.seedStandardCategories(pair.replicaA, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L)
        val food = cats.getValue("default_expense_food_dining")
        val accId = pair.replicaA.accounts().insert(TestFixtures.account(name = "Bank", syncId = "acc-1", syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 100L))
        pair.transport.seedVisible(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(syncId = food.syncId, userId = "u1", name = food.name, externalKey = food.externalKey, updatedAt = 100L, serverUpdatedAt = 100L),
        )
        pair.transport.seedVisible(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-1", userId = "u1", name = "Bank", updatedAt = 100L, serverUpdatedAt = 100L),
        )
        val txId = pair.replicaA.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = food.id, description = "Original 100", amountPaise = 100L, syncStatus = SyncStatus.PENDING_CREATE, updatedAt = 500L)
                .copy(syncId = "tx-ir07"),
        )
        var mutated = false
        pair.transport.onBeforeUpsertAck = { _, table, _ ->
            if (!mutated && table == SyncTables.TRANSACTIONS) {
                mutated = true
                runBlocking {
                    val existing = pair.replicaA.transactions().getById(txId)!!
                    pair.replicaA.transactions().update(
                        existing.copy(description = "Edited 999 ($mode)", amountPaise = 999L, updatedAt = editedUpdatedAt, syncStatus = SyncStatus.PENDING_UPDATE),
                    )
                }
            }
        }
        assertTrue(pair.syncA() is SyncOutcome.Success)
        pair.transport.onBeforeUpsertAck = null
        val midTx = pair.replicaA.transactions().getById(txId)!!
        val midDirty = pair.snapshotA().dirtySyncIds[SyncTables.TRANSACTIONS].orEmpty()
        assertTrue(pair.syncA() is SyncOutcome.Success)
        val remote = pair.transport.visibleRows[SyncTables.TRANSACTIONS]?.get("tx-ir07") as TransactionRemoteDto
        assertEquals(
            "IR-07 ($mode, editUpdatedAt=$editedUpdatedAt vs sent=500): midStatus=${midTx.syncStatus}, midAmount=${midTx.amountPaise}, midDirty=$midDirty, remoteAmount=${remote.amountPaise}, remoteDesc=${remote.description}",
            999L,
            remote.amountPaise,
        )
        assertEquals("Edited 999 ($mode)", remote.description)
    }

    @Test
    fun fin03b_crossPageOriginalOnLaterPageAndReusedNameOnEarlierPage_500Boundary() = runTest {
        // Tests both arrival orders across 500-row page boundary:
        // original-on-later: newAva (reused "Ava") sits on page 1, original beaSyncId ("Bea M") sits on page 2.
        // Note: 500 fillers guarantee page 1 is full (size=500) before beaSyncId appears on page 2.
        val pair = FaultableReplicaPair(enforcePartialUniqueIndexes = true)
        val repoA = FinanceRepository(pair.replicaA)
        val avaIdA = repoA.createPerson("Ava")
        assertTrue(pair.syncA() is SyncOutcome.Success)
        assertTrue(pair.syncB() is SyncOutcome.Success)
        val originalSyncId = pair.replicaA.people().getById(avaIdA)!!.syncId
        val initialBId = pair.replicaB.people().getByNormalizedName("ava")!!.id

        repoA.renamePerson(avaIdA, "Bea")
        assertTrue(pair.syncA() is SyncOutcome.Success)
        val newAvaIdA = repoA.createPerson("Ava")
        val reusedSyncId = pair.replicaA.people().getById(newAvaIdA)!!.syncId
        assertTrue(pair.syncA() is SyncOutcome.Success)

        for (i in 1..500) repoA.createPerson("Filler $i")
        assertTrue(pair.syncA() is SyncOutcome.Success)
        repoA.renamePerson(avaIdA, "Bea M")
        assertTrue(pair.syncA() is SyncOutcome.Success)

        // Interrupt B right before page 2 so page 1 commits with reused "Ava" while originalSyncId is unseen.
        pair.transport.onPullPage = { replica, table, callIndex, _, _, _ ->
            if (replica == "B" && table == SyncTables.PEOPLE && callIndex == 2) {
                throw IllegalStateException("Interrupted before page 2")
            }
        }
        assertTrue(pair.syncB() is SyncOutcome.RetryableFailure)
        pair.transport.onPullPage = null
        val midB = pair.snapshotB()
        val midOrig = pair.replicaB.syncQueries().getPersonBySyncId(originalSyncId)
        val midReused = pair.replicaB.syncQueries().getPersonBySyncId(reusedSyncId)
        assertNotNull(
            "FIN-03B cross-page rename: original syncId=$originalSyncId disappeared after page 1; " +
                "midPeopleCount=${midB.activeSyncIds[SyncTables.PEOPLE]?.size}, reusedRow=${midReused?.id}/${midReused?.syncId}, " +
                "initialBId=$initialBId, cursor=${midB.cursors[SyncTables.PEOPLE]}",
            midOrig,
        )
        assertNotNull(midReused)
        assertEquals(initialBId, midOrig!!.id)
        assertNotEquals(midOrig.id, midReused!!.id)
    }

    @Test
    fun control_fin03b_reversedArrivalOrder_499_500_501_localPendingDeletionAndReplay_preserveDistinctIdentities() = runTest {
        for (fillerCount in listOf(499, 500, 501)) {
            val pair = FaultableReplicaPair(enforcePartialUniqueIndexes = true)
            val repoA = FinanceRepository(pair.replicaA)
            val repoB = FinanceRepository(pair.replicaB)
            val avaIdA = repoA.createPerson("Ava")
            assertTrue(pair.syncA() is SyncOutcome.Success)
            assertTrue(pair.syncB() is SyncOutcome.Success)
            val originalSyncId = pair.replicaA.people().getById(avaIdA)!!.syncId
            val originalBId = pair.replicaB.people().getByNormalizedName("ava")!!.id

            // Reversed order: original person's rename arrives on Page 1 BEFORE reused old name arrives on Page 2.
            repoA.renamePerson(avaIdA, "Bea")
            assertTrue(pair.syncA() is SyncOutcome.Success)
            for (i in 1..fillerCount) repoA.createPerson("Filler $i")
            assertTrue(pair.syncA() is SyncOutcome.Success)
            val newAvaIdA = repoA.createPerson("Ava")
            val reusedSyncId = pair.replicaA.people().getById(newAvaIdA)!!.syncId
            assertTrue(pair.syncA() is SyncOutcome.Success)

            // Add a local pending person on B to confirm local pending survives pull + replay.
            val localPendingIdB = repoB.createPerson("Local Pending")
            val localPendingSyncId = pair.replicaB.people().getById(localPendingIdB)!!.syncId

            assertTrue("filler=$fillerCount syncB", pair.syncB() is SyncOutcome.Success)
            val snapB = pair.snapshotB()
            assertEquals("filler=$fillerCount originalId", originalBId, pair.replicaB.syncQueries().getPersonBySyncId(originalSyncId)?.id)
            assertEquals("filler=$fillerCount originalName", "Bea", pair.replicaB.syncQueries().getPersonBySyncId(originalSyncId)?.name)
            assertEquals("filler=$fillerCount reusedName", "Ava", pair.replicaB.syncQueries().getPersonBySyncId(reusedSyncId)?.name)
            assertNotEquals(originalBId, pair.replicaB.syncQueries().getPersonBySyncId(reusedSyncId)?.id)
            assertTrue("filler=$fillerCount localPending", localPendingSyncId in snapB.activeSyncIds[SyncTables.PEOPLE].orEmpty())

            // Delete reused person on A, sync A -> B, verify tombstone and replay idempotency.
            repoA.deletePerson(newAvaIdA)
            assertTrue(pair.syncA() is SyncOutcome.Success)
            assertTrue(pair.syncB() is SyncOutcome.Success)
            val afterDelete = pair.snapshotB()
            assertTrue("filler=$fillerCount deleted tombstone", reusedSyncId in afterDelete.tombstonedSyncIds[SyncTables.PEOPLE].orEmpty())
            assertTrue("filler=$fillerCount original survives deletion", originalSyncId in afterDelete.activeSyncIds[SyncTables.PEOPLE].orEmpty())

            // Replay from cursor 0 must keep both distinct rows (Bea active, reused Ava tombstoned).
            pair.replicaB.syncMetadata().upsert(
                SyncMetadataEntity(tableName = SyncTables.PEOPLE, lastServerUpdatedAt = 0L, lastSyncedAtEpochMs = 20_000L),
            )
            assertTrue(pair.syncB() is SyncOutcome.Success)
            assertEquals("Bea", pair.replicaB.syncQueries().getPersonBySyncId(originalSyncId)?.name)
            assertNotNull(pair.replicaB.syncQueries().getPersonBySyncId(reusedSyncId)?.deletedAt)
        }
    }

    @Test
    fun fin03a_staleNormalizedNameCommandAfterRenameAndReuse_withMoneyOracle() = runTest {
        val db = FakeSpendTrackDatabase()
        val repo = FinanceRepository(db)
        db.accounts().insert(AccountEntity(1, "Bank", balancePaise = 4_000, syncId = "acc-1"))
        val avaId = repo.createPerson("Ava")
        val originalOwedId = repo.addOwed(OwedEntity(personName = "Ava", amountPaise = 4_000, originalAmountPaise = 4_000, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day))
        val oracle = MoneyOracle(Paise(bank = 4_000, due = 6_000))

        val staleCmd = SettlementCommand(SettlementTarget.Person("ava"), OwedDirection.OWED_TO_ME, 1_000, 1, dateEpochDay = day + 1)
        repo.renamePerson(avaId, "Bea")
        val newAvaId = repo.createPerson("Ava")
        assertNotEquals(avaId, newAvaId)
        val newAvaOwedId = repo.addOwed(OwedEntity(personName = "Ava", amountPaise = 2_000, originalAmountPaise = 2_000, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day + 1))

        val result = runCatching { repo.confirmSettlement(staleCmd) }
        val newAvaDueAfter = db.owed().getById(newAvaOwedId)!!.amountPaise
        val beaDueAfter = db.owed().getById(originalOwedId)!!.amountPaise
        val bankAfter = db.accounts().getById(1)!!.balancePaise
        assertEquals(
            "FIN-03A stale Person(\"ava\") command settled new Ava! outcome=$result, " +
                "newAvaDue=$newAvaDueAfter (expected 2000), beaDue=$beaDueAfter, bank=$bankAfter, oracle=${oracle.snapshot.totals}",
            2_000L,
            newAvaDueAfter,
        )
        assertEquals(0L, db.owed().getById(newAvaOwedId)!!.repaidAmountPaise)
    }

    @Test
    fun f15_lostCommandState_emptyTruncatedAndDiscard_mustNotCreateSecondReceipt() = runTest {
        // Exact Astra Phase 4.3C probeDeliveryMatrix fixture: bank=100,000, due=4,000, receipt=1,000.
        // True invariant: after a lost acknowledgement and retry of the same intent, cash must remain 101,000,
        // due must remain 3,000, and exactly 1 receipt/allocation must exist.
        val observations = mutableListOf<String>()
        var allConserved = true
        for (mode in listOf("empty", "truncated", "discard")) {
            val db = FakeSpendTrackDatabase()
            val repo = FinanceRepository(db)
            db.accounts().insert(AccountEntity(1, "Fixture bank", balancePaise = 100_000, syncId = "acc-1"))
            db.people().insert(PersonEntity(1, "Fixture Rowan", "fixture rowan", syncId = "p-1"))
            db.owed().insert(OwedEntity(1, "Fixture Rowan", amountPaise = 4_000, originalAmountPaise = 4_000, direction = OwedDirection.OWED_TO_ME, dateEpochDay = day, syncId = "o-1"))

            val cache = SettlementRetryTokenCache()
            val fp = SettlementSubmissionFingerprint(SettlementTarget.Person("fixture rowan"), OwedDirection.OWED_TO_ME, 1_000, 1, 100_000, 4_000, false)
            val firstCmd = cache.commandFor(fp, day + 1)
            cache.markAttemptDispatched()
            repo.confirmSettlement(firstCmd)
            assertEquals(101_000L, db.accounts().getById(1)!!.balancePaise)
            assertEquals(3_000L, db.owed().getById(1)!!.amountPaise)

            val saved = cache.saveState()
            val restored = SettlementRetryTokenCache.restoreState(
                when (mode) {
                    "empty" -> emptyList()
                    "truncated" -> saved.take(9)
                    else -> saved
                },
            )
            if (mode == "discard") restored.clear()

            val retryCmd = restored.commandFor(fp.copy(accountBalancePaise = 101_000, pendingAmountPaise = 3_000), day + 2)
            runCatching { repo.confirmSettlement(retryCmd) }

            val bank = db.accounts().getById(1)!!.balancePaise
            val due = db.owed().getById(1)!!.amountPaise
            val allocs = db.settlementAllocations().getAll().map { listOf(it.settlementTransactionId, it.owedId, it.appliedPaise) }
            val receipts = db.transactions().getAll().size
            observations += "mode=$mode sameCmd=${firstCmd == retryCmd} receipts=$receipts bank=$bank due=$due allocs=$allocs"
            if (receipts != 1 || bank != 101_000L || due != 3_000L || allocs.size != 1) {
                allConserved = false
            }
        }
        assertTrue(
            "F15 lost command state must NOT create a second receipt (expected receipts=1, bank=101000, due=3000): " +
                observations.joinToString(" | "),
            allConserved,
        )
    }

    @Test
    fun f16_sharedExpenseWithUnavailableOwedRows_mustPreserveOriginalSplit() = runTest {
        // Exact Astra Phase 4.3C probeNaturalSplit fixture: 9,000 expense, 2,000 self, Ava & Ben 3,500 each, bank 100,000 -> 91,000.
        // True invariant: editing description when owed rows are unavailable at editor open must keep cash=91,000 and [3,500, 3,500]
        // (or refuse the write) rather than reducing each participant's obligation by 500 paise to 3,000.
        val db = FakeSpendTrackDatabase()
        db.accounts().insert(AccountEntity(1, "Fixture bank", balancePaise = 100_000, syncId = "acc-1"))
        db.categories().insert(CategoryEntity(1, "Meal", syncId = "cat-1"))
        val repo = FinanceRepository(db)

        val id = repo.addTransaction(
            TestFixtures.tx(accountId = 1, categoryId = 1, dateEpochDay = day, amountPaise = 9_000, isShared = true, mySharePaise = 2_000, sharedWith = "Ava, Ben"),
        )
        val before = db.transactions().getById(id)!!
        assertTrue(before.splitDetails.isBlank())
        val original = db.owed().getBySourceTransactionId(id).sortedBy { it.personName }
        assertEquals(listOf("Ava" to 3_500L, "Ben" to 3_500L), original.map { it.personName to it.amountPaise })
        val loaded = inferInitialSplitDetails(before, original)!!
        assertEquals(mapOf("You" to 2_000L, "Ava" to 3_500L, "Ben" to 3_500L), loaded.shares)

        val early = inferInitialSplitDetails(before, emptyList())
        assertNull("With empty owed input, helper returns null (no refusal semantics)", early)

        // Model the editor's equal-split fallback on a description-only edit.
        val names = listOf("You", "Ava", "Ben")
        val fallbackShares = SharedExpenseHelper.calculateEqualSplit(9_000, names)
        assertEquals(mapOf("You" to 3_000L, "Ava" to 3_000L, "Ben" to 3_000L), fallbackShares)
        val request = before.copy(
            description = "new text",
            mySharePaise = fallbackShares["You"],
            splitDetails = SharedExpenseHelper.serialize(SplitDetails(participants = names, shares = fallbackShares)),
        )
        val editResult = runCatching { repo.updateTransaction(request) }
        val after = db.owed().getBySourceTransactionId(id).sortedBy { it.personName }
        val cashAfter = db.accounts().getById(1)!!.balancePaise
        val reductions = original.zip(after).map { (b, a) -> a.personName to (b.amountPaise - a.amountPaise) }
        assertEquals(91_000L, cashAfter)
        assertEquals(
            "F16 natural blank multi-party split: cash=$cashAfter, original=${original.map { it.personName to it.amountPaise }}, " +
                "after=${after.map { it.personName to it.amountPaise }}, unintendedReductionPaise=$reductions, editResult=$editResult",
            listOf(3_500L, 3_500L),
            after.map { it.amountPaise },
        )
    }

    @Test
    fun sw04_postRestoreReplicaPair_mustNotMergeRemoteOnlyAccountBeforeExplicitRejoin() = runTest {
        val pair = FaultableReplicaPair()
        val seedCat = pair.replicaA.categories().insert(CategoryEntity(1, "Food", syncId = "cat-food"))
        pair.replicaA.accounts().insert(AccountEntity(1, "Local Cash", balancePaise = 5_000, syncId = "acc-local"))
        val exported = BackupRepository(pair.replicaA).export()
        assertTrue(seedCat > 0)

        // Restore onto B while remote already holds an extra account owned by the same user.
        BackupRepository(pair.replicaB).restore(exported)
        pair.transport.seedVisible(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-remote-only", userId = "u1", name = "Remote Savings", balancePaise = 99_000, updatedAt = 500L, serverUpdatedAt = 500L),
        )
        val beforeSyncIds = pair.snapshotB().activeSyncIds[SyncTables.ACCOUNTS].orEmpty()
        assertEquals(setOf("acc-local"), beforeSyncIds)

        val outcome = pair.syncB()
        val afterSyncIds = pair.snapshotB().activeSyncIds[SyncTables.ACCOUNTS].orEmpty()
        assertEquals(
            "SW-04 post-restore sync pulled remote-only account before explicit rejoin (outcome=$outcome, after=$afterSyncIds)",
            setOf("acc-local"),
            afterSyncIds,
        )
    }

    private suspend fun seedSw01Pair(remoteUpdatedAt: Long): FaultableReplicaPair {
        val pair = FaultableReplicaPair()
        val cats = TestFixtures.seedStandardCategories(pair.replicaA, syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 10L)
        val food = cats.getValue("default_expense_food_dining")
        val accId = pair.replicaA.accounts().insert(
            TestFixtures.account(name = "Shared Bank", balancePaise = 9_000, syncId = "acc-shared", syncStatus = SyncStatus.PENDING_UPDATE, updatedAt = 200L, serverUpdatedAt = 10L),
        )
        pair.replicaA.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = food.id, dateEpochDay = day, description = "Local 1000", amountPaise = 1_000, syncStatus = SyncStatus.PENDING_CREATE, updatedAt = 200L)
                .copy(syncId = "tx-local-1000"),
        )
        pair.replicaA.syncMetadata().upsert(
            SyncMetadataEntity(tableName = SyncTables.ACCOUNTS, lastServerUpdatedAt = 10L, lastSyncedAtEpochMs = 10L),
        )
        pair.replicaA.syncMetadata().upsert(
            SyncMetadataEntity(tableName = SyncTables.TRANSACTIONS, lastServerUpdatedAt = 10L, lastSyncedAtEpochMs = 10L),
        )
        pair.transport.seedVisible(
            SyncTables.CATEGORIES,
            CategoryRemoteDto(syncId = food.syncId, userId = "u1", name = food.name, externalKey = food.externalKey, updatedAt = 10L, serverUpdatedAt = 10L),
        )
        pair.transport.seedVisible(
            SyncTables.ACCOUNTS,
            AccountRemoteDto(syncId = "acc-shared", userId = "u1", name = "Shared Bank", balancePaise = 8_000, updatedAt = remoteUpdatedAt, serverUpdatedAt = 300L),
        )
        pair.transport.seedVisible(
            SyncTables.TRANSACTIONS,
            TransactionRemoteDto(syncId = "tx-remote-2000", userId = "u1", dateEpochDay = day, description = "Remote 2000", amountPaise = 2_000, categorySyncId = food.syncId, accountSyncId = "acc-shared", type = "EXPENSE", updatedAt = remoteUpdatedAt, serverUpdatedAt = 302L),
        )
        return pair
    }
}
