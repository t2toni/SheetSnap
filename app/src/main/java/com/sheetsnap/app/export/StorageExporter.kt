package com.sheetsnap.app.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.sheetsnap.app.model.ExportFormat
import com.sheetsnap.app.model.WorkbookData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class ExportResult(
    val fileName: String,
    val localFile: File,
    val contentUri: Uri,
    val externalUri: Uri?,
    val format: ExportFormat
)

class StorageExporter(private val context: Context) {

    suspend fun exportWorkbook(
        workbook: WorkbookData,
        fileNameBase: String,
        format: ExportFormat,
        includeFormatting: Boolean,
        highlightUncertain: Boolean,
        safTreeUri: Uri?
    ): ExportResult = withContext(Dispatchers.IO) {
        val cleanBase = fileNameBase
            .replace(Regex("""[^a-zA-Z0-9._ -]"""), "_")
            .trim()
            .ifEmpty { "SheetSnap_Export" }
        val fileName = if (cleanBase.endsWith(".${format.extension}", ignoreCase = true)) {
            cleanBase
        } else {
            "$cleanBase.${format.extension}"
        }

        val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
        val localFile = File(exportsDir, fileName)

        FileOutputStream(localFile).use { out ->
            when (format) {
                ExportFormat.XLSX -> XlsxExporter.export(
                    workbookData = workbook,
                    outputStream = out,
                    includeFormatting = includeFormatting,
                    highlightUncertain = highlightUncertain
                )
                ExportFormat.CSV -> CsvExporter.export(workbookData = workbook, outputStream = out)
                ExportFormat.PDF -> PdfExporter.export(
                    workbookData = workbook,
                    outputStream = out,
                    includeFormatting = includeFormatting
                )
            }
        }

        val localUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            localFile
        )

        var externalUri: Uri? = null
        if (safTreeUri != null) {
            val treeDoc = DocumentFile.fromTreeUri(context, safTreeUri)
            if (treeDoc != null && treeDoc.canWrite()) {
                treeDoc.findFile(fileName)?.delete()
                val created = treeDoc.createFile(format.mimeType, fileName)
                if (created != null) {
                    context.contentResolver.openOutputStream(created.uri)?.use { safOut ->
                        localFile.inputStream().use { input ->
                            input.copyTo(safOut)
                        }
                    }
                    externalUri = created.uri
                }
            }
        }

        ExportResult(
            fileName = fileName,
            localFile = localFile,
            contentUri = localUri,
            externalUri = externalUri,
            format = format
        )
    }

    suspend fun writeToExplicitUri(
        workbook: WorkbookData,
        targetUri: Uri,
        format: ExportFormat,
        includeFormatting: Boolean,
        highlightUncertain: Boolean
    ) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(targetUri)?.use { out ->
            when (format) {
                ExportFormat.XLSX -> XlsxExporter.export(workbook, out, includeFormatting, highlightUncertain)
                ExportFormat.CSV -> CsvExporter.export(workbook, out)
                ExportFormat.PDF -> PdfExporter.export(workbook, out, includeFormatting)
            }
        }
    }

    fun buildShareIntent(uri: Uri, format: ExportFormat, title: String): Intent {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(share, "Share ${format.label}")
    }

    fun buildOpenIntent(uri: Uri, format: ExportFormat): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, format.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
