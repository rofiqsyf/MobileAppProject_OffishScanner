package com.offish.app.presentation.tools

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.domain.model.Document
import com.offish.app.engine.pdf.PdfSignatureApplier
import com.offish.app.engine.pdf.SignatureStamp
import com.offish.app.presentation.components.AppIcons
import com.offish.app.presentation.components.SignaturePad
import com.offish.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignatureScreen(
    documentRepository: DocumentRepository,
    onNavigateBack: () -> Unit,
    onOpenResult: (Document) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedFile by remember { mutableStateOf<File?>(null) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }
    var signatureBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pagePreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var targetPage by remember { mutableIntStateOf(1) }
    var totalPdfPages by remember { mutableIntStateOf(1) }
    var posXRatio by remember { mutableFloatStateOf(0.75f) }
    var posYRatio by remember { mutableFloatStateOf(0.84f) }
    var isProcessing by remember { mutableStateOf(false) }
    var signedDoc by remember { mutableStateOf<Document?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            signatureBitmap?.let { if (!it.isRecycled) it.recycle() }
            pagePreviewBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    // Live visual preview of the selected PDF page so users can position their signature accurately
    LaunchedEffect(selectedFile, targetPage) {
        val file = selectedFile ?: return@LaunchedEffect
        val rendered = withContext(Dispatchers.IO) {
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val idx = (targetPage - 1).coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                        renderer.openPage(idx).use { page ->
                            val targetW = 720
                            val scale = targetW.toFloat() / page.width.coerceAtLeast(1).toFloat()
                            val targetH = (page.height * scale).toInt().coerceIn(100, 1280)
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(AndroidColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        }
                    }
                }
            } catch (_: Exception) {
                null
            }
        }
        val old = pagePreviewBitmap
        pagePreviewBitmap = rendered
        if (old != null && old !== rendered && !old.isRecycled) old.recycle()
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val copied = FileUtils.copyUriToCache(context, uri, "sign_in")
                val name = FileUtils.getFileName(context, uri) ?: copied?.name
                val pages = copied?.let { FileUtils.getPdfPageCount(it) } ?: 0
                withContext(Dispatchers.Main) {
                    if (copied != null && pages > 0) {
                        selectedFile = copied
                        selectedFileName = name
                        totalPdfPages = pages
                        targetPage = 1
                        signedDoc = null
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
                title = { Text("Tanda Tangan Digital", fontWeight = FontWeight.Bold) },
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
                        Icon(AppIcons.Draw, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            selectedFileName ?: "Pilih dokumen PDF untuk ditandatangani",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (selectedFile != null) {
                            Text(
                                "$totalPdfPages Halaman",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Button(
                        onClick = { filePicker.launch("application/pdf") },
                        enabled = !isProcessing
                    ) {
                        Text(if (selectedFile == null) "Pilih PDF" else "Ganti")
                    }
                }
            }

            val activeSig = signatureBitmap
            if (activeSig == null || activeSig.isRecycled) {
                SignaturePad(
                    onSignatureSaved = { bmp ->
                        val old = signatureBitmap
                        signatureBitmap = bmp
                        if (old != null && old !== bmp && !old.isRecycled) old.recycle()
                    }
                )
            } else {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Pratinjau Posisi Tanda Tangan", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            OutlinedButton(
                                onClick = {
                                    val old = signatureBitmap
                                    signatureBitmap = null
                                    if (old != null && !old.isRecycled) old.recycle()
                                },
                                enabled = !isProcessing
                            ) {
                                Text("Buat Ulang")
                            }
                        }

                        // Live PDF + Signature Overlay Preview
                        val previewBmp = pagePreviewBitmap
                        if (previewBmp != null && !previewBmp.isRecycled) {
                            val pageAspect = (previewBmp.width.toFloat() / previewBmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.5f, 1.8f)
                            val sigAspect = (activeSig.width.toFloat() / activeSig.height.coerceAtLeast(1).toFloat()).coerceIn(0.5f, 4f)
                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(pageAspect)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                            ) {
                                Image(
                                    bitmap = previewBmp.asImageBitmap(),
                                    contentDescription = "Pratinjau Halaman $targetPage",
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )
                                val sigW = maxWidth * 0.35f
                                val sigH = sigW / sigAspect
                                val clampedX = (maxWidth * posXRatio - sigW / 2f).coerceIn(0.dp, (maxWidth - sigW).coerceAtLeast(0.dp))
                                val clampedY = (maxHeight * posYRatio - sigH / 2f).coerceIn(0.dp, (maxHeight - sigH).coerceAtLeast(0.dp))
                                Image(
                                    bitmap = activeSig.asImageBitmap(),
                                    contentDescription = "Tanda tangan",
                                    modifier = Modifier
                                        .offset(x = clampedX, y = clampedY)
                                        .width(sigW)
                                        .height(sigH)
                                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(110.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(bitmap = activeSig.asImageBitmap(), contentDescription = "Tanda tangan")
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (totalPdfPages > 1) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Halaman Tujuan", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { if (targetPage > 1) targetPage-- },
                                            enabled = targetPage > 1 && !isProcessing
                                        ) { Text("-") }
                                        Text("$targetPage / $totalPdfPages", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        OutlinedButton(
                                            onClick = { if (targetPage < totalPdfPages) targetPage++ },
                                            enabled = targetPage < totalPdfPages && !isProcessing
                                        ) { Text("+") }
                                    }
                                }
                            }
                            Text("Posisi Horizontal (X): ${(posXRatio * 100).toInt()}%", fontSize = 12.sp)
                            Slider(value = posXRatio, onValueChange = { posXRatio = it }, valueRange = 0.1f..0.9f)
                            Text("Posisi Vertikal (Y): ${(posYRatio * 100).toInt()}%", fontSize = 12.sp)
                            Slider(value = posYRatio, onValueChange = { posYRatio = it }, valueRange = 0.1f..0.95f)
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val file = selectedFile ?: return@Button
                    val sig = signatureBitmap?.takeIf { !it.isRecycled } ?: return@Button
                    isProcessing = true

                    scope.launch(Dispatchers.IO) {
                        try {
                            val outFile = File(context.filesDir, "documents/Signed_${System.currentTimeMillis()}.pdf")
                            val stamp = SignatureStamp(
                                signatureBitmap = sig,
                                targetPageNumber = targetPage,
                                xRatio = posXRatio,
                                yRatio = posYRatio
                            )
                            PdfSignatureApplier.stampSignature(file, outFile, stamp)

                            val base = selectedFileName
                                ?.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
                                ?.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                ?.trim()
                                ?.ifBlank { "Doc" } ?: "Doc"
                            val doc = Document(
                                id = UUID.randomUUID().toString(),
                                title = "Signed_$base",
                                pdfPath = outFile.absolutePath,
                                thumbnailPath = null,
                                pageCount = FileUtils.getPdfPageCount(outFile).coerceAtLeast(1),
                                fileSize = outFile.length(),
                                createdAt = System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis(),
                                tags = listOf("Tanda Tangan")
                            )
                            documentRepository.saveDocument(doc)

                            withContext(Dispatchers.Main) {
                                isProcessing = false
                                signedDoc = doc
                            }
                        } catch (e: Throwable) {
                            e.printStackTrace()
                            withContext(Dispatchers.Main) {
                                isProcessing = false
                                Toast.makeText(context, "Gagal membubuhkan tanda tangan: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                },
                enabled = selectedFile != null && signatureBitmap != null && !isProcessing,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("  Membubuhkan…", fontWeight = FontWeight.Bold)
                } else {
                    Text("Bubuhkan Tanda Tangan ke PDF", fontWeight = FontWeight.Bold)
                }
            }

            val resultDoc = signedDoc
            if (resultDoc != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(AppIcons.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text("  Dokumen Berhasil Ditandatangani!", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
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
