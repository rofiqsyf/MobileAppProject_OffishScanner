package com.offish.app.engine.word

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Optional native Word -> PDF engine (WordCraft, Rust). The shared library is built in CI
 * (see .github/workflows/build-wordcraft-android.yml) and dropped into
 * app/src/main/jniLibs/arm64-v8a/. When it is absent, [isAvailable] is false and the
 * app keeps using its existing converter, so nothing breaks.
 */
object WordcraftNative {

    private const val LIB_NAME = "offish_wordcraft_jni"

    @Volatile
    private var loaded: Boolean? = null

    val isAvailable: Boolean
        get() {
            loaded?.let { return it }
            synchronized(this) {
                loaded?.let { return it }
                val ok = try {
                    System.loadLibrary(LIB_NAME)
                    true
                } catch (_: UnsatisfiedLinkError) {
                    false
                } catch (_: SecurityException) {
                    false
                }
                loaded = ok
                return ok
            }
        }

    @JvmStatic
    private external fun nativeConvert(input: String, output: String): String

    /**
     * Converts [docxFile] to [outputPdfFile]. Returns the page count, or null when the native
     * engine is unavailable, fails, or produced no usable PDF (caller then falls back).
     */
    fun convertDocxToPdf(docxFile: File, outputPdfFile: File): Int? {
        if (!isAvailable) return null
        val tmp = File(outputPdfFile.parentFile, outputPdfFile.name + ".wc.tmp.pdf")
        return try {
            outputPdfFile.parentFile?.mkdirs()
            tmp.delete()
            val error = nativeConvert(docxFile.absolutePath, tmp.absolutePath)
            if (error.isNotEmpty() || !tmp.exists() || tmp.length() < 100L) return null
            val pages = countPages(tmp) ?: return null
            if (pages <= 0) return null
            outputPdfFile.delete()
            if (!tmp.renameTo(outputPdfFile)) {
                tmp.copyTo(outputPdfFile, overwrite = true)
            }
            pages
        } catch (_: Throwable) {
            null
        } finally {
            tmp.delete()
        }
    }

    private fun countPages(pdf: File): Int? = try {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { it.pageCount }
        }
    } catch (_: Throwable) {
        null
    }
}
