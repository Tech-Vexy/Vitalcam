package com.vitalcam.app.data.photo

import com.vitalcam.app.data.vitals.VitalsReading
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class PhotoBadgeLabels(
    val pulse: String,
    val breathing: String,
    val timestamp: String,
    val compactVitals: String? = null,
)

object PhotoBadgeFormatter {
    fun format(
        reading: VitalsReading,
        capturedAtMillis: Long,
        locale: Locale = Locale.getDefault(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): PhotoBadgeLabels {
        val timestampFormatter = DateTimeFormatter
            .ofPattern(TIMESTAMP_PATTERN, locale)
            .withZone(zoneId)

        val pulseText = reading.pulseRateBpm?.roundToInt()?.let { "$it bpm" }
        val breathingText = reading.breathingRateBpm?.roundToInt()?.let { "$it /min" }
        val compactVitals = listOfNotNull(
            pulseText?.let { "HR $it" },
            breathingText?.let { "RR $it" },
        ).takeIf { it.isNotEmpty() }?.joinToString("  ·  ")

        return PhotoBadgeLabels(
            pulse = "Pulse ${reading.pulseRateBpm?.roundToInt() ?: "—"} bpm",
            breathing = "Breathing ${reading.breathingRateBpm?.roundToInt() ?: "—"} /min",
            timestamp = timestampFormatter.format(Instant.ofEpochMilli(capturedAtMillis)),
            compactVitals = compactVitals,
        )
    }

    private const val TIMESTAMP_PATTERN = "MMM d, yyyy '·' h:mm a"
}