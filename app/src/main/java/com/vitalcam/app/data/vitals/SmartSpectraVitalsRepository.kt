package com.vitalcam.app.data.vitals

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.lifecycle.Observer
import com.presagetech.smartspectra.CameraSelection
import com.presagetech.smartspectra.ProcessingStatus
import com.presagetech.smartspectra.SmartSpectraConfig
import com.presagetech.smartspectra.SmartSpectraError
import com.presagetech.smartspectra.SmartSpectraSdk
import com.presagetech.smartspectra.ValidationStatus
import com.presagetech.smartspectra.proto.MetricsProto
import com.presagetech.smartspectra.proto.MetricsProto.ExpressionType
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
    private var acceptingSessionCallbacks = false
    @Volatile
    private var sessionRequested = false
    @Volatile
    private var frontCamera = true
    @Volatile
    private var previewSurfaceProvider: Preview.SurfaceProvider? = null
    private var lastPulseSampleAtMillis = 0L
    private var lastBreathingSampleAtMillis = 0L
    private var lastExpressionAtMillis = 0L
    private var lastPublishedAtMillis = 0L

    override val snapshot: StateFlow<VitalsSnapshot> = mutableSnapshot.asStateFlow()

    private val metricsObserver = Observer<MetricsProto.Metrics?> { metrics ->
        if (!acceptingSessionCallbacks || metrics == null) return@Observer
        val now = System.currentTimeMillis()
        // Take the newest usable sample, as the SmartSpectra sample app does.
        // Requiring `stable` here hid every sample until the SDK flagged a
        // window as stable, so the panel showed "--" for pulse and breathing
        // while facial expressions (frame-driven, no stable flag) worked.
        val pulseSample = if (metrics.hasCardio()) {
            metrics.cardio.pulseRateList.lastOrNull {
                it.value.isFinite() && it.value in PULSE_RANGE
            }
        } else {
            null
        }
        val breathingSample = if (metrics.hasBreathing()) {
            metrics.breathing.rateList.lastOrNull {
                it.value.isFinite() && it.value in BREATHING_RANGE
            }
        } else {
            null
        }
        val expressionScore = extractTopExpression(metrics)
        if (pulseSample != null) lastPulseSampleAtMillis = now
        if (breathingSample != null) lastBreathingSampleAtMillis = now
        if (expressionScore != null) lastExpressionAtMillis = now

        val previous = mutableSnapshot.value.reading
        // Carry a metric forward only while its samples are recent, so a stale
        // pulse cannot be paired with a fresh breathing rate (and vice versa).
        val pulseRate = pulseSample?.value?.toDouble()
            ?: previous?.pulseRateBpm?.takeIf { now - lastPulseSampleAtMillis <= MAX_METRIC_AGE_MILLIS }
        val breathingRate = breathingSample?.value?.toDouble()
            ?: previous?.breathingRateBpm?.takeIf { now - lastBreathingSampleAtMillis <= MAX_METRIC_AGE_MILLIS }
        val expressionFresh = previous?.facialExpression != null &&
            now - lastExpressionAtMillis <= MAX_METRIC_AGE_MILLIS
        val facialExpression = expressionScore?.first
            ?: previous?.facialExpression?.takeIf { expressionFresh }
        val facialExpressionConfidence = expressionScore?.second
            ?: previous?.facialExpressionConfidence?.takeIf { expressionFresh }
        if (pulseRate == null && breathingRate == null && facialExpression == null) return@Observer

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
            facialExpression = facialExpression,
            facialExpressionConfidence = facialExpressionConfidence,
            observedAtMillis = sampleTimestampMillis?.let { maxOf(base.observedAtMillis, it) }
                ?: base.observedAtMillis,
        )
        // Publish immediately when pulse, breathing, or the detected expression
        // label changes, while throttling confidence-only jitter.
        val coreChanged = reading.pulseRateBpm != previous?.pulseRateBpm ||
            reading.breathingRateBpm != previous?.breathingRateBpm ||
            reading.facialExpression != previous?.facialExpression
        if (!coreChanged && now - lastPublishedAtMillis < PUBLISH_INTERVAL_MILLIS) {
            return@Observer
        }
        lastPublishedAtMillis = now
        mutableSnapshot.update {
            it.copy(
                reading = reading,
                errorMessage = null,
                isRecoverableError = false,
                updatedAtMillis = now,
            )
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
        val isGap = error.code == SmartSpectraError.Code.TIMESTAMP_GAP
        mutableSnapshot.update {
            it.copy(
                errorMessage = errorMessageFor(error),
                isRunning = false,
                isRecoverableError = isGap,
            )
        }
    }

    private val statusObserver = Observer<ProcessingStatus?> { status ->
        if (!acceptingSessionCallbacks || status != ProcessingStatus.ERROR) return@Observer
        val lastError = sdk.error.value
        val isGap = lastError?.code == SmartSpectraError.Code.TIMESTAMP_GAP
        mutableSnapshot.update {
            if (!it.isRunning) {
                it
            } else {
                it.copy(
                    isRunning = false,
                    isRecoverableError = it.isRecoverableError || isGap,
                    errorMessage = it.errorMessage
                        ?: if (isGap && lastError != null) {
                            errorMessageFor(lastError)
                        } else {
                            "Measurement stopped unexpectedly. Check lighting and try again."
                        },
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

    override fun setPreviewSurfaceProvider(provider: Preview.SurfaceProvider?) {
        previewSurfaceProvider = provider
        sdk.config.previewSurfaceProvider = provider
        // Avoid per-frame Bitmap emission when rendering directly to PreviewView;
        // it prevents GC/main-thread stalls that trigger camera timestamp gaps.
        sdk.config.imageOutputEnabled = provider == null
    }

    override fun setFrontCamera(frontCamera: Boolean) {
        this.frontCamera = frontCamera
    }

    override fun latestPreviewBitmap(): Bitmap? {
        val frame = sdk.imageOutput.value ?: return null
        return frame.copy(Bitmap.Config.ARGB_8888, false)
    }

    override suspend fun start() = lifecycleMutex.withLock {
        acceptingSessionCallbacks = false
        mutableSnapshot.value = VitalsSnapshot()
        lastPulseSampleAtMillis = 0L
        lastBreathingSampleAtMillis = 0L
        lastExpressionAtMillis = 0L
        lastPublishedAtMillis = 0L
        if (apiKey.isBlank()) {
            mutableSnapshot.update { it.copy(errorMessage = "SmartSpectra API key is missing. Add SMARTSPECTRA_API_KEY to local.properties.") }
            throw IllegalStateException("SmartSpectra API key is missing.")
        }

        try {
            // A failed or paused run can leave the SDK in ERROR; await cleanup
            // before reconfiguring camera selection (matching SmartSpectra demo).
            if (sessionRequested ||
                sdk.processingStatus.value == ProcessingStatus.RUNNING ||
                sdk.processingStatus.value == ProcessingStatus.ERROR
            ) {
                runCatching { sdk.stop() }
                sessionRequested = false
            }
            sdk.config.apiKey = apiKey
            sdk.config.requestedMetrics = buildList {
                addAll(SmartSpectraConfig.breathingMetrics)
                addAll(SmartSpectraConfig.cardioMetrics)
                addAll(SmartSpectraConfig.faceMetrics)
            }
            sdk.config.imageOutputEnabled = previewSurfaceProvider == null
            sdk.config.enableTelemetry = false
            sdk.config.previewSurfaceProvider = previewSurfaceProvider
            sdk.useCamera(if (frontCamera) CameraSelection.Front else CameraSelection.Back)
            sessionRequested = true
            sdk.start()
            acceptingSessionCallbacks = true
            mutableSnapshot.update { it.copy(isRunning = true) }
        } catch (error: Exception) {
            acceptingSessionCallbacks = false
            sessionRequested = false
            // A failed start can leave the SDK mid-startup; reset so the next
            // attempt starts from a clean camera/input selection.
            runCatching { sdk.stop() }
            runCatching { sdk.reset() }
            mutableSnapshot.update {
                it.copy(
                    errorMessage = error.message ?: "SmartSpectra could not start. Check the API key and network connection.",
                    isRunning = false,
                    isRecoverableError = false,
                )
            }
            throw error
        }
    }

    override fun submitFrame(image: ImageProxy) {
        image.close()
    }

    override suspend fun stop() = lifecycleMutex.withLock {
        val hadActiveSession = sessionRequested ||
            mutableSnapshot.value.isRunning ||
            sdk.processingStatus.value == ProcessingStatus.RUNNING ||
            sdk.processingStatus.value == ProcessingStatus.ERROR
        acceptingSessionCallbacks = false
        try {
            if (hadActiveSession) {
                sdk.stop()
            }
        } finally {
            sessionRequested = false
            mutableSnapshot.update { it.copy(isRunning = false, statusHint = null) }
        }
    }

    override fun close() {
        acceptingSessionCallbacks = false
        sdk.config.previewSurfaceProvider = null
        sdk.config.imageOutputEnabled = false
        sdk.metrics.removeObserver(metricsObserver)
        sdk.validationStatus.removeObserver(validationObserver)
        sdk.error.removeObserver(errorObserver)
        sdk.processingStatus.removeObserver(statusObserver)
    }

    private fun extractTopExpression(metrics: MetricsProto.Metrics): Pair<String, Float>? {
        if (!metrics.hasFace()) return null
        val face = metrics.face
        if (face.expressionCount == 0) return null
        val latestExpression = face.expressionList.lastOrNull() ?: return null
        if (latestExpression.scoresCount == 0) return null
        val topScore = latestExpression.scoresList
            .filter { it.confidence > 0f }
            .maxByOrNull { it.confidence } ?: return null
        val displayName = topScore.type.displayName ?: return null
        return displayName to topScore.confidence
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
        SmartSpectraError.Code.INVALID_STATE ->
            "SmartSpectra is not ready yet. Tap to retry."
        SmartSpectraError.Code.SUSTAINED_LOW_FRAME_RATE ->
            "The frame rate stayed too low to measure. Improve lighting, close other apps, and retry."
        SmartSpectraError.Code.METRIC_NOT_AUTHORIZED ->
            error.message.ifBlank { "The requested measurements aren't enabled for this API key." }
        SmartSpectraError.Code.TIMESTAMP_GAP ->
            "Camera stream was interrupted. Tap to retry."
        SmartSpectraError.Code.PROCESSING_FAILED,
        SmartSpectraError.Code.FRAME_CONVERSION_FAILED,
        SmartSpectraError.Code.NON_MONOTONIC_TIMESTAMP,
        ->
            "Measurement stopped because of an internal processing error. Tap to retry."
        else -> error.message.ifBlank { "SmartSpectra could not process the camera input." }
    }

    private companion object {
        val PULSE_RANGE = 40f..180f
        val BREATHING_RANGE = 5f..40f
        const val MAX_METRIC_AGE_MILLIS = 30_000L
        const val PUBLISH_INTERVAL_MILLIS = 2_000L
    }
}

private val ExpressionType.displayName: String?
    get() = when (this) {
        ExpressionType.ANGRY -> "Angry"
        ExpressionType.CONTEMPT -> "Contempt"
        ExpressionType.DISGUST -> "Disgust"
        ExpressionType.FEAR -> "Fear"
        ExpressionType.HAPPY -> "Happy"
        ExpressionType.NEUTRAL -> "Neutral"
        ExpressionType.SAD -> "Sad"
        ExpressionType.SURPRISE -> "Surprise"
        else -> null
    }
