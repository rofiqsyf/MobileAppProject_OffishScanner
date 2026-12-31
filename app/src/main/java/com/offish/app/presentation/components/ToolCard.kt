package com.offish.app.presentation.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.domain.model.ToolType
import com.offish.app.presentation.theme.PaletteNavy
import com.offish.app.presentation.theme.PaletteNavyLight
import com.offish.app.presentation.theme.PaletteTeal
import com.offish.app.presentation.theme.PaletteTealDark
import com.offish.app.presentation.theme.PaletteWhite

@Composable
fun ToolCard(
    tool: ToolType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 400f),
        label = "cardScale"
    )

    // Cohesive Nordic Slate / Navy / Teal executive tones (eliminating jarring rainbow clashes)
    val (icon, gradient) = when (tool) {
        ToolType.WORD_TO_PDF -> AppIcons.Description to listOf(PaletteNavy, Color(0xFF3B5A78))
        ToolType.PDF_TO_WORD -> AppIcons.TextSnippet to listOf(Color(0xFF335C7A), PaletteTeal)
        ToolType.MERGE -> AppIcons.MergePdf to listOf(PaletteTealDark, PaletteTeal)
        ToolType.SPLIT -> AppIcons.ContentCut to listOf(Color(0xFF5D5C76), Color(0xFF7A7392))
        ToolType.COMPRESS -> AppIcons.Compress to listOf(Color(0xFF7A5B3E), Color(0xFF99734F))
        ToolType.ORGANIZE -> AppIcons.ViewCarousel to listOf(Color(0xFF3D526B), Color(0xFF56738E))
        ToolType.IMAGE_TO_PDF -> AppIcons.PhotoLibrary to listOf(Color(0xFF2E6B62), Color(0xFF45877C))
        ToolType.SIGNATURE -> AppIcons.Draw to listOf(Color(0xFF7F3E48), Color(0xFF9E5560))
        ToolType.WATERMARK -> AppIcons.BrandingWatermark to listOf(PaletteNavyLight, PaletteTeal)
        ToolType.PROTECT -> AppIcons.Lock to listOf(PaletteNavy, PaletteNavyLight)
        ToolType.ID_CARD -> AppIcons.Badge to listOf(Color(0xFF2E5B73), Color(0xFF4F829B))
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 128.dp)
            .scale(scale)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(18.dp)
            )
            .clip(RoundedCornerShape(18.dp))
            .clickable(interactionSource = interactionSource) { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isPressed) 0.5.dp else 1.5.dp
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(gradient)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = tool.title,
                    tint = PaletteWhite,
                    modifier = Modifier.size(21.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = tool.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = tool.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    lineHeight = 14.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
