package com.spendtrack.app

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.DataHealthAuditor
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.data.repository.SavingsInterestEngine
import com.spendtrack.app.data.repository.SettlementDeleteMode
import com.spendtrack.app.data.repository.SettlementLedgerManager
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.sync.SyncCoordinator
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncQueryDao
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.ui.charts.SpendingChartPeriod
import com.spendtrack.app.ui.charts.SpendingChartsCalculator
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import com.spendtrack.app.ui.spending.DateFilterType
import com.spendtrack.app.ui.spending.TransactionDateFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.Executor

class SettlementRoundOffFeatureTest {

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    // -------------------------------------------------------------------------
    // 1. All 6 Accounting Cases + Audit Health + Exact Auto Notes
    // -------------------------------------------------------------------------
    @Test
    fun allSixSettlementRoundOffCases_maintainWalletLedgerAndAuditIntegrity() = runBlocking {
        val today = LocalDate.of(2026, 12, 4)

        // Case 1: B > 0 (OWED_TO_ME = ₹1,000), actual = ₹995 -> Cash Income ₹995 + Round-off Expense ₹5
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 500_000L))
            repo.createPerson("Rohan")
            repo.addOwed(
                OwedEntity(
                    personName = "Rohan",
                    amountPaise = 100_000L,
                    direction = OwedDirection.OWED_TO_ME,
                    originalAmountPaise = 100_000L,
                )
            )

            val res = repo.settlePersonWithRoundOff("rohan", 99_500L, bankId, today.toEpochDay())
            assertNotNull(res.cashTransactionId)
            val cashTx = db.transactions().getById(res.cashTransactionId!!)!!
            val roundOffTx = db.transactions().getById(res.roundOffTransactionId!!)!!

            assertEquals(TransactionType.INCOME, cashTx.type)
            assertEquals(99_500L, cashTx.amountPaise)
            assertEquals(bankId, cashTx.accountId)
            assertTrue(cashTx.isExcludedFromCalculations)
            assertTrue(cashTx.keepInAccountBalance)
            assertTrue(cashTx.affectsWalletBalance)
            assertFalse(cashTx.isSettlementRoundoff)

            assertEquals(TransactionType.EXPENSE, roundOffTx.type)
            assertEquals(500L, roundOffTx.amountPaise)
            assertEquals(0L, roundOffTx.accountId)
            assertFalse(roundOffTx.isExcludedFromCalculations)
            assertFalse(roundOffTx.affectsWalletBalance)
            assertTrue(roundOffTx.isSettlementRoundoff)
            assertEquals(cashTx.settlementGroupId, roundOffTx.settlementGroupId)
            assertEquals(100_000L, roundOffTx.originalPendingPaise)
            assertEquals(99_500L, roundOffTx.actualSettledPaise)
            assertEquals("Settled ₹1,000 with ₹995 (Rohan) — ₹5 round-off", roundOffTx.description)
            val cat = db.categories().getById(roundOffTx.categoryId)!!
            assertEquals(SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME, cat.name)
            assertFalse(cat.isIncomeCategory)
            assertTrue(cat.isSystemCategory)

            assertEquals(599_500L, db.accounts().getById(bankId)!!.balancePaise)
            assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
            assertHealthyAudit(db, today)
        }

        // Case 2: B > 0 (OWED_TO_ME = ₹6), actual = ₹0 -> Zero-cash write-off Expense ₹6, wallet untouched
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 500_000L))
            repo.createPerson("Aarav")
            repo.addOwed(
                OwedEntity(
                    personName = "Aarav",
                    amountPaise = 600L,
                    direction = OwedDirection.OWED_TO_ME,
                    originalAmountPaise = 600L,
                )
            )

            val res = repo.settlePersonWithRoundOff("aarav", 0L, null, today.toEpochDay())
            assertNull(res.cashTransactionId)
            assertNull(res.settlementGroupId)
            assertEquals(1, db.transactionsList.size)
            val roundOffTx = db.transactions().getById(res.roundOffTransactionId!!)!!

            assertEquals(TransactionType.EXPENSE, roundOffTx.type)
            assertEquals(600L, roundOffTx.amountPaise)
            assertEquals(0L, roundOffTx.accountId)
            assertFalse(roundOffTx.affectsWalletBalance)
            assertTrue(roundOffTx.isSettlementRoundoff)
            assertFalse(roundOffTx.isExcludedFromCalculations)
            assertEquals(600L, roundOffTx.originalPendingPaise)
            assertEquals(0L, roundOffTx.actualSettledPaise)
            assertEquals("Closed pending ₹6 balance (Aarav) — written off", roundOffTx.description)

            assertEquals(500_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
            assertHealthyAudit(db, today)
        }

        // Case 3: B > 0 (OWED_TO_ME = ₹1,000), actual = ₹1,050 -> Cash Income ₹1,050 + Round-off Income ₹50
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 500_000L))
            repo.createPerson("Rohan")
            repo.addOwed(
                OwedEntity(
                    personName = "Rohan",
                    amountPaise = 100_000L,
                    direction = OwedDirection.OWED_TO_ME,
                    originalAmountPaise = 100_000L,
                )
            )

            val res = repo.settlePersonWithRoundOff("rohan", 105_000L, bankId, today.toEpochDay())
            assertNotNull(res.cashTransactionId)
            val cashTx = db.transactions().getById(res.cashTransactionId!!)!!
            val roundOffTx = db.transactions().getById(res.roundOffTransactionId!!)!!

            assertEquals(TransactionType.INCOME, cashTx.type)
            assertEquals(105_000L, cashTx.amountPaise)
            assertTrue(cashTx.isExcludedFromCalculations)
            assertTrue(cashTx.keepInAccountBalance)

            assertEquals(TransactionType.INCOME, roundOffTx.type)
            assertEquals(5_000L, roundOffTx.amountPaise)
            assertEquals(0L, roundOffTx.accountId)
            assertFalse(roundOffTx.affectsWalletBalance)
            assertTrue(roundOffTx.isSettlementRoundoff)
            assertFalse(roundOffTx.isExcludedFromCalculations)
            assertEquals(cashTx.settlementGroupId, roundOffTx.settlementGroupId)
            assertEquals("Settled ₹1,000 with ₹1,050 (Rohan) — ₹50 round-off", roundOffTx.description)
            assertTrue(db.categories().getById(roundOffTx.categoryId)!!.isIncomeCategory)
            assertTrue(db.settlementAllocations().getByTransactionId(roundOffTx.id).isEmpty())

            assertEquals(605_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
            assertHealthyAudit(db, today)
        }

        // Case 4: B < 0 (I_OWE = ₹1,000), actual = ₹995 -> Cash Expense ₹995 + Round-off Income ₹5
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 500_000L))
            repo.createPerson("Meera")
            repo.addOwed(
                OwedEntity(
                    personName = "Meera",
                    amountPaise = 100_000L,
                    direction = OwedDirection.I_OWE,
                    originalAmountPaise = 100_000L,
                )
            )

            val res = repo.settlePersonWithRoundOff("meera", 99_500L, bankId, today.toEpochDay())
            val cashTx = db.transactions().getById(res.cashTransactionId!!)!!
            val roundOffTx = db.transactions().getById(res.roundOffTransactionId!!)!!

            assertEquals(TransactionType.EXPENSE, cashTx.type)
            assertEquals(99_500L, cashTx.amountPaise)
            assertTrue(cashTx.isExcludedFromCalculations)
            assertTrue(cashTx.keepInAccountBalance)

            assertEquals(TransactionType.INCOME, roundOffTx.type)
            assertEquals(500L, roundOffTx.amountPaise)
            assertEquals(0L, roundOffTx.accountId)
            assertFalse(roundOffTx.affectsWalletBalance)
            assertTrue(roundOffTx.isSettlementRoundoff)
            assertTrue(db.categories().getById(roundOffTx.categoryId)!!.isIncomeCategory)

            assertEquals(400_500L, db.accounts().getById(bankId)!!.balancePaise)
            assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
            assertHealthyAudit(db, today)
        }

        // Case 5: B < 0 (I_OWE = ₹6), actual = ₹0 -> Zero-cash write-off Income ₹6, wallet untouched
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 500_000L))
            repo.createPerson("Meera")
            repo.addOwed(
                OwedEntity(
                    personName = "Meera",
                    amountPaise = 600L,
                    direction = OwedDirection.I_OWE,
                    originalAmountPaise = 600L,
                )
            )

            val res = repo.settlePersonWithRoundOff("meera", 0L, null, today.toEpochDay())
            assertNull(res.cashTransactionId)
            val roundOffTx = db.transactions().getById(res.roundOffTransactionId!!)!!
            assertEquals(TransactionType.INCOME, roundOffTx.type)
            assertEquals(600L, roundOffTx.amountPaise)
            assertFalse(roundOffTx.affectsWalletBalance)
            assertEquals("Closed pending ₹6 balance (Meera) — written off", roundOffTx.description)

            assertEquals(500_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
            assertHealthyAudit(db, today)
        }

        // Case 6: B < 0 (I_OWE = ₹1,000), actual = ₹1,050 -> Cash Expense ₹1,050 + Round-off Expense ₹50
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 500_000L))
            repo.createPerson("Meera")
            repo.addOwed(
                OwedEntity(
                    personName = "Meera",
                    amountPaise = 100_000L,
                    direction = OwedDirection.I_OWE,
                    originalAmountPaise = 100_000L,
                )
            )

            val res = repo.settlePersonWithRoundOff("meera", 105_000L, bankId, today.toEpochDay())
            val cashTx = db.transactions().getById(res.cashTransactionId!!)!!
            val roundOffTx = db.transactions().getById(res.roundOffTransactionId!!)!!

            assertEquals(TransactionType.EXPENSE, cashTx.type)
            assertEquals(105_000L, cashTx.amountPaise)

            assertEquals(TransactionType.EXPENSE, roundOffTx.type)
            assertEquals(5_000L, roundOffTx.amountPaise)
            assertEquals(0L, roundOffTx.accountId)
            assertFalse(roundOffTx.affectsWalletBalance)
            assertTrue(roundOffTx.isSettlementRoundoff)
            assertFalse(db.categories().getById(roundOffTx.categoryId)!!.isIncomeCategory)
            assertTrue(db.settlementAllocations().getByTransactionId(roundOffTx.id).isEmpty())

            assertEquals(395_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
            assertHealthyAudit(db, today)
        }
    }

    @Test
    fun zeroCashQuickCloseOverTenRupeesRejected_andSingleEntrySettleOwedWithRoundOffWorks() = runBlocking {
        val db = RoundOffTestDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()
        val bankId = db.accounts().insert(AccountEntity(name = "Bank", balancePaise = 100_000L))
        repo.createPerson("Kabir")
        val firstOwedId = db.owed().insert(
            OwedEntity(
                personName = "Kabir",
                amountPaise = 1_500L, // ₹15 (> ₹10 quick-close limit)
                direction = OwedDirection.OWED_TO_ME,
                originalAmountPaise = 1_500L,
            )
        )
        val secondOwedId = db.owed().insert(
            OwedEntity(
                personName = "Kabir",
                amountPaise = 20_000L,
                direction = OwedDirection.OWED_TO_ME,
                originalAmountPaise = 20_000L,
            )
        )

        var rejected = false
        try {
            repo.settleOwedWithRoundOff(firstOwedId, 0L, null)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Zero-cash write-off above ₹10 must be rejected", rejected)

        // Settle only first entry with ₹12 (₹3 round-off) -> second entry remains completely open
        val res = repo.settleOwedWithRoundOff(firstOwedId, 1_200L, bankId)
        assertNotNull(res.cashTransactionId)
        assertEquals(0L, db.owed().getById(firstOwedId)!!.amountPaise)
        assertEquals(1_500L, db.owed().getById(firstOwedId)!!.repaidAmountPaise)
        assertEquals(20_000L, db.owed().getById(secondOwedId)!!.amountPaise)
        assertEquals(101_200L, db.accounts().getById(bankId)!!.balancePaise)
        assertHealthyAudit(db, LocalDate.now())
    }

    // -------------------------------------------------------------------------
    // 2. Adjustment 1: Overpayment Auto-Enable & Lock ON + >₹50 Warning
    // -------------------------------------------------------------------------
    @Test
    fun settleUpUiState_overpaymentAutoEnablesAndLocksToggleOnAndPreservesWarning() {
        val exact = SettlementRoundOffPolicy.computeSettleUpUiState(
            pendingPaise = 100_000L,
            enteredPaise = 100_000L,
            userToggleEnabled = true,
            isIncoming = true,
        )
        assertFalse(exact.differsFromPending)
        assertFalse(exact.effectiveToggleEnabled)
        assertFalse(exact.isToggleLocked)

        val underSmallOff = SettlementRoundOffPolicy.computeSettleUpUiState(
            pendingPaise = 100_000L,
            enteredPaise = 99_500L,
            userToggleEnabled = false,
            isIncoming = true,
        )
        assertTrue(underSmallOff.differsFromPending)
        assertFalse(underSmallOff.isOverpayment)
        assertFalse(underSmallOff.effectiveToggleEnabled)
        assertFalse(underSmallOff.isToggleLocked)
        assertTrue(underSmallOff.isSmallDiffSuggested)
        assertFalse(underSmallOff.showLargeGapWarning)
        assertTrue(underSmallOff.isRoundOffExpense)

        val underLargeOn = SettlementRoundOffPolicy.computeSettleUpUiState(
            pendingPaise = 100_000L,
            enteredPaise = 90_000L,
            userToggleEnabled = true,
            isIncoming = false,
        )
        assertTrue(underLargeOn.effectiveToggleEnabled)
        assertFalse(underLargeOn.isToggleLocked)
        assertTrue(underLargeOn.showLargeGapWarning)
        assertFalse(underLargeOn.isRoundOffExpense)

        // Adjustment 1: Overpayment (A > P) forces effectiveToggleEnabled = true & isToggleLocked = true
        // even when userToggleEnabled = false, and preserves diff > ₹50 warning.
        val overSmall = SettlementRoundOffPolicy.computeSettleUpUiState(
            pendingPaise = 100_000L,
            enteredPaise = 100_500L,
            userToggleEnabled = false,
            isIncoming = true,
        )
        assertTrue(overSmall.isOverpayment)
        assertTrue(overSmall.effectiveToggleEnabled)
        assertTrue(overSmall.isToggleLocked)
        assertTrue(overSmall.isSmallDiffSuggested)
        assertFalse(overSmall.showLargeGapWarning)
        assertFalse(overSmall.isRoundOffExpense) // Income round-off on incoming overpayment

        val overLarge = SettlementRoundOffPolicy.computeSettleUpUiState(
            pendingPaise = 100_000L,
            enteredPaise = 106_000L, // diff ₹60 > ₹50
            userToggleEnabled = false,
            isIncoming = false,
        )
        assertTrue(overLarge.isOverpayment)
        assertTrue(overLarge.effectiveToggleEnabled)
        assertTrue(overLarge.isToggleLocked)
        assertTrue(overLarge.showLargeGapWarning)
        assertTrue(overLarge.isRoundOffExpense) // Expense round-off on outgoing overpayment
    }

    // -------------------------------------------------------------------------
    // 3. Adjustment 2: Person Ledger Group Visibility for Overpayment Pairs
    // -------------------------------------------------------------------------
    @Test
    fun personLedgerVisibility_includesOverpaymentRoundOffViaSettlementGroupIdWithoutAllocations() = runBlocking {
        val db = RoundOffTestDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()
        val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 500_000L))
        repo.createPerson("Priya")
        repo.createPerson("Other")

        val priyaOwedId = db.owed().insert(
            OwedEntity(
                personName = "Priya",
                amountPaise = 100_000L,
                direction = OwedDirection.OWED_TO_ME,
                originalAmountPaise = 100_000L,
            )
        )
        val otherOwedId = db.owed().insert(
            OwedEntity(
                personName = "Other",
                amountPaise = 50_000L,
                direction = OwedDirection.OWED_TO_ME,
                originalAmountPaise = 50_000L,
            )
        )

        val priyaRes = repo.settlePersonWithRoundOff("priya", 105_000L, bankId)
        val otherRes = repo.settlePersonWithRoundOff("other", 52_000L, bankId)

        // Confirm overpayment round-off has NO allocation row pointing to it directly
        val priyaRoundOffId = priyaRes.roundOffTransactionId!!
        val otherRoundOffId = otherRes.roundOffTransactionId!!
        assertTrue(db.settlementAllocations().getByTransactionId(priyaRoundOffId).isEmpty())

        val priyaLinkedTxIds = db.settlementAllocationsList
            .filter { it.owedId == priyaOwedId }
            .mapTo(HashSet()) { it.settlementTransactionId }

        val visibleForPriya = SettlementRoundOffPolicy.resolvePersonGroupRoundOffTransactions(
            personOwedIds = setOf(priyaOwedId),
            personLinkedTxIds = priyaLinkedTxIds,
            allocations = db.settlementAllocationsList,
            transactions = db.transactionsList,
        )
        assertEquals(listOf(priyaRoundOffId), visibleForPriya.map { it.id })

        val otherLinkedTxIds = db.settlementAllocationsList
            .filter { it.owedId == otherOwedId }
            .mapTo(HashSet()) { it.settlementTransactionId }
        val visibleForOther = SettlementRoundOffPolicy.resolvePersonGroupRoundOffTransactions(
            personOwedIds = setOf(otherOwedId),
            personLinkedTxIds = otherLinkedTxIds,
            allocations = db.settlementAllocationsList,
            transactions = db.transactionsList,
        )
        assertEquals(listOf(otherRoundOffId), visibleForOther.map { it.id })
    }

    // -------------------------------------------------------------------------
    // 4. Adjustment 3 & Non-Cash Guardrails across Repositories & Calculators
    // -------------------------------------------------------------------------
    @Test
    fun nonCashRoundOff_neverMutatesWalletsInterestsNetWorthOrFailsAudit() = runBlocking {
        val db = RoundOffTestDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()
        val today = LocalDate.of(2026, 12, 4)
        val sliceAcc = AccountEntity(
            name = "Slice SFB",
            balancePaise = 100_000L,
            interestRateBps = 550,
            lastInterestPostingEpochDay = today.minusDays(1).toEpochDay(),
        )
        val backfillPreviewAcc = sliceAcc.copy(
            id = 99L,
            lastInterestPostingEpochDay = today.minusDays(5).toEpochDay(),
        )
        val sliceId = db.accounts().insert(sliceAcc)
        repo.createPerson("Nina")
        repo.addOwed(
            OwedEntity(
                personName = "Nina",
                amountPaise = 50_000L,
                direction = OwedDirection.OWED_TO_ME,
                originalAmountPaise = 50_000L,
            )
        )

        // Manual non-cash round-off insertion without wallet account
        val expenseRoundOffCat = db.categoriesList.first {
            !it.isIncomeCategory && it.name == SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME
        }
        val manualRoundOffId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.minusDays(2).toEpochDay(),
                description = "Manual write-off",
                amountPaise = 500L,
                categoryId = expenseRoundOffCat.id,
                accountId = 0L,
                type = TransactionType.EXPENSE,
                isSettlementRoundoff = true,
                affectsWalletBalance = false,
            )
        )
        val manualRoundOff = db.transactions().getById(manualRoundOffId)!!
        assertFalse(affectsAccountBalance(manualRoundOff))
        assertEquals(100_000L, db.accounts().getById(sliceId)!!.balancePaise)

        // Interest engine must ignore non-cash round-off entries even if accountId were spoofed
        val spoofedAccountRoundOff = manualRoundOff.copy(accountId = backfillPreviewAcc.id)
        val withRoundOff = SavingsInterestEngine.buildDailyInterestBackfillPreview(
            account = backfillPreviewAcc,
            allTransactions = listOf(spoofedAccountRoundOff),
            today = today,
        )
        val withoutRoundOff = SavingsInterestEngine.buildDailyInterestBackfillPreview(
            account = backfillPreviewAcc,
            allTransactions = emptyList(),
            today = today,
        )
        assertEquals(withoutRoundOff.totalMissingInterestPaise, withRoundOff.totalMissingInterestPaise)

        // Net worth stays unaffected by non-cash round-off transaction itself
        val netWorth = NetWorthCalculator.calculate(
            accounts = db.accountsList,
            transactions = db.transactionsList,
            fixedDeposits = emptyList(),
            loans = emptyList(),
            owed = db.owedList,
            selectedMonth = YearMonth.from(today),
            todayDate = today,
        )
        assertEquals(150_000L, netWorth.netWorthPaise) // ₹1,000 bank + ₹500 still owed in manual test

        // Adjustment 3: DataHealthAuditor explicitly exempts !affectsWalletBalance / isSettlementRoundoff
        assertHealthyAudit(db, today)
    }

    // -------------------------------------------------------------------------
    // 5. Adjustment 4: Delete Guardrails & Mixed-Direction Undo
    // -------------------------------------------------------------------------
    @Test
    fun deleteGuardrails_underpaymentAllowsSingleOrBoth_overpaymentRequiresAtomicPair_andMixedDirectionRestores() = runBlocking {
        val today = LocalDate.of(2026, 12, 4)

        // 5A. Underpayment (A < P): delete policy allows Both or Only Selected
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "Bank", balancePaise = 200_000L))
            repo.createPerson("UnderUser")
            repo.addOwed(
                OwedEntity(
                    personName = "UnderUser",
                    amountPaise = 100_000L,
                    direction = OwedDirection.OWED_TO_ME,
                    originalAmountPaise = 100_000L,
                )
            )
            val res = repo.settlePersonWithRoundOff("underuser", 99_000L, bankId, today.toEpochDay())
            val cashTx = db.transactions().getById(res.cashTransactionId!!)!!
            val policy = SettlementRoundOffPolicy.resolveDeletePolicy(cashTx, db.transactionsList, "UnderUser")
            assertEquals(SettlementDeleteMode.PAIR_ALLOW_BOTH_OR_SELECTED, policy.mode)
            assertEquals(res.roundOffTransactionId, policy.pairedSibling?.id)

            // Single delete restores only cash portion (₹990); round-off (₹10) stays & loses group link
            repo.deleteTransaction(cashTx.id, deleteLinkedSettlementGroup = false)
            assertNull(db.transactions().getById(cashTx.id))
            val survivingRoundOff = db.transactions().getById(res.roundOffTransactionId!!)!!
            assertNull(survivingRoundOff.settlementGroupId)
            assertEquals(200_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertEquals(99_000L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
            assertHealthyAudit(db, today)

            // Deleting remaining round-off restores full ₹1,000
            repo.deleteTransaction(survivingRoundOff.id, deleteLinkedSettlementGroup = false)
            assertEquals(100_000L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
            assertHealthyAudit(db, today)
        }

        // 5B. Overpayment (A > P): delete policy is PAIR_ATOMIC_ONLY; single delete throws; atomic delete works
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "Bank", balancePaise = 200_000L))
            repo.createPerson("OverUser")
            repo.addOwed(
                OwedEntity(
                    personName = "OverUser",
                    amountPaise = 100_000L,
                    direction = OwedDirection.OWED_TO_ME,
                    originalAmountPaise = 100_000L,
                )
            )
            val res = repo.settlePersonWithRoundOff("overuser", 105_000L, bankId, today.toEpochDay())
            val cashTx = db.transactions().getById(res.cashTransactionId!!)!!
            val roundOffTx = db.transactions().getById(res.roundOffTransactionId!!)!!

            val cashPolicy = SettlementRoundOffPolicy.resolveDeletePolicy(cashTx, db.transactionsList, "OverUser")
            assertEquals(SettlementDeleteMode.PAIR_ATOMIC_ONLY, cashPolicy.mode)
            assertTrue(cashPolicy.isOverpaymentPair)

            val roundOffPolicy = SettlementRoundOffPolicy.resolveDeletePolicy(roundOffTx, db.transactionsList, "OverUser")
            assertEquals(SettlementDeleteMode.PAIR_ATOMIC_ONLY, roundOffPolicy.mode)

            var cashSingleRejected = false
            try {
                repo.deleteTransaction(cashTx.id, deleteLinkedSettlementGroup = false)
            } catch (_: IllegalStateException) {
                cashSingleRejected = true
            }
            assertTrue("Single delete of overpayment cash tx must be rejected", cashSingleRejected)

            var roundOffSingleRejected = false
            try {
                repo.deleteTransaction(roundOffTx.id, deleteLinkedSettlementGroup = false)
            } catch (_: IllegalStateException) {
                roundOffSingleRejected = true
            }
            assertTrue("Single delete of overpayment round-off tx must be rejected", roundOffSingleRejected)

            // Atomic delete removes both, reverts bank to ₹2,000, and restores pending balance to ₹1,000
            repo.deleteTransaction(roundOffTx.id, deleteLinkedSettlementGroup = true)
            assertTrue(db.transactionsList.isEmpty())
            assertEquals(200_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertEquals(100_000L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
            assertHealthyAudit(db, today)
        }

        // 5C. Mixed-Direction Undo for BOTH settlePersonWithRoundOff AND settlePersonNet
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "Bank", balancePaise = 200_000L))
            repo.createPerson("MixedPerson")
            val owedToMeId = db.owed().insert(
                OwedEntity(
                    personName = "MixedPerson",
                    amountPaise = 120_000L,
                    direction = OwedDirection.OWED_TO_ME,
                    originalAmountPaise = 120_000L,
                )
            )
            val iOweId = db.owed().insert(
                OwedEntity(
                    personName = "MixedPerson",
                    amountPaise = 20_000L,
                    direction = OwedDirection.I_OWE,
                    originalAmountPaise = 20_000L,
                )
            )

            // Net = +₹1,000; settle with ₹995 + ₹5 round-off
            val res = repo.settlePersonWithRoundOff("mixedperson", 99_500L, bankId, today.toEpochDay())
            assertEquals(0L, db.owed().getById(owedToMeId)!!.amountPaise)
            assertEquals(0L, db.owed().getById(iOweId)!!.amountPaise)
            assertEquals(299_500L, db.accounts().getById(bankId)!!.balancePaise)
            assertHealthyAudit(db, today)

            // Atomic group delete must restore BOTH minority I_OWE (₹200) and majority OWED_TO_ME (₹1,200)!
            repo.deleteTransaction(res.cashTransactionId!!, deleteLinkedSettlementGroup = true)
            assertEquals(120_000L, db.owed().getById(owedToMeId)!!.amountPaise)
            assertEquals(0L, db.owed().getById(owedToMeId)!!.repaidAmountPaise)
            assertEquals(20_000L, db.owed().getById(iOweId)!!.amountPaise)
            assertEquals(0L, db.owed().getById(iOweId)!!.repaidAmountPaise)
            assertEquals(200_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertHealthyAudit(db, today)

            // Now test standard exact settlePersonNet + deleteTransaction undo with mixed directions
            val netTxId = repo.settlePersonNet("mixedperson", 100_000L, bankId, today.toEpochDay())
            assertEquals(0L, db.owed().getById(owedToMeId)!!.amountPaise)
            assertEquals(0L, db.owed().getById(iOweId)!!.amountPaise)
            repo.deleteTransaction(netTxId, deleteLinkedSettlementGroup = false)
            assertEquals(120_000L, db.owed().getById(owedToMeId)!!.amountPaise)
            assertEquals(20_000L, db.owed().getById(iOweId)!!.amountPaise)
            assertEquals(200_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertHealthyAudit(db, today)
        }
    }

    // -------------------------------------------------------------------------
    // 6. Adjustment 5: Edit Restrictions on isSettlementRoundoff Transactions
    // -------------------------------------------------------------------------
    @Test
    fun editRestrictions_roundOffAllowsOnlyDescriptionAndDateAndLocksAccountingFields() = runBlocking {
        val db = RoundOffTestDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()
        val today = LocalDate.of(2026, 12, 4)
        val bankId = db.accounts().insert(AccountEntity(name = "Bank", balancePaise = 100_000L))
        val foodCatId = db.categoriesList.first { !it.isIncomeCategory && !it.isSystemCategory }.id
        repo.createPerson("EditUser")
        repo.addOwed(
            OwedEntity(
                personName = "EditUser",
                amountPaise = 800L,
                direction = OwedDirection.OWED_TO_ME,
                originalAmountPaise = 800L,
            )
        )

        val res = repo.settlePersonWithRoundOff("edituser", 0L, null, today.toEpochDay())
        val original = db.transactions().getById(res.roundOffTransactionId!!)!!

        // Attempt to tamper with amount, type, category, account, exclusion, and wallet flag
        val tampered = original.copy(
            description = "  Settled coffee change with EditUser  ",
            dateEpochDay = today.minusDays(1).toEpochDay(),
            amountPaise = 99_999L,
            type = TransactionType.INCOME,
            categoryId = foodCatId,
            accountId = bankId,
            isExcludedFromCalculations = true,
            affectsWalletBalance = true,
        )
        val policyRestricted = SettlementRoundOffPolicy.applyRoundOffEditRestrictions(
            previous = original,
            editedDescription = tampered.description,
            editedDateEpochDay = tampered.dateEpochDay,
        )
        assertEquals("Settled coffee change with EditUser", policyRestricted.description)
        assertEquals(today.minusDays(1).toEpochDay(), policyRestricted.dateEpochDay)
        assertEquals(original.amountPaise, policyRestricted.amountPaise)
        assertEquals(original.type, policyRestricted.type)
        assertEquals(original.categoryId, policyRestricted.categoryId)
        assertEquals(original.accountId, policyRestricted.accountId)
        assertEquals(original.isExcludedFromCalculations, policyRestricted.isExcludedFromCalculations)

        repo.updateTransaction(tampered)
        val saved = db.transactions().getById(original.id)!!
        assertEquals("Settled coffee change with EditUser", saved.description)
        assertEquals(today.minusDays(1).toEpochDay(), saved.dateEpochDay)
        assertEquals(800L, saved.amountPaise)
        assertEquals(TransactionType.EXPENSE, saved.type)
        assertEquals(original.categoryId, saved.categoryId)
        assertEquals(0L, saved.accountId)
        assertFalse(saved.isExcludedFromCalculations)
        assertFalse(saved.affectsWalletBalance)
        assertTrue(saved.isSettlementRoundoff)
        assertEquals(100_000L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
        assertHealthyAudit(db, today)
    }

    // -------------------------------------------------------------------------
    // 7. System Categories, Analytics Toggle, Migration 21->22 & Backup Round-trip
    // -------------------------------------------------------------------------
    @Test
    fun systemCategoriesNonDeletable_analyticsToggle_migration21To22AndBackupRoundTrip() = runBlocking {
        val db = RoundOffTestDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()

        // Both Expense & Income "Net Settlement Round-off" seeded as non-deletable non-fallback system categories
        val roundOffCats = db.categoriesList.filter { it.name == SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME }
        assertEquals(2, roundOffCats.size)
        assertTrue(roundOffCats.all { it.isSystemCategory && !it.isSystemFallback })
        assertTrue(roundOffCats.any { !it.isIncomeCategory })
        assertTrue(roundOffCats.any { it.isIncomeCategory })
        roundOffCats.forEach { cat ->
            assertFalse("System round-off category must be non-deletable", repo.deleteCategory(cat))
        }

        val today = LocalDate.of(2026, 12, 4)
        val bankId = db.accounts().insert(AccountEntity(name = "Bank", balancePaise = 100_000L))
        repo.createPerson("Sam")
        repo.addOwed(
            OwedEntity(
                personName = "Sam",
                amountPaise = 100_000L,
                direction = OwedDirection.OWED_TO_ME,
                originalAmountPaise = 100_000L,
            )
        )
        repo.settlePersonWithRoundOff("sam", 99_500L, bankId, today.toEpochDay())

        // Analytics includes ₹5 Expense round-off by default, excludes when includeRoundOffs = false; cash tx excluded in both
        val analyticsIncl = SpendingChartsCalculator.computeAnalytics(
            transactions = db.transactionsList,
            categories = db.categoriesList,
            period = SpendingChartPeriod.MONTH,
            offset = 0,
            today = today,
            includeRoundOffs = true,
        )
        assertEquals(500L, analyticsIncl.totalExpensePaise)
        assertEquals(0L, analyticsIncl.totalIncomePaise)

        val analyticsExcl = SpendingChartsCalculator.computeAnalytics(
            transactions = db.transactionsList,
            categories = db.categoriesList,
            period = SpendingChartPeriod.MONTH,
            offset = 0,
            today = today,
            includeRoundOffs = false,
        )
        assertEquals(0L, analyticsExcl.totalExpensePaise)
        assertEquals(0L, analyticsExcl.totalIncomePaise)

        val searchFiltered = TransactionDateFilter.filterTransactions(
            transactions = db.transactionsList,
            categoryFilter = null,
            dateFilter = TransactionDateFilter(DateFilterType.ALL_DATES),
            query = "round-off",
            today = today,
        )
        assertTrue(searchFiltered.any { it.isSettlementRoundoff })

        val chartExcl = TransactionDateFilter.filterForChart(
            transactions = db.transactionsList,
            categoryFilter = null,
            dateFilter = TransactionDateFilter(DateFilterType.ALL_DATES),
            today = today,
            includeRoundOffs = false,
        )
        assertTrue(chartExcl.none { it.isSettlementRoundoff })

        // Verify SpendTrackDatabase v22 & MIGRATION_21_22 SQL statements
        val dbSource = listOf(
            File("src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt"),
            File("app/src/main/java/com/spendtrack/app/data/local/SpendTrackDatabase.kt"),
        ).first { it.exists() }.readText()
        val declaredVersion = Regex("""version\s*=\s*(\d+)""").find(dbSource)?.groupValues?.get(1)?.toIntOrNull()
        assertTrue(declaredVersion != null && declaredVersion >= 22)
        assertEquals(21, DatabaseProvider.MIGRATION_21_22.startVersion)
        assertEquals(22, DatabaseProvider.MIGRATION_21_22.endVersion)
        val executedSql = mutableListOf<String>()
        val fakeSqlite = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase
        DatabaseProvider.MIGRATION_21_22.migrate(fakeSqlite)
        assertTrue(executedSql.any { it.contains("ADD COLUMN `settlementGroupId`") })
        assertTrue(executedSql.any { it.contains("ADD COLUMN `isSettlementRoundoff`") })
        assertTrue(executedSql.any { it.contains("ADD COLUMN `affectsWalletBalance`") })
        assertTrue(executedSql.any { it.contains("ADD COLUMN `originalPendingPaise`") })
        assertTrue(executedSql.any { it.contains("ADD COLUMN `actualSettledPaise`") })
        assertTrue(executedSql.any { it.contains("ADD COLUMN `isSystemCategory`") })
        assertTrue(executedSql.any { it.contains("index_transactions_settlementGroupId") })

        // Backup export & restore preserves round-off flags & system categories
        val backupJson = BackupRepository(db).export()
        val destDb = RoundOffTestDatabase()
        BackupRepository(destDb).restore(backupJson)
        val restoredRoundOff = destDb.transactionsList.single { it.isSettlementRoundoff }
        assertFalse(restoredRoundOff.affectsWalletBalance)
        assertNotNull(restoredRoundOff.settlementGroupId)
        assertEquals(100_000L, restoredRoundOff.originalPendingPaise)
        assertEquals(99_500L, restoredRoundOff.actualSettledPaise)
        val restoredSysCats = destDb.categoriesList.filter { it.name == SettlementLedgerManager.SETTLEMENT_ROUNDOFF_CATEGORY_NAME }
        assertEquals(2, restoredSysCats.size)
        assertTrue(restoredSysCats.all { it.isSystemCategory })
    }

    // -------------------------------------------------------------------------
    // 8. Regression: Single-Entry settleOwed Allocation, KeepInBalance & Delete Undo
    // -------------------------------------------------------------------------
    @Test
    fun singleEntrySettleOwed_createsAllocationAndKeepsBalance_andDeleteRestoresOwedAndBalance() = runBlocking {
        val mutatedTables = mutableListOf<String>()
        SyncCoordinatorProvider.set(object : SyncCoordinator {
            override fun onLocalMutation(table: String) { mutatedTables += table }
            override fun requestImmediateSync() = Unit
            override fun isEnabled(): Boolean = true
        })

        val today = LocalDate.of(2026, 12, 7)

        // 8A. Standalone manual IOU (sourceTransactionId == null)
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 200_000L))
            repo.createPerson("Asha")
            val manualOwedId = repo.addOwed(
                OwedEntity(
                    personName = "Asha",
                    amountPaise = 35_000L,
                    direction = OwedDirection.OWED_TO_ME,
                    note = "Flight ticket",
                    sourceTransactionId = null,
                    originalAmountPaise = 35_000L,
                )
            )
            mutatedTables.clear()

            val settlementTxId = repo.settleOwed(manualOwedId, 35_000L, bankId, today.toEpochDay())
            val settlementTx = db.transactions().getById(settlementTxId)!!
            assertTrue(settlementTx.keepInAccountBalance)
            assertTrue(settlementTx.isExcludedFromCalculations)
            assertEquals(235_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertTrue(SyncTables.SETTLEMENT_ALLOCATIONS in mutatedTables)

            val allocs = db.settlementAllocations().getByTransactionId(settlementTxId)
            assertEquals(1, allocs.size)
            assertEquals(manualOwedId, allocs.single().owedId)
            assertEquals(35_000L, allocs.single().appliedPaise)
            assertTrue(allocs.single().affectedAccountBalance)
            assertEquals(0L, db.owed().getById(manualOwedId)!!.amountPaise)
            assertHealthyAudit(db, today)

            // Deleting must restore BOTH manual OwedEntity and AccountEntity.balancePaise
            repo.deleteTransaction(settlementTxId)
            assertNull(db.transactions().getById(settlementTxId))
            assertTrue(db.settlementAllocations().getByTransactionId(settlementTxId).isEmpty())
            val restoredOwed = db.owed().getById(manualOwedId)!!
            assertEquals(35_000L, restoredOwed.amountPaise)
            assertEquals(0L, restoredOwed.repaidAmountPaise)
            assertEquals(200_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertHealthyAudit(db, today)
        }

        // 8B. Shared-expense IOU (sourceTransactionId != null)
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 300_000L))
            val foodCatId = db.categoriesList.first { !it.isIncomeCategory && !it.isSystemCategory }.id
            repo.createPerson("Vikram")
            val sourceTxId = repo.addTransaction(
                TransactionEntity(
                    dateEpochDay = today.minusDays(1).toEpochDay(),
                    description = "Group Dinner",
                    amountPaise = 40_000L,
                    categoryId = foodCatId,
                    accountId = bankId,
                    type = TransactionType.EXPENSE,
                    isShared = true,
                    mySharePaise = 20_000L,
                    sharedWith = "Vikram",
                )
            )
            val sharedOwed = db.owed().getBySourceTransactionId(sourceTxId).single()
            assertEquals(20_000L, sharedOwed.amountPaise)
            assertEquals(260_000L, db.accounts().getById(bankId)!!.balancePaise)

            val settleTxId = repo.settleOwed(sharedOwed.id, 12_000L, bankId, today.toEpochDay())
            assertTrue(db.transactions().getById(settleTxId)!!.keepInAccountBalance)
            assertEquals(272_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertEquals(8_000L, db.owed().getById(sharedOwed.id)!!.amountPaise)
            assertEquals(12_000L, db.owed().getById(sharedOwed.id)!!.repaidAmountPaise)
            assertHealthyAudit(db, today)

            repo.deleteTransaction(settleTxId)
            val restored = db.owed().getById(sharedOwed.id)!!
            assertEquals(20_000L, restored.amountPaise)
            assertEquals(0L, restored.repaidAmountPaise)
            assertEquals(260_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertHealthyAudit(db, today)
        }
    }

    // -------------------------------------------------------------------------
    // 9. Regression: Carry-Over isSettlement Linked & Synced with Open Majority IOUs
    // -------------------------------------------------------------------------
    @Test
    fun netSettlementAndRoundOff_linkCarryOverSettlementRowsWithOpenMajorityIous_notifySyncAndDeleteRemovesCarryOver() = runBlocking {
        val mutatedTables = mutableListOf<String>()
        SyncCoordinatorProvider.set(object : SyncCoordinator {
            override fun onLocalMutation(table: String) { mutatedTables += table }
            override fun requestImmediateSync() = Unit
            override fun isEnabled(): Boolean = true
        })

        val today = LocalDate.of(2026, 12, 7)

        // 9A. settlePersonNet with open majority IOU + unlinked settlement row -> linkedTransactionId + OWED sync + clean undo
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 100_000L))
            repo.createPerson("Riya")
            val openIouId = repo.addOwed(
                OwedEntity(
                    personName = "Riya",
                    amountPaise = 10_000L,
                    originalAmountPaise = 10_000L,
                    direction = OwedDirection.OWED_TO_ME,
                )
            )
            // Unlinked legacy I_OWE settlement row makes consolidated netSigned = +15,000
            db.owed().insert(
                OwedEntity(
                    personName = "Riya",
                    amountPaise = 5_000L,
                    originalAmountPaise = 5_000L,
                    direction = OwedDirection.I_OWE,
                    isSettlement = true,
                )
            )
            mutatedTables.clear()

            val netTxId = repo.settlePersonNet("riya", 15_000L, bankId, today.toEpochDay())
            assertTrue(SyncTables.OWED in mutatedTables)
            assertTrue(SyncTables.SETTLEMENT_ALLOCATIONS in mutatedTables)
            assertEquals(0L, db.owed().getById(openIouId)!!.amountPaise)
            val carryOver = db.owed().getByLinkedTransactionId(netTxId)!!
            assertTrue(carryOver.isSettlement)
            assertEquals(0L, carryOver.amountPaise)
            assertEquals(5_000L, carryOver.originalAmountPaise)
            assertEquals(5_000L, carryOver.repaidAmountPaise)
            assertEquals(115_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertHealthyAudit(db, today)

            repo.deleteTransaction(netTxId)
            assertNull(db.owed().getByLinkedTransactionId(netTxId))
            assertTrue(db.owed().observeAll().first().none { it.linkedTransactionId == netTxId })
            val restoredIou = db.owed().getById(openIouId)!!
            assertEquals(10_000L, restoredIou.amountPaise)
            assertEquals(0L, restoredIou.repaidAmountPaise)
            assertEquals(100_000L, db.accounts().getById(bankId)!!.balancePaise)
        }

        // 9B. settlePersonWithRoundOff with open majority IOU + unlinked settlement row -> links BOTH cash & round-off carry-over
        run {
            val db = RoundOffTestDatabase()
            val repo = FinanceRepository(db)
            repo.ensureStarterData()
            val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 100_000L))
            repo.createPerson("Riya")
            val openIouId = repo.addOwed(
                OwedEntity(
                    personName = "Riya",
                    amountPaise = 10_000L,
                    originalAmountPaise = 10_000L,
                    direction = OwedDirection.OWED_TO_ME,
                )
            )
            db.owed().insert(
                OwedEntity(
                    personName = "Riya",
                    amountPaise = 5_000L,
                    originalAmountPaise = 5_000L,
                    direction = OwedDirection.I_OWE,
                    isSettlement = true,
                )
            )
            mutatedTables.clear()

            val res = repo.settlePersonWithRoundOff("riya", 14_000L, bankId, today.toEpochDay())
            assertTrue(SyncTables.OWED in mutatedTables)
            assertEquals(0L, db.owed().getById(openIouId)!!.amountPaise)

            val cashTxId = res.cashTransactionId!!
            val roundOffTxId = res.roundOffTransactionId!!
            val cashCarryOver = db.owed().getByLinkedTransactionId(cashTxId)!!
            assertEquals(4_000L, cashCarryOver.originalAmountPaise)
            assertEquals(4_000L, cashCarryOver.repaidAmountPaise)
            assertTrue(cashCarryOver.isSettlement)

            val roundOffCarryOver = db.owed().getByLinkedTransactionId(roundOffTxId)!!
            assertEquals(1_000L, roundOffCarryOver.originalAmountPaise)
            assertEquals(1_000L, roundOffCarryOver.repaidAmountPaise)
            assertTrue(roundOffCarryOver.isSettlement)
            assertEquals(114_000L, db.accounts().getById(bankId)!!.balancePaise)
            assertHealthyAudit(db, today)

            repo.deleteTransaction(cashTxId, deleteLinkedSettlementGroup = true)
            assertNull(db.owed().getByLinkedTransactionId(cashTxId))
            assertNull(db.owed().getByLinkedTransactionId(roundOffTxId))
            val restoredIou = db.owed().getById(openIouId)!!
            assertEquals(10_000L, restoredIou.amountPaise)
            assertEquals(0L, restoredIou.repaidAmountPaise)
            assertEquals(100_000L, db.accounts().getById(bankId)!!.balancePaise)
        }
    }

    // -------------------------------------------------------------------------
    // 10. Regression: Grouped Round-Off Settlement Edit Guardrails
    // -------------------------------------------------------------------------
    @Test
    fun groupedRoundOffCashTransaction_rejectsAmountTypeAccountEdits_allowsMetadataAndDateEdits() = runBlocking {
        val db = RoundOffTestDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()
        val today = LocalDate.of(2026, 12, 7)
        val bankId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 200_000L))
        val otherBankId = db.accounts().insert(AccountEntity(name = "SBI", balancePaise = 50_000L))
        val incomeCatId = db.categoriesList.first { it.isIncomeCategory && !it.isSystemCategory }.id
        repo.createPerson("Arjun")
        val owedId = repo.addOwed(
            OwedEntity(
                personName = "Arjun",
                amountPaise = 100_000L,
                originalAmountPaise = 100_000L,
                direction = OwedDirection.OWED_TO_ME,
            )
        )

        // Overpayment settlement pair (₹1,050 cash + ₹50 round-off for ₹1,000 pending)
        val res = repo.settlePersonWithRoundOff("arjun", 105_000L, bankId, today.toEpochDay())
        val cashTx = db.transactions().getById(res.cashTransactionId!!)!!
        assertEquals(305_000L, db.accounts().getById(bankId)!!.balancePaise)

        // Mutating amountPaise, type, accountId, or destinationAccountId must be rejected
        for (illegal in listOf(
            cashTx.copy(amountPaise = 100_000L),
            cashTx.copy(type = TransactionType.EXPENSE),
            cashTx.copy(accountId = otherBankId),
            cashTx.copy(destinationAccountId = otherBankId),
        )) {
            val failure = runCatching { repo.updateTransaction(illegal) }.exceptionOrNull()
            assertTrue("Expected IllegalStateException for $illegal", failure is IllegalStateException)
            assertTrue(failure!!.message!!.contains("Delete and re-create grouped settlement entries"))
        }

        // Editing description, dateEpochDay, and categoryId succeeds without creating spurious excess OwedEntity
        val newEpoch = today.minusDays(2).toEpochDay()
        repo.updateTransaction(
            cashTx.copy(
                description = "UPI settlement from Arjun",
                dateEpochDay = newEpoch,
                categoryId = incomeCatId,
            )
        )
        val updatedCash = db.transactions().getById(cashTx.id)!!
        assertEquals("UPI settlement from Arjun", updatedCash.description)
        assertEquals(newEpoch, updatedCash.dateEpochDay)
        assertEquals(incomeCatId, updatedCash.categoryId)
        assertEquals(105_000L, updatedCash.amountPaise)
        assertEquals(bankId, updatedCash.accountId)
        assertEquals(305_000L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(0L, db.owed().getById(owedId)!!.amountPaise)
        assertTrue(db.owedList.none { it.deletedAt == null && it.isSettlement })
        assertEquals(newEpoch, db.settlementAllocations().getByTransactionId(cashTx.id).single().dateEpochDay)
        assertEquals(0L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single().netAmountPaise)
        assertHealthyAudit(db, today)
    }

    private fun assertHealthyAudit(db: RoundOffTestDatabase, today: LocalDate) {
        val report = DataHealthAuditor.analyze(
            accounts = db.accountsList.filter { it.deletedAt == null },
            categories = db.categoriesList.filter { it.deletedAt == null },
            transactions = db.transactionsList.filter { it.deletedAt == null },
            owed = db.owedList.filter { it.deletedAt == null },
            settlementAllocations = db.settlementAllocationsList.filter { it.deletedAt == null },
            cardPayments = emptyList(),
            recurringTransactions = emptyList(),
            recurringOccurrences = emptyList(),
            today = today,
            fixedDeposits = emptyList(),
        )
        assertTrue(
            "Expected clean DataHealthReport, got: " +
                "flaggedBalanceAudits=${report.flaggedBalanceAudits}, " +
                "interestIssues=${report.interestIssues}, " +
                "categoryMismatches=${report.categoryMismatches}, " +
                "orphanedRecurringOccurrences=${report.orphanedRecurringOccurrences}, " +
                "unpairedCardPayments=${report.unpairedCardPayments}, " +
                "malformedOwedRows=${report.malformedOwedRows}",
            report.isHealthy,
        )
    }

    // -------------------------------------------------------------------------
    // Self-Contained In-Memory SpendTrackDatabase
    // -------------------------------------------------------------------------
    private class RoundOffTestDatabase : SpendTrackDatabase() {
        val accountsList = mutableListOf<AccountEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val owedList = mutableListOf<OwedEntity>()
        val peopleList = mutableListOf<PersonEntity>()
        val settlementAllocationsList = mutableListOf<SettlementAllocationEntity>()

        private val dummyDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "inTransaction" -> true
                "isOpen" -> true
                "isWriteAheadLoggingEnabled" -> false
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as SupportSQLiteDatabase

        private val dummyHelper = Proxy.newProxyInstance(
            SupportSQLiteOpenHelper::class.java.classLoader,
            arrayOf(SupportSQLiteOpenHelper::class.java),
        ) { _, method, _ ->
            if (method.name == "getWritableDatabase" || method.name == "getReadableDatabase") dummyDb
            else null
        } as SupportSQLiteOpenHelper

        override val openHelper: SupportSQLiteOpenHelper = dummyHelper

        init {
            val directExecutor = Executor { it.run() }
            RoomDatabase::class.java.declaredFields.forEach { f ->
                f.isAccessible = true
                when (f.name) {
                    "mAllowMainThreadQueries", "allowMainThreadQueries" -> runCatching { f.set(this, true) }
                    "mOpenHelper", "openHelper" -> runCatching { f.set(this, dummyHelper) }
                    "internalTransactionExecutor", "mTransactionExecutor", "transactionExecutor" -> runCatching { f.set(this, directExecutor) }
                    "internalQueryExecutor", "mQueryExecutor", "queryExecutor" -> runCatching { f.set(this, directExecutor) }
                }
            }
        }

        private val _accountsDao = object : AccountDao {
            override fun observeAll(): Flow<List<AccountEntity>> = flowOf(accountsList.filter { it.deletedAt == null })
            override suspend fun insert(entity: AccountEntity): Long {
                val id = if (entity.id == 0L) (accountsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                accountsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<AccountEntity>) { entities.forEach { insert(it) } }
            override suspend fun getById(id: Long): AccountEntity? = accountsList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun update(entity: AccountEntity) {
                val idx = accountsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) accountsList[idx] = entity
            }
            override suspend fun delete(entity: AccountEntity) { accountsList.removeAll { it.id == entity.id } }
            override suspend fun clear() { accountsList.clear() }
            override suspend fun transactionCount(accountId: Long): Int =
                transactionsList.count { it.deletedAt == null && (it.accountId == accountId || it.destinationAccountId == accountId) }
            override suspend fun recurringCount(accountId: Long): Int = 0
        }

        private val _categoriesDao = object : CategoryDao {
            override fun observeAll(): Flow<List<CategoryEntity>> = flowOf(categoriesList.filter { it.deletedAt == null })
            override suspend fun count(): Int = categoriesList.count { it.deletedAt == null }
            override suspend fun insert(entity: CategoryEntity): Long {
                val id = if (entity.id == 0L) (categoriesList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                categoriesList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<CategoryEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: CategoryEntity) {
                val idx = categoriesList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) categoriesList[idx] = entity
            }
            override suspend fun delete(entity: CategoryEntity) { categoriesList.removeAll { it.id == entity.id } }
            override suspend fun clear() { categoriesList.clear() }
            override suspend fun transactionCount(categoryId: Long): Int = transactionsList.count { it.deletedAt == null && it.categoryId == categoryId }
            override suspend fun budgetCount(categoryId: Long): Int = 0
            override suspend fun recurringCount(categoryId: Long): Int = 0
            override suspend fun getById(id: Long): CategoryEntity? = categoriesList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getByName(name: String): CategoryEntity? =
                categoriesList.firstOrNull { it.deletedAt == null && it.name.equals(name, ignoreCase = true) }
            override suspend fun findByNameAndType(name: String, isIncomeCategory: Boolean): CategoryEntity? =
                categoriesList.firstOrNull {
                    it.deletedAt == null && it.name.trim().equals(name.trim(), ignoreCase = true) && it.isIncomeCategory == isIncomeCategory
                }
        }

        private val _transactionsDao = object : TransactionDao {
            override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(transactionsList.filter { it.deletedAt == null })
            override suspend fun insert(entity: TransactionEntity): Long {
                val id = if (entity.id == 0L) (transactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                transactionsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<TransactionEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: TransactionEntity) {
                val idx = transactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) transactionsList[idx] = entity
            }
            override suspend fun delete(entity: TransactionEntity) { transactionsList.removeAll { it.id == entity.id } }
            override suspend fun clear() { transactionsList.clear() }
            override suspend fun getById(id: Long): TransactionEntity? = transactionsList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.originalExpenseId == originalExpenseId }
            override fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> =
                flowOf(transactionsList.filter { it.deletedAt == null && it.dateEpochDay in startEpochDay..endEpochDay })
            override suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.dateEpochDay in startEpochDay..endEpochDay }
            override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> = flowOf(transactionsList.filter { it.deletedAt == null }.take(limit))
            override suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.settlementGroupId == groupId }
            override suspend fun getSharedTransactions(): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && (it.isShared || it.splitDetails.isNotBlank() || it.sharedWith.isNotBlank()) }
            override suspend fun getEpochDaysByIds(ids: List<Long>): List<TransactionEpochDay> =
                transactionsList.filter { it.deletedAt == null && it.id in ids }.map { TransactionEpochDay(it.id, it.dateEpochDay) }
            override suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean) {
                transactionsList.replaceAll { tx ->
                    if (tx.categoryId == categoryId) tx.copy(recordAsIncome = recordAsIncome) else tx
                }
            }
        }

        private val _owedDao = object : OwedDao {
            override fun observeAll(): Flow<List<OwedEntity>> = flowOf(owedList.filter { it.deletedAt == null })
            override suspend fun insert(entity: OwedEntity): Long {
                val id = if (entity.id == 0L) (owedList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                owedList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<OwedEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: OwedEntity) {
                val idx = owedList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) owedList[idx] = entity
            }
            override suspend fun delete(entity: OwedEntity) { owedList.removeAll { it.id == entity.id } }
            override suspend fun clear() { owedList.clear() }
            override suspend fun deleteForTransaction(transactionId: Long) {
                owedList.removeAll { it.sourceTransactionId == transactionId }
            }
            override suspend fun getById(id: Long): OwedEntity? = owedList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getBySourceTransactionId(transactionId: Long): List<OwedEntity> =
                owedList.filter { it.deletedAt == null && it.sourceTransactionId == transactionId }
            override suspend fun getByPerson(personName: String): List<OwedEntity> =
                owedList.filter { it.deletedAt == null && it.personName.equals(personName, ignoreCase = true) }
            override suspend fun getAll(): List<OwedEntity> = owedList.filter { it.deletedAt == null }
            override suspend fun getByCompactPersonName(compactName: String): List<OwedEntity> =
                owedList.filter { it.deletedAt == null && it.personName.replace(" ", "").lowercase() == compactName }
            override suspend fun getByLinkedTransactionId(transactionId: Long): OwedEntity? =
                owedList.firstOrNull { it.deletedAt == null && it.linkedTransactionId == transactionId }
            override suspend fun deleteByLinkedTransactionId(transactionId: Long) {
                owedList.removeAll { it.linkedTransactionId == transactionId }
            }
            override suspend fun getAllLinkedTransactionIds(): List<Long> =
                owedList.filter { it.deletedAt == null }.mapNotNull { it.linkedTransactionId }
        }

        private val _peopleDao = object : PersonDao {
            override fun observeAll(): Flow<List<PersonEntity>> = flowOf(peopleList.filter { it.deletedAt == null })
            override fun observeActive(): Flow<List<PersonEntity>> = flowOf(peopleList.filter { it.deletedAt == null && it.isActive })
            override suspend fun getByNormalizedName(normalizedName: String): PersonEntity? =
                peopleList.firstOrNull { it.deletedAt == null && it.normalizedName == normalizedName }
            override suspend fun getById(id: Long): PersonEntity? = peopleList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun insert(person: PersonEntity): Long {
                val id = if (person.id == 0L) (peopleList.maxOfOrNull { it.id } ?: 0L) + 1L else person.id
                peopleList.add(person.copy(id = id))
                return id
            }
            override suspend fun update(person: PersonEntity) {
                val idx = peopleList.indexOfFirst { it.id == person.id }
                if (idx >= 0) peopleList[idx] = person
            }
            override suspend fun delete(person: PersonEntity) { peopleList.removeAll { it.id == person.id } }
            override suspend fun clear() { peopleList.clear() }
        }

        private val _settlementAllocationsDao = object : SettlementAllocationDao {
            override fun observeAll(): Flow<List<SettlementAllocationEntity>> = flowOf(settlementAllocationsList.filter { it.deletedAt == null })
            override suspend fun getAll(): List<SettlementAllocationEntity> = settlementAllocationsList.filter { it.deletedAt == null }
            override suspend fun getByTransactionId(transactionId: Long): List<SettlementAllocationEntity> =
                settlementAllocationsList.filter { it.deletedAt == null && it.settlementTransactionId == transactionId }
            override suspend fun getByOwedId(owedId: Long): List<SettlementAllocationEntity> =
                settlementAllocationsList.filter { it.deletedAt == null && it.owedId == owedId }
            override suspend fun getAllLinkedTransactionIds(): List<Long> =
                settlementAllocationsList.filter { it.deletedAt == null }.map { it.settlementTransactionId }.distinct()
            override suspend fun insert(entity: SettlementAllocationEntity): Long {
                val id = if (entity.id == 0L) (settlementAllocationsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                settlementAllocationsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<SettlementAllocationEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: SettlementAllocationEntity) {
                val idx = settlementAllocationsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) settlementAllocationsList[idx] = entity
            }
            override suspend fun delete(entity: SettlementAllocationEntity) {
                settlementAllocationsList.removeAll { it.id == entity.id }
            }
            override suspend fun deleteByTransactionId(transactionId: Long) {
                settlementAllocationsList.removeAll { it.settlementTransactionId == transactionId }
            }
            override suspend fun deleteByOwedId(owedId: Long) {
                settlementAllocationsList.removeAll { it.owedId == owedId }
            }
            override suspend fun clear() { settlementAllocationsList.clear() }
        }

        private val _syncQueriesDao = Proxy.newProxyInstance(
            SyncQueryDao::class.java.classLoader,
            arrayOf(SyncQueryDao::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getOwedByLinkedTransactionIncludingDeleted" -> {
                    val txId = args?.get(0) as Long
                    owedList.filter { it.linkedTransactionId == txId }
                        .sortedWith(compareByDescending<OwedEntity> { it.deletedAt == null }.thenByDescending { it.updatedAt })
                        .firstOrNull()
                }
                "getSettlementAllocationByTxAndOwed" -> {
                    val txId = args?.get(0) as Long
                    val owedId = args[1] as Long
                    settlementAllocationsList.filter { it.settlementTransactionId == txId && it.owedId == owedId }
                        .sortedWith(compareByDescending<SettlementAllocationEntity> { it.deletedAt == null }.thenByDescending { it.updatedAt })
                        .firstOrNull()
                }
                else -> null
            }
        } as SyncQueryDao

        @Suppress("UNCHECKED_CAST")
        private inline fun <reified DAO : Any> emptyDao(): DAO =
            Proxy.newProxyInstance(DAO::class.java.classLoader, arrayOf(DAO::class.java)) { _, method, _ ->
                when (method.name) {
                    "observeAll", "observeRecent", "observePendingCount", "observeByStatus" ->
                        if (method.name == "observePendingCount") flowOf(0) else flowOf(emptyList<Any>())
                    "getAll", "getRecent", "forMonth", "getDueActiveDeposits", "getDueSchedules",
                    "forSchedule", "getByOwedId", "getAllLinkedTransactionIds" -> emptyList<Any>()
                    "getByTransactionId" -> if (DAO::class.java == CardPaymentDao::class.java) null else emptyList<Any>()
                    "count", "transactionCount", "budgetCount", "recurringCount", "activeCountForAccount", "activeCount" -> 0
                    "hasOccurrence" -> false
                    else -> null
                }
            } as DAO

        override fun accounts(): AccountDao = _accountsDao
        override fun categories(): CategoryDao = _categoriesDao
        override fun transactions(): TransactionDao = _transactionsDao
        override fun budgets(): BudgetDao = emptyDao()
        override fun loans(): LoanDao = emptyDao()
        override fun owed(): OwedDao = _owedDao
        override fun settlementAllocations(): SettlementAllocationDao = _settlementAllocationsDao
        override fun cardPayments(): CardPaymentDao = emptyDao()
        override fun fixedDeposits(): FixedDepositDao = emptyDao()
        override fun recurringTransactions(): RecurringTransactionDao = emptyDao()
        override fun recurringOccurrences(): RecurringOccurrenceDao = emptyDao()
        override fun importHistory(): ImportHistoryDao = emptyDao()
        override fun people(): PersonDao = _peopleDao
        override fun pendingTransactions(): PendingTransactionDao = emptyDao()
        override fun merchantRules(): MerchantRuleDao = emptyDao()
        override fun mutedSenderRules(): MutedSenderRuleDao = emptyDao()
        override fun listenerEventLogs(): ListenerEventLogDao = emptyDao()
        override fun syncMetadata(): com.spendtrack.app.sync.SyncMetadataDao = emptyDao()
        override fun syncQueries(): com.spendtrack.app.sync.SyncQueryDao = _syncQueriesDao

        override fun inTransaction(): Boolean = true
        override val isOpen: Boolean = true
        @Deprecated("Deprecated in RoomDatabase")
        override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = dummyHelper
        override fun createInvalidationTracker(): InvalidationTracker =
            InvalidationTracker(this, emptyMap(), emptyMap(), "accounts", "transactions", "owed", "people")
        @Deprecated("Deprecated in RoomDatabase")
        override fun clearAllTables() {}
    }
}
