package com.vitalcam.app.feature.camera

import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModelStore
import com.vitalcam.app.data.vitals.VitalsReading
import com.vitalcam.app.data.vitals.VitalsRepository
import com.vitalcam.app.data.vitals.VitalsSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CameraViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()
    private val viewModelStore = ViewModelStore()

    @After
    fun clearViewModels() {
        viewModelStore.clear()
        mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun manualCaptureWorksBeforeVitalsAndAttachesLatestReading() = runTest {
        var now = 100_000L
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository, clock = { now }))

        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
        assertEquals(VitalsStatus.MEASURING, viewModel.uiState.value.vitalsStatus)

        // Camera-first capture is available before SmartSpectra has stable values.
        assertTrue(viewModel.canCaptureNow())
        assertNull(viewModel.uiState.value.lastCapturedInfo)
        viewModel.captureNow()
        assertEquals(CameraPhase.CAPTURING, viewModel.uiState.value.phase)
        assertNull(viewModel.uiState.value.captureReading?.pulseRateBpm)
        assertNull(viewModel.uiState.value.captureReading?.breathingRateBpm)

        viewModel.onCaptureSucceeded(capturedAtMillis = now)
        assertEquals(CameraPhase.CAPTURED, viewModel.uiState.value.phase)
        assertEquals(now, viewModel.uiState.value.capturedAtMillis)
        viewModel.onPhotoSaved()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
        assertEquals(now, viewModel.uiState.value.lastCapturedInfo?.capturedAtMillis)
        assertNull(viewModel.uiState.value.lastCapturedInfo?.reading?.pulseRateBpm)

        viewModel.dismissCapturedInfo()
        assertNull(viewModel.uiState.value.lastCapturedInfo)

        // Once background measurement produces values, the next capture carries them.
        repository.emit(VitalsReading(pulseRateBpm = 72.0, breathingRateBpm = 14.0), updatedAtMillis = now)
        runCurrent()
        viewModel.captureNow()
        assertEquals(CameraPhase.CAPTURING, viewModel.uiState.value.phase)
        assertEquals(72.0, viewModel.uiState.value.captureReading?.pulseRateBpm)
        assertEquals(14.0, viewModel.uiState.value.captureReading?.breathingRateBpm)

        viewModel.onCaptureSucceeded(capturedAtMillis = now + 1_000L)
        viewModel.onPhotoSaved()
        assertEquals(72.0, viewModel.uiState.value.lastCapturedInfo?.reading?.pulseRateBpm)
        assertEquals(14.0, viewModel.uiState.value.lastCapturedInfo?.reading?.breathingRateBpm)
        assertEquals(now + 1_000L, viewModel.uiState.value.lastCapturedInfo?.capturedAtMillis)
    }

    @Test
    fun autoCaptureTriggersOnFacialExpressionChangeAndRespectsCooldown() = runTest {
        var now = 100_000L
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository, clock = { now }))

        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()
        assertTrue(viewModel.uiState.value.autoCaptureEnabled)

        // First valid expression establishes the baseline without capturing.
        repository.emit(
            VitalsReading(
                pulseRateBpm = 72.0,
                breathingRateBpm = 14.0,
                facialExpression = "Neutral",
                facialExpressionConfidence = 88f,
            ),
            updatedAtMillis = now,
        )
        runCurrent()
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(500L)
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)

        // Changing expression triggers capture once it stabilizes.
        repository.emit(
            VitalsReading(
                pulseRateBpm = 72.0,
                breathingRateBpm = 14.0,
                facialExpression = "Happy",
                facialExpressionConfidence = 92f,
            ),
            updatedAtMillis = now,
        )
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)

        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(300L)
        runCurrent()
        assertEquals(CameraPhase.CAPTURING, viewModel.uiState.value.phase)
        assertEquals("Happy", viewModel.uiState.value.captureReading?.facialExpression)

        viewModel.onCaptureSucceeded(capturedAtMillis = now)
        viewModel.onPhotoSaved()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)

        // Within cooldown window -> does not auto-capture again.
        now += 1_000L
        repository.emit(
            VitalsReading(
                pulseRateBpm = 72.0,
                breathingRateBpm = 14.0,
                facialExpression = "Surprise",
                facialExpressionConfidence = 90f,
            ),
            updatedAtMillis = now,
        )
        runCurrent()
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(300L)
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)

        // After cooldown window -> auto-captures again on next change.
        now += 3_000L
        repository.emit(
            VitalsReading(
                pulseRateBpm = 72.0,
                breathingRateBpm = 14.0,
                facialExpression = "Neutral",
                facialExpressionConfidence = 85f,
            ),
            updatedAtMillis = now,
        )
        runCurrent()
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(300L)
        runCurrent()
        assertEquals(CameraPhase.CAPTURING, viewModel.uiState.value.phase)
        assertEquals("Neutral", viewModel.uiState.value.captureReading?.facialExpression)
    }

    @Test
    fun autoCaptureIgnoresLowConfidenceFlickerAndDisabledToggle() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository))

        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()

        repository.emit(
            VitalsReading(facialExpression = "Neutral", facialExpressionConfidence = 85f),
        )
        runCurrent()

        // Low-confidence expression change is ignored.
        repository.emit(
            VitalsReading(facialExpression = "Happy", facialExpressionConfidence = 25f),
        )
        runCurrent()
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(500L)
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)

        // Brief flicker back to baseline cancels pending auto-capture.
        repository.emit(
            VitalsReading(facialExpression = "Happy", facialExpressionConfidence = 90f),
        )
        runCurrent()
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(150L)
        runCurrent()
        repository.emit(
            VitalsReading(facialExpression = "Neutral", facialExpressionConfidence = 85f),
        )
        runCurrent()
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(300L)
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)

        // Disabling auto-capture stops expression-triggered captures.
        viewModel.toggleAutoCapture()
        assertFalse(viewModel.uiState.value.autoCaptureEnabled)
        repository.emit(
            VitalsReading(facialExpression = "Surprise", facialExpressionConfidence = 95f),
        )
        runCurrent()
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(500L)
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
    }

    @Test
    fun recoverableTimestampGapRestartsAndStopsAfterMaxAttempts() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository))

        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()
        assertEquals(1, repository.startCalls)

        repeat(3) { index ->
            repository.emitRecoverableError("Camera stream was interrupted. Tap to retry.")
            runCurrent()
            assertEquals(VitalsStatus.MEASURING, viewModel.uiState.value.vitalsStatus)
            assertEquals("Reconnecting camera…", viewModel.uiState.value.vitalsHint)
            mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(600L)
            runCurrent()
            assertEquals(index + 2, repository.startCalls)
        }

        // Fourth consecutive gap surfaces the error so the user can retry manually.
        repository.emitRecoverableError("Camera stream was interrupted. Tap to retry.")
        runCurrent()
        assertEquals(VitalsStatus.ERROR, viewModel.uiState.value.vitalsStatus)
        assertEquals(
            "Camera stream was interrupted. Tap to retry.",
            viewModel.uiState.value.vitalsErrorMessage,
        )
    }

    @Test
    fun vitalsFailureKeepsCameraReadyAndIsRetryable() = runTest {
        val repository = FakeVitalsRepository()
        repository.startFailure = IllegalStateException("Network unavailable")
        val viewModel = own(CameraViewModel(repository))

        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()

        // Camera preview remains READY while vitals show an inline retry state.
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
        assertEquals(VitalsStatus.ERROR, viewModel.uiState.value.vitalsStatus)
        assertTrue(viewModel.uiState.value.vitalsErrorMessage.orEmpty().contains("Network unavailable"))

        repository.startFailure = null
        viewModel.retryVitals()
        runCurrent()

        assertEquals(VitalsStatus.MEASURING, viewModel.uiState.value.vitalsStatus)
        assertNull(viewModel.uiState.value.vitalsErrorMessage)
    }

    @Test
    fun switchCameraClearsReadingAndRestartsVitals() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository))

        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()
        repository.emit(VitalsReading(pulseRateBpm = 70.0, breathingRateBpm = 14.0))
        runCurrent()
        assertEquals(VitalsStatus.READY, viewModel.uiState.value.vitalsStatus)
        assertTrue(viewModel.uiState.value.isFrontCamera)

        viewModel.switchCamera()
        runCurrent()

        assertFalse(viewModel.uiState.value.isFrontCamera)
        assertNull(viewModel.uiState.value.reading)
        assertEquals(VitalsStatus.MEASURING, viewModel.uiState.value.vitalsStatus)
        assertEquals(2, repository.startCalls)
    }

    @Test
    fun poorCameraQualityUpdatesGuidanceWithoutFailingMeasurement() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository))
        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()

        viewModel.updateQuality(CameraQualitySample(averageLuma = 30f, motion = 0f))
        assertEquals(CameraGuidance.ADD_LIGHT, viewModel.uiState.value.guidance)
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)

        viewModel.updateQuality(CameraQualitySample(averageLuma = 110f, motion = 0.3f))
        assertEquals(CameraGuidance.HOLD_STILL, viewModel.uiState.value.guidance)
    }

    @Test
    fun permissionDenialAndCameraErrorAreRecoverable() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository))

        viewModel.onCameraReady(cameraPermissionGranted = false)
        assertEquals(CameraPhase.ERROR, viewModel.uiState.value.phase)
        assertEquals(0, repository.startCalls)

        viewModel.dismissError()
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
        assertEquals(1, repository.startCalls)

        viewModel.onCameraError("Camera disconnected")
        assertEquals(CameraPhase.ERROR, viewModel.uiState.value.phase)
        assertEquals("Camera disconnected", viewModel.uiState.value.errorMessage)

        viewModel.dismissError()
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun flashCyclesOffAutoOnOff() = runTest {
        val viewModel = own(CameraViewModel(FakeVitalsRepository()))
        assertEquals(CameraFlashMode.OFF, viewModel.uiState.value.flashMode)
        viewModel.cycleFlashMode()
        assertEquals(CameraFlashMode.AUTO, viewModel.uiState.value.flashMode)
        viewModel.cycleFlashMode()
        assertEquals(CameraFlashMode.ON, viewModel.uiState.value.flashMode)
        viewModel.cycleFlashMode()
        assertEquals(CameraFlashMode.OFF, viewModel.uiState.value.flashMode)
    }

    @Test
    fun hostStopPausesVitalsAndResumeRestartsCleanly() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository))

        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()
        repository.emit(VitalsReading(pulseRateBpm = 72.0, breathingRateBpm = 14.0), statusHint = "Hold still")
        runCurrent()
        assertEquals(VitalsStatus.READY, viewModel.uiState.value.vitalsStatus)
        assertEquals("Hold still", viewModel.uiState.value.vitalsHint)

        viewModel.captureNow()
        viewModel.onCaptureSucceeded(capturedAtMillis = 50_000L)
        viewModel.onPhotoSaved()
        assertEquals(50_000L, viewModel.uiState.value.lastCapturedInfo?.capturedAtMillis)

        viewModel.onHostStopped()
        runCurrent()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
        assertEquals(VitalsStatus.IDLE, viewModel.uiState.value.vitalsStatus)
        assertNull(viewModel.uiState.value.reading)
        assertNull(viewModel.uiState.value.vitalsHint)
        assertNull(viewModel.uiState.value.lastCapturedInfo)

        viewModel.onPreviewSurfaceProvider(null)
        runCurrent()
        assertEquals(1, repository.startCalls)

        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()
        assertEquals(VitalsStatus.MEASURING, viewModel.uiState.value.vitalsStatus)
        assertEquals(2, repository.startCalls)
    }

    @Test
    fun hostStopCancelsPendingCapture() = runTest {
        val repository = FakeVitalsRepository(demo = false)
        val viewModel = own(CameraViewModel(repository))

        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()
        assertEquals(VitalsStatus.IDLE, viewModel.uiState.value.vitalsStatus)

        viewModel.captureNow()
        assertEquals(CameraPhase.CAPTURING, viewModel.uiState.value.phase)

        viewModel.onHostStopped()
        runCurrent()

        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
        assertNull(viewModel.uiState.value.captureReading)
        assertEquals(0, repository.startCalls)
    }

    @Test
    fun captureAndSaveFailuresReturnToReady() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository))
        viewModel.onCameraReady(cameraPermissionGranted = true)
        runCurrent()

        repository.emit(VitalsReading(pulseRateBpm = 72.0, breathingRateBpm = 14.0))
        runCurrent()

        viewModel.captureNow()
        assertEquals(CameraPhase.CAPTURING, viewModel.uiState.value.phase)
        viewModel.onCaptureFailed("Encode failed")
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
        assertNull(viewModel.uiState.value.captureReading)
        // The failure reason is shown to the user, then cleared on dismiss.
        assertEquals("Encode failed", viewModel.uiState.value.captureErrorMessage)
        viewModel.dismissCaptureError()
        assertNull(viewModel.uiState.value.captureErrorMessage)

        viewModel.captureNow()
        viewModel.onCaptureSucceeded()
        assertEquals(CameraPhase.CAPTURED, viewModel.uiState.value.phase)
        viewModel.onSaveFailed()
        assertEquals(CameraPhase.READY, viewModel.uiState.value.phase)
        assertNull(viewModel.uiState.value.capturedAtMillis)
    }

    private class FakeVitalsRepository(private val demo: Boolean = true) : VitalsRepository {
        private val mutableSnapshot = MutableStateFlow(VitalsSnapshot())
        override val snapshot: StateFlow<VitalsSnapshot> = mutableSnapshot
        override val isDemo: Boolean = demo
        var startCalls = 0
        var stopCalls = 0
        var startFailure: Throwable? = null

        override suspend fun start() {
            startCalls += 1
            startFailure?.let {
                mutableSnapshot.value = VitalsSnapshot(isRunning = false, errorMessage = it.message)
                throw it
            }
            mutableSnapshot.value = VitalsSnapshot(isRunning = true)
        }

        override fun submitFrame(image: ImageProxy) {
            image.close()
        }

        override suspend fun stop() {
            stopCalls += 1
            mutableSnapshot.value = mutableSnapshot.value.copy(isRunning = false)
        }

        override fun close() = Unit

        fun emit(
            reading: VitalsReading,
            updatedAtMillis: Long = System.currentTimeMillis(),
            statusHint: String? = null,
        ) {
            mutableSnapshot.value = mutableSnapshot.value.copy(
                reading = reading,
                statusHint = statusHint,
                errorMessage = null,
                isRecoverableError = false,
                updatedAtMillis = updatedAtMillis,
            )
        }

        fun emitRecoverableError(message: String) {
            mutableSnapshot.value = mutableSnapshot.value.copy(
                errorMessage = message,
                isRunning = false,
                isRecoverableError = true,
            )
        }
    }

    private fun own(viewModel: CameraViewModel): CameraViewModel = viewModel.apply {
        viewModelStore.put("camera", this)
    }
}
