package com.spendtrack.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.sync.DefaultCategoryKeys
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.sync.UuidV7

object DatabaseProvider {
    @Volatile private var instance: SpendTrackDatabase? = null

    fun get(context: Context): SpendTrackDatabase =
        instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                SpendTrackDatabase::class.java,
                BuildConfig.DB_NAME,
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26)
                .build()
                .also { instance = it }
        }

    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `card_payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `cardAccountId` INTEGER NOT NULL, `sourceAccountId` INTEGER NOT NULL, `amountPaise` INTEGER NOT NULL, `dateEpochDay` INTEGER NOT NULL)")
        }
    }
    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE transactions ADD COLUMN sharedWith TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE owed ADD COLUMN sourceTransactionId INTEGER")
        }
    }
    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE transactions ADD COLUMN destinationAccountId INTEGER")
        }
    }
    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `fixed_deposits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `linkedAccountId` INTEGER NOT NULL, `principalPaise` INTEGER NOT NULL, `interestRateBps` INTEGER NOT NULL, `startDateEpochDay` INTEGER NOT NULL, `maturityDateEpochDay` INTEGER NOT NULL, `maturityAmountPaise` INTEGER NOT NULL, `description` TEXT NOT NULL, `status` TEXT NOT NULL)")
        }
    }
    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE fixed_deposits ADD COLUMN compoundingFrequency TEXT NOT NULL DEFAULT 'QUARTERLY'")
            db.execSQL("ALTER TABLE fixed_deposits ADD COLUMN isExisting INTEGER NOT NULL DEFAULT 0")
        }
    }
    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `recurring_transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `description` TEXT NOT NULL, `amountPaise` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, `accountId` INTEGER NOT NULL, `type` TEXT NOT NULL, `frequency` TEXT NOT NULL, `startDateEpochDay` INTEGER NOT NULL, `endDateEpochDay` INTEGER, `nextOccurrenceEpochDay` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, `isShared` INTEGER NOT NULL, `mySharePaise` INTEGER, `sharedWith` TEXT NOT NULL, `destinationAccountId` INTEGER)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `recurring_occurrences` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `scheduleId` INTEGER NOT NULL, `occurrenceEpochDay` INTEGER NOT NULL, `transactionId` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recurring_occurrences_scheduleId_occurrenceEpochDay` ON `recurring_occurrences` (`scheduleId`, `occurrenceEpochDay`)")
        }
    }
    internal val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE accounts ADD COLUMN minimumBalancePaise INTEGER NOT NULL DEFAULT 0")
        }
    }
    internal val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `import_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `filename` TEXT NOT NULL, `fileHash` TEXT NOT NULL, `format` TEXT NOT NULL, `accountId` INTEGER NOT NULL, `importTimestampEpochMs` INTEGER NOT NULL, `transactionsImported` INTEGER NOT NULL, `duplicatesSkipped` INTEGER NOT NULL)")
        }
    }
    internal val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `isExcludedFromReports` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `originalExpenseId` INTEGER")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `splitDetails` TEXT NOT NULL DEFAULT ''")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_dateEpochDay` ON `transactions` (`dateEpochDay`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_accountId` ON `transactions` (`accountId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_destinationAccountId` ON `transactions` (`destinationAccountId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_type` ON `transactions` (`type`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_originalExpenseId` ON `transactions` (`originalExpenseId`)")

            db.execSQL("ALTER TABLE `owed` ADD COLUMN `originalAmountPaise` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `owed` ADD COLUMN `repaidAmountPaise` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE `owed` SET `originalAmountPaise` = `amountPaise` WHERE `originalAmountPaise` = 0")

            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `interestRateBps` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `interestCalculationMethod` TEXT NOT NULL DEFAULT 'DAILY'")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `interestCreditFrequency` TEXT NOT NULL DEFAULT 'QUARTERLY'")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `lastInterestPostingEpochDay` INTEGER")

            db.execSQL("ALTER TABLE `categories` ADD COLUMN `colorHex` TEXT")
            db.execSQL("ALTER TABLE `categories` ADD COLUMN `iconName` TEXT")
            db.execSQL("ALTER TABLE `categories` ADD COLUMN `isDisabled` INTEGER NOT NULL DEFAULT 0")
        }
    }
    internal val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `isLoanRepayment` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE `transactions` SET `isLoanRepayment` = 1 WHERE `description` LIKE 'Loan Repayment:%'")
        }
    }
    internal val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `people` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `normalizedName` TEXT NOT NULL, `isActive` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_people_normalizedName` ON `people` (`normalizedName`)")
        }
    }
    internal val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `recordAsIncome` INTEGER NOT NULL DEFAULT 1")
        }
    }
    internal val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `categories` ADD COLUMN `recordAsIncome` INTEGER NOT NULL DEFAULT 1")
        }
    }
    internal val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `interestRateSchedule` TEXT NOT NULL DEFAULT ''")
        }
    }
    internal val MIGRATION_15_16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE `transactions` SET `description` = 'Interest for ' || SUBSTR(`description`, 18) WHERE `description` GLOB 'Interest Cr. for *'")
            db.execSQL("UPDATE `transactions` SET `description` = 'Net Settlement ' || SUBSTR(`description`, 16) WHERE `description` GLOB 'Net settlement from *' OR `description` GLOB 'Net settlement to *'")
        }
    }
    internal val MIGRATION_16_17 = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `pending_transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `rawTitle` TEXT NOT NULL, `rawText` TEXT NOT NULL, `sourcePackage` TEXT NOT NULL, `postedAt` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `type` TEXT NOT NULL, `merchantName` TEXT NOT NULL, `matchedAccountId` INTEGER, `destinationAccountId` INTEGER, `suggestedCategoryId` INTEGER, `utrOrRef` TEXT, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_transactions_status` ON `pending_transactions` (`status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_transactions_postedAt` ON `pending_transactions` (`postedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_transactions_utrOrRef` ON `pending_transactions` (`utrOrRef`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `merchant_rules` (`normalizedMerchant` TEXT NOT NULL, `categoryId` INTEGER NOT NULL, `defaultType` TEXT NOT NULL, `matchCount` INTEGER NOT NULL, `lastUpdatedAt` INTEGER NOT NULL, PRIMARY KEY(`normalizedMerchant`))"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `muted_sender_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sourcePackage` TEXT, `keyword` TEXT NOT NULL, `displayLabel` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
            )
        }
    }
    internal val MIGRATION_17_18 = object : Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `listener_event_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, `packageName` TEXT NOT NULL, `outcomeReason` TEXT NOT NULL)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_listener_event_logs_timestamp` ON `listener_event_logs` (`timestamp`)")
        }
    }
    internal val MIGRATION_18_19 = object : Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `pending_transactions` ADD COLUMN `secondarySourcePackage` TEXT")
        }
    }
    internal val MIGRATION_19_20 = object : Migration(19, 20) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `keepInAccountBalance` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `owed` ADD COLUMN `linkedTransactionId` INTEGER")
            db.execSQL("ALTER TABLE `owed` ADD COLUMN `isSettlement` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `owed` ADD COLUMN `dateEpochDay` INTEGER")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_owed_linkedTransactionId` ON `owed` (`linkedTransactionId`)")
        }
    }
    internal val MIGRATION_20_21 = object : Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `isStatementVerified` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `card_payments` ADD COLUMN `transactionId` INTEGER")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_payments_transactionId` ON `card_payments` (`transactionId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `settlement_allocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `settlementTransactionId` INTEGER NOT NULL, `owedId` INTEGER NOT NULL, `appliedPaise` INTEGER NOT NULL, `personName` TEXT NOT NULL, `direction` TEXT NOT NULL, `dateEpochDay` INTEGER NOT NULL, `affectedAccountBalance` INTEGER NOT NULL)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_settlement_allocations_settlementTransactionId` ON `settlement_allocations` (`settlementTransactionId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_settlement_allocations_owedId` ON `settlement_allocations` (`owedId`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_settlement_allocations_settlementTransactionId_owedId` ON `settlement_allocations` (`settlementTransactionId`, `owedId`)")
            // Non-destructive category direction auto-remap (e.g. INCOME transactions mapped to EXPENSE 'Return' -> INCOME 'Return')
            db.execSQL(
                """
                UPDATE `transactions`
                SET `recordAsIncome` = COALESCE(
                        (
                            SELECT c2.recordAsIncome
                            FROM `categories` c1
                            JOIN `categories` c2
                              ON LOWER(TRIM(c1.name)) = LOWER(TRIM(c2.name))
                            WHERE c1.id = `transactions`.`categoryId`
                              AND c2.isIncomeCategory = (CASE WHEN `transactions`.`type` = 'INCOME' THEN 1 ELSE 0 END)
                            ORDER BY c2.isDisabled ASC, c2.id ASC
                            LIMIT 1
                        ),
                        `transactions`.`recordAsIncome`
                    ),
                    `categoryId` = COALESCE(
                        (
                            SELECT c2.id
                            FROM `categories` c1
                            JOIN `categories` c2
                              ON LOWER(TRIM(c1.name)) = LOWER(TRIM(c2.name))
                            WHERE c1.id = `transactions`.`categoryId`
                              AND c2.isIncomeCategory = (CASE WHEN `transactions`.`type` = 'INCOME' THEN 1 ELSE 0 END)
                            ORDER BY c2.isDisabled ASC, c2.id ASC
                            LIMIT 1
                        ),
                        `transactions`.`categoryId`
                    )
                WHERE `type` IN ('INCOME', 'EXPENSE')
                  AND `categoryId` > 0
                  AND EXISTS (
                      SELECT 1 FROM `categories` c
                      WHERE c.id = `transactions`.`categoryId`
                        AND c.isIncomeCategory != (CASE WHEN `transactions`.`type` = 'INCOME' THEN 1 ELSE 0 END)
                  )
                """.trimIndent()
            )
        }
    }
    internal val MIGRATION_21_22 = object : Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `settlementGroupId` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `isSettlementRoundoff` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `affectsWalletBalance` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `originalPendingPaise` INTEGER")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `actualSettledPaise` INTEGER")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_settlementGroupId` ON `transactions` (`settlementGroupId`)")
            db.execSQL("ALTER TABLE `categories` ADD COLUMN `isSystemCategory` INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                """
                UPDATE `categories`
                SET `isSystemCategory` = 1, `isDisabled` = 0
                WHERE LOWER(TRIM(`name`)) = 'net settlement round-off'
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO `categories` (`name`, `isIncomeCategory`, `isSystemFallback`, `isSystemCategory`, `isDisabled`, `recordAsIncome`)
                SELECT 'Net Settlement Round-off', 0, 0, 1, 0, 1
                WHERE NOT EXISTS (
                    SELECT 1 FROM `categories`
                    WHERE LOWER(TRIM(`name`)) = 'net settlement round-off' AND `isIncomeCategory` = 0
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO `categories` (`name`, `isIncomeCategory`, `isSystemFallback`, `isSystemCategory`, `isDisabled`, `recordAsIncome`)
                SELECT 'Net Settlement Round-off', 1, 0, 1, 0, 1
                WHERE NOT EXISTS (
                    SELECT 1 FROM `categories`
                    WHERE LOWER(TRIM(`name`)) = 'net settlement round-off' AND `isIncomeCategory` = 1
                )
                """.trimIndent()
            )
        }
    }
    internal val MIGRATION_22_23 = object : Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `pending_transactions` ADD COLUMN `upiReference` TEXT")
            db.execSQL("ALTER TABLE `pending_transactions` ADD COLUMN `sourceChannels` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `pending_transactions` ADD COLUMN `sourceCount` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `pending_transactions` ADD COLUMN `lastMergedAtEpochMs` INTEGER")
            db.execSQL("ALTER TABLE `pending_transactions` ADD COLUMN `isUserEdited` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_transactions_upiReference` ON `pending_transactions` (`upiReference`)")
            db.execSQL(
                """
                UPDATE `pending_transactions`
                SET `upiReference` = `utrOrRef`
                WHERE `upiReference` IS NULL AND `utrOrRef` IS NOT NULL AND TRIM(`utrOrRef`) != ''
                """.trimIndent()
            )
        }
    }
    internal val MIGRATION_23_24 = object : Migration(23, 24) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `isSliceAtom` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `parentAccountId` INTEGER DEFAULT NULL")
        }
    }
    internal val MIGRATION_24_25 = object : Migration(24, 25) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `pending_transactions` ADD COLUMN `notificationKey` TEXT")
        }
    }
    internal val MIGRATION_25_26 = object : Migration(25, 26) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val now = System.currentTimeMillis()
            val syncedTables = listOf(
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

            for (table in syncedTables) {
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `syncId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING_CREATE'")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `serverUpdatedAt` INTEGER")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `deletedAt` INTEGER")

                when (table) {
                    SyncTables.TRANSACTIONS -> {
                        db.execSQL("ALTER TABLE `transactions` ADD COLUMN `externalHash` TEXT")
                    }
                    SyncTables.CATEGORIES -> {
                        db.execSQL("ALTER TABLE `categories` ADD COLUMN `externalKey` TEXT")
                    }
                }

                when (table) {
                    SyncTables.MERCHANT_RULES -> {
                        val keys = mutableListOf<String>()
                        db.query("SELECT `normalizedMerchant` FROM `merchant_rules`").use { cursor ->
                            while (cursor.moveToNext()) {
                                keys += cursor.getString(0)
                            }
                        }
                        for (merchantKey in keys) {
                            db.execSQL(
                                "UPDATE `merchant_rules` SET `syncId` = ?, `updatedAt` = ? WHERE `normalizedMerchant` = ?",
                                arrayOf<Any?>(UuidV7.generate(now), now, merchantKey),
                            )
                        }
                    }
                    SyncTables.CATEGORIES -> {
                        data class CategoryMigRow(
                            val id: Long,
                            val name: String,
                            val isIncome: Boolean,
                            val isFallback: Boolean,
                            val isSystem: Boolean,
                        )
                        val rows = mutableListOf<CategoryMigRow>()
                        db.query("SELECT `id`, `name`, `isIncomeCategory`, `isSystemFallback`, `isSystemCategory` FROM `categories`").use { cursor ->
                            while (cursor.moveToNext()) {
                                rows += CategoryMigRow(
                                    id = cursor.getLong(0),
                                    name = cursor.getString(1),
                                    isIncome = cursor.getInt(2) != 0,
                                    isFallback = cursor.getInt(3) != 0,
                                    isSystem = cursor.getInt(4) != 0,
                                )
                            }
                        }
                        val usedExternalKeys = HashSet<String>()
                        for (row in rows.sortedWith(compareByDescending<CategoryMigRow> { it.isSystem || it.isFallback }.thenBy { it.id })) {
                            val candidateKey = DefaultCategoryKeys.canonicalKeyFor(
                                name = row.name,
                                isIncomeCategory = row.isIncome,
                                isSystemFallback = row.isFallback,
                                isSystemCategory = row.isSystem,
                            )
                            val externalKey = candidateKey?.takeIf { usedExternalKeys.add(it) }
                            db.execSQL(
                                "UPDATE `categories` SET `syncId` = ?, `updatedAt` = ?, `externalKey` = ? WHERE `id` = ?",
                                arrayOf<Any?>(UuidV7.generate(now), now, externalKey, row.id),
                            )
                        }
                    }
                    else -> {
                        val ids = mutableListOf<Long>()
                        db.query("SELECT `id` FROM `$table`").use { cursor ->
                            while (cursor.moveToNext()) {
                                ids += cursor.getLong(0)
                            }
                        }
                        for (id in ids) {
                            db.execSQL(
                                "UPDATE `$table` SET `syncId` = ?, `updatedAt` = ? WHERE `id` = ?",
                                arrayOf<Any?>(UuidV7.generate(now), now, id),
                            )
                        }
                    }
                }

                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_${table}_syncId` ON `$table` (`syncId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_${table}_syncStatus` ON `$table` (`syncStatus`)")
                if (table == SyncTables.TRANSACTIONS) {
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_externalHash` ON `transactions` (`externalHash`)")
                }
            }

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sync_metadata` (
                    `tableName` TEXT NOT NULL,
                    `lastServerUpdatedAt` INTEGER NOT NULL,
                    `lastSyncedAtEpochMs` INTEGER,
                    `lastError` TEXT,
                    PRIMARY KEY(`tableName`)
                )
                """.trimIndent()
            )
        }
    }
}
