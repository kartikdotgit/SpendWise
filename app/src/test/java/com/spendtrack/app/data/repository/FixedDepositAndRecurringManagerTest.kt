package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class FixedDepositAndRecurringManagerTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var repo: FinanceRepository
    private lateinit var categoriesByKey: Map<String, CategoryEntity>

    @Before
    fun setUp() = runTest {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        repo = FinanceRepository(db)
        categoriesByKey = TestFixtures.seedStandardCategories(db)
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun fixedDeposits_activeVsExisting_updateMaturedLock_deleteRefund_andMaturityHashDedup() = runTest {
        val bank1 = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 500_000L))
        val bank2 = db.accounts().insert(TestFixtures.account(name = "SBI", balancePaise = 400_000L))
        val startDay = LocalDate.of(2026, 1, 1).toEpochDay()
        val maturityDay = LocalDate.of(2026, 12, 8).toEpochDay()

        // Active non-existing FD debits linked account immediately
        val activeFdId = repo.addFixedDeposit(
            name = "Tax Saver FD",
            linkedAccountId = bank1,
            principalPaise = 100_000L,
            interestRateBps = 750,
            startDateEpochDay = startDay,
            maturityDateEpochDay = maturityDay,
            maturityAmountPaise = 107_500L,
            isExisting = false,
        )
        assertEquals(400_000L, db.accounts().getById(bank1)!!.balancePaise)

        // Existing FD leaves linked account untouched on creation
        val existingFdId = repo.addFixedDeposit(
            name = "Legacy FD",
            linkedAccountId = bank1,
            principalPaise = 50_000L,
            interestRateBps = 700,
            startDateEpochDay = startDay,
            maturityDateEpochDay = maturityDay + 5L,
            maturityAmountPaise = 53_500L,
            isExisting = true,
        )
        assertEquals(400_000L, db.accounts().getById(bank1)!!.balancePaise)

        // Switching account on active non-existing FD refunds old account and debits new account
        val activeFd = db.fixedDeposits().getById(activeFdId)!!
        repo.updateFixedDeposit(activeFd.copy(linkedAccountId = bank2, principalPaise = 120_000L, maturityAmountPaise = 129_000L))
        assertEquals(500_000L, db.accounts().getById(bank1)!!.balancePaise)
        assertEquals(280_000L, db.accounts().getById(bank2)!!.balancePaise)

        // Delete active non-existing FD refunds bank2
        val tempFdId = repo.addFixedDeposit(
            name = "Short FD",
            linkedAccountId = bank2,
            principalPaise = 30_000L,
            interestRateBps = 600,
            startDateEpochDay = startDay,
            maturityDateEpochDay = maturityDay + 10L,
            maturityAmountPaise = 31_000L,
            isExisting = false,
        )
        assertEquals(250_000L, db.accounts().getById(bank2)!!.balancePaise)
        repo.deleteFixedDeposit(db.fixedDeposits().getById(tempFdId)!!)
        assertEquals(280_000L, db.accounts().getById(bank2)!!.balancePaise)

        // Pre-seed fd_maturity:<syncId> interest transaction -> matureDueDepositsWithDetails credits account
        // without duplicating interest transaction
        val switchedFd = db.fixedDeposits().getById(activeFdId)!!
        val preHash = "fd_maturity:${switchedFd.syncId}"
        db.transactions().insert(
            TestFixtures.tx(
                accountId = bank2,
                categoryId = categoriesByKey.getValue("default_income_interest").id,
                description = "FD Maturity Interest - Tax Saver FD",
                amountPaise = 9_000L,
                type = TransactionType.INCOME,
                externalHash = preHash,
            ),
        )
        val maturedList = repo.matureDueDepositsWithDetails(maturityDay)
        assertEquals(listOf(activeFdId), maturedList.map { it.id })
        assertEquals(409_000L, db.accounts().getById(bank2)!!.balancePaise)
        assertEquals(1, db.transactions().observeAll().first().count { it.externalHash == preHash })
        assertEquals(FixedDepositStatus.ACTIVE, db.fixedDeposits().getById(existingFdId)!!.status)

        // Matured lock: principal & maturityAmount cannot change; only name & description update
        val maturedFd = db.fixedDeposits().getById(activeFdId)!!
        repo.updateFixedDeposit(
            maturedFd.copy(name = "  Renamed FD ", description = "  Note ", principalPaise = 1L, maturityAmountPaise = 2L),
        )
        val afterUpdate = db.fixedDeposits().getById(activeFdId)!!
        assertEquals("Renamed FD", afterUpdate.name)
        assertEquals("Note", afterUpdate.description)
        assertEquals(120_000L, afterUpdate.principalPaise)
        assertEquals(129_000L, afterUpdate.maturityAmountPaise)
    }

    @Test
    fun recurringTransactions_catchUpDualDedupAndAutoDisablePastEndDate() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 100_000L))
        val rentCat = categoriesByKey.getValue("default_expense_rent").id
        val day1 = LocalDate.of(2026, 12, 5).toEpochDay()
        val day2 = LocalDate.of(2026, 12, 6).toEpochDay()
        val day3 = LocalDate.of(2026, 12, 7).toEpochDay()

        val scheduleId = repo.addRecurringTransaction(
            schedule = RecurringTransactionEntity(
                description = "Daily Commute",
                amountPaise = 1_000L,
                categoryId = rentCat,
                accountId = bankId,
                type = TransactionType.EXPENSE,
                frequency = RecurrenceFrequency.DAILY,
                startDateEpochDay = day1,
                endDateEpochDay = day3,
                nextOccurrenceEpochDay = day1,
                syncId = "sched-sync-1",
            ),
            todayEpochDay = day1 - 1L, // future/not yet due on creation
        )

        // Pre-seed day2 by externalHash (e.g., synced from another device without RecurringOccurrence row)
        db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = rentCat,
                dateEpochDay = day2,
                description = "Daily Commute",
                amountPaise = 1_000L,
                externalHash = "recurring:sched-sync-1:$day2",
            ),
        )

        // Catch-up through Dec 10 processes day1 (new) -> skips day2 (alreadyByHash) -> processes day3 (new),
        // then sees next (day3+1 > endDate) and auto-disables schedule.
        val result = repo.processDueRecurringTransactionsWithDetails(LocalDate.of(2026, 12, 10).toEpochDay())
        assertEquals(2, result.generatedCount)
        assertEquals(listOf(scheduleId), result.processedScheduleIds)
        assertEquals(98_000L, db.accounts().getById(bankId)!!.balancePaise)

        val updatedSchedule = db.recurringTransactions().getById(scheduleId)!!
        assertFalse(updatedSchedule.isEnabled)
        assertEquals(day3 + 1L, updatedSchedule.nextOccurrenceEpochDay)
        assertTrue(db.recurringOccurrences().hasOccurrence(scheduleId, day1))
        assertFalse(db.recurringOccurrences().hasOccurrence(scheduleId, day2))
        assertTrue(db.recurringOccurrences().hasOccurrence(scheduleId, day3))

        // Re-running with schedule re-enabled on day3 refuses duplicate via hasOccurrence + externalHash
        repo.toggleRecurringTransaction(scheduleId, true)
        repo.updateRecurringTransaction(updatedSchedule.copy(isEnabled = true, nextOccurrenceEpochDay = day1))
        val secondRun = repo.processDueRecurringTransactionsWithDetails(LocalDate.of(2026, 12, 10).toEpochDay())
        assertEquals(0, secondRun.generatedCount)
        assertEquals(98_000L, db.accounts().getById(bankId)!!.balancePaise)
    }

    @Test
    fun updateTransactionAndAddRecurring_updatesAtomicallyWithoutDuplicatingCurrentOccurrence() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 100_000L))
        val rentCat = categoriesByKey.getValue("default_expense_rent").id
        val today = LocalDate.of(2026, 12, 10)
        val todayEpoch = today.toEpochDay()

        val txId = repo.addTransaction(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = rentCat,
                description = "Internet",
                amountPaise = 1_000L,
                type = TransactionType.EXPENSE,
                dateEpochDay = todayEpoch,
            ),
        )
        assertEquals(99_000L, db.accounts().getById(bankId)!!.balancePaise)

        val editedTx = db.transactions().getById(txId)!!.copy(
            description = "Fiber Internet",
            amountPaise = 1_500L,
        )
        val schedule = RecurringTransactionEntity(
            description = "Fiber Internet",
            amountPaise = 1_500L,
            categoryId = rentCat,
            accountId = bankId,
            type = TransactionType.EXPENSE,
            frequency = RecurrenceFrequency.MONTHLY,
            startDateEpochDay = todayEpoch,
            endDateEpochDay = null,
            nextOccurrenceEpochDay = todayEpoch,
            isEnabled = true,
        )

        val scheduleId = repo.updateTransactionAndAddRecurring(editedTx, schedule, todayEpochDay = todayEpoch)

        // Single transaction updated in place; no duplicate created for todayEpoch
        val allTxs = db.transactions().observeAll().first()
        assertEquals(1, allTxs.size)
        assertEquals("Fiber Internet", allTxs.single().description)
        assertEquals(1_500L, allTxs.single().amountPaise)
        assertEquals(98_500L, db.accounts().getById(bankId)!!.balancePaise)

        // Schedule advanced to next month and today's occurrence recorded against txId
        val savedSchedule = db.recurringTransactions().getById(scheduleId)!!
        assertEquals(LocalDate.of(2027, 1, 10).toEpochDay(), savedSchedule.nextOccurrenceEpochDay)
        assertTrue(db.recurringOccurrences().hasOccurrence(scheduleId, todayEpoch))

        // Running due processor on same day produces zero duplicates
        val catchUp = repo.processDueRecurringTransactionsWithDetails(todayEpoch)
        assertEquals(0, catchUp.generatedCount)
        assertEquals(1, db.transactions().observeAll().first().size)
    }

    @Test
    fun processDueRecurringSchedule_revivesOccurrenceTombstonesSafely() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 100_000L))
        val rentCat = categoriesByKey.getValue("default_expense_rent").id
        val day1 = LocalDate.of(2026, 12, 8).toEpochDay()
        val schedId = repo.addRecurringTransaction(
            RecurringTransactionEntity(
                description = "Subscription",
                amountPaise = 500L,
                categoryId = rentCat,
                accountId = bankId,
                frequency = RecurrenceFrequency.DAILY,
                startDateEpochDay = day1,
                nextOccurrenceEpochDay = day1,
                syncId = "sched-tomb-revive",
            ),
            todayEpochDay = day1 - 1L,
        )
        // Seed synced tombstone for (schedId, day1)
        val tombId = db.recurringOccurrences().insert(
            RecurringOccurrenceEntity(
                scheduleId = schedId,
                occurrenceEpochDay = day1,
                transactionId = 1L,
                syncId = "occ-tomb",
                syncStatus = SyncStatus.PENDING_DELETE,
                serverUpdatedAt = 400L,
                deletedAt = 500L,
            ),
        )

        val result = repo.processDueRecurringTransactionsWithDetails(day1)
        assertEquals(1, result.generatedCount)
        val revivedOcc = db.syncQueries().getRecurringOccurrenceByScheduleAndDay(schedId, day1)!!
        assertEquals(tombId, revivedOcc.id)
        assertNull(revivedOcc.deletedAt)
        assertEquals(SyncStatus.PENDING_UPDATE, revivedOcc.syncStatus)

        val day2 = day1 + 1L
        val existingTxId = repo.addTransaction(
            TestFixtures.tx(
                accountId = bankId, categoryId = rentCat, dateEpochDay = day2,
                amountPaise = 500L, externalHash = "recurring:sched-tomb-revive:$day2",
            ),
        )
        val secondTombstoneId = db.recurringOccurrences().insert(
            RecurringOccurrenceEntity(
                scheduleId = schedId, occurrenceEpochDay = day2, transactionId = revivedOcc.transactionId,
                syncId = "second-occ-tomb", syncStatus = SyncStatus.PENDING_DELETE,
                serverUpdatedAt = 400L, deletedAt = 500L,
            ),
        )
        assertEquals(0, repo.processDueRecurringTransactionsWithDetails(day2).generatedCount)
        val linkedOccurrence = db.syncQueries().getRecurringOccurrenceByScheduleAndDay(schedId, day2)!!
        assertEquals(secondTombstoneId, linkedOccurrence.id)
        assertEquals(existingTxId, linkedOccurrence.transactionId)
        assertNull(linkedOccurrence.deletedAt)
        assertEquals(99_000L, db.accounts().getById(bankId)!!.balancePaise)
    }

    @Test
    fun recurringAndFixedDeposit_validateAmountsDatesAndEntities() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 100_000L))
        val rentCat = categoriesByKey.getValue("default_expense_rent").id
        val incomeCat = categoriesByKey.getValue("default_income_salary").id
        val start = LocalDate.of(2026, 12, 8).toEpochDay()

        assertTrue(
            runCatching {
                repo.addFixedDeposit("Bad", bankId, 0L, 700, start, start + 30L, 1_000L)
            }.exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            runCatching {
                repo.addFixedDeposit("BadDates", bankId, 10_000L, 700, start, start, 10_500L)
            }.exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            runCatching {
                repo.addRecurringTransaction(
                    RecurringTransactionEntity(
                        description = "Neg", amountPaise = 0L, categoryId = rentCat,
                        accountId = bankId, startDateEpochDay = start, nextOccurrenceEpochDay = start,
                    ),
                )
            }.exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            runCatching {
                repo.addRecurringTransaction(
                    RecurringTransactionEntity(
                        description = "Missing destination", amountPaise = 500L, categoryId = 0L,
                        accountId = bankId, type = TransactionType.TRANSFER,
                        startDateEpochDay = start, nextOccurrenceEpochDay = start,
                    ),
                    todayEpochDay = start - 1L,
                )
            }.exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            runCatching {
                repo.addRecurringTransaction(
                    RecurringTransactionEntity(
                        description = "WrongCat", amountPaise = 500L, categoryId = incomeCat,
                        accountId = bankId, type = TransactionType.EXPENSE,
                        startDateEpochDay = start, nextOccurrenceEpochDay = start,
                    ),
                )
            }.exceptionOrNull() is IllegalArgumentException,
        )
    }
}
