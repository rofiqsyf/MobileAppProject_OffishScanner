package com.offish.app.engine.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import com.offish.app.domain.model.DocumentPage
import com.offish.app.domain.model.PdfMargin
import com.offish.app.domain.model.PdfPageSize
import com.offish.app.domain.model.PdfQuality
import com.offish.app.engine.ocr.OcrEngine
import com.offish.app.engine.ocr.OcrLineBox
import com.offish.app.util.BitmapUtils
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

object PdfGenerator {

    /**
     * Converts document pages into a crisp PDF file using DirectPdfWriter (/DCTDecode).
     * Eliminates Skia re-encoding bloat, applies rotation cleanly, scales AUTO_FIT consistently,
     * and embeds true coordinate-aligned invisible OCR text (PDF rendering mode 3) when enabled.
     */
    fun createPdf(
        pages: List<DocumentPage>,
        outputFile: File,
        pageSize: PdfPageSize = PdfPageSize.A4,
        margin: PdfMargin = PdfMargin.NONE,
        quality: PdfQuality = PdfQuality.MEDIUM,
        includeOcrText: Boolean = false
    ): File {
        val pageSpecs = mutableListOf<DirectPdfPageSpec>()

        for (page in pages) {
            val useOriginal = page.processedImagePath.isNullOrBlank() ||
                page.processedImagePath == page.originalImagePath
            val imagePath = page.processedImagePath ?: page.originalImagePath
            var bitmap = BitmapUtils.decodeSampledBitmap(imagePath, quality.maxDimension) ?: continue

            try {
                // Apply rotation if exporting from unrotated original path
                if (useOriginal && page.rotationDegrees % 360 != 0) {
                    val matrix = Matrix().apply { postRotate(page.rotationDegrees.toFloat()) }
                    val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                    if (rotated !== bitmap) {
                        bitmap.recycle()
                        bitmap = rotated
                    }
                }

                val imgW = bitmap.width.coerceAtLeast(1)
                val imgH = bitmap.height.coerceAtLeast(1)

                // Determine PDF page dimensions in points
                val (pageWidthPt, pageHeightPt) = when (pageSize) {
                    PdfPageSize.A4 -> PdfPageSize.A4.widthPt to PdfPageSize.A4.heightPt
                    PdfPageSize.LETTER -> PdfPageSize.LETTER.widthPt to PdfPageSize.LETTER.heightPt
                    PdfPageSize.AUTO_FIT -> {
                        // Scale longest side to standard A4 length (841.89pt) or width (595.28pt) preserving exact aspect ratio
                        val aspect = imgW.toFloat() / imgH.toFloat()
                        if (imgW >= imgH) {
                            val w = PdfPageSize.A4.heightPt
                            val h = (w / aspect).coerceAtLeast(100f)
                            w to h
                        } else {
                            val w = PdfPageSize.A4.widthPt
                            val h = (w / aspect).coerceAtLeast(100f)
                            w to h
                        }
                    }
                }

                val marginPt = if (pageSize == PdfPageSize.AUTO_FIT) 0f else margin.marginPt
                val printableW = (pageWidthPt - marginPt * 2f).coerceAtLeast(50f)
                val printableH = (pageHeightPt - marginPt * 2f).coerceAtLeast(50f)

                val (drawLeft, drawTop, drawW, drawH) = if (pageSize == PdfPageSize.AUTO_FIT) {
                    Quad(0f, 0f, pageWidthPt, pageHeightPt)
                } else {
                    val imgAspect = imgW.toFloat() / imgH.toFloat()
                    val pageAspect = printableW / printableH
                    if (imgAspect > pageAspect) {
                        val dh = printableW / imgAspect
                        val dt = marginPt + (printableH - dh) / 2f
                        Quad(marginPt, dt, printableW, dh)
                    } else {
                        val dw = printableH * imgAspect
                        val dl = marginPt + (printableW - dw) / 2f
                        Quad(dl, marginPt, dw, printableH)
                    }
                }

                val ocrBoxes: List<OcrLineBox> = if (includeOcrText) {
                    val structured = OcrEngine.recognizeStructuredSync(bitmap)
                    if (structured.isNotEmpty() && page.ocrText.isNullOrBlank()) {
                        page.ocrText = structured.joinToString("\n") { it.text }
                    }
                    structured
                } else emptyList()

                val baos = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality.coerceIn(40, 98), baos)
                val jpegBytes = baos.toByteArray()

                pageSpecs.add(
                    DirectPdfPageSpec(
                        pageWidthPt = pageWidthPt.roundToInt().toFloat(),
                        pageHeightPt = pageHeightPt.roundToInt().toFloat(),
                        jpegBytes = jpegBytes,
                        imageWidthPx = imgW,
                        imageHeightPx = imgH,
                        drawLeftPt = drawLeft,
                        drawTopPt = drawTop,
                        drawWidthPt = drawW,
                        drawHeightPt = drawH,
                        ocrLines = ocrBoxes
                    )
                )
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }

        if (pageSpecs.isEmpty()) {
            throw IllegalStateException("Tidak ada halaman valid yang dapat diekspor ke PDF.")
        }

        return DirectPdfWriter.writePages(pageSpecs, outputFile)
    }

    private data class Quad(val l: Float, val t: Float, val w: Float, val h: Float)
}
