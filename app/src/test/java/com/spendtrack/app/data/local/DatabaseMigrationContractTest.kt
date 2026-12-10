package com.spendtrack.app.data.local

import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.FakeSupportSqliteDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseMigrationContractTest {

    @Test
    fun migrations_7_to_24_preserveAndBackfillColumnsAndIndices() {
        val fakeDb = FakeSupportSqliteDb()
        fakeDb.seedTable(
            table = "accounts",
            cols = setOf("id", "name", "balancePaise"),
            initialRows = listOf(mutableMapOf("id" to 1L, "name" to "HDFC", "balancePaise" to 50_000L)),
        )
        fakeDb.seedTable(
            table = "categories",
            cols = setOf("id", "name", "isIncomeCategory", "isSystemFallback", "recordAsIncome"),
            initialRows = listOf(
                mutableMapOf("id" to 1L, "name" to "Return", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isDisabled" to 0, "recordAsIncome" to 1),
                mutableMapOf("id" to 2L, "name" to "Return", "isIncomeCategory" to 1, "isSystemFallback" to 0, "isDisabled" to 0, "recordAsIncome" to 0),
            ),
        )
        fakeDb.seedTable(
            table = "transactions",
            cols = setOf("id", "description", "type", "categoryId"),
            initialRows = listOf(
                mutableMapOf("id" to 10L, "description" to "Loan Repayment: Friend", "type" to "EXPENSE", "categoryId" to 1L, "recordAsIncome" to 1),
                mutableMapOf("id" to 11L, "description" to "Amazon Refund", "type" to "INCOME", "categoryId" to 1L, "recordAsIncome" to 1),
            ),
        )
        fakeDb.seedTable(
            table = "owed",
            cols = setOf("id", "amountPaise"),
            initialRows = listOf(mutableMapOf("id" to 1L, "amountPaise" to 4_500L)),
        )
        fakeDb.seedTable("card_payments", setOf("id", "cardAccountId", "sourceAccountId"))
        fakeDb.seedTable(
            table = "pending_transactions",
            cols = setOf("id", "utrOrRef"),
            initialRows = listOf(mutableMapOf("id" to 1L, "utrOrRef" to "UTR123456")),
        )

        val sqlDb = fakeDb.asSupportSQLiteDatabase()
        DatabaseProvider.MIGRATION_7_8.migrate(sqlDb)
        DatabaseProvider.MIGRATION_8_9.migrate(sqlDb)
        DatabaseProvider.MIGRATION_9_10.migrate(sqlDb)
        DatabaseProvider.MIGRATION_10_11.migrate(sqlDb)
        DatabaseProvider.MIGRATION_19_20.migrate(sqlDb)
        DatabaseProvider.MIGRATION_20_21.migrate(sqlDb)
        DatabaseProvider.MIGRATION_21_22.migrate(sqlDb)
        DatabaseProvider.MIGRATION_22_23.migrate(sqlDb)
        DatabaseProvider.MIGRATION_23_24.migrate(sqlDb)

        assertTrue("minimumBalancePaise" in fakeDb.columns["accounts"].orEmpty())
        assertTrue("isSliceAtom" in fakeDb.columns["accounts"].orEmpty())
        assertTrue("parentAccountId" in fakeDb.columns["accounts"].orEmpty())
        assertTrue("import_history" in fakeDb.createdTables)
        assertTrue("settlement_allocations" in fakeDb.createdTables)

        assertEquals(4_500L, fakeDb.rows["owed"]!!.first()["originalAmountPaise"])
        assertEquals(1, fakeDb.rows["transactions"]!!.first { it["id"] == 10L }["isLoanRepayment"])
        // MIGRATION_20_21 auto-remaps INCOME tx pointing at EXPENSE 'Return' (id=1) -> INCOME 'Return' (id=2, recordAsIncome=0)
        val refundRow = fakeDb.rows["transactions"]!!.first { it["id"] == 11L }
        assertEquals(2L, refundRow["categoryId"])
        assertEquals(0, refundRow["recordAsIncome"])
        // MIGRATION_21_22 creates system round-off categories for expense and income
        assertEquals(2, fakeDb.rows["categories"]!!.count { (it["name"] as String) == "Net Settlement Round-off" })
        // MIGRATION_22_23 copies utrOrRef -> upiReference
        assertEquals("UTR123456", fakeDb.rows["pending_transactions"]!!.first()["upiReference"])
    }

    @Test
    fun migration25to26_backfillsUniqueSyncIdsAcrossSyncedTables() {
        val fakeDb = FakeSupportSqliteDb()
        for (table in listOf(
            SyncTables.ACCOUNTS, SyncTables.CATEGORIES, SyncTables.TRANSACTIONS, SyncTables.BUDGETS,
            SyncTables.LOANS, SyncTables.OWED, SyncTables.SETTLEMENT_ALLOCATIONS, SyncTables.PEOPLE,
            SyncTables.CARD_PAYMENTS, SyncTables.FIXED_DEPOSITS, SyncTables.RECURRING_TRANSACTIONS,
            SyncTables.RECURRING_OCCURRENCES,
        )) {
            fakeDb.seedTable(
                table = table,
                cols = setOf("id", "name", "isIncomeCategory", "isSystemFallback", "isSystemCategory"),
                initialRows = listOf(
                    mutableMapOf("id" to 1L, "name" to "Food", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isSystemCategory" to 0),
                ),
            )
        }
        fakeDb.seedTable(
            table = SyncTables.MERCHANT_RULES,
            cols = setOf("normalizedMerchant"),
            initialRows = listOf(mutableMapOf("normalizedMerchant" to "swiggy")),
        )

        DatabaseProvider.MIGRATION_25_26.migrate(fakeDb.asSupportSQLiteDatabase())

        assertTrue("sync_metadata" in fakeDb.createdTables)
        assertTrue("externalHash" in fakeDb.columns[SyncTables.TRANSACTIONS].orEmpty())
        assertTrue("externalKey" in fakeDb.columns[SyncTables.CATEGORIES].orEmpty())
        val merchantRuleSyncId = fakeDb.rows[SyncTables.MERCHANT_RULES]!!.first()["syncId"] as String
        assertTrue(merchantRuleSyncId.isNotBlank())
        assertEquals("default_expense_food_dining", fakeDb.rows[SyncTables.CATEGORIES]!!.first()["externalKey"])
    }

    @Test
    fun migration26to27_standardizes19CategoriesRemapsReferencesAndCollapsesDuplicates() {
        val fakeDb = FakeSupportSqliteDb()
        fakeDb.seedTable(
            table = "categories",
            cols = setOf("id", "name", "isIncomeCategory", "isSystemFallback", "isSystemCategory", "isDisabled", "recordAsIncome", "externalKey", "syncId", "syncStatus", "updatedAt", "serverUpdatedAt", "deletedAt"),
            initialRows = listOf(
                mutableMapOf("id" to 1L, "name" to "Food", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isSystemCategory" to 0, "isDisabled" to 0, "recordAsIncome" to 1, "externalKey" to "default_expense_food", "syncId" to "c1", "syncStatus" to "SYNCED", "updatedAt" to 10L, "serverUpdatedAt" to 10L, "deletedAt" to null),
                mutableMapOf("id" to 2L, "name" to "Custom Bistro", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isSystemCategory" to 0, "isDisabled" to 0, "recordAsIncome" to 1, "externalKey" to null, "syncId" to "c2", "syncStatus" to "SYNCED", "updatedAt" to 10L, "serverUpdatedAt" to 10L, "deletedAt" to null),
                mutableMapOf("id" to 3L, "name" to "Food and Dining", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isSystemCategory" to 0, "isDisabled" to 0, "recordAsIncome" to 1, "externalKey" to "default_expense_food_dining", "syncId" to "c3", "syncStatus" to "SYNCED", "updatedAt" to 10L, "serverUpdatedAt" to 10L, "deletedAt" to null),
                // Pre-existing tombstone still holding a canonical externalKey
                mutableMapOf("id" to 4L, "name" to "Salary", "isIncomeCategory" to 1, "isSystemFallback" to 0, "isSystemCategory" to 0, "isDisabled" to 0, "recordAsIncome" to 1, "externalKey" to "default_income_salary", "syncId" to "c4", "syncStatus" to "PENDING_DELETE", "updatedAt" to 5L, "serverUpdatedAt" to 5L, "deletedAt" to 5L),
            ),
        )
        fakeDb.seedTable(
            table = "transactions",
            cols = setOf("id", "categoryId", "type", "description", "syncStatus", "updatedAt", "deletedAt"),
            initialRows = listOf(
                mutableMapOf("id" to 100L, "categoryId" to 1L, "type" to "EXPENSE", "description" to "Swiggy order", "syncStatus" to "SYNCED", "updatedAt" to 1L, "deletedAt" to null),
            ),
        )
        fakeDb.seedTable(
            table = "budgets",
            cols = setOf("id", "categoryId", "monthKey", "serverUpdatedAt", "syncStatus", "updatedAt", "deletedAt"),
            initialRows = listOf(
                // Target winner budget + colliding legacy budget on same monthKey
                mutableMapOf("id" to 200L, "categoryId" to 3L, "monthKey" to "2026-12", "serverUpdatedAt" to 10L, "syncStatus" to "SYNCED", "updatedAt" to 1L, "deletedAt" to null),
                mutableMapOf("id" to 201L, "categoryId" to 1L, "monthKey" to "2026-12", "serverUpdatedAt" to 10L, "syncStatus" to "SYNCED", "updatedAt" to 1L, "deletedAt" to null),
                // Local-only colliding budget gets hard-deleted
                mutableMapOf("id" to 202L, "categoryId" to 1L, "monthKey" to "2026-11", "serverUpdatedAt" to null, "syncStatus" to "PENDING_CREATE", "updatedAt" to 1L, "deletedAt" to null),
                mutableMapOf("id" to 203L, "categoryId" to 3L, "monthKey" to "2026-11", "serverUpdatedAt" to 10L, "syncStatus" to "SYNCED", "updatedAt" to 1L, "deletedAt" to null),
            ),
        )
        fakeDb.seedTable(
            table = "recurring_transactions",
            cols = setOf("id", "categoryId", "type", "description", "syncStatus", "updatedAt", "deletedAt"),
            initialRows = listOf(
                mutableMapOf("id" to 300L, "categoryId" to 1L, "type" to "EXPENSE", "description" to "Monthly Snacks", "syncStatus" to "SYNCED", "updatedAt" to 1L, "deletedAt" to null),
            ),
        )
        fakeDb.seedTable(
            table = "merchant_rules",
            cols = setOf("normalizedMerchant", "categoryId", "defaultType", "syncStatus", "updatedAt", "deletedAt"),
            initialRows = listOf(
                mutableMapOf("normalizedMerchant" to "zomato", "categoryId" to 1L, "defaultType" to "EXPENSE", "syncStatus" to "SYNCED", "updatedAt" to 1L, "deletedAt" to null),
            ),
        )

        DatabaseProvider.MIGRATION_26_27.migrate(fakeDb.asSupportSQLiteDatabase())

        // Non-unique tombstones rebuilt
        assertTrue("index_owed_linkedTransactionId" in fakeDb.indices)
        assertFalse("index_owed_linkedTransactionId" in fakeDb.uniqueIndices)
        assertTrue("index_settlement_allocations_settlementTransactionId_owedId" in fakeDb.indices)
        assertFalse("index_settlement_allocations_settlementTransactionId_owedId" in fakeDb.uniqueIndices)

        // All 19 canonical categories exist & active, plus untouched Custom Bistro
        val activeCats = fakeDb.rows["categories"]!!.filter { it["deletedAt"] == null }
        assertEquals(20, activeCats.size)
        assertEquals(19, activeCats.mapNotNull { it["externalKey"] }.toSet().size)
        assertTrue(activeCats.any { it["name"] == "Custom Bistro" })

        // Legacy id=1 "Food" soft-deleted with cleared externalKey
        val legacyFood = fakeDb.rows["categories"]!!.first { it["id"] == 1L }
        assertNotNull(legacyFood["deletedAt"])
        assertNull(legacyFood["externalKey"])
        assertEquals("PENDING_DELETE", legacyFood["syncStatus"])

        // Pre-existing tombstone id=4 had its externalKey cleared before new Salary winner got default_income_salary
        assertNull(fakeDb.rows["categories"]!!.first { it["id"] == 4L }["externalKey"])

        // References remapped from id=1 -> canonical "Food and Dining" id=3
        val tx = fakeDb.rows["transactions"]!!.first { it["id"] == 100L }
        assertEquals(3L, tx["categoryId"])
        assertEquals("PENDING_UPDATE", tx["syncStatus"])
        assertEquals(3L, fakeDb.rows["recurring_transactions"]!!.first { it["id"] == 300L }["categoryId"])
        assertEquals(3L, fakeDb.rows["merchant_rules"]!!.first { it["normalizedMerchant"] == "zomato" }["categoryId"])

        // Synced duplicate budget (id=201) soft-deleted; unsynced duplicate (id=202) hard-deleted
        val b201 = fakeDb.rows["budgets"]!!.first { it["id"] == 201L }
        assertNotNull(b201["deletedAt"])
        assertEquals("PENDING_DELETE", b201["syncStatus"])
        assertNull(fakeDb.rows["budgets"]!!.firstOrNull { it["id"] == 202L })
    }

    @Test
    fun migration_27_to_28_dropsStrictUniqueNaturalKeyIndexesAndRecreatesNonUniqueIndexes() {
        val fakeDb = FakeSupportSqliteDb()
        fakeDb.seedTable(
            table = "people",
            cols = setOf("id", "name", "normalizedName", "isActive", "syncId", "syncStatus", "updatedAt", "serverUpdatedAt", "deletedAt"),
            initialRows = listOf(
                mutableMapOf("id" to 1L, "name" to "Alice", "normalizedName" to "alice", "isActive" to 1, "syncId" to "p-1", "syncStatus" to "SYNCED", "updatedAt" to 10L, "serverUpdatedAt" to 10L, "deletedAt" to null),
            ),
        )
        fakeDb.seedTable(
            table = "recurring_occurrences",
            cols = setOf("id", "scheduleId", "occurrenceEpochDay", "transactionId", "syncId", "syncStatus", "updatedAt", "serverUpdatedAt", "deletedAt"),
            initialRows = listOf(
                mutableMapOf("id" to 2L, "scheduleId" to 10L, "occurrenceEpochDay" to 20_800L, "transactionId" to 100L, "syncId" to "occ-1", "syncStatus" to "SYNCED", "updatedAt" to 10L, "serverUpdatedAt" to 10L, "deletedAt" to null),
            ),
        )
        fakeDb.uniqueIndices += listOf(
            "index_people_normalizedName",
            "index_recurring_occurrences_scheduleId_occurrenceEpochDay",
        )

        DatabaseProvider.MIGRATION_27_28.migrate(fakeDb.asSupportSQLiteDatabase())

        assertTrue("index_people_normalizedName" in fakeDb.indices)
        assertFalse("index_people_normalizedName" in fakeDb.uniqueIndices)
        assertTrue("index_recurring_occurrences_scheduleId_occurrenceEpochDay" in fakeDb.indices)
        assertFalse("index_recurring_occurrences_scheduleId_occurrenceEpochDay" in fakeDb.uniqueIndices)
        assertEquals(1, fakeDb.rows["people"]!!.size)
        assertEquals(1, fakeDb.rows["recurring_occurrences"]!!.size)
    }

    @Test
    fun migration_28_to_29_preservesDraftBodyAndAddsNullableSnapshotDigests() {
        val fakeDb = FakeSupportSqliteDb()
        fakeDb.seedTable(
            table = "pending_transactions",
            cols = setOf("id", "rawText"),
            initialRows = listOf(mutableMapOf("id" to 1L, "rawText" to "A bank alert")),
        )

        DatabaseProvider.MIGRATION_28_29.migrate(fakeDb.asSupportSQLiteDatabase())

        val draft = fakeDb.rows.getValue("pending_transactions").single()
        assertTrue("snapshotDigests" in draft)
        assertNull(draft["snapshotDigests"])
        assertEquals("A bank alert", draft["rawText"])
    }
}
