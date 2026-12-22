package com.vitalcam.app.feature.camera

import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModelStore
import com.vitalcam.app.data.vitals.VitalsReading
import com.vitalcam.app.data.vitals.VitalsRepository
import com.vitalcam.app.data.vitals.VitalsSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun successfulMeasurementCapturesOnlyAfterBothReadingsArrive() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository, countdownSeconds = 1, measurementTimeoutMillis = 10_000))

        viewModel.startMeasurement(cameraPermissionGranted = true)
        runCurrent()
        assertEquals(CameraPhase.MEASURING, viewModel.uiState.value.phase)

        repository.emit(VitalsReading(pulseRateBpm = 72.0))
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(CameraPhase.MEASURING, viewModel.uiState.value.phase)

        repository.emit(VitalsReading(pulseRateBpm = 72.0, breathingRateBpm = 14.0))
        runCurrent()
        assertEquals(CameraPhase.CAPTURING, viewModel.uiState.value.phase)

        viewModel.onCaptureSucceeded(capturedAtMillis = 456L)
        runCurrent()
        assertEquals(CameraPhase.CAPTURED, viewModel.uiState.value.phase)
        assertEquals(456L, viewModel.uiState.value.capturedAtMillis)
        assertEquals(1, repository.stopCalls)
    }

    @Test
    fun poorCameraQualityUpdatesGuidanceWithoutFailingMeasurement() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository))
        viewModel.startMeasurement(cameraPermissionGranted = true)
        runCurrent()

        viewModel.updateQuality(CameraQualitySample(averageLuma = 30f, motion = 0f))

        assertEquals(CameraGuidance.ADD_LIGHT, viewModel.uiState.value.guidance)
        assertEquals(CameraPhase.MEASURING, viewModel.uiState.value.phase)

        viewModel.updateQuality(CameraQualitySample(averageLuma = 110f, motion = 0.3f))
        assertEquals(CameraGuidance.HOLD_STILL, viewModel.uiState.value.guidance)
    }

    @Test
    fun permissionDenialAndSdkFailureAreRecoverable() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository))

        viewModel.startMeasurement(cameraPermissionGranted = false)
        assertEquals(CameraPhase.ERROR, viewModel.uiState.value.phase)
        assertEquals(0, repository.startCalls)
        viewModel.dismissError()
        runCurrent()
        assertEquals(CameraPhase.IDLE, viewModel.uiState.value.phase)

        repository.startFailure = IllegalStateException("Network unavailable")
        viewModel.startMeasurement(cameraPermissionGranted = true)
        runCurrent()
        assertEquals(CameraPhase.ERROR, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.errorMessage.orEmpty().contains("Network unavailable"))

        repository.startFailure = null
        viewModel.dismissError()
        runCurrent()
        assertEquals(CameraPhase.IDLE, viewModel.uiState.value.phase)
        assertFalse(repository.snapshot.value.isRunning)
    }

    @Test
    fun staleReadingsDoNotTriggerCapture() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository, countdownSeconds = 1, measurementTimeoutMillis = 10_000))

        viewModel.startMeasurement(cameraPermissionGranted = true)
        runCurrent()

        repository.emit(
            reading = VitalsReading(pulseRateBpm = 72.0, breathingRateBpm = 14.0),
            updatedAtMillis = System.currentTimeMillis() - 60_000,
        )
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(CameraPhase.MEASURING, viewModel.uiState.value.phase)

        repository.emit(VitalsReading(pulseRateBpm = 72.0, breathingRateBpm = 14.0))
        runCurrent()
        assertEquals(CameraPhase.CAPTURING, viewModel.uiState.value.phase)
    }

    @Test
    fun missingReadingsTimeoutToAnActionableError() = runTest {
        val repository = FakeVitalsRepository()
        val viewModel = own(CameraViewModel(repository, countdownSeconds = 0, measurementTimeoutMillis = 1_000))

        viewModel.startMeasurement(cameraPermissionGranted = true)
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(CameraPhase.ERROR, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.errorMessage.orEmpty().contains("lighting"))
    }

    private class FakeVitalsRepository : VitalsRepository {
        private val mutableSnapshot = MutableStateFlow(VitalsSnapshot())
        override val snapshot: StateFlow<VitalsSnapshot> = mutableSnapshot
        var startCalls = 0
        var stopCalls = 0
        var startFailure: Throwable? = null

        override suspend fun start() {
            startCalls += 1
            startFailure?.let { throw it }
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
        ) {
            mutableSnapshot.value = mutableSnapshot.value.copy(
                reading = reading,
                updatedAtMillis = updatedAtMillis,
            )
        }
    }

    private fun own(viewModel: CameraViewModel): CameraViewModel = viewModel.apply {
        viewModelStore.put("camera", this)
    }
}