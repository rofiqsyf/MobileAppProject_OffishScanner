package com.offish.app.engine.cv

import android.graphics.Bitmap
import com.offish.app.domain.model.PointF
import com.offish.app.domain.model.Quadrilateral
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

object EdgeDetector {

    /**
     * Detects 4 document corner points in the given bitmap.
     * Operates on a downscaled proxy for sub-50ms performance
     * and maps coordinates accurately back to original image dimensions.
     */
    fun detectDocumentCorners(source: Bitmap): Quadrilateral {
        if (source.isRecycled || source.width < 2 || source.height < 2) {
            return Quadrilateral.defaultFor(source.width.coerceAtLeast(1), source.height.coerceAtLeast(1), 0.0f)
        }

        val origWidth = source.width
        val origHeight = source.height

        val maxDim = 512
        val maxOrig = maxOf(origWidth, origHeight)
        val scale = if (maxOrig > maxDim) maxDim.toFloat() / maxOrig.toFloat() else 1.0f

        val scaledWidth = (origWidth * scale).roundToInt().coerceIn(2, origWidth)
        val scaledHeight = (origHeight * scale).roundToInt().coerceIn(2, origHeight)

        val scaledBitmap = if (scaledWidth != origWidth || scaledHeight != origHeight) {
            Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
        } else {
            source
        }

        val total = scaledWidth * scaledHeight
        val buf = IntArray(total)
        scaledBitmap.getPixels(buf, 0, scaledWidth, 0, 0, scaledWidth, scaledHeight)
        if (scaledBitmap !== source && !scaledBitmap.isRecycled) {
            scaledBitmap.recycle()
        }

        if (scaledWidth < 16 || scaledHeight < 16) {
            return Quadrilateral.defaultFor(origWidth, origHeight, 0.0f)
        }

        // Convert to grayscale in-place to save allocation
        for (i in 0 until total) {
            val c = buf[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            buf[i] = (r * 299 + g * 587 + b * 114) / 1000
        }

        // Sobel gradient magnitude
        val edges = IntArray(total)
        var maxGrad = 0
        for (y in 1 until scaledHeight - 1) {
            val rowPrev = (y - 1) * scaledWidth
            val rowCurr = y * scaledWidth
            val rowNext = (y + 1) * scaledWidth
            for (x in 1 until scaledWidth - 1) {
                val gx = (buf[rowPrev + x + 1] + 2 * buf[rowCurr + x + 1] + buf[rowNext + x + 1]) -
                    (buf[rowPrev + x - 1] + 2 * buf[rowCurr + x - 1] + buf[rowNext + x - 1])
                val gy = (buf[rowNext + x - 1] + 2 * buf[rowNext + x] + buf[rowNext + x + 1]) -
                    (buf[rowPrev + x - 1] + 2 * buf[rowPrev + x] + buf[rowPrev + x + 1])
                val mag = abs(gx) + abs(gy)
                edges[rowCurr + x] = mag
                if (mag > maxGrad) maxGrad = mag
            }
        }

        // Threshold strong edge candidates
        val threshold = (maxGrad * 0.35f).toInt().coerceAtLeast(30)
        var tlX = scaledWidth.toFloat(); var tlY = scaledHeight.toFloat(); var minSum = Float.MAX_VALUE
        var brX = 0f; var brY = 0f; var maxSum = -Float.MAX_VALUE
        var trX = 0f; var trY = scaledHeight.toFloat(); var minDiff = Float.MAX_VALUE
        var blX = scaledWidth.toFloat(); var blY = 0f; var maxDiff = -Float.MAX_VALUE

        var edgeCount = 0
        val marginX = (scaledWidth * 0.04f).toInt().coerceAtLeast(1)
        val marginY = (scaledHeight * 0.04f).toInt().coerceAtLeast(1)

        for (y in marginY until scaledHeight - marginY) {
            val row = y * scaledWidth
            for (x in marginX until scaledWidth - marginX) {
                if (edges[row + x] >= threshold) {
                    edgeCount++
                    val sum = (x + y).toFloat()
                    val diff = (y - x).toFloat()

                    if (sum < minSum) { minSum = sum; tlX = x.toFloat(); tlY = y.toFloat() }
                    if (sum > maxSum) { maxSum = sum; brX = x.toFloat(); brY = y.toFloat() }
                    if (diff < minDiff) { minDiff = diff; trX = x.toFloat(); trY = y.toFloat() }
                    if (diff > maxDiff) { maxDiff = diff; blX = x.toFloat(); blY = y.toFloat() }
                }
            }
        }

        val invScaleX = origWidth.toFloat() / scaledWidth.toFloat()
        val invScaleY = origHeight.toFloat() / scaledHeight.toFloat()

        return if (edgeCount > (total * 0.01f)) {
            val w1 = hypot((trX - tlX).toDouble(), (trY - tlY).toDouble()).toFloat()
            val w2 = hypot((brX - blX).toDouble(), (brY - blY).toDouble()).toFloat()
            val h1 = hypot((blX - tlX).toDouble(), (blY - tlY).toDouble()).toFloat()
            val h2 = hypot((brX - trX).toDouble(), (brY - trY).toDouble()).toFloat()

            val isProperlyOrdered = tlX < trX - scaledWidth * 0.2f &&
                blX < brX - scaledWidth * 0.2f &&
                tlY < blY - scaledHeight * 0.2f &&
                trY < brY - scaledHeight * 0.2f

            if (isProperlyOrdered &&
                w1 > scaledWidth * 0.50f && w2 > scaledWidth * 0.50f &&
                h1 > scaledHeight * 0.50f && h2 > scaledHeight * 0.50f
            ) {
                Quadrilateral(
                    topLeft = PointF((tlX * invScaleX).coerceIn(0f, origWidth.toFloat()), (tlY * invScaleY).coerceIn(0f, origHeight.toFloat())),
                    topRight = PointF((trX * invScaleX).coerceIn(0f, origWidth.toFloat()), (trY * invScaleY).coerceIn(0f, origHeight.toFloat())),
                    bottomRight = PointF((brX * invScaleX).coerceIn(0f, origWidth.toFloat()), (brY * invScaleY).coerceIn(0f, origHeight.toFloat())),
                    bottomLeft = PointF((blX * invScaleX).coerceIn(0f, origWidth.toFloat()), (blY * invScaleY).coerceIn(0f, origHeight.toFloat())),
                    referenceWidth = origWidth,
                    referenceHeight = origHeight
                )
            } else {
                Quadrilateral.defaultFor(origWidth, origHeight, 0.0f)
            }
        } else {
            Quadrilateral.defaultFor(origWidth, origHeight, 0.0f)
        }
    }
}
