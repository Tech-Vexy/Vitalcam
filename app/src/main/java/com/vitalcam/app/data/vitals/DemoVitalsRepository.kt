package com.vitalcam.app.data.vitals

import androidx.camera.core.ImageProxy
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sin

/**
 * Simulated vitals used when no SmartSpectra API key is configured, so the
 * capture flow can be demoed on an emulator or device without SDK access.
 */
class DemoVitalsRepository : VitalsRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutableSnapshot = MutableStateFlow(VitalsSnapshot())
    private var emitJob: Job? = null
    private var tick = 0

    override val snapshot: StateFlow<VitalsSnapshot> = mutableSnapshot.asStateFlow()

    override val isDemo: Boolean = true

    override suspend fun start() {
        mutableSnapshot.value = VitalsSnapshot(isRunning = true)
        emitJob?.cancel()
        emitJob = scope.launch {
            while (isActive) {
                delay(EMIT_INTERVAL_MILLIS)
                tick += 1
                val now = System.currentTimeMillis()
                val expression = DEMO_EXPRESSIONS[(tick / 4) % DEMO_EXPRESSIONS.size]
                mutableSnapshot.update {
                    it.copy(
                        reading = VitalsReading(
                            pulseRateBpm = 68.0 + 6.0 * sin(tick * 0.7) + (tick % 3) * 0.4,
                            breathingRateBpm = 13.0 + 2.0 * sin(tick * 0.45),
                            facialExpression = expression,
                            facialExpressionConfidence = 82f + (tick % 5) * 2.5f,
                            observedAtMillis = now,
                        ),
                        errorMessage = null,
                        updatedAtMillis = now,
                    )
                }
            }
        }
    }

    override fun submitFrame(image: ImageProxy) {
        image.close()
    }

    override suspend fun stop() {
        emitJob?.cancel()
        emitJob = null
        mutableSnapshot.update { it.copy(isRunning = false) }
    }

    override fun close() {
        emitJob?.cancel()
        scope.cancel()
    }

    private companion object {
        const val EMIT_INTERVAL_MILLIS = 1_500L
        val DEMO_EXPRESSIONS = listOf("Neutral", "Happy", "Surprise", "Neutral")
    }
}
