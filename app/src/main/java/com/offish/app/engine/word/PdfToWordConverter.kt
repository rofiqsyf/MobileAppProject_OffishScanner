package com.offish.app.engine.word

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.offish.app.engine.ocr.OcrEngine
import com.offish.app.engine.ocr.OcrLineBox
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PdfToWordResult(
    val outputFile: File,
    val extractedParagraphCount: Int,
    val isOcrUsed: Boolean,
    val pageCount: Int = 1,
    val embeddedImagePageCount: Int = 0
)

internal data class DocxRunSpec(
    val text: String,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrike: Boolean = false,
    val fontSizePt: Float = 11f,
    val fontName: String = "Calibri",
    val colorHex: String? = null,
    val shdFillHex: String? = null,
    val vertAlign: String? = null // null | "superscript" | "subscript"
)

internal data class DocxTableCellSpec(
    val text: String,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val fontSizePt: Float = 10.5f,
    val fillHex: String? = null,
    val alignment: String = "left",
    val gridSpan: Int = 1,
    val vMerge: String? = null, // null | "restart" | "continue"
    val runs: List<DocxRunSpec> = emptyList()
)

internal sealed class DocxPageBlock {
    data class Heading(
        val text: String,
        val level: Int = 1,
        val alignment: String = "left",
        val fontName: String = "Calibri",
        val colorHex: String? = null,
        val isUnderline: Boolean = false
    ) : DocxPageBlock()

    data class Paragraph(
        val text: String,
        val alignment: String = "left",
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val fontSizePt: Float = 11f,
        val fontName: String = "Calibri",
        val hasBottomRule: Boolean = false,
        val leftBorderColorHex: String? = null,
        val shadingFillHex: String? = null,
        val runs: List<DocxRunSpec> = emptyList()
    ) : DocxPageBlock()

    data class Table(
        val rows: List<List<String>>,
        val styledCells: List<List<DocxTableCellSpec>> = rows.map { r -> r.map { DocxTableCellSpec(it) } },
        val colWidthsTwips: List<Int> = emptyList(),
        val hasVisibleBorders: Boolean = true,
        val apaHorizontalOnly: Boolean = false
    ) : DocxPageBlock()

    data class InlineImage(
        val jpegBytes: ByteArray,
        val widthPt: Float,
        val heightPt: Float,
        val alignment: String = "left"
    ) : DocxPageBlock()

    data class PageImage(
        val jpegBytes: ByteArray,
        val widthPt: Float,
        val heightPt: Float
    ) : DocxPageBlock()
}

internal data class DocxPageMargins(
    val topTwips: Int = 1080,
    val rightTwips: Int = 1080,
    val bottomTwips: Int = 1080,
    val leftTwips: Int = 1080,
    val headerTwips: Int = 540,
    val footerTwips: Int = 540
)

internal data class StructuredDocxPage(
    val pageIndex: Int,
    val widthPt: Float,
    val heightPt: Float,
    val blocks: List<DocxPageBlock>
)

internal data class ExtractedHeaderFooterBundle(
    val headerLines: List<ExtractedPdfLine> = emptyList(),
    val footerLines: List<ExtractedPdfLine> = emptyList(),
    val bodyLinesByPage: Map<Int, List<ExtractedPdfLine>> = emptyMap(),
    val margins: DocxPageMargins = DocxPageMargins(),
    val pageWidthPt: Float = 595f,
    val pageHeightPt: Float = 842f
)

object PdfToWordConverter {

    private const val DOCX_PAGE_MARGIN_DXA = 1080 // 54pt (0.75 in)

    /**
     * Converts a PDF file into a high-fidelity editable Microsoft Word document (.docx) 100% offline:
     * 1) Tabula-inspired Lattice Graph table reconstruction (detects exact horizontal & vertical
     *    vector rulings, merged cells `gridSpan` + `vMerge`, proportional column twips, and header shading),
     * 2) Nurminen Stream projection check (distinguishes borderless tables vs 2-column prose),
     * 3) Inline `PDImage` extraction (preserves logos, stamps, signatures, and diagrams in-place),
     * 4) Multi-run `<w:r>` rich typography (per-span bold, italic, underline, RGB color, and font size),
     * 5) Structured ML Kit OCR + lossless page image fallback for scanned pages.
     */
    fun convertPdfToDocx(
        pdfFile: File,
        outputDocxFile: File,
        ocrEngine: OcrEngine? = null,
        onProgress: ((progressPercent: Int) -> Unit)? = null,
        useExperimentalNativePdfToWord: Boolean = false
    ): PdfToWordResult {
        if (!pdfFile.exists() || pdfFile.length() <= 0L) {
            throw IllegalArgumentException("Berkas PDF tidak ditemukan atau kosong.")
        }

        val header = ByteArray(16)
        pdfFile.inputStream().use { it.read(header) }
        val headerStr = String(header, Charsets.ISO_8859_1)
        if (!headerStr.contains("%PDF")) {
            throw IllegalArgumentException("Berkas yang dipilih bukan dokumen PDF yang valid.")
        }

        onProgress?.invoke(5)

        val nativePages = try {
            PdfTextExtractor.extractPages(pdfFile)
        } catch (_: Throwable) {
            emptyList()
        }

        // Experimental native offline PDF -> DOCX engine: disabled by default after 4-doc audit
        // revealed hardcoded `landscape: false` and missing highlight/strike/header/footer fidelity.
        val hasEmbeddedText = nativePages.any { it.lines.isNotEmpty() }
        val isLandscapePdf = nativePages.any { it.widthPt > it.heightPt }
        if (useExperimentalNativePdfToWord && hasEmbeddedText && !isLandscapePdf &&
            PdfcraftNative.convertPdfToDocx(pdfFile, outputDocxFile)
        ) {
            onProgress?.invoke(100)
            return PdfToWordResult(
                outputFile = outputDocxFile,
                extractedParagraphCount = nativePages.sumOf { it.lines.size }.coerceAtLeast(1),
                isOcrUsed = false,
                pageCount = nativePages.size.coerceAtLeast(1),
                embeddedImagePageCount = 0
            )
        }

        val hfBundle = extractHeadersFootersAndMargins(nativePages)
        val structuredPages = mutableListOf<StructuredDocxPage>()
        var ocrUsed = false
        var embeddedImagePages = 0

        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val totalPages = renderer.pageCount
                    if (totalPages <= 0) {
                        throw IllegalStateException("Dokumen PDF tidak memiliki halaman.")
                    }

                    for (i in 0 until totalPages) {
                        val nativePage = nativePages.getOrNull(i)
                        val bodyLinesForPage = hfBundle.bodyLinesByPage[i] ?: nativePage?.lines.orEmpty()
                        val nativeTextLen = nativePage?.lines?.sumOf { it.text.length } ?: 0
                        val nativePrintableRatio = if (nativeTextLen > 0) {
                            val totalChars = nativePage!!.lines.sumOf { line -> line.text.count { !it.isWhitespace() } }
                            val goodChars = nativePage.lines.sumOf { line ->
                                line.text.count { ch -> ch.isLetterOrDigit() || ch in ".,;:!?()-+/=%&@#Rp\$€\"'✓✗☑☐•" }
                            }
                            if (totalChars == 0) 0f else goodChars.toFloat() / totalChars.toFloat()
                        } else 0f

                        if (nativePage != null && nativeTextLen >= 6 && nativePrintableRatio >= 0.50f) {
                            val blocks = buildBlocksFromNativeLines(
                                lines = bodyLinesForPage,
                                pageWidthPt = nativePage.widthPt,
                                vectorLines = nativePage.vectorLines,
                                filledRects = nativePage.filledRects,
                                inlineImages = nativePage.inlineImages
                            )
                            structuredPages.add(
                                StructuredDocxPage(
                                    pageIndex = i,
                                    widthPt = nativePage.widthPt,
                                    heightPt = nativePage.heightPt,
                                    blocks = blocks
                                )
                            )
                            onProgress?.invoke(10 + ((i + 1) * 75) / totalPages)
                            continue
                        }

                        val (pw, ph, bitmap) = renderer.openPage(i).use { page ->
                            val w = page.width.coerceAtLeast(100)
                            val h = page.height.coerceAtLeast(100)
                            val maxSide = maxOf(w, h).toFloat()
                            val scale = (200f / 72f).coerceAtMost(1800f / maxSide).coerceAtLeast(0.5f)
                            val bw = (w * scale).toInt().coerceIn(100, 1800)
                            val bh = (h * scale).toInt().coerceIn(100, 1800)

                            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                val matrix = Matrix().apply { postScale(scale, scale) }
                                page.render(bmp, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            } catch (t: Throwable) {
                                if (!bmp.isRecycled) bmp.recycle()
                                throw t
                            }
                            Triple(w, h, bmp)
                        }

                        try {
                            val ocrLines = if (ocrEngine != null) {
                                try {
                                    ocrEngine.recognizeStructuredSync(bitmap)
                                } catch (_: Throwable) {
                                    emptyList()
                                }
                            } else emptyList()

                            if (ocrLines.isNotEmpty()) {
                                ocrUsed = true
                                val blocks = buildBlocksFromOcrPageWithAi(
                                    pageBitmap = bitmap,
                                    ocrLines = ocrLines,
                                    pdfPageWidthPt = pw.toFloat()
                                )
                                structuredPages.add(
                                    StructuredDocxPage(
                                        pageIndex = i,
                                        widthPt = pw.toFloat(),
                                        heightPt = ph.toFloat(),
                                        blocks = blocks
                                    )
                                )
                            } else {
                                embeddedImagePages++
                                val jpegStream = ByteArrayOutputStream()
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, jpegStream)
                                structuredPages.add(
                                    StructuredDocxPage(
                                        pageIndex = i,
                                        widthPt = pw.toFloat(),
                                        heightPt = ph.toFloat(),
                                        blocks = listOf(
                                            DocxPageBlock.PageImage(
                                                jpegBytes = jpegStream.toByteArray(),
                                                widthPt = pw.toFloat(),
                                                heightPt = ph.toFloat()
                                            )
                                        )
                                    )
                                )
                            }
                        } finally {
                            if (!bitmap.isRecycled) {
                                bitmap.recycle()
                            }
                        }

                        onProgress?.invoke(10 + ((i + 1) * 75) / totalPages)
                    }
                }
            }
        } catch (se: SecurityException) {
            throw IllegalStateException("PDF terproteksi kata sandi atau terenkripsi sehingga tidak dapat dikonversi.", se)
        } catch (ioe: IOException) {
            throw IllegalStateException("Gagal membaca halaman PDF. Pastikan berkas tidak rusak.", ioe)
        }

        if (structuredPages.isEmpty()) {
            throw IllegalStateException("Tidak ada halaman yang dapat diekstrak dari berkas PDF.")
        }

        val firstPage = structuredPages.first()
        val docxBytes = buildDocxBytesFromPages(
            pages = structuredPages,
            pageWidthPt = firstPage.widthPt,
            pageHeightPt = firstPage.heightPt,
            margins = hfBundle.margins,
            headerLines = hfBundle.headerLines,
            footerLines = hfBundle.footerLines
        )

        outputDocxFile.parentFile?.mkdirs()
        FileOutputStream(outputDocxFile).use { out ->
            out.write(docxBytes)
            out.flush()
        }

        val blockCount = structuredPages.sumOf { page ->
            page.blocks.sumOf { blk ->
                when (blk) {
                    is DocxPageBlock.Table -> blk.rows.size
                    else -> 1
                }
            }
        }

        onProgress?.invoke(100)
        return PdfToWordResult(
            outputFile = outputDocxFile,
            extractedParagraphCount = blockCount.coerceAtLeast(1),
            isOcrUsed = ocrUsed,
            pageCount = structuredPages.size,
            embeddedImagePageCount = embeddedImagePages
        )
    }

    internal fun buildBlocksFromNativeLines(
        lines: List<ExtractedPdfLine>,
        pageWidthPt: Float,
        vectorLines: List<ExtractedPdfSegment> = emptyList(),
        filledRects: List<ExtractedPdfFilledRect> = emptyList(),
        inlineImages: List<ExtractedPdfInlineImage> = emptyList()
    ): List<DocxPageBlock> {
        if (lines.isEmpty() && inlineImages.isEmpty()) return emptyList()
        val bodySize = if (lines.isNotEmpty()) {
            medianFloat(lines.map { it.fontSize }).coerceIn(8.5f, 14f)
        } else 11f

        val sortedLines = lines.sortedWith(compareByDescending<ExtractedPdfLine> { it.y }.thenBy { it.x })
        val bands = mutableListOf<MutableList<ExtractedPdfLine>>()
        for (line in sortedLines) {
            val prevBand = bands.lastOrNull()
            if (prevBand != null && abs(prevBand.first().y - line.y) <= (line.fontSize * 0.58f).coerceAtLeast(3.2f)) {
                prevBand.add(line)
            } else {
                bands.add(mutableListOf(line))
            }
        }

        return bandsToBlocks(
            bands = bands.map { band ->
                band.sortedBy { it.x }.map { item ->
                    val runSpecs = if (item.runs.isNotEmpty()) {
                        item.runs.map { r ->
                            DocxRunSpec(
                                text = r.text,
                                isBold = r.isBold,
                                isItalic = r.isItalic,
                                isUnderline = r.isUnderline,
                                isStrike = r.isStrike,
                                fontSizePt = r.fontSize,
                                fontName = r.fontName ?: item.fontName ?: "Calibri",
                                colorHex = r.colorHex,
                                shdFillHex = r.shdFillHex
                            )
                        }
                    } else {
                        listOf(
                            DocxRunSpec(
                                text = item.text,
                                isBold = item.isBold,
                                isItalic = item.isItalic,
                                isUnderline = item.isUnderline,
                                isStrike = item.isStrike,
                                fontSizePt = item.fontSize,
                                fontName = item.fontName ?: "Calibri",
                                colorHex = item.colorHex,
                                shdFillHex = item.shdFillHex
                            )
                        )
                    }
                    BandToken(
                        text = item.text,
                        left = item.x,
                        right = max(item.endX, item.x + item.text.length * item.fontSize * 0.45f),
                        y = item.y,
                        fontSize = item.fontSize,
                        isBold = item.isBold,
                        isItalic = item.isItalic,
                        isUnderline = item.isUnderline,
                        colorHex = item.colorHex,
                        fontName = item.fontName ?: "Calibri",
                        runs = runSpecs
                    )
                }
            },
            bodyFontSize = bodySize,
            coordinateWidth = pageWidthPt,
            printablePt = (pageWidthPt - 108f).coerceAtLeast(240f),
            vectorLines = vectorLines,
            filledRects = filledRects,
            inlineImages = inlineImages.sortedByDescending { it.y }
        )
    }

    /**
     * Stage 2 AI-enhanced scanned page reconstruction:
     * Runs on-device PP-DocLayout-S to detect table regions, crops each table and runs SLANet_plus
     * to recover merged cells (`gridSpan` + `vMerge`) even on borderless/scanned tables, then
     * interleaves AI-reconstructed tables with OCR prose blocks in exact vertical reading order.
     * Falls back seamlessly to heuristic `buildBlocksFromOcrLines` if models are unavailable.
     */
    private fun buildBlocksFromOcrPageWithAi(
        pageBitmap: Bitmap,
        ocrLines: List<OcrLineBox>,
        pdfPageWidthPt: Float
    ): List<DocxPageBlock> {
        val printablePt = (pdfPageWidthPt - 108f).coerceAtLeast(240f)
        val tableRegions = try {
            OnnxLayoutAndTableEngine.detectLayoutRegions(pageBitmap, scoreThreshold = 0.42f)
                .filter { it.label == "table" }
        } catch (_: Throwable) {
            emptyList()
        }

        if (tableRegions.isEmpty()) {
            return buildBlocksFromOcrLines(ocrLines, pageBitmap.width.toFloat(), pdfPageWidthPt)
        }

        val consumed = HashSet<OcrLineBox>()
        val positionedTables = mutableListOf<Pair<Float, DocxPageBlock.Table>>()

        for (region in tableRegions) {
            val l = region.rectPx.left.toInt().coerceIn(0, pageBitmap.width - 1)
            val t = region.rectPx.top.toInt().coerceIn(0, pageBitmap.height - 1)
            val r = region.rectPx.right.toInt().coerceIn(l + 1, pageBitmap.width)
            val b = region.rectPx.bottom.toInt().coerceIn(t + 1, pageBitmap.height)
            val cw = r - l
            val ch = b - t
            if (cw < 32 || ch < 32) continue

            val crop = try {
                Bitmap.createBitmap(pageBitmap, l, t, cw, ch)
            } catch (_: Throwable) {
                null
            } ?: continue

            val aiTable = try {
                OnnxLayoutAndTableEngine.recognizeTableWithSlanet(
                    tableCrop = crop,
                    cropLeftPx = l.toFloat(),
                    cropTopPx = t.toFloat(),
                    cropWidthPx = cw.toFloat(),
                    cropHeightPx = ch.toFloat(),
                    ocrLines = ocrLines,
                    pageBitmapWidth = pageBitmap.width.toFloat(),
                    printablePt = printablePt
                )
            } catch (_: Throwable) {
                null
            } finally {
                if (crop !== pageBitmap && !crop.isRecycled) crop.recycle()
            }

            if (aiTable != null) {
                positionedTables.add(region.rectPx.top to aiTable)
                for (line in ocrLines) {
                    val cx = (line.left + line.right) * 0.5f
                    val cy = (line.top + line.bottom) * 0.5f
                    if (cx in (l - 6f)..(r + 6f) && cy in (t - 6f)..(b + 6f)) {
                        consumed.add(line)
                    }
                }
            }
        }

        if (positionedTables.isEmpty()) {
            return buildBlocksFromOcrLines(ocrLines, pageBitmap.width.toFloat(), pdfPageWidthPt)
        }

        val sortedTables = positionedTables.sortedBy { it.first }
        val remaining = ocrLines.filterNot { it in consumed }.sortedBy { it.top }
        val mergedBlocks = mutableListOf<DocxPageBlock>()

        var prevCutY = Float.NEGATIVE_INFINITY
        for ((tableTopY, tableBlock) in sortedTables) {
            val slice = remaining.filter { it.top >= prevCutY && it.top < tableTopY }
            if (slice.isNotEmpty()) {
                mergedBlocks.addAll(buildBlocksFromOcrLines(slice, pageBitmap.width.toFloat(), pdfPageWidthPt))
            }
            mergedBlocks.add(tableBlock)
            prevCutY = tableTopY
        }
        val tail = remaining.filter { it.top >= prevCutY }
        if (tail.isNotEmpty()) {
            mergedBlocks.addAll(buildBlocksFromOcrLines(tail, pageBitmap.width.toFloat(), pdfPageWidthPt))
        }
        return mergedBlocks
    }

    /**
     * Recursive XY-Cut multi-column ordering (adapted from pdf2docx / Meunier XY-Cut):
     * Detects clear vertical whitespace gutters separating genuine 2-column or 3-column prose
     * blocks (academic papers, newsletters, brochures) and orders each column top-to-bottom
     * so reading flow never interleaves across columns.
     */
    internal fun orderBandsWithRecursiveXyCut(
        bands: List<List<BandToken>>,
        coordinateWidth: Float,
        depth: Int = 0,
        regionMinX: Float = 0f,
        regionMaxX: Float = coordinateWidth
    ): List<List<BandToken>> {
        val regionWidth = (regionMaxX - regionMinX).coerceAtLeast(1f)
        if (depth >= 3 || bands.size < 4 || regionWidth < 160f) return bands

        // Avoid breaking table rows (>= 3 cells aligned on the same horizontal band)
        if (bands.count { it.size >= 3 } >= 2) return bands

        // Skip bands that already span > 92% of region width
        val midBands = bands.filter { b ->
            val w = b.maxOf { it.right } - b.minOf { it.left }
            w < regionWidth * 0.92f
        }
        if (midBands.size < 4) return bands

        // Build horizontal X-projection histogram anchored to [regionMinX..regionMaxX]
        val bins = 120
        val binW = regionWidth / bins
        val occupancy = IntArray(bins)
        for (band in bands) {
            for (tok in band) {
                val b1 = ((tok.left - regionMinX) / binW).toInt().coerceIn(0, bins - 1)
                val b2 = ((tok.right - regionMinX) / binW).toInt().coerceIn(b1, bins - 1)
                for (i in b1..b2) occupancy[i]++
            }
        }

        // Look for an interior vertical gutter (empty X bins) between 28% and 72% of region width
        val searchStart = (bins * 0.28f).toInt()
        val searchEnd = (bins * 0.72f).toInt()
        var bestGutterStart = -1
        var bestGutterLen = 0
        var curStart = -1
        for (i in searchStart..searchEnd) {
            if (occupancy[i] == 0) {
                if (curStart < 0) curStart = i
                val len = i - curStart + 1
                if (len > bestGutterLen) {
                    bestGutterLen = len
                    bestGutterStart = curStart
                }
            } else {
                curStart = -1
            }
        }

        val gutterWidthPt = bestGutterLen * binW
        if (bestGutterStart < 0 || gutterWidthPt < max(16f, regionWidth * 0.03f)) {
            return bands
        }

        val splitX = regionMinX + (bestGutterStart + bestGutterLen * 0.5f) * binW
        val leftBands = mutableListOf<List<BandToken>>()
        val rightBands = mutableListOf<List<BandToken>>()

        for (band in bands) {
            val leftToks = mutableListOf<BandToken>()
            val rightToks = mutableListOf<BandToken>()
            for (tok in band) {
                when {
                    tok.right <= splitX -> leftToks.add(tok)
                    tok.left >= splitX -> rightToks.add(tok)
                    else -> return bands // Token spans across the gutter -> never drop or duplicate it
                }
            }
            if (leftToks.isNotEmpty()) leftBands.add(leftToks)
            if (rightToks.isNotEmpty()) rightBands.add(rightToks)
        }

        // Only treat as genuine multi-column layout if both sides hold substantial prose blocks
        val leftProse = leftBands.count { b -> b.sumOf { it.text.length } >= 12 }
        val rightProse = rightBands.count { b -> b.sumOf { it.text.length } >= 12 }
        if (leftProse < 3 || rightProse < 3) return bands

        // Avoid breaking key-value form pairs (short left labels aligned with short right values on identical Y)
        val sameRowCount = bands.count { b -> b.any { it.right <= splitX } && b.any { it.left >= splitX } }
        val avgLeftLen = leftBands.map { b -> b.sumOf { it.text.length } }.average()
        if (sameRowCount >= min(leftBands.size, rightBands.size) * 0.7 && avgLeftLen < 22.0) {
            return bands
        }

        return orderBandsWithRecursiveXyCut(leftBands, coordinateWidth, depth + 1, regionMinX, splitX) +
            orderBandsWithRecursiveXyCut(rightBands, coordinateWidth, depth + 1, splitX, regionMaxX)
    }

    private fun buildBlocksFromOcrLines(
        lines: List<OcrLineBox>,
        pageBitmapWidth: Float,
        pdfPageWidthPt: Float
    ): List<DocxPageBlock> {
        if (lines.isEmpty()) return emptyList()
        val heights = lines.map { (it.bottom - it.top).coerceAtLeast(8f) }
        val medianH = medianFloat(heights).coerceAtLeast(10f)

        val bands = mutableListOf<MutableList<OcrLineBox>>()
        for (line in lines) {
            val lineH = (line.bottom - line.top).coerceAtLeast(8f)
            val prevBand = bands.lastOrNull()
            if (prevBand != null && abs(prevBand.first().top - line.top) <= (lineH * 0.55f).coerceAtLeast(6f)) {
                prevBand.add(line)
            } else {
                bands.add(mutableListOf(line))
            }
        }

        return bandsToBlocks(
            bands = bands.map { band ->
                band.sortedBy { it.left }.map { item ->
                    val h = (item.bottom - item.top).coerceAtLeast(8f)
                    val relSize = (11f * (h / medianH)).coerceIn(8.5f, 24f)
                    val bold = h >= medianH * 1.25f
                    BandToken(
                        text = item.text,
                        left = item.left,
                        right = item.right.coerceAtLeast(item.left + 8f),
                        y = -item.top,
                        fontSize = relSize,
                        isBold = bold,
                        isItalic = false,
                        isUnderline = false,
                        colorHex = null,
                        fontName = "Calibri",
                        runs = listOf(DocxRunSpec(item.text, isBold = bold, fontSizePt = relSize))
                    )
                }
            },
            bodyFontSize = 11f,
            coordinateWidth = pageBitmapWidth,
            printablePt = (pdfPageWidthPt - 108f).coerceAtLeast(240f),
            vectorLines = emptyList(),
            filledRects = emptyList(),
            inlineImages = emptyList()
        )
    }

    internal data class BandToken(
        val text: String,
        val left: Float,
        val right: Float,
        val y: Float,
        val fontSize: Float,
        val isBold: Boolean,
        val isItalic: Boolean,
        val isUnderline: Boolean,
        val colorHex: String?,
        val fontName: String,
        val runs: List<DocxRunSpec>
    )

    private fun bandsToBlocks(
        bands: List<List<BandToken>>,
        bodyFontSize: Float,
        coordinateWidth: Float,
        printablePt: Float,
        vectorLines: List<ExtractedPdfSegment>,
        filledRects: List<ExtractedPdfFilledRect>,
        inlineImages: List<ExtractedPdfInlineImage>
    ): List<DocxPageBlock> {
        val blocks = mutableListOf<DocxPageBlock>()
        val pendingTableBands = mutableListOf<List<BandToken>>()
        val pendingParaText = StringBuilder()
        val pendingParaRuns = mutableListOf<DocxRunSpec>()
        val pendingParaLineExtents = mutableListOf<Pair<Float, Float>>() // (left, right) per line
        var pendingParaBold = false
        var pendingParaItalic = false
        var pendingParaFont = "Calibri"
        var pendingParaSize = bodyFontSize
        var pendingParaFirstY = 0f
        var pendingParaLastY = 0f

        // Measure actual body left & right edges on this page for accurate justify vs center vs left detection
        val singleBands = bands.filter { it.size == 1 }
        val sortedLeftsAll = (if (singleBands.isNotEmpty()) singleBands else bands).map { b -> b.minOf { it.left } }.sorted()
        val sortedRightsAll = (if (singleBands.isNotEmpty()) singleBands else bands).map { b -> b.maxOf { it.right } }.sorted()
        val bodyLeftEdge = if (sortedLeftsAll.isNotEmpty()) {
            sortedLeftsAll[(sortedLeftsAll.size * 0.15f).toInt().coerceIn(0, sortedLeftsAll.lastIndex)]
        } else 54f
        val bodyRightEdge = if (sortedRightsAll.isNotEmpty()) {
            sortedRightsAll[(sortedRightsAll.size * 0.85f).toInt().coerceIn(0, sortedRightsAll.lastIndex)]
        } else (coordinateWidth - 54f)
        val usableBodyWidth = (bodyRightEdge - bodyLeftEdge).coerceAtLeast(140f)

        val horizRules = vectorLines.filter { it.isHorizontal }
        val vertRules = vectorLines.filter { it.isVertical }

        // Pre-discover closed vector lattice bounding boxes on this page (Tabula Lattice regions)
        val latticeRegions = discoverLatticeBoxes(horizRules, vertRules)

        // Discover academic APA / 3-line horizontal-rule table zones (top rule + header rule + bottom rule, no vertical lines)
        data class ApaTableZone(val minY: Float, val maxY: Float, val minX: Float, val maxX: Float)
        val apaZones: List<ApaTableZone> = run {
            val wideHoriz = horizRules
                .filter { hr ->
                    (hr.maxX - hr.minX) >= coordinateWidth * 0.42f &&
                        latticeRegions.none { box -> hr.minY in (box.minY - 4f)..(box.maxY + 4f) }
                }
                .sortedByDescending { it.minY }
            if (wideHoriz.size < 2) emptyList()
            else {
                val zones = mutableListOf<ApaTableZone>()
                var i = 0
                while (i < wideHoriz.size) {
                    val topHr = wideHoriz[i]
                    var botHr = topHr
                    var j = i + 1
                    while (j < wideHoriz.size) {
                        val cand = wideHoriz[j]
                        if (abs(cand.minX - topHr.minX) <= 22f && abs(cand.maxX - topHr.maxX) <= 22f &&
                            (topHr.minY - cand.minY) <= 520f
                        ) {
                            botHr = cand
                            j++
                        } else break
                    }
                    if (botHr !== topHr && (topHr.minY - botHr.minY) >= 24f) {
                        val insideBands = bands.filter { b -> b.first().y in (botHr.minY - 4f)..(topHr.minY + 5f) }
                        if (insideBands.count { it.size >= 2 } >= 2) {
                            zones.add(ApaTableZone(botHr.minY, topHr.minY, min(topHr.minX, botHr.minX), max(topHr.maxX, botHr.maxX)))
                            i = j
                            continue
                        }
                    }
                    i++
                }
                zones
            }
        }

        fun findContainingApaZone(band: List<BandToken>): ApaTableZone? {
            val y = band.first().y
            return apaZones.firstOrNull { z -> y in (z.minY - 4f)..(z.maxY + 5f) }
        }

        var imgCursor = 0
        fun emitImagesAbove(currentY: Float) {
            while (imgCursor < inlineImages.size && inlineImages[imgCursor].y >= currentY) {
                val img = inlineImages[imgCursor++]
                val midX = img.x + img.widthPt * 0.5f
                val align = when {
                    abs(midX - coordinateWidth * 0.5f) <= coordinateWidth * 0.10f -> "center"
                    img.x > coordinateWidth * 0.58f -> "right"
                    else -> "left"
                }
                blocks.add(
                    DocxPageBlock.InlineImage(
                        jpegBytes = img.jpegBytes,
                        widthPt = img.widthPt,
                        heightPt = img.heightPt,
                        alignment = align
                    )
                )
            }
        }

        fun findContainingLattice(band: List<BandToken>): LatticeBox? {
            val y = band.first().y
            val minX = band.minOf { it.left }
            val maxX = band.maxOf { it.right }
            return latticeRegions.firstOrNull { box ->
                y in (box.minY - 4f)..(box.maxY + 6f) &&
                    minX >= box.minX - 16f && maxX <= box.maxX + 24f
            }
        }

        // Pre-group ALL bands belonging to each LatticeBox so sidebar/margin text beside a table
        // never splits or duplicates a lattice table!
        val bandsByLattice = java.util.IdentityHashMap<LatticeBox, MutableList<List<BandToken>>>()
        for (b in bands) {
            val lat = findContainingLattice(b)
            if (lat != null) {
                bandsByLattice.getOrPut(lat) { mutableListOf() }.add(b)
            }
        }
        val emittedLattices = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<LatticeBox, Boolean>())

        fun hasHorizontalRuleJustBelow(band: List<BandToken>): Boolean {
            val y = band.first().y
            return horizRules.any { hr ->
                (hr.maxX - hr.minX) >= coordinateWidth * 0.45f &&
                    hr.minY <= y && (y - hr.minY) <= band.first().fontSize * 1.45f &&
                    latticeRegions.none { y in (it.minY - 4f)..(it.maxY + 4f) } &&
                    apaZones.none { y in (it.minY - 4f)..(it.maxY + 4f) }
            }
        }

        fun inferParagraphAlignment(extents: List<Pair<Float, Float>>): String {
            if (extents.size < 2 || usableBodyWidth < 180f) return "left"
            val nonFinal = extents.dropLast(1)
            val rightFlushCount = nonFinal.count { (l, r) ->
                l <= bodyLeftEdge + 36f && r >= bodyRightEdge - 16f && (r - l) >= usableBodyWidth * 0.78f
            }
            return if (rightFlushCount >= max(1, (nonFinal.size * 0.6f).roundToInt())) "both" else "left"
        }

        fun detectCalloutDecoration(minX: Float, maxX: Float, minY: Float, maxY: Float): Pair<String?, String?> {
            // 1) Look for tinted background filled rect enclosing the paragraph
            val bgRect = filledRects.firstOrNull { r ->
                r.fillHex != "FFFFFF" &&
                    (r.right - r.left) >= (maxX - minX) * 0.85f &&
                    (r.top - r.bottom) in 14f..140f &&
                    minX >= r.left - 2f && maxX <= r.right + 16f &&
                    minY >= r.bottom - 10f && maxY <= r.top + 16f
            }
            // 2) Look for narrow vertical accent bar just to the left edge of the paragraph
            val accentBar = filledRects.firstOrNull { r ->
                val rw = r.right - r.left
                val rh = r.top - r.bottom
                r.fillHex != "FFFFFF" && rw in 1.5f..8f && rh >= 14f &&
                    r.right <= minX + 2f && (minX - r.left) <= 22f &&
                    minY >= r.bottom - 10f && maxY <= r.top + 16f
            }
            val accentStroke = if (accentBar == null) {
                vertRules.firstOrNull { vr ->
                    val vx = (vr.x1 + vr.x2) * 0.5f
                    vr.strokeWidth >= 1.5f && (vr.maxY - vr.minY) >= 14f &&
                        vx <= minX + 2f && (minX - vx) <= 20f &&
                        minY >= vr.minY - 8f && maxY <= vr.maxY + 14f
                }
            } else null
            val borderHex = accentBar?.fillHex ?: if (accentStroke != null) "0F766E" else null
            return borderHex to bgRect?.fillHex
        }

        fun flushPara(withRule: Boolean = false) {
            if (pendingParaText.isNotEmpty()) {
                val paraAlign = inferParagraphAlignment(pendingParaLineExtents)
                val pMinX = pendingParaLineExtents.minOfOrNull { it.first } ?: 0f
                val pMaxX = pendingParaLineExtents.maxOfOrNull { it.second } ?: 0f
                val pMinY = pendingParaLastY
                val pMaxY = pendingParaFirstY + pendingParaSize
                val (calloutBorder, calloutBg) = detectCalloutDecoration(pMinX, pMaxX, pMinY, pMaxY)
                blocks.add(
                    DocxPageBlock.Paragraph(
                        text = pendingParaText.toString().trim(),
                        alignment = paraAlign,
                        isBold = pendingParaBold,
                        isItalic = pendingParaItalic,
                        fontSizePt = pendingParaSize,
                        fontName = pendingParaFont,
                        hasBottomRule = withRule,
                        leftBorderColorHex = calloutBorder,
                        shadingFillHex = calloutBg,
                        runs = coalesceIdenticalRuns(pendingParaRuns)
                    )
                )
                pendingParaText.setLength(0)
                pendingParaRuns.clear()
                pendingParaLineExtents.clear()
                pendingParaBold = false
                pendingParaItalic = false
                pendingParaFirstY = 0f
                pendingParaLastY = 0f
            }
        }

        var activeApaZone: ApaTableZone? = null
        fun flushStreamTable() {
            if (pendingTableBands.isEmpty()) return
            blocks.add(
                reconstructProportionalStreamTable(
                    tableBands = pendingTableBands,
                    coordinateWidth = coordinateWidth,
                    printablePt = printablePt,
                    horizRules = horizRules,
                    vertRules = vertRules,
                    filledRects = filledRects,
                    isApaZone = activeApaZone != null
                )
            )
            pendingTableBands.clear()
            activeApaZone = null
        }

        val orderedBands = if (latticeRegions.isEmpty() && apaZones.isEmpty()) {
            orderBandsWithRecursiveXyCut(bands, coordinateWidth)
        } else {
            bands
        }

        for (band in orderedBands) {
            val bandY = band.first().y
            val bandLattice = findContainingLattice(band)

            if (bandLattice != null) {
                if (emittedLattices.add(bandLattice)) {
                    flushPara()
                    flushStreamTable()
                    emitImagesAbove(bandLattice.maxY)
                    blocks.add(
                        reconstructTabulaLatticeTable(
                            lattice = bandLattice,
                            tableBands = bandsByLattice[bandLattice].orEmpty(),
                            printablePt = printablePt,
                            filledRects = filledRects
                        )
                    )
                }
                continue
            }

            val bandApa = findContainingApaZone(band)
            if (bandApa != null) {
                if (activeApaZone != null && activeApaZone !== bandApa) {
                    flushStreamTable()
                }
                flushPara()
                if (pendingTableBands.isEmpty()) {
                    emitImagesAbove(bandApa.maxY)
                }
                activeApaZone = bandApa
                pendingTableBands.add(band)
                continue
            } else if (activeApaZone != null) {
                flushStreamTable()
            }

            if (band.size >= 2) {
                flushPara()
                if (pendingTableBands.isEmpty()) {
                    emitImagesAbove(bandY)
                }
                pendingTableBands.add(band)
                continue
            }

            flushStreamTable()
            emitImagesAbove(bandY)

            val tok = band.first()
            val txt = tok.text.trim()
            if (txt.isEmpty()) continue

            val hasDividerBelow = hasHorizontalRuleJustBelow(band)
            val isHeadingSize = tok.fontSize >= bodyFontSize * 1.24f

            // Strict symmetric centering: BOTH left and right insets from the actual body margins must be substantial & equal!
            val leftInset = tok.left - bodyLeftEdge
            val rightInset = bodyRightEdge - tok.right
            val minCenterInset = max(24f, usableBodyWidth * 0.065f)
            val maxSymmetryDiff = max(16f, usableBodyWidth * 0.045f)
            val isCentered = leftInset >= minCenterInset &&
                rightInset >= minCenterInset &&
                abs(leftInset - rightInset) <= maxSymmetryDiff &&
                txt.length < 90

            val isRightAligned = leftInset >= usableBodyWidth * 0.45f &&
                abs(rightInset) <= 18f && txt.length < 70

            val isBulletOrNum = txt.startsWith("•") || txt.startsWith("-") ||
                txt.matches(Regex("^\\d+[.)]\\s+.*")) || txt.matches(Regex("^[a-zA-Z][.)]\\s+.*"))

            if (isHeadingSize) {
                flushPara()
                val level = if (tok.fontSize >= bodyFontSize * 1.48f) 1 else 2
                blocks.add(
                    DocxPageBlock.Heading(
                        text = txt,
                        level = level,
                        alignment = if (isCentered) "center" else "left",
                        fontName = tok.fontName,
                        colorHex = tok.colorHex,
                        isUnderline = tok.isUnderline
                    )
                )
                continue
            }

            if (isCentered || isRightAligned) {
                flushPara()
                blocks.add(
                    DocxPageBlock.Paragraph(
                        text = txt,
                        alignment = if (isCentered) "center" else "right",
                        isBold = tok.isBold,
                        isItalic = tok.isItalic,
                        fontSizePt = tok.fontSize,
                        fontName = tok.fontName,
                        hasBottomRule = hasDividerBelow,
                        runs = tok.runs
                    )
                )
                continue
            }

            if (isBulletOrNum || hasDividerBelow) {
                flushPara()
                blocks.add(
                    DocxPageBlock.Paragraph(
                        text = txt,
                        isBold = tok.isBold,
                        isItalic = tok.isItalic,
                        fontSizePt = tok.fontSize,
                        fontName = tok.fontName,
                        hasBottomRule = hasDividerBelow,
                        runs = tok.runs
                    )
                )
                continue
            }

            if (pendingParaText.isEmpty()) {
                pendingParaText.append(txt)
                pendingParaRuns.addAll(tok.runs)
                pendingParaLineExtents.add(tok.left to tok.right)
                pendingParaFirstY = tok.y
                pendingParaLastY = tok.y
                pendingParaBold = tok.isBold
                pendingParaItalic = tok.isItalic
                pendingParaFont = tok.fontName
                pendingParaSize = tok.fontSize
            } else {
                val prevLineRight = pendingParaLineExtents.lastOrNull()?.second ?: bodyRightEdge
                val prevLineShort = prevLineRight < bodyRightEdge - usableBodyWidth * 0.16f
                val isFirstLineIndent = tok.left - bodyLeftEdge >= 14f && pendingParaLineExtents.last().first <= bodyLeftEdge + 8f
                val lastChar = pendingParaText.last()
                val endsSentence = (lastChar == '.' || lastChar == '?' || lastChar == '!' || lastChar == ':') && prevLineShort
                val fontJump = abs(pendingParaSize - tok.fontSize) > 1.2f
                if (endsSentence || isFirstLineIndent || fontJump) {
                    flushPara()
                    pendingParaText.append(txt)
                    pendingParaRuns.addAll(tok.runs)
                    pendingParaLineExtents.add(tok.left to tok.right)
                    pendingParaFirstY = tok.y
                    pendingParaLastY = tok.y
                    pendingParaBold = tok.isBold
                    pendingParaItalic = tok.isItalic
                    pendingParaFont = tok.fontName
                    pendingParaSize = tok.fontSize
                } else {
                    pendingParaText.append(' ').append(txt)
                    pendingParaLineExtents.add(tok.left to tok.right)
                    pendingParaLastY = tok.y
                    if (tok.runs.isNotEmpty()) {
                        val firstRun = tok.runs.first()
                        pendingParaRuns.add(firstRun.copy(text = " ${firstRun.text}"))
                        for (k in 1 until tok.runs.size) pendingParaRuns.add(tok.runs[k])
                    }
                }
            }
        }

        flushStreamTable()
        flushPara()
        emitImagesAbove(Float.NEGATIVE_INFINITY)
        return blocks
    }

    // ==================== TABULA-INSPIRED LATTICE MERGED-CELL GRAPH ENGINE ====================

    private class LatticeBox(
        val xRails: List<Float>, // Ascending left -> right (size >= 3 => >= 2 cols)
        val yRails: List<Float>, // Descending top -> bottom in PDF Y (size >= 3 => >= 2 rows)
        val horizSegs: List<ExtractedPdfSegment>,
        val vertSegs: List<ExtractedPdfSegment>
    ) {
        val minX: Float = xRails.first()
        val maxX: Float = xRails.last()
        val maxY: Float = yRails.first()
        val minY: Float = yRails.last()
    }

    private fun clusterCoordinates(coords: List<Float>, tol: Float, descending: Boolean): List<Float> {
        if (coords.isEmpty()) return emptyList()
        val sorted = if (descending) coords.sortedDescending() else coords.sorted()
        val clusters = mutableListOf<MutableList<Float>>()
        for (v in sorted) {
            val last = clusters.lastOrNull()
            if (last != null && abs(last.average().toFloat() - v) <= tol) {
                last.add(v)
            } else {
                clusters.add(mutableListOf(v))
            }
        }
        return clusters.map { it.average().toFloat() }
    }

    private fun discoverLatticeBoxes(
        horizRules: List<ExtractedPdfSegment>,
        vertRules: List<ExtractedPdfSegment>
    ): List<LatticeBox> {
        if (horizRules.size < 2 || vertRules.size < 2) return emptyList()

        // Group intersecting horizontal and vertical segments into connected components
        val all = horizRules + vertRules
        val n = all.size
        val visited = BooleanArray(n)
        val boxes = mutableListOf<LatticeBox>()

        fun intersects(a: ExtractedPdfSegment, b: ExtractedPdfSegment): Boolean {
            if (a.isHorizontal == b.isHorizontal) {
                // Co-linear overlapping segments
                return if (a.isHorizontal) {
                    abs(a.minY - b.minY) <= 3.5f && min(a.maxX, b.maxX) >= max(a.minX, b.minX) - 3.5f
                } else {
                    abs(a.minX - b.minX) <= 3.5f && min(a.maxY, b.maxY) >= max(a.minY, b.minY) - 3.5f
                }
            }
            val h = if (a.isHorizontal) a else b
            val v = if (a.isVertical) a else b
            val vx = (v.x1 + v.x2) * 0.5f
            val hy = (h.y1 + h.y2) * 0.5f
            return vx in (h.minX - 4f)..(h.maxX + 4f) && hy in (v.minY - 4f)..(v.maxY + 4f)
        }

        for (start in 0 until n) {
            if (visited[start]) continue
            val compH = mutableListOf<ExtractedPdfSegment>()
            val compV = mutableListOf<ExtractedPdfSegment>()
            val queue = ArrayDeque<Int>()
            queue.addLast(start)
            visited[start] = true

            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                val seg = all[cur]
                if (seg.isHorizontal) compH.add(seg) else if (seg.isVertical) compV.add(seg)
                for (other in 0 until n) {
                    if (!visited[other] && intersects(seg, all[other])) {
                        visited[other] = true
                        queue.addLast(other)
                    }
                }
            }

            if (compH.size >= 2 && compV.size >= 2) {
                val xRails = clusterCoordinates(compV.map { (it.x1 + it.x2) * 0.5f }, tol = 4.5f, descending = false)
                val yRails = clusterCoordinates(compH.map { (it.y1 + it.y2) * 0.5f }, tol = 4.5f, descending = true)
                if (xRails.size >= 3 && yRails.size >= 3) {
                    boxes.add(LatticeBox(xRails, yRails, compH, compV))
                }
            }
        }
        return boxes.sortedByDescending { it.maxY }
    }

    /**
     * Reconstructs an exact OpenXML table from a detected vector LatticeBox, including
     * horizontal merged cells (`gridSpan` / `colSpan`) and vertical merged cells (`vMerge` / `rowSpan`)!
     */
    private fun reconstructTabulaLatticeTable(
        lattice: LatticeBox,
        tableBands: List<List<BandToken>>,
        printablePt: Float,
        filledRects: List<ExtractedPdfFilledRect>
    ): DocxPageBlock.Table {
        val xRails = lattice.xRails
        val yRails = lattice.yRails
        val colCount = (xRails.size - 1).coerceAtLeast(1)
        val rowCount = (yRails.size - 1).coerceAtLeast(1)

        fun hasVerticalWall(railIdx: Int, yTop: Float, yBot: Float): Boolean {
            if (railIdx <= 0 || railIdx >= xRails.lastIndex) return true
            val rx = xRails[railIdx]
            val span = (yTop - yBot).coerceAtLeast(1f)
            var covered = 0f
            for (v in lattice.vertSegs) {
                val vx = (v.x1 + v.x2) * 0.5f
                if (abs(vx - rx) <= 4.5f) {
                    val ov = min(v.maxY, yTop + 2f) - max(v.minY, yBot - 2f)
                    if (ov > 0f) covered += ov
                }
            }
            return covered >= span * 0.50f
        }

        fun hasHorizontalFloor(railIdx: Int, xLeft: Float, xRight: Float): Boolean {
            if (railIdx <= 0 || railIdx >= yRails.lastIndex) return true
            val ry = yRails[railIdx]
            val span = (xRight - xLeft).coerceAtLeast(1f)
            var covered = 0f
            for (h in lattice.horizSegs) {
                val hy = (h.y1 + h.y2) * 0.5f
                if (abs(hy - ry) <= 4.5f) {
                    val ov = min(h.maxX, xRight + 2f) - max(h.minX, xLeft - 2f)
                    if (ov > 0f) covered += ov
                }
            }
            return covered >= span * 0.50f
        }

        val printableTwips = (printablePt * 20f).roundToInt().coerceAtLeast(2400)
        val rawColPts = FloatArray(colCount) { c -> (xRails[c + 1] - xRails[c]).coerceAtLeast(18f) }
        val totalRawPt = rawColPts.sum().coerceAtLeast(1f)
        val colWidthsTwips = rawColPts.map { ((it / totalRawPt) * printableTwips).roundToInt().coerceAtLeast(360) }

        val allTokens = tableBands.flatten()
        val consumedSlot = Array(rowCount) { BooleanArray(colCount) }
        val vMergeContinuation = Array(rowCount) { IntArray(colCount) { 0 } } // >0 means colSpan of continuation

        val plainRows = mutableListOf<List<String>>()
        val styledRows = mutableListOf<List<DocxTableCellSpec>>()

        for (r in 0 until rowCount) {
            val rowPlain = mutableListOf<String>()
            val rowSpecs = mutableListOf<DocxTableCellSpec>()
            var c = 0
            while (c < colCount) {
                if (vMergeContinuation[r][c] > 0) {
                    val span = vMergeContinuation[r][c]
                    rowPlain.add("")
                    rowSpecs.add(
                        DocxTableCellSpec(
                            text = "",
                            gridSpan = span,
                            vMerge = "continue"
                        )
                    )
                    c += span
                    continue
                }

                // Expand colSpan across missing interior vertical walls without swallowing already-consumed vMerge slots
                var colSpan = 1
                while (c + colSpan < colCount &&
                    !consumedSlot[r][c + colSpan] &&
                    vMergeContinuation[r][c + colSpan] == 0 &&
                    !hasVerticalWall(c + colSpan, yRails[r], yRails[r + 1])
                ) {
                    colSpan++
                }

                // Expand rowSpan downward across missing interior horizontal floors with intact outer vertical walls
                var rowSpan = 1
                while (r + rowSpan < rowCount) {
                    val nextR = r + rowSpan
                    val slotsFree = (c until (c + colSpan)).all { subC ->
                        !consumedSlot[nextR][subC] &&
                            !hasHorizontalFloor(nextR, xRails[subC], xRails[subC + 1])
                    }
                    val outerWallsMatch = hasVerticalWall(c, yRails[nextR], yRails[nextR + 1]) &&
                        hasVerticalWall(c + colSpan, yRails[nextR], yRails[nextR + 1])
                    val noNewInnerWalls = (1 until colSpan).none { dc ->
                        hasVerticalWall(c + dc, yRails[nextR], yRails[nextR + 1])
                    }
                    if (slotsFree && outerWallsMatch && noNewInnerWalls) rowSpan++ else break
                }

                for (dr in 0 until rowSpan) {
                    for (dc in 0 until colSpan) {
                        consumedSlot[r + dr][c + dc] = true
                    }
                    if (dr > 0) {
                        vMergeContinuation[r + dr][c] = colSpan
                    }
                }

                val cellLeft = xRails[c]
                val cellRight = xRails[c + colSpan]
                val cellTop = yRails[r]
                val cellBot = yRails[r + rowSpan]

                // Gather all tokens falling inside this merged/elementary cell box
                val inside = allTokens.filter { tok ->
                    val midX = (tok.left + tok.right) * 0.5f
                    midX in (cellLeft - 4f)..(cellRight + 4f) &&
                        tok.y in (cellBot - 3.5f)..(cellTop + 5f)
                }.sortedWith(compareByDescending<BandToken> { it.y }.thenBy { it.left })

                val joined = inside.joinToString(" ") { it.text.trim() }.trim()
                val cellRuns = mutableListOf<DocxRunSpec>()
                for ((idx, tok) in inside.withIndex()) {
                    if (idx > 0 && tok.runs.isNotEmpty()) {
                        val f = tok.runs.first()
                        cellRuns.add(f.copy(text = " ${f.text}"))
                        for (k in 1 until tok.runs.size) cellRuns.add(tok.runs[k])
                    } else {
                        cellRuns.addAll(tok.runs)
                    }
                }

                val cx = (cellLeft + cellRight) * 0.5f
                val cy = (cellTop + cellBot) * 0.5f
                val detectedFill = filledRects.firstOrNull { rect ->
                    cx in (rect.left - 3f)..(rect.right + 3f) && cy in (rect.bottom - 3f)..(rect.top + 3f)
                }?.fillHex
                val isNumericCurrency = joined.matches(Regex("^(Rp\\s*)?[-+]?[\\d.,]+(%|\\s*KB|\\s*MB)?$")) && c > 0

                rowPlain.add(joined)
                rowSpecs.add(
                    DocxTableCellSpec(
                        text = joined,
                        isBold = inside.isNotEmpty() && inside.all { it.isBold },
                        isItalic = inside.isNotEmpty() && inside.all { it.isItalic },
                        isUnderline = inside.isNotEmpty() && inside.all { it.isUnderline },
                        fontSizePt = (inside.firstOrNull()?.fontSize ?: 10.5f).coerceIn(8f, 16f),
                        fillHex = detectedFill,
                        alignment = if (isNumericCurrency) "right" else "left",
                        gridSpan = colSpan,
                        vMerge = if (rowSpan > 1) "restart" else null,
                        runs = cellRuns
                    )
                )
                c += colSpan
            }
            plainRows.add(rowPlain)
            styledRows.add(rowSpecs)
        }

        return DocxPageBlock.Table(
            rows = plainRows,
            styledCells = styledRows,
            colWidthsTwips = colWidthsTwips,
            hasVisibleBorders = true
        )
    }

    /**
     * Stream / Nurminen table reconstruction for un-boxed or partially ruled tables.
     * Distinguishes borderless 2-column prose/key-value layouts (no fake dark borders)
     * from genuine ruled data tables.
     */
    private fun reconstructProportionalStreamTable(
        tableBands: List<List<BandToken>>,
        coordinateWidth: Float,
        printablePt: Float,
        horizRules: List<ExtractedPdfSegment>,
        vertRules: List<ExtractedPdfSegment>,
        filledRects: List<ExtractedPdfFilledRect>,
        isApaZone: Boolean = false
    ): DocxPageBlock.Table {
        val minTableY = tableBands.minOf { b -> b.minOf { it.y } } - 18f
        val maxTableY = tableBands.maxOf { b -> b.maxOf { it.y } } + 24f

        val tableVertX = vertRules
            .filter { vr -> vr.maxY >= minTableY && vr.minY <= maxTableY }
            .map { (it.x1 + it.x2) * 0.5f }
            .sorted()
            .fold(mutableListOf<Float>()) { acc, vx ->
                if (acc.isEmpty() || vx - acc.last() > 8f) acc.add(vx)
                acc
            }

        val tableHorizCount = horizRules.count { hr ->
            hr.minY in minTableY..maxTableY && (hr.maxX - hr.minX) >= coordinateWidth * 0.25f
        }
        val hasVectorGrid = (tableVertX.size >= 2) || (tableHorizCount >= 2)

        val colAnchors: List<Float> = if (tableVertX.size >= 3) {
            tableVertX.dropLast(1)
        } else {
            val sortedLefts = tableBands.flatten().map { it.left }.sorted()
            val clusters = mutableListOf<MutableList<Float>>()
            val clusterTol = (coordinateWidth * 0.055f).coerceIn(18f, 38f)
            for (lx in sortedLefts) {
                val match = clusters.firstOrNull { c -> abs(c.average().toFloat() - lx) <= clusterTol }
                if (match != null) match.add(lx) else clusters.add(mutableListOf(lx))
            }
            val maxRowSize = tableBands.maxOf { it.size }.coerceAtLeast(2)
            val candidateAnchors = clusters.map { it.average().toFloat() }.sorted()
            if (candidateAnchors.size in 2..(maxRowSize + 2)) {
                candidateAnchors
            } else {
                tableBands.maxByOrNull { it.size }!!.map { it.left }.sorted()
            }
        }

        val colCount = colAnchors.size.coerceAtLeast(1)
        val tableRightEdge = max(
            tableVertX.lastOrNull() ?: 0f,
            tableBands.flatten().maxOfOrNull { it.right } ?: (coordinateWidth * 0.9f)
        ).coerceAtLeast(colAnchors.last() + 36f)

        val printableTwips = (printablePt * 20f).roundToInt().coerceAtLeast(2400)
        val rawColPts = FloatArray(colCount) { c ->
            val startX = colAnchors[c]
            val endX = if (c + 1 < colCount) colAnchors[c + 1] else tableRightEdge
            (endX - startX).coerceAtLeast(24f)
        }
        val totalRawPt = rawColPts.sum().coerceAtLeast(1f)
        val colWidthsTwips = rawColPts.map { ((it / totalRawPt) * printableTwips).roundToInt().coerceAtLeast(480) }

        fun findShadeForCell(cx: Float, cy: Float): String? {
            return filledRects.firstOrNull { r ->
                cx in (r.left - 4f)..(r.right + 4f) && cy in (r.bottom - 4f)..(r.top + 8f)
            }?.fillHex
        }

        val plainRows = mutableListOf<MutableList<String>>()
        val styledRows = mutableListOf<MutableList<DocxTableCellSpec>>()

        for ((rIdx, band) in tableBands.withIndex()) {
            val buckets = Array(colCount) { mutableListOf<BandToken>() }
            if (band.size == colCount && tableVertX.size < 3) {
                for (c in 0 until colCount) buckets[c].add(band[c])
            } else {
                for (tok in band) {
                    var bestCol = 0
                    var bestDist = Float.MAX_VALUE
                    for (c in 0 until colCount) {
                        val rightBound = if (c + 1 < colCount) colAnchors[c + 1] else tableRightEdge
                        if (tok.left >= colAnchors[c] - 10f && tok.left < rightBound - 4f) {
                            bestCol = c
                            break
                        }
                        val d = abs(tok.left - colAnchors[c])
                        if (d < bestDist) {
                            bestDist = d
                            bestCol = c
                        }
                    }
                    buckets[bestCol].add(tok)
                }
            }

            // Fold 1-column wrapped cell continuation lines cleanly into their matching cell in the previous row!
            val nonEmptyCols = buckets.indices.filter { buckets[it].isNotEmpty() }
            if (isApaZone && rIdx > 0 && nonEmptyCols.size == 1 && colCount >= 2 && plainRows.isNotEmpty()) {
                val targetCol = nonEmptyCols.first()
                val prevPlain = plainRows.last()
                val prevStyled = styledRows.last()
                if (prevPlain[targetCol].isNotEmpty()) {
                    val addText = buckets[targetCol].joinToString(" ") { it.text.trim() }.trim()
                    val mergedText = "${prevPlain[targetCol]} $addText".trim()
                    prevPlain[targetCol] = mergedText
                    val oldSpec = prevStyled[targetCol]
                    val extraRuns = buckets[targetCol].flatMapIndexed { idx, tok ->
                        if (idx == 0 && tok.runs.isNotEmpty()) {
                            listOf(tok.runs.first().copy(text = " ${tok.runs.first().text}")) + tok.runs.drop(1)
                        } else tok.runs
                    }
                    prevStyled[targetCol] = oldSpec.copy(
                        text = mergedText,
                        runs = if (oldSpec.runs.isNotEmpty()) oldSpec.runs + extraRuns else emptyList()
                    )
                    continue
                }
            }

            val rowStrings = mutableListOf<String>()
            val rowSpecs = mutableListOf<DocxTableCellSpec>()
            val rowFallbackY = band.firstOrNull()?.y ?: 0f
            for (c in 0 until colCount) {
                val cellTokens = buckets[c]
                val joined = cellTokens.joinToString(" ") { it.text.trim() }.trim()
                val firstTok = cellTokens.firstOrNull()
                val centerX = if (firstTok != null) (firstTok.left + firstTok.right) * 0.5f else colAnchors[c] + 10f
                val centerY = firstTok?.y ?: rowFallbackY
                val detectedFill = findShadeForCell(centerX, centerY)
                    ?: if (rIdx == 0 && hasVectorGrid) "F1F5F9" else null
                val isNumericCurrency = joined.matches(Regex("^(Rp\\s*)?[-+]?[\\d.,]+(%|\\s*KB|\\s*MB)?$")) && c > 0

                val cellRuns = mutableListOf<DocxRunSpec>()
                for ((idx, tok) in cellTokens.withIndex()) {
                    if (idx > 0 && tok.runs.isNotEmpty()) {
                        val f = tok.runs.first()
                        cellRuns.add(f.copy(text = " ${f.text}"))
                        for (k in 1 until tok.runs.size) cellRuns.add(tok.runs[k])
                    } else {
                        cellRuns.addAll(tok.runs)
                    }
                }

                rowStrings.add(joined)
                rowSpecs.add(
                    DocxTableCellSpec(
                        text = joined,
                        isBold = cellTokens.isNotEmpty() && (cellTokens.all { it.isBold } || (rIdx == 0 && hasVectorGrid)),
                        isItalic = cellTokens.isNotEmpty() && cellTokens.all { it.isItalic },
                        isUnderline = cellTokens.isNotEmpty() && cellTokens.all { it.isUnderline },
                        fontSizePt = (firstTok?.fontSize ?: 10.5f).coerceIn(8f, 16f),
                        fillHex = detectedFill,
                        alignment = if (isNumericCurrency) "right" else "left",
                        runs = cellRuns
                    )
                )
            }
            plainRows.add(rowStrings)
            styledRows.add(rowSpecs)
        }

        // Nurminen prose/key-value check: if there are NO vector rulings, 2 columns, and long prose or `:` labels,
        // keep borderless (`w:val="none"`) so 2-column layouts or `Nama : ...` headers don't get fake dark grid boxes!
        val looksLikeTwoColumnProseOrForm = !hasVectorGrid && colCount == 2 && (
            tableBands.all { row -> row.all { it.text.length > 36 } } ||
                tableBands.count { row -> row.first().text.contains(":") || row.getOrNull(1)?.text?.startsWith(":") == true } >= (tableBands.size + 1) / 2
            )
        val showBorders = hasVectorGrid || isApaZone || (tableBands.size >= 2 && !looksLikeTwoColumnProseOrForm)
        val useApaHorizontalOnly = isApaZone && tableVertX.size < 2

        return DocxPageBlock.Table(
            rows = plainRows,
            styledCells = styledRows,
            colWidthsTwips = colWidthsTwips,
            hasVisibleBorders = showBorders,
            apaHorizontalOnly = useApaHorizontalOnly
        )
    }

    private fun medianFloat(values: List<Float>): Float {
        if (values.isEmpty()) return 11f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2f else sorted[mid]
    }

    // ==================== HEADER / FOOTER & MARGIN DETECTION ====================

    internal fun extractHeadersFootersAndMargins(
        pages: List<ExtractedPdfPage>
    ): ExtractedHeaderFooterBundle {
        val validPages = pages.filter { it.lines.isNotEmpty() }
        if (validPages.isEmpty()) return ExtractedHeaderFooterBundle()

        val refPage = validPages.first()
        val pw = refPage.widthPt.coerceAtLeast(100f)
        val ph = refPage.heightPt.coerceAtLeast(100f)

        // Normalize digits so "Halaman 1 dari 4" and "Halaman 2 dari 4" match as repeating footer
        fun normalizeKey(text: String): String =
            text.trim().lowercase().replace(Regex("\\d+"), "#").replace(Regex("\\s+"), " ")

        val pageNumRx = Regex(
            """^(halaman|page|hal\.?)\s*\d+(\s*(dari|of|/)\s*\d+)?$|^\d+\s*/\s*\d+$|^-\s*\d+\s*-$""",
            RegexOption.IGNORE_CASE
        )

        val headerBandMinY = if (validPages.size >= 2) ph * 0.79f else ph * 0.87f
        val footerBandMaxY = if (validPages.size >= 2) ph * 0.17f else ph * 0.13f

        val topKeyCounts = HashMap<String, MutableList<ExtractedPdfLine>>()
        val botKeyCounts = HashMap<String, MutableList<ExtractedPdfLine>>()

        for (p in validPages) {
            val seenTop = HashSet<String>()
            val seenBot = HashSet<String>()
            for (line in p.lines) {
                val key = normalizeKey(line.text)
                if (key.isEmpty()) continue
                if (line.y >= headerBandMinY && seenTop.add(key)) {
                    topKeyCounts.getOrPut(key) { mutableListOf() }.add(line)
                }
                if (line.y <= footerBandMaxY && seenBot.add(key)) {
                    botKeyCounts.getOrPut(key) { mutableListOf() }.add(line)
                }
            }
        }

        val headerKeys = HashSet<String>()
        val footerKeys = HashSet<String>()
        if (validPages.size >= 2) {
            for ((k, list) in topKeyCounts) {
                if (list.size >= 2) headerKeys.add(k)
            }
            for ((k, list) in botKeyCounts) {
                if (list.size >= 2 || list.any { pageNumRx.matches(it.text.trim()) }) {
                    footerKeys.add(k)
                }
            }
        } else {
            // Single-page PDF: landscape-aware isolated header/footer band detection
            val isLandscape = pw > ph
            val topCutoff = if (isLandscape) ph * 0.85f else ph * 0.88f
            val botCutoff = if (isLandscape) ph * 0.16f else ph * 0.12f
            val minSep = if (isLandscape) 18f else 24f
            val sortedLines = refPage.lines.sortedByDescending { it.y }
            val topCands = sortedLines.filter { it.y >= topCutoff }
            val belowTop = sortedLines.firstOrNull { it.y < topCutoff }
            if (topCands.isNotEmpty() && belowTop != null &&
                (topCands.minOf { it.y } - belowTop.y) >= minSep
            ) {
                for (tc in topCands) headerKeys.add(normalizeKey(tc.text))
            }
            val botCands = sortedLines.filter { it.y <= botCutoff }
            val aboveBot = sortedLines.lastOrNull { it.y > botCutoff }
            for (bc in botCands) {
                val isPageNum = pageNumRx.matches(bc.text.trim())
                val isIsolated = aboveBot != null && (aboveBot.y - bc.y) >= minSep
                if (isPageNum || isIsolated) {
                    footerKeys.add(normalizeKey(bc.text))
                }
            }
        }

        val headerLines = mutableListOf<ExtractedPdfLine>()
        val footerLines = mutableListOf<ExtractedPdfLine>()
        val bodyByPage = HashMap<Int, List<ExtractedPdfLine>>()

        val bodyLefts = mutableListOf<Float>()
        val bodyRights = mutableListOf<Float>()
        val bodyTops = mutableListOf<Float>()
        val bodyBots = mutableListOf<Float>()
        val hdrTops = mutableListOf<Float>()
        val hdrBots = mutableListOf<Float>()
        val ftrTops = mutableListOf<Float>()
        val ftrBots = mutableListOf<Float>()

        val addedHdrKeys = HashSet<String>()
        val addedFtrKeys = HashSet<String>()

        for (p in validPages) {
            val bodyOut = mutableListOf<ExtractedPdfLine>()
            for (line in p.lines) {
                val k = normalizeKey(line.text)
                when {
                    line.y >= headerBandMinY && k in headerKeys -> {
                        hdrTops.add(line.y + line.fontSize)
                        hdrBots.add(line.y)
                        if (addedHdrKeys.add(k)) headerLines.add(line)
                    }
                    line.y <= footerBandMaxY && k in footerKeys -> {
                        ftrTops.add(line.y + line.fontSize)
                        ftrBots.add(line.y)
                        if (addedFtrKeys.add(k)) footerLines.add(line)
                    }
                    else -> {
                        bodyOut.add(line)
                        bodyLefts.add(line.x)
                        bodyRights.add(max(line.endX, line.x + line.text.length * line.fontSize * 0.45f))
                        bodyTops.add(line.y + line.fontSize)
                        bodyBots.add(line.y)
                    }
                }
            }
            bodyByPage[p.pageIndex] = bodyOut
        }

        // Measure actual document margins in points from content bounds + guarantee 14pt clearance from header/footer!
        val leftPt = (bodyLefts.minOrNull() ?: 54f).coerceIn(28f, 126f)
        val rightPt = (pw - (bodyRights.maxOrNull() ?: (pw - 54f))).coerceIn(28f, 126f)
        val rawTopPt = (ph - (bodyTops.maxOrNull() ?: (ph - 56f))).coerceIn(36f, 150f)
        val rawBottomPt = (bodyBots.minOrNull() ?: 56f).coerceIn(36f, 150f)
        val minTopForHeader = if (hdrBots.isNotEmpty()) (ph - hdrBots.minOrNull()!! + 14f) else 36f
        val minBotForFooter = if (ftrTops.isNotEmpty()) (ftrTops.maxOrNull()!! + 14f) else 36f
        val topPt = max(rawTopPt, minTopForHeader).coerceIn(36f, 165f)
        val bottomPt = max(rawBottomPt, minBotForFooter).coerceIn(36f, 165f)

        val headerDistPt = if (hdrTops.isNotEmpty()) {
            (ph - hdrTops.maxOrNull()!!).coerceIn(16f, (topPt - 16f).coerceAtLeast(18f))
        } else 28f
        val footerDistPt = if (ftrBots.isNotEmpty()) {
            ftrBots.minOrNull()!!.coerceIn(16f, (bottomPt - 16f).coerceAtLeast(18f))
        } else 28f

        val margins = DocxPageMargins(
            topTwips = (topPt * 20f).roundToInt(),
            rightTwips = (rightPt * 20f).roundToInt(),
            bottomTwips = (bottomPt * 20f).roundToInt(),
            leftTwips = (leftPt * 20f).roundToInt(),
            headerTwips = (headerDistPt * 20f).roundToInt(),
            footerTwips = (footerDistPt * 20f).roundToInt()
        )

        return ExtractedHeaderFooterBundle(
            headerLines = headerLines.sortedByDescending { it.y },
            footerLines = footerLines.sortedByDescending { it.y },
            bodyLinesByPage = bodyByPage,
            margins = margins,
            pageWidthPt = pw,
            pageHeightPt = ph
        )
    }

    // ==================== OPENXML .DOCX PACKAGE BUILDER ====================

    internal fun buildDocxBytesFromPages(
        pages: List<StructuredDocxPage>,
        pageWidthPt: Float = 595f,
        pageHeightPt: Float = 842f,
        margins: DocxPageMargins = DocxPageMargins(),
        headerLines: List<ExtractedPdfLine> = emptyList(),
        footerLines: List<ExtractedPdfLine> = emptyList()
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val mediaEntries = mutableListOf<Pair<String, ByteArray>>()
        val imageRelMappings = mutableListOf<Pair<String, String>>()
        val hasHeader = headerLines.isNotEmpty()
        val hasFooter = footerLines.isNotEmpty()

        var imgCounter = 0
        val relIdsByBlock = IdentityHashMapWrapper()
        for (page in pages) {
            for (blk in page.blocks) {
                when (blk) {
                    is DocxPageBlock.PageImage -> {
                        imgCounter++
                        val rId = "rIdImg$imgCounter"
                        val fileName = "page_$imgCounter.jpg"
                        mediaEntries.add("word/media/$fileName" to blk.jpegBytes)
                        imageRelMappings.add(rId to "media/$fileName")
                        relIdsByBlock.put(blk, rId)
                    }
                    is DocxPageBlock.InlineImage -> {
                        imgCounter++
                        val rId = "rIdImg$imgCounter"
                        val fileName = "inline_$imgCounter.jpg"
                        mediaEntries.add("word/media/$fileName" to blk.jpegBytes)
                        imageRelMappings.add(rId to "media/$fileName")
                        relIdsByBlock.put(blk, rId)
                    }
                    else -> Unit
                }
            }
        }

        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("[Content_Types].xml"))
            zos.write(buildContentTypesXml(hasHeader, hasFooter).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("_rels/.rels"))
            zos.write(ROOT_RELS_XML.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("word/_rels/document.xml.rels"))
            zos.write(buildWordRelsXml(imageRelMappings, hasHeader, hasFooter).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("word/styles.xml"))
            zos.write(STYLES_XML.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            if (hasHeader) {
                zos.putNextEntry(ZipEntry("word/header1.xml"))
                zos.write(buildHeaderFooterXml("hdr", headerLines, pageWidthPt, margins).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            if (hasFooter) {
                zos.putNextEntry(ZipEntry("word/footer1.xml"))
                zos.write(buildHeaderFooterXml("ftr", footerLines, pageWidthPt, margins).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            for ((path, bytes) in mediaEntries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }

            val docXml = buildDocumentXml(
                pages = pages,
                pageWidthPt = pageWidthPt,
                pageHeightPt = pageHeightPt,
                relIdsByBlock = relIdsByBlock,
                margins = margins,
                hasHeader = hasHeader,
                hasFooter = hasFooter
            )
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(docXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    private fun buildContentTypesXml(hasHeader: Boolean, hasFooter: Boolean): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""").append('\n')
        sb.append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""").append('\n')
        sb.append("""  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""").append('\n')
        sb.append("""  <Default Extension="xml" ContentType="application/xml"/>""").append('\n')
        sb.append("""  <Default Extension="jpg" ContentType="image/jpeg"/>""").append('\n')
        sb.append("""  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>""").append('\n')
        sb.append("""  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>""").append('\n')
        if (hasHeader) {
            sb.append("""  <Override PartName="/word/header1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml"/>""").append('\n')
        }
        if (hasFooter) {
            sb.append("""  <Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>""").append('\n')
        }
        sb.append("</Types>")
        return sb.toString()
    }

    private fun buildHeaderFooterXml(
        rootTag: String, // "hdr" or "ftr"
        lines: List<ExtractedPdfLine>,
        pageWidthPt: Float,
        margins: DocxPageMargins = DocxPageMargins()
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""").append('\n')
        sb.append("""<w:$rootTag xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""").append('\n')

        val groupedRows = mutableListOf<MutableList<ExtractedPdfLine>>()
        for (line in lines.sortedWith(compareByDescending<ExtractedPdfLine> { it.y }.thenBy { it.x })) {
            val prev = groupedRows.lastOrNull()
            if (prev != null && abs(prev.first().y - line.y) <= (line.fontSize * 0.65f).coerceAtLeast(3.5f)) {
                prev.add(line)
            } else {
                groupedRows.add(mutableListOf(line))
            }
        }

        val pageOfRx = Regex("""^(Halaman|Page|Hal\.?)\s+\d+\s+(dari|of|/)\s+\d+$""", RegexOption.IGNORE_CASE)
        val standalonePageNumRx = Regex("""^\d{1,4}$""")
        val totalPrintableTwips = ((pageWidthPt * 20f) - margins.leftTwips - margins.rightTwips).toInt().coerceAtLeast(4800)

        fun appendCellRuns(target: StringBuilder, item: ExtractedPdfLine) {
            val txt = item.text.trim()
            val match = pageOfRx.matchEntire(txt)
            if (rootTag == "ftr" && match != null) {
                val labelWord = match.groupValues[1]
                val sepWord = match.groupValues[2]
                appendRunXml(target, DocxRunSpec("$labelWord ", fontSizePt = item.fontSize.coerceIn(8f, 11f), colorHex = item.colorHex ?: "64748B"))
                target.append("""<w:fldSimple w:instr=" PAGE "><w:r><w:t>1</w:t></w:r></w:fldSimple>""")
                appendRunXml(target, DocxRunSpec(" $sepWord ", fontSizePt = item.fontSize.coerceIn(8f, 11f), colorHex = item.colorHex ?: "64748B"))
                target.append("""<w:fldSimple w:instr=" NUMPAGES "><w:r><w:t>1</w:t></w:r></w:fldSimple>""")
            } else if (rootTag == "ftr" && standalonePageNumRx.matches(txt)) {
                target.append("""<w:fldSimple w:instr=" PAGE "><w:r><w:rPr><w:sz w:val="18"/><w:szCs w:val="18"/></w:rPr><w:t>""").append(escapeXml(txt)).append("""</w:t></w:r></w:fldSimple>""")
            } else if (item.runs.isNotEmpty()) {
                for (r in item.runs) {
                    appendRunXml(
                        target,
                        DocxRunSpec(
                            text = r.text,
                            isBold = r.isBold,
                            isItalic = r.isItalic,
                            isUnderline = r.isUnderline,
                            isStrike = r.isStrike,
                            fontSizePt = r.fontSize.coerceIn(7.5f, 14f),
                            fontName = r.fontName ?: item.fontName ?: "Calibri",
                            colorHex = r.colorHex,
                            shdFillHex = r.shdFillHex
                        )
                    )
                }
            } else {
                appendRunXml(
                    target,
                    DocxRunSpec(
                        text = item.text,
                        isBold = item.isBold,
                        isItalic = item.isItalic,
                        isUnderline = item.isUnderline,
                        isStrike = item.isStrike,
                        fontSizePt = item.fontSize.coerceIn(7.5f, 14f),
                        fontName = item.fontName ?: "Calibri",
                        colorHex = item.colorHex,
                        shdFillHex = item.shdFillHex
                    )
                )
            }
        }

        for ((rowIdx, row) in groupedRows.withIndex()) {
            val sortedRow = row.sortedBy { it.x }
            val isLastHdrRow = rootTag == "hdr" && rowIdx == groupedRows.lastIndex
            val isFirstFtrRow = rootTag == "ftr" && rowIdx == 0
            val hasWideSplit = sortedRow.size >= 2 && (sortedRow.last().x - sortedRow.first().endX) >= pageWidthPt * 0.14f

            if (hasWideSplit) {
                // Split into left-aligned & right-aligned cells using a borderless 2-column table
                // so headers/footers like "TITLE (left)   Page 1 of 2 (right)" stay flush at both edges!
                val midX = pageWidthPt * 0.5f
                val leftItems = sortedRow.filter { (it.x + it.endX) * 0.5f < midX }.ifEmpty { listOf(sortedRow.first()) }
                val rightItems = sortedRow.filter { it !in leftItems }.ifEmpty { listOf(sortedRow.last()) }
                val leftTwip = (totalPrintableTwips * 0.65).toInt()
                val rightTwip = totalPrintableTwips - leftTwip
                val topBorder = if (isFirstFtrRow) """<w:top w:val="single" w:sz="4" w:color="CBD5E1"/>""" else """<w:top w:val="none"/>"""
                val botBorder = if (isLastHdrRow) """<w:bottom w:val="single" w:sz="4" w:color="CBD5E1"/>""" else """<w:bottom w:val="none"/>"""
                sb.append("  <w:tbl><w:tblPr><w:tblW w:w=\"").append(totalPrintableTwips).append("\" w:type=\"dxa\"/>")
                sb.append("<w:tblBorders>").append(topBorder).append("""<w:left w:val="none"/>""").append(botBorder).append("""<w:right w:val="none"/><w:insideH w:val="none"/><w:insideV w:val="none"/></w:tblBorders></w:tblPr>""")
                sb.append("<w:tblGrid><w:gridCol w:w=\"").append(leftTwip).append("\"/><w:gridCol w:w=\"").append(rightTwip).append("\"/></w:tblGrid><w:tr>")
                // Left cell
                sb.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(leftTwip).append("\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:spacing w:after=\"20\"/></w:pPr>")
                for ((li, item) in leftItems.withIndex()) {
                    if (li > 0) appendRunXml(sb, DocxRunSpec("   ", fontSizePt = item.fontSize.coerceIn(7.5f, 12f)))
                    appendCellRuns(sb, item)
                }
                sb.append("</w:p></w:tc>")
                // Right cell
                sb.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(rightTwip).append("\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:spacing w:after=\"20\"/><w:jc w:val=\"right\"/></w:pPr>")
                for ((ri, item) in rightItems.withIndex()) {
                    if (ri > 0) appendRunXml(sb, DocxRunSpec("   ", fontSizePt = item.fontSize.coerceIn(7.5f, 12f)))
                    appendCellRuns(sb, item)
                }
                sb.append("</w:p></w:tc></w:tr></w:tbl>\n")
                continue
            }

            val rowLeft = sortedRow.first().x
            val rowRight = sortedRow.last().endX
            val leftInset = rowLeft
            val rightInset = (pageWidthPt - rowRight).coerceAtLeast(0f)
            val align = when {
                leftInset >= 60f && rightInset >= 60f && abs(leftInset - rightInset) <= 36f -> "center"
                rowLeft > pageWidthPt * 0.60f -> "right"
                else -> "left"
            }
            sb.append("  <w:p><w:pPr>")
            if (isLastHdrRow) {
                sb.append("""<w:pBdr><w:bottom w:val="single" w:sz="4" w:space="4" w:color="CBD5E1"/></w:pBdr><w:spacing w:after="80"/>""")
            } else if (isFirstFtrRow) {
                sb.append("""<w:pBdr><w:top w:val="single" w:sz="4" w:space="4" w:color="CBD5E1"/></w:pBdr><w:spacing w:before="80" w:after="20"/>""")
            } else {
                sb.append("""<w:spacing w:after="20"/>""")
            }
            if (align != "left") {
                sb.append("""<w:jc w:val="$align"/>""")
            }
            sb.append("</w:pPr>")
            for ((idx, item) in sortedRow.withIndex()) {
                if (idx > 0) appendRunXml(sb, DocxRunSpec("   ", fontSizePt = item.fontSize.coerceIn(7.5f, 12f)))
                appendCellRuns(sb, item)
            }
            sb.append("</w:p>\n")
        }
        sb.append("</w:$rootTag>")
        return sb.toString()
    }

    private class IdentityHashMapWrapper {
        private val map = java.util.IdentityHashMap<Any, String>()
        fun put(key: Any, value: String) {
            map[key] = value
        }
        fun get(key: Any): String? = map[key]
    }

    private fun buildWordRelsXml(
        imageRels: List<Pair<String, String>>,
        hasHeader: Boolean = false,
        hasFooter: Boolean = false
    ): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        sb.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n")
        sb.append("  <Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>\n")
        if (hasHeader) {
            sb.append("  <Relationship Id=\"rIdHeader1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/header\" Target=\"header1.xml\"/>\n")
        }
        if (hasFooter) {
            sb.append("  <Relationship Id=\"rIdFooter1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer\" Target=\"footer1.xml\"/>\n")
        }
        for ((rId, target) in imageRels) {
            sb.append("  <Relationship Id=\"").append(rId)
                .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"")
                .append(target).append("\"/>\n")
        }
        sb.append("</Relationships>")
        return sb.toString()
    }

    private fun appendRunXml(sb: StringBuilder, run: DocxRunSpec) {
        val szHalfPt = (run.fontSizePt * 2f).roundToInt().coerceIn(12, 96)
        val fontEsc = escapeXml(run.fontName)
        // Strict ECMA-376 EG_RPrBase sequence: rFonts -> b/bCs -> i/iCs -> strike -> color -> sz/szCs -> u -> shd -> vertAlign
        sb.append("<w:r><w:rPr>")
        sb.append("<w:rFonts w:ascii=\"").append(fontEsc).append("\" w:hAnsi=\"").append(fontEsc).append("\"/>")
        if (run.isBold) sb.append("<w:b/><w:bCs/>")
        if (run.isItalic) sb.append("<w:i/><w:iCs/>")
        if (run.isStrike) sb.append("<w:strike/>")
        if (!run.colorHex.isNullOrBlank()) {
            sb.append("<w:color w:val=\"").append(escapeXml(run.colorHex)).append("\"/>")
        }
        sb.append("<w:sz w:val=\"").append(szHalfPt).append("\"/><w:szCs w:val=\"").append(szHalfPt).append("\"/>")
        if (run.isUnderline) sb.append("<w:u w:val=\"single\"/>")
        if (!run.shdFillHex.isNullOrBlank()) {
            sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"").append(escapeXml(run.shdFillHex)).append("\"/>")
        }
        if (run.vertAlign == "superscript" || run.vertAlign == "subscript") {
            sb.append("<w:vertAlign w:val=\"").append(run.vertAlign).append("\"/>")
        }
        sb.append("</w:rPr>")
        sb.append("<w:t xml:space=\"preserve\">").append(escapeXml(run.text)).append("</w:t></w:r>")
    }

    private fun appendDrawingImageXml(
        sb: StringBuilder,
        rId: String,
        drawWPt: Float,
        drawHPt: Float,
        alignment: String,
        id: Int
    ) {
        val cxEmu = (drawWPt * 12700f).toLong().coerceAtLeast(127000L)
        val cyEmu = (drawHPt * 12700f).toLong().coerceAtLeast(127000L)
        // Strict ECMA-376 CT_PPr sequence: spacing -> jc
        sb.append("    <w:p>\n")
        sb.append("      <w:pPr><w:spacing w:before=\"0\" w:after=\"60\"/>")
        if (alignment != "left") {
            sb.append("<w:jc w:val=\"").append(alignment).append("\"/>")
        }
        sb.append("</w:pPr>\n")
        sb.append("      <w:r>\n")
        sb.append("        <w:drawing>\n")
        sb.append("          <wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">\n")
        sb.append("            <wp:extent cx=\"").append(cxEmu).append("\" cy=\"").append(cyEmu).append("\"/>\n")
        sb.append("            <wp:docPr id=\"").append(id).append("\" name=\"Image").append(id).append("\"/>\n")
        sb.append("            <a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">\n")
        sb.append("              <pic:pic>\n")
        sb.append("                <pic:nvPicPr><pic:cNvPr id=\"").append(id).append("\" name=\"img_").append(id).append(".jpg\"/><pic:cNvPicPr/></pic:nvPicPr>\n")
        sb.append("                <pic:blipFill><a:blip r:embed=\"").append(rId).append("\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>\n")
        sb.append("                <pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"").append(cxEmu).append("\" cy=\"").append(cyEmu).append("\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr>\n")
        sb.append("              </pic:pic>\n")
        sb.append("            </a:graphicData></a:graphic>\n")
        sb.append("          </wp:inline>\n")
        sb.append("        </w:drawing>\n")
        sb.append("      </w:r>\n")
        sb.append("    </w:p>\n")
    }

    private fun buildDocumentXml(
        pages: List<StructuredDocxPage>,
        pageWidthPt: Float,
        pageHeightPt: Float,
        relIdsByBlock: IdentityHashMapWrapper,
        margins: DocxPageMargins = DocxPageMargins(),
        hasHeader: Boolean = false,
        hasFooter: Boolean = false
    ): String {
        val pgWTwips = (pageWidthPt * 20f).toInt().coerceIn(7200, 24000)
        val pgHTwips = (pageHeightPt * 20f).toInt().coerceIn(9600, 32000)
        val printablePt = (pageWidthPt - (margins.leftTwips + margins.rightTwips) / 20f).coerceAtLeast(240f)

        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        sb.append(
            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
                "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" " +
                "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" " +
                "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
                "xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">\n"
        )
        sb.append("  <w:body>\n")

        // Stitch continuous prose across PDF page boundaries and avoid artificial hard page breaks
        // that cause 80%-blank spillover pages when Word's line metrics wrap slightly differently!
        val normalizedPages = stitchContinuousProseAcrossPages(pages)

        var docPrId = 1
        for ((pIdx, page) in normalizedPages.withIndex()) {
            val prevIsImagePage = pIdx > 0 && normalizedPages[pIdx - 1].blocks.any { it is DocxPageBlock.PageImage }
            val currIsImagePage = page.blocks.any { it is DocxPageBlock.PageImage }
            if (pIdx > 0 && (prevIsImagePage || currIsImagePage)) {
                sb.append("    <w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>\n")
            }

            if (page.blocks.isEmpty()) {
                if (normalizedPages.size == 1) {
                    sb.append("    <w:p><w:r><w:t></w:t></w:r></w:p>\n")
                }
                continue
            }

            for (blk in page.blocks) {
                when (blk) {
                    is DocxPageBlock.Heading -> {
                        val styleId = if (blk.level == 1) "Heading1" else "Heading2"
                        val szHalfPt = if (blk.level == 1) 30 else 26
                        val fontEsc = escapeXml(blk.fontName)
                        // Strict ECMA-376 CT_PPr: pStyle -> spacing -> jc; EG_RPrBase: rFonts -> b -> color -> sz
                        sb.append("    <w:p>\n")
                        sb.append("      <w:pPr><w:pStyle w:val=\"").append(styleId).append("\"/><w:spacing w:before=\"120\" w:after=\"80\"/>")
                        if (blk.alignment != "left") {
                            sb.append("<w:jc w:val=\"").append(blk.alignment).append("\"/>")
                        }
                        sb.append("</w:pPr>\n")
                        sb.append("      <w:r>\n")
                        sb.append("        <w:rPr><w:rFonts w:ascii=\"").append(fontEsc).append("\" w:hAnsi=\"").append(fontEsc)
                            .append("\"/><w:b/><w:bCs/>")
                        if (!blk.colorHex.isNullOrBlank()) {
                            sb.append("<w:color w:val=\"").append(escapeXml(blk.colorHex)).append("\"/>")
                        }
                        sb.append("<w:sz w:val=\"").append(szHalfPt).append("\"/><w:szCs w:val=\"").append(szHalfPt).append("\"/>")
                        if (blk.isUnderline) {
                            sb.append("<w:u w:val=\"single\"/>")
                        }
                        sb.append("</w:rPr>\n")
                        sb.append("        <w:t xml:space=\"preserve\">").append(escapeXml(blk.text)).append("</w:t>\n")
                        sb.append("      </w:r>\n")
                        sb.append("    </w:p>\n")
                    }

                    is DocxPageBlock.Paragraph -> {
                        // Strict ECMA-376 CT_PPr: pBdr -> shd -> spacing -> ind -> jc
                        sb.append("    <w:p>\n")
                        sb.append("      <w:pPr>")
                        if (blk.hasBottomRule || !blk.leftBorderColorHex.isNullOrBlank()) {
                            sb.append("<w:pBdr>")
                            if (!blk.leftBorderColorHex.isNullOrBlank()) {
                                sb.append("<w:left w:val=\"single\" w:sz=\"18\" w:space=\"8\" w:color=\"")
                                    .append(escapeXml(blk.leftBorderColorHex)).append("\"/>")
                            }
                            if (blk.hasBottomRule) {
                                sb.append("<w:bottom w:val=\"single\" w:sz=\"8\" w:space=\"4\" w:color=\"334155\"/>")
                            }
                            sb.append("</w:pBdr>")
                        }
                        if (!blk.shadingFillHex.isNullOrBlank()) {
                            sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"")
                                .append(escapeXml(blk.shadingFillHex)).append("\"/>")
                        }
                        sb.append("<w:spacing w:after=\"60\"/>")
                        if (!blk.leftBorderColorHex.isNullOrBlank()) {
                            sb.append("<w:ind w:left=\"180\"/>")
                        }
                        if (blk.alignment != "left") {
                            sb.append("<w:jc w:val=\"").append(blk.alignment).append("\"/>")
                        }
                        sb.append("</w:pPr>\n      ")
                        if (blk.runs.isNotEmpty()) {
                            for (run in blk.runs) appendRunXml(sb, run)
                        } else {
                            appendRunXml(
                                sb,
                                DocxRunSpec(
                                    text = blk.text,
                                    isBold = blk.isBold,
                                    isItalic = blk.isItalic,
                                    fontSizePt = blk.fontSizePt,
                                    fontName = blk.fontName
                                )
                            )
                        }
                        sb.append("\n    </w:p>\n")
                    }

                    is DocxPageBlock.Table -> {
                        val logicalColCount = max(
                            blk.colWidthsTwips.size,
                            blk.styledCells.maxOfOrNull { r -> r.sumOf { it.gridSpan.coerceAtLeast(1) } }
                                ?: blk.rows.maxOfOrNull { it.size } ?: 1
                        ).coerceAtLeast(1)
                        val printableTwips = (printablePt * 20f).toInt()
                        val defaultColTwips = (printableTwips / logicalColCount).coerceAtLeast(480)
                        val colTwipsList = if (blk.colWidthsTwips.size == logicalColCount) {
                            blk.colWidthsTwips
                        } else {
                            List(logicalColCount) { defaultColTwips }
                        }
                        val totalTableTwips = colTwipsList.sum().coerceAtLeast(1200)
                        val topBottomVal = if (blk.hasVisibleBorders) "single" else "none"
                        val vertVal = if (blk.hasVisibleBorders && !blk.apaHorizontalOnly) "single" else "none"
                        val insideHVal = if (blk.hasVisibleBorders && !blk.apaHorizontalOnly) "single" else "none"

                        sb.append("    <w:tbl>\n")
                        sb.append("      <w:tblPr>\n")
                        if (blk.hasVisibleBorders && !blk.apaHorizontalOnly) {
                            sb.append("        <w:tblStyle w:val=\"TableGrid\"/>\n")
                        }
                        sb.append("        <w:tblW w:w=\"").append(totalTableTwips).append("\" w:type=\"dxa\"/>\n")
                        sb.append("        <w:tblBorders>\n")
                        sb.append("          <w:top w:val=\"").append(topBottomVal).append("\" w:sz=\"").append(if (blk.apaHorizontalOnly) "8" else "4").append("\" w:color=\"334155\"/>\n")
                        sb.append("          <w:left w:val=\"").append(vertVal).append("\" w:sz=\"4\" w:color=\"334155\"/>\n")
                        sb.append("          <w:bottom w:val=\"").append(topBottomVal).append("\" w:sz=\"").append(if (blk.apaHorizontalOnly) "8" else "4").append("\" w:color=\"334155\"/>\n")
                        sb.append("          <w:right w:val=\"").append(vertVal).append("\" w:sz=\"4\" w:color=\"334155\"/>\n")
                        sb.append("          <w:insideH w:val=\"").append(insideHVal).append("\" w:sz=\"4\" w:color=\"94A3B8\"/>\n")
                        sb.append("          <w:insideV w:val=\"").append(vertVal).append("\" w:sz=\"4\" w:color=\"94A3B8\"/>\n")
                        sb.append("        </w:tblBorders>\n")
                        sb.append("      </w:tblPr>\n")
                        sb.append("      <w:tblGrid>\n")
                        for (wTwip in colTwipsList) {
                            sb.append("        <w:gridCol w:w=\"").append(wTwip).append("\"/>\n")
                        }
                        sb.append("      </w:tblGrid>\n")

                        for (rIdx in blk.rows.indices) {
                            val rowCells = blk.styledCells.getOrNull(rIdx)
                                ?: blk.rows[rIdx].map { DocxTableCellSpec(it, isBold = rIdx == 0 && blk.hasVisibleBorders) }
                            sb.append("      <w:tr>\n")
                            var colCursor = 0
                            for (cell in rowCells) {
                                if (colCursor >= logicalColCount) break
                                val span = cell.gridSpan.coerceIn(1, logicalColCount - colCursor)
                                val cellTwip = (colCursor until (colCursor + span)).sumOf { colTwipsList[it] }
                                sb.append("        <w:tc>\n")
                                sb.append("          <w:tcPr><w:tcW w:w=\"").append(cellTwip).append("\" w:type=\"dxa\"/>")
                                if (span > 1) {
                                    sb.append("<w:gridSpan w:val=\"").append(span).append("\"/>")
                                }
                                when (cell.vMerge) {
                                    "restart" -> sb.append("<w:vMerge w:val=\"restart\"/>")
                                    "continue" -> sb.append("<w:vMerge/>")
                                }
                                if (blk.apaHorizontalOnly && rIdx == 0) {
                                    sb.append("<w:tcBorders><w:bottom w:val=\"single\" w:sz=\"6\" w:color=\"334155\"/></w:tcBorders>")
                                }
                                if (!cell.fillHex.isNullOrBlank()) {
                                    sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"").append(escapeXml(cell.fillHex)).append("\"/>")
                                }
                                sb.append("</w:tcPr>\n")
                                sb.append("          <w:p><w:pPr><w:spacing w:after=\"40\"/>")
                                if (cell.alignment != "left") {
                                    sb.append("<w:jc w:val=\"").append(cell.alignment).append("\"/>")
                                }
                                sb.append("</w:pPr>")
                                if (cell.vMerge == "continue") {
                                    sb.append("<w:r><w:t></w:t></w:r>")
                                } else if (cell.runs.isNotEmpty()) {
                                    for (run in cell.runs) appendRunXml(sb, run)
                                } else {
                                    appendRunXml(
                                        sb,
                                        DocxRunSpec(
                                            text = cell.text,
                                            isBold = cell.isBold,
                                            isItalic = cell.isItalic,
                                            isUnderline = cell.isUnderline,
                                            fontSizePt = cell.fontSizePt
                                        )
                                    )
                                }
                                sb.append("</w:p>\n")
                                sb.append("        </w:tc>\n")
                                colCursor += span
                            }
                            while (colCursor < logicalColCount) {
                                val padTwip = colTwipsList[colCursor]
                                sb.append("        <w:tc><w:tcPr><w:tcW w:w=\"").append(padTwip).append("\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc>\n")
                                colCursor++
                            }
                            sb.append("      </w:tr>\n")
                        }
                        sb.append("    </w:tbl>\n")
                    }

                    is DocxPageBlock.InlineImage -> {
                        val rId = relIdsByBlock.get(blk) ?: continue
                        val maxHPt = (pageHeightPt * 0.65f).coerceAtLeast(180f)
                        val srcW = blk.widthPt.coerceAtLeast(12f)
                        val srcH = blk.heightPt.coerceAtLeast(12f)
                        val uniformScale = minOf(1f, printablePt / srcW, maxHPt / srcH)
                        appendDrawingImageXml(
                            sb = sb,
                            rId = rId,
                            drawWPt = srcW * uniformScale,
                            drawHPt = srcH * uniformScale,
                            alignment = blk.alignment,
                            id = docPrId++
                        )
                    }

                    is DocxPageBlock.PageImage -> {
                        val rId = relIdsByBlock.get(blk) ?: continue
                        val maxHPt = (pageHeightPt - 120f).coerceAtLeast(300f)
                        val srcW = blk.widthPt.coerceAtLeast(1f)
                        val srcH = blk.heightPt.coerceAtLeast(1f)
                        val uniformScale = minOf(printablePt / srcW, maxHPt / srcH)
                        appendDrawingImageXml(
                            sb = sb,
                            rId = rId,
                            drawWPt = (srcW * uniformScale).coerceAtLeast(100f),
                            drawHPt = (srcH * uniformScale).coerceAtLeast(100f),
                            alignment = "center",
                            id = docPrId++
                        )
                    }
                }
            }
        }

        sb.append("    <w:sectPr>\n")
        if (hasHeader) {
            sb.append("      <w:headerReference w:type=\"default\" r:id=\"rIdHeader1\"/>\n")
        }
        if (hasFooter) {
            sb.append("      <w:footerReference w:type=\"default\" r:id=\"rIdFooter1\"/>\n")
        }
        val orientAttr = if (pgWTwips > pgHTwips) """ w:orient="landscape"""" else ""
        sb.append("      <w:pgSz w:w=\"").append(pgWTwips).append("\" w:h=\"").append(pgHTwips).append("\"").append(orientAttr).append("/>\n")
        sb.append("      <w:pgMar w:top=\"").append(margins.topTwips)
            .append("\" w:right=\"").append(margins.rightTwips)
            .append("\" w:bottom=\"").append(margins.bottomTwips)
            .append("\" w:left=\"").append(margins.leftTwips)
            .append("\" w:header=\"").append(margins.headerTwips)
            .append("\" w:footer=\"").append(margins.footerTwips)
            .append("\" w:gutter=\"0\"/>\n")
        sb.append("    </w:sectPr>\n")
        sb.append("  </w:body>\n")
        sb.append("</w:document>")
        return sb.toString()
    }

    private fun stitchContinuousProseAcrossPages(pages: List<StructuredDocxPage>): List<StructuredDocxPage> {
        if (pages.size < 2) return pages
        val mutableBlocksByPage = pages.map { it.blocks.toMutableList() }
        val terminalChars = setOf('.', '?', '!', ':', '”', '"', ')', ']')

        for (i in 0 until mutableBlocksByPage.lastIndex) {
            val curBlocks = mutableBlocksByPage[i]
            val nextBlocks = mutableBlocksByPage[i + 1]
            if (curBlocks.isEmpty() || nextBlocks.isEmpty()) continue
            val lastBlk = curBlocks.last()
            val firstNext = nextBlocks.first()
            if (lastBlk is DocxPageBlock.Paragraph && firstNext is DocxPageBlock.Paragraph &&
                !lastBlk.hasBottomRule && lastBlk.alignment != "center" && firstNext.alignment != "center"
            ) {
                val trimmedLast = lastBlk.text.trimEnd()
                val trimmedFirst = firstNext.text.trimStart()
                val continuesSentence = trimmedLast.isNotEmpty() && trimmedFirst.isNotEmpty() &&
                    (trimmedLast.last() !in terminalChars || trimmedFirst.first().isLowerCase())
                if (continuesSentence) {
                    val dehyphen = trimmedLast.endsWith("-") && trimmedFirst.first().isLowerCase()
                    val joinedText = if (dehyphen) {
                        trimmedLast.dropLast(1) + trimmedFirst
                    } else {
                        "$trimmedLast $trimmedFirst"
                    }
                    val joinedRuns = if (lastBlk.runs.isNotEmpty() && firstNext.runs.isNotEmpty()) {
                        val r1 = if (dehyphen) {
                            val tail = lastBlk.runs.last()
                            lastBlk.runs.dropLast(1) + tail.copy(text = tail.text.trimEnd().removeSuffix("-"))
                        } else lastBlk.runs
                        val r2 = if (dehyphen) {
                            firstNext.runs
                        } else {
                            listOf(firstNext.runs.first().copy(text = " ${firstNext.runs.first().text}")) + firstNext.runs.drop(1)
                        }
                        coalesceIdenticalRuns(r1 + r2)
                    } else emptyList()
                    val mergedAlign = if (lastBlk.alignment == "both" || firstNext.alignment == "both") "both" else lastBlk.alignment
                    curBlocks[curBlocks.lastIndex] = lastBlk.copy(
                        text = joinedText,
                        alignment = mergedAlign,
                        runs = joinedRuns
                    )
                    nextBlocks.removeAt(0)
                }
            }
        }
        return pages.mapIndexed { idx, p -> p.copy(blocks = mutableBlocksByPage[idx]) }
    }

    private fun coalesceIdenticalRuns(runs: List<DocxRunSpec>): List<DocxRunSpec> {
        if (runs.size <= 1) return runs.toList()
        val result = ArrayList<DocxRunSpec>(runs.size)
        for (run in runs) {
            if (run.text.isEmpty()) continue
            val prev = result.lastOrNull()
            if (prev != null &&
                prev.isBold == run.isBold &&
                prev.isItalic == run.isItalic &&
                prev.isUnderline == run.isUnderline &&
                prev.isStrike == run.isStrike &&
                abs(prev.fontSizePt - run.fontSizePt) <= 0.25f &&
                prev.fontName == run.fontName &&
                prev.colorHex == run.colorHex &&
                prev.shdFillHex == run.shdFillHex &&
                prev.vertAlign == run.vertAlign
            ) {
                result[result.lastIndex] = prev.copy(text = prev.text + run.text)
            } else {
                result.add(run)
            }
        }
        return result
    }

    internal fun escapeXml(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            i += Character.charCount(cp)
            val validXmlChar = (cp == 0x9 || cp == 0xA || cp == 0xD ||
                (cp in 0x20..0xD7FF) || (cp in 0xE000..0xFFFD) || (cp in 0x10000..0x10FFFF))
            if (!validXmlChar) continue
            when (cp) {
                '&'.code -> sb.append("&amp;")
                '<'.code -> sb.append("&lt;")
                '>'.code -> sb.append("&gt;")
                '"'.code -> sb.append("&quot;")
                '\''.code -> sb.append("&apos;")
                else -> sb.appendCodePoint(cp)
            }
        }
        return sb.toString()
    }

    private const val CONTENT_TYPES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Default Extension="jpg" ContentType="image/jpeg"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

    private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

    private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:docDefaults>
    <w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri"/><w:sz w:val="22"/></w:rPr></w:rPrDefault>
    <w:pPrDefault><w:pPr><w:spacing w:after="60" w:line="244" w:lineRule="auto"/></w:pPr></w:pPrDefault>
  </w:docDefaults>
  <w:style w:type="paragraph" w:styleId="Normal" w:default="1">
    <w:name w:val="Normal"/>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading1">
    <w:name w:val="heading 1"/>
    <w:basedOn w:val="Normal"/>
    <w:rPr><w:b/><w:sz w:val="30"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading2">
    <w:name w:val="heading 2"/>
    <w:basedOn w:val="Normal"/>
    <w:rPr><w:b/><w:sz w:val="26"/></w:rPr>
  </w:style>
  <w:style w:type="table" w:styleId="TableGrid">
    <w:name w:val="Table Grid"/>
    <w:tblPr>
      <w:tblBorders>
        <w:top w:val="single" w:sz="4" w:color="334155"/>
        <w:left w:val="single" w:sz="4" w:color="334155"/>
        <w:bottom w:val="single" w:sz="4" w:color="334155"/>
        <w:right w:val="single" w:sz="4" w:color="334155"/>
        <w:insideH w:val="single" w:sz="4" w:color="94A3B8"/>
        <w:insideV w:val="single" w:sz="4" w:color="94A3B8"/>
      </w:tblBorders>
    </w:tblPr>
  </w:style>
</w:styles>"""
}
