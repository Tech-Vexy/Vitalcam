package com.vitalcam.app.data.photo

import android.net.Uri
import com.vitalcam.app.data.vitals.VitalsReading

data class SavedPhoto(
    val uri: Uri,
    val reading: VitalsReading,
    val capturedAtMillis: Long,
    val insight: String? = null,
)