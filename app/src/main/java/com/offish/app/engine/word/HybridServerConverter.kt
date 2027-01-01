package com.offish.app.engine.word

import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Optional self-hosted Stage 3 "Mode Ultra-Akurat" connector.
 * Automatically attempted when a valid server URL is configured; falls back seamlessly to
 * Offish's 100% offline AI engine when blank or unreachable (3.5s connect timeout).
 *
 * Supported endpoints:
 * - Word (.doc/.docx/.odt) -> PDF: Gotenberg `/forms/libreoffice/convert` (~98–99% fidelity)
 * - PDF -> Word (.docx): Companion FastAPI/IBM Docling `/v1/convert/pdf-to-docx` (~96–98% fidelity)
 */
object HybridServerConverter {

    private const val CONNECT_TIMEOUT_MS = 3_500
    private const val READ_TIMEOUT_MS = 90_000

    fun isValidServerUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val u = URL(trimmed)
            (u.protocol == "http" || u.protocol == "https") && !u.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun normalizeBaseUrl(rawUrl: String): String = rawUrl.trim().trimEnd('/')

    internal fun sanitizeMultipartFilename(rawName: String): String {
        val cleaned = rawName.replace(Regex("[\\r\\n\"\\\\/]"), "_").trim()
        return cleaned.ifBlank { "document" }
    }

    /**
     * Converts `.docx` / `.doc` / `.odt` to PDF via a user-configured Gotenberg / LibreOffice endpoint.
     */
    fun convertWordToPdf(
        serverBaseUrl: String,
        inputFile: File,
        outputPdfFile: File,
        apiToken: String = ""
    ): Boolean {
        if (!isValidServerUrl(serverBaseUrl) || !inputFile.exists() || inputFile.length() <= 0L) {
            return false
        }
        val endpoint = "${normalizeBaseUrl(serverBaseUrl)}/forms/libreoffice/convert"
        val mime = when (inputFile.extension.lowercase()) {
            "doc" -> "application/msword"
            "odt" -> "application/vnd.oasis.opendocument.text"
            else -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        }
        return postMultipartForBinary(
            endpoint = endpoint,
            fieldName = "files",
            file = inputFile,
            mimeType = mime,
            outputFile = outputPdfFile,
            apiToken = apiToken,
            magicHeader = "%PDF".toByteArray(Charsets.ISO_8859_1)
        )
    }

    /**
     * Converts `.pdf` to `.docx` via a user-configured IBM Docling FastAPI endpoint.
     */
    fun convertPdfToWord(
        serverBaseUrl: String,
        inputPdfFile: File,
        outputDocxFile: File,
        apiToken: String = ""
    ): Boolean {
        if (!isValidServerUrl(serverBaseUrl) || !inputPdfFile.exists() || inputPdfFile.length() <= 0L) {
            return false
        }
        val endpoint = "${normalizeBaseUrl(serverBaseUrl)}/v1/convert/pdf-to-docx"
        return postMultipartForBinary(
            endpoint = endpoint,
            fieldName = "file",
            file = inputPdfFile,
            mimeType = "application/pdf",
            outputFile = outputDocxFile,
            apiToken = apiToken,
            magicHeader = byteArrayOf(0x50, 0x4B, 0x03, 0x04) // ZIP/DOCX PK magic header
        )
    }

    private fun postMultipartForBinary(
        endpoint: String,
        fieldName: String,
        file: File,
        mimeType: String,
        outputFile: File,
        apiToken: String,
        magicHeader: ByteArray
    ): Boolean {
        val boundary = "----OffishBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val tmpOut = File(outputFile.parentFile ?: file.parentFile, ".tmp_hybrid_${UUID.randomUUID()}.bin")
        var conn: HttpURLConnection? = null
        return try {
            outputFile.parentFile?.mkdirs()
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doInput = true
                doOutput = true
                useCaches = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                if (apiToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${apiToken.trim()}")
                }
            }

            val safeName = sanitizeMultipartFilename(file.name)
            val headerPart = (
                "--$boundary\r\n" +
                    "Content-Disposition: form-data; name=\"$fieldName\"; filename=\"$safeName\"\r\n" +
                    "Content-Type: $mimeType\r\n\r\n"
                ).toByteArray(Charsets.UTF_8)
            val footerPart = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)

            conn.outputStream.use { out ->
                out.write(headerPart)
                file.inputStream().use { input -> input.copyTo(out, bufferSize = 32 * 1024) }
                out.write(footerPart)
                out.flush()
            }

            if (conn.responseCode !in 200..299) {
                try { conn.errorStream?.use { it.readBytes() } } catch (_: Throwable) { }
                return false
            }

            conn.inputStream.use { input ->
                FileOutputStream(tmpOut).use { fos ->
                    input.copyTo(fos, bufferSize = 32 * 1024)
                    fos.flush()
                }
            }

            if (!tmpOut.exists() || tmpOut.length() < magicHeader.size.toLong()) {
                return false
            }
            val head = ByteArray(magicHeader.size)
            DataInputStream(tmpOut.inputStream()).use { it.readFully(head) }
            if (!head.contentEquals(magicHeader)) {
                return false
            }

            if (outputFile.exists()) outputFile.delete()
            if (tmpOut.renameTo(outputFile)) {
                true
            } else {
                tmpOut.copyTo(outputFile, overwrite = true)
                outputFile.exists() && outputFile.length() >= magicHeader.size.toLong()
            }
        } catch (_: Throwable) {
            false
        } finally {
            try { if (tmpOut.exists()) tmpOut.delete() } catch (_: Throwable) { }
            conn?.disconnect()
        }
    }
}
