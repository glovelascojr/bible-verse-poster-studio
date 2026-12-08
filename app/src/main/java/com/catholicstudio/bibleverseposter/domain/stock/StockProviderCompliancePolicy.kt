package com.catholicstudio.bibleverseposter.domain.stock

import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageLicenseInfo
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider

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

    fun defaultLicenseInfo(): StockImageLicenseInfo
    fun formatAttribution(attribution: StockImageAttribution): String
    fun validateCompliance(image: StockImage): Result<Unit>
}

object PixabayCompliancePolicy : StockProviderCompliancePolicy {
    override val provider: StockImageProvider = StockImageProvider.PIXABAY
    override val allowedHostSuffixes: Set<String> = setOf("pixabay.com", "cdn.pixabay.com")
    override val maxAllowedPerPage: Int = 50
    override val requiresDownloadTracking: Boolean = false
    override val allowsStandaloneRedistribution: Boolean = false
    override val allowsPermanentHotlinking: Boolean = false

    override fun defaultLicenseInfo(): StockImageLicenseInfo = StockImageLicenseInfo(
        provider = StockImageProvider.PIXABAY,
        licenseName = "Pixabay Content License",
        licenseUrl = "https://pixabay.com/service/license-summary/",
        requiresAttribution = true,
        allowsCommercialUse = true,
        allowsStandaloneRedistribution = false,
        allowsOfflinePosterWorkspaceUse = true,
        requiresDownloadTracking = false,
        attributionNotice = "Credit the Pixabay creator and source page where displayed.",
        complianceNotes = "Do not permanently hotlink preview URLs or redistribute/resell unmodified stock images standalone. Download into user's local poster workspace only for poster composition."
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
        complianceNotes = "Respect Pexels API rate limits and quota headers; do not redistribute unmodified photos as standalone wallpapers or stock packs."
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

    override fun defaultLicenseInfo(): StockImageLicenseInfo = StockImageLicenseInfo(
        provider = StockImageProvider.UNSPLASH,
        licenseName = "Unsplash License",
        licenseUrl = "https://unsplash.com/license",
        requiresAttribution = true,
        allowsCommercialUse = true,
        allowsStandaloneRedistribution = false,
        allowsOfflinePosterWorkspaceUse = true,
        requiresDownloadTracking = true,
        attributionNotice = "Credit the photographer with profile attribution and link to Unsplash.",
        complianceNotes = "Unsplash API guidelines require triggering the download_location tracking endpoint when a user selects or downloads an image. Fetching an image CDN URL is never a substitute for download tracking."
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
            "Unsplash previewUrl host is not in Unsplash allowlist."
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
