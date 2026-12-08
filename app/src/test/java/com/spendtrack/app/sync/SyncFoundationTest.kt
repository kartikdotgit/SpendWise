package com.spendtrack.app.sync

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.SpendTrackConverters
import com.spendtrack.app.data.local.StandardCategories
import com.spendtrack.app.data.local.TransactionEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class SyncFoundationTest {

    @After
    fun tearDown() {
        SyncCoordinatorProvider.reset()
    }

    @Test
    fun uuidV7_validFormatUniqueAndMonotonic() {
        val regex = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
        val generated = mutableListOf<String>()
        val fixedNow = 1_750_000_000_000L
        repeat(2500) {
            generated += UuidV7.generate(nowEpochMs = fixedNow)
        }
        repeat(2500) { i ->
            generated += UuidV7.generate(nowEpochMs = fixedNow + 10L + i)
        }

        assertEquals(5000, generated.toSet().size)
        for (i in generated.indices) {
            val id = generated[i]
            assertTrue("Invalid UUIDv7 format: $id", regex.matches(id))
            if (i > 0) {
                assertTrue(
                    "Expected monotonic order: ${generated[i - 1]} < $id",
                    generated[i - 1] < id
                )
            }
        }
    }

    @Test
    fun syncStatus_transitionsAndConverterRoundTrip() {
        assertEquals(SyncStatus.PENDING_CREATE, SyncStatus.PENDING_CREATE.nextOnLocalUpdate())
        assertEquals(SyncStatus.PENDING_UPDATE, SyncStatus.SYNCED.nextOnLocalUpdate())
        assertEquals(SyncStatus.PENDING_UPDATE, SyncStatus.PENDING_UPDATE.nextOnLocalUpdate())
        assertEquals(SyncStatus.PENDING_DELETE, SyncStatus.PENDING_DELETE.nextOnLocalUpdate())

        val converters = SpendTrackConverters()
        for (status in SyncStatus.entries) {
            assertEquals(status, converters.stringToSyncStatus(converters.syncStatusToString(status)))
        }
    }

    @Test
    fun smartDelete_softDeletesWhenSyncedOrSyncEnabled_hardDeletesOnlyOfflineUnsynced() = runBlocking {
        val mutatedTables = mutableListOf<String>()
        var syncEnabled = false
        SyncCoordinatorProvider.set(object : SyncCoordinator {
            override fun onLocalMutation(table: String) {
                mutatedTables += table
            }
            override fun requestImmediateSync() = Unit
            override fun isEnabled(): Boolean = syncEnabled
        })

        // 1. Offline/sync-disabled + never-synced row (serverUpdatedAt == null) -> hard delete
        val unsynced = TransactionEntity(
            id = 10L,
            dateEpochDay = 20_000L,
            description = "Coffee",
            amountPaise = 15_000L,
            categoryId = 1L,
            accountId = 1L,
            serverUpdatedAt = null,
        )
        var hardDeleted: TransactionEntity? = null
        var softDeleted: TransactionEntity? = null
        smartDeleteEntity(
            table = SyncTables.TRANSACTIONS,
            entity = unsynced,
            nowEpochMs = 1_750_000_001_000L,
            hardDelete = { hardDeleted = it },
            softDeleteUpdate = { softDeleted = it },
            withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
        )
        assertEquals(unsynced, hardDeleted)
        assertNull(softDeleted)

        // 2. Sync-disabled + previously-synced row (serverUpdatedAt != null) -> soft delete tombstone
        val synced = unsynced.copy(
            id = 11L,
            syncStatus = SyncStatus.SYNCED,
            serverUpdatedAt = 1_750_000_000_500L,
        )
        hardDeleted = null
        softDeleted = null
        smartDeleteEntity(
            table = SyncTables.TRANSACTIONS,
            entity = synced,
            nowEpochMs = 1_750_000_002_000L,
            hardDelete = { hardDeleted = it },
            softDeleteUpdate = { softDeleted = it },
            withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
        )
        assertNull(hardDeleted)
        assertNotNull(softDeleted)
        assertEquals(1_750_000_002_000L, softDeleted?.deletedAt)
        assertEquals(1_750_000_002_000L, softDeleted?.updatedAt)
        assertEquals(SyncStatus.PENDING_DELETE, softDeleted?.syncStatus)

        // 3. Sync-enabled + never-synced row (serverUpdatedAt == null) -> soft delete tombstone (prevents push race resurrection)
        syncEnabled = true
        hardDeleted = null
        softDeleted = null
        smartDeleteEntity(
            table = SyncTables.TRANSACTIONS,
            entity = unsynced,
            nowEpochMs = 1_750_000_002_500L,
            hardDelete = { hardDeleted = it },
            softDeleteUpdate = { softDeleted = it },
            withDeletedStamp = { e, ts, status -> e.copy(deletedAt = ts, updatedAt = ts, syncStatus = status) },
        )
        assertNull(hardDeleted)
        assertNotNull(softDeleted)
        assertEquals(SyncStatus.PENDING_DELETE, softDeleted?.syncStatus)
        assertEquals(1_750_000_002_500L, softDeleted?.deletedAt)

        // 4. Local update transitions SYNCED -> PENDING_UPDATE and leaves PENDING_CREATE intact
        var updatedOut: TransactionEntity? = null
        stampAndUpdateEntity(
            table = SyncTables.TRANSACTIONS,
            entity = synced,
            nowEpochMs = 1_750_000_003_000L,
            updateOp = { updatedOut = it },
            withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
        )
        assertEquals(SyncStatus.PENDING_UPDATE, updatedOut?.syncStatus)
        assertEquals(1_750_000_003_000L, updatedOut?.updatedAt)

        stampAndUpdateEntity(
            table = SyncTables.TRANSACTIONS,
            entity = unsynced,
            nowEpochMs = 1_750_000_004_000L,
            updateOp = { updatedOut = it },
            withUpdatedStamp = { e, ts, status -> e.copy(updatedAt = ts, syncStatus = status) },
        )
        assertEquals(SyncStatus.PENDING_CREATE, updatedOut?.syncStatus)
        assertEquals(List(5) { SyncTables.TRANSACTIONS }, mutatedTables)
        assertFalse(NoOpSyncCoordinator.isEnabled())
    }

    @Test
    fun migration25To26_backfillsUniqueUuidV7AndCreatesSyncMetadata() {
        assertEquals(25, DatabaseProvider.MIGRATION_25_26.startVersion)
        assertEquals(26, DatabaseProvider.MIGRATION_25_26.endVersion)

        val fakeDb = StatefulMigration25FakeDb()
        fakeDb.seedTables()

        DatabaseProvider.MIGRATION_25_26.migrate(fakeDb.asSupportSQLiteDatabase())

        val expectedSyncedTables = listOf(
            SyncTables.ACCOUNTS,
            SyncTables.CATEGORIES,
            SyncTables.TRANSACTIONS,
            SyncTables.BUDGETS,
            SyncTables.LOANS,
            SyncTables.OWED,
            SyncTables.SETTLEMENT_ALLOCATIONS,
            SyncTables.PEOPLE,
            SyncTables.CARD_PAYMENTS,
            SyncTables.FIXED_DEPOSITS,
            SyncTables.RECURRING_TRANSACTIONS,
            SyncTables.RECURRING_OCCURRENCES,
            SyncTables.MERCHANT_RULES,
        )

        val allBackfilledSyncIds = mutableListOf<String>()
        for (table in expectedSyncedTables) {
            val cols = fakeDb.columns[table].orEmpty()
            assertTrue("$table missing syncId", "syncId" in cols)
            assertTrue("$table missing syncStatus", "syncStatus" in cols)
            assertTrue("$table missing updatedAt", "updatedAt" in cols)
            assertTrue("$table missing serverUpdatedAt", "serverUpdatedAt" in cols)
            assertTrue("$table missing deletedAt", "deletedAt" in cols)
            assertTrue("$table missing unique syncId index", "index_${table}_syncId" in fakeDb.uniqueIndices)
            assertTrue("$table missing syncStatus index", "index_${table}_syncStatus" in fakeDb.indices)

            val tableRows = fakeDb.rows[table].orEmpty()
            assertTrue("Expected seeded rows preserved for $table", tableRows.isNotEmpty())
            for (row in tableRows) {
                val syncId = row["syncId"] as? String
                assertNotNull("Null syncId on $table", syncId)
                assertTrue("Empty syncId on $table", !syncId.isNullOrBlank())
                assertTrue("Expected updatedAt > 0 on $table", (row["updatedAt"] as Long) > 0L)
                allBackfilledSyncIds += syncId!!
            }
        }

        // All backfilled UUIDs across every table must be strictly unique
        assertEquals(allBackfilledSyncIds.size, allBackfilledSyncIds.toSet().size)

        // Transactions & categories extra columns + indices
        assertTrue("externalHash" in fakeDb.columns[SyncTables.TRANSACTIONS].orEmpty())
        assertTrue("index_transactions_externalHash" in fakeDb.indices)
        assertTrue("externalKey" in fakeDb.columns[SyncTables.CATEGORIES].orEmpty())

        val categories = fakeDb.rows[SyncTables.CATEGORIES].orEmpty()
        assertEquals("default_expense_food_dining", categories.first { it["id"] == 1L }["externalKey"])
        assertEquals("default_income_interest", categories.first { it["id"] == 2L }["externalKey"])
        assertEquals("system_roundoff_expense", categories.first { it["id"] == 3L }["externalKey"])
        assertNull(categories.first { it["id"] == 4L }["externalKey"])

        // sync_metadata created
        assertTrue("sync_metadata" in fakeDb.createdTables)
    }

    @Test
    fun canonicalKeyFor_preventsExpenseVsIncomeCollision_andMigrationSkipsDuplicateKeys() {
        val expenseFood = DefaultCategoryKeys.canonicalKeyFor("Food", isIncomeCategory = false, isSystemFallback = false, isSystemCategory = false)
        val incomeFood = DefaultCategoryKeys.canonicalKeyFor("Food", isIncomeCategory = true, isSystemFallback = false, isSystemCategory = false)
        val expenseRoundoff = DefaultCategoryKeys.canonicalKeyFor("Net Settlement Round-off", isIncomeCategory = false, isSystemFallback = false, isSystemCategory = true)
        val incomeRoundoff = DefaultCategoryKeys.canonicalKeyFor("Net Settlement Round-off", isIncomeCategory = true, isSystemFallback = false, isSystemCategory = true)
        val customRoundoff = DefaultCategoryKeys.canonicalKeyFor("Net Settlement Round-off", isIncomeCategory = false, isSystemFallback = false, isSystemCategory = false)
        assertEquals("default_expense_food_dining", expenseFood)
        assertNull(incomeFood)
        assertEquals("system_roundoff_expense", expenseRoundoff)
        assertEquals("system_roundoff_income", incomeRoundoff)
        assertNull(customRoundoff)
        assertNotEquals(expenseRoundoff, incomeRoundoff)
        assertEquals(
            "default_income_salary",
            DefaultCategoryKeys.canonicalKeyFor("Salary", isIncomeCategory = true, isSystemFallback = false, isSystemCategory = false)
        )

        // Unknown / empty names return null cleanly
        assertNull(DefaultCategoryKeys.canonicalKeyFor("   ", isIncomeCategory = false, isSystemFallback = false, isSystemCategory = false))
        assertNull(DefaultCategoryKeys.canonicalKeyFor("Arbitrary Custom", isIncomeCategory = false, isSystemFallback = false, isSystemCategory = false))

        // Migration deduplicates duplicate categories sharing the same canonical key
        val fakeDb = StatefulMigration25FakeDb()
        fakeDb.seedTables()
        fakeDb.rows[SyncTables.CATEGORIES]!!.add(
            mutableMapOf(
                "id" to 5L,
                "name" to "Food",
                "isIncomeCategory" to 0,
                "isSystemFallback" to 0,
                "isSystemCategory" to 0,
            )
        )

        DatabaseProvider.MIGRATION_25_26.migrate(fakeDb.asSupportSQLiteDatabase())

        val cats = fakeDb.rows[SyncTables.CATEGORIES]!!
        assertEquals("default_expense_food_dining", cats.first { it["id"] == 1L }["externalKey"])
        assertNull(cats.first { it["id"] == 5L }["externalKey"])
    }

    @Test
    fun migration26To27_consolidates19CanonicalCategories_remapsOrphansAndBudgets_rebuildsOwedIndex() {
        val fakeDb = StatefulMigration26FakeDb()
        fakeDb.seedV26PhoneSnapshot()

        DatabaseProvider.MIGRATION_26_27.migrate(fakeDb.asSupportSQLiteDatabase())

        // 1. index_owed_linkedTransactionId & index_settlement_allocations_settlementTransactionId_owedId rebuilt non-uniquely
        assertFalse("index_owed_linkedTransactionId" in fakeDb.uniqueIndices)
        assertTrue("index_owed_linkedTransactionId" in fakeDb.indices)
        assertFalse("index_settlement_allocations_settlementTransactionId_owedId" in fakeDb.uniqueIndices)
        assertTrue("index_settlement_allocations_settlementTransactionId_owedId" in fakeDb.indices)

        val allCategories = fakeDb.categories
        val activeCategories = allCategories.filter { it["deletedAt"] == null }
        val canonicalKeys = StandardCategories.ALL.map { it.externalKey }.toSet()

        // 2. All 19 canonical categories exist active with exact externalKey, flags, and recordAsIncome,
        //    while preserving custom user category ("Travel") and soft-deleting legacy duplicates.
        val activeByKey = activeCategories.mapNotNull { row ->
            (row["externalKey"] as? String)?.let { it to row }
        }.toMap()
        assertEquals(canonicalKeys, activeByKey.keys)
        assertEquals(19 + 1, activeCategories.size) // 19 canonical + 1 custom "Travel"
        assertEquals(1, activeCategories.count { it["name"] == "Travel" && it["externalKey"] == null })

        // Verify Redemption & Return have recordAsIncome = 0, other 7 income canonical categories have 1
        assertEquals(0, activeByKey.getValue("default_income_redemption")["recordAsIncome"])
        assertEquals(0, activeByKey.getValue("default_income_return")["recordAsIncome"])
        for (spec in StandardCategories.ALL.filter { it.isIncomeCategory && it.externalKey !in setOf("default_income_redemption", "default_income_return") }) {
            assertEquals("Expected recordAsIncome=1 for ${spec.externalKey}", 1, activeByKey.getValue(spec.externalKey)["recordAsIncome"])
        }
        assertEquals(1, activeByKey.getValue("default_expense_other")["isSystemFallback"])
        assertEquals(1, activeByKey.getValue("default_income_transfer")["isSystemFallback"])
        assertEquals(1, activeByKey.getValue("system_roundoff_expense")["isSystemCategory"])
        assertEquals(1, activeByKey.getValue("system_roundoff_income")["isSystemCategory"])

        // Redundant legacy categories (Food=1, Bills=2, Refunds=3, Freelance=4, Freelance Income=5,
        // Other income=6, FD Interest=7, duplicate Food and Dining=15) are soft-deleted with externalKey = NULL
        for (legacyId in listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L, 15L)) {
            val row = allCategories.first { it["id"] == legacyId }
            assertNotNull("Legacy row $legacyId must have deletedAt", row["deletedAt"])
            assertEquals("PENDING_DELETE", row["syncStatus"])
            assertNull("Legacy row $legacyId must clear externalKey", row["externalKey"])
        }

        // 3. Remapped transactions, budgets, recurring_transactions, merchant_rules
        val foodDiningId = activeByKey.getValue("default_expense_food_dining")["id"] as Long
        val billsUtilitiesId = activeByKey.getValue("default_expense_bills_utilities")["id"] as Long
        val refundId = activeByKey.getValue("default_income_refund")["id"] as Long
        val transferId = activeByKey.getValue("default_income_transfer")["id"] as Long
        val interestId = activeByKey.getValue("default_income_interest")["id"] as Long
        val otherId = activeByKey.getValue("default_expense_other")["id"] as Long

        val txById = fakeDb.transactions.associateBy { it["id"] as Long }
        assertEquals(foodDiningId, txById.getValue(101L)["categoryId"]) // Food -> Food and Dining
        assertEquals(refundId, txById.getValue(102L)["categoryId"]) // Refunds -> Refund
        assertEquals(transferId, txById.getValue(103L)["categoryId"]) // Freelance Income -> Transfer
        assertEquals(interestId, txById.getValue(104L)["categoryId"]) // FD Interest -> Interest
        assertEquals(foodDiningId, txById.getValue(105L)["categoryId"]) // Orphan id=26 with "Swiggy" -> Food and Dining
        assertEquals(otherId, txById.getValue(106L)["categoryId"]) // Orphan id=26 generic -> Other
        assertEquals(transferId, txById.getValue(107L)["categoryId"]) // Orphan INCOME id=99 -> Transfer
        assertEquals(0L, txById.getValue(108L)["categoryId"]) // TRANSFER keeps categoryId=0
        assertEquals(18L, txById.getValue(109L)["categoryId"]) // Custom "Travel" preserved

        // Budgets collision on (Food, 2026-12) vs (Food and Dining, 2026-12): exactly one active budget kept on foodDiningId
        val activeBudgets = fakeDb.budgets.filter { it["deletedAt"] == null }
        assertEquals(2, activeBudgets.count { it["monthKey"] == "2026-12" }) // foodDining + billsUtilities
        assertEquals(1, activeBudgets.count { it["categoryId"] == foodDiningId && it["monthKey"] == "2026-12" })
        assertEquals(1, activeBudgets.count { it["categoryId"] == billsUtilitiesId && it["monthKey"] == "2026-12" })
        val tombstonedBudget = fakeDb.budgets.first { it["id"] == 201L }
        assertNotNull(tombstonedBudget["deletedAt"])
        assertEquals("PENDING_DELETE", tombstonedBudget["syncStatus"])

        // Recurring & merchant rules remapped cleanly
        assertEquals(billsUtilitiesId, fakeDb.recurring.first { it["id"] == 301L }["categoryId"])
        assertEquals(foodDiningId, fakeDb.merchantRules.first { it["normalizedMerchant"] == "swiggy" }["categoryId"])
        assertEquals(otherId, fakeDb.merchantRules.first { it["normalizedMerchant"] == "unknown_shop" }["categoryId"])
    }

    private class StatefulMigration25FakeDb {
        val columns = linkedMapOf<String, MutableSet<String>>()
        val rows = linkedMapOf<String, MutableList<MutableMap<String, Any?>>>()
        val uniqueIndices = mutableSetOf<String>()
        val indices = mutableSetOf<String>()
        val createdTables = mutableSetOf<String>()

        fun asSupportSQLiteDatabase(): SupportSQLiteDatabase =
            Proxy.newProxyInstance(
                SupportSQLiteDatabase::class.java.classLoader,
                arrayOf(SupportSQLiteDatabase::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "execSQL" -> {
                        val sql = args[0] as String
                        val bindArgs = if (args.size > 1) {
                            @Suppress("UNCHECKED_CAST")
                            args[1] as Array<out Any?>
                        } else {
                            emptyArray()
                        }
                        execSQL(sql, bindArgs)
                        Unit
                    }
                    "query" -> query(args[0] as String)
                    "isOpen" -> true
                    else -> null
                }
            } as SupportSQLiteDatabase

        fun seedTables() {
            val numericTables = listOf(
                SyncTables.ACCOUNTS,
                SyncTables.TRANSACTIONS,
                SyncTables.BUDGETS,
                SyncTables.LOANS,
                SyncTables.OWED,
                SyncTables.SETTLEMENT_ALLOCATIONS,
                SyncTables.PEOPLE,
                SyncTables.CARD_PAYMENTS,
                SyncTables.FIXED_DEPOSITS,
                SyncTables.RECURRING_TRANSACTIONS,
                SyncTables.RECURRING_OCCURRENCES,
            )
            for (table in numericTables) {
                columns[table] = mutableSetOf("id")
                rows[table] = mutableListOf(
                    mutableMapOf("id" to 1L),
                    mutableMapOf("id" to 2L),
                )
            }
            columns[SyncTables.CATEGORIES] = mutableSetOf("id", "name", "isIncomeCategory", "isSystemFallback", "isSystemCategory")
            rows[SyncTables.CATEGORIES] = mutableListOf(
                mutableMapOf("id" to 1L, "name" to "Food", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isSystemCategory" to 0),
                mutableMapOf("id" to 2L, "name" to "Interest", "isIncomeCategory" to 1, "isSystemFallback" to 0, "isSystemCategory" to 0),
                mutableMapOf("id" to 3L, "name" to "Net Settlement Round-off", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isSystemCategory" to 1),
                mutableMapOf("id" to 4L, "name" to "Custom Hobby", "isIncomeCategory" to 0, "isSystemFallback" to 0, "isSystemCategory" to 0),
            )
            columns[SyncTables.MERCHANT_RULES] = mutableSetOf("normalizedMerchant")
            rows[SyncTables.MERCHANT_RULES] = mutableListOf(
                mutableMapOf("normalizedMerchant" to "swiggy"),
                mutableMapOf("normalizedMerchant" to "uber"),
            )
        }

        private fun execSQL(sql: String, bindArgs: Array<out Any?>) {
            val trimmed = sql.trim()
            Regex("""^ALTER TABLE `([^`]+)` ADD COLUMN `([^`]+)`.*$""", RegexOption.IGNORE_CASE)
                .matchEntire(trimmed)?.let { m ->
                    val table = m.groupValues[1]
                    val col = m.groupValues[2]
                    columns.getOrPut(table) { mutableSetOf() }.add(col)
                    return
                }
            Regex("""^CREATE UNIQUE INDEX IF NOT EXISTS `([^`]+)`.*$""", RegexOption.IGNORE_CASE)
                .matchEntire(trimmed)?.let { m ->
                    uniqueIndices += m.groupValues[1]
                    return
                }
            Regex("""^CREATE INDEX IF NOT EXISTS `([^`]+)`.*$""", RegexOption.IGNORE_CASE)
                .matchEntire(trimmed)?.let { m ->
                    indices += m.groupValues[1]
                    return
                }
            Regex("""^CREATE TABLE IF NOT EXISTS `([^`]+)`.*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .matchEntire(trimmed)?.let { m ->
                    createdTables += m.groupValues[1]
                    return
                }
            Regex("""^UPDATE `merchant_rules` SET `syncId` = \?, `updatedAt` = \? WHERE `normalizedMerchant` = \?$""")
                .matchEntire(trimmed)?.let {
                    val key = bindArgs[2] as String
                    rows[SyncTables.MERCHANT_RULES]?.firstOrNull { it["normalizedMerchant"] == key }?.apply {
                        put("syncId", bindArgs[0])
                        put("updatedAt", bindArgs[1])
                    }
                    return
                }
            Regex("""^UPDATE `categories` SET `syncId` = \?, `updatedAt` = \?, `externalKey` = \? WHERE `id` = \?$""")
                .matchEntire(trimmed)?.let {
                    val id = bindArgs[3] as Long
                    rows[SyncTables.CATEGORIES]?.firstOrNull { it["id"] == id }?.apply {
                        put("syncId", bindArgs[0])
                        put("updatedAt", bindArgs[1])
                        put("externalKey", bindArgs[2])
                    }
                    return
                }
            Regex("""^UPDATE `([^`]+)` SET `syncId` = \?, `updatedAt` = \? WHERE `id` = \?$""")
                .matchEntire(trimmed)?.let { m ->
                    val table = m.groupValues[1]
                    val id = bindArgs[2] as Long
                    rows[table]?.firstOrNull { it["id"] == id }?.apply {
                        put("syncId", bindArgs[0])
                        put("updatedAt", bindArgs[1])
                    }
                    return
                }
            error("Unexpected SQL in migration test: $trimmed")
        }

        private fun createCursor(
            colNames: List<String>,
            data: List<List<Any?>>,
        ): Cursor {
            var pos = -1
            return Proxy.newProxyInstance(
                Cursor::class.java.classLoader,
                arrayOf(Cursor::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "getCount" -> data.size
                    "getColumnNames" -> colNames.toTypedArray()
                    "getColumnIndex" -> colNames.indexOf(args[0] as String)
                    "moveToNext" -> {
                        pos += 1
                        pos < data.size
                    }
                    "moveToFirst" -> {
                        pos = if (data.isNotEmpty()) 0 else -1
                        data.isNotEmpty()
                    }
                    "getString" -> data[pos][args[0] as Int]?.toString()
                    "getShort" -> (data[pos][args[0] as Int] as Number).toShort()
                    "getInt" -> (data[pos][args[0] as Int] as Number).toInt()
                    "getLong" -> (data[pos][args[0] as Int] as Number).toLong()
                    "getFloat" -> (data[pos][args[0] as Int] as Number).toFloat()
                    "getDouble" -> (data[pos][args[0] as Int] as Number).toDouble()
                    "isNull" -> data[pos][args[0] as Int] == null
                    "close" -> Unit
                    else -> null
                }
            } as Cursor
        }

        private fun query(query: String): Cursor {
            val trimmed = query.trim()
            if (trimmed == "SELECT `normalizedMerchant` FROM `merchant_rules`") {
                val list = rows[SyncTables.MERCHANT_RULES].orEmpty()
                return createCursor(listOf("normalizedMerchant"), list.map { listOf(it["normalizedMerchant"]) })
            }
            if (trimmed == "SELECT `id`, `name`, `isIncomeCategory`, `isSystemFallback`, `isSystemCategory` FROM `categories`") {
                val list = rows[SyncTables.CATEGORIES].orEmpty()
                return createCursor(
                    listOf("id", "name", "isIncomeCategory", "isSystemFallback", "isSystemCategory"),
                    list.map {
                        listOf(
                            it["id"],
                            it["name"],
                            it["isIncomeCategory"],
                            it["isSystemFallback"],
                            it["isSystemCategory"],
                        )
                    }
                )
            }
            Regex("""^SELECT `id` FROM `([^`]+)`$""").matchEntire(trimmed)?.let { m ->
                val table = m.groupValues[1]
                val list = rows[table].orEmpty()
                return createCursor(listOf("id"), list.map { listOf(it["id"]) })
            }
            error("Unexpected query in migration test: $trimmed")
        }
    }

    private class StatefulMigration26FakeDb {
        val uniqueIndices = mutableSetOf(
            "index_owed_linkedTransactionId",
            "index_settlement_allocations_settlementTransactionId_owedId",
        )
        val indices = mutableSetOf<String>()
        val categories = mutableListOf<MutableMap<String, Any?>>()
        val transactions = mutableListOf<MutableMap<String, Any?>>()
        val budgets = mutableListOf<MutableMap<String, Any?>>()
        val recurring = mutableListOf<MutableMap<String, Any?>>()
        val merchantRules = mutableListOf<MutableMap<String, Any?>>()
        private var nextCatId = 100L

        fun seedV26PhoneSnapshot() {
            // Mix of legacy categories, existing unkeyed standard categories (like real phone DB),
            // Redemption/Return with recordAsIncome=1, duplicate Food and Dining, and custom "Travel".
            fun cat(
                id: Long,
                name: String,
                income: Int,
                fallback: Int = 0,
                system: Int = 0,
                recordAsIncome: Int = 1,
                key: String? = null,
            ): MutableMap<String, Any?> = mutableMapOf(
                "id" to id,
                "name" to name,
                "isIncomeCategory" to income,
                "isSystemFallback" to fallback,
                "isSystemCategory" to system,
                "isDisabled" to 0,
                "recordAsIncome" to recordAsIncome,
                "externalKey" to key,
                "syncId" to "cat-sync-$id",
                "syncStatus" to "SYNCED",
                "updatedAt" to 1000L,
                "serverUpdatedAt" to 1000L,
                "deletedAt" to null,
            )

            categories += listOf(
                // Legacy rows to consolidate & tombstone
                cat(1L, "Food", 0, key = "default_expense_food"),
                cat(2L, "Bills", 0, key = "default_expense_bills"),
                cat(3L, "Refunds", 1, key = "default_income_refunds"),
                cat(4L, "Freelance", 1, key = null),
                cat(5L, "Freelance Income", 1, key = null),
                cat(6L, "Other income", 1, key = null),
                cat(7L, "FD Interest", 1, key = "system_income_fd_interest"),
                // Existing unkeyed standard categories (real phone DB state)
                cat(8L, "Bills and Utilities", 0, key = null),
                cat(9L, "Food and Dining", 0, key = null),
                cat(10L, "Redemption", 1, recordAsIncome = 1, key = null),
                cat(11L, "Return", 1, recordAsIncome = 1, key = null),
                cat(12L, "Transfer", 1, fallback = 0, key = null),
                cat(13L, "Other", 0, fallback = 0, key = null),
                cat(14L, "Net Settlement Round-off", 0, system = 1, key = "system_roundoff_expense"),
                // Duplicate Food and Dining
                cat(15L, "Food and Dining", 0, key = null),
                // Missing canonical categories: Groceries, Investment, Loan Repayment, Rent, Shopping, Transport,
                // Cashback, Dividend, Interest, Net Settlement Round-off (income), Salary -> created in Step 0!
                // Custom category preserved:
                cat(18L, "Travel", 0, key = null),
            )

            transactions += listOf(
                mutableMapOf("id" to 101L, "categoryId" to 1L, "type" to "EXPENSE", "description" to "Dosa Corner", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 102L, "categoryId" to 3L, "type" to "INCOME", "description" to "Amazon refund", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 103L, "categoryId" to 5L, "type" to "INCOME", "description" to "Side gig", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 104L, "categoryId" to 7L, "type" to "INCOME", "description" to "HDFC FD", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 105L, "categoryId" to 26L, "type" to "EXPENSE", "description" to "Swiggy order", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 106L, "categoryId" to 26L, "type" to "EXPENSE", "description" to "Hardware store", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 107L, "categoryId" to 99L, "type" to "INCOME", "description" to "Misc credit", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 108L, "categoryId" to 0L, "type" to "TRANSFER", "description" to "Self transfer", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 109L, "categoryId" to 18L, "type" to "EXPENSE", "description" to "Flight", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
            )

            budgets += listOf(
                mutableMapOf("id" to 201L, "categoryId" to 1L, "monthKey" to "2026-12", "serverUpdatedAt" to 1000L, "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 202L, "categoryId" to 9L, "monthKey" to "2026-12", "serverUpdatedAt" to 1000L, "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("id" to 203L, "categoryId" to 2L, "monthKey" to "2026-12", "serverUpdatedAt" to 1000L, "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
            )

            recurring += listOf(
                mutableMapOf("id" to 301L, "categoryId" to 2L, "type" to "EXPENSE", "description" to "Internet bill", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
            )

            merchantRules += listOf(
                mutableMapOf("normalizedMerchant" to "swiggy", "categoryId" to 26L, "defaultType" to "EXPENSE", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
                mutableMapOf("normalizedMerchant" to "unknown_shop", "categoryId" to 26L, "defaultType" to "EXPENSE", "syncStatus" to "SYNCED", "updatedAt" to 1000L, "deletedAt" to null),
            )
        }

        fun asSupportSQLiteDatabase(): SupportSQLiteDatabase =
            Proxy.newProxyInstance(
                SupportSQLiteDatabase::class.java.classLoader,
                arrayOf(SupportSQLiteDatabase::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "execSQL" -> {
                        val sql = args[0] as String
                        val bindArgs = if (args.size > 1) {
                            @Suppress("UNCHECKED_CAST")
                            args[1] as Array<out Any?>
                        } else {
                            emptyArray()
                        }
                        execSQL(sql, bindArgs)
                        Unit
                    }
                    "query" -> {
                        val sql = args[0] as String
                        val bindArgs = if (args.size > 1 && args[1] != null) {
                            @Suppress("UNCHECKED_CAST")
                            args[1] as Array<out Any?>
                        } else {
                            emptyArray()
                        }
                        query(sql, bindArgs)
                    }
                    "isOpen" -> true
                    else -> null
                }
            } as SupportSQLiteDatabase

        private fun assertUniqueActiveCategoryKeys() {
            val activeKeys = categories
                .filter { it["deletedAt"] == null }
                .mapNotNull { it["externalKey"] as? String }
            assertEquals("Duplicate active externalKey detected in categories: $activeKeys", activeKeys.size, activeKeys.toSet().size)
        }

        private fun execSQL(sql: String, bindArgs: Array<out Any?>) {
            val trimmed = sql.trim().replace(Regex("\\s+"), " ")
            if (trimmed.equals("DROP INDEX IF EXISTS `index_owed_linkedTransactionId`", ignoreCase = true)) {
                uniqueIndices -= "index_owed_linkedTransactionId"
                indices -= "index_owed_linkedTransactionId"
                return
            }
            if (trimmed.equals("CREATE INDEX IF NOT EXISTS `index_owed_linkedTransactionId` ON `owed` (`linkedTransactionId`)", ignoreCase = true)) {
                indices += "index_owed_linkedTransactionId"
                return
            }
            if (trimmed.equals("DROP INDEX IF EXISTS `index_settlement_allocations_settlementTransactionId_owedId`", ignoreCase = true)) {
                uniqueIndices -= "index_settlement_allocations_settlementTransactionId_owedId"
                indices -= "index_settlement_allocations_settlementTransactionId_owedId"
                return
            }
            if (trimmed.equals("CREATE INDEX IF NOT EXISTS `index_settlement_allocations_settlementTransactionId_owedId` ON `settlement_allocations` (`settlementTransactionId`, `owedId`)", ignoreCase = true)) {
                indices += "index_settlement_allocations_settlementTransactionId_owedId"
                return
            }
            if (trimmed.startsWith("INSERT INTO `categories`")) {
                val newId = nextCatId++
                categories += mutableMapOf(
                    "id" to newId,
                    "name" to bindArgs[0],
                    "isIncomeCategory" to bindArgs[1],
                    "isSystemFallback" to bindArgs[2],
                    "isSystemCategory" to bindArgs[3],
                    "isDisabled" to 0,
                    "recordAsIncome" to bindArgs[4],
                    "externalKey" to null,
                    "syncId" to bindArgs[5],
                    "syncStatus" to "PENDING_CREATE",
                    "updatedAt" to bindArgs[6],
                    "serverUpdatedAt" to null,
                    "deletedAt" to null,
                )
                assertUniqueActiveCategoryKeys()
                return
            }
            if (trimmed.startsWith("UPDATE `transactions` SET `categoryId` = ?")) {
                val targetId = bindArgs[0] as Long
                val now = bindArgs[1] as Long
                val txId = bindArgs[2] as Long
                val row = transactions.first { it["id"] == txId }
                row["categoryId"] = targetId
                row["updatedAt"] = now
                if (row["syncStatus"] != "PENDING_CREATE") row["syncStatus"] = "PENDING_UPDATE"
                return
            }
            if (trimmed.startsWith("UPDATE `budgets` SET `deletedAt` = ?")) {
                val now = bindArgs[0] as Long
                val bId = bindArgs[2] as Long
                val row = budgets.first { it["id"] == bId }
                row["deletedAt"] = now
                row["updatedAt"] = bindArgs[1]
                row["syncStatus"] = "PENDING_DELETE"
                return
            }
            if (trimmed.startsWith("DELETE FROM `budgets` WHERE `id` = ?")) {
                val bId = bindArgs[0] as Long
                budgets.removeAll { it["id"] == bId }
                return
            }
            if (trimmed.startsWith("UPDATE `budgets` SET `categoryId` = ?")) {
                val targetId = bindArgs[0] as Long
                val now = bindArgs[1] as Long
                val bId = bindArgs[2] as Long
                val row = budgets.first { it["id"] == bId }
                row["categoryId"] = targetId
                row["updatedAt"] = now
                if (row["syncStatus"] != "PENDING_CREATE") row["syncStatus"] = "PENDING_UPDATE"
                return
            }
            if (trimmed.startsWith("UPDATE `recurring_transactions` SET `categoryId` = ?")) {
                val targetId = bindArgs[0] as Long
                val now = bindArgs[1] as Long
                val recId = bindArgs[2] as Long
                val row = recurring.first { it["id"] == recId }
                row["categoryId"] = targetId
                row["updatedAt"] = now
                if (row["syncStatus"] != "PENDING_CREATE") row["syncStatus"] = "PENDING_UPDATE"
                return
            }
            if (trimmed.startsWith("UPDATE `merchant_rules` SET `categoryId` = ?")) {
                val targetId = bindArgs[0] as Long
                val now = bindArgs[1] as Long
                val merchant = bindArgs[2] as String
                val row = merchantRules.first { it["normalizedMerchant"] == merchant }
                row["categoryId"] = targetId
                row["updatedAt"] = now
                if (row["syncStatus"] != "PENDING_CREATE") row["syncStatus"] = "PENDING_UPDATE"
                return
            }
            if (trimmed == "UPDATE `categories` SET `externalKey` = NULL WHERE `id` = ?") {
                val id = bindArgs[0] as Long
                categories.first { it["id"] == id }["externalKey"] = null
                return
            }
            if (trimmed.startsWith("UPDATE `categories` SET `deletedAt` = ?, `updatedAt` = ?, `syncStatus` = 'PENDING_DELETE', `externalKey` = NULL")) {
                val id = bindArgs[2] as Long
                val row = categories.first { it["id"] == id }
                row["deletedAt"] = bindArgs[0]
                row["updatedAt"] = bindArgs[1]
                row["syncStatus"] = "PENDING_DELETE"
                row["externalKey"] = null
                return
            }
            if (trimmed.startsWith("UPDATE `categories` SET `name` = ?, `externalKey` = ?,")) {
                val id = bindArgs[6] as Long
                val row = categories.first { it["id"] == id }
                row["name"] = bindArgs[0]
                row["externalKey"] = bindArgs[1]
                row["isSystemFallback"] = bindArgs[2]
                row["isSystemCategory"] = bindArgs[3]
                row["recordAsIncome"] = bindArgs[4]
                row["isDisabled"] = 0
                row["deletedAt"] = null
                row["updatedAt"] = bindArgs[5]
                if (row["syncStatus"] != "PENDING_CREATE") row["syncStatus"] = "PENDING_UPDATE"
                assertUniqueActiveCategoryKeys()
                return
            }
            error("Unexpected SQL in MIGRATION_26_27 test: $trimmed")
        }

        private fun createCursor(colNames: List<String>, data: List<List<Any?>>): Cursor {
            var pos = -1
            return Proxy.newProxyInstance(
                Cursor::class.java.classLoader,
                arrayOf(Cursor::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "getCount" -> data.size
                    "getColumnNames" -> colNames.toTypedArray()
                    "getColumnIndex" -> colNames.indexOf(args[0] as String)
                    "moveToNext" -> { pos += 1; pos < data.size }
                    "moveToFirst" -> { pos = if (data.isNotEmpty()) 0 else -1; data.isNotEmpty() }
                    "getString" -> data[pos][args[0] as Int]?.toString()
                    "getInt" -> (data[pos][args[0] as Int] as Number).toInt()
                    "getLong" -> (data[pos][args[0] as Int] as Number).toLong()
                    "isNull" -> data[pos][args[0] as Int] == null
                    "close" -> Unit
                    else -> null
                }
            } as Cursor
        }

        private fun query(sql: String, bindArgs: Array<out Any?>): Cursor {
            val trimmed = sql.trim().replace(Regex("\\s+"), " ")
            return when {
                trimmed.startsWith("SELECT `id`, `name`, `isIncomeCategory`, `isSystemFallback`, `isSystemCategory`, `externalKey`, `deletedAt` FROM `categories`") ->
                    createCursor(
                        listOf("id", "name", "isIncomeCategory", "isSystemFallback", "isSystemCategory", "externalKey", "deletedAt"),
                        categories.sortedBy { it["id"] as Long }.map {
                            listOf(it["id"], it["name"], it["isIncomeCategory"], it["isSystemFallback"], it["isSystemCategory"], it["externalKey"], it["deletedAt"])
                        },
                    )
                trimmed == "SELECT `id` FROM `categories` WHERE `syncId` = ? LIMIT 1" -> {
                    val syncId = bindArgs[0] as String
                    createCursor(listOf("id"), categories.filter { it["syncId"] == syncId }.take(1).map { listOf(it["id"]) })
                }
                trimmed.startsWith("SELECT `id`, `categoryId`, `type`, `description` FROM `transactions`") ->
                    createCursor(
                        listOf("id", "categoryId", "type", "description"),
                        transactions.filter { it["deletedAt"] == null && it["type"] != "TRANSFER" && (it["categoryId"] as Long) > 0L }
                            .map { listOf(it["id"], it["categoryId"], it["type"], it["description"]) },
                    )
                trimmed.startsWith("SELECT `id`, `categoryId`, `monthKey`, `serverUpdatedAt` FROM `budgets`") ->
                    createCursor(
                        listOf("id", "categoryId", "monthKey", "serverUpdatedAt"),
                        budgets.filter { it["deletedAt"] == null }.sortedBy { it["id"] as Long }
                            .map { listOf(it["id"], it["categoryId"], it["monthKey"], it["serverUpdatedAt"]) },
                    )
                trimmed.startsWith("SELECT `id`, `categoryId`, `type`, `description` FROM `recurring_transactions`") ->
                    createCursor(
                        listOf("id", "categoryId", "type", "description"),
                        recurring.filter { it["deletedAt"] == null && it["type"] != "TRANSFER" && (it["categoryId"] as Long) > 0L }
                            .map { listOf(it["id"], it["categoryId"], it["type"], it["description"]) },
                    )
                trimmed.startsWith("SELECT `normalizedMerchant`, `categoryId`, `defaultType` FROM `merchant_rules`") ->
                    createCursor(
                        listOf("normalizedMerchant", "categoryId", "defaultType"),
                        merchantRules.filter { it["deletedAt"] == null && it["defaultType"] != "TRANSFER" && (it["categoryId"] as Long) > 0L }
                            .map { listOf(it["normalizedMerchant"], it["categoryId"], it["defaultType"]) },
                    )
                else -> error("Unexpected query in MIGRATION_26_27 test: $trimmed")
            }
        }
    }
}
