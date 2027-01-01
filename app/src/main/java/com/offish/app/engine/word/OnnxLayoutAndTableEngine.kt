package com.offish.app.engine.word

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import com.offish.app.engine.ocr.OcrLineBox
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Detected layout region from on-device PP-DocLayout-S (4.69 MB ONNX, Apache-2.0).
 */
data class DetectedLayoutRegion(
    val label: String,
    val score: Float,
    val rectPx: RectF
)

/**
 * Single table cell parsed from SLANet_plus HTML tokens + 8-point quad coordinates.
 */
internal data class SlanetCellSlot(
    val row: Int,
    val col: Int,
    val colSpan: Int,
    val rowSpan: Int,
    val boxNorm: FloatArray // [left, top, right, bottom] normalized 0..1 inside table crop
)

/**
 * Full on-device offline AI document layout & table structure engine powered by ONNX Runtime Mobile:
 * 1) `models/pp-doclayout-s.onnx` (4.69 MB, Apache-2.0): Detects 23 layout classes (tables, titles,
 *    text columns, formulas, charts, headers, footers, seals).
 * 2) `models/slanet-plus.onnx` (7.40 MB, Apache-2.0): Predicts exact HTML table topology including
 *    merged cells (`colspan` & `rowspan`) and cell bounding quads even on borderless or scanned tables!
 */
object OnnxLayoutAndTableEngine {

    private const val LAYOUT_MODEL_ASSET = "models/pp-doclayout-s.onnx"
    private const val SLANET_MODEL_ASSET = "models/slanet-plus.onnx"
    private const val SLANET_DICT_ASSET = "models/table_structure_dict.txt"

    private const val LAYOUT_INPUT_SIZE = 480
    private const val SLANET_INPUT_SIZE = 488

    private val IMAGENET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val IMAGENET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    // Exact 23-class label list from PP-DocLayout-S inference.yml
    val LAYOUT_LABELS: List<String> = listOf(
        "paragraph_title", "image", "text", "number", "abstract", "content",
        "figure_title", "formula", "table", "table_title", "reference", "doc_title",
        "footnote", "header", "algorithm", "footer", "seal", "chart_title",
        "chart", "formula_number", "header_image", "footer_image", "aside_text"
    )

    // Exact 48-token embedded dictionary inside slanet-plus.onnx ('sos'=0, 1..48, 'eos'=49)
    internal val FALLBACK_SLANET_TOKENS: List<String> = listOf(
        "<thead>", "</thead>", "<tbody>", "</tbody>", "<tr>", "</tr>",
        "<td", ">", "</td>"
    ) + (2..20).map { " colspan=\"$it\"" } +
        (2..20).map { " rowspan=\"$it\"" } +
        listOf("<td></td>")

    private val initLock = Any()
    private val isInitialized = AtomicBoolean(false)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var layoutSession: OrtSession? = null

    @Volatile
    private var slanetSession: OrtSession? = null

    @Volatile
    private var slanetTokens: List<String> = FALLBACK_SLANET_TOKENS

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun ensureLoaded(): Boolean {
        if (isInitialized.get()) {
            return layoutSession != null || slanetSession != null
        }
        val ctx = appContext ?: return false
        synchronized(initLock) {
            if (isInitialized.get()) return layoutSession != null || slanetSession != null
            try {
                val env = OrtEnvironment.getEnvironment()
                ortEnv = env

                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }

                // Load SLANet_plus dictionary directly from assets (fallback to embedded list)
                slanetTokens = try {
                    ctx.assets.open(SLANET_DICT_ASSET).bufferedReader(Charsets.UTF_8).use { br ->
                        val lines = br.readLines().filter { it.isNotEmpty() }
                        if (lines.size == 48) lines else FALLBACK_SLANET_TOKENS
                    }
                } catch (_: Throwable) {
                    FALLBACK_SLANET_TOKENS
                }

                layoutSession = try {
                    val bytes = ctx.assets.open(LAYOUT_MODEL_ASSET).use { it.readBytes() }
                    env.createSession(bytes, opts)
                } catch (_: Throwable) {
                    null
                }

                slanetSession = try {
                    val bytes = ctx.assets.open(SLANET_MODEL_ASSET).use { it.readBytes() }
                    env.createSession(bytes, opts)
                } catch (_: Throwable) {
                    null
                }
            } catch (_: Throwable) {
                layoutSession = null
                slanetSession = null
            } finally {
                isInitialized.set(true)
            }
            return layoutSession != null || slanetSession != null
        }
    }

    fun isAvailable(): Boolean = ensureLoaded()

    /**
     * Runs PP-DocLayout-S on a rendered PDF page bitmap and returns detected regions above [scoreThreshold].
     */
    fun detectLayoutRegions(
        pageBitmap: Bitmap,
        scoreThreshold: Float = 0.40f
    ): List<DetectedLayoutRegion> {
        if (!ensureLoaded()) return emptyList()
        val env = ortEnv ?: return emptyList()
        val session = layoutSession ?: return emptyList()

        val origW = pageBitmap.width.toFloat().coerceAtLeast(1f)
        val origH = pageBitmap.height.toFloat().coerceAtLeast(1f)

        val resized = Bitmap.createScaledBitmap(pageBitmap, LAYOUT_INPUT_SIZE, LAYOUT_INPUT_SIZE, true)
        try {
            val imageBuf = bitmapToNchwFloatBuffer(resized, LAYOUT_INPUT_SIZE, LAYOUT_INPUT_SIZE)
            val scaleArr = floatArrayOf(
                LAYOUT_INPUT_SIZE.toFloat() / origH,
                LAYOUT_INPUT_SIZE.toFloat() / origW
            )
            OnnxTensor.createTensor(env, imageBuf, longArrayOf(1, 3, LAYOUT_INPUT_SIZE.toLong(), LAYOUT_INPUT_SIZE.toLong())).use { imgTensor ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(scaleArr), longArrayOf(1, 2)).use { scaleTensor ->
                    val inputs = mapOf(
                        "image" to imgTensor,
                        "scale_factor" to scaleTensor
                    )
                    session.run(inputs).use { results ->
                        val raw = results[0].value
                        val rows: Array<FloatArray> = when (raw) {
                            is Array<*> -> raw.filterIsInstance<FloatArray>().toTypedArray()
                            else -> emptyArray()
                        }
                        val out = mutableListOf<DetectedLayoutRegion>()
                        for (row in rows) {
                            if (row.size < 6) continue
                            val clsId = row[0].roundToInt()
                            val score = row[1]
                            if (score < scoreThreshold || clsId !in LAYOUT_LABELS.indices) continue
                            val x1 = row[2].coerceIn(0f, origW)
                            val y1 = row[3].coerceIn(0f, origH)
                            val x2 = row[4].coerceIn(0f, origW)
                            val y2 = row[5].coerceIn(0f, origH)
                            if (x2 - x1 < 8f || y2 - y1 < 8f) continue
                            out.add(
                                DetectedLayoutRegion(
                                    label = LAYOUT_LABELS[clsId],
                                    score = score,
                                    rectPx = RectF(x1, y1, x2, y2)
                                )
                            )
                        }
                        return out.sortedWith(compareBy<DetectedLayoutRegion> { it.rectPx.top }.thenBy { it.rectPx.left })
                    }
                }
            }
        } catch (_: Throwable) {
            return emptyList()
        } finally {
            if (resized !== pageBitmap && !resized.isRecycled) resized.recycle()
        }
    }

    /**
     * Runs SLANet_plus on a cropped table bitmap and matches OCR lines into exact predicted grid cells
     * (preserving `gridSpan` and `vMerge`). Returns `null` if the model does not find a valid table.
     */
    internal fun recognizeTableWithSlanet(
        tableCrop: Bitmap,
        cropLeftPx: Float,
        cropTopPx: Float,
        cropWidthPx: Float,
        cropHeightPx: Float,
        ocrLines: List<OcrLineBox>,
        pageBitmapWidth: Float,
        printablePt: Float
    ): DocxPageBlock.Table? {
        if (!ensureLoaded()) return null
        val env = ortEnv ?: return null
        val session = slanetSession ?: return null
        if (tableCrop.width < 24 || tableCrop.height < 24) return null

        // Preserve aspect ratio on padded 488x488 zero canvas (matches PaddleX SLANet_plus PaddingTableImage + BGR)
        val scale = SLANET_INPUT_SIZE.toFloat() / max(tableCrop.width, tableCrop.height).toFloat()
        val drawW = (tableCrop.width * scale).roundToInt().coerceIn(1, SLANET_INPUT_SIZE)
        val drawH = (tableCrop.height * scale).roundToInt().coerceIn(1, SLANET_INPUT_SIZE)
        val padded = Bitmap.createBitmap(SLANET_INPUT_SIZE, SLANET_INPUT_SIZE, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(padded)
            canvas.drawColor(Color.BLACK)
            val scaledCrop = Bitmap.createScaledBitmap(tableCrop, drawW, drawH, true)
            try {
                canvas.drawBitmap(scaledCrop, 0f, 0f, null)
            } finally {
                if (scaledCrop !== tableCrop && !scaledCrop.isRecycled) scaledCrop.recycle()
            }

            val inputBuf = bitmapToNchwFloatBuffer(padded, SLANET_INPUT_SIZE, SLANET_INPUT_SIZE, bgrOrder = true)
            OnnxTensor.createTensor(env, inputBuf, longArrayOf(1, 3, SLANET_INPUT_SIZE.toLong(), SLANET_INPUT_SIZE.toLong())).use { xTensor ->
                session.run(mapOf("x" to xTensor)).use { results ->
                    if (results.size() < 2) return null
                    val locBatch = results[0].value as? Array<*> ?: return null
                    val probBatch = results[1].value as? Array<*> ?: return null
                    val locSeq = (locBatch.firstOrNull() as? Array<*>)?.filterIsInstance<FloatArray>() ?: return null
                    val probSeq = (probBatch.firstOrNull() as? Array<*>)?.filterIsInstance<FloatArray>() ?: return null
                    if (locSeq.isEmpty() || probSeq.isEmpty()) return null

                    // Map normalized coords from padded square back to actual unpadded crop ratio
                    val unpadXScale = SLANET_INPUT_SIZE.toFloat() / drawW.toFloat()
                    val unpadYScale = SLANET_INPUT_SIZE.toFloat() / drawH.toFloat()

                    val decoded = decodeSlanetPredictions(
                        locSeq = locSeq,
                        probSeq = probSeq,
                        dictTokens = slanetTokens,
                        xScale = unpadXScale,
                        yScale = unpadYScale
                    )
                    if (decoded.isEmpty()) return null

                    return buildDocxTableFromSlanetSlots(
                        slots = decoded,
                        cropLeftPx = cropLeftPx,
                        cropTopPx = cropTopPx,
                        cropWidthPx = cropWidthPx,
                        cropHeightPx = cropHeightPx,
                        ocrLines = ocrLines,
                        printablePt = printablePt
                    )
                }
            }
        } catch (_: Throwable) {
            return null
        } finally {
            if (!padded.isRecycled) padded.recycle()
        }
    }

    private fun bitmapToNchwFloatBuffer(
        bitmap: Bitmap,
        w: Int,
        h: Int,
        bgrOrder: Boolean = false
    ): FloatBuffer {
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val buf = FloatBuffer.allocate(3 * count)
        val c1Offset = count
        val c2Offset = 2 * count
        val inv255 = 1f / 255f
        for (i in 0 until count) {
            val p = pixels[i]
            val r = ((p shr 16) and 0xFF) * inv255
            val g = ((p shr 8) and 0xFF) * inv255
            val b = (p and 0xFF) * inv255
            if (bgrOrder) {
                // PaddleOCR SLANet_plus expects BGR channel order with ImageNet normalization
                buf.put(i, (b - IMAGENET_MEAN[0]) / IMAGENET_STD[0])
                buf.put(c1Offset + i, (g - IMAGENET_MEAN[1]) / IMAGENET_STD[1])
                buf.put(c2Offset + i, (r - IMAGENET_MEAN[2]) / IMAGENET_STD[2])
            } else {
                // PP-DocLayout-S expects RGB channel order with ImageNet normalization
                buf.put(i, (r - IMAGENET_MEAN[0]) / IMAGENET_STD[0])
                buf.put(c1Offset + i, (g - IMAGENET_MEAN[1]) / IMAGENET_STD[1])
                buf.put(c2Offset + i, (b - IMAGENET_MEAN[2]) / IMAGENET_STD[2])
            }
        }
        buf.rewind()
        return buf
    }

    /**
     * Pure-Kotlin greedy decoder for SLANet_plus sequence logits (`[T, 50]`) & cell quads (`[T, 8]`).
     * Token indexing strictly matches the embedded `slanet-plus.onnx` character dictionary:
     * index `0` = `sos`, `1..dictTokens.size` = HTML structure tokens, `dictTokens.size + 1` = `eos`.
     * Matches PaddleOCR `TableLabelDecode`: bounding boxes are aligned to opening `<td` / `<td></td>` tokens!
     */
    internal fun decodeSlanetPredictions(
        locSeq: List<FloatArray>,
        probSeq: List<FloatArray>,
        dictTokens: List<String> = FALLBACK_SLANET_TOKENS,
        xScale: Float = 1f,
        yScale: Float = 1f
    ): List<SlanetCellSlot> {
        val eosIdx = dictTokens.size + 1
        val tokensOut = mutableListOf<String>()
        val locByTokenIndex = mutableListOf<FloatArray?>()
        val steps = min(locSeq.size, probSeq.size)

        fun finiteNorm(v: Float, scale: Float): Float =
            if (v.isFinite()) (v * scale).coerceIn(0f, 1f) else 0f

        for (t in 0 until steps) {
            val probs = probSeq[t]
            var bestIdx = 0
            var bestVal = Float.NEGATIVE_INFINITY
            for (c in probs.indices) {
                if (probs[c] > bestVal) {
                    bestVal = probs[c]
                    bestIdx = c
                }
            }
            if (bestIdx == eosIdx) break
            if (bestIdx == 0) continue // skip sos
            val dictIdx = bestIdx - 1
            if (dictIdx !in dictTokens.indices) continue
            val tok = dictTokens[dictIdx]
            tokensOut.add(tok)

            val loc = locSeq[t]
            if (tok == "<td" || tok == "<td></td>") {
                val box = if (loc.size >= 8) {
                    val x1 = finiteNorm(minOf(loc[0], loc[2], loc[4], loc[6]), xScale)
                    val x2 = finiteNorm(maxOf(loc[0], loc[2], loc[4], loc[6]), xScale)
                    val y1 = finiteNorm(minOf(loc[1], loc[3], loc[5], loc[7]), yScale)
                    val y2 = finiteNorm(maxOf(loc[1], loc[3], loc[5], loc[7]), yScale)
                    floatArrayOf(x1, y1, x2, y2)
                } else if (loc.size >= 4) {
                    val x1 = finiteNorm(min(loc[0], loc[2]), xScale)
                    val x2 = finiteNorm(max(loc[0], loc[2]), xScale)
                    val y1 = finiteNorm(min(loc[1], loc[3]), yScale)
                    val y2 = finiteNorm(max(loc[1], loc[3]), yScale)
                    floatArrayOf(x1, y1, x2, y2)
                } else {
                    floatArrayOf(0f, 0f, 0f, 0f)
                }
                locByTokenIndex.add(box)
            } else {
                locByTokenIndex.add(null)
            }
        }

        return parseHtmlTableTokensToSlots(tokensOut, locByTokenIndex)
    }

    /**
     * Parses HTML structure tokens emitted by SLANet_plus into a collision-free `(row, col, colSpan, rowSpan)`
     * table grid with accurate span occupancy tracking across all covered columns.
     */
    internal fun parseHtmlTableTokensToSlots(
        tokens: List<String>,
        tokenBoxes: List<FloatArray?>
    ): List<SlanetCellSlot> {
        val slots = mutableListOf<SlanetCellSlot>()
        val occupied = HashSet<Long>()
        fun key(r: Int, c: Int): Long = (r.toLong() shl 32) or (c.toLong() and 0xFFFFFFFFL)

        var row = -1
        var col = 0
        var inOpenTd = false
        var pendingColSpan = 1
        var pendingRowSpan = 1
        var pendingBox: FloatArray? = null

        val colSpanRx = Regex("""colspan="(\d+)"""")
        val rowSpanRx = Regex("""rowspan="(\d+)"""")

        fun emitCell(colSpan: Int, rowSpan: Int, boxOrNull: FloatArray?) {
            if (row < 0) row = 0
            val cs = colSpan.coerceIn(1, 24)
            val rs = rowSpan.coerceIn(1, 24)
            // Advance col until the ENTIRE horizontal span [col, col + cs) is free of descending rowspans
            while (col < 64 && (0 until cs).any { dc -> occupied.contains(key(row, col + dc)) }) {
                col++
            }
            val box = boxOrNull ?: floatArrayOf(0f, 0f, 0f, 0f)
            slots.add(SlanetCellSlot(row = row, col = col, colSpan = cs, rowSpan = rs, boxNorm = box))
            for (dr in 0 until rs) {
                for (dc in 0 until cs) {
                    occupied.add(key(row + dr, col + dc))
                }
            }
            col += cs
        }

        for ((idx, rawTok) in tokens.withIndex()) {
            val tok = rawTok.trim()
            when {
                tok == "<tr>" -> {
                    row++
                    col = 0
                    inOpenTd = false
                    pendingColSpan = 1
                    pendingRowSpan = 1
                    pendingBox = null
                }
                tok == "</tr>" -> {
                    inOpenTd = false
                    pendingBox = null
                }
                tok == "<td></td>" -> {
                    emitCell(1, 1, tokenBoxes.getOrNull(idx))
                }
                tok == "<td" -> {
                    inOpenTd = true
                    pendingColSpan = 1
                    pendingRowSpan = 1
                    pendingBox = tokenBoxes.getOrNull(idx)
                }
                inOpenTd && tok.startsWith("colspan=") -> {
                    colSpanRx.find(tok)?.groupValues?.get(1)?.toIntOrNull()?.let { pendingColSpan = it }
                }
                inOpenTd && tok.startsWith("rowspan=") -> {
                    rowSpanRx.find(tok)?.groupValues?.get(1)?.toIntOrNull()?.let { pendingRowSpan = it }
                }
                inOpenTd && tok == ">" -> {
                    emitCell(pendingColSpan, pendingRowSpan, pendingBox)
                    inOpenTd = false
                    pendingBox = null
                }
            }
        }
        return slots
    }

    internal fun buildDocxTableFromSlanetSlots(
        slots: List<SlanetCellSlot>,
        cropLeftPx: Float,
        cropTopPx: Float,
        cropWidthPx: Float,
        cropHeightPx: Float,
        ocrLines: List<OcrLineBox>,
        printablePt: Float
    ): DocxPageBlock.Table? {
        if (slots.size < 2) return null
        val numRows = slots.maxOf { it.row + it.rowSpan }.coerceAtLeast(1)
        val numCols = slots.maxOf { it.col + it.colSpan }.coerceAtLeast(1)
        if (numRows < 2 || numCols < 2 || numRows > 120 || numCols > 32) return null

        val safeW = cropWidthPx.coerceAtLeast(1f)
        val safeH = cropHeightPx.coerceAtLeast(1f)

        // Match each OCR line inside this table region to the best overlapping SLANet cell slot
        val slotTextMap = HashMap<SlanetCellSlot, MutableList<OcrLineBox>>()
        for (line in ocrLines) {
            val cx = (line.left + line.right) * 0.5f
            val cy = (line.top + line.bottom) * 0.5f
            if (cx < cropLeftPx - 6f || cx > cropLeftPx + safeW + 6f ||
                cy < cropTopPx - 6f || cy > cropTopPx + safeH + 6f
            ) continue

            val nx = ((cx - cropLeftPx) / safeW).coerceIn(0f, 1f)
            val ny = ((cy - cropTopPx) / safeH).coerceIn(0f, 1f)

            var bestSlot: SlanetCellSlot? = null
            var bestDist = Float.MAX_VALUE
            for (slot in slots) {
                val b = slot.boxNorm
                val inside = nx in (b[0] - 0.025f)..(b[2] + 0.025f) &&
                    ny in (b[1] - 0.025f)..(b[3] + 0.025f)
                val scx = (b[0] + b[2]) * 0.5f
                val scy = (b[1] + b[3]) * 0.5f
                val dist = (nx - scx) * (nx - scx) + (ny - scy) * (ny - scy)
                val effDist = if (inside) dist else dist + 1.0f
                if (effDist < bestDist) {
                    bestDist = effDist
                    bestSlot = slot
                }
            }
            if (bestSlot != null && bestDist < 1.15f) {
                slotTextMap.getOrPut(bestSlot) { mutableListOf() }.add(line)
            }
        }

        // Compute proportional column widths from predicted single-column cell boxes
        val colWidthsNorm = FloatArray(numCols)
        val colCounts = IntArray(numCols)
        for (s in slots) {
            if (s.colSpan == 1 && s.boxNorm[2] > s.boxNorm[0] + 0.01f) {
                colWidthsNorm[s.col] += (s.boxNorm[2] - s.boxNorm[0])
                colCounts[s.col]++
            }
        }
        val avgWidths = FloatArray(numCols) { c ->
            if (colCounts[c] > 0) (colWidthsNorm[c] / colCounts[c]).coerceAtLeast(0.05f) else (1f / numCols)
        }
        val sumNorm = avgWidths.sum().coerceAtLeast(0.001f)
        val printableTwips = (printablePt * 20f).toInt().coerceAtLeast(2400)
        val colWidthsTwips = avgWidths.map { ((it / sumNorm) * printableTwips).roundToInt().coerceAtLeast(420) }

        val slotByOrigin = slots.associateBy { it.row to it.col }
        val vMergeTracker = HashMap<Pair<Int, Int>, Int>() // (row, col) -> gridSpan of continued rowSpan

        val rawRows = mutableListOf<List<String>>()
        val styledRows = mutableListOf<List<DocxTableCellSpec>>()

        for (r in 0 until numRows) {
            val rowText = mutableListOf<String>()
            val rowSpecs = mutableListOf<DocxTableCellSpec>()
            var c = 0
            while (c < numCols) {
                val contSpan = vMergeTracker[r to c]
                if (contSpan != null) {
                    rowText.add("")
                    rowSpecs.add(
                        DocxTableCellSpec(
                            text = "",
                            gridSpan = contSpan,
                            vMerge = "continue"
                        )
                    )
                    c += contSpan
                    continue
                }
                val slot = slotByOrigin[r to c]
                if (slot != null) {
                    val linesInCell = slotTextMap[slot]
                        ?.sortedWith(compareBy<OcrLineBox> { it.top }.thenBy { it.left })
                        ?: emptyList()
                    val joined = linesInCell.joinToString(" ") { it.text.trim() }.trim()
                    val isHeader = r == 0
                    val isNumLike = joined.isNotEmpty() && Regex("""^[-+]?Rp?\s*[\d.,]+%?$""", RegexOption.IGNORE_CASE).matches(joined)
                    rowText.add(joined)
                    rowSpecs.add(
                        DocxTableCellSpec(
                            text = joined,
                            isBold = isHeader,
                            fontSizePt = 10f,
                            fillHex = if (isHeader) "E8EEF5" else null,
                            alignment = if (isHeader) "center" else if (isNumLike) "right" else "left",
                            gridSpan = slot.colSpan,
                            vMerge = if (slot.rowSpan > 1) "restart" else null,
                            runs = if (joined.isNotEmpty()) {
                                listOf(DocxRunSpec(joined, isBold = isHeader, fontSizePt = 10f))
                            } else emptyList()
                        )
                    )
                    if (slot.rowSpan > 1) {
                        for (dr in 1 until slot.rowSpan) {
                            if (r + dr < numRows) vMergeTracker[(r + dr) to c] = slot.colSpan
                        }
                    }
                    c += slot.colSpan
                } else {
                    rowText.add("")
                    rowSpecs.add(DocxTableCellSpec(text = ""))
                    c++
                }
            }
            rawRows.add(rowText)
            styledRows.add(rowSpecs)
        }

        // Discard degenerate empty detections
        val nonEmptyCells = rawRows.sumOf { row -> row.count { it.isNotBlank() } }
        if (nonEmptyCells == 0) return null

        return DocxPageBlock.Table(
            rows = rawRows,
            styledCells = styledRows,
            colWidthsTwips = colWidthsTwips,
            hasVisibleBorders = true
        )
    }
}

