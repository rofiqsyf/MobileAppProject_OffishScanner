package com.offish.app.presentation.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.data.repository.DocumentSortOrder
import com.offish.app.domain.model.Document
import com.offish.app.presentation.components.AppIcons
import com.offish.app.presentation.components.BatchManageActionBar
import com.offish.app.presentation.components.DocumentCard
import com.offish.app.presentation.components.DocumentManageHost
import com.offish.app.presentation.components.DocumentManagementToolbar
import com.offish.app.presentation.components.OffishEmptyState
import com.offish.app.presentation.components.rememberDocumentManageController
import com.offish.app.util.FileUtils
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    documentRepository: DocumentRepository,
    onNavigateBack: () -> Unit,
    onOpenDocument: (Document) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manageController = rememberDocumentManageController(documentRepository, context, scope)

    var searchQuery by remember { mutableStateOf("") }
    var selectedTag by remember { mutableStateOf("Semua") }
    var sortOrder by remember { mutableStateOf(DocumentSortOrder.NEWEST) }

    val allDocuments by documentRepository.documents.collectAsState()
    val filteredList = remember(allDocuments, searchQuery, selectedTag, sortOrder) {
        documentRepository.filterAndSort(searchQuery, selectedTag, sortOrder)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pustaka Dokumen", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    if (allDocuments.isNotEmpty()) {
                        IconButton(onClick = { manageController.toggleSelectionMode() }) {
                            Icon(
                                if (manageController.isSelectionMode) AppIcons.Close else AppIcons.SelectAll,
                                contentDescription = if (manageController.isSelectionMode) "Selesai memilih" else "Pilih banyak",
                                tint = MaterialTheme.colorScheme.primary
                            )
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
        ) {
            DocumentManagementToolbar(
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                selectedTag = selectedTag,
                onTagSelected = { selectedTag = it },
                sortOrder = sortOrder,
                onSortOrderSelected = { sortOrder = it },
                isSelectionMode = manageController.isSelectionMode,
                onToggleSelectionMode = { manageController.toggleSelectionMode() },
                showFiltersInitially = true,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            AnimatedVisibility(visible = manageController.isSelectionMode) {
                BatchManageActionBar(
                    selectedCount = manageController.selectedIds.size,
                    totalCount = filteredList.size,
                    onSelectAll = { manageController.selectAll(filteredList) },
                    onStarSelected = { manageController.starSelected() },
                    onDeleteSelected = { manageController.requestBatchDelete(filteredList) },
                    onCancel = { manageController.toggleSelectionMode(false) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            Text(
                "${filteredList.size} berkas ditemukan",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
            )

            if (filteredList.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    OffishEmptyState(
                        title = when {
                            allDocuments.isEmpty() -> "Pustaka Masih Kosong"
                            searchQuery.isNotBlank() -> "Tidak Ada Hasil"
                            else -> "Kategori Masih Kosong"
                        },
                        description = when {
                            allDocuments.isEmpty() -> "Belum ada dokumen tersimpan. Mulai pindai dokumen atau konversi berkas dari halaman Beranda."
                            searchQuery.isNotBlank() -> "Tidak ditemukan berkas yang cocok dengan '$searchQuery'. Periksa ejaan atau ubah kata kunci."
                            else -> "Belum ada dokumen yang tersimpan dengan filter '$selectedTag'."
                        },
                        actionLabel = when {
                            allDocuments.isEmpty() -> "Kembali ke Beranda"
                            searchQuery.isNotBlank() || selectedTag != "Semua" -> "Reset Filter & Pencarian"
                            else -> null
                        },
                        onActionClick = when {
                            allDocuments.isEmpty() -> onNavigateBack
                            searchQuery.isNotBlank() || selectedTag != "Semua" -> {
                                {
                                    searchQuery = ""
                                    selectedTag = "Semua"
                                }
                            }
                            else -> null
                        }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredList, key = { it.id }) { doc ->
                        val isSelected = manageController.selectedIds.contains(doc.id)
                        DocumentCard(
                            document = doc,
                            onClick = {
                                if (manageController.isSelectionMode) {
                                    manageController.toggleSelect(doc.id)
                                } else {
                                    onOpenDocument(doc)
                                }
                            },
                            onShare = { FileUtils.shareFile(context, File(doc.pdfPath)) },
                            onToggleStar = { scope.launch { documentRepository.toggleStar(doc.id) } },
                            onMenuClick = { manageController.activeSheetDoc = doc },
                            onEdit = { manageController.requestRename(doc) },
                            onDelete = { manageController.requestDelete(doc) },
                            isSelectionMode = manageController.isSelectionMode,
                            isSelected = isSelected,
                            onLongClick = { manageController.startSelectionWith(doc.id) }
                        )
                    }
                }
            }
        }

        DocumentManageHost(
            controller = manageController,
            onOpenDocument = onOpenDocument,
            onShareDocument = { doc -> FileUtils.shareFile(context, File(doc.pdfPath)) }
        )
    }
}
