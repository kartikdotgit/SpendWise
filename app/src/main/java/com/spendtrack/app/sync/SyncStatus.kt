package com.spendtrack.app.sync

/**
 * Sync lifecycle state for every synced local Room entity.
 */
enum class SyncStatus {
    PENDING_CREATE,
    PENDING_UPDATE,
    PENDING_DELETE,
    SYNCED;

    fun nextOnLocalUpdate(): SyncStatus = when (this) {
        PENDING_CREATE -> PENDING_CREATE
        PENDING_UPDATE -> PENDING_UPDATE
        PENDING_DELETE -> PENDING_DELETE
        SYNCED -> PENDING_UPDATE
    }

    fun nextOnRevive(serverUpdatedAt: Long?): SyncStatus =
        if (serverUpdatedAt != null) PENDING_UPDATE else PENDING_CREATE
}
