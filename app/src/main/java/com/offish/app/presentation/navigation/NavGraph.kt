package com.offish.app.presentation.navigation

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.offish.app.SharedIncomingPayload
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.data.repository.PresetRepository
import com.offish.app.data.repository.UserPreferencesRepository
import com.offish.app.domain.model.Document
import com.offish.app.domain.model.DocumentPage
import com.offish.app.domain.model.FilterSettings
import com.offish.app.domain.model.FilterType
import com.offish.app.domain.model.ToolType
import com.offish.app.engine.ocr.OcrEngine
import com.offish.app.engine.pdf.PdfGenerator
import com.offish.app.presentation.components.OffishEmptyState
import com.offish.app.presentation.crop.CropScreen
import com.offish.app.presentation.editor.ExportBottomSheet
import com.offish.app.presentation.editor.PageEditorScreen
import com.offish.app.presentation.home.HomeScreen
import com.offish.app.presentation.library.LibraryScreen
import com.offish.app.presentation.scanner.ScannerScreen
import com.offish.app.presentation.settings.SettingsScreen
import com.offish.app.presentation.tools.CompressPdfScreen
import com.offish.app.presentation.tools.IdCardScreen
import com.offish.app.presentation.tools.MergePdfScreen
import com.offish.app.presentation.tools.SignatureScreen
import com.offish.app.presentation.tools.SplitPdfScreen
import com.offish.app.presentation.tools.WatermarkScreen
import com.offish.app.presentation.tools.WordToPdfScreen
import com.offish.app.presentation.viewer.PdfViewerScreen
import com.offish.app.util.BitmapUtils
import com.offish.app.util.FileUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun NavGraph(
    navController: NavHostController,
    documentRepository: DocumentRepository,
    presetRepository: PresetRepository,
    preferencesRepository: UserPreferencesRepository,
    scope: CoroutineScope,
    incomingPayload: SharedIncomingPayload? = null,
    onIncomingPayloadConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs by preferencesRepository.preferences.collectAsState()
    var pagesForEditor by remember { mutableStateOf<List<DocumentPage>>(emptyList()) }
    var pendingCropPage by remember { mutableStateOf<DocumentPage?>(null) }
    var isEditingFromCrop by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var pagesToExport by remember { mutableStateOf<List<DocumentPage>>(emptyList()) }
    var pendingSharedWordUri by remember { mutableStateOf<Uri?>(null) }
    var globalBusyMessage by remember { mutableStateOf<String?>(null) }

    fun importImagesAndOpenFlow(uris: List<Uri>) {
        globalBusyMessage = "Memuat ${uris.size} gambar…"
        scope.launch(Dispatchers.IO) {
            val imported = mutableListOf<DocumentPage>()
            for (uri in uris) {
                try {
                    val tempFile = BitmapUtils.importUriToCacheFile(context, uri, 3508)
                    if (tempFile != null) {
                        imported.add(
                            DocumentPage(
                                id = UUID.randomUUID().toString(),
                                pageNumber = imported.size + 1,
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
                globalBusyMessage = null
                if (imported.size == 1) {
                    pendingCropPage = imported.first()
                    isEditingFromCrop = false
                    navController.navigate(Screen.Crop.route)
                } else if (imported.size > 1) {
                    pagesForEditor = imported
                    navController.navigate(Screen.Editor.route)
                } else {
                    Toast.makeText(context, "Gagal memuat gambar terpilih.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun openPdfInOrganizer(uri: Uri) {
        globalBusyMessage = "Membuka halaman PDF untuk diatur…"
        scope.launch(Dispatchers.IO) {
            val extractedPages = mutableListOf<DocumentPage>()
            val tempPdf = FileUtils.copyUriToCache(context, uri, "organize_in")
            try {
                if (tempPdf != null && tempPdf.exists()) {
                    ParcelFileDescriptor.open(tempPdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { renderer ->
                            val maxPages = renderer.pageCount.coerceAtMost(40)
                            for (i in 0 until maxPages) {
                                val outImg = File(context.cacheDir, "org_p${i + 1}_${UUID.randomUUID().toString().take(6)}.jpg")
                                renderer.openPage(i).use { page ->
                                    val w = page.width.coerceAtLeast(1)
                                    val h = page.height.coerceAtLeast(1)
                                    val scale = minOf(200f / 72f, 2200f / maxOf(w, h).toFloat())
                                    val bmpW = (w * scale).roundToInt().coerceIn(100, 2200)
                                    val bmpH = (h * scale).roundToInt().coerceIn(100, 2200)
                                    val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                    try {
                                        bmp.eraseColor(AndroidColor.WHITE)
                                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                        FileOutputStream(outImg).use { out ->
                                            bmp.compress(Bitmap.CompressFormat.JPEG, 94, out)
                                        }
                                    } finally {
                                        if (!bmp.isRecycled) bmp.recycle()
                                    }
                                }
                                extractedPages.add(
                                    DocumentPage(
                                        id = UUID.randomUUID().toString(),
                                        pageNumber = i + 1,
                                        originalImagePath = outImg.absolutePath,
                                        processedImagePath = outImg.absolutePath,
                                        cropQuad = null,
                                        filterSettings = FilterSettings.defaultFor(FilterType.ORIGINAL)
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (e: Throwable) {
                e.printStackTrace()
            } finally {
                tempPdf?.delete()
            }

            withContext(Dispatchers.Main) {
                globalBusyMessage = null
                if (extractedPages.isNotEmpty()) {
                    pagesForEditor = extractedPages
                    navController.navigate(Screen.Editor.route)
                } else {
                    Toast.makeText(context, "Gagal membaca halaman PDF terpilih.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val directImageToPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            importImagesAndOpenFlow(uris)
        }
    }

    val organizePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            openPdfInOrganizer(uri)
        }
    }

    // Handle external "Open With / Share to Offish" Intents
    LaunchedEffect(incomingPayload?.token) {
        val payload = incomingPayload ?: return@LaunchedEffect
        val mime = payload.mimeType?.lowercase() ?: ""
        when {
            mime.startsWith("image/") -> {
                importImagesAndOpenFlow(payload.uris)
            }
            mime == "application/pdf" && payload.uris.isNotEmpty() -> {
                globalBusyMessage = "Mengimpor berkas PDF…"
                scope.launch(Dispatchers.IO) {
                    val uri = payload.uris.first()
                    var destFile: File? = null
                    try {
                        val copied = FileUtils.copyUriToCache(context, uri, "shared_pdf")
                        if (copied != null) {
                            val rawTitle = FileUtils.getFileName(context, uri)?.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "") ?: "Dokumen_Masuk"
                            val safeTitle = rawTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "Dokumen_Masuk" }
                            val target = File(context.filesDir, "documents/${safeTitle}_${UUID.randomUUID().toString().take(6)}.pdf")
                            destFile = target
                            target.parentFile?.mkdirs()
                            copied.copyTo(target, overwrite = true)
                            copied.delete()
                            val pageCount = FileUtils.getPdfPageCount(target)
                            if (pageCount <= 0) {
                                target.delete()
                                withContext(Dispatchers.Main) {
                                    globalBusyMessage = null
                                    Toast.makeText(context, "Berkas PDF rusak atau terenkripsi.", Toast.LENGTH_LONG).show()
                                }
                            } else {
                                val doc = Document(
                                    id = UUID.randomUUID().toString(),
                                    title = safeTitle,
                                    pdfPath = target.absolutePath,
                                    thumbnailPath = null,
                                    pageCount = pageCount,
                                    fileSize = target.length(),
                                    createdAt = System.currentTimeMillis(),
                                    updatedAt = System.currentTimeMillis(),
                                    tags = listOf("Impor")
                                )
                                documentRepository.saveDocument(doc)
                                withContext(Dispatchers.Main) {
                                    globalBusyMessage = null
                                    navController.navigate(Screen.Viewer.createRoute(doc.id))
                                }
                            }
                        } else {
                            withContext(Dispatchers.Main) {
                                globalBusyMessage = null
                                Toast.makeText(context, "Gagal membaca berkas PDF yang dibagikan.", Toast.LENGTH_LONG).show()
                            }
                        }
                    } catch (e: Throwable) {
                        destFile?.delete()
                        e.printStackTrace()
                        withContext(Dispatchers.Main) {
                            globalBusyMessage = null
                            Toast.makeText(context, "Gagal mengimpor PDF: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            mime.contains("word") || mime.contains("document") -> {
                pendingSharedWordUri = payload.uris.firstOrNull()
                navController.navigate(Screen.WordToPdf.route)
            }
            payload.uris.isNotEmpty() -> {
                importImagesAndOpenFlow(payload.uris)
            }
        }
        onIncomingPayloadConsumed()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route
        ) {
            composable(Screen.Home.route) {
                HomeScreen(
                    documentRepository = documentRepository,
                    onStartScan = { navController.navigate(Screen.Scanner.route) },
                    onOpenTool = { tool ->
                        when (tool) {
                            ToolType.WORD_TO_PDF -> {
                                pendingSharedWordUri = null
                                navController.navigate(Screen.WordToPdf.route)
                            }
                            ToolType.PDF_TO_WORD -> {
                                pendingSharedWordUri = null
                                navController.navigate(Screen.PdfToWord.route)
                            }
                            ToolType.MERGE -> navController.navigate(Screen.Merge.route)
                            ToolType.SPLIT -> navController.navigate(Screen.Split.route)
                            ToolType.COMPRESS -> navController.navigate(Screen.Compress.route)
                            ToolType.ID_CARD -> navController.navigate(Screen.IdCard.route)
                            ToolType.SIGNATURE -> navController.navigate(Screen.Signature.route)
                            ToolType.WATERMARK -> navController.navigate(Screen.Watermark.route)
                            ToolType.IMAGE_TO_PDF -> directImageToPdfLauncher.launch("image/*")
                            ToolType.ORGANIZE -> organizePdfLauncher.launch("application/pdf")
                            ToolType.PROTECT -> navController.navigate(Screen.Watermark.route)
                        }
                    },
                    onOpenDocument = { doc ->
                        val file = File(doc.pdfPath)
                        if (file.extension.equals("docx", ignoreCase = true) || file.extension.equals("doc", ignoreCase = true)) {
                            FileUtils.openFile(context, file)
                        } else {
                            navController.navigate(Screen.Viewer.createRoute(doc.id))
                        }
                    },
                    onOpenLibrary = { navController.navigate(Screen.Library.route) },
                    onOpenSettings = { navController.navigate(Screen.Settings.route) },
                    onShareDocument = { doc -> FileUtils.shareFile(context, File(doc.pdfPath)) }
                )
            }

            composable(Screen.Scanner.route) {
                ScannerScreen(
                    preferencesRepository = preferencesRepository,
                    onNavigateBack = { navController.popBackStack() },
                    onProceedToEditor = { captured ->
                        pagesForEditor = captured
                        navController.navigate(Screen.Editor.route)
                    },
                    onProceedToCrop = { page ->
                        pendingCropPage = page
                        isEditingFromCrop = false
                        navController.navigate(Screen.Crop.route)
                    }
                )
            }

            composable(Screen.Crop.route) {
                val page = pendingCropPage
                if (page != null) {
                    CropScreen(
                        page = page,
                        onNavigateBack = { navController.popBackStack() },
                        onCropConfirmed = { croppedPage ->
                            if (isEditingFromCrop) {
                                pagesForEditor = pagesForEditor.map { if (it.id == croppedPage.id) croppedPage else it }
                                navController.popBackStack()
                            } else {
                                pagesForEditor = listOf(croppedPage)
                                navController.navigate(Screen.Editor.route) {
                                    popUpTo(Screen.Scanner.route) { inclusive = true }
                                }
                            }
                        }
                    )
                } else {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                }
            }

            composable(Screen.Editor.route) {
                if (pagesForEditor.isEmpty()) {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    PageEditorScreen(
                        initialPages = pagesForEditor,
                        presetRepository = presetRepository,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenCrop = { pageToCrop ->
                            pendingCropPage = pageToCrop
                            isEditingFromCrop = true
                            navController.navigate(Screen.Crop.route)
                        },
                        onPagesChanged = { updatedPages ->
                            pagesForEditor = updatedPages
                        },
                        onProceedToExport = { pages ->
                            pagesToExport = pages
                            showExportSheet = true
                        }
                    )
                }

                if (showExportSheet) {
                    fun runPdfExport(
                        config: com.offish.app.presentation.editor.ExportConfig,
                        errorLabel: String,
                        onDone: (Document, File) -> Unit
                    ) {
                        showExportSheet = false
                        globalBusyMessage = if (config.isSearchablePdf) {
                            "Membuat PDF & indeks teks OCR…"
                        } else {
                            "Menyusun berkas PDF…"
                        }
                        scope.launch(Dispatchers.IO) {
                            try {
                                val safeTitle = config.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
                                    .ifBlank { "Offish_Scan_${System.currentTimeMillis() % 100000}" }
                                val uniqueSuffix = UUID.randomUUID().toString().take(6)
                                val outFile = File(context.filesDir, "documents/${safeTitle}_${uniqueSuffix}.pdf")
                                PdfGenerator.createPdf(
                                    pages = pagesToExport,
                                    outputFile = outFile,
                                    pageSize = config.pageSize,
                                    margin = config.margin,
                                    quality = config.quality,
                                    includeOcrText = config.isSearchablePdf
                                )

                                val combinedOcr = pagesToExport
                                    .mapNotNull { it.ocrText?.takeIf { t -> t.isNotBlank() } }
                                    .joinToString("\n")
                                    .takeIf { it.isNotBlank() }

                                val doc = Document(
                                    id = UUID.randomUUID().toString(),
                                    title = safeTitle,
                                    pdfPath = outFile.absolutePath,
                                    thumbnailPath = pagesToExport.firstOrNull()?.processedImagePath,
                                    pageCount = pagesToExport.size,
                                    fileSize = outFile.length(),
                                    createdAt = System.currentTimeMillis(),
                                    updatedAt = System.currentTimeMillis(),
                                    tags = listOf("Scan"),
                                    ocrContent = combinedOcr
                                )
                                documentRepository.saveDocument(doc)

                                withContext(Dispatchers.Main) {
                                    globalBusyMessage = null
                                    onDone(doc, outFile)
                                }
                            } catch (e: Throwable) {
                                e.printStackTrace()
                                withContext(Dispatchers.Main) {
                                    globalBusyMessage = null
                                    Toast.makeText(context, "$errorLabel: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }

                    ExportBottomSheet(
                        defaultTitle = "Offish_Scan_${System.currentTimeMillis() % 100000}",
                        defaultPageSize = prefs.defaultPageSize,
                        defaultQuality = prefs.toDefaultPdfQuality(),
                        onDismiss = { showExportSheet = false },
                        onExportPdf = { config ->
                            runPdfExport(config, "Gagal membuat PDF") { doc, _ ->
                                Toast.makeText(context, "PDF disimpan ke Pustaka & Documents/Offish!", Toast.LENGTH_LONG).show()
                                navController.navigate(Screen.Viewer.createRoute(doc.id)) {
                                    popUpTo(Screen.Home.route)
                                }
                            }
                        },
                        onExportImages = { config ->
                            showExportSheet = false
                            globalBusyMessage = "Menyiapkan & menyimpan gambar ke Galeri…"
                            scope.launch(Dispatchers.IO) {
                                try {
                                    val safeTitle = config.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "Offish_Scan" }
                                    val imageUris = arrayListOf<Uri>()
                                    var savedGalleryCount = 0
                                    val outDir = File(context.cacheDir, "exported_images_${System.currentTimeMillis()}").apply { mkdirs() }
                                    for ((idx, page) in pagesToExport.withIndex()) {
                                        val sourcePath = page.processedImagePath ?: page.originalImagePath
                                        val srcFile = File(sourcePath)
                                        if (srcFile.exists()) {
                                            val pageName = "${safeTitle}_page_${idx + 1}"
                                            val destFile = File(outDir, "$pageName.jpg")
                                            srcFile.copyTo(destFile, overwrite = true)
                                            if (FileUtils.saveImageToGallery(context, destFile, pageName) != null) {
                                                savedGalleryCount++
                                            }
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                destFile
                                            )
                                            imageUris.add(uri)
                                        }
                                    }

                                    withContext(Dispatchers.Main) {
                                        globalBusyMessage = null
                                        if (imageUris.isNotEmpty()) {
                                            if (savedGalleryCount > 0) {
                                                Toast.makeText(
                                                    context,
                                                    "$savedGalleryCount gambar disimpan ke Pictures/Offish",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                                type = "image/jpeg"
                                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, imageUris)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Bagikan Gambar Halaman"))
                                        } else {
                                            Toast.makeText(context, "Gagal mengekspor gambar halaman", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                } catch (e: Throwable) {
                                    e.printStackTrace()
                                    withContext(Dispatchers.Main) {
                                        globalBusyMessage = null
                                        Toast.makeText(context, "Gagal mengekspor gambar: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                        onExportTxt = { config ->
                            showExportSheet = false
                            globalBusyMessage = "Mengekstrak teks OCR ke TXT…"
                            scope.launch(Dispatchers.IO) {
                                try {
                                    val safeTitle = config.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "Offish_Scan" }
                                    val sb = StringBuilder()
                                    sb.append("=== $safeTitle ===\n\n")
                                    for ((idx, page) in pagesToExport.withIndex()) {
                                        sb.append("--- Halaman ${idx + 1} ---\n")
                                        val sourcePath = page.processedImagePath ?: page.originalImagePath
                                        val bmp = BitmapUtils.decodeSampledBitmap(sourcePath, 2400)
                                        if (bmp != null) {
                                            try {
                                                val text = OcrEngine.recognizeText(bmp)
                                                sb.append(text).append("\n\n")
                                            } finally {
                                                if (!bmp.isRecycled) bmp.recycle()
                                            }
                                        }
                                    }

                                    val txtFile = File(context.cacheDir, "${safeTitle}_ocr.txt")
                                    txtFile.writeText(sb.toString(), Charsets.UTF_8)
                                    val savedTxt = FileUtils.saveDocumentToPublicFolder(
                                        context = context,
                                        sourceFile = txtFile,
                                        desiredName = "${safeTitle}_ocr",
                                        mimeType = "text/plain"
                                    )

                                    withContext(Dispatchers.Main) {
                                        globalBusyMessage = null
                                        if (savedTxt != null) {
                                            Toast.makeText(context, "TXT disimpan ke ${savedTxt.displayPath}", Toast.LENGTH_LONG).show()
                                        }
                                        FileUtils.shareFile(context, txtFile, "text/plain")
                                    }
                                } catch (e: Throwable) {
                                    e.printStackTrace()
                                    withContext(Dispatchers.Main) {
                                        globalBusyMessage = null
                                        Toast.makeText(context, "Gagal mengekstrak teks: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                        onDirectShare = { config ->
                            runPdfExport(config, "Gagal membagikan PDF") { _, outFile ->
                                FileUtils.shareFile(context, outFile)
                            }
                        }
                    )
                }
            }

            composable(Screen.Library.route) {
                LibraryScreen(
                    documentRepository = documentRepository,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenDocument = { doc ->
                        val file = File(doc.pdfPath)
                        if (file.extension.equals("docx", ignoreCase = true) || file.extension.equals("doc", ignoreCase = true)) {
                            FileUtils.openFile(context, file)
                        } else {
                            navController.navigate(Screen.Viewer.createRoute(doc.id))
                        }
                    }
                )
            }

            composable(Screen.Settings.route) {
                SettingsScreen(
                    preferencesRepository = preferencesRepository,
                    presetRepository = presetRepository,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Screen.Viewer.route) { backStackEntry ->
                val docId = backStackEntry.arguments?.getString("documentId")
                val allDocs by documentRepository.documents.collectAsState()
                val doc = allDocs.find { it.id == docId }
                if (doc != null) {
                    PdfViewerScreen(
                        document = doc,
                        onNavigateBack = { navController.popBackStack() }
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center
                    ) {
                        OffishEmptyState(
                            title = "Dokumen Tidak Ditemukan",
                            description = "Berkas mungkin sudah dihapus atau dipindahkan.",
                            actionLabel = "Kembali",
                            onActionClick = { navController.popBackStack() }
                        )
                    }
                }
            }

            // Tools
            composable(Screen.Merge.route) {
                MergePdfScreen(
                    documentRepository = documentRepository,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenResult = { doc -> navController.navigate(Screen.Viewer.createRoute(doc.id)) }
                )
            }

            composable(Screen.Split.route) {
                SplitPdfScreen(
                    documentRepository = documentRepository,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenResult = { doc -> navController.navigate(Screen.Viewer.createRoute(doc.id)) }
                )
            }

            composable(Screen.WordToPdf.route) {
                WordToPdfScreen(
                    documentRepository = documentRepository,
                    initialTabIndex = 0,
                    initialUri = pendingSharedWordUri,
                    onInitialUriConsumed = { pendingSharedWordUri = null },
                    onNavigateBack = { navController.popBackStack() },
                    onOpenResult = { doc -> navController.navigate(Screen.Viewer.createRoute(doc.id)) }
                )
            }

            composable(Screen.PdfToWord.route) {
                WordToPdfScreen(
                    documentRepository = documentRepository,
                    initialTabIndex = 1,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenResult = { doc -> navController.navigate(Screen.Viewer.createRoute(doc.id)) }
                )
            }

            composable(Screen.Compress.route) {
                CompressPdfScreen(
                    documentRepository = documentRepository,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenResult = { doc -> navController.navigate(Screen.Viewer.createRoute(doc.id)) }
                )
            }

            composable(Screen.IdCard.route) {
                IdCardScreen(
                    documentRepository = documentRepository,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenResult = { doc -> navController.navigate(Screen.Viewer.createRoute(doc.id)) }
                )
            }

            composable(Screen.Signature.route) {
                SignatureScreen(
                    documentRepository = documentRepository,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenResult = { doc -> navController.navigate(Screen.Viewer.createRoute(doc.id)) }
                )
            }

            composable(Screen.Watermark.route) {
                WatermarkScreen(
                    documentRepository = documentRepository,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenResult = { doc -> navController.navigate(Screen.Viewer.createRoute(doc.id)) }
                )
            }
        }

        // Global non-blocking-UI modal progress overlay for async imports/exports
        val busyMsg = globalBusyMessage
        if (busyMsg != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = busyMsg,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}
