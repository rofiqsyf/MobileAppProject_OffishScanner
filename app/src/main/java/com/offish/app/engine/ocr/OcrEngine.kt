package com.offish.app.engine.ocr

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.abs

data class OcrLineBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

object OcrEngine {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /**
     * Synchronously recognizes text on a bitmap (must be called off Main Thread).
     */
    fun recognizeTextSync(bitmap: Bitmap): String {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return ""
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val task = recognizer.process(image)
            val textResult = Tasks.await(task, 15, TimeUnit.SECONDS)
            textResult.text
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        }
    }

    /**
     * Extracts structured OCR lines with bounding boxes sorted naturally in reading order
     * using vertical overlap grouping so slight page skew doesn't scramble multi-column lines.
     */
    fun recognizeStructuredSync(bitmap: Bitmap): List<OcrLineBox> {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return emptyList()
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val task = recognizer.process(image)
            val textResult = Tasks.await(task, 15, TimeUnit.SECONDS)
            val raw = mutableListOf<OcrLineBox>()
            for (block in textResult.textBlocks) {
                for (line in block.lines) {
                    val box = line.boundingBox
                    val txt = line.text.trim()
                    if (txt.isNotEmpty() && box != null) {
                        raw.add(
                            OcrLineBox(
                                text = txt,
                                left = box.left.toFloat(),
                                top = box.top.toFloat(),
                                right = box.right.toFloat(),
                                bottom = box.bottom.toFloat()
                            )
                        )
                    }
                }
            }
            sortLinesNaturally(raw)
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    internal fun sortLinesNaturally(raw: List<OcrLineBox>): List<OcrLineBox> {
        if (raw.size <= 1) return raw
        val byCenterY = raw.sortedBy { (it.top + it.bottom) * 0.5f }
        val bands = mutableListOf<MutableList<OcrLineBox>>()
        for (line in byCenterY) {
            val cy = (line.top + line.bottom) * 0.5f
            val h = (line.bottom - line.top).coerceAtLeast(8f)
            val lastBand = bands.lastOrNull()
            if (lastBand != null) {
                val bandAnchor = lastBand.first()
                val bandCy = (bandAnchor.top + bandAnchor.bottom) * 0.5f
                val bandH = (bandAnchor.bottom - bandAnchor.top).coerceAtLeast(8f)
                if (abs(cy - bandCy) <= minOf(h, bandH) * 0.55f) {
                    lastBand.add(line)
                    continue
                }
            }
            bands.add(mutableListOf(line))
        }
        return bands.flatMap { band -> band.sortedBy { it.left } }
    }

    /**
     * Non-blocking coroutine OCR with bounded timeout.
     */
    suspend fun recognizeText(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return@withContext ""
        val result = withTimeoutOrNull(15_000L) {
            suspendCancellableCoroutine<String> { cont ->
                try {
                    val image = InputImage.fromBitmap(bitmap, 0)
                    recognizer.process(image)
                        .addOnSuccessListener { text ->
                            if (cont.isActive) cont.resume(text.text)
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume("")
                        }
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume("")
                }
            }
        }
        result ?: ""
    }

    /**
     * Smart Naming: Extracts plausible document title from OCR text.
     */
    fun suggestDocumentTitle(ocrText: String, fallbackPrefix: String = "Dokumen"): String {
        if (ocrText.isBlank()) {
            return "${fallbackPrefix}_${System.currentTimeMillis() % 10000}"
        }

        val lines = ocrText.split("\n")
            .map { it.trim() }
            .filter { it.length >= 3 }

        for (line in lines) {
            if (!line.matches(Regex("^[0-9\\s.,/-]+$"))) {
                val clean = line.replace(Regex("[^a-zA-Z0-9_\\-\\s]"), " ")
                    .trim()
                    .replace(Regex("\\s+"), "_")
                    .take(32)
                    .trimEnd('_')
                if (clean.length >= 3) {
                    return clean
                }
            }
        }

        return "${fallbackPrefix}_${System.currentTimeMillis() % 10000}"
    }
}
