package com.vitalcam.app.feature.camera

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import com.vitalcam.app.data.vitals.VitalsReading

data class CameraQualitySample(
    val averageLuma: Float,
    val motion: Float,
)

enum class CameraGuidance {
    WAITING,
    ADD_LIGHT,
    HOLD_STILL,
    STEADY,
}

enum class CameraPhase {
    IDLE,
    READY,
    CAPTURING,
    CAPTURED,
    ERROR,
}

enum class VitalsStatus {
    IDLE,
    MEASURING,
    READY,
    ERROR,
}

enum class CameraFlashMode {
    OFF,
    AUTO,
    ON,
}

data class CapturedVitalsInfo(
    val reading: VitalsReading,
    val capturedAtMillis: Long,
    val isDemoMode: Boolean = false,
)

data class CameraUiState(
    val phase: CameraPhase = CameraPhase.IDLE,
    val isFrontCamera: Boolean = true,
    val flashMode: CameraFlashMode = CameraFlashMode.OFF,
    val autoCaptureEnabled: Boolean = false,
    val isDemoMode: Boolean = false,
    val vitalsStatus: VitalsStatus = VitalsStatus.IDLE,
    val vitalsHint: String? = null,
    val vitalsErrorMessage: String? = null,
    val guidance: CameraGuidance = CameraGuidance.WAITING,
    val reading: VitalsReading? = null,
    val capturedAtMillis: Long? = null,
    val capturedPhoto: Bitmap? = null,
    val captureReading: VitalsReading? = null,
    val lastCapturedInfo: CapturedVitalsInfo? = null,
    val errorMessage: String? = null,
    val captureErrorMessage: String? = null,
)

class CameraQualityAnalyzer {
    private var previousSamples: IntArray? = null

    @Synchronized
    fun analyze(image: ImageProxy): CameraQualitySample {
        val plane = image.planes.firstOrNull() ?: return CameraQualitySample(0f, 0f)
        val buffer = plane.buffer
        val start = buffer.position()
        val samples = IntArray(SAMPLE_COUNT)
        var total = 0
        var sampleIndex = 0

        for (row in 0 until GRID_SIZE) {
            val y = row * (image.height - 1).coerceAtLeast(0) / (GRID_SIZE - 1)
            for (column in 0 until GRID_SIZE) {
                val x = column * (image.width - 1).coerceAtLeast(0) / (GRID_SIZE - 1)
                val index = start + y * plane.rowStride + x * plane.pixelStride
                val luma = if (index in start until buffer.limit()) buffer.get(index).toInt() and 0xFF else 0
                samples[sampleIndex++] = luma
                total += luma
            }
        }

        val motion = previousSamples?.let { previous ->
            samples.indices.sumOf { index -> kotlin.math.abs(samples[index] - previous[index]) }.toFloat() /
                (SAMPLE_COUNT * 255f)
        } ?: 0f
        previousSamples = samples
        return CameraQualitySample(total.toFloat() / SAMPLE_COUNT, motion)
    }

    fun guidanceFor(sample: CameraQualitySample): CameraGuidance = when {
        sample.averageLuma < MINIMUM_LUMA -> CameraGuidance.ADD_LIGHT
        sample.motion > MAXIMUM_MOTION -> CameraGuidance.HOLD_STILL
        else -> CameraGuidance.STEADY
    }

    @Synchronized
    fun reset() {
        previousSamples = null
    }

    private companion object {
        const val GRID_SIZE = 8
        const val SAMPLE_COUNT = GRID_SIZE * GRID_SIZE
        const val MINIMUM_LUMA = 48f
        const val MAXIMUM_MOTION = 0.16f
    }
}