package com.spendtrack.app.data.local

import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.sync.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * TEST-08 real SQLite Room upgrade matrix on disposable lab tier only.
 *
 * Authentic exported schemas exist for versions 25..29 only; versions 1..24 remain explicitly
 * documented as MISSING_ORIGIN and are not fabricated here.
 */
@RunWith(AndroidJUnit4::class)
class HistoricalRoomUpgradeMatrixTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private val allMigrations: Array<Migration> = arrayOf(
        DatabaseProvider.MIGRATION_25_26,
        DatabaseProvider.MIGRATION_26_27,
        DatabaseProvider.MIGRATION_27_28,
        DatabaseProvider.MIGRATION_28_29,
    )

    @Test
    fun adjacentAndDirectPathsFromAuthenticExports25To29_preserveIntegrityTotalsAndTwoReopens() = runBlocking {
        val paths = listOf(
            listOf(25, 26),
            listOf(26, 27),
            listOf(27, 28),
            listOf(28, 29),
            listOf(25, 29),
            listOf(26, 29),
            listOf(27, 29),
        )
        for ((from, to) in paths) {
            val dbName = "test08-${from}-to-${to}-${UUID.randomUUID()}.db"
            try {
                createAuthenticSeededDatabase(dbName, from)
                if (to == 29) {
                    val room = openAtCurrentSchema(dbName)
                    try {
                        assertEquals("path $from->$to version", 29, room.openHelper.writableDatabase.version)
                        verifyIntegrityAndCoreTotals(room, from)
                        val beforeWriteBal = room.accounts().getById(1L)!!.balancePaise
                        // Post-write inverse check on upgraded DB (v25->29 and others).
                        val repo = FinanceRepository(room)
                        val foodCat = room.categories().getByName("Food and Dining") ?: room.categories().getById(1L)!!
                        val newTxId = repo.addTransaction(
                            TransactionEntity(
                                dateEpochDay = 20_805L,
                                description = "Post-upgrade probe",
                                amountPaise = 250L,
                                categoryId = foodCat.id,
                                accountId = 1L,
                                type = TransactionType.EXPENSE,
                            ),
                        )
                        assertEquals(beforeWriteBal - 250L, room.accounts().getById(1L)!!.balancePaise)
                        repo.deleteTransaction(newTxId)
                        assertEquals(beforeWriteBal, room.accounts().getById(1L)!!.balancePaise)

                        // Portable v1 round-trip export works cleanly on upgraded DB.
                        val exportedJson = JSONObject(BackupRepository(room).export())
                        assertEquals("spendtrack-backup", exportedJson.getString("format"))
                        assertEquals(1, exportedJson.getInt("version"))
                    } finally {
                        room.close()
                    }
                    // Two explicit reopens verifying exact schema version, integrity, and balance.
                    repeat(2) {
                        val reopened = openAtCurrentSchema(dbName)
                        try {
                            assertEquals(29, reopened.openHelper.writableDatabase.version)
                            verifyIntegrityAndCoreTotals(reopened, from)
                        } finally {
                            reopened.close()
                        }
                    }
                } else {
                    val stepMigration = allMigrations.single { it.startVersion == from && it.endVersion == to }
                    applySingleMigration(dbName, from, to, stepMigration)
                    // Reopen twice at intermediate version verifying PRAGMA integrity_check.
                    repeat(2) {
                        val helper = openRawHelper(dbName, to)
                        helper.use { h ->
                            val raw = h.writableDatabase
                            assertEquals(to, raw.version)
                            assertIntegrityOk(raw)
                            raw.query("SELECT balancePaise FROM accounts WHERE id = 1").use { c ->
                                assertTrue(c.moveToFirst())
                                assertEquals(50_000L, c.getLong(0))
                            }
                        }
                    }
                }
            } finally {
                context.deleteDatabase(dbName)
            }
        }
    }

    @Test
    fun interruptedMigration26To27_preservesVersion26AndSucceedsOnRetry() = runBlocking {
        val dbName = "test08-interrupt-${UUID.randomUUID()}.db"
        try {
            createAuthenticSeededDatabase(dbName, 26)
            openRawHelper(dbName, 26).use { h ->
                // Inject trigger aborting migration when legacy Food category is soft-deleted.
                h.writableDatabase.execSQL(
                    """
                    CREATE TRIGGER abort_mig_26_27 BEFORE UPDATE ON categories
                    BEGIN SELECT RAISE(ABORT, 'test08_injected_abort'); END;
                    """.trimIndent(),
                )
            }
            val failed = runCatching {
                val room = openAtCurrentSchema(dbName)
                try {
                    room.openHelper.writableDatabase.version
                } finally {
                    room.close()
                }
            }
            assertTrue("Injected abort must fail migration", failed.isFailure)

            // Verify DB stayed safely at version 26 with original account & Food category intact.
            openRawHelper(dbName, 26).use { h ->
                val raw = h.writableDatabase
                assertEquals(26, raw.version)
                assertIntegrityOk(raw)
                raw.query("SELECT balancePaise FROM accounts WHERE id = 1").use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals(50_000L, c.getLong(0))
                }
                raw.execSQL("DROP TRIGGER abort_mig_26_27")
            }

            // Retry migration cleanly to 29 and reopen twice.
            repeat(2) {
                val room = openAtCurrentSchema(dbName)
                try {
                    assertEquals(29, room.openHelper.writableDatabase.version)
                    verifyIntegrityAndCoreTotals(room, 26)
                } finally {
                    room.close()
                }
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun ir20_realSqliteMigration26To29_preservesOrRemapsPendingDraftCategoryReference() = runBlocking {
        val dbName = "test08-ir20-${UUID.randomUUID()}.db"
        try {
            createAuthenticSeededDatabase(dbName, 26)
            val room = openAtCurrentSchema(dbName)
            try {
                val dining = requireNotNull(room.categories().getByName("Food and Dining"))
                val draft = requireNotNull(room.pendingTransactions().getById(50L))
                assertEquals(
                    "IR-20 real SQLite 26->29: pending draft suggestedCategoryId stayed ${draft.suggestedCategoryId} instead of canonical ${dining.id}",
                    dining.id,
                    draft.suggestedCategoryId,
                )
            } finally {
                room.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun f20_realSqliteStarterSeeding_characterizesEmptyCustomAndDeletedDefaults() = runBlocking {
        val dbName = "test08-f20-${UUID.randomUUID()}.db"
        try {
            val room = Room.databaseBuilder(context, SpendTrackDatabase::class.java, dbName).build()
            try {
                val repo = FinanceRepository(room)
                repo.ensureStarterData()
                repo.ensureStarterData()
                assertEquals(19, room.categories().count())

                // Delete default Shopping -> must NOT be resurrected on startup.
                val shopping = room.categories().observeAll().first().single { it.externalKey == "default_expense_shopping" }
                room.categories().update(shopping.copy(deletedAt = 999L, syncStatus = SyncStatus.PENDING_DELETE))
                repo.ensureStarterData()
                assertFalse(room.categories().observeAll().first().any { it.externalKey == "default_expense_shopping" })
            } finally {
                room.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    private fun openAtCurrentSchema(dbName: String): SpendTrackDatabase =
        Room.databaseBuilder(context, SpendTrackDatabase::class.java, dbName)
            .addMigrations(*allMigrations)
            .build()

    private fun openRawHelper(dbName: String, expectedVersion: Int): SupportSQLiteOpenHelper =
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(expectedVersion) {
                    override fun onCreate(db: SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        error("Unexpected raw upgrade $oldVersion->$newVersion")
                    }
                })
                .build(),
        )

    private fun applySingleMigration(dbName: String, from: Int, to: Int, migration: Migration) {
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(to) {
                    override fun onCreate(db: SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        assertEquals(from, oldVersion)
                        assertEquals(to, newVersion)
                        migration.migrate(db)
                    }
                })
                .build(),
        ).use { assertEquals(to, it.writableDatabase.version) }
    }

    private suspend fun verifyIntegrityAndCoreTotals(room: SpendTrackDatabase, originVersion: Int) {
        assertIntegrityOk(room.openHelper.writableDatabase)
        val bank = requireNotNull(room.accounts().getById(1L))
        assertEquals(50_000L, bank.balancePaise)
        val tx = requireNotNull(room.transactions().getById(100L))
        assertEquals(1_250L, tx.amountPaise)
        if (originVersion >= 26) {
            assertEquals("tx-seed-100", tx.syncId)
        }
        if (originVersion <= 26) {
            assertEquals(StandardCategories.ALL.size, room.categories().count())
        } else {
            assertTrue(room.categories().count() >= 1)
        }
    }

    private fun assertIntegrityOk(raw: SupportSQLiteDatabase) {
        raw.query("PRAGMA integrity_check").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("ok", c.getString(0))
        }
    }

    private fun createAuthenticSeededDatabase(dbName: String, version: Int) {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    val schema = instrumentation.context.assets
                        .open("${SpendTrackDatabase::class.java.name}/$version.json")
                        .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
                    val entities = schema.getJSONArray("entities")
                    repeat(entities.length()) { idx ->
                        val e = entities.getJSONObject(idx)
                        val t = e.getString("tableName")
                        db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", t))
                        e.optJSONArray("indices")?.let { indices ->
                            repeat(indices.length()) { p ->
                                db.execSQL(indices.getJSONObject(p).getString("createSql").replace("\${TABLE_NAME}", t))
                            }
                        }
                    }
                    schema.getJSONArray("setupQueries").let { q ->
                        repeat(q.length()) { db.execSQL(q.getString(it)) }
                    }
                    seedRows(db, version)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    error("Unexpected onUpgrade during seed")
                }
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(config).use {
            assertEquals(version, it.writableDatabase.version)
        }
    }

    private fun seedRows(db: SupportSQLiteDatabase, version: Int) {
        if (version == 25) {
            db.execSQL("INSERT INTO accounts (id, name, bank, maskedNumber, balancePaise, isCreditCard, minimumBalancePaise, interestRateBps, interestCalculationMethod, interestCreditFrequency, interestRateSchedule, isSliceAtom) VALUES (1, 'Seed Bank', 'HDFC', '0001', 50000, 0, 0, 0, 'DAILY', 'QUARTERLY', '', 0)")
            db.execSQL("INSERT INTO categories (id, name, isIncomeCategory, isSystemFallback, isSystemCategory, isDisabled, recordAsIncome) VALUES (1, 'Food', 0, 0, 0, 0, 1)")
            db.execSQL("INSERT INTO transactions (id, dateEpochDay, description, amountPaise, categoryId, accountId, type, isShared, sharedWith, isExcludedFromReports, isLoanRepayment, splitDetails, recordAsIncome, keepInAccountBalance, isStatementVerified, isSettlementRoundoff, affectsWalletBalance) VALUES (100, 20800, 'Seed Meal', 1250, 1, 1, 'EXPENSE', 0, '', 0, 0, '', 1, 1, 0, 0, 1)")
            db.execSQL("INSERT INTO pending_transactions (id, rawTitle, rawText, sourcePackage, postedAt, amount, type, merchantName, matchedAccountId, suggestedCategoryId, status, createdAt, sourceChannels, sourceCount, isUserEdited) VALUES (50, 'HDFC', 'Rs 300 at Swiggy', 'com.google.android.apps.messaging', 1796700000000, 30000, 'EXPENSE', 'Swiggy', 1, 1, 'PENDING', 1796700000000, 'SMS_NOTIFICATION', 1, 0)")
            return
        }
        db.execSQL("INSERT INTO accounts (id, name, bank, maskedNumber, balancePaise, isCreditCard, minimumBalancePaise, interestRateBps, interestCalculationMethod, interestCreditFrequency, interestRateSchedule, isSliceAtom, syncId, syncStatus, updatedAt) VALUES (1, 'Seed Bank', 'HDFC', '0001', 50000, 0, 0, 0, 'DAILY', 'QUARTERLY', '', 0, 'acc-seed-1', 'SYNCED', 10)")
        db.execSQL("INSERT INTO categories (id, name, isIncomeCategory, isSystemFallback, isSystemCategory, isDisabled, recordAsIncome, syncId, syncStatus, updatedAt) VALUES (1, 'Food', 0, 0, 0, 0, 1, 'cat-seed-1', 'SYNCED', 10)")
        db.execSQL("INSERT INTO transactions (id, dateEpochDay, description, amountPaise, categoryId, accountId, type, isShared, sharedWith, isExcludedFromReports, isLoanRepayment, splitDetails, recordAsIncome, keepInAccountBalance, isStatementVerified, isSettlementRoundoff, affectsWalletBalance, syncId, syncStatus, updatedAt) VALUES (100, 20800, 'Seed Meal', 1250, 1, 1, 'EXPENSE', 0, '', 0, 0, '', 1, 1, 0, 0, 1, 'tx-seed-100', 'SYNCED', 10)")
        db.execSQL("INSERT INTO pending_transactions (id, rawTitle, rawText, sourcePackage, postedAt, amount, type, merchantName, matchedAccountId, suggestedCategoryId, status, createdAt, sourceChannels, sourceCount, isUserEdited) VALUES (50, 'HDFC', 'Rs 300 at Swiggy', 'com.google.android.apps.messaging', 1796700000000, 30000, 'EXPENSE', 'Swiggy', 1, 1, 'PENDING', 1796700000000, 'SMS_NOTIFICATION', 1, 0)")
    }
}
