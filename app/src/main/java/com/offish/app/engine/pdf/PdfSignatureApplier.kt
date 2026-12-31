package com.offish.app.engine.pdf

import android.graphics.Bitmap
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.UUID

data class SignatureStamp(
    val signatureBitmap: Bitmap,
    val targetPageNumber: Int,
    val xRatio: Float,
    val yRatio: Float,
    val widthRatio: Float = 0.35f
)

object PdfSignatureApplier {

    /**
     * Stamps a transparent signature bitmap as a lossless alpha-masked PDF Image XObject
     * directly over the target vector PDF page—honoring page `/Rotate` (0/90/180/270),
     * aspect-safe height clamping, owner-encryption removal, and atomic temp-file saving.
     */
    fun stampSignature(
        inputFile: File,
        outputFile: File,
        stamp: SignatureStamp
    ): File {
        require(inputFile.exists() && inputFile.length() > 0L) { "Berkas PDF sumber tidak ditemukan." }
        val sig = stamp.signatureBitmap
        require(!sig.isRecycled && sig.width > 0 && sig.height > 0) {
            "Gambar tanda tangan tidak valid."
        }
        outputFile.parentFile?.mkdirs()
        val tempOut = File(outputFile.parentFile, ".tmp_sig_${UUID.randomUUID()}.pdf")

        var savedOk = false
        try {
            PDDocument.load(inputFile, MemoryUsageSetting.setupMixed(16L * 1024L * 1024L)).use { doc ->
                if (doc.isEncrypted) {
                    doc.isAllSecurityToBeRemoved = true
                }
                val totalPages = doc.numberOfPages
                if (totalPages <= 0) throw IllegalStateException("PDF tidak memiliki halaman.")

                val targetIndex = (stamp.targetPageNumber - 1).coerceIn(0, totalPages - 1)
                val safeWidthRatio = stamp.widthRatio.coerceIn(0.10f, 0.85f)

                val page = doc.getPage(targetIndex)
                val box = page.cropBox ?: page.mediaBox
                val rawW = box.width.coerceAtLeast(1f)
                val rawH = box.height.coerceAtLeast(1f)
                val originX = box.lowerLeftX
                val originY = box.lowerLeftY
                val rotation = ((page.rotation % 360) + 360) % 360

                val visW = if (rotation == 90 || rotation == 270) rawH else rawW
                val visH = if (rotation == 90 || rotation == 270) rawW else rawH

                var sigW = (visW * safeWidthRatio).coerceAtLeast(24f)
                var sigH = (sigW * (sig.height.toFloat() / sig.width.toFloat())).coerceAtLeast(12f)
                val maxAllowedH = visH * 0.85f
                if (sigH > maxAllowedH && sigH > 0f) {
                    val downScale = maxAllowedH / sigH
                    sigW *= downScale
                    sigH *= downScale
                }

                val topDownX = (visW * stamp.xRatio.coerceIn(0f, 1f)) - (sigW / 2f)
                val topDownY = (visH * stamp.yRatio.coerceIn(0f, 1f)) - (sigH / 2f)

                val localX = topDownX.coerceIn(0f, (visW - sigW).coerceAtLeast(0f))
                val localTopY = topDownY.coerceIn(0f, (visH - sigH).coerceAtLeast(0f))
                val localBottomY = visH - localTopY - sigH

                val pdImage = LosslessFactory.createFromImage(doc, sig)
                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    cs.saveGraphicsState()
                    val rotMatrix = when (rotation) {
                        90 -> Matrix(0f, 1f, -1f, 0f, originX + rawW, originY)
                        180 -> Matrix(-1f, 0f, 0f, -1f, originX + rawW, originY + rawH)
                        270 -> Matrix(0f, -1f, 1f, 0f, originX, originY + rawH)
                        else -> Matrix(1f, 0f, 0f, 1f, originX, originY)
                    }
                    cs.transform(rotMatrix)
                    cs.drawImage(pdImage, localX, localBottomY, sigW, sigH)
                    cs.restoreGraphicsState()
                }

                doc.save(tempOut)
                savedOk = true
            }
        } finally {
            if (!savedOk) {
                try { tempOut.delete() } catch (_: Exception) { }
            }
        }

        PdfMerger.replaceFileAtomically(tempOut, outputFile)
        return outputFile
    }
}
