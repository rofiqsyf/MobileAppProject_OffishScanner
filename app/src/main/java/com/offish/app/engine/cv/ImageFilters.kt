package com.offish.app.engine.cv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Build
import com.offish.app.domain.model.DenoiseLevel
import com.offish.app.domain.model.FilterSettings
import com.offish.app.domain.model.FilterType
import kotlin.math.min
import kotlin.math.roundToInt

object ImageFilters {

    /**
     * Applies filter preset and fine-tuning sliders in optimal photographic order:
     * Denoise -> Shadow Removal -> Preset -> Color Controls -> Sharpen.
     * Accelerated by multi-core parallel tile/strip execution on high-res scans.
     * Short-circuits ORIGINAL when all adjustments are neutral for 100% lossless quality.
     */
    private fun ensureSoftwareBitmap(source: Bitmap): Bitmap {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        } else {
            source
        }
    }

    fun applyFilters(source: Bitmap, settings: FilterSettings): Bitmap {
        if (source.isRecycled || source.width <= 0 || source.height <= 0) return source

        val baseDefaults = FilterSettings.defaultFor(settings.filterType)
        val deltaBrightness = settings.brightness - baseDefaults.brightness
        val deltaContrast = settings.contrast - baseDefaults.contrast
        val deltaSaturation = settings.saturation - baseDefaults.saturation
        val effectiveSharpness = settings.sharpness.coerceIn(0, 100)

        if (settings.filterType == FilterType.ORIGINAL &&
            deltaBrightness == 0 &&
            deltaContrast == 0 &&
            deltaSaturation == 0 &&
            effectiveSharpness == 0 &&
            settings.shadowRemoval == 0 &&
            settings.denoiseLevel == DenoiseLevel.OFF
        ) {
            return source
        }

        var current = ensureSoftwareBitmap(source)

        // Step 1: Edge-preserving multi-core denoise BEFORE binarization or sharpening
        if (settings.denoiseLevel != DenoiseLevel.OFF) {
            val denoised = applyDenoise(current, settings.denoiseLevel)
            if (denoised !== current && current !== source && !current.isRecycled) {
                current.recycle()
            }
            current = denoised
        }

        // Step 2: Multi-core shadow normalization
        val effectiveShadow = if (settings.filterType == FilterType.ORIGINAL) {
            settings.shadowRemoval
        } else {
            (settings.shadowRemoval * 0.65f).toInt().coerceIn(0, 75)
        }
        if (effectiveShadow > 0) {
            val deshadowed = ShadowRemoval.removeShadows(current, effectiveShadow)
            if (deshadowed !== current && current !== source && !current.isRecycled) {
                current.recycle()
            }
            current = deshadowed
        }

        // Step 3: Preset Base Transformation
        val afterPreset = when (settings.filterType) {
            FilterType.ORIGINAL -> current
            FilterType.AUTO_ENHANCE -> applyAutoEnhance(current)
            FilterType.CLEAR_TEXT -> applyClearText(current, settings.bwThreshold)
            FilterType.GRAYSCALE -> applyGrayscale(current)
            FilterType.MAGIC_COLOR -> applyMagicColor(current)
            FilterType.WHITEBOARD -> applyWhiteboard(current)
            FilterType.HANDWRITING -> applyHandwriting(current, settings.bwThreshold)
            FilterType.SHARPEN -> applyAutoEnhance(current)
        }
        if (afterPreset !== current && current !== source && !current.isRecycled) {
            current.recycle()
        }
        current = afterPreset

        // Step 4: Fine-Tuning Sliders (delta from preset defaults)
        if (deltaBrightness != 0 || deltaContrast != 0 || deltaSaturation != 0) {
            val adjusted = adjustColorControls(current, deltaBrightness, deltaContrast, deltaSaturation)
            if (adjusted !== current && current !== source && !current.isRecycled) {
                current.recycle()
            }
            current = adjusted
        }

        // Step 5: Multi-core Sharpen (responsive across full 0..100 range including SHARPEN preset; skipped on binary CLEAR_TEXT)
        if (effectiveSharpness > 0 && settings.filterType != FilterType.CLEAR_TEXT) {
            val sharpenStrength = if (settings.filterType == FilterType.SHARPEN) {
                (effectiveSharpness / 100f * 0.63f).coerceAtMost(0.58f)
            } else {
                (effectiveSharpness / 100f).coerceAtMost(0.55f)
            }
            val sharpened = applySharpen(current, sharpenStrength)
            if (sharpened !== current && current !== source && !current.isRecycled) {
                current.recycle()
            }
            current = sharpened
        }

        return current
    }

    fun applyAutoEnhance(source: Bitmap): Bitmap {
        if (source.width < 16 || source.height < 16) return applySimpleContrastEnhance(source)
        return applyLuminanceClahe(source, clipFactor = 2.1f, blendRatio = 0.68f, contrastBoost = 1.12f)
    }

    private fun applySimpleContrastEnhance(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val contrast = 1.22f
        val translate = (-0.5f * contrast + 0.5f) * 255f + 8f
        val cm = ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        ))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    /**
     * Multi-core Contrast Limited Adaptive Histogram Equalization (Zuiderveld CLAHE)
     * operating strictly on the Luminance channel to sharpen faded ink/pencil and ID card details
     * while preserving true RGB chromaticity (stamps, signatures, photos).
     */
    fun applyLuminanceClahe(
        source: Bitmap,
        clipFactor: Float = 2.1f,
        blendRatio: Float = 0.68f,
        contrastBoost: Float = 1.10f
    ): Bitmap {
        val softSource = ensureSoftwareBitmap(source)
        val width = softSource.width
        val height = softSource.height
        val pixels = IntArray(width * height)
        softSource.getPixels(pixels, 0, width, 0, 0, width, height)
        if (softSource !== source && !softSource.isRecycled) softSource.recycle()

        val tilesX = (width / 160).coerceIn(2, 8)
        val tilesY = (height / 160).coerceIn(2, 8)
        val tileW = (width + tilesX - 1) / tilesX
        val tileH = (height + tilesY - 1) / tilesY

        // 1. Build clipped & equalized 256-entry LUT for every tile
        val luts = Array(tilesX * tilesY) { IntArray(256) }
        for (ty in 0 until tilesY) {
            val y0 = ty * tileH
            val y1 = min(y0 + tileH, height)
            for (tx in 0 until tilesX) {
                val x0 = tx * tileW
                val x1 = min(x0 + tileW, width)
                val hist = IntArray(256)
                var count = 0
                for (y in y0 until y1) {
                    val row = y * width
                    for (x in x0 until x1) {
                        val c = pixels[row + x]
                        val r = (c shr 16) and 0xFF
                        val g = (c shr 8) and 0xFF
                        val b = c and 0xFF
                        val lum = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
                        hist[lum]++
                        count++
                    }
                }
                luts[ty * tilesX + tx] = buildClaheTileLut(hist, count.coerceAtLeast(1), clipFactor)
            }
        }

        // Precompute horizontal tile interpolation coordinates
        val halfTW = tileW * 0.5f
        val halfTH = tileH * 0.5f
        val tx0Arr = IntArray(width)
        val tx1Arr = IntArray(width)
        val fxArr = FloatArray(width)
        for (x in 0 until width) {
            val gx = ((x - halfTW) / tileW).coerceIn(0f, (tilesX - 1).toFloat())
            val i0 = gx.toInt().coerceAtMost(tilesX - 1)
            tx0Arr[x] = i0
            tx1Arr[x] = min(i0 + 1, tilesX - 1)
            fxArr[x] = gx - i0
        }

        val clampedBlend = blendRatio.coerceIn(0f, 1f)
        val invBlend = 1f - clampedBlend
        val cOffset = (-0.5f * contrastBoost + 0.5f) * 255f + 4f

        // 2. Multi-core bilinear LUT application across Luminance channel
        ParallelPixelEngine.runRowStrips(0, height, minRowsPerStrip = 64) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val gy = ((y - halfTH) / tileH).coerceIn(0f, (tilesY - 1).toFloat())
                val ty0 = gy.toInt().coerceAtMost(tilesY - 1)
                val ty1 = min(ty0 + 1, tilesY - 1)
                val fy = gy - ty0
                val invFy = 1f - fy
                val row = y * width
                val lutRow0 = ty0 * tilesX
                val lutRow1 = ty1 * tilesX

                for (x in 0 until width) {
                    val c = pixels[row + x]
                    val a = (c ushr 24) and 0xFF
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val lum = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)

                    val ix0 = tx0Arr[x]
                    val ix1 = tx1Arr[x]
                    val fx = fxArr[x]
                    val invFx = 1f - fx

                    val v00 = luts[lutRow0 + ix0][lum]
                    val v10 = luts[lutRow0 + ix1][lum]
                    val v01 = luts[lutRow1 + ix0][lum]
                    val v11 = luts[lutRow1 + ix1][lum]

                    val claheLum = (v00 * invFx + v10 * fx) * invFy + (v01 * invFx + v11 * fx) * fy
                    val blendedLum = invBlend * lum + clampedBlend * claheLum
                    val boostedLum = (blendedLum * contrastBoost + cOffset).coerceIn(0f, 255f)

                    if (lum <= 2) {
                        val add = (boostedLum - lum).roundToInt().coerceAtLeast(0)
                        val nr = (r + add).coerceIn(0, 255)
                        val ng = (g + add).coerceIn(0, 255)
                        val nb = (b + add).coerceIn(0, 255)
                        pixels[row + x] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
                    } else {
                        val ratio = boostedLum / lum.toFloat()
                        val nr = (r * ratio).roundToInt().coerceIn(0, 255)
                        val ng = (g * ratio).roundToInt().coerceIn(0, 255)
                        val nb = (b * ratio).roundToInt().coerceIn(0, 255)
                        pixels[row + x] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
                    }
                }
            }
        }

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.setPixels(pixels, 0, width, 0, 0, width, height)
        return output
    }

    internal fun buildClaheTileLut(
        rawHist: IntArray,
        totalPixels: Int,
        clipFactor: Float = 2.0f
    ): IntArray {
        val hist = rawHist.copyOf()
        val safeTotal = totalPixels.coerceAtLeast(1)
        val clipLimit = ((safeTotal * clipFactor) / 256f).roundToInt().coerceAtLeast(2)

        var excess = 0
        for (i in 0 until 256) {
            if (hist[i] > clipLimit) {
                excess += (hist[i] - clipLimit)
                hist[i] = clipLimit
            }
        }
        val addAll = excess / 256
        val rem = excess % 256
        for (i in 0 until 256) {
            hist[i] += addAll + if (i < rem) 1 else 0
        }

        val lut = IntArray(256)
        var cdf = 0L
        val denom = hist.sum().coerceAtLeast(1).toLong()
        for (i in 0 until 256) {
            cdf += hist[i]
            lut[i] = ((cdf * 255L + denom / 2L) / denom).toInt().coerceIn(0, 255)
        }
        return lut
    }

    internal fun computeSauvolaThreshold(
        mean: Double,
        stdDev: Double,
        k: Double = 0.20
    ): Double {
        return mean * (1.0 + k * ((stdDev / 128.0) - 1.0))
    }

    /**
     * Multi-core Sauvola Dual-Integral Adaptive Binarization (Mean + Local Variance/StdDev):
     * Eliminates gray speckles in low-variance shadow regions while preserving crisp thin ink strokes.
     */
    fun applyClearText(source: Bitmap, bwThreshold: Int = 128): Bitmap {
        val softSource = ensureSoftwareBitmap(source)
        val width = softSource.width
        val height = softSource.height
        val pixels = IntArray(width * height)
        softSource.getPixels(pixels, 0, width, 0, 0, width, height)
        if (softSource !== source && !softSource.isRecycled) softSource.recycle()

        val s = (width / 16).coerceIn(10, 64)
        // Lower bwThreshold -> higher k (stricter white background); higher bwThreshold -> lower k (darker ink)
        val sauvolaK = (0.20 + (128 - bwThreshold) * 0.0022).coerceIn(0.06, 0.42)

        // Use step = 4 on >12MP images to cap dual-integral LongArray heap usage to ~12 MB
        val step = if (width.toLong() * height.toLong() > 12_000_000L) 4 else 2
        val sw = (width + step - 1) / step
        val sh = (height + step - 1) / step
        val integral = LongArray(sw * sh)
        val integralSq = LongArray(sw * sh)

        for (sy in 0 until sh) {
            val y = (sy * step).coerceAtMost(height - 1)
            var sum = 0L
            var sqSum = 0L
            val rowOffset = y * width
            val intRowOffset = sy * sw
            val prevIntOffset = (sy - 1) * sw
            for (sx in 0 until sw) {
                val x = (sx * step).coerceAtMost(width - 1)
                val c = pixels[rowOffset + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = ((299 * r + 587 * g + 114 * b) / 1000).toLong()
                sum += lum
                sqSum += lum * lum
                if (sy == 0) {
                    integral[intRowOffset + sx] = sum
                    integralSq[intRowOffset + sx] = sqSum
                } else {
                    integral[intRowOffset + sx] = sum + integral[prevIntOffset + sx]
                    integralSq[intRowOffset + sx] = sqSum + integralSq[prevIntOffset + sx]
                }
            }
        }

        val sHalf = s / 2
        val sx1Arr = IntArray(width)
        val sx2Arr = IntArray(width)
        val countXArr = LongArray(width)
        for (x in 0 until width) {
            val sx1 = ((x - sHalf).coerceAtLeast(0) / step).coerceIn(0, sw - 1)
            val sx2 = ((x + sHalf).coerceAtMost(width - 1) / step).coerceIn(0, sw - 1)
            sx1Arr[x] = sx1
            sx2Arr[x] = sx2
            countXArr[x] = (sx2 - sx1 + 1).toLong()
        }

        ParallelPixelEngine.runRowStrips(0, height, minRowsPerStrip = 64) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val row = y * width
                val sy1 = ((y - sHalf).coerceAtLeast(0) / step).coerceIn(0, sh - 1)
                val sy2 = ((y + sHalf).coerceAtMost(height - 1) / step).coerceIn(0, sh - 1)
                val countY = (sy2 - sy1 + 1).toLong()
                val topRowOff = (sy1 - 1) * sw
                val botRowOff = sy2 * sw

                for (x in 0 until width) {
                    val c = pixels[row + x]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val lum = (299 * r + 587 * g + 114 * b) / 1000

                    val sx1 = sx1Arr[x]
                    val sx2 = sx2Arr[x]
                    val count = (countXArr[x] * countY).coerceAtLeast(1L)
                    val invCount = 1.0 / count.toDouble()

                    val a = if (sx1 > 0 && sy1 > 0) integral[topRowOff + (sx1 - 1)] else 0L
                    val bSum = if (sy1 > 0) integral[topRowOff + sx2] else 0L
                    val cSum = if (sx1 > 0) integral[botRowOff + (sx1 - 1)] else 0L
                    val d = integral[botRowOff + sx2]
                    val sum = d - bSum - cSum + a

                    val aSq = if (sx1 > 0 && sy1 > 0) integralSq[topRowOff + (sx1 - 1)] else 0L
                    val bSq = if (sy1 > 0) integralSq[topRowOff + sx2] else 0L
                    val cSq = if (sx1 > 0) integralSq[botRowOff + (sx1 - 1)] else 0L
                    val dSq = integralSq[botRowOff + sx2]
                    val sqSum = dSq - bSq - cSq + aSq

                    val mean = sum.toDouble() * invCount
                    val variance = (sqSum.toDouble() * invCount - mean * mean).coerceAtLeast(0.0)
                    val stdDev = kotlin.math.sqrt(variance)
                    val threshold = computeSauvolaThreshold(mean, stdDev, sauvolaK)

                    pixels[row + x] = if (lum.toDouble() < threshold) {
                        0xFF000000.toInt()
                    } else {
                        0xFFFFFFFF.toInt()
                    }
                }
            }
        }

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.setPixels(pixels, 0, width, 0, 0, width, height)
        return output
    }

    fun applyGrayscale(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val cm = ColorMatrix().apply { setSaturation(0f) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    fun applyMagicColor(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val satMatrix = ColorMatrix().apply { setSaturation(1.38f) }
        val contrast = 1.24f
        val translate = (-0.5f * contrast + 0.5f) * 255f + 8f
        val conMatrix = ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        ))
        satMatrix.postConcat(conMatrix)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(satMatrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    fun applyWhiteboard(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val contrast = 1.38f
        val translate = (-0.5f * contrast + 0.5f) * 255f + 32f
        val cm = ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        ))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    fun applyHandwriting(source: Bitmap, bwThreshold: Int = 115): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val sat = ColorMatrix().apply { setSaturation(0.35f) }
        val delta = (bwThreshold - 115) * 0.25f
        val contrast = 1.32f
        val translate = (-0.5f * contrast + 0.5f) * 255f + 15f - delta
        val con = ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        ))
        sat.postConcat(con)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(sat)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    fun applySharpenText(source: Bitmap): Bitmap {
        val enhanced = applyAutoEnhance(source)
        val sharpened = applySharpen(enhanced, 0.38f)
        if (sharpened !== enhanced && !enhanced.isRecycled) {
            enhanced.recycle()
        }
        return sharpened
    }

    /**
     * Multi-core tiled 3x3 Convolution Sharpening:
     * Processes 64-row chunks across all CPU cores while capping per-worker RAM to < 700 KB
     * (avoiding full-image double allocation on 12MP scans).
     */
    fun applySharpen(source: Bitmap, strength: Float): Bitmap {
        if (strength <= 0f || source.width < 3 || source.height < 3) return source
        val width = source.width
        val height = source.height
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        val edgeBuf = IntArray(width)
        source.getPixels(edgeBuf, 0, width, 0, 0, width, 1)
        result.setPixels(edgeBuf, 0, width, 0, 0, width, 1)
        source.getPixels(edgeBuf, 0, width, 0, height - 1, width, 1)
        result.setPixels(edgeBuf, 0, width, 0, height - 1, width, 1)

        val center = 1.0f + 4.0f * strength
        val edge = -strength
        val tileRows = 64

        ParallelPixelEngine.runRowStrips(1, height - 1, minRowsPerStrip = 64) { stripStart, stripEnd ->
            val maxChunk = min(tileRows, stripEnd - stripStart)
            val inTile = IntArray((maxChunk + 2) * width)
            val outTile = IntArray(maxChunk * width)

            var y0 = stripStart
            while (y0 < stripEnd) {
                val rows = min(maxChunk, stripEnd - y0)
                synchronized(source) {
                    source.getPixels(inTile, 0, width, 0, y0 - 1, width, rows + 2)
                }

                for (r in 0 until rows) {
                    val prevOff = r * width
                    val currOff = (r + 1) * width
                    val nextOff = (r + 2) * width
                    val outOff = r * width

                    outTile[outOff] = inTile[currOff]
                    outTile[outOff + width - 1] = inTile[currOff + width - 1]

                    for (x in 1 until width - 1) {
                        val cCenter = inTile[currOff + x]
                        val cTop = inTile[prevOff + x]
                        val cBottom = inTile[nextOff + x]
                        val cLeft = inTile[currOff + x - 1]
                        val cRight = inTile[currOff + x + 1]

                        val rSum = ((cCenter shr 16) and 0xFF) * center +
                            (((cTop shr 16) and 0xFF) + ((cBottom shr 16) and 0xFF) +
                                ((cLeft shr 16) and 0xFF) + ((cRight shr 16) and 0xFF)) * edge
                        val gSum = ((cCenter shr 8) and 0xFF) * center +
                            (((cTop shr 8) and 0xFF) + ((cBottom shr 8) and 0xFF) +
                                ((cLeft shr 8) and 0xFF) + ((cRight shr 8) and 0xFF)) * edge
                        val bSum = (cCenter and 0xFF) * center +
                            ((cTop and 0xFF) + (cBottom and 0xFF) + (cLeft and 0xFF) + (cRight and 0xFF)) * edge

                        val a = (cCenter ushr 24) and 0xFF
                        val red = rSum.roundToInt().coerceIn(0, 255)
                        val grn = gSum.roundToInt().coerceIn(0, 255)
                        val blu = bSum.roundToInt().coerceIn(0, 255)
                        outTile[outOff + x] = (a shl 24) or (red shl 16) or (grn shl 8) or blu
                    }
                }

                synchronized(result) {
                    result.setPixels(outTile, 0, width, 0, y0, width, rows)
                }
                y0 += rows
            }
        }

        return result
    }

    /**
     * Multi-core tiled weighted Gaussian-like edge-preserving denoise (< 700 KB per worker).
     */
    private fun applyDenoise(source: Bitmap, level: DenoiseLevel): Bitmap {
        if (level == DenoiseLevel.OFF || source.width < 3 || source.height < 3) return source
        val width = source.width
        val height = source.height
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        val edgeBuf = IntArray(width)
        source.getPixels(edgeBuf, 0, width, 0, 0, width, 1)
        result.setPixels(edgeBuf, 0, width, 0, 0, width, 1)
        source.getPixels(edgeBuf, 0, width, 0, height - 1, width, 1)
        result.setPixels(edgeBuf, 0, width, 0, height - 1, width, 1)

        val centerWeight = when (level) {
            DenoiseLevel.LOW -> 12
            DenoiseLevel.MEDIUM -> 6
            DenoiseLevel.HIGH -> 2
            DenoiseLevel.OFF -> 16
        }
        val orthoWeight = 2
        val diagWeight = 1
        val totalWeight = centerWeight + 4 * orthoWeight + 4 * diagWeight
        val tileRows = 64

        ParallelPixelEngine.runRowStrips(1, height - 1, minRowsPerStrip = 64) { stripStart, stripEnd ->
            val maxChunk = min(tileRows, stripEnd - stripStart)
            val inTile = IntArray((maxChunk + 2) * width)
            val outTile = IntArray(maxChunk * width)

            var y0 = stripStart
            while (y0 < stripEnd) {
                val rows = min(maxChunk, stripEnd - y0)
                synchronized(source) {
                    source.getPixels(inTile, 0, width, 0, y0 - 1, width, rows + 2)
                }

                for (r in 0 until rows) {
                    val prevOff = r * width
                    val currOff = (r + 1) * width
                    val nextOff = (r + 2) * width
                    val outOff = r * width

                    outTile[outOff] = inTile[currOff]
                    outTile[outOff + width - 1] = inTile[currOff + width - 1]

                    for (x in 1 until width - 1) {
                        val c = inTile[currOff + x]
                        val t = inTile[prevOff + x]; val b = inTile[nextOff + x]
                        val l = inTile[currOff + x - 1]; val ri = inTile[currOff + x + 1]
                        val tl = inTile[prevOff + x - 1]; val tr = inTile[prevOff + x + 1]
                        val bl = inTile[nextOff + x - 1]; val br = inTile[nextOff + x + 1]

                        val rVal = (
                            ((c shr 16) and 0xFF) * centerWeight +
                                (((t shr 16) and 0xFF) + ((b shr 16) and 0xFF) + ((l shr 16) and 0xFF) + ((ri shr 16) and 0xFF)) * orthoWeight +
                                (((tl shr 16) and 0xFF) + ((tr shr 16) and 0xFF) + ((bl shr 16) and 0xFF) + ((br shr 16) and 0xFF)) * diagWeight
                            ) / totalWeight
                        val gVal = (
                            ((c shr 8) and 0xFF) * centerWeight +
                                (((t shr 8) and 0xFF) + ((b shr 8) and 0xFF) + ((l shr 8) and 0xFF) + ((ri shr 8) and 0xFF)) * orthoWeight +
                                (((tl shr 8) and 0xFF) + ((tr shr 8) and 0xFF) + ((bl shr 8) and 0xFF) + ((br shr 8) and 0xFF)) * diagWeight
                            ) / totalWeight
                        val bVal = (
                            (c and 0xFF) * centerWeight +
                                ((t and 0xFF) + (b and 0xFF) + (l and 0xFF) + (ri and 0xFF)) * orthoWeight +
                                ((tl and 0xFF) + (tr and 0xFF) + (bl and 0xFF) + (br and 0xFF)) * diagWeight
                            ) / totalWeight

                        val a = (c ushr 24) and 0xFF
                        outTile[outOff + x] = (a shl 24) or (rVal shl 16) or (gVal shl 8) or bVal
                    }
                }

                synchronized(result) {
                    result.setPixels(outTile, 0, width, 0, y0, width, rows)
                }
                y0 += rows
            }
        }

        return result
    }

    fun adjustColorControls(
        source: Bitmap,
        brightness: Int,
        contrast: Int,
        saturation: Int
    ): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val scale = (1f + contrast / 100f).coerceIn(0.2f, 2.5f)
        val offset = brightness * 1.5f + (-0.5f * scale + 0.5f) * 255f

        val cm = ColorMatrix().apply {
            setSaturation((1f + saturation / 100f).coerceIn(0f, 2.5f))
        }
        val bcMatrix = ColorMatrix(floatArrayOf(
            scale, 0f, 0f, 0f, offset,
            0f, scale, 0f, 0f, offset,
            0f, 0f, scale, 0f, offset,
            0f, 0f, 0f, 1f, 0f
        ))
        cm.postConcat(bcMatrix)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }
}
