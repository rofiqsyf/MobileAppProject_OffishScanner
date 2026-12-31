package com.offish.app.engine.cv

import android.graphics.Bitmap
import com.offish.app.domain.model.FilterType
import kotlin.math.roundToInt

data class FilterSuggestion(
    val recommendedFilter: FilterType,
    val reason: String,
    val confidence: Float
)

object HistogramAnalyzer {

    /**
     * Analyzes image color variance, luminance, and ink ratio to provide
     * intelligent filter recommendation.
     */
    fun analyzeAndSuggest(bitmap: Bitmap): FilterSuggestion {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return FilterSuggestion(FilterType.AUTO_ENHANCE, "Preset default seimbang", 0.5f)
        }

        val scale = minOf(160f / bitmap.width.toFloat(), 240f / bitmap.height.toFloat(), 1.0f)
        val sampleW = (bitmap.width * scale).roundToInt().coerceIn(1, bitmap.width)
        val sampleH = (bitmap.height * scale).roundToInt().coerceIn(1, bitmap.height)
        val sampled = if (sampleW != bitmap.width || sampleH != bitmap.height) {
            Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, false)
        } else {
            bitmap
        }

        val totalPixels = sampleW * sampleH
        val pixels = IntArray(totalPixels)
        sampled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (sampled !== bitmap && !sampled.isRecycled) {
            sampled.recycle()
        }

        var totalLum = 0L
        var totalSat = 0f
        var darkPixelCount = 0
        var midPixelCount = 0
        var brightPixelCount = 0
        var glarePixelCount = 0

        for (i in 0 until totalPixels) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF

            val lum = (r * 299 + g * 587 + b * 114) / 1000
            totalLum += lum

            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            val sat = if (maxC > 0) (maxC - minC).toFloat() / maxC.toFloat() else 0f
            totalSat += sat

            when {
                lum < 80 -> darkPixelCount++
                lum in 80..180 -> midPixelCount++
                else -> {
                    brightPixelCount++
                    if (lum >= 235) glarePixelCount++
                }
            }
        }

        val avgLum = totalLum / totalPixels.toFloat()
        val avgSat = totalSat / totalPixels.toFloat()
        val darkRatio = darkPixelCount / totalPixels.toFloat()
        val brightRatio = brightPixelCount / totalPixels.toFloat()
        val midRatio = midPixelCount / totalPixels.toFloat()
        val glareRatio = glarePixelCount / totalPixels.toFloat()

        return when {
            // Whiteboard photo: very bright glossy board with glare reflections
            avgLum > 205f && brightRatio > 0.84f && glareRatio > 0.25f -> {
                FilterSuggestion(
                    FilterType.WHITEBOARD,
                    "Terdeteksi pantulan papan tulis. Whiteboard akan menghapus silau dan memperjelas spidol.",
                    0.86f
                )
            }
            // Document with colored stamp or signatures (moderate saturation on bright paper)
            avgSat > 0.16f && brightRatio > 0.45f -> {
                FilterSuggestion(
                    FilterType.MAGIC_COLOR,
                    "Terdeteksi warna tinta/stempel. Magic Color memutihkan kertas dan menonjolkan warna.",
                    0.88f
                )
            }
            // Crisp text document (bright white background with dark text)
            brightRatio > 0.70f && darkRatio in 0.02f..0.22f && avgSat < 0.12f -> {
                FilterSuggestion(
                    FilterType.CLEAR_TEXT,
                    "Dokumen teks dominan hitam-putih. Gunakan Teks Jelas (B&W) untuk latar bersih.",
                    0.92f
                )
            }
            // Faint handwriting (high mid-tone ratio, pencil strokes)
            midRatio > 0.35f && avgSat < 0.15f -> {
                FilterSuggestion(
                    FilterType.HANDWRITING,
                    "Terdeteksi goresan pensil/tulisan tangan. Preset ini mempertahankan garis halus.",
                    0.80f
                )
            }
            else -> {
                FilterSuggestion(
                    FilterType.AUTO_ENHANCE,
                    "Auto Enhance menyamakan pencahayaan dan mempertahankan detail warna asli.",
                    0.75f
                )
            }
        }
    }
}
