package com.sheetsnap.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sheetsnap.app.model.MergedRange
import com.sheetsnap.app.model.SheetData

@Composable
fun SmartCommandDialog(
    sheet: SheetData,
    selection: MergedRange?,
    onDismiss: () -> Unit,
    onRunCommand: (String) -> Unit
) {
    var commandText by remember { mutableStateOf("") }

    val quickCommands = remember(sheet, selection) {
        buildList {
            add("Clean Empty" to "remove empty cells, columns, rows")
            add("Remove Empty Rows" to "remove empty rows")
            add("Remove Empty Cols" to "remove empty columns")
            if (selection != null && selection.colSpan >= 2) {
                add("Keep Selected ${selection.colSpan} Cols" to "get these columns only")
            } else if (sheet.cols >= 2) {
                add("Keep First 2 Cols" to "get first 2 columns only")
            }
            if (selection != null && selection.rowSpan >= 2) {
                add("Keep Selected ${selection.rowSpan} Rows" to "get these rows only")
            } else if (sheet.rows >= 2) {
                add("Keep First 2 Rows" to "get first 2 rows only")
            }
            add("Remove Duplicates" to "remove duplicates")
            add("Trim Spaces" to "trim spaces")
            val firstHeader = sheet.cellAt(0, 0).rawText.trim().takeIf { it.isNotBlank() } ?: sheet.headerLabel(0)
            add("Sort A→Z ($firstHeader)" to "sort by ${sheet.headerLabel(0)}")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("AI Sheet Commands") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Run offline smart commands on \"${sheet.name}\" (supports Undo anytime):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = commandText,
                    onValueChange = { commandText = it },
                    label = { Text("Command") },
                    placeholder = { Text("e.g. get columns A and B only") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Quick AI Actions:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickCommands.forEach { (label, cmd) ->
                        AssistChip(
                            onClick = { commandText = cmd },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text(
                    text = "Examples: \"remove extra empty cells, columns, rows\" • \"get EMPNAME and TICKETNO only\" • \"get these 2 rows only\" • \"replace O with 0\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                enabled = commandText.isNotBlank(),
                onClick = { onRunCommand(commandText) }
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
