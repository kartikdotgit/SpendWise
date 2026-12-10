package com.spendtrack.app.testutil

import androidx.room.withTransaction
import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/**
 * Self-tests validating that [FakeSpendTrackDatabase], [FakeSupportSqliteDb], and
 * [InMemorySharedPreferences] accurately enforce SpendWise Room v27 invariants.
 */
class FakeSpendTrackDatabaseContractTest {

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun withTransaction_rollsBackAllMutationsAndReactiveFlowsOnFailure() = runBlocking {
        val db = FakeSpendTrackDatabase(clock = { 10_000L })
        val accId = db.accounts().insert(
            TestFixtures.account(name = "Primary Bank", balancePaise = 50_000L, syncStatus = SyncStatus.SYNCED)
        )
        assertEquals(50_000L, db.accounts().observeAll().first().single().balancePaise)
        assertEquals(0, db.syncQueries().observePendingCount().first())

        var thrown = false
        try {
            db.withTransaction {
                val cur = db.accounts().getById(accId)!!
                db.accounts().update(cur.copy(balancePaise = 25_000L, syncStatus = SyncStatus.PENDING_UPDATE))
                db.transactions().insert(
                    TestFixtures.tx(accountId = accId, amountPaise = 25_000L, description = "Should Roll Back")
                )
                throw IllegalStateException("Simulated atomic failure")
            }
        } catch (_: IllegalStateException) {
            thrown = true
        }

        assertTrue(thrown)
        assertEquals(50_000L, db.accounts().getById(accId)?.balancePaise)
        assertEquals(50_000L, db.accounts().observeAll().first().single().balancePaise)
        assertTrue(db.transactions().observeAll().first().isEmpty())
        assertTrue(db.transactionsList.isEmpty())
        assertEquals(0, db.syncQueries().observePendingCount().first())
    }

    @Test
    fun nestedWithTransaction_failureRollsBackOuterWork() = runBlocking {
        val db = FakeSpendTrackDatabase()
        val accId = db.accounts().insert(TestFixtures.account(name = "Bank", balancePaise = 10_000L))

        var outerCaught = false
        try {
            db.withTransaction {
                db.transactions().insert(TestFixtures.tx(accountId = accId, amountPaise = 1_000L, description = "Outer"))
                db.withTransaction {
                    db.transactions().insert(TestFixtures.tx(accountId = accId, amountPaise = 2_000L, description = "Inner"))
                    error("Inner boom")
                }
            }
        } catch (_: IllegalStateException) {
            outerCaught = true
        }

        assertTrue(outerCaught)
        assertTrue(db.transactionsList.isEmpty())
        assertTrue(db.transactions().observeAll().first().isEmpty())
    }

    @Test
    fun v28Constraints_enforceUniqueSyncId_whileAllowingNonUniqueTombstonesAcrossAllNaturalKeys() = runBlocking {
        val db = FakeSpendTrackDatabase()
        val accId = db.accounts().insert(TestFixtures.account(name = "Bank", syncId = "acc-1"))
        val txId = db.transactions().insert(TestFixtures.tx(accountId = accId))

        // Duplicate syncId rejected and rolled back inside transaction
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                db.accounts().insert(TestFixtures.account(name = "Other", syncId = "acc-1"))
            }
        }

        // Room v28: people.normalizedName allows tombstones alongside an active row
        val deletedPersonId = db.people().insert(PersonEntity(name = "Rohan", normalizedName = "rohan", deletedAt = 1_000L, updatedAt = 1_000L))
        val activePersonId = db.people().insert(PersonEntity(name = "ROHAN", normalizedName = "rohan", deletedAt = null, updatedAt = 2_000L))
        assertNotEquals(deletedPersonId, activePersonId)
        assertEquals(activePersonId, db.syncQueries().getPersonByNormalizedNameIncludingDeleted("rohan")?.id)

        // Room v28: recurring_occurrences.(scheduleId, occurrenceEpochDay) allows tombstones alongside an active row
        val deletedOccId = db.recurringOccurrences().insert(
            RecurringOccurrenceEntity(scheduleId = 10L, occurrenceEpochDay = 20_000L, transactionId = txId, deletedAt = 500L, updatedAt = 500L)
        )
        val activeOccId = db.recurringOccurrences().insert(
            RecurringOccurrenceEntity(scheduleId = 10L, occurrenceEpochDay = 20_000L, transactionId = txId, deletedAt = null, updatedAt = 1_500L)
        )
        assertNotEquals(deletedOccId, activeOccId)
        assertEquals(activeOccId, db.syncQueries().getRecurringOccurrenceByScheduleAndDay(10L, 20_000L)?.id)

        // Owed.linkedTransactionId and SettlementAllocation.(settlementTransactionId, owedId) allow tombstones + active
        val owed1 = db.owed().insert(
            OwedEntity(personName = "Rohan", amountPaise = 500L, direction = OwedDirection.OWED_TO_ME, linkedTransactionId = txId, isSettlement = true, deletedAt = 100L)
        )
        val owed2 = db.owed().insert(
            OwedEntity(personName = "Rohan", amountPaise = 500L, direction = OwedDirection.OWED_TO_ME, linkedTransactionId = txId, isSettlement = true, deletedAt = null)
        )
        assertNotEquals(owed1, owed2)

        db.settlementAllocations().insert(
            SettlementAllocationEntity(settlementTransactionId = txId, owedId = owed2, appliedPaise = 200L, personName = "Rohan", direction = OwedDirection.OWED_TO_ME, dateEpochDay = 20_000L, deletedAt = 100L)
        )
        db.settlementAllocations().insert(
            SettlementAllocationEntity(settlementTransactionId = txId, owedId = owed2, appliedPaise = 500L, personName = "Rohan", direction = OwedDirection.OWED_TO_ME, dateEpochDay = 20_000L, deletedAt = null)
        )
        assertEquals(2, db.allocationsList.size)
        assertEquals(1, db.settlementAllocations().getByTransactionId(txId).size)
    }

    @Test
    fun transactionDao_updateRecordAsIncomeForCategory_mirrorsSqlExclusions() = runBlocking {
        var now = 5_000L
        val db = FakeSpendTrackDatabase(clock = { ++now })
        val catId = db.categories().insert(CategoryEntity(name = "Return", isIncomeCategory = true, recordAsIncome = true))
        val accId = db.accounts().insert(TestFixtures.account(name = "Bank"))

        val directIncomeId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = catId, type = TransactionType.INCOME, description = "Direct", recordAsIncome = true, syncStatus = SyncStatus.SYNCED)
        )
        val allocLinkedId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = catId, type = TransactionType.INCOME, description = "Alloc Linked", recordAsIncome = true, syncStatus = SyncStatus.SYNCED)
        )
        val owedLinkedId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = catId, type = TransactionType.INCOME, description = "Owed Linked", recordAsIncome = true, syncStatus = SyncStatus.SYNCED)
        )
        val recoveryChildId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = catId, type = TransactionType.INCOME, description = "Recovery", originalExpenseId = directIncomeId, isLoanRepayment = false, recordAsIncome = true)
        )
        val loanRepayId = db.transactions().insert(
            TestFixtures.tx(accountId = accId, categoryId = catId, type = TransactionType.INCOME, description = "Loan Repay", originalExpenseId = 99L, isLoanRepayment = true, recordAsIncome = true)
        )

        db.settlementAllocations().insert(
            SettlementAllocationEntity(settlementTransactionId = allocLinkedId, owedId = 1L, appliedPaise = 100L, personName = "A", direction = OwedDirection.OWED_TO_ME, dateEpochDay = 20_000L)
        )
        db.owed().insert(
            OwedEntity(personName = "B", amountPaise = 100L, direction = OwedDirection.OWED_TO_ME, linkedTransactionId = owedLinkedId, isSettlement = true)
        )

        db.transactions().updateRecordAsIncomeForCategory(catId, recordAsIncome = false, nowMs = 9_999L)

        assertFalse(db.transactions().getById(directIncomeId)!!.recordAsIncome)
        assertEquals(9_999L, db.transactions().getById(directIncomeId)!!.updatedAt)
        assertEquals(SyncStatus.PENDING_UPDATE, db.transactions().getById(directIncomeId)!!.syncStatus)
        assertFalse(db.transactions().getById(loanRepayId)!!.recordAsIncome)
        // Excluded from cascade:
        assertTrue(db.transactions().getById(allocLinkedId)!!.recordAsIncome)
        assertTrue(db.transactions().getById(owedLinkedId)!!.recordAsIncome)
        assertTrue(db.transactions().getById(recoveryChildId)!!.recordAsIncome)
    }

    @Test
    fun listenerEventLogs_trimToLatestCapsAt20_andActiveDaoFiltersTombstones() = runBlocking {
        val db = FakeSpendTrackDatabase()
        repeat(25) { i ->
            db.listenerEventLogs().insert(
                ListenerEventLogEntity(timestamp = 1_000L + i, packageName = "pkg.$i", outcomeReason = "event_$i")
            )
        }
        db.listenerEventLogs().trimToLatest(20)
        val recent = db.listenerEventLogs().getRecent(20)
        assertEquals(20, recent.size)
        assertEquals("pkg.24", recent.first().packageName)
        assertEquals("pkg.5", recent.last().packageName)

        db.accounts().insert(TestFixtures.account(name = "Active"))
        db.accounts().insert(TestFixtures.account(name = "Deleted", deletedAt = 999L))
        assertEquals(1, db.accounts().observeAll().first().size)
        assertEquals(2, db.syncQueries().getDirtyAccounts().size)
    }

    @Test
    fun inMemoryPreferences_andFakeSupportSqliteDb_workDeterministically() {
        val prefs = InMemorySharedPreferences()
        val observedKeys = mutableListOf<String?>()
        prefs.registerOnSharedPreferenceChangeListener { _, key -> observedKeys += key }

        prefs.edit().putString("k1", "v1").putBoolean("b1", true).putLong("l1", 42L).apply()
        assertEquals("v1", prefs.getString("k1", null))
        assertTrue(prefs.getBoolean("b1", false))
        assertEquals(42L, prefs.getLong("l1", 0L))
        assertEquals(listOf("k1", "b1", "l1"), observedKeys)

        val sqlite = FakeSupportSqliteDb()
        sqlite.seedTable("accounts", setOf("id", "name"), listOf(mutableMapOf("id" to 1L, "name" to "Cash")))
        val db = sqlite.asSupportSQLiteDatabase()
        db.execSQL("ALTER TABLE accounts ADD COLUMN minimumBalancePaise INTEGER NOT NULL DEFAULT 0")
        assertTrue(sqlite.columns["accounts"]!!.contains("minimumBalancePaise"))
        assertEquals(0L, sqlite.rows["accounts"]!!.single()["minimumBalancePaise"])
    }
}
