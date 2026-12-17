package com.hardwarepulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class Sensor3DView(context: Context) : View(context) {
    init {
        contentDescription = "Cubo 3D orientable por sensores"
    }

    private val vertices = arrayOf(
        floatArrayOf(-1f, -1f, -1f),
        floatArrayOf(1f, -1f, -1f),
        floatArrayOf(1f, 1f, -1f),
        floatArrayOf(-1f, 1f, -1f),
        floatArrayOf(-1f, -1f, 1f),
        floatArrayOf(1f, -1f, 1f),
        floatArrayOf(1f, 1f, 1f),
        floatArrayOf(-1f, 1f, 1f)
    )
    private val edges = arrayOf(
        intArrayOf(0, 1, 0), intArrayOf(1, 2, 1),
        intArrayOf(2, 3, 0), intArrayOf(3, 0, 1),
        intArrayOf(4, 5, 0), intArrayOf(5, 6, 1),
        intArrayOf(6, 7, 0), intArrayOf(7, 4, 1),
        intArrayOf(0, 4, 2), intArrayOf(1, 5, 2),
        intArrayOf(2, 6, 2), intArrayOf(3, 7, 2)
    )
    private val projected = Array(vertices.size) { FloatArray(2) }
    private val edgePaints = arrayOf(
        linePaint(0xFFFF7777.toInt(), 2.4f),
        linePaint(0xFF66D6A4.toInt(), 2.4f),
        linePaint(0xFF78A1FF.toInt(), 2.4f)
    )
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE9EDF5.toInt()
        textSize = 12f * resources.displayMetrics.density
        typeface = android.graphics.Typeface.create(
            "sans-serif-medium",
            android.graphics.Typeface.NORMAL
        )
    }
    private var yaw = 0f
    private var pitch = 0f
    private var roll = 0f
    private var sensorsAvailable = false
    private var hasOrientation = false

    fun setSensorsAvailable(available: Boolean) {
        sensorsAvailable = available
        invalidate()
    }

    fun setOrientation(yaw: Float, pitch: Float, roll: Float) {
        this.yaw = yaw
        this.pitch = pitch
        this.roll = roll
        hasOrientation = true
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!sensorsAvailable || !hasOrientation) {
            val message = if (!sensorsAvailable) {
                "No hay sensor de orientación disponible"
            } else {
                "Mueve suavemente el teléfono"
            }
            textPaint.color = 0xFF9AA4B2.toInt()
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(message, width / 2f, height / 2f, textPaint)
            return
        }

        val yawCos = cos(yaw)
        val yawSin = sin(yaw)
        val pitchCos = cos(pitch)
        val pitchSin = sin(pitch)
        val rollCos = cos(roll)
        val rollSin = sin(roll)
        val scale = min(width, height) * 0.30f
        val centerX = width / 2f
        val centerY = height / 2f

        vertices.forEachIndexed { index, point ->
            project(point, projected[index], yawCos, yawSin, pitchCos, pitchSin, rollCos, rollSin, scale, centerX, centerY)
        }
        edges.forEach { edge ->
            val start = projected[edge[0]]
            val end = projected[edge[1]]
            canvas.drawLine(start[0], start[1], end[0], end[1], edgePaints[edge[2]])
        }
        drawAxisLabel(canvas, 1, "X", 0xFFFF7777.toInt())
        drawAxisLabel(canvas, 2, "Y", 0xFF66D6A4.toInt())
        drawAxisLabel(canvas, 4, "Z", 0xFF78A1FF.toInt())
    }

    private fun drawAxisLabel(canvas: Canvas, vertex: Int, label: String, color: Int) {
        val point = projected[vertex]
        textPaint.color = color
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(label, point[0] + 4f * resources.displayMetrics.density, point[1], textPaint)
    }

    private fun project(
        point: FloatArray,
        destination: FloatArray,
        yawCos: Float,
        yawSin: Float,
        pitchCos: Float,
        pitchSin: Float,
        rollCos: Float,
        rollSin: Float,
        scale: Float,
        centerX: Float,
        centerY: Float
    ) {
        val yawX = point[0] * yawCos - point[1] * yawSin
        val yawY = point[0] * yawSin + point[1] * yawCos
        val pitchX = yawX * pitchCos + point[2] * pitchSin
        val pitchZ = -yawX * pitchSin + point[2] * pitchCos
        val rollY = yawY * rollCos - pitchZ * rollSin
        val rollZ = yawY * rollSin + pitchZ * rollCos
        val perspective = 4f / (4f - rollZ)
        destination[0] = centerX + pitchX * scale * perspective
        destination[1] = centerY - rollY * scale * perspective
    }

    private fun linePaint(color: Int, widthDp: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = widthDp * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
}
