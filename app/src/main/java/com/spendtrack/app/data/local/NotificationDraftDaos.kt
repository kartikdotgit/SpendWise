package com.spendtrack.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class PendingDraftSummary(
    val draftId: Long,
    val label: String,
    val amountPaise: Long,
    val pendingCount: Int,
)

@Dao
interface PendingTransactionDao {
    @Query("SELECT * FROM pending_transactions WHERE status = :status ORDER BY postedAt DESC, id DESC")
    fun observeByStatus(status: PendingTransactionStatus = PendingTransactionStatus.PENDING): Flow<List<PendingTransactionEntity>>

    @Query("SELECT * FROM pending_transactions ORDER BY postedAt DESC, id DESC")
    fun observeAll(): Flow<List<PendingTransactionEntity>>

    @Query("SELECT COUNT(*) FROM pending_transactions WHERE status = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_transactions WHERE status = 'PENDING'")
    suspend fun getPendingCount(): Int

    @Query(
        """
        SELECT id AS draftId,
          COALESCE(NULLIF(TRIM(merchantName), ''), (
            SELECT name FROM accounts WHERE accounts.id = matchedAccountId AND deletedAt IS NULL
          ), '') AS label,
          amount AS amountPaise,
          (SELECT COUNT(*) FROM pending_transactions WHERE status = 'PENDING') AS pendingCount
        FROM pending_transactions
        WHERE status = 'PENDING'
        ORDER BY postedAt DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun getPendingDraftSummary(): PendingDraftSummary?

    @Query("SELECT * FROM pending_transactions WHERE id = :id")
    suspend fun getById(id: Long): PendingTransactionEntity?

    @Query(
        """
        SELECT * FROM pending_transactions
        WHERE status IN ('PENDING', 'APPROVED')
          AND utrOrRef IS NOT NULL
          AND LOWER(utrOrRef) = LOWER(:utrOrRef)
        ORDER BY CASE WHEN status = 'PENDING' THEN 0 ELSE 1 END, postedAt DESC
        LIMIT 1
        """
    )
    suspend fun findByUtr(utrOrRef: String): PendingTransactionEntity?

    @Query(
        """
        SELECT * FROM pending_transactions
        WHERE amount = :amountPaise
          AND (
              (upiReference IS NOT NULL AND LOWER(TRIM(upiReference)) = LOWER(:upiReference))
              OR (utrOrRef IS NOT NULL AND LOWER(TRIM(utrOrRef)) = LOWER(:upiReference))
          )
          AND postedAt BETWEEN :minPostedAt AND :maxPostedAt
        ORDER BY CASE status
            WHEN 'PENDING' THEN 0
            WHEN 'APPROVED' THEN 1
            ELSE 2
        END, postedAt DESC
        """
    )
    suspend fun findByReferenceInWindow(
        amountPaise: Long,
        upiReference: String,
        minPostedAt: Long,
        maxPostedAt: Long
    ): List<PendingTransactionEntity>

    @Query(
        """
        SELECT * FROM pending_transactions
        WHERE status IN ('PENDING', 'APPROVED')
          AND amount = :amountPaise
          AND type = :type
          AND postedAt BETWEEN :minPostedAt AND :maxPostedAt
        ORDER BY CASE WHEN status = 'PENDING' THEN 0 ELSE 1 END, postedAt DESC
        """
    )
    suspend fun findCandidatesInWindow(
        amountPaise: Long,
        type: TransactionType,
        minPostedAt: Long,
        maxPostedAt: Long
    ): List<PendingTransactionEntity>

    @Query(
        """
        SELECT * FROM pending_transactions
        WHERE amount = :amountPaise
          AND type = :type
          AND postedAt BETWEEN :minPostedAt AND :maxPostedAt
        ORDER BY CASE status
            WHEN 'PENDING' THEN 0
            WHEN 'APPROVED' THEN 1
            ELSE 2
        END, postedAt DESC
        """
    )
    suspend fun findFusionCandidatesInWindow(
        amountPaise: Long,
        type: TransactionType,
        minPostedAt: Long,
        maxPostedAt: Long
    ): List<PendingTransactionEntity>

    @Query(
        """
        SELECT * FROM pending_transactions
        WHERE status IN ('PENDING', 'APPROVED')
          AND amount = :amountPaise
          AND (
              type = :oppositeType
              OR (type = 'TRANSFER' AND (matchedAccountId IS NULL OR destinationAccountId IS NULL))
          )
          AND postedAt BETWEEN :minPostedAt AND :maxPostedAt
        ORDER BY CASE WHEN status = 'PENDING' THEN 0 ELSE 1 END, postedAt DESC
        """
    )
    suspend fun findOppositeLegTransferCandidates(
        amountPaise: Long,
        oppositeType: TransactionType,
        minPostedAt: Long,
        maxPostedAt: Long
    ): List<PendingTransactionEntity>

    @Query(
        """
        SELECT * FROM pending_transactions
        WHERE sourcePackage = :sourcePackage
          AND postedAt = :postedAt
        """
    )
    suspend fun findExactSnapshots(
        sourcePackage: String,
        postedAt: Long
    ): List<PendingTransactionEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM pending_transactions WHERE instr(snapshotDigests, :digest) > 0)")
    suspend fun hasSnapshotDigest(digest: String): Boolean

    @Insert
    suspend fun insert(entity: PendingTransactionEntity): Long

    @Insert
    suspend fun insertAll(entities: List<PendingTransactionEntity>)

    @Update
    suspend fun update(entity: PendingTransactionEntity)

    @Query("DELETE FROM pending_transactions")
    suspend fun clear()
}

@Dao
interface MerchantRuleDao {
    @Query("SELECT * FROM merchant_rules WHERE deletedAt IS NULL AND categoryId = :categoryId")
    suspend fun getByCategoryId(categoryId: Long): List<MerchantRuleEntity>

    @Query("SELECT * FROM merchant_rules WHERE deletedAt IS NULL ORDER BY matchCount DESC, lastUpdatedAt DESC")
    suspend fun getAll(): List<MerchantRuleEntity>

    @Query("SELECT * FROM merchant_rules WHERE deletedAt IS NULL ORDER BY matchCount DESC, lastUpdatedAt DESC")
    fun observeAll(): Flow<List<MerchantRuleEntity>>

    @Query("SELECT * FROM merchant_rules WHERE normalizedMerchant = :normalizedMerchant AND deletedAt IS NULL LIMIT 1")
    suspend fun getByMerchant(normalizedMerchant: String): MerchantRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: MerchantRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<MerchantRuleEntity>)

    @Delete
    suspend fun delete(rule: MerchantRuleEntity)

    @Query("DELETE FROM merchant_rules")
    suspend fun clear()
}

@Dao
interface MutedSenderRuleDao {
    @Query("SELECT * FROM muted_sender_rules ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<MutedSenderRuleEntity>>

    @Query("SELECT * FROM muted_sender_rules ORDER BY createdAt DESC, id DESC")
    suspend fun getAll(): List<MutedSenderRuleEntity>

    @Insert
    suspend fun insert(rule: MutedSenderRuleEntity): Long

    @Insert
    suspend fun insertAll(rules: List<MutedSenderRuleEntity>)

    @Query("DELETE FROM muted_sender_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM muted_sender_rules")
    suspend fun clear()
}

@Dao
interface ListenerEventLogDao {
    @Query("SELECT * FROM listener_event_logs ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 20): Flow<List<ListenerEventLogEntity>>

    @Query("SELECT * FROM listener_event_logs ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 20): List<ListenerEventLogEntity>

    @Insert
    suspend fun insert(entry: ListenerEventLogEntity): Long

    @Query(
        """
        DELETE FROM listener_event_logs
        WHERE id NOT IN (
            SELECT id FROM listener_event_logs
            ORDER BY timestamp DESC, id DESC
            LIMIT :maxEntries
        )
        """
    )
    suspend fun trimToLatest(maxEntries: Int = 20)

    @Query("DELETE FROM listener_event_logs")
    suspend fun clear()
}
