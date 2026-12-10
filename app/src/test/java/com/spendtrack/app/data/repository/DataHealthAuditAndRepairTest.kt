package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.*
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class DataHealthAuditAndRepairTest {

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
    fun auditDataHealth_detectsAll7ChecksIncludingOrphanedCategoryReferences() = runTest {
        val today = LocalDate.of(2026, 12, 8)
        val foodExpenseCat = categoriesByKey.getValue("default_expense_food_dining")
        val returnExpenseCat = categoriesByKey.getValue("default_expense_other")
        val interestIncomeCat = categoriesByKey.getValue("default_income_interest")

        // Account with negative implied opening (stored 5000 < ledger inflow 10000) & Slice interest gap
        val hdfcId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 5_000L))
        val sliceId = db.accounts().insert(
            TestFixtures.account(
                name = "Slice Savings",
                bank = "Slice",
                balancePaise = 100_000_00L,
                interestRateBps = 550,
                interestCreditFrequency = "DAILY",
                lastInterestPostingEpochDay = today.minusDays(3).toEpochDay(),
            ),
        )
        val cardId = db.accounts().insert(TestFixtures.account(name = "Card", isCreditCard = true, balancePaise = 0L))

        // Balance inflow creating negative impliedOpening
        db.transactions().insert(
            TestFixtures.tx(accountId = hdfcId, categoryId = interestIncomeCat.id, type = TransactionType.INCOME, amountPaise = 10_000L),
        )
        // Category direction mismatch: INCOME pointing to EXPENSE category
        val mismatchCatId = db.categories().insert(CategoryEntity(name = "Return", isIncomeCategory = false))
        db.categories().insert(CategoryEntity(name = "Return", isIncomeCategory = true, recordAsIncome = false))
        db.transactions().insert(
            TestFixtures.tx(accountId = hdfcId, categoryId = mismatchCatId, type = TransactionType.INCOME, amountPaise = 1_000L),
        )
        // Orphaned category references: Tx + MerchantRule pointing at missing categoryId 9999
        db.transactions().insert(
            TestFixtures.tx(accountId = hdfcId, categoryId = 9999L, type = TransactionType.EXPENSE, description = "Lunch", amountPaise = 500L),
        )
        db.merchantRules().upsert(
            MerchantRuleEntity(normalizedMerchant = "cafe", categoryId = 9999L, defaultType = TransactionType.EXPENSE, lastUpdatedAt = 1L),
        )
        // Orphaned recurring occurrence pointing at deleted schedule/tx
        db.recurringOccurrences().insert(
            RecurringOccurrenceEntity(scheduleId = 888L, occurrenceEpochDay = today.toEpochDay(), transactionId = 777L),
        )
        // Unpaired card payment (with valid source > 0) vs standalone CC payment (source = 0 must be ignored)
        db.cardPayments().insert(
            CardPaymentEntity(cardAccountId = cardId, sourceAccountId = hdfcId, amountPaise = 3_000L, dateEpochDay = today.toEpochDay()),
        )
        db.cardPayments().insert(
            CardPaymentEntity(cardAccountId = cardId, sourceAccountId = 0L, amountPaise = 2_000L, dateEpochDay = today.toEpochDay()),
        )
        // Malformed owed row (original != remaining + repaid)
        db.owed().insert(
            OwedEntity(personName = "Sam", amountPaise = 500L, originalAmountPaise = 1_000L, repaidAmountPaise = 100L, direction = OwedDirection.OWED_TO_ME),
        )

        val report = repo.auditDataHealth(today)
        assertTrue(report.balanceAudits.any { it.account.id == hdfcId && it.hasAnomaly && it.impliedOpeningPaise < 0L })
        assertEquals(1, report.interestIssues.size)
        assertEquals(sliceId, report.interestIssues.single().account.id)
        assertEquals(1, report.categoryMismatches.size)
        assertEquals(2, report.orphanedCategoryReferences.size)
        assertEquals(1, report.orphanedRecurringOccurrences.size)
        assertEquals(1, report.unpairedCardPayments.size) // standalone sourceAccountId=0L excluded
        assertEquals(1, report.malformedOwedRows.size)
        assertTrue(report.totalIssueCount >= 7)

        // Unused returnExpenseCat check for fallback resolution clarity
        assertEquals("Other", returnExpenseCat.name)
        assertEquals("Food and Dining", foodExpenseCat.name)
    }

    @Test
    fun repairDataHealth_andUnpairedCardPaymentHelpers_healSafelyWithoutOverwritingBalances() = runTest {
        val today = LocalDate.of(2026, 12, 8)
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 20_000L))
        val cardId = db.accounts().insert(TestFixtures.account(name = "Card", isCreditCard = true, balancePaise = 1_000L))

        val wrongCat = db.categories().insert(CategoryEntity(name = "Bonus", isIncomeCategory = false))
        val rightCat = db.categories().insert(CategoryEntity(name = "Bonus", isIncomeCategory = true, recordAsIncome = true))
        val mismatchTxId = db.transactions().insert(
            TestFixtures.tx(accountId = bankId, categoryId = wrongCat, type = TransactionType.INCOME, amountPaise = 1_000L, recordAsIncome = false),
        )
        val orphanTxId = db.transactions().insert(
            TestFixtures.tx(accountId = bankId, categoryId = 4242L, type = TransactionType.EXPENSE, description = "Bus ticket", amountPaise = 100L),
        )
        db.merchantRules().upsert(
            MerchantRuleEntity(normalizedMerchant = "bus", categoryId = 4242L, defaultType = TransactionType.EXPENSE, lastUpdatedAt = 1L),
        )
        val occId = db.recurringOccurrences().insert(
            RecurringOccurrenceEntity(scheduleId = 123L, occurrenceEpochDay = today.toEpochDay(), transactionId = 456L),
        )
        val badOwedId = db.owed().insert(
            OwedEntity(personName = "Tara", amountPaise = 700L, direction = OwedDirection.OWED_TO_ME, originalAmountPaise = 1_000L, repaidAmountPaise = 100L),
        )

        val summary = repo.repairDataHealth(today)
        assertEquals(1, summary.categoryMismatchesFixed)
        assertEquals(2, summary.orphanedCategoriesFixed)
        assertEquals(1, summary.orphanedOccurrencesRemoved)
        assertTrue(summary.malformedOwedFixed >= 1)

        assertEquals(rightCat, db.transactions().getById(mismatchTxId)!!.categoryId)
        assertEquals(categoriesByKey.getValue("default_expense_other").id, db.transactions().getById(orphanTxId)!!.categoryId)
        assertEquals(categoriesByKey.getValue("default_expense_other").id, db.merchantRules().getByMerchant("bus")!!.categoryId)
        assertTrue(db.recurringOccurrences().getAll().none { it.id == occId })
        assertEquals(1_000L, db.owed().getById(badOwedId)!!.repaidAmountPaise.let { it + db.owed().getById(badOwedId)!!.amountPaise })

        // Test explicit unpaired CardPayment helpers
        val cpToBackfill = db.cardPayments().insert(
            CardPaymentEntity(cardAccountId = cardId, sourceAccountId = bankId, amountPaise = 2_500L, dateEpochDay = today.toEpochDay()),
        )
        val newTransferId = repo.backfillUnpairedCardPayment(cpToBackfill)
        assertNotNull(newTransferId)
        assertEquals(newTransferId, db.cardPayments().getById(cpToBackfill)!!.transactionId)
        // Stored balances remain unaltered by repair backfill
        assertEquals(20_000L, db.accounts().getById(bankId)!!.balancePaise)
        assertEquals(1_000L, db.accounts().getById(cardId)!!.balancePaise)

        // Delete unpaired card payment removes CardPayment row without touching balances
        val cpToDelete = db.cardPayments().insert(
            CardPaymentEntity(cardAccountId = cardId, sourceAccountId = bankId, amountPaise = 900L, dateEpochDay = today.toEpochDay()),
        )
        assertTrue(repo.deleteUnpairedCardPayment(cpToDelete))
        assertNull(db.cardPayments().getById(cpToDelete))
        assertFalse(repo.deleteUnpairedCardPayment(cpToDelete))
    }

    @Test
    fun legacyInvertedCarryOverRow_isDetectedAndRepairedIdempotently() = runTest {
        val today = LocalDate.of(2026, 12, 8)
        val bankId = db.accounts().insert(TestFixtures.account(name = "HDFC", balancePaise = 500_000L))
        repo.createPerson("Rahul")

        val settledOrigId = db.owed().insert(
            OwedEntity(
                personName = "Rahul",
                amountPaise = 0L,
                originalAmountPaise = 300_000L,
                repaidAmountPaise = 300_000L,
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = today.minusDays(5).toEpochDay(),
            ),
        )
        val incomeCatId = categoriesByKey.getValue("default_income_transfer").id
        val settlementTxId = db.transactions().insert(
            TestFixtures.tx(
                accountId = bankId,
                categoryId = incomeCatId,
                type = TransactionType.INCOME,
                description = "UPI from Rahul",
                amountPaise = 500_000L,
                isExcludedFromCalculations = true,
                dateEpochDay = today.minusDays(2).toEpochDay(),
            ),
        )
        db.settlementAllocations().insert(
            SettlementAllocationEntity(
                settlementTransactionId = settlementTxId,
                owedId = settledOrigId,
                appliedPaise = 300_000L,
                personName = "Rahul",
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = today.minusDays(2).toEpochDay(),
                affectedAccountBalance = true,
            ),
        )
        // Legacy corrupted carry-over row (isSettlement=true, linkedTransactionId=settlementTxId, I_OWE 2000)
        // plus an additional open I_OWE row (500) to confirm repair preserves both instead of deleting carry-over.
        val legacyCarryId = db.owed().insert(
            OwedEntity(
                personName = "Rahul",
                amountPaise = 200_000L,
                originalAmountPaise = 200_000L,
                repaidAmountPaise = 0L,
                direction = OwedDirection.I_OWE,
                isSettlement = true,
                linkedTransactionId = settlementTxId,
                sourceTransactionId = null,
                dateEpochDay = today.minusDays(2).toEpochDay(),
            ),
        )
        db.owed().insert(
            OwedEntity(
                personName = "Rahul",
                amountPaise = 50_000L,
                originalAmountPaise = 50_000L,
                direction = OwedDirection.I_OWE,
                dateEpochDay = today.minusDays(1).toEpochDay(),
            ),
        )

        val preReport = repo.auditDataHealth(today)
        assertTrue(preReport.malformedOwedRows.any { it.owed.id == legacyCarryId })

        val repairSummary = repo.repairDataHealth(today)
        assertEquals(1, repairSummary.malformedOwedFixed)

        val repaired = db.owed().getById(legacyCarryId)!!
        assertFalse(repaired.isSettlement)
        assertNull(repaired.linkedTransactionId)
        assertEquals(settlementTxId, repaired.sourceTransactionId)
        assertEquals(OwedDirection.I_OWE, repaired.direction)
        assertEquals(200_000L, repaired.amountPaise)

        val consolidated = PersonalLedgerCalculator.consolidateByPerson(db.owed().observeAll().first()).single()
        assertEquals(OwedDirection.I_OWE, consolidated.netDirection)
        assertEquals(250_000L, consolidated.netAmountPaise)

        val postReport = repo.auditDataHealth(today)
        assertTrue(postReport.malformedOwedRows.isEmpty())
        val secondRepair = repo.repairDataHealth(today)
        assertEquals(0, secondRepair.malformedOwedFixed)
    }
}
