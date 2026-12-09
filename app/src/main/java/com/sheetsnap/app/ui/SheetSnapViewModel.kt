package com.sheetsnap.app.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sheetsnap.app.data.AppSettings
import com.sheetsnap.app.data.ScanHistoryEntity
import com.sheetsnap.app.data.ScanRepository
import com.sheetsnap.app.data.SettingsRepository
import com.sheetsnap.app.export.ExportResult
import com.sheetsnap.app.export.StorageExporter
import com.sheetsnap.app.model.EnhancementMode
import com.sheetsnap.app.model.ExportFormat
import com.sheetsnap.app.model.ScanLanguage
import com.sheetsnap.app.model.SheetData
import com.sheetsnap.app.model.SheetEditorOperations
import com.sheetsnap.app.model.ThemeMode
import com.sheetsnap.app.model.WorkbookData
import com.sheetsnap.app.ocr.OcrEngine
import com.sheetsnap.app.ocr.TableBuilder
import com.sheetsnap.app.vision.ImagePreprocessor
import com.sheetsnap.app.vision.TableStructureDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class CropSessionState(
    val sourceFile: File,
    val bitmap: Bitmap,
    val corners: List<PointF>,
    val detectedTableCount: Int,
    val blurScore: Float,
    val skewAngleDegrees: Float,
    val enhancementMode: EnhancementMode
)

data class CropQueueItem(
    val id: String = UUID.randomUUID().toString(),
    val sourceFile: File,
    val corners: List<PointF>,
    val detectedTableCount: Int,
    val blurScore: Float,
    val skewAngleDegrees: Float,
    val enhancementMode: EnhancementMode
)

data class CropBatchUiState(
    val items: List<CropQueueItem> = emptyList(),
    val currentIndex: Int = 0,
    val activeBitmap: Bitmap? = null,
    val isCapturingMore: Boolean = false,
    val combineMode: AppendPhotoMode = AppendPhotoMode.APPEND_TO_ACTIVE_SHEET
) {
    val currentItem: CropQueueItem? get() = items.getOrNull(currentIndex)
    val isShowingCrop: Boolean get() = !isCapturingMore && currentItem != null && activeBitmap != null
}

data class ProcessingUiState(
    val isRunning: Boolean = false,
    val progress: Float = 0f,
    val stepIndex: Int = 0,
    val statusText: String = "Preparing image...",
    val errorMessage: String? = null
)

data class ExportUiState(
    val isExporting: Boolean = false,
    val lastResult: ExportResult? = null,
    val errorMessage: String? = null
)

enum class AppendPhotoMode {
    APPEND_TO_ACTIVE_SHEET,
    ADD_AS_NEW_SHEET
}

data class AppendTargetState(
    val workbookId: String,
    val sheetIndex: Int,
    val mode: AppendPhotoMode
)

class SheetSnapViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = SettingsRepository(application)
    private val scanRepo = ScanRepository(application)
    private val ocrEngine = OcrEngine(application)
    private val storageExporter = StorageExporter(application)

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val history: StateFlow<List<ScanHistoryEntity>> = scanRepo.observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _cropBatch = MutableStateFlow(CropBatchUiState())
    val cropBatch: StateFlow<CropBatchUiState> = _cropBatch.asStateFlow()

    private val _processingState = MutableStateFlow(ProcessingUiState())
    val processingState: StateFlow<ProcessingUiState> = _processingState.asStateFlow()

    private val _activeWorkbook = MutableStateFlow<WorkbookData?>(null)
    val activeWorkbook: StateFlow<WorkbookData?> = _activeWorkbook.asStateFlow()

    private val _activeSheetIndex = MutableStateFlow(0)
    val activeSheetIndex: StateFlow<Int> = _activeSheetIndex.asStateFlow()

    private val _exportState = MutableStateFlow(ExportUiState())
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _appendTarget = MutableStateFlow<AppendTargetState?>(null)
    val appendTarget: StateFlow<AppendTargetState?> = _appendTarget.asStateFlow()

    private val undoStack = ArrayDeque<WorkbookData>()
    private val redoStack = ArrayDeque<WorkbookData>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private var processingJob: Job? = null
    private var autoSaveJob: Job? = null

    fun startCropFromUris(
        uris: List<Uri>,
        appendToBatch: Boolean = false,
        onReady: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val scansDir = File(getApplication<Application>().filesDir, "scans").apply { mkdirs() }
                val newItems = mutableListOf<CropQueueItem>()
                var firstBmp: Bitmap? = null
                uris.forEachIndexed { idx, uri ->
                    val bmp = ImagePreprocessor.loadBitmapWithExif(getApplication(), uri) ?: return@forEachIndexed
                    val savedFile = ImagePreprocessor.saveBitmap(
                        bmp,
                        File(scansDir, "raw_${System.currentTimeMillis()}_$idx.jpg")
                    )
                    val detection = ImagePreprocessor.detectDocumentAndTables(bmp)
                    if (firstBmp == null) firstBmp = bmp else bmp.recycle()
                    newItems.add(
                        CropQueueItem(
                            sourceFile = savedFile,
                            corners = detection.corners,
                            detectedTableCount = detection.detectedTableCount,
                            blurScore = detection.estimatedBlurScore,
                            skewAngleDegrees = detection.skewAngleDegrees,
                            enhancementMode = settings.value.defaultEnhancementMode
                        )
                    )
                }
                if (newItems.isEmpty() || firstBmp == null) null else newItems to firstBmp!!
            }

            if (loaded != null) {
                val (newItems, firstNewBmp) = loaded
                val existing = if (appendToBatch) _cropBatch.value.items else emptyList()
                val combined = existing + newItems
                val targetIndex = existing.size.coerceIn(0, combined.lastIndex)
                _cropBatch.value = _cropBatch.value.copy(
                    items = combined,
                    currentIndex = targetIndex,
                    activeBitmap = firstNewBmp,
                    isCapturingMore = false
                )
                onReady()
            } else {
                onError("Unable to decode selected image(s).")
            }
        }
    }

    fun startCropFromFile(file: File, appendToBatch: Boolean = true, onReady: () -> Unit, onError: (String) -> Unit) {
        startCropFromUris(listOf(file.toUri()), appendToBatch = appendToBatch, onReady = onReady, onError = onError)
    }

    fun clearCropSession() {
        _cropBatch.value = CropBatchUiState()
    }

    fun prepareAddMoreFromCamera() {
        _cropBatch.value = _cropBatch.value.copy(isCapturingMore = true)
    }

    fun finishAddingFromCamera() {
        val batch = _cropBatch.value
        if (batch.items.isNotEmpty()) {
            selectCropItem(batch.currentIndex.coerceIn(0, batch.items.lastIndex))
        }
    }

    fun selectCropItem(index: Int) {
        val batch = _cropBatch.value
        val target = batch.items.getOrNull(index) ?: return
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                ImagePreprocessor.loadBitmapWithExif(getApplication(), target.sourceFile.toUri())
            }
            if (bmp != null) {
                _cropBatch.value = _cropBatch.value.copy(
                    currentIndex = index,
                    activeBitmap = bmp,
                    isCapturingMore = false
                )
            }
        }
    }

    fun removeCropItem(index: Int) {
        val batch = _cropBatch.value
        if (index !in batch.items.indices) return
        val nextItems = batch.items.toMutableList().apply { removeAt(index) }
        if (nextItems.isEmpty()) {
            _cropBatch.value = CropBatchUiState()
            return
        }
        val nextIdx = index.coerceAtMost(nextItems.lastIndex)
        _cropBatch.value = batch.copy(items = nextItems, currentIndex = nextIdx)
        selectCropItem(nextIdx)
    }

    fun setBatchCombineMode(mode: AppendPhotoMode) {
        _cropBatch.value = _cropBatch.value.copy(combineMode = mode)
    }

    fun prepareAppendPhoto(mode: AppendPhotoMode) {
        val wb = _activeWorkbook.value ?: return
        _appendTarget.value = AppendTargetState(
            workbookId = wb.id,
            sheetIndex = _activeSheetIndex.value.coerceIn(0, (wb.sheets.size - 1).coerceAtLeast(0)),
            mode = mode
        )
        _cropBatch.value = CropBatchUiState()
    }

    fun clearAppendTarget() {
        _appendTarget.value = null
    }

    fun updateCropCorners(corners: List<PointF>) {
        updateCurrentCropItem { it.copy(corners = corners) }
    }

    fun setCropFullFrame() {
        updateCurrentCropItem {
            it.copy(
                corners = listOf(
                    PointF(0f, 0f),
                    PointF(1f, 0f),
                    PointF(1f, 1f),
                    PointF(0f, 1f)
                )
            )
        }
    }

    fun straightenCropRect() {
        val item = _cropBatch.value.currentItem ?: return
        if (item.corners.size != 4) return
        val minX = item.corners.minOf { it.x }.coerceIn(0f, 1f)
        val maxX = item.corners.maxOf { it.x }.coerceIn(0f, 1f)
        val minY = item.corners.minOf { it.y }.coerceIn(0f, 1f)
        val maxY = item.corners.maxOf { it.y }.coerceIn(0f, 1f)
        updateCropCorners(
            listOf(
                PointF(minX, minY),
                PointF(maxX, minY),
                PointF(maxX, maxY),
                PointF(minX, maxY)
            )
        )
    }

    fun setCropEnhancementMode(mode: EnhancementMode) {
        updateCurrentCropItem { it.copy(enhancementMode = mode) }
    }

    private fun updateCurrentCropItem(transform: (CropQueueItem) -> CropQueueItem) {
        val batch = _cropBatch.value
        val idx = batch.currentIndex
        val cur = batch.items.getOrNull(idx) ?: return
        val nextList = batch.items.toMutableList()
        nextList[idx] = transform(cur)
        _cropBatch.value = batch.copy(items = nextList)
    }

    fun rotateCropBitmap(clockwise: Boolean) {
        val batch = _cropBatch.value
        val cur = batch.currentItem ?: return
        val bmp = batch.activeBitmap ?: return
        viewModelScope.launch {
            val (rotated, updatedItem) = withContext(Dispatchers.Default) {
                val rot = ImagePreprocessor.rotateBitmap90(bmp, clockwise)
                ImagePreprocessor.saveBitmap(rot, cur.sourceFile)
                val detection = ImagePreprocessor.detectDocumentAndTables(rot)
                rot to cur.copy(
                    corners = detection.corners,
                    detectedTableCount = detection.detectedTableCount,
                    blurScore = detection.estimatedBlurScore,
                    skewAngleDegrees = detection.skewAngleDegrees
                )
            }
            val latest = _cropBatch.value
            val nextList = latest.items.toMutableList()
            if (latest.currentIndex in nextList.indices) {
                nextList[latest.currentIndex] = updatedItem
                _cropBatch.value = latest.copy(items = nextList, activeBitmap = rotated)
            }
        }
    }

    fun resetAutoCorners() {
        val batch = _cropBatch.value
        val cur = batch.currentItem ?: return
        val bmp = batch.activeBitmap ?: return
        viewModelScope.launch {
            val detection = withContext(Dispatchers.Default) {
                ImagePreprocessor.detectDocumentAndTables(bmp)
            }
            updateCurrentCropItem {
                it.copy(
                    corners = detection.corners,
                    detectedTableCount = detection.detectedTableCount,
                    blurScore = detection.estimatedBlurScore,
                    skewAngleDegrees = detection.skewAngleDegrees
                )
            }
        }
    }

    fun runProcessingPipeline(onSuccess: () -> Unit) {
        val batch = _cropBatch.value
        if (batch.items.isEmpty()) return
        val currentSettings = settings.value
        processingJob?.cancel()
        processingJob = viewModelScope.launch {
            val total = batch.items.size
            _processingState.value = ProcessingUiState(
                isRunning = true,
                progress = 0.05f,
                stepIndex = 0,
                statusText = if (total > 1) "Preparing $total photos..." else "Correcting perspective and enhancing clarity..."
            )
            try {
                val extractedSheets = mutableListOf<SheetData>()
                var firstProcessedPath: String? = null
                var avgBlur = 0f

                for ((index, item) in batch.items.withIndex()) {
                    val baseProgress = index.toFloat() / total
                    val stepSpan = 1f / total
                    val prefix = if (total > 1) "Photo ${index + 1}/$total: " else ""

                    val pageSheets = withContext(Dispatchers.Default) {
                        _processingState.value = ProcessingUiState(
                            isRunning = true,
                            progress = (baseProgress + stepSpan * 0.15f).coerceIn(0.05f, 0.98f),
                            stepIndex = 0,
                            statusText = "${prefix}Cropping, perspective correction & enhancement..."
                        )
                        val rawBmp = ImagePreprocessor.loadBitmapWithExif(
                            getApplication(),
                            item.sourceFile.toUri()
                        ) ?: throw IllegalStateException("Failed to load photo ${index + 1}")

                        val warped = ImagePreprocessor.applyPerspectiveWarp(rawBmp, item.corners)
                        val enhanced = if (currentSettings.autoEnhance) {
                            ImagePreprocessor.enhanceForOcr(
                                bitmap = warped,
                                mode = item.enhancementMode,
                                blurScore = item.blurScore
                            )
                        } else {
                            warped
                        }

                        val scansDir = File(getApplication<Application>().filesDir, "scans").apply { mkdirs() }
                        val processedFile = ImagePreprocessor.saveBitmap(
                            enhanced,
                            File(scansDir, "proc_${System.currentTimeMillis()}_$index.jpg")
                        )
                        if (firstProcessedPath == null) {
                            firstProcessedPath = processedFile.absolutePath
                        }
                        avgBlur += item.blurScore

                        _processingState.value = ProcessingUiState(
                            isRunning = true,
                            progress = (baseProgress + stepSpan * 0.42f).coerceIn(0.05f, 0.98f),
                            stepIndex = 1,
                            statusText = "${prefix}Detecting table borders, rows & columns..."
                        )
                        val regions = TableStructureDetector.detectTableRegions(enhanced)

                        _processingState.value = ProcessingUiState(
                            isRunning = true,
                            progress = (baseProgress + stepSpan * 0.70f).coerceIn(0.05f, 0.98f),
                            stepIndex = 2,
                            statusText = "${prefix}Running offline OCR (${currentSettings.ocrLanguage.displayName})..."
                        )
                        val tokens = ocrEngine.recognizeTokens(enhanced, currentSettings.ocrLanguage)

                        _processingState.value = ProcessingUiState(
                            isRunning = true,
                            progress = (baseProgress + stepSpan * 0.92f).coerceIn(0.05f, 0.98f),
                            stepIndex = 3,
                            statusText = "${prefix}Structuring table & confidence checks..."
                        )
                        TableBuilder.buildSheets(
                            regions = regions,
                            tokens = tokens,
                            imageWidth = enhanced.width,
                            imageHeight = enhanced.height,
                            confidenceThreshold = currentSettings.confidenceThreshold,
                            blurScore = item.blurScore
                        )
                    }

                    if (total > 1) {
                        pageSheets.forEachIndexed { sIdx, s ->
                            val suffix = if (pageSheets.size > 1) " (${sIdx + 1})" else ""
                            extractedSheets.add(s.copy(name = "Page ${index + 1}$suffix"))
                        }
                    } else {
                        extractedSheets.addAll(pageSheets)
                    }
                }

                val targetAppend = _appendTarget.value
                val currentWb = _activeWorkbook.value
                if (targetAppend != null && currentWb != null && currentWb.id == targetAppend.workbookId) {
                    val mergedWb = mergeWorkbookWithAddition(currentWb, extractedSheets, targetAppend)
                    _appendTarget.value = null
                    editWorkbook { mergedWb }
                    if (targetAppend.mode == AppendPhotoMode.ADD_AS_NEW_SHEET) {
                        _activeSheetIndex.value = (mergedWb.sheets.size - 1).coerceAtLeast(0)
                    } else {
                        _activeSheetIndex.value = targetAppend.sheetIndex.coerceIn(0, (mergedWb.sheets.size - 1).coerceAtLeast(0))
                    }
                    scanRepo.saveWorkbook(mergedWb)
                } else {
                    _appendTarget.value = null
                    val finalSheets = if (total > 1 && batch.combineMode == AppendPhotoMode.APPEND_TO_ACTIVE_SHEET && extractedSheets.size > 1) {
                        var combined = extractedSheets.first().copy(name = "Sheet 1")
                        for (i in 1 until extractedSheets.size) {
                            combined = SheetEditorOperations.appendSheetRows(combined, extractedSheets[i])
                        }
                        listOf(combined)
                    } else {
                        extractedSheets
                    }
                    val now = System.currentTimeMillis()
                    val stamp = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date(now))
                    val newWorkbook = WorkbookData(
                        id = UUID.randomUUID().toString(),
                        title = if (total > 1) "Multi-Scan $stamp ($total)" else "Scan $stamp",
                        sheets = finalSheets,
                        createdAt = now,
                        updatedAt = now,
                        sourceImagePath = batch.items.first().sourceFile.absolutePath,
                        processedImagePath = firstProcessedPath,
                        ocrLanguage = currentSettings.ocrLanguage,
                        blurScore = (avgBlur / total).coerceAtLeast(1f)
                    )
                    scanRepo.saveWorkbook(newWorkbook)
                    setLoadedWorkbook(newWorkbook)
                }

                _cropBatch.value = CropBatchUiState()
                _processingState.value = ProcessingUiState(
                    isRunning = false,
                    progress = 1f,
                    stepIndex = 4,
                    statusText = "Complete!"
                )
                onSuccess()
            } catch (e: Exception) {
                _processingState.value = ProcessingUiState(
                    isRunning = false,
                    progress = 0f,
                    stepIndex = 0,
                    statusText = "Processing failed",
                    errorMessage = e.message ?: "Unexpected error during OCR"
                )
            }
        }
    }

    fun cancelProcessing() {
        processingJob?.cancel()
        _processingState.value = ProcessingUiState()
    }

    fun openWorkbook(id: String, onLoaded: () -> Unit) {
        viewModelScope.launch {
            val loaded = scanRepo.loadWorkbook(id) ?: return@launch
            setLoadedWorkbook(loaded)
            onLoaded()
        }
    }

    fun createBlankWorkbook(onCreated: () -> Unit) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val stamp = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date(now))
            val blank = WorkbookData(
                id = UUID.randomUUID().toString(),
                title = "Workbook $stamp",
                sheets = listOf(TableBuilder.createEmptySheet("Sheet 1", rows = 12, cols = 6)),
                createdAt = now,
                updatedAt = now,
                ocrLanguage = settings.value.ocrLanguage
            )
            scanRepo.saveWorkbook(blank)
            setLoadedWorkbook(blank)
            onCreated()
        }
    }

    private fun mergeWorkbookWithAddition(
        base: WorkbookData,
        addedSheets: List<SheetData>,
        target: AppendTargetState
    ): WorkbookData {
        if (addedSheets.isEmpty()) return base
        val now = System.currentTimeMillis()
        return when (target.mode) {
            AppendPhotoMode.APPEND_TO_ACTIVE_SHEET -> {
                val idx = target.sheetIndex.coerceIn(0, (base.sheets.size - 1).coerceAtLeast(0))
                val updatedSheets = base.sheets.toMutableList()
                var targetSheet = updatedSheets[idx]
                for (extra in addedSheets) {
                    targetSheet = SheetEditorOperations.appendSheetRows(targetSheet, extra)
                }
                updatedSheets[idx] = targetSheet
                base.copy(sheets = updatedSheets, updatedAt = now)
            }

            AppendPhotoMode.ADD_AS_NEW_SHEET -> {
                var nextNum = base.sheets.size + 1
                val renamedAdded = addedSheets.map { s ->
                    val name = "Page $nextNum"
                    nextNum++
                    s.copy(name = name)
                }
                base.copy(sheets = base.sheets + renamedAdded, updatedAt = now)
            }
        }
    }

    private fun setLoadedWorkbook(workbook: WorkbookData) {
        undoStack.clear()
        redoStack.clear()
        _canUndo.value = false
        _canRedo.value = false
        _activeWorkbook.value = workbook
        _activeSheetIndex.value = 0
        _exportState.value = ExportUiState()
    }

    fun selectSheet(index: Int) {
        val wb = _activeWorkbook.value ?: return
        if (index in wb.sheets.indices) {
            _activeSheetIndex.value = index
        }
    }

    fun updateWorkbookTitle(newTitle: String) {
        editWorkbook { it.copy(title = newTitle) }
    }

    fun updateActiveSheet(transform: (SheetData) -> SheetData) {
        val idx = _activeSheetIndex.value
        editWorkbook { wb ->
            if (idx !in wb.sheets.indices) return@editWorkbook wb
            val updatedSheets = wb.sheets.toMutableList()
            updatedSheets[idx] = transform(updatedSheets[idx])
            wb.copy(sheets = updatedSheets)
        }
    }

    fun editWorkbook(transform: (WorkbookData) -> WorkbookData) {
        val current = _activeWorkbook.value ?: return
        val next = transform(current).copy(updatedAt = System.currentTimeMillis())
        if (next == current) return

        undoStack.addLast(current)
        if (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = false
        _activeWorkbook.value = next

        if (_activeSheetIndex.value >= next.sheets.size) {
            _activeSheetIndex.value = (next.sheets.size - 1).coerceAtLeast(0)
        }

        scheduleAutoSave(next)
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        _activeWorkbook.value?.let { redoStack.addLast(it) }
        _activeWorkbook.value = prev
        if (_activeSheetIndex.value >= prev.sheets.size) {
            _activeSheetIndex.value = (prev.sheets.size - 1).coerceAtLeast(0)
        }
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
        scheduleAutoSave(prev)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        _activeWorkbook.value?.let { undoStack.addLast(it) }
        _activeWorkbook.value = next
        if (_activeSheetIndex.value >= next.sheets.size) {
            _activeSheetIndex.value = (next.sheets.size - 1).coerceAtLeast(0)
        }
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
        scheduleAutoSave(next)
    }

    private fun scheduleAutoSave(workbook: WorkbookData) {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(350)
            scanRepo.saveWorkbook(workbook)
        }
    }

    fun exportActiveWorkbook(
        fileNameBase: String,
        format: ExportFormat,
        includeFormatting: Boolean,
        highlightUncertain: Boolean
    ) {
        val wb = _activeWorkbook.value ?: return
        viewModelScope.launch {
            _exportState.value = ExportUiState(isExporting = true)
            try {
                val folderUri = settings.value.outputFolderUri?.let { Uri.parse(it) }
                val res = storageExporter.exportWorkbook(
                    workbook = wb,
                    fileNameBase = fileNameBase,
                    format = format,
                    includeFormatting = includeFormatting,
                    highlightUncertain = highlightUncertain,
                    safTreeUri = folderUri
                )
                val updatedWb = wb.copy(
                    lastExportPath = res.externalUri?.toString() ?: res.localFile.absolutePath,
                    lastExportFormat = format,
                    updatedAt = System.currentTimeMillis()
                )
                _activeWorkbook.value = updatedWb
                scanRepo.saveWorkbook(updatedWb)
                _exportState.value = ExportUiState(isExporting = false, lastResult = res)
            } catch (e: Exception) {
                _exportState.value = ExportUiState(
                    isExporting = false,
                    errorMessage = e.message ?: "Export failed"
                )
            }
        }
    }

    fun exportToExplicitUri(
        targetUri: Uri,
        format: ExportFormat,
        includeFormatting: Boolean,
        highlightUncertain: Boolean,
        onDone: (Boolean, String?) -> Unit
    ) {
        val wb = _activeWorkbook.value ?: return
        viewModelScope.launch {
            _exportState.value = ExportUiState(isExporting = true)
            try {
                storageExporter.writeToExplicitUri(
                    workbook = wb,
                    targetUri = targetUri,
                    format = format,
                    includeFormatting = includeFormatting,
                    highlightUncertain = highlightUncertain
                )
                val updatedWb = wb.copy(
                    lastExportPath = targetUri.toString(),
                    lastExportFormat = format,
                    updatedAt = System.currentTimeMillis()
                )
                _activeWorkbook.value = updatedWb
                scanRepo.saveWorkbook(updatedWb)
                _exportState.value = ExportUiState(isExporting = false)
                onDone(true, null)
            } catch (e: Exception) {
                _exportState.value = ExportUiState(isExporting = false, errorMessage = e.message)
                onDone(false, e.message)
            }
        }
    }

    fun buildShareIntent(result: ExportResult): Intent =
        storageExporter.buildShareIntent(
            uri = result.contentUri,
            format = result.format,
            title = _activeWorkbook.value?.title ?: result.fileName
        )

    fun buildOpenIntent(result: ExportResult): Intent =
        storageExporter.buildOpenIntent(uri = result.contentUri, format = result.format)

    fun duplicateScan(id: String) {
        viewModelScope.launch { scanRepo.duplicateWorkbook(id) }
    }

    fun deleteScan(id: String) {
        viewModelScope.launch {
            scanRepo.deleteScan(id)
            if (_activeWorkbook.value?.id == id) {
                _activeWorkbook.value = null
            }
        }
    }

    fun setOcrLanguage(language: ScanLanguage) {
        viewModelScope.launch { settingsRepo.setOcrLanguage(language) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    }

    fun setOutputFolder(uri: Uri?, displayName: String) {
        viewModelScope.launch {
            settingsRepo.setOutputFolder(uri?.toString(), displayName)
        }
    }

    fun setAutoEnhance(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoEnhance(enabled) }
    }

    fun setEnhancementMode(mode: EnhancementMode) {
        viewModelScope.launch { settingsRepo.setEnhancementMode(mode) }
    }

    fun setConfidenceThreshold(threshold: Float) {
        viewModelScope.launch { settingsRepo.setConfidenceThreshold(threshold) }
    }

    fun clearScanCache(onFreed: (Long) -> Unit) {
        viewModelScope.launch {
            val freed = scanRepo.clearScanCache()
            onFreed(freed)
        }
    }
}
