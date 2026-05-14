package com.example.musec

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileWriter

object CsvHelper {

    private const val CSV_NAME = "MuSeC_Seed_Counts.csv"

    private fun getMusecFolder(context: Context): File {
        val folder = File(context.getExternalFilesDir(null), "MuSeC")
        if (!folder.exists()) folder.mkdirs()
        return folder
    }

    fun appendRow(
        context: Context,
        genotype: String,
        count: Int,
        imageFileName: String
    ): File {
        val folder = getMusecFolder(context)
        val csvFile = File(folder, CSV_NAME)
        val isNew = !csvFile.exists()

        FileWriter(csvFile, true).use { writer ->
            if (isNew) {
                writer.append("Genotype,SeedCount,ImageFileName\n")
            }
            writer.append("$genotype,$count,$imageFileName\n")
        }

        return csvFile
    }

    fun getCsvFile(context: Context): File {
        return File(getMusecFolder(context), CSV_NAME)
    }

    fun getCsvUri(context: Context): Uri {
        val file = getCsvFile(context)
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }
}