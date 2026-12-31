package com.offish.app.presentation.components

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.data.repository.DocumentSortOrder
import com.offish.app.domain.model.Document
import com.offish.app.presentation.theme.AccentWarning
import com.offish.app.presentation.theme.AccentWarningDark
import com.offish.app.presentation.theme.LocalIsDarkTheme
import com.offish.app.util.FileUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val DOCUMENT_FILTER_TAGS = listOf(
    "Semua",
    "Favorit",
    "Scan",
    "Word",
    "Merge",
    "Split",
    "KTP",
    "Kompres",
    "Tanda Tangan",
    "Watermark",
    "Penting"
)

val EDITABLE_DOCUMENT_TAGS = listOf(
    "Scan",
    "Word",
    "Merge",
    "Split",
    "KTP",
    "Kompres",
    "Tanda Tangan",
    "Watermark",
    "Penting",
    "Kerja",
    "Pribadi"
)

@Stable
class DocumentManageController(
    val documentRepository: DocumentRepository,
    val context: Context,
    val scope: CoroutineScope
) {
    var activeSheetDoc by mutableStateOf<Document?>(null)
    var docToRename by mutableStateOf<Document?>(null)
    var renameText by mutableStateOf("")
    var docToEditTags by mutableStateOf<Document?>(null)
    var docsPendingDelete by mutableStateOf<List<Document>>(emptyList())

    var isSelectionMode by mutableStateOf(false)
    val selectedIds = mutableStateListOf<String>()

    fun toggleSelectionMode(forceValue: Boolean? = null) {
        val next = forceValue ?: !isSelectionMode
        isSelectionMode = next
        if (!next) selectedIds.clear()
    }

    fun startSelectionWith(docId: String) {
        isSelectionMode = true
        if (!selectedIds.contains(docId)) {
            selectedIds.add(docId)
        }
    }

    fun toggleSelect(docId: String) {
        if (selectedIds.contains(docId)) {
            selectedIds.remove(docId)
        } else {
            selectedIds.add(docId)
        }
    }

    fun selectAll(docs: List<Document>) {
        if (selectedIds.size == docs.size && docs.isNotEmpty()) {
            selectedIds.clear()
        } else {
            selectedIds.clear()
            selectedIds.addAll(docs.map { it.id })
        }
    }

    fun requestRename(doc: Document) {
        activeSheetDoc = null
        docToRename = doc
        renameText = doc.title
    }

    fun requestEditTags(doc: Document) {
        activeSheetDoc = null
        docToEditTags = doc
    }

    fun requestDelete(doc: Document) {
        activeSheetDoc = null
        docsPendingDelete = listOf(doc)
    }

    fun requestBatchDelete(allDocs: List<Document>) {
        val targets = allDocs.filter { selectedIds.contains(it.id) }
        if (targets.isNotEmpty()) {
            docsPendingDelete = targets
        }
    }

    fun duplicate(doc: Document) {
        activeSheetDoc = null
        scope.launch {
            val copied = documentRepository.duplicateDocument(doc.id)
            val msg = if (copied != null) {
                "Salinan '${copied.title}' dibuat"
            } else {
                "Gagal menduplikasi berkas"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun starSelected() {
        val ids = selectedIds.toSet()
        if (ids.isEmpty()) return
        scope.launch {
            documentRepository.setStarBatch(ids, true)
            Toast.makeText(context, "${ids.size} berkas ditandai favorit", Toast.LENGTH_SHORT).show()
            toggleSelectionMode(false)
        }
    }
}

@Composable
fun rememberDocumentManageController(
    documentRepository: DocumentRepository,
    context: Context,
    scope: CoroutineScope = rememberCoroutineScope()
): DocumentManageController {
    return remember(documentRepository, context) {
        DocumentManageController(documentRepository, context, scope)
    }
}

@Composable
fun DocumentManagementToolbar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    selectedTag: String,
    onTagSelected: (String) -> Unit,
    sortOrder: DocumentSortOrder,
    onSortOrderSelected: (DocumentSortOrder) -> Unit,
    isSelectionMode: Boolean,
    onToggleSelectionMode: () -> Unit,
    showFiltersInitially: Boolean = true,
    modifier: Modifier = Modifier
) {
    var filtersVisible by remember { mutableStateOf(showFiltersInitially) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text("Cari nama dokumen atau teks OCR…", fontSize = 13.sp) },
            leadingIcon = {
                Icon(
                    AppIcons.Search,
                    contentDescription = "Cari",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(AppIcons.Close, contentDescription = "Bersihkan pencarian", modifier = Modifier.size(18.dp))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            singleLine = true
        )

        // Management Action Buttons Row: Filter | Urutkan | Pilih
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isFilterActive = filtersVisible || selectedTag != "Semua"
            ManagementControlChip(
                icon = AppIcons.FilterList,
                label = if (selectedTag == "Semua") "Filter" else selectedTag,
                isActive = isFilterActive,
                onClick = { filtersVisible = !filtersVisible },
                modifier = Modifier.weight(1f)
            )

            Box(modifier = Modifier.weight(1f)) {
                ManagementControlChip(
                    icon = AppIcons.Sort,
                    label = sortOrder.label,
                    isActive = sortOrder != DocumentSortOrder.NEWEST,
                    onClick = { sortMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth()
                )
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false }
                ) {
                    for (option in DocumentSortOrder.entries) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    option.label,
                                    fontWeight = if (option == sortOrder) FontWeight.Bold else FontWeight.Normal,
                                    color = if (option == sortOrder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            trailingIcon = {
                                if (option == sortOrder) {
                                    Icon(
                                        AppIcons.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            onClick = {
                                onSortOrderSelected(option)
                                sortMenuExpanded = false
                            }
                        )
                    }
                }
            }

            ManagementControlChip(
                icon = if (isSelectionMode) AppIcons.Close else AppIcons.SelectAll,
                label = if (isSelectionMode) "Selesai" else "Pilih",
                isActive = isSelectionMode,
                onClick = onToggleSelectionMode
            )
        }

        // Scrollable Tag Filter Chips
        AnimatedVisibility(
            visible = filtersVisible,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(DOCUMENT_FILTER_TAGS) { tag ->
                    val isSelected = tag == selectedTag
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .clickable { onTagSelected(tag) }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = tag,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManagementControlChip(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            )
            .border(
                width = 1.dp,
                color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.15f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.size(5.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun BatchManageActionBar(
    selectedCount: Int,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onStarSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "$selectedCount dipilih",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                TextButton(onClick = onSelectAll) {
                    Text(
                        if (selectedCount == totalCount && totalCount > 0) "Kosongkan" else "Semua",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = onStarSelected,
                    enabled = selectedCount > 0,
                    modifier = Modifier.size(40.dp)
                ) {
                    val starColor = if (LocalIsDarkTheme.current) AccentWarningDark else AccentWarning
                    Icon(
                        AppIcons.Star,
                        contentDescription = "Favoritkan",
                        tint = starColor.copy(alpha = if (selectedCount > 0) 1f else 0.35f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onDeleteSelected,
                    enabled = selectedCount > 0,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        AppIcons.Delete,
                        contentDescription = "Hapus terpilih",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = if (selectedCount > 0) 1f else 0.35f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        AppIcons.Close,
                        contentDescription = "Batal",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DocumentManageHost(
    controller: DocumentManageController,
    onOpenDocument: (Document) -> Unit,
    onShareDocument: (Document) -> Unit
) {
    // 1. Rich File Management Bottom Sheet
    val sheetDoc = controller.activeSheetDoc
    if (sheetDoc != null) {
        val dateStr = remember(sheetDoc.updatedAt) {
            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(sheetDoc.updatedAt))
        }
        val sizeKb = (sheetDoc.fileSize / 1024L).coerceAtLeast(1L)

        ModalBottomSheet(
            onDismissRequest = { controller.activeSheetDoc = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = sheetDoc.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$dateStr • ${sheetDoc.pageCount} Halaman • $sizeKb KB",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp)
                )

                ManageSheetRow(AppIcons.Description, "Buka di Offish Viewer", MaterialTheme.colorScheme.primary) {
                    controller.activeSheetDoc = null
                    onOpenDocument(sheetDoc)
                }
                ManageSheetRow(AppIcons.OpenInNew, "Buka dengan Aplikasi Lain", MaterialTheme.colorScheme.primary) {
                    controller.activeSheetDoc = null
                    FileUtils.openFile(controller.context, File(sheetDoc.pdfPath))
                }
                ManageSheetRow(AppIcons.Download, "Simpan ke Perangkat (Documents/Offish)", MaterialTheme.colorScheme.primary) {
                    controller.activeSheetDoc = null
                    controller.scope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            FileUtils.saveDocumentToPublicFolder(
                                context = controller.context,
                                sourceFile = File(sheetDoc.pdfPath),
                                desiredName = sheetDoc.title
                            )
                        }
                        val msg = if (saved != null) {
                            "Tersimpan di ${saved.displayPath}"
                        } else {
                            "Gagal menyimpan berkas ke penyimpanan perangkat"
                        }
                        Toast.makeText(controller.context, msg, Toast.LENGTH_LONG).show()
                    }
                }
                ManageSheetRow(AppIcons.Share, "Bagikan Dokumen", MaterialTheme.colorScheme.secondary) {
                    controller.activeSheetDoc = null
                    onShareDocument(sheetDoc)
                }
                ManageSheetRow(AppIcons.Edit, "Ubah Nama Berkas", MaterialTheme.colorScheme.primary) {
                    controller.requestRename(sheetDoc)
                }
                ManageSheetRow(AppIcons.Label, "Ubah Tag & Kategori", MaterialTheme.colorScheme.secondary) {
                    controller.requestEditTags(sheetDoc)
                }
                ManageSheetRow(AppIcons.ContentCopy, "Duplikat Berkas", MaterialTheme.colorScheme.primary) {
                    controller.duplicate(sheetDoc)
                }
                ManageSheetRow(AppIcons.Delete, "Hapus Dokumen", MaterialTheme.colorScheme.error, isDestructive = true) {
                    controller.requestDelete(sheetDoc)
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    // 2. Rename Dialog
    val renameDoc = controller.docToRename
    if (renameDoc != null) {
        AlertDialog(
            onDismissRequest = { controller.docToRename = null },
            title = { Text("Ubah Nama Dokumen", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = controller.renameText,
                    onValueChange = { controller.renameText = it.replace(Regex("[\\\\/:*?\"<>|]"), "_") },
                    label = { Text("Nama Dokumen") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = controller.renameText.trim()
                        if (trimmed.isNotEmpty()) {
                            controller.scope.launch {
                                controller.documentRepository.renameDocument(renameDoc.id, trimmed)
                                Toast.makeText(controller.context, "Nama berkas diperbarui", Toast.LENGTH_SHORT).show()
                            }
                            controller.docToRename = null
                        }
                    },
                    enabled = controller.renameText.trim().isNotEmpty(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.docToRename = null }) {
                    Text("Batal")
                }
            }
        )
    }

    // 3. Edit Tags Dialog
    val tagDoc = controller.docToEditTags
    if (tagDoc != null) {
        val chosenTags = remember(tagDoc.id) {
            mutableStateListOf<String>().apply { addAll(tagDoc.tags) }
        }
        AlertDialog(
            onDismissRequest = { controller.docToEditTags = null },
            title = { Text("Kategori & Tag Berkas", fontWeight = FontWeight.Bold) },
            text = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (tag in EDITABLE_DOCUMENT_TAGS) {
                        val active = chosenTags.any { it.equals(tag, ignoreCase = true) }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable {
                                    if (active) chosenTags.removeAll { it.equals(tag, ignoreCase = true) }
                                    else chosenTags.add(tag)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = tag,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        controller.scope.launch {
                            controller.documentRepository.updateTags(tagDoc.id, chosenTags.toList())
                            Toast.makeText(controller.context, "Tag berkas diperbarui", Toast.LENGTH_SHORT).show()
                        }
                        controller.docToEditTags = null
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.docToEditTags = null }) {
                    Text("Batal")
                }
            }
        )
    }

    // 4. Delete Confirmation Dialog (Single & Batch)
    val deleteTargets = controller.docsPendingDelete
    if (deleteTargets.isNotEmpty()) {
        val isSingle = deleteTargets.size == 1
        AlertDialog(
            onDismissRequest = { controller.docsPendingDelete = emptyList() },
            title = {
                Text(
                    if (isSingle) "Hapus Dokumen?" else "Hapus ${deleteTargets.size} Dokumen?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (isSingle) {
                        "Berkas \"${deleteTargets.first().title}\" akan dihapus permanen dari penyimpanan aplikasi."
                    } else {
                        "${deleteTargets.size} berkas terpilih akan dihapus permanen dari penyimpanan aplikasi."
                    },
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val idsToDelete = deleteTargets.map { it.id }
                        controller.scope.launch {
                            controller.documentRepository.deleteBatch(idsToDelete)
                            Toast.makeText(
                                controller.context,
                                if (idsToDelete.size == 1) "Dokumen dihapus" else "${idsToDelete.size} dokumen dihapus",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        controller.selectedIds.removeAll(idsToDelete.toSet())
                        if (controller.selectedIds.isEmpty()) controller.isSelectionMode = false
                        controller.docsPendingDelete = emptyList()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Hapus", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.docsPendingDelete = emptyList() }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun ManageSheetRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Text(
            text = label,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            color = if (isDestructive) tint else MaterialTheme.colorScheme.onSurface
        )
    }
}
