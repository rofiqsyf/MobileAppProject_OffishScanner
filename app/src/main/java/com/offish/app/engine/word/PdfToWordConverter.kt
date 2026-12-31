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
    val fontSizePt: Float = 11f,
    val fontName: String = "Calibri",
    val colorHex: String? = null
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
        val runs: List<DocxRunSpec> = emptyList()
    ) : DocxPageBlock()

    data class Table(
        val rows: List<List<String>>,
        val styledCells: List<List<DocxTableCellSpec>> = rows.map { r -> r.map { DocxTableCellSpec(it) } },
        val colWidthsTwips: List<Int> = emptyList(),
        val hasVisibleBorders: Boolean = true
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

internal data class StructuredDocxPage(
    val pageIndex: Int,
    val widthPt: Float,
    val heightPt: Float,
    val blocks: List<DocxPageBlock>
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
        onProgress: ((progressPercent: Int) -> Unit)? = null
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
                                lines = nativePage.lines,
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
                                val blocks = buildBlocksFromOcrLines(ocrLines, bitmap.width.toFloat(), pw.toFloat())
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
            pageHeightPt = firstPage.heightPt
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
                                fontSizePt = r.fontSize,
                                fontName = r.fontName ?: item.fontName ?: "Calibri",
                                colorHex = r.colorHex
                            )
                        }
                    } else {
                        listOf(
                            DocxRunSpec(
                                text = item.text,
                                isBold = item.isBold,
                                isItalic = item.isItalic,
                                isUnderline = item.isUnderline,
                                fontSizePt = item.fontSize,
                                fontName = item.fontName ?: "Calibri",
                                colorHex = item.colorHex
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

    private data class BandToken(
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
        var pendingParaBold = false
        var pendingParaItalic = false
        var pendingParaFont = "Calibri"
        var pendingParaSize = bodyFontSize

        val horizRules = vectorLines.filter { it.isHorizontal }
        val vertRules = vectorLines.filter { it.isVertical }

        // Pre-discover closed vector lattice bounding boxes on this page (Tabula Lattice regions)
        val latticeRegions = discoverLatticeBoxes(horizRules, vertRules)

        var imgCursor = 0
        fun emitImagesAbove(currentY: Float) {
            while (imgCursor < inlineImages.size && inlineImages[imgCursor].y >= currentY) {
                val img = inlineImages[imgCursor++]
                val midX = img.x + img.widthPt * 0.5f
                val align = when {
                    abs(midX - coordinateWidth * 0.5f) <= coordinateWidth * 0.14f -> "center"
                    img.x > coordinateWidth * 0.55f -> "right"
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
                    latticeRegions.none { y in (it.minY - 4f)..(it.maxY + 4f) }
            }
        }

        fun flushPara(withRule: Boolean = false) {
            if (pendingParaText.isNotEmpty()) {
                blocks.add(
                    DocxPageBlock.Paragraph(
                        text = pendingParaText.toString().trim(),
                        isBold = pendingParaBold,
                        isItalic = pendingParaItalic,
                        fontSizePt = pendingParaSize,
                        fontName = pendingParaFont,
                        hasBottomRule = withRule,
                        runs = pendingParaRuns.toList()
                    )
                )
                pendingParaText.setLength(0)
                pendingParaRuns.clear()
                pendingParaBold = false
                pendingParaItalic = false
            }
        }

        fun flushStreamTable() {
            if (pendingTableBands.isEmpty()) return
            blocks.add(
                reconstructProportionalStreamTable(
                    tableBands = pendingTableBands,
                    coordinateWidth = coordinateWidth,
                    printablePt = printablePt,
                    horizRules = horizRules,
                    vertRules = vertRules,
                    filledRects = filledRects
                )
            )
            pendingTableBands.clear()
        }

        for (band in bands) {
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
            val midX = (tok.left + tok.right) * 0.5f
            val isCentered = abs(midX - coordinateWidth * 0.5f) <= coordinateWidth * 0.12f &&
                tok.left > coordinateWidth * 0.16f && txt.length < 75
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

            if (isCentered) {
                flushPara()
                blocks.add(
                    DocxPageBlock.Paragraph(
                        text = txt,
                        alignment = "center",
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
                pendingParaBold = tok.isBold
                pendingParaItalic = tok.isItalic
                pendingParaFont = tok.fontName
                pendingParaSize = tok.fontSize
            } else {
                val lastChar = pendingParaText.last()
                val endsSentence = lastChar == '.' || lastChar == '?' || lastChar == '!' || lastChar == ':'
                val fontJump = abs(pendingParaSize - tok.fontSize) > 1.2f
                if (endsSentence || fontJump) {
                    flushPara()
                    pendingParaText.append(txt)
                    pendingParaRuns.addAll(tok.runs)
                    pendingParaBold = tok.isBold
                    pendingParaItalic = tok.isItalic
                    pendingParaFont = tok.fontName
                    pendingParaSize = tok.fontSize
                } else {
                    pendingParaText.append(' ').append(txt)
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
        filledRects: List<ExtractedPdfFilledRect>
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

        val plainRows = mutableListOf<List<String>>()
        val styledRows = mutableListOf<List<DocxTableCellSpec>>()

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
        val showBorders = hasVectorGrid || (tableBands.size >= 2 && !looksLikeTwoColumnProseOrForm)

        return DocxPageBlock.Table(
            rows = plainRows,
            styledCells = styledRows,
            colWidthsTwips = colWidthsTwips,
            hasVisibleBorders = showBorders
        )
    }

    private fun medianFloat(values: List<Float>): Float {
        if (values.isEmpty()) return 11f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2f else sorted[mid]
    }

    // ==================== OPENXML .DOCX PACKAGE BUILDER ====================

    internal fun buildDocxBytesFromPages(
        pages: List<StructuredDocxPage>,
        pageWidthPt: Float = 595f,
        pageHeightPt: Float = 842f
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val mediaEntries = mutableListOf<Pair<String, ByteArray>>()
        val imageRelMappings = mutableListOf<Pair<String, String>>()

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
            zos.write(CONTENT_TYPES_XML.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("_rels/.rels"))
            zos.write(ROOT_RELS_XML.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("word/_rels/document.xml.rels"))
            zos.write(buildWordRelsXml(imageRelMappings).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("word/styles.xml"))
            zos.write(STYLES_XML.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            for ((path, bytes) in mediaEntries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }

            val docXml = buildDocumentXml(pages, pageWidthPt, pageHeightPt, relIdsByBlock)
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(docXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    private class IdentityHashMapWrapper {
        private val map = java.util.IdentityHashMap<Any, String>()
        fun put(key: Any, value: String) {
            map[key] = value
        }
        fun get(key: Any): String? = map[key]
    }

    private fun buildWordRelsXml(imageRels: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        sb.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n")
        sb.append("  <Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>\n")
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
        // Strict ECMA-376 EG_RPrBase sequence: rFonts -> b/bCs -> i/iCs -> color -> sz/szCs -> u
        sb.append("<w:r><w:rPr>")
        sb.append("<w:rFonts w:ascii=\"").append(fontEsc).append("\" w:hAnsi=\"").append(fontEsc).append("\"/>")
        if (run.isBold) sb.append("<w:b/><w:bCs/>")
        if (run.isItalic) sb.append("<w:i/><w:iCs/>")
        if (!run.colorHex.isNullOrBlank()) {
            sb.append("<w:color w:val=\"").append(escapeXml(run.colorHex)).append("\"/>")
        }
        sb.append("<w:sz w:val=\"").append(szHalfPt).append("\"/><w:szCs w:val=\"").append(szHalfPt).append("\"/>")
        if (run.isUnderline) sb.append("<w:u w:val=\"single\"/>")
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
        relIdsByBlock: IdentityHashMapWrapper
    ): String {
        val pgWTwips = (pageWidthPt * 20f).toInt().coerceIn(7200, 24000)
        val pgHTwips = (pageHeightPt * 20f).toInt().coerceIn(9600, 32000)
        val printablePt = (pageWidthPt - 108f).coerceAtLeast(240f)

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

        var docPrId = 1
        for ((pIdx, page) in pages.withIndex()) {
            if (pIdx > 0) {
                sb.append("    <w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>\n")
            }

            if (page.blocks.isEmpty()) {
                sb.append("    <w:p><w:r><w:t></w:t></w:r></w:p>\n")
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
                        // Strict ECMA-376 CT_PPr: pBdr -> spacing -> jc
                        sb.append("    <w:p>\n")
                        sb.append("      <w:pPr>")
                        if (blk.hasBottomRule) {
                            sb.append("<w:pBdr><w:bottom w:val=\"single\" w:sz=\"8\" w:space=\"4\" w:color=\"334155\"/></w:pBdr>")
                        }
                        sb.append("<w:spacing w:after=\"100\"/>")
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
                        val bdrVal = if (blk.hasVisibleBorders) "single" else "none"

                        sb.append("    <w:tbl>\n")
                        sb.append("      <w:tblPr>\n")
                        if (blk.hasVisibleBorders) {
                            sb.append("        <w:tblStyle w:val=\"TableGrid\"/>\n")
                        }
                        sb.append("        <w:tblW w:w=\"").append(totalTableTwips).append("\" w:type=\"dxa\"/>\n")
                        sb.append("        <w:tblBorders>\n")
                        sb.append("          <w:top w:val=\"").append(bdrVal).append("\" w:sz=\"4\" w:color=\"334155\"/>\n")
                        sb.append("          <w:left w:val=\"").append(bdrVal).append("\" w:sz=\"4\" w:color=\"334155\"/>\n")
                        sb.append("          <w:bottom w:val=\"").append(bdrVal).append("\" w:sz=\"4\" w:color=\"334155\"/>\n")
                        sb.append("          <w:right w:val=\"").append(bdrVal).append("\" w:sz=\"4\" w:color=\"334155\"/>\n")
                        sb.append("          <w:insideH w:val=\"").append(bdrVal).append("\" w:sz=\"4\" w:color=\"94A3B8\"/>\n")
                        sb.append("          <w:insideV w:val=\"").append(bdrVal).append("\" w:sz=\"4\" w:color=\"94A3B8\"/>\n")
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
        sb.append("      <w:pgSz w:w=\"").append(pgWTwips).append("\" w:h=\"").append(pgHTwips).append("\"/>\n")
        sb.append("      <w:pgMar w:top=\"").append(DOCX_PAGE_MARGIN_DXA)
            .append("\" w:right=\"").append(DOCX_PAGE_MARGIN_DXA)
            .append("\" w:bottom=\"").append(DOCX_PAGE_MARGIN_DXA)
            .append("\" w:left=\"").append(DOCX_PAGE_MARGIN_DXA).append("\"/>\n")
        sb.append("    </w:sectPr>\n")
        sb.append("  </w:body>\n")
        sb.append("</w:document>")
        return sb.toString()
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
    <w:pPrDefault><w:pPr><w:spacing w:after="100" w:line="264" w:lineRule="auto"/></w:pPr></w:pPrDefault>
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
