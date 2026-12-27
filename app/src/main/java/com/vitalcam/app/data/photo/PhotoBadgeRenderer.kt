package com.vitalcam.app.data.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.vitalcam.app.data.vitals.VitalsReading
import kotlin.math.roundToInt

internal object PhotoBadgeRenderer {
    fun stamp(source: Bitmap, reading: VitalsReading, capturedAtMillis: Long): Bitmap {
        val stampedBitmap = if (source.isMutable) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
                ?: throw IllegalStateException("Could not prepare the captured photo for stamping.")
        }
        val labels = PhotoBadgeFormatter.format(reading, capturedAtMillis)
        val pulseValue = reading.pulseRateBpm?.roundToInt()?.let { "$it bpm" } ?: "—"
        val breathingValue = reading.breathingRateBpm?.roundToInt()?.let { "$it /min" } ?: "—"
        val expressionValue = reading.facialExpression?.takeIf { it.isNotBlank() } ?: "—"
        val timestampLines = labels.timestamp
            .split(" · ")
            .map(String::trim)
            .filter(String::isNotEmpty)
            .ifEmpty { listOf(labels.timestamp) }

        val canvas = Canvas(stampedBitmap)
        val shortSide = minOf(stampedBitmap.width, stampedBitmap.height).toFloat()
        val margin = shortSide * 0.032f
        val horizontalPadding = shortSide * 0.028f
        val verticalPadding = shortSide * 0.024f
        val headerTextSize = shortSide * 0.022f
        val labelTextSize = shortSide * 0.024f
        val valueTextSize = shortSide * 0.032f
        val detailTextSize = shortSide * 0.022f
        val rowGap = shortSide * 0.014f
        val columnGap = shortSide * 0.03f
        val dividerGap = shortSide * 0.014f
        val timestampLineGap = shortSide * 0.006f

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(205, 255, 255, 255)
            textSize = headerTextSize
            letterSpacing = 0.08f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 232, 244, 242)
            textSize = labelTextSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = valueTextSize
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 232, 244, 242)
            textSize = detailTextSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        val dotRadius = headerTextSize * 0.28f
        val dotGap = headerTextSize * 0.36f
        val headerWidth = dotRadius * 2 + dotGap + headerPaint.measureText(PANEL_TITLE)
        val hrRowWidth = labelPaint.measureText(HR_LABEL) + columnGap + valuePaint.measureText(pulseValue)
        val rrRowWidth = labelPaint.measureText(RR_LABEL) + columnGap + valuePaint.measureText(breathingValue)
        val exprRowWidth = labelPaint.measureText(EXPR_LABEL) + columnGap + valuePaint.measureText(expressionValue)
        val timestampWidth = timestampLines.maxOf { detailPaint.measureText(it) }

        val minContentWidth = shortSide * 0.19f
        val maxContentWidth = (stampedBitmap.width - margin * 2 - horizontalPadding * 2).coerceAtLeast(1f)
        val contentWidth = maxOf(
            minContentWidth,
            headerWidth,
            hrRowWidth,
            rrRowWidth,
            exprRowWidth,
            timestampWidth,
        ).coerceAtMost(maxContentWidth)

        val panelWidth = contentWidth + horizontalPadding * 2
        val timestampHeight = timestampLines.size * detailTextSize +
            (timestampLines.size - 1).coerceAtLeast(0) * timestampLineGap
        val panelHeight = verticalPadding * 2 +
            headerTextSize + rowGap +
            valueTextSize + rowGap +
            valueTextSize + rowGap +
            valueTextSize + dividerGap +
            dividerGap + timestampHeight

        val right = stampedBitmap.width - margin
        val left = (right - panelWidth).coerceAtLeast(margin)
        val top = ((stampedBitmap.height - panelHeight) / 2f).coerceAtLeast(margin)
        val bottom = (top + panelHeight).coerceAtMost(stampedBitmap.height - margin)
        val bounds = RectF(left, top, right, bottom)

        val cornerRadius = shortSide * 0.024f
        val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(148, 10, 14, 18)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1.5f, shortSide * 0.002f)
            color = Color.argb(58, 255, 255, 255)
        }
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, panelPaint)
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, borderPaint)

        val contentLeft = bounds.left + horizontalPadding
        val contentRight = bounds.right - horizontalPadding
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(117, 216, 207)
        }

        // Header
        val headerBaseline = bounds.top + verticalPadding + headerTextSize * 0.85f
        canvas.drawCircle(
            contentLeft + dotRadius,
            headerBaseline - headerTextSize * 0.34f,
            dotRadius,
            dotPaint,
        )
        canvas.drawText(PANEL_TITLE, contentLeft + dotRadius * 2 + dotGap, headerBaseline, headerPaint)

        // HR row
        val hrBaseline = headerBaseline + rowGap + valueTextSize * 0.85f
        canvas.drawText(HR_LABEL, contentLeft, hrBaseline, labelPaint)
        canvas.drawText(pulseValue, contentRight, hrBaseline, valuePaint)

        // RR row
        val rrBaseline = hrBaseline + rowGap + valueTextSize * 0.85f
        canvas.drawText(RR_LABEL, contentLeft, rrBaseline, labelPaint)
        canvas.drawText(breathingValue, contentRight, rrBaseline, valuePaint)

        // EXPR row
        val exprBaseline = rrBaseline + rowGap + valueTextSize * 0.85f
        canvas.drawText(EXPR_LABEL, contentLeft, exprBaseline, labelPaint)
        canvas.drawText(expressionValue, contentRight, exprBaseline, valuePaint)

        // Divider
        val dividerY = exprBaseline + dividerGap
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(48, 255, 255, 255)
            strokeWidth = maxOf(1f, shortSide * 0.0018f)
        }
        canvas.drawLine(contentLeft, dividerY, contentRight, dividerY, dividerPaint)

        // Capture timestamp
        var timestampBaseline = dividerY + dividerGap + detailTextSize * 0.85f
        timestampLines.forEachIndexed { index, line ->
            canvas.drawText(line, contentLeft, timestampBaseline, detailPaint)
            if (index < timestampLines.lastIndex) {
                timestampBaseline += detailTextSize + timestampLineGap
            }
        }
        return stampedBitmap
    }

    private const val PANEL_TITLE = "VITALS"
    private const val HR_LABEL = "HR"
    private const val RR_LABEL = "RR"
    private const val EXPR_LABEL = "EXPR"
}