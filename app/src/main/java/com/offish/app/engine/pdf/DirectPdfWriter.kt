package com.offish.app.engine.pdf

import com.offish.app.engine.ocr.OcrLineBox
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

internal data class DirectPdfPageSpec(
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val jpegBytes: ByteArray,
    val imageWidthPx: Int,
    val imageHeightPx: Int,
    val drawLeftPt: Float,
    val drawTopPt: Float, // Top-down Y coordinate (0 = top of page)
    val drawWidthPt: Float,
    val drawHeightPt: Float,
    val ocrLines: List<OcrLineBox> = emptyList()
)

/**
 * High-efficiency PDF 1.4 writer that embeds raw JPEG streams directly via /DCTDecode
 * without Skia decompression/re-encoding bloat, plus true PDF rendering-mode-3 (invisible)
 * coordinate-accurate searchable OCR text layers.
 */
internal object DirectPdfWriter {

    fun writePages(pages: List<DirectPdfPageSpec>, outputFile: File): File {
        require(pages.isNotEmpty()) { "Tidak ada halaman yang dapat ditulis ke PDF." }
        outputFile.parentFile?.mkdirs()

        // Object layout:
        // 1: Catalog
        // 2: Pages
        // 3: Helvetica Type1 Font (for invisible searchable OCR text layer)
        // Per page i (0-based):
        //   base = 4 + i * 3
        //   base + 0: Image XObject (/DCTDecode)
        //   base + 1: Content Stream
        //   base + 2: Page Object
        val totalObjects = 3 + pages.size * 3
        val offsets = LongArray(totalObjects + 1)

        FileOutputStream(outputFile).use { fos ->
            BufferedOutputStream(fos, 65536).use { rawOut ->
                var bytePos = 0L
                fun writeBytes(data: ByteArray) {
                    rawOut.write(data)
                    bytePos += data.size
                }
                fun writeAscii(s: String) {
                    writeBytes(s.toByteArray(Charsets.ISO_8859_1))
                }

                // Header + binary comment
                writeBytes(byteArrayOf(
                    '%'.code.toByte(), 'P'.code.toByte(), 'D'.code.toByte(), 'F'.code.toByte(),
                    '-'.code.toByte(), '1'.code.toByte(), '.'.code.toByte(), '4'.code.toByte(), '\n'.code.toByte(),
                    '%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()
                ))

                // 1: Catalog
                offsets[1] = bytePos
                writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

                // 2: Pages
                val kidsStr = buildString {
                    for (i in pages.indices) {
                        if (i > 0) append(' ')
                        append(4 + i * 3 + 2).append(" 0 R")
                    }
                }
                offsets[2] = bytePos
                writeAscii("2 0 obj\n<< /Type /Pages /Kids [$kidsStr] /Count ${pages.size} >>\nendobj\n")

                // 3: Standard Helvetica Font
                offsets[3] = bytePos
                writeAscii("3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\nendobj\n")

                // Pages
                for ((i, p) in pages.withIndex()) {
                    val imgObjId = 4 + i * 3
                    val contentObjId = imgObjId + 1
                    val pageObjId = imgObjId + 2

                    // Image XObject
                    offsets[imgObjId] = bytePos
                    writeAscii(
                        "$imgObjId 0 obj\n" +
                            "<< /Type /XObject /Subtype /Image /Width ${p.imageWidthPx} /Height ${p.imageHeightPx} " +
                            "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${p.jpegBytes.size} >>\n" +
                            "stream\n"
                    )
                    writeBytes(p.jpegBytes)
                    writeAscii("\nendstream\nendobj\n")

                    // Content Stream
                    val contentBytes = buildContentStream(p)
                    offsets[contentObjId] = bytePos
                    writeAscii("$contentObjId 0 obj\n<< /Length ${contentBytes.size} >>\nstream\n")
                    writeBytes(contentBytes)
                    writeAscii("\nendstream\nendobj\n")

                    // Page Object
                    val pw = fmt(p.pageWidthPt)
                    val ph = fmt(p.pageHeightPt)
                    offsets[pageObjId] = bytePos
                    writeAscii(
                        "$pageObjId 0 obj\n" +
                            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pw $ph] " +
                            "/Resources << /XObject << /Im0 $imgObjId 0 R >> /Font << /F1 3 0 R >> >> " +
                            "/Contents $contentObjId 0 R >>\nendobj\n"
                    )
                }

                // Cross-reference table
                val xrefPos = bytePos
                writeAscii("xref\n0 ${totalObjects + 1}\n")
                writeAscii("0000000000 65535 f \n")
                for (id in 1..totalObjects) {
                    writeAscii(String.format(Locale.US, "%010d 00000 n \n", offsets[id]))
                }

                // Trailer
                writeAscii(
                    "trailer\n<< /Size ${totalObjects + 1} /Root 1 0 R >>\n" +
                        "startxref\n$xrefPos\n%%EOF\n"
                )
                rawOut.flush()
            }
        }

        return outputFile
    }

    private fun buildContentStream(p: DirectPdfPageSpec): ByteArray {
        val sb = StringBuilder(256)
        // PDF origin is bottom-left; convert top-down drawTopPt
        val pdfBottomY = p.pageHeightPt - p.drawTopPt - p.drawHeightPt
        sb.append("q\n")
        sb.append("${fmt(p.drawWidthPt)} 0 0 ${fmt(p.drawHeightPt)} ${fmt(p.drawLeftPt)} ${fmt(pdfBottomY)} cm\n")
        sb.append("/Im0 Do\n")
        sb.append("Q\n")

        if (p.ocrLines.isNotEmpty() && p.imageWidthPx > 0 && p.imageHeightPx > 0) {
            val scaleX = p.drawWidthPt / p.imageWidthPx.toFloat()
            val scaleY = p.drawHeightPt / p.imageHeightPx.toFloat()
            sb.append("BT\n3 Tr\n")
            for (line in p.ocrLines) {
                val clean = escapePdfWinAnsi(line.text)
                if (clean.isBlank()) continue
                val boxH = ((line.bottom - line.top) * scaleY).coerceIn(6f, 36f)
                val fontSize = (boxH * 0.85f).coerceIn(6f, 32f)
                val tx = p.drawLeftPt + line.left * scaleX
                val ty = p.pageHeightPt - (p.drawTopPt + line.bottom * scaleY)
                sb.append("/F1 ${fmt(fontSize)} Tf\n")
                sb.append("1 0 0 1 ${fmt(tx)} ${fmt(ty)} Tm\n")
                sb.append("($clean) Tj\n")
            }
            sb.append("ET\n")
        }

        return sb.toString().toByteArray(Charsets.ISO_8859_1)
    }

    private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)

    private fun escapePdfWinAnsi(text: String): String {
        val out = ByteArrayOutputStream(text.length)
        for (ch in text) {
            val code = ch.code
            if (code < 32 || code > 255) continue
            when (ch) {
                '\\' -> { out.write('\\'.code); out.write('\\'.code) }
                '(' -> { out.write('\\'.code); out.write('('.code) }
                ')' -> { out.write('\\'.code); out.write(')'.code) }
                else -> out.write(code)
            }
        }
        return String(out.toByteArray(), Charsets.ISO_8859_1)
    }
}
