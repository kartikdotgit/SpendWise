package com.spendtrack.app.sync

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local-only Room table storing atomic per-table pull cursors and last sync diagnostics.
 * Never synced remotely.
 */
@Entity(tableName = "sync_metadata")
data class SyncMetadataEntity(
    @PrimaryKey val tableName: String,
    val lastServerUpdatedAt: Long = 0L,
    val lastSyncedAtEpochMs: Long? = null,
    val lastError: String? = null,
)
