package com.catholicstudio.bibleverseposter.data.remote.stock.providers.openverse

import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.JsonReader
import okio.Buffer

/**
 * Parses official Openverse API v1 `/v1/images/` JSON responses safely into [StockImageSearchPage].
 * Preserves creator, creator_url, foreign_landing_url, url, thumbnail, license, license_version,
 * and license_url metadata; filters mature items when safeSearchOnly is true; enforces HTTPS URLs;
 * and safely handles missing/uncertain licenses without inventing permissions or dropping credit.
 */
object OpenverseResponseParser {

    fun parseSearchPage(
        jsonBody: String,
        request: StockImageSearchRequest
    ): Result<StockImageSearchPage> = runCatching {
        if (jsonBody.isBlank()) {
            throw JsonDataException("Empty Openverse response body.")
        }

        val buffer = Buffer().writeUtf8(jsonBody)
        JsonReader.of(buffer).use { reader ->
            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                throw JsonDataException("Expected JSON object at Openverse response root.")
            }

            var resultCount: Int? = null
            var pageCount: Int? = null
            var resultsPresent = false
            val validImages = mutableListOf<StockImage>()

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "result_count" -> resultCount = readOptionalInt(reader)
                    "page_count" -> pageCount = readOptionalInt(reader)
                    "results" -> {
                        resultsPresent = true
                        if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<Unit>()
                        } else if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                parseResultItem(reader, request)?.let { validImages.add(it) }
                            }
                            reader.endArray()
                        } else {
                            throw JsonDataException("Expected 'results' to be a JSON array.")
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            if (reader.peek() != JsonReader.Token.END_DOCUMENT) {
                throw JsonDataException("Trailing unexpected JSON content in Openverse response.")
            }
            if (!resultsPresent) {
                throw JsonDataException("Missing required 'results' array in Openverse response.")
            }

            val safeResultCount = (resultCount ?: validImages.size).coerceAtLeast(0)
            val safePageCount = (pageCount ?: if (safeResultCount == 0) {
                0
            } else {
                (safeResultCount + request.perPage - 1) / request.perPage
            }).coerceAtLeast(0)

            val hasNextPage = validImages.isNotEmpty() && request.page < safePageCount

            StockImageSearchPage(
                provider = StockImageProvider.OPENVERSE,
                query = request.normalizedQuery,
                page = request.page,
                perPage = request.perPage,
                totalHits = safeResultCount,
                totalPages = safePageCount,
                hasNextPage = hasNextPage,
                items = validImages
            )
        }
    }.recoverCatching { err ->
        when (err) {
            is JsonDataException, is JsonEncodingException -> throw err
            else -> throw JsonDataException("Malformed Openverse JSON payload: ${err.message ?: "parse error"}")
        }
    }

    private fun parseResultItem(
        reader: JsonReader,
        request: StockImageSearchRequest
    ): StockImage? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var id: String? = null
        var title: String? = null
        var directUrl: String? = null
        var thumbnailUrl: String? = null
        var foreignLandingUrl: String? = null
        var creator: String? = null
        var creatorUrl: String? = null
        var license: String? = null
        var licenseVersion: String? = null
        var licenseUrl: String? = null
        var width: Int? = null
        var height: Int? = null
        var mature: Boolean? = null
        var tags: List<String> = emptyList()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "id" -> id = readOptionalString(reader)
                "title" -> title = readOptionalString(reader)
                "url" -> directUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(readOptionalString(reader))
                "thumbnail" -> thumbnailUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(readOptionalString(reader))
                "foreign_landing_url" -> foreignLandingUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(readOptionalString(reader))
                "creator" -> creator = readOptionalString(reader)
                "creator_url" -> creatorUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(readOptionalString(reader))
                "license" -> license = readOptionalString(reader)
                "license_version" -> licenseVersion = readOptionalString(reader)
                "license_url" -> licenseUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(readOptionalString(reader))
                "width" -> width = readOptionalInt(reader)
                "height" -> height = readOptionalInt(reader)
                "mature" -> mature = readOptionalBoolean(reader)
                "tags" -> tags = parseTagsArray(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (request.safeSearchOnly && mature == true) {
            return null
        }

        val itemId = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val safePreviewUrl = thumbnailUrl ?: directUrl ?: return null
        val safeRegularUrl = directUrl ?: thumbnailUrl

        // Reject explicitly invalid <= 0 dimensions if supplied; degrade cleanly when omitted (null)
        if ((width != null && width <= 0) || (height != null && height <= 0)) {
            return null
        }
        val (fallbackW, fallbackH) = when (request.orientation) {
            StockImageOrientation.PORTRAIT -> 1080 to 1350
            StockImageOrientation.LANDSCAPE -> 1200 to 800
            StockImageOrientation.SQUARE -> 1000 to 1000
            StockImageOrientation.ANY -> 1080 to 1080
        }
        val finalWidth = width ?: fallbackW
        val finalHeight = height ?: fallbackH

        val safeSourceUrl = foreignLandingUrl
            ?: StockUrlValidator.sanitizeHttpsUrlOrNull("https://openverse.org/image/$itemId")

        val licenseInfo = OpenverseCompliancePolicy.resolveLicenseInfo(
            rawLicense = license,
            rawLicenseVersion = licenseVersion,
            rawLicenseUrl = licenseUrl
        )

        val baseAttribution = StockImageAttribution.createSafe(
            provider = StockImageProvider.OPENVERSE,
            photographerName = creator,
            photographerProfileUrl = creatorUrl,
            sourcePageUrl = safeSourceUrl
        )
        val attribution = baseAttribution.copy(
            requiredCreditText = OpenverseCompliancePolicy.formatAttributionWithLicense(
                attribution = baseAttribution,
                licenseName = licenseInfo.licenseName
            )
        )

        val candidate = StockImage.createValidated(
            provider = StockImageProvider.OPENVERSE,
            providerImageId = itemId,
            title = title,
            previewUrl = safePreviewUrl,
            regularUrl = safeRegularUrl,
            downloadUrl = directUrl,
            sourcePageUrl = safeSourceUrl,
            widthPx = finalWidth,
            heightPx = finalHeight,
            dominantColorHex = null,
            tags = tags,
            attribution = attribution,
            licenseInfo = licenseInfo
        ).getOrNull() ?: return null

        return if (OpenverseCompliancePolicy.validateCompliance(candidate).isSuccess) {
            candidate
        } else {
            null
        }
    }

    private fun parseTagsArray(reader: JsonReader): List<String> {
        if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) {
            reader.skipValue()
            return emptyList()
        }
        val tags = mutableListOf<String>()
        reader.beginArray()
        while (reader.hasNext()) {
            when (reader.peek()) {
                JsonReader.Token.STRING -> {
                    reader.nextString().trim().takeIf { it.isNotEmpty() }?.let { tags.add(it) }
                }
                JsonReader.Token.BEGIN_OBJECT -> {
                    var name: String? = null
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "name" -> name = readOptionalString(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    name?.trim()?.takeIf { it.isNotEmpty() }?.let { tags.add(it) }
                }
                else -> reader.skipValue()
            }
        }
        reader.endArray()
        return tags
    }

    private fun readOptionalString(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.STRING -> reader.nextString()
            JsonReader.Token.NUMBER -> reader.nextString()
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

    private fun readOptionalBoolean(reader: JsonReader): Boolean? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.BOOLEAN -> reader.nextBoolean()
            else -> {
                reader.skipValue()
                null
            }
        }
    }
}
