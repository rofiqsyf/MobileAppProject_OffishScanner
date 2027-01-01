package com.offish.app.presentation.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.data.repository.PresetRepository
import com.offish.app.data.repository.UserPreferencesRepository
import com.offish.app.domain.model.FilterType
import com.offish.app.domain.model.PdfPageSize
import com.offish.app.presentation.components.AppIcons
import com.offish.app.presentation.components.OffishBrandLogo
import com.offish.app.presentation.theme.PaletteNavy
import com.offish.app.presentation.theme.PaletteNavyLight
import com.offish.app.presentation.theme.PaletteTeal
import com.offish.app.presentation.theme.PaletteTealDark
import com.offish.app.presentation.theme.PaletteWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferencesRepository: UserPreferencesRepository,
    presetRepository: PresetRepository,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by preferencesRepository.preferences.collectAsState()
    val presets by presetRepository.presets.collectAsState()
    val customPresets = remember(presets) { presets.filter { it.isCustom } }

    var showFilterDialog by remember { mutableStateOf(false) }
    var showClearCacheConfirm by remember { mutableStateOf(false) }
    var showHybridDialog by remember { mutableStateOf(false) }
    var hybridUrlInput by remember(prefs.hybridServerUrl) { mutableStateOf(prefs.hybridServerUrl) }
    var hybridTokenInput by remember(prefs.hybridServerToken) { mutableStateOf(prefs.hybridServerToken) }
    var cacheSizeBytes by remember { mutableLongStateOf(0L) }

    val appVersion = remember(context) {
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var total = 0L
        dir.listFiles()?.forEach { f ->
            total += if (f.isDirectory) dirSize(f) else f.length()
        }
        return total
    }

    LaunchedEffect(Unit) {
        cacheSizeBytes = withContext(Dispatchers.IO) { dirSize(context.cacheDir) }
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Pengaturan",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            AppIcons.ArrowBack,
                            contentDescription = "Kembali"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // ==================== HERO BRAND CARD ====================
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        OffishBrandLogo(size = 50.dp)

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Offish Scanner",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                fontSize = 18.sp
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                "Pemindai & Editor Dokumen",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Versi $appVersion",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // ==================== SECTION 1: SCANNER & EXPORT ====================
            item { SectionHeader(title = "PEMINDAIAN & EKSPOR PDF") }

            item {
                SettingsGroupCard {
                    // 1. Default Filter
                    SettingRow(
                        icon = AppIcons.FilterAuto,
                        iconGradient = listOf(PaletteNavy, PaletteTeal),
                        title = "Filter Pemindaian Bawaan",
                        subtitle = "Diterapkan otomatis saat memindai dokumen baru",
                        onClick = { showFilterDialog = true }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    prefs.defaultFilter.displayName,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }
                            Icon(
                                AppIcons.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    SettingsDivider()

                    // 2. Default Export Quality / DPI (Full-width segmented control)
                    SettingSegmentedBlock(
                        icon = AppIcons.Tune,
                        iconGradient = listOf(PaletteTealDark, PaletteTeal),
                        title = "Kualitas Ekspor Bawaan",
                        subtitle = when (prefs.defaultDpi) {
                            150 -> "150 DPI — Ukuran Ringan (Hemat Ruang)"
                            200 -> "200 DPI — Sedang & Seimbang"
                            else -> "300 DPI — Kualitas Penuh Tajam"
                        },
                        options = listOf(
                            150 to "150 DPI",
                            200 to "200 DPI",
                            300 to "300 DPI"
                        ),
                        selected = prefs.defaultDpi,
                        onSelect = { dpi -> preferencesRepository.updatePreferences { it.copy(defaultDpi = dpi) } }
                    )

                    SettingsDivider()

                    // 3. Default Page Size (Localized labels)
                    SettingSegmentedBlock(
                        icon = AppIcons.Description,
                        iconGradient = listOf(PaletteNavyLight, PaletteTeal),
                        title = "Ukuran Kertas Bawaan",
                        subtitle = "Format halaman PDF saat diekspor dari editor",
                        options = listOf(
                            PdfPageSize.AUTO_FIT to "Rasio Asli",
                            PdfPageSize.A4 to "A4",
                            PdfPageSize.LETTER to "Letter"
                        ),
                        selected = prefs.defaultPageSize,
                        onSelect = { size -> preferencesRepository.updatePreferences { it.copy(defaultPageSize = size) } }
                    )

                    SettingsDivider()

                    // 4. Theme Mode
                    SettingSegmentedBlock(
                        icon = AppIcons.ThemePalette,
                        iconGradient = listOf(PaletteNavy, PaletteNavyLight),
                        title = "Tema Tampilan",
                        subtitle = when (prefs.themeMode) {
                            "light" -> "Selalu Terang (Editorial Paper)"
                            "dark" -> "Selalu Gelap (Midnight Navy)"
                            else -> "Mengikuti Pengaturan Sistem"
                        },
                        options = listOf(
                            "system" to "Otomatis",
                            "light" to "Terang",
                            "dark" to "Gelap"
                        ),
                        selected = prefs.themeMode,
                        onSelect = { mode -> preferencesRepository.updatePreferences { it.copy(themeMode = mode) } }
                    )
                }
            }

            // ==================== SECTION 2: STORAGE & PRIVACY ====================
            item { SectionHeader(title = "PENYIMPANAN & PRIVASI") }

            item {
                SettingsGroupCard {
                    SettingRow(
                        icon = AppIcons.CleaningServices,
                        iconGradient = listOf(Color(0xFF2E6B62), PaletteTeal),
                        title = "Cache Gambar Sementara",
                        subtitle = "Terpakai: ${formatBytes(cacheSizeBytes)} (tidak menghapus dokumen PDF tersimpan)"
                    ) {
                        OutlinedButton(
                            onClick = { showClearCacheConfirm = true },
                            enabled = cacheSizeBytes > 0L,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Bersihkan", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    SettingsDivider()

                    SettingRow(
                        icon = AppIcons.Security,
                        iconGradient = listOf(PaletteNavy, PaletteTealDark),
                        title = "Privasi Dokumen",
                        subtitle = "Dokumen diproses dan disimpan langsung di perangkat Anda."
                    ) {}

                    SettingsDivider()

                    SettingRow(
                        icon = AppIcons.ExportPdf,
                        iconGradient = listOf(PaletteTeal, PaletteNavy),
                        title = "Server Konversi",
                        subtitle = if (prefs.hybridServerEnabled && prefs.hybridServerUrl.isNotBlank()) {
                            prefs.hybridServerUrl
                        } else {
                            "Opsional • Gunakan server pribadi"
                        },
                        onClick = {
                            hybridUrlInput = prefs.hybridServerUrl
                            hybridTokenInput = prefs.hybridServerToken
                            showHybridDialog = true
                        }
                    ) {
                        Switch(
                            checked = prefs.hybridServerEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled && prefs.hybridServerUrl.isBlank()) {
                                    hybridUrlInput = prefs.hybridServerUrl
                                    hybridTokenInput = prefs.hybridServerToken
                                    showHybridDialog = true
                                } else {
                                    preferencesRepository.updatePreferences { it.copy(hybridServerEnabled = enabled) }
                                }
                            }
                        )
                    }
                }
            }

            // ==================== SECTION 3: CUSTOM PRESETS ====================
            item { SectionHeader(title = "PRESET FILTER KUSTOM (${customPresets.size}/10)") }

            item {
                SettingsGroupCard {
                    if (customPresets.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "Belum Ada Preset Kustom",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "Buka menu \"Atur\" di Editor Halaman lalu ketuk \"Simpan Preset\" untuk menyimpan racikan filter favorit Anda.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    } else {
                        customPresets.forEachIndexed { idx, preset ->
                            if (idx > 0) SettingsDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        preset.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${preset.settings.filterType.displayName} • Kecerahan ${preset.settings.brightness} • Kontras ${preset.settings.contrast}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        presetRepository.deleteCustomPreset(preset.id)
                                        Toast.makeText(context, "Preset '${preset.name}' dihapus", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Icon(
                                        AppIcons.Delete,
                                        contentDescription = "Hapus preset",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showHybridDialog) {
            val trimmedCheck = hybridUrlInput.trim()
            val urlIsInvalid = trimmedCheck.isNotEmpty() &&
                !com.offish.app.engine.word.HybridServerConverter.isValidServerUrl(trimmedCheck)
            AlertDialog(
                onDismissRequest = { showHybridDialog = false },
                title = { Text("Server Konversi", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Masukkan alamat server konversi pribadi Anda. Kosongkan untuk memproses langsung di perangkat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = hybridUrlInput,
                            onValueChange = { hybridUrlInput = it },
                            label = { Text("Alamat URL Server") },
                            isError = urlIsInvalid,
                            supportingText = if (urlIsInvalid) {
                                { Text("Awali dengan http:// atau https://") }
                            } else null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = hybridTokenInput,
                            onValueChange = { hybridTokenInput = it },
                            label = { Text("Token Akses (opsional)") },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !urlIsInvalid,
                        onClick = {
                            val trimmedUrl = hybridUrlInput.trim()
                            preferencesRepository.updatePreferences {
                                it.copy(
                                    hybridServerUrl = trimmedUrl,
                                    hybridServerToken = hybridTokenInput.trim(),
                                    hybridServerEnabled = true
                                )
                            }
                            showHybridDialog = false
                            Toast.makeText(
                                context,
                                if (trimmedUrl.isNotBlank()) "Pengaturan server disimpan" else "Konversi diatur ke perangkat",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    ) { Text("Simpan") }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            preferencesRepository.updatePreferences { it.copy(hybridServerEnabled = false) }
                            showHybridDialog = false
                        }
                    ) { Text("Matikan") }
                }
            )
        }

        // Scrollable Default Filter Dialog
        if (showFilterDialog) {
            AlertDialog(
                onDismissRequest = { showFilterDialog = false },
                title = { Text("Pilih Filter Bawaan", fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        FilterType.entries.forEach { fType ->
                            val isSelected = fType == prefs.defaultFilter
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        preferencesRepository.updatePreferences { it.copy(defaultFilter = fType) }
                                        showFilterDialog = false
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = {
                                        preferencesRepository.updatePreferences { it.copy(defaultFilter = fType) }
                                        showFilterDialog = false
                                    },
                                    colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        fType.displayName,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        fType.description,
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showFilterDialog = false }) {
                        Text("Tutup")
                    }
                }
            )
        }

        // Clear Cache Confirmation Dialog
        if (showClearCacheConfirm) {
            AlertDialog(
                onDismissRequest = { showClearCacheConfirm = false },
                title = { Text("Bersihkan Cache Sementara?", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Berkas sementara sebesar ${formatBytes(cacheSizeBytes)} akan dihapus. Dokumen PDF Anda di Pustaka tetap aman.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showClearCacheConfirm = false
                            scope.launch(Dispatchers.IO) {
                                context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                                val remaining = dirSize(context.cacheDir)
                                withContext(Dispatchers.Main) {
                                    cacheSizeBytes = remaining
                                    Toast.makeText(context, "Cache berhasil dibersihkan", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Bersihkan")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearCacheConfirm = false }) {
                        Text("Batal")
                    }
                }
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    )
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    iconGradient: List<Color>,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Brush.linearGradient(iconGradient)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = PaletteWhite, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        trailing()
    }
}

@Composable
private fun <T> SettingSegmentedBlock(
    icon: ImageVector,
    iconGradient: List<Color>,
    title: String,
    subtitle: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Brush.linearGradient(iconGradient)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = PaletteWhite, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for ((value, label) in options) {
                val isSelected = value == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .clickable { onSelect(value) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
