package com.vitalcam.app.data.vitals

data class VitalsReading(
    val pulseRateBpm: Double? = null,
    val breathingRateBpm: Double? = null,
    val facialExpression: String? = null,
    val facialExpressionConfidence: Float? = null,
    val observedAtMillis: Long = System.currentTimeMillis(),
) {
    val hasAny: Boolean
        get() = pulseRateBpm != null || breathingRateBpm != null || facialExpression != null

    val hasComplete: Boolean
        get() = pulseRateBpm != null && breathingRateBpm != null
}

data class VitalsSnapshot(
    val reading: VitalsReading? = null,
    val statusHint: String? = null,
    val errorMessage: String? = null,
    val isRunning: Boolean = false,
    val isRecoverableError: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis(),
)