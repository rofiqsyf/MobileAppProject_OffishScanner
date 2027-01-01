package com.offish.app.engine.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.Deflater
import java.util.zip.ZipInputStream

class PdfToWordConverterTest {

    @Test
    fun testPdfTextExtractorReadsUncompressedAndFlateStreamsWithToUnicode() {
        val contentText = """
            BT
            /F1 18 Tf
            72 760 Td
            (Laporan Keuangan) Tj
            0 -28 Td
            /F2 11 Tf
            (Total: Rp 1.500.000) Tj
            ET
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val deflater = Deflater()
        deflater.setInput(contentText)
        deflater.finish()
        val compressed = ByteArray(contentText.size * 2)
        val compLen = deflater.deflate(compressed)
        deflater.end()
        val compressedSlice = compressed.copyOf(compLen)

        val header = """
            %PDF-1.4
            1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj
            2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj
            3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >> endobj
            4 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >> endobj
            5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj
            6 0 obj << /Filter /FlateDecode /Length $compLen >>
            stream
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val footer = "\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1)
        val fullPdf = header + "\n".toByteArray(Charsets.ISO_8859_1) + compressedSlice + footer

        val pages = PdfTextExtractor.extractPagesFromBytes(fullPdf)
        assertEquals(1, pages.size)
        val lines = pages[0].lines
        assertEquals(2, lines.size)
        assertEquals("Laporan Keuangan", lines[0].text)
        assertTrue(lines[0].isBold)
        assertEquals(18f, lines[0].fontSize, 0.1f)
        assertEquals("Total: Rp 1.500.000", lines[1].text)
        assertFalse(lines[1].isBold)
    }

    @Test
    fun testPdfToWordGeneratesValidDocxArchiveAndRoundTrips() {
        val nativeLines = listOf(
            ExtractedPdfLine("FAKTUR PENJUALAN", x = 72f, y = 760f, fontSize = 18f, isBold = true),
            ExtractedPdfLine("Barang", x = 72f, y = 710f, fontSize = 11f, isBold = true),
            ExtractedPdfLine("Harga", x = 320f, y = 710f, fontSize = 11f, isBold = true),
            ExtractedPdfLine("Printer Laser", x = 72f, y = 690f, fontSize = 11f, isBold = false),
            ExtractedPdfLine("Rp 2.400.000", x = 320f, y = 690f, fontSize = 11f, isBold = false),
            ExtractedPdfLine("Catatan: Barang & garansi \u0000resmi.", x = 72f, y = 650f, fontSize = 11f, isBold = false)
        )

        val blocks = PdfToWordConverter.buildBlocksFromNativeLines(nativeLines, 595f)
        assertTrue(blocks.any { it is DocxPageBlock.Heading })
        assertTrue(blocks.any { it is DocxPageBlock.Table })
        assertTrue(blocks.any { it is DocxPageBlock.Paragraph })

        val docxBytes = PdfToWordConverter.buildDocxBytesFromPages(
            pages = listOf(
                StructuredDocxPage(0, 595f, 842f, blocks),
                StructuredDocxPage(1, 595f, 842f, listOf(DocxPageBlock.PageImage(byteArrayOf(0xFF.toByte(), 0xD8.toByte()), 595f, 842f)))
            )
        )

        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        assertNotNull(entries["[Content_Types].xml"])
        assertNotNull(entries["_rels/.rels"])
        assertNotNull(entries["word/_rels/document.xml.rels"])
        assertNotNull(entries["word/styles.xml"])
        assertNotNull(entries["word/document.xml"])
        assertNotNull(entries["word/media/page_1.jpg"])

        val docXml = String(entries["word/document.xml"]!!, Charsets.UTF_8)
        assertFalse("Control chars must be stripped from XML", docXml.contains("\u0000"))

        val stylesBundle = DocxMetadataParser.parseStyles(String(entries["word/styles.xml"]!!, Charsets.UTF_8))
        val relsMap = WordToPdfConverter.parseRels(String(entries["word/_rels/document.xml.rels"]!!, Charsets.UTF_8))
        val parsedBack = WordToPdfConverter.parseDocxXml(docXml, relsMap = relsMap, stylesBundle = stylesBundle)

        assertTrue(parsedBack.elements.any { it is WordToPdfConverter.DocxElement.Table })
        assertTrue(parsedBack.elements.any { it is WordToPdfConverter.DocxElement.PageBreak })
    }

    @Test
    fun testVectorTableGridAndSameRowColumnsReconstructProportionalDocxTable() {
        // PDF content stream with shaded header box, vertical & horizontal grid lines, and 3 columns on the SAME Y!
        val stream = """
            q
            0.91 0.94 0.98 rg
            60 700 460 24 re f
            0.2 0.25 0.33 RG
            0.75 w
            60 676 m 520 676 l S
            60 700 m 520 700 l S
            60 724 m 520 724 l S
            60 676 m 60 724 l S
            115 676 m 115 724 l S
            400 676 m 400 724 l S
            520 676 m 520 724 l S
            Q
            BT
            /F1 11 Tf
            1 0 0 1 70 708 Tm (No) Tj
            1 0 0 1 125 708 Tm (Deskripsi Pekerjaan & Layanan) Tj
            1 0 0 1 412 708 Tm (Subtotal) Tj
            /F2 11 Tf
            1 0 0 1 70 684 Tm (1) Tj
            1 0 0 1 125 684 Tm (Lisensi Sistem Pemindai Offline) Tj
            1 0 0 1 412 684 Tm (Rp 3.500.000) Tj
            ET
        """.trimIndent()
        val streamBytes = stream.toByteArray(Charsets.ISO_8859_1)

        val pdfText = """
            %PDF-1.4
            1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj
            2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj
            3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >> endobj
            4 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >> endobj
            5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj
            6 0 obj << /Length ${streamBytes.size} >>
            stream
            $stream
            endstream
            endobj
            %%EOF
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val extractedPages = PdfTextExtractor.extractPagesFromBytes(pdfText)
        assertEquals(1, extractedPages.size)
        val page = extractedPages[0]
        // 3 separate cells on row 1 + 3 separate cells on row 2 = 6 extracted cell lines (NOT 2 flattened lines!)
        assertEquals(6, page.lines.size)
        assertTrue("Vector grid segments must be extracted", page.vectorLines.size >= 6)
        assertTrue("Header shading rectangle must be extracted", page.filledRects.isNotEmpty())

        val blocks = PdfToWordConverter.buildBlocksFromNativeLines(
            lines = page.lines,
            pageWidthPt = page.widthPt,
            vectorLines = page.vectorLines,
            filledRects = page.filledRects
        )
        val tableBlock = blocks.filterIsInstance<DocxPageBlock.Table>().firstOrNull()
        assertNotNull("Expected reconstructed DocxPageBlock.Table", tableBlock)
        assertEquals(2, tableBlock!!.rows.size)
        assertEquals(listOf("No", "Deskripsi Pekerjaan & Layanan", "Subtotal"), tableBlock.rows[0])
        assertEquals(listOf("1", "Lisensi Sistem Pemindai Offline", "Rp 3.500.000"), tableBlock.rows[1])
        assertTrue(tableBlock.hasVisibleBorders)
        assertEquals(3, tableBlock.colWidthsTwips.size)
        // Column 2 (width 285pt: 115..400) must be > 4x wider than Column 1 (width 55pt: 60..115)!
        assertTrue(
            "Proportional column widths must preserve narrow 'No' and wide 'Deskripsi': ${tableBlock.colWidthsTwips}",
            tableBlock.colWidthsTwips[1] > tableBlock.colWidthsTwips[0] * 3
        )
        assertEquals("right", tableBlock.styledCells[1][2].alignment)
    }

    @Test
    fun testTabulaLatticeMergedCellsVectorUnderlineColorAndStrictEcma376Ordering() {
        // 1. Colored + vector-underlined heading at y=760
        // 2. 3x3 Tabula vector lattice (x = 60, 180, 360, 500; y = 652, 676, 700, 724):
        //    - Row 0 (y: 700..724) merges Col 0 + Col 1 (vertical wall at x=180 stops at y=700 -> gridSpan=2)
        //    - Col 2 (x: 360..500) merges Row 0 + Row 1 (horizontal wall at y=700 stops at x=360 -> vMerge restart/continue)
        val stream = """
            q
            0.12 0.23 0.54 rg
            0.12 0.23 0.54 RG
            0.8 w
            60 757 m 195 757 l S
            Q
            BT
            0.12 0.23 0.54 rg
            /F1 16 Tf
            1 0 0 1 60 760 Tm (KONTRAK KERJA) Tj
            ET
            q
            0.2 0.25 0.33 RG
            0.75 w
            60 724 m 500 724 l S
            60 700 m 360 700 l S
            60 676 m 500 676 l S
            60 652 m 500 652 l S
            60 652 m 60 724 l S
            180 652 m 180 700 l S
            360 652 m 360 724 l S
            500 652 m 500 724 l S
            Q
            BT
            0 0 0 rg
            /F1 11 Tf
            1 0 0 1 70 708 Tm (Header Gabungan) Tj
            1 0 0 1 370 708 Tm (Status) Tj
            /F2 11 Tf
            1 0 0 1 70 684 Tm (A1) Tj
            1 0 0 1 190 684 Tm (B1) Tj
            1 0 0 1 70 660 Tm (A2) Tj
            1 0 0 1 190 660 Tm (B2) Tj
            1 0 0 1 370 660 Tm (OK) Tj
            ET
        """.trimIndent()
        val streamBytes = stream.toByteArray(Charsets.ISO_8859_1)

        val pdfBytes = """
            %PDF-1.4
            1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj
            2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj
            3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >> endobj
            4 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >> endobj
            5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj
            6 0 obj << /Length ${streamBytes.size} >>
            stream
            $stream
            endstream
            endobj
            %%EOF
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val pages = PdfTextExtractor.extractPagesFromBytes(pdfBytes)
        assertEquals(1, pages.size)
        val page = pages[0]

        val headingLine = page.lines.first { it.text.contains("KONTRAK KERJA") }
        assertTrue("Vector underline below heading must mark isUnderline=true", headingLine.isUnderline)
        assertNotNull("RGB text color must be extracted", headingLine.colorHex)

        val blocks = PdfToWordConverter.buildBlocksFromNativeLines(
            lines = page.lines,
            pageWidthPt = page.widthPt,
            vectorLines = page.vectorLines,
            filledRects = page.filledRects
        )
        val table = blocks.filterIsInstance<DocxPageBlock.Table>().firstOrNull()
        assertNotNull("Tabula lattice table must be reconstructed", table)
        assertEquals(3, table!!.styledCells.size)
        // Row 0 has 2 emitted cells: gridSpan=2 ("Header Gabungan") + gridSpan=1, vMerge="restart" ("Status")
        assertEquals(2, table.styledCells[0].size)
        assertEquals(2, table.styledCells[0][0].gridSpan)
        assertEquals("restart", table.styledCells[0][1].vMerge)
        // Row 1 has 3 emitted cells: "A1", "B1", and vMerge="continue"
        assertEquals(3, table.styledCells[1].size)
        assertEquals("continue", table.styledCells[1][2].vMerge)

        val docxBytes = PdfToWordConverter.buildDocxBytesFromPages(
            listOf(StructuredDocxPage(0, page.widthPt, page.heightPt, blocks))
        )
        var docXml = ""
        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    docXml = String(zis.readBytes(), Charsets.UTF_8)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertTrue(docXml.contains("<w:gridSpan w:val=\"2\"/>"))
        assertTrue(docXml.contains("<w:vMerge w:val=\"restart\"/>"))
        assertTrue(docXml.contains("<w:vMerge/>"))
        assertTrue(docXml.contains("<w:u w:val=\"single\"/>"))

        // Verify strict ECMA-376 wml.xsd child ordering inside <w:pPr>, <w:rPr>, and <w:tcPr>
        Regex("<w:pPr>(.*?)</w:pPr>").findAll(docXml).forEach { m ->
            val inner = m.groupValues[1]
            val spIdx = inner.indexOf("<w:spacing")
            val jcIdx = inner.indexOf("<w:jc")
            if (spIdx >= 0 && jcIdx >= 0) {
                assertTrue("ECMA-376 <w:pPr> requires <w:spacing> before <w:jc>: $inner", spIdx < jcIdx)
            }
        }
        Regex("<w:rPr>(.*?)</w:rPr>").findAll(docXml).forEach { m ->
            val inner = m.groupValues[1]
            val bIdx = inner.indexOf("<w:b/>")
            val colorIdx = inner.indexOf("<w:color")
            val szIdx = inner.indexOf("<w:sz ")
            val uIdx = inner.indexOf("<w:u ")
            if (bIdx >= 0 && szIdx >= 0) {
                assertTrue("ECMA-376 <w:rPr> requires <w:b/> before <w:sz>: $inner", bIdx < szIdx)
            }
            if (colorIdx >= 0 && szIdx >= 0) {
                assertTrue("ECMA-376 <w:rPr> requires <w:color> before <w:sz>: $inner", colorIdx < szIdx)
            }
            if (szIdx >= 0 && uIdx >= 0) {
                assertTrue("ECMA-376 <w:rPr> requires <w:sz> before <w:u>: $inner", szIdx < uIdx)
            }
        }
        Regex("<w:tcPr>(.*?)</w:tcPr>").findAll(docXml).forEach { m ->
            val inner = m.groupValues[1]
            val tcWIdx = inner.indexOf("<w:tcW")
            val gsIdx = inner.indexOf("<w:gridSpan")
            val vmIdx = inner.indexOf("<w:vMerge")
            if (tcWIdx >= 0 && gsIdx >= 0) {
                assertTrue("ECMA-376 <w:tcPr> requires <w:tcW> before <w:gridSpan>: $inner", tcWIdx < gsIdx)
            }
            if (tcWIdx >= 0 && vmIdx >= 0) {
                assertTrue("ECMA-376 <w:tcPr> requires <w:tcW> before <w:vMerge>: $inner", tcWIdx < vmIdx)
            }
        }
    }

    @Test
    fun testRecursiveXyCutReadsTwoColumnPaperTopToBottomPerColumn() {
        // Construct a 2-column academic page (pageWidth = 595pt, left col x=50..265, gutter x=265..330, right col x=330..545)
        val lines = mutableListOf<ExtractedPdfLine>()
        for (i in 0..4) {
            val y = 760f - i * 18f
            lines.add(ExtractedPdfLine("Left column sentence number ${i + 1}", x = 50f, y = y, fontSize = 10f, isBold = false, endX = 260f))
            lines.add(ExtractedPdfLine("Right column sentence number ${i + 1}", x = 330f, y = y, fontSize = 10f, isBold = false, endX = 540f))
        }

        val blocks = PdfToWordConverter.buildBlocksFromNativeLines(lines = lines, pageWidthPt = 595f)
        val allText = blocks.joinToString("\n") { blk ->
            when (blk) {
                is DocxPageBlock.Paragraph -> blk.text
                is DocxPageBlock.Heading -> blk.text
                else -> ""
            }
        }
        val lastLeftIdx = allText.indexOf("Left column sentence number 5")
        val firstRightIdx = allText.indexOf("Right column sentence number 1")
        assertTrue("Expected Left col line 5 in output: $allText", lastLeftIdx >= 0)
        assertTrue("Expected Right col line 1 in output: $allText", firstRightIdx >= 0)
        assertTrue(
            "Recursive XY-Cut must finish Left column before starting Right column: lastLeft=$lastLeftIdx, firstRight=$firstRightIdx",
            lastLeftIdx < firstRightIdx
        )
    }

    @Test
    fun testDocxVertAlignSuperscriptAndSubscriptFollowEcma376Order() {
        val blocks = listOf<DocxPageBlock>(
            DocxPageBlock.Paragraph(
                text = "E = mc2 + H2O",
                runs = listOf(
                    DocxRunSpec("E = mc", fontSizePt = 11f),
                    DocxRunSpec("2", fontSizePt = 8f, isUnderline = true, vertAlign = "superscript"),
                    DocxRunSpec(" + H", fontSizePt = 11f),
                    DocxRunSpec("2", fontSizePt = 8f, vertAlign = "subscript"),
                    DocxRunSpec("O", fontSizePt = 11f)
                )
            )
        )
        val docxBytes = PdfToWordConverter.buildDocxBytesFromPages(listOf(StructuredDocxPage(0, 595f, 842f, blocks)))
        var docXml = ""
        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") docXml = String(zis.readBytes(), Charsets.UTF_8)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertTrue(docXml.contains("<w:vertAlign w:val=\"superscript\"/>"))
        assertTrue(docXml.contains("<w:vertAlign w:val=\"subscript\"/>"))
        Regex("<w:rPr>(.*?)</w:rPr>").findAll(docXml).forEach { m ->
            val inner = m.groupValues[1]
            val uIdx = inner.indexOf("<w:u ")
            val vaIdx = inner.indexOf("<w:vertAlign")
            if (uIdx >= 0 && vaIdx >= 0) {
                assertTrue("ECMA-376 <w:rPr> requires <w:u> before <w:vertAlign>: $inner", uIdx < vaIdx)
            }
        }
    }

    @Test
    fun testHybridServerUrlValidationAndNormalization() {
        assertTrue(com.offish.app.data.repository.AppPreferences().hybridServerEnabled)
        assertTrue(HybridServerConverter.isValidServerUrl("http://192.168.1.10:8080"))
        assertTrue(HybridServerConverter.isValidServerUrl("https://offish.internal.example/"))
        assertFalse(HybridServerConverter.isValidServerUrl(""))
        assertFalse(HybridServerConverter.isValidServerUrl("ftp://invalid.host"))
        assertFalse(HybridServerConverter.isValidServerUrl("not a url"))
        assertEquals("http://192.168.1.10:8080", HybridServerConverter.normalizeBaseUrl("  http://192.168.1.10:8080///  "))
        assertEquals("laporan___2027_résumé.docx", HybridServerConverter.sanitizeMultipartFilename("laporan\r\n\"2027/résumé.docx"))
    }

    @Test
    fun testRecursiveXyCutNeverDropsSpanningBannerToken() {
        val banner = PdfToWordConverter.BandToken(
            text = "JUDUL UTAMA MELEWATI GUTTER KOLOM",
            left = 60f, right = 520f, y = 780f, fontSize = 14f,
            isBold = true, isItalic = false, isUnderline = false,
            colorHex = null, fontName = "Calibri", runs = emptyList()
        )
        val bands = mutableListOf(listOf(banner))
        for (i in 0..3) {
            val y = 740f - i * 16f
            bands.add(
                listOf(
                    PdfToWordConverter.BandToken("Kolom kiri baris panjang $i", 50f, 260f, y, 10f, false, false, false, null, "Calibri", emptyList()),
                    PdfToWordConverter.BandToken("Kolom kanan baris panjang $i", 330f, 540f, y, 10f, false, false, false, null, "Calibri", emptyList())
                )
            )
        }
        val ordered = PdfToWordConverter.orderBandsWithRecursiveXyCut(bands, 595f)
        val flattened = ordered.flatten().map { it.text }
        assertTrue("Spanning banner must never be dropped!", flattened.contains("JUDUL UTAMA MELEWATI GUTTER KOLOM"))
        assertEquals(9, flattened.size)
    }

    @Test
    fun testPdfToWordPreservesRepeatingHeadersFootersDynamicPageFieldsAndRealMargins() {
        val page1 = ExtractedPdfPage(
            pageIndex = 0,
            widthPt = 595f,
            heightPt = 842f,
            lines = listOf(
                ExtractedPdfLine("PT OFFISH TEKNOLOGI INDONESIA", x = 72f, y = 800f, fontSize = 10f, isBold = true, endX = 280f),
                ExtractedPdfLine("Isi Paragraf Halaman Pertama Dokumen Resmi.", x = 84f, y = 680f, fontSize = 11f, isBold = false, endX = 360f),
                ExtractedPdfLine("Halaman 1 dari 2", x = 250f, y = 36f, fontSize = 9f, isBold = false, endX = 345f)
            )
        )
        val page2 = ExtractedPdfPage(
            pageIndex = 1,
            widthPt = 595f,
            heightPt = 842f,
            lines = listOf(
                ExtractedPdfLine("PT OFFISH TEKNOLOGI INDONESIA", x = 72f, y = 800f, fontSize = 10f, isBold = true, endX = 280f),
                ExtractedPdfLine("Isi Paragraf Halaman Kedua Dokumen Resmi.", x = 84f, y = 680f, fontSize = 11f, isBold = false, endX = 350f),
                ExtractedPdfLine("Halaman 2 dari 2", x = 250f, y = 36f, fontSize = 9f, isBold = false, endX = 345f)
            )
        )

        val bundle = PdfToWordConverter.extractHeadersFootersAndMargins(listOf(page1, page2))
        assertEquals(1, bundle.headerLines.size)
        assertEquals("PT OFFISH TEKNOLOGI INDONESIA", bundle.headerLines[0].text)
        assertEquals(1, bundle.footerLines.size)
        assertTrue(bundle.footerLines[0].text.startsWith("Halaman"))
        // Body must NOT duplicate extracted header/footer lines
        assertEquals(1, bundle.bodyLinesByPage[0]?.size)
        assertEquals(1, bundle.bodyLinesByPage[1]?.size)
        // Real left margin ~84pt (= 1680 twips), NOT hardcoded 1080 twips
        assertTrue("Expected real left margin ~1680 twips, got ${bundle.margins.leftTwips}", bundle.margins.leftTwips in 1550..1800)

        val docxBytes = PdfToWordConverter.buildDocxBytesFromPages(
            pages = listOf(
                StructuredDocxPage(0, 595f, 842f, PdfToWordConverter.buildBlocksFromNativeLines(bundle.bodyLinesByPage[0]!!, 595f)),
                StructuredDocxPage(1, 595f, 842f, PdfToWordConverter.buildBlocksFromNativeLines(bundle.bodyLinesByPage[1]!!, 595f))
            ),
            pageWidthPt = 595f,
            pageHeightPt = 842f,
            margins = bundle.margins,
            headerLines = bundle.headerLines,
            footerLines = bundle.footerLines
        )

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                entries[e.name] = String(zis.readBytes(), Charsets.UTF_8)
                zis.closeEntry()
                e = zis.nextEntry
            }
        }

        assertNotNull("word/header1.xml must exist", entries["word/header1.xml"])
        assertNotNull("word/footer1.xml must exist", entries["word/footer1.xml"])
        assertTrue(entries["word/header1.xml"]!!.contains("PT OFFISH TEKNOLOGI INDONESIA"))
        assertTrue(entries["word/footer1.xml"]!!.contains("""<w:fldSimple w:instr=" PAGE ">"""))
        assertTrue(entries["word/footer1.xml"]!!.contains("""<w:fldSimple w:instr=" NUMPAGES ">"""))
        assertTrue(entries["[Content_Types].xml"]!!.contains("/word/header1.xml"))
        assertTrue(entries["[Content_Types].xml"]!!.contains("/word/footer1.xml"))
        assertTrue(entries["word/_rels/document.xml.rels"]!!.contains("header1.xml"))
        assertTrue(entries["word/_rels/document.xml.rels"]!!.contains("footer1.xml"))
        assertTrue(entries["word/document.xml"]!!.contains("""<w:headerReference w:type="default" r:id="rIdHeader1"/>"""))
        assertTrue(entries["word/document.xml"]!!.contains("""<w:footerReference w:type="default" r:id="rIdFooter1"/>"""))
        assertTrue(entries["word/document.xml"]!!.contains("""w:left="${bundle.margins.leftTwips}""""))
    }

    @Test
    fun testAcademicJournalJustifyApaThreeLineTableMultiLineHeaderAndCrossPageStitching() {
        // Replicates real journal screenshot:
        // - 3-line header down to y=700pt (83% of 842pt) + 2-line footer up to y=96pt
        // - Multi-line justified paragraph (x=72..523) ending mid-sentence ("after the") on page 1
        //   and continuing ("admission period were unavailable.") on page 2
        // - APA 3-line horizontal-rule table (top, header-bottom, bottom rules, zero vertical rules)
        //   with a 1-token wrapped continuation cell ("not yet admitted, or undecided")
        val p1Lines = listOf(
            ExtractedPdfLine("JURNAL SOSIOLOGI USK: P-ISSN: 2252-5254 | E-ISSN: 2722-6700", x = 120f, y = 784f, fontSize = 9.5f, isBold = false, endX = 475f),
            ExtractedPdfLine("Media Pemikiran & Aplikasi DOI: 10.24815/jsu.v20i2.2549", x = 135f, y = 768f, fontSize = 9.5f, isBold = false, endX = 460f),
            ExtractedPdfLine("Vol. 20, No. 2, Desember 2026 Hal. 201-217", x = 175f, y = 752f, fontSize = 9.5f, isBold = false, endX = 420f),
            ExtractedPdfLine("Educational status at the time of the interview was provisional (Table 1). The primary group", x = 72f, y = 690f, fontSize = 11f, isBold = false, endX = 523f),
            ExtractedPdfLine("comprised children recorded as not currently attending SMA/SMK/MA, not yet admitted to", x = 72f, y = 674f, fontSize = 11f, isBold = false, endX = 523f),
            ExtractedPdfLine("actual enrollment. The timing of applications or admission and educational status after the", x = 72f, y = 658f, fontSize = 11f, isBold = false, endX = 521f),
            ExtractedPdfLine("Ibnussurur et al: Barriers to Junior...", x = 210f, y = 64f, fontSize = 9f, isBold = true, endX = 385f),
            ExtractedPdfLine("202", x = 288f, y = 46f, fontSize = 9.5f, isBold = false, endX = 307f)
        )

        val apaRules = listOf(
            ExtractedPdfSegment(72f, 610f, 523f, 610f, 0.8f), // Top rule
            ExtractedPdfSegment(72f, 586f, 523f, 586f, 0.6f), // Header bottom rule
            ExtractedPdfSegment(72f, 510f, 523f, 510f, 0.8f)  // Table bottom rule
        )

        val p2Lines = listOf(
            ExtractedPdfLine("JURNAL SOSIOLOGI USK: P-ISSN: 2252-5254 | E-ISSN: 2722-6700", x = 120f, y = 784f, fontSize = 9.5f, isBold = false, endX = 475f),
            ExtractedPdfLine("Media Pemikiran & Aplikasi DOI: 10.24815/jsu.v20i2.2549", x = 135f, y = 768f, fontSize = 9.5f, isBold = false, endX = 460f),
            ExtractedPdfLine("Vol. 20, No. 2, Desember 2026 Hal. 201-217", x = 175f, y = 752f, fontSize = 9.5f, isBold = false, endX = 420f),
            ExtractedPdfLine("admission period were unavailable. Comparison cases were used to compare motivations.", x = 72f, y = 690f, fontSize = 11f, isBold = false, endX = 485f),
            ExtractedPdfLine("Table 1: Aggregated Provisional Educational Status at the Time of the Interview", x = 72f, y = 626f, fontSize = 11f, isBold = false, endX = 460f),
            // APA Table header & rows inside y = 510..610
            ExtractedPdfLine("No", x = 78f, y = 594f, fontSize = 10f, isBold = true, endX = 96f),
            ExtractedPdfLine("Provisional status at interview", x = 120f, y = 594f, fontSize = 10f, isBold = true, endX = 310f),
            ExtractedPdfLine("Number", x = 355f, y = 594f, fontSize = 10f, isBold = true, endX = 405f),
            ExtractedPdfLine("Analytical group", x = 430f, y = 594f, fontSize = 10f, isBold = true, endX = 518f),
            ExtractedPdfLine("1", x = 78f, y = 570f, fontSize = 10f, isBold = false, endX = 88f),
            ExtractedPdfLine("Not currently attending SMA/SMK/MA,", x = 120f, y = 570f, fontSize = 10f, isBold = false, endX = 325f),
            ExtractedPdfLine("40", x = 365f, y = 570f, fontSize = 10f, isBold = false, endX = 382f),
            ExtractedPdfLine("Primary", x = 430f, y = 570f, fontSize = 10f, isBold = false, endX = 478f),
            // Wrapped 1-token continuation line inside column 2!
            ExtractedPdfLine("not yet admitted, or undecided", x = 120f, y = 554f, fontSize = 10f, isBold = false, endX = 285f),
            ExtractedPdfLine("2", x = 78f, y = 530f, fontSize = 10f, isBold = false, endX = 88f),
            ExtractedPdfLine("Other reported pathways", x = 120f, y = 530f, fontSize = 10f, isBold = false, endX = 265f),
            ExtractedPdfLine("5", x = 365f, y = 530f, fontSize = 10f, isBold = false, endX = 375f),
            ExtractedPdfLine("Comparison", x = 430f, y = 530f, fontSize = 10f, isBold = false, endX = 496f),
            ExtractedPdfLine("Ibnussurur et al: Barriers to Junior...", x = 210f, y = 64f, fontSize = 9f, isBold = true, endX = 385f),
            ExtractedPdfLine("203", x = 288f, y = 46f, fontSize = 9.5f, isBold = false, endX = 307f)
        )

        val hf = PdfToWordConverter.extractHeadersFootersAndMargins(
            listOf(
                ExtractedPdfPage(0, 595f, 842f, p1Lines),
                ExtractedPdfPage(1, 595f, 842f, p2Lines, vectorLines = apaRules)
            )
        )
        // All 3 journal header lines + both footer lines extracted cleanly out of body
        assertEquals(3, hf.headerLines.size)
        assertEquals(2, hf.footerLines.size)

        val b1 = PdfToWordConverter.buildBlocksFromNativeLines(hf.bodyLinesByPage[0]!!, 595f)
        val b2 = PdfToWordConverter.buildBlocksFromNativeLines(hf.bodyLinesByPage[1]!!, 595f, vectorLines = apaRules)

        // Paragraph 1 must be JUSTIFIED ("both"), NEVER "center"!
        val p1Para = b1.filterIsInstance<DocxPageBlock.Paragraph>().first()
        assertEquals("both", p1Para.alignment)

        // APA Table 1 must be reconstructed as a real 4-column Table (NOT centered paragraphs!), folding the wrapped continuation cell!
        val apaTable = b2.filterIsInstance<DocxPageBlock.Table>().firstOrNull()
        assertNotNull("Expected APA 3-line table to be reconstructed as DocxPageBlock.Table", apaTable)
        assertTrue(apaTable!!.apaHorizontalOnly)
        assertEquals(3, apaTable.rows.size) // Header + Row 1 (with folded continuation!) + Row 2
        assertTrue(
            "Wrapped continuation line must fold into Col 1 of Row 1, got: ${apaTable.rows[1][1]}",
            apaTable.rows[1][1].contains("not yet admitted, or undecided")
        )

        val docxBytes = PdfToWordConverter.buildDocxBytesFromPages(
            pages = listOf(StructuredDocxPage(0, 595f, 842f, b1), StructuredDocxPage(1, 595f, 842f, b2)),
            margins = hf.margins,
            headerLines = hf.headerLines,
            footerLines = hf.footerLines
        )
        var docXml = ""
        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                if (e.name == "word/document.xml") docXml = String(zis.readBytes(), Charsets.UTF_8)
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        // Cross-page sentence stitched seamlessly with NO artificial hard page break
        assertTrue(docXml.contains("after the admission period were unavailable."))
        assertFalse("Continuous text pages must not inject hard <w:br w:type=\"page\"/> spillover breaks", docXml.contains("<w:br w:type=\"page\"/>"))
        assertTrue("Justified paragraph must emit <w:jc w:val=\"both\"/>", docXml.contains("<w:jc w:val=\"both\"/>"))
    }

    @Test
    fun testFourDocLessonsLandscapeOrientationTwoColHeaderFooterStrikeHighlightAndCallout() {
        // Replicates real features from the 4 uploaded evaluation documents:
        // 1) A4 Landscape (842 x 595 pt) with w:orient="landscape"
        // 2) Single-page left+right header & footer ("Page 1 of 2") -> borderless 2-col table with live PAGE/NUMPAGES
        // 3) Strikethrough (<w:strike/>) + highlight shading (<w:shd>) in strict ECMA-376 EG_RPrBase order
        // 4) Left-bordered callout box (<w:left ... w:color="0F766E"/> + <w:shd ... w:fill="F0FDFA"/>) in strict CT_PPr order
        val landscapeLines = listOf(
            ExtractedPdfLine("DOKUMEN UJI KONVERSI #02 — LANSKAP", x = 50f, y = 555f, fontSize = 8.5f, isBold = true, endX = 250f, colorHex = "065F46"),
            ExtractedPdfLine("Format: Matriks Tabel Lebar", x = 660f, y = 555f, fontSize = 8.5f, isBold = false, endX = 790f, colorHex = "4B5563"),
            ExtractedPdfLine("Matriks Pengujian Multi-Kolom", x = 50f, y = 490f, fontSize = 18f, isBold = true, endX = 340f),
            ExtractedPdfLine(
                text = "teks dicoret dan penandaan warna latar",
                x = 50f,
                y = 430f,
                fontSize = 11f,
                endX = 320f,
                runs = listOf(
                    ExtractedPdfRunSpan("teks dicoret", x = 50f, endX = 120f, fontSize = 11f, isStrike = true, colorHex = "B91C1C"),
                    ExtractedPdfRunSpan(" dan ", x = 120f, endX = 148f, fontSize = 11f),
                    ExtractedPdfRunSpan("penandaan warna latar", x = 148f, endX = 320f, fontSize = 11f, shdFillHex = "FEF08A")
                )
            ),
            ExtractedPdfLine("Catatan Pengujian: Kotak callout beraksen kiri.", x = 66f, y = 370f, fontSize = 10.5f, endX = 360f),
            ExtractedPdfLine("Uji PDF 2 — Matriks Jadwal (Lanskap)", x = 50f, y = 36f, fontSize = 8.5f, endX = 240f, colorHex = "64748B"),
            ExtractedPdfLine("Page 1 of 2", x = 735f, y = 36f, fontSize = 8.5f, endX = 790f, colorHex = "64748B")
        )
        val calloutRects = listOf(
            ExtractedPdfFilledRect(left = 50f, bottom = 358f, right = 54f, top = 388f, fillHex = "0F766E"),
            ExtractedPdfFilledRect(left = 50f, bottom = 358f, right = 790f, top = 388f, fillHex = "F0FDFA")
        )

        val hf = PdfToWordConverter.extractHeadersFootersAndMargins(
            listOf(ExtractedPdfPage(0, widthPt = 842f, heightPt = 595f, lines = landscapeLines, filledRects = calloutRects))
        )
        assertEquals(2, hf.headerLines.size)
        assertEquals(2, hf.footerLines.size)

        val blocks = PdfToWordConverter.buildBlocksFromNativeLines(
            lines = hf.bodyLinesByPage[0]!!,
            pageWidthPt = 842f,
            filledRects = calloutRects
        )
        val calloutPara = blocks.filterIsInstance<DocxPageBlock.Paragraph>().firstOrNull { it.text.contains("Catatan Pengujian") }
        assertNotNull("Expected callout paragraph block", calloutPara)
        assertEquals("0F766E", calloutPara!!.leftBorderColorHex)
        assertEquals("F0FDFA", calloutPara.shadingFillHex)

        val docxBytes = PdfToWordConverter.buildDocxBytesFromPages(
            pages = listOf(StructuredDocxPage(0, 842f, 595f, blocks)),
            pageWidthPt = 842f,
            pageHeightPt = 595f,
            margins = hf.margins,
            headerLines = hf.headerLines,
            footerLines = hf.footerLines
        )

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                entries[e.name] = String(zis.readBytes(), Charsets.UTF_8)
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        val docXml = entries["word/document.xml"]!!
        val hdrXml = entries["word/header1.xml"]!!
        val ftrXml = entries["word/footer1.xml"]!!

        // 1) Landscape orientation attribute
        assertTrue("Landscape PDF must emit w:orient=\"landscape\"", docXml.contains("""w:orient="landscape""""))
        // 2) Two-column borderless header & footer with dynamic PAGE / NUMPAGES fields
        assertTrue("Left+right header must emit a 2-col table", hdrXml.contains("<w:tbl>") && hdrXml.contains("""<w:jc w:val="right"/>"""))
        assertTrue("Left+right footer must emit a 2-col table", ftrXml.contains("<w:tbl>") && ftrXml.contains("""<w:fldSimple w:instr=" PAGE ">""") && ftrXml.contains("""<w:fldSimple w:instr=" NUMPAGES ">"""))
        // 3) Strict ECMA-376 EG_RPrBase order: strike before color, shd after sz
        val strikeIdx = docXml.indexOf("<w:strike/>")
        val colorIdx = docXml.indexOf("""<w:color w:val="B91C1C"/>""")
        assertTrue("Expected <w:strike/> before <w:color/>", strikeIdx in 0 until colorIdx)
        assertTrue("Expected highlight shading <w:shd ... FEF08A/>", docXml.contains("""<w:shd w:val="clear" w:color="auto" w:fill="FEF08A"/>"""))
        // 4) Strict ECMA-376 CT_PPr order for callout box: pBdr -> shd -> spacing -> ind
        val pBdrIdx = docXml.indexOf("""<w:left w:val="single" w:sz="18" w:space="8" w:color="0F766E"/>""")
        val shdCalloutIdx = docXml.indexOf("""<w:shd w:val="clear" w:color="auto" w:fill="F0FDFA"/>""")
        val indIdx = docXml.indexOf("""<w:ind w:left="180"/>""")
        assertTrue("Expected callout left border before shading before indent", pBdrIdx in 0 until shdCalloutIdx && shdCalloutIdx < indIdx)
    }
}
