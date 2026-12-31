package com.offish.app.engine.cv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import com.offish.app.domain.model.Quadrilateral
import kotlin.math.hypot
import kotlin.math.roundToInt

object PerspectiveTransform {

    /**
     * Corrects the perspective of a document given 4 corner points.
     * Uses scale-independent coordinates and fills white canvas background
     * so warped edges never produce black borders in JPEG output.
     */
    fun warp(source: Bitmap, quad: Quadrilateral, maxDim: Int = 3508): Bitmap {
        if (source.isRecycled || source.width <= 0 || source.height <= 0) {
            return Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        }

        val scaledQuad = quad.scaledTo(source.width, source.height)
        val tl = scaledQuad.topLeft
        val tr = scaledQuad.topRight
        val br = scaledQuad.bottomRight
        val bl = scaledQuad.bottomLeft

        val widthTop = hypot((tr.x - tl.x).toDouble(), (tr.y - tl.y).toDouble()).toFloat()
        val widthBottom = hypot((br.x - bl.x).toDouble(), (br.y - bl.y).toDouble()).toFloat()
        var targetWidth = maxOf(widthTop, widthBottom).roundToInt().coerceAtLeast(100)

        val heightLeft = hypot((bl.x - tl.x).toDouble(), (bl.y - tl.y).toDouble()).toFloat()
        val heightRight = hypot((br.x - tr.x).toDouble(), (br.y - tr.y).toDouble()).toFloat()
        var targetHeight = maxOf(heightLeft, heightRight).roundToInt().coerceAtLeast(100)

        val safeMaxDim = maxDim.coerceAtLeast(100)
        val maxTarget = maxOf(targetWidth, targetHeight)
        if (maxTarget > safeMaxDim) {
            val scale = safeMaxDim.toFloat() / maxTarget.toFloat()
            targetWidth = (targetWidth * scale).roundToInt().coerceAtLeast(100)
            targetHeight = (targetHeight * scale).roundToInt().coerceAtLeast(100)
        }

        val destBitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        destBitmap.eraseColor(Color.WHITE)
        val canvas = Canvas(destBitmap)

        val maxW = source.width.toFloat()
        val maxH = source.height.toFloat()
        val srcPoints = floatArrayOf(
            tl.x.coerceIn(0f, maxW), tl.y.coerceIn(0f, maxH),
            tr.x.coerceIn(0f, maxW), tr.y.coerceIn(0f, maxH),
            br.x.coerceIn(0f, maxW), br.y.coerceIn(0f, maxH),
            bl.x.coerceIn(0f, maxW), bl.y.coerceIn(0f, maxH)
        )

        val dstPoints = floatArrayOf(
            0f, 0f,
            targetWidth.toFloat(), 0f,
            targetWidth.toFloat(), targetHeight.toFloat(),
            0f, targetHeight.toFloat()
        )

        val matrix = Matrix()
        val success = matrix.setPolyToPoly(srcPoints, 0, dstPoints, 0, 4)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (success) {
            canvas.drawBitmap(source, matrix, paint)
        } else {
            // Safe aspect-preserving scaled fallback if quad is degenerate
            canvas.drawBitmap(
                source,
                Rect(0, 0, source.width, source.height),
                Rect(0, 0, targetWidth, targetHeight),
                paint
            )
        }

        return destBitmap
    }
}
