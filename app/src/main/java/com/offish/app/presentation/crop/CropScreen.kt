package com.offish.app.presentation.crop

import android.graphics.Bitmap
import android.graphics.Matrix
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.domain.model.DocumentPage
import com.offish.app.domain.model.PointF
import com.offish.app.domain.model.Quadrilateral
import com.offish.app.engine.cv.EdgeDetector
import com.offish.app.engine.cv.PerspectiveTransform
import com.offish.app.presentation.components.AppIcons
import com.offish.app.presentation.theme.PaletteBeige
import com.offish.app.presentation.theme.PaletteSkyBlue
import com.offish.app.presentation.theme.PaletteTeal
import com.offish.app.util.BitmapUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class DragHandle {
    NONE,
    TOP_LEFT, TOP_RIGHT, BOTTOM_RIGHT, BOTTOM_LEFT,
    TOP_EDGE, RIGHT_EDGE, BOTTOM_EDGE, LEFT_EDGE,
    WHOLE_BOX
}

@Composable
fun CropScreen(
    page: DocumentPage,
    onNavigateBack: () -> Unit,
    onCropConfirmed: (DocumentPage) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var quad by remember { mutableStateOf<Quadrilateral?>(null) }
    var rotationAngle by remember { mutableIntStateOf(page.rotationDegrees % 360) }
    var isProcessing by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }

    var activeHandle by remember { mutableStateOf(DragHandle.NONE) }

    // High resolution decoded bitmap (2048px provides razor-sharp preview on QHD/FHD+ displays)
    LaunchedEffect(page.originalImagePath) {
        loadFailed = false
        val loaded = withContext(Dispatchers.IO) {
            try {
                var bmp = BitmapUtils.decodeSampledBitmap(page.originalImagePath, 2048) ?: return@withContext null
                val rotNorm = ((page.rotationDegrees % 360) + 360) % 360
                val origW = bmp.width.toFloat()
                val origH = bmp.height.toFloat()
                val unrotatedQuad = page.cropQuad?.scaledTo(bmp.width, bmp.height)

                if (rotNorm != 0) {
                    val matrix = Matrix().apply { postRotate(rotNorm.toFloat()) }
                    val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
                    if (rotated !== bmp && !bmp.isRecycled) bmp.recycle()
                    bmp = rotated
                }

                // Keep cropQuad aligned with the rotated preview bitmap
                val initialQuad = if (unrotatedQuad != null && rotNorm != 0) {
                    var q: Quadrilateral = unrotatedQuad
                    var cw = origW
                    var ch = origH
                    for (step in 0 until (rotNorm / 90)) {
                        val nw = ch
                        val nh = cw
                        q = Quadrilateral(
                            topLeft = PointF(ch - q.bottomLeft.y, q.bottomLeft.x),
                            topRight = PointF(ch - q.topLeft.y, q.topLeft.x),
                            bottomRight = PointF(ch - q.topRight.y, q.topRight.x),
                            bottomLeft = PointF(ch - q.bottomRight.y, q.bottomRight.x),
                            referenceWidth = nw.toInt().coerceAtLeast(1),
                            referenceHeight = nh.toInt().coerceAtLeast(1)
                        )
                        cw = nw
                        ch = nh
                    }
                    q
                } else {
                    unrotatedQuad ?: EdgeDetector.detectDocumentCorners(bmp)
                }
                bmp to initialQuad
            } catch (e: Throwable) {
                e.printStackTrace()
                null
            }
        }
        if (loaded != null) {
            sourceBitmap = loaded.first
            quad = loaded.second
        } else {
            loadFailed = true
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Detach reference only; avoid manual recycle() while Compose RenderThread may still draw the last frame
            sourceBitmap = null
        }
    }

    fun rotateCurrentBitmap(degrees: Int) {
        if (isProcessing) return
        val current = sourceBitmap ?: return
        val currentQuad = quad ?: return
        isProcessing = true
        scope.launch(Dispatchers.Default) {
            try {
                val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
                val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)

                val w = current.width.toFloat()
                val h = current.height.toFloat()
                val newQuad = if (degrees == 90 || degrees == -270) {
                    Quadrilateral(
                        topLeft = PointF(h - currentQuad.bottomLeft.y, currentQuad.bottomLeft.x),
                        topRight = PointF(h - currentQuad.topLeft.y, currentQuad.topLeft.x),
                        bottomRight = PointF(h - currentQuad.topRight.y, currentQuad.topRight.x),
                        bottomLeft = PointF(h - currentQuad.bottomRight.y, currentQuad.bottomRight.x),
                        referenceWidth = rotated.width,
                        referenceHeight = rotated.height
                    )
                } else {
                    Quadrilateral(
                        topLeft = PointF(currentQuad.topRight.y, w - currentQuad.topRight.x),
                        topRight = PointF(currentQuad.bottomRight.y, w - currentQuad.bottomRight.x),
                        bottomRight = PointF(currentQuad.bottomLeft.y, w - currentQuad.bottomLeft.x),
                        bottomLeft = PointF(currentQuad.topLeft.y, w - currentQuad.topLeft.x),
                        referenceWidth = rotated.width,
                        referenceHeight = rotated.height
                    )
                }

                withContext(Dispatchers.Main) {
                    // Do not manually recycle() Compose-bound bitmap while RenderThread may draw the last frame
                    sourceBitmap = rotated
                    quad = newQuad
                    rotationAngle = (rotationAngle + degrees + 360) % 360
                    isProcessing = false
                }
            } catch (e: Throwable) {
                e.printStackTrace()
                withContext(Dispatchers.Main) { isProcessing = false }
            }
        }
    }

    fun applyCropAndProceed() {
        if (isProcessing) return
        val currentQuad = quad ?: return
        isProcessing = true

        scope.launch(Dispatchers.IO) {
            try {
                // High fidelity warp: decode original at 3508px and apply matching rotation BEFORE warping!
                var fullBmp = BitmapUtils.decodeSampledBitmap(page.originalImagePath, 3508)
                var finalOriginalPath = page.originalImagePath

                if (fullBmp != null && rotationAngle % 360 != 0) {
                    val matrix = Matrix().apply { postRotate(rotationAngle.toFloat()) }
                    val rotatedFull = Bitmap.createBitmap(fullBmp, 0, 0, fullBmp.width, fullBmp.height, matrix, true)
                    if (rotatedFull !== fullBmp) {
                        fullBmp.recycle()
                        fullBmp = rotatedFull
                    }
                    // Persist rotated uncropped original so subsequent PageEditor/re-crop stays 100% aligned
                    val rotOrigFile = File(context.cacheDir, "rot_${UUID.randomUUID()}.jpg")
                    FileOutputStream(rotOrigFile).use { out ->
                        fullBmp.compress(Bitmap.CompressFormat.JPEG, 98, out)
                    }
                    finalOriginalPath = rotOrigFile.absolutePath
                }

                val targetBmp = fullBmp ?: sourceBitmap ?: throw IllegalStateException("Gagal memuat gambar sumber.")
                val warped = PerspectiveTransform.warp(targetBmp, currentQuad, 3508)
                val procFile = File(context.cacheDir, "crop_${UUID.randomUUID()}.jpg")
                FileOutputStream(procFile).use { out ->
                    warped.compress(Bitmap.CompressFormat.JPEG, 98, out)
                }

                if (warped !== targetBmp && !warped.isRecycled) {
                    warped.recycle()
                }
                if (fullBmp != null && fullBmp !== sourceBitmap && !fullBmp.isRecycled) {
                    fullBmp.recycle()
                }

                val updatedPage = page.copy(
                    originalImagePath = finalOriginalPath,
                    processedImagePath = procFile.absolutePath,
                    cropQuad = currentQuad,
                    rotationDegrees = 0
                )

                withContext(Dispatchers.Main) {
                    isProcessing = false
                    onCropConfirmed(updatedPage)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    isProcessing = false
                    Toast.makeText(context, "Gagal meratakan dokumen: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF10151C))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Navigation Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
            ) {
                Icon(
                    imageVector = AppIcons.ArrowBack,
                    contentDescription = "Kembali",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = "Sesuaikan Batas Pemotongan",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Box(modifier = Modifier.size(48.dp))
        }

        // Center Interactive Crop Area
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = sourceBitmap

            if (bmp != null) {
                val boxWidthPx = constraints.maxWidth.toFloat()
                val boxHeightPx = constraints.maxHeight.toFloat()

                val bmpAspect = bmp.width.toFloat() / bmp.height.toFloat()
                val boxAspect = boxWidthPx / boxHeightPx

                val (drawnW, drawnH) = if (bmpAspect > boxAspect) {
                    Pair(boxWidthPx, boxWidthPx / bmpAspect)
                } else {
                    Pair(boxHeightPx * bmpAspect, boxHeightPx)
                }

                val leftOffset = (boxWidthPx - drawnW) / 2f
                val topOffset = (boxHeightPx - drawnH) / 2f

                // Coordinate Mapping Helpers
                fun imgToScreen(p: PointF): Offset {
                    val sx = leftOffset + (p.x / bmp.width) * drawnW
                    val sy = topOffset + (p.y / bmp.height) * drawnH
                    return Offset(sx, sy)
                }

                fun screenToImg(pos: Offset): PointF {
                    val ix = ((pos.x - leftOffset) / drawnW) * bmp.width
                    val iy = ((pos.y - topOffset) / drawnH) * bmp.height
                    return PointF(
                        ix.coerceIn(0f, bmp.width.toFloat()),
                        iy.coerceIn(0f, bmp.height.toFloat())
                    )
                }

                val touchSlopPx = with(density) { 48.dp.toPx() }

                // Cache ImageBitmap once per sourceBitmap instance
                val imageBitmap = remember(bmp) { bmp.asImageBitmap() }

                // Pre-allocated paths for zero allocation drawing (Zero GC pressure)
                val vignettePath = remember { Path() }
                val contourPath = remember { Path() }
                val loupePath = remember { Path() }

                // Mutable state holder for gesture detector so it never captures stale state or causes recomposition
                val currentQuadState by rememberUpdatedState(quad)

                Box(modifier = Modifier.fillMaxSize()) {
                    // LAYER 1: Hardware-Accelerated Static Image Display (Zero Recomposition during drag!)
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "Dokumen",
                        modifier = Modifier
                            .offset { IntOffset(leftOffset.roundToInt(), topOffset.roundToInt()) }
                            .size(
                                width = with(density) { drawnW.toDp() },
                                height = with(density) { drawnH.toDp() }
                            )
                    )

                    // LAYER 2: 120 FPS Interactive Vector Crop Overlay Canvas
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(bmp, drawnW, drawnH, leftOffset, topOffset) {
                                detectDragGestures(
                                    onDragStart = { startPos ->
                                        fun dist(a: Offset, b: Offset) = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()

                                        val curQ = currentQuadState ?: return@detectDragGestures
                                        val curTl = imgToScreen(curQ.topLeft)
                                        val curTr = imgToScreen(curQ.topRight)
                                        val curBr = imgToScreen(curQ.bottomRight)
                                        val curBl = imgToScreen(curQ.bottomLeft)

                                        // Corner handles have priority
                                        val corners = listOf(
                                            Pair(DragHandle.TOP_LEFT, dist(startPos, curTl)),
                                            Pair(DragHandle.TOP_RIGHT, dist(startPos, curTr)),
                                            Pair(DragHandle.BOTTOM_RIGHT, dist(startPos, curBr)),
                                            Pair(DragHandle.BOTTOM_LEFT, dist(startPos, curBl))
                                        )
                                        val closestCorner = corners.minByOrNull { it.second }

                                        if (closestCorner != null && closestCorner.second < touchSlopPx) {
                                            activeHandle = closestCorner.first
                                        } else {
                                            // Edge midpoint handles
                                            val curTopMid = Offset((curTl.x + curTr.x) / 2f, (curTl.y + curTr.y) / 2f)
                                            val curRightMid = Offset((curTr.x + curBr.x) / 2f, (curTr.y + curBr.y) / 2f)
                                            val curBottomMid = Offset((curBl.x + curBr.x) / 2f, (curBl.y + curBr.y) / 2f)
                                            val curLeftMid = Offset((curTl.x + curBl.x) / 2f, (curTl.y + curBl.y) / 2f)

                                            val edges = listOf(
                                                Pair(DragHandle.TOP_EDGE, dist(startPos, curTopMid)),
                                                Pair(DragHandle.RIGHT_EDGE, dist(startPos, curRightMid)),
                                                Pair(DragHandle.BOTTOM_EDGE, dist(startPos, curBottomMid)),
                                                Pair(DragHandle.LEFT_EDGE, dist(startPos, curLeftMid))
                                            )
                                            val closestEdge = edges.minByOrNull { it.second }

                                            if (closestEdge != null && closestEdge.second < touchSlopPx) {
                                                activeHandle = closestEdge.first
                                            } else if (isPointInsideQuad(startPos, curTl, curTr, curBr, curBl)) {
                                                // Whole crop box translation
                                                activeHandle = DragHandle.WHOLE_BOX
                                            } else {
                                                activeHandle = DragHandle.NONE
                                            }
                                        }
                                    },
                                    onDrag = { change, dragAmount ->
                                        if (activeHandle != DragHandle.NONE) {
                                            change.consume()
                                            val curQuad = currentQuadState ?: return@detectDragGestures
                                            val deltaImgX = (dragAmount.x / drawnW) * bmp.width
                                            val deltaImgY = (dragAmount.y / drawnH) * bmp.height

                                            quad = when (activeHandle) {
                                                DragHandle.TOP_LEFT -> curQuad.copy(
                                                    topLeft = screenToImg(change.position)
                                                )
                                                DragHandle.TOP_RIGHT -> curQuad.copy(
                                                    topRight = screenToImg(change.position)
                                                )
                                                DragHandle.BOTTOM_RIGHT -> curQuad.copy(
                                                    bottomRight = screenToImg(change.position)
                                                )
                                                DragHandle.BOTTOM_LEFT -> curQuad.copy(
                                                    bottomLeft = screenToImg(change.position)
                                                )
                                                DragHandle.TOP_EDGE -> curQuad.copy(
                                                    topLeft = PointF(
                                                        curQuad.topLeft.x,
                                                        (curQuad.topLeft.y + deltaImgY).coerceIn(0f, bmp.height.toFloat())
                                                    ),
                                                    topRight = PointF(
                                                        curQuad.topRight.x,
                                                        (curQuad.topRight.y + deltaImgY).coerceIn(0f, bmp.height.toFloat())
                                                    )
                                                )
                                                DragHandle.BOTTOM_EDGE -> curQuad.copy(
                                                    bottomLeft = PointF(
                                                        curQuad.bottomLeft.x,
                                                        (curQuad.bottomLeft.y + deltaImgY).coerceIn(0f, bmp.height.toFloat())
                                                    ),
                                                    bottomRight = PointF(
                                                        curQuad.bottomRight.x,
                                                        (curQuad.bottomRight.y + deltaImgY).coerceIn(0f, bmp.height.toFloat())
                                                    )
                                                )
                                                DragHandle.LEFT_EDGE -> curQuad.copy(
                                                    topLeft = PointF(
                                                        (curQuad.topLeft.x + deltaImgX).coerceIn(0f, bmp.width.toFloat()),
                                                        curQuad.topLeft.y
                                                    ),
                                                    bottomLeft = PointF(
                                                        (curQuad.bottomLeft.x + deltaImgX).coerceIn(0f, bmp.width.toFloat()),
                                                        curQuad.bottomLeft.y
                                                    )
                                                )
                                                DragHandle.RIGHT_EDGE -> curQuad.copy(
                                                    topRight = PointF(
                                                        (curQuad.topRight.x + deltaImgX).coerceIn(0f, bmp.width.toFloat()),
                                                        curQuad.topRight.y
                                                    ),
                                                    bottomRight = PointF(
                                                        (curQuad.bottomRight.x + deltaImgX).coerceIn(0f, bmp.width.toFloat()),
                                                        curQuad.bottomRight.y
                                                    )
                                                )
                                                DragHandle.WHOLE_BOX -> {
                                                    val minX = minOf(curQuad.topLeft.x, curQuad.bottomLeft.x)
                                                    val maxX = maxOf(curQuad.topRight.x, curQuad.bottomRight.x)
                                                    val minY = minOf(curQuad.topLeft.y, curQuad.topRight.y)
                                                    val maxY = maxOf(curQuad.bottomLeft.y, curQuad.bottomRight.y)

                                                    val safeDx = deltaImgX.coerceIn(-minX, bmp.width - maxX)
                                                    val safeDy = deltaImgY.coerceIn(-minY, bmp.height - maxY)

                                                    curQuad.copy(
                                                        topLeft = PointF(curQuad.topLeft.x + safeDx, curQuad.topLeft.y + safeDy),
                                                        topRight = PointF(curQuad.topRight.x + safeDx, curQuad.topRight.y + safeDy),
                                                        bottomRight = PointF(curQuad.bottomRight.x + safeDx, curQuad.bottomRight.y + safeDy),
                                                        bottomLeft = PointF(curQuad.bottomLeft.x + safeDx, curQuad.bottomLeft.y + safeDy)
                                                    )
                                                }
                                                DragHandle.NONE -> curQuad
                                            }
                                        }
                                    },
                                    onDragEnd = { activeHandle = DragHandle.NONE },
                                    onDragCancel = { activeHandle = DragHandle.NONE }
                                )
                            }
                    ) {
                        val curQuad = quad ?: return@Canvas
                        val tlScreen = imgToScreen(curQuad.topLeft)
                        val trScreen = imgToScreen(curQuad.topRight)
                        val brScreen = imgToScreen(curQuad.bottomRight)
                        val blScreen = imgToScreen(curQuad.bottomLeft)

                        val topMidScreen = Offset((tlScreen.x + trScreen.x) / 2f, (tlScreen.y + trScreen.y) / 2f)
                        val rightMidScreen = Offset((trScreen.x + brScreen.x) / 2f, (trScreen.y + brScreen.y) / 2f)
                        val bottomMidScreen = Offset((blScreen.x + brScreen.x) / 2f, (blScreen.y + brScreen.y) / 2f)
                        val leftMidScreen = Offset((tlScreen.x + blScreen.x) / 2f, (tlScreen.y + blScreen.y) / 2f)

                        // 1. Darkened Vignette Overlay on the Cropped-Out Outer Area (Zero Stencil Overhead with EvenOdd)
                        vignettePath.reset()
                        vignettePath.fillType = PathFillType.EvenOdd
                        vignettePath.addRect(Rect(leftOffset, topOffset, leftOffset + drawnW, topOffset + drawnH))
                        vignettePath.moveTo(tlScreen.x, tlScreen.y)
                        vignettePath.lineTo(trScreen.x, trScreen.y)
                        vignettePath.lineTo(brScreen.x, brScreen.y)
                        vignettePath.lineTo(blScreen.x, blScreen.y)
                        vignettePath.close()
                        drawPath(
                            path = vignettePath,
                            color = Color.Black.copy(alpha = 0.50f)
                        )

                        // 2. Crisp Sky-Blue Document Contour Line (Zero Allocations)
                        contourPath.reset()
                        contourPath.moveTo(tlScreen.x, tlScreen.y)
                        contourPath.lineTo(trScreen.x, trScreen.y)
                        contourPath.lineTo(brScreen.x, brScreen.y)
                        contourPath.lineTo(blScreen.x, blScreen.y)
                        contourPath.close()
                        drawPath(
                            path = contourPath,
                            color = PaletteSkyBlue,
                            style = Stroke(width = 2.5f.dp.toPx())
                        )

                        // Helper to draw clean circular handles
                        fun drawHandleCircle(center: Offset, isCorner: Boolean, isHot: Boolean) {
                            val outerR = if (isCorner) 13.dp.toPx() else 9.5f.dp.toPx()
                            val innerR = if (isCorner) 5.5f.dp.toPx() else 4.dp.toPx()

                            // Outer glowing halo
                            drawCircle(
                                color = if (isHot) Color(0xFFEAF3F9) else PaletteSkyBlue,
                                radius = if (isHot) outerR * 1.25f else outerR,
                                center = center
                            )
                            // Inner white core
                            drawCircle(
                                color = if (isHot) PaletteTeal else Color.White,
                                radius = innerR,
                                center = center
                            )
                        }

                        // 3. Draw 4 Corner Handles
                        drawHandleCircle(tlScreen, true, activeHandle == DragHandle.TOP_LEFT)
                        drawHandleCircle(trScreen, true, activeHandle == DragHandle.TOP_RIGHT)
                        drawHandleCircle(brScreen, true, activeHandle == DragHandle.BOTTOM_RIGHT)
                        drawHandleCircle(blScreen, true, activeHandle == DragHandle.BOTTOM_LEFT)

                        // 4. Draw 4 Edge Midpoint Handles
                        drawHandleCircle(topMidScreen, false, activeHandle == DragHandle.TOP_EDGE)
                        drawHandleCircle(rightMidScreen, false, activeHandle == DragHandle.RIGHT_EDGE)
                        drawHandleCircle(bottomMidScreen, false, activeHandle == DragHandle.BOTTOM_EDGE)
                        drawHandleCircle(leftMidScreen, false, activeHandle == DragHandle.LEFT_EDGE)

                        // 5. CamScanner Precision Magnifier Loupe (2.5x Zoom) when adjusting a corner
                        if (activeHandle in setOf(DragHandle.TOP_LEFT, DragHandle.TOP_RIGHT, DragHandle.BOTTOM_LEFT, DragHandle.BOTTOM_RIGHT)) {
                            val activePt = when (activeHandle) {
                                DragHandle.TOP_LEFT -> curQuad.topLeft
                                DragHandle.TOP_RIGHT -> curQuad.topRight
                                DragHandle.BOTTOM_RIGHT -> curQuad.bottomRight
                                DragHandle.BOTTOM_LEFT -> curQuad.bottomLeft
                                else -> null
                            }
                            if (activePt != null) {
                                val isLeft = activeHandle == DragHandle.TOP_LEFT || activeHandle == DragHandle.BOTTOM_LEFT
                                val loupeRadius = 46.dp.toPx()
                                val loupeCenter = if (isLeft) {
                                    Offset(boxWidthPx - loupeRadius - 16.dp.toPx(), loupeRadius + 16.dp.toPx())
                                } else {
                                    Offset(loupeRadius + 16.dp.toPx(), loupeRadius + 16.dp.toPx())
                                }

                                loupePath.reset()
                                loupePath.addOval(Rect(loupeCenter, loupeRadius))

                                clipPath(loupePath) {
                                    val zoom = 2.4f
                                    val srcW = (loupeRadius * 2 / zoom) * (bmp.width / drawnW)
                                    val srcH = (loupeRadius * 2 / zoom) * (bmp.height / drawnH)
                                    val srcLeft = (activePt.x - srcW / 2).coerceIn(0f, (bmp.width - srcW).coerceAtLeast(0f))
                                    val srcTop = (activePt.y - srcH / 2).coerceIn(0f, (bmp.height - srcH).coerceAtLeast(0f))

                                    drawImage(
                                        image = imageBitmap,
                                        srcOffset = IntOffset(srcLeft.roundToInt(), srcTop.roundToInt()),
                                        srcSize = IntSize(srcW.roundToInt().coerceAtLeast(1), srcH.roundToInt().coerceAtLeast(1)),
                                        dstOffset = IntOffset((loupeCenter.x - loupeRadius).roundToInt(), (loupeCenter.y - loupeRadius).roundToInt()),
                                        dstSize = IntSize((loupeRadius * 2).roundToInt(), (loupeRadius * 2).roundToInt())
                                    )

                                    // Precision Crosshair
                                    drawLine(
                                        color = PaletteSkyBlue,
                                        start = Offset(loupeCenter.x - 14.dp.toPx(), loupeCenter.y),
                                        end = Offset(loupeCenter.x + 14.dp.toPx(), loupeCenter.y),
                                        strokeWidth = 2.dp.toPx()
                                    )
                                    drawLine(
                                        color = PaletteSkyBlue,
                                        start = Offset(loupeCenter.x, loupeCenter.y - 14.dp.toPx()),
                                        end = Offset(loupeCenter.x, loupeCenter.y + 14.dp.toPx()),
                                        strokeWidth = 2.dp.toPx()
                                    )
                                }

                                // Outer Loupe Rim
                                drawCircle(
                                    color = Color.White,
                                    radius = loupeRadius,
                                    center = loupeCenter,
                                    style = Stroke(width = 3.dp.toPx())
                                )
                                drawCircle(
                                    color = PaletteSkyBlue,
                                    radius = loupeRadius + 1.5f.dp.toPx(),
                                    center = loupeCenter,
                                    style = Stroke(width = 1.5f.dp.toPx())
                                )
                            }
                        }
                    }
                }
            } else if (loadFailed) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(
                        text = "Gagal memuat gambar untuk dipotong.",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = onNavigateBack,
                        colors = ButtonDefaults.buttonColors(containerColor = PaletteTeal),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Kembali", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                CircularProgressIndicator(color = PaletteSkyBlue)
            }
        }

        // ==================== BOTTOM CONTROLS ====================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1A2533))
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Action 1: Putar Kiri
            CropActionButton(
                icon = AppIcons.RotateLeft,
                label = "Kiri",
                onClick = { rotateCurrentBitmap(-90) }
            )

            // Action 2: Putar Kanan
            CropActionButton(
                icon = AppIcons.RotateRight,
                label = "Kanan",
                onClick = { rotateCurrentBitmap(90) }
            )

            // Action 3: Tanpa Pangkas (Full Image)
            CropActionButton(
                icon = AppIcons.Fullscreen,
                label = "Penuh",
                onClick = {
                    val b = sourceBitmap ?: return@CropActionButton
                    quad = Quadrilateral(
                        topLeft = PointF(0f, 0f),
                        topRight = PointF(b.width.toFloat(), 0f),
                        bottomRight = PointF(b.width.toFloat(), b.height.toFloat()),
                        bottomLeft = PointF(0f, b.height.toFloat()),
                        referenceWidth = b.width,
                        referenceHeight = b.height
                    )
                    Toast.makeText(context, "Batas pemotongan diperluas penuh", Toast.LENGTH_SHORT).show()
                }
            )

            // Action 4: Berikutnya >
            Button(
                onClick = { applyCropAndProceed() },
                enabled = !isProcessing && sourceBitmap != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PaletteTeal,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.height(46.dp)
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Memotong…", fontWeight = FontWeight.Bold, color = Color.White)
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Berikutnya",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = Color.White
                        )
                        Icon(
                            imageVector = AppIcons.ArrowForward,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun isPointInsideQuad(p: Offset, p1: Offset, p2: Offset, p3: Offset, p4: Offset): Boolean {
    fun crossProduct(a: Offset, b: Offset, c: Offset): Float {
        return (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
    }
    val cp1 = crossProduct(p1, p2, p)
    val cp2 = crossProduct(p2, p3, p)
    val cp3 = crossProduct(p3, p4, p)
    val cp4 = crossProduct(p4, p1, p)
    val hasNeg = (cp1 < 0) || (cp2 < 0) || (cp3 < 0) || (cp4 < 0)
    val hasPos = (cp1 > 0) || (cp2 > 0) || (cp3 > 0) || (cp4 > 0)
    return !(hasNeg && hasPos)
}

@Composable
private fun CropActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1.0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "cropBtnScale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = PaletteSkyBlue)
            ) { onClick() }
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 38.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(if (isPressed) Color(0xFF374D63) else Color(0xFF26374A))
                .border(
                    width = 1.dp,
                    color = if (isPressed) PaletteSkyBlue.copy(alpha = 0.7f) else Color(0xFF384F66).copy(alpha = 0.6f),
                    shape = RoundedCornerShape(13.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = PaletteBeige,
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            color = PaletteSkyBlue,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    }
}
