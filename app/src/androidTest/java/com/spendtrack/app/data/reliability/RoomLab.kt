package com.spendtrack.app.data.reliability

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.database.Cursor
import android.os.Bundle
import android.util.Log
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.sync.*
import com.spendtrack.app.testutil.MoneyOracle
import com.spendtrack.app.testutil.Paise
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.Executor
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail

internal fun report(value: String) {
    Log.i("SpendWiseTEST03", value)
    InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("test03", value) })
}

internal val day = LocalDate.of(2026, 11, 5).toEpochDay()

// No DatabaseProvider, app DB name, sync scheduler or credentials. Refuse ordinary installations.
internal fun roomTest(
    token: String = UUID.randomUUID().toString(),
    resume: Boolean = false,
    test: suspend RoomLab.() -> Unit,
) = runBlocking<Unit> {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    check(context.packageName == "com.spendtrack.app.cloud")
    check(context.applicationContext.javaClass == Application::class.java)
    check(context.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_DENIED)
    check(BuildConfig.SUPABASE_URL.isBlank() && BuildConfig.SUPABASE_ANON_KEY.isBlank())
    check(SyncCoordinatorProvider.get() === NoOpSyncCoordinator)
    require(UUID.fromString(token).toString() == token)
    val name = "test03-$token.db"
    check(context.getDatabasePath(name).exists() == resume)
    try {
        RoomLab(name).use { lab ->
            if (!resume) lab.seed()
            lab.test()
        }
    } finally {
        SyncCoordinatorProvider.reset()
        context.deleteDatabase(name)
    }
}

internal class RoomLab(private val name: String) : AutoCloseable {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    val oracle = MoneyOracle(Paise(bank = 10_000, cardDebt = 10_000))
    var db = open()
        private set
    val repo get() = FinanceRepository(db)

    fun open(onReceiptLookup: (() -> Unit)? = null, onBegin: (() -> Unit)? = null): SpendTrackDatabase {
        val builder = Room.databaseBuilder(context, SpendTrackDatabase::class.java, name)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
        if (onBegin != null || onReceiptLookup != null) {
            builder.setQueryCallback({ sql, _ ->
                if (sql.startsWith("BEGIN ")) onBegin?.invoke()
                if (sql.startsWith("SELECT * FROM transactions WHERE syncId =")) onReceiptLookup?.invoke()
            }, Executor { it.run() })
        }
        return builder.build().also {
            check(it.openHelper.writableDatabase.version == 29)
            check(it.openHelper.writableDatabase.isWriteAheadLoggingEnabled)
        }
    }

    override fun close() = db.close()

    suspend fun seed() = db.withTransaction {
        db.accounts().insert(AccountEntity(id = 1, name = "Bank", balancePaise = 10_000))
        db.accounts().insert(AccountEntity(id = 2, name = "Card", balancePaise = 10_000,
            isCreditCard = true, statementCycleDay = 1))
        db.categories().insertAll(StandardCategories.ALL.map {
            CategoryEntity(name = it.name, externalKey = it.externalKey, isIncomeCategory = it.isIncomeCategory,
                isSystemCategory = it.isSystemCategory, isSystemFallback = it.isSystemFallback,
                recordAsIncome = it.recordAsIncome)
        })
        db.syncMetadata().upsert(SyncMetadataEntity(SyncTables.ACCOUNTS, 1234))
    }

    suspend fun expense(amount: Long) = TransactionEntity(
        dateEpochDay = day, description = "Dinner", amountPaise = amount, accountId = 1,
        categoryId = db.categories().getAll().single { it.externalKey == "default_expense_food_dining" }.id,
    )

    fun transfer() = TransactionEntity(
        dateEpochDay = day, description = "Transfer", amountPaise = 700, accountId = 1,
        type = TransactionType.TRANSFER, categoryId = 0, destinationAccountId = 2,
    )

    suspend fun dinner(): Long {
        val id = repo.addTransaction(expense(6_000).copy(isShared = true, mySharePaise = 2_000, sharedWith = "Ava"))
        oracle.post("dinner", Paise.sharedExpense(6_000, 2_000, 4_000))
        val owed = db.owed().getBySourceTransactionId(id).single()
        assertEquals(4_000L, owed.originalAmountPaise)
        checkMoney()
        return owed.id
    }

    suspend fun collect(owed: Long) = repo.settleOwed(owed, 2_000, 1, day + 1)

    suspend fun checkMoney() {
        val expected = oracle.snapshot.totals
        assertEquals(expected.bank, db.accounts().getById(1)!!.balancePaise)
        assertEquals(expected.cardDebt, db.accounts().getById(2)!!.balancePaise)
        val net = db.owed().getAll().fold(0L) { total, row ->
            if (row.direction == OwedDirection.OWED_TO_ME) Math.addExact(total, row.amountPaise)
            else Math.subtractExact(total, row.amountPaise)
        }
        assertEquals(expected.due, net)
    }

    // The synchronous callback follows the DAO write on the Room transaction thread.
    fun onWrite(block: (String) -> Unit) {
        SyncCoordinatorProvider.set(object : SyncCoordinator by NoOpSyncCoordinator {
            override fun onLocalMutation(table: String) = block(table)
        })
    }

    fun reopen(expected: Snapshot) {
        assertSnapshotEquals("reopen.pre", expected, db.snapshot())
        close()
        check(context.getDatabasePath(name).isFile)
        db = open()
        assertSnapshotEquals("reopen.post", expected, db.snapshot())
        report("reopened ${expected.digest()}")
    }
}

// Call at quiescent boundaries or with the writer held at a barrier. Capture unfiltered rows,
// including nulls, types, tombstones, sync stamps, cursors and the AUTOINCREMENT high-water marks.
internal data class Snapshot(val tables: Map<String, String>) {
    fun digest() = MessageDigest.getInstance("SHA-256").digest(tables.toString().toByteArray())
        .joinToString("") { "%02x".format(it) }
}

internal data class SnapshotDiff(
    val table: String,
    val rowIndex: Int,
    val field: String,
    val expectedDigest: String,
    val actualDigest: String,
)

internal fun findFirstSnapshotDifference(
    expected: Snapshot,
    actual: Snapshot,
    excludedTables: Set<String> = emptySet(),
): SnapshotDiff? {
    val expDigest = expected.digest()
    val actDigest = actual.digest()
    val allTables = (expected.tables.keys + actual.tables.keys - excludedTables).sorted()
    for (table in allTables) {
        val expRaw = expected.tables[table]
            ?: return SnapshotDiff(table, -1, "<missing_expected_table>", expDigest, actDigest)
        val actRaw = actual.tables[table]
            ?: return SnapshotDiff(table, -1, "<missing_actual_table>", expDigest, actDigest)
        if (expRaw == actRaw) continue
        val expRows = JSONArray(expRaw)
        val actRows = JSONArray(actRaw)
        val cols = expRows.getJSONArray(0)
        val maxRows = maxOf(expRows.length(), actRows.length())
        for (r in 1 until maxRows) {
            if (r >= expRows.length()) {
                return SnapshotDiff(table, r - 1, "<added_row>", expDigest, actDigest)
            }
            if (r >= actRows.length()) {
                return SnapshotDiff(table, r - 1, "<removed_row>", expDigest, actDigest)
            }
            val expRow = expRows.getJSONArray(r)
            val actRow = actRows.getJSONArray(r)
            for (c in 0 until cols.length()) {
                val tIdx = 2 * c
                val vIdx = tIdx + 1
                if (tIdx + 1 >= expRow.length() || tIdx + 1 >= actRow.length()) {
                    return SnapshotDiff(table, r - 1, cols.optString(c, "col[$c]"), expDigest, actDigest)
                }
                if (expRow.getInt(tIdx) != actRow.getInt(tIdx) ||
                    expRow.optString(vIdx) != actRow.optString(vIdx)
                ) {
                    return SnapshotDiff(table, r - 1, cols.optString(c, "col[$c]"), expDigest, actDigest)
                }
            }
            return SnapshotDiff(table, r - 1, "<row_shape_mismatch>", expDigest, actDigest)
        }
        return SnapshotDiff(table, -1, "<table_header_mismatch>", expDigest, actDigest)
    }
    return null
}

internal fun assertSnapshotEquals(
    label: String,
    expected: Snapshot,
    actual: Snapshot,
    excludedTables: Set<String> = emptySet(),
) {
    val diff = findFirstSnapshotDifference(expected, actual, excludedTables) ?: return
    val message =
        "$label mismatch: table=${diff.table} row=${diff.rowIndex} field=${diff.field} " +
            "expectedDigest=${diff.expectedDigest} actualDigest=${diff.actualDigest}"
    report(message)
    fail(message)
}

internal fun SpendTrackDatabase.snapshot(): Snapshot {
    val sql = openHelper.readableDatabase
    val names = sql.query("""
        SELECT name FROM sqlite_master WHERE type='table' AND name NOT IN
        ('android_metadata','room_master_table','room_table_modification_log','sqlite_stat1','sqlite_stat4')
        ORDER BY name
    """.trimIndent()).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    assertTrue("Missing tables: $names", names.size >= 19 && "sqlite_sequence" in names)
    return Snapshot(names.associateWith { name ->
        sql.query("SELECT * FROM `$name` ORDER BY rowid").use { c ->
            val rows = JSONArray().put(JSONArray(c.columnNames.toList()))
            while (c.moveToNext()) {
                val row = JSONArray()
                for (i in 0 until c.columnCount) {
                    val type = c.getType(i)
                    check(type != Cursor.FIELD_TYPE_BLOB)
                    row.put(type).put(c.getString(i))
                }
                rows.put(row)
            }
            rows.toString()
        }
    })
}

internal fun SpendTrackDatabase.scalar(sql: String) =
    openHelper.readableDatabase.query(sql).use { check(it.moveToFirst()); it.getLong(0) }
