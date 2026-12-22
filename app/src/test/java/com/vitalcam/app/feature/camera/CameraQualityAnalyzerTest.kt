package com.vitalcam.app.feature.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraQualityAnalyzerTest {
    private val analyzer = CameraQualityAnalyzer()

    @Test
    fun darkFramesAskForMoreLight() {
        assertEquals(
            CameraGuidance.ADD_LIGHT,
            analyzer.guidanceFor(CameraQualitySample(averageLuma = 47f, motion = 0f)),
        )
    }

    @Test
    fun movingFramesAskForStillness() {
        assertEquals(
            CameraGuidance.HOLD_STILL,
            analyzer.guidanceFor(CameraQualitySample(averageLuma = 120f, motion = 0.3f)),
        )
    }

    @Test
    fun brightSteadyFramesAreReady() {
        assertEquals(
            CameraGuidance.STEADY,
            analyzer.guidanceFor(CameraQualitySample(averageLuma = 120f, motion = 0.05f)),
        )
    }

    @Test
    fun thresholdBoundariesStaySteady() {
        assertEquals(
            CameraGuidance.STEADY,
            analyzer.guidanceFor(CameraQualitySample(averageLuma = 48f, motion = 0.16f)),
        )
    }
}
