package com.vitalcam.app.data.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.vitalcam.app.data.vitals.VitalsReading

internal object PhotoBadgeRenderer {
    fun stamp(source: Bitmap, reading: VitalsReading, capturedAtMillis: Long): Bitmap {
        val stampedBitmap = source.copy(Bitmap.Config.ARGB_8888, true)
            ?: throw IllegalStateException("Could not prepare the captured photo for stamping.")
        val labels = PhotoBadgeFormatter.format(reading, capturedAtMillis)
        val canvas = Canvas(stampedBitmap)
        val shortSide = minOf(stampedBitmap.width, stampedBitmap.height).toFloat()
        val margin = shortSide * 0.04f
        val padding = shortSide * 0.035f
        val valueTextSize = shortSide * 0.052f
        val detailTextSize = shortSide * 0.038f
        val lineGap = shortSide * 0.012f
        val badgeHeight = padding * 2 + valueTextSize + detailTextSize * 2 + lineGap * 2
        val bounds = RectF(
            margin,
            stampedBitmap.height - margin - badgeHeight,
            stampedBitmap.width - margin,
            stampedBitmap.height - margin,
        )
        val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 12, 18, 30)
        }
        canvas.drawRoundRect(bounds, shortSide * 0.025f, shortSide * 0.025f, panelPaint)

        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = valueTextSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = detailTextSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val left = bounds.left + padding
        var baseline = bounds.top + padding + valueTextSize
        canvas.drawText(labels.pulse, left, baseline, valuePaint)
        baseline += lineGap + detailTextSize
        canvas.drawText(labels.breathing, left, baseline, detailPaint)
        baseline += lineGap + detailTextSize
        canvas.drawText(labels.timestamp, left, baseline, detailPaint)
        return stampedBitmap
    }
}