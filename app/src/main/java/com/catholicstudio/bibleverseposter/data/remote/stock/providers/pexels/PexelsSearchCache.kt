package com.catholicstudio.bibleverseposter.data.remote.stock.providers.pexels

import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest

/**
 * Bounded in-memory response cache for Pexels search results.
 * Helps conserve Pexels API quota (200 req/hour, 20,000 req/month) while bounding
 * memory footprint for 4GB RAM devices and storing zero credentials or image bytes.
 */
class PexelsSearchCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val ttlMillis: Long = DEFAULT_CACHE_TTL_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    data class CacheKey(
        val query: String,
        val page: Int,
        val perPage: Int,
        val orientation: StockImageOrientation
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
        orientation = orientation
    )

    companion object {
        const val DEFAULT_MAX_ENTRIES = 24
        const val DEFAULT_CACHE_TTL_MS = 60L * 60L * 1000L // 1 hour conservative metadata cache
    }
}
