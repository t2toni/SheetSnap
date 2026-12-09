package com.sheetsnap.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.sheetsnap.app.data.AppSettings
import com.sheetsnap.app.export.ExportResult
import com.sheetsnap.app.model.ExportFormat
import com.sheetsnap.app.model.WorkbookData
import com.sheetsnap.app.ui.ExportUiState
import com.sheetsnap.app.ui.theme.ExcelGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    workbook: WorkbookData?,
    settings: AppSettings,
    exportState: ExportUiState,
    onBack: () -> Unit,
    onSelectOutputFolder: (Uri, String) -> Unit,
    onExport: (fileName: String, format: ExportFormat, includeFormatting: Boolean, highlightUncertain: Boolean) -> Unit,
    onExportToUri: (Uri, ExportFormat, Boolean, Boolean, (Boolean, String?) -> Unit) -> Unit,
    onBuildShareIntent: (ExportResult) -> Intent,
    onBuildOpenIntent: (ExportResult) -> Intent
) {
    val context = LocalContext.current
    if (workbook == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Export Workbook") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { p ->
            Box(Modifier.fillMaxSize().padding(p), contentAlignment = Alignment.Center) {
                Text("No active workbook to export.")
            }
        }
        return
    }

    var selectedFormat by remember { mutableStateOf(ExportFormat.XLSX) }
    var fileName by remember(workbook.id) { mutableStateOf(workbook.title.replace(" ", "_")) }
    var includeFormatting by remember { mutableStateOf(true) }
    var highlightUncertain by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val name = DocumentFile.fromTreeUri(context, uri)?.name ?: "Selected Folder"
            onSelectOutputFolder(uri, name)
        }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(selectedFormat.mimeType)
    ) { uri ->
        if (uri != null) {
            onExportToUri(uri, selectedFormat, includeFormatting, highlightUncertain) { ok, err ->
                Toast.makeText(
                    context,
                    if (ok) "Saved ${selectedFormat.extension.uppercase()} file!" else "Save failed: $err",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val mergedCount = workbook.sheets.sumOf { it.mergedRegions.size }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Export Workbook") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Summary Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(workbook.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${workbook.sheets.size} sheet(s) • ${workbook.totalRows} rows • ${workbook.totalCols} max columns • $mergedCount merged region(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text("File Name") },
                suffix = { Text(".${selectedFormat.extension}") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Format Selector
            Text("Export Format", style = MaterialTheme.typography.titleMedium)
            ExportFormat.entries.forEach { fmt ->
                val isSelected = selectedFormat == fmt
                Card(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) ExcelGreen else MaterialTheme.colorScheme.outline
                    ),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        else MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedFormat = fmt }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = isSelected, onClick = { selectedFormat = fmt })
                        Icon(
                            imageVector = when (fmt) {
                                ExportFormat.XLSX -> Icons.Rounded.TableChart
                                ExportFormat.CSV -> Icons.Rounded.Description
                                ExportFormat.PDF -> Icons.Rounded.PictureAsPdf
                            },
                            contentDescription = null,
                            tint = if (isSelected) ExcelGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(fmt.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = when (fmt) {
                                    ExportFormat.XLSX -> "Genuine OOXML workbook with types, merges, widths & styles"
                                    ExportFormat.CSV -> "UTF-8 CSV with BOM for universal spreadsheet import"
                                    ExportFormat.PDF -> "Paginated landscape PDF preserving table borders & headers"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (selectedFormat != ExportFormat.CSV) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Preserve Styling & Headers", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Export bold, italic, underline, alignment, widths & green header shading",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = includeFormatting, onCheckedChange = { includeFormatting = it })
                        }

                        if (selectedFormat == ExportFormat.XLSX && workbook.uncertainCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Highlight Uncertain OCR Cells", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Tint ${workbook.uncertainCount} low-confidence cell(s) yellow in Excel",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(checked = highlightUncertain, onCheckedChange = { highlightUncertain = it })
                            }
                        }
                    }
                }
            }

            // Output Folder Selector (SAF)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Output Folder", style = MaterialTheme.typography.labelMedium)
                        Text(
                            settings.outputFolderName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedButton(onClick = { folderPicker.launch(null) }) {
                        Text("Change")
                    }
                }
            }

            // Primary Export Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { saveAsLauncher.launch("$fileName.${selectedFormat.extension}") },
                    enabled = !exportState.isExporting,
                    modifier = Modifier.weight(0.42f).height(50.dp)
                ) {
                    Text("Save As...")
                }
                Button(
                    onClick = {
                        onExport(fileName, selectedFormat, includeFormatting, highlightUncertain)
                    },
                    enabled = !exportState.isExporting,
                    modifier = Modifier.weight(0.58f).height(50.dp)
                ) {
                    if (exportState.isExporting) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export ${selectedFormat.extension.uppercase()}", fontWeight = FontWeight.Bold)
                    }
                }
            }

            exportState.errorMessage?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            exportState.lastResult?.let { res ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ExcelGreen)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Exported ${res.fileName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = if (res.externalUri != null) {
                                "Saved to ${settings.outputFolderName} and local app storage."
                            } else {
                                "Saved locally (${res.localFile.length() / 1024} KB). Choose an output folder or use Save As to copy to Downloads."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(onBuildShareIntent(res))
                                    }.onFailure {
                                        Toast.makeText(context, "No app available to share", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Share")
                            }
                            Button(
                                onClick = {
                                    runCatching {
                                        context.startActivity(onBuildOpenIntent(res))
                                    }.onFailure {
                                        Toast.makeText(
                                            context,
                                            "No ${res.format.extension.uppercase()} viewer installed; try Share.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open")
                            }
                        }
                    }
                }
            }
        }
    }
}
