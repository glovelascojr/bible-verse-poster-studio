package com.catholicstudio.bibleverseposter.domain.model

import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator

enum class StockImageProvider(
    val id: String,
    val displayName: String,
    val requiresAttribution: Boolean,
    val requiresDownloadTracking: Boolean
) {
    PIXABAY(
        id = "pixabay",
        displayName = "Pixabay",
        requiresAttribution = true,
        requiresDownloadTracking = false
    ),
    UNSPLASH(
        id = "unsplash",
        displayName = "Unsplash",
        requiresAttribution = true,
        requiresDownloadTracking = true
    ),
    OPENVERSE(
        id = "openverse",
        displayName = "Openverse",
        requiresAttribution = true,
        requiresDownloadTracking = false
    );

    companion object {
        fun fromId(id: String?): StockImageProvider? {
            if (id.isNullOrBlank()) return null
            return entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }
        }
    }
}

sealed class StockProviderStatus {
    abstract val isReady: Boolean

    data object Available : StockProviderStatus() {
        override val isReady: Boolean = true
    }

    data class NotConfigured(val reason: String) : StockProviderStatus() {
        override val isReady: Boolean = false
    }

    data class Disabled(val reason: String) : StockProviderStatus() {
        override val isReady: Boolean = false
    }

    data class RateLimited(
        val retryAfterSeconds: Long? = null,
        val reason: String
    ) : StockProviderStatus() {
        override val isReady: Boolean = false
    }

    data class Unavailable(val reason: String) : StockProviderStatus() {
        override val isReady: Boolean = false
    }
}

data class StockImageAttribution(
    val photographerName: String?,
    val photographerProfileUrl: String?,
    val sourceName: String,
    val sourcePageUrl: String?,
    val requiredCreditText: String
) {
    val hasPhotographerName: Boolean
        get() = !photographerName.isNullOrBlank()

    companion object {
        fun createSafe(
            provider: StockImageProvider,
            photographerName: String?,
            photographerProfileUrl: String?,
            sourcePageUrl: String?
        ): StockImageAttribution {
            val cleanName = photographerName?.trim()?.takeIf { it.isNotEmpty() }
            val cleanProfile = StockUrlValidator.sanitizeHttpsUrlOrNull(photographerProfileUrl)
            val cleanSourcePage = StockUrlValidator.sanitizeHttpsUrlOrNull(sourcePageUrl)
            val credit = when (provider) {
                StockImageProvider.OPENVERSE -> if (cleanName != null) {
                    "Image by $cleanName via Openverse"
                } else {
                    "Image via Openverse"
                }
                StockImageProvider.PIXABAY,
                StockImageProvider.UNSPLASH -> if (cleanName != null) {
                    "Photo by $cleanName on ${provider.displayName}"
                } else {
                    "Photo from ${provider.displayName}"
                }
            }
            return StockImageAttribution(
                photographerName = cleanName,
                photographerProfileUrl = cleanProfile,
                sourceName = provider.displayName,
                sourcePageUrl = cleanSourcePage,
                requiredCreditText = credit
            )
        }
    }
}

data class StockImageLicenseInfo(
    val provider: StockImageProvider,
    val licenseName: String,
    val licenseUrl: String?,
    val requiresAttribution: Boolean,
    val allowsCommercialUse: Boolean,
    val allowsStandaloneRedistribution: Boolean,
    val allowsOfflinePosterWorkspaceUse: Boolean,
    val requiresDownloadTracking: Boolean,
    val attributionNotice: String,
    val complianceNotes: String
) {
    init {
        if (licenseUrl != null) {
            StockUrlValidator.requireValidHttpsUrl(licenseUrl, "licenseUrl")
        }
    }
}

/**
 * Domain representation of a stock background candidate.
 * Stores validated metadata and remote HTTPS URLs only — never raw image bytes.
 */
data class StockImage(
    val stableId: String,
    val providerImageId: String,
    val provider: StockImageProvider,
    val title: String?,
    val previewUrl: String,
    val regularUrl: String?,
    val downloadUrl: String?,
    val sourcePageUrl: String?,
    val widthPx: Int,
    val heightPx: Int,
    val dominantColorHex: String?,
    val tags: List<String>,
    val attribution: StockImageAttribution,
    val licenseInfo: StockImageLicenseInfo,
    val downloadTrackingToken: String? = null
) {
    val aspectRatio: Float
        get() = widthPx.toFloat() / heightPx.toFloat()

    companion object {
        private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")

        fun createValidated(
            provider: StockImageProvider,
            providerImageId: String,
            title: String?,
            previewUrl: String,
            regularUrl: String?,
            downloadUrl: String?,
            sourcePageUrl: String?,
            widthPx: Int,
            heightPx: Int,
            dominantColorHex: String?,
            tags: List<String>,
            attribution: StockImageAttribution,
            licenseInfo: StockImageLicenseInfo,
            downloadTrackingToken: String? = null
        ): Result<StockImage> = runCatching {
            val cleanImageId = providerImageId.trim()
            require(cleanImageId.isNotEmpty()) { "providerImageId must not be blank." }
            require(widthPx > 0 && heightPx > 0) {
                "Image dimensions must be positive (received ${widthPx}x$heightPx)."
            }
            require(licenseInfo.provider == provider) {
                "License info provider (${licenseInfo.provider}) must match image provider ($provider)."
            }

            val validatedPreviewUrl = StockUrlValidator.requireValidHttpsUrl(previewUrl, "previewUrl")
            val validatedRegularUrl = regularUrl?.takeIf { it.isNotBlank() }?.let {
                StockUrlValidator.requireValidHttpsUrl(it, "regularUrl")
            }
            val validatedDownloadUrl = downloadUrl?.takeIf { it.isNotBlank() }?.let {
                StockUrlValidator.requireValidHttpsUrl(it, "downloadUrl")
            }
            val validatedSourcePageUrl = sourcePageUrl?.takeIf { it.isNotBlank() }?.let {
                StockUrlValidator.requireValidHttpsUrl(it, "sourcePageUrl")
            }
            val validatedTrackingToken = if (provider.requiresDownloadTracking) {
                downloadTrackingToken?.takeIf { it.isNotBlank() }?.let {
                    StockUrlValidator.requireValidHttpsUrl(it, "downloadTrackingToken")
                }
            } else {
                downloadTrackingToken?.trim()?.takeIf { it.isNotEmpty() }
            }

            val normalizedColor = dominantColorHex?.trim()?.takeIf { HEX_COLOR_REGEX.matches(it) }
            val normalizedTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

            StockImage(
                stableId = "${provider.id}:$cleanImageId",
                providerImageId = cleanImageId,
                provider = provider,
                title = title?.trim()?.takeIf { it.isNotEmpty() },
                previewUrl = validatedPreviewUrl,
                regularUrl = validatedRegularUrl,
                downloadUrl = validatedDownloadUrl,
                sourcePageUrl = validatedSourcePageUrl,
                widthPx = widthPx,
                heightPx = heightPx,
                dominantColorHex = normalizedColor,
                tags = normalizedTags,
                attribution = attribution,
                licenseInfo = licenseInfo,
                downloadTrackingToken = validatedTrackingToken
            )
        }
    }
}

enum class StockImageOrientation {
    ANY,
    PORTRAIT,
    LANDSCAPE,
    SQUARE
}

data class StockImageSearchRequest(
    val query: String,
    val page: Int = DEFAULT_PAGE,
    val perPage: Int = DEFAULT_PER_PAGE,
    val orientation: StockImageOrientation = StockImageOrientation.PORTRAIT,
    val safeSearchOnly: Boolean = true
) {
    init {
        require(page >= 1) { "Pagination page must be >= 1 (was $page)." }
        require(perPage in 1..MAX_PER_PAGE) {
            "Pagination perPage must be between 1 and $MAX_PER_PAGE (was $perPage)."
        }
    }

    val normalizedQuery: String
        get() = query.trim()

    fun hasValidQuery(): Boolean = normalizedQuery.isNotEmpty()

    companion object {
        const val DEFAULT_PAGE = 1
        const val DEFAULT_PER_PAGE = 20
        const val MAX_PER_PAGE = 50
    }
}

data class StockImageSearchPage(
    val provider: StockImageProvider,
    val query: String,
    val page: Int,
    val perPage: Int,
    val totalHits: Int?,
    val totalPages: Int?,
    val hasNextPage: Boolean,
    val items: List<StockImage>
) {
    init {
        require(page >= 1) { "Search result page must be >= 1 (was $page)." }
        require(perPage >= 1) { "Search result perPage must be >= 1 (was $perPage)." }
        if (totalHits != null) {
            require(totalHits >= 0) { "totalHits must be >= 0 (was $totalHits)." }
        }
        if (totalPages != null) {
            require(totalPages >= 0) { "totalPages must be >= 0 (was $totalPages)." }
        }
        require(items.all { it.provider == provider }) {
            "All items in a provider search page must belong to $provider."
        }
    }
}

enum class StockDownloadVariant {
    PREVIEW,
    REGULAR,
    POSTER_OPTIMIZED,
    ORIGINAL_WHERE_PERMITTED
}

data class StockImageDownloadRequest(
    val image: StockImage,
    val preferredVariant: StockDownloadVariant = StockDownloadVariant.POSTER_OPTIMIZED,
    val targetMaxEdgePx: Int = DEFAULT_POSTER_MAX_EDGE_PX
) {
    init {
        require(targetMaxEdgePx in MIN_TARGET_EDGE_PX..MAX_TARGET_EDGE_PX) {
            "targetMaxEdgePx must be in $MIN_TARGET_EDGE_PX..$MAX_TARGET_EDGE_PX for device memory safety."
        }
    }

    val resolvedDownloadUrl: String?
        get() = when (preferredVariant) {
            StockDownloadVariant.PREVIEW -> image.previewUrl
            StockDownloadVariant.REGULAR -> image.regularUrl ?: image.previewUrl
            StockDownloadVariant.POSTER_OPTIMIZED -> image.regularUrl ?: image.downloadUrl ?: image.previewUrl
            StockDownloadVariant.ORIGINAL_WHERE_PERMITTED -> image.downloadUrl ?: image.regularUrl
        }?.let { StockUrlValidator.sanitizeHttpsUrlOrNull(it) }

    val requiresProviderDownloadTracking: Boolean
        get() = image.provider.requiresDownloadTracking || image.licenseInfo.requiresDownloadTracking

    val downloadTrackingEndpoint: String?
        get() = if (requiresProviderDownloadTracking) {
            StockUrlValidator.sanitizeHttpsUrlOrNull(image.downloadTrackingToken)
        } else {
            null
        }

    companion object {
        const val MIN_TARGET_EDGE_PX = 256
        const val DEFAULT_POSTER_MAX_EDGE_PX = 2048
        const val MAX_TARGET_EDGE_PX = 4096
    }
}
