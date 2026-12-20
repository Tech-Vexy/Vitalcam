package com.vitalcam.app.data.photo

import com.vitalcam.app.data.vitals.VitalsReading
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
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
        assertEquals("Jan 1, 1970 · 12:00 AM", labels.timestamp)
    }
}