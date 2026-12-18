package com.example.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Base64
import android.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

object ImageUtils {
    fun saveResizedFileToInternalFile(
        context: Context,
        sourceFile: File,
        subdir: String,
        maxEdgePx: Int,
        quality: Int = 82
    ): String? {
        return try {
            if (!sourceFile.exists() || !sourceFile.isFile || sourceFile.length() <= 0L) return null
            val safeMaxEdge = maxEdgePx.coerceAtLeast(1)
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, boundsOpts)
            val outW = boundsOpts.outWidth
            val outH = boundsOpts.outHeight
            if (outW <= 0 || outH <= 0) return null
            var sample = 1
            while (outW / sample > safeMaxEdge * 2 || outH / sample > safeMaxEdge * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val rawBitmap = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts) ?: return null
            val rotated = applyExifRotationFromFile(sourceFile, rawBitmap)
            val scaled = scaleBitmap(rotated, safeMaxEdge)
            val dir = File(context.filesDir, "media/$subdir").apply { mkdirs() }
            val outFile = File(dir, "${subdir}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, fos)
            }
            if (rotated !== rawBitmap) rawBitmap.recycle()
            if (scaled !== rotated) rotated.recycle()
            scaled.recycle()
            outFile.absolutePath
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    enum class SupportedImageFormat(val mimeType: String, val extension: String) {
        JPEG("image/jpeg", "jpg"),
        PNG("image/png", "png"),
        WEBP("image/webp", "webp")
    }

    internal const val MAX_IMAGE_BYTES = 15 * 1024 * 1024
    internal const val MAX_IMAGE_DIMENSION_PX = 16_384
    internal const val MAX_PIXELS = 50_000_000L
    private const val MAX_INLINE_DATA_URL_CHARS = 1_000_000
    private val DATA_URL_PREFIX =
        Regex("^data:image/(jpeg|jpg|png|webp);base64,", RegexOption.IGNORE_CASE)

    internal fun isInsideMediaDir(context: Context, file: File): Boolean = try {
        val root = File(context.filesDir, "media").canonicalFile
        file.canonicalFile.path.startsWith(root.path + File.separator)
    } catch (_: Exception) {
        false
    }

    internal fun restoreStagingRoot(context: Context): File =
        File(context.filesDir, "media/restore_staging")

    internal fun isInsideRestoreStaging(context: Context, file: File): Boolean = try {
        val root = restoreStagingRoot(context).canonicalFile
        file.canonicalFile.path.startsWith(root.path + File.separator)
    } catch (_: Exception) {
        false
    }

    internal fun extractOperationIdFromStagedPath(context: Context, path: String?): String? {
        if (path.isNullOrBlank()) return null
        return try {
            val root = restoreStagingRoot(context).canonicalFile
            val canonical = File(path).canonicalFile
            val prefix = root.path + File.separator
            if (!canonical.path.startsWith(prefix)) return null
            val rel = canonical.path.removePrefix(prefix)
            rel.substringBefore(File.separator).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun detectSupportedImageFormat(b: ByteArray): SupportedImageFormat? {
        if (b.size < 12) return null
        val isJpeg = b[0] == 0xFF.toByte() &&
            b[1] == 0xD8.toByte() &&
            b[2] == 0xFF.toByte() &&
            b[b.size - 2] == 0xFF.toByte() &&
            b[b.size - 1] == 0xD9.toByte()
        if (isJpeg) return SupportedImageFormat.JPEG

        val isPng = b.size >= 24 &&
            b[0] == 0x89.toByte() &&
            b[1] == 0x50.toByte() &&
            b[2] == 0x4E.toByte() &&
            b[3] == 0x47.toByte() &&
            b[4] == 0x0D.toByte() &&
            b[5] == 0x0A.toByte() &&
            b[6] == 0x1A.toByte() &&
            b[7] == 0x0A.toByte() &&
            b[b.size - 12] == 0x00.toByte() &&
            b[b.size - 11] == 0x00.toByte() &&
            b[b.size - 10] == 0x00.toByte() &&
            b[b.size - 9] == 0x00.toByte() &&
            b[b.size - 8] == 0x49.toByte() &&
            b[b.size - 7] == 0x45.toByte() &&
            b[b.size - 6] == 0x4E.toByte() &&
            b[b.size - 5] == 0x44.toByte() &&
            b[b.size - 4] == 0xAE.toByte() &&
            b[b.size - 3] == 0x42.toByte() &&
            b[b.size - 2] == 0x60.toByte() &&
            b[b.size - 1] == 0x82.toByte()
        if (isPng) return SupportedImageFormat.PNG

        val isWebpHeader = b.size >= 16 &&
            b[0] == 'R'.code.toByte() && b[1] == 'I'.code.toByte() &&
            b[2] == 'F'.code.toByte() && b[3] == 'F'.code.toByte() &&
            b[8] == 'W'.code.toByte() && b[9] == 'E'.code.toByte() &&
            b[10] == 'B'.code.toByte() && b[11] == 'P'.code.toByte()
        if (isWebpHeader) {
            val riffPayloadSize = (b[4].toLong() and 0xFFL) or
                ((b[5].toLong() and 0xFFL) shl 8) or
                ((b[6].toLong() and 0xFFL) shl 16) or
                ((b[7].toLong() and 0xFFL) shl 24)
            if (riffPayloadSize >= 4L && b.size.toLong() >= 8L + riffPayloadSize) {
                return SupportedImageFormat.WEBP
            }
        }
        return null
    }

    internal fun validateImageBytes(bytes: ByteArray): SupportedImageFormat? {
        if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) return null
        val format = detectSupportedImageFormat(bytes) ?: return null
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
            val width = boundsOpts.outWidth
            val height = boundsOpts.outHeight
            if (width !in 1..MAX_IMAGE_DIMENSION_PX || height !in 1..MAX_IMAGE_DIMENSION_PX) {
                return null
            }
            if (width.toLong() * height.toLong() > MAX_PIXELS) {
                return null
            }
            var sample = 1
            while (width / sample > 512 || height / sample > 512) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
            decoded.recycle()
            format
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun isValidInternalMediaImageFile(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return try {
            val file = File(path)
            if (!isInsideMediaDir(context, file)) return false
            if (!file.exists() || !file.isFile) return false
            val length = file.length()
            if (length <= 0L || length > MAX_IMAGE_BYTES.toLong()) return false
            val bytes = file.readBytes()
            validateImageBytes(bytes) != null
        } catch (_: Exception) {
            false
        }
    }

    fun pathOrDataUrlToDataUrl(context: Context, pathOrUrl: String?): String? {
        if (pathOrUrl.isNullOrBlank()) return null
        if (pathOrUrl.startsWith("data:image/", ignoreCase = true)) {
            val prefix = DATA_URL_PREFIX.find(pathOrUrl) ?: return null
            if (pathOrUrl.length - prefix.value.length > MAX_IMAGE_BYTES / 3 * 4 + 8) return null
            return try {
                val bytes = Base64.decode(pathOrUrl.substring(prefix.value.length), Base64.DEFAULT)
                val format = validateImageBytes(bytes) ?: return null
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                "data:${format.mimeType};base64,$b64"
            } catch (_: Exception) {
                null
            }
        }
        return try {
            val file = File(pathOrUrl)
            if (!isInsideMediaDir(context, file)) return null
            if (!file.exists() || !file.isFile) return null
            val length = file.length()
            if (length <= 0L || length > MAX_IMAGE_BYTES.toLong()) return null
            val bytes = file.readBytes()
            val format = validateImageBytes(bytes) ?: return null
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            "data:${format.mimeType};base64,$b64"
        } catch (_: Exception) {
            null
        }
    }

    fun dataUrlToInternalFile(context: Context, dataUrl: String?, subdir: String): String? {
        if (dataUrl.isNullOrBlank()) return null
        val prefix = DATA_URL_PREFIX.find(dataUrl) ?: return null
        if (dataUrl.length - prefix.value.length > MAX_IMAGE_BYTES / 3 * 4 + 8) return null
        return try {
            val bytes = Base64.decode(dataUrl.substring(prefix.value.length), Base64.DEFAULT)
            val format = validateImageBytes(bytes) ?: return null
            val dir = File(context.filesDir, "media/$subdir").apply { mkdirs() }
            val uniqueSuffix = UUID.randomUUID().toString().replace("-", "").take(12)
            val outFile = File(dir, "${subdir}_${System.currentTimeMillis()}_${uniqueSuffix}.${format.extension}")
            outFile.writeBytes(bytes)
            outFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    internal fun dataUrlToStagedFile(
        context: Context,
        dataUrl: String?,
        operationId: String,
        subdir: String
    ): String? {
        if (dataUrl.isNullOrBlank() || operationId.isBlank()) return null
        val prefix = DATA_URL_PREFIX.find(dataUrl) ?: return null
        if (dataUrl.length - prefix.value.length > MAX_IMAGE_BYTES / 3 * 4 + 8) return null
        return try {
            val bytes = Base64.decode(dataUrl.substring(prefix.value.length), Base64.DEFAULT)
            val format = validateImageBytes(bytes) ?: return null
            val dir = File(File(restoreStagingRoot(context), operationId), subdir).apply { mkdirs() }
            val uniqueSuffix = UUID.randomUUID().toString().replace("-", "").take(12)
            val outFile = File(dir, "${subdir}_${System.currentTimeMillis()}_${uniqueSuffix}.${format.extension}")
            outFile.writeBytes(bytes)
            outFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    internal fun promoteStagedMediaFile(
        context: Context,
        stagedPath: String?,
        targetSubdir: String
    ): String? {
        if (stagedPath.isNullOrBlank()) return null
        return try {
            val src = File(stagedPath)
            if (!isInsideRestoreStaging(context, src) || !src.isFile) return null
            val bytes = src.readBytes()
            val format = validateImageBytes(bytes) ?: return null
            val dir = File(context.filesDir, "media/$targetSubdir").apply { mkdirs() }
            val uniqueSuffix = UUID.randomUUID().toString().replace("-", "").take(12)
            val outFile = File(dir, "${targetSubdir}_${System.currentTimeMillis()}_${uniqueSuffix}.${format.extension}")
            outFile.writeBytes(bytes)
            outFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    internal fun cleanupRestoreOperationStaging(context: Context, operationId: String?) {
        if (operationId.isNullOrBlank()) return
        runCatching {
            val root = restoreStagingRoot(context).canonicalFile
            val opDir = File(root, operationId).canonicalFile
            if (opDir.path.startsWith(root.path + File.separator) && opDir.exists()) {
                opDir.deleteRecursively()
            }
        }
    }

    fun deleteInternalScanFile(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return try {
            val root = File(context.filesDir, "media/scan").canonicalFile
            val file = File(path).canonicalFile
            if (!file.path.startsWith(root.path + File.separator)) return false
            file.isFile && file.delete()
        } catch (_: Exception) {
            false
        }
    }

    fun deleteInternalMediaFile(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return try {
            val root = File(context.filesDir, "media").canonicalFile
            val file = File(path).canonicalFile
            if (!file.path.startsWith(root.path + File.separator)) return false
            file.isFile && file.delete()
        } catch (_: Exception) {
            false
        }
    }

    fun sanitizeInlineDataUrl(raw: String?): String? {
        if (raw.isNullOrBlank() || raw.length > MAX_INLINE_DATA_URL_CHARS) return null
        return if (DATA_URL_PREFIX.containsMatchIn(raw)) raw else null
    }

    fun decodeSampledBitmap(pathOrUrl: String?, maxEdge: Int = 1024): Bitmap? {
        if (pathOrUrl.isNullOrBlank()) return null
        val safeMaxEdge = maxEdge.coerceAtLeast(1)
        return try {
            if (pathOrUrl.startsWith("data:image/", ignoreCase = true)) {
                val comma = pathOrUrl.indexOf(',')
                if (comma < 0) return null
                val bytes = Base64.decode(pathOrUrl.substring(comma + 1), Base64.DEFAULT)
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
                val outW = boundsOpts.outWidth
                val outH = boundsOpts.outHeight
                if (outW <= 0 || outH <= 0) return null
                var sample = 1
                while (outW / sample > safeMaxEdge || outH / sample > safeMaxEdge) {
                    sample *= 2
                }
                BitmapFactory.decodeByteArray(
                    bytes,
                    0,
                    bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            } else {
                val file = File(pathOrUrl)
                if (!file.exists()) return null
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
                var sample = 1
                while (opts.outWidth / sample > safeMaxEdge || opts.outHeight / sample > safeMaxEdge) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun scaleBitmap(src: Bitmap, maxEdgePx: Int): Bitmap {
        val maxDim = maxOf(src.width, src.height)
        if (maxDim <= maxEdgePx) return src
        val ratio = maxEdgePx.toFloat() / maxDim.toFloat()
        val w = maxOf(1, (src.width * ratio).toInt())
        val h = maxOf(1, (src.height * ratio).toInt())
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun applyExifRotationFromFile(sourceFile: File, bitmap: Bitmap): Bitmap {
        return try {
            val exif = ExifInterface(sourceFile.absolutePath)
            val orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            val degrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (degrees == 0f) return bitmap
            val matrix = Matrix().apply { postRotate(degrees) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: OutOfMemoryError) {
            bitmap
        } catch (_: Exception) {
            bitmap
        }
    }
}
