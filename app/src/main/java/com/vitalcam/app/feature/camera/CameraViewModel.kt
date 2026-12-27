package com.vitalcam.app.feature.camera

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitalcam.app.BuildConfig
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.data.vitals.DemoVitalsRepository
import com.vitalcam.app.data.vitals.SmartSpectraVitalsRepository
import com.vitalcam.app.data.vitals.VitalsReading
import com.vitalcam.app.data.vitals.VitalsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CameraViewModel(
    private val vitalsRepository: VitalsRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    constructor() : this(
        if (BuildConfig.SMARTSPECTRA_API_KEY.isBlank()) {
            DemoVitalsRepository()
        } else {
            SmartSpectraVitalsRepository()
        },
    )

    private val mutableUiState = MutableStateFlow(
        CameraUiState(isDemoMode = vitalsRepository.isDemo),
    )
    private val qualityAnalyzer = CameraQualityAnalyzer()
    private var vitalsJob: Job? = null
    private var expressionStabilityJob: Job? = null
    private var previewSurfaceProvider: Preview.SurfaceProvider? = null
    private var lastVitalsAtMillis = 0L
    private var lastAutoCaptureAtMillis = 0L
    private var lastQualityAnalysisAtMillis = 0L
    private var lastExpression: String? = null
    private var pendingExpression: String? = null
    private var gapRecoveryAttempts = 0

    val uiState: StateFlow<CameraUiState> = mutableUiState.asStateFlow()

    init {
        viewModelScope.launch {
            vitalsRepository.snapshot.collect { snapshot ->
                val state = mutableUiState.value
                if (state.vitalsStatus == VitalsStatus.IDLE) return@collect
                if (snapshot.errorMessage != null && !snapshot.isRunning) {
                    if (snapshot.isRecoverableError) {
                        handleRecoverableGap(snapshot.errorMessage)
                    } else {
                        failVitals(snapshot.errorMessage)
                    }
                    return@collect
                }
                val newReading = snapshot.reading
                if (newReading != null && newReading.hasAny) {
                    lastVitalsAtMillis = snapshot.updatedAtMillis
                    gapRecoveryAttempts = 0
                    val isComplete = newReading.hasComplete
                    mutableUiState.update { current ->
                        current.copy(
                            reading = newReading,
                            vitalsStatus = if (isComplete) VitalsStatus.READY else VitalsStatus.MEASURING,
                            vitalsHint = snapshot.statusHint,
                            vitalsErrorMessage = null,
                        )
                    }
                    onExpressionObserved(newReading)
                } else {
                    mutableUiState.update { current ->
                        current.copy(
                            vitalsHint = snapshot.statusHint,
                            vitalsErrorMessage = snapshot.errorMessage,
                        )
                    }
                }
            }
        }
    }

    /**
     * Activates the camera immediately once permission is granted and starts
     * live vitals measurement alongside the preview. Vitals errors show an
     * inline retry state in the side vitals panel instead of blacking out the camera.
     */
    fun onCameraReady(cameraPermissionGranted: Boolean) {
        if (!cameraPermissionGranted) {
            mutableUiState.update {
                it.copy(
                    phase = CameraPhase.ERROR,
                    errorMessage = "Camera permission is required to open the camera and take photos.",
                )
            }
            return
        }
        val state = mutableUiState.value
        if (state.phase == CameraPhase.IDLE) {
            mutableUiState.update { it.copy(phase = CameraPhase.READY, errorMessage = null) }
        }
        if (mutableUiState.value.vitalsStatus == VitalsStatus.IDLE && canStartVitals()) {
            beginVitals()
        }
    }

    fun onPreviewSurfaceProvider(provider: Preview.SurfaceProvider?) {
        previewSurfaceProvider = provider
        vitalsRepository.setPreviewSurfaceProvider(provider)
        val state = mutableUiState.value
        if (provider != null && state.phase == CameraPhase.READY && state.vitalsStatus == VitalsStatus.IDLE) {
            beginVitals()
        }
    }

    private fun canStartVitals(): Boolean =
        vitalsRepository.isDemo || previewSurfaceProvider != null

    /**
     * Stops the active SmartSpectra session while the camera screen is stopped
     * (e.g. backgrounded or viewing the gallery) so returning starts a fresh
     * timestamp timeline instead of triggering a timestamp gap error.
     */
    fun onHostStopped() {
        val state = mutableUiState.value
        if (state.phase == CameraPhase.CAPTURING) {
            mutableUiState.update {
                it.copy(phase = CameraPhase.READY, captureReading = null)
            }
        }
        if (state.vitalsStatus == VitalsStatus.IDLE) return
        stopVitalsInternal()
        lastVitalsAtMillis = 0L
        resetExpressionTracking()
        gapRecoveryAttempts = 0
        mutableUiState.update {
            it.copy(
                vitalsStatus = VitalsStatus.IDLE,
                vitalsHint = null,
                guidance = CameraGuidance.WAITING,
                reading = null,
                lastCapturedInfo = null,
                captureErrorMessage = null,
            )
        }
    }

    /** Kept for direct start callers; delegates to [onCameraReady]. */
    fun startMeasurement(cameraPermissionGranted: Boolean) = onCameraReady(cameraPermissionGranted)

    /**
     * Captures a photo as soon as the camera is ready. SmartSpectra keeps
     * measuring in the background, and the latest available reading is attached
     * as metadata even when it is partial or not yet available.
     */
    fun captureNow() {
        val state = mutableUiState.value
        if (state.phase != CameraPhase.READY) return
        mutableUiState.update {
            it.copy(
                phase = CameraPhase.CAPTURING,
                captureReading = state.reading ?: VitalsReading(observedAtMillis = clock()),
            )
        }
    }

    /** Switches between front and rear cameras and restarts vitals for the new subject. */
    fun switchCamera() {
        val state = mutableUiState.value
        if (state.phase == CameraPhase.CAPTURING || state.phase == CameraPhase.CAPTURED) return
        mutableUiState.update { it.copy(isFrontCamera = !it.isFrontCamera) }
        beginVitals()
    }

    fun cycleFlashMode() {
        mutableUiState.update { current ->
            val next = when (current.flashMode) {
                CameraFlashMode.OFF -> CameraFlashMode.AUTO
                CameraFlashMode.AUTO -> CameraFlashMode.ON
                CameraFlashMode.ON -> CameraFlashMode.OFF
            }
            current.copy(flashMode = next)
        }
    }

    fun toggleAutoCapture() {
        val next = !mutableUiState.value.autoCaptureEnabled
        mutableUiState.update { it.copy(autoCaptureEnabled = next) }
        if (!next) {
            expressionStabilityJob?.cancel()
            expressionStabilityJob = null
            pendingExpression = null
        }
    }

    fun retryVitals() {
        beginVitals()
    }

    fun onCameraFrame(image: ImageProxy) {
        val state = mutableUiState.value
        val vitalsActive = state.vitalsStatus == VitalsStatus.MEASURING ||
            state.vitalsStatus == VitalsStatus.READY
        if (!vitalsActive || !vitalsRepository.snapshot.value.isRunning) {
            image.close()
            return
        }

        // Analyze lighting and motion a few times per second, not on every frame:
        // the guidance changes slowly, and the other frames still go to measurement.
        val now = clock()
        if (now - lastQualityAnalysisAtMillis < QUALITY_ANALYSIS_INTERVAL_MILLIS) {
            vitalsRepository.submitFrame(image)
            return
        }
        lastQualityAnalysisAtMillis = now

        val quality = try {
            qualityAnalyzer.analyze(image)
        } catch (error: Exception) {
            image.close()
            failVitals(error.message ?: "Could not analyze the camera frame.")
            return
        }
        updateQuality(quality)
        val updatedState = mutableUiState.value
        val stillActive = updatedState.vitalsStatus == VitalsStatus.MEASURING ||
            updatedState.vitalsStatus == VitalsStatus.READY
        if (stillActive && vitalsRepository.snapshot.value.isRunning) {
            vitalsRepository.submitFrame(image)
        } else {
            image.close()
        }
    }

    fun updateQuality(sample: CameraQualitySample) {
        val guidance = qualityAnalyzer.guidanceFor(sample)
        mutableUiState.update { current ->
            if (current.vitalsStatus == VitalsStatus.MEASURING ||
                current.vitalsStatus == VitalsStatus.READY
            ) {
                current.copy(guidance = guidance)
            } else {
                current
            }
        }
    }

    fun onCameraError(message: String) {
        if (mutableUiState.value.phase == CameraPhase.CAPTURED) return
        stopVitalsInternal()
        mutableUiState.update {
            it.copy(phase = CameraPhase.ERROR, errorMessage = message)
        }
    }

    fun onCaptureSucceeded(
        capturedAtMillis: Long = clock(),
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
                captureReading = it.captureReading ?: it.reading,
                errorMessage = null,
            )
        }
    }

    fun onPhotoSaved(photo: SavedPhoto? = null) {
        if (mutableUiState.value.phase == CameraPhase.CAPTURED) {
            val savedAtMillis = photo?.capturedAtMillis
                ?: mutableUiState.value.capturedAtMillis
                ?: clock()
            val savedReading = photo?.reading
                ?: mutableUiState.value.captureReading
                ?: mutableUiState.value.reading
                ?: VitalsReading(observedAtMillis = savedAtMillis)
            lastAutoCaptureAtMillis = clock()
            mutableUiState.value.capturedPhoto?.recycle()
            mutableUiState.update {
                it.copy(
                    phase = CameraPhase.READY,
                    capturedPhoto = null,
                    capturedAtMillis = null,
                    captureReading = null,
                    lastCapturedInfo = CapturedVitalsInfo(
                        reading = savedReading,
                        capturedAtMillis = savedAtMillis,
                        isDemoMode = it.isDemoMode,
                    ),
                )
            }
        }
    }

    fun dismissCapturedInfo() {
        if (mutableUiState.value.lastCapturedInfo != null) {
            mutableUiState.update { it.copy(lastCapturedInfo = null) }
        }
    }

    fun onSaveFailed() {
        if (mutableUiState.value.phase != CameraPhase.CAPTURED) return
        mutableUiState.value.capturedPhoto?.recycle()
        mutableUiState.update {
            it.copy(
                phase = CameraPhase.READY,
                capturedPhoto = null,
                capturedAtMillis = null,
                captureReading = null,
            )
        }
    }

    fun onCaptureFailed(message: String) {
        if (mutableUiState.value.phase != CameraPhase.CAPTURING) return
        mutableUiState.update {
            it.copy(
                phase = CameraPhase.READY,
                captureReading = null,
                captureErrorMessage = message,
            )
        }
    }

    fun dismissCaptureError() {
        if (mutableUiState.value.captureErrorMessage != null) {
            mutableUiState.update { it.copy(captureErrorMessage = null) }
        }
    }

    fun dismissError() {
        if (mutableUiState.value.phase == CameraPhase.ERROR) {
            mutableUiState.update {
                it.copy(phase = CameraPhase.READY, errorMessage = null)
            }
            beginVitals()
        }
    }

    fun canCaptureNow(): Boolean = mutableUiState.value.phase == CameraPhase.READY

    fun capturePreviewBitmap(): Bitmap? = vitalsRepository.latestPreviewBitmap()

    override fun onCleared() {
        vitalsJob?.cancel()
        expressionStabilityJob?.cancel()
        vitalsRepository.setPreviewSurfaceProvider(null)
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                runCatching { vitalsRepository.stop() }
            } finally {
                vitalsRepository.close()
                this.cancel()
            }
        }
    }

    private fun beginVitals() {
        if (!vitalsRepository.isDemo && previewSurfaceProvider == null) return
        qualityAnalyzer.reset()
        lastVitalsAtMillis = 0L
        lastQualityAnalysisAtMillis = 0L
        resetExpressionTracking()
        gapRecoveryAttempts = 0
        mutableUiState.update {
            it.copy(
                vitalsStatus = VitalsStatus.MEASURING,
                vitalsHint = null,
                vitalsErrorMessage = null,
                guidance = CameraGuidance.WAITING,
                reading = null,
            )
        }
        vitalsJob?.cancel()
        vitalsJob = viewModelScope.launch {
            try {
                runCatching { vitalsRepository.stop() }
                vitalsRepository.setFrontCamera(mutableUiState.value.isFrontCamera)
                vitalsRepository.start()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failVitals(
                    error.message ?: "Vitals unavailable right now. Tap to retry.",
                )
            }
        }
    }

    private fun handleRecoverableGap(message: String) {
        if (gapRecoveryAttempts >= MAX_GAP_RECOVERY_ATTEMPTS) {
            failVitals(message)
            return
        }
        gapRecoveryAttempts += 1
        expressionStabilityJob?.cancel()
        expressionStabilityJob = null
        pendingExpression = null
        vitalsJob?.cancel()
        vitalsJob = viewModelScope.launch {
            mutableUiState.update {
                it.copy(
                    vitalsStatus = VitalsStatus.MEASURING,
                    vitalsHint = RECONNECTING_HINT,
                    vitalsErrorMessage = null,
                )
            }
            delay(GAP_RECOVERY_DELAY_MILLIS)
            try {
                runCatching { vitalsRepository.stop() }
                vitalsRepository.setFrontCamera(mutableUiState.value.isFrontCamera)
                vitalsRepository.start()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failVitals(error.message ?: message)
            }
        }
    }

    private fun stopVitalsInternal() {
        vitalsJob?.cancel()
        vitalsJob = null
        expressionStabilityJob?.cancel()
        expressionStabilityJob = null
        viewModelScope.launch { runCatching { vitalsRepository.stop() } }
    }

    private fun failVitals(message: String) {
        vitalsJob?.cancel()
        vitalsJob = null
        resetExpressionTracking()
        lastVitalsAtMillis = 0L
        mutableUiState.update {
            it.copy(
                vitalsStatus = VitalsStatus.ERROR,
                vitalsHint = null,
                vitalsErrorMessage = message,
                reading = null,
                guidance = CameraGuidance.WAITING,
            )
        }
        viewModelScope.launch { runCatching { vitalsRepository.stop() } }
    }

    private fun resetExpressionTracking() {
        expressionStabilityJob?.cancel()
        expressionStabilityJob = null
        lastExpression = null
        pendingExpression = null
    }

    private fun onExpressionObserved(reading: VitalsReading) {
        val expression = reading.facialExpression?.takeIf { it.isNotBlank() } ?: return
        val confidence = reading.facialExpressionConfidence
        if (confidence != null && confidence < MIN_EXPRESSION_CONFIDENCE) return

        // Treat the first valid expression as the baseline instead of capturing immediately.
        if (lastExpression == null) {
            lastExpression = expression
            pendingExpression = null
            expressionStabilityJob?.cancel()
            expressionStabilityJob = null
            return
        }

        if (expression == lastExpression) {
            pendingExpression = null
            expressionStabilityJob?.cancel()
            expressionStabilityJob = null
            return
        }

        if (expression == pendingExpression) return

        pendingExpression = expression
        expressionStabilityJob?.cancel()
        expressionStabilityJob = viewModelScope.launch {
            delay(EXPRESSION_STABILITY_MILLIS)
            if (pendingExpression != expression) return@launch
            lastExpression = expression
            pendingExpression = null
            val state = mutableUiState.value
            if (!state.autoCaptureEnabled || state.phase != CameraPhase.READY) return@launch
            val now = clock()
            if (lastAutoCaptureAtMillis != 0L && now - lastAutoCaptureAtMillis < AUTO_CAPTURE_COOLDOWN_MILLIS) {
                return@launch
            }
            val latestReading = state.reading ?: reading
            mutableUiState.update {
                it.copy(
                    phase = CameraPhase.CAPTURING,
                    captureReading = latestReading,
                )
            }
        }
    }

    private companion object {
        const val AUTO_CAPTURE_COOLDOWN_MILLIS = 3_000L
        const val EXPRESSION_STABILITY_MILLIS = 300L
        const val MIN_EXPRESSION_CONFIDENCE = 40f
        const val QUALITY_ANALYSIS_INTERVAL_MILLIS = 250L
        const val MAX_GAP_RECOVERY_ATTEMPTS = 3
        const val GAP_RECOVERY_DELAY_MILLIS = 600L
        const val RECONNECTING_HINT = "Reconnecting camera…"
    }
}
