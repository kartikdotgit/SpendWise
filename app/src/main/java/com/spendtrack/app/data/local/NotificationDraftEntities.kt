package com.spendtrack.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.SyncableEntity
import com.spendtrack.app.sync.UuidV7
import java.math.BigDecimal

enum class PendingTransactionStatus {
    PENDING,
    APPROVED,
    DISMISSED
}

/**
 * Local staging table for captured notification drafts.
 * Captured transactions always enter here as PENDING and never auto-write to the main ledger.
 */
@Entity(
    tableName = "pending_transactions",
    indices = [
        Index(value = ["status"]),
        Index(value = ["postedAt"]),
        Index(value = ["utrOrRef"]),
        Index(value = ["upiReference"])
    ]
)
data class PendingTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rawTitle: String,
    val rawText: String,
    val sourcePackage: String,
    val postedAt: Long,
    @ColumnInfo(name = "amount") val amountPaise: Long,
    val type: TransactionType = TransactionType.EXPENSE,
    val merchantName: String,
    val matchedAccountId: Long? = null,
    val destinationAccountId: Long? = null,
    val suggestedCategoryId: Long? = null,
    val utrOrRef: String? = null,
    val status: PendingTransactionStatus = PendingTransactionStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val secondarySourcePackage: String? = null,
    val upiReference: String? = null,
    val sourceChannels: String = "",
    val sourceCount: Int = 1,
    val lastMergedAtEpochMs: Long? = null,
    val isUserEdited: Boolean = false,
    val notificationKey: String? = null,
    val snapshotDigests: String? = null,
) {
    fun amountBigDecimal(): BigDecimal = BigDecimal.valueOf(amountPaise, 2)
}

/**
 * Tier-1 user-learned category and transaction type memory per normalized merchant key.
 */
@Entity(
    tableName = "merchant_rules",
    indices = [
        Index(value = ["syncId"], unique = true),
        Index(value = ["syncStatus"]),
    ]
)
data class MerchantRuleEntity(
    @PrimaryKey val normalizedMerchant: String,
    val categoryId: Long,
    val defaultType: TransactionType = TransactionType.EXPENSE,
    val matchCount: Int = 1,
    val lastUpdatedAt: Long = System.currentTimeMillis(),
    override val syncId: String = UuidV7.generate(),
    override val syncStatus: SyncStatus = SyncStatus.PENDING_CREATE,
    override val updatedAt: Long = System.currentTimeMillis(),
    override val serverUpdatedAt: Long? = null,
    override val deletedAt: Long? = null,
) : SyncableEntity

/**
 * Local muted sender / keyword rule created via "Ignore Similar Alerts".
 */
@Entity(tableName = "muted_sender_rules")
data class MutedSenderRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourcePackage: String? = null,
    val keyword: String,
    val displayLabel: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Lightweight capped ring buffer (max 20 rows) recording recent notifications
 * seen by SpendWiseNotificationListenerService for local offline debugging.
 * Never stores notification message bodies or extras.
 */
@Entity(
    tableName = "listener_event_logs",
    indices = [Index(value = ["timestamp"])]
)
data class ListenerEventLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val packageName: String,
    val outcomeReason: String,
)
