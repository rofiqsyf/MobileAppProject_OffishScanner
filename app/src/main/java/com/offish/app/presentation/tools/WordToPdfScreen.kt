package com.offish.app.presentation.tools

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import com.offish.app.presentation.components.AppIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.OffishApplication
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.domain.model.Document
import com.offish.app.engine.word.ConversionWarning
import com.offish.app.engine.word.HybridServerConverter
import com.offish.app.engine.word.PdfToWordConverter
import com.offish.app.engine.word.WordToPdfConverter
import com.offish.app.presentation.components.ShimmerSkeletonBox
import com.offish.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordToPdfScreen(
    documentRepository: DocumentRepository,
    initialTabIndex: Int = 0,
    initialUri: Uri? = null,
    onInitialUriConsumed: () -> Unit = {},
    onNavigateBack: () -> Unit,
    onOpenResult: (Document) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTabIndex by remember(initialTabIndex) { mutableIntStateOf(initialTabIndex.coerceIn(0, 1)) }

    var selectedFile by remember { mutableStateOf<File?>(null) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }
    var isPickingFile by remember { mutableStateOf(false) }
    var isConverting by remember { mutableStateOf(false) }
    var conversionProgress by remember { mutableIntStateOf(0) }
    var warnings by remember { mutableStateOf<List<ConversionWarning>>(emptyList()) }
    var convertedDoc by remember { mutableStateOf<Document?>(null) }
    var convertedDocxFile by remember { mutableStateOf<File?>(null) }
    var convertedWordSummary by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun cleanupCachedInput(file: File?) {
        if (file != null && file.parentFile?.absolutePath == context.cacheDir.absolutePath) {
            try { file.delete() } catch (_: Throwable) { }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cleanupCachedInput(selectedFile)
        }
    }

    fun loadPickedUri(uri: Uri) {
        if (isPickingFile || isConverting) return
        val targetTab = selectedTabIndex
        isPickingFile = true
        errorMessage = null
        val prefix = if (targetTab == 0) "word_in" else "pdf_in"
        scope.launch(Dispatchers.IO) {
            var copied: File? = null
            var displayName: String? = null
            try {
                copied = FileUtils.copyUriToCache(context, uri, prefix)
                displayName = FileUtils.getFileName(context, uri) ?: copied?.name
            } finally {
                withContext(Dispatchers.Main) {
                    isPickingFile = false
                    if (selectedTabIndex != targetTab) {
                        cleanupCachedInput(copied)
                    } else if (copied != null) {
                        val old = selectedFile
                        if (old?.absolutePath != copied.absolutePath) cleanupCachedInput(old)
                        selectedFile = copied
                        selectedFileName = displayName
                        convertedDoc = null
                        convertedDocxFile = null
                        convertedWordSummary = null
                        warnings = emptyList()
                        errorMessage = null
                    } else {
                        Toast.makeText(context, "Gagal menyalin berkas dari penyimpanan.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(initialUri) {
        if (initialUri != null) {
            loadPickedUri(initialUri)
            onInitialUriConsumed()
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            loadPickedUri(uri)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Konversi Word & PDF", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = "Kembali")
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
                .verticalScroll(rememberScrollState())
        ) {
            // Modern Pill Tab Selector (Notion/Linear Style)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val tabWordSelected = selectedTabIndex == 0
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (tabWordSelected) MaterialTheme.colorScheme.surface else Color.Transparent)
                        .clickable(enabled = !isConverting && !isPickingFile) {
                            if (selectedTabIndex != 0) {
                                cleanupCachedInput(selectedFile)
                                selectedTabIndex = 0
                                selectedFile = null
                                selectedFileName = null
                                convertedDoc = null
                                convertedDocxFile = null
                                convertedWordSummary = null
                                warnings = emptyList()
                                errorMessage = null
                            }
                        }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Word (.docx) ke PDF",
                        fontWeight = if (tabWordSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (tabWordSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }

                val tabPdfSelected = selectedTabIndex == 1
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (tabPdfSelected) MaterialTheme.colorScheme.surface else Color.Transparent)
                        .clickable(enabled = !isConverting && !isPickingFile) {
                            if (selectedTabIndex != 1) {
                                cleanupCachedInput(selectedFile)
                                selectedTabIndex = 1
                                selectedFile = null
                                selectedFileName = null
                                convertedDoc = null
                                convertedDocxFile = null
                                convertedWordSummary = null
                                warnings = emptyList()
                                errorMessage = null
                            }
                        }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "PDF ke Word (.docx)",
                        fontWeight = if (tabPdfSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (tabPdfSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // High-Fidelity Guarantee Banner
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (selectedTabIndex == 0) AppIcons.Description else AppIcons.TextSnippet,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column {
                            Text(
                                if (selectedTabIndex == 0) "Word ke PDF" else "PDF ke Word",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                "Pertahankan tata letak, margin, header, footer, dan tabel dokumen Anda.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // File Selection Card with Micro-interactions
                val cardInteraction = remember { MutableInteractionSource() }
                val isCardPressed by cardInteraction.collectIsPressedAsState()
                val cardScale by animateFloatAsState(
                    targetValue = if (isCardPressed) 0.98f else 1.0f,
                    animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
                    label = "cardScale"
                )

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .scale(cardScale)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(18.dp)
                        ),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (selectedFile == null) {
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    AppIcons.UploadFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                if (selectedTabIndex == 0)
                                    "Pilih dokumen Word (.docx / .doc) dari memori perangkat"
                                else
                                    "Pilih dokumen PDF dari memori perangkat",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = {
                                    filePicker.launch(if (selectedTabIndex == 1) "application/pdf" else "*/*")
                                },
                                enabled = !isPickingFile && !isConverting,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                if (isPickingFile) {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text("  Menyiapkan Berkas…", fontWeight = FontWeight.Bold)
                                } else {
                                    Text(
                                        if (selectedTabIndex == 0) "Telusuri Berkas Word" else "Telusuri Berkas PDF",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selectedTabIndex == 0) Color(0xFF2563EB) else Color(0xFFDC2626)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (selectedTabIndex == 0) "DOCX" else "PDF",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 12.sp
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        selectedFileName ?: "Berkas Terpilih",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sizeKb = (selectedFile!!.length() / 1024).coerceAtLeast(1)
                                    Text(
                                        "$sizeKb KB • Siap Dikonversi",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                OutlinedButton(
                                    onClick = {
                                        filePicker.launch(if (selectedTabIndex == 1) "application/pdf" else "*/*")
                                    },
                                    enabled = !isConverting && !isPickingFile,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Ganti")
                                }
                            }
                        }
                    }
                }

                // Action Conversion Button
                if (selectedFile != null && convertedDoc == null && convertedDocxFile == null) {
                    if (errorMessage != null) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = errorMessage!!,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            val file = selectedFile ?: return@Button
                            isConverting = true
                            conversionProgress = 5
                            errorMessage = null

                            val activeTab = selectedTabIndex
                            val activeFileName = selectedFileName
                            scope.launch(Dispatchers.IO) {
                                try {
                                    if (activeTab == 0) {
                                        // Word to PDF
                                        val rawName = activeFileName?.replace(Regex("\\.(docx|doc)$", RegexOption.IGNORE_CASE), "")
                                            ?: "Word_Dokumen"
                                        val outName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "Word_Dokumen" }
                                        val uniqueId = UUID.randomUUID().toString().take(8)
                                        val outPdfFile = File(context.filesDir, "documents/${outName}_${uniqueId}.pdf")
                                        val prefs = (context.applicationContext as? OffishApplication)
                                            ?.preferencesRepository?.preferences?.value

                                        var usedHybridServer = false
                                        val result = if (prefs != null && prefs.hybridServerEnabled &&
                                            HybridServerConverter.isValidServerUrl(prefs.hybridServerUrl)
                                        ) {
                                            scope.launch(Dispatchers.Main) { conversionProgress = 35 }
                                            val ok = HybridServerConverter.convertWordToPdf(
                                                serverBaseUrl = prefs.hybridServerUrl,
                                                inputFile = file,
                                                outputPdfFile = outPdfFile,
                                                apiToken = prefs.hybridServerToken
                                            )
                                            if (ok && outPdfFile.exists() && outPdfFile.length() > 0L) {
                                                usedHybridServer = true
                                                scope.launch(Dispatchers.Main) { conversionProgress = 100 }
                                                val pages = FileUtils.getPdfPageCount(outPdfFile).coerceAtLeast(1)
                                                com.offish.app.engine.word.WordToPdfResult(
                                                    outputFile = outPdfFile,
                                                    pageCount = pages,
                                                    warnings = emptyList()
                                                )
                                            } else {
                                                WordToPdfConverter.convertDocxToPdf(
                                                    docxFile = file,
                                                    outputPdfFile = outPdfFile,
                                                    onProgress = { p -> scope.launch(Dispatchers.Main) { conversionProgress = p.coerceAtLeast(conversionProgress) } },
                                                    context = context
                                                )
                                            }
                                        } else {
                                            WordToPdfConverter.convertDocxToPdf(
                                                docxFile = file,
                                                outputPdfFile = outPdfFile,
                                                onProgress = { p -> scope.launch(Dispatchers.Main) { conversionProgress = p.coerceAtLeast(conversionProgress) } },
                                                context = context
                                            )
                                        }

                                        if (!outPdfFile.exists() || outPdfFile.length() <= 0L) {
                                            throw IllegalStateException("File PDF hasil konversi kosong.")
                                        }

                                        val doc = Document(
                                            id = UUID.randomUUID().toString(),
                                            title = outName,
                                            pdfPath = outPdfFile.absolutePath,
                                            thumbnailPath = null,
                                            pageCount = result.pageCount,
                                            fileSize = outPdfFile.length(),
                                            createdAt = System.currentTimeMillis(),
                                            updatedAt = System.currentTimeMillis(),
                                            tags = if (usedHybridServer) listOf("Word", "PDF", "Ultra") else listOf("Word", "PDF")
                                        )
                                        documentRepository.saveDocument(doc)

                                        withContext(Dispatchers.Main) {
                                            convertedDoc = doc
                                            warnings = result.warnings
                                            isConverting = false
                                        }
                                    } else {
                                        // PDF to Word
                                        val rawName = activeFileName?.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
                                            ?: "PDF_Terkonversi"
                                        val outName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "PDF_Terkonversi" }
                                        val uniqueId = UUID.randomUUID().toString().take(8)
                                        val outDocxFile = File(context.filesDir, "documents/${outName}_${uniqueId}.docx")
                                        val prefs = (context.applicationContext as? OffishApplication)
                                            ?.preferencesRepository?.preferences?.value

                                        var usedHybridServer = false
                                        val result = if (prefs != null && prefs.hybridServerEnabled &&
                                            HybridServerConverter.isValidServerUrl(prefs.hybridServerUrl)
                                        ) {
                                            scope.launch(Dispatchers.Main) { conversionProgress = 35 }
                                            val ok = HybridServerConverter.convertPdfToWord(
                                                serverBaseUrl = prefs.hybridServerUrl,
                                                inputPdfFile = file,
                                                outputDocxFile = outDocxFile,
                                                apiToken = prefs.hybridServerToken
                                            )
                                            if (ok && outDocxFile.exists() && outDocxFile.length() > 0L) {
                                                usedHybridServer = true
                                                scope.launch(Dispatchers.Main) { conversionProgress = 100 }
                                                val pages = FileUtils.getPdfPageCount(file).coerceAtLeast(1)
                                                com.offish.app.engine.word.PdfToWordResult(
                                                    outputFile = outDocxFile,
                                                    extractedParagraphCount = pages,
                                                    isOcrUsed = false,
                                                    pageCount = pages
                                                )
                                            } else {
                                                PdfToWordConverter.convertPdfToDocx(
                                                    pdfFile = file,
                                                    outputDocxFile = outDocxFile,
                                                    ocrEngine = com.offish.app.engine.ocr.OcrEngine,
                                                    onProgress = { p -> scope.launch(Dispatchers.Main) { conversionProgress = p } }
                                                )
                                            }
                                        } else {
                                            PdfToWordConverter.convertPdfToDocx(
                                                pdfFile = file,
                                                outputDocxFile = outDocxFile,
                                                ocrEngine = com.offish.app.engine.ocr.OcrEngine,
                                                onProgress = { p -> scope.launch(Dispatchers.Main) { conversionProgress = p } }
                                            )
                                        }

                                        if (!outDocxFile.exists() || outDocxFile.length() == 0L) {
                                            throw IllegalStateException("File Word hasil konversi kosong.")
                                        }

                                        // Register converted .docx in DocumentRepository so it's permanently accessible in Library
                                        val wordDoc = Document(
                                            id = UUID.randomUUID().toString(),
                                            title = "$outName.docx",
                                            pdfPath = outDocxFile.absolutePath,
                                            thumbnailPath = null,
                                            pageCount = result.pageCount,
                                            fileSize = outDocxFile.length(),
                                            createdAt = System.currentTimeMillis(),
                                            updatedAt = System.currentTimeMillis(),
                                            tags = if (usedHybridServer) listOf("Word", "Ultra") else listOf("Word")
                                        )
                                        documentRepository.saveDocument(wordDoc)

                                        val modeDesc = "${result.pageCount} Halaman • Siap dibuka & diedit"

                                        withContext(Dispatchers.Main) {
                                            convertedDocxFile = outDocxFile
                                            convertedWordSummary = modeDesc
                                            isConverting = false
                                            Toast.makeText(context, "Dokumen Word (.docx) berhasil disimpan!", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                } catch (e: Throwable) {
                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                    e.printStackTrace()
                                    val msg = e.message?.takeIf { it.isNotBlank() } ?: "Format berkas tidak didukung atau rusak."
                                    withContext(Dispatchers.Main) {
                                        isConverting = false
                                        errorMessage = msg
                                        Toast.makeText(context, "Gagal mengonversi berkas: $msg", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                        enabled = !isConverting && !isPickingFile,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        if (isConverting) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
                            Text("  Memproses Presisi ($conversionProgress%)…", fontWeight = FontWeight.Bold)
                        } else {
                            Text(
                                if (selectedTabIndex == 0) "Konversi ke PDF Sekarang" else "Konversi ke Word (.docx) Sekarang",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                    }

                    if (isConverting) {
                        LinearProgressIndicator(
                            progress = { conversionProgress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = MaterialTheme.colorScheme.primary
                        )
                        ShimmerSkeletonBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(70.dp)
                        )
                    }
                }

                // Success Result Section for Word to PDF
                if (convertedDoc != null) {
                    val doc = convertedDoc!!
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = Color(0xFF10B981).copy(alpha = 0.4f),
                                shape = RoundedCornerShape(18.dp)
                            ),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(AppIcons.CheckCircle, contentDescription = null, tint = Color(0xFF10B981))
                                Text("Konversi Berhasil & Tersimpan di Pustaka!", fontWeight = FontWeight.Bold)
                            }
                            Text(
                                "${doc.title}.pdf • ${doc.pageCount} Halaman • ${(doc.fileSize / 1024).coerceAtLeast(1)} KB",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (warnings.isNotEmpty()) {
                                Text(
                                    "Catatan: ${warnings.joinToString("; ") { it.message }}",
                                    fontSize = 11.sp,
                                    color = Color(0xFFD97706)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { onOpenResult(doc) },
                                    modifier = Modifier.weight(1f).height(44.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Text("Buka PDF", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { FileUtils.shareFile(context, File(doc.pdfPath)) },
                                    modifier = Modifier.weight(1f).height(44.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text("  Bagikan", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // Success Result Section for PDF to Word
                if (convertedDocxFile != null) {
                    val file = convertedDocxFile!!
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = Color(0xFF2563EB).copy(alpha = 0.4f),
                                shape = RoundedCornerShape(18.dp)
                            ),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(AppIcons.CheckCircle, contentDescription = null, tint = Color(0xFF2563EB))
                                Text("Dokumen Word (.docx) Berhasil Dibuat!", fontWeight = FontWeight.Bold)
                            }
                            Text(
                                "${file.name} • ${(file.length() / 1024).coerceAtLeast(1)} KB" +
                                    (convertedWordSummary?.let { "\n$it" } ?: ""),
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val docxMime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { FileUtils.openFile(context, file, docxMime) },
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB))
                                ) {
                                    Text("Buka (.docx)", fontWeight = FontWeight.Bold, color = Color.White)
                                }
                                OutlinedButton(
                                    onClick = { FileUtils.shareFile(context, file, docxMime) },
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text("  Bagikan", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
