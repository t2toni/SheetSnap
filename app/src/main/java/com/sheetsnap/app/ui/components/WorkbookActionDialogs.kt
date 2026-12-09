package com.sheetsnap.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sheetsnap.app.model.SheetData
import com.sheetsnap.app.model.SheetEditorOperations
import com.sheetsnap.app.ui.AppendPhotoMode

@Composable
fun RemoveDuplicatesDialog(
    sheet: SheetData,
    onDismiss: () -> Unit,
    onConfirm: (ignoreCase: Boolean, normalizeWhitespace: Boolean, keyColumn: Int?, removeBlankRows: Boolean) -> Unit
) {
    var ignoreCase by remember { mutableStateOf(true) }
    var normalizeWhitespace by remember { mutableStateOf(true) }
    var removeBlankRows by remember { mutableStateOf(false) }
    var selectedKeyColumn by remember { mutableStateOf<Int?>(null) }

    val previewMatches = remember(sheet, ignoreCase, normalizeWhitespace, selectedKeyColumn, removeBlankRows) {
        SheetEditorOperations.findDuplicateRowIndices(
            sheet = sheet,
            ignoreCase = ignoreCase,
            normalizeWhitespace = normalizeWhitespace,
            keyColumn = selectedKeyColumn,
            includeBlankRows = removeBlankRows
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
        title = { Text("Remove Repeated Data") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (previewMatches.isEmpty()) {
                        "No repeated rows detected with the selected rule."
                    } else {
                        "Found ${previewMatches.size} repeated row(s) in \"${sheet.name}\". First occurrences are kept."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (previewMatches.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (previewMatches.isNotEmpty()) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text("Check duplicates by:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedKeyColumn == null,
                        onClick = { selectedKeyColumn = null },
                        label = { Text("All Columns") }
                    )
                    for (c in 0 until sheet.cols) {
                        val headerText = sheet.cellAt(0, c).rawText.trim()
                        val colLabel = if (headerText.isNotEmpty() && sheet.headerRowCount > 0) {
                            "${sheet.headerLabel(c)} ($headerText)".take(16)
                        } else {
                            "Col ${sheet.headerLabel(c)}"
                        }
                        FilterChip(
                            selected = selectedKeyColumn == c,
                            onClick = { selectedKeyColumn = c },
                            label = { Text(colLabel) }
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = ignoreCase,
                        onCheckedChange = {
                            ignoreCase = it
                            normalizeWhitespace = it
                        }
                    )
                    Text("Ignore case & extra spaces", style = MaterialTheme.typography.bodySmall)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = removeBlankRows,
                        onCheckedChange = { removeBlankRows = it }
                    )
                    Text("Also remove completely blank rows", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = previewMatches.isNotEmpty(),
                onClick = {
                    onConfirm(ignoreCase, normalizeWhitespace, selectedKeyColumn, removeBlankRows)
                }
            ) {
                Text("Remove (${previewMatches.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun AddPhotoToWorkbookDialog(
    activeSheetName: String,
    onDismiss: () -> Unit,
    onCaptureCamera: (AppendPhotoMode) -> Unit,
    onImportGallery: (AppendPhotoMode) -> Unit
) {
    var mode by remember { mutableStateOf(AppendPhotoMode.APPEND_TO_ACTIVE_SHEET) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Photo to Document") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Scan or multi-select photos to add into this same workbook:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = mode == AppendPhotoMode.APPEND_TO_ACTIVE_SHEET,
                                onClick = { mode = AppendPhotoMode.APPEND_TO_ACTIVE_SHEET },
                                role = Role.RadioButton
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = mode == AppendPhotoMode.APPEND_TO_ACTIVE_SHEET,
                            onClick = null
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text("Append rows to \"$activeSheetName\"", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Best for multi-page or scrolled tables (skips repeated header)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = mode == AppendPhotoMode.ADD_AS_NEW_SHEET,
                                onClick = { mode = AppendPhotoMode.ADD_AS_NEW_SHEET },
                                role = Role.RadioButton
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = mode == AppendPhotoMode.ADD_AS_NEW_SHEET,
                            onClick = null
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text("Add as new sheet tab", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Keeps the new photo's table on its own sheet inside this workbook",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onImportGallery(mode) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gallery (Multi)")
                    }
                    Button(
                        onClick = { onCaptureCamera(mode) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Camera")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
