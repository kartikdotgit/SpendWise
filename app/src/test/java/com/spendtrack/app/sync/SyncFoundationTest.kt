package com.spendtrack.app.sync

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.SpendTrackConverters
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
    fun smartDelete_hardDeletesUnsyncedAndSoftDeletesSynced() = runBlocking {
        val mutatedTables = mutableListOf<String>()
        SyncCoordinatorProvider.set(object : SyncCoordinator {
            override fun onLocalMutation(table: String) {
                mutatedTables += table
            }
            override fun requestImmediateSync() = Unit
            override fun isEnabled(): Boolean = true
        })

        // 1. Unsynced row (serverUpdatedAt == null) -> hard delete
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

        // 2. Synced row (serverUpdatedAt != null) -> soft delete tombstone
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

        // 3. Local update transitions SYNCED -> PENDING_UPDATE and leaves PENDING_CREATE intact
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
        assertEquals(listOf(SyncTables.TRANSACTIONS, SyncTables.TRANSACTIONS, SyncTables.TRANSACTIONS, SyncTables.TRANSACTIONS), mutatedTables)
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
        assertEquals("default_expense_food", categories.first { it["id"] == 1L }["externalKey"])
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
        assertEquals("default_expense_food", expenseFood)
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
        assertEquals("default_expense_food", cats.first { it["id"] == 1L }["externalKey"])
        assertNull(cats.first { it["id"] == 5L }["externalKey"])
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
}
