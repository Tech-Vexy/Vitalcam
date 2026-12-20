package com.vitalcam.app.data.photo

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.vitalcam.app.data.vitals.VitalsReading
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PhotoRepository(context: Context) {
    private val appContext = context.applicationContext
    private val contentResolver = appContext.contentResolver

    fun hasRequiredStoragePermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun save(
        source: Bitmap,
        reading: VitalsReading,
        capturedAtMillis: Long,
    ): SavedPhoto = withContext(Dispatchers.IO) {
        require(reading.pulseRateBpm != null && reading.breathingRateBpm != null) {
            "Both stable pulse and breathing readings are required to save a VitalCam photo."
        }
        if (!hasRequiredStoragePermission()) {
            throw SecurityException("Storage permission is required to save photos on this Android version.")
        }

        val stampedBitmap = PhotoBadgeRenderer.stamp(source, reading, capturedAtMillis)
        var insertedUri: Uri? = null
        try {
            val displayName = "VitalCam_$capturedAtMillis.jpg"
            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, MIME_TYPE_JPEG)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/VitalCam")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                } else {
                    put(MediaStore.Images.Media.DATA, legacyFilePath(displayName))
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val uri = contentResolver.insert(collection, contentValues)
                ?: throw IOException("MediaStore could not create the photo entry.")
            insertedUri = uri
            val output = contentResolver.openOutputStream(uri, "w")
                ?: throw IOException("MediaStore could not open the photo for writing.")
            output.use { stream ->
                if (!stampedBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) {
                    throw IOException("VitalCam could not encode the stamped photo.")
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val publishedValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                if (contentResolver.update(uri, publishedValues, null, null) == 0) {
                    throw IOException("MediaStore could not publish the saved photo.")
                }
            }
            SavedPhoto(uri, reading, capturedAtMillis)
        } catch (error: Exception) {
            insertedUri?.let { uri -> runCatching { contentResolver.delete(uri, null, null) } }
            throw error
        } finally {
            stampedBitmap.recycle()
        }
    }

    suspend fun delete(uri: Uri): Int = withContext(Dispatchers.IO) {
        contentResolver.delete(uri, null, null)
    }

    @Suppress("DEPRECATION")
    private fun legacyFilePath(displayName: String): String {
        val picturesDirectory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val albumDirectory = File(picturesDirectory, "VitalCam")
        if (!albumDirectory.exists() && !albumDirectory.mkdirs()) {
            throw IOException("VitalCam could not create its Pictures folder.")
        }
        return File(albumDirectory, displayName).absolutePath
    }

    private companion object {
        const val MIME_TYPE_JPEG = "image/jpeg"
        const val JPEG_QUALITY = 95
    }
}