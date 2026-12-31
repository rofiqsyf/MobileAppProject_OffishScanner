package com.offish.app.presentation.tools

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.domain.model.Document
import com.offish.app.engine.pdf.PdfWatermarker
import com.offish.app.engine.pdf.WatermarkOptions
import com.offish.app.presentation.components.AppIcons
import com.offish.app.presentation.theme.appSwitchColors
import com.offish.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatermarkScreen(
    documentRepository: DocumentRepository,
    onNavigateBack: () -> Unit,
    onOpenResult: (Document) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedFile by remember { mutableStateOf<File?>(null) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }
    var watermarkText by remember { mutableStateOf("SALINAN RESMI") }
    var opacityPercent by remember { mutableIntStateOf(30) }
    var isDiagonal by remember { mutableStateOf(true) }
    var addPageNumbers by remember { mutableStateOf(true) }

    var isProcessing by remember { mutableStateOf(false) }
    var watermarkedDoc by remember { mutableStateOf<Document?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val copied = FileUtils.copyUriToCache(context, uri, "watermark_in")
                val name = FileUtils.getFileName(context, uri) ?: copied?.name
                withContext(Dispatchers.Main) {
                    if (copied != null) {
                        selectedFile = copied
                        selectedFileName = name
                        watermarkedDoc = null
                    } else {
                        Toast.makeText(context, "Gagal menyalin berkas PDF.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Watermark & No. Halaman", fontWeight = FontWeight.Bold) },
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
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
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
                        Icon(AppIcons.BrandingWatermark, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            selectedFileName ?: "Pilih dokumen PDF",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = { filePicker.launch("application/pdf") },
                        enabled = !isProcessing
                    ) {
                        Text(if (selectedFile == null) "Pilih PDF" else "Ganti")
                    }
                }
            }

            OutlinedTextField(
                value = watermarkText,
                onValueChange = { watermarkText = it },
                label = { Text("Teks Watermark (kosongkan jika hanya nomor halaman)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Transparansi Watermark", fontSize = 13.sp)
                    Text("$opacityPercent%", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Slider(
                    value = opacityPercent.toFloat(),
                    onValueChange = { opacityPercent = it.toInt() },
                    valueRange = 10f..80f
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Posisi Diagonal 45°", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = isDiagonal,
                    onCheckedChange = { isDiagonal = it },
                    colors = appSwitchColors()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Beri Nomor Halaman Otomatis", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        "Format: 'Halaman X dari Y' di bagian bawah",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = addPageNumbers,
                    onCheckedChange = { addPageNumbers = it },
                    colors = appSwitchColors()
                )
            }

            Button(
                onClick = {
                    val file = selectedFile ?: return@Button
                    isProcessing = true

                    scope.launch(Dispatchers.IO) {
                        try {
                            val outFile = File(context.filesDir, "documents/Watermarked_${System.currentTimeMillis()}.pdf")
                            val opts = WatermarkOptions(
                                text = watermarkText,
                                opacityPercent = opacityPercent,
                                isDiagonal = isDiagonal,
                                addPageNumbers = addPageNumbers
                            )
                            PdfWatermarker.applyWatermark(file, outFile, opts)

                            val base = selectedFileName
                                ?.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
                                ?.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                ?.trim()
                                ?.ifBlank { "Doc" } ?: "Doc"
                            val doc = Document(
                                id = UUID.randomUUID().toString(),
                                title = "Watermarked_$base",
                                pdfPath = outFile.absolutePath,
                                thumbnailPath = null,
                                pageCount = FileUtils.getPdfPageCount(outFile).coerceAtLeast(1),
                                fileSize = outFile.length(),
                                createdAt = System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis(),
                                tags = listOf("Watermark")
                            )
                            documentRepository.saveDocument(doc)

                            withContext(Dispatchers.Main) {
                                isProcessing = false
                                watermarkedDoc = doc
                            }
                        } catch (e: Throwable) {
                            e.printStackTrace()
                            withContext(Dispatchers.Main) {
                                isProcessing = false
                                Toast.makeText(context, "Gagal menerapkan watermark: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                },
                enabled = selectedFile != null && (watermarkText.isNotBlank() || addPageNumbers) && !isProcessing,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("  Memproses…", fontWeight = FontWeight.Bold)
                } else {
                    Text("Terapkan ke PDF", fontWeight = FontWeight.Bold)
                }
            }

            val resultDoc = watermarkedDoc
            if (resultDoc != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(AppIcons.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text("  Watermark Berhasil Diterapkan!", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { onOpenResult(resultDoc) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Buka PDF", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { FileUtils.shareFile(context, File(resultDoc.pdfPath)) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("  Bagikan", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}
