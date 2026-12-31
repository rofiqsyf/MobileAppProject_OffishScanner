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
}
