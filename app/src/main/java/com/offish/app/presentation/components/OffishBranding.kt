package com.offish.app.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offish.app.R
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * Modern Minimalist Professional Logo:
 * Betta fish mascot with document sheet inside navy squircle.
 */
@Composable
fun OffishBrandLogo(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp
) {
    Image(
        painter = painterResource(id = R.drawable.app_logo),
        contentDescription = "Offish Scanner Logo",
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.22f))
    )
}

/**
 * Rich, engaging Empty State component with cute mascot and direct CTAs.
 * Eliminates blank/dead feelings and guides users instantly.
 */
@Composable
fun OffishEmptyState(
    title: String,
    description: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Mascot Illustration Container with ambient halo
        Box(
            modifier = Modifier
                .size(110.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0x40C8D9E6),
                            Color(0x20567C8D),
                            Color.Transparent
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            OffishBrandLogo(size = 76.dp)
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        if (actionLabel != null && onActionClick != null) {
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onActionClick,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(48.dp)
            ) {
                Text(actionLabel, fontWeight = FontWeight.Bold)
            }
        }

        if (secondaryActionLabel != null && onSecondaryActionClick != null) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onSecondaryActionClick,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(44.dp)
            ) {
                Text(secondaryActionLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Shimmer Loading Skeleton for smooth micro-interactions while processing.
 */
@Composable
fun ShimmerSkeletonBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translateAnim by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerTranslate"
    )

    val shimmerColors = listOf(
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    )

    val brush = Brush.linearGradient(
        colors = shimmerColors,
        start = Offset.Zero,
        end = Offset(x = translateAnim, y = translateAnim)
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush)
    )
}

/**
 * Refined Cold-Launch Splash Animation:
 * Minimal Nordic Navy canvas where a sleek Betta silhouette glides smoothly along a damped
 * S-curve with gentle tail-fin undulation, comes to rest over a crisp document sheet,
 * and seamlessly resolves into the official Offish logo tile.
 */
@Composable
fun OffishSplashOverlay(
    onFinished: () -> Unit
) {
    val timeline = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        timeline.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1550, easing = LinearEasing)
        )
        delay(220)
        exitAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
        )
        onFinished()
    }

    val t = timeline.value
    val easeSwim = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    // Phase timings (0..1)
    val docAlpha = (t / 0.28f).coerceIn(0f, 1f)
    val docScale = 0.90f + 0.10f * easeSwim.transform((t / 0.35f).coerceIn(0f, 1f))

    val swimRaw = ((t - 0.08f) / 0.58f).coerceIn(0f, 1f)
    val swimP = easeSwim.transform(swimRaw)
    val fishVisible = if (t < 0.06f) 0f else if (t < 0.14f) (t - 0.06f) / 0.08f else 1f

    // Cross-fade smoothly into the crisp official R.drawable.app_logo once fish rests
    val logoMorph = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
        .transform(((t - 0.62f) / 0.20f).coerceIn(0f, 1f))
    val wordmarkAlpha = CubicBezierEasing(0.2f, 0f, 0.2f, 1f)
        .transform(((t - 0.72f) / 0.20f).coerceIn(0f, 1f))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = exitAlpha.value }
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF33475D), Color(0xFF233243)),
                    radius = 1200f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(168.dp),
                contentAlignment = Alignment.Center
            ) {
                // Vector scene (sheet + swimming betta silhouette) cross-fades cleanly into real logo
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = (1f - logoMorph * 0.92f).coerceIn(0f, 1f) }
                ) {
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val unit = size.minDimension / 168f

                    // 1. Subtle rounded-square logo tile outline settling behind the sheet
                    if (t > 0.50f) {
                        val tileAlpha = (((t - 0.50f) / 0.22f).coerceIn(0f, 1f)) * 0.55f
                        drawRoundRect(
                            color = Color(0xFF2F4156).copy(alpha = tileAlpha),
                            topLeft = Offset(cx - 60f * unit, cy - 60f * unit),
                            size = Size(120f * unit, 120f * unit),
                            cornerRadius = CornerRadius(27f * unit, 27f * unit)
                        )
                    }

                    // 2. Crisp minimalist document sheet (matches R.drawable.app_logo geometry)
                    val docW = 54f * unit * docScale
                    val docH = 72f * unit * docScale
                    val fold = 13f * unit * docScale
                    val docL = cx - docW * 0.56f
                    val docT = cy - docH * 0.50f

                    val sheetPath = Path().apply {
                        moveTo(docL + fold, docT)
                        lineTo(docL + docW - 4f * unit, docT)
                        quadraticTo(docL + docW, docT, docL + docW, docT + 4f * unit)
                        lineTo(docL + docW, docT + docH - 4f * unit)
                        quadraticTo(docL + docW, docT + docH, docL + docW - 4f * unit, docT + docH)
                        lineTo(docL + 4f * unit, docT + docH)
                        quadraticTo(docL, docT + docH, docL, docT + docH - 4f * unit)
                        lineTo(docL, docT + fold)
                        close()
                    }
                    drawPath(sheetPath, color = Color(0xFFF6F2ED).copy(alpha = docAlpha))

                    val foldPath = Path().apply {
                        moveTo(docL, docT + fold)
                        lineTo(docL + fold, docT + fold)
                        lineTo(docL + fold, docT)
                        close()
                    }
                    drawPath(foldPath, color = Color(0xFFD6E0E8).copy(alpha = docAlpha))

                    val lineAlpha = docAlpha * 0.85f
                    val lineStroke = 2.8f * unit
                    drawLine(
                        color = Color(0xFF2F4156).copy(alpha = lineAlpha),
                        start = Offset(docL + 9f * unit, docT + 20f * unit),
                        end = Offset(docL + 29f * unit, docT + 20f * unit),
                        strokeWidth = lineStroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color(0xFF2F4156).copy(alpha = lineAlpha),
                        start = Offset(docL + 9f * unit, docT + 27f * unit),
                        end = Offset(docL + 23f * unit, docT + 27f * unit),
                        strokeWidth = lineStroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color(0xFF4A6E7E).copy(alpha = lineAlpha),
                        start = Offset(docL + 9f * unit, docT + 34f * unit),
                        end = Offset(docL + 19f * unit, docT + 34f * unit),
                        strokeWidth = lineStroke,
                        cap = StrokeCap.Round
                    )

                    // 3. Sleek Betta fish swimming from right-to-left on damped S-curve, settling on sheet
                    if (fishVisible > 0f) {
                        val travelX = (1f - swimP) * 98f * unit
                        val swayAmp = (1f - swimP)
                        val travelY = sin(swimRaw * PI * 2.0).toFloat() * 11f * unit * swayAmp
                        val pitchDeg = (sin(swimRaw * PI * 2.0).toFloat() * -7.5f) * swayAmp
                        val tailWave = sin(swimRaw * PI * 5.0).toFloat() * 7.5f * unit * swayAmp

                        val fishX = cx + 2f * unit + travelX
                        val fishY = cy + 3f * unit + travelY

                        translate(left = fishX, top = fishY) {
                            rotate(degrees = pitchDeg, pivot = Offset.Zero) {
                                // Flowing Betta tail fin (dampens gracefully as fish stops)
                                val tailPath = Path().apply {
                                    moveTo(8f * unit, -2f * unit)
                                    cubicTo(
                                        22f * unit, -22f * unit + tailWave * 0.6f,
                                        40f * unit, -18f * unit + tailWave,
                                        43f * unit, -1f * unit + tailWave
                                    )
                                    cubicTo(
                                        40f * unit, 19f * unit + tailWave,
                                        23f * unit, 26f * unit + tailWave * 0.6f,
                                        8f * unit, 7f * unit
                                    )
                                    close()
                                }
                                drawPath(
                                    tailPath,
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            Color(0xFF8AB4C8).copy(alpha = fishVisible),
                                            Color(0xFFC8D9E6).copy(alpha = fishVisible * 0.92f)
                                        )
                                    )
                                )

                                // Dorsal flowing fin
                                val dorsalPath = Path().apply {
                                    moveTo(-9f * unit, -6f * unit)
                                    cubicTo(
                                        -2f * unit, -22f * unit - tailWave * 0.25f,
                                        18f * unit, -27f * unit + tailWave * 0.4f,
                                        24f * unit, -17f * unit + tailWave * 0.5f
                                    )
                                    cubicTo(
                                        16f * unit, -12f * unit,
                                        10f * unit, -8f * unit,
                                        8f * unit, -3f * unit
                                    )
                                    close()
                                }
                                drawPath(
                                    dorsalPath,
                                    color = Color(0xFF567C8D).copy(alpha = fishVisible)
                                )

                                // Ventral flowing fin
                                val ventralPath = Path().apply {
                                    moveTo(-11f * unit, 6f * unit)
                                    cubicTo(
                                        -6f * unit, 19f * unit + tailWave * 0.3f,
                                        10f * unit, 25f * unit + tailWave * 0.5f,
                                        19f * unit, 18f * unit + tailWave * 0.5f
                                    )
                                    cubicTo(
                                        14f * unit, 11f * unit,
                                        10f * unit, 7f * unit,
                                        7f * unit, 5f * unit
                                    )
                                    close()
                                }
                                drawPath(
                                    ventralPath,
                                    color = Color(0xFF567C8D).copy(alpha = fishVisible * 0.92f)
                                )

                                // Sleek Betta body silhouette facing left (matches app_logo.png)
                                val bodyPath = Path().apply {
                                    moveTo(-26f * unit, 0f)
                                    cubicTo(-19f * unit, -10f * unit, -2f * unit, -10f * unit, 10f * unit, -3f * unit)
                                    quadraticTo(13f * unit, 1f * unit, 10f * unit, 5f * unit)
                                    cubicTo(-2f * unit, 11f * unit, -19f * unit, 9f * unit, -26f * unit, 0f)
                                    close()
                                }
                                drawPath(
                                    bodyPath,
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            Color(0xFFDCE8F2).copy(alpha = fishVisible),
                                            Color(0xFFA7C2D5).copy(alpha = fishVisible)
                                        )
                                    )
                                )
                                drawPath(
                                    bodyPath,
                                    color = Color(0xFF2F4156).copy(alpha = fishVisible * 0.72f),
                                    style = Stroke(width = 1.6f * unit, join = StrokeJoin.Round)
                                )

                                // Subtle eye dot
                                drawCircle(
                                    color = Color(0xFF1F2E3E).copy(alpha = fishVisible),
                                    radius = 2.0f * unit,
                                    center = Offset(-17.5f * unit, -0.5f * unit)
                                )
                            }
                        }
                    }
                }

                // Official crisp App Logo seamlessly emerges where the fish comes to rest
                OffishBrandLogo(
                    size = 120.dp,
                    modifier = Modifier.graphicsLayer {
                        alpha = logoMorph
                        val s = 0.95f + 0.05f * logoMorph
                        scaleX = s
                        scaleY = s
                    }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Offish",
                color = Color(0xFFF5EFEB),
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.4.sp,
                modifier = Modifier.graphicsLayer {
                    alpha = wordmarkAlpha
                    translationY = (1f - wordmarkAlpha) * 14f
                }
            )
        }
    }
}
