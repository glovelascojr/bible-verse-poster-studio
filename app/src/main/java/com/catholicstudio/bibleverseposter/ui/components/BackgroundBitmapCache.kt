package com.catholicstudio.bibleverseposter.ui.components

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import java.util.concurrent.ConcurrentHashMap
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
    // Bounded memory cache optimized for 4GB RAM devices (~12.5% of VM heap, capped at 24MB)
    private const val MIN_CACHE_KB = 8 * 1024
    private const val MAX_CACHE_CEILING_KB = 24 * 1024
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

    private data class KeyMetadata(
        val key: String,
        val filePathPrefix: String?,
        val stockStableId: String?,
        val targetEdgePx: Int
    )

    private val computedMaxCacheKb: Int = computeHeapAwareCacheMaxKb()
    private val keyIndex = ConcurrentHashMap<String, KeyMetadata>()

    private val cache = object : LruCache<String, CachedBitmapEntry>(computedMaxCacheKb) {
        override fun sizeOf(key: String, value: CachedBitmapEntry): Int = value.sizeKb

        override fun entryRemoved(
            evicted: Boolean,
            key: String,
            oldValue: CachedBitmapEntry?,
            newValue: CachedBitmapEntry?
        ) {
            if (evicted || newValue == null) {
                keyIndex.remove(key)
            }
        }
    }

    private fun computeHeapAwareCacheMaxKb(): Int {
        val heapKb = (Runtime.getRuntime().maxMemory() / 1024L).coerceAtLeast(MIN_CACHE_KB.toLong())
        return (heapKb / 8L).toInt().coerceIn(MIN_CACHE_KB, MAX_CACHE_CEILING_KB)
    }

    fun maxSizeKb(): Int = cache.maxSize()

    fun currentSizeKb(): Int = cache.size()

    fun entryCount(): Int = keyIndex.size

    fun trimMemory(level: Int) {
        @Suppress("DEPRECATION")
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                clearAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                cache.trimToSize(cache.maxSize() / 2)
            }
        }
    }

    fun clearAll() {
        cache.evictAll()
        keyIndex.clear()
    }

    private fun putEntry(
        key: String,
        imageBitmap: ImageBitmap,
        filePathPrefix: String? = null,
        stockStableId: String? = null,
        targetEdgePx: Int = 0
    ): ImageBitmap {
        val androidBmp = imageBitmap.asAndroidBitmap()
        val bytes = if (!androidBmp.isRecycled) {
            androidBmp.allocationByteCount
        } else {
            imageBitmap.width * imageBitmap.height * 4
        }
        val sizeKb = maxOf(1, bytes / 1024)
        keyIndex[key] = KeyMetadata(
            key = key,
            filePathPrefix = filePathPrefix,
            stockStableId = stockStableId,
            targetEdgePx = targetEdgePx
        )
        cache.put(key, CachedBitmapEntry(imageBitmap = imageBitmap, sizeKb = sizeKb))
        return imageBitmap
    }

    private fun getAlive(key: String): ImageBitmap? {
        val entry = cache.get(key)
        if (entry == null) {
            keyIndex.remove(key)
            return null
        }
        if (entry.imageBitmap.asAndroidBitmap().isRecycled) {
            cache.remove(key)
            keyIndex.remove(key)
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
            putEntry(
                key = key,
                imageBitmap = decoded.asImageBitmap(),
                filePathPrefix = filePath,
                targetEdgePx = maxEdgePx
            )
        }
    }

    fun evictByPathPrefix(filePath: String) {
        val prefix = "$filePath#"
        val keysToRemove = keyIndex.values
            .filter { it.filePathPrefix == filePath || it.key.startsWith(prefix) }
            .map { it.key }
        keysToRemove.forEach { key ->
            cache.remove(key)
            keyIndex.remove(key)
        }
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
        return putEntry(
            key = key,
            imageBitmap = bitmap.asImageBitmap(),
            stockStableId = stableId,
            targetEdgePx = cappedEdge
        )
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

        var bestBitmap: ImageBitmap? = null
        var bestScore = -1
        for (meta in keyIndex.values) {
            if (meta.stockStableId != stableId) continue
            val bmp = getAlive(meta.key) ?: continue
            val actualEdge = maxOf(bmp.width, bmp.height)
            val targetEdge = meta.targetEdgePx
            if (actualEdge >= minPreferredEdgePx || targetEdge >= minPreferredEdgePx) {
                val score = maxOf(actualEdge, targetEdge)
                if (score > bestScore) {
                    bestScore = score
                    bestBitmap = bmp
                }
            }
        }
        return bestBitmap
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
        val keys = keyIndex.values
            .filter { it.stockStableId == stableId }
            .map { it.key }
        keys.forEach { key ->
            cache.remove(key)
            keyIndex.remove(key)
        }
    }

    fun clearStockEntries() {
        val keys = keyIndex.values
            .filter { it.stockStableId != null }
            .map { it.key }
        keys.forEach { key ->
            cache.remove(key)
            keyIndex.remove(key)
        }
    }

    private fun stockCacheKey(stableId: String, maxEdgePx: Int): String =
        "stock:$stableId#$maxEdgePx"
}
