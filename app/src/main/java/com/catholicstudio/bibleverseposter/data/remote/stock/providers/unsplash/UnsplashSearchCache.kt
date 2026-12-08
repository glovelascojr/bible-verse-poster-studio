package com.catholicstudio.bibleverseposter.data.remote.stock.providers.unsplash

import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest

/**
 * Ephemeral in-memory metadata deduplication cache for Unsplash search responses.
 * Stores validated metadata only (zero credentials, zero image bytes, zero disk persistence)
 * for a brief session window to conserve Unsplash's strict hourly API rate limit
 * (50 req/hour in Demo mode) without caching or re-hosting Unsplash image assets.
 */
class UnsplashSearchCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val ttlMillis: Long = DEFAULT_METADATA_TTL_MS,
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
        const val DEFAULT_MAX_ENTRIES = 16
        const val DEFAULT_METADATA_TTL_MS = 10L * 60L * 1000L // 10 minutes ephemeral session metadata TTL
    }
}
