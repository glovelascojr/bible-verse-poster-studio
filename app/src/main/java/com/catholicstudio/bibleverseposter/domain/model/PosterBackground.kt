package com.catholicstudio.bibleverseposter.domain.model

import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator

enum class BackgroundSourceType {
    BUILT_IN,
    IMPORTED,
    STOCK;

    companion object {
        fun fromStoredValue(value: String?): BackgroundSourceType? {
            return entries.firstOrNull { it.name == value }
        }
    }
}

enum class BuiltInMotif {
    DOUBLE_MISSAL_CROSS,
    ARCHED_MANUSCRIPT,
    FLEUR_CORNER_HALO,
    GOTHIC_ARCH_VIGNETTE,
    CHI_RHO_LINEN,
    LITURGICAL_RIBBON,
    DAWN_SUNBEAMS,
    CONCENTRIC_GLORY,
    CELESTIAL_SHAFTS,
    GOLDEN_HORIZON_BLOOM,
    STARLIGHT_VIGIL,
    ASCENDING_RAYS,
    OLIVE_BRANCH,
    CURVED_LILY,
    ROSETTE_CORNER,
    WHEAT_HARVEST,
    VINEYARD_TENDRIL,
    LAVENDER_SPRIGS,
    NOCTURNE_HAIRLINE_CROSS,
    ARCHITECTURAL_FLUTES,
    QUATREFOIL_MEDALLION,
    BRASS_INNER_RULE,
    BRONZE_BRACKETS,
    SAPPHIRE_ARCH,
    ALPINE_HORIZON,
    DESERT_DUNES,
    WATER_RIPPLES,
    EVERGREEN_VALLEY,
    ROLLING_HILLS,
    COASTAL_WAVES,
    STAINED_ROSE_WINDOW,
    CLOISTER_ARCHES,
    BYZANTINE_HALO,
    GOTHIC_LANCET,
    ILLUMINATED_FOLIO,
    DIAMOND_STAINED_GLASS
}

data class BuiltInBackgroundDesign(
    val id: String,
    val displayName: String,
    val category: BackgroundCategory,
    val primaryColorHex: Long,
    val secondaryColorHex: Long,
    val accentColorHex: Long,
    val motif: BuiltInMotif,
    val isDarkSurface: Boolean,
    val description: String,
    val attribution: String = "Original Built-in Design • Bible Verse Poster Studio",
    val licenseInfo: String = "Bundled Original Offline Asset"
)

data class ImportedBackground(
    val id: String,
    val displayName: String,
    val filePath: String,
    val thumbnailPath: String,
    val widthPx: Int,
    val heightPx: Int,
    val fileFormat: String,
    val importedAtEpochMs: Long,
    val attribution: String = "Imported from device gallery",
    val licenseInfo: String = "User-supplied local image"
)

/**
 * Compliance-safe stock background metadata stored inside PosterEditorState JSON.
 * Stores validated remote HTTPS URLs, license metadata, and creator attribution only—
 * never raw image bytes or raw filesystem paths.
 */
data class StockPosterBackgroundMetadata(
    val stableId: String,
    val provider: StockImageProvider,
    val providerImageId: String,
    val title: String?,
    val previewUrl: String,
    val regularUrl: String?,
    val downloadUrl: String?,
    val sourcePageUrl: String?,
    val widthPx: Int,
    val heightPx: Int,
    val photographerName: String?,
    val photographerProfileUrl: String?,
    val attributionText: String,
    val licenseName: String,
    val licenseUrl: String?,
    val downloadTrackingEndpoint: String?,
    val requiresDownloadTracking: Boolean,
    val requiresVisibleExportCredit: Boolean,
    val showCreditOnPoster: Boolean = requiresVisibleExportCredit,
    val trackedActionId: String? = null
) {
    val shouldRenderVisibleCredit: Boolean
        get() = requiresVisibleExportCredit || showCreditOnPoster

    val isDownloadTracked: Boolean
        get() = !trackedActionId.isNullOrBlank()

    fun resolveBestImageUrl(): String? {
        return StockUrlValidator.sanitizeHttpsUrlOrNull(regularUrl)
            ?: StockUrlValidator.sanitizeHttpsUrlOrNull(downloadUrl)
            ?: StockUrlValidator.sanitizeHttpsUrlOrNull(previewUrl)
    }

    fun toStockImage(): StockImage {
        val policy = StockProviderCompliancePolicy.forProvider(provider)
        val defaultLicense = policy.defaultLicenseInfo()
        val resolvedLicense = if (provider == StockImageProvider.OPENVERSE) {
            com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
                .resolveLicenseInfoFromStoredLabel(
                    storedLicenseName = licenseName,
                    storedLicenseUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(licenseUrl)
                )
        } else {
            defaultLicense.copy(
                licenseName = licenseName.ifBlank { defaultLicense.licenseName },
                licenseUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(licenseUrl) ?: defaultLicense.licenseUrl,
                requiresDownloadTracking = requiresDownloadTracking
            )
        }
        val attribution = StockImageAttribution(
            photographerName = photographerName,
            photographerProfileUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(photographerProfileUrl),
            sourceName = provider.displayName,
            sourcePageUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(sourcePageUrl),
            requiredCreditText = attributionText
        )
        return StockImage(
            stableId = stableId,
            providerImageId = providerImageId,
            provider = provider,
            title = title,
            previewUrl = previewUrl,
            regularUrl = regularUrl,
            downloadUrl = downloadUrl,
            sourcePageUrl = sourcePageUrl,
            widthPx = widthPx.coerceAtLeast(1),
            heightPx = heightPx.coerceAtLeast(1),
            dominantColorHex = null,
            tags = emptyList(),
            attribution = attribution,
            licenseInfo = resolvedLicense,
            downloadTrackingToken = StockUrlValidator.sanitizeHttpsUrlOrNull(downloadTrackingEndpoint)
        )
    }
}

sealed interface PosterBackgroundItem {
    val id: String
    val displayName: String
    val sourceType: BackgroundSourceType
    val attribution: String
    val licenseInfo: String

    data class BuiltIn(
        val design: BuiltInBackgroundDesign
    ) : PosterBackgroundItem {
        override val id: String get() = design.id
        override val displayName: String get() = design.displayName
        override val sourceType: BackgroundSourceType get() = BackgroundSourceType.BUILT_IN
        override val attribution: String get() = design.attribution
        override val licenseInfo: String get() = design.licenseInfo
    }

    data class Imported(
        val imported: ImportedBackground
    ) : PosterBackgroundItem {
        override val id: String get() = imported.id
        override val displayName: String get() = imported.displayName
        override val sourceType: BackgroundSourceType get() = BackgroundSourceType.IMPORTED
        override val attribution: String get() = imported.attribution
        override val licenseInfo: String get() = imported.licenseInfo
    }

    data class Stock(
        val metadata: StockPosterBackgroundMetadata
    ) : PosterBackgroundItem {
        override val id: String get() = metadata.stableId
        override val displayName: String
            get() = metadata.title?.takeIf { it.isNotBlank() }
                ?: "${metadata.provider.displayName} • ${metadata.photographerName ?: metadata.providerImageId}"
        override val sourceType: BackgroundSourceType get() = BackgroundSourceType.STOCK
        override val attribution: String get() = metadata.attributionText
        override val licenseInfo: String get() = metadata.licenseName
    }
}
