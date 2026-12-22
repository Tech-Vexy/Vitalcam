package com.vitalcam.app.feature.camera

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import com.vitalcam.app.BuildConfig
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.data.vitals.DemoVitalsRepository
import com.vitalcam.app.data.vitals.SmartSpectraVitalsRepository
import com.vitalcam.app.data.vitals.VitalsRepository
import com.vitalcam.app.data.vitals.VitalsSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

class CameraViewModel(
    private val vitalsRepository: VitalsRepository,
    private val countdownSeconds: Int,
    private val measurementTimeoutMillis: Long,
) : ViewModel() {
    constructor(repository: VitalsRepository) : this(
        repository,
        DEFAULT_COUNTDOWN_SECONDS,
        DEFAULT_MEASUREMENT_TIMEOUT_MILLIS,
    )

    constructor() : this(
        if (BuildConfig.SMARTSPECTRA_API_KEY.isBlank()) {
            DemoVitalsRepository()
        } else {
            SmartSpectraVitalsRepository()
        },
        DEFAULT_COUNTDOWN_SECONDS,
        DEFAULT_MEASUREMENT_TIMEOUT_MILLIS,
    )

    private val mutableUiState = MutableStateFlow(CameraUiState())
    private val qualityAnalyzer = CameraQualityAnalyzer()
    private var measurementJob: kotlinx.coroutines.Job? = null

    val uiState: StateFlow<CameraUiState> = mutableUiState.asStateFlow()

    init {
        viewModelScope.launch {
            vitalsRepository.snapshot.collect { snapshot ->
                if (snapshot.errorMessage != null && mutableUiState.value.phase == CameraPhase.MEASURING) {
                    failMeasurement(snapshot.errorMessage)
                } else if (snapshot.reading != null && mutableUiState.value.phase == CameraPhase.MEASURING) {
                    mutableUiState.update { it.copy(reading = snapshot.reading) }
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

        qualityAnalyzer.reset()
        mutableUiState.value = CameraUiState(
            phase = CameraPhase.MEASURING,
            countdownSeconds = countdownSeconds,
        )
        measurementJob = viewModelScope.launch {
            try {
                vitalsRepository.start()
                repeat(countdownSeconds) { elapsed ->
                    delay(1_000)
                    mutableUiState.update { current ->
                        if (current.phase == CameraPhase.MEASURING) {
                            current.copy(countdownSeconds = countdownSeconds - elapsed - 1)
                        } else {
                            current
                        }
                    }
                }
                val snapshot = withTimeout(measurementTimeoutMillis) {
                    vitalsRepository.snapshot.first { candidate ->
                        val candidateReading = candidate.reading
                        candidateReading != null &&
                            candidateReading.pulseRateBpm != null &&
                            candidateReading.breathingRateBpm != null &&
                            System.currentTimeMillis() - candidate.updatedAtMillis <= MAX_READING_AGE_MILLIS
                    }
                }
                val reading = requireNotNull(snapshot.reading)
                mutableUiState.update { current ->
                    if (current.phase == CameraPhase.MEASURING) {
                        current.copy(phase = CameraPhase.CAPTURING, countdownSeconds = 0, reading = reading)
                    } else {
                        current
                    }
                }
            } catch (error: TimeoutCancellationException) {
                failMeasurement("The measurement took too long. Improve the lighting, hold still, and try again.")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failMeasurement(error.message ?: "SmartSpectra could not complete the measurement. Check your connection and try again.")
            }
        }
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
        if (mutableUiState.value.phase == CameraPhase.CAPTURED || mutableUiState.value.phase == CameraPhase.SAVED) {
            return
        }
        failMeasurement(message)
    }

    fun onCaptureSucceeded(
        capturedAtMillis: Long = System.currentTimeMillis(),
        photo: Bitmap? = null,
    ) {
        if (mutableUiState.value.phase != CameraPhase.CAPTURING) {
            // The capture finished after the user cancelled or changed phase.
            photo?.recycle()
            return
        }
        mutableUiState.update {
            it.copy(
                phase = CameraPhase.CAPTURED,
                capturedAtMillis = capturedAtMillis,
                capturedPhoto = photo,
                errorMessage = null,
            )
        }
        viewModelScope.launch { runCatching { vitalsRepository.stop() } }
    }

    fun onPhotoSaved(photo: SavedPhoto) {
        if (mutableUiState.value.phase == CameraPhase.CAPTURED) {
            // The saved image is now on disk and shown from its URI; release the in-memory copy.
            mutableUiState.update {
                it.copy(phase = CameraPhase.SAVED, savedPhoto = photo, capturedPhoto = null)
            }
        }
    }

    fun onCaptureFailed(message: String) {
        val phase = mutableUiState.value.phase
        if (phase != CameraPhase.MEASURING && phase != CameraPhase.CAPTURING) return
        failMeasurement(message)
    }

    fun cancelMeasurement() {
        measurementJob?.cancel()
        measurementJob = null
        mutableUiState.value = CameraUiState()
        viewModelScope.launch { runCatching { vitalsRepository.stop() } }
    }

    fun dismissError() {
        if (mutableUiState.value.phase == CameraPhase.ERROR) {
            mutableUiState.value = CameraUiState()
            viewModelScope.launch { runCatching { vitalsRepository.stop() } }
        }
    }

    fun startOver() {
        if (mutableUiState.value.phase == CameraPhase.CAPTURED || mutableUiState.value.phase == CameraPhase.SAVED) {
            mutableUiState.value = CameraUiState()
        }
    }

    fun updateQuality(sample: CameraQualitySample) {
        if (mutableUiState.value.phase == CameraPhase.MEASURING) {
            mutableUiState.update { it.copy(guidance = qualityAnalyzer.guidanceFor(sample)) }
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

    private fun failMeasurement(message: String) {
        measurementJob?.cancel()
        measurementJob = null
        mutableUiState.update {
            it.copy(phase = CameraPhase.ERROR, errorMessage = message)
        }
        viewModelScope.launch { runCatching { vitalsRepository.stop() } }
    }

    private companion object {
        const val DEFAULT_COUNTDOWN_SECONDS = 3
        const val DEFAULT_MEASUREMENT_TIMEOUT_MILLIS = 60_000L
        const val MAX_READING_AGE_MILLIS = 30_000L
    }
}