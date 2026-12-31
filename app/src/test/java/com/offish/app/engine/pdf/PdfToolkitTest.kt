package com.offish.app.engine.pdf

import com.offish.app.domain.model.PdfQuality
import com.offish.app.engine.ocr.OcrLineBox
import com.offish.app.engine.word.PdfTextExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PdfToolkitTest {

    @Test
    fun testParsePageRangeAll() {
        val all = PdfMerger.parsePageRange("All", 5)
        assertEquals(listOf(0, 1, 2, 3, 4), all)

        val semua = PdfMerger.parsePageRange("Semua", 3)
        assertEquals(listOf(0, 1, 2), semua)
    }

    @Test
    fun testParsePageRangeSpecific() {
        val range = PdfMerger.parsePageRange("1-3, 5", 6)
        assertEquals(listOf(0, 1, 2, 4), range)
    }

    @Test
    fun testParsePageRangePreservesUserOrderAndRejectsGarbage() {
        val customOrder = PdfMerger.parsePageRange("5, 1-2, 4", 6)
        assertEquals(listOf(4, 0, 1, 3), customOrder)

        val garbage = PdfMerger.parsePageRange("abc-def, -, xyz", 6)
        assertTrue(garbage.isEmpty())
    }

    @Test
    fun testParsePageRangeOutOfBoundsClamping() {
        val range = PdfMerger.parsePageRange("1-10", 4)
        // Should clamp to available 4 pages (0, 1, 2, 3)
        assertEquals(listOf(0, 1, 2, 3), range)
    }

    @Test
    fun testParsePageRangeZeroPagesSafe() {
        assertTrue(PdfMerger.parsePageRange("1-3", 0).isEmpty())
    }

    @Test
    fun testParsePageRangeRejectsNegativeZeroAndMultiDashTokens() {
        val invalid = PdfMerger.parsePageRange("-3, 3-, 1-2-5, 0, 0-2", 6)
        assertTrue("Malformed page range tokens must be rejected, got: $invalid", invalid.isEmpty())
    }

    @Test
    fun testPdfQualityHighPreserves300DpiResolution() {
        assertEquals(3508, PdfQuality.HIGH.maxDimension)
        assertEquals(98, PdfQuality.HIGH.jpegQuality)
    }

    @Test
    fun testDirectPdfWriterEmbedsJpegAndSearchableOcrTextRoundTrip() {
        val tmpPdf = File.createTempFile("offish_direct_pdf_test_", ".pdf")
        try {
            val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
            val spec = DirectPdfPageSpec(
                pageWidthPt = 595f,
                pageHeightPt = 842f,
                jpegBytes = fakeJpeg,
                imageWidthPx = 1000,
                imageHeightPx = 1414,
                drawLeftPt = 0f,
                drawTopPt = 0f,
                drawWidthPt = 595f,
                drawHeightPt = 842f,
                ocrLines = listOf(
                    OcrLineBox("INVOICE OFFISH 2026", left = 100f, top = 120f, right = 600f, bottom = 160f),
                    OcrLineBox("Total: Rp 500.000", left = 100f, top = 220f, right = 500f, bottom = 250f)
                )
            )
            DirectPdfWriter.writePages(listOf(spec), tmpPdf)

            val bytes = tmpPdf.readBytes()
            val ascii = String(bytes, Charsets.ISO_8859_1)
            assertTrue(ascii.startsWith("%PDF-1.4"))
            assertTrue(ascii.contains("/Filter /DCTDecode"))
            assertTrue(ascii.contains("3 Tr"))
            assertTrue(ascii.contains("%%EOF"))

            val extracted = PdfTextExtractor.extractPagesFromBytes(bytes)
            assertEquals(1, extracted.size)
            val joined = extracted[0].lines.joinToString("\n") { it.text }
            assertTrue("Expected OCR text in extracted PDF, got: $joined", joined.contains("INVOICE OFFISH 2026"))
            assertTrue("Expected second OCR line in extracted PDF, got: $joined", joined.contains("Total: Rp 500.000"))
        } finally {
            tmpPdf.delete()
        }
    }

    @Test
    fun testLosslessVectorMergeSplitAndWatermarkPreserveSelectableText() {
        val dir = File(System.getProperty("java.io.tmpdir"), "offish_vec_pdf_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val pdfA = File(dir, "docA.pdf")
            val pdfB = File(dir, "docB.pdf")
            val merged = File(dir, "merged.pdf")
            val watermarked = File(dir, "watermarked.pdf")

            val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
            DirectPdfWriter.writePages(
                listOf(
                    DirectPdfPageSpec(
                        pageWidthPt = 595f,
                        pageHeightPt = 842f,
                        jpegBytes = fakeJpeg,
                        imageWidthPx = 1000,
                        imageHeightPx = 1414,
                        drawLeftPt = 0f,
                        drawTopPt = 0f,
                        drawWidthPt = 595f,
                        drawHeightPt = 842f,
                        ocrLines = listOf(OcrLineBox("DOKUMEN VEKTOR SATU", 80f, 120f, 500f, 150f))
                    )
                ),
                pdfA
            )
            DirectPdfWriter.writePages(
                listOf(
                    DirectPdfPageSpec(
                        pageWidthPt = 595f,
                        pageHeightPt = 842f,
                        jpegBytes = fakeJpeg,
                        imageWidthPx = 1000,
                        imageHeightPx = 1414,
                        drawLeftPt = 0f,
                        drawTopPt = 0f,
                        drawWidthPt = 595f,
                        drawHeightPt = 842f,
                        ocrLines = listOf(OcrLineBox("DOKUMEN VEKTOR DUA", 80f, 160f, 500f, 190f))
                    )
                ),
                pdfB
            )

            // 1. Lossless vector merge
            PdfMerger.mergePdfs(listOf(MergeSource(pdfA), MergeSource(pdfB)), merged)
            val mergedPages = PdfTextExtractor.extractPages(merged)
            assertEquals(2, mergedPages.size)
            assertTrue(mergedPages[0].lines.any { it.text.contains("DOKUMEN VEKTOR SATU") })
            assertTrue(mergedPages[1].lines.any { it.text.contains("DOKUMEN VEKTOR DUA") })

            // 2. Lossless vector watermark + page numbering
            PdfWatermarker.applyWatermark(
                inputFile = merged,
                outputFile = watermarked,
                options = WatermarkOptions(text = "RAHASIA OFFISH", opacityPercent = 30, isDiagonal = true, addPageNumbers = true)
            )
            val wmPages = PdfTextExtractor.extractPages(watermarked)
            assertEquals(2, wmPages.size)
            val page1AllText = wmPages[0].lines.joinToString(" ") { it.text }
            assertTrue("Original vector text must survive watermarking: $page1AllText", page1AllText.contains("DOKUMEN VEKTOR SATU"))
            assertTrue("Vector watermark text must be present: $page1AllText", page1AllText.contains("RAHASIA OFFISH"))
            assertTrue("Vector page number must be present: $page1AllText", page1AllText.contains("Halaman 1 dari 2"))

            // 3. Lossless vector split
            val splitFiles = PdfSplitter.splitPdf(watermarked, File(dir, "splits"), "Hasil", SplitOption.EveryNPages(1))
            assertEquals(2, splitFiles.size)
            val split2Pages = PdfTextExtractor.extractPages(splitFiles[1])
            assertEquals(1, split2Pages.size)
            assertTrue(split2Pages[0].lines.any { it.text.contains("DOKUMEN VEKTOR DUA") })
        } finally {
            dir.deleteRecursively()
        }
    }
}
