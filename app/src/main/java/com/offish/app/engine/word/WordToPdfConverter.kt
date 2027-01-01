package com.offish.app.engine.word

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.offish.app.domain.model.PdfPageSize
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.StringReader
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.math.max

data class ConversionWarning(
    val type: String,
    val message: String
)

data class WordToPdfResult(
    val outputFile: File,
    val pageCount: Int,
    val warnings: List<ConversionWarning>
)

object WordToPdfConverter {

    private const val COLOR_BLACK = 0xFF000000.toInt()
    private const val COLOR_GRAY_BORDER = 0xFF94A3B8.toInt()
    private const val TWIPS_TO_PT = 1f / 20f

    /**
     * Converts a Word document (.docx or legacy .doc) to PDF offline with high fidelity.
     * Preserves table column grids, merged columns (gridSpan) & merged rows (vMerge),
     * per-edge borders & shading, symbols (<w:sym>, Wingdings, Symbol, math <m:t>, PUA),
     * numbering/bullets, headers/footers, embedded images, and text formatting.
     */
    @JvmOverloads
    fun convertDocxToPdf(
        docxFile: File,
        outputPdfFile: File,
        onProgress: ((progressPercent: Int) -> Unit)? = null,
        context: Context? = null
    ): WordToPdfResult {
        val fileName = docxFile.name.lowercase(Locale.US)
        val isZip = isZipFile(docxFile)
        if (fileName.endsWith(".doc") && !isZip) {
            return convertLegacyDocToPdf(docxFile, outputPdfFile, onProgress)
        }

        if (context != null) {
            DocxFontResolver.init(context)
        }
        // Native layout engine (when its library is bundled): exact pagination, margins, headers/footers
        if (isZip) {
            val nativePages = WordcraftNative.convertDocxToPdf(docxFile, outputPdfFile)
            if (nativePages != null) {
                return WordToPdfResult(
                    outputFile = outputPdfFile,
                    pageCount = nativePages,
                    warnings = emptyList()
                )
            }
        }

        // Primary high-fidelity path: Offline Chromium WebView + docx-preview + metric fonts
        if (context != null && isZip) {
            val webResult = WebViewDocxToPdfEngine.convertBlocking(
                context = context,
                docxFile = docxFile,
                outputPdfFile = outputPdfFile,
                onProgress = onProgress
            )
            if (webResult != null && webResult.outputFile.exists() && webResult.pageCount > 0) {
                return webResult
            }
        }

        // Deterministic pure-Kotlin Canvas/OpenXML fallback
        return convertOpenXmlDocxToPdf(docxFile, outputPdfFile, onProgress)
    }

    private fun isZipFile(file: File): Boolean {
        return try {
            FileInputStream(file).use { stream ->
                val b1 = stream.read()
                val b2 = stream.read()
                b1 == 0x50 && b2 == 0x4B
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun convertOpenXmlDocxToPdf(
        docxFile: File,
        outputPdfFile: File,
        onProgress: ((progressPercent: Int) -> Unit)? = null
    ): WordToPdfResult {
        val warnings = mutableListOf<ConversionWarning>()

        var documentXml: String? = null
        var relsXml: String? = null
        var stylesXml: String? = null
        var numberingXml: String? = null
        var themeXml: String? = null
        val xmlEntries = mutableMapOf<String, String>()
        val mediaImages = mutableMapOf<String, Bitmap>()

        try {
            ZipFile(docxFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    when {
                        name == "word/document.xml" -> {
                            documentXml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                        }
                        name == "word/_rels/document.xml.rels" -> {
                            relsXml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                        }
                        name == "word/styles.xml" -> {
                            stylesXml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                        }
                        name == "word/numbering.xml" -> {
                            numberingXml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                        }
                        name == "word/theme/theme1.xml" -> {
                            themeXml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                        }
                        name.startsWith("word/header") || name.startsWith("word/footer") ||
                            name.startsWith("word/_rels/header") || name.startsWith("word/_rels/footer") -> {
                            try {
                                xmlEntries[name] = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                            } catch (_: Exception) { }
                        }
                        name.startsWith("word/media/") -> {
                            try {
                                val rawBytes = zip.getInputStream(entry).use { it.readBytes() }
                                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
                                if (opts.outWidth > 0 && opts.outHeight > 0) {
                                    val maxSide = maxOf(opts.outWidth, opts.outHeight)
                                    var sample = 1
                                    while (maxSide / (sample * 2) >= 1600 && sample < 16) sample *= 2
                                    opts.inSampleSize = sample
                                    opts.inJustDecodeBounds = false
                                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                                    val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
                                    if (bmp != null) {
                                        mediaImages[name] = bmp
                                    }
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            warnings.add(ConversionWarning("ZIP_ERROR", "Gagal membaca struktur berkas Word: ${e.message}"))
        }

        onProgress?.invoke(20)

        val themeColors = DocxMetadataParser.parseThemeColors(themeXml)
        val stylesBundle = DocxMetadataParser.parseStyles(stylesXml, themeColors)
        val numberingBundle = DocxMetadataParser.parseNumbering(numberingXml)
        val relsMap = parseRels(relsXml, baseDir = "word")

        val docXmlText = documentXml
        val docData = if (!docXmlText.isNullOrBlank()) {
            parseDocxXml(
                xml = docXmlText,
                relsMap = relsMap,
                stylesBundle = stylesBundle,
                numberingBundle = numberingBundle
            )
        } else {
            DocxData(
                elements = listOf(
                    DocxElement.Paragraph(
                        DocxParagraph(
                            runs = listOf(DocxRun("Dokumen Word tidak memiliki teks atau terproteksi.")),
                            spaceBefore = 10f,
                            spaceAfter = 10f
                        )
                    )
                ),
                pageWidthPt = PdfPageSize.A4.widthPt,
                pageHeightPt = PdfPageSize.A4.heightPt,
                marginPt = 54f,
                marginTopPt = 54f,
                marginBottomPt = 54f,
                marginLeftPt = 54f,
                marginRightPt = 54f
            )
        }

        // Parse primary default header and footer if referenced in document.xml
        val defaultHeaderElements = parseSectionPartElements(
            partTarget = docData.defaultHeaderTarget,
            xmlEntries = xmlEntries,
            stylesBundle = stylesBundle,
            numberingBundle = numberingBundle
        )
        val defaultFooterElements = parseSectionPartElements(
            partTarget = docData.defaultFooterTarget,
            xmlEntries = xmlEntries,
            stylesBundle = stylesBundle,
            numberingBundle = numberingBundle
        )

        onProgress?.invoke(45)

        val pageCount = try {
            renderDocxDataToPdf(
                docData = docData,
                headerElements = defaultHeaderElements,
                footerElements = defaultFooterElements,
                stylesBundle = stylesBundle,
                mediaImages = mediaImages,
                outputPdfFile = outputPdfFile
            )
        } finally {
            for (bmp in mediaImages.values) {
                if (!bmp.isRecycled) bmp.recycle()
            }
            mediaImages.clear()
        }

        onProgress?.invoke(100)
        return WordToPdfResult(outputPdfFile, pageCount, warnings)
    }

    private fun parseSectionPartElements(
        partTarget: String?,
        xmlEntries: Map<String, String>,
        stylesBundle: DocxStylesBundle,
        numberingBundle: DocxNumberingBundle
    ): List<DocxElement> {
        if (partTarget.isNullOrBlank()) return emptyList()
        val xml = xmlEntries[partTarget] ?: return emptyList()
        val fileName = partTarget.substringAfterLast('/')
        val relsPath = "word/_rels/$fileName.rels"
        val partRels = parseRels(xmlEntries[relsPath], baseDir = "word")
        return parseDocxXml(
            xml = xml,
            relsMap = partRels,
            stylesBundle = stylesBundle,
            numberingBundle = numberingBundle
        ).elements
    }

    private fun renderDocxDataToPdf(
        docData: DocxData,
        headerElements: List<DocxElement>,
        footerElements: List<DocxElement>,
        stylesBundle: DocxStylesBundle,
        mediaImages: Map<String, Bitmap>,
        outputPdfFile: File
    ): Int {
        val pdfDoc = PdfDocument()
        val pageWidth = docData.pageWidthPt.toInt().coerceAtLeast(360)
        val pageHeight = docData.pageHeightPt.toInt().coerceAtLeast(480)
        val marginLeft = docData.marginLeftPt.coerceIn(14f, 144f)
        val marginRight = docData.marginRightPt.coerceIn(14f, 144f)
        val printableWidth = (pageWidth - marginLeft - marginRight).coerceAtLeast(120f)

        val headerMarginTop = docData.headerDistancePt.coerceIn(12f, 96f)
        val footerMarginBottom = docData.footerDistancePt.coerceIn(12f, 96f)
        val headerContentHeight = if (headerElements.isNotEmpty()) {
            measureElementsHeight(headerElements, printableWidth, stylesBundle, mediaImages)
        } else 0f
        val footerContentHeight = if (footerElements.isNotEmpty()) {
            measureElementsHeight(footerElements, printableWidth, stylesBundle, mediaImages)
        } else 0f

        val effectiveMarginTop = if (headerElements.isNotEmpty()) {
            max(docData.marginTopPt.coerceIn(14f, 160f), headerMarginTop + headerContentHeight + 6f)
        } else {
            docData.marginTopPt.coerceIn(14f, 160f)
        }
        val effectiveMarginBottom = if (footerElements.isNotEmpty()) {
            max(docData.marginBottomPt.coerceIn(14f, 160f), footerMarginBottom + footerContentHeight + 6f)
        } else {
            docData.marginBottomPt.coerceIn(14f, 160f)
        }

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11f
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 0.75f
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        fun drawHeaderAndFooterOnCanvas(targetCanvas: Canvas, pNum: Int, totalPagesCount: Int) {
            if (headerElements.isNotEmpty()) {
                val resolvedHeader = resolveDynamicPageFields(headerElements, pNum, totalPagesCount)
                var hY = headerMarginTop
                for (hEl in resolvedHeader) {
                    hY = when (hEl) {
                        is DocxElement.Paragraph -> drawParagraphElement(
                            paragraph = hEl.paragraph,
                            startX = marginLeft,
                            maxWidth = printableWidth,
                            startY = hY,
                            pageBottomLimit = effectiveMarginTop,
                            pageTopReset = headerMarginTop,
                            mediaImages = mediaImages,
                            textPaint = textPaint,
                            borderPaint = borderPaint,
                            fillPaint = fillPaint,
                            getCanvas = { targetCanvas },
                            onPageBreakNeeded = { targetCanvas }
                        )
                        is DocxElement.Table -> drawTableElement(
                            table = hEl.table,
                            marginLeft = marginLeft,
                            printableWidth = printableWidth,
                            startY = hY,
                            pageBottomLimit = effectiveMarginTop,
                            pageTopReset = headerMarginTop,
                            stylesBundle = stylesBundle,
                            mediaImages = mediaImages,
                            textPaint = textPaint,
                            borderPaint = borderPaint,
                            fillPaint = fillPaint,
                            getCanvas = { targetCanvas },
                            onCheckNewPage = { },
                            onForceNewPage = { targetCanvas }
                        )
                        is DocxElement.PageBreak -> hY
                    }
                }
            }

            if (footerElements.isNotEmpty()) {
                val resolvedFooter = resolveDynamicPageFields(footerElements, pNum, totalPagesCount)
                var fY = (pageHeight - footerMarginBottom - footerContentHeight).coerceAtLeast(pageHeight - effectiveMarginBottom + 2f)
                for (fEl in resolvedFooter) {
                    fY = when (fEl) {
                        is DocxElement.Paragraph -> drawParagraphElement(
                            paragraph = fEl.paragraph,
                            startX = marginLeft,
                            maxWidth = printableWidth,
                            startY = fY,
                            pageBottomLimit = pageHeight.toFloat(),
                            pageTopReset = fY,
                            mediaImages = mediaImages,
                            textPaint = textPaint,
                            borderPaint = borderPaint,
                            fillPaint = fillPaint,
                            getCanvas = { targetCanvas },
                            onPageBreakNeeded = { targetCanvas }
                        )
                        is DocxElement.Table -> drawTableElement(
                            table = fEl.table,
                            marginLeft = marginLeft,
                            printableWidth = printableWidth,
                            startY = fY,
                            pageBottomLimit = pageHeight.toFloat(),
                            pageTopReset = fY,
                            stylesBundle = stylesBundle,
                            mediaImages = mediaImages,
                            textPaint = textPaint,
                            borderPaint = borderPaint,
                            fillPaint = fillPaint,
                            getCanvas = { targetCanvas },
                            onCheckNewPage = { },
                            onForceNewPage = { targetCanvas }
                        )
                        is DocxElement.PageBreak -> fY
                    }
                }
            }
        }

        // Helper that executes a full body layout pass; dryRun counts total pages safely without PdfDocument pages
        fun runBodyPass(dryRun: Boolean, knownTotalPages: Int): Int {
            var pageNum = 1
            var currentY = effectiveMarginTop
            val scratchBmp = if (dryRun) Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) else null
            var activePdfPage: PdfDocument.Page? = if (!dryRun) {
                pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            } else null
            var activeCanvas: Canvas = if (dryRun) Canvas(scratchBmp!!) else activePdfPage!!.canvas

            fun finishCurrentPageIfReal() {
                val pageToFinish = activePdfPage
                if (!dryRun && pageToFinish != null) {
                    drawHeaderAndFooterOnCanvas(activeCanvas, pageNum, knownTotalPages)
                    pdfDoc.finishPage(pageToFinish)
                    activePdfPage = null
                }
            }

            fun startNextPage() {
                finishCurrentPageIfReal()
                pageNum++
                currentY = effectiveMarginTop
                if (!dryRun) {
                    val nextPage = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                    activePdfPage = nextPage
                    activeCanvas = nextPage.canvas
                }
            }

            fun checkNewPage(neededHeight: Float) {
                if (currentY + neededHeight > pageHeight - effectiveMarginBottom && currentY > effectiveMarginTop + 1f) {
                    startNextPage()
                }
            }

            try {
                for (el in docData.elements) {
                    when (el) {
                        is DocxElement.PageBreak -> {
                            startNextPage()
                        }

                        is DocxElement.Paragraph -> {
                            val p = el.paragraph
                            if (p.hasPageBreakBefore && currentY > effectiveMarginTop + 1f) {
                                startNextPage()
                            }
                            currentY = drawParagraphElement(
                                paragraph = p,
                                startX = marginLeft,
                                maxWidth = printableWidth,
                                startY = currentY,
                                pageBottomLimit = pageHeight - effectiveMarginBottom,
                                pageTopReset = effectiveMarginTop,
                                mediaImages = mediaImages,
                                textPaint = textPaint,
                                borderPaint = borderPaint,
                                fillPaint = fillPaint,
                                getCanvas = { activeCanvas },
                                onPageBreakNeeded = {
                                    startNextPage()
                                    activeCanvas
                                }
                            )
                        }

                        is DocxElement.Table -> {
                            currentY = drawTableElement(
                                table = el.table,
                                marginLeft = marginLeft,
                                printableWidth = printableWidth,
                                startY = currentY,
                                pageBottomLimit = pageHeight - effectiveMarginBottom,
                                pageTopReset = effectiveMarginTop,
                                stylesBundle = stylesBundle,
                                mediaImages = mediaImages,
                                textPaint = textPaint,
                                borderPaint = borderPaint,
                                fillPaint = fillPaint,
                                getCanvas = { activeCanvas },
                                onCheckNewPage = { needed -> checkNewPage(needed) },
                                onForceNewPage = {
                                    startNextPage()
                                    activeCanvas
                                }
                            )
                        }
                    }
                }
                finishCurrentPageIfReal()
            } finally {
                if (scratchBmp != null && !scratchBmp.isRecycled) scratchBmp.recycle()
            }
            return pageNum
        }

        val needsTotalPageCount = (headerElements + footerElements).any { el ->
            when (el) {
                is DocxElement.Paragraph -> el.paragraph.runs.any { it.text.contains("{{NUMPAGES}}") }
                is DocxElement.Table -> el.table.rows.any { r -> r.cells.any { c -> c.paragraphs.any { p -> p.runs.any { it.text.contains("{{NUMPAGES}}") } } } }
                is DocxElement.PageBreak -> false
            }
        }

        return try {
            val expectedPages = if (needsTotalPageCount) runBodyPass(dryRun = true, knownTotalPages = 1) else 1
            val finalPageCount = runBodyPass(dryRun = false, knownTotalPages = expectedPages)
            outputPdfFile.parentFile?.mkdirs()
            FileOutputStream(outputPdfFile).use { out ->
                pdfDoc.writeTo(out)
            }
            finalPageCount
        } finally {
            pdfDoc.close()
        }
    }

    private fun resolveDynamicPageFields(
        elements: List<DocxElement>,
        pageNumber: Int,
        totalPages: Int
    ): List<DocxElement> {
        fun replaceRun(run: DocxRun): DocxRun {
            if (!run.text.contains("{{")) return run
            val updated = run.text
                .replace("{{PAGE}}", pageNumber.toString())
                .replace("{{NUMPAGES}}", totalPages.toString())
            return run.copy(text = updated)
        }
        fun replaceParagraph(p: DocxParagraph): DocxParagraph {
            return p.copy(runs = p.runs.map(::replaceRun))
        }
        return elements.map { el ->
            when (el) {
                is DocxElement.Paragraph -> DocxElement.Paragraph(replaceParagraph(el.paragraph))
                is DocxElement.Table -> {
                    val updatedRows = el.table.rows.map { row ->
                        row.copy(cells = row.cells.map { cell ->
                            cell.copy(paragraphs = cell.paragraphs.map(::replaceParagraph))
                        })
                    }
                    DocxElement.Table(el.table.copy(rows = updatedRows))
                }
                is DocxElement.PageBreak -> el
            }
        }
    }

    private fun measureElementsHeight(
        elements: List<DocxElement>,
        maxWidth: Float,
        stylesBundle: DocxStylesBundle,
        mediaImages: Map<String, Bitmap>
    ): Float {
        var total = 0f
        for (el in elements) {
            when (el) {
                is DocxElement.Paragraph -> {
                    val p = el.paragraph
                    total += (p.spaceBefore ?: 0f)
                    val imgs = resolveParagraphImages(p, mediaImages)
                    for ((bmp, wPt, hPt) in imgs) {
                        var tw = wPt ?: bmp.width.toFloat()
                        var th = hPt ?: bmp.height.toFloat()
                        if (tw > maxWidth) {
                            th *= (maxWidth / tw)
                        }
                        total += th + 4f
                    }
                    if (p.runs.isNotEmpty()) {
                        val effectiveW = (maxWidth - (p.indentLeftPt ?: 0f)).coerceAtLeast(30f)
                        val lines = layoutRunsIntoLines(p.runs, effectiveW, p.lineSpacingMult)
                        for (line in lines) {
                            total += line.maxFontSize * p.lineSpacingMult
                        }
                    }
                    total += (p.spaceAfter ?: 2f)
                }
                is DocxElement.Table -> {
                    val resolved = resolveTableGrid(el.table, maxWidth, stylesBundle)
                    for (r in resolved.rows.indices) {
                        total += measureTableRowHeight(resolved, r, mediaImages)
                    }
                    total += 4f
                }
                is DocxElement.PageBreak -> Unit
            }
        }
        return total
    }

    private data class ResolvedBitmapRef(val bitmap: Bitmap, val widthPt: Float?, val heightPt: Float?)

    private fun resolveParagraphImages(
        p: DocxParagraph,
        mediaImages: Map<String, Bitmap>
    ): List<ResolvedBitmapRef> {
        val list = mutableListOf<ResolvedBitmapRef>()
        if (p.images.isNotEmpty()) {
            for (imgRef in p.images) {
                val bmp = mediaImages[imgRef.targetPath]
                if (bmp != null && !bmp.isRecycled) {
                    list.add(ResolvedBitmapRef(bmp, imgRef.widthPt, imgRef.heightPt))
                }
            }
        } else if (p.image != null && !p.image.isRecycled) {
            list.add(ResolvedBitmapRef(p.image, p.imageWidthPt, p.imageHeightPt))
        }
        return list
    }

    private fun drawParagraphElement(
        paragraph: DocxParagraph,
        startX: Float,
        maxWidth: Float,
        startY: Float,
        pageBottomLimit: Float,
        pageTopReset: Float,
        mediaImages: Map<String, Bitmap>,
        textPaint: Paint,
        borderPaint: Paint,
        fillPaint: Paint,
        getCanvas: () -> Canvas,
        onPageBreakNeeded: () -> Canvas
    ): Float {
        var curY = startY + (paragraph.spaceBefore ?: 2f)
        var canvas = getCanvas()

        val imgs = resolveParagraphImages(paragraph, mediaImages)
        for ((img, wPt, hPt) in imgs) {
            var targetW = wPt ?: img.width.toFloat()
            var targetH = hPt ?: img.height.toFloat()
            if (targetW > maxWidth && targetW > 0f) {
                val ratio = maxWidth / targetW
                targetW = maxWidth
                targetH *= ratio
            }
            if (curY + targetH + 6f > pageBottomLimit && curY > pageTopReset + 1f) {
                canvas = onPageBreakNeeded()
                curY = pageTopReset
            }
            val imgX = when (paragraph.alignment) {
                "center" -> startX + (maxWidth - targetW) / 2f
                "right" -> startX + maxWidth - targetW
                else -> startX
            }
            canvas.drawBitmap(img, null, RectF(imgX, curY, imgX + targetW, curY + targetH), null)
            curY += targetH + 6f
        }

        val leftIndent = (paragraph.indentLeftPt ?: 0f).coerceAtMost(maxWidth * 0.5f)
        val firstLineIndent = paragraph.firstLineIndentPt ?: 0f
        val effectiveWidth = (maxWidth - leftIndent).coerceAtLeast(24f)

        // Paragraph shading background (if any)
        if (paragraph.runs.isNotEmpty()) {
            val lines = layoutRunsIntoLines(paragraph.runs, effectiveWidth, paragraph.lineSpacingMult)
            for ((lineIdx, line) in lines.withIndex()) {
                val lineH = (line.maxFontSize * paragraph.lineSpacingMult).coerceAtLeast(11f)
                if (curY + lineH > pageBottomLimit && curY > pageTopReset + 1f) {
                    canvas = onPageBreakNeeded()
                    curY = pageTopReset
                }

                val extraFirst = if (lineIdx == 0) firstLineIndent else 0f
                var lineStartX = (startX + leftIndent + extraFirst).coerceAtLeast(startX)

                if (paragraph.isBullet && lineIdx == 0) {
                    val label = if (!paragraph.numLabel.isNullOrBlank()) "${paragraph.numLabel} " else "• "
                    val bulletX = (startX + leftIndent - paragraph.hangingIndentPt.coerceAtLeast(14f))
                        .coerceAtLeast(startX)
                    val firstSpan = line.spans.firstOrNull()
                    textPaint.textSize = firstSpan?.fontSize ?: line.maxFontSize
                    textPaint.typeface = resolveTypeface(firstSpan?.fontName, firstSpan?.isBold ?: false, false)
                    textPaint.color = firstSpan?.color ?: Color.BLACK
                    drawTextWithSymbolFallback(
                        canvas = canvas,
                        text = label,
                        startX = bulletX,
                        baselineY = curY + line.maxFontSize,
                        paint = textPaint,
                        borderPaint = borderPaint
                    )
                    val labelW = measureTextWithSymbolFallback(label, textPaint)
                    if (lineStartX < bulletX + labelW + 2f) {
                        lineStartX = bulletX + labelW + 2f
                    }
                }

                val isLastLine = (lineIdx == lines.size - 1) || line.isHardBreak
                val isJustified = (paragraph.alignment == "both" || paragraph.alignment == "justify") && !isLastLine

                when (paragraph.alignment) {
                    "center" -> lineStartX = startX + leftIndent + (effectiveWidth - line.totalWidth) / 2f
                    "right" -> lineStartX = startX + leftIndent + effectiveWidth - line.totalWidth
                }

                if (paragraph.shadingColor != null) {
                    fillPaint.color = paragraph.shadingColor
                    canvas.drawRect(startX, curY, startX + maxWidth, curY + lineH, fillPaint)
                }

                var curX = lineStartX
                val spaceIndices = if (isJustified) {
                    line.spans.indices.filter { idx -> line.spans[idx].text.endsWith(" ") }
                } else emptyList()
                val extraSpacePerGap = if (spaceIndices.isNotEmpty()) {
                    val remaining = effectiveWidth - line.totalWidth
                    if (remaining > 0f) (remaining / spaceIndices.size).coerceAtMost(12f) else 0f
                } else 0f

                for (span in line.spans) {
                    drawVisualSpan(
                        canvas = canvas,
                        span = span,
                        curX = curX,
                        curY = curY,
                        lineMaxFontSize = line.maxFontSize,
                        textPaint = textPaint,
                        borderPaint = borderPaint,
                        fillPaint = fillPaint
                    )
                    textPaint.textSize = span.effectiveFontSize
                    textPaint.typeface = resolveTypeface(span.fontName, span.isBold, span.isItalic)
                    val spanW = measureTextWithSymbolFallback(span.text, textPaint)
                    curX += spanW + (if (span.text.endsWith(" ")) extraSpacePerGap else 0f)
                }

                curY += lineH
            }
        } else if (paragraph.hasBottomBorder || paragraph.images.isEmpty() && paragraph.image == null) {
            // Empty spacing paragraph in Word adds one blank line unless height-zero spacer
            if (paragraph.spaceBefore == null && paragraph.spaceAfter == null && !paragraph.hasBottomBorder) {
                curY += 10f
            }
        }

        if (paragraph.hasBottomBorder) {
            curY += 3f
            borderPaint.pathEffect = null
            borderPaint.color = paragraph.bottomBorderColor ?: Color.DKGRAY
            borderPaint.strokeWidth = paragraph.bottomBorderWidthPt.coerceIn(0.5f, 4f)
            canvas.drawLine(startX, curY, startX + maxWidth, curY, borderPaint)
            curY += 4f
        }

        curY += (paragraph.spaceAfter ?: 2f)
        return curY
    }

    private fun drawVisualSpan(
        canvas: Canvas,
        span: VisualSpan,
        curX: Float,
        curY: Float,
        lineMaxFontSize: Float,
        textPaint: Paint,
        borderPaint: Paint,
        fillPaint: Paint
    ) {
        val effSize = span.effectiveFontSize
        textPaint.textSize = effSize
        textPaint.typeface = resolveTypeface(span.fontName, span.isBold, span.isItalic)
        textPaint.color = span.color ?: Color.BLACK

        val yOffset = when (span.vertAlign) {
            "superscript" -> -lineMaxFontSize * 0.30f
            "subscript" -> lineMaxFontSize * 0.16f
            else -> 0f
        }
        val baselineY = curY + lineMaxFontSize + yOffset
        val textW = measureTextWithSymbolFallback(span.text, textPaint)

        if (span.highlightColor != null) {
            fillPaint.color = span.highlightColor
            canvas.drawRect(curX, curY, curX + textW, curY + lineMaxFontSize * 1.2f, fillPaint)
        }

        drawTextWithSymbolFallback(canvas, span.text, curX, baselineY, textPaint, borderPaint)

        if (span.isUnderline) {
            borderPaint.pathEffect = null
            borderPaint.color = span.color ?: Color.BLACK
            borderPaint.strokeWidth = (effSize * 0.08f).coerceIn(0.6f, 1.8f)
            val underY = baselineY + 1.8f
            canvas.drawLine(curX, underY, curX + textW, underY, borderPaint)
        }
        if (span.isStrike) {
            borderPaint.pathEffect = null
            borderPaint.color = span.color ?: Color.BLACK
            borderPaint.strokeWidth = (effSize * 0.08f).coerceIn(0.6f, 1.8f)
            val strikeY = baselineY - effSize * 0.32f
            canvas.drawLine(curX, strikeY, curX + textW, strikeY, borderPaint)
        }
    }

    private fun drawTextWithSymbolFallback(
        canvas: Canvas,
        text: String,
        startX: Float,
        baselineY: Float,
        paint: Paint,
        borderPaint: Paint
    ) {
        if (text.isEmpty()) return
        var needsVectorBox = false
        for (ch in text) {
            if (ch == '\u2610' || ch == '\u2611' || ch == '\u2612') {
                if (!paint.hasGlyph(ch.toString())) {
                    needsVectorBox = true
                    break
                }
            }
        }
        if (!needsVectorBox) {
            canvas.drawText(text, startX, baselineY, paint)
            return
        }

        var cursorX = startX
        val seg = StringBuilder()
        fun flushSeg() {
            if (seg.isNotEmpty()) {
                val s = seg.toString()
                canvas.drawText(s, cursorX, baselineY, paint)
                cursorX += paint.measureText(s)
                seg.setLength(0)
            }
        }
        for (ch in text) {
            if ((ch == '\u2610' || ch == '\u2611' || ch == '\u2612') && !paint.hasGlyph(ch.toString())) {
                flushSeg()
                val boxSide = (paint.textSize * 0.78f).coerceAtLeast(6f)
                val boxTop = baselineY - boxSide + (paint.textSize * 0.08f)
                val boxLeft = cursorX + (paint.textSize * 0.08f)
                val prevColor = borderPaint.color
                val prevWidth = borderPaint.strokeWidth
                val prevEffect = borderPaint.pathEffect
                borderPaint.pathEffect = null
                borderPaint.color = paint.color
                borderPaint.strokeWidth = (paint.textSize * 0.09f).coerceIn(0.75f, 1.8f)
                canvas.drawRect(boxLeft, boxTop, boxLeft + boxSide, boxTop + boxSide, borderPaint)

                if (ch == '\u2611') {
                    val checkPath = Path().apply {
                        moveTo(boxLeft + boxSide * 0.2f, boxTop + boxSide * 0.52f)
                        lineTo(boxLeft + boxSide * 0.42f, boxTop + boxSide * 0.75f)
                        lineTo(boxLeft + boxSide * 0.82f, boxTop + boxSide * 0.25f)
                    }
                    canvas.drawPath(checkPath, borderPaint)
                } else if (ch == '\u2612') {
                    canvas.drawLine(
                        boxLeft + boxSide * 0.22f, boxTop + boxSide * 0.22f,
                        boxLeft + boxSide * 0.78f, boxTop + boxSide * 0.78f, borderPaint
                    )
                    canvas.drawLine(
                        boxLeft + boxSide * 0.78f, boxTop + boxSide * 0.22f,
                        boxLeft + boxSide * 0.22f, boxTop + boxSide * 0.78f, borderPaint
                    )
                }
                borderPaint.color = prevColor
                borderPaint.strokeWidth = prevWidth
                borderPaint.pathEffect = prevEffect
                cursorX += boxSide + paint.textSize * 0.20f
            } else {
                seg.append(ch)
            }
        }
        flushSeg()
    }

    private fun measureTextWithSymbolFallback(text: String, paint: Paint): Float {
        if (text.isEmpty()) return 0f
        var fallbackCount = 0
        for (ch in text) {
            if ((ch == '\u2610' || ch == '\u2611' || ch == '\u2612') && !paint.hasGlyph(ch.toString())) {
                fallbackCount++
            }
        }
        if (fallbackCount == 0) return paint.measureText(text)
        val filtered = text.filter { ch ->
            !((ch == '\u2610' || ch == '\u2611' || ch == '\u2612') && !paint.hasGlyph(ch.toString()))
        }
        val boxW = (paint.textSize * 0.78f).coerceAtLeast(6f) + paint.textSize * 0.20f
        return paint.measureText(filtered) + fallbackCount * boxW
    }

    // ==================== TABLE LAYOUT & RENDERING ENGINE ====================

    internal data class ResolvedCellLayout(
        val cell: DocxTableCell,
        val colStart: Int,
        val colSpan: Int,
        val rowSpan: Int,
        val isMergedContinuation: Boolean,
        val widthPt: Float,
        val leftOffsetPt: Float,
        val borderTop: BorderSpec,
        val borderLeft: BorderSpec,
        val borderBottom: BorderSpec,
        val borderRight: BorderSpec,
        val padTop: Float,
        val padBottom: Float,
        val padLeft: Float,
        val padRight: Float
    )

    internal data class ResolvedRowLayout(
        val rowIndex: Int,
        val isHeaderRow: Boolean,
        val cantSplit: Boolean,
        val minHeightPt: Float,
        val cells: List<ResolvedCellLayout>
    )

    internal data class ResolvedTableGrid(
        val tableLeftPt: Float,
        val colWidths: List<Float>,
        val rows: List<ResolvedRowLayout>
    )

    internal fun resolveTableGrid(
        table: DocxTable,
        printableWidth: Float,
        stylesBundle: DocxStylesBundle
    ): ResolvedTableGrid {
        val styleDef = stylesBundle.getResolvedStyle(table.styleId)
        val styleFallbackBorders = if (styleDef?.tableBorders != null) {
            styleDef.tableBorders
        } else if (table.styleId?.contains("grid", ignoreCase = true) == true) {
            val edge = BorderSpec("single", 0.5f, COLOR_BLACK, isVisible = true)
            TableBordersSpec(edge, edge, edge, edge, edge, edge)
        } else null

        val effectiveTblBorders = DocxMetadataParser.mergeTableBorders(
            styleFallbackBorders,
            table.inlineBorders
        )

        val defaultMar = CellMarginsSpec(top = 3f, bottom = 3f, left = 5.4f, right = 5.4f)
        val tblMar = table.cellMargins ?: styleDef?.cellMargins ?: defaultMar

        // Step 1: Determine logical column count
        val maxRowLogicalCols = table.rows.maxOfOrNull { r ->
            r.cells.sumOf { it.gridSpan.coerceAtLeast(1) }
        } ?: 1
        val totalCols = max(table.gridColWidths.size, maxRowLogicalCols).coerceAtLeast(1)

        // Step 2: Determine exact column widths
        val rawColWidths = FloatArray(totalCols)
        if (table.gridColWidths.size >= totalCols && table.gridColWidths.take(totalCols).all { it > 0f }) {
            for (c in 0 until totalCols) rawColWidths[c] = table.gridColWidths[c]
        } else {
            for (c in 0 until table.gridColWidths.size.coerceAtMost(totalCols)) {
                rawColWidths[c] = table.gridColWidths[c]
            }
            for (row in table.rows) {
                var colCursor = 0
                for (cell in row.cells) {
                    val span = cell.gridSpan.coerceAtLeast(1)
                    if (colCursor < totalCols && cell.preferredWidthPt != null && cell.preferredWidthPt > 0f) {
                        val perCol = cell.preferredWidthPt / span
                        for (k in 0 until span) {
                            val idx = colCursor + k
                            if (idx < totalCols && rawColWidths[idx] <= 0f) {
                                rawColWidths[idx] = perCol
                            }
                        }
                    }
                    colCursor += span
                }
            }
            val knownSum = rawColWidths.filter { it > 0f }.sum()
            val zeroIndices = (0 until totalCols).filter { rawColWidths[it] <= 0f }
            if (zeroIndices.isNotEmpty()) {
                val remainingWidth = (printableWidth - knownSum).coerceAtLeast(zeroIndices.size * 28f)
                // MS Word AutoFit-Contents heuristic: weight un-sized columns by natural text content length
                val colWeights = FloatArray(totalCols) { 1f }
                for (c in zeroIndices) {
                    var maxCharsInCol = 2
                    for (row in table.rows) {
                        var cursor = 0
                        for (cell in row.cells) {
                            val span = cell.gridSpan.coerceAtLeast(1)
                            if (span == 1 && cursor == c) {
                                val cellLen = cell.paragraphs.maxOfOrNull { p ->
                                    p.runs.sumOf { it.text.length }
                                } ?: 0
                                if (cellLen > maxCharsInCol) maxCharsInCol = cellLen
                            }
                            cursor += span
                        }
                    }
                    colWeights[c] = kotlin.math.sqrt(maxCharsInCol.toFloat()).coerceIn(1.2f, 8.5f)
                }
                val weightSum = zeroIndices.sumOf { colWeights[it].toDouble() }.toFloat().coerceAtLeast(1f)
                for (c in zeroIndices) {
                    rawColWidths[c] = ((colWeights[c] / weightSum) * remainingWidth).coerceAtLeast(24f)
                }
            }
        }

        val rawSum = rawColWidths.sum().coerceAtLeast(1f)
        val targetTotalWidth = when {
            table.preferredWidthPct != null -> (printableWidth * table.preferredWidthPct).coerceAtMost(printableWidth)
            table.preferredWidthPt != null && table.preferredWidthPt > 0f -> table.preferredWidthPt.coerceAtMost(printableWidth)
            rawSum > printableWidth -> printableWidth
            table.gridColWidths.isEmpty() && rawSum < printableWidth * 0.9f -> printableWidth
            else -> rawSum
        }
        val scale = targetTotalWidth / rawSum
        val finalColWidths = rawColWidths.map { (it * scale).coerceAtLeast(8f) }
        val finalSum = finalColWidths.sum()
        val colPrefixX = FloatArray(totalCols + 1)
        for (c in 0 until totalCols) colPrefixX[c + 1] = colPrefixX[c] + finalColWidths[c]

        val tableLeftOffset = when (table.alignment) {
            "center" -> ((printableWidth - finalSum) / 2f).coerceAtLeast(0f)
            "right" -> (printableWidth - finalSum).coerceAtLeast(0f)
            else -> table.indentLeftPt.coerceIn(0f, (printableWidth - finalSum).coerceAtLeast(0f))
        }

        // Step 3: Place cells into logical columns & compute rowSpan / vMerge
        val rowCount = table.rows.size
        val cellStarts = Array(rowCount) { IntArray(0) }
        val rowSpans = Array(rowCount) { IntArray(0) }
        val isContinuation = Array(rowCount) { BooleanArray(0) }

        for (r in 0 until rowCount) {
            val cells = table.rows[r].cells
            cellStarts[r] = IntArray(cells.size)
            rowSpans[r] = IntArray(cells.size) { 1 }
            isContinuation[r] = BooleanArray(cells.size) { false }
            var colCursor = 0
            for (i in cells.indices) {
                cellStarts[r][i] = colCursor.coerceAtMost(totalCols - 1)
                colCursor += cells[i].gridSpan.coerceAtLeast(1)
            }
        }

        for (r in 0 until rowCount) {
            val rowCells = table.rows[r].cells
            for (i in rowCells.indices) {
                val cell = rowCells[i]
                if (cell.vMerge == "continue") {
                    isContinuation[r][i] = true
                    rowSpans[r][i] = 0
                    continue
                }
                if (cell.vMerge == "restart") {
                    val startCol = cellStarts[r][i]
                    var spanRows = 1
                    var nr = r + 1
                    while (nr < rowCount) {
                        val nextIdx = cellStarts[nr].indexOfFirst { it == startCol }
                        if (nextIdx >= 0 && table.rows[nr].cells[nextIdx].vMerge == "continue") {
                            spanRows++
                            nr++
                        } else {
                            break
                        }
                    }
                    rowSpans[r][i] = spanRows
                }
            }
        }

        // Step 4: Resolve exact per-cell borders with fallback & shared-edge visibility
        val noBorder = BorderSpec("none", 0f, COLOR_BLACK, isVisible = false)
        val resolvedRows = mutableListOf<ResolvedRowLayout>()

        for (r in 0 until rowCount) {
            val row = table.rows[r]
            val resolvedCells = mutableListOf<ResolvedCellLayout>()
            for (i in row.cells.indices) {
                val cell = row.cells[i]
                val colStart = cellStarts[r][i]
                val colSpan = cell.gridSpan.coerceAtLeast(1).coerceAtMost(totalCols - colStart)
                val colEnd = (colStart + colSpan).coerceAtMost(totalCols)
                val spanRows = rowSpans[r][i]
                val cont = isContinuation[r][i]

                val leftOffset = colPrefixX[colStart]
                val width = (colPrefixX[colEnd] - leftOffset).coerceAtLeast(6f)

                val isFirstRow = (r == 0)
                val effectiveBottomRow = (r + max(spanRows, 1) - 1)
                val isLastRow = (effectiveBottomRow >= rowCount - 1)
                val isFirstCol = (colStart == 0)
                val isLastCol = (colEnd >= totalCols)

                val bTop = if (cont) {
                    noBorder
                } else {
                    cell.borders?.top
                        ?: (if (isFirstRow) effectiveTblBorders?.top else effectiveTblBorders?.insideH)
                        ?: noBorder
                }

                // If next row continues vertical merge at this column, bottom internal line must be hidden!
                val hasMergeBelow = (r + 1 < rowCount) && run {
                    val ni = cellStarts[r + 1].indexOfFirst { it == colStart }
                    ni >= 0 && isContinuation[r + 1][ni]
                }
                val bBottom = if (spanRows <= 1 && hasMergeBelow) {
                    noBorder
                } else {
                    val bottomRowCell = if (spanRows > 1 && effectiveBottomRow < rowCount) {
                        val bi = cellStarts[effectiveBottomRow].indexOfFirst { it == colStart }
                        if (bi >= 0) table.rows[effectiveBottomRow].cells[bi] else cell
                    } else cell
                    bottomRowCell.borders?.bottom
                        ?: cell.borders?.bottom
                        ?: (if (isLastRow) effectiveTblBorders?.bottom else effectiveTblBorders?.insideH)
                        ?: noBorder
                }

                val bLeft = cell.borders?.left ?: run {
                    val prevCell = if (i > 0) row.cells[i - 1] else null
                    val prevExplicitHide = prevCell?.borders?.right?.isVisible == false
                    when {
                        prevExplicitHide -> noBorder
                        isFirstCol -> effectiveTblBorders?.left ?: noBorder
                        else -> effectiveTblBorders?.insideV ?: noBorder
                    }
                }

                val bRight = cell.borders?.right ?: run {
                    val nextCell = if (i + 1 < row.cells.size) row.cells[i + 1] else null
                    val nextExplicitHide = nextCell?.borders?.left?.isVisible == false
                    when {
                        nextExplicitHide -> noBorder
                        isLastCol -> effectiveTblBorders?.right ?: noBorder
                        else -> effectiveTblBorders?.insideV ?: noBorder
                    }
                }

                val padTop = cell.margins?.top ?: tblMar.top ?: 3f
                val padBottom = cell.margins?.bottom ?: tblMar.bottom ?: 3f
                val padLeft = cell.margins?.left ?: tblMar.left ?: 5.4f
                val padRight = cell.margins?.right ?: tblMar.right ?: 5.4f

                val cellEffective = if (r == 0 && styleDef != null && (styleDef.firstRowFillColor != null || styleDef.firstRowBold == true)) {
                    cell.copy(
                        shadingColor = cell.shadingColor ?: styleDef.firstRowFillColor,
                        paragraphs = if (styleDef.firstRowBold == true || styleDef.firstRowTextColor != null) {
                            cell.paragraphs.map { cp ->
                                cp.copy(runs = cp.runs.map { run ->
                                    run.copy(
                                        isBold = run.isBold || (styleDef.firstRowBold == true),
                                        fontColor = run.fontColor ?: styleDef.firstRowTextColor
                                    )
                                })
                            }
                        } else cell.paragraphs
                    )
                } else cell

                resolvedCells.add(
                    ResolvedCellLayout(
                        cell = cellEffective,
                        colStart = colStart,
                        colSpan = colSpan,
                        rowSpan = spanRows,
                        isMergedContinuation = cont,
                        widthPt = width,
                        leftOffsetPt = leftOffset,
                        borderTop = bTop,
                        borderLeft = bLeft,
                        borderBottom = bBottom,
                        borderRight = bRight,
                        padTop = padTop,
                        padBottom = padBottom,
                        padLeft = padLeft,
                        padRight = padRight
                    )
                )
            }
            resolvedRows.add(
                ResolvedRowLayout(
                    rowIndex = r,
                    isHeaderRow = row.isHeaderRow,
                    cantSplit = row.cantSplit,
                    minHeightPt = row.minHeightPt ?: 16f,
                    cells = resolvedCells
                )
            )
        }

        return ResolvedTableGrid(
            tableLeftPt = tableLeftOffset,
            colWidths = finalColWidths,
            rows = resolvedRows
        )
    }

    private fun measureSingleCellContentHeight(
        cLayout: ResolvedCellLayout,
        mediaImages: Map<String, Bitmap>
    ): Float {
        val innerWidth = (cLayout.widthPt - cLayout.padLeft - cLayout.padRight).coerceAtLeast(16f)
        var contentH = 0f
        for (p in cLayout.cell.paragraphs) {
            contentH += (p.spaceBefore ?: 0f)
            for ((img, wPt, hPt) in resolveParagraphImages(p, mediaImages)) {
                var tw = wPt ?: img.width.toFloat()
                var th = hPt ?: img.height.toFloat()
                if (tw > innerWidth && tw > 0f) {
                    th *= (innerWidth / tw)
                }
                contentH += th + 4f
            }
            if (p.runs.isNotEmpty()) {
                val pIndent = (p.indentLeftPt ?: 0f).coerceAtMost(innerWidth * 0.45f)
                val lines = layoutRunsIntoLines(p.runs, (innerWidth - pIndent).coerceAtLeast(12f), p.lineSpacingMult)
                for (line in lines) {
                    contentH += (line.maxFontSize * p.lineSpacingMult).coerceAtLeast(10f)
                }
            } else if (p.images.isEmpty() && p.image == null) {
                contentH += 9f
            }
            contentH += (p.spaceAfter ?: 1.5f)
        }
        return contentH + cLayout.padTop + cLayout.padBottom
    }

    private fun measureTableRowHeight(
        grid: ResolvedTableGrid,
        rowIndex: Int,
        mediaImages: Map<String, Bitmap>
    ): Float {
        val row = grid.rows[rowIndex]
        var maxH = row.minHeightPt.coerceAtLeast(16f)
        for (cLayout in row.cells) {
            if (!cLayout.isMergedContinuation && cLayout.rowSpan <= 1) {
                val h = measureSingleCellContentHeight(cLayout, mediaImages)
                if (h > maxH) maxH = h
            }
        }
        return maxH
    }

    private fun drawTableElement(
        table: DocxTable,
        marginLeft: Float,
        printableWidth: Float,
        startY: Float,
        pageBottomLimit: Float,
        pageTopReset: Float,
        stylesBundle: DocxStylesBundle,
        mediaImages: Map<String, Bitmap>,
        textPaint: Paint,
        borderPaint: Paint,
        fillPaint: Paint,
        getCanvas: () -> Canvas,
        onCheckNewPage: (Float) -> Unit,
        onForceNewPage: () -> Canvas
    ): Float {
        val grid = resolveTableGrid(table, printableWidth, stylesBundle)
        if (grid.rows.isEmpty()) return startY

        // Measure all row heights first, then expand bottom row of multi-row vMerge cells if needed
        val rowHeights = FloatArray(grid.rows.size) { r ->
            measureTableRowHeight(grid, r, mediaImages)
        }
        for (r in grid.rows.indices) {
            for (cLayout in grid.rows[r].cells) {
                if (!cLayout.isMergedContinuation && cLayout.rowSpan > 1) {
                    val endRow = (r + cLayout.rowSpan - 1).coerceAtMost(grid.rows.lastIndex)
                    val needed = measureSingleCellContentHeight(cLayout, mediaImages)
                    val spanSum = (r..endRow).sumOf { rowHeights[it].toDouble() }.toFloat()
                    if (needed > spanSum) {
                        rowHeights[endRow] += (needed - spanSum)
                    }
                }
            }
        }

        val headerRows = grid.rows.takeWhile { it.isHeaderRow }
        var curY = startY + 6f
        val baseX = marginLeft + grid.tableLeftPt

        fun renderRowPass(
            row: ResolvedRowLayout,
            rowH: Float,
            rowTopY: Float,
            canvas: Canvas,
            allRowYs: Map<Int, Float>
        ) {
            // PASS 1: Cell backgrounds & text/images
            for (cLayout in row.cells) {
                val cellLeft = baseX + cLayout.leftOffsetPt
                val cellRight = cellLeft + cLayout.widthPt
                val cellTop = rowTopY

                if (cLayout.isMergedContinuation) {
                    // Background already painted if part of same-page span, or paint subtle fallback shading if page-split
                    if (cLayout.cell.shadingColor != null && !allRowYs.containsKey(row.rowIndex - 1)) {
                        fillPaint.color = cLayout.cell.shadingColor
                        canvas.drawRect(cellLeft, cellTop, cellRight, cellTop + rowH, fillPaint)
                    }
                    continue
                }

                val endMergedRow = (row.rowIndex + max(cLayout.rowSpan, 1) - 1).coerceAtMost(grid.rows.lastIndex)
                val fullMergedH = (row.rowIndex..endMergedRow).sumOf { rowHeights[it].toDouble() }.toFloat()
                val clampedDrawH = fullMergedH.coerceAtMost((pageBottomLimit - cellTop).coerceAtLeast(rowH))

                if (cLayout.cell.shadingColor != null) {
                    fillPaint.color = cLayout.cell.shadingColor
                    canvas.drawRect(cellLeft, cellTop, cellRight, cellTop + clampedDrawH, fillPaint)
                }

                // Render cell paragraphs with vertical alignment
                val innerWidth = (cLayout.widthPt - cLayout.padLeft - cLayout.padRight).coerceAtLeast(16f)
                val contentHeight = measureSingleCellContentHeight(cLayout, mediaImages) - cLayout.padTop - cLayout.padBottom
                val availInnerH = (clampedDrawH - cLayout.padTop - cLayout.padBottom).coerceAtLeast(0f)
                val vOffset = when (cLayout.cell.vAlign) {
                    "center" -> ((availInnerH - contentHeight) / 2f).coerceAtLeast(0f)
                    "bottom" -> (availInnerH - contentHeight).coerceAtLeast(0f)
                    else -> 0f
                }

                var cellY = cellTop + cLayout.padTop + vOffset
                for (p in cLayout.cell.paragraphs) {
                    cellY += (p.spaceBefore ?: 0f)
                    for ((img, wPt, hPt) in resolveParagraphImages(p, mediaImages)) {
                        var tw = wPt ?: img.width.toFloat()
                        var th = hPt ?: img.height.toFloat()
                        if (tw > innerWidth && tw > 0f) {
                            val ratio = innerWidth / tw
                            tw = innerWidth
                            th *= ratio
                        }
                        val imgX = when (p.alignment) {
                            "center" -> cellLeft + cLayout.padLeft + (innerWidth - tw) / 2f
                            "right" -> cellRight - cLayout.padRight - tw
                            else -> cellLeft + cLayout.padLeft
                        }
                        canvas.drawBitmap(img, null, RectF(imgX, cellY, imgX + tw, cellY + th), null)
                        cellY += th + 4f
                    }

                    val pIndent = (p.indentLeftPt ?: 0f).coerceAtMost(innerWidth * 0.45f)
                    val cellTextWidth = (innerWidth - pIndent).coerceAtLeast(12f)
                    if (p.runs.isNotEmpty()) {
                        val cellLines = layoutRunsIntoLines(p.runs, cellTextWidth, p.lineSpacingMult)
                        for ((lineIdx, line) in cellLines.withIndex()) {
                            val lineH = (line.maxFontSize * p.lineSpacingMult).coerceAtLeast(10f)
                            var curX = cellLeft + cLayout.padLeft + pIndent
                            if (p.alignment == "center") {
                                curX = cellLeft + cLayout.padLeft + (innerWidth - line.totalWidth) / 2f
                            } else if (p.alignment == "right") {
                                curX = cellRight - cLayout.padRight - line.totalWidth
                            }

                            if (p.isBullet && lineIdx == 0) {
                                val label = if (!p.numLabel.isNullOrBlank()) "${p.numLabel} " else "• "
                                val firstSpan = line.spans.firstOrNull()
                                textPaint.textSize = firstSpan?.fontSize ?: line.maxFontSize
                                textPaint.typeface = resolveTypeface(firstSpan?.fontName, firstSpan?.isBold ?: false, false)
                                textPaint.color = firstSpan?.color ?: Color.BLACK
                                drawTextWithSymbolFallback(
                                    canvas, label, curX, cellY + line.maxFontSize, textPaint, borderPaint
                                )
                                curX += measureTextWithSymbolFallback(label, textPaint)
                            }

                            for (span in line.spans) {
                                drawVisualSpan(
                                    canvas = canvas,
                                    span = span,
                                    curX = curX,
                                    curY = cellY,
                                    lineMaxFontSize = line.maxFontSize,
                                    textPaint = textPaint,
                                    borderPaint = borderPaint,
                                    fillPaint = fillPaint
                                )
                                textPaint.textSize = span.effectiveFontSize
                                textPaint.typeface = resolveTypeface(span.fontName, span.isBold, span.isItalic)
                                curX += measureTextWithSymbolFallback(span.text, textPaint)
                            }
                            cellY += lineH
                        }
                    }
                    cellY += (p.spaceAfter ?: 1.5f)
                }
            }

            // PASS 2: Cell borders drawn ON TOP so cell fills never erase column lines!
            for (cLayout in row.cells) {
                val cellLeft = baseX + cLayout.leftOffsetPt
                val cellRight = cellLeft + cLayout.widthPt
                val cellTop = rowTopY
                val cellBottom = rowTopY + rowH

                // Left & right column lines must always be drawn (including on continuation rows of a vMerge!)
                if (cLayout.borderLeft.isVisible) {
                    drawStyledLine(canvas, cellLeft, cellTop, cellLeft, cellBottom, cLayout.borderLeft, borderPaint)
                }
                if (cLayout.borderRight.isVisible) {
                    drawStyledLine(canvas, cellRight, cellTop, cellRight, cellBottom, cLayout.borderRight, borderPaint)
                }
                if (!cLayout.isMergedContinuation && cLayout.borderTop.isVisible) {
                    drawStyledLine(canvas, cellLeft, cellTop, cellRight, cellTop, cLayout.borderTop, borderPaint)
                }

                // Bottom edge: if single row or last row of a vMerge
                val hasMergeBelow = (row.rowIndex + 1 < grid.rows.size) && run {
                    val nextRow = grid.rows[row.rowIndex + 1]
                    nextRow.cells.any { it.colStart == cLayout.colStart && it.isMergedContinuation }
                }
                if (!hasMergeBelow && cLayout.borderBottom.isVisible) {
                    drawStyledLine(canvas, cellLeft, cellBottom, cellRight, cellBottom, cLayout.borderBottom, borderPaint)
                }
            }
        }

        val drawnRowYs = mutableMapOf<Int, Float>()
        var canvas = getCanvas()

        for (r in grid.rows.indices) {
            val row = grid.rows[r]
            val rowH = rowHeights[r]

            // Check if a vMerge block or row overflows current page
            if (curY + rowH > pageBottomLimit && curY > pageTopReset + 1f) {
                canvas = onForceNewPage()
                curY = pageTopReset + 4f
                drawnRowYs.clear()

                // Re-draw repeating header rows if defined (<w:tblHeader/>) and this row isn't itself a header
                if (!row.isHeaderRow && headerRows.isNotEmpty()) {
                    for (hRow in headerRows) {
                        val hH = rowHeights[hRow.rowIndex]
                        if (curY + hH < pageBottomLimit) {
                            drawnRowYs[hRow.rowIndex] = curY
                            renderRowPass(hRow, hH, curY, canvas, drawnRowYs)
                            curY += hH
                        }
                    }
                }
            }

            drawnRowYs[r] = curY
            renderRowPass(row, rowH, curY, canvas, drawnRowYs)
            curY += rowH
        }

        return curY + 8f
    }

    private fun drawStyledLine(
        canvas: Canvas,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        border: BorderSpec,
        paint: Paint
    ) {
        if (!border.isVisible) return
        paint.color = border.color
        paint.strokeWidth = border.widthPt.coerceIn(0.45f, 6f)
        paint.pathEffect = when {
            border.style.contains("dot", ignoreCase = true) -> DashPathEffect(floatArrayOf(2f, 2f), 0f)
            border.style.contains("dash", ignoreCase = true) -> DashPathEffect(floatArrayOf(5f, 3f), 0f)
            else -> null
        }

        if (border.style == "double") {
            val w = (border.widthPt * 0.65f).coerceIn(0.4f, 2f)
            paint.strokeWidth = w
            val gap = (w * 2.2f).coerceIn(1.2f, 3f)
            if (x1 == x2) {
                canvas.drawLine(x1 - gap / 2f, y1, x2 - gap / 2f, y2, paint)
                canvas.drawLine(x1 + gap / 2f, y1, x2 + gap / 2f, y2, paint)
            } else {
                canvas.drawLine(x1, y1 - gap / 2f, x2, y2 - gap / 2f, paint)
                canvas.drawLine(x1, y1 + gap / 2f, x2, y2 + gap / 2f, paint)
            }
        } else {
            canvas.drawLine(x1, y1, x2, y2, paint)
        }
        paint.pathEffect = null
    }

    // ==================== LEGACY .DOC FALLBACK ====================

    private fun convertLegacyDocToPdf(
        docFile: File,
        outputPdfFile: File,
        onProgress: ((progressPercent: Int) -> Unit)? = null
    ): WordToPdfResult {
        val warnings = mutableListOf(
            ConversionWarning(
                "LEGACY_FORMAT",
                "Format berkas Word lawas (.doc) diproses via ekstraksi teks biner. Simpan ulang sebagai .docx untuk tata letak tabel 100% penuh."
            )
        )

        val extractedParagraphs = mutableListOf<String>()
        try {
            val bytes = docFile.readBytes()
            val textBuilder = StringBuilder()
            var i = 0
            while (i < bytes.size - 1) {
                val b1 = bytes[i].toInt() and 0xFF
                val b2 = bytes[i + 1].toInt() and 0xFF
                if (b2 == 0 && (b1 in 32..126 || b1 in 160..255 || b1 == 10 || b1 == 13 || b1 == 9)) {
                    textBuilder.append(b1.toChar())
                    i += 2
                } else {
                    if (textBuilder.length > 3) {
                        val trimmed = textBuilder.toString().trim()
                        if (trimmed.length > 2 && trimmed.any { it.isLetterOrDigit() }) {
                            extractedParagraphs.add(trimmed)
                        }
                    }
                    textBuilder.setLength(0)
                    i++
                }
            }
            if (textBuilder.isNotEmpty()) {
                val trimmed = textBuilder.toString().trim()
                if (trimmed.length > 2) extractedParagraphs.add(trimmed)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        onProgress?.invoke(50)

        val pdfDoc = PdfDocument()
        val pageWidth = PdfPageSize.A4.widthPt.toInt()
        val pageHeight = PdfPageSize.A4.heightPt.toInt()
        val margin = 54f
        val printableWidth = pageWidth - (margin * 2)

        var pageNum = 1
        try {
            var curPage = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            var canvas = curPage.canvas
            var curY = margin

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 11f
            }

            fun checkPage(h: Float) {
                if (curY + h > pageHeight - margin) {
                    pdfDoc.finishPage(curPage)
                    pageNum++
                    curPage = pdfDoc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                    canvas = curPage.canvas
                    curY = margin
                }
            }

            val paras = if (extractedParagraphs.isNotEmpty()) {
                extractedParagraphs
            } else {
                listOf("Dokumen Word (.doc) tidak memuat teks yang dapat diekstrak.")
            }

            for (p in paras) {
                val words = p.split(Regex("\\s+"))
                var curLine = StringBuilder()
                for (w in words) {
                    val testLine = if (curLine.isEmpty()) w else "$curLine $w"
                    if (paint.measureText(testLine) > printableWidth && curLine.isNotEmpty()) {
                        checkPage(15f)
                        canvas.drawText(curLine.toString(), margin, curY + 11f, paint)
                        curY += 15f
                        curLine = StringBuilder(w)
                    } else {
                        curLine = StringBuilder(testLine)
                    }
                }
                if (curLine.isNotEmpty()) {
                    checkPage(15f)
                    canvas.drawText(curLine.toString(), margin, curY + 11f, paint)
                    curY += 15f
                }
                curY += 6f
            }

            pdfDoc.finishPage(curPage)
            outputPdfFile.parentFile?.mkdirs()
            FileOutputStream(outputPdfFile).use { out -> pdfDoc.writeTo(out) }
        } finally {
            pdfDoc.close()
        }

        onProgress?.invoke(100)
        return WordToPdfResult(outputPdfFile, pageNum, warnings)
    }

    // ==================== OPENXML PARSER (PURE KOTLIN DATA MODEL) ====================

    internal fun parseRels(relsXml: String?, baseDir: String = "word"): Map<String, String> {
        val rels = mutableMapOf<String, String>()
        if (relsXml.isNullOrBlank()) return rels
        try {
            val parser = createDocxXmlParser(relsXml)
            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG && parser.name == "Relationship") {
                    val id = parser.getAttributeValue(null, "Id")
                    val target = parser.getAttributeValue(null, "Target")
                    if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                        rels[id] = normalizeZipTarget(baseDir, target)
                    }
                }
                eventType = parser.next()
            }
        } catch (_: Exception) { }
        return rels
    }

    internal fun normalizeZipTarget(baseDir: String, rawTarget: String): String {
        val cleaned = rawTarget.replace('\\', '/')
        if (cleaned.startsWith("/")) return cleaned.removePrefix("/")
        if (cleaned.startsWith("word/")) return cleaned
        val segments = baseDir.split('/').filter { it.isNotEmpty() }.toMutableList()
        for (part in cleaned.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                else -> segments.add(part)
            }
        }
        return segments.joinToString("/")
    }

    internal data class DocxData(
        val elements: List<DocxElement>,
        val pageWidthPt: Float,
        val pageHeightPt: Float,
        val marginPt: Float,
        val marginTopPt: Float = marginPt,
        val marginBottomPt: Float = marginPt,
        val marginLeftPt: Float = marginPt,
        val marginRightPt: Float = marginPt,
        val headerDistancePt: Float = 36f,
        val footerDistancePt: Float = 36f,
        val defaultHeaderTarget: String? = null,
        val defaultFooterTarget: String? = null
    )

    private class RunPropsState {
        var fontName: String? = null
        var fontSize: Float = 11f
        var isBold: Boolean = false
        var isItalic: Boolean = false
        var isUnderline: Boolean = false
        var isStrike: Boolean = false
        var fontColor: Int? = null
        var highlightColor: Int? = null
        var vertAlign: String? = null
        var isHidden: Boolean = false

        fun applyFrom(defaults: DocDefaults, style: ResolvedStyle?) {
            fontName = style?.fontName ?: defaults.fontName
            fontSize = style?.fontSizePt ?: defaults.fontSizePt
            isBold = style?.isBold ?: false
            isItalic = style?.isItalic ?: false
            isUnderline = style?.isUnderline ?: false
            isStrike = style?.isStrike ?: false
            fontColor = style?.fontColor ?: defaults.fontColor
            highlightColor = null
            vertAlign = null
            isHidden = false
        }

        fun applyBuiltInHeadingFallback(pStyleId: String?) {
            val low = pStyleId?.lowercase(Locale.US) ?: return
            when {
                low.contains("title") -> {
                    fontSize = 22f
                    isBold = true
                }
                low == "heading1" || low.contains("heading 1") -> {
                    fontSize = 18f
                    isBold = true
                }
                low == "heading2" || low.contains("heading 2") -> {
                    fontSize = 15f
                    isBold = true
                }
                low == "heading3" || low.contains("heading 3") -> {
                    fontSize = 13f
                    isBold = true
                }
            }
        }

        fun copyFrom(other: RunPropsState) {
            fontName = other.fontName
            fontSize = other.fontSize
            isBold = other.isBold
            isItalic = other.isItalic
            isUnderline = other.isUnderline
            isStrike = other.isStrike
            fontColor = other.fontColor
            highlightColor = other.highlightColor
            vertAlign = other.vertAlign
            isHidden = other.isHidden
        }
    }

    private class ParagraphState(
        defaults: DocDefaults
    ) {
        val runs = mutableListOf<DocxRun>()
        var styleId: String? = null
        var alignment: String? = null
        var isBullet: Boolean = false
        var numId: Int? = null
        var ilvl: Int = 0
        var spaceBefore: Float? = null
        var spaceAfter: Float? = null
        var lineSpacingMult: Float = defaults.lineSpacingMult
        var indentLeftPt: Float? = null
        var firstLineIndentPt: Float? = null
        var hangingIndentPt: Float = 16f
        var hasPageBreakBefore: Boolean = false
        var hasBottomBorder: Boolean = false
        var bottomBorderColor: Int? = null
        var bottomBorderWidthPt: Float = 1f
        var shadingColor: Int? = null
        val images = mutableListOf<DocxImageRef>()
        var pendingExtentW: Float? = null
        var pendingExtentH: Float? = null
        val pDefaultRPr = RunPropsState().apply { applyFrom(defaults, null) }
    }

    private class TableBuildState {
        var styleId: String? = null
        var preferredWidthPt: Float? = null
        var preferredWidthPct: Float? = null
        var alignment: String? = null
        var indentLeftPt: Float = 0f
        val gridColWidths = mutableListOf<Float>()
        var borderTop: BorderSpec? = null
        var borderLeft: BorderSpec? = null
        var borderBottom: BorderSpec? = null
        var borderRight: BorderSpec? = null
        var borderInsideH: BorderSpec? = null
        var borderInsideV: BorderSpec? = null
        var marTop: Float? = null
        var marBottom: Float? = null
        var marLeft: Float? = null
        var marRight: Float? = null
        val rows = mutableListOf<DocxTableRow>()

        fun buildBorders(): TableBordersSpec? {
            if (borderTop == null && borderLeft == null && borderBottom == null &&
                borderRight == null && borderInsideH == null && borderInsideV == null
            ) return null
            return TableBordersSpec(borderTop, borderLeft, borderBottom, borderRight, borderInsideH, borderInsideV)
        }

        fun buildMargins(): CellMarginsSpec? {
            if (marTop == null && marBottom == null && marLeft == null && marRight == null) return null
            return CellMarginsSpec(marTop, marBottom, marLeft, marRight)
        }
    }

    private class RowBuildState {
        var isHeaderRow: Boolean = false
        var cantSplit: Boolean = false
        var minHeightPt: Float? = null
        val cells = mutableListOf<DocxTableCell>()
    }

    private class CellBuildState {
        val paragraphs = mutableListOf<DocxParagraph>()
        var shade: Int? = null
        var preferredWidthPt: Float? = null
        var gridSpan: Int = 1
        var vMerge: String? = null
        var vAlign: String? = null
        var borderTop: BorderSpec? = null
        var borderLeft: BorderSpec? = null
        var borderBottom: BorderSpec? = null
        var borderRight: BorderSpec? = null
        var marTop: Float? = null
        var marBottom: Float? = null
        var marLeft: Float? = null
        var marRight: Float? = null

        fun buildBorders(): CellBordersOverride? {
            if (borderTop == null && borderLeft == null && borderBottom == null && borderRight == null) return null
            return CellBordersOverride(borderTop, borderLeft, borderBottom, borderRight)
        }

        fun buildMargins(): CellMarginsSpec? {
            if (marTop == null && marBottom == null && marLeft == null && marRight == null) return null
            return CellMarginsSpec(marTop, marBottom, marLeft, marRight)
        }
    }

    internal fun parseDocxXml(
        xml: String,
        relsMap: Map<String, String> = emptyMap(),
        stylesBundle: DocxStylesBundle = DocxStylesBundle(),
        numberingBundle: DocxNumberingBundle = DocxNumberingBundle()
    ): DocxData {
        val elements = mutableListOf<DocxElement>()
        val numberingTracker = NumberingTracker(numberingBundle)
        val themeColors = stylesBundle.themeColors
        val defaults = stylesBundle.defaults

        val parser = createDocxXmlParser(xml)

        val pStack = ArrayDeque<ParagraphState>()
        val tblStack = ArrayDeque<TableBuildState>()
        val trStack = ArrayDeque<RowBuildState>()
        val tcStack = ArrayDeque<CellBuildState>()

        // Track nested <mc:AlternateContent> so <mc:Fallback> is skipped whenever <mc:Choice> was present
        val seenChoiceStack = ArrayDeque<Boolean>()
        var skipFallbackDepth = 0
        var delDepth = 0
        var inTxbxDepth = 0

        var inPPr = false
        var inRPr = false
        var inRun = false
        var inTblPr = false
        var inTblGrid = false
        var inTrPr = false
        var inTcPr = false
        var inPBdr = false
        var inTblBorders = false
        var inTcBorders = false
        var inTblCellMar = false
        var inTcMar = false
        var inInstrText = false
        var activeSimpleFieldInstr: String? = null
        var activeComplexFieldInstr: String? = null
        var insideFieldResult = false

        val curRunRPr = RunPropsState()
        val textBuffer = StringBuilder()

        var pageWidthPt = PdfPageSize.A4.widthPt
        var pageHeightPt = PdfPageSize.A4.heightPt
        var marginPt = 54f
        var marginTopPt = 54f
        var marginBottomPt = 54f
        var marginLeftPt = 54f
        var marginRightPt = 54f
        var headerDistancePt = 36f
        var footerDistancePt = 36f
        var defaultHeaderTarget: String? = null
        var defaultFooterTarget: String? = null

        fun flushRunBuffer() {
            val curP = pStack.lastOrNull() ?: return
            if (textBuffer.isNotEmpty() && !curRunRPr.isHidden) {
                val normalized = DocxSymbolMapper.normalizeRunText(textBuffer.toString(), curRunRPr.fontName)
                if (normalized.isNotEmpty()) {
                    curP.runs.add(
                        DocxRun(
                            text = normalized,
                            isBold = curRunRPr.isBold,
                            isItalic = curRunRPr.isItalic,
                            isUnderline = curRunRPr.isUnderline,
                            isStrike = curRunRPr.isStrike,
                            fontSize = curRunRPr.fontSize,
                            fontColor = curRunRPr.fontColor,
                            highlightColor = curRunRPr.highlightColor,
                            fontName = if (DocxSymbolMapper.isSymbolFont(curRunRPr.fontName)) null else curRunRPr.fontName,
                            vertAlign = curRunRPr.vertAlign
                        )
                    )
                }
            }
            textBuffer.setLength(0)
        }

        fun buildDocxParagraph(ps: ParagraphState): DocxParagraph {
            val nId = ps.numId
            var resolvedNumLabel: String? = null
            var effectiveIsBullet = ps.isBullet
            var effectiveIndentLeft = ps.indentLeftPt
            var effectiveHanging = ps.hangingIndentPt

            if (nId != null && nId > 0) {
                effectiveIsBullet = true
                val (label, lvlInfo) = numberingTracker.nextLabel(nId, ps.ilvl)
                resolvedNumLabel = label.ifBlank { null }
                if (lvlInfo != null) {
                    if (effectiveIndentLeft == null) effectiveIndentLeft = lvlInfo.indentLeftPt
                    effectiveHanging = lvlInfo.hangingPt
                }
            }

            return DocxParagraph(
                runs = ps.runs.toList(),
                alignment = ps.alignment,
                isBullet = effectiveIsBullet,
                numLabel = resolvedNumLabel,
                spaceBefore = ps.spaceBefore,
                spaceAfter = ps.spaceAfter,
                lineSpacingMult = ps.lineSpacingMult,
                indentLeftPt = effectiveIndentLeft,
                firstLineIndentPt = ps.firstLineIndentPt,
                hangingIndentPt = effectiveHanging,
                hasPageBreakBefore = ps.hasPageBreakBefore,
                hasBottomBorder = ps.hasBottomBorder,
                bottomBorderColor = ps.bottomBorderColor,
                bottomBorderWidthPt = ps.bottomBorderWidthPt,
                shadingColor = ps.shadingColor,
                images = ps.images.toList(),
                imageWidthPt = ps.images.firstOrNull()?.widthPt,
                imageHeightPt = ps.images.firstOrNull()?.heightPt
            )
        }

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            val name = parser.name ?: ""

            // Handle <mc:AlternateContent> Choice/Fallback skipping first
            if (eventType == XmlPullParser.START_TAG) {
                if (name == "mc:AlternateContent") {
                    seenChoiceStack.addLast(false)
                    eventType = parser.next()
                    continue
                } else if (name == "mc:Choice") {
                    if (seenChoiceStack.isNotEmpty()) {
                        seenChoiceStack[seenChoiceStack.lastIndex] = true
                    }
                    eventType = parser.next()
                    continue
                } else if (name == "mc:Fallback") {
                    if (seenChoiceStack.lastOrNull() == true || skipFallbackDepth > 0) {
                        skipFallbackDepth++
                        eventType = parser.next()
                        continue
                    }
                }
            } else if (eventType == XmlPullParser.END_TAG) {
                if (name == "mc:Fallback" && skipFallbackDepth > 0) {
                    skipFallbackDepth--
                    eventType = parser.next()
                    continue
                } else if (name == "mc:AlternateContent") {
                    if (seenChoiceStack.isNotEmpty()) seenChoiceStack.removeLast()
                    eventType = parser.next()
                    continue
                }
            }

            if (skipFallbackDepth > 0) {
                eventType = parser.next()
                continue
            }

            // Skip deleted tracked changes (<w:del>)
            if (eventType == XmlPullParser.START_TAG && name == "w:del") {
                delDepth++
                eventType = parser.next()
                continue
            } else if (eventType == XmlPullParser.END_TAG && name == "w:del") {
                if (delDepth > 0) delDepth--
                eventType = parser.next()
                continue
            }
            if (delDepth > 0) {
                eventType = parser.next()
                continue
            }

            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (name) {
                        "w:txbxContent" -> inTxbxDepth++

                        "w:pgSz" -> {
                            val w = parser.getAttributeValue(null, "w:w")?.toFloatOrNull()
                            val h = parser.getAttributeValue(null, "w:h")?.toFloatOrNull()
                            if (w != null && h != null) {
                                pageWidthPt = w * TWIPS_TO_PT
                                pageHeightPt = h * TWIPS_TO_PT
                            }
                        }
                        "w:pgMar" -> {
                            val left = parser.getAttributeValue(null, "w:left")?.toFloatOrNull()
                            val right = parser.getAttributeValue(null, "w:right")?.toFloatOrNull()
                            val top = parser.getAttributeValue(null, "w:top")?.toFloatOrNull()
                            val bottom = parser.getAttributeValue(null, "w:bottom")?.toFloatOrNull()
                            val header = parser.getAttributeValue(null, "w:header")?.toFloatOrNull()
                            val footer = parser.getAttributeValue(null, "w:footer")?.toFloatOrNull()
                            if (left != null) marginLeftPt = (left * TWIPS_TO_PT).coerceIn(14f, 160f)
                            if (right != null) marginRightPt = (right * TWIPS_TO_PT).coerceIn(14f, 160f)
                            if (top != null) marginTopPt = (top * TWIPS_TO_PT).coerceIn(14f, 160f)
                            if (bottom != null) marginBottomPt = (bottom * TWIPS_TO_PT).coerceIn(14f, 160f)
                            if (header != null) headerDistancePt = (header * TWIPS_TO_PT).coerceIn(10f, 100f)
                            if (footer != null) footerDistancePt = (footer * TWIPS_TO_PT).coerceIn(10f, 100f)
                            marginPt = marginLeftPt
                        }
                        "w:headerReference" -> {
                            val hType = parser.getAttributeValue(null, "w:type") ?: "default"
                            val rid = parser.getAttributeValue(
                                "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                                "id"
                            ) ?: parser.getAttributeValue(null, "r:id")
                            if (hType == "default" && rid != null) {
                                defaultHeaderTarget = relsMap[rid]
                            } else if (defaultHeaderTarget == null && rid != null) {
                                defaultHeaderTarget = relsMap[rid]
                            }
                        }
                        "w:footerReference" -> {
                            val fType = parser.getAttributeValue(null, "w:type") ?: "default"
                            val rid = parser.getAttributeValue(
                                "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                                "id"
                            ) ?: parser.getAttributeValue(null, "r:id")
                            if (fType == "default" && rid != null) {
                                defaultFooterTarget = relsMap[rid]
                            } else if (defaultFooterTarget == null && rid != null) {
                                defaultFooterTarget = relsMap[rid]
                            }
                        }

                        // Tables
                        "w:tbl" -> tblStack.addLast(TableBuildState())
                        "w:tblPr" -> inTblPr = true
                        "w:tblStyle" -> {
                            if (inTblPr) {
                                tblStack.lastOrNull()?.styleId = parser.getAttributeValue(null, "w:val")
                            }
                        }
                        "w:tblW" -> {
                            if (inTblPr) {
                                val tbl = tblStack.lastOrNull()
                                val w = parser.getAttributeValue(null, "w:w")?.toFloatOrNull()
                                val type = parser.getAttributeValue(null, "w:type") ?: "dxa"
                                if (tbl != null && w != null && w > 0f) {
                                    if (type == "pct") tbl.preferredWidthPct = (w / 5000f).coerceIn(0.05f, 1f)
                                    else if (type == "dxa") tbl.preferredWidthPt = w * TWIPS_TO_PT
                                }
                            }
                        }
                        "w:tblInd" -> {
                            if (inTblPr) {
                                val w = parser.getAttributeValue(null, "w:w")?.toFloatOrNull()
                                if (w != null) tblStack.lastOrNull()?.indentLeftPt = (w * TWIPS_TO_PT).coerceAtLeast(0f)
                            }
                        }
                        "w:tblBorders" -> if (inTblPr) inTblBorders = true
                        "w:tblCellMar" -> if (inTblPr) inTblCellMar = true
                        "w:tblGrid" -> inTblGrid = true
                        "w:gridCol" -> {
                            if (inTblGrid) {
                                val w = parser.getAttributeValue(null, "w:w")?.toFloatOrNull()
                                if (w != null) tblStack.lastOrNull()?.gridColWidths?.add(w * TWIPS_TO_PT)
                            }
                        }

                        // Rows & Cells
                        "w:tr" -> trStack.addLast(RowBuildState())
                        "w:trPr" -> inTrPr = true
                        "w:tblHeader" -> if (inTrPr) trStack.lastOrNull()?.isHeaderRow = true
                        "w:cantSplit" -> if (inTrPr) trStack.lastOrNull()?.cantSplit = true
                        "w:trHeight" -> {
                            if (inTrPr) {
                                val h = parser.getAttributeValue(null, "w:val")?.toFloatOrNull()
                                if (h != null) trStack.lastOrNull()?.minHeightPt = h * TWIPS_TO_PT
                            }
                        }
                        "w:tc" -> tcStack.addLast(CellBuildState())
                        "w:tcPr" -> inTcPr = true
                        "w:tcW" -> {
                            if (inTcPr) {
                                val w = parser.getAttributeValue(null, "w:w")?.toFloatOrNull()
                                val type = parser.getAttributeValue(null, "w:type") ?: "dxa"
                                if (w != null && w > 0f && type == "dxa") {
                                    tcStack.lastOrNull()?.preferredWidthPt = w * TWIPS_TO_PT
                                }
                            }
                        }
                        "w:gridSpan" -> {
                            if (inTcPr) {
                                val span = parser.getAttributeValue(null, "w:val")?.toIntOrNull()
                                if (span != null && span > 1) {
                                    tcStack.lastOrNull()?.gridSpan = span
                                }
                            }
                        }
                        "w:vMerge" -> {
                            if (inTcPr) {
                                val v = parser.getAttributeValue(null, "w:val") ?: "continue"
                                tcStack.lastOrNull()?.vMerge = v
                            }
                        }
                        "w:vAlign" -> {
                            if (inTcPr) {
                                tcStack.lastOrNull()?.vAlign = parser.getAttributeValue(null, "w:val")
                            }
                        }
                        "w:tcBorders" -> if (inTcPr) inTcBorders = true
                        "w:tcMar" -> if (inTcPr) inTcMar = true

                        // Paragraphs
                        "w:p" -> {
                            val ps = ParagraphState(defaults)
                            if (tcStack.isNotEmpty()) {
                                ps.spaceAfter = 1.5f
                                ps.lineSpacingMult = 1.15f
                            }
                            pStack.addLast(ps)
                        }
                        "w:pPr" -> inPPr = true
                        "w:pStyle" -> {
                            val curP = pStack.lastOrNull()
                            if (curP != null && inPPr) {
                                val sId = parser.getAttributeValue(null, "w:val")
                                curP.styleId = sId
                                val resolved = stylesBundle.getResolvedStyle(sId)
                                if (resolved != null) {
                                    resolved.alignment?.let { curP.alignment = it }
                                    resolved.spaceBeforePt?.let { curP.spaceBefore = it }
                                    resolved.spaceAfterPt?.let { curP.spaceAfter = it }
                                    resolved.lineSpacingMult?.let { curP.lineSpacingMult = it }
                                    resolved.indentLeftPt?.let { curP.indentLeftPt = it }
                                    resolved.firstLineIndentPt?.let { curP.firstLineIndentPt = it }
                                    resolved.numId?.let { curP.numId = it }
                                    resolved.ilvl?.let { curP.ilvl = it }
                                    curP.pDefaultRPr.applyFrom(defaults, resolved)
                                } else {
                                    curP.pDefaultRPr.applyBuiltInHeadingFallback(sId)
                                }
                                if (resolved?.fontSizePt == null) {
                                    curP.pDefaultRPr.applyBuiltInHeadingFallback(sId)
                                    val low = sId?.lowercase(Locale.US) ?: ""
                                    when {
                                        low.contains("title") -> {
                                            curP.alignment = curP.alignment ?: "center"
                                            curP.spaceBefore = curP.spaceBefore ?: 12f
                                            curP.spaceAfter = curP.spaceAfter ?: 8f
                                        }
                                        low.contains("heading1") || low.contains("heading 1") -> {
                                            curP.spaceBefore = curP.spaceBefore ?: 12f
                                            curP.spaceAfter = curP.spaceAfter ?: 6f
                                        }
                                        low.contains("heading2") || low.contains("heading 2") -> {
                                            curP.spaceBefore = curP.spaceBefore ?: 10f
                                            curP.spaceAfter = curP.spaceAfter ?: 4f
                                        }
                                        low.contains("heading3") || low.contains("heading 3") -> {
                                            curP.spaceBefore = curP.spaceBefore ?: 8f
                                            curP.spaceAfter = curP.spaceAfter ?: 3f
                                        }
                                    }
                                }
                            }
                        }
                        "w:jc" -> {
                            val valJc = parser.getAttributeValue(null, "w:val")
                            if (inTblPr && !inPPr) {
                                tblStack.lastOrNull()?.alignment = valJc
                            } else if (inPPr) {
                                pStack.lastOrNull()?.alignment = valJc
                            }
                        }
                        "w:spacing" -> {
                            if (inPPr) {
                                val curP = pStack.lastOrNull()
                                val before = parser.getAttributeValue(null, "w:before")?.toFloatOrNull()
                                val after = parser.getAttributeValue(null, "w:after")?.toFloatOrNull()
                                val line = parser.getAttributeValue(null, "w:line")?.toFloatOrNull()
                                val lineRule = parser.getAttributeValue(null, "w:lineRule") ?: "auto"
                                if (curP != null) {
                                    if (before != null) curP.spaceBefore = before * TWIPS_TO_PT
                                    if (after != null) curP.spaceAfter = after * TWIPS_TO_PT
                                    if (line != null && (lineRule == "auto" || lineRule.isBlank())) {
                                        curP.lineSpacingMult = (line / 240f).coerceIn(0.9f, 2.5f)
                                    }
                                }
                            }
                        }
                        "w:ind" -> {
                            if (inPPr) {
                                val curP = pStack.lastOrNull()
                                val left = parser.getAttributeValue(null, "w:left")?.toFloatOrNull()
                                val firstLine = parser.getAttributeValue(null, "w:firstLine")?.toFloatOrNull()
                                val hanging = parser.getAttributeValue(null, "w:hanging")?.toFloatOrNull()
                                if (curP != null) {
                                    if (left != null) curP.indentLeftPt = (left * TWIPS_TO_PT).coerceIn(0f, 180f)
                                    if (firstLine != null) curP.firstLineIndentPt = firstLine * TWIPS_TO_PT
                                    else if (hanging != null) {
                                        curP.hangingIndentPt = (hanging * TWIPS_TO_PT).coerceIn(8f, 48f)
                                        curP.firstLineIndentPt = -(hanging * TWIPS_TO_PT)
                                    }
                                }
                            }
                        }
                        "w:pageBreakBefore" -> {
                            if (inPPr) pStack.lastOrNull()?.hasPageBreakBefore = true
                        }
                        "w:pBdr" -> if (inPPr) inPBdr = true
                        "w:numPr" -> if (inPPr) pStack.lastOrNull()?.isBullet = true
                        "w:numId" -> {
                            if (inPPr) {
                                val nId = parser.getAttributeValue(null, "w:val")?.toIntOrNull()
                                if (nId != null) pStack.lastOrNull()?.numId = nId
                            }
                        }
                        "w:ilvl" -> {
                            if (inPPr) {
                                val lvl = parser.getAttributeValue(null, "w:val")?.toIntOrNull()
                                if (lvl != null) pStack.lastOrNull()?.ilvl = lvl
                            }
                        }

                        // Scoped shading
                        "w:shd" -> {
                            val fill = DocxMetadataParser.resolveColorAttr(
                                parser.getAttributeValue(null, "w:fill"),
                                parser.getAttributeValue(null, "w:themeFill"),
                                themeColors
                            )
                            if (fill != null) {
                                when {
                                    inRPr -> curRunRPr.highlightColor = fill
                                    inPPr -> pStack.lastOrNull()?.shadingColor = fill
                                    inTcPr -> tcStack.lastOrNull()?.shade = fill
                                }
                            }
                        }

                        // Scoped borders & cell margins (supports legacy w:left/w:right and OOXML w:start/w:end)
                        "w:top", "w:left", "w:start", "w:bottom", "w:right", "w:end", "w:insideH", "w:insideV" -> {
                            val normalizedEdge = when (name) {
                                "w:start" -> "w:left"
                                "w:end" -> "w:right"
                                else -> name
                            }
                            when {
                                inTblBorders -> {
                                    val b = DocxMetadataParser.parseBorderTag(parser, themeColors)
                                    val tbl = tblStack.lastOrNull()
                                    if (tbl != null) {
                                        when (normalizedEdge) {
                                            "w:top" -> tbl.borderTop = b
                                            "w:left" -> tbl.borderLeft = b
                                            "w:bottom" -> tbl.borderBottom = b
                                            "w:right" -> tbl.borderRight = b
                                            "w:insideH" -> tbl.borderInsideH = b
                                            "w:insideV" -> tbl.borderInsideV = b
                                        }
                                    }
                                }
                                inTcBorders -> {
                                    val b = DocxMetadataParser.parseBorderTag(parser, themeColors)
                                    val cell = tcStack.lastOrNull()
                                    if (cell != null) {
                                        when (normalizedEdge) {
                                            "w:top" -> cell.borderTop = b
                                            "w:left" -> cell.borderLeft = b
                                            "w:bottom" -> cell.borderBottom = b
                                            "w:right" -> cell.borderRight = b
                                        }
                                    }
                                }
                                inPBdr && normalizedEdge == "w:bottom" -> {
                                    val b = DocxMetadataParser.parseBorderTag(parser, themeColors)
                                    val curP = pStack.lastOrNull()
                                    if (curP != null && b.isVisible) {
                                        curP.hasBottomBorder = true
                                        curP.bottomBorderColor = b.color
                                        curP.bottomBorderWidthPt = b.widthPt
                                    }
                                }
                                inTblCellMar -> {
                                    val pt = parser.getAttributeValue(null, "w:w")?.toFloatOrNull()?.times(TWIPS_TO_PT)
                                    val tbl = tblStack.lastOrNull()
                                    if (tbl != null && pt != null) {
                                        when (normalizedEdge) {
                                            "w:top" -> tbl.marTop = pt
                                            "w:bottom" -> tbl.marBottom = pt
                                            "w:left" -> tbl.marLeft = pt
                                            "w:right" -> tbl.marRight = pt
                                        }
                                    }
                                }
                                inTcMar -> {
                                    val pt = parser.getAttributeValue(null, "w:w")?.toFloatOrNull()?.times(TWIPS_TO_PT)
                                    val cell = tcStack.lastOrNull()
                                    if (cell != null && pt != null) {
                                        when (name) {
                                            "w:top" -> cell.marTop = pt
                                            "w:bottom" -> cell.marBottom = pt
                                            "w:left" -> cell.marLeft = pt
                                            "w:right" -> cell.marRight = pt
                                        }
                                    }
                                }
                            }
                        }

                        // Simple & Complex Fields (for header/footer PAGE & NUMPAGES)
                        "w:fldSimple" -> {
                            activeSimpleFieldInstr = parser.getAttributeValue(null, "w:instr")
                        }
                        "w:fldChar" -> {
                            when (parser.getAttributeValue(null, "w:fldCharType")) {
                                "begin" -> {
                                    activeComplexFieldInstr = ""
                                    insideFieldResult = false
                                }
                                "separate" -> insideFieldResult = true
                                "end" -> {
                                    activeComplexFieldInstr = null
                                    insideFieldResult = false
                                }
                            }
                        }
                        "w:instrText" -> {
                            inInstrText = true
                            val instr = parser.nextText()
                            if (activeComplexFieldInstr != null) {
                                activeComplexFieldInstr += " $instr"
                            }
                            inInstrText = false
                        }

                        // Runs & Properties
                        "w:r" -> {
                            inRun = true
                            val base = pStack.lastOrNull()?.pDefaultRPr
                            if (base != null) {
                                curRunRPr.copyFrom(base)
                            } else {
                                curRunRPr.applyFrom(defaults, null)
                            }
                            textBuffer.setLength(0)
                        }
                        "w:rPr" -> inRPr = true
                        "w:rStyle" -> {
                            if (inRPr) {
                                val charStyle = stylesBundle.getResolvedStyle(parser.getAttributeValue(null, "w:val"))
                                if (charStyle != null) {
                                    val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                    if (target != null) {
                                        charStyle.fontName?.let { target.fontName = it }
                                        charStyle.fontSizePt?.let { target.fontSize = it }
                                        charStyle.isBold?.let { target.isBold = it }
                                        charStyle.isItalic?.let { target.isItalic = it }
                                        charStyle.isUnderline?.let { target.isUnderline = it }
                                        charStyle.isStrike?.let { target.isStrike = it }
                                        charStyle.fontColor?.let { target.fontColor = it }
                                    }
                                }
                            }
                        }
                        "w:rFonts" -> {
                            if (inRPr) {
                                val fn = parser.getAttributeValue(null, "w:ascii")
                                    ?: parser.getAttributeValue(null, "w:hAnsi")
                                    ?: parser.getAttributeValue(null, "w:cs")
                                if (fn != null) {
                                    val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                    target?.fontName = fn
                                }
                            }
                        }
                        "w:b" -> {
                            if (inRPr) {
                                val bVal = DocxMetadataParser.parseOnOff(parser.getAttributeValue(null, "w:val"))
                                val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                target?.isBold = bVal
                            }
                        }
                        "w:i" -> {
                            if (inRPr) {
                                val iVal = DocxMetadataParser.parseOnOff(parser.getAttributeValue(null, "w:val"))
                                val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                target?.isItalic = iVal
                            }
                        }
                        "w:u" -> {
                            if (inRPr) {
                                val uAttr = parser.getAttributeValue(null, "w:val")
                                val uVal = uAttr == null || (uAttr != "none" && uAttr != "0" && uAttr != "false")
                                val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                target?.isUnderline = uVal
                            }
                        }
                        "w:strike", "w:dstrike" -> {
                            if (inRPr) {
                                val sVal = DocxMetadataParser.parseOnOff(parser.getAttributeValue(null, "w:val"))
                                val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                target?.isStrike = sVal
                            }
                        }
                        "w:sz" -> {
                            if (inRPr) {
                                val halfPt = parser.getAttributeValue(null, "w:val")?.toFloatOrNull()
                                if (halfPt != null) {
                                    val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                    target?.fontSize = (halfPt / 2f).coerceIn(4f, 96f)
                                }
                            }
                        }
                        "w:color" -> {
                            if (inRPr) {
                                val c = DocxMetadataParser.resolveColorAttr(
                                    parser.getAttributeValue(null, "w:val"),
                                    parser.getAttributeValue(null, "w:themeColor"),
                                    themeColors
                                )
                                if (c != null) {
                                    val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                    target?.fontColor = c
                                }
                            }
                        }
                        "w:highlight" -> {
                            if (inRPr) {
                                val hlColor = mapHighlightName(parser.getAttributeValue(null, "w:val"))
                                val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                if (hlColor != null) target?.highlightColor = hlColor
                            }
                        }
                        "w:vertAlign" -> {
                            if (inRPr) {
                                val va = parser.getAttributeValue(null, "w:val")
                                val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                target?.vertAlign = va
                            }
                        }
                        "w:vanish" -> {
                            if (inRPr) {
                                val hidden = DocxMetadataParser.parseOnOff(parser.getAttributeValue(null, "w:val"))
                                val target = if (inPPr && !inRun) pStack.lastOrNull()?.pDefaultRPr else curRunRPr
                                target?.isHidden = hidden
                            }
                        }

                        // Special Characters, Symbols, Breaks, Math, Images
                        "w:sym" -> {
                            val symFont = parser.getAttributeValue(null, "w:font")
                            val symChar = parser.getAttributeValue(null, "w:char")
                            val resolvedSym = DocxSymbolMapper.resolveSym(symFont, symChar)
                            if (resolvedSym.isNotEmpty()) {
                                // Append directly via symbol-neutral run or current buffer normalized
                                flushRunBuffer()
                                pStack.lastOrNull()?.runs?.add(
                                    DocxRun(
                                        text = resolvedSym,
                                        isBold = curRunRPr.isBold,
                                        isItalic = curRunRPr.isItalic,
                                        isUnderline = curRunRPr.isUnderline,
                                        isStrike = curRunRPr.isStrike,
                                        fontSize = curRunRPr.fontSize,
                                        fontColor = curRunRPr.fontColor,
                                        highlightColor = curRunRPr.highlightColor,
                                        fontName = null,
                                        vertAlign = curRunRPr.vertAlign
                                    )
                                )
                            }
                        }
                        "w:noBreakHyphen" -> textBuffer.append("-")
                        "w:tab" -> textBuffer.append("    ")
                        "w:cr" -> textBuffer.append("\n")
                        "w:br" -> {
                            val brType = parser.getAttributeValue(null, "w:type")
                            if (brType == "page") {
                                flushRunBuffer()
                                val curP = pStack.lastOrNull()
                                if (tblStack.isEmpty() && inTxbxDepth == 0) {
                                    if (curP != null && (curP.runs.isNotEmpty() || curP.images.isNotEmpty())) {
                                        elements.add(DocxElement.Paragraph(buildDocxParagraph(curP)))
                                        curP.runs.clear()
                                        curP.images.clear()
                                    }
                                    elements.add(DocxElement.PageBreak)
                                }
                            } else if (brType == null || brType == "textWrapping") {
                                textBuffer.append("\n")
                            }
                        }
                        "w:t", "m:t" -> {
                            if (!inInstrText) {
                                val rawText = parser.nextText()
                                val activeInstr = (activeSimpleFieldInstr ?: if (insideFieldResult) activeComplexFieldInstr else null)?.uppercase(Locale.US)
                                when {
                                    activeInstr != null && Regex("\\bNUMPAGES\\b").containsMatchIn(activeInstr) -> textBuffer.append("{{NUMPAGES}}")
                                    activeInstr != null && Regex("\\bPAGE\\b").containsMatchIn(activeInstr) -> textBuffer.append("{{PAGE}}")
                                    else -> textBuffer.append(rawText)
                                }
                            }
                        }

                        // Images (DrawingML & VML)
                        "wp:extent" -> {
                            val cx = parser.getAttributeValue(null, "cx")?.toFloatOrNull()
                            val cy = parser.getAttributeValue(null, "cy")?.toFloatOrNull()
                            if (cx != null && cy != null) {
                                pStack.lastOrNull()?.apply {
                                    pendingExtentW = cx / 12700f
                                    pendingExtentH = cy / 12700f
                                }
                            }
                        }
                        "a:blip" -> {
                            val embedId = parser.getAttributeValue(
                                "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                                "embed"
                            ) ?: parser.getAttributeValue(null, "r:embed")
                            val target = embedId?.let { relsMap[it] }
                            val curP = pStack.lastOrNull()
                            if (target != null && curP != null) {
                                curP.images.add(
                                    DocxImageRef(
                                        targetPath = target,
                                        widthPt = curP.pendingExtentW,
                                        heightPt = curP.pendingExtentH
                                    )
                                )
                                curP.pendingExtentW = null
                                curP.pendingExtentH = null
                            }
                        }
                        "v:imagedata" -> {
                            val rid = parser.getAttributeValue(
                                "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                                "id"
                            ) ?: parser.getAttributeValue(null, "r:id")
                            val target = rid?.let { relsMap[it] }
                            val curP = pStack.lastOrNull()
                            if (target != null && curP != null) {
                                curP.images.add(DocxImageRef(targetPath = target))
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    when (name) {
                        "w:txbxContent" -> if (inTxbxDepth > 0) inTxbxDepth--
                        "w:fldSimple" -> activeSimpleFieldInstr = null
                        "w:tblPr" -> inTblPr = false
                        "w:tblBorders" -> inTblBorders = false
                        "w:tblCellMar" -> inTblCellMar = false
                        "w:tblGrid" -> inTblGrid = false
                        "w:trPr" -> inTrPr = false
                        "w:tcPr" -> inTcPr = false
                        "w:tcBorders" -> inTcBorders = false
                        "w:tcMar" -> inTcMar = false
                        "w:pPr" -> inPPr = false
                        "w:pBdr" -> inPBdr = false
                        "w:rPr" -> inRPr = false

                        "w:r" -> {
                            flushRunBuffer()
                            inRun = false
                        }
                        "w:p" -> {
                            flushRunBuffer()
                            val finishedP = pStack.removeLastOrNull()
                            if (finishedP != null) {
                                val built = buildDocxParagraph(finishedP)
                                when {
                                    inTxbxDepth > 0 -> {
                                        // Place textbox paragraph cleanly into parent cell or main stream
                                        if (tcStack.isNotEmpty() && tblStack.size <= tcStack.size) {
                                            tcStack.last().paragraphs.add(built)
                                        } else {
                                            elements.add(DocxElement.Paragraph(built))
                                        }
                                    }
                                    tcStack.isNotEmpty() && pStack.isEmpty() -> {
                                        tcStack.last().paragraphs.add(built)
                                    }
                                    tblStack.isEmpty() && pStack.isEmpty() -> {
                                        elements.add(DocxElement.Paragraph(built))
                                    }
                                    tcStack.isNotEmpty() -> {
                                        tcStack.last().paragraphs.add(built)
                                    }
                                }
                            }
                        }
                        "w:tc" -> {
                            val cellState = tcStack.removeLastOrNull()
                            if (cellState != null) {
                                val cell = DocxTableCell(
                                    paragraphs = cellState.paragraphs.toList(),
                                    shadingColor = cellState.shade,
                                    preferredWidthPt = cellState.preferredWidthPt,
                                    gridSpan = cellState.gridSpan,
                                    vMerge = cellState.vMerge,
                                    vAlign = cellState.vAlign,
                                    borders = cellState.buildBorders(),
                                    margins = cellState.buildMargins()
                                )
                                trStack.lastOrNull()?.cells?.add(cell)
                            }
                        }
                        "w:tr" -> {
                            val rowState = trStack.removeLastOrNull()
                            if (rowState != null && rowState.cells.isNotEmpty()) {
                                tblStack.lastOrNull()?.rows?.add(
                                    DocxTableRow(
                                        cells = rowState.cells.toList(),
                                        isHeaderRow = rowState.isHeaderRow,
                                        cantSplit = rowState.cantSplit,
                                        minHeightPt = rowState.minHeightPt
                                    )
                                )
                            }
                        }
                        "w:tbl" -> {
                            val tblState = tblStack.removeLastOrNull()
                            if (tblState != null && tblState.rows.isNotEmpty()) {
                                val builtTbl = DocxTable(
                                    rows = tblState.rows.toList(),
                                    gridColWidths = tblState.gridColWidths.toList(),
                                    hasBorders = true,
                                    styleId = tblState.styleId,
                                    preferredWidthPt = tblState.preferredWidthPt,
                                    preferredWidthPct = tblState.preferredWidthPct,
                                    alignment = tblState.alignment,
                                    indentLeftPt = tblState.indentLeftPt,
                                    inlineBorders = tblState.buildBorders(),
                                    cellMargins = tblState.buildMargins()
                                )
                                if (tcStack.isEmpty()) {
                                    elements.add(DocxElement.Table(builtTbl))
                                } else {
                                    // Flatten nested sub-table paragraphs into parent cell so content is never lost
                                    val parentCell = tcStack.last()
                                    for (subRow in builtTbl.rows) {
                                        val rowRuns = mutableListOf<DocxRun>()
                                        for ((idx, subCell) in subRow.cells.withIndex()) {
                                            if (idx > 0 && rowRuns.isNotEmpty()) {
                                                rowRuns.add(DocxRun(" | "))
                                            }
                                            for (subP in subCell.paragraphs) {
                                                rowRuns.addAll(subP.runs)
                                            }
                                        }
                                        if (rowRuns.isNotEmpty()) {
                                            parentCell.paragraphs.add(DocxParagraph(runs = rowRuns))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        return DocxData(
            elements = elements,
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt,
            marginPt = marginPt,
            marginTopPt = marginTopPt,
            marginBottomPt = marginBottomPt,
            marginLeftPt = marginLeftPt,
            marginRightPt = marginRightPt,
            headerDistancePt = headerDistancePt,
            footerDistancePt = footerDistancePt,
            defaultHeaderTarget = defaultHeaderTarget,
            defaultFooterTarget = defaultFooterTarget
        )
    }

    private fun mapHighlightName(hl: String?): Int? {
        return when (hl?.lowercase(Locale.US)) {
            "yellow" -> 0xFFFFF59D.toInt()
            "cyan" -> 0xFF80DEEA.toInt()
            "green" -> 0xFFA5D6A7.toInt()
            "magenta", "pink" -> 0xFFF48FB1.toInt()
            "blue" -> 0xFF90CAF9.toInt()
            "red" -> 0xFFEF9A9A.toInt()
            "lightgray", "lightGray" -> 0xFFE2E8F0.toInt()
            "darkgray", "darkGray" -> 0xFFCBD5E1.toInt()
            else -> null
        }
    }

    private fun resolveTypeface(fontName: String?, isBold: Boolean, isItalic: Boolean): Typeface {
        return DocxFontResolver.resolve(fontName, isBold, isItalic)
    }

    private fun layoutRunsIntoLines(
        runs: List<DocxRun>,
        maxWidth: Float,
        lineSpacingMult: Float = 1.15f
    ): List<VisualLine> {
        val lines = mutableListOf<VisualLine>()
        var currentSpans = mutableListOf<VisualSpan>()
        var currentLineWidth = 0f
        var maxFontSizeInLine = 0f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val safeMaxWidth = maxWidth.coerceAtLeast(16f)

        fun pushLine(hardBreak: Boolean) {
            val resolvedFont = if (maxFontSizeInLine > 0f) maxFontSizeInLine else 11f
            lines.add(VisualLine(currentSpans.toList(), currentLineWidth, resolvedFont, hardBreak))
            currentSpans = mutableListOf()
            currentLineWidth = 0f
            maxFontSizeInLine = 0f
        }

        for (run in runs) {
            val effSize = when (run.vertAlign) {
                "superscript", "subscript" -> (run.fontSize * 0.68f).coerceAtLeast(5.5f)
                else -> run.fontSize
            }
            paint.textSize = effSize
            paint.typeface = resolveTypeface(run.fontName, run.isBold, run.isItalic)

            val hardSegments = run.text.split('\n')
            for ((segIdx, segment) in hardSegments.withIndex()) {
                if (segIdx > 0) {
                    pushLine(hardBreak = true)
                }
                if (segment.isEmpty()) continue

                val tokens = segment.split(Regex("(?<=\\s)|(?=\\s)")).filter { it.isNotEmpty() }
                for (token in tokens) {
                    val tokenW = measureTextWithSymbolFallback(token, paint)

                    // Skip pure leading whitespace at the start of a wrapped line
                    if (currentSpans.isEmpty() && token.isBlank() && segIdx == 0 && lines.isNotEmpty()) {
                        continue
                    }

                    if (currentLineWidth + tokenW > safeMaxWidth && currentSpans.isNotEmpty() && token.isNotBlank()) {
                        pushLine(hardBreak = false)
                    }

                    // Fast character-level split via Paint.breakText if an unbreakable token exceeds safeMaxWidth
                    if (tokenW > safeMaxWidth && token.isNotBlank()) {
                        var startIdx = 0
                        while (startIdx < token.length) {
                            val availW = (safeMaxWidth - currentLineWidth).coerceAtLeast(effSize)
                            val count = paint.breakText(token, startIdx, token.length, true, availW, null).coerceAtLeast(1)
                            val chunk = token.substring(startIdx, (startIdx + count).coerceAtMost(token.length))
                            val chunkW = measureTextWithSymbolFallback(chunk, paint)
                            currentSpans.add(run.toVisualSpan(chunk, effSize))
                            currentLineWidth += chunkW
                            if (run.fontSize > maxFontSizeInLine) maxFontSizeInLine = run.fontSize
                            startIdx += chunk.length
                            if (startIdx < token.length) {
                                pushLine(hardBreak = false)
                            }
                        }
                        continue
                    }

                    currentSpans.add(run.toVisualSpan(token, effSize))
                    currentLineWidth += tokenW
                    if (run.fontSize > maxFontSizeInLine) maxFontSizeInLine = run.fontSize
                }
            }
        }
        if (currentSpans.isNotEmpty()) {
            val resolvedFont = if (maxFontSizeInLine > 0f) maxFontSizeInLine else 11f
            lines.add(VisualLine(currentSpans.toList(), currentLineWidth, resolvedFont, isHardBreak = true))
        }
        return lines
    }

    private fun DocxRun.toVisualSpan(piece: String, effectiveSize: Float): VisualSpan {
        return VisualSpan(
            text = piece,
            isBold = isBold,
            isItalic = isItalic,
            isUnderline = isUnderline,
            isStrike = isStrike,
            fontSize = fontSize,
            effectiveFontSize = effectiveSize,
            color = fontColor,
            highlightColor = highlightColor,
            fontName = fontName,
            vertAlign = vertAlign
        )
    }

    private data class VisualSpan(
        val text: String,
        val isBold: Boolean,
        val isItalic: Boolean,
        val isUnderline: Boolean,
        val isStrike: Boolean,
        val fontSize: Float,
        val effectiveFontSize: Float,
        val color: Int?,
        val highlightColor: Int?,
        val fontName: String? = null,
        val vertAlign: String? = null
    )

    private data class VisualLine(
        val spans: List<VisualSpan>,
        val totalWidth: Float,
        val maxFontSize: Float,
        val isHardBreak: Boolean = false
    )

    data class DocxImageRef(
        val targetPath: String,
        val widthPt: Float? = null,
        val heightPt: Float? = null
    )

    data class CellBordersOverride(
        val top: BorderSpec? = null,
        val left: BorderSpec? = null,
        val bottom: BorderSpec? = null,
        val right: BorderSpec? = null
    )

    sealed class DocxElement {
        object PageBreak : DocxElement()
        data class Paragraph(val paragraph: DocxParagraph) : DocxElement()
        data class Table(val table: DocxTable) : DocxElement()
    }

    data class DocxRun(
        val text: String,
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val isUnderline: Boolean = false,
        val isStrike: Boolean = false,
        val fontSize: Float = 11f,
        val fontColor: Int? = null,
        val highlightColor: Int? = null,
        val fontName: String? = null,
        val vertAlign: String? = null
    )

    data class DocxParagraph(
        val runs: List<DocxRun>,
        val alignment: String? = null,
        val isBullet: Boolean = false,
        val numLabel: String? = null,
        val spaceBefore: Float? = null,
        val spaceAfter: Float? = null,
        val lineSpacingMult: Float = 1.15f,
        val indentLeftPt: Float? = null,
        val firstLineIndentPt: Float? = null,
        val hangingIndentPt: Float = 16f,
        val hasPageBreakBefore: Boolean = false,
        val hasBottomBorder: Boolean = false,
        val bottomBorderColor: Int? = null,
        val bottomBorderWidthPt: Float = 1f,
        val shadingColor: Int? = null,
        val images: List<DocxImageRef> = emptyList(),
        val image: Bitmap? = null,
        val imageWidthPt: Float? = null,
        val imageHeightPt: Float? = null
    )

    data class DocxTableCell(
        val paragraphs: List<DocxParagraph>,
        val shadingColor: Int? = null,
        val preferredWidthPt: Float? = null,
        val gridSpan: Int = 1,
        val vMerge: String? = null,
        val vAlign: String? = null,
        val borders: CellBordersOverride? = null,
        val margins: CellMarginsSpec? = null
    )

    data class DocxTableRow(
        val cells: List<DocxTableCell>,
        val isHeaderRow: Boolean = false,
        val cantSplit: Boolean = false,
        val minHeightPt: Float? = null
    )

    data class DocxTable(
        val rows: List<DocxTableRow>,
        val gridColWidths: List<Float> = emptyList(),
        val hasBorders: Boolean = true,
        val styleId: String? = null,
        val preferredWidthPt: Float? = null,
        val preferredWidthPct: Float? = null,
        val alignment: String? = null,
        val indentLeftPt: Float = 0f,
        val inlineBorders: TableBordersSpec? = null,
        val cellMargins: CellMarginsSpec? = null
    )
}
