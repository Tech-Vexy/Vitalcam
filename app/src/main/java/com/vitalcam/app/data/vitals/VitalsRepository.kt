package com.vitalcam.app.data.vitals

import androidx.camera.core.ImageProxy
import kotlinx.coroutines.flow.StateFlow

interface VitalsRepository {
    val snapshot: StateFlow<VitalsSnapshot>

    /** True when the repository emits simulated readings instead of live sensor data. */
    val isDemo: Boolean
        get() = false

    suspend fun start()

    /**
     * Submits a camera frame for measurement. Implementations take ownership of [image]
     * and must close it before returning, including on error paths.
     */
    fun submitFrame(image: ImageProxy)

    suspend fun stop()

    fun close()
}