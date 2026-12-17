package com.hardwarepulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.min

class BatteryGaugeView(context: Context) : View(context) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    private val bounds = RectF()
    private var level = -1
    private var trackColor = 0xFFDCE1EA.toInt()
    private var progressColor = 0xFF315EDC.toInt()
    private var textColor = 0xFF171A21.toInt()

    fun update(level: Int, track: Int, progress: Int, text: Int) {
        this.level = level
        trackColor = track
        progressColor = progress
        textColor = text
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val stroke = 8f * resources.displayMetrics.density
        val size = min(width, height).toFloat()
        val radius = size / 2f - stroke
        if (radius <= 0f) return

        trackPaint.color = trackColor
        trackPaint.strokeWidth = stroke
        progressPaint.color = progressColor
        progressPaint.strokeWidth = stroke
        textPaint.color = textColor
        textPaint.textSize = 25f * resources.displayMetrics.density * resources.configuration.fontScale

        bounds.set(width / 2f - radius, height / 2f - radius, width / 2f + radius, height / 2f + radius)
        canvas.drawArc(bounds, -90f, 360f, false, trackPaint)
        if (level in 0..100) {
            canvas.drawArc(bounds, -90f, 360f * level / 100f, false, progressPaint)
        }

        val text = if (level in 0..100) "$level%" else "—"
        val metrics = textPaint.fontMetrics
        val baseline = height / 2f - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(text, width / 2f, baseline, textPaint)
    }
}
