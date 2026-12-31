package com.offish.app.presentation.tools

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.domain.model.Document
import com.offish.app.engine.pdf.IdCardTemplateGenerator
import com.offish.app.presentation.components.AppIcons
import com.offish.app.util.BitmapUtils
import com.offish.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdCardScreen(
    documentRepository: DocumentRepository,
    onNavigateBack: () -> Unit,
    onOpenResult: (Document) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var frontPath by remember { mutableStateOf<String?>(null) }
    var backPath by remember { mutableStateOf<String?>(null) }
    var frontPreview by remember { mutableStateOf<Bitmap?>(null) }
    var backPreview by remember { mutableStateOf<Bitmap?>(null) }

    var cardTitle by remember { mutableStateOf("KARTU TANDA PENDUDUK (KTP)") }
    var isProcessing by remember { mutableStateOf(false) }
    var createdDoc by remember { mutableStateOf<Document?>(null) }
    var isPickingFront by remember { mutableStateOf(true) }

    DisposableEffect(Unit) {
        onDispose {
            frontPreview?.let { if (!it.isRecycled) it.recycle() }
            backPreview?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val targetFront = isPickingFront
            scope.launch(Dispatchers.IO) {
                val cachedFile = BitmapUtils.importUriToCacheFile(context, uri, 3508)
                val preview = cachedFile?.let { BitmapUtils.decodeSampledBitmap(it.absolutePath, 1024) }
                withContext(Dispatchers.Main) {
                    if (cachedFile != null && preview != null) {
                        if (targetFront) {
                            val old = frontPreview
                            frontPath = cachedFile.absolutePath
                            frontPreview = preview
                            if (old != null && old !== preview && !old.isRecycled) old.recycle()
                        } else {
                            val old = backPreview
                            backPath = cachedFile.absolutePath
                            backPreview = preview
                            if (old != null && old !== preview && !old.isRecycled) old.recycle()
                        }
                        createdDoc = null
                    } else {
                        Toast.makeText(context, "Gagal memuat foto kartu.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mode KTP / ID Card", fontWeight = FontWeight.Bold) },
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
                            AppIcons.Badge,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text("Format 2 Sisi Skala 1:1 di A4", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            "Memposisikan sisi depan & belakang KTP/SIM sesuai ukuran fisik asli (85,6 × 54 mm) dengan garis potong rapi.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            OutlinedTextField(
                value = cardTitle,
                onValueChange = { cardTitle = it },
                label = { Text("Judul Dokumen Cetak") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            // Front & Back Cards with true ID-1 aspect ratio (1.58:1)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IdCardSlot(
                    label = "Sisi Depan",
                    bitmap = frontPreview,
                    onClick = {
                        isPickingFront = true
                        imagePicker.launch("image/*")
                    }
                )
                IdCardSlot(
                    label = "Sisi Belakang",
                    bitmap = backPreview,
                    onClick = {
                        isPickingFront = false
                        imagePicker.launch("image/*")
                    }
                )
            }

            Button(
                onClick = {
                    val fPath = frontPath ?: return@Button
                    val bPath = backPath ?: return@Button
                    isProcessing = true

                    scope.launch(Dispatchers.IO) {
                        var fullFront: Bitmap? = null
                        var fullBack: Bitmap? = null
                        try {
                            fullFront = BitmapUtils.decodeSampledBitmap(fPath, 3508)
                                ?: throw IllegalStateException("Gagal membaca foto sisi depan.")
                            fullBack = BitmapUtils.decodeSampledBitmap(bPath, 3508)
                                ?: throw IllegalStateException("Gagal membaca foto sisi belakang.")

                            val safeTitle = cardTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
                                .ifBlank { "KARTU TANDA PENDUDUK (KTP)" }
                            val outFile = File(context.filesDir, "documents/KTP_${System.currentTimeMillis() % 100000}.pdf")
                            IdCardTemplateGenerator.generateIdCardSheet(
                                frontBitmap = fullFront,
                                backBitmap = fullBack,
                                outputFile = outFile,
                                title = safeTitle
                            )

                            val doc = Document(
                                id = UUID.randomUUID().toString(),
                                title = safeTitle,
                                pdfPath = outFile.absolutePath,
                                thumbnailPath = null,
                                pageCount = 1,
                                fileSize = outFile.length(),
                                createdAt = System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis(),
                                tags = listOf("KTP", "ID Card")
                            )
                            documentRepository.saveDocument(doc)

                            withContext(Dispatchers.Main) {
                                createdDoc = doc
                                isProcessing = false
                                Toast.makeText(context, "Dokumen KTP A4 siap cetak berhasil dibuat!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Throwable) {
                            e.printStackTrace()
                            withContext(Dispatchers.Main) {
                                isProcessing = false
                                Toast.makeText(context, "Gagal membuat dokumen KTP: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        } finally {
                            if (fullFront != null && !fullFront.isRecycled) fullFront.recycle()
                            if (fullBack != null && !fullBack.isRecycled) fullBack.recycle()
                        }
                    }
                },
                enabled = frontPath != null && backPath != null && !isProcessing,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Icon(AppIcons.Badge, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  Buat Berkas KTP A4 Siap Cetak", fontWeight = FontWeight.Bold)
                }
            }

            val resultDoc = createdDoc
            if (resultDoc != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(AppIcons.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text("Lembar KTP Siap Cetak!", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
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

@Composable
private fun IdCardSlot(
    label: String,
    bitmap: Bitmap?,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.58f)
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (bitmap != null) 1.5.dp else 1.dp,
            color = if (bitmap != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (bitmap != null && !bitmap.isRecycled) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(6.dp)
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(AppIcons.AddAPhoto, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Text(label, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    Text("Ketuk untuk pilih foto", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
