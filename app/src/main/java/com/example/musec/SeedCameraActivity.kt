package com.example.musec

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class SeedCameraActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var overlayView: DrawingOverlayView
    private lateinit var tvLiveCount: TextView
    private lateinit var etGenotype: EditText
    private lateinit var btnCapture: Button

    private lateinit var cameraExecutor: ExecutorService
    private lateinit var seedDetectionHelper: SeedDetectionHelper

    private var imageCapture: ImageCapture? = null

    @Volatile
    private var isProcessingFrame = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCamera()
            } else {
                Toast.makeText(this, "Camera permission denied", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_seed_camera)

        previewView = findViewById(R.id.previewView)
        overlayView = findViewById(R.id.overlayView)
        tvLiveCount = findViewById(R.id.tvLiveCount)
        etGenotype = findViewById(R.id.etGenotype)
        btnCapture = findViewById(R.id.btnCapture)

        val genotypeFromIntent = intent.getStringExtra("genotype_name") ?: ""
        etGenotype.setText(genotypeFromIntent)

        seedDetectionHelper = SeedDetectionHelper(this)
        cameraExecutor = Executors.newSingleThreadExecutor()

        btnCapture.setOnClickListener {
            captureAndSaveFinalImage()
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                analyzeLiveFrame(imageProxy)
            }

            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    cameraSelector,
                    preview,
                    imageCapture,
                    imageAnalysis
                )
            } catch (e: Exception) {
                Log.e("SeedCameraActivity", "Camera binding failed", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeLiveFrame(imageProxy: ImageProxy) {
        if (isProcessingFrame) {
            imageProxy.close()
            return
        }

        isProcessingFrame = true

        try {
            val bitmap = imageProxyToBitmap(imageProxy)
            if (bitmap == null) {
                imageProxy.close()
                isProcessingFrame = false
                return
            }

            val rotatedBitmap = rotateBitmap(bitmap, imageProxy.imageInfo.rotationDegrees)
            val detections = seedDetectionHelper.detectSeeds(rotatedBitmap)

            runOnUiThread {
                overlayView.setDetections(
                    detections,
                    rotatedBitmap.width,
                    rotatedBitmap.height
                )
                tvLiveCount.text = "Detected Seeds: ${detections.size}"
            }

        } catch (e: Exception) {
            Log.e("SeedCameraActivity", "Live analysis failed", e)
        } finally {
            imageProxy.close()
            isProcessingFrame = false
        }
    }

    private fun captureAndSaveFinalImage() {
        val imageCapture = imageCapture ?: return

        val fileTime = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
            .format(System.currentTimeMillis())

        val displayName = "SEED_$fileTime.jpg"

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MuSeC")
        }

        val outputOptions = ImageCapture.OutputFileOptions.Builder(
            contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues
        ).build()

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    try {
                        val uri = outputFileResults.savedUri
                        if (uri == null) {
                            Toast.makeText(
                                this@SeedCameraActivity,
                                "Image save failed",
                                Toast.LENGTH_SHORT
                            ).show()
                            return
                        }

                        val capturedBitmap = contentResolver.openInputStream(uri)?.use { input ->
                            BitmapFactory.decodeStream(input)
                        }

                        if (capturedBitmap == null) {
                            Toast.makeText(
                                this@SeedCameraActivity,
                                "Failed to read saved image",
                                Toast.LENGTH_SHORT
                            ).show()
                            return
                        }

                        val genotype = etGenotype.text.toString().trim()
                        val detections = seedDetectionHelper.detectSeeds(capturedBitmap)

                        val annotatedBitmap = seedDetectionHelper.drawFinalAnnotatedImage(
                            capturedBitmap,
                            detections,
                            genotype
                        )

                        contentResolver.openOutputStream(uri, "w")?.use { stream ->
                            annotatedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
                        }

                        CsvHelper.appendRow(
                            context = this@SeedCameraActivity,
                            genotype = genotype,
                            count = detections.size,
                            imageFileName = displayName
                        )

                        Toast.makeText(
                            this@SeedCameraActivity,
                            "Saved successfully. Count: ${detections.size}",
                            Toast.LENGTH_LONG
                        ).show()

                    } catch (e: Exception) {
                        Log.e("SeedCameraActivity", "Annotation save failed", e)
                        Toast.makeText(
                            this@SeedCameraActivity,
                            "Saved, but annotation failed",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e("SeedCameraActivity", "Capture failed", exception)
                    Toast.makeText(
                        this@SeedCameraActivity,
                        "Capture failed",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        val image = imageProxy.image ?: return null
        return yuv420ToBitmap(image)
    }

    private fun yuv420ToBitmap(image: Image): Bitmap {
        val yBuffer = image.planes[0].buffer
        val uBuffer = image.planes[1].buffer
        val vBuffer = image.planes[2].buffer

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)
        yBuffer.get(nv21, 0, ySize)
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)

        val yuvImage = YuvImage(
            nv21,
            ImageFormat.NV21,
            image.width,
            image.height,
            null
        )

        val out = ByteArrayOutputStream()
        yuvImage.compressToJpeg(Rect(0, 0, image.width, image.height), 100, out)
        val imageBytes = out.toByteArray()

        return BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
    }

    private fun rotateBitmap(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return bitmap

        val matrix = Matrix().apply {
            postRotate(rotationDegrees.toFloat())
        }

        return Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            matrix,
            true
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}