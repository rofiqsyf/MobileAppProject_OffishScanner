package com.offish.app.presentation.home

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import com.offish.app.presentation.components.AppIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.data.repository.DocumentSortOrder
import com.offish.app.domain.model.Document
import com.offish.app.domain.model.ToolType
import com.offish.app.presentation.components.BatchManageActionBar
import com.offish.app.presentation.components.DocumentCard
import com.offish.app.presentation.components.DocumentManageHost
import com.offish.app.presentation.components.DocumentManagementToolbar
import com.offish.app.presentation.components.OffishBrandLogo
import com.offish.app.presentation.components.OffishEmptyState
import com.offish.app.presentation.components.ToolCard
import com.offish.app.presentation.components.rememberDocumentManageController
import com.offish.app.presentation.theme.PaletteNavy
import com.offish.app.presentation.theme.PaletteSkyBlue
import com.offish.app.presentation.theme.PaletteTeal
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    documentRepository: DocumentRepository,
    onStartScan: () -> Unit,
    onOpenTool: (ToolType) -> Unit,
    onOpenDocument: (Document) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
    onShareDocument: (Document) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val documents by documentRepository.documents.collectAsState()
    val manageController = rememberDocumentManageController(documentRepository, context, scope)

    var searchQuery by remember { mutableStateOf("") }
    var selectedTag by remember { mutableStateOf("Semua") }
    var sortOrder by remember { mutableStateOf(DocumentSortOrder.NEWEST) }

    val filteredDocuments = remember(documents, searchQuery, selectedTag, sortOrder) {
        documentRepository.filterAndSort(searchQuery, selectedTag, sortOrder)
    }
    val visibleDocuments = remember(filteredDocuments, searchQuery, selectedTag) {
        if (searchQuery.isBlank() && selectedTag == "Semua") {
            filteredDocuments.take(12)
        } else {
            filteredDocuments
        }
    }

    val allTools = remember {
        listOf(
            ToolType.IMAGE_TO_PDF,
            ToolType.ID_CARD,
            ToolType.WORD_TO_PDF,
            ToolType.PDF_TO_WORD,
            ToolType.MERGE,
            ToolType.SPLIT,
            ToolType.COMPRESS,
            ToolType.SIGNATURE,
            ToolType.WATERMARK,
            ToolType.ORGANIZE
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Vector Mascot & Document Brand Logo
                        OffishBrandLogo(size = 38.dp)

                        Column {
                            Text(
                                "Offish Scanner",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 20.sp
                            )
                            Text(
                                "Pemindai & Editor PDF 100% Offline",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenLibrary) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                AppIcons.Folder,
                                contentDescription = "Pustaka",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                AppIcons.Settings,
                                contentDescription = "Pengaturan",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            val fabInteraction = remember { MutableInteractionSource() }
            val isFabPressed by fabInteraction.collectIsPressedAsState()
            val fabScale by animateFloatAsState(
                targetValue = if (isFabPressed) 0.92f else 1.0f,
                animationSpec = spring(dampingRatio = 0.5f, stiffness = 400f),
                label = "fabScale"
            )

            FloatingActionButton(
                onClick = onStartScan,
                interactionSource = fabInteraction,
                modifier = Modifier.scale(fabScale),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape
            ) {
                Icon(
                    AppIcons.CameraAlt,
                    contentDescription = "Pindai Dokumen",
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Interactive Scan Banner (Notion/Linear aesthetic)
            item {
                val bannerInteraction = remember { MutableInteractionSource() }
                val isBannerPressed by bannerInteraction.collectIsPressedAsState()
                val bannerScale by animateFloatAsState(
                    targetValue = if (isBannerPressed) 0.98f else 1.0f,
                    animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
                    label = "bannerScale"
                )

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .scale(bannerScale)
                        .clickable(
                            interactionSource = bannerInteraction,
                            indication = null
                        ) { onStartScan() },
                    shape = RoundedCornerShape(24.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = PaletteSkyBlue.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(22.dp)
                            )
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(PaletteNavy, PaletteTeal)
                                )
                            )
                            .padding(20.dp)
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFFC8D9E6).copy(alpha = 0.25f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            "100% OFFLINE • PRIVASI AMAN UU PDP",
                                            color = Color(0xFFC8D9E6),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 9.sp
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))

                                    Text(
                                        "Pindai Dokumen Cerdas",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Black
                                    )
                                    Text(
                                        "Auto-crop deteksi 4 sudut, perataan homografi, dan 8 filter teks jernih bebas watermark.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White.copy(alpha = 0.9f),
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.size(12.dp))

                                Box(
                                    modifier = Modifier
                                        .size(62.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFC8D9E6).copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        AppIcons.CameraAlt,
                                        contentDescription = null,
                                        tint = Color(0xFFC8D9E6),
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(18.dp))

                            Button(
                                onClick = onStartScan,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFC8D9E6),
                                    contentColor = Color(0xFF2F4156)
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Mulai Pindai Sekarang", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // Quick Toolkit Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Alat Cepat PDF & Dokumen",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Buka Pustaka",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { onOpenLibrary() }
                    )
                }
            }

            // Quick Tools Grid (2 columns)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (chunk in allTools.chunked(2)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            for (t in chunk) {
                                ToolCard(
                                    tool = t,
                                    onClick = { onOpenTool(t) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (chunk.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // Recent Documents Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Kelola Dokumen Terbaru",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (documents.isNotEmpty()) {
                        Text(
                            "${filteredDocuments.size} berkas",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { onOpenLibrary() }
                        )
                    }
                }
            }

            if (documents.isNotEmpty()) {
                item {
                    DocumentManagementToolbar(
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        selectedTag = selectedTag,
                        onTagSelected = { selectedTag = it },
                        sortOrder = sortOrder,
                        onSortOrderSelected = { sortOrder = it },
                        isSelectionMode = manageController.isSelectionMode,
                        onToggleSelectionMode = { manageController.toggleSelectionMode() },
                        showFiltersInitially = false
                    )
                }

                item {
                    AnimatedVisibility(visible = manageController.isSelectionMode) {
                        BatchManageActionBar(
                            selectedCount = manageController.selectedIds.size,
                            totalCount = visibleDocuments.size,
                            onSelectAll = { manageController.selectAll(visibleDocuments) },
                            onStarSelected = { manageController.starSelected() },
                            onDeleteSelected = { manageController.requestBatchDelete(visibleDocuments) },
                            onCancel = { manageController.toggleSelectionMode(false) }
                        )
                    }
                }
            }

            // Recent Documents List or Rich Empty State
            if (documents.isEmpty()) {
                item {
                    OffishEmptyState(
                        title = "Mulai Bersama Offish Scanner",
                        description = "Dokumen hasil scan kamera dan konversi PDF akan tersimpan secara otomatis, aman, dan privat di perangkat Anda.",
                        actionLabel = "Pindai Dokumen Pertama",
                        onActionClick = onStartScan,
                        secondaryActionLabel = "Konversi Word ke PDF",
                        onSecondaryActionClick = { onOpenTool(ToolType.WORD_TO_PDF) }
                    )
                }
            } else if (visibleDocuments.isEmpty()) {
                item {
                    OffishEmptyState(
                        title = "Berkas Tidak Ditemukan",
                        description = "Tidak ada berkas yang cocok dengan pencarian atau filter aktif.",
                        actionLabel = "Reset Filter & Pencarian",
                        onActionClick = {
                            searchQuery = ""
                            selectedTag = "Semua"
                        }
                    )
                }
            } else {
                items(visibleDocuments, key = { it.id }) { doc ->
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
                        onShare = { onShareDocument(doc) },
                        onToggleStar = {
                            scope.launch { documentRepository.toggleStar(doc.id) }
                        },
                        onMenuClick = { manageController.activeSheetDoc = doc },
                        onEdit = { manageController.requestRename(doc) },
                        onDelete = { manageController.requestDelete(doc) },
                        isSelectionMode = manageController.isSelectionMode,
                        isSelected = isSelected,
                        onLongClick = { manageController.startSelectionWith(doc.id) }
                    )
                }
                if (filteredDocuments.size > visibleDocuments.size) {
                    item {
                        Button(
                            onClick = onOpenLibrary,
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Text(
                                "Lihat Semua (${filteredDocuments.size}) di Pustaka",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        DocumentManageHost(
            controller = manageController,
            onOpenDocument = onOpenDocument,
            onShareDocument = onShareDocument
        )
    }
}
