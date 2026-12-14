package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.MoneyOracle
import com.spendtrack.app.testutil.Paise
import com.spendtrack.app.testutil.TestFixtures
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
}
