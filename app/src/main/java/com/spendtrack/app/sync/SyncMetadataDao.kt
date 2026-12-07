package com.spendtrack.app.sync

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncMetadataDao {
    @Query("SELECT * FROM sync_metadata WHERE tableName = :tableName LIMIT 1")
    suspend fun getByTable(tableName: String): SyncMetadataEntity?

    @Query("SELECT * FROM sync_metadata ORDER BY tableName ASC")
    suspend fun getAll(): List<SyncMetadataEntity>

    @Query("SELECT * FROM sync_metadata ORDER BY tableName ASC")
    fun observeAll(): Flow<List<SyncMetadataEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metadata: SyncMetadataEntity)

    @Query("DELETE FROM sync_metadata")
    suspend fun clear()
}
