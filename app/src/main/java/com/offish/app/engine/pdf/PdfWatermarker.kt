package com.offish.app.engine.pdf

import android.graphics.Color
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class WatermarkOptions(
    val text: String,
    val opacityPercent: Int = 25,
    val isDiagonal: Boolean = true,
    val color: Int = Color.GRAY,
    val fontSizePt: Float = 42f,
    val addPageNumbers: Boolean = true,
    val pageNumberFormat: String = "Halaman %d dari %d"
)

object PdfWatermarker {

    /**
     * Appends true vector watermark text and vector page numbers directly over existing PDF pages
     * while honoring page `/Rotate` (0/90/180/270), owner-encryption removal, true page diagonal
     * fitting, and atomic sibling temp-file saving.
     */
    fun applyWatermark(
        inputFile: File,
        outputFile: File,
        options: WatermarkOptions
    ): File {
        require(inputFile.exists() && inputFile.length() > 0L) { "Berkas PDF sumber tidak ditemukan." }
        outputFile.parentFile?.mkdirs()
        val tempOut = File(outputFile.parentFile, ".tmp_wm_${UUID.randomUUID()}.pdf")

        var savedOk = false
        try {
            PDDocument.load(inputFile, MemoryUsageSetting.setupMixed(16L * 1024L * 1024L)).use { doc ->
                if (doc.isEncrypted) {
                    doc.isAllSecurityToBeRemoved = true
                }
                val totalPages = doc.numberOfPages
                if (totalPages <= 0) throw IllegalStateException("PDF tidak memiliki halaman.")

                val cleanWatermark = sanitizeWinAnsi(options.text)
                val wmAlpha = (options.opacityPercent.coerceIn(5, 100) / 100f)
                val rComp = ((options.color shr 16) and 0xFF) / 255f
                val gComp = ((options.color shr 8) and 0xFF) / 255f
                val bComp = (options.color and 0xFF) / 255f

                val wmFontDict = buildStandardType1FontDict("Helvetica-Bold")
                val numFontDict = buildStandardType1FontDict("Helvetica")
                val wmFontKey = COSName.getPDFName("OffishWMF")
                val numFontKey = COSName.getPDFName("OffishPGF")

                for (i in 0 until totalPages) {
                    val page = doc.getPage(i)
                    val box = page.cropBox ?: page.mediaBox
                    val rawW = box.width.coerceAtLeast(1f)
                    val rawH = box.height.coerceAtLeast(1f)
                    val originX = box.lowerLeftX
                    val originY = box.lowerLeftY
                    val rotation = ((page.rotation % 360) + 360) % 360

                    val visW = if (rotation == 90 || rotation == 270) rawH else rawW
                    val visH = if (rotation == 90 || rotation == 270) rawW else rawH

                    val resources = page.resources ?: PDResources().also { page.resources = it }
                    val resCos = resources.cosObject
                    val fontContainer = (resCos.getDictionaryObject(COSName.FONT) as? COSDictionary)
                        ?: COSDictionary().also { resCos.setItem(COSName.FONT, it) }
                    fontContainer.setItem(wmFontKey, wmFontDict)
                    fontContainer.setItem(numFontKey, numFontDict)

                    val wmGsName = resources.add(PDExtendedGraphicsState().apply {
                        nonStrokingAlphaConstant = wmAlpha
                        strokingAlphaConstant = wmAlpha
                    })
                    val numGsName = resources.add(PDExtendedGraphicsState().apply {
                        nonStrokingAlphaConstant = 0.78f
                    })

                    val sb = StringBuilder(320)
                    // Pre-concatenate CTM so local (0..visW, 0..visH) aligns with the viewer's upright page!
                    val rotCtm = when (rotation) {
                        90 -> "0 1 -1 0 ${fmt(originX + rawW)} ${fmt(originY)} cm\n"
                        180 -> "-1 0 0 -1 ${fmt(originX + rawW)} ${fmt(originY + rawH)} cm\n"
                        270 -> "0 -1 1 0 ${fmt(originX)} ${fmt(originY + rawH)} cm\n"
                        else -> "1 0 0 1 ${fmt(originX)} ${fmt(originY)} cm\n"
                    }

                    if (cleanWatermark.isNotBlank()) {
                        val maxLineW = if (options.isDiagonal) {
                            hypot(visW.toDouble(), visH.toDouble()).toFloat() * 0.72f
                        } else {
                            visW * 0.85f
                        }

                        var fontSize = options.fontSizePt.coerceAtLeast(10f)
                        val unitWidth = estimateHelveticaWidthUnits(cleanWatermark, bold = true)
                        val measuredW = unitWidth * fontSize
                        if (measuredW > maxLineW && measuredW > 0f) {
                            fontSize *= (maxLineW / measuredW)
                        }
                        val finalTextW = unitWidth * fontSize
                        val capHeight = fontSize * 0.70f

                        val centerX = visW / 2f
                        val centerY = visH / 2f

                        sb.append("q\n")
                        sb.append(rotCtm)
                        sb.append('/').append(wmGsName.name).append(" gs\n")
                        sb.append("${fmt(rComp)} ${fmt(gComp)} ${fmt(bComp)} rg\n")
                        sb.append("BT\n")
                        sb.append("/OffishWMF ${fmt(fontSize)} Tf\n")

                        if (options.isDiagonal) {
                            // Align angle with actual page diagonal so narrow/wide pages never clip edges
                            val rad = atan2(visH.toDouble(), visW.toDouble())
                            val cosA = cos(rad).toFloat()
                            val sinA = sin(rad).toFloat()
                            val dx = -finalTextW / 2f
                            val dy = -capHeight / 2f
                            val tx = centerX + dx * cosA - dy * sinA
                            val ty = centerY + dx * sinA + dy * cosA
                            sb.append("${fmt(cosA)} ${fmt(sinA)} ${fmt(-sinA)} ${fmt(cosA)} ${fmt(tx)} ${fmt(ty)} Tm\n")
                        } else {
                            val tx = centerX - finalTextW / 2f
                            val ty = centerY - capHeight / 2f
                            sb.append("1 0 0 1 ${fmt(tx)} ${fmt(ty)} Tm\n")
                        }
                        sb.append('(').append(escapePdfString(cleanWatermark)).append(") Tj\n")
                        sb.append("ET\nQ\n")
                    }

                    if (options.addPageNumbers) {
                        val rawNumText = try {
                            String.format(Locale.getDefault(), options.pageNumberFormat, i + 1, totalPages)
                        } catch (_: Exception) {
                            "Halaman ${i + 1} dari $totalPages"
                        }
                        val cleanNum = sanitizeWinAnsi(rawNumText)
                        if (cleanNum.isNotBlank()) {
                            val numSize = 10.5f
                            val numWidth = estimateHelveticaWidthUnits(cleanNum, bold = false) * numSize
                            val tx = (visW - numWidth) / 2f
                            val ty = 18f

                            sb.append("q\n")
                            sb.append(rotCtm)
                            sb.append('/').append(numGsName.name).append(" gs\n")
                            sb.append("0.24 0.27 0.31 rg\n")
                            sb.append("BT\n")
                            sb.append("/OffishPGF ${fmt(numSize)} Tf\n")
                            sb.append("1 0 0 1 ${fmt(tx)} ${fmt(ty)} Tm\n")
                            sb.append('(').append(escapePdfString(cleanNum)).append(") Tj\n")
                            sb.append("ET\nQ\n")
                        }
                    }

                    if (sb.isNotEmpty()) {
                        appendStreamToPage(doc, page.cosObject, sb.toString().toByteArray(Charsets.ISO_8859_1))
                    }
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

    private fun buildStandardType1FontDict(baseFontName: String): COSDictionary {
        return COSDictionary().apply {
            setItem(COSName.TYPE, COSName.FONT)
            setItem(COSName.SUBTYPE, COSName.TYPE1)
            setItem(COSName.BASE_FONT, COSName.getPDFName(baseFontName))
            setItem(COSName.ENCODING, COSName.WIN_ANSI_ENCODING)
        }
    }

    private fun appendStreamToPage(doc: PDDocument, pageDict: COSDictionary, overlayBytes: ByteArray) {
        val guardStart = PDStream(doc).apply {
            createOutputStream(COSName.FLATE_DECODE).use { it.write("q\n".toByteArray(Charsets.ISO_8859_1)) }
        }
        val overlayStream = PDStream(doc).apply {
            createOutputStream(COSName.FLATE_DECODE).use { out ->
                out.write("\nQ\n".toByteArray(Charsets.ISO_8859_1))
                out.write(overlayBytes)
            }
        }

        val existing = pageDict.getDictionaryObject(COSName.CONTENTS)
        val newContents = COSArray()
        when (existing) {
            null -> {
                val direct = PDStream(doc).apply {
                    createOutputStream(COSName.FLATE_DECODE).use { it.write(overlayBytes) }
                }
                pageDict.setItem(COSName.CONTENTS, direct)
                return
            }
            is COSArray -> {
                newContents.add(guardStart)
                newContents.addAll(existing)
                newContents.add(overlayStream)
            }
            else -> {
                newContents.add(guardStart)
                newContents.add(existing)
                newContents.add(overlayStream)
            }
        }
        pageDict.setItem(COSName.CONTENTS, newContents)
    }

    private fun estimateHelveticaWidthUnits(text: String, bold: Boolean): Float {
        var total = 0f
        for (ch in text) {
            total += when {
                ch == ' ' || ch == 'i' || ch == 'l' || ch == 'I' || ch == '.' || ch == ',' -> 0.28f
                ch == 'm' || ch == 'w' || ch == 'M' || ch == 'W' -> 0.84f
                ch.isUpperCase() -> if (bold) 0.69f else 0.66f
                ch.isDigit() -> 0.56f
                else -> if (bold) 0.56f else 0.52f
            }
        }
        return total
    }

    private fun escapePdfString(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (ch in s) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '(' -> sb.append("\\(")
                ')' -> sb.append("\\)")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun fmt(v: Float): String = String.format(Locale.US, "%.3f", v)

    internal fun sanitizeWinAnsi(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val code = ch.code
            when {
                code in 0x20..0x7E || code in 0xA0..0xFF -> sb.append(ch)
                ch == '–' || ch == '—' -> sb.append('-')
                ch == '“' || ch == '”' -> sb.append('"')
                ch == '‘' || ch == '’' -> sb.append('\'')
                ch == '•' -> sb.append('*')
                ch.isWhitespace() -> sb.append(' ')
                else -> Unit
            }
        }
        return sb.toString()
    }
}
