package com.vitalcam.app.data.photo

import com.vitalcam.app.data.vitals.VitalsReading
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotoBadgeFormatterTest {
    @Test
    fun formatsTheSuppliedReadingAndCaptureTimestamp() {
        val reading = VitalsReading(pulseRateBpm = 72.6, breathingRateBpm = 14.4)

        val labels = PhotoBadgeFormatter.format(
            reading = reading,
            capturedAtMillis = 0L,
            locale = Locale.US,
            zoneId = ZoneId.of("UTC"),
        )

        assertEquals("Pulse 73 bpm", labels.pulse)
        assertEquals("Breathing 14 /min", labels.breathing)
        assertEquals("Expression —", labels.expression)
        assertEquals("Jan 1, 1970 · 12:00 AM", labels.timestamp)
        assertEquals("HR 73 bpm  ·  RR 14 /min", labels.compactVitals)
    }

    @Test
    fun formatsFacialExpressionWithConfidence() {
        val reading = VitalsReading(
            pulseRateBpm = 72.0,
            breathingRateBpm = 14.0,
            facialExpression = "Happy",
            facialExpressionConfidence = 87.6f,
        )

        val labels = PhotoBadgeFormatter.format(
            reading = reading,
            capturedAtMillis = 0L,
            locale = Locale.US,
            zoneId = ZoneId.of("UTC"),
        )

        assertEquals("Expression Happy (88%)", labels.expression)
        assertEquals("HR 72 bpm  ·  RR 14 /min  ·  Happy", labels.compactVitals)
    }

    @Test
    fun formatsPartialReadingCompactly() {
        val labels = PhotoBadgeFormatter.format(
            reading = VitalsReading(pulseRateBpm = 68.0),
            capturedAtMillis = 0L,
            locale = Locale.US,
            zoneId = ZoneId.of("UTC"),
        )

        assertEquals("HR 68 bpm", labels.compactVitals)
    }

    @Test
    fun formatsMissingReadingAsUnavailable() {
        val labels = PhotoBadgeFormatter.format(
            reading = VitalsReading(),
            capturedAtMillis = 0L,
            locale = Locale.US,
            zoneId = ZoneId.of("UTC"),
        )

        assertEquals("Pulse — bpm", labels.pulse)
        assertEquals("Breathing — /min", labels.breathing)
        assertNull(labels.compactVitals)
    }
}