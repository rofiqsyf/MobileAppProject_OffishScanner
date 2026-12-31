package com.offish.app.engine.pdf

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File

sealed class SplitOption {
    data class ByRange(val rangeString: String) : SplitOption()
    data class EveryNPages(val n: Int) : SplitOption()
    data class ExtractPages(val pages: List<Int>) : SplitOption()
}

object PdfSplitter {

    /**
     * Splits an input PDF into one or more PDF files 100% losslessly at the PDF object-tree level,
     * safely handling owner-encrypted documents and integer bounds.
     */
    fun splitPdf(
        inputFile: File,
        outputDir: File,
        baseName: String,
        option: SplitOption
    ): List<File> {
        require(inputFile.exists() && inputFile.length() > 0L) { "Berkas PDF sumber tidak ditemukan." }
        val safeBase = baseName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "Split_PDF" }
        val createdFiles = mutableListOf<File>()
        outputDir.mkdirs()

        PDDocument.load(inputFile, MemoryUsageSetting.setupMixed(16L * 1024L * 1024L)).use { srcDoc ->
            if (srcDoc.isEncrypted) {
                srcDoc.isAllSecurityToBeRemoved = true
            }
            val totalPages = srcDoc.numberOfPages
            if (totalPages <= 0) throw IllegalStateException("PDF tidak memiliki halaman.")

            when (option) {
                is SplitOption.ByRange -> {
                    val ranges = option.rangeString.split(";").map { it.trim() }.filter { it.isNotEmpty() }
                    for ((idx, r) in ranges.withIndex()) {
                        val indices = PdfMerger.parsePageRange(r, totalPages)
                        if (indices.isNotEmpty()) {
                            val out = File(outputDir, "${safeBase}_part_${idx + 1}.pdf")
                            writeVectorSubset(srcDoc, indices, out)
                            createdFiles.add(out)
                        }
                    }
                }
                is SplitOption.EveryNPages -> {
                    val chunkSize = option.n.coerceIn(1, totalPages)
                    val totalChunks = ((totalPages.toLong() + chunkSize - 1L) / chunkSize).toInt()
                    for (chunk in 0 until totalChunks) {
                        val start = chunk * chunkSize
                        val end = minOf(start + chunkSize, totalPages)
                        val indices = (start until end).toList()
                        val out = File(outputDir, "${safeBase}_part_${chunk + 1}.pdf")
                        writeVectorSubset(srcDoc, indices, out)
                        createdFiles.add(out)
                    }
                }
                is SplitOption.ExtractPages -> {
                    val validIndices = option.pages.map { it - 1 }.filter { it in 0 until totalPages }.distinct()
                    if (validIndices.isNotEmpty()) {
                        val out = File(outputDir, "${safeBase}_extracted.pdf")
                        writeVectorSubset(srcDoc, validIndices, out)
                        createdFiles.add(out)
                    }
                }
            }
        }

        if (createdFiles.isEmpty()) {
            throw IllegalArgumentException("Rentang halaman tidak cocok dengan jumlah halaman dokumen.")
        }

        return createdFiles
    }

    private fun writeVectorSubset(srcDoc: PDDocument, indices: List<Int>, outFile: File) {
        outFile.parentFile?.mkdirs()
        PDDocument(MemoryUsageSetting.setupMixed(8L * 1024L * 1024L)).use { partDoc ->
            for (idx in indices) {
                partDoc.importPage(srcDoc.getPage(idx))
            }
            partDoc.save(outFile)
        }
    }
}
