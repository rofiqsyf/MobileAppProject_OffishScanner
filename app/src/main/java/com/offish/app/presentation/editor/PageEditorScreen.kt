package com.offish.app.presentation.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.offish.app.domain.model.Quadrilateral
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import com.offish.app.presentation.components.AppIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.data.repository.PresetRepository
import com.offish.app.domain.model.DenoiseLevel
import com.offish.app.domain.model.DocumentPage
import com.offish.app.domain.model.FilterSettings
import com.offish.app.domain.model.FilterType
import com.offish.app.engine.cv.EdgeDetector
import com.offish.app.engine.cv.HistogramAnalyzer
import com.offish.app.engine.cv.ImageFilters
import com.offish.app.engine.cv.PerspectiveTransform
import com.offish.app.engine.ocr.OcrEngine
import com.offish.app.presentation.theme.PaletteNavy
import com.offish.app.presentation.theme.PaletteNavyDark
import com.offish.app.presentation.theme.PaletteNavySurfaceDark
import com.offish.app.presentation.theme.PaletteSkyBlue
import com.offish.app.presentation.theme.PaletteTeal
import com.offish.app.presentation.theme.PaletteTealDark
import com.offish.app.util.BitmapUtils
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageEditorScreen(
    initialPages: List<DocumentPage>,
    presetRepository: PresetRepository? = null,
    onNavigateBack: () -> Unit,
    onOpenCrop: ((DocumentPage) -> Unit)? = null,
    onPagesChanged: ((List<DocumentPage>) -> Unit)? = null,
    onProceedToExport: (List<DocumentPage>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val pages = remember { mutableStateListOf<DocumentPage>().apply { addAll(initialPages) } }
    var selectedPageIndex by remember { mutableIntStateOf(0) }

    // Keep editor synced when returning from CropScreen with updated quad/rotation
    LaunchedEffect(initialPages) {
        if (initialPages.isNotEmpty()) {
            val byId = initialPages.associateBy { it.id }
            var changed = false
            for (i in pages.indices) {
                val updated = byId[pages[i].id]
                if (updated != null && updated != pages[i]) {
                    pages[i] = updated
                    changed = true
                }
            }
            if (!changed && pages.isEmpty()) {
                pages.addAll(initialPages)
            }
        }
    }

    val allPresetsState = presetRepository?.presets?.collectAsState()
    val customPresets = remember(allPresetsState?.value) {
        allPresetsState?.value?.filter { it.isCustom }.orEmpty()
    }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }
    var ocrErrorText by remember { mutableStateOf<String?>(null) }

    // Fast In-Memory Preview Architecture: eliminates frame drops and lag
    var cachedBaseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var currentPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var originalBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isHoldingCompare by remember { mutableStateOf(false) }
    var isProcessingFilter by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }

    var smartSuggestion by remember { mutableStateOf<String?>(null) }
    var smartSuggestionType by remember { mutableStateOf<FilterType?>(null) }
    var showAdjustSheet by remember { mutableStateOf(false) }
    var showCropDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showOcrSheet by remember { mutableStateOf(false) }
    var ocrResultText by remember { mutableStateOf<String?>(null) }
    var isOcrRunning by remember { mutableStateOf(false) }

    var filterJob by remember { mutableStateOf<Job?>(null) }

    val activePage = pages.getOrNull(selectedPageIndex)

    fun updateActivePage(transform: (DocumentPage) -> DocumentPage) {
        val idx = selectedPageIndex
        val current = pages.getOrNull(idx) ?: return
        pages[idx] = transform(current)
    }

    fun movePage(fromIdx: Int, toIdx: Int) {
        if (fromIdx !in pages.indices || toIdx !in pages.indices || fromIdx == toIdx) return
        val item = pages.removeAt(fromIdx)
        pages.add(toIdx, item)
        for (i in pages.indices) {
            pages[i] = pages[i].copy(pageNumber = i + 1)
        }
        selectedPageIndex = toIdx
    }

    // Gallery Picker running safely on Dispatchers.IO with double-tap & OOM protection
    var isAddingPages by remember { mutableStateOf(false) }
    val addPageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty() && !isAddingPages) {
            isAddingPages = true
            val baseNum = pages.size + 1
            scope.launch(Dispatchers.IO) {
                val added = mutableListOf<DocumentPage>()
                for ((idx, uri) in uris.withIndex()) {
                    try {
                        val tempFile = BitmapUtils.importUriToCacheFile(context, uri, 3508)
                        if (tempFile != null) {
                            added.add(
                                DocumentPage(
                                    id = UUID.randomUUID().toString(),
                                    pageNumber = baseNum + idx,
                                    originalImagePath = tempFile.absolutePath,
                                    processedImagePath = tempFile.absolutePath,
                                    cropQuad = null,
                                    filterSettings = FilterSettings.defaultFor(FilterType.ORIGINAL)
                                )
                            )
                        }
                    } catch (e: Throwable) {
                        e.printStackTrace()
                    }
                }
                withContext(Dispatchers.Main) {
                    isAddingPages = false
                    if (added.isNotEmpty()) {
                        pages.addAll(added)
                        selectedPageIndex = pages.lastIndex
                    } else {
                        Toast.makeText(context, "Gagal menambahkan halaman gambar.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // Function to apply filters on the cached in-memory base bitmap with optional debounce for sliders
    fun applyCurrentFilter(overrideSettings: FilterSettings? = null, debounceMs: Long = 0L) {
        val base = cachedBaseBitmap ?: return
        val settings = overrideSettings ?: pages.getOrNull(selectedPageIndex)?.filterSettings ?: return

        filterJob?.cancel()
        filterJob = scope.launch(Dispatchers.Default) {
            if (debounceMs > 0L) delay(debounceMs)
            withContext(Dispatchers.Main) { isProcessingFilter = true }
            try {
                if (base.isRecycled) {
                    withContext(Dispatchers.Main) { isProcessingFilter = false }
                    return@launch
                }
                val filtered = ImageFilters.applyFilters(base, settings)
                withContext(Dispatchers.Main) {
                    // Never manually recycle() Compose-bound bitmaps while RenderThread may still draw the last frame
                    currentPreviewBitmap = filtered
                    isProcessingFilter = false
                }
            } catch (e: Throwable) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    isProcessingFilter = false
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            filterJob?.cancel()
            currentPreviewBitmap = null
            cachedBaseBitmap = null
            originalBitmap = null
        }
    }

    // Load base cropped & rotated image directly inside LaunchedEffect so page switches auto-cancel stale work
    LaunchedEffect(activePage?.id, activePage?.originalImagePath, activePage?.cropQuad, activePage?.rotationDegrees) {
        val page = activePage ?: return@LaunchedEffect
        isProcessingFilter = true
        val loaded = withContext(Dispatchers.IO) {
            try {
                val raw = BitmapUtils.decodeSampledBitmap(page.originalImagePath, 1920) ?: return@withContext null
                val quad = page.cropQuad
                val warped = if (quad != null) {
                    val w = PerspectiveTransform.warp(raw, quad, 1920)
                    if (w !== raw && !raw.isRecycled) raw.recycle()
                    w
                } else raw

                val rotated = if (page.rotationDegrees % 360 != 0) {
                    val matrix = Matrix().apply { postRotate(page.rotationDegrees.toFloat()) }
                    val rot = Bitmap.createBitmap(warped, 0, 0, warped.width, warped.height, matrix, true)
                    if (rot !== warped && !warped.isRecycled) warped.recycle()
                    rot
                } else warped

                val suggestion = HistogramAnalyzer.analyzeAndSuggest(rotated)
                rotated to suggestion
            } catch (e: Throwable) {
                e.printStackTrace()
                try {
                    val fallbackRaw = BitmapUtils.decodeSampledBitmap(page.originalImagePath, 1280) ?: return@withContext null
                    fallbackRaw to HistogramAnalyzer.analyzeAndSuggest(fallbackRaw)
                } catch (_: Throwable) {
                    null
                }
            }
        }

        if (loaded != null) {
            val (rotated, suggestion) = loaded
            // Detach cleanly without manual recycle() while Compose RenderThread may still draw the last frame
            cachedBaseBitmap = rotated
            originalBitmap = rotated
            smartSuggestion = suggestion.reason
            smartSuggestionType = suggestion.recommendedFilter
            applyCurrentFilter(page.filterSettings)
        } else {
            isProcessingFilter = false
            Toast.makeText(context, "Gagal memuat pratinjau halaman.", Toast.LENGTH_SHORT).show()
        }
    }

    // Prepare full resolution files for export using an immutable snapshot off the Main thread
    fun startExport() {
        if (isExporting) return
        isExporting = true
        val snapshot = pages.map { it.copy() }
        scope.launch(Dispatchers.IO) {
            val updated = snapshot.map { p ->
                try {
                    val raw = BitmapUtils.decodeSampledBitmap(p.originalImagePath, 3508)
                        ?: return@map p
                    val cropQ = p.cropQuad
                    val warped = if (cropQ != null) {
                        val w = PerspectiveTransform.warp(raw, cropQ, 3508)
                        if (w !== raw && !raw.isRecycled) raw.recycle()
                        w
                    } else raw

                    val rotated = if (p.rotationDegrees != 0) {
                        val matrix = Matrix().apply { postRotate(p.rotationDegrees.toFloat()) }
                        val rot = Bitmap.createBitmap(warped, 0, 0, warped.width, warped.height, matrix, true)
                        if (rot !== warped && !warped.isRecycled) warped.recycle()
                        rot
                    } else warped

                    val filtered = ImageFilters.applyFilters(rotated, p.filterSettings)
                    val procFile = File(context.cacheDir, "export_${p.id}.jpg")
                    FileOutputStream(procFile).use { out ->
                        filtered.compress(Bitmap.CompressFormat.JPEG, 98, out)
                    }
                    if (filtered !== rotated && !filtered.isRecycled) filtered.recycle()
                    if (!rotated.isRecycled) rotated.recycle()
                    p.copy(processedImagePath = procFile.absolutePath)
                } catch (e: Throwable) {
                    e.printStackTrace()
                    p
                }
            }

            withContext(Dispatchers.Main) {
                isExporting = false
                onProceedToExport(updated)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Halaman ${selectedPageIndex + 1} dari ${pages.size}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (isProcessingFilter) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    if (pages.size > 1) {
                        IconButton(onClick = { showDeleteConfirmDialog = true }) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = AppIcons.Delete,
                                    contentDescription = "Hapus Halaman",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                    Button(
                        onClick = { startExport() },
                        enabled = !isExporting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isExporting) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("  Menyiapkan…")
                        } else {
                            Icon(AppIcons.ExportPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Ekspor", fontWeight = FontWeight.Bold)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF2F4156))
        ) {
            // Page Thumbnails Strip (Top) with real previews & reorder support
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1E2B3A))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(pages.size, key = { pages[it].id }) { idx ->
                        val pItem = pages[idx]
                        val isSelected = idx == selectedPageIndex
                        val thumbPath = pItem.processedImagePath ?: pItem.originalImagePath
                        var thumbBmp by remember(pItem.id, thumbPath) { mutableStateOf<Bitmap?>(null) }

                        LaunchedEffect(pItem.id, thumbPath) {
                            thumbBmp = withContext(Dispatchers.IO) {
                                BitmapUtils.decodeSampledBitmap(thumbPath, 140)
                            }
                        }
                        DisposableEffect(pItem.id, thumbPath) {
                            onDispose {
                                // Detach reference only; never manually recycle() while RenderThread may still draw it
                                thumbBmp = null
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(width = 52.dp, height = 66.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) PaletteSkyBlue else PaletteTeal.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { selectedPageIndex = idx }
                                .background(PaletteNavy),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = thumbBmp
                            if (bmp != null && !bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Hal ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.6f))
                                    .padding(vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${idx + 1}",
                                    color = if (isSelected) PaletteSkyBlue else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }

                    // Add Page quick button
                    item(key = "add_page_btn") {
                        Column(
                            modifier = Modifier
                                .size(width = 52.dp, height = 66.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, PaletteSkyBlue.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .clickable { addPageLauncher.launch("image/*") }
                                .background(PaletteSkyBlue.copy(alpha = 0.14f)),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                AppIcons.AddAPhoto,
                                contentDescription = "Tambah Halaman",
                                tint = PaletteSkyBlue,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                "Tambah",
                                color = PaletteSkyBlue,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (pages.size > 1) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 6.dp)
                    ) {
                        IconButton(
                            onClick = { movePage(selectedPageIndex, selectedPageIndex - 1) },
                            enabled = selectedPageIndex > 0,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(PaletteNavy.copy(alpha = 0.7f))
                        ) {
                            Icon(
                                AppIcons.ChevronLeft,
                                contentDescription = "Geser Kiri",
                                tint = if (selectedPageIndex > 0) PaletteSkyBlue else PaletteTeal.copy(alpha = 0.4f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { movePage(selectedPageIndex, selectedPageIndex + 1) },
                            enabled = selectedPageIndex < pages.lastIndex,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(PaletteNavy.copy(alpha = 0.7f))
                        ) {
                            Icon(
                                AppIcons.ChevronRight,
                                contentDescription = "Geser Kanan",
                                tint = if (selectedPageIndex < pages.lastIndex) PaletteSkyBlue else PaletteTeal.copy(alpha = 0.4f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Smart Filter Suggestion Banner (Harmonized Navy/Teal Studio Tone)
            val suggestionMsg = smartSuggestion
            val suggestedType = smartSuggestionType
            if (suggestionMsg != null) {
                val canApplySuggested = suggestedType != null && activePage?.filterSettings?.filterType != suggestedType
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .then(
                            if (canApplySuggested) Modifier.clickable {
                                val newSettings = FilterSettings.defaultFor(suggestedType)
                                updateActivePage { it.copy(filterSettings = newSettings) }
                                applyCurrentFilter(newSettings)
                            } else Modifier
                        ),
                    colors = CardDefaults.cardColors(containerColor = PaletteTealDark),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            AppIcons.Lightbulb,
                            contentDescription = null,
                            tint = PaletteSkyBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = suggestionMsg,
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                        if (canApplySuggested) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(PaletteSkyBlue)
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text("Terapkan", color = PaletteNavyDark, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Main Document Image Preview Area (Center)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                val displayBmp = if (isHoldingCompare) originalBitmap else currentPreviewBitmap

                if (displayBmp != null && !displayBmp.isRecycled) {
                    Image(
                        bitmap = displayBmp.asImageBitmap(),
                        contentDescription = "Pratinjau Dokumen",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    CircularProgressIndicator(color = Color(0xFFC8D9E6))
                }

                // Press & Hold to Compare Original pill
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isHoldingCompare) PaletteTeal.copy(alpha = 0.94f) else Color.Black.copy(alpha = 0.76f))
                        .border(
                            width = 1.dp,
                            color = if (isHoldingCompare) PaletteSkyBlue else Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    isHoldingCompare = true
                                    tryAwaitRelease()
                                    isHoldingCompare = false
                                }
                            )
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = if (isHoldingCompare) AppIcons.Visibility else AppIcons.CompareSplit,
                            contentDescription = null,
                            tint = if (isHoldingCompare) Color.White else PaletteSkyBlue,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = if (isHoldingCompare) "Menampilkan Foto Asli" else "Tahan untuk Bandingkan",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Bottom Filter Carousel & Action Bar Container (Unified Dark Studio Chrome, single nav bar inset)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PaletteNavySurfaceDark)
            ) {
                // Filter Preset Horizontal Strip (System + Custom Presets)
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(FilterType.entries) { fType ->
                        val isSelected = activePage?.filterSettings?.filterType == fType

                        val (filterIcon, filterGradient) = when (fType) {
                            FilterType.ORIGINAL -> Pair(AppIcons.FilterOriginal, listOf(Color(0xFF566B7D), Color(0xFF3E5263)))
                            FilterType.AUTO_ENHANCE -> Pair(AppIcons.FilterAuto, listOf(PaletteNavy, PaletteTeal))
                            FilterType.CLEAR_TEXT -> Pair(AppIcons.FilterClear, listOf(Color(0xFF2E6B62), Color(0xFF45877C)))
                            FilterType.GRAYSCALE -> Pair(AppIcons.FilterGrayscale, listOf(Color(0xFF3D4B59), Color(0xFF24303B)))
                            FilterType.MAGIC_COLOR -> Pair(AppIcons.FilterMagic, listOf(Color(0xFF5B5580), Color(0xFF7B73A3)))
                            FilterType.WHITEBOARD -> Pair(AppIcons.FilterWhiteboard, listOf(Color(0xFF34647E), Color(0xFF5488A3)))
                            FilterType.HANDWRITING -> Pair(AppIcons.FilterHandwriting, listOf(Color(0xFF7C5941), Color(0xFF9E7559)))
                            FilterType.SHARPEN -> Pair(AppIcons.FilterSharpen, listOf(Color(0xFF826639), Color(0xFFA6854E)))
                        }

                        val interactionSource = remember { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()
                        val scale by animateFloatAsState(
                            targetValue = if (isPressed) 0.90f else 1.0f,
                            animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
                            label = "filterScale"
                        )

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .scale(scale)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null
                                ) {
                                    val newType = if (isSelected && fType != FilterType.ORIGINAL) {
                                        FilterType.ORIGINAL
                                    } else {
                                        fType
                                    }
                                    val newSettings = FilterSettings.defaultFor(newType)
                                    updateActivePage { it.copy(filterSettings = newSettings) }
                                    applyCurrentFilter(newSettings)
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(Brush.linearGradient(filterGradient))
                                    .border(
                                        width = if (isSelected) 2.2.dp else 1.dp,
                                        color = if (isSelected) PaletteSkyBlue else Color.White.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(15.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    filterIcon,
                                    contentDescription = fType.displayName,
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(17.dp)
                                            .background(PaletteSkyBlue, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            AppIcons.Check,
                                            contentDescription = null,
                                            tint = PaletteNavyDark,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = fType.displayName,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) PaletteSkyBlue else Color.White.copy(alpha = 0.80f),
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                    }

                    // User's Custom Saved Presets
                    items(customPresets, key = { it.id }) { preset ->
                        val isSelected = activePage?.filterSettings == preset.settings
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                updateActivePage { it.copy(filterSettings = preset.settings) }
                                applyCurrentFilter(preset.settings)
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(Brush.linearGradient(listOf(PaletteTealDark, PaletteTeal)))
                                    .border(
                                        width = if (isSelected) 2.2.dp else 1.dp,
                                        color = if (isSelected) PaletteSkyBlue else PaletteSkyBlue.copy(alpha = 0.35f),
                                        shape = RoundedCornerShape(15.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    AppIcons.SavePreset,
                                    contentDescription = preset.name,
                                    tint = PaletteSkyBlue,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                            Text(
                                text = preset.name.take(10),
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) PaletteSkyBlue else Color.White.copy(alpha = 0.80f),
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                    }
                }

                // Symmetrical Bottom Navigation Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PaletteNavyDark)
                ) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f), thickness = 1.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1. Potong (Interactive Adjust Crop)
                        EditorNavButton(
                            modifier = Modifier.weight(1f),
                            icon = AppIcons.Crop,
                            label = "Potong",
                            onClick = {
                                if (onOpenCrop != null && activePage != null) {
                                    onPagesChanged?.invoke(pages.toList())
                                    onOpenCrop(activePage)
                                } else {
                                    showCropDialog = true
                                }
                            }
                        )

                        // 2. Putar (Rotate 90°)
                        EditorNavButton(
                            modifier = Modifier.weight(1f),
                            icon = AppIcons.RotateRight,
                            label = "Putar",
                            onClick = {
                                updateActivePage { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) }
                            }
                        )

                        // 3. Atur (Fine Tuning Sliders + Save Preset)
                        EditorNavButton(
                            modifier = Modifier.weight(1f),
                            icon = AppIcons.Tune,
                            label = "Atur",
                            onClick = { showAdjustSheet = true }
                        )

                        // 4. Baca Teks (Safe Copy OCR)
                        EditorNavButton(
                            modifier = Modifier.weight(1f),
                            icon = AppIcons.OcrScan,
                            label = "Baca Teks",
                            onClick = {
                                val snapshot = currentPreviewBitmap?.takeIf { !it.isRecycled }?.let {
                                    try { it.copy(Bitmap.Config.ARGB_8888, false) } catch (_: Exception) { null }
                                }
                                showOcrSheet = true
                                isOcrRunning = true
                                ocrResultText = null
                                ocrErrorText = null
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        if (snapshot != null) {
                                            val text = OcrEngine.recognizeText(snapshot)
                                            withContext(Dispatchers.Main) {
                                                if (text.isNotBlank()) {
                                                    updateActivePage { it.copy(ocrText = text) }
                                                    ocrResultText = text
                                                    ocrErrorText = null
                                                } else {
                                                    ocrResultText = null
                                                    ocrErrorText = "Tidak ditemukan teks terbaca pada halaman ini."
                                                }
                                                isOcrRunning = false
                                            }
                                        } else {
                                            withContext(Dispatchers.Main) {
                                                ocrResultText = null
                                                ocrErrorText = "Gambar belum siap untuk diproses OCR."
                                                isOcrRunning = false
                                            }
                                        }
                                    } finally {
                                        if (snapshot != null && !snapshot.isRecycled) snapshot.recycle()
                                    }
                                }
                            }
                        )

                        // 5. Tambah (Add Page)
                        EditorNavButton(
                            modifier = Modifier.weight(1f),
                            icon = AppIcons.AddAPhoto,
                            label = "Tambah",
                            onClick = { addPageLauncher.launch("image/*") }
                        )
                    }
                }
            }
        }

        // Interactive Crop & Perspective Adjustment Dialog
        if (showCropDialog && activePage != null) {
            val page = activePage
            AlertDialog(
                onDismissRequest = { showCropDialog = false },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(AppIcons.Crop, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Potong & Ratakan Dokumen", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Pilih mode pemotongan perspektif untuk halaman ini:",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Option 1: Deteksi Otomatis AI
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch(Dispatchers.IO) {
                                        val raw = BitmapUtils.decodeSampledBitmap(page.originalImagePath, 2048)
                                        if (raw != null) {
                                            val detectedQuad = EdgeDetector.detectDocumentCorners(raw)
                                            raw.recycle()
                                            withContext(Dispatchers.Main) {
                                                updateActivePage { it.copy(cropQuad = detectedQuad) }
                                                showCropDialog = false
                                                Toast.makeText(context, "Sudut dokumen terdeteksi otomatis!", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(AppIcons.AutoDetectEdges, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Deteksi Otomatis (AI)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("Mencari 4 sudut tepi kertas secara otomatis.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        // Option 2: Format Penuh (Tanpa Potong)
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    updateActivePage { it.copy(cropQuad = null) }
                                    showCropDialog = false
                                    Toast.makeText(context, "Format penuh aktif (tanpa pemotongan)", Toast.LENGTH_SHORT).show()
                                },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(AppIcons.Fullscreen, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(21.dp))
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Format Penuh (Foto Asli)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("Menampilkan seluruh gambar tanpa perataan.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        // Option 3: Potong Rapi Standar (Margin 3%)
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val w = originalBitmap?.width ?: 1080
                                    val h = originalBitmap?.height ?: 1920
                                    updateActivePage { it.copy(cropQuad = Quadrilateral.defaultFor(w, h, 0.03f)) }
                                    showCropDialog = false
                                    Toast.makeText(context, "Pemotongan tepi standar diterapkan", Toast.LENGTH_SHORT).show()
                                },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(AppIcons.Crop, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Potong Rapi Standar", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("Memangkas 3% tepi luar agar terlihat presisi.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showCropDialog = false }) {
                        Text("Tutup", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        // Delete Page Confirmation Dialog
        if (showDeleteConfirmDialog && activePage != null) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirmDialog = false },
                icon = { Icon(AppIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(30.dp)) },
                title = { Text("Hapus Halaman Ini?", fontWeight = FontWeight.Bold, fontSize = 18.sp) },
                text = {
                    Text(
                        "Halaman ${selectedPageIndex + 1} dari ${pages.size} akan dihapus dari dokumen ini.",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (pages.size > 1 && selectedPageIndex in pages.indices) {
                                pages.removeAt(selectedPageIndex)
                                for (i in pages.indices) {
                                    pages[i] = pages[i].copy(pageNumber = i + 1)
                                }
                                selectedPageIndex = selectedPageIndex.coerceAtMost(pages.size - 1)
                            }
                            showDeleteConfirmDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                    ) {
                        Text("Hapus", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirmDialog = false }) {
                        Text("Batal")
                    }
                }
            )
        }

        // Fine-tuning Sliders Bottom Sheet
        if (showAdjustSheet && activePage != null) {
            ModalBottomSheet(
                onDismissRequest = { showAdjustSheet = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 14.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Pengaturan Teks & Pencahayaan",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(
                            onClick = {
                                val reset = FilterSettings.defaultFor(activePage.filterSettings.filterType)
                                updateActivePage { p -> p.copy(filterSettings = reset) }
                                applyCurrentFilter(reset)
                            }
                        ) {
                            Icon(AppIcons.Reset, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Reset", fontWeight = FontWeight.Bold)
                        }
                    }

                    AdjustSliderRow(
                        icon = AppIcons.Brightness,
                        label = "Kecerahan",
                        valueText = "${activePage.filterSettings.brightness}",
                        value = activePage.filterSettings.brightness.toFloat(),
                        valueRange = -100f..100f,
                        onValueChange = {
                            val updated = activePage.filterSettings.copy(brightness = it.toInt())
                            updateActivePage { p -> p.copy(filterSettings = updated) }
                            applyCurrentFilter(updated, debounceMs = 45L)
                        }
                    )

                    AdjustSliderRow(
                        icon = AppIcons.Contrast,
                        label = "Kontras",
                        valueText = "${activePage.filterSettings.contrast}",
                        value = activePage.filterSettings.contrast.toFloat(),
                        valueRange = -100f..100f,
                        onValueChange = {
                            val updated = activePage.filterSettings.copy(contrast = it.toInt())
                            updateActivePage { p -> p.copy(filterSettings = updated) }
                            applyCurrentFilter(updated, debounceMs = 45L)
                        }
                    )

                    AdjustSliderRow(
                        icon = AppIcons.Saturation,
                        label = "Saturasi Warna",
                        valueText = "${activePage.filterSettings.saturation}",
                        value = activePage.filterSettings.saturation.toFloat(),
                        valueRange = -100f..100f,
                        onValueChange = {
                            val updated = activePage.filterSettings.copy(saturation = it.toInt())
                            updateActivePage { p -> p.copy(filterSettings = updated) }
                            applyCurrentFilter(updated, debounceMs = 45L)
                        }
                    )

                    AdjustSliderRow(
                        icon = AppIcons.Sharpness,
                        label = "Ketajaman Teks",
                        valueText = "${activePage.filterSettings.sharpness}",
                        value = activePage.filterSettings.sharpness.toFloat(),
                        valueRange = 0f..100f,
                        onValueChange = {
                            val updated = activePage.filterSettings.copy(sharpness = it.toInt())
                            updateActivePage { p -> p.copy(filterSettings = updated) }
                            applyCurrentFilter(updated, debounceMs = 45L)
                        }
                    )

                    AdjustSliderRow(
                        icon = AppIcons.ShadowRemoval,
                        label = "Hapus Bayangan",
                        valueText = "${activePage.filterSettings.shadowRemoval}%",
                        value = activePage.filterSettings.shadowRemoval.toFloat(),
                        valueRange = 0f..100f,
                        onValueChange = {
                            val updated = activePage.filterSettings.copy(shadowRemoval = it.toInt())
                            updateActivePage { p -> p.copy(filterSettings = updated) }
                            applyCurrentFilter(updated, debounceMs = 45L)
                        }
                    )

                    // Denoise Level Selector (Localized Indonesian Labels)
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    AppIcons.Denoise,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Text("Pembersih Bintik (Denoise)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DenoiseLevel.entries.forEach { level ->
                                val isSelected = activePage.filterSettings.denoiseLevel == level
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                                        .clickable {
                                            val updated = activePage.filterSettings.copy(denoiseLevel = level)
                                            updateActivePage { p -> p.copy(filterSettings = updated) }
                                            applyCurrentFilter(updated)
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        level.displayName,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (presetRepository != null) {
                            OutlinedButton(
                                onClick = {
                                    newPresetName = "Preset ${customPresets.size + 1}"
                                    showSavePresetDialog = true
                                },
                                modifier = Modifier.weight(1f).height(46.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(AppIcons.SavePreset, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Simpan Preset", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        }
                        Button(
                            onClick = { showAdjustSheet = false },
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Selesai", fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }

        // Save Custom Preset Dialog
        if (showSavePresetDialog && activePage != null && presetRepository != null) {
            AlertDialog(
                onDismissRequest = { showSavePresetDialog = false },
                title = { Text("Simpan Preset Kustom", fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(
                        value = newPresetName,
                        onValueChange = { newPresetName = it.take(28) },
                        label = { Text("Nama Preset") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val ok = presetRepository.saveCustomPreset(newPresetName.trim(), activePage.filterSettings)
                            val msg = if (ok) "Preset '${newPresetName.trim()}' berhasil disimpan!"
                            else "Maksimal 10 preset kustom atau nama kosong."
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            showSavePresetDialog = false
                        },
                        enabled = newPresetName.trim().isNotEmpty(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Simpan")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSavePresetDialog = false }) {
                        Text("Batal")
                    }
                }
            )
        }

        // OCR Result Bottom Sheet
        if (showOcrSheet) {
            ModalBottomSheet(
                onDismissRequest = { showOcrSheet = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        "Hasil Pengenalan Teks (OCR Offline)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(14.dp)
                    ) {
                        if (isOcrRunning) {
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Text("Membaca teks dari gambar…", fontSize = 13.sp)
                            }
                        } else {
                            Text(
                                text = ocrResultText ?: ocrErrorText ?: "",
                                color = if (ocrResultText != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.verticalScroll(rememberScrollState())
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                val textToCopy = ocrResultText
                                if (!textToCopy.isNullOrBlank()) {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = ClipData.newPlainText("OCR Text", textToCopy)
                                    clipboard.setPrimaryClip(clip)
                                    Toast.makeText(context, "Teks berhasil disalin ke papan klip!", Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = !isOcrRunning && !ocrResultText.isNullOrBlank(),
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Icon(AppIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Salin Teks", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = { showOcrSheet = false },
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Tutup")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun EditorNavButton(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    tint: Color = Color(0xFFF5EFEB),
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.90f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 450f),
        label = "btnScale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = Color(0xFFC8D9E6)),
                enabled = enabled
            ) { onClick() }
            .padding(vertical = 4.dp, horizontal = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 38.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(
                    if (isPressed) Color(0xFF374D63)
                    else Color(0xFF26374A)
                )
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
                tint = if (enabled) tint else Color(0xFF64748B),
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) Color(0xFFC8D9E6) else Color(0xFF64748B),
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AdjustSliderRow(
    icon: ImageVector,
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    valueText,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}
