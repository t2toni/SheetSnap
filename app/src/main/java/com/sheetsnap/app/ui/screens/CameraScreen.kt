package com.sheetsnap.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Log
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.sheetsnap.app.model.EnhancementMode
import com.sheetsnap.app.ui.AppendPhotoMode
import com.sheetsnap.app.ui.CropBatchUiState
import com.sheetsnap.app.ui.CropQueueItem
import com.sheetsnap.app.ui.theme.ExcelGreen
import com.sheetsnap.app.ui.theme.UncertainAmber
import com.sheetsnap.app.vision.ImagePreprocessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    cropBatch: CropBatchUiState,
    isAppendingToExistingDoc: Boolean,
    onBack: () -> Unit,
    onCapturedFile: (File) -> Unit,
    onImportGallery: (appendToBatch: Boolean) -> Unit,
    onAddMoreCamera: () -> Unit,
    onFinishAddingFromCamera: () -> Unit,
    onSelectCropItem: (Int) -> Unit,
    onRemoveCropItem: (Int) -> Unit,
    onUpdateCorners: (List<PointF>) -> Unit,
    onRotate: (Boolean) -> Unit,
    onResetAutoCorners: () -> Unit,
    onSetFullFrame: () -> Unit,
    onStraightenRect: () -> Unit,
    onSetEnhancementMode: (EnhancementMode) -> Unit,
    onSetBatchCombineMode: (AppendPhotoMode) -> Unit,
    onClearCrop: () -> Unit,
    onExtractTable: () -> Unit
) {
    val activeItem = cropBatch.currentItem
    val activeBmp = cropBatch.activeBitmap

    if (cropBatch.isShowingCrop && activeItem != null && activeBmp != null) {
        CropAndAdjustView(
            batch = cropBatch,
            item = activeItem,
            bitmap = activeBmp,
            isAppendingToExistingDoc = isAppendingToExistingDoc,
            onBack = {
                if (cropBatch.items.size <= 1) onClearCrop() else onBack()
            },
            onSelectCropItem = onSelectCropItem,
            onRemoveCropItem = onRemoveCropItem,
            onAddMoreCamera = onAddMoreCamera,
            onAddMoreGallery = { onImportGallery(true) },
            onUpdateCorners = onUpdateCorners,
            onRotate = onRotate,
            onResetAutoCorners = onResetAutoCorners,
            onSetFullFrame = onSetFullFrame,
            onStraightenRect = onStraightenRect,
            onSetEnhancementMode = onSetEnhancementMode,
            onSetBatchCombineMode = onSetBatchCombineMode,
            onExtractTable = onExtractTable
        )
    } else {
        LiveCameraCaptureView(
            queuedCount = cropBatch.items.size,
            onBack = {
                if (cropBatch.items.isNotEmpty()) {
                    onFinishAddingFromCamera()
                } else {
                    onBack()
                }
            },
            onCapturedFile = onCapturedFile,
            onImportGallery = { onImportGallery(cropBatch.items.isNotEmpty()) },
            onReviewQueue = onFinishAddingFromCamera
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LiveCameraCaptureView(
    queuedCount: Int,
    onBack: () -> Unit,
    onCapturedFile: (File) -> Unit,
    onImportGallery: () -> Unit,
    onReviewQueue: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var isCapturing by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (queuedCount > 0) "Add Photo (Page ${queuedCount + 1})" else "Scan Spreadsheet"
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (hasCameraPermission) {
                        IconButton(
                            onClick = {
                                flashMode = when (flashMode) {
                                    ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                    ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                                    else -> ImageCapture.FLASH_MODE_AUTO
                                }
                                imageCapture?.flashMode = flashMode
                            }
                        ) {
                            Icon(
                                imageVector = when (flashMode) {
                                    ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn
                                    ImageCapture.FLASH_MODE_OFF -> Icons.Rounded.FlashOff
                                    else -> Icons.Rounded.FlashAuto
                                },
                                contentDescription = "Flash mode"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.85f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        },
        containerColor = Color.Black
    ) { padding ->
        if (!hasCameraPermission) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = ExcelGreen,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Camera Permission Needed",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Grant camera access to capture printed Excel sheets, or import one or more photos from your gallery.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f)
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text("Allow Camera")
                    }
                    OutlinedButton(onClick = onImportGallery) {
                        Text("Import Gallery", color = Color.White)
                    }
                }
            }
            return@Scaffold
        }

        val previewView = remember {
            PreviewView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = PreviewView.ScaleType.FIT_CENTER
            }
        }

        DisposableEffect(lifecycleOwner) {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            val executor = ContextCompat.getMainExecutor(context)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setFlashMode(flashMode)
                    .build()

                try {
                    provider.unbindAll()
                    val cam = provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        capture
                    )
                    imageCapture = capture
                    boundCamera = cam
                } catch (e: Exception) {
                    Log.e("CameraScreen", "CameraX bind failed", e)
                }
            }, executor)

            onDispose {
                runCatching { providerFuture.get().unbindAll() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            AndroidView(
                factory = {
                    previewView.setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_UP) {
                            val factory = previewView.meteringPointFactory
                            val point = factory.createPoint(event.x, event.y)
                            val action = FocusMeteringAction.Builder(point).build()
                            boundCamera?.cameraControl?.startFocusAndMetering(action)
                            v.performClick()
                        }
                        true
                    }
                    previewView
                },
                modifier = Modifier.fillMaxSize()
            )

            // Alignment guide overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                val insetX = size.width * 0.08f
                val insetY = size.height * 0.14f
                val w = size.width - insetX * 2f
                val h = size.height - insetY * 2f
                drawRect(
                    color = Color.White.copy(alpha = 0.4f),
                    topLeft = Offset(insetX, insetY),
                    size = Size(w, h),
                    style = Stroke(width = 2.dp.toPx())
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.15f),
                    start = Offset(insetX + w / 3f, insetY),
                    end = Offset(insetX + w / 3f, insetY + h),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.15f),
                    start = Offset(insetX + 2f * w / 3f, insetY),
                    end = Offset(insetX + 2f * w / 3f, insetY + h),
                    strokeWidth = 1.dp.toPx()
                )
            }

            Surface(
                color = Color.Black.copy(alpha = 0.58f),
                shape = RoundedCornerShape(99.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp)
            ) {
                Text(
                    text = if (queuedCount > 0) {
                        "$queuedCount photo(s) queued • Snap next page (crop after capture)"
                    } else {
                        "Align spreadsheet • Tap to focus • Crop after capture"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onImportGallery,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = "Import from Gallery (Multiple)",
                        tint = Color.White
                    )
                }

                // Shutter Button
                Surface(
                    onClick = {
                        val cap = imageCapture ?: return@Surface
                        if (isCapturing) return@Surface
                        isCapturing = true
                        val file = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
                        val opts = ImageCapture.OutputFileOptions.Builder(file).build()
                        cap.takePicture(
                            opts,
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                    isCapturing = false
                                    onCapturedFile(file)
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    isCapturing = false
                                    Log.e("CameraScreen", "Capture failed", exception)
                                }
                            }
                        )
                    },
                    shape = CircleShape,
                    color = Color.White,
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                                .background(if (isCapturing) Color.Gray else ExcelGreen)
                        )
                    }
                }

                if (queuedCount > 0) {
                    Button(
                        onClick = onReviewQueue,
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Text("Crop ($queuedCount)")
                    }
                } else {
                    Spacer(modifier = Modifier.size(52.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CropAndAdjustView(
    batch: CropBatchUiState,
    item: CropQueueItem,
    bitmap: Bitmap,
    isAppendingToExistingDoc: Boolean,
    onBack: () -> Unit,
    onSelectCropItem: (Int) -> Unit,
    onRemoveCropItem: (Int) -> Unit,
    onAddMoreCamera: () -> Unit,
    onAddMoreGallery: () -> Unit,
    onUpdateCorners: (List<PointF>) -> Unit,
    onRotate: (Boolean) -> Unit,
    onResetAutoCorners: () -> Unit,
    onSetFullFrame: () -> Unit,
    onStraightenRect: () -> Unit,
    onSetEnhancementMode: (EnhancementMode) -> Unit,
    onSetBatchCombineMode: (AppendPhotoMode) -> Unit,
    onExtractTable: () -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    // Handle indices: 0..3 = TL, TR, BR, BL corners; 4..7 = Top, Right, Bottom, Left edges; 8 = move box
    var activeHandleIndex by remember { mutableIntStateOf(-1) }
    var activeFocusNorm by remember { mutableStateOf<PointF?>(null) }
    var isRectLockMode by remember { mutableStateOf(false) }
    var previewCroppedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val latestCorners by rememberUpdatedState(item.corners)
    val latestRectMode by rememberUpdatedState(isRectLockMode)
    val latestOnUpdateCorners by rememberUpdatedState(onUpdateCorners)

    val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
    val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (batch.items.size > 1) {
                                "Crop Photo ${batch.currentIndex + 1} of ${batch.items.size}"
                            } else {
                                "Crop & Perspective"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Drag corners or edges to crop precisely",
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
                    IconButton(onClick = { onRotate(false) }) {
                        Icon(Icons.AutoMirrored.Rounded.RotateLeft, contentDescription = "Rotate Left")
                    }
                    IconButton(onClick = { onRotate(true) }) {
                        Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = "Rotate Right")
                    }
                    IconButton(onClick = onResetAutoCorners) {
                        Icon(Icons.Rounded.CropFree, contentDescription = "Auto Detect Bounds")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Diagnostics & Quick Crop Presets Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.TableChart,
                        contentDescription = null,
                        tint = ExcelGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${item.detectedTableCount} table(s)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (item.blurScore < 45f) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = UncertainAmber,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "Blurry",
                            style = MaterialTheme.typography.labelSmall,
                            color = UncertainAmber
                        )
                    }
                } else {
                    Text(
                        text = "Tilt ${item.skewAngleDegrees.roundToInt()}°",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AssistChip(
                    onClick = {
                        isRectLockMode = false
                        onResetAutoCorners()
                    },
                    leadingIcon = { Icon(Icons.Rounded.CropFree, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("Auto Fit") }
                )
                FilterChip(
                    selected = isRectLockMode,
                    onClick = {
                        val nextRect = !isRectLockMode
                        isRectLockMode = nextRect
                        if (nextRect) onStraightenRect()
                    },
                    leadingIcon = { Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text(if (isRectLockMode) "Rect: ON" else "Rect Crop") }
                )
                AssistChip(
                    onClick = onSetFullFrame,
                    leadingIcon = { Icon(Icons.Rounded.AspectRatio, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("Full Photo") }
                )
                AssistChip(
                    onClick = {
                        scope.launch {
                            val warped = withContext(Dispatchers.Default) {
                                val w = ImagePreprocessor.applyPerspectiveWarp(bitmap, item.corners)
                                ImagePreprocessor.enhanceForOcr(w, item.enhancementMode, item.blurScore)
                            }
                            previewCroppedBitmap = warped
                        }
                    },
                    leadingIcon = { Icon(Icons.Rounded.Preview, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("Preview Crop") }
                )
            }

            // Multi-Photo Batch Strip (always shows "+ Camera" & "+ Gallery" so user can add multiple photos to same doc!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                batch.items.forEachIndexed { idx, _ ->
                    val selected = idx == batch.currentIndex
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) ExcelGreen else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable { onSelectCropItem(idx) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Photo ${idx + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                            if (batch.items.size > 1) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove photo ${idx + 1}",
                                    tint = if (selected) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { onRemoveCropItem(idx) }
                                )
                            }
                        }
                    }
                }

                AssistChip(
                    onClick = onAddMoreCamera,
                    leadingIcon = { Icon(Icons.Rounded.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("+ Camera") }
                )
                AssistChip(
                    onClick = onAddMoreGallery,
                    leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("+ Gallery") }
                )
            }

            // Interactive 8-Handle Crop & Perspective Canvas
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF121614))
                    .onSizeChanged { boxSize = it },
                contentAlignment = Alignment.Center
            ) {
                val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                val scale = if (boxSize.width > 0 && boxSize.height > 0) {
                    min(boxSize.width / bmpW, boxSize.height / bmpH)
                } else 1f
                val dispW = bmpW * scale
                val dispH = bmpH * scale
                val offsetX = (boxSize.width - dispW) / 2f
                val offsetY = (boxSize.height - dispH) / 2f

                Image(
                    bitmap = imageBitmap,
                    contentDescription = "Captured spreadsheet",
                    modifier = Modifier.fillMaxSize()
                )

                val cornerTouchRadiusPx = with(density) { 42.dp.toPx() }
                val edgeTouchDistPx = with(density) { 30.dp.toPx() }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(boxSize, bitmap) {
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    val corners = latestCorners
                                    if (corners.size != 4 || dispW <= 0f || dispH <= 0f) return@detectDragGestures
                                    var bestIdx = -1
                                    var bestDist = cornerTouchRadiusPx

                                    // 1. Check 4 corner handles (0..3)
                                    corners.forEachIndexed { idx, pt ->
                                        val px = offsetX + pt.x * dispW
                                        val py = offsetY + pt.y * dispH
                                        val d = hypot(startOffset.x - px, startOffset.y - py)
                                        if (d < bestDist) {
                                            bestDist = d
                                            bestIdx = idx
                                        }
                                    }

                                    // 2. Check distance along any of the 4 border segments (4..7)
                                    if (bestIdx < 0) {
                                        var bestEdgeDist = edgeTouchDistPx
                                        val edgePairs = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 0)
                                        edgePairs.forEachIndexed { eIdx, (a, b) ->
                                            val ax = offsetX + corners[a].x * dispW
                                            val ay = offsetY + corners[a].y * dispH
                                            val bx = offsetX + corners[b].x * dispW
                                            val by = offsetY + corners[b].y * dispH
                                            val d = distancePointToSegment(startOffset.x, startOffset.y, ax, ay, bx, by)
                                            if (d < bestEdgeDist) {
                                                bestEdgeDist = d
                                                bestIdx = 4 + eIdx
                                            }
                                        }
                                    }

                                    // 3. Inside crop box -> pan whole crop frame (8)
                                    if (bestIdx < 0) {
                                        val normX = (startOffset.x - offsetX) / dispW
                                        val normY = (startOffset.y - offsetY) / dispH
                                        val minX = corners.minOf { it.x }
                                        val maxX = corners.maxOf { it.x }
                                        val minY = corners.minOf { it.y }
                                        val maxY = corners.maxOf { it.y }
                                        if (normX in minX..maxX && normY in minY..maxY) {
                                            bestIdx = 8
                                        }
                                    }

                                    activeHandleIndex = bestIdx
                                    if (bestIdx in 0..7) {
                                        activeFocusNorm = computeHandleNorm(corners, bestIdx)
                                    }
                                },
                                onDragEnd = {
                                    activeHandleIndex = -1
                                    activeFocusNorm = null
                                },
                                onDragCancel = {
                                    activeHandleIndex = -1
                                    activeFocusNorm = null
                                },
                                onDrag = { change, dragAmount ->
                                    val corners = latestCorners
                                    if (corners.size != 4 || dispW <= 0f || dispH <= 0f || activeHandleIndex < 0) {
                                        return@detectDragGestures
                                    }
                                    change.consume()
                                    val dxNorm = dragAmount.x / dispW
                                    val dyNorm = dragAmount.y / dispH
                                    val minSpan = 0.08f
                                    val next = corners.map { PointF(it.x, it.y) }

                                    if (activeHandleIndex in 0..3) {
                                        if (latestRectMode) {
                                            when (activeHandleIndex) {
                                                0 -> { // TL
                                                    val nx = (next[0].x + dxNorm).coerceIn(0f, next[1].x - minSpan)
                                                    val ny = (next[0].y + dyNorm).coerceIn(0f, next[3].y - minSpan)
                                                    next[0].x = nx; next[3].x = nx
                                                    next[0].y = ny; next[1].y = ny
                                                }
                                                1 -> { // TR
                                                    val nx = (next[1].x + dxNorm).coerceIn(next[0].x + minSpan, 1f)
                                                    val ny = (next[1].y + dyNorm).coerceIn(0f, next[2].y - minSpan)
                                                    next[1].x = nx; next[2].x = nx
                                                    next[1].y = ny; next[0].y = ny
                                                }
                                                2 -> { // BR
                                                    val nx = (next[2].x + dxNorm).coerceIn(next[3].x + minSpan, 1f)
                                                    val ny = (next[2].y + dyNorm).coerceIn(next[1].y + minSpan, 1f)
                                                    next[2].x = nx; next[1].x = nx
                                                    next[2].y = ny; next[3].y = ny
                                                }
                                                3 -> { // BL
                                                    val nx = (next[3].x + dxNorm).coerceIn(0f, next[2].x - minSpan)
                                                    val ny = (next[3].y + dyNorm).coerceIn(next[0].y + minSpan, 1f)
                                                    next[3].x = nx; next[0].x = nx
                                                    next[3].y = ny; next[2].y = ny
                                                }
                                            }
                                        } else {
                                            when (activeHandleIndex) {
                                                0 -> {
                                                    next[0].x = (next[0].x + dxNorm).coerceIn(0f, next[1].x - minSpan)
                                                    next[0].y = (next[0].y + dyNorm).coerceIn(0f, next[3].y - minSpan)
                                                }
                                                1 -> {
                                                    next[1].x = (next[1].x + dxNorm).coerceIn(next[0].x + minSpan, 1f)
                                                    next[1].y = (next[1].y + dyNorm).coerceIn(0f, next[2].y - minSpan)
                                                }
                                                2 -> {
                                                    next[2].x = (next[2].x + dxNorm).coerceIn(next[3].x + minSpan, 1f)
                                                    next[2].y = (next[2].y + dyNorm).coerceIn(next[1].y + minSpan, 1f)
                                                }
                                                3 -> {
                                                    next[3].x = (next[3].x + dxNorm).coerceIn(0f, next[2].x - minSpan)
                                                    next[3].y = (next[3].y + dyNorm).coerceIn(next[0].y + minSpan, 1f)
                                                }
                                            }
                                        }
                                    } else if (activeHandleIndex in 4..7) {
                                        when (activeHandleIndex) {
                                            4 -> { // Top edge
                                                val maxTop = min(next[2].y, next[3].y) - minSpan
                                                next[0].y = (next[0].y + dyNorm).coerceIn(0f, maxTop)
                                                next[1].y = (next[1].y + dyNorm).coerceIn(0f, maxTop)
                                            }
                                            5 -> { // Right edge
                                                val minRight = max(next[0].x, next[3].x) + minSpan
                                                next[1].x = (next[1].x + dxNorm).coerceIn(minRight, 1f)
                                                next[2].x = (next[2].x + dxNorm).coerceIn(minRight, 1f)
                                            }
                                            6 -> { // Bottom edge
                                                val minBot = max(next[0].y, next[1].y) + minSpan
                                                next[2].y = (next[2].y + dyNorm).coerceIn(minBot, 1f)
                                                next[3].y = (next[3].y + dyNorm).coerceIn(minBot, 1f)
                                            }
                                            7 -> { // Left edge
                                                val maxLeft = min(next[1].x, next[2].x) - minSpan
                                                next[0].x = (next[0].x + dxNorm).coerceIn(0f, maxLeft)
                                                next[3].x = (next[3].x + dxNorm).coerceIn(0f, maxLeft)
                                            }
                                        }
                                    } else if (activeHandleIndex == 8) {
                                        val minX = next.minOf { it.x }
                                        val maxX = next.maxOf { it.x }
                                        val minY = next.minOf { it.y }
                                        val maxY = next.maxOf { it.y }
                                        val clampedDx = dxNorm.coerceIn(-minX, 1f - maxX)
                                        val clampedDy = dyNorm.coerceIn(-minY, 1f - maxY)
                                        next.forEach {
                                            it.x = (it.x + clampedDx).coerceIn(0f, 1f)
                                            it.y = (it.y + clampedDy).coerceIn(0f, 1f)
                                        }
                                    }

                                    if (activeHandleIndex in 0..7) {
                                        activeFocusNorm = computeHandleNorm(next, activeHandleIndex)
                                    }
                                    latestOnUpdateCorners(next)
                                }
                            )
                        }
                ) {
                    if (item.corners.size == 4 && dispW > 0f && dispH > 0f) {
                        val pts = item.corners.map {
                            Offset(offsetX + it.x * dispW, offsetY + it.y * dispH)
                        }
                        val quadPath = Path().apply {
                            moveTo(pts[0].x, pts[0].y)
                            lineTo(pts[1].x, pts[1].y)
                            lineTo(pts[2].x, pts[2].y)
                            lineTo(pts[3].x, pts[3].y)
                            close()
                        }

                        // Dim everything outside the crop quad so crop area stands out clearly
                        val overlayPath = Path().apply {
                            fillType = PathFillType.EvenOdd
                            addRect(androidx.compose.ui.geometry.Rect(offsetX, offsetY, offsetX + dispW, offsetY + dispH))
                            addPath(quadPath)
                        }
                        drawPath(overlayPath, color = Color.Black.copy(alpha = 0.52f))

                        // Subtle rule-of-thirds crop grid inside quad
                        for (f in listOf(1f / 3f, 2f / 3f)) {
                            val topP = Offset(
                                pts[0].x + (pts[1].x - pts[0].x) * f,
                                pts[0].y + (pts[1].y - pts[0].y) * f
                            )
                            val botP = Offset(
                                pts[3].x + (pts[2].x - pts[3].x) * f,
                                pts[3].y + (pts[2].y - pts[3].y) * f
                            )
                            drawLine(Color.White.copy(alpha = 0.25f), topP, botP, strokeWidth = 1.dp.toPx())

                            val leftP = Offset(
                                pts[0].x + (pts[3].x - pts[0].x) * f,
                                pts[0].y + (pts[3].y - pts[0].y) * f
                            )
                            val rightP = Offset(
                                pts[1].x + (pts[2].x - pts[1].x) * f,
                                pts[1].y + (pts[2].y - pts[1].y) * f
                            )
                            drawLine(Color.White.copy(alpha = 0.25f), leftP, rightP, strokeWidth = 1.dp.toPx())
                        }

                        drawPath(quadPath, color = ExcelGreen, style = Stroke(width = 2.5.dp.toPx()))

                        // Draw 4 edge midpoint bars
                        val edgePairs = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 0)
                        edgePairs.forEachIndexed { eIdx, (a, b) ->
                            val mid = Offset((pts[a].x + pts[b].x) / 2f, (pts[a].y + pts[b].y) / 2f)
                            val horizontal = eIdx == 0 || eIdx == 2
                            val isActive = activeHandleIndex == (4 + eIdx)
                            val barW = if (horizontal) 26.dp.toPx() else 7.dp.toPx()
                            val barH = if (horizontal) 7.dp.toPx() else 26.dp.toPx()
                            drawRoundRect(
                                color = if (isActive) ExcelGreen else Color.White,
                                topLeft = Offset(mid.x - barW / 2f, mid.y - barH / 2f),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        }

                        // Draw 4 corner handles
                        pts.forEachIndexed { idx, pt ->
                            val isActive = idx == activeHandleIndex
                            drawCircle(
                                color = Color.White,
                                radius = if (isActive) 15.dp.toPx() else 11.dp.toPx(),
                                center = pt
                            )
                            drawCircle(
                                color = ExcelGreen,
                                radius = if (isActive) 11.dp.toPx() else 8.dp.toPx(),
                                center = pt
                            )
                        }
                    }
                }

                // Live Zoom Magnifier Loupe while dragging a corner or edge
                val focusNorm = activeFocusNorm
                if (focusNorm != null && activeHandleIndex in 0..7) {
                    val loupeOnRight = focusNorm.x < 0.5f
                    Box(
                        modifier = Modifier
                            .align(if (loupeOnRight) Alignment.TopEnd else Alignment.TopStart)
                            .padding(12.dp)
                            .size(116.dp)
                            .clip(CircleShape)
                            .border(2.5.dp, ExcelGreen, CircleShape)
                            .background(Color.Black)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val srcPatchRadius = min(bitmap.width, bitmap.height) * 0.11f
                            val cx = (focusNorm.x * bitmap.width).roundToInt()
                            val cy = (focusNorm.y * bitmap.height).roundToInt()
                            val half = srcPatchRadius.roundToInt().coerceAtLeast(24)
                            val srcLeft = (cx - half).coerceIn(0, (bitmap.width - 2).coerceAtLeast(0))
                            val srcTop = (cy - half).coerceIn(0, (bitmap.height - 2).coerceAtLeast(0))
                            val srcRight = (cx + half).coerceIn(srcLeft + 1, bitmap.width)
                            val srcBottom = (cy + half).coerceIn(srcTop + 1, bitmap.height)

                            drawImage(
                                image = imageBitmap,
                                srcOffset = IntOffset(srcLeft, srcTop),
                                srcSize = IntSize(srcRight - srcLeft, srcBottom - srcTop),
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                            )

                            val center = Offset(size.width / 2f, size.height / 2f)
                            drawLine(
                                color = ExcelGreen,
                                start = Offset(center.x - 18.dp.toPx(), center.y),
                                end = Offset(center.x + 18.dp.toPx(), center.y),
                                strokeWidth = 2.dp.toPx()
                            )
                            drawLine(
                                color = ExcelGreen,
                                start = Offset(center.x, center.y - 18.dp.toPx()),
                                end = Offset(center.x, center.y + 18.dp.toPx()),
                                strokeWidth = 2.dp.toPx()
                            )
                        }
                    }
                }
            }

            // Enhancement Mode, Batch Combine Mode & Extract CTA
            Surface(
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (batch.items.size > 1 && !isAppendingToExistingDoc) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Multi-photo:", style = MaterialTheme.typography.labelMedium)
                            FilterChip(
                                selected = batch.combineMode == AppendPhotoMode.APPEND_TO_ACTIVE_SHEET,
                                onClick = { onSetBatchCombineMode(AppendPhotoMode.APPEND_TO_ACTIVE_SHEET) },
                                label = { Text("Combine 1 Sheet", style = MaterialTheme.typography.labelSmall) }
                            )
                            FilterChip(
                                selected = batch.combineMode == AppendPhotoMode.ADD_AS_NEW_SHEET,
                                onClick = { onSetBatchCombineMode(AppendPhotoMode.ADD_AS_NEW_SHEET) },
                                label = { Text("Separate Tabs", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        EnhancementMode.entries.forEach { mode ->
                            FilterChip(
                                selected = item.enhancementMode == mode,
                                onClick = { onSetEnhancementMode(mode) },
                                label = { Text(mode.displayName, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onAddMoreCamera,
                            modifier = Modifier.weight(0.42f)
                        ) {
                            Icon(Icons.Rounded.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add Photo")
                        }
                        Button(
                            onClick = onExtractTable,
                            modifier = Modifier.weight(0.58f)
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (batch.items.size > 1) "Extract All (${batch.items.size})" else "Extract Table",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    previewCroppedBitmap?.let { previewBmp ->
        AlertDialog(
            onDismissRequest = { previewCroppedBitmap = null },
            title = { Text("Cropped Result Preview") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${previewBmp.width} × ${previewBmp.height} px • Perspective corrected",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Image(
                        bitmap = remember(previewBmp) { previewBmp.asImageBitmap() },
                        contentDescription = "Cropped preview",
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        previewCroppedBitmap = null
                        onExtractTable()
                    }
                ) {
                    Text(if (batch.items.size > 1) "Extract All (${batch.items.size})" else "Extract Table")
                }
            },
            dismissButton = {
                TextButton(onClick = { previewCroppedBitmap = null }) {
                    Text("Adjust Crop")
                }
            }
        )
    }
}

private fun computeHandleNorm(corners: List<PointF>, handleIndex: Int): PointF {
    return when (handleIndex) {
        in 0..3 -> corners[handleIndex]
        4 -> PointF((corners[0].x + corners[1].x) / 2f, (corners[0].y + corners[1].y) / 2f)
        5 -> PointF((corners[1].x + corners[2].x) / 2f, (corners[1].y + corners[2].y) / 2f)
        6 -> PointF((corners[2].x + corners[3].x) / 2f, (corners[2].y + corners[3].y) / 2f)
        7 -> PointF((corners[3].x + corners[0].x) / 2f, (corners[3].y + corners[0].y) / 2f)
        else -> PointF(0.5f, 0.5f)
    }
}

private fun distancePointToSegment(
    px: Float,
    py: Float,
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float
): Float {
    val dx = bx - ax
    val dy = by - ay
    val lenSq = dx * dx + dy * dy
    if (lenSq <= 1e-4f) return hypot(px - ax, py - ay)
    val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0f, 1f)
    val projX = ax + t * dx
    val projY = ay + t * dy
    return hypot(px - projX, py - projY)
}
