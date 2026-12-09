package com.sheetsnap.app.ui.screens

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sheetsnap.app.model.CellAddress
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
import java.io.File
import kotlin.math.min

private enum class ReviewLayoutMode(val label: String) {
    SPLIT("Split"),
    IMAGE("Image"),
    TABLE("Table")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    workbook: WorkbookData?,
    activeSheetIndex: Int,
    onSelectSheet: (Int) -> Unit,
    onUpdateCell: (row: Int, col: Int, text: String) -> Unit,
    onUpdateSheet: ((SheetData) -> SheetData) -> Unit,
    onAddPhotoCamera: (AppendPhotoMode) -> Unit,
    onAddPhotoGallery: (AppendPhotoMode) -> Unit,
    onOpenEditor: () -> Unit,
    onOpenExport: () -> Unit,
    onBack: () -> Unit
) {
    if (workbook == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Review Scan") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { p ->
            Box(Modifier.fillMaxSize().padding(p), contentAlignment = Alignment.Center) {
                Text("No active scan loaded.")
            }
        }
        return
    }

    val context = LocalContext.current
    val sheet = workbook.sheets.getOrElse(activeSheetIndex) { workbook.sheets.first() }
    val uncertainList = remember(sheet) { sheet.uncertainCells() }
    var selectedCell by remember(activeSheetIndex) {
        mutableStateOf(uncertainList.firstOrNull()?.first ?: CellAddress(0, 0))
    }
    val activeCellData = sheet.cellAt(selectedCell.row, selectedCell.col)
    var editBuffer by remember(selectedCell, activeCellData.rawText) {
        mutableStateOf(activeCellData.rawText)
    }
    var phoneMode by remember { mutableStateOf(ReviewLayoutMode.SPLIT) }
    var uncertainCursor by remember { mutableIntStateOf(0) }
    var showDeduplicateDialog by remember { mutableStateOf(false) }
    var showAddPhotoDialog by remember { mutableStateOf(false) }
    var showSmartCommandDialog by remember { mutableStateOf(false) }

    val imagePath = workbook.processedImagePath ?: workbook.sourceImagePath
    val previewBitmap = remember(imagePath) {
        imagePath?.takeIf { File(it).exists() }?.let { BitmapFactory.decodeFile(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Review & Verify", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${(workbook.averageConfidence * 100).toInt()}% avg confidence • ${workbook.uncertainCount} uncertain",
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
                    IconButton(onClick = { showSmartCommandDialog = true }) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = "AI Sheet Commands",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = { showAddPhotoDialog = true }) {
                        Icon(Icons.Rounded.AddAPhoto, contentDescription = "Add More Photo")
                    }
                    IconButton(onClick = { showDeduplicateDialog = true }) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = "Remove Repeated Data")
                    }
                    if (uncertainList.isNotEmpty()) {
                        AssistChip(
                            onClick = {
                                val nextIdx = uncertainCursor % uncertainList.size
                                selectedCell = uncertainList[nextIdx].first
                                uncertainCursor = nextIdx + 1
                            },
                            label = { Text("${uncertainList.size}") },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.WarningAmber,
                                    contentDescription = "Next uncertain cell",
                                    tint = UncertainAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Quick inline correction bar for tapped cell
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val cellRef = "${SheetData.defaultColumnName(selectedCell.col)}${selectedCell.row + 1}"
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (activeCellData.isUncertain) UncertainAmber.copy(alpha = 0.2f)
                            else MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(cellRef, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                Text(
                                    "${(activeCellData.confidence * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }

                        OutlinedTextField(
                            value = editBuffer,
                            onValueChange = { editBuffer = it },
                            label = { Text("Correct ${activeCellData.dataType.name.lowercase()} value") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )

                        IconButton(
                            onClick = {
                                onUpdateCell(selectedCell.row, selectedCell.col, editBuffer)
                            }
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = "Apply Edit", tint = ExcelGreen)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenExport,
                            modifier = Modifier.weight(0.42f)
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export")
                        }
                        Button(
                            onClick = onOpenEditor,
                            modifier = Modifier.weight(0.58f)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Spreadsheet Editor")
                            Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = null)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (workbook.sheets.size > 1) {
                ScrollableTabRow(selectedTabIndex = activeSheetIndex) {
                    workbook.sheets.forEachIndexed { idx, s ->
                        Tab(
                            selected = idx == activeSheetIndex,
                            onClick = { onSelectSheet(idx) },
                            text = { Text("${s.name} (${s.rows}×${s.cols})") }
                        )
                    }
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 700.dp

                if (isWide) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(0.46f)
                                .fillMaxHeight()
                                .background(Color(0xFF141816))
                        ) {
                            AnnotatedImagePane(
                                bitmap = previewBitmap,
                                sheet = sheet,
                                selectedCell = selectedCell
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(0.54f)
                                .fillMaxHeight()
                        ) {
                            ReviewTablePane(
                                sheet = sheet,
                                selectedCell = selectedCell,
                                onSelectCell = { selectedCell = it }
                            )
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReviewLayoutMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = phoneMode == mode,
                                    onClick = { phoneMode = mode },
                                    label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }

                        if (phoneMode != ReviewLayoutMode.TABLE) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(if (phoneMode == ReviewLayoutMode.SPLIT) 0.42f else 1f)
                                    .background(Color(0xFF141816))
                            ) {
                                AnnotatedImagePane(
                                    bitmap = previewBitmap,
                                    sheet = sheet,
                                    selectedCell = selectedCell
                                )
                            }
                        }

                        if (phoneMode != ReviewLayoutMode.IMAGE) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(if (phoneMode == ReviewLayoutMode.SPLIT) 0.58f else 1f)
                            ) {
                                ReviewTablePane(
                                    sheet = sheet,
                                    selectedCell = selectedCell,
                                    onSelectCell = { selectedCell = it }
                                )
                            }
                        }
                    }
                }
            }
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
        val selRange = MergedRange(selectedCell.row, selectedCell.col, selectedCell.row, selectedCell.col)
        SmartCommandDialog(
            sheet = sheet,
            selection = selRange,
            onDismiss = { showSmartCommandDialog = false },
            onRunCommand = { cmd ->
                val res = SmartSheetCommandEngine.execute(sheet, cmd, selRange)
                if (res.applied) {
                    onUpdateSheet { res.sheet }
                }
                showSmartCommandDialog = false
                Toast.makeText(context, res.summary, Toast.LENGTH_LONG).show()
            }
        )
    }
}

@Composable
private fun AnnotatedImagePane(
    bitmap: android.graphics.Bitmap?,
    sheet: SheetData,
    selectedCell: CellAddress
) {
    if (bitmap == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Original image unavailable", color = Color.White.copy(alpha = 0.7f))
        }
        return
    }

    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
    val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it },
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "Processed source scan",
            modifier = Modifier.fillMaxSize()
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            if (boxSize.width <= 0 || boxSize.height <= 0) return@Canvas
            val scale = min(boxSize.width / bmpW, boxSize.height / bmpH)
            val dispW = bmpW * scale
            val dispH = bmpH * scale
            val offX = (boxSize.width - dispW) / 2f
            val offY = (boxSize.height - dispH) / 2f

            // Draw table boundary
            sheet.tableBoundsNormalized?.let { tb ->
                drawRect(
                    color = ExcelGreen.copy(alpha = 0.75f),
                    topLeft = Offset(offX + tb.left * dispW, offY + tb.top * dispH),
                    size = Size((tb.right - tb.left) * dispW, (tb.bottom - tb.top) * dispH),
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            // Draw uncertain cells in amber and active cell in bright green
            sheet.cells.forEach { (key, cell) ->
                val nr = cell.normalizedRect ?: return@forEach
                val addr = SheetData.parseCellKey(key) ?: return@forEach
                val isSelected = addr == selectedCell
                if (!cell.isUncertain && !isSelected) return@forEach

                val topLeft = Offset(offX + nr.left * dispW, offY + nr.top * dispH)
                val rectSize = Size(
                    ((nr.right - nr.left) * dispW).coerceAtLeast(4f),
                    ((nr.bottom - nr.top) * dispH).coerceAtLeast(4f)
                )
                drawRect(
                    color = if (isSelected) ExcelGreen.copy(alpha = 0.28f) else UncertainAmber.copy(alpha = 0.22f),
                    topLeft = topLeft,
                    size = rectSize
                )
                drawRect(
                    color = if (isSelected) ExcelGreen else UncertainAmber,
                    topLeft = topLeft,
                    size = rectSize,
                    style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.5.dp.toPx())
                )
            }
        }
    }
}

@Composable
private fun ReviewTablePane(
    sheet: SheetData,
    selectedCell: CellAddress,
    onSelectCell: (CellAddress) -> Unit
) {
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    val isDark = MaterialTheme.colorScheme.background.red < 0.3f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(vScroll)
            .horizontalScroll(hScroll)
            .padding(8.dp)
    ) {
        // Column letters row
        Row {
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .height(30.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(0.5.dp, MaterialTheme.colorScheme.outline),
                contentAlignment = Alignment.Center
            ) {
                Text("#", style = MaterialTheme.typography.labelSmall)
            }
            for (c in 0 until sheet.cols) {
                Box(
                    modifier = Modifier
                        .width(sheet.widthDp(c).dp)
                        .height(30.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(0.5.dp, MaterialTheme.colorScheme.outline),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = sheet.headerLabel(c),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        for (r in 0 until sheet.rows) {
            Row {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(40.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(0.5.dp, MaterialTheme.colorScheme.outline),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${r + 1}", style = MaterialTheme.typography.labelSmall)
                }

                for (c in 0 until sheet.cols) {
                    val merge = sheet.findMergedRange(r, c)
                    if (merge != null && !merge.isOrigin(r, c)) continue

                    val spanCols = merge?.colSpan ?: 1
                    val cellW = (c until (c + spanCols).coerceAtMost(sheet.cols))
                        .sumOf { sheet.widthDp(it).toDouble() }
                        .toFloat()

                    val cell = sheet.cellAt(r, c)
                    val isSelected = selectedCell.row == r && selectedCell.col == c

                    val bg = when {
                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                        cell.isUncertain -> if (isDark) UncertainAmberDarkBg else UncertainAmberLightBg
                        cell.isHeader -> if (isDark) ExcelMintDarkTint else ExcelMintTint
                        else -> MaterialTheme.colorScheme.surface
                    }

                    Box(
                        modifier = Modifier
                            .width(cellW.dp)
                            .height(40.dp)
                            .background(bg)
                            .border(
                                width = if (isSelected) 2.dp else 0.5.dp,
                                color = if (isSelected) ExcelGreen
                                else if (cell.isUncertain) UncertainAmber
                                else MaterialTheme.colorScheme.outline
                            )
                            .clickable { onSelectCell(CellAddress(r, c)) }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = cell.rawText,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (cell.style.bold || cell.isHeader) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
