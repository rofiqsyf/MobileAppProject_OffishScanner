package com.offish.app.engine.word

import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PointF
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ExtractedPdfRunSpan(
    val text: String,
    val x: Float,
    val endX: Float,
    val fontSize: Float = 11f,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrike: Boolean = false,
    val colorHex: String? = null,
    val shdFillHex: String? = null,
    val fontName: String? = null
)

data class ExtractedPdfLine(
    val text: String,
    val x: Float,
    val y: Float,
    val fontSize: Float = 11f,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val endX: Float = x + text.length * fontSize * 0.48f,
    val fontName: String? = null,
    val isUnderline: Boolean = false,
    val isStrike: Boolean = false,
    val colorHex: String? = null,
    val shdFillHex: String? = null,
    val runs: List<ExtractedPdfRunSpan> = emptyList()
)

data class ExtractedPdfSegment(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val strokeWidth: Float = 0.5f
) {
    val isHorizontal: Boolean get() = abs(y1 - y2) <= 1.8f && abs(x2 - x1) >= 8f
    val isVertical: Boolean get() = abs(x1 - x2) <= 1.8f && abs(y2 - y1) >= 6f
    val minX: Float get() = min(x1, x2)
    val maxX: Float get() = max(x1, x2)
    val minY: Float get() = min(y1, y2)
    val maxY: Float get() = max(y1, y2)
}

data class ExtractedPdfFilledRect(
    val left: Float,
    val bottom: Float,
    val right: Float,
    val top: Float,
    val fillHex: String
)

data class ExtractedPdfInlineImage(
    val jpegBytes: ByteArray,
    val x: Float,
    val y: Float, // Top Y in PDF bottom-up coordinates
    val widthPt: Float,
    val heightPt: Float
)

data class ExtractedPdfPage(
    val pageIndex: Int,
    val widthPt: Float,
    val heightPt: Float,
    val lines: List<ExtractedPdfLine>,
    val vectorLines: List<ExtractedPdfSegment> = emptyList(),
    val filledRects: List<ExtractedPdfFilledRect> = emptyList(),
    val inlineImages: List<ExtractedPdfInlineImage> = emptyList()
)

/**
 * Dual-engine PDF text, inline image, and vector table-lattice extractor:
 * 1) Primary on Android: PDFBox-Android (extracts positioned glyph spans, RGB text colors,
 *    inline `PDImage` logos/diagrams/stamps, vector table rulings, and shaded cell backgrounds).
 * 2) Pure-Kotlin stream fallback (supports uncompressed & /FlateDecode streams, /ToUnicode CMaps,
 *    CTM transforms, RGB text colors, underlines, and `m`/`l`/`re`/`S`/`f`/`B` vector paths).
 */
object PdfTextExtractor {

    private const val MAX_NATIVE_PDF_BYTES = 40L * 1024L * 1024L
    private const val MAX_INFLATE_BYTES = 16 * 1024 * 1024

    fun extractPages(pdfFile: File): List<ExtractedPdfPage> {
        if (!pdfFile.exists() || pdfFile.length() <= 0L) return emptyList()

        val pdfBoxPages = extractPagesWithPdfBoxOrNull(pdfFile)
        if (pdfBoxPages != null) {
            return pdfBoxPages
        }

        if (pdfFile.length() > MAX_NATIVE_PDF_BYTES) return emptyList()
        return try {
            extractPagesFromBytes(pdfFile.readBytes())
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractPagesWithPdfBoxOrNull(pdfFile: File): List<ExtractedPdfPage>? {
        return try {
            val pagesOut = mutableListOf<ExtractedPdfPage>()
            PDDocument.load(pdfFile, MemoryUsageSetting.setupMixed(16L * 1024L * 1024L)).use { doc ->
                if (doc.isEncrypted) {
                    doc.isAllSecurityToBeRemoved = true
                }
                val total = doc.numberOfPages
                for (pageIdx in 0 until total) {
                    val page = doc.getPage(pageIdx)
                    val box = page.cropBox ?: page.mediaBox
                    val rawW = box.width.coerceAtLeast(100f)
                    val rawH = box.height.coerceAtLeast(100f)
                    val originX = box.lowerLeftX
                    val originY = box.lowerLeftY
                    val rotation = ((page.rotation % 360) + 360) % 360
                    val displayW = if (rotation == 90 || rotation == 270) rawH else rawW
                    val displayH = if (rotation == 90 || rotation == 270) rawW else rawH

                    val spanCollector = PositionedSpanStripper(pageIdx + 1, displayH)
                    spanCollector.getText(doc)

                    val hasDigitalText = spanCollector.spans.sumOf { it.text.length } >= 8
                    val vecCollector = PageVectorCollector(
                        page = page,
                        rawW = rawW,
                        rawH = rawH,
                        originX = originX,
                        originY = originY,
                        rotation = rotation,
                        displayW = displayW,
                        displayH = displayH,
                        captureInlineImages = hasDigitalText
                    )
                    try {
                        vecCollector.processPage(page)
                    } catch (_: Exception) { }

                    val (groupedLines, filteredRules) = groupSpansAndFilterUnderlines(
                        spans = spanCollector.spans,
                        vectorLines = vecCollector.segments,
                        filledRects = vecCollector.filledRects
                    )

                    pagesOut.add(
                        ExtractedPdfPage(
                            pageIndex = pageIdx,
                            widthPt = displayW,
                            heightPt = displayH,
                            lines = groupedLines,
                            vectorLines = filteredRules,
                            filledRects = vecCollector.filledRects,
                            inlineImages = vecCollector.inlineImages
                        )
                    )
                }
            }
            pagesOut
        } catch (_: Throwable) {
            null
        }
    }

    private class PositionedSpanStripper(
        targetOneBasedPage: Int,
        private val pageHeightPt: Float
    ) : PDFTextStripper() {
        val spans = mutableListOf<TextSpan>()
        private val glyphColors = java.util.IdentityHashMap<TextPosition, String>()

        init {
            sortByPosition = true
            startPage = targetOneBasedPage
            endPage = targetOneBasedPage
            suppressDuplicateOverlappingText = true
        }

        override fun processTextPosition(text: TextPosition?) {
            if (text != null) {
                try {
                    val rgb = graphicsState?.nonStrokingColor?.toRGB()
                    if (rgb != null) {
                        val hex = String.format(Locale.US, "%06X", rgb and 0xFFFFFF)
                        if (hex != "000000" && hex != "FFFFFF") {
                            glyphColors[text] = hex
                        }
                    }
                } catch (_: Throwable) { }
            }
            super.processTextPosition(text)
        }

        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            if (text.isNullOrEmpty() || textPositions.isNullOrEmpty()) return

            val fallbackColorHex = try {
                val rgb = graphicsState?.nonStrokingColor?.toRGB()
                if (rgb != null) {
                    val hex = String.format(Locale.US, "%06X", rgb and 0xFFFFFF)
                    if (hex != "000000" && hex != "FFFFFF") hex else null
                } else null
            } catch (_: Throwable) { null }

            // Walk glyph-by-glyph using real xDirAdj/widthDirAdj coordinates so:
            // 1) Tight kerning ("Aplikasi", "202", "Junior") never gets fake spaces injected
            // 2) Wide horizontal gaps (> max(1.38 * fontSize, 11.5pt)) split into distinct table-column spans!
            // 3) Style, font-family, and per-glyph RGB color changes stay cleanly isolated in distinct spans!
            val sb = StringBuilder()
            var segStartX = 0f
            var segEndX = 0f
            var segBottomUpY = 0f
            var segFontSize = 11f
            var segBold = false
            var segItalic = false
            var segFontFamily: String? = null
            var segColorHex: String? = null
            var hasOpenSeg = false

            fun flushSeg() {
                if (!hasOpenSeg) return
                val out = sb.toString().trim()
                if (out.isNotEmpty()) {
                    spans.add(
                        TextSpan(
                            text = out,
                            x = segStartX,
                            endX = segEndX.coerceAtLeast(segStartX + 1f),
                            y = segBottomUpY,
                            fontSize = segFontSize.coerceIn(5f, 96f),
                            isBold = segBold,
                            isItalic = segItalic,
                            colorHex = segColorHex,
                            fontName = segFontFamily
                        )
                    )
                }
                sb.setLength(0)
                hasOpenSeg = false
            }

            for (tp in textPositions) {
                val uni = tp.unicode ?: continue
                if (uni.isEmpty()) continue
                val fName = tp.font?.name ?: ""
                val b = fName.contains("Bold", ignoreCase = true) ||
                    fName.contains("Black", ignoreCase = true) ||
                    fName.contains("Heavy", ignoreCase = true) ||
                    fName.contains("Semibold", ignoreCase = true)
                val it = fName.contains("Italic", ignoreCase = true) ||
                    fName.contains("Oblique", ignoreCase = true)
                val fs = (tp.fontSizeInPt.takeIf { s -> s > 1f } ?: tp.yScale.coerceIn(6f, 72f)).coerceIn(5f, 96f)
                val gFam = cleanPdfFontFamily(fName)
                val gCol = glyphColors[tp] ?: fallbackColorHex
                val gx = tp.xDirAdj
                val gw = tp.widthDirAdj.coerceAtLeast(0.5f)
                val gy = pageHeightPt - tp.yDirAdj

                if (uni.all { ch -> ch.isWhitespace() }) {
                    // Explicit PDF space glyph: record a single space if within normal word gap
                    if (hasOpenSeg && !sb.endsWith(" ")) {
                        val gapFromEnd = (gx + gw) - segEndX
                        if (gapFromEnd > max(fs * 1.45f, 12f)) {
                            flushSeg()
                        } else {
                            sb.append(' ')
                        }
                    }
                    continue
                }

                if (!hasOpenSeg) {
                    segStartX = gx
                    segEndX = gx + gw
                    segBottomUpY = gy
                    segFontSize = fs
                    segBold = b
                    segItalic = it
                    segFontFamily = gFam
                    segColorHex = gCol
                    sb.append(uni)
                    hasOpenSeg = true
                } else {
                    val gap = gx - segEndX
                    val yDiff = abs(gy - segBottomUpY)
                    val styleChanged = b != segBold || it != segItalic ||
                        abs(fs - segFontSize) > 1.2f ||
                        gFam != segFontFamily ||
                        gCol != segColorHex
                    val colGapThreshold = max(segFontSize * 1.38f, 11.5f)
                    val wordSpaceThreshold = (segFontSize * 0.17f).coerceAtLeast(1.35f)

                    if (yDiff > segFontSize * 0.55f || gap > colGapThreshold || gap < -segFontSize * 1.5f || styleChanged) {
                        flushSeg()
                        segStartX = gx
                        segEndX = gx + gw
                        segBottomUpY = gy
                        segFontSize = fs
                        segBold = b
                        segItalic = it
                        segFontFamily = gFam
                        segColorHex = gCol
                        sb.append(uni)
                        hasOpenSeg = true
                    } else {
                        if (gap > wordSpaceThreshold && !sb.endsWith(" ")) {
                            sb.append(' ')
                        }
                        sb.append(uni)
                        segEndX = max(segEndX, gx + gw)
                    }
                }
            }
            flushSeg()
        }
    }

    private class PageVectorCollector(
        page: PDPage,
        private val rawW: Float,
        private val rawH: Float,
        private val originX: Float,
        private val originY: Float,
        private val rotation: Int,
        private val displayW: Float,
        private val displayH: Float,
        private val captureInlineImages: Boolean
    ) : PDFGraphicsStreamEngine(page) {
        val segments = mutableListOf<ExtractedPdfSegment>()
        val filledRects = mutableListOf<ExtractedPdfFilledRect>()
        val inlineImages = mutableListOf<ExtractedPdfInlineImage>()

        private val currentSubpathPts = mutableListOf<Pair<Float, Float>>()
        private val pendingRectBoxes = mutableListOf<FloatArray>()
        private var curX = 0f
        private var curY = 0f
        private var subpathStartX = 0f
        private var subpathStartY = 0f
        private val pendingSegments = mutableListOf<ExtractedPdfSegment>()

        private fun normPt(rawX: Float, rawY: Float): Pair<Float, Float> {
            val dx = rawX - originX
            val dy = rawY - originY
            return when (rotation) {
                90 -> dy to (rawW - dx)
                180 -> (rawW - dx) to (rawH - dy)
                270 -> (rawH - dy) to dx
                else -> dx to dy
            }
        }

        override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) {
            val n0 = normPt(p0.x, p0.y)
            val n1 = normPt(p1.x, p1.y)
            val n2 = normPt(p2.x, p2.y)
            val n3 = normPt(p3.x, p3.y)
            val minX = minOf(n0.first, n1.first, n2.first, n3.first)
            val maxX = maxOf(n0.first, n1.first, n2.first, n3.first)
            val minY = minOf(n0.second, n1.second, n2.second, n3.second)
            val maxY = maxOf(n0.second, n1.second, n2.second, n3.second)
            val lw = graphicsState?.lineWidth ?: 0.5f
            if (maxX - minX <= 2.4f && maxY - minY >= 6f) {
                val midX = (minX + maxX) * 0.5f
                pendingSegments.add(ExtractedPdfSegment(midX, minY, midX, maxY, maxX - minX))
            } else if (maxY - minY <= 2.4f && maxX - minX >= 8f) {
                val midY = (minY + maxY) * 0.5f
                pendingSegments.add(ExtractedPdfSegment(minX, midY, maxX, midY, maxY - minY))
            } else {
                pendingSegments.add(ExtractedPdfSegment(minX, minY, maxX, minY, lw))
                pendingSegments.add(ExtractedPdfSegment(maxX, minY, maxX, maxY, lw))
                pendingSegments.add(ExtractedPdfSegment(maxX, maxY, minX, maxY, lw))
                pendingSegments.add(ExtractedPdfSegment(minX, maxY, minX, minY, lw))
                pendingRectBoxes.add(floatArrayOf(minX, minY, maxX, maxY))
            }
        }

        override fun moveTo(x: Float, y: Float) {
            val (nx, ny) = normPt(x, y)
            curX = nx; curY = ny
            subpathStartX = nx; subpathStartY = ny
            currentSubpathPts.clear()
            currentSubpathPts.add(nx to ny)
        }

        override fun lineTo(x: Float, y: Float) {
            val (nx, ny) = normPt(x, y)
            val lw = graphicsState?.lineWidth ?: 0.5f
            pendingSegments.add(ExtractedPdfSegment(curX, curY, nx, ny, lw))
            curX = nx; curY = ny
            currentSubpathPts.add(nx to ny)
        }

        override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            val (nx, ny) = normPt(x3, y3)
            curX = nx; curY = ny
            currentSubpathPts.clear()
        }

        override fun getCurrentPoint(): PointF = PointF().apply {
            x = curX
            y = curY
        }

        override fun closePath() {
            if (abs(curX - subpathStartX) > 0.1f || abs(curY - subpathStartY) > 0.1f) {
                val lw = graphicsState?.lineWidth ?: 0.5f
                pendingSegments.add(ExtractedPdfSegment(curX, curY, subpathStartX, subpathStartY, lw))
            }
            if (currentSubpathPts.size in 4..5) {
                val minX = currentSubpathPts.minOf { it.first }
                val maxX = currentSubpathPts.maxOf { it.first }
                val minY = currentSubpathPts.minOf { it.second }
                val maxY = currentSubpathPts.maxOf { it.second }
                pendingRectBoxes.add(floatArrayOf(minX, minY, maxX, maxY))
            }
            currentSubpathPts.clear()
            curX = subpathStartX; curY = subpathStartY
        }

        override fun strokePath() {
            commitStrokedSegments()
            clearPending()
        }

        override fun fillPath(windingRule: Path.FillType?) {
            commitFilledBoxOrThinRule()
            clearPending()
        }

        override fun fillAndStrokePath(windingRule: Path.FillType?) {
            commitStrokedSegments()
            commitFilledBoxOrThinRule()
            clearPending()
        }

        override fun endPath() {
            clearPending()
        }

        override fun clip(windingRule: Path.FillType?) {}

        override fun drawImage(pdImage: PDImage?) {
            if (!captureInlineImages || pdImage == null || inlineImages.size >= 20) return
            try {
                val ctm = graphicsState?.currentTransformationMatrix ?: return
                // Transform all 4 unit-square corners to handle negative scaleY / rotated CTMs accurately
                val c0 = ctm.transformPoint(0f, 0f).let { normPt(it.x, it.y) }
                val c1 = ctm.transformPoint(1f, 0f).let { normPt(it.x, it.y) }
                val c2 = ctm.transformPoint(0f, 1f).let { normPt(it.x, it.y) }
                val c3 = ctm.transformPoint(1f, 1f).let { normPt(it.x, it.y) }
                val minX = minOf(c0.first, c1.first, c2.first, c3.first)
                val maxX = maxOf(c0.first, c1.first, c2.first, c3.first)
                val minY = minOf(c0.second, c1.second, c2.second, c3.second)
                val maxY = maxOf(c0.second, c1.second, c2.second, c3.second)
                val imgWPt = maxX - minX
                val imgHPt = maxY - minY

                if (imgWPt < 14f || imgHPt < 14f) return
                if (imgWPt * imgHPt > displayW * displayH * 0.82f) return
                if (pdImage.width < 12 || pdImage.height < 12) return

                var bmp: Bitmap? = null
                var scaled: Bitmap? = null
                try {
                    bmp = pdImage.image ?: return
                    val maxPx = max(bmp.width, bmp.height)
                    val targetBmp = if (maxPx > 1200) {
                        val ratio = 1200f / maxPx.toFloat()
                        scaled = Bitmap.createScaledBitmap(
                            bmp,
                            (bmp.width * ratio).roundToInt().coerceAtLeast(16),
                            (bmp.height * ratio).roundToInt().coerceAtLeast(16),
                            true
                        )
                        scaled
                    } else {
                        bmp
                    }

                    val baos = ByteArrayOutputStream()
                    targetBmp.compress(Bitmap.CompressFormat.JPEG, 90, baos)
                    val bytes = baos.toByteArray()
                    if (bytes.size > 64) {
                        inlineImages.add(
                            ExtractedPdfInlineImage(
                                jpegBytes = bytes,
                                x = minX.coerceIn(0f, displayW),
                                y = maxY.coerceIn(0f, displayH),
                                widthPt = imgWPt.coerceAtMost(displayW - 36f),
                                heightPt = imgHPt.coerceAtMost(displayH - 72f)
                            )
                        )
                    }
                } finally {
                    if (scaled != null && scaled !== bmp && !scaled.isRecycled) scaled.recycle()
                    if (bmp != null && !bmp.isRecycled) bmp.recycle()
                }
            } catch (_: Throwable) { }
        }

        override fun shadingFill(shadingName: COSName?) {}

        private fun commitStrokedSegments() {
            for (seg in pendingSegments) {
                if ((seg.isHorizontal || seg.isVertical) && segments.size < 4000) {
                    segments.add(seg)
                }
            }
        }

        private fun commitFilledBoxOrThinRule() {
            if (pendingSegments.size == 1) {
                val single = pendingSegments.first()
                if ((single.isHorizontal || single.isVertical) && segments.size < 4000) {
                    segments.add(single)
                }
            }
            if (pendingRectBoxes.isNotEmpty()) {
                val hex = extractNonStrokingHex()
                for (box in pendingRectBoxes) {
                    val w = box[2] - box[0]
                    val h = box[3] - box[1]
                    if (w <= 2.4f && h >= 6f && segments.size < 4000) {
                        val midX = (box[0] + box[2]) * 0.5f
                        segments.add(ExtractedPdfSegment(midX, box[1], midX, box[3], w))
                    } else if (h <= 2.4f && w >= 8f && segments.size < 4000) {
                        val midY = (box[1] + box[3]) * 0.5f
                        segments.add(ExtractedPdfSegment(box[0], midY, box[2], midY, h))
                    } else if (w >= 12f && h >= 8f && hex != null && hex != "FFFFFF" && hex != "000000" && filledRects.size < 1000) {
                        filledRects.add(ExtractedPdfFilledRect(box[0], box[1], box[2], box[3], hex))
                    }
                }
            }
        }

        private fun extractNonStrokingHex(): String? {
            return try {
                val rgbInt = graphicsState?.nonStrokingColor?.toRGB() ?: return null
                String.format(Locale.US, "%06X", rgbInt and 0xFFFFFF)
            } catch (_: Throwable) {
                null
            }
        }

        private fun clearPending() {
            pendingSegments.clear()
            currentSubpathPts.clear()
            pendingRectBoxes.clear()
        }
    }

    private fun cleanPdfFontFamily(rawFontName: String?): String? {
        if (rawFontName.isNullOrBlank()) return null
        val stripped = rawFontName.substringAfter('+').substringBefore('-')
        return when {
            stripped.contains("Times", ignoreCase = true) || stripped.contains("Tinos", ignoreCase = true) -> "Times New Roman"
            stripped.contains("Cambria", ignoreCase = true) || stripped.contains("Caladea", ignoreCase = true) -> "Cambria"
            stripped.contains("Arial", ignoreCase = true) || stripped.contains("Arimo", ignoreCase = true) ||
                stripped.contains("Helvetica", ignoreCase = true) -> "Arial"
            stripped.contains("Courier", ignoreCase = true) || stripped.contains("Cousine", ignoreCase = true) -> "Courier New"
            else -> "Calibri"
        }
    }

    // ==================== PURE-KOTLIN STREAM PARSER (JVM & FALLBACK) ====================

    internal fun extractPagesFromBytes(rawBytes: ByteArray): List<ExtractedPdfPage> {
        if (rawBytes.isEmpty()) return emptyList()
        val latin1 = String(rawBytes, Charsets.ISO_8859_1)
        if (!latin1.contains("%PDF")) return emptyList()

        val objects = parseIndirectObjects(rawBytes, latin1)
        if (objects.isEmpty()) return emptyList()

        val pageObjIds = resolveOrderedPageObjectIds(objects)
        if (pageObjIds.isEmpty()) return emptyList()

        val results = mutableListOf<ExtractedPdfPage>()
        for ((pageIdx, objId) in pageObjIds.withIndex()) {
            val pageObj = objects[objId] ?: continue
            val mediaBox = parseMediaBox(pageObj.dict) ?: floatArrayOf(0f, 0f, 595f, 842f)
            val widthPt = (mediaBox[2] - mediaBox[0]).coerceAtLeast(100f)
            val heightPt = (mediaBox[3] - mediaBox[1]).coerceAtLeast(100f)

            val fonts = resolvePageFonts(pageObj.dict, objects, rawBytes)
            val contentRefs = parseContentsRefs(pageObj.dict)
            val combinedStream = StringBuilder()
            for (refId in contentRefs) {
                val contentObj = objects[refId] ?: continue
                val decompressed = decodeObjectStream(contentObj, rawBytes) ?: continue
                combinedStream.append(String(decompressed, Charsets.ISO_8859_1)).append('\n')
            }

            val parsed = if (combinedStream.isNotEmpty()) {
                parseContentStream(combinedStream.toString(), fonts)
            } else ParsedStreamContent(emptyList(), emptyList(), emptyList())

            val (lines, filteredRules) = groupSpansAndFilterUnderlines(parsed.spans, parsed.vectorLines, parsed.filledRects)
            results.add(
                ExtractedPdfPage(
                    pageIndex = pageIdx,
                    widthPt = widthPt,
                    heightPt = heightPt,
                    lines = lines,
                    vectorLines = filteredRules,
                    filledRects = parsed.filledRects
                )
            )
        }
        return results
    }

    private data class PdfObj(
        val id: Int,
        val dict: String,
        val streamStart: Int,
        val streamEnd: Int
    )

    private data class PdfFontInfo(
        val resourceName: String,
        val familyName: String?,
        val isBold: Boolean,
        val isItalic: Boolean,
        val toUnicode: Map<Int, String>
    )

    private data class TextSpan(
        val text: String,
        val x: Float,
        val endX: Float,
        val y: Float,
        val fontSize: Float,
        val isBold: Boolean,
        val isItalic: Boolean,
        val colorHex: String? = null,
        val fontName: String? = null,
        val isUnderline: Boolean = false,
        val isStrike: Boolean = false,
        val shdFillHex: String? = null
    )

    private data class ParsedStreamContent(
        val spans: List<TextSpan>,
        val vectorLines: List<ExtractedPdfSegment>,
        val filledRects: List<ExtractedPdfFilledRect>
    )

    private fun parseIndirectObjects(rawBytes: ByteArray, latin1: String): Map<Int, PdfObj> {
        val map = mutableMapOf<Int, PdfObj>()
        val objHeaderRegex = Regex("(\\d+)\\s+\\d+\\s+obj\\b")
        val matches = objHeaderRegex.findAll(latin1).toList()

        for (i in matches.indices) {
            val m = matches[i]
            val id = m.groupValues[1].toIntOrNull() ?: continue
            val bodyStart = m.range.last + 1
            val nextStart = if (i + 1 < matches.size) matches[i + 1].range.first else latin1.length
            val endObjIdx = latin1.indexOf("endobj", bodyStart).let {
                if (it in bodyStart until nextStart) it else nextStart
            }
            val body = latin1.substring(bodyStart, endObjIdx)
            val streamMarkerIdx = body.indexOf("stream")
            if (streamMarkerIdx >= 0) {
                val dict = body.substring(0, streamMarkerIdx)
                var sStart = bodyStart + streamMarkerIdx + 6
                if (sStart < rawBytes.size && rawBytes[sStart] == '\r'.code.toByte()) sStart++
                if (sStart < rawBytes.size && rawBytes[sStart] == '\n'.code.toByte()) sStart++
                val endStreamRel = body.lastIndexOf("endstream")
                var sEnd = if (endStreamRel > streamMarkerIdx) bodyStart + endStreamRel else endObjIdx
                while (sEnd > sStart && (rawBytes[sEnd - 1] == '\n'.code.toByte() || rawBytes[sEnd - 1] == '\r'.code.toByte())) {
                    sEnd--
                }
                map[id] = PdfObj(id, dict, sStart, sEnd)
            } else {
                map[id] = PdfObj(id, body, -1, -1)
            }
        }
        return map
    }

    private fun resolveOrderedPageObjectIds(objects: Map<Int, PdfObj>): List<Int> {
        val pageIds = mutableListOf<Int>()
        val pagesRoot = objects.values.firstOrNull { obj ->
            obj.dict.contains(Regex("/Type\\s*/Pages\\b")) && !obj.dict.contains("/Parent")
        }
        if (pagesRoot != null) {
            val visited = mutableSetOf<Int>()
            fun traverse(nodeId: Int) {
                if (!visited.add(nodeId)) return
                val obj = objects[nodeId] ?: return
                if (obj.dict.contains(Regex("/Type\\s*/Page\\b")) && !obj.dict.contains(Regex("/Type\\s*/Pages\\b"))) {
                    pageIds.add(nodeId)
                    return
                }
                val kidsMatch = Regex("/Kids\\s*\\[(.*?)]", RegexOption.DOT_MATCHES_ALL).find(obj.dict)
                if (kidsMatch != null) {
                    val refs = Regex("(\\d+)\\s+\\d+\\s+R").findAll(kidsMatch.groupValues[1])
                    for (r in refs) {
                        r.groupValues[1].toIntOrNull()?.let { traverse(it) }
                    }
                }
            }
            traverse(pagesRoot.id)
        }

        if (pageIds.isEmpty()) {
            objects.values
                .filter { it.dict.contains(Regex("/Type\\s*/Page\\b")) && !it.dict.contains(Regex("/Type\\s*/Pages\\b")) }
                .sortedBy { it.id }
                .forEach { pageIds.add(it.id) }
        }
        return pageIds
    }

    private fun parseMediaBox(dict: String): FloatArray? {
        val m = Regex("/MediaBox\\s*\\[\\s*([-\\d.]+)\\s+([-\\d.]+)\\s+([-\\d.]+)\\s+([-\\d.]+)\\s*]").find(dict)
            ?: return null
        val x1 = m.groupValues[1].toFloatOrNull() ?: return null
        val y1 = m.groupValues[2].toFloatOrNull() ?: return null
        val x2 = m.groupValues[3].toFloatOrNull() ?: return null
        val y2 = m.groupValues[4].toFloatOrNull() ?: return null
        return floatArrayOf(x1, y1, x2, y2)
    }

    private fun parseContentsRefs(dict: String): List<Int> {
        val arrayMatch = Regex("/Contents\\s*\\[(.*?)]", RegexOption.DOT_MATCHES_ALL).find(dict)
        if (arrayMatch != null) {
            return Regex("(\\d+)\\s+\\d+\\s+R").findAll(arrayMatch.groupValues[1])
                .mapNotNull { it.groupValues[1].toIntOrNull() }
                .toList()
        }
        val singleMatch = Regex("/Contents\\s+(\\d+)\\s+\\d+\\s+R").find(dict)
        if (singleMatch != null) {
            return listOfNotNull(singleMatch.groupValues[1].toIntOrNull())
        }
        return emptyList()
    }

    private fun resolvePageFonts(
        pageDict: String,
        objects: Map<Int, PdfObj>,
        rawBytes: ByteArray
    ): Map<String, PdfFontInfo> {
        val fonts = mutableMapOf<String, PdfFontInfo>()
        var resDictText = pageDict
        val resRef = Regex("/Resources\\s+(\\d+)\\s+\\d+\\s+R").find(pageDict)?.groupValues?.get(1)?.toIntOrNull()
        if (resRef != null) {
            resDictText = objects[resRef]?.dict ?: pageDict
        }

        val fontRef = Regex("/Font\\s+(\\d+)\\s+\\d+\\s+R").find(resDictText)?.groupValues?.get(1)?.toIntOrNull()
        val fontDictBody = if (fontRef != null) {
            objects[fontRef]?.dict ?: ""
        } else {
            Regex("/Font\\s*<<(.*?)>>", RegexOption.DOT_MATCHES_ALL).find(resDictText)?.groupValues?.get(1) ?: ""
        }

        val fontEntries = Regex("/([A-Za-z0-9_+.-]+)\\s+(\\d+)\\s+\\d+\\s+R").findAll(fontDictBody)
        for (entry in fontEntries) {
            val alias = entry.groupValues[1]
            val fObjId = entry.groupValues[2].toIntOrNull() ?: continue
            val fObj = objects[fObjId] ?: continue
            val baseFont = Regex("/BaseFont\\s*/([A-Za-z0-9_+.-]+)").find(fObj.dict)?.groupValues?.get(1) ?: ""
            val isBold = baseFont.contains("Bold", ignoreCase = true) || baseFont.contains("Black", ignoreCase = true)
            val isItalic = baseFont.contains("Italic", ignoreCase = true) || baseFont.contains("Oblique", ignoreCase = true)

            val toUnicodeId = Regex("/ToUnicode\\s+(\\d+)\\s+\\d+\\s+R").find(fObj.dict)?.groupValues?.get(1)?.toIntOrNull()
            val cmap = if (toUnicodeId != null) {
                val cmapObj = objects[toUnicodeId]
                val cmapBytes = cmapObj?.let { decodeObjectStream(it, rawBytes) }
                if (cmapBytes != null) parseToUnicodeCMap(String(cmapBytes, Charsets.ISO_8859_1)) else emptyMap()
            } else emptyMap()

            fonts[alias] = PdfFontInfo(alias, cleanPdfFontFamily(baseFont), isBold, isItalic, cmap)
        }
        return fonts
    }

    private fun decodeObjectStream(obj: PdfObj, rawBytes: ByteArray): ByteArray? {
        if (obj.streamStart < 0 || obj.streamEnd <= obj.streamStart || obj.streamEnd > rawBytes.size) return null
        val slice = rawBytes.copyOfRange(obj.streamStart, obj.streamEnd)
        if (!obj.dict.contains("/FlateDecode")) {
            return slice
        }
        return inflateBytes(slice, nowrap = false) ?: inflateBytes(slice, nowrap = true)
    }

    private fun inflateBytes(data: ByteArray, nowrap: Boolean): ByteArray? {
        val inflater = Inflater(nowrap)
        return try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream(data.size * 2)
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    if (out.size() + count > MAX_INFLATE_BYTES) return null
                    out.write(buf, 0, count)
                }
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun parseToUnicodeCMap(cmapText: String): Map<Int, String> {
        val map = mutableMapOf<Int, String>()

        val bfCharSection = Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL).findAll(cmapText)
        for (sec in bfCharSection) {
            val pairs = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").findAll(sec.groupValues[1])
            for (p in pairs) {
                val src = p.groupValues[1].toIntOrNull(16) ?: continue
                val dst = decodeUtf16BeHex(p.groupValues[2])
                if (dst.isNotEmpty()) map[src] = dst
            }
        }

        val bfRangeSection = Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL).findAll(cmapText)
        for (sec in bfRangeSection) {
            val lines = sec.groupValues[1].lines()
            for (line in lines) {
                val rangeSimple = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").find(line)
                if (rangeSimple != null) {
                    val start = rangeSimple.groupValues[1].toIntOrNull(16) ?: continue
                    val end = rangeSimple.groupValues[2].toIntOrNull(16) ?: continue
                    var dst = rangeSimple.groupValues[3].toIntOrNull(16) ?: continue
                    if (end - start <= 512) {
                        for (code in start..end) {
                            if (Character.isValidCodePoint(dst)) {
                                map[code] = String(Character.toChars(dst))
                            }
                            dst++
                        }
                    }
                }
            }
        }
        return map
    }

    private fun decodeUtf16BeHex(hex: String): String {
        if (hex.length <= 4) {
            val cp = hex.toIntOrNull(16) ?: return ""
            return if (cp > 0) cp.toChar().toString() else ""
        }
        val sb = StringBuilder()
        var i = 0
        while (i + 3 < hex.length) {
            val unit = hex.substring(i, i + 4).toIntOrNull(16) ?: 0
            if (unit > 0) sb.append(unit.toChar())
            i += 4
        }
        return sb.toString()
    }

    private fun parseContentStream(
        stream: String,
        fonts: Map<String, PdfFontInfo>
    ): ParsedStreamContent {
        val spans = mutableListOf<TextSpan>()
        val vectorLines = mutableListOf<ExtractedPdfSegment>()
        val filledRects = mutableListOf<ExtractedPdfFilledRect>()

        var inTextObject = false
        var lineX = 0f
        var lineY = 0f
        var curX = 0f
        var curY = 0f
        var leading = 14f
        var curFontSize = 11f
        var tmScaleY = 1f
        var curFont: PdfFontInfo? = null

        var ctmSx = 1f
        var ctmSy = 1f
        var ctmTx = 0f
        var ctmTy = 0f
        var lineWidth = 0.5f
        var fillColorHex = "000000"
        val gStack = ArrayDeque<FloatArray>()
        val fillStack = ArrayDeque<String>()

        fun mapX(x: Float) = x * ctmSx + ctmTx
        fun mapY(y: Float) = y * ctmSy + ctmTy

        var pathX = 0f
        var pathY = 0f
        var subStartX = 0f
        var subStartY = 0f
        val pendingPathSegs = mutableListOf<ExtractedPdfSegment>()
        val pendingRectBoxes = mutableListOf<FloatArray>()
        val currentSubPts = mutableListOf<Pair<Float, Float>>()

        val tokens = tokenizePdfStream(stream)
        val operands = mutableListOf<String>()

        fun commitStroke() {
            for (seg in pendingPathSegs) {
                if ((seg.isHorizontal || seg.isVertical) && vectorLines.size < 4000) {
                    vectorLines.add(seg)
                }
            }
        }

        fun commitFill() {
            for (box in pendingRectBoxes) {
                val w = abs(box[2] - box[0])
                val h = abs(box[3] - box[1])
                if (w <= 2.4f && h >= 6f && vectorLines.size < 4000) {
                    val midX = (box[0] + box[2]) * 0.5f
                    vectorLines.add(ExtractedPdfSegment(midX, min(box[1], box[3]), midX, max(box[1], box[3]), w))
                } else if (h <= 2.4f && w >= 8f && vectorLines.size < 4000) {
                    val midY = (box[1] + box[3]) * 0.5f
                    vectorLines.add(ExtractedPdfSegment(min(box[0], box[2]), midY, max(box[0], box[2]), midY, h))
                } else if (w >= 12f && h >= 8f && fillColorHex != "FFFFFF" && fillColorHex != "000000" && filledRects.size < 1000) {
                    filledRects.add(
                        ExtractedPdfFilledRect(
                            left = min(box[0], box[2]),
                            bottom = min(box[1], box[3]),
                            right = max(box[0], box[2]),
                            top = max(box[1], box[3]),
                            fillHex = fillColorHex
                        )
                    )
                }
            }
        }

        fun clearPath() {
            pendingPathSegs.clear()
            pendingRectBoxes.clear()
            currentSubPts.clear()
        }

        for (tok in tokens) {
            when (tok) {
                "q" -> {
                    gStack.addLast(floatArrayOf(ctmSx, ctmSy, ctmTx, ctmTy, lineWidth))
                    fillStack.addLast(fillColorHex)
                    operands.clear()
                }
                "Q" -> {
                    val prev = gStack.removeLastOrNull()
                    if (prev != null) {
                        ctmSx = prev[0]; ctmSy = prev[1]; ctmTx = prev[2]; ctmTy = prev[3]; lineWidth = prev[4]
                    }
                    fillColorHex = fillStack.removeLastOrNull() ?: "000000"
                    operands.clear()
                }
                "cm" -> {
                    if (operands.size >= 6) {
                        val a = operands[operands.size - 6].toFloatOrNull() ?: 1f
                        val d = operands[operands.size - 3].toFloatOrNull() ?: 1f
                        val e = operands[operands.size - 2].toFloatOrNull() ?: 0f
                        val f = operands[operands.size - 1].toFloatOrNull() ?: 0f
                        ctmTx += e * ctmSx
                        ctmTy += f * ctmSy
                        ctmSx *= a
                        ctmSy *= d
                    }
                    operands.clear()
                }
                "w" -> {
                    operands.lastOrNull()?.toFloatOrNull()?.let { lineWidth = it.coerceAtLeast(0.25f) }
                    operands.clear()
                }
                "rg" -> {
                    if (operands.size >= 3) {
                        val r = ((operands[operands.size - 3].toFloatOrNull() ?: 0f).coerceIn(0f, 1f) * 255).toInt()
                        val g = ((operands[operands.size - 2].toFloatOrNull() ?: 0f).coerceIn(0f, 1f) * 255).toInt()
                        val b = ((operands[operands.size - 1].toFloatOrNull() ?: 0f).coerceIn(0f, 1f) * 255).toInt()
                        fillColorHex = String.format(Locale.US, "%02X%02X%02X", r, g, b)
                    }
                    operands.clear()
                }
                "g" -> {
                    val gray = ((operands.lastOrNull()?.toFloatOrNull() ?: 0f).coerceIn(0f, 1f) * 255).toInt()
                    fillColorHex = String.format(Locale.US, "%02X%02X%02X", gray, gray, gray)
                    operands.clear()
                }
                "m" -> {
                    if (operands.size >= 2) {
                        val x = mapX(operands[operands.size - 2].toFloatOrNull() ?: 0f)
                        val y = mapY(operands[operands.size - 1].toFloatOrNull() ?: 0f)
                        pathX = x; pathY = y
                        subStartX = x; subStartY = y
                        currentSubPts.clear()
                        currentSubPts.add(x to y)
                    }
                    operands.clear()
                }
                "l" -> {
                    if (operands.size >= 2) {
                        val x = mapX(operands[operands.size - 2].toFloatOrNull() ?: 0f)
                        val y = mapY(operands[operands.size - 1].toFloatOrNull() ?: 0f)
                        pendingPathSegs.add(ExtractedPdfSegment(pathX, pathY, x, y, lineWidth))
                        pathX = x; pathY = y
                        currentSubPts.add(x to y)
                    }
                    operands.clear()
                }
                "h" -> {
                    pendingPathSegs.add(ExtractedPdfSegment(pathX, pathY, subStartX, subStartY, lineWidth))
                    if (currentSubPts.size in 4..5) {
                        pendingRectBoxes.add(
                            floatArrayOf(
                                currentSubPts.minOf { it.first },
                                currentSubPts.minOf { it.second },
                                currentSubPts.maxOf { it.first },
                                currentSubPts.maxOf { it.second }
                            )
                        )
                    }
                    currentSubPts.clear()
                    pathX = subStartX; pathY = subStartY
                    operands.clear()
                }
                "re" -> {
                    if (operands.size >= 4) {
                        val rx = mapX(operands[operands.size - 4].toFloatOrNull() ?: 0f)
                        val ry = mapY(operands[operands.size - 3].toFloatOrNull() ?: 0f)
                        val rw = (operands[operands.size - 2].toFloatOrNull() ?: 0f) * ctmSx
                        val rh = (operands[operands.size - 1].toFloatOrNull() ?: 0f) * ctmSy
                        val x2 = rx + rw
                        val y2 = ry + rh
                        pendingRectBoxes.add(floatArrayOf(rx, ry, x2, y2))
                        pendingPathSegs.add(ExtractedPdfSegment(rx, ry, x2, ry, lineWidth))
                        pendingPathSegs.add(ExtractedPdfSegment(x2, ry, x2, y2, lineWidth))
                        pendingPathSegs.add(ExtractedPdfSegment(x2, y2, rx, y2, lineWidth))
                        pendingPathSegs.add(ExtractedPdfSegment(rx, y2, rx, ry, lineWidth))
                    }
                    operands.clear()
                }
                "S", "s" -> {
                    if (tok == "s") pendingPathSegs.add(ExtractedPdfSegment(pathX, pathY, subStartX, subStartY, lineWidth))
                    commitStroke()
                    clearPath()
                    operands.clear()
                }
                "f", "F", "f*" -> {
                    commitFill()
                    clearPath()
                    operands.clear()
                }
                "B", "B*", "b", "b*" -> {
                    commitStroke()
                    commitFill()
                    clearPath()
                    operands.clear()
                }
                "n" -> {
                    clearPath()
                    operands.clear()
                }
                "BT" -> {
                    inTextObject = true
                    lineX = 0f; lineY = 0f
                    curX = 0f; curY = 0f
                    tmScaleY = 1f
                    operands.clear()
                }
                "ET" -> {
                    inTextObject = false
                    operands.clear()
                }
                "Tf" -> {
                    if (operands.size >= 2) {
                        val fAlias = operands[operands.size - 2].removePrefix("/")
                        val sz = operands[operands.size - 1].toFloatOrNull()
                        if (sz != null && sz > 0f) curFontSize = sz.coerceIn(4f, 96f)
                        curFont = fonts[fAlias]
                    }
                    operands.clear()
                }
                "TL" -> {
                    operands.lastOrNull()?.toFloatOrNull()?.let { leading = it }
                    operands.clear()
                }
                "Td", "TD" -> {
                    if (inTextObject && operands.size >= 2) {
                        val tx = operands[operands.size - 2].toFloatOrNull() ?: 0f
                        val ty = operands[operands.size - 1].toFloatOrNull() ?: 0f
                        lineX += tx
                        lineY += ty
                        curX = lineX
                        curY = lineY
                        if (tok == "TD") leading = -ty
                    }
                    operands.clear()
                }
                "Tm" -> {
                    if (inTextObject && operands.size >= 6) {
                        val e = operands[operands.size - 2].toFloatOrNull()
                        val f = operands[operands.size - 1].toFloatOrNull()
                        val scaleY = operands[operands.size - 3].toFloatOrNull()
                        if (e != null) { lineX = e; curX = e }
                        if (f != null) { lineY = f; curY = f }
                        if (scaleY != null && abs(scaleY) > 0.01f) {
                            tmScaleY = abs(scaleY)
                        }
                    }
                    operands.clear()
                }
                "T*" -> {
                    if (inTextObject) {
                        lineY -= leading
                        curX = lineX
                        curY = lineY
                    }
                    operands.clear()
                }
                "Tj", "'", "\"" -> {
                    if (inTextObject && operands.isNotEmpty()) {
                        if (tok == "'" || tok == "\"") {
                            lineY -= leading
                            curX = lineX
                            curY = lineY
                        }
                        val decoded = decodePdfStringToken(operands.last(), curFont)
                        if (decoded.isNotEmpty()) {
                            val effSize = (curFontSize * tmScaleY * abs(ctmSy)).coerceIn(4f, 96f)
                            val isBoldFont = curFont?.isBold ?: false
                            val sx = mapX(curX)
                            val sy = mapY(curY)
                            val wEst = estimateTextWidthPt(decoded, effSize, isBoldFont)
                            val textCol = fillColorHex.takeIf { it != "000000" && it != "FFFFFF" }
                            spans.add(
                                TextSpan(
                                    text = decoded,
                                    x = sx,
                                    endX = sx + wEst,
                                    y = sy,
                                    fontSize = effSize,
                                    isBold = isBoldFont,
                                    isItalic = curFont?.isItalic ?: false,
                                    colorHex = textCol,
                                    fontName = curFont?.familyName
                                )
                            )
                            curX += estimateTextWidthPt(decoded, curFontSize * tmScaleY, isBoldFont)
                        }
                    }
                    operands.clear()
                }
                "TJ" -> {
                    if (inTextObject && operands.isNotEmpty()) {
                        val arrayToken = operands.last()
                        val decoded = decodeTjArray(arrayToken, curFont)
                        if (decoded.isNotEmpty()) {
                            val effSize = (curFontSize * tmScaleY * abs(ctmSy)).coerceIn(4f, 96f)
                            val isBoldFont = curFont?.isBold ?: false
                            val sx = mapX(curX)
                            val sy = mapY(curY)
                            val wEst = estimateTextWidthPt(decoded, effSize, isBoldFont)
                            val textCol = fillColorHex.takeIf { it != "000000" && it != "FFFFFF" }
                            spans.add(
                                TextSpan(
                                    text = decoded,
                                    x = sx,
                                    endX = sx + wEst,
                                    y = sy,
                                    fontSize = effSize,
                                    isBold = isBoldFont,
                                    isItalic = curFont?.isItalic ?: false,
                                    colorHex = textCol,
                                    fontName = curFont?.familyName
                                )
                            )
                            curX += estimateTextWidthPt(decoded, curFontSize * tmScaleY, isBoldFont)
                        }
                    }
                    operands.clear()
                }
                else -> {
                    operands.add(tok)
                    if (operands.size > 32) operands.removeAt(0)
                }
            }
        }
        return ParsedStreamContent(spans, vectorLines, filledRects)
    }

    private fun tokenizePdfStream(stream: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        val n = stream.length
        while (i < n) {
            val ch = stream[i]
            when {
                ch.isWhitespace() -> i++
                ch == '%' -> {
                    while (i < n && stream[i] != '\n' && stream[i] != '\r') i++
                }
                ch == '(' -> {
                    val start = i
                    var depth = 1
                    i++
                    while (i < n && depth > 0) {
                        val c = stream[i]
                        if (c == '\\') {
                            i = minOf(i + 2, n)
                        } else {
                            if (c == '(') depth++
                            else if (c == ')') depth--
                            i++
                        }
                    }
                    out.add(stream.substring(start, minOf(i, n)))
                }
                ch == '<' -> {
                    if (i + 1 < n && stream[i + 1] == '<') {
                        out.add("<<")
                        i += 2
                    } else {
                        val start = i
                        i++
                        while (i < n && stream[i] != '>') i++
                        if (i < n) i++
                        out.add(stream.substring(start, i))
                    }
                }
                ch == '>' && i + 1 < n && stream[i + 1] == '>' -> {
                    out.add(">>")
                    i += 2
                }
                ch == '[' -> {
                    val start = i
                    var depth = 1
                    i++
                    while (i < n && depth > 0) {
                        val c = stream[i]
                        if (c == '(') {
                            i++
                            var pDepth = 1
                            while (i < n && pDepth > 0) {
                                if (stream[i] == '\\') i = minOf(i + 2, n)
                                else {
                                    if (stream[i] == '(') pDepth++
                                    else if (stream[i] == ')') pDepth--
                                    i++
                                }
                            }
                        } else {
                            if (c == '[') depth++
                            else if (c == ']') depth--
                            i++
                        }
                    }
                    out.add(stream.substring(start, minOf(i, n)))
                }
                else -> {
                    val start = i
                    i++
                    while (i < n && !stream[i].isWhitespace() &&
                        stream[i] != '(' && stream[i] != ')' && stream[i] != '/' && stream[i] != '%' &&
                        stream[i] != '<' && stream[i] != '>' && stream[i] != '[' && stream[i] != ']'
                    ) {
                        i++
                    }
                    out.add(stream.substring(start, i))
                }
            }
        }
        return out
    }

    private fun decodeTjArray(arrayToken: String, font: PdfFontInfo?): String {
        val sb = StringBuilder()
        val innerTokens = tokenizePdfStream(arrayToken.removePrefix("[").removeSuffix("]"))
        for (t in innerTokens) {
            if (t.startsWith("(") || t.startsWith("<")) {
                sb.append(decodePdfStringToken(t, font))
            } else {
                val kern = t.toFloatOrNull()
                if (kern != null && kern < -180f) {
                    sb.append(' ')
                }
            }
        }
        return sb.toString()
    }

    private fun decodePdfStringToken(token: String, font: PdfFontInfo?): String {
        val cmap = font?.toUnicode.orEmpty()
        if (token.startsWith("<") && token.endsWith(">")) {
            val hex = token.substring(1, token.length - 1).replace(Regex("\\s+"), "")
            val sb = StringBuilder()
            val step = if (cmap.keys.any { it > 0xFF }) 4 else 2
            var i = 0
            while (i + step <= hex.length) {
                val code = hex.substring(i, i + step).toIntOrNull(16)
                if (code != null) {
                    val mapped = cmap[code]
                    if (mapped != null) sb.append(mapped)
                    else if (code in 32..126 || code in 160..255) sb.append(code.toChar())
                }
                i += step
            }
            return sb.toString()
        }

        if (!token.startsWith("(") || !token.endsWith(")")) return ""
        val inner = token.substring(1, token.length - 1)
        val raw = StringBuilder()
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length) {
                val next = inner[i + 1]
                when (next) {
                    'n' -> { raw.append('\n'); i += 2 }
                    'r' -> { raw.append('\r'); i += 2 }
                    't' -> { raw.append('\t'); i += 2 }
                    'b' -> { raw.append('\b'); i += 2 }
                    'f' -> { i += 2 }
                    '(', ')', '\\' -> { raw.append(next); i += 2 }
                    in '0'..'7' -> {
                        val octEnd = (i + 4).coerceAtMost(inner.length)
                        var j = i + 1
                        while (j < octEnd && inner[j] in '0'..'7') j++
                        val code = inner.substring(i + 1, j).toIntOrNull(8) ?: 32
                        raw.append(code.toChar())
                        i = j
                    }
                    else -> { raw.append(next); i += 2 }
                }
            } else {
                raw.append(c)
                i++
            }
        }

        if (cmap.isEmpty()) return raw.toString()
        val mappedSb = StringBuilder()
        for (ch in raw.toString()) {
            mappedSb.append(cmap[ch.code] ?: ch)
        }
        return mappedSb.toString()
    }

    private fun estimateTextWidthPt(text: String, fontSizePt: Float, isBold: Boolean): Float {
        var emSum = 0f
        for (ch in text) {
            emSum += when (ch) {
                ' ', '\t' -> 0.28f
                'i', 'l', 'I', '!', '.', ',', ':', ';', '\'', '|' -> 0.28f
                'f', 'j', 'r', 't', '(', ')', '[', ']' -> 0.36f
                'm', 'w', 'M', 'W', '@', '%' -> 0.82f
                in 'A'..'Z' -> 0.67f
                in '0'..'9' -> 0.54f
                else -> 0.51f
            }
        }
        val boldScale = if (isBold) 1.05f else 1.0f
        return emSum * fontSizePt * boldScale
    }

    /**
     * Detects thin horizontal underline strokes right below text spans, excludes those underline
     * segments from table ruling candidates, and groups spans into distinct lines & table cells
     * while preserving individual styled run spans (`ExtractedPdfRunSpan`).
     */
    private fun groupSpansAndFilterUnderlines(
        spans: List<TextSpan>,
        vectorLines: List<ExtractedPdfSegment>,
        filledRects: List<ExtractedPdfFilledRect> = emptyList()
    ): Pair<List<ExtractedPdfLine>, List<ExtractedPdfSegment>> {
        if (spans.isEmpty()) return emptyList<ExtractedPdfLine>() to vectorLines

        val decorationIndices = HashSet<Int>()
        val enrichedSpans = spans.map { s ->
            val spanW = (s.endX - s.x).coerceAtLeast(4f)
            val dropTol = (s.fontSize * 0.32f).coerceIn(3.5f, 6.5f)
            val strikeMinY = s.y + s.fontSize * 0.19f
            val strikeMaxY = s.y + s.fontSize * 0.48f
            var underlined = s.isUnderline
            var struck = s.isStrike
            for ((idx, seg) in vectorLines.withIndex()) {
                if (!seg.isHorizontal || seg.strokeWidth > 2.4f) continue
                val segW = seg.maxX - seg.minX
                val overlap = min(seg.maxX, s.endX) - max(seg.minX, s.x)
                // Underline sits slightly below baseline and closely matches the text span horizontal extent
                if (seg.minY in (s.y - dropTol)..(s.y + 1.0f) &&
                    segW <= spanW * 1.38f &&
                    abs(seg.minX - s.x) <= max(s.fontSize * 0.9f, 8f) &&
                    overlap >= spanW * 0.72f
                ) {
                    underlined = true
                    decorationIndices.add(idx)
                } else if (seg.minY in strikeMinY..strikeMaxY &&
                    segW <= spanW * 1.35f &&
                    overlap >= spanW * 0.58f
                ) {
                    struck = true
                    decorationIndices.add(idx)
                }
            }
            // Detect tight inline highlight / monospace-pill background shading directly behind the span
            var fillBg = s.shdFillHex
            if (fillBg == null && filledRects.isNotEmpty()) {
                val midX = (s.x + s.endX) * 0.5f
                val midY = s.y + s.fontSize * 0.35f
                val tightHit = filledRects.firstOrNull { rect ->
                    val rectH = rect.top - rect.bottom
                    val rectW = rect.right - rect.left
                    rect.fillHex != "FFFFFF" &&
                        rectH in (s.fontSize * 0.55f)..(s.fontSize * 2.1f) &&
                        rectW in (spanW * 0.65f)..(spanW * 1.6f + 24f) &&
                        midX in (rect.left - 2f)..(rect.right + 2f) &&
                        midY in (rect.bottom - 2f)..(rect.top + 2f)
                }
                fillBg = tightHit?.fillHex
            }
            if (underlined != s.isUnderline || struck != s.isStrike || fillBg != s.shdFillHex) {
                s.copy(isUnderline = underlined, isStrike = struck, shdFillHex = fillBg)
            } else s
        }

        val cleanedVectorLines = if (decorationIndices.isEmpty()) {
            vectorLines
        } else {
            vectorLines.filterIndexed { idx, _ -> idx !in decorationIndices }
        }

        val verticalRules = cleanedVectorLines.filter { it.isVertical }
        val sorted = enrichedSpans.sortedWith(compareByDescending<TextSpan> { it.y }.thenBy { it.x })

        val grouped = mutableListOf<ExtractedPdfLine>()
        var currentRowSpans = mutableListOf<TextSpan>()
        var anchorY = sorted.first().y

        fun hasVerticalDividerBetween(xLeft: Float, xRight: Float, lineY: Float, fontH: Float): Boolean {
            if (xRight <= xLeft) return false
            for (vr in verticalRules) {
                val vx = (vr.x1 + vr.x2) * 0.5f
                if (vx in (xLeft - 1.5f)..(xRight + 1.5f) &&
                    lineY in (vr.minY - fontH)..(vr.maxY + fontH)
                ) {
                    return true
                }
            }
            return false
        }

        fun flushRow() {
            if (currentRowSpans.isEmpty()) return
            val ordered = currentRowSpans.sortedBy { it.x }

            var cellSpans = mutableListOf<TextSpan>()
            fun emitCell() {
                if (cellSpans.isEmpty()) return
                val runList = mutableListOf<ExtractedPdfRunSpan>()
                val cellText = buildString {
                    var prevEnd = cellSpans.first().x
                    for ((idx, s) in cellSpans.withIndex()) {
                        val needsSpace = idx > 0 && s.x - prevEnd > s.fontSize * 0.22f &&
                            !endsWith(" ") && !s.text.startsWith(" ")
                        val piece = if (needsSpace) " ${s.text}" else s.text
                        append(piece)

                        val lastRun = runList.lastOrNull()
                        if (lastRun != null &&
                            lastRun.isBold == s.isBold &&
                            lastRun.isItalic == s.isItalic &&
                            lastRun.isUnderline == s.isUnderline &&
                            lastRun.isStrike == s.isStrike &&
                            lastRun.colorHex == s.colorHex &&
                            lastRun.shdFillHex == s.shdFillHex &&
                            lastRun.fontName == s.fontName &&
                            abs(lastRun.fontSize - s.fontSize) <= 0.6f
                        ) {
                            runList[runList.lastIndex] = lastRun.copy(
                                text = lastRun.text + piece,
                                endX = max(lastRun.endX, s.endX)
                            )
                        } else {
                            runList.add(
                                ExtractedPdfRunSpan(
                                    text = piece,
                                    x = s.x,
                                    endX = s.endX,
                                    fontSize = s.fontSize,
                                    isBold = s.isBold,
                                    isItalic = s.isItalic,
                                    isUnderline = s.isUnderline,
                                    isStrike = s.isStrike,
                                    colorHex = s.colorHex,
                                    shdFillHex = s.shdFillHex,
                                    fontName = s.fontName
                                )
                            )
                        }
                        prevEnd = max(prevEnd, s.endX)
                    }
                }.trim()

                if (cellText.isNotBlank()) {
                    val first = cellSpans.first()
                    val last = cellSpans.last()
                    grouped.add(
                        ExtractedPdfLine(
                            text = cellText,
                            x = first.x,
                            y = first.y,
                            fontSize = cellSpans.maxOf { it.fontSize },
                            isBold = cellSpans.all { it.isBold },
                            isItalic = cellSpans.all { it.isItalic },
                            endX = max(last.endX, first.x + 1f),
                            fontName = first.fontName,
                            isUnderline = cellSpans.all { it.isUnderline },
                            isStrike = cellSpans.all { it.isStrike },
                            colorHex = first.colorHex.takeIf { c -> cellSpans.all { it.colorHex == c } },
                            shdFillHex = first.shdFillHex.takeIf { f -> cellSpans.all { it.shdFillHex == f } },
                            runs = runList
                        )
                    )
                }
                cellSpans = mutableListOf()
            }

            var prevEnd = ordered.first().endX
            for ((idx, s) in ordered.withIndex()) {
                if (idx > 0) {
                    val gap = s.x - prevEnd
                    val colBreakThreshold = max(s.fontSize * 1.65f, 14f)
                    val crossedBorder = hasVerticalDividerBetween(prevEnd, s.x, s.y, s.fontSize)
                    if (gap > colBreakThreshold || crossedBorder) {
                        emitCell()
                    }
                }
                cellSpans.add(s)
                prevEnd = max(prevEnd, s.endX)
            }
            emitCell()
            currentRowSpans = mutableListOf()
        }

        for (span in sorted) {
            val tol = (span.fontSize * 0.55f).coerceAtLeast(3f)
            if (abs(span.y - anchorY) > tol) {
                flushRow()
                anchorY = span.y
            }
            currentRowSpans.add(span)
        }
        flushRow()
        return grouped to cleanedVectorLines
    }
}
