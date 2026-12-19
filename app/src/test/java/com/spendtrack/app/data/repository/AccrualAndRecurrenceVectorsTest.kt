package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.Year

/**
 * TEST-06 independent accrual, FD, and recurrence vector suite.
 *
 * Uses an independent [BigDecimal] day table and explicit provenance safety status
 * (never calling production calculators to derive expected outputs).
 */
class AccrualAndRecurrenceVectorsTest {

    private enum class AccrualSafetyStatus {
        CLEAR,
        UNRESOLVED_CONTRADICTORY_PROVENANCE,
    }

    private data class DayCloseExpected(
        val accrualDate: LocalDate,
        val eodPaise: Long,
        val rateBps: Int,
        val exactAccrualPaise: BigDecimal,
        val roundedPayoutPaise: Long,
    )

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

    /** Independent half-up integer-paise daily interest table with optional sub-paisa carryover. */
    private fun independentDailyTable(
        start: LocalDate,
        endInclusive: LocalDate,
        eodForDate: (LocalDate) -> Long,
        rateBpsForDate: (LocalDate) -> Int,
        carrySubPaisa: Boolean = false,
        compoundPosted: Boolean = true,
    ): List<DayCloseExpected> {
        val rows = mutableListOf<DayCloseExpected>()
        var remainder = BigDecimal.ZERO
        var cumulativeInterest = 0L
        var d = start
        while (!d.isAfter(endInclusive)) {
            val eod = eodForDate(d) + if (compoundPosted) cumulativeInterest else 0L
            val rateBps = rateBpsForDate(d)
            val daysInYear = Year.of(d.year).length()
            val dailyExact = BigDecimal.valueOf(eod)
                .multiply(BigDecimal.valueOf(rateBps.toLong()))
                .divide(BigDecimal.valueOf(10_000L * daysInYear), MathContext.DECIMAL128)
            val totalAccrual = if (carrySubPaisa) dailyExact.add(remainder) else dailyExact
            val payout = totalAccrual.setScale(0, RoundingMode.HALF_UP).longValueExact().coerceAtLeast(0L)
            remainder = if (carrySubPaisa) totalAccrual.subtract(BigDecimal.valueOf(payout)) else BigDecimal.ZERO
            cumulativeInterest = Math.addExact(cumulativeInterest, payout)
            rows += DayCloseExpected(d, eod, rateBps, dailyExact, payout)
            d = d.plusDays(1)
        }
        return rows
    }

    /** Independent decimal FD compounding oracle: P * (1 + r/m)^(m*t) using exact day/365 tenure. */
    private fun independentFdMaturityDecimal(
        principalPaise: Long,
        rateBps: Int,
        startEpochDay: Long,
        maturityEpochDay: Long,
        periodsPerYear: Int,
    ): BigDecimal {
        val days = maturityEpochDay - startEpochDay
        val exponent = periodsPerYear.toDouble() * (days.toDouble() / 365.0)
        val factor = BigDecimal.ONE.add(
            BigDecimal.valueOf(rateBps.toLong())
                .divide(BigDecimal.valueOf(10_000L * periodsPerYear), 20, RoundingMode.HALF_UP),
        )
        // Integer power part + exact fractional remainder via Double only for non-integer exponent.
        val intExp = exponent.toInt()
        val fracExp = exponent - intExp
        val intPart = factor.pow(intExp, MathContext.DECIMAL128)
        val fracPart = if (fracExp == 0.0) BigDecimal.ONE else BigDecimal.valueOf(Math.pow(factor.toDouble(), fracExp))
        return BigDecimal.valueOf(principalPaise).multiply(intPart).multiply(fracPart)
            .setScale(0, RoundingMode.HALF_UP)
    }

    private fun classifyAllocationProvenance(allocations: List<SettlementAllocationEntity>): AccrualSafetyStatus {
        val effect = allocations.allocationEffect()
        return if (effect == WalletEffect.AMBIGUOUS) {
            AccrualSafetyStatus.UNRESOLVED_CONTRADICTORY_PROVENANCE
        } else {
            AccrualSafetyStatus.CLEAR
        }
    }

    private suspend fun seedF18Fixture(
        targetDb: FakeSpendTrackDatabase,
        firstFlag: Boolean,
        secondFlag: Boolean,
    ): Triple<Long, Long, List<Long>> {
        val cats = TestFixtures.seedStandardCategories(targetDb)
        val start = LocalDate.of(2026, 12, 4)
        val d2 = start.plusDays(1).toEpochDay()
        val bankId = targetDb.accounts().insert(
            TestFixtures.account(
                name = "Daily",
                bank = "Bank",
                balancePaise = 10_000_000L,
                interestRateBps = 500,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
            ),
        )
        val txId = targetDb.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = cats.getValue("default_income_transfer").id,
                dateEpochDay = d2,
                description = "Peer payment",
                type = TransactionType.INCOME,
                amountPaise = 2_000_000L,
                isExcludedFromCalculations = true,
                keepInAccountBalance = false,
            ),
        )
        val allocIds = listOf(firstFlag, secondFlag).map { flag ->
            val owedId = targetDb.owed().insert(
                OwedEntity(
                    personName = "A",
                    direction = OwedDirection.OWED_TO_ME,
                    amountPaise = 0L,
                    dateEpochDay = start.minusDays(1).toEpochDay(),
                    originalAmountPaise = 1_000_000L,
                    repaidAmountPaise = 1_000_000L,
                ),
            )
            targetDb.settlementAllocations().insert(
                SettlementAllocationEntity(
                    settlementTransactionId = txId,
                    owedId = owedId,
                    appliedPaise = 1_000_000L,
                    personName = "A",
                    direction = OwedDirection.OWED_TO_ME,
                    dateEpochDay = d2,
                    affectedAccountBalance = flag,
                ),
            )
        }
        return Triple(bankId, txId, allocIds)
    }

    // --- Passing controls and independent oracle checks ---

    @Test
    fun control_independentDecimalOracle_verifiesF18CleanAndLeapAndRateBoundaries() {
        // F18 control: 8,000,000 on Dec 4, +2,000,000 on Dec 5 -> 500 bps / 365 days, half-up.
        val f18Table = independentDailyTable(
            start = LocalDate.of(2026, 12, 4),
            endInclusive = LocalDate.of(2026, 12, 5),
            eodForDate = { d -> if (d == LocalDate.of(2026, 12, 4)) 8_000_000L else 10_000_000L },
            rateBpsForDate = { 500 },
            compoundPosted = true,
        )
        assertEquals(listOf(1_096L, 1_370L), f18Table.map { it.roundedPayoutPaise })
        assertEquals(2_466L, f18Table.sumOf { it.roundedPayoutPaise })

        // Leap year 2028 Feb 28 -> Mar 1 with 366 denominator.
        val leapTable = independentDailyTable(
            start = LocalDate.of(2028, 2, 28),
            endInclusive = LocalDate.of(2028, 3, 1),
            eodForDate = { 10_000_000L },
            rateBpsForDate = { 550 },
            compoundPosted = false,
        )
        assertEquals(listOf(1_503L, 1_503L, 1_503L), leapTable.map { it.roundedPayoutPaise })

        // Non-Slice 4,000 @ 365 bps for 10 days with exact sub-paisa carry = 4 paise -> 4,004.
        val carryTable = independentDailyTable(
            start = LocalDate.of(2026, 11, 5),
            endInclusive = LocalDate.of(2026, 11, 14),
            eodForDate = { 4_000L },
            rateBpsForDate = { 365 },
            carrySubPaisa = true,
        )
        assertEquals(4L, carryTable.sumOf { it.roundedPayoutPaise })
        assertEquals(4_000L + 4L, 4_000L + carryTable.sumOf { it.roundedPayoutPaise })
    }

    @Test
    fun control_f18_cleanProvenanceAndCorrectedReplayAfterResolution_post2466Once() = runTest {
        val start = LocalDate.of(2026, 12, 4)
        val today = start.plusDays(2)
        val localDb = FakeSpendTrackDatabase()
        val localEngine = SavingsInterestEngine(localDb)
        val (bankId, txId, allocIds) = seedF18Fixture(localDb, firstFlag = true, secondFlag = true)

        assertEquals(AccrualSafetyStatus.CLEAR, classifyAllocationProvenance(localDb.settlementAllocations().getByTransactionId(txId)))
        val preview = localEngine.previewMissingDailyInterest(bankId, start.toEpochDay(), today)
        assertEquals(8_000_000L, preview.missingDays.first().eodBalancePaise)
        assertEquals(2_466L, preview.totalMissingInterestPaise)

        // Flip second flag to false -> unresolved safety condition -> then restore to true (corrected replay).
        val secondAlloc = localDb.settlementAllocations().getByTransactionId(txId).single { it.id == allocIds.last() }
        localDb.settlementAllocations().update(secondAlloc.copy(affectedAccountBalance = false))
        assertEquals(
            AccrualSafetyStatus.UNRESOLVED_CONTRADICTORY_PROVENANCE,
            classifyAllocationProvenance(localDb.settlementAllocations().getByTransactionId(txId)),
        )
        localDb.settlementAllocations().update(secondAlloc.copy(affectedAccountBalance = true))
        assertEquals(AccrualSafetyStatus.CLEAR, classifyAllocationProvenance(localDb.settlementAllocations().getByTransactionId(txId)))

        val firstRun = localEngine.recalculateAndBackfillInterest(bankId, start.toEpochDay(), today = today)
        assertEquals(2, firstRun.postedCount)
        assertEquals(10_002_466L, localDb.accounts().getById(bankId)!!.balancePaise)

        // Replaying corrected state posts zero duplicates.
        val secondRun = localEngine.recalculateAndBackfillInterest(bankId, start.toEpochDay(), today = today)
        assertEquals(0, secondRun.postedCount)
        assertEquals(10_002_466L, localDb.accounts().getById(bankId)!!.balancePaise)
    }

    @Test
    fun control_f18_interruptedBeforeCommit_preservesCompleteSnapshot() = runTest {
        val start = LocalDate.of(2026, 12, 4)
        val today = start.plusDays(2)
        val localDb = FakeSpendTrackDatabase()
        val localEngine = SavingsInterestEngine(localDb)
        val (bankId, _, _) = seedF18Fixture(localDb, firstFlag = true, secondFlag = true)
        val before = localDb.captureSnapshot()

        localDb.beforeTransactionInsert = { tx ->
            if (tx.description.contains("Interest", ignoreCase = true)) {
                throw IllegalStateException("Injected F18 interruption")
            }
        }
        val attempt = runCatching { localEngine.recalculateAndBackfillInterest(bankId, start.toEpochDay(), today = today) }
        localDb.beforeTransactionInsert = {}
        assertTrue(attempt.isFailure)
        assertEquals(before, localDb.captureSnapshot())

        // Retry after interruption succeeds exactly once.
        val retry = localEngine.recalculateAndBackfillInterest(bankId, start.toEpochDay(), today = today)
        assertEquals(2, retry.postedCount)
        assertEquals(10_002_466L, localDb.accounts().getById(bankId)!!.balancePaise)
    }

    @Test
    fun control_ir22_sliceOct2026RateTransition_matchesIndependentDayTable() {
        val sliceAcc = TestFixtures.account(
            id = 1L,
            name = "Slice Savings",
            bank = "Slice",
            interestRateBps = 525,
            interestCreditFrequency = "DAILY",
        )
        val expected = independentDailyTable(
            start = LocalDate.of(2026, 10, 5),
            endInclusive = LocalDate.of(2026, 10, 8),
            eodForDate = { 10_000_000L },
            rateBpsForDate = { d -> if (d.isBefore(LocalDate.of(2026, 10, 7))) 525 else 550 },
            compoundPosted = false,
        )
        val actual = expected.map { row ->
            SavingsInterestCalculator.calculateNominalDailyInterestPaise(
                eodBalancePaise = row.eodPaise,
                annualRateBps = SavingsInterestCalculator.effectiveRateBpsForDate(sliceAcc, row.accrualDate),
                date = row.accrualDate,
            )
        }
        assertEquals(listOf(525, 525, 550, 550), expected.map { it.rateBps })
        assertEquals(expected.map { it.roundedPayoutPaise }, actual)
    }

    @Test
    fun control_sw35_equalMonthlyDay31LeapFeb29AndEndDate_preservePayloads() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "Bank", balancePaise = 100_000L))
        val rentCat = categoriesByKey.getValue("default_expense_rent").id
        val start = LocalDate.of(2028, 1, 31)
        val end = LocalDate.of(2028, 3, 31)
        val schedId = repo.addRecurringTransaction(
            RecurringTransactionEntity(
                description = "Equal Shared Rent",
                amountPaise = 6_000L,
                categoryId = rentCat,
                accountId = bankId,
                type = TransactionType.EXPENSE,
                frequency = RecurrenceFrequency.MONTHLY,
                startDateEpochDay = start.toEpochDay(),
                endDateEpochDay = end.toEpochDay(),
                nextOccurrenceEpochDay = start.toEpochDay(),
                isShared = true,
                mySharePaise = 2_000L,
                sharedWith = "Ava, Ben",
            ),
            todayEpochDay = start.minusDays(1).toEpochDay(),
        )
        val res = repo.processDueRecurringTransactionsWithDetails(LocalDate.of(2028, 4, 1).toEpochDay())
        assertEquals(3, res.generatedCount)
        val generated = db.transactions().observeAll().first().sortedBy { it.dateEpochDay }
        assertEquals(
            listOf(LocalDate.of(2028, 1, 31), LocalDate.of(2028, 2, 29), LocalDate.of(2028, 3, 31)),
            generated.map { LocalDate.ofEpochDay(it.dateEpochDay) },
        )
        assertTrue(generated.all { it.amountPaise == 6_000L && it.isShared && it.mySharePaise == 2_000L })
        assertFalse(db.recurringTransactions().getById(schedId)!!.isEnabled)
        assertEquals(82_000L, db.accounts().getById(bankId)!!.balancePaise)
    }

    @Test
    fun control_fd_activeVsExistingAndIndependentDecimalCompoundingCheck() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "Bank", balancePaise = 500_000L))
        val start = LocalDate.of(2026, 1, 1).toEpochDay()
        val maturity = LocalDate.of(2027, 1, 1).toEpochDay()
        val independent = independentFdMaturityDecimal(100_000L, 775, start, maturity, 4).longValueExact()
        val prod = FixedDepositCalculator.calculateMaturityAmountPaise(100_000L, 775, start, maturity, CompoundingFrequency.QUARTERLY)
        assertTrue("FD maturity delta within 1 paisa for 1-year quarterly: ind=$independent prod=$prod",
            kotlin.math.abs(independent - prod) <= 1L)

        // Active FD debits principal immediately; existing FD does not.
        val activeId = repo.addFixedDeposit("Active FD", bankId, 100_000L, 775, start, maturity, independent, isExisting = false)
        assertEquals(400_000L, db.accounts().getById(bankId)!!.balancePaise)
        val existingId = repo.addFixedDeposit("Existing FD", bankId, 50_000L, 775, start, maturity, independent, isExisting = true)
        assertEquals(400_000L, db.accounts().getById(bankId)!!.balancePaise)
        assertTrue(activeId != existingId)
    }

    // --- Expected-red counterexamples (assert the TRUE invariant!) ---

    @Test
    fun f18_contradictoryAllocationFlags_bothOrders_mustSuspendWithoutAnyWrite() = runTest {
        // Exact Astra Phase 4.3C probeAmbiguousInterest fixture in BOTH flag orders.
        val start = LocalDate.of(2026, 12, 4)
        val today = start.plusDays(2)
        val diagnostics = mutableListOf<String>()
        var allSuspendedCleanly = true
        for (order in listOf(true to false, false to true)) {
            val localDb = FakeSpendTrackDatabase()
            val localEngine = SavingsInterestEngine(localDb)
            val (bankId, txId, _) = seedF18Fixture(localDb, firstFlag = order.first, secondFlag = order.second)
            val safetyStatus = classifyAllocationProvenance(localDb.settlementAllocations().getByTransactionId(txId))
            assertEquals(AccrualSafetyStatus.UNRESOLVED_CONTRADICTORY_PROVENANCE, safetyStatus)

            val beforeSnapshot = localDb.captureSnapshot()
            val preview = runCatching { localEngine.previewMissingDailyInterest(bankId, start.toEpochDay(), today) }
            val result = runCatching { localEngine.recalculateAndBackfillInterest(bankId, start.toEpochDay(), today = today) }
            val afterSnapshot = localDb.captureSnapshot()
            val posted = result.getOrNull()?.postedCount
            val balanceAfter = localDb.accounts().getById(bankId)!!.balancePaise
            val unchanged = beforeSnapshot == afterSnapshot
            val previewEod = preview.getOrNull()?.missingDays?.firstOrNull()?.eodBalancePaise
            val previewTotal = preview.getOrNull()?.totalMissingInterestPaise
            diagnostics += "order=${order.first}/${order.second} status=$safetyStatus previewEod=$previewEod previewTotal=$previewTotal posted=$posted balanceAfter=$balanceAfter unchanged=$unchanged"
            if (posted != 0 || !unchanged) {
                allSuspendedCleanly = false
            }
        }
        assertTrue(
            "F18 contradictory allocation flags MUST suspend accrual with zero writes and unchanged snapshot " +
                "(expected posted=0, balance=10000000, unchanged=true): ${diagnostics.joinToString(" | ")}",
            allSuspendedCleanly,
        )
    }

    @Test
    fun sw11_fdPrincipalOpenedAfterAccrualDay_mustPreservePriorDayClose100000() = runTest {
        val nov4 = LocalDate.of(2026, 11, 4)
        val nov5 = LocalDate.of(2026, 11, 5)
        val nov6 = LocalDate.of(2026, 11, 6)
        val expected = independentDailyTable(nov5, nov5, { 100_000L }, { 365 }).single()
        assertEquals(10L, expected.roundedPayoutPaise)

        val bankId = db.accounts().insert(
            TestFixtures.account(
                name = "Savings",
                bank = "HDFC",
                balancePaise = 100_000L,
                interestRateBps = 365,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = nov4.toEpochDay(),
            ),
        )
        // Open new 40,000 FD on 6 Nov before processing 5 Nov interest.
        repo.addFixedDeposit("FD 40k", bankId, 40_000L, 700, nov6.toEpochDay(), nov6.plusYears(1).toEpochDay(), 42_800L, isExisting = false)
        assertEquals(60_000L, db.accounts().getById(bankId)!!.balancePaise)

        repo.processDueSavingsInterest(nov6)
        val finalCash = db.accounts().getById(bankId)!!.balancePaise
        val interestTx = db.transactions().observeAll().first().singleOrNull { it.type == TransactionType.INCOME }
        assertEquals(
            "SW-11 FD principal opened on 6 Nov must not reduce 5 Nov close (expected close=100000, interest=10, cash=60010; observed interest=${interestTx?.amountPaise}, cash=$finalCash)",
            60_010L,
            finalCash,
        )
    }

    @Test
    fun ir11_fdMaturityWithZeroAndPositiveYield_mustNotSuppressSavingsInterest() = runTest {
        val diagnostics = mutableListOf<String>()
        var allCorrect = true
        for (yieldPaise in listOf(0L, 100L)) {
            for (matureFirst in listOf(true, false)) {
                val localDb = FakeSpendTrackDatabase()
                TestFixtures.seedStandardCategories(localDb)
                val localRepo = FinanceRepository(localDb)
                val nov4 = LocalDate.of(2026, 11, 4)
                val nov6 = LocalDate.of(2026, 11, 6)
                val bankId = localDb.accounts().insert(
                    TestFixtures.account(
                        name = "Savings",
                        bank = "HDFC",
                        balancePaise = 100_000L,
                        interestRateBps = 365,
                        interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                        lastInterestPostingEpochDay = nov4.toEpochDay(),
                    ),
                )
                localRepo.addFixedDeposit(
                    name = "Maturing FD",
                    linkedAccountId = bankId,
                    principalPaise = 10_000L,
                    interestRateBps = 0,
                    startDateEpochDay = nov4.minusDays(30).toEpochDay(),
                    maturityDateEpochDay = nov6.toEpochDay(),
                    maturityAmountPaise = 10_000L + yieldPaise,
                    isExisting = true,
                )
                if (matureFirst) {
                    localRepo.matureDueDepositsWithDetails(nov6.toEpochDay())
                    localRepo.processDueSavingsInterest(nov6)
                } else {
                    localRepo.processDueSavingsInterest(nov6)
                    localRepo.matureDueDepositsWithDetails(nov6.toEpochDay())
                }
                val expectedCash = 110_010L + yieldPaise
                val actualCash = localDb.accounts().getById(bankId)!!.balancePaise
                val savingsRows = localDb.transactions().observeAll().first().filter {
                    it.type == TransactionType.INCOME && !(it.externalHash?.startsWith("fd_maturity:") ?: false)
                }
                diagnostics += "yield=$yieldPaise matureFirst=$matureFirst cash=$actualCash/$expectedCash savings=${savingsRows.map { it.amountPaise }}"
                if (actualCash != expectedCash || savingsRows.map { it.amountPaise } != listOf(10L)) {
                    allCorrect = false
                }
            }
        }
        assertTrue(
            "IR-11 FD maturity must not distort/suppress 5 Nov savings interest (10 paise): ${diagnostics.joinToString(" | ")}",
            allCorrect,
        )
    }

    @Test
    fun ir12_nonSliceDailyPartitions_10x1_5x2_1x10_mustAllReach4004() = runTest {
        val nov4 = LocalDate.of(2026, 11, 4)
        val diagnostics = mutableListOf<String>()
        var allMatch = true
        for (stepDays in listOf(1L, 2L, 10L)) {
            val localDb = FakeSpendTrackDatabase()
            TestFixtures.seedStandardCategories(localDb)
            val localRepo = FinanceRepository(localDb)
            val bankId = localDb.accounts().insert(
                TestFixtures.account(
                    name = "Standard Savings",
                    bank = "HDFC",
                    balancePaise = 4_000L,
                    interestRateBps = 365,
                    interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                    lastInterestPostingEpochDay = nov4.toEpochDay(),
                ),
            )
            var d = nov4.plusDays(stepDays)
            while (!d.isAfter(LocalDate.of(2026, 11, 14))) {
                localRepo.processDueSavingsInterest(d.plusDays(1))
                d = d.plusDays(stepDays)
            }
            val finalCash = localDb.accounts().getById(bankId)!!.balancePaise
            val cursor = localDb.accounts().getById(bankId)!!.lastInterestPostingEpochDay
            diagnostics += "step=$stepDays cash=$finalCash cursor=${cursor?.let { LocalDate.ofEpochDay(it) }}"
            if (finalCash != 4_004L) allMatch = false
        }
        assertTrue(
            "IR-12 daily accrual must be partition-independent (expected 4004 for 10x1, 5x2, 1x10): ${diagnostics.joinToString(" | ")}",
            allMatch,
        )
    }

    @Test
    fun sw35_asymmetricSplitSchedule_mustRejectOrPreserveExactShares() = runTest {
        val bankId = db.accounts().insert(TestFixtures.account(name = "Bank", balancePaise = 100_000L))
        val rentCat = categoriesByKey.getValue("default_expense_rent").id
        val start = LocalDate.of(2026, 12, 1)
        val txId = repo.addTransaction(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = rentCat,
                dateEpochDay = start.toEpochDay(),
                amountPaise = 10_000L,
                isShared = true,
                mySharePaise = 2_000L,
                sharedWith = "Ava, Ben",
                splitDetails = SharedExpenseHelper.serialize(
                    SplitDetails("You", SplitMethod.CUSTOM, listOf("You", "Ava", "Ben"), mapOf("You" to 2_000L, "Ava" to 7_000L, "Ben" to 1_000L)),
                ),
            ),
        )
        assertEquals(listOf(7_000L, 1_000L), db.owed().getBySourceTransactionId(txId).sortedBy { it.personName }.map { it.amountPaise })

        // Attempt creating recurring schedule representing that asymmetric split.
        val scheduleResult = runCatching {
            repo.addRecurringTransaction(
                RecurringTransactionEntity(
                    description = "Asymmetric Shared",
                    amountPaise = 10_000L,
                    categoryId = rentCat,
                    accountId = bankId,
                    type = TransactionType.EXPENSE,
                    frequency = RecurrenceFrequency.MONTHLY,
                    startDateEpochDay = start.plusMonths(1).toEpochDay(),
                    nextOccurrenceEpochDay = start.plusMonths(1).toEpochDay(),
                    isShared = true,
                    mySharePaise = 2_000L,
                    sharedWith = "Ava, Ben",
                ),
                todayEpochDay = start.toEpochDay(),
            )
        }
        if (scheduleResult.isSuccess) {
            repo.processDueRecurringTransactionsWithDetails(start.plusMonths(1).toEpochDay())
            val nextTx = db.transactions().observeAll().first().single { it.id != txId }
            val nextOwed = db.owed().getBySourceTransactionId(nextTx.id).sortedBy { it.personName }.map { it.personName to it.amountPaise }
            assertEquals(
                "SW-35 recurring schedule silently degraded asymmetric 7000/1000 split into $nextOwed",
                listOf("Ava" to 7_000L, "Ben" to 1_000L),
                nextOwed,
            )
        }
    }

    @Test
    fun ir22_futureCustomRateScheduleEntry_mustNotApplyRetroactivelyToEarlierDate() {
        val acc = TestFixtures.account(
            id = 1L,
            name = "Custom Savings",
            bank = "HDFC",
            interestRateBps = 350,
            interestCreditFrequency = InterestCreditFrequency.DAILY.name,
            interestRateSchedule = "2026-11-01:600",
        )
        val beforeEffective = SavingsInterestCalculator.effectiveRateBpsForDate(acc, LocalDate.of(2026, 10, 31))
        val onEffective = SavingsInterestCalculator.effectiveRateBpsForDate(acc, LocalDate.of(2026, 11, 1))
        assertEquals(600, onEffective)
        assertEquals(350, beforeEffective)

        // Contrast with Slice account carrying a future custom schedule entry (no earlier entry).
        val sliceWithFutureSchedule = TestFixtures.account(
            id = 2L,
            name = "Slice Savings",
            bank = "Slice",
            interestRateBps = 525,
            interestCreditFrequency = InterestCreditFrequency.DAILY.name,
            interestRateSchedule = "2026-12-01:600",
        )
        val sliceBefore = SavingsInterestCalculator.effectiveRateBpsForDate(sliceWithFutureSchedule, LocalDate.of(2026, 10, 15))
        assertEquals(
            "IR-22 Slice effective rate before 2026-12-01 must NOT retroactively adopt future 600 bps (observed=$sliceBefore)",
            550,
            sliceBefore,
        )
    }

    @Test
    fun ir23_backdatedDepositBeforeCursor_mustBeReflectedInAccrualWithoutTouchingVerifiedPosting() = runTest {
        val dec4 = LocalDate.of(2026, 12, 4)
        val dec5 = LocalDate.of(2026, 12, 5)
        val dec6 = LocalDate.of(2026, 12, 6)
        val dec7 = LocalDate.of(2026, 12, 7)
        val interestCat = categoriesByKey.getValue("default_income_interest").id
        val incomeCat = categoriesByKey.getValue("default_income_salary").id

        val sliceId = db.accounts().insert(
            TestFixtures.account(
                name = "Slice Savings",
                bank = "Slice",
                // Clean opening 10,000,000 + verified dec4 (1,507) + unverified dec5 (1,507) = 10,003,014.
                balancePaise = 10_003_014L,
                interestRateBps = 550,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = dec5.toEpochDay(),
                syncId = "slice-ir23",
            ),
        )
        // Statement-verified credit for dec4 (must stay untouched).
        val verifiedTxId = db.transactions().insert(
            TestFixtures.tx(
                accountId = sliceId,
                categoryId = interestCat,
                dateEpochDay = dec5.toEpochDay(),
                description = "Interest for 04-Dec-2026",
                amountPaise = 1_507L,
                type = TransactionType.INCOME,
                isStatementVerified = true,
                externalHash = "interest:slice-ir23:${dec4.toEpochDay()}",
            ),
        )
        // Unverified credit for dec5 (1,507 on 10,001,507) before backdated deposit.
        db.transactions().insert(
            TestFixtures.tx(
                accountId = sliceId,
                categoryId = interestCat,
                dateEpochDay = dec6.toEpochDay(),
                description = "Interest for 05-Dec-2026",
                amountPaise = 1_507L,
                type = TransactionType.INCOME,
                isStatementVerified = false,
                externalHash = "interest:slice-ir23:${dec5.toEpochDay()}",
            ),
        )

        // Backdated +5,000,000 deposit on dec5 -> new dec5 EOD is 15,001,507 -> independent dec5 accrual at 550 bps = 2,261 paise (was 1,507).
        val expectedDec5 = independentDailyTable(dec5, dec5, { 15_001_507L }, { 550 }, compoundPosted = false).single().roundedPayoutPaise
        assertEquals(2_261L, expectedDec5)
        repo.addTransaction(
            TestFixtures.tx(
                accountId = sliceId,
                categoryId = incomeCat,
                dateEpochDay = dec5.toEpochDay(),
                description = "Backdated Salary",
                amountPaise = 5_000_000L,
                type = TransactionType.INCOME,
            ),
        )
        // Trigger normal due interest processing (without manual backfill).
        repo.processDueSavingsInterest(dec7)

        assertNotNull("Verified dec4 posting must remain intact", db.transactions().getById(verifiedTxId))
        val dec5Interest = db.transactions().observeAll().first().single { it.description == "Interest for 05-Dec-2026" }
        assertEquals(
            "IR-23 backdated deposit on 5 Dec must invalidate unverified 5 Dec accrual (expected=$expectedDec5, observed=${dec5Interest.amountPaise}, cursor=${db.accounts().getById(sliceId)!!.lastInterestPostingEpochDay})",
            expectedDec5,
            dec5Interest.amountPaise,
        )
    }

    @Test
    fun ir23_nonSliceBackdatedDepositBeforeCursor_mustInvalidateOrFlagStaleAccrual() = runTest {
        val dec4 = LocalDate.of(2026, 12, 4)
        val dec5 = LocalDate.of(2026, 12, 5)
        val dec6 = LocalDate.of(2026, 12, 6)
        val dec7 = LocalDate.of(2026, 12, 7)
        val interestCat = categoriesByKey.getValue("default_income_interest").id
        val incomeCat = categoriesByKey.getValue("default_income_salary").id

        val bankId = db.accounts().insert(
            TestFixtures.account(
                name = "Standard Daily Bank",
                bank = "HDFC",
                balancePaise = 10_001_000L,
                interestRateBps = 365,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = dec5.toEpochDay(),
                syncId = "hdfc-ir23",
            ),
        )
        // Unverified dec5 interest = 1,000 paise on 10,000,000 @ 365 bps.
        db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = interestCat,
                dateEpochDay = dec6.toEpochDay(),
                description = "Interest for 05-Dec-2026 - 05-Dec-2026",
                amountPaise = 1_000L,
                type = TransactionType.INCOME,
                isStatementVerified = false,
                externalHash = "interest:hdfc-ir23:${dec5.toEpochDay()}",
            ),
        )
        val expectedDec5 = independentDailyTable(dec5, dec5, { 15_000_000L }, { 365 }, compoundPosted = false).single().roundedPayoutPaise
        assertEquals(1_500L, expectedDec5)

        repo.addTransaction(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = incomeCat,
                dateEpochDay = dec5.toEpochDay(),
                description = "Backdated Deposit",
                amountPaise = 5_000_000L,
                type = TransactionType.INCOME,
            ),
        )
        repo.processDueSavingsInterest(dec7)
        val actualDec5 = db.transactions().observeAll().first().single { it.description.contains("05-Dec-2026") }
        assertEquals(
            "IR-23 non-Slice backdated deposit on 5 Dec left unverified accrual stale (expected=$expectedDec5, observed=${actualDec5.amountPaise}, cursor=${db.accounts().getById(bankId)!!.lastInterestPostingEpochDay})",
            expectedDec5,
            actualDec5.amountPaise,
        )
    }
}
