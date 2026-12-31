package com.offish.app.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.domain.model.Document
import com.offish.app.presentation.theme.AccentWarning
import com.offish.app.presentation.theme.AccentWarningDark
import com.offish.app.presentation.theme.LocalIsDarkTheme
import com.offish.app.presentation.theme.PaletteNavy
import com.offish.app.presentation.theme.PaletteTeal
import com.offish.app.presentation.theme.PaletteWhite
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocumentCard(
    document: Document,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onToggleStar: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null
) {
    val isDark = LocalIsDarkTheme.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.985f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 400f),
        label = "docScale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        label = "docBorder"
    )

    val primaryTag = document.tags.firstOrNull() ?: "PDF"
    val tagAccent = when (primaryTag.uppercase(Locale.ROOT)) {
        "SCAN" -> if (isDark) Color(0xFF7DD3FC) else Color(0xFF1E5A78)
        "WORD" -> if (isDark) Color(0xFF93C5FD) else Color(0xFF2B4C7E)
        "KTP" -> if (isDark) Color(0xFF6EE7B7) else Color(0xFF1F6E58)
        "MERGE" -> if (isDark) Color(0xFFC4B5FD) else Color(0xFF5B4B8A)
        "SPLIT" -> if (isDark) Color(0xFFFDBA74) else Color(0xFF9A5B25)
        "KOMPRES" -> if (isDark) Color(0xFFFDE68A) else Color(0xFF8C6220)
        "PENTING" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }
    val tagBg = tagAccent.copy(alpha = if (isDark) 0.20f else 0.12f)

    val dateStr = remember(document.updatedAt) {
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(document.updatedAt))
    }
    val sizeKb = (document.fileSize / 1024L).coerceAtLeast(1L)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .border(
                width = if (isSelected) 1.6.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(18.dp)
            )
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                interactionSource = interactionSource,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isPressed) 0.5.dp else 1.5.dp
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // High-contrast Navy->Teal document emblem across both Light & Dark themes
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(PaletteNavy, PaletteTeal)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val docIcon = when {
                        document.pdfPath.endsWith(".docx", ignoreCase = true) ||
                            document.pdfPath.endsWith(".doc", ignoreCase = true) ||
                            primaryTag.equals("WORD", ignoreCase = true) -> AppIcons.TextSnippet
                        primaryTag.equals("KTP", ignoreCase = true) -> AppIcons.Badge
                        primaryTag.equals("MERGE", ignoreCase = true) -> AppIcons.MergePdf
                        primaryTag.equals("TANDA TANGAN", ignoreCase = true) -> AppIcons.Draw
                        primaryTag.equals("WATERMARK", ignoreCase = true) -> AppIcons.BrandingWatermark
                        else -> AppIcons.Description
                    }
                    Icon(
                        docIcon,
                        contentDescription = null,
                        tint = PaletteWhite,
                        modifier = Modifier.size(23.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = document.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(tagBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = primaryTag.uppercase(Locale.ROOT),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = tagAccent
                            )
                        }

                        Text(
                            text = "$dateStr • ${document.pageCount} Hal • $sizeKb KB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isSelectionMode) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .border(
                                width = 2.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                AppIcons.Check,
                                contentDescription = "Dipilih",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                } else {
                    IconButton(
                        onClick = onToggleStar,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            if (document.isStarred) AppIcons.Star else AppIcons.StarOutline,
                            contentDescription = "Favorit",
                            tint = if (document.isStarred) {
                                if (isDark) AccentWarningDark else AccentWarning
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = onMenuClick,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            AppIcons.MoreVert,
                            contentDescription = "Menu lainnya",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (!isSelectionMode && (onEdit != null || onDelete != null)) {
                HorizontalDivider(
                    thickness = 0.6.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onEdit != null) {
                        CardQuickActionButton(
                            icon = AppIcons.Edit,
                            label = "Ubah Nama",
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = onEdit,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    CardQuickActionButton(
                        icon = AppIcons.Share,
                        label = "Bagikan",
                        tint = MaterialTheme.colorScheme.secondary,
                        onClick = onShare,
                        modifier = Modifier.weight(1f)
                    )
                    if (onDelete != null) {
                        CardQuickActionButton(
                            icon = AppIcons.Delete,
                            label = "Hapus",
                            tint = MaterialTheme.colorScheme.error,
                            onClick = onDelete,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CardQuickActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 7.dp, horizontal = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.size(5.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
