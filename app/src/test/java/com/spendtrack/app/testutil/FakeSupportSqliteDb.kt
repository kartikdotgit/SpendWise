package com.spendtrack.app.testutil

import android.content.ContentValues
import android.database.CharArrayBuffer
import android.database.ContentObserver
import android.database.Cursor
import android.database.DataSetObserver
import android.net.Uri
import android.os.Bundle
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.SupportSQLiteStatement
import java.lang.reflect.Proxy

/**
 * Deterministic pure-JVM in-memory [SupportSQLiteDatabase] + [Cursor] + [SupportSQLiteOpenHelper]
 * double supporting SpendWise Room schema migrations (`MIGRATION_7_8`..`MIGRATION_26_27`).
 */
class FakeSupportSqliteDb {
    val createdTables = linkedSetOf<String>()
    val columns = linkedMapOf<String, MutableSet<String>>()
    val uniqueIndices = linkedSetOf<String>()
    val indices = linkedSetOf<String>()
    val rows = linkedMapOf<String, MutableList<MutableMap<String, Any?>>>()
    private val autoIncIds = linkedMapOf<String, Long>()

    var inTx: Boolean = false
        private set

    fun seedTable(
        table: String,
        cols: Set<String>,
        initialRows: List<MutableMap<String, Any?>> = emptyList(),
    ) {
        createdTables += table
        columns[table] = cols.toMutableSet()
        val list = rows.getOrPut(table) { mutableListOf() }
        list.clear()
        list.addAll(initialRows.map { LinkedHashMap(it) })
        val maxId = initialRows.mapNotNull { (it["id"] as? Number)?.toLong() }.maxOrNull() ?: 0L
        autoIncIds[table] = maxId
    }

    fun nextIdFor(table: String): Long {
        val next = (autoIncIds[table] ?: 0L) + 1L
        autoIncIds[table] = next
        return next
    }

    fun asSupportSQLiteDatabase(): SupportSQLiteDatabase =
        Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            when (method.name) {
                "execSQL" -> {
                    val sql = args[0] as String
                    val bindArgs = if (args.size > 1 && args[1] != null) {
                        @Suppress("UNCHECKED_CAST")
                        args[1] as Array<out Any?>
                    } else {
                        emptyArray()
                    }
                    execSQL(sql, bindArgs)
                    Unit
                }
                "query" -> {
                    when (val first = args[0]) {
                        is String -> {
                            val bindArgs = if (args.size > 1 && args[1] != null) {
                                @Suppress("UNCHECKED_CAST")
                                args[1] as Array<out Any?>
                            } else {
                                emptyArray()
                            }
                            querySql(first, bindArgs)
                        }
                        is SupportSQLiteQuery -> querySql(first.sql, emptyArray())
                        else -> createCursor(emptyList(), emptyList())
                    }
                }
                "beginTransaction", "beginTransactionNonExclusive" -> {
                    inTx = true
                    Unit
                }
                "setTransactionSuccessful" -> Unit
                "endTransaction" -> {
                    inTx = false
                    Unit
                }
                "inTransaction" -> inTx
                "isOpen" -> true
                "isWriteAheadLoggingEnabled" -> false
                "compileStatement" -> error("compileStatement not supported in FakeSupportSqliteDb")
                "close" -> Unit
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as SupportSQLiteDatabase

    fun asOpenHelper(): SupportSQLiteOpenHelper {
        val db = asSupportSQLiteDatabase()
        return Proxy.newProxyInstance(
            SupportSQLiteOpenHelper::class.java.classLoader,
            arrayOf(SupportSQLiteOpenHelper::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getWritableDatabase", "getReadableDatabase" -> db
                "getDatabaseName" -> "fake_spendtrack.db"
                "close" -> Unit
                else -> null
            }
        } as SupportSQLiteOpenHelper
    }

    private fun execSQL(sql: String, bindArgs: Array<out Any?>) {
        val trimmed = sql.trim().replace(Regex("\\s+"), " ")

        // ALTER TABLE `table` ADD COLUMN `col` ... OR ALTER TABLE table ADD COLUMN col ...
        Regex("""^ALTER TABLE `?([A-Za-z0-9_]+)`? ADD COLUMN `?([A-Za-z0-9_]+)`?(?:\s+(.*))?$""", RegexOption.IGNORE_CASE)
            .matchEntire(trimmed)?.let { m ->
                val table = m.groupValues[1]
                val col = m.groupValues[2]
                val tail = m.groupValues[3]
                columns.getOrPut(table) { mutableSetOf() }.add(col)
                val defaultVal = parseAlterDefault(tail)
                rows[table]?.forEach { row ->
                    if (!row.containsKey(col)) {
                        row[col] = defaultVal
                    }
                }
                return
            }

        // DROP INDEX IF EXISTS `name`
        Regex("""^DROP INDEX IF EXISTS `?([A-Za-z0-9_]+)`?$""", RegexOption.IGNORE_CASE)
            .matchEntire(trimmed)?.let { m ->
                val name = m.groupValues[1]
                uniqueIndices.remove(name)
                indices.remove(name)
                return
            }

        // CREATE UNIQUE INDEX IF NOT EXISTS `name` ON ...
        Regex("""^CREATE UNIQUE INDEX IF NOT EXISTS `?([A-Za-z0-9_]+)`?\s+ON\s+.*$""", RegexOption.IGNORE_CASE)
            .matchEntire(trimmed)?.let { m ->
                uniqueIndices += m.groupValues[1]
                return
            }

        // CREATE INDEX IF NOT EXISTS `name` ON ...
        Regex("""^CREATE INDEX IF NOT EXISTS `?([A-Za-z0-9_]+)`?\s+ON\s+.*$""", RegexOption.IGNORE_CASE)
            .matchEntire(trimmed)?.let { m ->
                indices += m.groupValues[1]
                return
            }

        // CREATE TABLE IF NOT EXISTS `name` (...)
        Regex("""^CREATE TABLE IF NOT EXISTS `?([A-Za-z0-9_]+)`?\s*\((.*)\)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .matchEntire(trimmed)?.let { m ->
                val table = m.groupValues[1]
                createdTables += table
                val colDefs = m.groupValues[2].split(",")
                val colSet = columns.getOrPut(table) { mutableSetOf() }
                for (def in colDefs) {
                    val colMatch = Regex("""^\s*`?([A-Za-z0-9_]+)`?\s+(?:INTEGER|TEXT|REAL|BLOB|NUMERIC).*""", RegexOption.IGNORE_CASE)
                        .matchEntire(def.trim())
                    if (colMatch != null) {
                        val cName = colMatch.groupValues[1]
                        if (!cName.equals("PRIMARY", ignoreCase = true) && !cName.equals("FOREIGN", ignoreCase = true)) {
                            colSet += cName
                        }
                    }
                }
                rows.getOrPut(table) { mutableListOf() }
                return
            }

        // MIGRATION_9_10: UPDATE `owed` SET `originalAmountPaise` = `amountPaise` WHERE `originalAmountPaise` = 0
        if (trimmed == "UPDATE `owed` SET `originalAmountPaise` = `amountPaise` WHERE `originalAmountPaise` = 0") {
            rows["owed"]?.forEach { row ->
                if ((row["originalAmountPaise"] as? Number)?.toLong() == 0L) {
                    row["originalAmountPaise"] = row["amountPaise"]
                }
            }
            return
        }

        // MIGRATION_10_11: UPDATE `transactions` SET `isLoanRepayment` = 1 WHERE `description` LIKE 'Loan Repayment:%'
        if (trimmed == "UPDATE `transactions` SET `isLoanRepayment` = 1 WHERE `description` LIKE 'Loan Repayment:%'") {
            rows["transactions"]?.forEach { row ->
                val desc = row["description"] as? String ?: ""
                if (desc.startsWith("Loan Repayment:")) {
                    row["isLoanRepayment"] = 1
                }
            }
            return
        }

        // MIGRATION_20_21 category direction auto-remap
        if (trimmed.startsWith("UPDATE `transactions` SET `recordAsIncome` = COALESCE")) {
            val cats = rows["categories"].orEmpty()
            val catById = cats.associateBy { (it["id"] as Number).toLong() }
            rows["transactions"]?.forEach { tx ->
                val type = tx["type"] as? String
                val catId = (tx["categoryId"] as? Number)?.toLong() ?: 0L
                if ((type == "INCOME" || type == "EXPENSE") && catId > 0L) {
                    val curCat = catById[catId] ?: return@forEach
                    val expectedIncome = if (type == "INCOME") 1 else 0
                    if ((curCat["isIncomeCategory"] as Number).toInt() != expectedIncome) {
                        val curName = (curCat["name"] as String).trim().lowercase()
                        val target = cats
                            .filter {
                                (it["name"] as String).trim().lowercase() == curName &&
                                    (it["isIncomeCategory"] as Number).toInt() == expectedIncome
                            }
                            .sortedWith(
                                compareBy<MutableMap<String, Any?>> { (it["isDisabled"] as? Number)?.toInt() ?: 0 }
                                    .thenBy { (it["id"] as Number).toLong() }
                            )
                            .firstOrNull()
                        if (target != null) {
                            tx["categoryId"] = target["id"]
                            tx["recordAsIncome"] = target["recordAsIncome"]
                        }
                    }
                }
            }
            return
        }

        // MIGRATION_21_22 Net Settlement Round-off
        if (trimmed == "UPDATE `categories` SET `isSystemCategory` = 1, `isDisabled` = 0 WHERE LOWER(TRIM(`name`)) = 'net settlement round-off'") {
            rows["categories"]?.forEach { cat ->
                if ((cat["name"] as String).trim().lowercase() == "net settlement round-off") {
                    cat["isSystemCategory"] = 1
                    cat["isDisabled"] = 0
                }
            }
            return
        }
        if (trimmed.startsWith("INSERT INTO `categories` (`name`, `isIncomeCategory`, `isSystemFallback`, `isSystemCategory`, `isDisabled`, `recordAsIncome`)")) {
            val isIncome = if (trimmed.contains("SELECT 'Net Settlement Round-off', 1,")) 1 else 0
            val list = rows.getOrPut("categories") { mutableListOf() }
            val exists = list.any {
                (it["name"] as String).trim().lowercase() == "net settlement round-off" &&
                    (it["isIncomeCategory"] as Number).toInt() == isIncome
            }
            if (!exists) {
                list += mutableMapOf(
                    "id" to nextIdFor("categories"),
                    "name" to "Net Settlement Round-off",
                    "isIncomeCategory" to isIncome,
                    "isSystemFallback" to 0,
                    "isSystemCategory" to 1,
                    "isDisabled" to 0,
                    "recordAsIncome" to 1,
                )
            }
            return
        }

        // MIGRATION_22_23
        if (trimmed == "UPDATE `pending_transactions` SET `upiReference` = `utrOrRef` WHERE `upiReference` IS NULL AND `utrOrRef` IS NOT NULL AND TRIM(`utrOrRef`) != ''") {
            rows["pending_transactions"]?.forEach { row ->
                val utr = row["utrOrRef"] as? String
                if (row["upiReference"] == null && !utr.isNullOrBlank()) {
                    row["upiReference"] = utr
                }
            }
            return
        }

        // MIGRATION_25_26 updates
        if (trimmed == "UPDATE `merchant_rules` SET `syncId` = ?, `updatedAt` = ? WHERE `normalizedMerchant` = ?") {
            val key = bindArgs[2] as String
            rows["merchant_rules"]?.firstOrNull { it["normalizedMerchant"] == key }?.apply {
                put("syncId", bindArgs[0])
                put("updatedAt", bindArgs[1])
            }
            return
        }
        if (trimmed == "UPDATE `categories` SET `syncId` = ?, `updatedAt` = ?, `externalKey` = ? WHERE `id` = ?") {
            val id = (bindArgs[3] as Number).toLong()
            rows["categories"]?.firstOrNull { (it["id"] as Number).toLong() == id }?.apply {
                put("syncId", bindArgs[0])
                put("updatedAt", bindArgs[1])
                put("externalKey", bindArgs[2])
            }
            return
        }
        Regex("""^UPDATE `([^`]+)` SET `syncId` = \?, `updatedAt` = \? WHERE `id` = \?$""")
            .matchEntire(trimmed)?.let { m ->
                val table = m.groupValues[1]
                val id = (bindArgs[2] as Number).toLong()
                rows[table]?.firstOrNull { (it["id"] as Number).toLong() == id }?.apply {
                    put("syncId", bindArgs[0])
                    put("updatedAt", bindArgs[1])
                }
                return
            }

        // MIGRATION_26_27 inserts & updates
        if (trimmed.startsWith("INSERT INTO `categories`")) {
            val newId = nextIdFor("categories")
            rows.getOrPut("categories") { mutableListOf() } += mutableMapOf(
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
            val targetId = (bindArgs[0] as Number).toLong()
            val now = bindArgs[1]
            val txId = (bindArgs[2] as Number).toLong()
            val row = rows["transactions"]!!.first { (it["id"] as Number).toLong() == txId }
            row["categoryId"] = targetId
            row["updatedAt"] = now
            if (row["syncStatus"] != "PENDING_CREATE") row["syncStatus"] = "PENDING_UPDATE"
            return
        }
        if (trimmed.startsWith("UPDATE `budgets` SET `deletedAt` = ?")) {
            val bId = (bindArgs[2] as Number).toLong()
            val row = rows["budgets"]!!.first { (it["id"] as Number).toLong() == bId }
            row["deletedAt"] = bindArgs[0]
            row["updatedAt"] = bindArgs[1]
            row["syncStatus"] = "PENDING_DELETE"
            return
        }
        if (trimmed.startsWith("DELETE FROM `budgets` WHERE `id` = ?")) {
            val bId = (bindArgs[0] as Number).toLong()
            rows["budgets"]?.removeAll { (it["id"] as Number).toLong() == bId }
            return
        }
        if (trimmed.startsWith("UPDATE `budgets` SET `categoryId` = ?")) {
            val targetId = (bindArgs[0] as Number).toLong()
            val now = bindArgs[1]
            val bId = (bindArgs[2] as Number).toLong()
            val row = rows["budgets"]!!.first { (it["id"] as Number).toLong() == bId }
            row["categoryId"] = targetId
            row["updatedAt"] = now
            if (row["syncStatus"] != "PENDING_CREATE") row["syncStatus"] = "PENDING_UPDATE"
            return
        }
        if (trimmed.startsWith("UPDATE `recurring_transactions` SET `categoryId` = ?")) {
            val targetId = (bindArgs[0] as Number).toLong()
            val now = bindArgs[1]
            val recId = (bindArgs[2] as Number).toLong()
            val row = rows["recurring_transactions"]!!.first { (it["id"] as Number).toLong() == recId }
            row["categoryId"] = targetId
            row["updatedAt"] = now
            if (row["syncStatus"] != "PENDING_CREATE") row["syncStatus"] = "PENDING_UPDATE"
            return
        }
        if (trimmed.startsWith("UPDATE `merchant_rules` SET `categoryId` = ?")) {
            val targetId = (bindArgs[0] as Number).toLong()
            val now = bindArgs[1]
            val merchant = bindArgs[2] as String
            val row = rows["merchant_rules"]!!.first { it["normalizedMerchant"] == merchant }
            row["categoryId"] = targetId
            row["updatedAt"] = now
            if (row["syncStatus"] != "PENDING_CREATE") row["syncStatus"] = "PENDING_UPDATE"
            return
        }
        if (trimmed == "UPDATE `categories` SET `externalKey` = NULL WHERE `id` = ?") {
            val id = (bindArgs[0] as Number).toLong()
            rows["categories"]!!.first { (it["id"] as Number).toLong() == id }["externalKey"] = null
            return
        }
        if (trimmed.startsWith("UPDATE `categories` SET `deletedAt` = ?, `updatedAt` = ?, `syncStatus` = 'PENDING_DELETE', `externalKey` = NULL")) {
            val id = (bindArgs[2] as Number).toLong()
            val row = rows["categories"]!!.first { (it["id"] as Number).toLong() == id }
            row["deletedAt"] = bindArgs[0]
            row["updatedAt"] = bindArgs[1]
            row["syncStatus"] = "PENDING_DELETE"
            row["externalKey"] = null
            return
        }
        if (trimmed.startsWith("UPDATE `categories` SET `name` = ?, `externalKey` = ?,")) {
            val id = (bindArgs[6] as Number).toLong()
            val row = rows["categories"]!!.first { (it["id"] as Number).toLong() == id }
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

        error("Unexpected SQL in FakeSupportSqliteDb.execSQL: $trimmed")
    }

    private fun parseAlterDefault(tail: String): Any? {
        val m = Regex("""\bDEFAULT\s+(.+)$""", RegexOption.IGNORE_CASE).find(tail) ?: return null
        val raw = m.groupValues[1].trim()
        return when {
            raw.equals("NULL", ignoreCase = true) -> null
            raw.startsWith("'") && raw.endsWith("'") -> raw.substring(1, raw.length - 1)
            raw.toLongOrNull() != null -> raw.toLong()
            else -> raw
        }
    }

    private fun assertUniqueActiveCategoryKeys() {
        val activeKeys = rows["categories"].orEmpty()
            .filter { it["deletedAt"] == null }
            .mapNotNull { it["externalKey"] as? String }
        check(activeKeys.size == activeKeys.toSet().size) {
            "Duplicate active externalKey detected in categories: $activeKeys"
        }
    }

    private fun querySql(sql: String, bindArgs: Array<out Any?>): Cursor {
        val trimmed = sql.trim().replace(Regex("\\s+"), " ")
        return when {
            trimmed == "SELECT `normalizedMerchant` FROM `merchant_rules`" -> {
                val list = rows["merchant_rules"].orEmpty()
                createCursor(listOf("normalizedMerchant"), list.map { listOf(it["normalizedMerchant"]) })
            }
            trimmed == "SELECT `id`, `name`, `isIncomeCategory`, `isSystemFallback`, `isSystemCategory` FROM `categories`" -> {
                val list = rows["categories"].orEmpty()
                createCursor(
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
            trimmed.startsWith("SELECT `id`, `name`, `isIncomeCategory`, `isSystemFallback`, `isSystemCategory`, `externalKey`, `deletedAt` FROM `categories`") -> {
                val list = rows["categories"].orEmpty().sortedBy { (it["id"] as Number).toLong() }
                createCursor(
                    listOf("id", "name", "isIncomeCategory", "isSystemFallback", "isSystemCategory", "externalKey", "deletedAt"),
                    list.map {
                        listOf(
                            it["id"],
                            it["name"],
                            it["isIncomeCategory"],
                            it["isSystemFallback"],
                            it["isSystemCategory"],
                            it["externalKey"],
                            it["deletedAt"],
                        )
                    }
                )
            }
            trimmed == "SELECT `id` FROM `categories` WHERE `syncId` = ? LIMIT 1" -> {
                val syncId = bindArgs[0] as String
                val list = rows["categories"].orEmpty().filter { it["syncId"] == syncId }.take(1)
                createCursor(listOf("id"), list.map { listOf(it["id"]) })
            }
            trimmed.startsWith("SELECT `id`, `categoryId`, `type`, `description` FROM `transactions`") -> {
                val list = rows["transactions"].orEmpty().filter {
                    it["deletedAt"] == null &&
                        it["type"] != "TRANSFER" &&
                        ((it["categoryId"] as? Number)?.toLong() ?: 0L) > 0L
                }
                createCursor(
                    listOf("id", "categoryId", "type", "description"),
                    list.map { listOf(it["id"], it["categoryId"], it["type"], it["description"]) }
                )
            }
            trimmed.startsWith("SELECT `id`, `categoryId`, `monthKey`, `serverUpdatedAt` FROM `budgets`") -> {
                val list = rows["budgets"].orEmpty()
                    .filter { it["deletedAt"] == null }
                    .sortedBy { (it["id"] as Number).toLong() }
                createCursor(
                    listOf("id", "categoryId", "monthKey", "serverUpdatedAt"),
                    list.map { listOf(it["id"], it["categoryId"], it["monthKey"], it["serverUpdatedAt"]) }
                )
            }
            trimmed.startsWith("SELECT `id`, `categoryId`, `type`, `description` FROM `recurring_transactions`") -> {
                val list = rows["recurring_transactions"].orEmpty().filter {
                    it["deletedAt"] == null &&
                        it["type"] != "TRANSFER" &&
                        ((it["categoryId"] as? Number)?.toLong() ?: 0L) > 0L
                }
                createCursor(
                    listOf("id", "categoryId", "type", "description"),
                    list.map { listOf(it["id"], it["categoryId"], it["type"], it["description"]) }
                )
            }
            trimmed.startsWith("SELECT `normalizedMerchant`, `categoryId`, `defaultType` FROM `merchant_rules`") -> {
                val list = rows["merchant_rules"].orEmpty().filter {
                    it["deletedAt"] == null &&
                        it["defaultType"] != "TRANSFER" &&
                        ((it["categoryId"] as? Number)?.toLong() ?: 0L) > 0L
                }
                createCursor(
                    listOf("normalizedMerchant", "categoryId", "defaultType"),
                    list.map { listOf(it["normalizedMerchant"], it["categoryId"], it["defaultType"]) }
                )
            }
            else -> {
                val idTableMatch = Regex("""^SELECT `id` FROM `([^`]+)`$""").matchEntire(trimmed)
                if (idTableMatch != null) {
                    val table = idTableMatch.groupValues[1]
                    val list = rows[table].orEmpty()
                    createCursor(listOf("id"), list.map { listOf(it["id"]) })
                } else {
                    error("Unexpected query in FakeSupportSqliteDb: $trimmed")
                }
            }
        }
    }

    private fun createCursor(colNames: List<String>, data: List<List<Any?>>): Cursor =
        InMemoryCursor(colNames, data)

    private class InMemoryCursor(
        private val colNames: List<String>,
        private val data: List<List<Any?>>,
    ) : Cursor {
        private var pos = -1
        private var closed = false

        override fun getCount(): Int = data.size
        override fun getPosition(): Int = pos
        override fun move(offset: Int): Boolean = moveToPosition(pos + offset)
        override fun moveToPosition(position: Int): Boolean {
            if (position >= data.size) {
                pos = data.size
                return false
            }
            if (position < 0) {
                pos = -1
                return false
            }
            pos = position
            return true
        }
        override fun moveToFirst(): Boolean = moveToPosition(0)
        override fun moveToLast(): Boolean = moveToPosition(data.size - 1)
        override fun moveToNext(): Boolean = moveToPosition(pos + 1)
        override fun moveToPrevious(): Boolean = moveToPosition(pos - 1)
        override fun isFirst(): Boolean = pos == 0 && data.isNotEmpty()
        override fun isLast(): Boolean = pos == data.size - 1 && data.isNotEmpty()
        override fun isBeforeFirst(): Boolean = pos < 0 || data.isEmpty()
        override fun isAfterLast(): Boolean = pos >= data.size || data.isEmpty()
        override fun getColumnIndex(columnName: String): Int = colNames.indexOf(columnName)
        override fun getColumnIndexOrThrow(columnName: String): Int {
            val idx = getColumnIndex(columnName)
            if (idx < 0) throw IllegalArgumentException("Column '$columnName' does not exist")
            return idx
        }
        override fun getColumnName(columnIndex: Int): String = colNames[columnIndex]
        override fun getColumnNames(): Array<String> = colNames.toTypedArray()
        override fun getColumnCount(): Int = colNames.size
        override fun getBlob(columnIndex: Int): ByteArray? = data[pos][columnIndex] as? ByteArray
        override fun getString(columnIndex: Int): String? = data[pos][columnIndex]?.toString()
        override fun copyStringToBuffer(columnIndex: Int, buffer: CharArrayBuffer?) {}
        override fun getShort(columnIndex: Int): Short = (data[pos][columnIndex] as Number).toShort()
        override fun getInt(columnIndex: Int): Int = (data[pos][columnIndex] as Number).toInt()
        override fun getLong(columnIndex: Int): Long = (data[pos][columnIndex] as Number).toLong()
        override fun getFloat(columnIndex: Int): Float = (data[pos][columnIndex] as Number).toFloat()
        override fun getDouble(columnIndex: Int): Double = (data[pos][columnIndex] as Number).toDouble()
        override fun getType(columnIndex: Int): Int = when (data[pos][columnIndex]) {
            null -> Cursor.FIELD_TYPE_NULL
            is Long, is Int, is Short -> Cursor.FIELD_TYPE_INTEGER
            is Float, is Double -> Cursor.FIELD_TYPE_FLOAT
            is ByteArray -> Cursor.FIELD_TYPE_BLOB
            else -> Cursor.FIELD_TYPE_STRING
        }
        override fun isNull(columnIndex: Int): Boolean = data[pos][columnIndex] == null
        @Deprecated("Deprecated in Java")
        override fun deactivate() {}
        @Deprecated("Deprecated in Java")
        override fun requery(): Boolean = true
        override fun close() { closed = true }
        override fun isClosed(): Boolean = closed
        override fun registerContentObserver(observer: ContentObserver?) {}
        override fun unregisterContentObserver(observer: ContentObserver?) {}
        override fun registerDataSetObserver(observer: DataSetObserver?) {}
        override fun unregisterDataSetObserver(observer: DataSetObserver?) {}
        override fun setNotificationUri(cr: android.content.ContentResolver?, uri: Uri?) {}
        override fun getNotificationUri(): Uri? = null
        override fun getWantsAllOnMoveCalls(): Boolean = false
        override fun setExtras(extras: Bundle?) {}
        override fun getExtras(): Bundle = Bundle.EMPTY
        override fun respond(extras: Bundle?): Bundle = Bundle.EMPTY
    }
}
