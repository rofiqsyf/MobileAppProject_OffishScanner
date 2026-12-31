package com.offish.app.presentation.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Cohesive, precision-crafted 24×24 vector icon system for Offish Scanner.
 *
 * Built on a strict 20×20 optical live grid (2..22) combining:
 * - Crisp 1.9f rounded vector strokes (Lucide / Phosphor Pro aesthetic)
 * - Subtle 0.16f duotone glass fills (depth & visual hierarchy without blob artifacts)
 * - Exact cubic-Bezier circles, rounded rectangles, and sparkles (zero winding bugs)
 */
object AppIcons {

    private const val KAPPA = 0.55228475f
    private const val DEFAULT_STROKE = 1.9f
    private const val DUOTONE_ALPHA = 0.16f

    private fun icon(
        name: String,
        block: ImageVector.Builder.() -> Unit
    ): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply(block).build()
    }

    private fun ImageVector.Builder.outline(
        width: Float = DEFAULT_STROKE,
        alpha: Float = 1.0f,
        block: PathBuilder.() -> Unit
    ) {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeAlpha = alpha,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block
        )
    }

    private fun ImageVector.Builder.duotone(
        alpha: Float = DUOTONE_ALPHA,
        block: PathBuilder.() -> Unit
    ) {
        path(
            fill = SolidColor(Color.Black),
            fillAlpha = alpha,
            stroke = null,
            pathFillType = PathFillType.EvenOdd,
            pathBuilder = block
        )
    }

    private fun ImageVector.Builder.solid(
        alpha: Float = 1.0f,
        block: PathBuilder.() -> Unit
    ) {
        path(
            fill = SolidColor(Color.Black),
            fillAlpha = alpha,
            stroke = null,
            pathFillType = PathFillType.EvenOdd,
            pathBuilder = block
        )
    }

    private fun PathBuilder.circleShape(cx: Float, cy: Float, r: Float) {
        val c = r * KAPPA
        moveTo(cx, cy - r)
        curveTo(cx + c, cy - r, cx + r, cy - c, cx + r, cy)
        curveTo(cx + r, cy + c, cx + c, cy + r, cx, cy + r)
        curveTo(cx - c, cy + r, cx - r, cy + c, cx - r, cy)
        curveTo(cx - r, cy - c, cx - c, cy - r, cx, cy - r)
        close()
    }

    private fun PathBuilder.roundRectShape(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        rx: Float,
        ry: Float = rx
    ) {
        val cx = rx * KAPPA
        val cy = ry * KAPPA
        moveTo(left + rx, top)
        lineTo(right - rx, top)
        curveTo(right - rx + cx, top, right, top + ry - cy, right, top + ry)
        lineTo(right, bottom - ry)
        curveTo(right, bottom - ry + cy, right - rx + cx, bottom, right - rx, bottom)
        lineTo(left + rx, bottom)
        curveTo(left + rx - cx, bottom, left, bottom - ry + cy, left, bottom - ry)
        lineTo(left, top + ry)
        curveTo(left, top + ry - cy, left + rx - cx, top, left + rx, top)
        close()
    }

    private fun PathBuilder.foldedDocShape(
        left: Float = 4.5f,
        top: Float = 2.5f,
        right: Float = 19.5f,
        bottom: Float = 21.5f,
        fold: Float = 5f,
        r: Float = 2.2f
    ) {
        val c = r * KAPPA
        moveTo(left + r, top)
        lineTo(right - fold, top)
        lineTo(right, top + fold)
        lineTo(right, bottom - r)
        curveTo(right, bottom - r + c, right - r + c, bottom, right - r, bottom)
        lineTo(left + r, bottom)
        curveTo(left + r - c, bottom, left, bottom - r + c, left, bottom - r)
        lineTo(left, top + r)
        curveTo(left, top + r - c, left + r - c, top, left + r, top)
        close()
    }

    private fun PathBuilder.sparkleShape(cx: Float, cy: Float, r: Float) {
        val inner = r * 0.28f
        moveTo(cx, cy - r)
        quadTo(cx + inner, cy - inner, cx + r, cy)
        quadTo(cx + inner, cy + inner, cx, cy + r)
        quadTo(cx - inner, cy + inner, cx - r, cy)
        quadTo(cx - inner, cy - inner, cx, cy - r)
        close()
    }

    // ==================== NAVIGATION & GENERAL SYSTEM ICONS ====================

    val ArrowBack = icon("ArrowBack") {
        outline {
            moveTo(19f, 12f)
            lineTo(5f, 12f)
            moveTo(11.5f, 5.5f)
            lineTo(5f, 12f)
            lineTo(11.5f, 18.5f)
        }
    }

    val ArrowForward = icon("ArrowForward") {
        outline {
            moveTo(5f, 12f)
            lineTo(19f, 12f)
            moveTo(12.5f, 5.5f)
            lineTo(19f, 12f)
            lineTo(12.5f, 18.5f)
        }
    }

    val ChevronLeft = icon("ChevronLeft") {
        outline(width = 2.1f) {
            moveTo(14.5f, 6.5f)
            lineTo(9f, 12f)
            lineTo(14.5f, 17.5f)
        }
    }

    val ChevronRight = icon("ChevronRight") {
        outline(width = 2.1f) {
            moveTo(9.5f, 6.5f)
            lineTo(15f, 12f)
            lineTo(9.5f, 17.5f)
        }
    }

    val ArrowUpward = icon("ArrowUpward") {
        outline {
            moveTo(12f, 19f)
            lineTo(12f, 5f)
            moveTo(6.5f, 10.5f)
            lineTo(12f, 5f)
            lineTo(17.5f, 10.5f)
        }
    }

    val ArrowDownward = icon("ArrowDownward") {
        outline {
            moveTo(12f, 5f)
            lineTo(12f, 19f)
            moveTo(6.5f, 13.5f)
            lineTo(12f, 19f)
            lineTo(17.5f, 13.5f)
        }
    }

    val Close = icon("Close") {
        outline(width = 2.0f) {
            moveTo(6.5f, 6.5f)
            lineTo(17.5f, 17.5f)
            moveTo(17.5f, 6.5f)
            lineTo(6.5f, 17.5f)
        }
    }

    val Check = icon("Check") {
        outline(width = 2.2f) {
            moveTo(5f, 12.5f)
            lineTo(9.8f, 17.2f)
            lineTo(19.2f, 7.2f)
        }
    }

    val CheckCircle = icon("CheckCircle") {
        duotone(alpha = 0.20f) { circleShape(12f, 12f, 9.2f) }
        outline {
            circleShape(12f, 12f, 9.2f)
            moveTo(8.3f, 12.3f)
            lineTo(10.9f, 14.9f)
            lineTo(15.9f, 9.5f)
        }
    }

    val Plus = icon("Plus") {
        outline(width = 2.1f) {
            moveTo(12f, 5.5f)
            lineTo(12f, 18.5f)
            moveTo(5.5f, 12f)
            lineTo(18.5f, 12f)
        }
    }

    val MoreVert = icon("MoreVert") {
        solid {
            circleShape(12f, 5.5f, 1.75f)
            circleShape(12f, 12f, 1.75f)
            circleShape(12f, 18.5f, 1.75f)
        }
    }

    val Search = icon("Search") {
        duotone { circleShape(10.8f, 10.8f, 6.8f) }
        outline {
            circleShape(10.8f, 10.8f, 6.8f)
            moveTo(15.8f, 15.8f)
            lineTo(20.5f, 20.5f)
        }
    }

    val Settings = icon("Settings") {
        duotone { circleShape(12f, 12f, 6.6f) }
        outline {
            circleShape(12f, 12f, 3.1f)
            // Precision 8-spoke mechanical gear contour
            circleShape(12f, 12f, 6.8f)
            moveTo(12f, 2.5f); lineTo(12f, 4.8f)
            moveTo(12f, 19.2f); lineTo(12f, 21.5f)
            moveTo(2.5f, 12f); lineTo(4.8f, 12f)
            moveTo(19.2f, 12f); lineTo(21.5f, 12f)
            moveTo(5.3f, 5.3f); lineTo(6.9f, 6.9f)
            moveTo(17.1f, 17.1f); lineTo(18.7f, 18.7f)
            moveTo(18.7f, 5.3f); lineTo(17.1f, 6.9f)
            moveTo(6.9f, 17.1f); lineTo(5.3f, 18.7f)
        }
    }

    val Share = icon("Share") {
        duotone(alpha = 0.22f) {
            circleShape(18f, 5.5f, 2.7f)
            circleShape(6f, 12f, 2.7f)
            circleShape(18f, 18.5f, 2.7f)
        }
        outline {
            circleShape(18f, 5.5f, 2.7f)
            circleShape(6f, 12f, 2.7f)
            circleShape(18f, 18.5f, 2.7f)
            moveTo(8.5f, 10.7f)
            lineTo(15.5f, 6.8f)
            moveTo(8.5f, 13.3f)
            lineTo(15.5f, 17.2f)
        }
    }

    val Download = icon("Download") {
        outline {
            moveTo(12f, 3.5f)
            lineTo(12f, 15f)
            moveTo(7.5f, 10.8f)
            lineTo(12f, 15.3f)
            lineTo(16.5f, 10.8f)
            moveTo(4f, 16.5f)
            lineTo(4f, 18.5f)
            curveTo(4f, 19.6f, 4.9f, 20.5f, 6f, 20.5f)
            lineTo(18f, 20.5f)
            curveTo(19.1f, 20.5f, 20f, 19.6f, 20f, 18.5f)
            lineTo(20f, 16.5f)
        }
    }

    val UploadFile = icon("UploadFile") {
        duotone { foldedDocShape() }
        outline {
            foldedDocShape()
            moveTo(14.5f, 2.5f)
            lineTo(14.5f, 7.5f)
            lineTo(19.5f, 7.5f)
            moveTo(12f, 17.5f)
            lineTo(12f, 11f)
            moveTo(9.3f, 13.6f)
            lineTo(12f, 10.8f)
            lineTo(14.7f, 13.6f)
        }
    }

    val OpenInNew = icon("OpenInNew") {
        duotone(alpha = 0.12f) { roundRectShape(4f, 4f, 20f, 20f, 3f) }
        outline {
            moveTo(11f, 4f)
            lineTo(6.8f, 4f)
            curveTo(5.25f, 4f, 4f, 5.25f, 4f, 6.8f)
            lineTo(4f, 17.2f)
            curveTo(4f, 18.75f, 5.25f, 20f, 6.8f, 20f)
            lineTo(17.2f, 20f)
            curveTo(18.75f, 20f, 20f, 18.75f, 20f, 17.2f)
            lineTo(20f, 13f)
            moveTo(14.5f, 4f)
            lineTo(20f, 4f)
            lineTo(20f, 9.5f)
            moveTo(20f, 4f)
            lineTo(11f, 13f)
        }
    }

    val Folder = icon("Folder") {
        val folderPath: PathBuilder.() -> Unit = {
            moveTo(3f, 6.8f)
            curveTo(3f, 5.53f, 4.03f, 4.5f, 5.3f, 4.5f)
            lineTo(9.2f, 4.5f)
            curveTo(9.85f, 4.5f, 10.45f, 4.8f, 10.85f, 5.3f)
            lineTo(12.2f, 7f)
            lineTo(18.7f, 7f)
            curveTo(19.97f, 7f, 21f, 8.03f, 21f, 9.3f)
            lineTo(21f, 17.2f)
            curveTo(21f, 18.47f, 19.97f, 19.5f, 18.7f, 19.5f)
            lineTo(5.3f, 19.5f)
            curveTo(4.03f, 19.5f, 3f, 18.47f, 3f, 17.2f)
            close()
        }
        duotone(block = folderPath)
        outline {
            folderPath()
            moveTo(3.2f, 10f)
            lineTo(20.8f, 10f)
        }
    }

    val FilterList = icon("FilterList") {
        outline {
            moveTo(3.5f, 6.5f)
            lineTo(20.5f, 6.5f)
            moveTo(6.5f, 12f)
            lineTo(17.5f, 12f)
            moveTo(10f, 17.5f)
            lineTo(14f, 17.5f)
        }
    }

    val Sort = icon("Sort") {
        outline {
            moveTo(4f, 7f)
            lineTo(15f, 7f)
            moveTo(4f, 12f)
            lineTo(12f, 12f)
            moveTo(4f, 17f)
            lineTo(9f, 17f)
            moveTo(18f, 5.5f)
            lineTo(18f, 18.5f)
            moveTo(15.2f, 15.7f)
            lineTo(18f, 18.5f)
            lineTo(20.8f, 15.7f)
        }
    }

    val SelectAll = icon("SelectAll") {
        duotone { roundRectShape(4.5f, 4.5f, 19.5f, 19.5f, 3.2f) }
        outline {
            roundRectShape(4.5f, 4.5f, 19.5f, 19.5f, 3.2f)
            moveTo(8.5f, 12.2f)
            lineTo(11f, 14.7f)
            lineTo(15.8f, 9.7f)
        }
    }

    val Label = icon("Label") {
        val tagPath: PathBuilder.() -> Unit = {
            moveTo(3.5f, 7.2f)
            curveTo(3.5f, 5.98f, 4.48f, 5f, 5.7f, 5f)
            lineTo(14.6f, 5f)
            curveTo(15.3f, 5f, 15.95f, 5.33f, 16.37f, 5.89f)
            lineTo(20.8f, 12f)
            lineTo(16.37f, 18.11f)
            curveTo(15.95f, 18.67f, 15.3f, 19f, 14.6f, 19f)
            lineTo(5.7f, 19f)
            curveTo(4.48f, 19f, 3.5f, 18.02f, 3.5f, 16.8f)
            close()
        }
        duotone(block = tagPath)
        outline(block = tagPath)
        solid { circleShape(8f, 12f, 1.4f) }
    }

    val Star = icon("Star") {
        val starPath: PathBuilder.() -> Unit = {
            moveTo(12f, 2.8f)
            lineTo(14.75f, 8.4f)
            lineTo(20.9f, 9.3f)
            lineTo(16.45f, 13.65f)
            lineTo(17.5f, 19.8f)
            lineTo(12f, 16.9f)
            lineTo(6.5f, 19.8f)
            lineTo(7.55f, 13.65f)
            lineTo(3.1f, 9.3f)
            lineTo(9.25f, 8.4f)
            close()
        }
        solid(alpha = 0.92f, block = starPath)
        outline(width = 1.4f, block = starPath)
    }

    val StarOutline = icon("StarOutline") {
        outline {
            moveTo(12f, 3f)
            lineTo(14.7f, 8.5f)
            lineTo(20.8f, 9.38f)
            lineTo(16.4f, 13.66f)
            lineTo(17.44f, 19.72f)
            lineTo(12f, 16.86f)
            lineTo(6.56f, 19.72f)
            lineTo(7.6f, 13.66f)
            lineTo(3.2f, 9.38f)
            lineTo(9.3f, 8.5f)
            close()
        }
    }

    val Delete = icon("Delete") {
        duotone {
            roundRectShape(6.2f, 6.5f, 17.8f, 20.5f, 2.3f)
        }
        outline {
            moveTo(4f, 6.5f)
            lineTo(20f, 6.5f)
            moveTo(9.2f, 6.5f)
            lineTo(9.2f, 4.3f)
            curveTo(9.2f, 3.58f, 9.78f, 3f, 10.5f, 3f)
            lineTo(13.5f, 3f)
            curveTo(14.22f, 3f, 14.8f, 3.58f, 14.8f, 4.3f)
            lineTo(14.8f, 6.5f)
            moveTo(6.2f, 6.5f)
            lineTo(6.9f, 18.4f)
            curveTo(6.98f, 19.58f, 7.95f, 20.5f, 9.13f, 20.5f)
            lineTo(14.87f, 20.5f)
            curveTo(16.05f, 20.5f, 17.02f, 19.58f, 17.1f, 18.4f)
            lineTo(17.8f, 6.5f)
            moveTo(10.2f, 10.5f)
            lineTo(10.5f, 16.5f)
            moveTo(13.8f, 10.5f)
            lineTo(13.5f, 16.5f)
        }
    }

    val Edit = icon("Edit") {
        val penPath: PathBuilder.() -> Unit = {
            moveTo(15.6f, 4.2f)
            curveTo(16.4f, 3.4f, 17.7f, 3.4f, 18.5f, 4.2f)
            lineTo(19.8f, 5.5f)
            curveTo(20.6f, 6.3f, 20.6f, 7.6f, 19.8f, 8.4f)
            lineTo(9.2f, 19f)
            lineTo(4.5f, 19.8f)
            lineTo(5.3f, 15.1f)
            close()
        }
        duotone(block = penPath)
        outline {
            penPath()
            moveTo(13.8f, 6f)
            lineTo(18f, 10.2f)
            moveTo(4.5f, 21.2f)
            lineTo(19.5f, 21.2f)
        }
    }

    val ContentCopy = icon("ContentCopy") {
        duotone { roundRectShape(8.5f, 7.5f, 19.5f, 20.5f, 2.3f) }
        outline {
            roundRectShape(8.5f, 7.5f, 19.5f, 20.5f, 2.3f)
            moveTo(5.5f, 16f)
            lineTo(5.2f, 16f)
            curveTo(4.26f, 16f, 3.5f, 15.24f, 3.5f, 14.3f)
            lineTo(3.5f, 5.2f)
            curveTo(3.5f, 4.26f, 4.26f, 3.5f, 5.2f, 3.5f)
            lineTo(14.3f, 3.5f)
            curveTo(15.24f, 3.5f, 16f, 4.26f, 16f, 5.2f)
            lineTo(16f, 5.5f)
        }
    }

    val Security = icon("Security") {
        val shieldPath: PathBuilder.() -> Unit = {
            moveTo(12f, 2.8f)
            lineTo(19.5f, 5.8f)
            lineTo(19.5f, 11.4f)
            curveTo(19.5f, 16.2f, 16.3f, 19.9f, 12f, 21.4f)
            curveTo(7.7f, 19.9f, 4.5f, 16.2f, 4.5f, 11.4f)
            lineTo(4.5f, 5.8f)
            close()
        }
        duotone(block = shieldPath)
        outline {
            shieldPath()
            moveTo(8.8f, 12.1f)
            lineTo(11f, 14.3f)
            lineTo(15.4f, 9.7f)
        }
    }

    val CleaningServices = icon("CleaningServices") {
        duotone {
            roundRectShape(6f, 12.5f, 18f, 20.5f, 2.2f)
        }
        outline {
            roundRectShape(10.2f, 3f, 13.8f, 9.5f, 1.5f)
            moveTo(8f, 12.5f)
            curveTo(8f, 10.84f, 9.34f, 9.5f, 11f, 9.5f)
            lineTo(13f, 9.5f)
            curveTo(14.66f, 9.5f, 16f, 10.84f, 16f, 12.5f)
            roundRectShape(6f, 12.5f, 18f, 20.5f, 2.2f)
            moveTo(6.2f, 15.8f)
            lineTo(17.8f, 15.8f)
            moveTo(10f, 16f)
            lineTo(10f, 20.2f)
            moveTo(14f, 16f)
            lineTo(14f, 20.2f)
        }
        solid { sparkleShape(19.2f, 6.2f, 2.1f) }
    }

    val Lightbulb = icon("Lightbulb") {
        val bulbPath: PathBuilder.() -> Unit = {
            moveTo(9.2f, 15.8f)
            curveTo(7.1f, 14.4f, 5.8f, 12.1f, 5.8f, 9.4f)
            curveTo(5.8f, 5.98f, 8.58f, 3.2f, 12f, 3.2f)
            curveTo(15.42f, 3.2f, 18.2f, 5.98f, 18.2f, 9.4f)
            curveTo(18.2f, 12.1f, 16.9f, 14.4f, 14.8f, 15.8f)
            lineTo(14.5f, 17.5f)
            lineTo(9.5f, 17.5f)
            close()
        }
        duotone(block = bulbPath)
        outline {
            bulbPath()
            moveTo(9.6f, 20.3f)
            lineTo(14.4f, 20.3f)
            moveTo(12f, 13.5f)
            lineTo(12f, 10.5f)
            moveTo(10.4f, 9.5f)
            lineTo(12f, 11f)
            lineTo(13.6f, 9.5f)
        }
    }

    val ThemePalette = icon("ThemePalette") {
        duotone {
            moveTo(15.5f, 3.6f)
            curveTo(11.3f, 4.3f, 8.5f, 8.3f, 9.3f, 12.5f)
            curveTo(10f, 16.1f, 13.2f, 18.6f, 16.8f, 18.5f)
            curveTo(15.2f, 20f, 13f, 20.8f, 10.6f, 20.5f)
            curveTo(6.1f, 20f, 2.9f, 15.9f, 3.5f, 11.4f)
            curveTo(4f, 7.2f, 7.5f, 3.9f, 11.7f, 3.5f)
            close()
        }
        outline {
            moveTo(19.5f, 14.8f)
            curveTo(18.1f, 15.3f, 16.5f, 15.3f, 15f, 14.7f)
            curveTo(11.6f, 13.4f, 9.9f, 9.6f, 11.2f, 6.2f)
            curveTo(11.7f, 5f, 12.5f, 4f, 13.5f, 3.3f)
            curveTo(8.7f, 3.2f, 4.5f, 6.8f, 4.1f, 11.7f)
            curveTo(3.7f, 16.5f, 7.3f, 20.7f, 12.1f, 21.1f)
            curveTo(16.1f, 21.4f, 19.7f, 18.7f, 20.7f, 14.9f)
            close()
        }
        solid { sparkleShape(18.2f, 6.5f, 2.3f) }
    }

    // ==================== CAMERA & SCANNER MODE ICONS ====================

    val CameraAlt = icon("CameraAlt") {
        val camBody: PathBuilder.() -> Unit = {
            moveTo(4.8f, 6.8f)
            lineTo(7.1f, 6.8f)
            lineTo(8.6f, 4.5f)
            lineTo(15.4f, 4.5f)
            lineTo(16.9f, 6.8f)
            lineTo(19.2f, 6.8f)
            curveTo(20.47f, 6.8f, 21.5f, 7.83f, 21.5f, 9.1f)
            lineTo(21.5f, 17.7f)
            curveTo(21.5f, 18.97f, 20.47f, 20f, 19.2f, 20f)
            lineTo(4.8f, 20f)
            curveTo(3.53f, 20f, 2.5f, 18.97f, 2.5f, 17.7f)
            lineTo(2.5f, 9.1f)
            curveTo(2.5f, 7.83f, 3.53f, 6.8f, 4.8f, 6.8f)
            close()
        }
        duotone(block = camBody)
        outline {
            camBody()
            circleShape(12f, 13.2f, 3.8f)
        }
        solid {
            circleShape(12f, 13.2f, 1.35f)
            circleShape(18f, 9.8f, 0.9f)
        }
    }

    val DocumentScan = icon("DocumentScan") {
        duotone { roundRectShape(7f, 6f, 17f, 18f, 1.8f) }
        outline {
            // 4 Viewfinder corner brackets
            moveTo(3.5f, 8f); lineTo(3.5f, 5.3f); curveTo(3.5f, 4.3f, 4.3f, 3.5f, 5.3f, 3.5f); lineTo(8f, 3.5f)
            moveTo(16f, 3.5f); lineTo(18.7f, 3.5f); curveTo(19.7f, 3.5f, 20.5f, 4.3f, 20.5f, 5.3f); lineTo(20.5f, 8f)
            moveTo(20.5f, 16f); lineTo(20.5f, 18.7f); curveTo(20.5f, 19.7f, 19.7f, 20.5f, 18.7f, 20.5f); lineTo(16f, 20.5f)
            moveTo(8f, 20.5f); lineTo(5.3f, 20.5f); curveTo(4.3f, 20.5f, 3.5f, 19.7f, 3.5f, 18.7f); lineTo(3.5f, 16f)
            // Scan laser beam + inner sheet lines
            moveTo(3f, 12f); lineTo(21f, 12f)
            roundRectShape(7.2f, 6.2f, 16.8f, 17.8f, 1.6f)
        }
    }

    val LayersBatch = icon("LayersBatch") {
        val topLayer: PathBuilder.() -> Unit = {
            moveTo(12f, 3.5f)
            lineTo(20.5f, 8f)
            lineTo(12f, 12.5f)
            lineTo(3.5f, 8f)
            close()
        }
        duotone(alpha = 0.22f, block = topLayer)
        outline {
            topLayer()
            moveTo(3.5f, 12.2f)
            lineTo(12f, 16.7f)
            lineTo(20.5f, 12.2f)
            moveTo(3.5f, 16.2f)
            lineTo(12f, 20.7f)
            lineTo(20.5f, 16.2f)
        }
    }

    val BookOpen = icon("BookOpen") {
        val pagesPath: PathBuilder.() -> Unit = {
            moveTo(12f, 6.2f)
            curveTo(10.2f, 4.9f, 7.6f, 4.5f, 3.5f, 4.8f)
            lineTo(3.5f, 18.2f)
            curveTo(7.6f, 17.9f, 10.2f, 18.3f, 12f, 19.6f)
            curveTo(13.8f, 18.3f, 16.4f, 17.9f, 20.5f, 18.2f)
            lineTo(20.5f, 4.8f)
            curveTo(16.4f, 4.5f, 13.8f, 4.9f, 12f, 6.2f)
            close()
        }
        duotone(block = pagesPath)
        outline {
            pagesPath()
            moveTo(12f, 6.2f)
            lineTo(12f, 19.6f)
        }
    }

    val FlashOn = icon("FlashOn") {
        val bolt: PathBuilder.() -> Unit = {
            moveTo(13.2f, 2.8f)
            lineTo(5.5f, 13.2f)
            lineTo(11.5f, 13.2f)
            lineTo(10.5f, 21.2f)
            lineTo(18.5f, 10.8f)
            lineTo(12.5f, 10.8f)
            close()
        }
        duotone(alpha = 0.28f, block = bolt)
        outline(block = bolt)
    }

    val FlashOff = icon("FlashOff") {
        outline {
            moveTo(13.2f, 2.8f)
            lineTo(9.8f, 7.4f)
            moveTo(7.5f, 10.5f)
            lineTo(5.5f, 13.2f)
            lineTo(11.5f, 13.2f)
            lineTo(10.5f, 21.2f)
            lineTo(15.3f, 14.9f)
            moveTo(17.1f, 12.6f)
            lineTo(18.5f, 10.8f)
            lineTo(12.5f, 10.8f)
            moveTo(3.5f, 3.5f)
            lineTo(20.5f, 20.5f)
        }
    }

    val FlashAuto = icon("FlashAuto") {
        val bolt: PathBuilder.() -> Unit = {
            moveTo(10.8f, 3f)
            lineTo(3.8f, 13f)
            lineTo(9.2f, 13f)
            lineTo(8.2f, 21f)
            lineTo(15.4f, 10.8f)
            lineTo(10f, 10.8f)
            close()
        }
        duotone(alpha = 0.25f, block = bolt)
        outline {
            bolt()
            // Crisp proportional letter 'A' with two legs and horizontal crossbar
            moveTo(16.2f, 11f)
            lineTo(18.8f, 4f)
            lineTo(21.4f, 11f)
            moveTo(17.1f, 8.8f)
            lineTo(20.5f, 8.8f)
        }
    }

    val GridOn = icon("GridOn") {
        duotone(alpha = 0.10f) { roundRectShape(3.5f, 3.5f, 20.5f, 20.5f, 2.8f) }
        outline {
            roundRectShape(3.5f, 3.5f, 20.5f, 20.5f, 2.8f)
            moveTo(9.2f, 3.7f); lineTo(9.2f, 20.3f)
            moveTo(14.8f, 3.7f); lineTo(14.8f, 20.3f)
            moveTo(3.7f, 9.2f); lineTo(20.3f, 9.2f)
            moveTo(3.7f, 14.8f); lineTo(20.3f, 14.8f)
        }
    }

    // ==================== PDF & DOCUMENT TOOLKIT ICONS ====================

    val Description = icon("Description") {
        duotone { foldedDocShape() }
        outline {
            foldedDocShape()
            moveTo(14.5f, 2.5f)
            lineTo(14.5f, 7.5f)
            lineTo(19.5f, 7.5f)
            moveTo(8.2f, 11.2f)
            lineTo(15.8f, 11.2f)
            moveTo(8.2f, 14.5f)
            lineTo(15.8f, 14.5f)
            moveTo(8.2f, 17.8f)
            lineTo(13.2f, 17.8f)
        }
    }

    val TextSnippet = icon("TextSnippet") {
        duotone { foldedDocShape() }
        outline {
            foldedDocShape()
            moveTo(14.5f, 2.5f)
            lineTo(14.5f, 7.5f)
            lineTo(19.5f, 7.5f)
            // Stylized 'W' / Word editable glyph inside document
            moveTo(8.2f, 11.2f)
            lineTo(9.7f, 17.2f)
            lineTo(12f, 13.2f)
            lineTo(14.3f, 17.2f)
            lineTo(15.8f, 11.2f)
        }
    }

    val MergePdf = icon("MergePdf") {
        duotone { roundRectShape(8.5f, 6.5f, 20f, 21f, 2.3f) }
        outline {
            // Back page outline
            moveTo(6.5f, 16.5f)
            lineTo(5.8f, 16.5f)
            curveTo(4.53f, 16.5f, 3.5f, 15.47f, 3.5f, 14.2f)
            lineTo(3.5f, 5.3f)
            curveTo(3.5f, 4.03f, 4.53f, 3f, 5.8f, 3f)
            lineTo(13.2f, 3f)
            curveTo(14.47f, 3f, 15.5f, 4.03f, 15.5f, 5.3f)
            lineTo(15.5f, 6.5f)
            // Front merged page
            roundRectShape(8.5f, 6.5f, 20f, 21f, 2.3f)
            // Crisp plus joiner symbol centered in front page
            moveTo(14.25f, 10.8f)
            lineTo(14.25f, 16.7f)
            moveTo(11.3f, 13.75f)
            lineTo(17.2f, 13.75f)
        }
    }
    val CallMerge = MergePdf

    val CallSplit = icon("CallSplit") {
        outline {
            moveTo(12f, 20.5f)
            lineTo(12f, 13.2f)
            lineTo(5.5f, 6.5f)
            moveTo(12f, 13.2f)
            lineTo(18.5f, 6.5f)
            moveTo(5.5f, 10.8f)
            lineTo(5.5f, 6.5f)
            lineTo(9.8f, 6.5f)
            moveTo(14.2f, 6.5f)
            lineTo(18.5f, 6.5f)
            lineTo(18.5f, 10.8f)
        }
    }

    val ContentCut = icon("ContentCut") {
        duotone(alpha = 0.22f) {
            circleShape(6.2f, 6.5f, 2.8f)
            circleShape(6.2f, 17.5f, 2.8f)
        }
        outline {
            circleShape(6.2f, 6.5f, 2.8f)
            circleShape(6.2f, 17.5f, 2.8f)
            moveTo(8.5f, 8.2f)
            lineTo(20f, 18.5f)
            moveTo(8.5f, 15.8f)
            lineTo(20f, 5.5f)
        }
        solid {
            circleShape(12.2f, 12f, 1.0f)
        }
    }

    val Compress = icon("Compress") {
        duotone { roundRectShape(5f, 6f, 19f, 18f, 2.4f) }
        outline {
            // Document / box waist being compressed inward
            moveTo(5.5f, 12f)
            lineTo(18.5f, 12f)
            // Top downward compression arrow
            moveTo(12f, 2.8f)
            lineTo(12f, 9.2f)
            moveTo(8.8f, 6.3f)
            lineTo(12f, 9.4f)
            lineTo(15.2f, 6.3f)
            // Bottom upward compression arrow
            moveTo(12f, 21.2f)
            lineTo(12f, 14.8f)
            moveTo(8.8f, 17.7f)
            lineTo(12f, 14.6f)
            lineTo(15.2f, 17.7f)
        }
    }

    val ViewCarousel = icon("ViewCarousel") {
        duotone(alpha = 0.22f) { roundRectShape(7.2f, 4.5f, 16.8f, 19.5f, 2.2f) }
        outline {
            roundRectShape(7.2f, 4.5f, 16.8f, 19.5f, 2.2f)
            moveTo(4.5f, 7f)
            lineTo(3.8f, 7f)
            curveTo(3.1f, 7f, 2.5f, 7.6f, 2.5f, 8.3f)
            lineTo(2.5f, 15.7f)
            curveTo(2.5f, 16.4f, 3.1f, 17f, 3.8f, 17f)
            lineTo(4.5f, 17f)
            moveTo(19.5f, 7f)
            lineTo(20.2f, 7f)
            curveTo(20.9f, 7f, 21.5f, 7.6f, 21.5f, 8.3f)
            lineTo(21.5f, 15.7f)
            curveTo(21.5f, 16.4f, 20.9f, 17f, 20.2f, 17f)
            lineTo(19.5f, 17f)
        }
    }

    val PhotoLibrary = icon("PhotoLibrary") {
        duotone { roundRectShape(6.2f, 3.5f, 20.5f, 17.5f, 2.4f) }
        outline {
            roundRectShape(6.2f, 3.5f, 20.5f, 17.5f, 2.4f)
            // Back stacked photo edge
            moveTo(17.2f, 20.5f)
            lineTo(5.8f, 20.5f)
            curveTo(4.25f, 20.5f, 3f, 19.25f, 3f, 17.7f)
            lineTo(3f, 7.2f)
            // Mountain landscape inside front photo
            moveTo(6.6f, 15.2f)
            lineTo(10.6f, 11.2f)
            lineTo(13.6f, 14.1f)
            lineTo(16.4f, 11.5f)
            lineTo(20.1f, 15.2f)
        }
        solid { circleShape(10.5f, 7.8f, 1.45f) }
    }

    val Draw = icon("Draw") {
        val penPath: PathBuilder.() -> Unit = {
            moveTo(16.2f, 3.6f)
            curveTo(17f, 2.8f, 18.3f, 2.8f, 19.1f, 3.6f)
            lineTo(20.4f, 4.9f)
            curveTo(21.2f, 5.7f, 21.2f, 7f, 20.4f, 7.8f)
            lineTo(10.6f, 17.6f)
            lineTo(6.2f, 18.5f)
            lineTo(7.1f, 14.1f)
            close()
        }
        duotone(block = penPath)
        outline {
            penPath()
            moveTo(14.6f, 5.3f)
            lineTo(18.7f, 9.4f)
            // Graceful signature flourish underneath
            moveTo(3.5f, 20.8f)
            curveTo(6.5f, 19.5f, 9.5f, 21.6f, 13.2f, 20.2f)
            curveTo(15.6f, 19.3f, 18f, 20.8f, 20.5f, 20.2f)
        }
    }

    val BrandingWatermark = icon("BrandingWatermark") {
        duotone { roundRectShape(3f, 4.5f, 21f, 19.5f, 2.5f) }
        outline {
            roundRectShape(3f, 4.5f, 21f, 19.5f, 2.5f)
            // Stamp / watermark block + diagonal accent line
            roundRectShape(11.2f, 12.2f, 18f, 16.6f, 1.2f)
            moveTo(6.2f, 15.2f)
            lineTo(14.5f, 8f)
        }
    }

    val Lock = icon("Lock") {
        duotone { roundRectShape(4.8f, 10.5f, 19.2f, 20.8f, 2.5f) }
        outline {
            roundRectShape(4.8f, 10.5f, 19.2f, 20.8f, 2.5f)
            moveTo(8f, 10.5f)
            lineTo(8f, 7.2f)
            curveTo(8f, 4.99f, 9.79f, 3.2f, 12f, 3.2f)
            curveTo(14.21f, 3.2f, 16f, 4.99f, 16f, 7.2f)
            lineTo(16f, 10.5f)
            moveTo(12f, 14.8f)
            lineTo(12f, 17f)
        }
        solid { circleShape(12f, 14.4f, 1.3f) }
    }

    val Badge = icon("Badge") {
        duotone { roundRectShape(2.8f, 5f, 21.2f, 19f, 2.5f) }
        outline {
            roundRectShape(2.8f, 5f, 21.2f, 19f, 2.5f)
            // Avatar circle + shoulders on left of ID card
            circleShape(8.2f, 10.3f, 2.0f)
            moveTo(5.4f, 15.8f)
            curveTo(5.8f, 13.9f, 6.9f, 13.2f, 8.2f, 13.2f)
            curveTo(9.5f, 13.2f, 10.6f, 13.9f, 11f, 15.8f)
            // Credential text lines on right of ID card
            moveTo(13.5f, 9.5f)
            lineTo(18.2f, 9.5f)
            moveTo(13.5f, 12.5f)
            lineTo(18.2f, 12.5f)
            moveTo(13.5f, 15.5f)
            lineTo(16.5f, 15.5f)
        }
    }

    // ==================== IMAGE EDITOR, CROP & FINE-TUNE STUDIO ICONS ====================

    val Crop = icon("Crop") {
        duotone(alpha = 0.14f) { roundRectShape(6.5f, 6.5f, 17.5f, 17.5f, 1.2f) }
        outline {
            // Left-top to bottom-right L-bar
            moveTo(6.5f, 2.8f)
            lineTo(6.5f, 16.2f)
            curveTo(6.5f, 16.92f, 7.08f, 17.5f, 7.8f, 17.5f)
            lineTo(21.2f, 17.5f)
            // Top-left to right-bottom L-bar
            moveTo(2.8f, 6.5f)
            lineTo(16.2f, 6.5f)
            curveTo(16.92f, 6.5f, 17.5f, 7.08f, 17.5f, 7.8f)
            lineTo(17.5f, 21.2f)
        }
    }

    val RotateRight = icon("RotateRight") {
        duotone(alpha = 0.18f) { roundRectShape(8.2f, 9.2f, 15.8f, 18.5f, 1.6f) }
        outline {
            // Miniature document core
            roundRectShape(8.2f, 9.2f, 15.8f, 18.5f, 1.6f)
            // True clockwise arc around top pointing RIGHT
            moveTo(5.2f, 12.5f)
            curveTo(5.2f, 7.8f, 8.8f, 4.3f, 13.4f, 4.3f)
            curveTo(15.6f, 4.3f, 17.4f, 5.1f, 18.7f, 6.4f)
            moveTo(15.2f, 6.7f)
            lineTo(19f, 6.7f)
            lineTo(19f, 2.9f)
        }
    }

    val RotateLeft = icon("RotateLeft") {
        duotone(alpha = 0.18f) { roundRectShape(8.2f, 9.2f, 15.8f, 18.5f, 1.6f) }
        outline {
            // Miniature document core
            roundRectShape(8.2f, 9.2f, 15.8f, 18.5f, 1.6f)
            // True counter-clockwise arc around top pointing LEFT
            moveTo(18.8f, 12.5f)
            curveTo(18.8f, 7.8f, 15.2f, 4.3f, 10.6f, 4.3f)
            curveTo(8.4f, 4.3f, 6.6f, 5.1f, 5.3f, 6.4f)
            moveTo(8.8f, 6.7f)
            lineTo(5f, 6.7f)
            lineTo(5f, 2.9f)
        }
    }

    val Fullscreen = icon("Fullscreen") {
        duotone(alpha = 0.10f) { roundRectShape(5f, 5f, 19f, 19f, 2f) }
        outline {
            moveTo(4f, 9f); lineTo(4f, 5.2f); curveTo(4f, 4.54f, 4.54f, 4f, 5.2f, 4f); lineTo(9f, 4f)
            moveTo(15f, 4f); lineTo(18.8f, 4f); curveTo(19.46f, 4f, 20f, 4.54f, 20f, 5.2f); lineTo(20f, 9f)
            moveTo(20f, 15f); lineTo(20f, 18.8f); curveTo(20f, 19.46f, 19.46f, 20f, 18.8f, 20f); lineTo(15f, 20f)
            moveTo(9f, 20f); lineTo(5.2f, 20f); curveTo(4.54f, 20f, 4f, 19.46f, 4f, 18.8f); lineTo(4f, 15f)
        }
    }

    val AutoDetectEdges = icon("AutoDetectEdges") {
        outline {
            moveTo(4f, 8.5f); lineTo(4f, 5.3f); curveTo(4f, 4.58f, 4.58f, 4f, 5.3f, 4f); lineTo(8.5f, 4f)
            moveTo(15.5f, 4f); lineTo(18.7f, 4f); curveTo(19.42f, 4f, 20f, 4.58f, 20f, 5.3f); lineTo(20f, 8.5f)
            moveTo(20f, 15.5f); lineTo(20f, 18.7f); curveTo(20f, 19.42f, 19.42f, 20f, 18.7f, 20f); lineTo(15.5f, 20f)
            moveTo(8.5f, 20f); lineTo(5.3f, 20f); curveTo(4.58f, 20f, 4f, 19.42f, 4f, 18.7f); lineTo(4f, 15.5f)
        }
        solid {
            sparkleShape(12f, 12f, 4.4f)
            sparkleShape(16.2f, 7.8f, 1.8f)
        }
    }

    val Tune = icon("Tune") {
        duotone(alpha = 0.28f) {
            circleShape(9f, 6.2f, 2.2f)
            circleShape(15.5f, 12f, 2.2f)
            circleShape(10.5f, 17.8f, 2.2f)
        }
        outline {
            // Top slider
            moveTo(3.5f, 6.2f); lineTo(6.8f, 6.2f)
            moveTo(11.2f, 6.2f); lineTo(20.5f, 6.2f)
            circleShape(9f, 6.2f, 2.2f)
            // Middle slider
            moveTo(3.5f, 12f); lineTo(13.3f, 12f)
            moveTo(17.7f, 12f); lineTo(20.5f, 12f)
            circleShape(15.5f, 12f, 2.2f)
            // Bottom slider
            moveTo(3.5f, 17.8f); lineTo(8.3f, 17.8f)
            moveTo(12.7f, 17.8f); lineTo(20.5f, 17.8f)
            circleShape(10.5f, 17.8f, 2.2f)
        }
    }

    val TextFields = icon("TextFields") {
        outline(width = 2.0f) {
            // Primary large 'T'
            moveTo(3.2f, 5.5f); lineTo(13.8f, 5.5f)
            moveTo(8.5f, 5.5f); lineTo(8.5f, 18.8f)
            moveTo(6.5f, 18.8f); lineTo(10.5f, 18.8f)
            // Secondary smaller 'T'
            moveTo(13.5f, 10.5f); lineTo(20.8f, 10.5f)
            moveTo(17.15f, 10.5f); lineTo(17.15f, 18.8f)
            moveTo(15.5f, 18.8f); lineTo(18.8f, 18.8f)
        }
    }

    val OcrScan = icon("OcrScan") {
        duotone(alpha = 0.12f) { roundRectShape(5f, 5f, 19f, 19f, 2.2f) }
        outline {
            moveTo(3.8f, 8.2f); lineTo(3.8f, 5.2f); curveTo(3.8f, 4.43f, 4.43f, 3.8f, 5.2f, 3.8f); lineTo(8.2f, 3.8f)
            moveTo(15.8f, 3.8f); lineTo(18.8f, 3.8f); curveTo(19.57f, 3.8f, 20.2f, 4.43f, 20.2f, 5.2f); lineTo(20.2f, 8.2f)
            moveTo(20.2f, 15.8f); lineTo(20.2f, 18.8f); curveTo(20.2f, 19.57f, 19.57f, 20.2f, 18.8f, 20.2f); lineTo(15.8f, 20.2f)
            moveTo(8.2f, 20.2f); lineTo(5.2f, 20.2f); curveTo(4.43f, 20.2f, 3.8f, 19.57f, 3.8f, 18.8f); lineTo(3.8f, 15.8f)
            // Crisp 'A' / Text recognition glyph inside scanner frame
            moveTo(8.5f, 16.2f)
            lineTo(12f, 7.8f)
            lineTo(15.5f, 16.2f)
            moveTo(9.7f, 13.5f)
            lineTo(14.3f, 13.5f)
        }
    }

    val AddAPhoto = icon("AddAPhoto") {
        val camSubPath: PathBuilder.() -> Unit = {
            moveTo(13.8f, 6.8f)
            lineTo(12.6f, 5f)
            lineTo(7.8f, 5f)
            lineTo(6.6f, 6.8f)
            lineTo(4.6f, 6.8f)
            curveTo(3.44f, 6.8f, 2.5f, 7.74f, 2.5f, 8.9f)
            lineTo(2.5f, 17.9f)
            curveTo(2.5f, 19.06f, 3.44f, 20f, 4.6f, 20f)
            lineTo(17.4f, 20f)
            curveTo(18.56f, 20f, 19.5f, 19.06f, 19.5f, 17.9f)
            lineTo(19.5f, 11.2f)
        }
        duotone { roundRectShape(2.5f, 6.8f, 19.5f, 20f, 2.1f) }
        outline {
            camSubPath()
            circleShape(11f, 13.4f, 3.4f)
            // Clean non-overlapping '+' badge at top-right
            moveTo(18.5f, 3.2f)
            lineTo(18.5f, 8.8f)
            moveTo(15.7f, 6f)
            lineTo(21.3f, 6f)
        }
    }

    val ExportPdf = icon("ExportPdf") {
        duotone { roundRectShape(4.2f, 3.5f, 18.2f, 20.5f, 2.3f) }
        outline {
            moveTo(14f, 3.5f)
            lineTo(6.5f, 3.5f)
            curveTo(5.23f, 3.5f, 4.2f, 4.53f, 4.2f, 5.8f)
            lineTo(4.2f, 18.2f)
            curveTo(4.2f, 19.47f, 5.23f, 20.5f, 6.5f, 20.5f)
            lineTo(15.9f, 20.5f)
            curveTo(17.17f, 20.5f, 18.2f, 19.47f, 18.2f, 18.2f)
            lineTo(18.2f, 12.5f)
            // Upward-right export arrow
            moveTo(11.5f, 12.5f)
            lineTo(20.2f, 3.8f)
            moveTo(15.2f, 3.8f)
            lineTo(20.2f, 3.8f)
            lineTo(20.2f, 8.8f)
        }
    }

    val Undo = icon("Undo") {
        outline {
            moveTo(8.5f, 6.2f)
            lineTo(4.2f, 10.2f)
            lineTo(8.5f, 14.2f)
            moveTo(4.5f, 10.2f)
            lineTo(14.2f, 10.2f)
            curveTo(17.5f, 10.2f, 20f, 12.6f, 20f, 15.6f)
            curveTo(20f, 18.1f, 18.1f, 20f, 15.2f, 20f)
            lineTo(12f, 20f)
        }
    }

    val Reset = icon("Reset") {
        outline {
            moveTo(4.5f, 11.5f)
            curveTo(4.8f, 7.3f, 8.3f, 4.2f, 12.5f, 4.2f)
            curveTo(16.8f, 4.2f, 20.2f, 7.7f, 20.2f, 12f)
            curveTo(20.2f, 16.3f, 16.8f, 19.8f, 12.5f, 19.8f)
            curveTo(9.8f, 19.8f, 7.4f, 18.4f, 6f, 16.3f)
            moveTo(4.2f, 7.2f)
            lineTo(4.2f, 11.8f)
            lineTo(8.8f, 11.8f)
        }
    }

    val SavePreset = icon("SavePreset") {
        val ribbon: PathBuilder.() -> Unit = {
            moveTo(6f, 3.5f)
            lineTo(18f, 3.5f)
            curveTo(19.1f, 3.5f, 20f, 4.4f, 20f, 5.5f)
            lineTo(20f, 20.5f)
            lineTo(12f, 16.2f)
            lineTo(4f, 20.5f)
            lineTo(4f, 5.5f)
            curveTo(4f, 4.4f, 4.9f, 3.5f, 6f, 3.5f)
            close()
        }
        duotone(block = ribbon)
        outline {
            ribbon()
            moveTo(12f, 7.8f)
            lineTo(12f, 12.6f)
            moveTo(9.6f, 10.2f)
            lineTo(14.4f, 10.2f)
        }
    }

    val CompareSplit = icon("CompareSplit") {
        duotone(alpha = 0.25f) {
            // Left half shaded to illustrate Before vs After split
            moveTo(6f, 4.5f)
            lineTo(12f, 4.5f)
            lineTo(12f, 19.5f)
            lineTo(6f, 19.5f)
            curveTo(4.62f, 19.5f, 3.5f, 18.38f, 3.5f, 17f)
            lineTo(3.5f, 7f)
            curveTo(3.5f, 5.62f, 4.62f, 4.5f, 6f, 4.5f)
            close()
        }
        outline {
            roundRectShape(3.5f, 4.5f, 20.5f, 19.5f, 2.5f)
            moveTo(12f, 3f)
            lineTo(12f, 21f)
            moveTo(8.5f, 10.2f)
            lineTo(6.6f, 12f)
            lineTo(8.5f, 13.8f)
            moveTo(15.5f, 10.2f)
            lineTo(17.4f, 12f)
            lineTo(15.5f, 13.8f)
        }
    }

    val TouchApp = CompareSplit

    val Visibility = icon("Visibility") {
        val eyePath: PathBuilder.() -> Unit = {
            moveTo(2.4f, 12f)
            curveTo(4.4f, 7.6f, 8f, 5.3f, 12f, 5.3f)
            curveTo(16f, 5.3f, 19.6f, 7.6f, 21.6f, 12f)
            curveTo(19.6f, 16.4f, 16f, 18.7f, 12f, 18.7f)
            curveTo(8f, 18.7f, 4.4f, 16.4f, 2.4f, 12f)
            close()
        }
        duotone(block = eyePath)
        outline {
            eyePath()
            circleShape(12f, 12f, 3.1f)
        }
        solid { circleShape(12f, 12f, 1.15f) }
    }

    // ==================== 8 FILTER PRESET ICONS ====================

    val FilterOriginal = icon("FilterOriginal") {
        duotone { roundRectShape(3.2f, 4.5f, 20.8f, 19.5f, 2.5f) }
        outline {
            roundRectShape(3.2f, 4.5f, 20.8f, 19.5f, 2.5f)
            moveTo(3.8f, 16.8f)
            lineTo(8.8f, 11.8f)
            lineTo(12.6f, 15.4f)
            lineTo(16f, 12.2f)
            lineTo(20.2f, 16.8f)
        }
        solid { circleShape(8.5f, 8.6f, 1.55f) }
    }

    val FilterAuto = icon("FilterAuto") {
        duotone(alpha = 0.25f) {
            moveTo(4.2f, 18.2f)
            lineTo(14.6f, 7.8f)
            lineTo(16.2f, 9.4f)
            lineTo(5.8f, 19.8f)
            close()
        }
        outline {
            // Precision diagonal magic wand
            moveTo(4.2f, 18.2f)
            lineTo(15f, 7.4f)
            curveTo(15.5f, 6.9f, 16.3f, 6.9f, 16.8f, 7.4f)
            curveTo(17.3f, 7.9f, 17.3f, 8.7f, 16.8f, 9.2f)
            lineTo(6f, 20f)
            curveTo(5.5f, 20.5f, 4.7f, 20.5f, 4.2f, 20f)
            curveTo(3.7f, 19.5f, 3.7f, 18.7f, 4.2f, 18.2f)
            close()
            moveTo(12.8f, 9.6f)
            lineTo(14.6f, 11.4f)
        }
        solid {
            sparkleShape(18.5f, 5.2f, 2.6f)
            sparkleShape(10.2f, 5.2f, 1.9f)
            sparkleShape(19f, 13.5f, 1.9f)
        }
    }

    val FilterClear = icon("FilterClear") {
        duotone { roundRectShape(4.5f, 3f, 19.5f, 21f, 2.4f) }
        outline {
            roundRectShape(4.5f, 3f, 19.5f, 21f, 2.4f)
            // Crisp typographic 'A' + sharp text line
            moveTo(9.2f, 14.2f)
            lineTo(12f, 7.2f)
            lineTo(14.8f, 14.2f)
            moveTo(10.1f, 12.1f)
            lineTo(13.9f, 12.1f)
            moveTo(8.2f, 17.4f)
            lineTo(15.8f, 17.4f)
        }
    }

    val FilterGrayscale = icon("FilterGrayscale") {
        solid(alpha = 0.65f) {
            val r = 8.8f
            val c = r * KAPPA
            moveTo(12f, 12f - r)
            curveTo(12f + c, 12f - r, 12f + r, 12f - c, 12f + r, 12f)
            curveTo(12f + r, 12f + c, 12f + c, 12f + r, 12f, 12f + r)
            close()
        }
        outline {
            circleShape(12f, 12f, 8.8f)
            moveTo(12f, 3.2f)
            lineTo(12f, 20.8f)
            moveTo(6.2f, 9f)
            lineTo(9.8f, 9f)
            moveTo(5.4f, 12f)
            lineTo(9.8f, 12f)
            moveTo(6.2f, 15f)
            lineTo(9.8f, 15f)
        }
    }

    val FilterMagic = icon("FilterMagic") {
        // Balanced 3-circle RGB / Color Harmony Venn emblem
        duotone(alpha = 0.22f) {
            circleShape(12f, 8.4f, 4.6f)
            circleShape(8.8f, 14.2f, 4.6f)
            circleShape(15.2f, 14.2f, 4.6f)
        }
        outline(width = 1.75f) {
            circleShape(12f, 8.4f, 4.6f)
            circleShape(8.8f, 14.2f, 4.6f)
            circleShape(15.2f, 14.2f, 4.6f)
        }
    }

    val FilterWhiteboard = icon("FilterWhiteboard") {
        duotone { roundRectShape(3.2f, 4.2f, 20.8f, 16.5f, 2.2f) }
        outline {
            roundRectShape(3.2f, 4.2f, 20.8f, 16.5f, 2.2f)
            // Easel legs + tray
            moveTo(8.8f, 16.5f); lineTo(6.8f, 20.5f)
            moveTo(15.2f, 16.5f); lineTo(17.2f, 20.5f)
            moveTo(12f, 16.5f); lineTo(12f, 19.5f)
            // Marker diagram curve inside whiteboard
            moveTo(7f, 12.2f)
            curveTo(8.8f, 8.6f, 11.2f, 13.4f, 13.5f, 9.6f)
            lineTo(17f, 9.6f)
        }
    }

    val FilterHandwriting = icon("FilterHandwriting") {
        val nibPath: PathBuilder.() -> Unit = {
            moveTo(18.8f, 3.8f)
            lineTo(20.2f, 5.2f)
            lineTo(14.8f, 13.6f)
            lineTo(7.2f, 16.8f)
            lineTo(10.4f, 9.2f)
            close()
        }
        duotone(block = nibPath)
        outline {
            nibPath()
            moveTo(7.2f, 16.8f)
            lineTo(11.6f, 12.4f)
            // Cursive handwriting ink wave
            moveTo(4f, 20.2f)
            curveTo(7f, 18.6f, 10f, 21.4f, 13.5f, 19.8f)
            curveTo(16f, 18.7f, 18.2f, 20.6f, 20.2f, 19.6f)
        }
    }

    val FilterSharpen = icon("FilterSharpen") {
        // Faceted precision diamond / optical prism
        duotone {
            moveTo(12f, 3.5f)
            lineTo(20.2f, 9.5f)
            lineTo(12f, 20.5f)
            lineTo(3.8f, 9.5f)
            close()
        }
        outline {
            moveTo(7.2f, 4.2f)
            lineTo(16.8f, 4.2f)
            lineTo(20.5f, 9.5f)
            lineTo(12f, 20.5f)
            lineTo(3.5f, 9.5f)
            close()
            moveTo(3.8f, 9.5f)
            lineTo(20.2f, 9.5f)
            moveTo(12f, 4.2f)
            lineTo(9.2f, 9.5f)
            lineTo(12f, 20.5f)
            lineTo(14.8f, 9.5f)
            lineTo(12f, 4.2f)
        }
    }

    // ==================== 6 FINE-TUNE ADJUSTMENT SLIDER ICONS ====================

    val Brightness = icon("Brightness") {
        duotone(alpha = 0.25f) { circleShape(12f, 12f, 4.2f) }
        outline {
            circleShape(12f, 12f, 4.2f)
            moveTo(12f, 3f); lineTo(12f, 5.2f)
            moveTo(12f, 18.8f); lineTo(12f, 21f)
            moveTo(3f, 12f); lineTo(5.2f, 12f)
            moveTo(18.8f, 12f); lineTo(21f, 12f)
            moveTo(5.6f, 5.6f); lineTo(7.2f, 7.2f)
            moveTo(16.8f, 16.8f); lineTo(18.4f, 18.4f)
            moveTo(18.4f, 5.6f); lineTo(16.8f, 7.2f)
            moveTo(7.2f, 16.8f); lineTo(5.6f, 18.4f)
        }
    }

    val Contrast = icon("Contrast") {
        solid(alpha = 0.72f) {
            val r = 8.6f
            val c = r * KAPPA
            moveTo(12f, 12f - r)
            curveTo(12f + c, 12f - r, 12f + r, 12f - c, 12f + r, 12f)
            curveTo(12f + r, 12f + c, 12f + c, 12f + r, 12f, 12f + r)
            close()
        }
        outline {
            circleShape(12f, 12f, 8.6f)
            moveTo(12f, 3.4f)
            lineTo(12f, 20.6f)
        }
    }

    val Saturation = icon("Saturation") {
        val dropPath: PathBuilder.() -> Unit = {
            moveTo(12f, 3.2f)
            curveTo(12f, 3.2f, 18.5f, 10.2f, 18.5f, 14.4f)
            curveTo(18.5f, 18f, 15.6f, 20.8f, 12f, 20.8f)
            curveTo(8.4f, 20.8f, 5.5f, 18f, 5.5f, 14.4f)
            curveTo(5.5f, 10.2f, 12f, 3.2f, 12f, 3.2f)
            close()
        }
        duotone(alpha = 0.24f, block = dropPath)
        outline {
            dropPath()
            moveTo(9.2f, 14.6f)
            curveTo(9.2f, 16.2f, 10.4f, 17.4f, 12f, 17.4f)
        }
    }

    val Sharpness = icon("Sharpness") {
        duotone(alpha = 0.25f) {
            moveTo(12f, 4f)
            lineTo(20f, 19.2f)
            lineTo(12f, 19.2f)
            close()
        }
        outline {
            moveTo(12f, 4f)
            lineTo(20.2f, 19.2f)
            lineTo(3.8f, 19.2f)
            close()
            moveTo(12f, 4f)
            lineTo(12f, 19.2f)
        }
    }

    val ShadowRemoval = icon("ShadowRemoval") {
        duotone(alpha = 0.22f) { circleShape(12f, 10f, 4.4f) }
        outline {
            circleShape(12f, 10f, 4.4f)
            moveTo(12f, 2.8f); lineTo(12f, 4.2f)
            moveTo(5.6f, 6f); lineTo(6.8f, 7f)
            moveTo(18.4f, 6f); lineTo(17.2f, 7f)
            // Horizon & cleared shadow lines
            moveTo(3.5f, 16.8f); lineTo(20.5f, 16.8f)
            moveTo(6.5f, 19.8f); lineTo(17.5f, 19.8f)
        }
    }

    val Denoise = icon("Denoise") {
        duotone(alpha = 0.14f) { roundRectShape(3.8f, 3.8f, 20.2f, 20.2f, 2.8f) }
        outline {
            roundRectShape(3.8f, 3.8f, 20.2f, 20.2f, 2.8f)
        }
        solid {
            circleShape(8.2f, 9f, 1.15f)
            circleShape(8.2f, 15f, 1.15f)
            circleShape(12.2f, 15f, 1.15f)
            sparkleShape(15.2f, 9.2f, 2.7f)
        }
    }
}
