package com.offish.app.engine.cv

import android.graphics.Bitmap
import android.os.Build
import kotlin.math.max
import kotlin.math.min

object ShadowRemoval {

    /**
     * Multi-core parallelized document shadow removal and uneven illumination normalization.
     * Uses proportional background luminance blocks + centered bilinear interpolation,
     * mutating the shared pixel buffer across disjoint horizontal row strips on all CPU cores.
     */
    fun removeShadows(source: Bitmap, strengthPercent: Int = 70): Bitmap {
        if (strengthPercent <= 0 || source.isRecycled || source.width <= 0 || source.height <= 0) {
            return source
        }
        val safeSource = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false) ?: return source
        } else {
            source
        }

        val width = safeSource.width
        val height = safeSource.height
        val pixels = IntArray(width * height)
        safeSource.getPixels(pixels, 0, width, 0, 0, width, height)
        if (safeSource !== source && !safeSource.isRecycled) {
            safeSource.recycle()
        }

        // Proportional block size prevents dark stamps/photos from washing out with bright halos
        val step = max(16, min(width, height) / 24).coerceAtMost(96)
        val bgW = ((width + step - 1) / step).coerceAtLeast(1)
        val bgH = ((height + step - 1) / step).coerceAtLeast(1)
        val bg = FloatArray(bgW * bgH)

        // Step 1: Sample local max luminance across every block in parallel
        ParallelPixelEngine.runRowStrips(0, bgH, minRowsPerStrip = 4) { byStart, byEnd ->
            for (by in byStart until byEnd) {
                val startY = by * step
                val endY = min(startY + step, height)
                for (bx in 0 until bgW) {
                    val startX = bx * step
                    val endX = min(startX + step, width)

                    var maxLum = 0
                    var y = startY
                    while (y < endY) {
                        val row = y * width
                        var x = startX
                        while (x < endX) {
                            val c = pixels[row + x]
                            val r = (c shr 16) and 0xFF
                            val g = (c shr 8) and 0xFF
                            val b = c and 0xFF
                            val lum = (r * 299 + g * 587 + b * 114) / 1000
                            if (lum > maxLum) maxLum = lum
                            x += 2
                        }
                        y += 2
                    }
                    bg[by * bgW + bx] = maxLum.toFloat().coerceAtLeast(70f)
                }
            }
        }

        // Step 2: Smooth background illumination grid (3x3 box blur)
        val smoothedBg = FloatArray(bgW * bgH)
        for (by in 0 until bgH) {
            for (bx in 0 until bgW) {
                var sum = 0f
                var count = 0
                for (dy in -1..1) {
                    val ny = by + dy
                    if (ny in 0 until bgH) {
                        for (dx in -1..1) {
                            val nx = bx + dx
                            if (nx in 0 until bgW) {
                                sum += bg[ny * bgW + nx]
                                count++
                            }
                        }
                    }
                }
                smoothedBg[by * bgW + bx] = sum / count.coerceAtLeast(1)
            }
        }

        // Step 3: Multi-core centered bilinear interpolation & in-place illumination division
        val weight = (strengthPercent / 100f).coerceIn(0f, 0.78f)
        val oneMinusWeight = 1f - weight
        val targetPaperWhite = 242f
        val halfStep = step * 0.5f
        val maxBgX = (bgW - 1).toFloat()
        val maxBgY = (bgH - 1).toFloat()

        // Precompute horizontal interpolation indices & weights once (O(width) instead of O(width*height)!)
        val x0Arr = IntArray(width)
        val x1Arr = IntArray(width)
        val txArr = FloatArray(width)
        for (x in 0 until width) {
            val fx = ((x - halfStep) / step).coerceIn(0f, maxBgX)
            val x0 = fx.toInt().coerceAtMost(bgW - 1)
            x0Arr[x] = x0
            x1Arr[x] = min(x0 + 1, bgW - 1)
            txArr[x] = fx - x0
        }

        ParallelPixelEngine.runRowStrips(0, height, minRowsPerStrip = 64) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val fy = ((y - halfStep) / step).coerceIn(0f, maxBgY)
                val y0 = fy.toInt().coerceAtMost(bgH - 1)
                val y1 = min(y0 + 1, bgH - 1)
                val ty = fy - y0
                val oneMinusTy = 1f - ty
                val row = y * width
                val bgRow0 = y0 * bgW
                val bgRow1 = y1 * bgW

                for (x in 0 until width) {
                    val x0 = x0Arr[x]
                    val x1 = x1Arr[x]
                    val tx = txArr[x]
                    val oneMinusTx = 1f - tx

                    val estBg = (smoothedBg[bgRow0 + x0] * oneMinusTx + smoothedBg[bgRow0 + x1] * tx) * oneMinusTy +
                        (smoothedBg[bgRow1 + x0] * oneMinusTx + smoothedBg[bgRow1 + x1] * tx) * ty

                    val c = pixels[row + x]
                    val a = (c ushr 24) and 0xFF
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF

                    val ratio = (targetPaperWhite / estBg).coerceIn(0.92f, 1.85f)
                    val normR = min(255f, r * ratio)
                    val normG = min(255f, g * ratio)
                    val normB = min(255f, b * ratio)

                    val finalR = (oneMinusWeight * r + weight * normR).toInt().coerceIn(0, 255)
                    val finalG = (oneMinusWeight * g + weight * normG).toInt().coerceIn(0, 255)
                    val finalB = (oneMinusWeight * b + weight * normB).toInt().coerceIn(0, 255)

                    pixels[row + x] = (a shl 24) or (finalR shl 16) or (finalG shl 8) or finalB
                }
            }
        }

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }
}
