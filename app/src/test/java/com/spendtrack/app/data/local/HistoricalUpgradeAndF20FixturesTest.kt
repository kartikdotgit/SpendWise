package com.spendtrack.app.data.local

import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.FakeSupportSqliteDb
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * TEST-08 historical Room upgrade matrix (origins 1..29), IR-20 pending-draft category remap,
 * and F20 / Feedback #29 default-category seeding regression preparation.
 *
 * Does NOT modify seeding policy, runtime schemas, or starter category inventory.
 */
class HistoricalUpgradeAndF20FixturesTest {

    /**
     * Explicit origin classification for every Room schema version 1..29.
     * Authentic exported schema JSONs begin at version 25. Versions 1..24 have no exported JSON
     * in repository history and remain explicitly classified as MISSING_ORIGIN.
     */
    private enum class SchemaOrigin { AUTHENTIC_EXPORT, MISSING_ORIGIN }

    companion object {
        const val EXPECTED_V29_SCHEMA_SHA256 =
            "e6267a01de76b32ba8ebaa5fa1f3cf76247344ef392c9c43aab1672395cadf8c"

        // Owner Feedback #29 requested visible inventory (12 Expense + 11 Income = 23).
        // PENDING OWNER CHECK: verify exact icons, colours, and full truncated
        // "Travel and Weekend Expenses" label against the owner's original screenshots/dataset.
        val FEEDBACK_29_EXPENSE_CATEGORIES = listOf(
            "Other",
            "Bills & Utilities",
            "Entertainment",
            "Food & Dining",
            "Groceries",
            "Health & Fitness",
            "Investment",
            "Loan Repayment",
            "Rent",
            "Shopping",
            "Transport",
            "Travel and Weekend Expenses",
        )

        val FEEDBACK_29_INCOME_CATEGORIES = listOf(
            "Transfer",
            "Cashback",
            "Dividend",
            "Freelance",
            "Interest",
            "Net Settlement Round-off",
            "Redemption",
            "Refund",
            "Return",
            "Round-off",
            "Salary",
        )
    }

    @Before
    fun setUp() = SyncCoordinatorProvider.reset()

    @After
    fun tearDown() = SyncCoordinatorProvider.reset()

    private fun schemaDir(): File {
        val candidates = listOf(
            File("schemas/com.spendtrack.app.data.local.SpendTrackDatabase"),
            File("app/schemas/com.spendtrack.app.data.local.SpendTrackDatabase"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate Room schemas directory from ${File(".").absolutePath}")
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // --- Schema origin matrix (1..29) ---

    @Test
    fun control_schemaOriginMatrix_classifies1To29AndVerifiesAuthenticExportsAndV29Fingerprint() {
        val dir = schemaDir()
        val origins = (1..29).associateWith { v ->
            if (File(dir, "$v.json").isFile) SchemaOrigin.AUTHENTIC_EXPORT else SchemaOrigin.MISSING_ORIGIN
        }
        assertEquals((1..24).toSet(), origins.filterValues { it == SchemaOrigin.MISSING_ORIGIN }.keys)
        assertEquals((25..29).toSet(), origins.filterValues { it == SchemaOrigin.AUTHENTIC_EXPORT }.keys)
        assertEquals(EXPECTED_V29_SCHEMA_SHA256, sha256(File(dir, "29.json")))

        // Confirm all 28 adjacent migrations (1->2 .. 28->29) exist in DatabaseProvider.
        val sourceCandidates = listOf(
            File("src/main/java/com/spendtrack/app/data/local/DatabaseProvider.kt"),
            File("app/src/main/java/com/spendtrack/app/data/local/DatabaseProvider.kt"),
        )
        val source = sourceCandidates.first { it.isFile }.readText()
        for (v in 1..28) {
            assertTrue("Missing registered migration MIGRATION_${v}_${v + 1}", source.contains("MIGRATION_${v}_${v + 1}"))
        }
    }

    // --- F20 default-category seeding & preservation fixtures ---

    @Test
    fun control_f20_freshEmptyInitializationTwice_isIdempotentAt19Categories() = runTest {
        val db = FakeSpendTrackDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()
        val afterFirst = db.categories().observeAll().first()
        repo.ensureStarterData()
        val afterSecond = db.categories().observeAll().first()
        assertEquals(19, afterFirst.size)
        assertEquals(19, afterSecond.size)
        assertEquals(afterFirst.map { it.externalKey }.toSet(), afterSecond.map { it.externalKey }.toSet())
        assertTrue(afterSecond.filter { !it.isSystemCategory }.all { it.updatedAt == 0L })
    }

    @Test
    fun control_f20_existingCustomUserCategory_isPreservedAndCharacterizedAt3() = runTest {
        val db = FakeSpendTrackDatabase()
        val repo = FinanceRepository(db)
        val customId = db.categories().insert(
            CategoryEntity(name = "Custom Hobby", isIncomeCategory = false, updatedAt = 100L),
        )
        repo.ensureStarterData()
        val active = db.categories().observeAll().first()
        // Characterizes Astra's probeStarter observation: 1 custom + 2 system round-offs = 3.
        assertEquals(3, active.size)
        assertTrue(active.any { it.id == customId && it.name == "Custom Hobby" })
        assertEquals(2, active.count { it.isSystemCategory })
    }

    @Test
    fun control_f20_deletedDefaultAndDisabledAndSystemCategories_arePreservedWithoutAutoReseed() = runTest {
        val db = FakeSpendTrackDatabase()
        val repo = FinanceRepository(db)
        repo.ensureStarterData()

        // Soft-delete a default category (tombstone) and disable another.
        val shopping = db.categories().observeAll().first().single { it.externalKey == "default_expense_shopping" }
        val groceries = db.categories().observeAll().first().single { it.externalKey == "default_expense_groceries" }
        db.categories().update(shopping.copy(deletedAt = 999L, syncStatus = SyncStatus.PENDING_DELETE))
        db.categories().update(groceries.copy(isDisabled = true))

        // Re-running startup must NOT resurrect the deleted default or re-enable the disabled one.
        repo.ensureStarterData()
        val active = db.categories().observeAll().first()
        assertEquals(18, active.size)
        assertFalse(active.any { it.externalKey == "default_expense_shopping" })
        assertTrue(active.single { it.externalKey == "default_expense_groceries" }.isDisabled)

        // Protected system fallback and round-off categories stay intact.
        assertTrue(active.any { it.isSystemFallback && it.name == "Other" })
        assertEquals(2, active.count { it.isSystemCategory && it.name == "Net Settlement Round-off" })
    }

    @Test
    fun control_f20_restoreV1WithCustomDisabledAndDeletedDefaults_doesNotAutoReseed() = runTest {
        val sourceDb = FakeSpendTrackDatabase()
        val sourceRepo = FinanceRepository(sourceDb)
        sourceRepo.ensureStarterData()
        sourceDb.categories().insert(CategoryEntity(name = "Custom Travel", isIncomeCategory = false, updatedAt = 500L))
        val shopping = sourceDb.categories().observeAll().first().single { it.externalKey == "default_expense_shopping" }
        val groceries = sourceDb.categories().observeAll().first().single { it.externalKey == "default_expense_groceries" }
        sourceDb.categories().update(shopping.copy(deletedAt = 777L, syncStatus = SyncStatus.PENDING_DELETE))
        sourceDb.categories().update(groceries.copy(isDisabled = true))
        val exported = BackupRepository(sourceDb).export()

        val restoredDb = FakeSpendTrackDatabase()
        BackupRepository(restoredDb).restore(exported)
        FinanceRepository(restoredDb).ensureStarterData()
        val active = restoredDb.categories().observeAll().first()
        assertTrue(active.any { it.name == "Custom Travel" })
        assertFalse(active.any { it.externalKey == "default_expense_shopping" })
        assertTrue(active.single { it.externalKey == "default_expense_groceries" }.isDisabled)
    }

    @Test
    fun control_f20_systemOnlyCategoriesBeforeStartup_doesNotAutoReseedNonSystemDefaults() = runTest {
        val db = FakeSpendTrackDatabase()
        val repo = FinanceRepository(db)
        db.categories().insert(
            CategoryEntity(name = "Net Settlement Round-off", isIncomeCategory = false, isSystemCategory = true, externalKey = "system_roundoff_expense"),
        )
        db.categories().insert(
            CategoryEntity(name = "Net Settlement Round-off", isIncomeCategory = true, isSystemCategory = true, externalKey = "system_roundoff_income"),
        )
        repo.ensureStarterData()
        // Policy gap characterization: current guard checks count() == 0, so system-only leaves 2 rows.
        assertEquals(2, db.categories().observeAll().first().size)
    }

    @Test
    fun control_feedback29_documentsRequestedVisibleInventoryAndPendingOwnerChecks() {
        assertEquals(12, FEEDBACK_29_EXPENSE_CATEGORIES.size)
        assertEquals(11, FEEDBACK_29_INCOME_CATEGORIES.size)
        assertEquals(23, (FEEDBACK_29_EXPENSE_CATEGORIES + FEEDBACK_29_INCOME_CATEGORIES).size)
        assertTrue("Travel and Weekend Expenses" in FEEDBACK_29_EXPENSE_CATEGORIES)
        assertTrue("Round-off" in FEEDBACK_29_INCOME_CATEGORIES)
    }

    // --- Expected-red regression preparation fixtures (IR-20, F20 / Feedback #29) ---

    @Test
    fun ir20_migration26to27_mustRemapPendingDraftSuggestedCategoryId() {
        val fakeDb = FakeSupportSqliteDb()
        fakeDb.seedTable(
            table = "categories",
            cols = setOf("id", "name", "isIncomeCategory", "isSystemFallback", "isSystemCategory", "isDisabled", "recordAsIncome", "externalKey", "syncId", "syncStatus", "updatedAt", "serverUpdatedAt", "deletedAt"),
            initialRows = listOf(
                mutableMapOf("id" to 1L, "name" to "Food", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isSystemCategory" to 0, "isDisabled" to 0, "recordAsIncome" to 1, "externalKey" to "default_expense_food", "syncId" to "c1", "syncStatus" to "SYNCED", "updatedAt" to 10L, "serverUpdatedAt" to 10L, "deletedAt" to null),
                mutableMapOf("id" to 3L, "name" to "Food and Dining", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isSystemCategory" to 0, "isDisabled" to 0, "recordAsIncome" to 1, "externalKey" to "default_expense_food_dining", "syncId" to "c3", "syncStatus" to "SYNCED", "updatedAt" to 10L, "serverUpdatedAt" to 10L, "deletedAt" to null),
            ),
        )
        fakeDb.seedTable(
            table = "transactions",
            cols = setOf("id", "categoryId", "type", "description", "syncStatus", "updatedAt", "deletedAt"),
            initialRows = listOf(
                mutableMapOf("id" to 100L, "categoryId" to 1L, "type" to "EXPENSE", "description" to "Swiggy", "syncStatus" to "SYNCED", "updatedAt" to 1L, "deletedAt" to null),
            ),
        )
        fakeDb.seedTable(
            table = "budgets",
            cols = setOf("id", "categoryId", "monthKey", "serverUpdatedAt", "syncStatus", "updatedAt", "deletedAt"),
        )
        fakeDb.seedTable(
            table = "recurring_transactions",
            cols = setOf("id", "categoryId", "type", "description", "syncStatus", "updatedAt", "deletedAt"),
        )
        fakeDb.seedTable(
            table = "merchant_rules",
            cols = setOf("normalizedMerchant", "categoryId", "defaultType", "syncStatus", "updatedAt", "deletedAt"),
        )
        fakeDb.seedTable(
            table = "pending_transactions",
            cols = setOf("id", "suggestedCategoryId", "status", "merchantName"),
            initialRows = listOf(
                mutableMapOf("id" to 50L, "suggestedCategoryId" to 1L, "status" to "PENDING", "merchantName" to "Swiggy Draft"),
            ),
        )

        DatabaseProvider.MIGRATION_26_27.migrate(fakeDb.asSupportSQLiteDatabase())

        // Transactions are remapped to id=3 ("Food and Dining"); legacy id=1 is soft-deleted.
        assertEquals(3L, fakeDb.rows["transactions"]!!.single()["categoryId"])
        assertNotNull(fakeDb.rows["categories"]!!.first { it["id"] == 1L }["deletedAt"])

        // Pending draft suggestion MUST follow the canonical remap rather than staying on deleted id=1.
        val draftCat = fakeDb.rows["pending_transactions"]!!.single()["suggestedCategoryId"]
        assertEquals(
            "IR-20 MIGRATION_26_27 left pending draft pointing at deleted legacy Food category id=1 instead of canonical id=3 (observed=$draftCat)",
            3L,
            draftCat,
        )
    }

    @Test
    fun f20_feedback29_currentStarterInventoryDoesNotYetMatchRequested23Categories() = runTest {
        val db = FakeSpendTrackDatabase()
        FinanceRepository(db).ensureStarterData()
        val seeded = db.categories().observeAll().first()
        val actualExpenses = seeded.filter { !it.isIncomeCategory }.map { it.name }.toSet()
        val actualIncomes = seeded.filter { it.isIncomeCategory }.map { it.name }.toSet()
        val missingExpenses = FEEDBACK_29_EXPENSE_CATEGORIES.toSet() - actualExpenses
        val missingIncomes = FEEDBACK_29_INCOME_CATEGORIES.toSet() - actualIncomes
        assertTrue(
            "F20 / Feedback #29 (test-only prep; implementation assigned to Astra after prerequisites): " +
                "seeded=${seeded.size}/23, missingExpenses=$missingExpenses, missingIncomes=$missingIncomes",
            missingExpenses.isEmpty() && missingIncomes.isEmpty(),
        )
    }
}
