package com.offish.app.engine.cv

import com.offish.app.domain.model.DenoiseLevel
import com.offish.app.domain.model.FilterSettings
import com.offish.app.domain.model.FilterType
import com.offish.app.domain.model.PointF
import com.offish.app.domain.model.Quadrilateral
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlgorithmTest {

    @Test
    fun testQuadrilateralOrderPoints() {
        val pts = listOf(
            PointF(100f, 100f),
            PointF(10f, 10f),
            PointF(10f, 100f),
            PointF(100f, 10f)
        )
        val quad = Quadrilateral.orderPoints(pts)

        // Top-left should have minimum (x+y)
        assertEquals(10f, quad.topLeft.x, 0.01f)
        assertEquals(10f, quad.topLeft.y, 0.01f)

        // Bottom-right should have maximum (x+y)
        assertEquals(100f, quad.bottomRight.x, 0.01f)
        assertEquals(100f, quad.bottomRight.y, 0.01f)

        assertTrue(quad.width > 50f)
        assertTrue(quad.height > 50f)
    }

    @Test
    fun testQuadrilateralOrderPointsHandlesExtremeSkewWithoutDuplicates() {
        // Skewed parallelogram where naive (x-y)/(y-x) heuristics assign duplicate corners
        val pts = listOf(
            PointF(40f, 10f),
            PointF(260f, 60f),
            PointF(200f, 180f),
            PointF(10f, 120f)
        )
        val quad = Quadrilateral.orderPoints(pts)
        val uniqueCorners = setOf(quad.topLeft, quad.topRight, quad.bottomRight, quad.bottomLeft)
        assertEquals(4, uniqueCorners.size)
        assertEquals(PointF(40f, 10f), quad.topLeft)
        assertEquals(PointF(260f, 60f), quad.topRight)
        assertEquals(PointF(200f, 180f), quad.bottomRight)
        assertEquals(PointF(10f, 120f), quad.bottomLeft)
    }

    @Test
    fun testDefaultQuadrilateralBounds() {
        val quad = Quadrilateral.defaultFor(1000, 2000, 0.1f)
        assertEquals(100f, quad.topLeft.x, 0.01f)
        assertEquals(200f, quad.topLeft.y, 0.01f)
        assertEquals(900f, quad.bottomRight.x, 0.01f)
        assertEquals(1800f, quad.bottomRight.y, 0.01f)
    }

    @Test
    fun testFilterSettingsPresets() {
        val original = FilterSettings.defaultFor(FilterType.ORIGINAL)
        assertEquals(DenoiseLevel.OFF, original.denoiseLevel)

        val clearText = FilterSettings.defaultFor(FilterType.CLEAR_TEXT)
        assertEquals(FilterType.CLEAR_TEXT, clearText.filterType)
        assertEquals(DenoiseLevel.OFF, clearText.denoiseLevel)
        assertTrue(clearText.bwThreshold > 0)
        assertTrue(clearText.shadowRemoval >= 50)

        val autoEnhance = FilterSettings.defaultFor(FilterType.AUTO_ENHANCE)
        assertEquals(FilterType.AUTO_ENHANCE, autoEnhance.filterType)
        assertTrue(autoEnhance.contrast > 0)
    }

    @Test
    fun testQuadrilateralScaledToPreservesProportions() {
        val quad = Quadrilateral.defaultFor(1000, 2000, 0.1f)
        val scaled = quad.scaledTo(3000, 4000)
        assertEquals(300f, scaled.topLeft.x, 0.01f)
        assertEquals(400f, scaled.topLeft.y, 0.01f)
        assertEquals(2700f, scaled.bottomRight.x, 0.01f)
        assertEquals(3600f, scaled.bottomRight.y, 0.01f)
    }

    @Test
    fun testParallelPixelEngineProcessesEveryRowExactlyOnce() {
        val totalRows = 1000
        val visited = IntArray(totalRows)
        ParallelPixelEngine.runRowStrips(0, totalRows, minRowsPerStrip = 32) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                visited[y] += 1
            }
        }
        for (y in 0 until totalRows) {
            assertEquals("Row $y must be processed exactly once", 1, visited[y])
        }
    }

    @Test
    fun testSauvolaThresholdSeparatesShadowBackgroundFromTextEdges() {
        // Uniform shadowed paper (mean = 135, low stdDev = 3): threshold drops well below pixel 130 -> pure white!
        val shadowThreshold = ImageFilters.computeSauvolaThreshold(mean = 135.0, stdDev = 3.0, k = 0.20)
        assertTrue("Expected low threshold on uniform shadow, got $shadowThreshold", shadowThreshold < 115.0)

        // High-contrast ink stroke boundary (mean = 135, high stdDev = 95): threshold rises to capture dark ink!
        val edgeThreshold = ImageFilters.computeSauvolaThreshold(mean = 135.0, stdDev = 95.0, k = 0.20)
        assertTrue("Expected higher threshold on text edge, got $edgeThreshold", edgeThreshold > 125.0)
        assertTrue(edgeThreshold > shadowThreshold + 15.0)
    }

    @Test
    fun testClaheTileLutClipsSpikesAndRemainsMonotonic() {
        // Construct a histogram with an extreme background spike at bin 200
        val rawHist = IntArray(256) { 4 }
        rawHist[200] = 3000
        val total = rawHist.sum()

        val lut = ImageFilters.buildClaheTileLut(rawHist, totalPixels = total, clipFactor = 2.0f)
        assertEquals(256, lut.size)
        for (i in 0 until 255) {
            assertTrue("CLAHE LUT must be monotonic at $i: ${lut[i]} <= ${lut[i + 1]}", lut[i] <= lut[i + 1])
            assertTrue(lut[i] in 0..255)
        }
        assertEquals(255, lut[255])
        // Without spike clipping, jumping across bin 200 would consume ~75% of the dynamic range (>190 levels);
        // with CLAHE clipping + uniform redistribution, the jump across bin 200 is strictly bounded (<15 levels).
        val spikeJump = lut[200] - lut[199]
        assertTrue("CLAHE must clip single-bin spike jump, got $spikeJump", spikeJump < 15)
    }
}
