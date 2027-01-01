package com.offish.app.engine.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class CompressPreset(val label: String, val scale: Float, val jpegQuality: Int) {
    LIGHT("Ringan (Kualitas Tinggi)", 0.90f, 80),
    MEDIUM("Sedang (Rekomendasi)", 0.72f, 60),
    MAXIMUM("Maksimal (Ukuran Minimum)", 0.52f, 38)
}

data class CompressionResult(
    val outputFile: File,
    val originalSize: Long,
    val compressedSize: Long,
    val ratioPercent: Int
)

object PdfCompressor {

    /**
     * Compresses a PDF file using direct /DCTDecode JPEG embedding (avoiding Skia bloat).
     * Supports iterative convergence for targetSizeKb and safely falls back to the original
     * file if the source PDF is already smaller than the compressed result.
     */
    fun compress(
        inputFile: File,
        outputFile: File,
        preset: CompressPreset = CompressPreset.MEDIUM,
        targetSizeKb: Int? = null,
        onProgress: ((current: Int, total: Int) -> Unit)? = null
    ): CompressionResult {
        require(inputFile.exists() && inputFile.length() > 0L) { "Berkas PDF sumber tidak ditemukan." }
        val originalSize = inputFile.length()

        var scale = preset.scale
        var quality = preset.jpegQuality
        val targetBytes = if (targetSizeKb != null && targetSizeKb > 0) targetSizeKb * 1024L else null

        if (targetBytes != null && targetBytes < originalSize) {
            val ratio = targetBytes.toDouble() / originalSize.toDouble()
            scale = sqrt(ratio).toFloat().coerceIn(0.35f, 0.92f)
            quality = (ratio * 95.0).toInt().coerceIn(28, 78)
        }

        val maxAttempts = if (targetBytes != null) 3 else 1
        var bestTempFile: File? = null
        val createdTemps = mutableListOf<File>()
        val isInPlace = try {
            inputFile.canonicalFile == outputFile.canonicalFile
        } catch (_: Exception) {
            inputFile.absolutePath == outputFile.absolutePath
        }

        try {
            for (attempt in 0 until maxAttempts) {
                val attemptFile = if (attempt == 0 && maxAttempts == 1 && !isInPlace) {
                    outputFile
                } else {
                    File(outputFile.parentFile ?: inputFile.parentFile, ".cmp_try_${attempt}_${System.nanoTime()}.pdf").also {
                        createdTemps.add(it)
                    }
                }

                renderDirectCompressedPdf(
                    inputFile = inputFile,
                    destFile = attemptFile,
                    scaleFactor = scale,
                    jpegQuality = quality,
                    onProgress = onProgress
                )

                val attemptSize = attemptFile.length()
                if (bestTempFile == null || attemptSize < bestTempFile.length()) {
                    bestTempFile?.takeIf { it != attemptFile && it != outputFile }?.delete()
                    bestTempFile = attemptFile
                } else if (attemptFile != outputFile) {
                    attemptFile.delete()
                }

                if (targetBytes == null || attemptSize <= targetBytes) {
                    break
                }

                // Tighten scale & quality for next convergence pass
                val ratioNeeded = (targetBytes.toDouble() / attemptSize.coerceAtLeast(1L).toDouble()).coerceIn(0.35, 0.85)
                scale = (scale * sqrt(ratioNeeded).toFloat()).coerceIn(0.28f, 0.90f)
                quality = (quality * ratioNeeded).toInt().coerceIn(22, 75)
            }

            outputFile.parentFile?.mkdirs()
            val winner = bestTempFile
            if (winner != null && winner.exists() && winner.length() > 0L && winner.length() < originalSize) {
                if (winner != outputFile) {
                    winner.copyTo(outputFile, overwrite = true)
                    winner.delete()
                }
            } else {
                // Original PDF is already optimal (smaller than rasterized re-compression) -> preserve original lossless!
                if (winner != null && winner != outputFile) winner.delete()
                if (!isInPlace) {
                    inputFile.copyTo(outputFile, overwrite = true)
                }
            }
        } finally {
            for (tmp in createdTemps) {
                try { if (tmp != outputFile && tmp.exists()) tmp.delete() } catch (_: Throwable) { }
            }
        }

        val finalSize = outputFile.length()
        val percent = if (originalSize > 0L) {
            (((originalSize - finalSize).toDouble() / originalSize.toDouble()) * 100.0).roundToInt().coerceAtLeast(0)
        } else 0

        return CompressionResult(outputFile, originalSize, finalSize, percent)
    }

    private fun renderDirectCompressedPdf(
        inputFile: File,
        destFile: File,
        scaleFactor: Float,
        jpegQuality: Int,
        onProgress: ((current: Int, total: Int) -> Unit)?
    ) {
        val pageSpecs = mutableListOf<DirectPdfPageSpec>()

        ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val totalPages = renderer.pageCount
                if (totalPages <= 0) throw IllegalStateException("PDF tidak memiliki halaman.")

                for (i in 0 until totalPages) {
                    val pageSpec = renderer.openPage(i).use { page ->
                        val origW = page.width.coerceAtLeast(1)
                        val origH = page.height.coerceAtLeast(1)

                        // Uniform aspect-ratio preserving scale strictly capped at 2000px longest edge
                        val baseDpiScale = ((165f / 72f) * scaleFactor).coerceAtLeast(0.25f)
                        val uniformScale = minOf(baseDpiScale, 2000f / maxOf(origW, origH).toFloat())
                        val renderW = (origW * uniformScale).roundToInt().coerceIn(64, 2000)
                        val renderH = (origH * uniformScale).roundToInt().coerceIn(64, 2000)

                        val renderBmp = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
                        try {
                            renderBmp.eraseColor(Color.WHITE)
                            page.render(renderBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val baos = ByteArrayOutputStream()
                            renderBmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(20, 95), baos)
                            DirectPdfPageSpec(
                                pageWidthPt = origW.toFloat(),
                                pageHeightPt = origH.toFloat(),
                                jpegBytes = baos.toByteArray(),
                                imageWidthPx = renderW,
                                imageHeightPx = renderH,
                                drawLeftPt = 0f,
                                drawTopPt = 0f,
                                drawWidthPt = origW.toFloat(),
                                drawHeightPt = origH.toFloat()
                            )
                        } finally {
                            if (!renderBmp.isRecycled) renderBmp.recycle()
                        }
                    }
                    pageSpecs.add(pageSpec)
                    onProgress?.invoke(i + 1, totalPages)
                }
            }
        }

        DirectPdfWriter.writePages(pageSpecs, destFile)
    }
}
