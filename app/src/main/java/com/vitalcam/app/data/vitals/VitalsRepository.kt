package com.vitalcam.app.data.vitals

import androidx.camera.core.ImageProxy
import kotlinx.coroutines.flow.StateFlow

interface VitalsRepository {
    val snapshot: StateFlow<VitalsSnapshot>

    suspend fun start()

    fun submitFrame(image: ImageProxy)

    suspend fun stop()

    fun close()
}