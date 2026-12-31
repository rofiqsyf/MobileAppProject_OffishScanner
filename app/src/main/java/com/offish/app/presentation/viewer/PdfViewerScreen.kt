package com.offish.app.presentation.viewer

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.domain.model.Document
import com.offish.app.presentation.components.AppIcons
import com.offish.app.presentation.components.OffishEmptyState
import com.offish.app.presentation.theme.PaletteNavyDark
import com.offish.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private class PdfRenderSession(
    val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer
) {
    val mutex = Mutex()
    @Volatile
    var isClosed = false

    fun closeSafely() {
        if (isClosed) return
        isClosed = true
        try { renderer.close() } catch (_: Exception) { }
        try { pfd.close() } catch (_: Exception) { }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    document: Document,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pdfFile = remember(document.pdfPath) { File(document.pdfPath) }

    var session by remember(document.pdfPath) { mutableStateOf<PdfRenderSession?>(null) }
    var totalPages by remember(document.pdfPath) { mutableIntStateOf(0) }
    var isLoadingDoc by remember(document.pdfPath) { mutableStateOf(true) }
    var errorMessage by remember(document.pdfPath) { mutableStateOf<String?>(null) }
    var zoomScale by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(document.pdfPath) {
        isLoadingDoc = true
        errorMessage = null
        val opened = withContext(Dispatchers.IO) {
            if (!pdfFile.exists() || pdfFile.length() <= 0L) {
                return@withContext null to "Berkas PDF tidak ditemukan di perangkat."
            }
            try {
                val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                if (renderer.pageCount <= 0) {
                    renderer.close()
                    pfd.close()
                    null to "Dokumen PDF tidak memiliki halaman yang dapat ditampilkan."
                } else {
                    PdfRenderSession(pfd, renderer) to null
                }
            } catch (e: Exception) {
                e.printStackTrace()
                null to "Berkas PDF rusak atau terproteksi kata sandi."
            }
        }
        session = opened.first
        totalPages = opened.first?.renderer?.pageCount ?: 0
        errorMessage = opened.second
        isLoadingDoc = false
    }

    DisposableEffect(session) {
        val currentSession = session
        onDispose {
            currentSession?.closeSafely()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = document.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val pagesText = if (totalPages > 0) "$totalPages Halaman" else "${document.pageCount} Halaman"
                        Text(
                            text = "$pagesText • ${(document.fileSize / 1024L).coerceAtLeast(1L)} KB",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                val saved = withContext(Dispatchers.IO) {
                                    FileUtils.saveDocumentToPublicFolder(
                                        context = context,
                                        sourceFile = pdfFile,
                                        desiredName = document.title
                                    )
                                }
                                val msg = if (saved != null) {
                                    "Tersimpan di ${saved.displayPath}"
                                } else {
                                    "Gagal menyimpan berkas ke penyimpanan perangkat"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                    ) {
                        Icon(
                            AppIcons.Download,
                            contentDescription = "Simpan ke Perangkat",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = { FileUtils.shareFile(context, pdfFile) }) {
                        Icon(
                            AppIcons.Share,
                            contentDescription = "Bagikan",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 6.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { FileUtils.shareFile(context, pdfFile) },
                        modifier = Modifier
                            .weight(1.2f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp)
                    ) {
                        Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Bagikan PDF", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }

                    OutlinedButton(
                        onClick = { FileUtils.openFile(context, pdfFile) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    ) {
                        Icon(
                            imageVector = AppIcons.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Buka Luar",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(PaletteNavyDark)
        ) {
            when {
                isLoadingDoc -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                errorMessage != null || session == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center
                    ) {
                        OffishEmptyState(
                            title = "Dokumen Tidak Dapat Dibuka",
                            description = errorMessage ?: "Berkas tidak ditemukan atau rusak.",
                            actionLabel = "Kembali",
                            onActionClick = onNavigateBack
                        )
                    }
                }
                else -> {
                    val activeSession = session!!
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTransformGestures { _, _, zoom, _ ->
                                    zoomScale = (zoomScale * zoom).coerceIn(1f, 3f)
                                }
                            }
                            .graphicsLayer(
                                scaleX = zoomScale,
                                scaleY = zoomScale
                            ),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(count = totalPages, key = { it }) { pageIdx ->
                            PdfPageViewerItem(
                                session = activeSession,
                                pageIndex = pageIdx,
                                totalPages = totalPages
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPageViewerItem(
    session: PdfRenderSession,
    pageIndex: Int,
    totalPages: Int
) {
    var pageBitmap by remember(session, pageIndex) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(session, pageIndex) { mutableStateOf(true) }

    LaunchedEffect(session, pageIndex) {
        isLoading = true
        val rendered = withContext(Dispatchers.IO) {
            session.mutex.withLock {
                if (session.isClosed || pageIndex >= session.renderer.pageCount) return@withLock null
                try {
                    session.renderer.openPage(pageIndex).use { page ->
                        val targetW = 1440
                        val scale = targetW.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val targetH = (page.height * scale).toInt().coerceIn(100, 2600)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    null
                }
            }
        }
        pageBitmap = rendered
        isLoading = false
    }

    DisposableEffect(session, pageIndex) {
        onDispose {
            val bmp = pageBitmap
            pageBitmap = null
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            val bmp = pageBitmap
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Halaman ${pageIndex + 1}",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Gagal merender halaman ${pageIndex + 1}",
                        color = Color.DarkGray,
                        fontSize = 13.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "Halaman ${pageIndex + 1} dari $totalPages",
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
