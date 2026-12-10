package com.catholicstudio.bibleverseposter.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ValidatedStockBitmapResult(
    val bitmap: Bitmap,
    val widthPx: Int,
    val heightPx: Int,
    val mimeType: String,
    val extension: String
)

object BackgroundBitmapCache {
    // Bounded memory cache optimized for 4GB RAM devices (~24MB ceiling for previews/active stock assets)
    private const val CACHE_MAX_KB = 24 * 1024
    const val MIN_STOCK_DIMENSION_PX = 64
    const val MAX_STOCK_DIMENSION_PX = 8192
    const val MAX_STOCK_SAMPLED_EDGE_PX = 2048

    private val ALLOWED_MIME_TYPES = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp"
    )

    private data class CachedBitmapEntry(
        val imageBitmap: ImageBitmap,
        val sizeKb: Int
    )

    private val cache = object : LruCache<String, CachedBitmapEntry>(CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: CachedBitmapEntry): Int = value.sizeKb
    }

    private fun putEntry(key: String, imageBitmap: ImageBitmap): ImageBitmap {
        val androidBmp = imageBitmap.asAndroidBitmap()
        val bytes = if (!androidBmp.isRecycled) {
            androidBmp.allocationByteCount
        } else {
            imageBitmap.width * imageBitmap.height * 4
        }
        val sizeKb = maxOf(1, bytes / 1024)
        cache.put(key, CachedBitmapEntry(imageBitmap = imageBitmap, sizeKb = sizeKb))
        return imageBitmap
    }

    private fun getAlive(key: String): ImageBitmap? {
        val entry = cache.get(key) ?: return null
        if (entry.imageBitmap.asAndroidBitmap().isRecycled) {
            cache.remove(key)
            return null
        }
        return entry.imageBitmap
    }

    suspend fun loadSampled(filePath: String, maxEdgePx: Int): ImageBitmap? {
        val key = "$filePath#$maxEdgePx"
        getAlive(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            getAlive(key)?.let { return@withContext it }
            val decoded = ImportedBackgroundStorageManager.decodeSampledBitmap(filePath, maxEdgePx)
                ?: return@withContext null
            putEntry(key, decoded.asImageBitmap())
        }
    }

    fun evictByPathPrefix(filePath: String) {
        cache.snapshot().keys
            .filter { it.startsWith("$filePath#") }
            .forEach { cache.remove(it) }
    }

    fun sniffImageMimeFromMagicBytes(bytes: ByteArray): String? {
        if (bytes.size < 4) return null

        // PNG: 89 50 4E 47
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) {
            return "image/png"
        }

        // JPEG: FF D8 FF
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
            return "image/jpeg"
        }

        // WEBP: RIFF....WEBP
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }

        return null
    }

    fun decodeValidatedStockBitmap(
        bytes: ByteArray,
        maxEdgePx: Int = MAX_STOCK_SAMPLED_EDGE_PX,
        preferRgb565: Boolean = true
    ): Result<ValidatedStockBitmapResult> = runCatching {
        require(bytes.isNotEmpty()) { "Stock image payload was empty." }

        val magicMime = sniffImageMimeFromMagicBytes(bytes)
            ?: throw IllegalArgumentException("Stock image failed image signature verification.")
        if (magicMime !in ALLOWED_MIME_TYPES) {
            throw IllegalArgumentException("Unsupported stock image format: $magicMime.")
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        val decodedMime = bounds.outMimeType ?: magicMime

        require(width > 0 && height > 0) {
            "Stock image could not be decoded."
        }
        require(decodedMime in ALLOWED_MIME_TYPES) {
            "Unsupported decoded stock image format: $decodedMime."
        }
        require(
            width in MIN_STOCK_DIMENSION_PX..MAX_STOCK_DIMENSION_PX &&
                height in MIN_STOCK_DIMENSION_PX..MAX_STOCK_DIMENSION_PX
        ) {
            "Stock image dimensions (${width}x$height) must be between ${MIN_STOCK_DIMENSION_PX}px and ${MAX_STOCK_DIMENSION_PX}px."
        }

        val cappedTargetEdge = maxEdgePx.coerceIn(256, MAX_STOCK_SAMPLED_EDGE_PX)
        val sampleSize = ImportedBackgroundStorageManager.calculateInSampleSize(
            width = width,
            height = height,
            reqMaxEdge = cappedTargetEdge
        )

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
            ?: throw IllegalArgumentException("Failed to decode stock image bytes.")

        val longest = maxOf(decoded.width, decoded.height)
        val finalBitmap = if (longest > cappedTargetEdge) {
            val scale = cappedTargetEdge.toFloat() / longest.toFloat()
            val scaledW = maxOf(1, (decoded.width * scale).toInt())
            val scaledH = maxOf(1, (decoded.height * scale).toInt())
            Bitmap.createScaledBitmap(decoded, scaledW, scaledH, true).also { scaled ->
                if (scaled !== decoded) {
                    decoded.recycle()
                }
            }
        } else {
            decoded
        }

        val ext = when (decodedMime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }

        ValidatedStockBitmapResult(
            bitmap = finalBitmap,
            widthPx = width,
            heightPx = height,
            mimeType = decodedMime,
            extension = ext
        )
    }

    fun cacheStockBitmap(
        stableId: String,
        maxEdgePx: Int,
        bitmap: Bitmap
    ): ImageBitmap {
        val cappedEdge = maxEdgePx.coerceIn(256, MAX_STOCK_SAMPLED_EDGE_PX)
        val key = stockCacheKey(stableId, cappedEdge)
        return putEntry(key, bitmap.asImageBitmap())
    }

    fun getCachedStockImageBitmap(
        stableId: String,
        minPreferredEdgePx: Int = 0
    ): ImageBitmap? {
        val exactKey = if (minPreferredEdgePx > 0) {
            stockCacheKey(stableId, minPreferredEdgePx.coerceIn(256, MAX_STOCK_SAMPLED_EDGE_PX))
        } else {
            null
        }
        exactKey?.let { key -> getAlive(key)?.let { return it } }

        val prefix = "stock:$stableId#"
        val matchingEntry = cache.snapshot()
            .filterKeys { it.startsWith(prefix) }
            .mapNotNull { (key, entry) ->
                val bmp = entry.imageBitmap
                if (bmp.asAndroidBitmap().isRecycled) {
                    null
                } else {
                    val cachedTargetEdge = key.substringAfterLast('#').toIntOrNull() ?: 0
                    Triple(bmp, maxOf(bmp.width, bmp.height), cachedTargetEdge)
                }
            }
            .filter { (_, actualEdge, targetEdge) ->
                actualEdge >= minPreferredEdgePx || targetEdge >= minPreferredEdgePx
            }
            .maxByOrNull { (_, actualEdge, targetEdge) -> maxOf(actualEdge, targetEdge) }

        return matchingEntry?.first
    }

    fun getCachedStockAndroidBitmapCopy(
        stableId: String,
        minPreferredEdgePx: Int = 0
    ): Bitmap? {
        val cached = getCachedStockImageBitmap(stableId, minPreferredEdgePx) ?: return null
        val androidBmp = cached.asAndroidBitmap()
        if (androidBmp.isRecycled) return null
        val targetConfig = androidBmp.config ?: Bitmap.Config.ARGB_8888
        return androidBmp.copy(targetConfig, false)
    }

    suspend fun loadStockFromTempFile(
        stableId: String,
        filePath: String,
        maxEdgePx: Int
    ): ImageBitmap? {
        val cappedEdge = maxEdgePx.coerceIn(256, MAX_STOCK_SAMPLED_EDGE_PX)
        getCachedStockImageBitmap(stableId, cappedEdge)?.let { return it }

        return withContext(Dispatchers.IO) {
            getCachedStockImageBitmap(stableId, cappedEdge)?.let { return@withContext it }
            val decoded = ImportedBackgroundStorageManager.decodeSampledBitmap(filePath, cappedEdge)
                ?: return@withContext null
            cacheStockBitmap(stableId, cappedEdge, decoded)
        }
    }

    fun evictStock(stableId: String) {
        val prefix = "stock:$stableId#"
        cache.snapshot().keys
            .filter { it.startsWith(prefix) }
            .forEach { cache.remove(it) }
    }

    fun clearStockEntries() {
        cache.snapshot().keys
            .filter { it.startsWith("stock:") }
            .forEach { cache.remove(it) }
    }

    private fun stockCacheKey(stableId: String, maxEdgePx: Int): String =
        "stock:$stableId#$maxEdgePx"
}
