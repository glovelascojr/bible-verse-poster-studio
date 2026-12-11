package com.catholicstudio.bibleverseposter.data.local.backgrounds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

sealed class GalleryImportException(message: String) : IllegalArgumentException(message) {
    class UnsupportedFormat(format: String?) :
        GalleryImportException("Unsupported image format${if (format != null) ": $format" else ""}. Supported formats: JPEG, PNG, WebP.")

    class FileTooLarge(maxMb: Int) :
        GalleryImportException("Image exceeds maximum allowed file size of $maxMb MB.")

    class CorruptedOrUnreadable :
        GalleryImportException("The selected file could not be decoded as a valid image.")

    class InvalidDimensions(width: Int, height: Int) :
        GalleryImportException("Image dimensions (${width}x$height) must be between 64x64 and 8192x8192 pixels.")
}

class ImportedBackgroundStorageManager(
    private val context: Context
) {
    private val backgroundsDir: File
        get() = File(context.filesDir, "imported_backgrounds").apply { mkdirs() }

    private val thumbnailsDir: File
        get() = File(context.filesDir, "imported_thumbnails").apply { mkdirs() }

    fun importFromUri(uri: Uri, suggestedName: String? = null): ImportedBackground {
        val resolver = context.contentResolver
        val declaredMime = resolver.getType(uri)
        if (declaredMime != null && declaredMime !in ALLOWED_MIME_TYPES) {
            throw GalleryImportException.UnsupportedFormat(declaredMime)
        }

        val displayName = (suggestedName ?: queryDisplayName(uri) ?: "Imported Background")
            .substringBeforeLast('.')
            .trim()
            .ifBlank { "Imported Background" }

        val inputStream = resolver.openInputStream(uri)
            ?: throw GalleryImportException.CorruptedOrUnreadable()

        return inputStream.use { stream ->
            importFromStream(stream, displayName)
        }
    }

    fun importFromStream(
        inputStream: InputStream,
        displayName: String
    ): ImportedBackground {
        val id = "imported_${UUID.randomUUID()}"
        val tempFile = File(backgroundsDir, "$id.tmp")
        var destFile: File? = null
        var thumbFile: File? = null

        try {
            copyStreamWithLimit(inputStream, tempFile, MAX_FILE_BYTES)

            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(tempFile.absolutePath, boundsOptions)

            val width = boundsOptions.outWidth
            val height = boundsOptions.outHeight
            val decodedMime = boundsOptions.outMimeType ?: sniffMimeFromMagicBytes(tempFile)

            if (width <= 0 || height <= 0 || decodedMime == null) {
                throw GalleryImportException.CorruptedOrUnreadable()
            }
            if (decodedMime !in ALLOWED_MIME_TYPES) {
                throw GalleryImportException.UnsupportedFormat(decodedMime)
            }
            if (width < MIN_DIMENSION_PX || height < MIN_DIMENSION_PX ||
                width > MAX_DIMENSION_PX || height > MAX_DIMENSION_PX
            ) {
                throw GalleryImportException.InvalidDimensions(width, height)
            }

            val (formatLabel, extension) = when (decodedMime) {
                "image/jpeg", "image/jpg" -> "JPEG" to "jpg"
                "image/png" -> "PNG" to "png"
                "image/webp" -> "WEBP" to "webp"
                else -> throw GalleryImportException.UnsupportedFormat(decodedMime)
            }

            destFile = File(backgroundsDir, "$id.$extension")
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            thumbFile = File(thumbnailsDir, "${id}_thumb.jpg")
            generateThumbnail(
                sourceFile = destFile,
                targetFile = thumbFile,
                sourceWidth = width,
                sourceHeight = height
            )

            return ImportedBackground(
                id = id,
                displayName = displayName.trim().ifBlank { "Imported Background" },
                filePath = destFile.absolutePath,
                thumbnailPath = thumbFile.absolutePath,
                widthPx = width,
                heightPx = height,
                fileFormat = formatLabel,
                importedAtEpochMs = System.currentTimeMillis()
            )
        } catch (t: Throwable) {
            tempFile.delete()
            destFile?.delete()
            thumbFile?.delete()
            throw t
        }
    }

    fun deleteStoredFiles(filePath: String, thumbnailPath: String) {
        deleteIfConfinedToDir(filePath, backgroundsDir)
        deleteIfConfinedToDir(thumbnailPath, thumbnailsDir)
    }

    private fun deleteIfConfinedToDir(path: String, allowedDir: File) {
        if (path.isBlank()) return
        runCatching {
            val baseCanonical = allowedDir.canonicalPath
            val target = File(path).canonicalFile
            if (target.path.startsWith("$baseCanonical${File.separator}") && target.exists()) {
                target.delete()
            }
        }
    }

    private fun copyStreamWithLimit(input: InputStream, dest: File, maxBytes: Long) {
        val buffer = ByteArray(16 * 1024)
        var totalBytes = 0L
        FileOutputStream(dest).use { output ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                totalBytes += read
                if (totalBytes > maxBytes) {
                    throw GalleryImportException.FileTooLarge(MAX_FILE_MB)
                }
                output.write(buffer, 0, read)
            }
        }
        if (totalBytes == 0L) {
            throw GalleryImportException.CorruptedOrUnreadable()
        }
    }

    private fun generateThumbnail(
        sourceFile: File,
        targetFile: File,
        sourceWidth: Int,
        sourceHeight: Int
    ) {
        val sampleSize = calculateInSampleSize(
            width = sourceWidth,
            height = sourceHeight,
            reqMaxEdge = THUMBNAIL_MAX_EDGE_PX
        )
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOptions)
            ?: throw GalleryImportException.CorruptedOrUnreadable()

        var scaled: Bitmap? = null
        try {
            val longest = maxOf(decoded.width, decoded.height)
            val bitmapToSave = if (longest > THUMBNAIL_MAX_EDGE_PX) {
                val ratio = THUMBNAIL_MAX_EDGE_PX.toFloat() / longest.toFloat()
                val targetW = maxOf(1, (decoded.width * ratio).toInt())
                val targetH = maxOf(1, (decoded.height * ratio).toInt())
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    scaled = it
                }
            } else {
                decoded
            }

            FileOutputStream(targetFile).use { out ->
                if (!bitmapToSave.compress(Bitmap.CompressFormat.JPEG, 82, out)) {
                    throw GalleryImportException.CorruptedOrUnreadable()
                }
            }
        } finally {
            if (scaled != null && scaled !== decoded) {
                scaled?.recycle()
            }
            decoded.recycle()
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
        }.getOrNull()
    }

    private fun sniffMimeFromMagicBytes(file: File): String? {
        val header = ByteArray(12)
        val read = runCatching {
            file.inputStream().use { it.read(header) }
        }.getOrDefault(0)
        if (read < 4) return null

        // PNG: 89 50 4E 47
        if (header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        ) {
            return "image/png"
        }
        // JPEG: FF D8 FF
        if (header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
            return "image/jpeg"
        }
        // WEBP: RIFF....WEBP
        if (read >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        return null
    }

    companion object {
        private const val MAX_FILE_MB = 20
        private const val MAX_FILE_BYTES = MAX_FILE_MB * 1024L * 1024L
        private const val MIN_DIMENSION_PX = 64
        private const val MAX_DIMENSION_PX = 8192
        const val THUMBNAIL_MAX_EDGE_PX = 360

        val ALLOWED_MIME_TYPES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp"
        )

        fun calculateInSampleSize(width: Int, height: Int, reqMaxEdge: Int): Int {
            var inSampleSize = 1
            val longest = maxOf(width, height)
            if (longest > reqMaxEdge) {
                var halfLongest = longest / 2
                while (halfLongest / inSampleSize >= reqMaxEdge) {
                    inSampleSize *= 2
                }
            }
            return inSampleSize
        }

        fun decodeSampledBitmap(filePath: String, maxEdgePx: Int): Bitmap? {
            val file = File(filePath)
            if (!file.exists()) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        }
    }
}
