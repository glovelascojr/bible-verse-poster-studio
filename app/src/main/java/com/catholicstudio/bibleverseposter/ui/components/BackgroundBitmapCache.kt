package com.catholicstudio.bibleverseposter.ui.components

import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object BackgroundBitmapCache {
    // Bounded memory cache optimized for 4GB RAM devices (~12MB ceiling for thumbnails/previews)
    private const val CACHE_MAX_KB = 12 * 1024

    private val cache = object : LruCache<String, ImageBitmap>(CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            // Estimate RGB_565 / ARGB_8888 footprint conservatively in KB
            val bytes = value.width * value.height * 4
            return maxOf(1, bytes / 1024)
        }
    }

    suspend fun loadSampled(filePath: String, maxEdgePx: Int): ImageBitmap? {
        val key = "$filePath#$maxEdgePx"
        cache.get(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            cache.get(key)?.let { return@withContext it }
            val decoded = ImportedBackgroundStorageManager.decodeSampledBitmap(filePath, maxEdgePx)
                ?: return@withContext null
            val imageBitmap = decoded.asImageBitmap()
            cache.put(key, imageBitmap)
            imageBitmap
        }
    }

    fun evictByPathPrefix(filePath: String) {
        cache.snapshot().keys
            .filter { it.startsWith("$filePath#") }
            .forEach { cache.remove(it) }
    }
}
