package com.offish.app.engine.word

import com.offish.app.engine.ocr.OcrLineBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OnnxLayoutAndTableEngineTest {

    @Test
    fun testBundledOnnxModelsAndExact48TokenSlanetDictionaryExist() {
        val candidates = listOf(File("src/main/assets"), File("app/src/main/assets"))
        val assetsRoot = candidates.firstOrNull { it.isDirectory }
        assertNotNull("Expected src/main/assets directory", assetsRoot)

        val slanet = File(assetsRoot!!, "models/slanet-plus.onnx")
        val docLayout = File(assetsRoot, "models/pp-doclayout-s.onnx")
        val dictFile = File(assetsRoot, "models/table_structure_dict.txt")

        assertTrue("SLANet_plus ONNX model must exist and be > 7 MB", slanet.isFile && slanet.length() > 7_000_000L)
        assertTrue("PP-DocLayout-S ONNX model must exist and be > 4 MB", docLayout.isFile && docLayout.length() > 4_000_000L)
        assertTrue("SLANet dictionary file must exist", dictFile.isFile)

        val dictLines = dictFile.readLines(Charsets.UTF_8).filter { it.isNotEmpty() }
        assertEquals("Embedded SLANet_plus dictionary must contain exactly 48 tokens (sos + 48 + eos = 50)", 48, dictLines.size)
        assertEquals("<td></td>", dictLines.last())
        assertEquals(23, OnnxLayoutAndTableEngine.LAYOUT_LABELS.size)
    }

    @Test
    fun testDecodeSlanetPredictionsPreservesMergedCellsAndMatchesOcrText() {
        val dict = OnnxLayoutAndTableEngine.FALLBACK_SLANET_TOKENS
        val eosIdx = dict.size + 1

        fun tokIdx(token: String): Int = dict.indexOf(token) + 1

        // 2x3 table with Row 0 Col 0+1 colspan="2" and Col 2 rowspan="2"
        val seq = listOf(
            0, // sos
            tokIdx("<tbody>"),
            tokIdx("<tr>"),
            tokIdx("<td"), tokIdx(" colspan=\"2\""), tokIdx(">"), tokIdx("</td>"),
            tokIdx("<td"), tokIdx(" rowspan=\"2\""), tokIdx(">"), tokIdx("</td>"),
            tokIdx("</tr>"),
            tokIdx("<tr>"),
            tokIdx("<td></td>"),
            tokIdx("<td></td>"),
            tokIdx("</tr>"),
            tokIdx("</tbody>"),
            eosIdx
        )

        val boxList = mapOf(
            // Bounding boxes align to OPENING `<td` / `<td></td>` tokens per PaddleOCR SLANet_plus spec!
            3 to floatArrayOf(0.0f, 0.0f, 0.66f, 0.0f, 0.66f, 0.5f, 0.0f, 0.5f),   // Header merged (cols 0+1)
            7 to floatArrayOf(0.66f, 0.0f, 1.0f, 0.0f, 1.0f, 1.0f, 0.66f, 1.0f),  // Right merged (rows 0+1)
            13 to floatArrayOf(0.0f, 0.5f, 0.33f, 0.5f, 0.33f, 1.0f, 0.0f, 1.0f), // A2
            14 to floatArrayOf(0.33f, 0.5f, 0.66f, 0.5f, 0.66f, 1.0f, 0.33f, 1.0f) // B2
        )

        val probSeq = seq.map { cls ->
            FloatArray(50) { i -> if (i == cls) 10f else -10f }
        }
        val locSeq = seq.indices.map { t ->
            boxList[t] ?: FloatArray(8)
        }

        val slots = OnnxLayoutAndTableEngine.decodeSlanetPredictions(locSeq, probSeq, dict)
        assertEquals(4, slots.size)
        assertEquals(2, slots[0].colSpan)
        assertEquals(1, slots[0].rowSpan)
        assertEquals(2, slots[1].col)
        assertEquals(2, slots[1].rowSpan)
        assertEquals(1, slots[2].row)
        assertEquals(0, slots[2].col)
        assertEquals(1, slots[3].row)
        assertEquals(1, slots[3].col)

        val ocrLines = listOf(
            OcrLineBox("Ringkasan Biaya", left = 40f, top = 20f, right = 180f, bottom = 40f),
            OcrLineBox("Status", left = 220f, top = 40f, right = 280f, bottom = 60f),
            OcrLineBox("Item A", left = 20f, top = 70f, right = 80f, bottom = 90f),
            OcrLineBox("Rp 50.000", left = 120f, top = 70f, right = 185f, bottom = 90f)
        )

        val table = OnnxLayoutAndTableEngine.buildDocxTableFromSlanetSlots(
            slots = slots,
            cropLeftPx = 0f,
            cropTopPx = 0f,
            cropWidthPx = 300f,
            cropHeightPx = 100f,
            ocrLines = ocrLines,
            printablePt = 480f
        )
        assertNotNull(table)
        assertEquals(2, table!!.styledCells.size)
        assertEquals("Ringkasan Biaya", table.styledCells[0][0].text)
        assertEquals(2, table.styledCells[0][0].gridSpan)
        assertEquals("Status", table.styledCells[0][1].text)
        assertEquals("restart", table.styledCells[0][1].vMerge)
        assertEquals("Item A", table.styledCells[1][0].text)
        assertEquals("Rp 50.000", table.styledCells[1][1].text)
        assertEquals("continue", table.styledCells[1][2].vMerge)
    }

    @Test
    fun testSlanetParserHandlesColspanRowspanCollisionMalformedTokensAndNanBoxes() {
        val dict = OnnxLayoutAndTableEngine.FALLBACK_SLANET_TOKENS
        val eosIdx = dict.size + 1
        fun tokIdx(token: String): Int = dict.indexOf(token) + 1

        // Row 0: col 0 rowspan="2", col 1..2 normal
        // Row 1: orphaned `<td` (aborted before `>`), then colspan="2" (MUST land at col 1, NOT overwrite col 0!)
        val seq = listOf(
            0,
            tokIdx("<tbody>"),
            tokIdx("<tr>"),
            tokIdx("<td"), tokIdx(" rowspan=\"2\""), tokIdx(">"), tokIdx("</td>"),
            tokIdx("<td></td>"),
            tokIdx("<td></td>"),
            tokIdx("</tr>"),
            tokIdx("<tr>"),
            tokIdx("<td"), // malformed orphan without '>'
            tokIdx("<td"), tokIdx(" colspan=\"2\""), tokIdx(">"), tokIdx("</td>"),
            tokIdx("</tr>"),
            tokIdx("</tbody>"),
            eosIdx
        )
        val probSeq = seq.map { cls -> FloatArray(50) { i -> if (i == cls) 10f else -10f } }
        val locSeq = seq.indices.map { t ->
            when (t) {
                3 -> floatArrayOf(Float.NaN, 0f, 0.3f, 0f, 0.3f, 1f, 0f, 1f) // NaN must be clamped safely to 0f
                12 -> floatArrayOf(0.3f, 0.5f, 1f, 0.5f, 1f, 1f, 0.3f, 1f)
                else -> FloatArray(8)
            }
        }
        val slots = OnnxLayoutAndTableEngine.decodeSlanetPredictions(locSeq, probSeq, dict)
        assertEquals(4, slots.size)
        // NaN coordinate must become finite 0f
        assertTrue(slots[0].boxNorm.all { it.isFinite() && it in 0f..1f })
        // colspan="2" on row 1 must skip occupied (1,0) and land at (1,1) with box aligned to token 12!
        val merged = slots.last()
        assertEquals(1, merged.row)
        assertEquals(1, merged.col)
        assertEquals(2, merged.colSpan)
        assertEquals(0.3f, merged.boxNorm[0], 0.01f)
    }
}

