package com.sheetsnap.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.TableRows
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sheetsnap.app.model.CellAddress
import com.sheetsnap.app.model.CellAlignment
import com.sheetsnap.app.model.MergedRange
import com.sheetsnap.app.model.SheetData
import com.sheetsnap.app.model.SheetEditorOperations
import com.sheetsnap.app.model.SmartSheetCommandEngine
import com.sheetsnap.app.model.WorkbookData
import com.sheetsnap.app.ui.AppendPhotoMode
import com.sheetsnap.app.ui.components.AddPhotoToWorkbookDialog
import com.sheetsnap.app.ui.components.RemoveDuplicatesDialog
import com.sheetsnap.app.ui.components.SmartCommandDialog
import com.sheetsnap.app.ui.theme.ExcelGreen
import com.sheetsnap.app.ui.theme.ExcelMintDarkTint
import com.sheetsnap.app.ui.theme.ExcelMintTint
import com.sheetsnap.app.ui.theme.UncertainAmber
import com.sheetsnap.app.ui.theme.UncertainAmberDarkBg
import com.sheetsnap.app.ui.theme.UncertainAmberLightBg
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun EditorScreen(
    workbook: WorkbookData?,
    activeSheetIndex: Int,
    canUndo: Boolean,
    canRedo: Boolean,
    onBack: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSelectSheet: (Int) -> Unit,
    onEditWorkbook: ((WorkbookData) -> WorkbookData) -> Unit,
    onUpdateSheet: ((SheetData) -> SheetData) -> Unit,
    onUpdateTitle: (String) -> Unit,
    onAddPhotoCamera: (AppendPhotoMode) -> Unit,
    onAddPhotoGallery: (AppendPhotoMode) -> Unit,
    onOpenExport: () -> Unit
) {
    if (workbook == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Spreadsheet Editor") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { p ->
            Box(Modifier.fillMaxSize().padding(p), contentAlignment = Alignment.Center) {
                Text("No workbook loaded.")
            }
        }
        return
    }

    val sheet = workbook.sheets.getOrElse(activeSheetIndex) { workbook.sheets.first() }
    var selectionStart by remember(activeSheetIndex) { mutableStateOf(CellAddress(0, 0)) }
    var selectionEnd by remember(activeSheetIndex) { mutableStateOf(CellAddress(0, 0)) }
    var isRangeSelectMode by remember { mutableStateOf(false) }

    val clampedRow = selectionStart.row.coerceIn(0, (sheet.rows - 1).coerceAtLeast(0))
    val clampedCol = selectionStart.col.coerceIn(0, (sheet.cols - 1).coerceAtLeast(0))
    val activeAddress = CellAddress(clampedRow, clampedCol)
    val activeRange = MergedRange(
        startRow = min(clampedRow, selectionEnd.row.coerceIn(0, sheet.rows - 1)),
        startCol = min(clampedCol, selectionEnd.col.coerceIn(0, sheet.cols - 1)),
        endRow = max(clampedRow, selectionEnd.row.coerceIn(0, sheet.rows - 1)),
        endCol = max(clampedCol, selectionEnd.col.coerceIn(0, sheet.cols - 1))
    )
    val activeCell = sheet.cellAt(activeAddress.row, activeAddress.col)
    var formulaText by remember(activeAddress, activeCell.rawText, activeSheetIndex) {
        mutableStateOf(activeCell.rawText)
    }

    // Dialog / Drawer states
    var showRenameWorkbookDialog by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var searchCaseSensitive by remember { mutableStateOf(false) }
    var searchFeedback by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    var columnMenuIndex by remember { mutableStateOf<Int?>(null) }
    var rowMenuIndex by remember { mutableStateOf<Int?>(null) }
    var showAddSheetDialog by remember { mutableStateOf(false) }
    var renameSheetId by remember { mutableStateOf<String?>(null) }
    var showDeduplicateDialog by remember { mutableStateOf(false) }
    var showAddPhotoDialog by remember { mutableStateOf(false) }
    var showSmartCommandDialog by remember { mutableStateOf(false) }

    val uncertainList = remember(sheet) { sheet.uncertainCells() }
    var uncertainCursor by remember { mutableIntStateOf(0) }

    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    val isDark = MaterialTheme.colorScheme.background.red < 0.3f

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(modifier = Modifier.clickable { showRenameWorkbookDialog = true }) {
                        Text(
                            text = workbook.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Tap title to rename • ${sheet.rows}×${sheet.cols}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onUndo, enabled = canUndo) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = onRedo, enabled = canRedo) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
                    }
                    IconButton(onClick = { showSmartCommandDialog = true }) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = "AI Sheet Commands",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = { showAddPhotoDialog = true }) {
                        Icon(Icons.Rounded.AddAPhoto, contentDescription = "Add Photo to Workbook")
                    }
                    IconButton(onClick = { showDeduplicateDialog = true }) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = "Remove Repeated Data")
                    }
                    IconButton(onClick = { showSearchBar = !showSearchBar }) {
                        Icon(Icons.Rounded.FindReplace, contentDescription = "Search and Replace")
                    }
                    IconButton(onClick = onOpenExport) {
                        Icon(
                            Icons.Rounded.FileDownload,
                            contentDescription = "Export",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            )
        },
        bottomBar = {
            // Multi-sheet tab bar
            Surface(tonalElevation = 4.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    workbook.sheets.forEachIndexed { idx, s ->
                        val selected = idx == activeSheetIndex
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) ExcelGreen else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.combinedClickable(
                                onClick = { onSelectSheet(idx) },
                                onLongClick = { renameSheetId = s.id }
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = s.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                                )
                                if (selected && workbook.sheets.size > 1) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Delete Sheet",
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clickable {
                                                onEditWorkbook { wb ->
                                                    SheetEditorOperations.deleteSheet(wb, s.id)
                                                }
                                            }
                                    )
                                }
                            }
                        }
                    }

                    AssistChip(
                        onClick = { showAddSheetDialog = true },
                        label = { Text("Add Sheet") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Formula & Cell Value Bar
            Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val rangeLabel = if (activeRange.rowSpan > 1 || activeRange.colSpan > 1) {
                        "${sheet.headerLabel(activeRange.startCol)}${activeRange.startRow + 1}:" +
                            "${sheet.headerLabel(activeRange.endCol)}${activeRange.endRow + 1}"
                    } else {
                        "${sheet.headerLabel(activeAddress.col)}${activeAddress.row + 1}"
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = rangeLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }

                    OutlinedTextField(
                        value = formulaText,
                        onValueChange = {
                            formulaText = it
                            onUpdateSheet { s ->
                                SheetEditorOperations.updateCellText(s, activeAddress.row, activeAddress.col, it)
                            }
                        },
                        placeholder = { Text("Enter cell value...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )

                    if (formulaText.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                formulaText = ""
                                onUpdateSheet { s ->
                                    SheetEditorOperations.updateCellText(s, activeAddress.row, activeAddress.col, "")
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Clear Cell")
                        }
                    }
                }
            }

            // Formatting & Table Operations Ribbon
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = {
                        onUpdateSheet { s ->
                            SheetEditorOperations.updateRangeStyle(s, activeRange) { st ->
                                st.copy(bold = !activeCell.style.bold)
                            }
                        }
                    }
                ) {
                    Icon(
                        Icons.Rounded.FormatBold,
                        contentDescription = "Bold",
                        tint = if (activeCell.style.bold) ExcelGreen else MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = {
                        onUpdateSheet { s ->
                            SheetEditorOperations.updateRangeStyle(s, activeRange) { st ->
                                st.copy(italic = !activeCell.style.italic)
                            }
                        }
                    }
                ) {
                    Icon(
                        Icons.Rounded.FormatItalic,
                        contentDescription = "Italic",
                        tint = if (activeCell.style.italic) ExcelGreen else MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = {
                        onUpdateSheet { s ->
                            SheetEditorOperations.updateRangeStyle(s, activeRange) { st ->
                                st.copy(underline = !activeCell.style.underline)
                            }
                        }
                    }
                ) {
                    Icon(
                        Icons.Rounded.FormatUnderlined,
                        contentDescription = "Underline",
                        tint = if (activeCell.style.underline) ExcelGreen else MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = {
                        onUpdateSheet { s ->
                            SheetEditorOperations.updateRangeStyle(s, activeRange) {
                                it.copy(alignment = CellAlignment.LEFT)
                            }
                        }
                    }
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.FormatAlignLeft,
                        contentDescription = "Align Left",
                        tint = if (activeCell.style.alignment == CellAlignment.LEFT) ExcelGreen else MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = {
                        onUpdateSheet { s ->
                            SheetEditorOperations.updateRangeStyle(s, activeRange) {
                                it.copy(alignment = CellAlignment.CENTER)
                            }
                        }
                    }
                ) {
                    Icon(
                        Icons.Rounded.FormatAlignCenter,
                        contentDescription = "Align Center",
                        tint = if (activeCell.style.alignment == CellAlignment.CENTER) ExcelGreen else MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = {
                        onUpdateSheet { s ->
                            SheetEditorOperations.updateRangeStyle(s, activeRange) {
                                it.copy(alignment = CellAlignment.RIGHT)
                            }
                        }
                    }
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.FormatAlignRight,
                        contentDescription = "Align Right",
                        tint = if (activeCell.style.alignment == CellAlignment.RIGHT) ExcelGreen else MaterialTheme.colorScheme.onSurface
                    )
                }

                FilterChip(
                    selected = isRangeSelectMode,
                    onClick = { isRangeSelectMode = !isRangeSelectMode },
                    leadingIcon = {
                        Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Range") }
                )

                val existingMerge = sheet.findMergedRange(activeAddress.row, activeAddress.col)
                if (existingMerge != null) {
                    AssistChip(
                        onClick = {
                            onUpdateSheet { s ->
                                SheetEditorOperations.unmergeAt(s, activeAddress.row, activeAddress.col)
                            }
                        },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.CallSplit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Unmerge") }
                    )
                } else if (activeRange.rowSpan > 1 || activeRange.colSpan > 1) {
                    AssistChip(
                        onClick = {
                            onUpdateSheet { s -> SheetEditorOperations.mergeRange(s, activeRange) }
                            isRangeSelectMode = false
                        },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.CallMerge, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Merge") }
                    )
                }

                AssistChip(
                    onClick = {
                        onUpdateSheet { s -> SheetEditorOperations.addRow(s, activeAddress.row + 1) }
                    },
                    leadingIcon = { Icon(Icons.Rounded.TableRows, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("+ Row") }
                )

                AssistChip(
                    onClick = {
                        onUpdateSheet { s -> SheetEditorOperations.addColumn(s, activeAddress.col + 1) }
                    },
                    leadingIcon = { Icon(Icons.Rounded.ViewColumn, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("+ Col") }
                )

                AssistChip(
                    onClick = { columnMenuIndex = activeAddress.col },
                    label = { Text("Col ${sheet.headerLabel(activeAddress.col)}") }
                )

                AssistChip(
                    onClick = { showSmartCommandDialog = true },
                    leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("AI Command") }
                )

                AssistChip(
                    onClick = { showDeduplicateDialog = true },
                    leadingIcon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Remove Duplicates") }
                )

                AssistChip(
                    onClick = { showAddPhotoDialog = true },
                    leadingIcon = { Icon(Icons.Rounded.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Add Photo") }
                )

                if (uncertainList.isNotEmpty()) {
                    AssistChip(
                        onClick = {
                            val idx = uncertainCursor % uncertainList.size
                            val target = uncertainList[idx].first
                            selectionStart = target
                            selectionEnd = target
                            uncertainCursor = idx + 1
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = UncertainAmber,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Uncertain (${uncertainList.size})") }
                    )
                }
            }

            // Collapsible Search & Replace Bar
            AnimatedVisibility(visible = showSearchBar) {
                Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("Find") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = replaceQuery,
                                onValueChange = { replaceQuery = it },
                                label = { Text("Replace") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = searchCaseSensitive,
                                onClick = { searchCaseSensitive = !searchCaseSensitive },
                                label = { Text("Match Case") }
                            )
                            OutlinedButton(
                                onClick = {
                                    val matches = SheetEditorOperations.findMatches(sheet, searchQuery, searchCaseSensitive)
                                    if (matches.isEmpty()) {
                                        searchFeedback = "No matches found"
                                    } else {
                                        val curIdx = matches.indexOfFirst {
                                            it.row > activeAddress.row || (it.row == activeAddress.row && it.col > activeAddress.col)
                                        }.let { if (it < 0) 0 else it }
                                        selectionStart = matches[curIdx]
                                        selectionEnd = matches[curIdx]
                                        searchFeedback = "Match ${curIdx + 1} of ${matches.size}"
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Text("Find Next")
                            }
                            Button(
                                onClick = {
                                    var count = 0
                                    onUpdateSheet { s ->
                                        val (updated, c) = SheetEditorOperations.searchAndReplace(
                                            s, searchQuery, replaceQuery, searchCaseSensitive
                                        )
                                        count = c
                                        updated
                                    }
                                    searchFeedback = "Replaced $count cell(s)"
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp)
                            ) {
                                Text("Replace All")
                            }
                        }
                        if (searchFeedback != null) {
                            Text(
                                text = searchFeedback!!,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            // Sticky Header Row + Scrollable Spreadsheet Grid
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // Sticky Column Header Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(hScroll)
                ) {
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(34.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(0.5.dp, MaterialTheme.colorScheme.outline),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("#", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                    for (c in 0 until sheet.cols) {
                        val isColSelected = c in activeRange.startCol..activeRange.endCol
                        Box(
                            modifier = Modifier
                                .width(sheet.widthDp(c).dp)
                                .height(34.dp)
                                .background(
                                    if (isColSelected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .border(0.5.dp, MaterialTheme.colorScheme.outline)
                                .clickable { columnMenuIndex = c }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = sheet.headerLabel(c),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Scrollable Body Rows
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(vScroll)
                        .horizontalScroll(hScroll)
                ) {
                    for (r in 0 until sheet.rows) {
                        Row {
                            val isRowSelected = r in activeRange.startRow..activeRange.endRow
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(44.dp)
                                    .background(
                                        if (isRowSelected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .border(0.5.dp, MaterialTheme.colorScheme.outline)
                                    .clickable { rowMenuIndex = r },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${r + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isRowSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }

                            for (c in 0 until sheet.cols) {
                                val merge = sheet.findMergedRange(r, c)
                                if (merge != null && !merge.isOrigin(r, c)) continue

                                val spanCols = merge?.colSpan ?: 1
                                val cellW = (c until (c + spanCols).coerceAtMost(sheet.cols))
                                    .sumOf { sheet.widthDp(it).toDouble() }
                                    .toFloat()

                                val cell = sheet.cellAt(r, c)
                                val inSelection = activeRange.contains(r, c)
                                val isPrimary = activeAddress.row == r && activeAddress.col == c

                                val bg = when {
                                    isPrimary -> MaterialTheme.colorScheme.primaryContainer
                                    inSelection -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    cell.isUncertain -> if (isDark) UncertainAmberDarkBg else UncertainAmberLightBg
                                    cell.isHeader -> if (isDark) ExcelMintDarkTint else ExcelMintTint
                                    else -> MaterialTheme.colorScheme.surface
                                }

                                val textAlign = when (cell.style.alignment) {
                                    CellAlignment.LEFT -> TextAlign.Start
                                    CellAlignment.CENTER -> TextAlign.Center
                                    CellAlignment.RIGHT -> TextAlign.End
                                }

                                val boxAlign = when (cell.style.alignment) {
                                    CellAlignment.LEFT -> Alignment.CenterStart
                                    CellAlignment.CENTER -> Alignment.Center
                                    CellAlignment.RIGHT -> Alignment.CenterEnd
                                }

                                Box(
                                    modifier = Modifier
                                        .width(cellW.dp)
                                        .height(44.dp)
                                        .background(bg)
                                        .border(
                                            width = if (isPrimary) 2.dp else if (inSelection) 1.5.dp else 0.5.dp,
                                            color = when {
                                                isPrimary -> ExcelGreen
                                                inSelection -> ExcelGreen.copy(alpha = 0.7f)
                                                cell.isUncertain -> UncertainAmber
                                                else -> MaterialTheme.colorScheme.outline
                                            }
                                        )
                                        .combinedClickable(
                                            onClick = {
                                                if (isRangeSelectMode) {
                                                    selectionEnd = CellAddress(r, c)
                                                } else {
                                                    selectionStart = CellAddress(r, c)
                                                    selectionEnd = CellAddress(r, c)
                                                }
                                            },
                                            onLongClick = {
                                                selectionEnd = CellAddress(r, c)
                                                isRangeSelectMode = true
                                            }
                                        )
                                        .padding(horizontal = 6.dp),
                                    contentAlignment = boxAlign
                                ) {
                                    Text(
                                        text = cell.rawText,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (cell.style.bold || cell.isHeader) FontWeight.Bold else FontWeight.Normal,
                                        fontStyle = if (cell.style.italic) FontStyle.Italic else FontStyle.Normal,
                                        textDecoration = if (cell.style.underline) TextDecoration.Underline else TextDecoration.None,
                                        textAlign = textAlign,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Rename Workbook Dialog
    if (showRenameWorkbookDialog) {
        var titleInput by remember { mutableStateOf(workbook.title) }
        AlertDialog(
            onDismissRequest = { showRenameWorkbookDialog = false },
            title = { Text("Rename Workbook") },
            text = {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    singleLine = true,
                    label = { Text("Workbook Title") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (titleInput.isNotBlank()) onUpdateTitle(titleInput.trim())
                        showRenameWorkbookDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameWorkbookDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Column Header / Width / Insert / Delete Dialog
    columnMenuIndex?.let { colIdx ->
        if (colIdx in 0 until sheet.cols) {
            var headerLabel by remember(colIdx) { mutableStateOf(sheet.headerLabel(colIdx)) }
            var widthVal by remember(colIdx) { mutableFloatStateOf(sheet.widthDp(colIdx)) }
            AlertDialog(
                onDismissRequest = { columnMenuIndex = null },
                title = { Text("Column ${SheetData.defaultColumnName(colIdx)} Options") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = headerLabel,
                            onValueChange = { headerLabel = it },
                            label = { Text("Column Header Name") },
                            singleLine = true
                        )
                        Column {
                            Text(
                                text = "Column Width: ${widthVal.roundToInt()} dp",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = widthVal,
                                onValueChange = { widthVal = it },
                                valueRange = 64f..320f
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onUpdateSheet { s -> SheetEditorOperations.addColumn(s, colIdx + 1) }
                                    columnMenuIndex = null
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("+ Col Right") }

                            if (sheet.cols > 1) {
                                OutlinedButton(
                                    onClick = {
                                        onUpdateSheet { s -> SheetEditorOperations.deleteColumn(s, colIdx) }
                                        columnMenuIndex = null
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Delete Col", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onUpdateSheet { s ->
                                var next = SheetEditorOperations.setColumnWidth(s, colIdx, widthVal)
                                next = SheetEditorOperations.renameColumnHeader(next, colIdx, headerLabel)
                                next
                            }
                            columnMenuIndex = null
                        }
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Apply")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { columnMenuIndex = null }) { Text("Cancel") }
                }
            )
        }
    }

    // Row Actions Dialog
    rowMenuIndex?.let { rIdx ->
        if (rIdx in 0 until sheet.rows) {
            AlertDialog(
                onDismissRequest = { rowMenuIndex = null },
                title = { Text("Row ${rIdx + 1} Options") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                onUpdateSheet { s -> SheetEditorOperations.addRow(s, rIdx) }
                                rowMenuIndex = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Insert Row Above") }

                        OutlinedButton(
                            onClick = {
                                onUpdateSheet { s -> SheetEditorOperations.addRow(s, rIdx + 1) }
                                rowMenuIndex = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Insert Row Below") }

                        if (sheet.rows > 1) {
                            OutlinedButton(
                                onClick = {
                                    onUpdateSheet { s -> SheetEditorOperations.deleteRow(s, rIdx) }
                                    rowMenuIndex = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Delete Row ${rIdx + 1}", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { rowMenuIndex = null }) { Text("Close") }
                }
            )
        }
    }

    // Add Sheet Dialog
    if (showAddSheetDialog) {
        var newName by remember { mutableStateOf("Sheet ${workbook.sheets.size + 1}") }
        AlertDialog(
            onDismissRequest = { showAddSheetDialog = false },
            title = { Text("Add New Sheet") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Sheet Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditWorkbook { wb -> SheetEditorOperations.addSheet(wb, newName) }
                        onSelectSheet(workbook.sheets.size)
                        showAddSheetDialog = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showAddSheetDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Rename Sheet Dialog
    renameSheetId?.let { targetId ->
        val targetSheet = workbook.sheets.firstOrNull { it.id == targetId }
        if (targetSheet != null) {
            var sName by remember(targetId) { mutableStateOf(targetSheet.name) }
            AlertDialog(
                onDismissRequest = { renameSheetId = null },
                title = { Text("Rename Sheet") },
                text = {
                    OutlinedTextField(
                        value = sName,
                        onValueChange = { sName = it },
                        singleLine = true,
                        label = { Text("Sheet Name") }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onEditWorkbook { wb -> SheetEditorOperations.renameSheet(wb, targetId, sName) }
                            renameSheetId = null
                        }
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { renameSheetId = null }) { Text("Cancel") }
                }
            )
        }
    }

    if (showDeduplicateDialog) {
        RemoveDuplicatesDialog(
            sheet = sheet,
            onDismiss = { showDeduplicateDialog = false },
            onConfirm = { ignoreCase, normalizeWhitespace, keyCol, removeBlank ->
                var removed = 0
                onUpdateSheet { s ->
                    val (updated, count) = SheetEditorOperations.removeDuplicateRows(
                        sheet = s,
                        ignoreCase = ignoreCase,
                        normalizeWhitespace = normalizeWhitespace,
                        keyColumn = keyCol,
                        removeBlankRows = removeBlank
                    )
                    removed = count
                    updated
                }
                showDeduplicateDialog = false
                Toast.makeText(context, "Removed $removed repeated row(s)", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showAddPhotoDialog) {
        AddPhotoToWorkbookDialog(
            activeSheetName = sheet.name,
            onDismiss = { showAddPhotoDialog = false },
            onCaptureCamera = { mode ->
                showAddPhotoDialog = false
                onAddPhotoCamera(mode)
            },
            onImportGallery = { mode ->
                showAddPhotoDialog = false
                onAddPhotoGallery(mode)
            }
        )
    }

    if (showSmartCommandDialog) {
        SmartCommandDialog(
            sheet = sheet,
            selection = activeRange,
            onDismiss = { showSmartCommandDialog = false },
            onRunCommand = { cmd ->
                val res = SmartSheetCommandEngine.execute(sheet, cmd, activeRange)
                if (res.applied) {
                    onUpdateSheet { res.sheet }
                }
                showSmartCommandDialog = false
                Toast.makeText(context, res.summary, Toast.LENGTH_LONG).show()
            }
        )
    }
}
