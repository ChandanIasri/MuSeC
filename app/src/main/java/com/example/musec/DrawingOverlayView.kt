package com.example.musec

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

class DrawingOverlayView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private var detections: List<DetectionResult> = emptyList()
    private var imageWidth: Int = 1
    private var imageHeight: Int = 1

    private val boxPaint = Paint().apply {
        color = Color.RED
        style = Paint.Style.STROKE
        strokeWidth = 4f
        isAntiAlias = true
    }

    fun setDetections(results: List<DetectionResult>, imgWidth: Int, imgHeight: Int) {
        detections = results
        imageWidth = imgWidth
        imageHeight = imgHeight
        invalidate()
    }

    fun clearDetections() {
        detections = emptyList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val scaleX = width.toFloat() / imageWidth.toFloat()
        val scaleY = height.toFloat() / imageHeight.toFloat()

        for (detection in detections) {
            val box = detection.boundingBox
            val left = box.left * scaleX
            val top = box.top * scaleY
            val right = box.right * scaleX
            val bottom = box.bottom * scaleY

            canvas.drawRect(left, top, right, bottom, boxPaint)
        }
    }
}