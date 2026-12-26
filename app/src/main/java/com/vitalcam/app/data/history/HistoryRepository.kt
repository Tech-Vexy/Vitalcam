package com.vitalcam.app.data.history

import com.vitalcam.app.data.local.PhotoEntryDao
import com.vitalcam.app.data.local.PhotoEntryEntity
import com.vitalcam.app.data.local.toSavedPhoto
import com.vitalcam.app.data.photo.SavedPhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class HistoryRepository(
    private val photoEntryDao: PhotoEntryDao,
) {
    fun observeEntries(): Flow<List<PhotoEntryEntity>> = photoEntryDao.observeAll()

    fun observePhoto(entryId: Long): Flow<SavedPhoto?> = photoEntryDao.observeById(entryId)
        .map { entry -> entry?.toSavedPhoto() }

    suspend fun save(photo: SavedPhoto): Long = photoEntryDao.insert(
        PhotoEntryEntity(
            photoUri = photo.uri.toString(),
            pulseRateBpm = photo.reading.pulseRateBpm,
            breathingRateBpm = photo.reading.breathingRateBpm,
            capturedAtMillis = photo.capturedAtMillis,
            facialExpression = photo.reading.facialExpression,
            facialExpressionConfidence = photo.reading.facialExpressionConfidence,
        ),
    )

    suspend fun recentEntries(limit: Int = 5): List<PhotoEntryEntity> = photoEntryDao.recent(limit)

    suspend fun updateInsight(entryId: Long, insight: String) {
        photoEntryDao.updateInsight(entryId, insight)
    }

    suspend fun delete(entryId: Long) {
        photoEntryDao.deleteById(entryId)
    }
}