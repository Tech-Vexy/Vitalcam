package com.vitalcam.app.data.vitals

import androidx.camera.core.ImageProxy
import androidx.lifecycle.Observer
import com.presagetech.smartspectra.CustomInput
import com.presagetech.smartspectra.proto.MetricsProto
import com.presagetech.smartspectra.FrameSubmissionResult
import com.presagetech.smartspectra.SmartSpectraConfig
import com.presagetech.smartspectra.SmartSpectraError
import com.presagetech.smartspectra.SmartSpectraSdk
import com.vitalcam.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SmartSpectraVitalsRepository(
    private val sdk: SmartSpectraSdk = SmartSpectraSdk.shared,
    private val apiKey: String = BuildConfig.SMARTSPECTRA_API_KEY,
) : VitalsRepository {
    private val mutableSnapshot = MutableStateFlow(VitalsSnapshot())
    private val lifecycleMutex = Mutex()
    @Volatile
    private var customInput: CustomInput? = null
    private var lastPulseStableAtMillis = 0L
    private var lastBreathingStableAtMillis = 0L
    private var lastPublishedAtMillis = 0L

    override val snapshot: StateFlow<VitalsSnapshot> = mutableSnapshot.asStateFlow()

    private val metricsObserver = Observer<MetricsProto.Metrics?> { metrics ->
        if (metrics == null) return@Observer
        val now = System.currentTimeMillis()
        val pulseSample = metrics.cardio.pulseRateList.lastOrNull {
            it.stable && it.value in PULSE_RANGE
        }
        val breathingSample = metrics.breathing.rateList.lastOrNull {
            it.stable && it.value in BREATHING_RANGE
        }
        if (pulseSample != null) lastPulseStableAtMillis = now
        if (breathingSample != null) lastBreathingStableAtMillis = now

        val previous = mutableSnapshot.value.reading
        // Carry a metric forward only while its stable samples are recent, so a
        // stale pulse cannot be paired with a fresh breathing rate (and vice versa).
        val pulseRate = pulseSample?.value?.toDouble()
            ?: previous?.pulseRateBpm?.takeIf { now - lastPulseStableAtMillis <= MAX_METRIC_AGE_MILLIS }
        val breathingRate = breathingSample?.value?.toDouble()
            ?: previous?.breathingRateBpm?.takeIf { now - lastBreathingStableAtMillis <= MAX_METRIC_AGE_MILLIS }
        if (pulseRate == null && breathingRate == null) return@Observer

        val sampleTimestampMillis = listOfNotNull(
            pulseSample?.timestamp?.takeIf { it > 0 },
            breathingSample?.timestamp?.takeIf { it > 0 },
        ).maxOrNull()?.div(1_000)
        val base = previous ?: VitalsReading(
            observedAtMillis = sampleTimestampMillis ?: now,
        )
        val reading = base.copy(
            pulseRateBpm = pulseRate,
            breathingRateBpm = breathingRate,
            observedAtMillis = sampleTimestampMillis?.let { maxOf(base.observedAtMillis, it) }
                ?: base.observedAtMillis,
        )
        if (reading == previous && now - lastPublishedAtMillis < PUBLISH_INTERVAL_MILLIS) {
            return@Observer
        }
        lastPublishedAtMillis = now
        mutableSnapshot.update {
            it.copy(reading = reading, errorMessage = null, updatedAtMillis = now)
        }
    }

    private val errorObserver = Observer<SmartSpectraError?> { error ->
        if (error != null) {
            mutableSnapshot.update { it.copy(errorMessage = error.message ?: "SmartSpectra could not process the camera input.") }
        }
    }

    init {
        sdk.metrics.observeForever(metricsObserver)
        sdk.error.observeForever(errorObserver)
    }

    override suspend fun start() = lifecycleMutex.withLock {
        mutableSnapshot.value = VitalsSnapshot()
        lastPulseStableAtMillis = 0L
        lastBreathingStableAtMillis = 0L
        lastPublishedAtMillis = 0L
        if (apiKey.isBlank()) {
            mutableSnapshot.update { it.copy(errorMessage = "SmartSpectra API key is missing. Add SMARTSPECTRA_API_KEY to local.properties.") }
            throw IllegalStateException("SmartSpectra API key is missing.")
        }

        try {
            sdk.config.apiKey = apiKey
            sdk.config.requestedMetrics = SmartSpectraConfig.breathingMetrics + SmartSpectraConfig.cardioMetrics
            sdk.config.enableTelemetry = false
            customInput = sdk.useCustomInput()
            mutableSnapshot.update { it.copy(errorMessage = null) }
            sdk.start()
            mutableSnapshot.update { it.copy(isRunning = true) }
        } catch (error: Exception) {
            mutableSnapshot.update {
                it.copy(
                    errorMessage = error.message ?: "SmartSpectra could not start. Check the API key and network connection.",
                    isRunning = false,
                )
            }
            throw error
        }
    }

    override fun submitFrame(image: ImageProxy) {
        try {
            val input = customInput
            if (input == null) {
                mutableSnapshot.update { it.copy(errorMessage = "Start the measurement before submitting camera frames.") }
                return
            }

            when (val result = input.sendFrame(image)) {
                FrameSubmissionResult.Accepted -> Unit
                is FrameSubmissionResult.Rejected -> {
                    when (result.error.code) {
                        SmartSpectraError.Code.NON_MONOTONIC_TIMESTAMP -> Unit
                        SmartSpectraError.Code.TIMESTAMP_GAP -> {
                            mutableSnapshot.update {
                                it.copy(errorMessage = "The camera signal was interrupted. Stop and start a new measurement.")
                            }
                        }
                        else -> {
                            mutableSnapshot.update {
                                it.copy(errorMessage = result.error.message ?: "SmartSpectra rejected a camera frame.")
                            }
                        }
                    }
                }
            }
        } catch (error: Exception) {
            mutableSnapshot.update { it.copy(errorMessage = error.message ?: "Camera frame submission failed.") }
        } finally {
            image.close()
        }
    }

    override suspend fun stop() = lifecycleMutex.withLock {
        try {
            if (mutableSnapshot.value.isRunning || customInput != null) {
                sdk.stop()
            }
        } finally {
            customInput = null
            mutableSnapshot.update { it.copy(isRunning = false) }
        }
    }

    override fun close() {
        sdk.metrics.removeObserver(metricsObserver)
        sdk.error.removeObserver(errorObserver)
    }

    private companion object {
        val PULSE_RANGE = 40f..180f
        val BREATHING_RANGE = 5f..40f
        const val MAX_METRIC_AGE_MILLIS = 30_000L
        const val PUBLISH_INTERVAL_MILLIS = 2_000L
    }
}