package com.offish.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

object BitmapUtils {

    private fun buildExifMatrix(orientation: Int): Matrix? {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return null
        }
        return matrix
    }

    private fun applyOrientationAndScale(bitmap: Bitmap, orientation: Int, maxDimension: Int): Bitmap {
        var current = bitmap
        val matrix = buildExifMatrix(orientation)
        if (matrix != null) {
            try {
                val transformed = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
                if (transformed !== current) {
                    current.recycle()
                    current = transformed
                }
            } catch (_: OutOfMemoryError) {
                System.gc()
                return current
            }
        }

        val safeMax = maxDimension.coerceAtLeast(1)
        val maxSide = max(current.width, current.height)
        if (maxSide > safeMax) {
            val scale = safeMax.toFloat() / maxSide.toFloat()
            val targetW = (current.width * scale).toInt().coerceAtLeast(1)
            val targetH = (current.height * scale).toInt().coerceAtLeast(1)
            try {
                val scaled = Bitmap.createScaledBitmap(current, targetW, targetH, true)
                if (scaled !== current) {
                    current.recycle()
                    current = scaled
                }
            } catch (_: OutOfMemoryError) {
                System.gc()
                return current
            }
        }
        return current
    }

    /**
     * Decodes a bitmap from file with inSampleSize and automatically corrects
     * all 8 EXIF orientation transforms so the image is always upright.
     */
    fun decodeSampledBitmap(filePath: String, maxDimension: Int = 3508): Bitmap? {
        val file = File(filePath)
        if (!file.exists() || file.length() <= 0L) return null

        val safeMax = maxDimension.coerceAtLeast(1)
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(filePath, options)

        val origW = options.outWidth
        val origH = options.outHeight
        if (origW <= 0 || origH <= 0) return null

        var sampleSize = calculateInSampleSize(origW, origH, safeMax, safeMax)
        var bitmap: Bitmap? = null
        while (sampleSize <= 64) {
            try {
                val decodeOpts = BitmapFactory.Options().apply {
                    inJustDecodeBounds = false
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                bitmap = BitmapFactory.decodeFile(filePath, decodeOpts)
                if (bitmap != null) break
                break
            } catch (_: OutOfMemoryError) {
                System.gc()
                sampleSize *= 2
            }
        }
        val decoded = bitmap ?: return null

        val orientation = try {
            ExifInterface(filePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        return applyOrientationAndScale(decoded, orientation, safeMax)
    }

    /**
     * Decodes a bitmap from ContentResolver Uri safely closing all streams
     * and correcting all 8 EXIF orientation transforms.
     */
    fun decodeSampledBitmapFromUri(context: Context, uri: Uri, maxDimension: Int = 3508): Bitmap? {
        val safeMax = maxDimension.coerceAtLeast(1)
        return try {
            val orientation = try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }

            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            } ?: return null

            val origW = options.outWidth
            val origH = options.outHeight
            if (origW <= 0 || origH <= 0) return null

            var sampleSize = calculateInSampleSize(origW, origH, safeMax, safeMax)
            var bitmap: Bitmap? = null
            while (sampleSize <= 64) {
                try {
                    val decodeOpts = BitmapFactory.Options().apply {
                        inJustDecodeBounds = false
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, decodeOpts)
                    }
                    break
                } catch (_: OutOfMemoryError) {
                    System.gc()
                    sampleSize *= 2
                }
            }
            val decoded = bitmap ?: return null

            applyOrientationAndScale(decoded, orientation, safeMax)
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Imports a content URI into the app's cache directory reading the remote stream ONCE.
     * Preserves original bytes losslessly when the image is already upright and within bounds;
     * otherwise decodes upright and writes JPEG 98.
     */
    fun importUriToCacheFile(context: Context, uri: Uri, maxDimension: Int = 3508): File? {
        val safeMax = maxDimension.coerceAtLeast(1)
        return try {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri)?.lowercase()
            val directExt = when (mimeType) {
                "image/jpeg", "image/jpg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "img"
            }

            val rawTemp = File(context.cacheDir, "scan_${UUID.randomUUID()}.$directExt")
            val copied = resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(rawTemp).use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false

            if (!copied || !rawTemp.exists() || rawTemp.length() <= 0L) {
                rawTemp.delete()
                return null
            }

            val orientation = try {
                ExifInterface(rawTemp.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            val isStandardUpright = orientation == ExifInterface.ORIENTATION_NORMAL ||
                orientation == ExifInterface.ORIENTATION_UNDEFINED

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(rawTemp.absolutePath, bounds)
            val origMaxDim = max(bounds.outWidth, bounds.outHeight)
            val isSupportedDirectFormat = directExt in listOf("jpg", "png", "webp")
            val directCopyLimit = max(safeMax, 4096)

            if (isSupportedDirectFormat && isStandardUpright && origMaxDim in 1..directCopyLimit) {
                return rawTemp
            }

            // Needs rotation, scaling, or transcoding (e.g. HEIC -> JPG)
            val bmp = decodeSampledBitmap(rawTemp.absolutePath, safeMax)
            rawTemp.delete()
            if (bmp == null) return null

            val destFile = File(context.cacheDir, "scan_${UUID.randomUUID()}.jpg")
            try {
                FileOutputStream(destFile).use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 98, out)
                }
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
            if (destFile.exists() && destFile.length() > 0L) destFile else {
                destFile.delete()
                null
            }
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        }
    }

    internal fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        val safeReqW = reqWidth.coerceAtLeast(1)
        val safeReqH = reqHeight.coerceAtLeast(1)
        var inSampleSize = 1
        if (height > safeReqH || width > safeReqW) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= safeReqH || (halfWidth / inSampleSize) >= safeReqW) {
                if (inSampleSize >= 64) break
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}
