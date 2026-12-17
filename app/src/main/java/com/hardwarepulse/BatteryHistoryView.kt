package com.hardwarepulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

class BatteryHistoryView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val temperatures = ArrayDeque<Float>()
    private val currents = ArrayDeque<Float>()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3B414D.toInt()
        strokeWidth = 1f
    }
    private val temperaturePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFA35C.toInt()
        strokeWidth = 4f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val currentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6D96FF.toInt()
        strokeWidth = 4f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun addSample(temperature: Float?, currentMa: Int?) {
        if (temperature != null) {
            temperatures.addLast(temperature)
            while (temperatures.size > 60) temperatures.removeFirst()
        }
        if (currentMa != null) {
            currents.addLast(currentMa.toFloat())
            while (currents.size > 60) currents.removeFirst()
        }
        invalidate()
    }

    fun clear() {
        temperatures.clear()
        currents.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = paddingLeft.toFloat()
        val right = width - paddingRight.toFloat()
        val top = paddingTop.toFloat()
        val bottom = height - paddingBottom.toFloat()
        if (right <= left || bottom <= top) return

        for (line in 0..3) {
            val y = top + (bottom - top) * line / 3f
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        drawSeries(canvas, temperatures, left, right, top, bottom, temperaturePaint)
        drawSeries(canvas, currents, left, right, top, bottom, currentPaint)
    }

    private fun drawSeries(
        canvas: Canvas,
        values: ArrayDeque<Float>,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        paint: Paint
    ) {
        if (values.size < 2) return
        val minimum = values.minOrNull() ?: return
        val maximum = values.maxOrNull() ?: return
        val range = max(maximum - minimum, 1f)
        val path = Path()
        values.forEachIndexed { index, value ->
            val x = left + (right - left) * index / max(values.size - 1, 1)
            val y = bottom - (bottom - top) * ((value - minimum) / range)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
    }
}
