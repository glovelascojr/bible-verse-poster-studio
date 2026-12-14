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
    val allowsAnyPublicHttpsHost: Boolean
        get() = false
    val maxAllowedPerPage: Int
    val requiresDownloadTracking: Boolean
    val allowsStandaloneRedistribution: Boolean
    val allowsPermanentHotlinking: Boolean
    val capabilities: StockProviderCapabilities

    fun isAssetUrlAllowed(url: String?): Boolean =
        StockUrlValidator.isAllowedProviderUrl(url, allowedHostSuffixes, allowsAnyPublicHttpsHost)

    fun isExternalLinkAllowed(url: String?): Boolean =
        StockUrlValidator.isAllowedProviderUrl(url, allowedHostSuffixes, allowsAnyPublicHttpsHost)

    fun defaultLicenseInfo(): StockImageLicenseInfo
    fun formatAttribution(attribution: StockImageAttribution): String
    fun validateCompliance(image: StockImage): Result<Unit>

    companion object {
        fun forProvider(provider: StockImageProvider): StockProviderCompliancePolicy = when (provider) {
            StockImageProvider.PIXABAY -> PixabayCompliancePolicy
            StockImageProvider.UNSPLASH -> UnsplashCompliancePolicy
            StockImageProvider.OPENVERSE -> OpenverseCompliancePolicy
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

object OpenverseCompliancePolicy : StockProviderCompliancePolicy {
    override val provider: StockImageProvider = StockImageProvider.OPENVERSE
    override val allowedHostSuffixes: Set<String> = setOf("openverse.org", "api.openverse.org")
    override val allowsAnyPublicHttpsHost: Boolean = true
    override val maxAllowedPerPage: Int = 20
    override val requiresDownloadTracking: Boolean = false
    override val allowsStandaloneRedistribution: Boolean = false
    override val allowsPermanentHotlinking: Boolean = false

    const val UNSPECIFIED_LICENSE_LABEL = "License Unspecified (Verify on Source Page)"

    override val capabilities: StockProviderCapabilities = StockProviderCapabilities(
        provider = StockImageProvider.OPENVERSE,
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
        usageSummary = "Openverse Catalog Terms: preserves per-work creator, source link, and license metadata. Transformative Scripture poster composition with visible attribution & license credit is allowed only for derivative-permitting Creative Commons / Public Domain licenses; memory-only processing (zero raw disk caching) and no standalone redistribution."
    )

    override fun defaultLicenseInfo(): StockImageLicenseInfo = resolveLicenseInfo(
        rawLicense = null,
        rawLicenseVersion = null,
        rawLicenseUrl = null
    )

    fun resolveLicenseInfo(
        rawLicense: String?,
        rawLicenseVersion: String?,
        rawLicenseUrl: String?
    ): StockImageLicenseInfo {
        val code = rawLicense?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val version = rawLicenseVersion?.trim()?.takeIf { it.isNotEmpty() }
        val safeLicenseUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(rawLicenseUrl)
            ?: defaultCreativeCommonsUrl(code, version)

        val (label, allowsCommercial, allowsDerivativeWorkspace, notes) = when (code) {
            "cc0" -> QuadLicense(
                label = if (version != null) "CC0 $version Public Domain Dedication" else "CC0 1.0 Public Domain Dedication",
                allowsCommercial = true,
                allowsDerivativeWorkspace = true,
                notes = "CC0 dedication allows adaptation in poster compositions; creator/source attribution is still preserved cleanly."
            )
            "pdm" -> QuadLicense(
                label = if (version != null) "Public Domain Mark $version" else "Public Domain Mark 1.0",
                allowsCommercial = true,
                allowsDerivativeWorkspace = true,
                notes = "Marked free of known copyright restrictions; creator and original source metadata are preserved."
            )
            "by" -> QuadLicense(
                label = if (version != null) "CC BY $version" else "CC BY",
                allowsCommercial = true,
                allowsDerivativeWorkspace = true,
                notes = "Creative Commons Attribution license requires visible creator, license, and source credit."
            )
            "by-sa" -> QuadLicense(
                label = if (version != null) "CC BY-SA $version" else "CC BY-SA",
                allowsCommercial = true,
                allowsDerivativeWorkspace = true,
                notes = "Creative Commons Attribution-ShareAlike requires visible attribution and ShareAlike license notice."
            )
            "by-nc" -> QuadLicense(
                label = if (version != null) "CC BY-NC $version" else "CC BY-NC",
                allowsCommercial = false,
                allowsDerivativeWorkspace = true,
                notes = "NonCommercial license only; commercial redistribution is prohibited and visible attribution is required."
            )
            "by-nc-sa" -> QuadLicense(
                label = if (version != null) "CC BY-NC-SA $version" else "CC BY-NC-SA",
                allowsCommercial = false,
                allowsDerivativeWorkspace = true,
                notes = "NonCommercial-ShareAlike license; commercial use is prohibited and visible attribution is required."
            )
            "by-nd" -> QuadLicense(
                label = if (version != null) "CC BY-ND $version" else "CC BY-ND",
                allowsCommercial = true,
                allowsDerivativeWorkspace = false,
                notes = "NoDerivatives license forbids overlaying Scripture text onto the photo inside poster compositions."
            )
            "by-nc-nd" -> QuadLicense(
                label = if (version != null) "CC BY-NC-ND $version" else "CC BY-NC-ND",
                allowsCommercial = false,
                allowsDerivativeWorkspace = false,
                notes = "NonCommercial-NoDerivatives license forbids adaptations and commercial use."
            )
            else -> QuadLicense(
                label = UNSPECIFIED_LICENSE_LABEL,
                allowsCommercial = false,
                allowsDerivativeWorkspace = false,
                notes = "License metadata was missing or unrecognized. Verify licensing on the original source page before using in a poster."
            )
        }

        return StockImageLicenseInfo(
            provider = StockImageProvider.OPENVERSE,
            licenseName = label,
            licenseUrl = safeLicenseUrl,
            requiresAttribution = true,
            allowsCommercialUse = allowsCommercial,
            allowsStandaloneRedistribution = false,
            allowsOfflinePosterWorkspaceUse = allowsDerivativeWorkspace,
            requiresDownloadTracking = false,
            attributionNotice = "Preserve creator attribution, original source link, and license notice ($label).",
            complianceNotes = notes
        )
    }

    fun resolveLicenseInfoFromStoredLabel(
        storedLicenseName: String?,
        storedLicenseUrl: String?
    ): StockImageLicenseInfo {
        val clean = storedLicenseName?.trim().orEmpty().lowercase()
        val inferredCode = when {
            clean.startsWith("cc0") -> "cc0"
            clean.startsWith("public domain mark") || clean.startsWith("pdm") -> "pdm"
            clean.contains("by-nc-nd") -> "by-nc-nd"
            clean.contains("by-nc-sa") -> "by-nc-sa"
            clean.contains("by-nc") -> "by-nc"
            clean.contains("by-nd") -> "by-nd"
            clean.contains("by-sa") -> "by-sa"
            clean.startsWith("cc by") -> "by"
            else -> null
        }
        val inferredVersion = Regex("""\b(\d+\.\d+)\b""").find(clean)?.groupValues?.getOrNull(1)
        val resolved = resolveLicenseInfo(
            rawLicense = inferredCode,
            rawLicenseVersion = inferredVersion,
            rawLicenseUrl = storedLicenseUrl
        )
        return if (!storedLicenseName.isNullOrBlank() && inferredCode != null) {
            resolved.copy(licenseName = storedLicenseName.trim())
        } else {
            resolved
        }
    }

    private fun defaultCreativeCommonsUrl(code: String?, version: String?): String? {
        if (code == null) return null
        val ver = version ?: if (code == "cc0" || code == "pdm") "1.0" else "4.0"
        return when (code) {
            "cc0" -> "https://creativecommons.org/publicdomain/zero/$ver/"
            "pdm" -> "https://creativecommons.org/publicdomain/mark/$ver/"
            "by", "by-sa", "by-nc", "by-nd", "by-nc-sa", "by-nc-nd" ->
                "https://creativecommons.org/licenses/$code/$ver/"
            else -> null
        }
    }

    override fun formatAttribution(attribution: StockImageAttribution): String {
        return formatAttributionWithLicense(attribution, licenseName = null)
    }

    fun formatAttributionWithLicense(
        attribution: StockImageAttribution,
        licenseName: String?
    ): String {
        val artist = attribution.photographerName?.trim()?.takeIf { it.isNotEmpty() }
        val cleanLicense = licenseName?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            artist != null && cleanLicense != null -> "Image by $artist ($cleanLicense) via Openverse"
            artist != null -> "Image by $artist via Openverse"
            cleanLicense != null -> "Image ($cleanLicense) via Openverse"
            else -> "Image via Openverse"
        }
    }

    override fun validateCompliance(image: StockImage): Result<Unit> = runCatching {
        require(image.provider == StockImageProvider.OPENVERSE) {
            "OpenverseCompliancePolicy only validates OPENVERSE images."
        }
        require(!image.licenseInfo.allowsStandaloneRedistribution) {
            "Openverse images cannot be marked for standalone redistribution."
        }
        require(StockUrlValidator.isValidHttpsUrl(image.previewUrl)) {
            "Openverse previewUrl must be a valid public HTTPS URL."
        }
        image.regularUrl?.let { url ->
            require(StockUrlValidator.isValidHttpsUrl(url)) {
                "Openverse regularUrl must be a valid public HTTPS URL."
            }
        }
        image.sourcePageUrl?.let { url ->
            require(StockUrlValidator.isValidHttpsUrl(url)) {
                "Openverse sourcePageUrl must be a valid public HTTPS URL."
            }
        }
    }

    fun validateWorkspaceUse(image: StockImage): Result<Unit> = runCatching {
        validateCompliance(image).getOrThrow()
        require(image.licenseInfo.allowsOfflinePosterWorkspaceUse) {
            "This Openverse image (${image.licenseInfo.licenseName}) cannot be embedded into a poster because its license is missing, unverified, or forbids derivative overlays."
        }
    }

    fun validateMeaningfulComposition(
        draft: PosterDraft,
        editorState: PosterEditorState,
        metadata: com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata? = editorState.stockBackground
    ): Result<Unit> = runCatching {
        require(draft.verseText.isNotBlank()) {
            "Openverse poster compositions must include non-blank Bible verse text rather than exporting standalone photography."
        }
        require(editorState.verseBlock.opacity >= TextBlockConfig.MIN_OPACITY) {
            "Openverse poster compositions require visible Scripture text overlay in exported images."
        }
        if (metadata != null && metadata.provider == StockImageProvider.OPENVERSE) {
            val resolvedLicense = resolveLicenseInfoFromStoredLabel(
                storedLicenseName = metadata.licenseName,
                storedLicenseUrl = metadata.licenseUrl
            )
            require(resolvedLicense.allowsOfflinePosterWorkspaceUse) {
                "This Openverse image (${metadata.licenseName}) cannot be exported because its license is missing, unverified, or forbids derivative compositions."
            }
            require(metadata.shouldRenderVisibleCredit) {
                "Openverse attribution guidelines require visible creator and license credit on exported compositions."
            }
        }
    }

    private data class QuadLicense(
        val label: String,
        val allowsCommercial: Boolean,
        val allowsDerivativeWorkspace: Boolean,
        val notes: String
    )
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

