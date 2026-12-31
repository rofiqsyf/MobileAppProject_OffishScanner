package com.offish.app.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

data class PublicSaveResult(
    val uri: Uri?,
    val displayPath: String
)

object FileUtils {

    const val PUBLIC_FOLDER_NAME = "Offish"

    /**
     * Copies content from an Android content Uri into app's cache directory using a sanitized unique filename.
     */
    fun copyUriToCache(context: Context, uri: Uri, prefix: String = "cache"): File? {
        val rawExt = getFileExtension(context, uri) ?: "tmp"
        val safeExt = Regex("[^a-zA-Z0-9]").replace(rawExt, "").take(10).ifBlank { "tmp" }
        val unique = UUID.randomUUID().toString().take(8)
        val tempFile = File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}_${unique}.$safeExt")
        return try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false
            if (copied && tempFile.exists() && tempFile.length() > 0L) {
                tempFile
            } else {
                tempFile.delete()
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            tempFile.delete()
            null
        }
    }

    /**
     * Returns actual page count of a local PDF file safely.
     * Returns 0 if the file does not exist or cannot be opened/rendered as a valid PDF.
     */
    fun getPdfPageCount(file: File): Int {
        if (!file.exists() || file.length() <= 0L) return 0
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    renderer.pageCount.coerceAtLeast(0)
                }
            }
        } catch (_: Exception) {
            0
        }
    }

    /**
     * Gets display file name from content Uri safely.
     */
    fun getFileName(context: Context, uri: Uri): String? {
        var name: String? = null
        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0) {
                            name = cursor.getString(index)
                        }
                    }
                }
            } catch (_: Exception) { }
        }
        if (name.isNullOrBlank()) {
            name = uri.path?.let { File(it).name }
        }
        return name
    }

    /**
     * Determines file extension from Uri.
     */
    fun getFileExtension(context: Context, uri: Uri): String? {
        val mime = context.contentResolver.getType(uri)?.lowercase()
        return when (mime) {
            "application/pdf" -> "pdf"
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/msword" -> "doc"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/heic", "image/heif" -> "heic"
            else -> {
                val name = getFileName(context, uri)
                name?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() && it != name }
            }
        }
    }

    /**
     * Shares a local file via Android Intent.ACTION_SEND with FileProvider + ClipData grant.
     */
    fun shareFile(context: Context, file: File, mimeType: String? = null) {
        try {
            if (!file.exists()) {
                Toast.makeText(context, "Berkas tidak ditemukan di perangkat.", Toast.LENGTH_SHORT).show()
                return
            }
            val resolvedMime = mimeType ?: inferMimeType(file)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = resolvedMime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Bagikan Berkas").apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "Gagal membagikan berkas: ${e.message ?: "kesalahan sistem"}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Opens a local file with an external application via Intent.ACTION_VIEW.
     */
    fun openFile(context: Context, file: File, mimeType: String? = null) {
        try {
            if (!file.exists()) {
                Toast.makeText(context, "Berkas tidak ditemukan di perangkat.", Toast.LENGTH_SHORT).show()
                return
            }
            val resolvedMime = mimeType ?: inferMimeType(file)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, resolvedMime)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Buka Berkas").apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Tidak ada aplikasi pembuka berkas yang terpasang.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "Gagal membuka berkas: ${e.message ?: "kesalahan sistem"}", Toast.LENGTH_SHORT).show()
        }
    }

    fun inferMimeType(file: File): String {
        return when (file.extension.lowercase()) {
            "pdf" -> "application/pdf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "doc" -> "application/msword"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    /**
     * Saves a document (PDF, DOCX, DOC, TXT) into the user-visible public folder:
     * - Default: `Documents/Offish/`
     * - If [toDownloads] is true: `Download/Offish/`
     * Uses MediaStore on Android 10+ (API 29+) so no runtime storage permission is required.
     * Safe to call from a background thread (Dispatchers.IO).
     */
    fun saveDocumentToPublicFolder(
        context: Context,
        sourceFile: File,
        desiredName: String? = null,
        mimeType: String? = null,
        toDownloads: Boolean = false
    ): PublicSaveResult? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        val ext = sourceFile.extension.lowercase().ifBlank { "pdf" }
        val rawBase = (desiredName ?: sourceFile.nameWithoutExtension)
            .substringBeforeLast(".$ext", desiredName ?: sourceFile.nameWithoutExtension)
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "Offish_Doc" }
        val fileName = "$rawBase.$ext"
        val resolvedMime = mimeType ?: inferMimeType(sourceFile)
        val baseDirName = if (toDownloads) Environment.DIRECTORY_DOWNLOADS else Environment.DIRECTORY_DOCUMENTS
        val relativeDir = "$baseDirName/$PUBLIC_FOLDER_NAME"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = if (toDownloads) {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Files.getContentUri("external")
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = try {
                resolver.insert(collection, values)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            } ?: return null

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Gagal membuka stream tujuan MediaStore.")

                val finishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, finishValues, null, null)
                PublicSaveResult(uri = uri, displayPath = "$relativeDir/$fileName")
            } catch (e: Exception) {
                e.printStackTrace()
                try { resolver.delete(uri, null, null) } catch (_: Exception) { }
                null
            }
        } else {
            // Android 8–9 legacy fallback
            try {
                @Suppress("DEPRECATION")
                val targetDir = File(
                    Environment.getExternalStoragePublicDirectory(baseDirName),
                    PUBLIC_FOLDER_NAME
                ).apply { mkdirs() }
                var dest = File(targetDir, fileName)
                if (dest.exists()) {
                    dest = File(targetDir, "${rawBase}_${System.currentTimeMillis() % 10000}.$ext")
                }
                sourceFile.copyTo(dest, overwrite = true)
                PublicSaveResult(
                    uri = Uri.fromFile(dest),
                    displayPath = "$relativeDir/${dest.name}"
                )
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    /**
     * Saves an image (JPG, PNG, WEBP) into `Pictures/Offish/` so it appears directly in Gallery/Photos.
     * Safe to call from a background thread (Dispatchers.IO).
     */
    fun saveImageToGallery(
        context: Context,
        sourceFile: File,
        desiredName: String? = null
    ): PublicSaveResult? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        val ext = sourceFile.extension.lowercase().ifBlank { "jpg" }
        val rawBase = (desiredName ?: sourceFile.nameWithoutExtension)
            .substringBeforeLast(".$ext", desiredName ?: sourceFile.nameWithoutExtension)
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "Offish_Scan" }
        val fileName = "$rawBase.$ext"
        val resolvedMime = inferMimeType(sourceFile)
        val relativeDir = "${Environment.DIRECTORY_PICTURES}/$PUBLIC_FOLDER_NAME"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, resolvedMime)
                put(MediaStore.Images.Media.RELATIVE_PATH, relativeDir)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = try {
                resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            } ?: return null

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Gagal membuka stream galeri.")

                val finishValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, finishValues, null, null)
                PublicSaveResult(uri = uri, displayPath = "$relativeDir/$fileName")
            } catch (e: Exception) {
                e.printStackTrace()
                try { resolver.delete(uri, null, null) } catch (_: Exception) { }
                null
            }
        } else {
            try {
                @Suppress("DEPRECATION")
                val targetDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    PUBLIC_FOLDER_NAME
                ).apply { mkdirs() }
                var dest = File(targetDir, fileName)
                if (dest.exists()) {
                    dest = File(targetDir, "${rawBase}_${System.currentTimeMillis() % 10000}.$ext")
                }
                sourceFile.copyTo(dest, overwrite = true)
                PublicSaveResult(
                    uri = Uri.fromFile(dest),
                    displayPath = "$relativeDir/${dest.name}"
                )
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }
}
