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

        return PhotoBadgeLabels(
            pulse = "Pulse ${reading.pulseRateBpm?.roundToInt() ?: "—"} bpm",
            breathing = "Breathing ${reading.breathingRateBpm?.roundToInt() ?: "—"} /min",
            timestamp = timestampFormatter.format(Instant.ofEpochMilli(capturedAtMillis)),
        )
    }

    private const val TIMESTAMP_PATTERN = "MMM d, yyyy '·' h:mm a"
}