package com.catholicstudio.bibleverseposter.domain.stock

import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageLicenseInfo
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig

/**
 * Explicit capability and licensing boundaries for a stock image provider.
 * Each of the 8 compliance permissions is represented explicitly and independently
 * rather than inferred from any other permission.
 */
data class StockProviderCapabilities(
    val provider: StockImageProvider,
    val allowsRemotePreview: Boolean,
    val allowsImageByteFetch: Boolean,
    val allowsTemporaryProcessing: Boolean,
    val allowsBoundedMemoryCache: Boolean,
    val allowsTemporaryDiskStorage: Boolean,
    val allowsPermanentByteStorageInOfflineLibrary: Boolean,
    val allowsExportEmbedding: Boolean,
    val requiresAttribution: Boolean,
    val requiresVisibleExportCredit: Boolean,
    val allowsUserToHideExportCredit: Boolean,
    val requiresDownloadTracking: Boolean,
    val requiresHotlinkingForRemoteDisplay: Boolean,
    val allowsPermanentHotlinking: Boolean,
    val allowsStandaloneRedistribution: Boolean,
    val maxTempRetentionMs: Long,
    val usageSummary: String
)

/**
 * Provider-specific compliance contract.
 * Each stock provider retains independent rules rather than assuming a single shared license.
 */
interface StockProviderCompliancePolicy {
    val provider: StockImageProvider
    val allowedHostSuffixes: Set<String>
    val maxAllowedPerPage: Int
    val requiresDownloadTracking: Boolean
    val allowsStandaloneRedistribution: Boolean
    val allowsPermanentHotlinking: Boolean
    val capabilities: StockProviderCapabilities

    fun defaultLicenseInfo(): StockImageLicenseInfo
    fun formatAttribution(attribution: StockImageAttribution): String
    fun validateCompliance(image: StockImage): Result<Unit>

    companion object {
        fun forProvider(provider: StockImageProvider): StockProviderCompliancePolicy = when (provider) {
            StockImageProvider.PIXABAY -> PixabayCompliancePolicy
            StockImageProvider.PEXELS -> PexelsCompliancePolicy
            StockImageProvider.UNSPLASH -> UnsplashCompliancePolicy
        }
    }
}

object PixabayCompliancePolicy : StockProviderCompliancePolicy {
    override val provider: StockImageProvider = StockImageProvider.PIXABAY
    override val allowedHostSuffixes: Set<String> = setOf("pixabay.com", "cdn.pixabay.com")
    override val maxAllowedPerPage: Int = 50
    override val requiresDownloadTracking: Boolean = false
    override val allowsStandaloneRedistribution: Boolean = false
    override val allowsPermanentHotlinking: Boolean = false

    override val capabilities: StockProviderCapabilities = StockProviderCapabilities(
        provider = StockImageProvider.PIXABAY,
        allowsRemotePreview = true,
        allowsImageByteFetch = false,
        allowsTemporaryProcessing = false,
        allowsBoundedMemoryCache = false,
        allowsTemporaryDiskStorage = false,
        allowsPermanentByteStorageInOfflineLibrary = false,
        allowsExportEmbedding = false,
        requiresAttribution = true,
        requiresVisibleExportCredit = false,
        allowsUserToHideExportCredit = true,
        requiresDownloadTracking = false,
        requiresHotlinkingForRemoteDisplay = false,
        allowsPermanentHotlinking = false,
        allowsStandaloneRedistribution = false,
        maxTempRetentionMs = 0L,
        usageSummary = "Pixabay API Terms: search-result preview with 24h API response metadata caching is allowed; client-side image byte fetching, local disk/memory storage, permanent hotlinking, and local PNG export are disabled because Pixabay API docs require server-side download for intended use beyond search preview."
    )

    override fun defaultLicenseInfo(): StockImageLicenseInfo = StockImageLicenseInfo(
        provider = StockImageProvider.PIXABAY,
        licenseName = "Pixabay Content License",
        licenseUrl = "https://pixabay.com/service/license-summary/",
        requiresAttribution = true,
        allowsCommercialUse = true,
        allowsStandaloneRedistribution = false,
        allowsOfflinePosterWorkspaceUse = false,
        requiresDownloadTracking = false,
        attributionNotice = "Credit the Pixabay creator and source page where displayed.",
        complianceNotes = "API docs require 24-hour caching of search responses and forbid permanent hotlinking or client-only reuse beyond search previews without server-side image downloading."
    )

    override fun formatAttribution(attribution: StockImageAttribution): String {
        val artist = attribution.photographerName?.trim()?.takeIf { it.isNotEmpty() }
        return if (artist != null) {
            "Image by $artist from Pixabay"
        } else {
            "Image from Pixabay"
        }
    }

    override fun validateCompliance(image: StockImage): Result<Unit> = runCatching {
        require(image.provider == StockImageProvider.PIXABAY) {
            "PixabayCompliancePolicy only validates PIXABAY images."
        }
        require(!image.licenseInfo.allowsStandaloneRedistribution) {
            "Pixabay images cannot be marked for standalone redistribution."
        }
        require(StockUrlValidator.isAllowedHost(image.previewUrl, allowedHostSuffixes)) {
            "Pixabay previewUrl host is not in Pixabay allowlist."
        }
        image.sourcePageUrl?.let { sourceUrl ->
            require(StockUrlValidator.isAllowedHost(sourceUrl, allowedHostSuffixes)) {
                "Pixabay sourcePageUrl host is not in Pixabay allowlist."
            }
        }
    }
}

object PexelsCompliancePolicy : StockProviderCompliancePolicy {
    override val provider: StockImageProvider = StockImageProvider.PEXELS
    override val allowedHostSuffixes: Set<String> = setOf("pexels.com", "images.pexels.com", "api.pexels.com")
    override val maxAllowedPerPage: Int = 50
    override val requiresDownloadTracking: Boolean = false
    override val allowsStandaloneRedistribution: Boolean = false
    override val allowsPermanentHotlinking: Boolean = false

    override val capabilities: StockProviderCapabilities = StockProviderCapabilities(
        provider = StockImageProvider.PEXELS,
        allowsRemotePreview = true,
        allowsImageByteFetch = true,
        allowsTemporaryProcessing = true,
        allowsBoundedMemoryCache = true,
        allowsTemporaryDiskStorage = false,
        allowsPermanentByteStorageInOfflineLibrary = false,
        allowsExportEmbedding = true,
        requiresAttribution = true,
        requiresVisibleExportCredit = true,
        allowsUserToHideExportCredit = false,
        requiresDownloadTracking = false,
        requiresHotlinkingForRemoteDisplay = false,
        allowsPermanentHotlinking = false,
        allowsStandaloneRedistribution = false,
        maxTempRetentionMs = 0L,
        usageSummary = "Pexels License & API Terms: transformative Scripture poster composition and flattened PNG export with visible photographer & Pexels credit are allowed; memory-only processing (no 24h raw disk caching), no offline stock archiving, and no standalone/unmodified photo export."
    )

    override fun defaultLicenseInfo(): StockImageLicenseInfo = StockImageLicenseInfo(
        provider = StockImageProvider.PEXELS,
        licenseName = "Pexels License",
        licenseUrl = "https://www.pexels.com/license/",
        requiresAttribution = true,
        allowsCommercialUse = true,
        allowsStandaloneRedistribution = false,
        allowsOfflinePosterWorkspaceUse = true,
        requiresDownloadTracking = false,
        attributionNotice = "Always credit the photographer and Pexels when using Pexels photography.",
        complianceNotes = "Pexels photos may only be exported as part of an original Scripture poster composition with visible photographer & Pexels attribution—never as standalone or unmodified photos and never cached raw to disk."
    )

    override fun formatAttribution(attribution: StockImageAttribution): String {
        val artist = attribution.photographerName?.trim()?.takeIf { it.isNotEmpty() }
        return if (artist != null) {
            "Photo by $artist on Pexels"
        } else {
            "Photo on Pexels"
        }
    }

    override fun validateCompliance(image: StockImage): Result<Unit> = runCatching {
        require(image.provider == StockImageProvider.PEXELS) {
            "PexelsCompliancePolicy only validates PEXELS images."
        }
        require(!image.licenseInfo.allowsStandaloneRedistribution) {
            "Pexels images cannot be marked for standalone redistribution."
        }
        require(StockUrlValidator.isAllowedHost(image.previewUrl, allowedHostSuffixes)) {
            "Pexels previewUrl host is not in Pexels allowlist."
        }
        image.sourcePageUrl?.let { sourceUrl ->
            require(StockUrlValidator.isAllowedHost(sourceUrl, allowedHostSuffixes)) {
                "Pexels sourcePageUrl host is not in Pexels allowlist."
            }
        }
    }

    fun validateMeaningfulComposition(
        draft: PosterDraft,
        editorState: PosterEditorState
    ): Result<Unit> = runCatching {
        require(draft.verseText.isNotBlank()) {
            "Pexels Terms prohibit standalone or unmodified photo export. Include non-blank Bible verse text in the poster composition."
        }
        require(editorState.verseBlock.opacity >= TextBlockConfig.MIN_OPACITY) {
            "Pexels Terms require visible Scripture text overlay in exported compositions."
        }
        val metadata = editorState.stockBackground
        if (metadata != null && metadata.provider == StockImageProvider.PEXELS) {
            require(metadata.shouldRenderVisibleCredit) {
                "Pexels API guidelines require visible photographer and Pexels credit on exported compositions."
            }
        }
    }
}

object UnsplashCompliancePolicy : StockProviderCompliancePolicy {
    override val provider: StockImageProvider = StockImageProvider.UNSPLASH
    override val allowedHostSuffixes: Set<String> = setOf(
        "unsplash.com",
        "images.unsplash.com",
        "api.unsplash.com",
        "plus.unsplash.com"
    )
    override val maxAllowedPerPage: Int = 30
    override val requiresDownloadTracking: Boolean = true
    override val allowsStandaloneRedistribution: Boolean = false
    override val allowsPermanentHotlinking: Boolean = false

    override val capabilities: StockProviderCapabilities = StockProviderCapabilities(
        provider = StockImageProvider.UNSPLASH,
        allowsRemotePreview = true,
        allowsImageByteFetch = false,
        allowsTemporaryProcessing = false,
        allowsBoundedMemoryCache = false,
        allowsTemporaryDiskStorage = false,
        allowsPermanentByteStorageInOfflineLibrary = false,
        allowsExportEmbedding = false,
        requiresAttribution = true,
        requiresVisibleExportCredit = true,
        allowsUserToHideExportCredit = false,
        requiresDownloadTracking = true,
        requiresHotlinkingForRemoteDisplay = true,
        allowsPermanentHotlinking = false,
        allowsStandaloneRedistribution = false,
        maxTempRetentionMs = 0L,
        usageSummary = "Unsplash API Guidelines: remote display via original Unsplash photo.urls CDN hotlinks only, mandatory photographer & Unsplash UTM attribution, and download_location event triggering strictly on confirmed photo use. Client byte fetching, disk caching, and static PNG export are disabled."
    )

    override fun defaultLicenseInfo(): StockImageLicenseInfo = StockImageLicenseInfo(
        provider = StockImageProvider.UNSPLASH,
        licenseName = "Unsplash License",
        licenseUrl = "https://unsplash.com/license",
        requiresAttribution = true,
        allowsCommercialUse = true,
        allowsStandaloneRedistribution = false,
        allowsOfflinePosterWorkspaceUse = false,
        requiresDownloadTracking = true,
        attributionNotice = "Credit the photographer with profile attribution and link to Unsplash.",
        complianceNotes = "Unsplash API guidelines require hotlinking directly from photo.urls and triggering download_location on confirmed insertion/use—never locally hosting bytes or exporting static PNG copies."
    )

    override fun formatAttribution(attribution: StockImageAttribution): String {
        val artist = attribution.photographerName?.trim()?.takeIf { it.isNotEmpty() }
        return if (artist != null) {
            "Photo by $artist on Unsplash"
        } else {
            "Photo on Unsplash"
        }
    }

    override fun validateCompliance(image: StockImage): Result<Unit> = runCatching {
        require(image.provider == StockImageProvider.UNSPLASH) {
            "UnsplashCompliancePolicy only validates UNSPLASH images."
        }
        require(image.licenseInfo.requiresDownloadTracking) {
            "Unsplash images must enforce requiresDownloadTracking = true."
        }
        require(!image.licenseInfo.allowsStandaloneRedistribution) {
            "Unsplash images cannot be marked for standalone redistribution."
        }
        require(StockUrlValidator.isAllowedHost(image.previewUrl, allowedHostSuffixes)) {
            "Unsplash previewUrl host is not in Unsplash hotlink allowlist."
        }
        image.regularUrl?.let { url ->
            require(StockUrlValidator.isAllowedHost(url, allowedHostSuffixes)) {
                "Unsplash regularUrl host is not in Unsplash hotlink allowlist."
            }
        }
        image.downloadUrl?.let { url ->
            require(StockUrlValidator.isAllowedHost(url, allowedHostSuffixes)) {
                "Unsplash downloadUrl host is not in Unsplash hotlink allowlist."
            }
        }
        val trackingUrl = image.downloadTrackingToken
        require(!trackingUrl.isNullOrBlank() && StockUrlValidator.isAllowedHost(trackingUrl, allowedHostSuffixes)) {
            "Unsplash image requires a valid Unsplash HTTPS downloadTrackingToken (download_location)."
        }
        val assetUrls = setOfNotNull(image.previewUrl, image.regularUrl, image.downloadUrl)
        require(trackingUrl !in assetUrls) {
            "Unsplash downloadTrackingToken must be the tracking endpoint, never a direct image URL."
        }
    }
}

