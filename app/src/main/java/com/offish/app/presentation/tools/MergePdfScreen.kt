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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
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
import com.offish.app.engine.pdf.MergeSource
import com.offish.app.engine.pdf.PdfMerger
import com.offish.app.presentation.components.AppIcons
import com.offish.app.presentation.components.OffishEmptyState
import com.offish.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class MergeItem(
    val id: String = UUID.randomUUID().toString(),
    val file: File,
    val displayName: String,
    val pageCount: Int,
    val pageRange: String = "All"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MergePdfScreen(
    documentRepository: DocumentRepository,
    onNavigateBack: () -> Unit,
    onOpenResult: (Document) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val mergeList = remember { mutableStateListOf<MergeItem>() }
    var isPicking by remember { mutableStateOf(false) }
    var isMerging by remember { mutableStateOf(false) }
    var mergeProgress by remember { mutableFloatStateOf(0f) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            isPicking = true
            scope.launch(Dispatchers.IO) {
                val added = mutableListOf<MergeItem>()
                for (uri in uris) {
                    val copied = FileUtils.copyUriToCache(context, uri, "merge_input")
                    if (copied != null) {
                        val name = FileUtils.getFileName(context, uri) ?: copied.name
                        val pages = FileUtils.getPdfPageCount(copied)
                        if (pages > 0) {
                            added.add(MergeItem(file = copied, displayName = name, pageCount = pages))
                        } else {
                            copied.delete()
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    isPicking = false
                    if (added.isNotEmpty()) {
                        mergeList.addAll(added)
                    } else {
                        Toast.makeText(context, "Berkas PDF tidak valid atau terenkripsi.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gabung PDF", fontWeight = FontWeight.Bold) },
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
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
                            AppIcons.MergePdf,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text("Gabungkan Beberapa Dokumen", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            "Atur urutan file dan pilih rentang halaman tertentu (misal: 1-3, 5).",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Button(
                onClick = { filePicker.launch("application/pdf") },
                enabled = !isPicking && !isMerging,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                if (isPicking) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("  Memuat Berkas…", fontWeight = FontWeight.Bold)
                } else {
                    Icon(AppIcons.Plus, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  Pilih Berkas PDF", fontWeight = FontWeight.Bold)
                }
            }

            if (mergeList.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    OffishEmptyState(
                        title = "Belum Ada Berkas PDF",
                        description = "Tambahkan minimal 2 berkas PDF untuk digabungkan menjadi satu dokumen utuh."
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(mergeList, key = { _, item -> item.id }) { idx, item ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "${idx + 1}.",
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            item.displayName,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${(item.file.length() / 1024L).coerceAtLeast(1L)} KB • ${item.pageCount} Hal",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            val curIdx = mergeList.indexOfFirst { it.id == item.id }
                                            if (curIdx > 0) {
                                                val temp = mergeList[curIdx]
                                                mergeList[curIdx] = mergeList[curIdx - 1]
                                                mergeList[curIdx - 1] = temp
                                            }
                                        },
                                        enabled = idx > 0 && !isMerging
                                    ) {
                                        Icon(AppIcons.ArrowUpward, contentDescription = "Naik", modifier = Modifier.size(20.dp))
                                    }

                                    IconButton(
                                        onClick = {
                                            val curIdx = mergeList.indexOfFirst { it.id == item.id }
                                            if (curIdx in 0 until mergeList.lastIndex) {
                                                val temp = mergeList[curIdx]
                                                mergeList[curIdx] = mergeList[curIdx + 1]
                                                mergeList[curIdx + 1] = temp
                                            }
                                        },
                                        enabled = idx < mergeList.size - 1 && !isMerging
                                    ) {
                                        Icon(AppIcons.ArrowDownward, contentDescription = "Turun", modifier = Modifier.size(20.dp))
                                    }

                                    IconButton(
                                        onClick = { mergeList.removeAll { it.id == item.id } },
                                        enabled = !isMerging
                                    ) {
                                        Icon(
                                            AppIcons.Delete,
                                            contentDescription = "Hapus",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = item.pageRange,
                                    onValueChange = { newRange ->
                                        val curIdx = mergeList.indexOfFirst { it.id == item.id }
                                        if (curIdx >= 0) mergeList[curIdx] = mergeList[curIdx].copy(pageRange = newRange)
                                    },
                                    label = { Text("Halaman (All atau misal: 1-3, 5)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (isMerging) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { mergeProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Menggabungkan halaman… ${(mergeProgress * 100).toInt()}%",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = {
                    if (mergeList.size >= 2) {
                        isMerging = true
                        mergeProgress = 0f
                        val snapshot = mergeList.toList()
                        scope.launch(Dispatchers.IO) {
                            try {
                                val sources = snapshot.map { MergeSource(it.file, it.pageRange) }
                                val outFile = File(context.filesDir, "documents/Merged_${System.currentTimeMillis()}.pdf")
                                PdfMerger.mergePdfs(sources, outFile) { current, total ->
                                    val p = current.toFloat() / total.coerceAtLeast(1).toFloat()
                                    scope.launch(Dispatchers.Main) { mergeProgress = p.coerceIn(0f, 1f) }
                                }

                                val doc = Document(
                                    id = UUID.randomUUID().toString(),
                                    title = "Merged_${System.currentTimeMillis() % 10000}",
                                    pdfPath = outFile.absolutePath,
                                    thumbnailPath = null,
                                    pageCount = FileUtils.getPdfPageCount(outFile).coerceAtLeast(1),
                                    fileSize = outFile.length(),
                                    createdAt = System.currentTimeMillis(),
                                    updatedAt = System.currentTimeMillis(),
                                    tags = listOf("Merge")
                                )
                                documentRepository.saveDocument(doc)

                                withContext(Dispatchers.Main) {
                                    isMerging = false
                                    onOpenResult(doc)
                                }
                            } catch (e: Throwable) {
                                e.printStackTrace()
                                withContext(Dispatchers.Main) {
                                    isMerging = false
                                    Toast.makeText(context, "Gagal menggabungkan PDF: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                },
                enabled = mergeList.size >= 2 && !isMerging,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(imageVector = AppIcons.MergePdf, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (mergeList.size < 2) "Pilih minimal 2 berkas PDF" else "Gabung ${mergeList.size} Berkas PDF",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
