package com.offish.app.engine.pdf

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.util.UUID

data class MergeSource(
    val file: File,
    val selectedPages: String = "All" // "All" or "1-3, 5"
)

object PdfMerger {

    /**
     * Merges multiple PDF files into one output PDF 100% losslessly at the PDF object-tree level
     * using PDFBox, safely handling owner-encrypted PDFs and atomic output replacement.
     */
    fun mergePdfs(
        sources: List<MergeSource>,
        outputFile: File,
        onProgress: ((current: Int, total: Int) -> Unit)? = null
    ): File {
        outputFile.parentFile?.mkdirs()
        val tempOut = File(outputFile.parentFile, ".tmp_merge_${UUID.randomUUID()}.pdf")
        val openSourceDocs = mutableListOf<PDDocument>()
        val outDoc = PDDocument(MemoryUsageSetting.setupMixed(16L * 1024L * 1024L))

        var savedOk = false
        try {
            val resolvedEntries = mutableListOf<Pair<PDDocument, List<Int>>>()
            var totalPagesToMerge = 0

            for (src in sources) {
                if (!src.file.exists() || src.file.length() <= 0L) continue
                try {
                    val pd = PDDocument.load(src.file, MemoryUsageSetting.setupMixed(8L * 1024L * 1024L))
                    if (pd.isEncrypted) {
                        pd.isAllSecurityToBeRemoved = true
                    }
                    openSourceDocs.add(pd)
                    val indices = parsePageRange(src.selectedPages, pd.numberOfPages)
                    if (indices.isNotEmpty()) {
                        resolvedEntries.add(pd to indices)
                        totalPagesToMerge += indices.size
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            if (totalPagesToMerge <= 0) {
                throw IllegalStateException("Tidak ada halaman valid yang dapat digabungkan dari berkas PDF terpilih.")
            }

            var processed = 0
            for ((srcDoc, pageIndices) in resolvedEntries) {
                for (idx in pageIndices) {
                    outDoc.importPage(srcDoc.getPage(idx))
                    processed++
                    onProgress?.invoke(processed, totalPagesToMerge)
                }
            }

            outDoc.save(tempOut)
            savedOk = true
        } finally {
            try { outDoc.close() } catch (_: Exception) { }
            for (srcDoc in openSourceDocs) {
                try { srcDoc.close() } catch (_: Exception) { }
            }
            if (!savedOk) {
                try { tempOut.delete() } catch (_: Exception) { }
            }
        }

        replaceFileAtomically(tempOut, outputFile)
        return outputFile
    }

    internal fun replaceFileAtomically(tempFile: File, targetFile: File) {
        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
    }

    /**
     * Parses page strings like "1-3, 5, 8-10" into 0-based indices, preserving user order
     * and rejecting malformed/negative/garbage tokens (e.g. "-3", "1-2-5", "abc-def").
     */
    fun parsePageRange(rangeStr: String, pageCount: Int): List<Int> {
        if (pageCount <= 0) return emptyList()
        val cleaned = rangeStr.trim()
        if (cleaned.isEmpty() || cleaned.equals("All", ignoreCase = true) || cleaned.equals("Semua", ignoreCase = true)) {
            return (0 until pageCount).toList()
        }

        val result = LinkedHashSet<Int>()
        val parts = cleaned.split(",")

        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.contains("-")) {
                val rangeParts = trimmed.split("-")
                if (rangeParts.size != 2) continue
                val leftStr = rangeParts[0].trim()
                val rightStr = rangeParts[1].trim()
                if (leftStr.isEmpty() || rightStr.isEmpty()) continue
                val rawStart = leftStr.toIntOrNull() ?: continue
                val rawEnd = rightStr.toIntOrNull() ?: continue
                if (rawStart <= 0 || rawEnd <= 0) continue

                val start = (rawStart - 1).coerceIn(0, pageCount - 1)
                val end = (rawEnd - 1).coerceIn(0, pageCount - 1)
                if (start <= end) {
                    for (p in start..end) result.add(p)
                } else {
                    for (p in start downTo end) result.add(p)
                }
            } else {
                val p = trimmed.toIntOrNull()
                if (p != null && p > 0) {
                    val idx = p - 1
                    if (idx in 0 until pageCount) {
                        result.add(idx)
                    }
                }
            }
        }

        return result.toList()
    }
}
