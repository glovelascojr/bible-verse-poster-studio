package com.catholicstudio.bibleverseposter.data.remote.stock.providers.pexels

import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.stock.PexelsCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.JsonReader
import okio.Buffer

/**
 * Parses official Pexels `/v1/search` JSON responses safely into [StockImageSearchPage].
 * Validates HTTPS and Pexels host allowlists, handles missing optional metadata gracefully,
 * and never invents photographer or image URLs.
 */
object PexelsResponseParser {

    fun parseSearchPage(
        jsonBody: String,
        request: StockImageSearchRequest
    ): Result<StockImageSearchPage> = runCatching {
        if (jsonBody.isBlank()) {
            throw JsonDataException("Empty Pexels response body.")
        }

        val buffer = Buffer().writeUtf8(jsonBody)
        JsonReader.of(buffer).use { reader ->
            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                throw JsonDataException("Expected JSON object at Pexels response root.")
            }

            var pageFromResponse: Int? = null
            var perPageFromResponse: Int? = null
            var totalResults: Int? = null
            var nextPageUrl: String? = null
            var photosPresent = false
            val validImages = mutableListOf<StockImage>()

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "page" -> pageFromResponse = readOptionalInt(reader)
                    "per_page" -> perPageFromResponse = readOptionalInt(reader)
                    "total_results" -> totalResults = readOptionalInt(reader)
                    "next_page" -> nextPageUrl = readOptionalString(reader)
                    "photos" -> {
                        photosPresent = true
                        if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<Unit>()
                        } else if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                parsePhoto(reader)?.let { validImages.add(it) }
                            }
                            reader.endArray()
                        } else {
                            throw JsonDataException("Expected 'photos' to be a JSON array.")
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            if (reader.peek() != JsonReader.Token.END_DOCUMENT) {
                throw JsonDataException("Trailing unexpected JSON content in Pexels response.")
            }
            if (!photosPresent) {
                throw JsonDataException("Missing required 'photos' array in Pexels response.")
            }

            val resolvedPage = pageFromResponse?.takeIf { it >= 1 } ?: request.page
            val resolvedPerPage = perPageFromResponse?.takeIf { it >= 1 } ?: request.perPage
            val safeTotal = (totalResults ?: validImages.size).coerceAtLeast(0)
            val totalPages = if (safeTotal == 0) {
                0
            } else {
                (safeTotal + resolvedPerPage - 1) / resolvedPerPage
            }
            val safeNextPage = sanitizeAllowedPexelsUrl(nextPageUrl)
            val hasNextPage = validImages.isNotEmpty() &&
                (safeNextPage != null || resolvedPage < totalPages)

            StockImageSearchPage(
                provider = StockImageProvider.PEXELS,
                query = request.normalizedQuery,
                page = resolvedPage,
                perPage = resolvedPerPage,
                totalHits = safeTotal,
                totalPages = totalPages,
                hasNextPage = hasNextPage,
                items = validImages
            )
        }
    }.recoverCatching { err ->
        when (err) {
            is JsonDataException, is JsonEncodingException -> throw err
            else -> throw JsonDataException("Malformed Pexels JSON payload: ${err.message ?: "parse error"}")
        }
    }

    private fun parsePhoto(reader: JsonReader): StockImage? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var id: Long? = null
        var width: Int? = null
        var height: Int? = null
        var pageUrl: String? = null
        var photographer: String? = null
        var photographerUrl: String? = null
        var avgColor: String? = null
        var alt: String? = null
        var srcVariants: PexelsSrcVariants? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "id" -> id = readOptionalLong(reader)
                "width" -> width = readOptionalInt(reader)
                "height" -> height = readOptionalInt(reader)
                "url" -> pageUrl = readOptionalString(reader)
                "photographer" -> photographer = readOptionalString(reader)
                "photographer_url" -> photographerUrl = readOptionalString(reader)
                "avg_color" -> avgColor = readOptionalString(reader)
                "alt" -> alt = readOptionalString(reader)
                "src" -> srcVariants = parseSrcObject(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val photoId = id?.takeIf { it > 0L }?.toString() ?: return null
        val photoWidth = width?.takeIf { it > 0 } ?: return null
        val photoHeight = height?.takeIf { it > 0 } ?: return null
        val variants = srcVariants ?: return null

        val safePreviewUrl = listOfNotNull(
            variants.medium,
            variants.small,
            variants.tiny,
            variants.large
        ).firstOrNull() ?: return null

        val safeRegularUrl = listOfNotNull(
            variants.large,
            variants.portrait,
            variants.large2x,
            variants.medium
        ).firstOrNull()

        val safeDownloadUrl = listOfNotNull(
            variants.large2x,
            variants.original,
            variants.large
        ).firstOrNull()

        val safePageUrl = sanitizeAllowedPexelsUrl(pageUrl)
        val safePhotographerUrl = sanitizeAllowedPexelsUrl(photographerUrl)

        val attribution = StockImageAttribution.createSafe(
            provider = StockImageProvider.PEXELS,
            photographerName = photographer,
            photographerProfileUrl = safePhotographerUrl,
            sourcePageUrl = safePageUrl
        )

        val candidate = StockImage.createValidated(
            provider = StockImageProvider.PEXELS,
            providerImageId = photoId,
            title = alt,
            previewUrl = safePreviewUrl,
            regularUrl = safeRegularUrl,
            downloadUrl = safeDownloadUrl,
            sourcePageUrl = safePageUrl,
            widthPx = photoWidth,
            heightPx = photoHeight,
            dominantColorHex = avgColor,
            tags = emptyList(), // Pexels /v1/search response does not expose a separate tags array
            attribution = attribution,
            licenseInfo = PexelsCompliancePolicy.defaultLicenseInfo(),
            downloadTrackingToken = null
        ).getOrNull() ?: return null

        return if (PexelsCompliancePolicy.validateCompliance(candidate).isSuccess) {
            candidate
        } else {
            null
        }
    }

    private data class PexelsSrcVariants(
        val original: String?,
        val large2x: String?,
        val large: String?,
        val medium: String?,
        val small: String?,
        val portrait: String?,
        val landscape: String?,
        val tiny: String?
    )

    private fun parseSrcObject(reader: JsonReader): PexelsSrcVariants? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var original: String? = null
        var large2x: String? = null
        var large: String? = null
        var medium: String? = null
        var small: String? = null
        var portrait: String? = null
        var landscape: String? = null
        var tiny: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "original" -> original = sanitizeAllowedPexelsUrl(readOptionalString(reader))
                "large2x" -> large2x = sanitizeAllowedPexelsUrl(readOptionalString(reader))
                "large" -> large = sanitizeAllowedPexelsUrl(readOptionalString(reader))
                "medium" -> medium = sanitizeAllowedPexelsUrl(readOptionalString(reader))
                "small" -> small = sanitizeAllowedPexelsUrl(readOptionalString(reader))
                "portrait" -> portrait = sanitizeAllowedPexelsUrl(readOptionalString(reader))
                "landscape" -> landscape = sanitizeAllowedPexelsUrl(readOptionalString(reader))
                "tiny" -> tiny = sanitizeAllowedPexelsUrl(readOptionalString(reader))
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        return PexelsSrcVariants(
            original = original,
            large2x = large2x,
            large = large,
            medium = medium,
            small = small,
            portrait = portrait,
            landscape = landscape,
            tiny = tiny
        )
    }

    private fun sanitizeAllowedPexelsUrl(rawUrl: String?): String? {
        val candidate = StockUrlValidator.sanitizeHttpsUrlOrNull(rawUrl) ?: return null
        return candidate.takeIf {
            StockUrlValidator.isAllowedHost(it, PexelsCompliancePolicy.allowedHostSuffixes)
        }
    }

    private fun readOptionalString(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.STRING -> reader.nextString()
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun readOptionalInt(reader: JsonReader): Int? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.NUMBER -> runCatching { reader.nextInt() }.getOrNull()
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun readOptionalLong(reader: JsonReader): Long? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.NUMBER -> runCatching { reader.nextLong() }.getOrNull()
            else -> {
                reader.skipValue()
                null
            }
        }
    }
}
