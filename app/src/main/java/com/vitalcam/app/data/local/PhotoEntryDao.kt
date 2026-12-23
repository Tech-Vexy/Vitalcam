package com.vitalcam.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoEntryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: PhotoEntryEntity): Long

    @Query("SELECT * FROM photo_entries ORDER BY capturedAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<PhotoEntryEntity>>

    @Query("SELECT * FROM photo_entries WHERE id = :entryId LIMIT 1")
    fun observeById(entryId: Long): Flow<PhotoEntryEntity?>

    @Query("SELECT * FROM photo_entries ORDER BY capturedAtMillis DESC, id DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<PhotoEntryEntity>

    @Query("UPDATE photo_entries SET insight = :insight WHERE id = :entryId")
    suspend fun updateInsight(entryId: Long, insight: String)

    @Query("DELETE FROM photo_entries WHERE id = :entryId")
    suspend fun deleteById(entryId: Long)
}