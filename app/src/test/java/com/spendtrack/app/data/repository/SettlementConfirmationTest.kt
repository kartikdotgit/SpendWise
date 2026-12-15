package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.sync.NoOpSyncCoordinator
import com.spendtrack.app.sync.SyncCoordinator
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.MoneyOracle
import com.spendtrack.app.testutil.Paise
import com.spendtrack.app.testutil.TestFixtures
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SettlementConfirmationTest {
    private val db = FakeSpendTrackDatabase()
    private val repo = FinanceRepository(db)
    private val oracle = MoneyOracle(Paise(bank = 10_000, cardDebt = 10_000))
    private val dinnerDay = LocalDate.of(2026, 11, 5)
    private val receiptDay = dinnerDay.plusDays(1).toEpochDay()
    private var expenseId = 0L
    private var owedId = 0L

    @Before
    fun sharedDinner() = runTest {
        SyncCoordinatorProvider.reset()
        val categories = TestFixtures.seedStandardCategories(db)
        db.accounts().insert(
            TestFixtures.account(id = 1, balancePaise = 10_000, syncId = "00000000-0000-4000-8000-000000000001"),
        )
        db.accounts().insert(
            TestFixtures.account(
                id = 2, name = "Card", balancePaise = 10_000, isCreditCard = true, statementCycleDay = 1,
                syncId = "00000000-0000-4000-8000-000000000002",
            ),
        )
        val expected = oracle.post("dinner", Paise.sharedExpense(6_000, 2_000, 4_000))
        expenseId = repo.addTransaction(
            TestFixtures.tx(
                accountId = 1, dateEpochDay = dinnerDay.toEpochDay(), description = "Dinner",
                categoryId = categories.getValue("default_expense_food_dining").id,
                amountPaise = 6_000, isShared = true, mySharePaise = 2_000, sharedWith = "Ava",
            ),
        )
        owedId = db.owed().getBySourceTransactionId(expenseId).single().id
        assertEquals(expected.bank, bank())
        assertEquals(expected.spent, db.transactions().getById(expenseId)!!.mySharePaise)
        val owed = obligation()
        assertEquals(expected.due, owed.amountPaise)
        assertEquals(0L, owed.repaidAmountPaise)
        assertTrue(db.settlementAllocations().getAll().isEmpty())
    }

    private suspend fun bank() = db.accounts().getById(1)!!.balancePaise

    private suspend fun obligation() = db.owed().getAll().single().also {
        assertEquals(owedId, it.id)
        assertEquals(expenseId, it.sourceTransactionId)
        assertEquals("Ava", it.personName)
        assertEquals(OwedDirection.OWED_TO_ME, it.direction)
        assertEquals(4_000L, it.originalAmountPaise)
    }

    @Test
    fun ir02_twoEqualConfirmationsCreditBothReceipts() = runTest {
        // A and B are separate one-shot confirmations. Keyed retries run in MutationSequences.
        val expectedA = oracle.post("A", Paise.settlement(2_000))
        val expectedB = oracle.post("B", Paise.settlement(2_000))
        val first = confirm()
        val second = confirm()
        val evidence = "IR-02 A=$first B=$second"

        assertEquals(expectedA.bank, first.bank)
        assertEquals(expectedA.due, first.due)
        assertEquals(2_000L, first.repaid)
        assertEquals(2_000L, first.delta)
        assertEquals(listOf(first.id to 2_000L), first.receipts)
        assertEquals(first.receipts, first.allocations)
        assertEquals(expectedB.due, second.due)
        assertEquals(4_000L, second.repaid)
        assertEquals(evidence, expectedB.bank, second.bank) // 10,000 - 6,000 + 2,000 + 2,000 = 8,000
        assertNotEquals(evidence, first.id, second.id)
        assertEquals(2_000L, second.delta)
        assertEquals(4_000L, Math.addExact(first.delta, second.delta))
        val payments = listOf(first.id to 2_000L, second.id to 2_000L).sortedBy { it.first }
        assertEquals(payments, second.receipts)
        assertEquals(payments, second.allocations)
    }

    // Keep both observations even if the second call updates the first allocation in place.
    private data class Receipt(
        val id: Long, val bank: Long, val delta: Long, val due: Long, val repaid: Long,
        val receipts: List<Pair<Long, Long>>, val allocations: List<Pair<Long, Long>>,
    )

    private suspend fun confirm(): Receipt {
        val before = bank()
        val id = repo.settleOwed(owedId, amountPaise = 2_000, accountId = 1, dateEpochDay = receiptDay)
        val after = bank()
        val owed = obligation()
        assertEquals(10_000L, db.accounts().getById(2)!!.balancePaise)
        val receipts = db.transactions().getAll().filter { it.id != expenseId }.sortedBy { it.id }.map {
            assertEquals(expenseId, it.originalExpenseId)
            assertEquals(TransactionType.INCOME, it.type)
            assertEquals(1L, it.accountId)
            assertEquals(receiptDay, it.dateEpochDay)
            assertTrue(it.isExcludedFromCalculations)
            assertEquals(SyncStatus.PENDING_CREATE, it.syncStatus)
            it.id to it.amountPaise
        }
        val allocations = db.settlementAllocations().getAll().sortedBy { it.settlementTransactionId }.map {
            assertEquals(owedId, it.owedId)
            assertEquals("Ava", it.personName)
            assertEquals(OwedDirection.OWED_TO_ME, it.direction)
            assertEquals(receiptDay, it.dateEpochDay)
            assertTrue(it.affectedAccountBalance)
            it.settlementTransactionId to it.appliedPaise
        }
        return Receipt(
            id, after, Math.subtractExact(after, before), owed.amountPaise, owed.repaidAmountPaise,
            receipts, allocations,
        )
    }

    @Test
    fun singleReceiptReversesOnce() = runTest {
        val expected = oracle.post("A", Paise.settlement(2_000))
        val receipt = confirm()
        assertEquals(expected.bank, receipt.bank)
        assertEquals(expected.due, receipt.due)
        val restored = oracle.reverse("A")
        repeat(2) {
            repo.deleteTransaction(receipt.id)
            assertEquals(restored.bank, bank())
            assertEquals(restored.due, obligation().amountPaise)
            assertEquals(0L, obligation().repaidAmountPaise)
            assertEquals(listOf(expenseId), db.transactions().getAll().map { it.id })
            assertTrue(db.settlementAllocations().getAll().isEmpty())
        }
    }

    private class AbortBeforeCommit : RuntimeException()

    @Test
    fun abortAfterReceiptRollsBackTheFakeTransaction() = runTest {
        val accounts = db.accounts().getAll()
        val transactions = db.transactions().getAll()
        val owed = db.owed().getAll()
        try {
            db.withTransaction<Unit> {
                val receipt = confirm()
                assertEquals(6_000L, receipt.bank)
                assertEquals(2_000L, receipt.due)
                assertEquals(listOf(receipt.id to 2_000L), receipt.allocations)
                throw AbortBeforeCommit()
            }
            fail("The fake transaction swallowed the abort")
        } catch (_: AbortBeforeCommit) {
            assertEquals(accounts, db.accounts().getAll())
            assertEquals(transactions, db.transactions().getAll())
            assertEquals(owed, db.owed().getAll())
            assertTrue(db.settlementAllocations().getAll().isEmpty())
        }
    }

    @Test
    fun allocationFirstBarrierStopsBeforeObligationUpdateAndRetriesOnce() = runTest {
        val before = db.captureSnapshot()
        val command = SettlementCommand(SettlementTarget.Owed(owedId), OwedDirection.OWED_TO_ME, 2_000, 1, dateEpochDay = receiptDay)
        var boundaryChecked = false
        SyncCoordinatorProvider.set(object : SyncCoordinator by NoOpSyncCoordinator {
            override fun onLocalMutation(table: String) {
                if (table == SyncTables.SETTLEMENT_ALLOCATIONS) {
                    assertEquals(6_000L, db.accountsList.first { it.id == 1L }.balancePaise)
                    assertEquals(2_000L, db.allocationsList.single { it.owedId == owedId }.appliedPaise)
                    assertEquals(4_000L, db.owedList.single { it.id == owedId }.amountPaise)
                    boundaryChecked = true
                    throw AbortBeforeCommit()
                }
            }
        })
        try {
            try {
                repo.confirmSettlement(command)
                fail("Missing abort at allocation barrier")
            } catch (_: AbortBeforeCommit) {
                assertTrue(boundaryChecked)
            }
        } finally {
            SyncCoordinatorProvider.reset()
        }
        assertEquals(before, db.captureSnapshot())
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))

        val committedId = repo.confirmSettlement(command).cashTransactionId!!
        val expected = oracle.post("A", Paise.settlement(2_000))
        assertEquals(expected.bank, bank())
        assertEquals(expected.due, obligation().amountPaise)
        assertEquals(listOf(committedId to 2_000L), db.settlementAllocations().getAll().map { it.settlementTransactionId to it.appliedPaise })
        val settled = db.captureSnapshot()
        assertEquals(committedId, repo.confirmSettlement(command).cashTransactionId)
        assertEquals(settled, db.captureSnapshot())
    }

    @Test
    fun obligationMutationFailureRestoresSyncStatusAndCancellationLeavesNoOrphans() = runTest {
        db.withTransaction {
            db.accounts().update(db.accounts().getById(1)!!.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 5_000L))
            db.owed().update(db.owed().getById(owedId)!!.copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 5_000L))
        }
        val before = db.captureSnapshot()
        val command = SettlementCommand(SettlementTarget.Owed(owedId), OwedDirection.OWED_TO_ME, 2_000, 1, dateEpochDay = receiptDay)
        var checkedOwed = false
        SyncCoordinatorProvider.set(object : SyncCoordinator by NoOpSyncCoordinator {
            override fun onLocalMutation(table: String) {
                if (table == SyncTables.OWED) {
                    assertEquals(SyncStatus.PENDING_UPDATE, db.accountsList.first { it.id == 1L }.syncStatus)
                    assertEquals(2_000L, db.owedList.single { it.id == owedId }.amountPaise)
                    assertEquals(SyncStatus.PENDING_UPDATE, db.owedList.single { it.id == owedId }.syncStatus)
                    checkedOwed = true
                    throw AbortBeforeCommit()
                }
            }
        })
        try {
            try {
                repo.confirmSettlement(command)
                fail("Missing abort at OWED barrier")
            } catch (_: AbortBeforeCommit) {
                assertTrue(checkedOwed)
            }
        } finally {
            SyncCoordinatorProvider.reset()
        }
        assertEquals(before, db.captureSnapshot())
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))

        SyncCoordinatorProvider.set(object : SyncCoordinator by NoOpSyncCoordinator {
            override fun onLocalMutation(table: String) {
                if (table == SyncTables.SETTLEMENT_ALLOCATIONS) {
                    throw CancellationException("TEST03 jvm cancel")
                }
            }
        })
        try {
            try {
                repo.confirmSettlement(command)
                fail("Cancellation should abort settlement")
            } catch (_: CancellationException) {
            }
        } finally {
            SyncCoordinatorProvider.reset()
        }
        assertEquals(before, db.captureSnapshot())
        assertTrue(db.settlementAllocations().getAll().isEmpty())
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))

        val committedId = repo.confirmSettlement(command).cashTransactionId!!
        val expected = oracle.post("A", Paise.settlement(2_000))
        assertEquals(expected.bank, bank())
        assertEquals(expected.due, obligation().amountPaise)
        assertEquals(SyncStatus.PENDING_UPDATE, db.accounts().getById(1)!!.syncStatus)
        assertEquals(SyncStatus.PENDING_UPDATE, db.owed().getById(owedId)!!.syncStatus)
        assertEquals(committedId, repo.confirmSettlement(command).cashTransactionId)
    }

    @Test
    fun ir04_concurrentRenameAndPreRenameSettlementAreSerializedWithoutSplitIdentity() = runTest {
        val firstReceipt = repo.settleOwed(owedId, 1_000, 1, receiptDay)
        oracle.post("A", Paise.settlement(1_000))
        val avaId = db.people().getByNormalizedName("ava")!!.id

        val renameEntered = CountDownLatch(1)
        val allowRenameCommit = CountDownLatch(1)
        SyncCoordinatorProvider.set(object : SyncCoordinator by NoOpSyncCoordinator {
            override fun onLocalMutation(table: String) {
                if (table == SyncTables.SETTLEMENT_ALLOCATIONS) {
                    renameEntered.countDown()
                    check(allowRenameCommit.await(5, TimeUnit.SECONDS))
                }
            }
        })
        try {
            coroutineScope {
                val renameJob = async(Dispatchers.IO) { repo.renamePerson(avaId, "Bea") }
                check(renameEntered.await(5, TimeUnit.SECONDS))
                val staleCommand = SettlementCommand(
                    SettlementTarget.Person("ava"),
                    OwedDirection.OWED_TO_ME,
                    1_000,
                    1,
                    dateEpochDay = receiptDay + 1,
                )
                allowRenameCommit.countDown()
                renameJob.await()
                val staleFailure = runCatching { repo.confirmSettlement(staleCommand) }.exceptionOrNull()
                assertTrue(staleFailure is IllegalArgumentException)
            }
        } finally {
            SyncCoordinatorProvider.reset()
        }

        val expectedAfterEdit = oracle.edit("A", Paise.settlement(1_500))
        repo.updateTransaction(db.transactions().getById(firstReceipt)!!.copy(amountPaise = 1_500))
        assertEquals(expectedAfterEdit.bank, bank())
        assertEquals(expectedAfterEdit.due, db.owed().getById(owedId)!!.amountPaise)
        assertEquals("Bea", db.owed().getById(owedId)!!.personName)
        assertEquals("Bea", db.settlementAllocations().getByTransactionId(firstReceipt).single().personName)
    }

    @Test
    fun ir04_stalePersonSettlementCommandAfterOldNameReuseMustNotSettleNewPerson() = runTest {
        val avaId = db.people().getByNormalizedName("ava")!!.id
        val staleCommand = SettlementCommand(
            SettlementTarget.Person("ava"),
            OwedDirection.OWED_TO_ME,
            1_000L,
            1L,
            dateEpochDay = receiptDay,
        )

        repo.renamePerson(avaId, "Bea")
        val newAvaId = repo.createPerson("Ava")
        assertNotEquals(avaId, newAvaId)
        val newAvaOwedId = repo.addOwed(
            com.spendtrack.app.data.local.OwedEntity(
                personName = "Ava",
                amountPaise = 2_000L,
                originalAmountPaise = 2_000L,
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = receiptDay,
            ),
        )

        val outcome = runCatching { repo.confirmSettlement(staleCommand) }
        val newAvaOwedAfter = db.owed().getById(newAvaOwedId)!!
        assertEquals(
            "Stale pre-rename SettlementCommand(Person(\"ava\")) must not settle newly created Ava's separate obligation (result=$outcome)",
            2_000L,
            newAvaOwedAfter.amountPaise,
        )
        assertEquals(0L, newAvaOwedAfter.repaidAmountPaise)
        if (outcome.isSuccess) {
            assertEquals(3_000L, db.owed().getById(owedId)!!.amountPaise)
            assertEquals(5_000L, bank())
        } else {
            assertEquals(4_000L, db.owed().getById(owedId)!!.amountPaise)
            assertEquals(4_000L, bank())
            assertTrue(db.settlementAllocations().getAll().isEmpty())
        }
    }
}
