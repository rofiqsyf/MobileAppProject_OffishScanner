package com.offish.app.presentation.scanner

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import com.offish.app.presentation.components.AppIcons
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.offish.app.data.repository.AppPreferences
import com.offish.app.data.repository.UserPreferencesRepository
import com.offish.app.domain.model.DocumentPage
import com.offish.app.domain.model.FilterSettings
import com.offish.app.domain.model.FilterType
import com.offish.app.domain.model.PointF
import com.offish.app.domain.model.Quadrilateral
import com.offish.app.domain.model.ScanMode
import com.offish.app.engine.cv.EdgeDetector
import com.offish.app.engine.cv.PerspectiveTransform
import com.offish.app.util.BitmapUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Composable
fun ScannerScreen(
    preferencesRepository: UserPreferencesRepository? = null,
    onNavigateBack: () -> Unit,
    onProceedToEditor: (List<DocumentPage>) -> Unit,
    onProceedToCrop: ((DocumentPage) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val prefsState = preferencesRepository?.preferences?.collectAsState()
    val prefs = prefsState?.value ?: AppPreferences()

    // Permission state
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var selectedMode by remember { mutableStateOf(ScanMode.DOCUMENT) }
    var flashMode by remember { mutableStateOf(ImageCapture.FLASH_MODE_OFF) }
    var isGridVisible by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }

    // KTP / ID Card 2-step scanning state
    var ktpStep by remember { mutableIntStateOf(0) } // 0: Front, 1: Back
    var ktpFrontPage by remember { mutableStateOf<DocumentPage?>(null) }

    val capturedPages = remember { mutableStateListOf<DocumentPage>() }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraControlRef by remember { mutableStateOf<Camera?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var isDisposed by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(1200)
            focusPoint = null
        }
    }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose {
            isDisposed = true
            try {
                cameraControlRef?.cameraControl?.enableTorch(false)
            } catch (_: Exception) {}
            try {
                cameraProviderRef?.unbindAll()
            } catch (_: Exception) {}
            cameraExecutor.shutdown()
        }
    }

    // Reset mode-specific states when mode changes
    LaunchedEffect(selectedMode) {
        ktpStep = 0
        ktpFrontPage = null
    }

    // Gallery Picker launcher running safely off Main Thread
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty() && !isCapturing) {
            isCapturing = true
            val startPageNum = capturedPages.size + 1
            scope.launch(Dispatchers.IO) {
                val imported = mutableListOf<DocumentPage>()
                for ((idx, uri) in uris.withIndex()) {
                    try {
                        val tempFile = BitmapUtils.importUriToCacheFile(context, uri, 3508)
                        if (tempFile != null) {
                            imported.add(
                                DocumentPage(
                                    id = UUID.randomUUID().toString(),
                                    pageNumber = startPageNum + idx,
                                    originalImagePath = tempFile.absolutePath,
                                    processedImagePath = tempFile.absolutePath,
                                    cropQuad = null,
                                    filterSettings = FilterSettings.defaultFor(
                                        if (selectedMode == ScanMode.WHITEBOARD) FilterType.WHITEBOARD else FilterType.ORIGINAL
                                    )
                                )
                            )
                        }
                    } catch (e: Throwable) {
                        e.printStackTrace()
                    }
                }
                withContext(Dispatchers.Main) {
                    isCapturing = false
                    if (imported.isNotEmpty()) {
                        capturedPages.addAll(imported)
                        if (capturedPages.size == 1 && onProceedToCrop != null) {
                            onProceedToCrop(capturedPages.first())
                        } else {
                            onProceedToEditor(capturedPages.toList())
                        }
                    } else {
                        Toast.makeText(context, "Gagal memuat gambar dari galeri.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    if (!hasCameraPermission) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(com.offish.app.presentation.theme.PaletteNavyDark)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
            ) {
                Icon(
                    AppIcons.ArrowBack,
                    contentDescription = "Kembali",
                    tint = Color.White
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(Color(0x33C8D9E6)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        AppIcons.CameraAlt,
                        contentDescription = null,
                        tint = Color(0xFFC8D9E6),
                        modifier = Modifier.size(40.dp)
                    )
                }

                Text(
                    "Izin Kamera Dibutuhkan",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Text(
                    "Izinkan akses kamera untuk memindai dokumen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center
                )

                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFC8D9E6),
                        contentColor = Color(0xFF141E29)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Berikan Izin Kamera", fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        context.startActivity(intent)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.14f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("Buka Pengaturan Izin", color = Color.White, fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = { galleryLauncher.launch("image/*") },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.10f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("Pilih dari Galeri Foto Saja", color = Color.White)
                }
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Camera Preview View
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                previewViewRef = previewView

                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        if (isDisposed || lifecycleOwner.lifecycle.currentState == androidx.lifecycle.Lifecycle.State.DESTROYED) {
                            return@addListener
                        }
                        val cameraProvider = cameraProviderFuture.get()
                        cameraProviderRef = cameraProvider
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }

                        val imageCapture = ImageCapture.Builder()
                            .setFlashMode(flashMode)
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                            .setJpegQuality(98)
                            .build()
                        imageCaptureRef = imageCapture

                        cameraProvider.unbindAll()
                        val cam = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageCapture
                        )
                        cameraControlRef = cam
                    } catch (exc: Exception) {
                        exc.printStackTrace()
                    }
                }, ContextCompat.getMainExecutor(ctx))

                previewView
            },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val factory = previewViewRef?.meteringPointFactory
                        val cam = cameraControlRef
                        if (factory != null && cam != null) {
                            val point = factory.createPoint(offset.x, offset.y)
                            val action = FocusMeteringAction.Builder(
                                point,
                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                            ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                            cam.cameraControl.startFocusAndMetering(action)
                            focusPoint = offset
                        }
                    }
                }
        )

        val focusTarget = focusPoint
        if (focusTarget != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val boxSize = 72.dp.toPx()
                val half = boxSize / 2f
                drawRoundRect(
                    color = Color(0xFF00E5FF),
                    topLeft = Offset(focusTarget.x - half, focusTarget.y - half),
                    size = Size(boxSize, boxSize),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFF00E5FF).copy(alpha = 0.2f),
                    radius = 6.dp.toPx(),
                    center = focusTarget
                )
            }
        }

        // ==================== MODE-SPECIFIC OVERLAYS ====================
        when (selectedMode) {
            ScanMode.ID_CARD -> {
                // KTP Card Frame (Ratio 85.6 : 54 ~ 1.58 : 1) with Cutout Mask
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    val cardWidth = w * 0.86f
                    val cardHeight = cardWidth / 1.58f
                    val cardLeft = (w - cardWidth) / 2f
                    val cardTop = (h - cardHeight) / 2.3f

                    // Darkened background outside cutout
                    val maskPath = Path().apply {
                        fillType = PathFillType.EvenOdd
                        addRect(Rect(0f, 0f, w, h))
                        addRoundRect(
                            RoundRect(
                                rect = Rect(cardLeft, cardTop, cardLeft + cardWidth, cardTop + cardHeight),
                                cornerRadius = CornerRadius(24f, 24f)
                            )
                        )
                    }
                    drawPath(maskPath, color = Color.Black.copy(alpha = 0.55f))

                    // Vibrant Sky Blue / Teal Border
                    val borderColor = if (ktpStep == 0) Color(0xFFC8D9E6) else Color(0xFF567C8D)
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(cardLeft, cardTop),
                        size = Size(cardWidth, cardHeight),
                        cornerRadius = CornerRadius(24f, 24f),
                        style = Stroke(width = 3.dp.toPx())
                    )

                    // Corner Accent Bracket lines
                    val bracketLen = 32f
                    val strokeW = 4.dp.toPx()
                    // Top-Left
                    drawLine(Color.White, Offset(cardLeft, cardTop + bracketLen), Offset(cardLeft, cardTop), strokeW)
                    drawLine(Color.White, Offset(cardLeft, cardTop), Offset(cardLeft + bracketLen, cardTop), strokeW)
                    // Top-Right
                    drawLine(Color.White, Offset(cardLeft + cardWidth - bracketLen, cardTop), Offset(cardLeft + cardWidth, cardTop), strokeW)
                    drawLine(Color.White, Offset(cardLeft + cardWidth, cardTop), Offset(cardLeft + cardWidth, cardTop + bracketLen), strokeW)
                    // Bottom-Left
                    drawLine(Color.White, Offset(cardLeft, cardTop + cardHeight - bracketLen), Offset(cardLeft, cardTop + cardHeight), strokeW)
                    drawLine(Color.White, Offset(cardLeft, cardTop + cardHeight), Offset(cardLeft + bracketLen, cardTop + cardHeight), strokeW)
                    // Bottom-Right
                    drawLine(Color.White, Offset(cardLeft + cardWidth - bracketLen, cardTop + cardHeight), Offset(cardLeft + cardWidth, cardTop + cardHeight), strokeW)
                    drawLine(Color.White, Offset(cardLeft + cardWidth, cardTop + cardHeight - bracketLen), Offset(cardLeft + cardWidth, cardTop + cardHeight), strokeW)
                }
            }

            ScanMode.BOOK -> {
                // Book Dual-Page Viewfinder with Glowing Center Spine
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    val bookLeft = w * 0.08f
                    val bookTop = h * 0.20f
                    val bookWidth = w * 0.84f
                    val bookHeight = h * 0.52f

                    // Outer book rectangle
                    drawRoundRect(
                        color = Color(0xFF567C8D).copy(alpha = 0.85f),
                        topLeft = Offset(bookLeft, bookTop),
                        size = Size(bookWidth, bookHeight),
                        cornerRadius = CornerRadius(16f, 16f),
                        style = Stroke(width = 2.dp.toPx())
                    )

                    // Vertical Center Spine (Dashed line)
                    val centerX = bookLeft + bookWidth / 2f
                    drawLine(
                        color = Color(0xFFF5EFEB),
                        start = Offset(centerX, bookTop),
                        end = Offset(centerX, bookTop + bookHeight),
                        strokeWidth = 3.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(20f, 16f), 0f)
                    )
                }
            }

            ScanMode.WHITEBOARD -> {
                // Wide Landscape Whiteboard Frame
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    val boardWidth = w * 0.90f
                    val boardHeight = boardWidth / (16f / 10f)
                    val boardLeft = (w - boardWidth) / 2f
                    val boardTop = (h - boardHeight) / 2.2f

                    drawRoundRect(
                        color = Color(0xFFC8D9E6),
                        topLeft = Offset(boardLeft, boardTop),
                        size = Size(boardWidth, boardHeight),
                        cornerRadius = CornerRadius(16f, 16f),
                        style = Stroke(width = 2.5f.dp.toPx())
                    )
                }
            }

            else -> {
                // DOCUMENT & BATCH Mode: Smart Document Framing Viewfinder
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    val docWidth = w * 0.86f
                    val docHeight = docWidth * 1.414f // A4 ratio
                    val docLeft = (w - docWidth) / 2f
                    val docTop = (h - docHeight) / 2.3f

                    // Subtle background vignette outside document bounds to focus the eye
                    val maskPath = Path().apply {
                        fillType = PathFillType.EvenOdd
                        addRect(Rect(0f, 0f, w, h))
                        addRoundRect(
                            RoundRect(
                                rect = Rect(docLeft, docTop, docLeft + docWidth, docTop + docHeight),
                                cornerRadius = CornerRadius(20f, 20f)
                            )
                        )
                    }
                    drawPath(maskPath, color = Color.Black.copy(alpha = 0.28f))

                    // Document boundary border
                    drawRoundRect(
                        color = Color(0xFF00B4D8).copy(alpha = 0.45f),
                        topLeft = Offset(docLeft, docTop),
                        size = Size(docWidth, docHeight),
                        cornerRadius = CornerRadius(20f, 20f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )

                    // 4 Glowing Corner L-Brackets
                    val len = 38.dp.toPx()
                    val sw = 4.dp.toPx()
                    val bracketColor = Color(0xFF00B4D8)

                    // TL
                    drawLine(bracketColor, Offset(docLeft, docTop + len), Offset(docLeft, docTop + 10f), sw)
                    drawLine(bracketColor, Offset(docLeft + 10f, docTop), Offset(docLeft + len, docTop), sw)
                    // TR
                    drawLine(bracketColor, Offset(docLeft + docWidth - len, docTop), Offset(docLeft + docWidth - 10f, docTop), sw)
                    drawLine(bracketColor, Offset(docLeft + docWidth, docTop + 10f), Offset(docLeft + docWidth, docTop + len), sw)
                    // BL
                    drawLine(bracketColor, Offset(docLeft, docTop + docHeight - len), Offset(docLeft, docTop + docHeight - 10f), sw)
                    drawLine(bracketColor, Offset(docLeft + 10f, docTop + docHeight), Offset(docLeft + len, docTop + docHeight), sw)
                    // BR
                    drawLine(bracketColor, Offset(docLeft + docWidth - len, docTop + docHeight), Offset(docLeft + docWidth - 10f, docTop + docHeight), sw)
                    drawLine(bracketColor, Offset(docLeft + docWidth, docTop + docHeight - len), Offset(docLeft + docWidth, docTop + docHeight - 10f), sw)
                }
            }
        }

        // High-Visibility Composition Grid Overlay (Rule of Thirds)
        if (isGridVisible) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stepX = size.width / 3f
                val stepY = size.height / 3f
                val gridColor = Color(0xFFC8D9E6).copy(alpha = 0.70f)
                val strokeW = 1.5.dp.toPx()

                // Vertical guide lines
                drawLine(gridColor, Offset(stepX, 0f), Offset(stepX, size.height), strokeWidth = strokeW)
                drawLine(gridColor, Offset(stepX * 2, 0f), Offset(stepX * 2, size.height), strokeWidth = strokeW)

                // Horizontal guide lines
                drawLine(gridColor, Offset(0f, stepY), Offset(size.width, stepY), strokeWidth = strokeW)
                drawLine(gridColor, Offset(0f, stepY * 2), Offset(size.width, stepY * 2), strokeWidth = strokeW)

                // 4 Intersection Crosshair Markers
                val crossLen = 14f
                val crossW = 2.5f.dp.toPx()
                val markerColor = Color(0xFFFFD166)
                val intersections = listOf(
                    Offset(stepX, stepY),
                    Offset(stepX * 2, stepY),
                    Offset(stepX, stepY * 2),
                    Offset(stepX * 2, stepY * 2)
                )
                for (pt in intersections) {
                    drawLine(markerColor, Offset(pt.x - crossLen, pt.y), Offset(pt.x + crossLen, pt.y), strokeWidth = crossW)
                    drawLine(markerColor, Offset(pt.x, pt.y - crossLen), Offset(pt.x, pt.y + crossLen), strokeWidth = crossW)
                }
            }
        }

        // ==================== TOP TOOLBAR & INSTRUCTIONS ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp, start = 16.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Row 1: Back Button on left, Flash & Grid toggles on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .size(44.dp)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                ) {
                    Icon(AppIcons.ArrowBack, contentDescription = "Kembali", tint = Color.White)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Flash / Torch toggle: OFF -> AUTO -> ON -> OFF
                    IconButton(
                        onClick = {
                            val nextMode = when (flashMode) {
                                ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                else -> ImageCapture.FLASH_MODE_OFF
                            }
                            flashMode = nextMode
                            imageCaptureRef?.flashMode = nextMode

                            // Enable torch when mode is ON to illuminate paper without shadows
                            val isTorch = (nextMode == ImageCapture.FLASH_MODE_ON)
                            cameraControlRef?.cameraControl?.enableTorch(isTorch)

                            val msg = when (nextMode) {
                                ImageCapture.FLASH_MODE_OFF -> "Flash: Nonaktif"
                                ImageCapture.FLASH_MODE_AUTO -> "Flash: Otomatis"
                                ImageCapture.FLASH_MODE_ON -> "Flash / Senter: Aktif"
                                else -> ""
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .background(
                                when (flashMode) {
                                    ImageCapture.FLASH_MODE_ON -> Color(0xFFFFD166)
                                    ImageCapture.FLASH_MODE_AUTO -> com.offish.app.presentation.theme.PaletteTeal.copy(alpha = 0.92f)
                                    else -> Color.Black.copy(alpha = 0.55f)
                                },
                                CircleShape
                            )
                    ) {
                        val icon = when (flashMode) {
                            ImageCapture.FLASH_MODE_ON -> AppIcons.FlashOn
                            ImageCapture.FLASH_MODE_AUTO -> AppIcons.FlashAuto
                            else -> AppIcons.FlashOff
                        }
                        val tint = when (flashMode) {
                            ImageCapture.FLASH_MODE_ON -> Color.Black
                            ImageCapture.FLASH_MODE_AUTO -> Color.White
                            else -> Color.White
                        }
                        Icon(icon, contentDescription = "Flash", tint = tint)
                    }

                    // Grid toggle
                    IconButton(
                        onClick = {
                            isGridVisible = !isGridVisible
                            Toast.makeText(
                                context,
                                if (isGridVisible) "Garis bantu komposisi aktif" else "Garis bantu nonaktif",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .background(if (isGridVisible) Color(0xFFC8D9E6) else Color.Black.copy(alpha = 0.55f), CircleShape)
                    ) {
                        Icon(AppIcons.GridOn, contentDescription = "Grid", tint = if (isGridVisible) Color(0xFF2F4156) else Color.White)
                    }
                }
            }

            // Row 2: Dynamic Mode Hint Pill (Centered & full width friendly, zero overlap)
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.75f))
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = when (selectedMode) {
                            ScanMode.ID_CARD -> if (ktpStep == 0) "KTP Sisi DEPAN (1/2)" else "KTP Sisi BELAKANG (2/2)"
                            ScanMode.BOOK -> "Mode BUKU: 1 Jepretan = 2 Hal"
                            ScanMode.WHITEBOARD -> "Mode WHITEBOARD: Hapus Silau"
                            ScanMode.BATCH -> "Mode BATCH: Multi-Halaman"
                            ScanMode.DOCUMENT -> "Mode DOKUMEN: 1 Halaman"
                        },
                        color = when (selectedMode) {
                            ScanMode.ID_CARD -> if (ktpStep == 0) Color(0xFFC8D9E6) else Color(0xFF567C8D)
                            ScanMode.BOOK -> Color(0xFFF5EFEB)
                            else -> Color(0xFFC8D9E6)
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            // Subtitle contextual guidance
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when (selectedMode) {
                        ScanMode.ID_CARD -> if (ktpStep == 0)
                            "Posisikan KTP Sisi DEPAN di dalam bingkai, lalu tekan tombol jepret."
                        else
                            "Sisi Depan tersimpan! Balikkan KTP dan posisikan Sisi BELAKANG."
                        ScanMode.BOOK -> "Sejajarkan garis putus-putus tepat di lipatan tengah buku."
                        ScanMode.WHITEBOARD -> "Arahkan ke papan tulis. Pantulan cahaya spidol akan dihilangkan otomatis."
                        ScanMode.BATCH -> "Pindai lembar demi lembar berturut-turut. Tekan tombol Selesai jika sudah."
                        ScanMode.DOCUMENT -> "Posisikan dokumen dalam bingkai. Setelah difoto langsung menuju pengeditan."
                    },
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        // ==================== BOTTOM CONTROLS & THUMBNAIL STRIP ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f), Color.Black)
                    )
                )
                .navigationBarsPadding()
                .padding(bottom = 20.dp, top = 16.dp)
        ) {
            // Horizontal Real-Time Thumbnail Strip for BATCH mode
            if (selectedMode == ScanMode.BATCH && capturedPages.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(
                        items = capturedPages,
                        key = { _, page -> page.id }
                    ) { index, page ->
                        val thumbPath = page.processedImagePath ?: page.originalImagePath
                        var thumbBmp by remember(page.id, thumbPath) { mutableStateOf<Bitmap?>(null) }
                        LaunchedEffect(page.id, thumbPath) {
                            thumbBmp = withContext(Dispatchers.IO) {
                                BitmapUtils.decodeSampledBitmap(thumbPath, 140)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF1E293B))
                                .border(1.5.dp, Color(0xFFC8D9E6), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = thumbBmp
                            if (bmp != null && !bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Hal ${index + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(3.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.7f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    "${index + 1}",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                )
                            }
                            // Remove page button (lookup by stable id to prevent double-tap IndexOutOfBoundsException)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFEF4444))
                                    .clickable { capturedPages.removeAll { it.id == page.id } },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(AppIcons.Close, contentDescription = "Hapus", tint = Color.White, modifier = Modifier.size(11.dp))
                            }
                        }
                    }
                }
            }

            // Mode Selector Carousel with Mode Icons
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                items(ScanMode.values()) { mode ->
                    val isSelected = mode == selectedMode
                    val modeIcon = when (mode) {
                        ScanMode.DOCUMENT -> AppIcons.DocumentScan
                        ScanMode.BATCH -> AppIcons.LayersBatch
                        ScanMode.BOOK -> AppIcons.BookOpen
                        ScanMode.ID_CARD -> AppIcons.Badge
                        ScanMode.WHITEBOARD -> AppIcons.FilterWhiteboard
                    }
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 5.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isSelected) Color(0xFFC8D9E6) else Color.White.copy(alpha = 0.14f))
                            .clickable { selectedMode = mode }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = modeIcon,
                            contentDescription = null,
                            tint = if (isSelected) Color(0xFF2F4156) else Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = mode.title,
                            color = if (isSelected) Color(0xFF2F4156) else Color.White,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }

            // Shutter Row with Tactile Animation
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery Import Button
                IconButton(
                    onClick = { galleryLauncher.launch("image/*") },
                    modifier = Modifier
                        .size(52.dp)
                        .background(Color.White.copy(alpha = 0.2f), CircleShape)
                ) {
                    Icon(AppIcons.PhotoLibrary, contentDescription = "Galeri", tint = Color.White)
                }

                // Shutter Button with tactile spring animation
                val shutterInteraction = remember { MutableInteractionSource() }
                val isShutterPressed by shutterInteraction.collectIsPressedAsState()
                val shutterScale by animateFloatAsState(
                    targetValue = if (isShutterPressed) 0.88f else 1.0f,
                    animationSpec = spring(dampingRatio = 0.5f, stiffness = 400f),
                    label = "shutter"
                )

                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .scale(shutterScale)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .background(
                            when {
                                isCapturing -> Color(0xFFC8D9E6)
                                selectedMode == ScanMode.ID_CARD -> Color(0xFFFF6B4A)
                                else -> Color.White
                            },
                            CircleShape
                        )
                        .clickable(
                            interactionSource = shutterInteraction,
                            indication = null,
                            enabled = !isCapturing
                        ) {
                            val capture = imageCaptureRef
                            if (capture == null) {
                                Toast.makeText(context, "Kamera sedang menyiapkan fokus, coba sesaat lagi.", Toast.LENGTH_SHORT).show()
                                return@clickable
                            }
                            isCapturing = true
                            val capturedMode = selectedMode
                            val capturedKtpStep = ktpStep
                            val capturedFilter = prefs.defaultFilter
                            val photoFile = File(context.cacheDir, "scan_${UUID.randomUUID()}.jpg")
                            val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

                            capture.flashMode = flashMode
                            capture.takePicture(
                                outputOptions,
                                cameraExecutor,
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                        val bmp = try {
                                            BitmapUtils.decodeSampledBitmap(photoFile.absolutePath, 2560)
                                        } catch (_: Throwable) {
                                            null
                                        }
                                        if (bmp != null) {
                                            try {
                                                when (capturedMode) {
                                                    ScanMode.BOOK -> {
                                                        if (bmp.width < 2) {
                                                            throw IllegalStateException("Lebar gambar buku tidak valid.")
                                                        }
                                                        val halfW = (bmp.width / 2).coerceAtLeast(1)
                                                        val leftBmp = Bitmap.createBitmap(bmp, 0, 0, halfW, bmp.height)
                                                        val rightBmp = Bitmap.createBitmap(bmp, halfW, 0, (bmp.width - halfW).coerceAtLeast(1), bmp.height)

                                                        val leftFile = File(context.cacheDir, "book_left_${UUID.randomUUID()}.jpg")
                                                        val rightFile = File(context.cacheDir, "book_right_${UUID.randomUUID()}.jpg")
                                                        try {
                                                            FileOutputStream(leftFile).use { leftBmp.compress(Bitmap.CompressFormat.JPEG, 98, it) }
                                                            FileOutputStream(rightFile).use { rightBmp.compress(Bitmap.CompressFormat.JPEG, 98, it) }
                                                        } finally {
                                                            if (!leftBmp.isRecycled) leftBmp.recycle()
                                                            if (!rightBmp.isRecycled) rightBmp.recycle()
                                                        }
                                                        photoFile.delete()

                                                        val p1 = DocumentPage(
                                                            id = UUID.randomUUID().toString(),
                                                            pageNumber = 1,
                                                            originalImagePath = leftFile.absolutePath,
                                                            processedImagePath = leftFile.absolutePath,
                                                            filterSettings = FilterSettings.defaultFor(capturedFilter)
                                                        )
                                                        val p2 = DocumentPage(
                                                            id = UUID.randomUUID().toString(),
                                                            pageNumber = 2,
                                                            originalImagePath = rightFile.absolutePath,
                                                            processedImagePath = rightFile.absolutePath,
                                                            filterSettings = FilterSettings.defaultFor(capturedFilter)
                                                        )

                                                        scope.launch(Dispatchers.Main) {
                                                            isCapturing = false
                                                            val base = capturedPages.size
                                                            capturedPages.add(p1.copy(pageNumber = base + 1))
                                                            capturedPages.add(p2.copy(pageNumber = base + 2))
                                                            Toast.makeText(context, "2 Halaman buku berhasil dipisah otomatis!", Toast.LENGTH_SHORT).show()
                                                            onProceedToEditor(capturedPages.toList())
                                                        }
                                                    }

                                                    ScanMode.ID_CARD -> {
                                                        val detectedQuad = EdgeDetector.detectDocumentCorners(bmp)
                                                        val bw = bmp.width.toFloat()
                                                        val bh = bmp.height.toFloat()
                                                        val cardW = bw * 0.82f
                                                        val cardH = cardW / 1.58f
                                                        val cardLeft = (bw - cardW) / 2f
                                                        val cardTop = (bh - cardH) / 2.3f

                                                        val fallbackKtpQuad = Quadrilateral(
                                                            topLeft = PointF(cardLeft, cardTop),
                                                            topRight = PointF(cardLeft + cardW, cardTop),
                                                            bottomRight = PointF(cardLeft + cardW, cardTop + cardH),
                                                            bottomLeft = PointF(cardLeft, cardTop + cardH),
                                                            referenceWidth = bmp.width,
                                                            referenceHeight = bmp.height
                                                        )

                                                        val quad = if (detectedQuad.width > bw * 0.4f && detectedQuad.height > bh * 0.25f) {
                                                            detectedQuad
                                                        } else {
                                                            fallbackKtpQuad
                                                        }

                                                        val warped = PerspectiveTransform.warp(bmp, quad, 2560)
                                                        val procFile = File(context.cacheDir, "ktp_${if (capturedKtpStep == 0) "front" else "back"}_${UUID.randomUUID()}.jpg")
                                                        try {
                                                            FileOutputStream(procFile).use { warped.compress(Bitmap.CompressFormat.JPEG, 98, it) }
                                                        } finally {
                                                            if (warped !== bmp && !warped.isRecycled) warped.recycle()
                                                        }

                                                        val page = DocumentPage(
                                                            id = UUID.randomUUID().toString(),
                                                            pageNumber = if (capturedKtpStep == 0) 1 else 2,
                                                            originalImagePath = photoFile.absolutePath,
                                                            processedImagePath = procFile.absolutePath,
                                                            cropQuad = quad,
                                                            filterSettings = FilterSettings.defaultFor(FilterType.ORIGINAL)
                                                        )

                                                        scope.launch(Dispatchers.Main) {
                                                            isCapturing = false
                                                            if (capturedKtpStep == 0) {
                                                                ktpFrontPage = page
                                                                ktpStep = 1
                                                                Toast.makeText(context, "Sisi Depan tersimpan! Balikkan kartu untuk sisi belakang.", Toast.LENGTH_LONG).show()
                                                            } else {
                                                                val front = ktpFrontPage
                                                                ktpStep = 0
                                                                ktpFrontPage = null
                                                                val pairList = if (front != null && front.id != page.id) {
                                                                    listOf(front.copy(pageNumber = 1), page.copy(pageNumber = 2))
                                                                } else {
                                                                    listOf(page.copy(pageNumber = 1))
                                                                }
                                                                onProceedToEditor(pairList)
                                                            }
                                                        }
                                                    }

                                                    ScanMode.WHITEBOARD -> {
                                                        val quad = EdgeDetector.detectDocumentCorners(bmp)
                                                        val warped = PerspectiveTransform.warp(bmp, quad, 2560)
                                                        val procFile = File(context.cacheDir, "whiteboard_${UUID.randomUUID()}.jpg")
                                                        try {
                                                            FileOutputStream(procFile).use { warped.compress(Bitmap.CompressFormat.JPEG, 98, it) }
                                                        } finally {
                                                            if (warped !== bmp && !warped.isRecycled) warped.recycle()
                                                        }

                                                        val page = DocumentPage(
                                                            id = UUID.randomUUID().toString(),
                                                            pageNumber = 1,
                                                            originalImagePath = photoFile.absolutePath,
                                                            processedImagePath = procFile.absolutePath,
                                                            cropQuad = quad,
                                                            filterSettings = FilterSettings.defaultFor(FilterType.WHITEBOARD)
                                                        )

                                                        scope.launch(Dispatchers.Main) {
                                                            isCapturing = false
                                                            capturedPages.add(page.copy(pageNumber = capturedPages.size + 1))
                                                            onProceedToEditor(capturedPages.toList())
                                                        }
                                                    }

                                                    ScanMode.BATCH -> {
                                                        val quad = EdgeDetector.detectDocumentCorners(bmp)
                                                        val warped = PerspectiveTransform.warp(bmp, quad, 2560)
                                                        val procFile = File(context.cacheDir, "batch_${UUID.randomUUID()}.jpg")
                                                        try {
                                                            FileOutputStream(procFile).use { warped.compress(Bitmap.CompressFormat.JPEG, 98, it) }
                                                        } finally {
                                                            if (warped !== bmp && !warped.isRecycled) warped.recycle()
                                                        }

                                                        val page = DocumentPage(
                                                            id = UUID.randomUUID().toString(),
                                                            pageNumber = 1,
                                                            originalImagePath = photoFile.absolutePath,
                                                            processedImagePath = procFile.absolutePath,
                                                            cropQuad = quad,
                                                            filterSettings = FilterSettings.defaultFor(capturedFilter)
                                                        )

                                                        scope.launch(Dispatchers.Main) {
                                                            isCapturing = false
                                                            capturedPages.add(page.copy(pageNumber = capturedPages.size + 1))
                                                        }
                                                    }

                                                    ScanMode.DOCUMENT -> {
                                                        val quad = EdgeDetector.detectDocumentCorners(bmp)
                                                        val page = DocumentPage(
                                                            id = UUID.randomUUID().toString(),
                                                            pageNumber = 1,
                                                            originalImagePath = photoFile.absolutePath,
                                                            processedImagePath = photoFile.absolutePath,
                                                            cropQuad = quad,
                                                            filterSettings = FilterSettings.defaultFor(capturedFilter)
                                                        )

                                                        scope.launch(Dispatchers.Main) {
                                                            isCapturing = false
                                                            if (onProceedToCrop != null) {
                                                                onProceedToCrop(page)
                                                            } else {
                                                                capturedPages.add(page.copy(pageNumber = capturedPages.size + 1))
                                                                onProceedToEditor(capturedPages.toList())
                                                            }
                                                        }
                                                    }
                                                }
                                            } catch (e: Throwable) {
                                                e.printStackTrace()
                                                scope.launch(Dispatchers.Main) {
                                                    isCapturing = false
                                                    Toast.makeText(context, "Gagal memproses gambar: ${e.message ?: "Memori penuh"}", Toast.LENGTH_SHORT).show()
                                                }
                                            } finally {
                                                if (!bmp.isRecycled) bmp.recycle()
                                            }
                                        } else {
                                            scope.launch(Dispatchers.Main) {
                                                isCapturing = false
                                                Toast.makeText(context, "Gagal membaca hasil kamera", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        exception.printStackTrace()
                                        scope.launch(Dispatchers.Main) {
                                            isCapturing = false
                                            Toast.makeText(context, "Kamera error: ${exception.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isCapturing) {
                        CircularProgressIndicator(
                            color = Color(0xFF2F4156),
                            modifier = Modifier.size(32.dp),
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            imageVector = AppIcons.CameraAlt,
                            contentDescription = "Jepret",
                            tint = if (selectedMode == ScanMode.ID_CARD) Color.White else Color(0xFF2F4156),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Finished / Proceed Button (only shown when at least 1 captured page exists!)
                if (capturedPages.isNotEmpty()) {
                    BadgedBox(
                        badge = {
                            Badge(
                                containerColor = Color(0xFFC8D9E6),
                                contentColor = Color(0xFF2F4156)
                            ) {
                                Text(
                                    capturedPages.size.toString(),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    ) {
                        Button(
                            onClick = { onProceedToEditor(capturedPages.toList()) },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC8D9E6), contentColor = Color(0xFF2F4156)),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(AppIcons.Check, contentDescription = "Selesai", modifier = Modifier.size(18.dp))
                            Text(" Selesai", fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(52.dp))
                }
            }
        }
    }
}
