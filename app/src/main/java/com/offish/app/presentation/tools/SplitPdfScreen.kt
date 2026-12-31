package com.offish.app.presentation.tools

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.domain.model.Document
import com.offish.app.engine.pdf.PdfSplitter
import com.offish.app.engine.pdf.SplitOption
import com.offish.app.presentation.components.AppIcons
import com.offish.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class SplitMode(val title: String, val subtitle: String) {
    RANGE("Berdasarkan Rentang", "Contoh: 1-2; 3-5 untuk memisah jadi 2 dokumen"),
    EVERY_N("Setiap N Halaman", "Pecah dokumen menjadi potongan berkala (misal tiap 1 halaman)"),
    EXTRACT("Ekstrak Halaman", "Ambil nomor halaman spesifik saja (misal: 1, 3)")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplitPdfScreen(
    documentRepository: DocumentRepository,
    onNavigateBack: () -> Unit,
    onOpenResult: (Document) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedFile by remember { mutableStateOf<File?>(null) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }
    var totalPageCount by remember { mutableIntStateOf(0) }
    var splitMode by remember { mutableStateOf(SplitMode.RANGE) }
    var rangeInput by remember { mutableStateOf("1-2; 3-5") }
    var everyNInput by remember { mutableStateOf("1") }
    var extractInput by remember { mutableStateOf("1, 2") }
    var isSplitting by remember { mutableStateOf(false) }
    var generatedDocs by remember { mutableStateOf<List<Document>>(emptyList()) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val copied = FileUtils.copyUriToCache(context, uri, "split_input")
                val name = FileUtils.getFileName(context, uri) ?: copied?.name
                val pages = copied?.let { FileUtils.getPdfPageCount(it) } ?: 0
                withContext(Dispatchers.Main) {
                    if (copied != null && pages > 0) {
                        selectedFile = copied
                        selectedFileName = name
                        totalPageCount = pages
                        generatedDocs = emptyList()
                    } else {
                        copied?.delete()
                        Toast.makeText(context, "Berkas PDF tidak valid atau terenkripsi.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pisah Dokumen PDF", fontWeight = FontWeight.Bold) },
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
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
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
                            AppIcons.ContentCut,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text("Pemisah PDF Presisi", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            "Ekstrak halaman atau potong berkas menjadi beberapa file terpisah.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            val activeFile = selectedFile
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (activeFile == null) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    AppIcons.UploadFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = { filePicker.launch("application/pdf") },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Text("Pilih Berkas PDF yang Mau Dipisah", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    selectedFileName ?: "Berkas PDF",
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "$totalPageCount Halaman • ${(activeFile.length() / 1024L).coerceAtLeast(1L)} KB",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = { filePicker.launch("application/pdf") },
                                enabled = !isSplitting
                            ) {
                                Text("Ganti", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            if (activeFile != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Pilih Metode Pisah", fontWeight = FontWeight.Bold, fontSize = 14.sp)

                        for (mode in SplitMode.entries) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { splitMode = mode }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = splitMode == mode,
                                    onClick = { splitMode = mode }
                                )
                                Column(modifier = Modifier.padding(start = 6.dp).weight(1f)) {
                                    Text(mode.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(mode.subtitle, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        when (splitMode) {
                            SplitMode.RANGE -> {
                                OutlinedTextField(
                                    value = rangeInput,
                                    onValueChange = { rangeInput = it },
                                    label = { Text("Rentang Halaman (pisahkan dengan ;)") },
                                    placeholder = { Text("Contoh: 1-2; 3-$totalPageCount") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            SplitMode.EVERY_N -> {
                                OutlinedTextField(
                                    value = everyNInput,
                                    onValueChange = { s -> everyNInput = s.filter { it.isDigit() }.take(4) },
                                    label = { Text("Pecah Setiap Berapa Halaman") },
                                    placeholder = { Text("Contoh: 1") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            SplitMode.EXTRACT -> {
                                OutlinedTextField(
                                    value = extractInput,
                                    onValueChange = { extractInput = it },
                                    label = { Text("Nomor Halaman yang Diekstrak") },
                                    placeholder = { Text("Contoh: 1, 3, 5") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        isSplitting = true
                        scope.launch(Dispatchers.IO) {
                            try {
                                val outDir = File(context.filesDir, "documents/split_${System.currentTimeMillis()}")
                                val option = when (splitMode) {
                                    SplitMode.RANGE -> SplitOption.ByRange(rangeInput)
                                    SplitMode.EVERY_N -> SplitOption.EveryNPages((everyNInput.toIntOrNull() ?: 1).coerceAtLeast(1))
                                    SplitMode.EXTRACT -> SplitOption.ExtractPages(
                                        extractInput.split(",").mapNotNull { it.trim().toIntOrNull() }
                                    )
                                }
                                val base = selectedFileName
                                    ?.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
                                    ?.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                    ?.trim()
                                    ?.ifBlank { "split_doc" } ?: "split_doc"
                                val splits = PdfSplitter.splitPdf(
                                    inputFile = activeFile,
                                    outputDir = outDir,
                                    baseName = base,
                                    option = option
                                )

                                val savedList = mutableListOf<Document>()
                                for (f in splits) {
                                    val doc = Document(
                                        id = UUID.randomUUID().toString(),
                                        title = f.name.removeSuffix(".pdf"),
                                        pdfPath = f.absolutePath,
                                        thumbnailPath = null,
                                        pageCount = FileUtils.getPdfPageCount(f).coerceAtLeast(1),
                                        fileSize = f.length(),
                                        createdAt = System.currentTimeMillis(),
                                        updatedAt = System.currentTimeMillis(),
                                        tags = listOf("Split")
                                    )
                                    documentRepository.saveDocument(doc)
                                    savedList.add(doc)
                                }

                                withContext(Dispatchers.Main) {
                                    generatedDocs = savedList
                                    isSplitting = false
                                }
                            } catch (e: Throwable) {
                                e.printStackTrace()
                                withContext(Dispatchers.Main) {
                                    isSplitting = false
                                    Toast.makeText(context, "Gagal memisahkan PDF: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    enabled = !isSplitting,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    if (isSplitting) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Proses Pemisahan Dokumen", fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (generatedDocs.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(AppIcons.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Berhasil dipisah menjadi ${generatedDocs.size} berkas!", fontWeight = FontWeight.Bold)
                        }

                        for (doc in generatedDocs) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { onOpenResult(doc) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${doc.title}.pdf",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${doc.pageCount} Hal • Ketuk untuk membuka",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { FileUtils.shareFile(context, File(doc.pdfPath)) }) {
                                    Icon(AppIcons.Share, contentDescription = "Bagikan", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
