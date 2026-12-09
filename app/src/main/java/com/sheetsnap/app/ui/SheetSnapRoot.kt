package com.sheetsnap.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.sheetsnap.app.model.SheetEditorOperations
import com.sheetsnap.app.ui.navigation.Routes
import com.sheetsnap.app.ui.screens.CameraScreen
import com.sheetsnap.app.ui.screens.EditorScreen
import com.sheetsnap.app.ui.screens.ExportScreen
import com.sheetsnap.app.ui.screens.HistoryScreen
import com.sheetsnap.app.ui.screens.HomeScreen
import com.sheetsnap.app.ui.screens.ProcessingScreen
import com.sheetsnap.app.ui.screens.ReviewScreen
import com.sheetsnap.app.ui.screens.SettingsScreen
import com.sheetsnap.app.ui.theme.SheetSnapTheme

@Composable
fun SheetSnapRoot(viewModel: SheetSnapViewModel = viewModel()) {
    val context = LocalContext.current
    val navController = rememberNavController()

    val settings by viewModel.settings.collectAsState()
    val history by viewModel.history.collectAsState()
    val cropBatch by viewModel.cropBatch.collectAsState()
    val processingState by viewModel.processingState.collectAsState()
    val activeWorkbook by viewModel.activeWorkbook.collectAsState()
    val activeSheetIndex by viewModel.activeSheetIndex.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()
    val exportState by viewModel.exportState.collectAsState()
    val appendTarget by viewModel.appendTarget.collectAsState()

    var appendPickedToBatch by remember { mutableStateOf(false) }

    val multiPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.startCropFromUris(
                uris = uris,
                appendToBatch = appendPickedToBatch,
                onReady = {
                    if (navController.currentDestination?.route != Routes.CAMERA) {
                        navController.navigate(Routes.CAMERA)
                    }
                },
                onError = { msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            )
        }
    }

    val openGalleryImport = { appendToBatch: Boolean ->
        appendPickedToBatch = appendToBatch
        multiPhotoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    SheetSnapTheme(themeMode = settings.themeMode) {
        NavHost(
            navController = navController,
            startDestination = Routes.HOME
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    settings = settings,
                    recentScans = history,
                    onScanDocument = {
                        viewModel.clearAppendTarget()
                        viewModel.clearCropSession()
                        navController.navigate(Routes.CAMERA)
                    },
                    onImportImage = {
                        viewModel.clearAppendTarget()
                        openGalleryImport(false)
                    },
                    onCreateBlank = {
                        viewModel.createBlankWorkbook {
                            navController.navigate(Routes.EDITOR)
                        }
                    },
                    onOpenHistory = { navController.navigate(Routes.HISTORY) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenScanEditor = { id ->
                        viewModel.openWorkbook(id) {
                            navController.navigate(Routes.EDITOR)
                        }
                    },
                    onOpenScanExport = { id ->
                        viewModel.openWorkbook(id) {
                            navController.navigate(Routes.EXPORT)
                        }
                    },
                    onDeleteScan = { id -> viewModel.deleteScan(id) }
                )
            }

            composable(Routes.CAMERA) {
                CameraScreen(
                    cropBatch = cropBatch,
                    isAppendingToExistingDoc = appendTarget != null,
                    onBack = {
                        viewModel.clearAppendTarget()
                        viewModel.clearCropSession()
                        navController.popBackStack()
                    },
                    onCapturedFile = { file ->
                        viewModel.startCropFromFile(
                            file = file,
                            appendToBatch = true,
                            onReady = {},
                            onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
                        )
                    },
                    onImportGallery = { appendToBatch -> openGalleryImport(appendToBatch) },
                    onAddMoreCamera = { viewModel.prepareAddMoreFromCamera() },
                    onFinishAddingFromCamera = { viewModel.finishAddingFromCamera() },
                    onSelectCropItem = { idx -> viewModel.selectCropItem(idx) },
                    onRemoveCropItem = { idx -> viewModel.removeCropItem(idx) },
                    onUpdateCorners = { viewModel.updateCropCorners(it) },
                    onRotate = { cw -> viewModel.rotateCropBitmap(cw) },
                    onResetAutoCorners = { viewModel.resetAutoCorners() },
                    onSetFullFrame = { viewModel.setCropFullFrame() },
                    onStraightenRect = { viewModel.straightenCropRect() },
                    onSetEnhancementMode = { viewModel.setCropEnhancementMode(it) },
                    onSetBatchCombineMode = { viewModel.setBatchCombineMode(it) },
                    onClearCrop = { viewModel.clearCropSession() },
                    onExtractTable = {
                        val isAppending = appendTarget != null
                        navController.navigate(Routes.PROCESSING)
                        viewModel.runProcessingPipeline {
                            if (isAppending) {
                                navController.popBackStack(Routes.CAMERA, inclusive = true)
                            } else {
                                navController.navigate(Routes.REVIEW) {
                                    popUpTo(Routes.CAMERA) { inclusive = true }
                                }
                            }
                        }
                    }
                )
            }

            composable(Routes.PROCESSING) {
                ProcessingScreen(
                    state = processingState,
                    onRetry = {
                        val isAppending = appendTarget != null
                        viewModel.runProcessingPipeline {
                            if (isAppending) {
                                navController.popBackStack(Routes.CAMERA, inclusive = true)
                            } else {
                                navController.navigate(Routes.REVIEW) {
                                    popUpTo(Routes.CAMERA) { inclusive = true }
                                }
                            }
                        }
                    },
                    onCancel = {
                        viewModel.cancelProcessing()
                        navController.popBackStack()
                    }
                )
            }

            composable(Routes.REVIEW) {
                ReviewScreen(
                    workbook = activeWorkbook,
                    activeSheetIndex = activeSheetIndex,
                    onSelectSheet = { viewModel.selectSheet(it) },
                    onUpdateCell = { row, col, text ->
                        viewModel.updateActiveSheet { s ->
                            SheetEditorOperations.updateCellText(s, row, col, text)
                        }
                    },
                    onUpdateSheet = { viewModel.updateActiveSheet(it) },
                    onAddPhotoCamera = { mode ->
                        viewModel.prepareAppendPhoto(mode)
                        navController.navigate(Routes.CAMERA)
                    },
                    onAddPhotoGallery = { mode ->
                        viewModel.prepareAppendPhoto(mode)
                        openGalleryImport(false)
                    },
                    onOpenEditor = { navController.navigate(Routes.EDITOR) },
                    onOpenExport = { navController.navigate(Routes.EXPORT) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.EDITOR) {
                EditorScreen(
                    workbook = activeWorkbook,
                    activeSheetIndex = activeSheetIndex,
                    canUndo = canUndo,
                    canRedo = canRedo,
                    onBack = { navController.popBackStack() },
                    onUndo = { viewModel.undo() },
                    onRedo = { viewModel.redo() },
                    onSelectSheet = { viewModel.selectSheet(it) },
                    onEditWorkbook = { viewModel.editWorkbook(it) },
                    onUpdateSheet = { viewModel.updateActiveSheet(it) },
                    onUpdateTitle = { viewModel.updateWorkbookTitle(it) },
                    onAddPhotoCamera = { mode ->
                        viewModel.prepareAppendPhoto(mode)
                        navController.navigate(Routes.CAMERA)
                    },
                    onAddPhotoGallery = { mode ->
                        viewModel.prepareAppendPhoto(mode)
                        openGalleryImport(false)
                    },
                    onOpenExport = { navController.navigate(Routes.EXPORT) }
                )
            }

            composable(Routes.EXPORT) {
                ExportScreen(
                    workbook = activeWorkbook,
                    settings = settings,
                    exportState = exportState,
                    onBack = { navController.popBackStack() },
                    onSelectOutputFolder = { uri, name -> viewModel.setOutputFolder(uri, name) },
                    onExport = { name, fmt, formatting, uncertain ->
                        viewModel.exportActiveWorkbook(name, fmt, formatting, uncertain)
                    },
                    onExportToUri = { uri, fmt, formatting, uncertain, cb ->
                        viewModel.exportToExplicitUri(uri, fmt, formatting, uncertain, cb)
                    },
                    onBuildShareIntent = { viewModel.buildShareIntent(it) },
                    onBuildOpenIntent = { viewModel.buildOpenIntent(it) }
                )
            }

            composable(Routes.HISTORY) {
                HistoryScreen(
                    scans = history,
                    onBack = { navController.popBackStack() },
                    onOpenReview = { id ->
                        viewModel.openWorkbook(id) { navController.navigate(Routes.REVIEW) }
                    },
                    onOpenEditor = { id ->
                        viewModel.openWorkbook(id) { navController.navigate(Routes.EDITOR) }
                    },
                    onOpenExport = { id ->
                        viewModel.openWorkbook(id) { navController.navigate(Routes.EXPORT) }
                    },
                    onDuplicate = { id -> viewModel.duplicateScan(id) },
                    onDelete = { id -> viewModel.deleteScan(id) }
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    settings = settings,
                    onBack = { navController.popBackStack() },
                    onSetLanguage = { viewModel.setOcrLanguage(it) },
                    onSetTheme = { viewModel.setThemeMode(it) },
                    onSetOutputFolder = { uri, name -> viewModel.setOutputFolder(uri, name) },
                    onSetAutoEnhance = { viewModel.setAutoEnhance(it) },
                    onSetEnhancementMode = { viewModel.setEnhancementMode(it) },
                    onSetConfidenceThreshold = { viewModel.setConfidenceThreshold(it) },
                    onClearCache = { cb -> viewModel.clearScanCache(cb) }
                )
            }
        }
    }
}
