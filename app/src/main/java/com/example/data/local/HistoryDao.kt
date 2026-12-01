package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {
    @Query("SELECT * FROM processing_history ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM processing_history ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntity>>

    @Query(
        """
        SELECT * FROM processing_history
        WHERE originalFileName LIKE '%' || :query || '%'
           OR outputFileName LIKE '%' || :query || '%'
           OR operationType LIKE '%' || :query || '%'
        ORDER BY timestampMillis DESC
        """
    )
    fun search(query: String): Flow<List<HistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: HistoryEntity): Long

    @Query("DELETE FROM processing_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM processing_history")
    suspend fun clearAll()
}
