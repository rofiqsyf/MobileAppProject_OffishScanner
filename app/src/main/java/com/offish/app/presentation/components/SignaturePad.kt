package com.offish.app.presentation.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

data class SignaturePath(
    val points: List<Offset>,
    val color: Color,
    val strokeWidth: Float
)

@Composable
fun SignaturePad(
    onSignatureSaved: (Bitmap) -> Unit,
    modifier: Modifier = Modifier
) {
    val paths = remember { mutableStateListOf<SignaturePath>() }
    val currentPathPoints = remember { mutableStateListOf<Offset>() }
    var currentColor by remember { mutableStateOf(Color.Black) }
    var strokeWidth by remember { mutableStateOf(7f) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Tanda Tangan Digital",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Goreskan tanda tangan Anda di area putih di bawah ini",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 12.dp)
        )

        // Canvas Drawing Area (white ink pad simulating real paper)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .pointerInput(currentColor, strokeWidth) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            currentPathPoints.clear()
                            currentPathPoints.add(offset)
                        },
                        onDragEnd = {
                            if (currentPathPoints.isNotEmpty()) {
                                paths.add(SignaturePath(currentPathPoints.toList(), currentColor, strokeWidth))
                                currentPathPoints.clear()
                            }
                        },
                        onDragCancel = { currentPathPoints.clear() },
                        onDrag = { change, _ ->
                            change.consume()
                            currentPathPoints.add(change.position)
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(220.dp)) {
                fun drawSingleStroke(pts: List<Offset>, color: Color, width: Float) {
                    if (pts.isEmpty()) return
                    if (pts.size == 1) {
                        drawCircle(color = color, radius = width / 2f, center = pts.first())
                    } else {
                        val composePath = Path().apply {
                            moveTo(pts.first().x, pts.first().y)
                            for (i in 1 until pts.size) {
                                lineTo(pts[i].x, pts[i].y)
                            }
                        }
                        drawPath(
                            path = composePath,
                            color = color,
                            style = Stroke(
                                width = width,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                }

                for (p in paths) {
                    drawSingleStroke(p.points, p.color, p.strokeWidth)
                }
                drawSingleStroke(currentPathPoints, currentColor, strokeWidth)
            }
        }

        // Ink Color, Stroke Width & Undo Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // Black Ink
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black, CircleShape)
                        .border(
                            width = if (currentColor == Color.Black) 2.5.dp else 1.dp,
                            color = if (currentColor == Color.Black) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable { currentColor = Color.Black }
                )
                // Navy/Blue Ink
                val blueInk = Color(0xFF1B4D89)
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(blueInk, CircleShape)
                        .border(
                            width = if (currentColor == blueInk) 2.5.dp else 1.dp,
                            color = if (currentColor == blueInk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable { currentColor = blueInk }
                )

                // Stroke Width Selector (Tipis / Sedang / Tebal) — clearly visible in both Light & Dark modes
                listOf(4f to 8.dp, 7f to 12.dp, 11f to 16.dp).forEach { (w, dotSize) ->
                    val isSelected = strokeWidth == w
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .border(
                                width = if (isSelected) 1.5.dp else 0.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { strokeWidth = w },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(dotSize)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    CircleShape
                                )
                        )
                    }
                }
            }

            IconButton(
                onClick = { if (paths.isNotEmpty()) paths.removeAt(paths.lastIndex) },
                enabled = paths.isNotEmpty()
            ) {
                Icon(
                    AppIcons.Undo,
                    contentDescription = "Urungkan goresan",
                    tint = if (paths.isNotEmpty()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { paths.clear() },
                enabled = paths.isNotEmpty(),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Bersihkan")
            }
            Button(
                onClick = {
                    if (paths.isNotEmpty()) {
                        val bitmap = exportSignatureBitmap(paths, 600, 300)
                        onSignatureSaved(bitmap)
                    }
                },
                enabled = paths.isNotEmpty(),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("Gunakan")
            }
        }
    }
}

private fun exportSignatureBitmap(paths: List<SignaturePath>, targetWidth: Int = 800, targetHeight: Int = 400): Bitmap {
    val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)

    var minX = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE

    for (p in paths) {
        for (pt in p.points) {
            if (pt.x < minX) minX = pt.x
            if (pt.x > maxX) maxX = pt.x
            if (pt.y < minY) minY = pt.y
            if (pt.y > maxY) maxY = pt.y
        }
    }

    if (minX > maxX || minY > maxY) return bitmap

    val pad = 20f
    val rawW = (maxX - minX).coerceAtLeast(10f)
    val rawH = (maxY - minY).coerceAtLeast(10f)

    val scale = minOf(
        (targetWidth - pad * 2f) / rawW,
        (targetHeight - pad * 2f) / rawH
    )

    val offsetX = (targetWidth - rawW * scale) / 2f - minX * scale
    val offsetY = (targetHeight - rawH * scale) / 2f - minY * scale

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }

    for (p in paths) {
        if (p.points.isEmpty()) continue
        paint.color = p.color.toArgb()
        val scaledWidth = (p.strokeWidth * scale).coerceAtLeast(2f)
        if (p.points.size == 1) {
            paint.style = AndroidPaint.Style.FILL
            val pt = p.points.first()
            canvas.drawCircle(pt.x * scale + offsetX, pt.y * scale + offsetY, scaledWidth / 2f, paint)
        } else {
            paint.style = AndroidPaint.Style.STROKE
            paint.strokeWidth = scaledWidth
            val androidPath = android.graphics.Path()
            androidPath.moveTo(p.points.first().x * scale + offsetX, p.points.first().y * scale + offsetY)
            for (i in 1 until p.points.size) {
                androidPath.lineTo(p.points[i].x * scale + offsetX, p.points[i].y * scale + offsetY)
            }
            canvas.drawPath(androidPath, paint)
        }
    }

    return bitmap
}
