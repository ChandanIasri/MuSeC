package com.example.musec

import android.graphics.RectF

data class DetectionResult(
    val boundingBox: RectF,
    val score: Float,
    val classIndex: Int,
    val className: String
)