package com.vitalcam.app.feature.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class FaceFramingTest {
    @Test
    fun largeFaceStaysAtWideFraming() {
        // Face occupies the middle of a 1000x2000 preview; the chest region is
        // ~0.9 of the frame, so the target sits below the 1.0x minimum.
        val target = FaceFraming.targetZoomRatio(
            faceLeft = 300, faceTop = 500, faceRight = 700, faceBottom = 1100,
            imageWidth = 1000, imageHeight = 2000,
            currentZoom = 1f, minZoom = 1f, maxZoom = 8f,
        )
        assertEquals(1f, target, 0.001f)
    }

    @Test
    fun tinyFaceZoomsIn() {
        val target = FaceFraming.targetZoomRatio(
            faceLeft = 400, faceTop = 600, faceRight = 600, faceBottom = 1000,
            imageWidth = 1000, imageHeight = 2000,
            currentZoom = 1f, minZoom = 1f, maxZoom = 8f,
        )
        // faceHeight = 0.2 -> regionHeight = 0.61 -> target = 0.70/0.61 ≈ 1.15.
        assertEquals(1.1475f, target, 0.01f)
    }

    @Test
    fun oversizedFaceZoomsOut() {
        // Face fills most of the frame: chest is cropped out, so zoom out.
        val target = FaceFraming.targetZoomRatio(
            faceLeft = 100, faceTop = 200, faceRight = 900, faceBottom = 1700,
            imageWidth = 1000, imageHeight = 2000,
            currentZoom = 3f, minZoom = 1f, maxZoom = 8f,
        )
        // regionHeight clamps to 1.0 -> target = 3 * 0.70 = 2.1.
        assertEquals(2.1f, target, 0.01f)
    }

    @Test
    fun deadZoneSuppressesTinyChanges() {
        val target = FaceFraming.targetZoomRatio(
            faceLeft = 250, faceTop = 350, faceRight = 750, faceBottom = 1350,
            imageWidth = 1000, imageHeight = 2000,
            currentZoom = 1.05f, minZoom = 1f, maxZoom = 8f,
        )
        // raw target clamps to min 1.0; |1.0 - 1.05| < 0.08 dead zone.
        assertEquals(1.05f, target, 0.001f)
    }

    @Test
    fun resultClampedToCameraRange() {
        val target = FaceFraming.targetZoomRatio(
            faceLeft = 100, faceTop = 100, faceRight = 900, faceBottom = 1900,
            imageWidth = 1000, imageHeight = 2000,
            currentZoom = 3f, minZoom = 1f, maxZoom = 2f,
        )
        // raw targets are 2.1 (height) and 2.7 (width) -> min 2.1 -> clamped to 2.
        assertEquals(2f, target, 0.001f)
    }

    @Test
    fun degenerateInputReturnsCurrentZoom() {
        val target = FaceFraming.targetZoomRatio(
            faceLeft = 0, faceTop = 0, faceRight = 0, faceBottom = 0,
            imageWidth = 1000, imageHeight = 2000,
            currentZoom = 1.4f, minZoom = 1f, maxZoom = 8f,
        )
        assertEquals(1.4f, target, 0.001f)
    }
}
