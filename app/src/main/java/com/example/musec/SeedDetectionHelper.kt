package com.example.musec

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

class SeedDetectionHelper(private val context: Context) {

    private val inputSize = 640
    private val confidenceThreshold = 0.25f

    private val interpreter: Interpreter by lazy {
        Interpreter(loadModelFile("best_float32.tflite"))
    }

    private val labels: List<String> by lazy {
        context.assets.open("labels.txt").bufferedReader().readLines()
    }

    private fun loadModelFile(modelName: String): ByteBuffer {
        val fileDescriptor = context.assets.openFd(modelName)
        val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
        val fileChannel = inputStream.channel

        return fileChannel.map(
            FileChannel.MapMode.READ_ONLY,
            fileDescriptor.startOffset,
            fileDescriptor.declaredLength
        )
    }

    fun detectSeeds(bitmap: Bitmap): List<DetectionResult> {
        val originalWidth = bitmap.width
        val originalHeight = bitmap.height

        val resizedBitmap = Bitmap.createScaledBitmap(bitmap, inputSize, inputSize, true)
        val inputBuffer = convertBitmapToByteBuffer(resizedBitmap)

        // Model output: [1, 300, 6]
        val output = Array(1) { Array(300) { FloatArray(6) } }

        interpreter.run(inputBuffer, output)

        val detections = mutableListOf<DetectionResult>()

        for (i in 0 until 300) {
            val row = output[0][i]

            val x1 = row[0]
            val y1 = row[1]
            val x2 = row[2]
            val y2 = row[3]
            val score = row[4]
            val classId = row[5].toInt()

            if (score < confidenceThreshold) continue

            // Convert from 640x640 model space back to original image size
            val left = (x1 / inputSize) * originalWidth
            val top = (y1 / inputSize) * originalHeight
            val right = (x2 / inputSize) * originalWidth
            val bottom = (y2 / inputSize) * originalHeight

            // Basic sanity check
            if (right <= left || bottom <= top) continue

            val rect = RectF(left, top, right, bottom)

            detections.add(
                DetectionResult(
                    boundingBox = rect,
                    score = score,
                    classIndex = classId,
                    className = labels.getOrElse(classId) { "seed" }
                )
            )
        }

        return detections
    }

    private fun convertBitmapToByteBuffer(bitmap: Bitmap): ByteBuffer {
        val byteBuffer = ByteBuffer.allocateDirect(1 * inputSize * inputSize * 3 * 4)
        byteBuffer.order(ByteOrder.nativeOrder())

        val pixels = IntArray(inputSize * inputSize)
        bitmap.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)

        var index = 0
        for (y in 0 until inputSize) {
            for (x in 0 until inputSize) {
                val pixel = pixels[index++]

                val r = ((pixel shr 16) and 0xFF) / 255.0f
                val g = ((pixel shr 8) and 0xFF) / 255.0f
                val b = (pixel and 0xFF) / 255.0f

                byteBuffer.putFloat(r)
                byteBuffer.putFloat(g)
                byteBuffer.putFloat(b)
            }
        }

        byteBuffer.rewind()
        return byteBuffer
    }

    fun drawFinalAnnotatedImage(bitmap: Bitmap, detections: List<DetectionResult>, genotype: String): Bitmap {
        val mutableBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(mutableBitmap)

        val boxPaint = Paint().apply {
            color = Color.RED
            style = Paint.Style.STROKE
            strokeWidth = 3f
            isAntiAlias = true
        }

        val infoTextPaint = Paint().apply {
            color = Color.WHITE
            textSize = 40f
            isAntiAlias = true
            isFakeBoldText = true
        }

        val infoBgPaint = Paint().apply {
            color = Color.parseColor("#AA000000")
            style = Paint.Style.FILL
        }

        val genotypePaint = Paint().apply {
            color = Color.WHITE
            textSize = 40f
            isAntiAlias = true
            isFakeBoldText = true
        }

        val genotypeBgPaint = Paint().apply {
            color = Color.parseColor("#AA000000")
            style = Paint.Style.FILL
        }

        // Draw only bounding boxes
        detections.forEach { detection ->
            canvas.drawRect(detection.boundingBox, boxPaint)
        }

        // -------------------------------
        // Total count at top-left corner
        // -------------------------------
        val totalCountText = "Total Count: ${detections.size}"
        val countPadding = 20f
        val countTextWidth = infoTextPaint.measureText(totalCountText)
        val countTextHeight = infoTextPaint.textSize

        val countLeft = 12f
        val countTop = 12f
        val countRight = countLeft + countTextWidth + 2 * countPadding
        val countBottom = countTop + countTextHeight + 20f

        canvas.drawRect(countLeft, countTop, countRight, countBottom, infoBgPaint)
        canvas.drawText(
            totalCountText,
            countLeft + countPadding,
            countBottom - 10f,
            infoTextPaint
        )

        // -------------------------------
        // Genotype at bottom center
        // -------------------------------
        val genotypeText = "Genotype: $genotype"
        val maxWidth = bitmap.width * 0.9f

        var textSize = 40f
        do {
            genotypePaint.textSize = textSize
            textSize -= 2f
        } while (genotypePaint.measureText(genotypeText) > maxWidth && textSize > 20f)

        val genotypeTextWidth = genotypePaint.measureText(genotypeText)
        val genotypeTextHeight = genotypePaint.textSize
        val gPadding = 20f

        val gLeft = (bitmap.width - genotypeTextWidth) / 2 - gPadding
        val gTop = bitmap.height - genotypeTextHeight - 40f
        val gRight = (bitmap.width + genotypeTextWidth) / 2 + gPadding
        val gBottom = bitmap.height - 10f

        canvas.drawRect(gLeft, gTop, gRight, gBottom, genotypeBgPaint)
        canvas.drawText(
            genotypeText,
            (bitmap.width - genotypeTextWidth) / 2,
            gBottom - 10f,
            genotypePaint
        )

        return mutableBitmap
    }
}