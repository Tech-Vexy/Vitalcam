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
        val vitalsLine = labels.compactVitals ?: "${labels.pulse}  ·  ${labels.breathing}"

        val canvas = Canvas(stampedBitmap)
        val shortSide = minOf(stampedBitmap.width, stampedBitmap.height).toFloat()
        val margin = shortSide * 0.04f
        val horizontalPadding = shortSide * 0.036f
        val verticalPadding = shortSide * 0.024f
        val valueTextSize = shortSide * 0.044f
        val detailTextSize = shortSide * 0.03f
        val lineGap = shortSide * 0.008f

        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = valueTextSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 232, 244, 242)
            textSize = detailTextSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        val dotRadius = valueTextSize * 0.22f
        val dotGap = valueTextSize * 0.35f
        val vitalsWidth = dotRadius * 2 + dotGap + valuePaint.measureText(vitalsLine)
        val timestampWidth = detailPaint.measureText(labels.timestamp)
        val maxContentWidth = (stampedBitmap.width - margin * 2 - horizontalPadding * 2).coerceAtLeast(1f)
        val badgeWidth = minOf(maxOf(vitalsWidth, timestampWidth), maxContentWidth) + horizontalPadding * 2
        val badgeHeight = verticalPadding * 2 + valueTextSize + lineGap + detailTextSize

        val bounds = RectF(
            margin,
            stampedBitmap.height - margin - badgeHeight,
            margin + badgeWidth,
            stampedBitmap.height - margin,
        )
        val cornerRadius = shortSide * 0.032f
        val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 10, 18, 22)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1.5f, shortSide * 0.0025f)
            color = Color.argb(72, 255, 255, 255)
        }
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, panelPaint)
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, borderPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(117, 216, 207)
        }
        val left = bounds.left + horizontalPadding
        val firstBaseline = bounds.top + verticalPadding + valueTextSize * 0.88f
        canvas.drawCircle(
            left + dotRadius,
            firstBaseline - valueTextSize * 0.32f,
            dotRadius,
            dotPaint,
        )
        canvas.drawText(vitalsLine, left + dotRadius * 2 + dotGap, firstBaseline, valuePaint)
        canvas.drawText(
            labels.timestamp,
            left,
            firstBaseline + lineGap + detailTextSize,
            detailPaint,
        )
        return stampedBitmap
    }
}