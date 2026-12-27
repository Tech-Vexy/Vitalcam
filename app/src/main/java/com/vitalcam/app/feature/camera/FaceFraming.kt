package com.vitalcam.app.feature.camera

import kotlin.math.abs

/**
 * Pure framing math for SmartSpectra auto-zoom. SmartSpectra needs the face
 * and the upper chest/shoulders in frame for reliable pulse and breathing
 * readings, so the target framing region expands the detected face box
 * downward to include the neck and chest.
 */
object FaceFraming {
    /** The face-to-chest region should fill about this fraction of preview height. */
    const val TARGET_FILL = 0.70f

    /** Extra headroom above the face box, as a fraction of face height. */
    const val TOP_HEADROOM = 0.30f

    /** How far below the face bottom the chest region extends, in face heights. */
    const val CHEST_EXTENSION = 1.75f

    /** Horizontal padding on each side, as a fraction of face width. */
    const val SIDE_PADDING = 0.40f

    /** The face-to-chest region should not exceed this width fraction. */
    const val MAX_WIDTH_FILL = 0.90f

    /** Ignore target changes smaller than this to avoid viewfinder pulsing. */
    const val DEAD_ZONE = 0.08f

    /**
     * Returns the zoom ratio that makes the face-to-chest region fill
     * [TARGET_FILL] of the preview height, clamped to the camera's zoom range.
     *
     * Face bounds are in preview bitmap pixels; [currentZoom] is the zoom ratio
     * the bitmap was captured at. Because the bitmap already reflects the
     * current zoom, the region's on-screen fraction scales linearly with zoom.
     */
    fun targetZoomRatio(
        faceLeft: Int,
        faceTop: Int,
        faceRight: Int,
        faceBottom: Int,
        imageWidth: Int,
        imageHeight: Int,
        currentZoom: Float,
        minZoom: Float,
        maxZoom: Float,
    ): Float {
        if (imageWidth <= 0 || imageHeight <= 0 || currentZoom <= 0f) return currentZoom

        // Normalized face box clamped to the frame; partially visible faces
        // still produce a usable region.
        val left = (faceLeft.toFloat() / imageWidth).coerceIn(0f, 1f)
        val top = (faceTop.toFloat() / imageHeight).coerceIn(0f, 1f)
        val right = (faceRight.toFloat() / imageWidth).coerceIn(0f, 1f)
        val bottom = (faceBottom.toFloat() / imageHeight).coerceIn(0f, 1f)
        val faceWidth = right - left
        val faceHeight = bottom - top
        if (faceWidth <= 0f || faceHeight <= 0f) return currentZoom

        // Face-to-chest region: headroom above, neck + upper chest below,
        // modest padding on the sides.
        val regionTop = top - TOP_HEADROOM * faceHeight
        val regionBottom = bottom + CHEST_EXTENSION * faceHeight
        val regionLeft = left - SIDE_PADDING * faceWidth
        val regionRight = right + SIDE_PADDING * faceWidth
        // When the face is too close the chest is already cropped out, so the
        // region exceeds the frame; clamping it to 1.0 makes the formula zoom
        // back out toward the widest framing the device allows.
        val regionHeight = (regionBottom - regionTop).coerceIn(0.05f, 1f)
        val regionWidth = (regionRight - regionLeft).coerceIn(0.05f, 1f)

        // Height drives the framing target; width only caps zoom so the
        // shoulders are not cropped out of the frame.
        val targetForHeight = currentZoom * TARGET_FILL / regionHeight
        val targetForWidth = currentZoom * MAX_WIDTH_FILL / regionWidth
        val target = minOf(targetForHeight, targetForWidth)
        val clamped = target.coerceIn(minZoom, maxZoom)
        return if (abs(clamped - currentZoom) < DEAD_ZONE) currentZoom else clamped
    }
}
