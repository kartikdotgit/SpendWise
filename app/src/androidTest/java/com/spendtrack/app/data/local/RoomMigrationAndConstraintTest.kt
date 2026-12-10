package com.spendtrack.app.data.local

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.sync.SyncStatus
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomMigrationAndConstraintTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun migrationsOpenVersion26DataWithCurrentRoomSchema() = runBlocking {
        withMigratedDatabase { db ->
            assertEquals(StandardCategories.ALL.size, db.categories().count())
            assertNull(db.categories().getByName("Food"))
            val dining = requireNotNull(db.categories().getByName("Food and Dining"))
            assertEquals(dining.id, db.merchantRules().getByMerchant("test cafe")?.categoryId)
        }
    }

    @Test
    fun migratedPeopleAllowReinsertionAndRevivalBesideTombstones() = runBlocking {
        withMigratedDatabase { db ->
            val people = db.people()
            val original = requireNotNull(people.getByNormalizedName("test person"))
            val tombstone = original.copy(deletedAt = DELETED_AT, syncStatus = SyncStatus.PENDING_DELETE)
            people.update(tombstone)
            assertNull(people.getByNormalizedName(original.normalizedName))

            val replacement = PersonEntity(name = original.name, normalizedName = original.normalizedName)
            val replacementId = people.insert(replacement)
            assertEquals(replacementId, people.getByNormalizedName(original.normalizedName)?.id)
            assertEquals(DELETED_AT, db.syncQueries().getPersonBySyncId(original.syncId)?.deletedAt)

            people.update(replacement.copy(id = replacementId, deletedAt = DELETED_AT))
            people.update(original)
            assertEquals(original.id, people.getByNormalizedName(original.normalizedName)?.id)
            assertEquals(DELETED_AT, db.syncQueries().getPersonBySyncId(replacement.syncId)?.deletedAt)
        }
    }

    @Test
    fun migratedOccurrencesAllowReinsertionAndRevivalBesideTombstones() = runBlocking {
        withMigratedDatabase { db ->
            val occurrences = db.recurringOccurrences()
            val original = occurrences.forSchedule(1L).single()
            val tombstone = original.copy(deletedAt = DELETED_AT, syncStatus = SyncStatus.PENDING_DELETE)
            occurrences.update(tombstone)
            assertFalse(occurrences.hasOccurrence(original.scheduleId, original.occurrenceEpochDay))

            val replacement = RecurringOccurrenceEntity(
                scheduleId = original.scheduleId,
                occurrenceEpochDay = original.occurrenceEpochDay,
                transactionId = 12L,
            )
            val replacementId = occurrences.insert(replacement)
            assertEquals(replacementId, occurrences.forSchedule(original.scheduleId).single().id)
            assertEquals(DELETED_AT, db.syncQueries().getRecurringOccurrenceBySyncId(original.syncId)?.deletedAt)

            occurrences.update(replacement.copy(id = replacementId, deletedAt = DELETED_AT))
            occurrences.update(original)
            assertEquals(original.id, occurrences.forSchedule(original.scheduleId).single().id)
            assertEquals(DELETED_AT, db.syncQueries().getRecurringOccurrenceBySyncId(replacement.syncId)?.deletedAt)
        }
    }

    @Test
    fun updatingRecordAsIncomePreservesMilliseconds() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, SpendTrackDatabase::class.java).build()
        try {
            val transactions = db.transactions()
            val id = transactions.insert(
                TransactionEntity(
                    dateEpochDay = 20_800L,
                    description = "Test income",
                    amountPaise = 1_000L,
                    categoryId = 1L,
                    accountId = 1L,
                    type = TransactionType.INCOME,
                    recordAsIncome = true,
                    updatedAt = UPDATE_TIMESTAMP - 1_000L,
                    syncStatus = SyncStatus.SYNCED,
                )
            )

            transactions.updateRecordAsIncomeForCategory(1L, false, UPDATE_TIMESTAMP)

            val updated = requireNotNull(transactions.getById(id))
            assertFalse(updated.recordAsIncome)
            assertEquals(UPDATE_TIMESTAMP, updated.updatedAt)
            assertEquals(SyncStatus.PENDING_UPDATE, updated.syncStatus)
        } finally {
            db.close()
        }
    }

    private suspend fun withMigratedDatabase(test: suspend (SpendTrackDatabase) -> Unit) {
        val name = "phase6-migration-${UUID.randomUUID()}.db"
        try {
            val config = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(26) {
                    override fun onCreate(db: SupportSQLiteDatabase) = createVersion26(db)

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        error("Expected Room to migrate the version 26 fixture")
                    }
                })
                .build()
            FrameworkSQLiteOpenHelperFactory().create(config).use { helper ->
                assertEquals(26, helper.writableDatabase.version)
            }
            val db = Room.databaseBuilder(context, SpendTrackDatabase::class.java, name)
                .addMigrations(
                    DatabaseProvider.MIGRATION_26_27,
                    DatabaseProvider.MIGRATION_27_28,
                    DatabaseProvider.MIGRATION_28_29,
                )
                .build()
            try {
                // Opening forces Room to validate the migrated schema against its generated schema.
                assertEquals(29, db.openHelper.writableDatabase.version)
                test(db)
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun createVersion26(db: SupportSQLiteDatabase) {
        val schema = instrumentation.context.assets
            .open("${SpendTrackDatabase::class.java.name}/26.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val entities = schema.getJSONArray("entities")
        repeat(entities.length()) { index ->
            val entity = entities.getJSONObject(index)
            val tableName = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                repeat(indices.length()) { indexPosition ->
                    db.execSQL(indices.getJSONObject(indexPosition).getString("createSql").replace("\${TABLE_NAME}", tableName))
                }
            }
        }
        val setupQueries = schema.getJSONArray("setupQueries")
        repeat(setupQueries.length()) { db.execSQL(setupQueries.getString(it)) }

        db.execSQL(
            """
            INSERT INTO categories
                (id, name, isIncomeCategory, isSystemFallback, isSystemCategory, isDisabled, recordAsIncome,
                 syncId, syncStatus, updatedAt)
            VALUES (1, 'Food', 0, 0, 0, 0, 1, 'test-legacy-food', 'SYNCED', 1)
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO merchant_rules
                (normalizedMerchant, categoryId, defaultType, matchCount, lastUpdatedAt, syncId, syncStatus, updatedAt)
            VALUES ('test cafe', 1, 'EXPENSE', 1, 1, 'test-merchant-rule', 'SYNCED', 1)
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO people (name, normalizedName, isActive, syncId, syncStatus, updatedAt)
            VALUES ('Test Person', 'test person', 1, 'test-person', 'SYNCED', 1)
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO recurring_occurrences
                (scheduleId, occurrenceEpochDay, transactionId, syncId, syncStatus, updatedAt)
            VALUES (1, 20800, 11, 'test-occurrence', 'SYNCED', 1)
            """.trimIndent()
        )
    }

    private companion object {
        const val DELETED_AT = 1_800_000_000_123L
        const val UPDATE_TIMESTAMP = 1_800_000_001_456L
    }
}
