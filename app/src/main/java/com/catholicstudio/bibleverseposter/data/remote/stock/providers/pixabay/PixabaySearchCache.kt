package com.catholicstudio.bibleverseposter.data.remote.stock.providers.pixabay

import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest

/**
 * Bounded in-memory 24-hour response cache for Pixabay search responses.
 * Satisfies Pixabay's documented 24-hour API response caching requirement
 * while bounding memory footprint on 4GB RAM devices and storing zero credentials.
 */
class PixabaySearchCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val ttlMillis: Long = PIXABAY_REQUIRED_CACHE_TTL_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    data class CacheKey(
        val query: String,
        val page: Int,
        val perPage: Int,
        val orientation: StockImageOrientation,
        val safeSearchOnly: Boolean
    )

    private data class CacheEntry(
        val page: StockImageSearchPage,
        val cachedAtMs: Long
    )

    private val entries = object : LinkedHashMap<CacheKey, CacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, CacheEntry>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun getIfFresh(request: StockImageSearchRequest): StockImageSearchPage? {
        val key = request.toCacheKey()
        val entry = entries[key] ?: return null
        val ageMs = clockMs() - entry.cachedAtMs
        return if (ageMs in 0L until ttlMillis) {
            entry.page
        } else {
            entries.remove(key)
            null
        }
    }

    @Synchronized
    fun put(request: StockImageSearchRequest, page: StockImageSearchPage) {
        entries[request.toCacheKey()] = CacheEntry(
            page = page,
            cachedAtMs = clockMs()
        )
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    private fun StockImageSearchRequest.toCacheKey(): CacheKey = CacheKey(
        query = normalizedQuery.lowercase(),
        page = page,
        perPage = perPage,
        orientation = orientation,
        safeSearchOnly = safeSearchOnly
    )

    companion object {
        const val DEFAULT_MAX_ENTRIES = 24
        const val PIXABAY_REQUIRED_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
