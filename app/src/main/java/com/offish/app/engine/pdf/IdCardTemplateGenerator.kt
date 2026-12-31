package com.offish.app.engine.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import com.offish.app.domain.model.PdfPageSize
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

object IdCardTemplateGenerator {

    /**
     * Composes two card scans (Front & Back) onto a single A4 PDF page
     * at true 1:1 ISO/IEC 7810 ID-1 physical scale (85.6mm x 54.0mm = 242.65pt x 153.07pt).
     */
    fun generateIdCardSheet(
        frontBitmap: Bitmap,
        backBitmap: Bitmap,
        outputFile: File,
        title: String = "KARTU TANDA PENDUDUK (KTP)"
    ): File = createIdCardA4Pdf(frontBitmap, backBitmap, outputFile, title)

    fun createIdCardA4Pdf(
        frontCardBitmap: Bitmap,
        backCardBitmap: Bitmap,
        outputFile: File,
        cardTitle: String = "KARTU TANDA PENDUDUK (KTP)"
    ): File {
        require(!frontCardBitmap.isRecycled && !backCardBitmap.isRecycled) {
            "Gambar kartu tidak valid atau sudah dibersihkan dari memori."
        }

        val pdfDoc = PdfDocument()
        try {
            val pageWidth = PdfPageSize.A4.widthPt.roundToInt()   // 595 pt
            val pageHeight = PdfPageSize.A4.heightPt.roundToInt() // 842 pt

            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
            val page = pdfDoc.startPage(pageInfo)
            val canvas = page.canvas

            canvas.drawColor(Color.WHITE)

            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF2F4156.toInt()
                textSize = 13f
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            }

            val subHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF567C8D.toInt()
                textSize = 9.5f
                textAlign = Paint.Align.CENTER
            }

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFCBD5E1.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }

            val dashedLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF94A3B8.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
                pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
            }

            val whiteMaskPaint = Paint().apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }

            val centerX = pageWidth / 2f
            val safeTitle = cardTitle.trim().ifBlank { "KARTU TANDA PENDUDUK (KTP)" }
            canvas.drawText(safeTitle, centerX, 68f, headerPaint)
            canvas.drawText("Skala Cetak 1:1 (85,6 × 54 mm) — Kertas A4", centerX, 84f, subHeaderPaint)

            // True ISO ID-1 dimensions: 85.6mm x 54.0mm at 72 pt / 25.4 mm
            val cardW = 242.65f
            val cardH = 153.07f
            val cardLeft = (pageWidth - cardW) / 2f

            val frontTop = 148f
            val foldY = 390f
            val backTop = 468f

            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            // 1. Front Card
            canvas.drawText("SISI DEPAN", centerX, frontTop - 12f, subHeaderPaint)
            val frontContainer = RectF(cardLeft, frontTop, cardLeft + cardW, frontTop + cardH)
            val frontDrawRect = fitCenterRect(frontCardBitmap.width, frontCardBitmap.height, frontContainer)
            canvas.drawBitmap(frontCardBitmap, null, frontDrawRect, bmpPaint)
            canvas.drawRoundRect(frontContainer, 6f, 6f, borderPaint)

            // Clean Mid-page fold guide with white mask behind label so dashed line never slashes text
            canvas.drawLine(54f, foldY, pageWidth - 54f, foldY, dashedLinePaint)
            val foldLabel = "Garis Lipat / Potong"
            val labelW = subHeaderPaint.measureText(foldLabel) + 18f
            canvas.drawRect(centerX - labelW / 2f, foldY - 8f, centerX + labelW / 2f, foldY + 8f, whiteMaskPaint)
            canvas.drawText(foldLabel, centerX, foldY + 3.5f, subHeaderPaint)

            // 2. Back Card
            canvas.drawText("SISI BELAKANG", centerX, backTop - 12f, subHeaderPaint)
            val backContainer = RectF(cardLeft, backTop, cardLeft + cardW, backTop + cardH)
            val backDrawRect = fitCenterRect(backCardBitmap.width, backCardBitmap.height, backContainer)
            canvas.drawBitmap(backCardBitmap, null, backDrawRect, bmpPaint)
            canvas.drawRoundRect(backContainer, 6f, 6f, borderPaint)

            pdfDoc.finishPage(page)

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { out ->
                pdfDoc.writeTo(out)
            }
        } finally {
            pdfDoc.close()
        }

        return outputFile
    }

    private fun fitCenterRect(srcW: Int, srcH: Int, container: RectF): RectF {
        if (srcW <= 0 || srcH <= 0) return container
        val srcAspect = srcW.toFloat() / srcH.toFloat()
        val dstAspect = container.width() / container.height()
        return if (srcAspect > dstAspect) {
            val h = container.width() / srcAspect
            val top = container.top + (container.height() - h) / 2f
            RectF(container.left, top, container.right, top + h)
        } else {
            val w = container.height() * srcAspect
            val left = container.left + (container.width() - w) / 2f
            RectF(left, container.top, left + w, container.bottom)
        }
    }
}
