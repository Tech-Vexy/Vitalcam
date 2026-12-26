package com.vitalcam.app.data.local

import android.net.Uri
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.data.vitals.VitalsReading

@Entity(
    tableName = "photo_entries",
    indices = [Index(value = ["photoUri"], unique = true)],
)
data class PhotoEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val photoUri: String,
    val pulseRateBpm: Double?,
    val breathingRateBpm: Double?,
    val capturedAtMillis: Long,
    val insight: String? = null,
    val facialExpression: String? = null,
    val facialExpressionConfidence: Float? = null,
)

fun PhotoEntryEntity.toSavedPhoto(): SavedPhoto = SavedPhoto(
    uri = Uri.parse(photoUri),
    reading = VitalsReading(
        pulseRateBpm = pulseRateBpm,
        breathingRateBpm = breathingRateBpm,
        facialExpression = facialExpression,
        facialExpressionConfidence = facialExpressionConfidence,
        observedAtMillis = capturedAtMillis,
    ),
    capturedAtMillis = capturedAtMillis,
    insight = insight,
)