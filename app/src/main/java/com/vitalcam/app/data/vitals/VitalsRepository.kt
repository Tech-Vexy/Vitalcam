package com.vitalcam.app.data.vitals

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import kotlinx.coroutines.flow.StateFlow

interface VitalsRepository {
    val snapshot: StateFlow<VitalsSnapshot>

    /** True when the repository emits simulated readings instead of live sensor data. */
    val isDemo: Boolean
        get() = false

    fun setPreviewSurfaceProvider(provider: Preview.SurfaceProvider?) = Unit

    fun setFrontCamera(frontCamera: Boolean) = Unit

    /** Returns an owned copy of the latest camera frame suitable for saving, or null. */
    fun latestPreviewBitmap(): Bitmap? = null

    suspend fun start()

    /**
     * Submits a camera frame for measurement. Implementations take ownership of [image]
     * and must close it before returning, including on error paths.
     */
    fun submitFrame(image: ImageProxy)

    suspend fun stop()

    fun close()
}
