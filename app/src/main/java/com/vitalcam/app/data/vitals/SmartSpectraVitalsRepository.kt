package com.vitalcam.app.data.vitals

import androidx.camera.core.ImageProxy
import androidx.lifecycle.Observer
import com.presagetech.smartspectra.CustomInput
import com.presagetech.smartspectra.FrameSubmissionResult
import com.presagetech.smartspectra.ProcessingStatus
import com.presagetech.smartspectra.SmartSpectraConfig
import com.presagetech.smartspectra.SmartSpectraError
import com.presagetech.smartspectra.SmartSpectraException
import com.presagetech.smartspectra.SmartSpectraSdk
import com.presagetech.smartspectra.ValidationStatus
import com.presagetech.smartspectra.proto.MetricsProto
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
    private val frameLock = Any()
    @Volatile
    private var customInput: CustomInput? = null
    @Volatile
    private var acceptingSessionCallbacks = false
    private var lastPulseStableAtMillis = 0L
    private var lastBreathingStableAtMillis = 0L
    private var lastPublishedAtMillis = 0L

    override val snapshot: StateFlow<VitalsSnapshot> = mutableSnapshot.asStateFlow()

    private val metricsObserver = Observer<MetricsProto.Metrics?> { metrics ->
        if (!acceptingSessionCallbacks || metrics == null) return@Observer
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

    private val validationObserver = Observer<ValidationStatus?> { status ->
        if (!acceptingSessionCallbacks) return@Observer
        val hint = status?.hint?.takeIf { it.isNotBlank() }
        mutableSnapshot.update { current ->
            if (current.statusHint == hint) current else current.copy(statusHint = hint)
        }
    }

    private val errorObserver = Observer<SmartSpectraError?> { error ->
        if (!acceptingSessionCallbacks || error == null) return@Observer
        if (error.code == SmartSpectraError.Code.NON_MONOTONIC_TIMESTAMP) return@Observer
        mutableSnapshot.update {
            it.copy(
                errorMessage = errorMessageFor(error),
                isRunning = false,
            )
        }
    }

    private val statusObserver = Observer<ProcessingStatus?> { status ->
        if (!acceptingSessionCallbacks || status != ProcessingStatus.ERROR) return@Observer
        mutableSnapshot.update {
            if (!it.isRunning) {
                it
            } else {
                it.copy(
                    isRunning = false,
                    errorMessage = it.errorMessage
                        ?: "Measurement stopped unexpectedly. Check lighting and try again.",
                )
            }
        }
    }

    init {
        sdk.metrics.observeForever(metricsObserver)
        sdk.validationStatus.observeForever(validationObserver)
        sdk.error.observeForever(errorObserver)
        sdk.processingStatus.observeForever(statusObserver)
    }

    override suspend fun start() = lifecycleMutex.withLock {
        acceptingSessionCallbacks = false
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
            sdk.config.imageOutputEnabled = false
            sdk.config.enableTelemetry = false
            val input = selectCustomInput()
            synchronized(frameLock) {
                customInput = input
            }
            mutableSnapshot.update { it.copy(errorMessage = null, statusHint = null) }
            sdk.start()
            acceptingSessionCallbacks = true
            mutableSnapshot.update { it.copy(isRunning = true) }
        } catch (error: Exception) {
            acceptingSessionCallbacks = false
            synchronized(frameLock) {
                customInput = null
            }
            // A failed start can leave the SDK mid-startup; reset so the next
            // attempt can select custom input again instead of failing with
            // INVALID_STATE.
            runCatching { sdk.stop() }
            runCatching { sdk.reset() }
            mutableSnapshot.update {
                it.copy(
                    errorMessage = error.message ?: "SmartSpectra could not start. Check the API key and network connection.",
                    isRunning = false,
                )
            }
            throw error
        }
    }

    /**
     * Selects caller-owned frame input while the SDK is stopped. If a previous
     * session is still tearing down, [SmartSpectraSdk.useCustomInput] throws
     * INVALID_STATE; stop/reset and retry once before surfacing the failure.
     */
    private suspend fun selectCustomInput(): CustomInput {
        try {
            return sdk.useCustomInput()
        } catch (error: SmartSpectraException) {
            if (error.error.code != SmartSpectraError.Code.INVALID_STATE) throw error
            runCatching { sdk.stop() }
            runCatching { sdk.reset() }
            return sdk.useCustomInput()
        }
    }

    override fun submitFrame(image: ImageProxy) {
        try {
            synchronized(frameLock) {
                val input = customInput
                if (!acceptingSessionCallbacks || input == null) return

                when (val result = input.sendFrame(image)) {
                    FrameSubmissionResult.Accepted -> Unit
                    is FrameSubmissionResult.Rejected -> {
                        when (result.error.code) {
                            SmartSpectraError.Code.NON_MONOTONIC_TIMESTAMP -> Unit
                            SmartSpectraError.Code.TIMESTAMP_GAP -> {
                                acceptingSessionCallbacks = false
                                mutableSnapshot.update {
                                    it.copy(
                                        errorMessage = "The camera signal was interrupted. Tap to retry.",
                                        isRunning = false,
                                    )
                                }
                            }
                            SmartSpectraError.Code.INVALID_STATE -> {
                                acceptingSessionCallbacks = false
                                mutableSnapshot.update {
                                    it.copy(
                                        errorMessage = result.error.message ?: "Measurement stopped. Tap to retry.",
                                        isRunning = false,
                                    )
                                }
                            }
                            else -> {
                                mutableSnapshot.update {
                                    it.copy(errorMessage = errorMessageFor(result.error))
                                }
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
        val hadActiveSession = mutableSnapshot.value.isRunning || customInput != null
        acceptingSessionCallbacks = false
        synchronized(frameLock) {
            customInput = null
        }
        try {
            if (hadActiveSession) {
                sdk.stop()
            }
        } finally {
            mutableSnapshot.update { it.copy(isRunning = false, statusHint = null) }
        }
    }

    override fun close() {
        acceptingSessionCallbacks = false
        sdk.metrics.removeObserver(metricsObserver)
        sdk.validationStatus.removeObserver(validationObserver)
        sdk.error.removeObserver(errorObserver)
        sdk.processingStatus.removeObserver(statusObserver)
    }

    private fun errorMessageFor(error: SmartSpectraError): String = when (error.code) {
        SmartSpectraError.Code.AUTHENTICATION_FAILED ->
            "SmartSpectra could not verify the API key. Check your connection and try again."
        SmartSpectraError.Code.CREDIT_EXHAUSTED ->
            "Measurement quota reached. Try again later."
        SmartSpectraError.Code.NETWORK_ERROR,
        SmartSpectraError.Code.SERVER_ERROR,
        ->
            "Network problem reaching SmartSpectra. Check your connection and retry."
        SmartSpectraError.Code.CONFIGURATION_FAILED ->
            "This device can't run the requested measurements."
        SmartSpectraError.Code.INPUT_UNAVAILABLE ->
            "Camera input is unavailable. Check camera permission and try again."
        SmartSpectraError.Code.SUSTAINED_LOW_FRAME_RATE ->
            "The frame rate stayed too low to measure. Improve lighting, close other apps, and retry."
        SmartSpectraError.Code.METRIC_NOT_AUTHORIZED ->
            "The requested measurements aren't enabled for this API key."
        else -> error.message ?: "SmartSpectra could not process the camera input."
    }

    private companion object {
        val PULSE_RANGE = 40f..180f
        val BREATHING_RANGE = 5f..40f
        const val MAX_METRIC_AGE_MILLIS = 30_000L
        const val PUBLISH_INTERVAL_MILLIS = 2_000L
    }
}