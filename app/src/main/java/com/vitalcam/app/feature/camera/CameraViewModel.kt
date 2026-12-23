package com.vitalcam.app.feature.camera

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import com.vitalcam.app.BuildConfig
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.data.vitals.DemoVitalsRepository
import com.vitalcam.app.data.vitals.SmartSpectraVitalsRepository
import com.vitalcam.app.data.vitals.VitalsReading
import com.vitalcam.app.data.vitals.VitalsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CameraViewModel(
    private val vitalsRepository: VitalsRepository,
) : ViewModel() {
    constructor() : this(
        if (BuildConfig.SMARTSPECTRA_API_KEY.isBlank()) {
            DemoVitalsRepository()
        } else {
            SmartSpectraVitalsRepository()
        },
    )

    private val mutableUiState = MutableStateFlow(CameraUiState())
    private val qualityAnalyzer = CameraQualityAnalyzer()
    private var measurementJob: kotlinx.coroutines.Job? = null
    private var lastVitalsAtMillis = 0L
    private var lastAutoCaptureAtMillis = 0L

    val uiState: StateFlow<CameraUiState> = mutableUiState.asStateFlow()

    init {
        viewModelScope.launch {
            vitalsRepository.snapshot.collect { snapshot ->
                lastVitalsAtMillis = snapshot.updatedAtMillis
                when (mutableUiState.value.phase) {
                    CameraPhase.MEASURING -> {
                        if (snapshot.errorMessage != null && !snapshot.isRunning) {
                            failMeasurement(snapshot.errorMessage)
                        } else {
                            mutableUiState.update { current ->
                                current.copy(reading = snapshot.reading ?: current.reading)
                            }
                            maybeAutoCapture()
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    fun startMeasurement(cameraPermissionGranted: Boolean) {
        if (mutableUiState.value.phase != CameraPhase.IDLE) return
        if (!cameraPermissionGranted) {
            mutableUiState.value = CameraUiState(
                phase = CameraPhase.ERROR,
                errorMessage = "Camera permission is required to measure pulse and breathing.",
            )
            return
        }
        beginMeasurement()
    }

    fun captureNow() {
        val state = mutableUiState.value
        if (state.phase != CameraPhase.MEASURING) return
        if (!state.reading.hasCompleteVitals() || !isReadingFresh()) return
        mutableUiState.update { it.copy(phase = CameraPhase.CAPTURING) }
    }

    fun onCameraFrame(image: ImageProxy) {
        if (mutableUiState.value.phase != CameraPhase.MEASURING || !vitalsRepository.snapshot.value.isRunning) {
            image.close()
            return
        }

        val quality = try {
            qualityAnalyzer.analyze(image)
        } catch (error: Exception) {
            image.close()
            onCameraError(error.message ?: "VitalCam could not analyze the camera frame.")
            return
        }
        val guidance = qualityAnalyzer.guidanceFor(quality)
        mutableUiState.update { current ->
            if (current.phase == CameraPhase.MEASURING) current.copy(guidance = guidance) else current
        }
        if (mutableUiState.value.phase == CameraPhase.MEASURING && vitalsRepository.snapshot.value.isRunning) {
            vitalsRepository.submitFrame(image)
        } else {
            image.close()
        }
    }

    fun onCameraError(message: String) {
        val phase = mutableUiState.value.phase
        if (phase == CameraPhase.CAPTURED) return
        failMeasurement(message)
    }

    fun onCaptureSucceeded(
        capturedAtMillis: Long = System.currentTimeMillis(),
        photo: Bitmap? = null,
    ) {
        if (mutableUiState.value.phase != CameraPhase.CAPTURING) {
            photo?.recycle()
            return
        }
        mutableUiState.update {
            it.copy(
                phase = CameraPhase.CAPTURED,
                capturedAtMillis = capturedAtMillis,
                capturedPhoto = photo,
                captureReading = it.reading,
                errorMessage = null,
            )
        }
    }

    fun onPhotoSaved(photo: SavedPhoto) {
        if (mutableUiState.value.phase == CameraPhase.CAPTURED) {
            lastAutoCaptureAtMillis = System.currentTimeMillis()
            mutableUiState.value.capturedPhoto?.recycle()
            mutableUiState.update {
                it.copy(
                    phase = CameraPhase.MEASURING,
                    capturedPhoto = null,
                    capturedAtMillis = null,
                    captureReading = null,
                )
            }
        }
    }

    fun onSaveFailed() {
        if (mutableUiState.value.phase != CameraPhase.CAPTURED) return
        mutableUiState.value.capturedPhoto?.recycle()
        mutableUiState.update {
            it.copy(
                phase = CameraPhase.MEASURING,
                capturedPhoto = null,
                capturedAtMillis = null,
                captureReading = null,
            )
        }
    }

    fun onCaptureFailed(message: String) {
        if (mutableUiState.value.phase != CameraPhase.CAPTURING) return
        mutableUiState.update {
            it.copy(phase = CameraPhase.MEASURING, errorMessage = null)
        }
    }

    fun dismissError() {
        if (mutableUiState.value.phase == CameraPhase.ERROR) {
            beginMeasurement()
        }
    }

    override fun onCleared() {
        measurementJob?.cancel()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                runCatching { vitalsRepository.stop() }
            } finally {
                vitalsRepository.close()
                this.cancel()
            }
        }
    }

    private fun beginMeasurement() {
        qualityAnalyzer.reset()
        lastVitalsAtMillis = 0L
        mutableUiState.value = CameraUiState(phase = CameraPhase.MEASURING)
        measurementJob?.cancel()
        measurementJob = viewModelScope.launch {
            try {
                vitalsRepository.start()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failMeasurement(
                    error.message ?: "SmartSpectra could not start. Check your connection and try again.",
                )
            }
        }
    }

    private fun maybeAutoCapture() {
        val state = mutableUiState.value
        if (!state.reading.hasCompleteVitals() || !isReadingFresh()) return
        val now = System.currentTimeMillis()
        if (lastAutoCaptureAtMillis != 0L && now - lastAutoCaptureAtMillis < AUTO_CAPTURE_COOLDOWN_MILLIS) {
            return
        }
        mutableUiState.update { it.copy(phase = CameraPhase.CAPTURING) }
    }

    private fun isReadingFresh(): Boolean =
        lastVitalsAtMillis != 0L && System.currentTimeMillis() - lastVitalsAtMillis <= MAX_READING_AGE_MILLIS

    private fun failMeasurement(message: String) {
        measurementJob?.cancel()
        measurementJob = null
        mutableUiState.update {
            it.copy(phase = CameraPhase.ERROR, errorMessage = message)
        }
        viewModelScope.launch { runCatching { vitalsRepository.stop() } }
    }

    private companion object {
        const val MAX_READING_AGE_MILLIS = 45_000L
        const val AUTO_CAPTURE_COOLDOWN_MILLIS = 60_000L
    }
}

private fun VitalsReading?.hasCompleteVitals(): Boolean =
    this?.pulseRateBpm != null && this.breathingRateBpm != null
