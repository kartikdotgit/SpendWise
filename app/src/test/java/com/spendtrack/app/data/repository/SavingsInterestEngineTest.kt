package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class SavingsInterestEngineTest {

    private lateinit var db: FakeSpendTrackDatabase
    private lateinit var repo: FinanceRepository
    private lateinit var engine: SavingsInterestEngine
    private lateinit var categoriesByKey: Map<String, CategoryEntity>

    @Before
    fun setUp() = runTest {
        SyncCoordinatorProvider.reset()
        db = FakeSpendTrackDatabase()
        repo = FinanceRepository(db)
        engine = SavingsInterestEngine(db)
        categoriesByKey = TestFixtures.seedStandardCategories(db)
    }

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun postSavingsInterest_deduplicatesByHashOrStatementDescription_andRejectsCreditCards() = runTest {
        val sliceAccId = db.accounts().insert(
            TestFixtures.account(
                name = "Slice Savings",
                bank = "Slice",
                balancePaise = 100_000_00L,
                interestRateBps = 550,
                interestCreditFrequency = "DAILY",
                syncId = "slice-sync-1",
            ),
        )
        val atomAccId = db.accounts().insert(
            TestFixtures.account(
                name = "Holiday Atom",
                bank = "Slice",
                isSliceAtom = true,
                parentAccountId = sliceAccId,
                balancePaise = 50_000_00L,
                interestRateBps = 550,
                syncId = "atom-sync-1",
            ),
        )
        val cardId = db.accounts().insert(TestFixtures.account(name = "Card", isCreditCard = true))

        assertTrue(
            runCatching { repo.postSavingsInterest(cardId, 100L, TestFixtures.FIXED_EPOCH_DAY) }
                .exceptionOrNull() is IllegalArgumentException,
        )

        val accrualDay = LocalDate.of(2026, 12, 6).toEpochDay()
        val postingDay = LocalDate.of(2026, 12, 7).toEpochDay()
        val txId1 = repo.postSavingsInterest(sliceAccId, 15_07L, postingDay, accrualDay, accrualDay)
        // Re-posting for the same accrual day returns existing id without double-crediting
        val txIdDup = repo.postSavingsInterest(sliceAccId, 15_07L, postingDay, accrualDay, accrualDay)
        assertEquals(txId1, txIdDup)
        assertEquals(100_015_07L, db.accounts().getById(sliceAccId)!!.balancePaise)

        // Statement-verified description match for the same day on Atom also dedups
        val atomAccrual = LocalDate.of(2026, 12, 5).toEpochDay()
        db.transactions().insert(
            TestFixtures.tx(
                accountId = atomAccId,
                categoryId = categoriesByKey.getValue("default_income_interest").id,
                dateEpochDay = LocalDate.of(2026, 12, 6).toEpochDay(),
                description = "Interest Cr. for 05-Dec-2026",
                type = TransactionType.INCOME,
                amountPaise = 7_50L,
                isStatementVerified = true,
            ),
        )
        val existingStmtId = repo.postSavingsInterest(atomAccId, 7_50L, postingDay, atomAccrual, atomAccrual)
        assertEquals(50_000_00L, db.accounts().getById(atomAccId)!!.balancePaise)
        assertTrue(db.transactions().getById(existingStmtId)!!.isStatementVerified)
    }

    @Test
    fun recalculateSliceAccountInterest_preservesStatementVerifiedAndRebuildsUnverifiedDays() = runTest {
        val day5 = LocalDate.of(2026, 12, 5)
        val day6 = LocalDate.of(2026, 12, 6)
        val day7 = LocalDate.of(2026, 12, 7)
        val today = LocalDate.of(2026, 12, 8)
        val interestCatId = categoriesByKey.getValue("default_income_interest").id

        val sliceId = db.accounts().insert(
            TestFixtures.account(
                name = "Slice Savings",
                bank = "Slice",
                balancePaise = 100_030_00L,
                interestRateBps = 550,
                interestCreditFrequency = "DAILY",
                lastInterestPostingEpochDay = day6.toEpochDay(),
                syncId = "slice-recalc",
            ),
        )
        // Statement verified credit on Dec 5 accrual (posted Dec 6): must remain untouched
        val verifiedId = db.transactions().insert(
            TestFixtures.tx(
                accountId = sliceId,
                categoryId = interestCatId,
                dateEpochDay = day6.toEpochDay(),
                description = "Interest for 05-Dec-2026",
                amountPaise = 15_00L,
                type = TransactionType.INCOME,
                isStatementVerified = true,
                externalHash = "interest:slice-recalc:${day5.toEpochDay()}",
            ),
        )
        // Unverified credit on Dec 6 accrual (wrong amount 1500 instead of 1507): gets recalculated
        val unverifiedId = db.transactions().insert(
            TestFixtures.tx(
                accountId = sliceId,
                categoryId = interestCatId,
                dateEpochDay = day7.toEpochDay(),
                description = "Interest for 06-Dec-2026",
                amountPaise = 15_00L,
                type = TransactionType.INCOME,
                isStatementVerified = false,
                externalHash = "interest:slice-recalc:${day6.toEpochDay()}",
            ),
        )

        val posted = SavingsInterestEngine.recalculateSliceAccountInterest(
            database = db,
            accountId = sliceId,
            fromEpochDay = day5.toEpochDay(),
            today = today,
        )
        assertTrue(posted >= 1)
        assertTrue(db.transactions().getById(verifiedId) != null)
        // Unverified dec 6 row deleted/rebuilt with accurate 100_015_00 @ 5.50% -> 15_07 paise
        assertEquals(null, db.transactions().getById(unverifiedId))
        val rebuiltDay6 = db.transactions().observeAll().first().first {
            it.description == "Interest for 06-Dec-2026"
        }
        assertEquals(15_07L, rebuiltDay6.amountPaise)
        assertFalse(rebuiltDay6.isStatementVerified)
    }

    @Test
    fun backfillPreviewAndRepair_detectsShiftedDatesAndPropagatesCompounding() = runTest {
        val d1 = LocalDate.of(2026, 12, 4)
        val d2 = LocalDate.of(2026, 12, 5)
        val d3 = LocalDate.of(2026, 12, 6)
        val today = LocalDate.of(2026, 12, 7)
        val interestCatId = categoriesByKey.getValue("default_income_interest").id

        val sliceId = db.accounts().insert(
            TestFixtures.account(
                name = "Slice Savings",
                bank = "Slice",
                balancePaise = 100_015_07L,
                interestRateBps = 550,
                interestCreditFrequency = "DAILY",
                syncId = "slice-backfill",
            ),
        )
        // d1 interest posted on wrong date (same day d1 instead of d1+1 = d2), and unverified -> flagged as shifted
        val shiftedId = db.transactions().insert(
            TestFixtures.tx(
                accountId = sliceId,
                categoryId = interestCatId,
                dateEpochDay = d1.toEpochDay(),
                description = "Interest for 04-Dec-2026",
                amountPaise = 15_07L,
                type = TransactionType.INCOME,
                isStatementVerified = false,
            ),
        )

        val preview = engine.previewMissingDailyInterest(sliceId, fromEpochDay = d1.toEpochDay(), today = today)
        assertEquals(1, preview.dateShiftedRows.size)
        assertEquals(shiftedId, preview.dateShiftedRows.single().transactionId)
        assertEquals(d2, preview.dateShiftedRows.single().expectedPostingDate)
        // d2 and d3 are missing -> 2 missing days with nominal compounding forward
        assertEquals(2, preview.missingDays.size)
        assertEquals(listOf(d2, d3), preview.missingDays.map { it.accrualDate })
        assertTrue(preview.totalMissingInterestPaise > 0L)

        val backfillResult = engine.recalculateAndBackfillInterest(
            accountId = sliceId,
            fromEpochDay = d1.toEpochDay(),
            fixShiftedDates = true,
            today = today,
        )
        assertEquals(1, backfillResult.fixedDateCount)
        assertEquals(2, backfillResult.postedCount)
        assertEquals(d2.toEpochDay(), db.transactions().getById(shiftedId)!!.dateEpochDay)
        assertEquals(
            100_015_07L + preview.totalMissingInterestPaise,
            db.accounts().getById(sliceId)!!.balancePaise,
        )
    }
}
