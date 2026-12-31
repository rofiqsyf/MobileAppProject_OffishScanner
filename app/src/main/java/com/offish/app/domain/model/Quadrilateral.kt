package com.offish.app.domain.model

import java.io.Serializable
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

data class PointF(
    val x: Float,
    val y: Float
) : Serializable {
    fun distanceTo(other: PointF): Float {
        return hypot((x - other.x).toDouble(), (y - other.y).toDouble()).toFloat()
    }
}

data class Quadrilateral(
    val topLeft: PointF,
    val topRight: PointF,
    val bottomRight: PointF,
    val bottomLeft: PointF,
    val referenceWidth: Int = 0,
    val referenceHeight: Int = 0
) : Serializable {

    val points: List<PointF>
        get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    val width: Float
        get() = maxOf(topLeft.distanceTo(topRight), bottomLeft.distanceTo(bottomRight))

    val height: Float
        get() = maxOf(topLeft.distanceTo(bottomLeft), topRight.distanceTo(bottomRight))

    /**
     * Scales this quadrilateral proportionally to match a target bitmap dimension,
     * ensuring scale-independent warping regardless of display sampling size.
     */
    fun scaledTo(targetWidth: Int, targetHeight: Int): Quadrilateral {
        if (targetWidth <= 0 || targetHeight <= 0) return this
        val maxCoordX = maxOf(topLeft.x, topRight.x, bottomRight.x, bottomLeft.x).roundToInt()
        val maxCoordY = maxOf(topLeft.y, topRight.y, bottomRight.y, bottomLeft.y).roundToInt()
        val refW = if (referenceWidth > 0) referenceWidth else maxCoordX.coerceAtLeast(1)
        val refH = if (referenceHeight > 0) referenceHeight else maxCoordY.coerceAtLeast(1)

        val scaleX = targetWidth.toFloat() / refW.toFloat()
        val scaleY = targetHeight.toFloat() / refH.toFloat()

        return Quadrilateral(
            topLeft = PointF(topLeft.x * scaleX, topLeft.y * scaleY),
            topRight = PointF(topRight.x * scaleX, topRight.y * scaleY),
            bottomRight = PointF(bottomRight.x * scaleX, bottomRight.y * scaleY),
            bottomLeft = PointF(bottomLeft.x * scaleX, bottomLeft.y * scaleY),
            referenceWidth = targetWidth,
            referenceHeight = targetHeight
        )
    }

    companion object {
        fun defaultFor(imageWidth: Int, imageHeight: Int, marginFraction: Float = 0.04f): Quadrilateral {
            val mw = imageWidth * marginFraction
            val mh = imageHeight * marginFraction
            return Quadrilateral(
                topLeft = PointF(mw, mh),
                topRight = PointF(imageWidth - mw, mh),
                bottomRight = PointF(imageWidth - mw, imageHeight - mh),
                bottomLeft = PointF(mw, imageHeight - mh),
                referenceWidth = imageWidth,
                referenceHeight = imageHeight
            )
        }

        fun orderPoints(pts: List<PointF>, refWidth: Int = 0, refHeight: Int = 0): Quadrilateral {
            require(pts.size == 4) { "Must provide exactly 4 points" }
            val cx = pts.sumOf { it.x.toDouble() }.toFloat() / 4f
            val cy = pts.sumOf { it.y.toDouble() }.toFloat() / 4f

            // Sort clockwise in screen coordinates (y grows downward -> increasing atan2 is clockwise)
            val clockwise = pts.sortedBy { atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
            val tlIdx = clockwise.indices.minByOrNull { clockwise[it].x + clockwise[it].y } ?: 0

            val tl = clockwise[tlIdx]
            val tr = clockwise[(tlIdx + 1) % 4]
            val br = clockwise[(tlIdx + 2) % 4]
            val bl = clockwise[(tlIdx + 3) % 4]

            return Quadrilateral(
                topLeft = tl,
                topRight = tr,
                bottomRight = br,
                bottomLeft = bl,
                referenceWidth = refWidth,
                referenceHeight = refHeight
            )
        }
    }
}
