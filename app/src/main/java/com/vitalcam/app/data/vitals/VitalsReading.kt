package com.vitalcam.app.data.vitals

data class VitalsReading(
    val pulseRateBpm: Double? = null,
    val breathingRateBpm: Double? = null,
    val observedAtMillis: Long = System.currentTimeMillis(),
)

data class VitalsSnapshot(
    val reading: VitalsReading? = null,
    val errorMessage: String? = null,
    val isRunning: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis(),
)