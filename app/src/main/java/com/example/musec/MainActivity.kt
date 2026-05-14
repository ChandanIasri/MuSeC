package com.example.musec

import android.Manifest
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var imageView: ImageView
    private lateinit var btnGallery: Button
    private lateinit var btnCamera: Button
    private lateinit var btnCount: Button
    private lateinit var btnNextGenotype: Button
    private lateinit var btnShareCsv: Button
    private lateinit var tvGenotype: TextView
    private lateinit var tvCount: TextView
    private lateinit var progressBar: ProgressBar

    private lateinit var seedDetectionHelper: SeedDetectionHelper

    private var genotypeName: String = ""
    private var selectedBitmap: Bitmap? = null
    private var countingDone = false

//    companion object {
//        private const val CAMERA_PERMISSION_CODE = 101
//    }

    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let { loadGalleryImage(it) }
        }

//    private val cameraLauncher =
//        registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap: Bitmap? ->
//            if (bitmap != null) {
//                selectedBitmap = bitmap
//                imageView.setImageBitmap(bitmap)
//                tvCount.text = "Seed Count: Not counted yet"
//                countingDone = false
//                btnNextGenotype.isEnabled = false
//                Toast.makeText(this, "Image captured", Toast.LENGTH_SHORT).show()
//            } else {
//                Toast.makeText(this, "Camera failed", Toast.LENGTH_SHORT).show()
//            }
//        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        imageView = findViewById(R.id.imageView)
        btnGallery = findViewById(R.id.btnGallery)
        btnCamera = findViewById(R.id.btnCamera)
        btnCount = findViewById(R.id.btnCount)
        btnNextGenotype = findViewById(R.id.btnNextGenotype)
        btnShareCsv = findViewById(R.id.btnShareCsv)
        tvGenotype = findViewById(R.id.tvGenotype)
        tvCount = findViewById(R.id.tvCount)
        progressBar = findViewById(R.id.progressBar)

        seedDetectionHelper = SeedDetectionHelper(this)

        btnNextGenotype.isEnabled = false

        showGenotypeDialog()

        btnGallery.setOnClickListener {
            if (validateGenotype()) galleryLauncher.launch("image/*")
        }

        btnCamera.setOnClickListener {
            if (validateGenotype()) {
                val intent = Intent(this, SeedCameraActivity::class.java)
                intent.putExtra("genotype_name", genotypeName)
                startActivity(intent)
            }
        }

        btnCount.setOnClickListener {
            if (!validateGenotype()) return@setOnClickListener

            if (selectedBitmap == null) {
                Toast.makeText(this, "Select image first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            runCounting()
        }

        btnNextGenotype.setOnClickListener {
            if (countingDone) resetForNextGenotype()
            else Toast.makeText(this, "Count first", Toast.LENGTH_SHORT).show()
        }

        btnShareCsv.setOnClickListener {
            shareCsvFile()
        }
    }

    private fun validateGenotype(): Boolean {
        return if (genotypeName.isBlank()) {
            Toast.makeText(this, "Enter genotype first", Toast.LENGTH_LONG).show()
            showGenotypeDialog()
            false
        } else true
    }

    private fun loadGalleryImage(uri: Uri) {
        try {
            contentResolver.openInputStream(uri)?.use {
                val bitmap = BitmapFactory.decodeStream(it)
                selectedBitmap = bitmap
                imageView.setImageBitmap(bitmap)
                tvCount.text = "Seed Count: Not counted yet"
                countingDone = false
                btnNextGenotype.isEnabled = false
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Error loading image", Toast.LENGTH_SHORT).show()
        }
    }

    private fun runCounting() {
        val bitmap = selectedBitmap ?: return

        progressBar.visibility = View.VISIBLE
        btnCount.isEnabled = false

        Thread {
            try {
                val detections = seedDetectionHelper.detectSeeds(bitmap)
                val resultBitmap = seedDetectionHelper.drawFinalAnnotatedImage(bitmap, detections, genotypeName)

                val imageName = saveImage(resultBitmap, genotypeName)

                CsvHelper.appendRow(
                    context = this,
                    genotype = genotypeName,
                    count = detections.size,
                    imageFileName = imageName
                )

                runOnUiThread {
                    imageView.setImageBitmap(resultBitmap)
                    tvCount.text = "Seed Count: ${detections.size}"
                    countingDone = true
                    btnNextGenotype.isEnabled = true
                    progressBar.visibility = View.GONE
                    btnCount.isEnabled = true
                }

            } catch (e: Exception) {
                runOnUiThread {
                    progressBar.visibility = View.GONE
                    btnCount.isEnabled = true
                    Toast.makeText(this, "ERROR: ${e.message}", Toast.LENGTH_LONG).show()
                    e.printStackTrace()
                }
            }
        }.start()
    }

    private fun saveImage(bitmap: Bitmap, genotype: String): String {

        val fileName = "${genotype}_${System.currentTimeMillis()}.jpg"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MuSeC")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val resolver = contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)

        uri?.let {
            val outputStream = resolver.openOutputStream(it)
            outputStream?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
            }

            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }

        return fileName
    }

    private fun shareCsvFile() {
        try {
            val file = CsvHelper.getCsvFile(this)

            if (!file.exists()) {
                Toast.makeText(this, "CSV not created yet", Toast.LENGTH_SHORT).show()
                return
            }

            val uri = CsvHelper.getCsvUri(this)

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("MuSeC CSV", uri)
            }

            startActivity(Intent.createChooser(intent, "Share CSV"))

        } catch (e: Exception) {
            Toast.makeText(this, "CSV open failed: ${e.message}", Toast.LENGTH_LONG).show()
            e.printStackTrace()
        }
    }

    private fun showGenotypeDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_genotype, null)
        val et = view.findViewById<EditText>(R.id.etGenotype)

        AlertDialog.Builder(this)
            .setTitle("Enter Genotype")
            .setView(view)
            .setCancelable(false)
            .setPositiveButton("OK") { _, _ ->
                val text = et.text.toString().trim()

                if (text.isEmpty()) {
                    Toast.makeText(this, "Mandatory", Toast.LENGTH_LONG).show()
                    showGenotypeDialog()
                } else {
                    genotypeName = text
                    tvGenotype.text = "Image Name: $genotypeName"
                }
            }
            .show()
    }

    private fun resetForNextGenotype() {
        genotypeName = ""
        selectedBitmap = null
        countingDone = false

        imageView.setImageDrawable(null)
        tvGenotype.text = "Image Name: Not Set"
        tvCount.text = "Seed Count: 0"
        btnNextGenotype.isEnabled = false

        showGenotypeDialog()
    }

//    private fun checkCameraPermission(): Boolean {
//        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
//                PackageManager.PERMISSION_GRANTED
//    }
//
//    private fun requestCameraPermission() {
//        ActivityCompat.requestPermissions(
//            this,
//            arrayOf(Manifest.permission.CAMERA),
//            CAMERA_PERMISSION_CODE
//        )
//    }
}