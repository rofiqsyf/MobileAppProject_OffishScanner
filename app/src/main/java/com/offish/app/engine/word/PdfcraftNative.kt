package com.offish.app.engine.word

import android.util.Log
import java.io.File
import java.util.zip.ZipFile

/**
 * Optional experimental native PDF -> DOCX engine (built in CI via
 * .github/workflows/build-pdfcraft-android.yml and dropped into
 * app/src/main/jniLibs/arm64-v8a/liboffish_pdfcraft_jni.so).
 * When absent, [isAvailable] is false and the app stays on its existing pipeline.
 */
object PdfcraftNative {

    private const val TAG = "PdfcraftNative"
    private const val LIB_NAME = "offish_pdfcraft_jni"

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
     * Converts [pdfFile] to [outputDocxFile]. Returns true when a valid DOCX archive
     * containing `word/document.xml` was written; returns false on unavailability or
     * error so the caller can seamlessly fall back.
     */
    fun convertPdfToDocx(pdfFile: File, outputDocxFile: File): Boolean {
        if (!isAvailable) return false
        val tmp = File(outputDocxFile.parentFile, outputDocxFile.name + ".pc.tmp.docx")
        return try {
            outputDocxFile.parentFile?.mkdirs()
            tmp.delete()
            val error = nativeConvert(pdfFile.absolutePath, tmp.absolutePath)
            if (error.isNotEmpty() || !tmp.exists() || tmp.length() < 512L) {
                if (error.isNotEmpty()) Log.w(TAG, "Native PDF->DOCX fallback: $error")
                return false
            }
            val validArchive = ZipFile(tmp).use { zip ->
                val entry = zip.getEntry("word/document.xml")
                entry != null && entry.size > 0L
            }
            if (!validArchive) {
                Log.w(TAG, "Native PDF->DOCX produced invalid DOCX archive; falling back")
                return false
            }
            outputDocxFile.delete()
            if (!tmp.renameTo(outputDocxFile)) {
                tmp.copyTo(outputDocxFile, overwrite = true)
            }
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Native PDF->DOCX threw; falling back", t)
            false
        } finally {
            tmp.delete()
        }
    }
}
