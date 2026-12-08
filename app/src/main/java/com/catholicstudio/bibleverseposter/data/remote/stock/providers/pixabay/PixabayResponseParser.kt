package com.catholicstudio.bibleverseposter.data.remote.stock.providers.pixabay

import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.stock.PixabayCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.JsonReader
import okio.Buffer

/**
 * Parses official Pixabay API `/api/` JSON responses safely into domain models.
 * Handles missing optional fields cleanly, validates HTTPS & Pixabay host allowlists,
 * and never invents missing attribution or image URLs.
 */
object PixabayResponseParser {

    fun parseSearchPage(
        jsonBody: String,
        request: StockImageSearchRequest
    ): Result<StockImageSearchPage> = runCatching {
        if (jsonBody.isBlank()) {
            throw JsonDataException("Empty Pixabay response body.")
        }

        val buffer = Buffer().writeUtf8(jsonBody)
        JsonReader.of(buffer).use { reader ->
            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                throw JsonDataException("Expected JSON object at Pixabay response root.")
            }

            var total: Int? = null
            var totalHits: Int? = null
            var hitsPresent = false
            val validImages = mutableListOf<StockImage>()

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "total" -> total = readOptionalInt(reader)
                    "totalHits" -> totalHits = readOptionalInt(reader)
                    "hits" -> {
                        hitsPresent = true
                        if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<Unit>()
                        } else if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                parseHit(reader)?.let { validImages.add(it) }
                            }
                            reader.endArray()
                        } else {
                            throw JsonDataException("Expected 'hits' to be a JSON array.")
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            if (reader.peek() != JsonReader.Token.END_DOCUMENT) {
                throw JsonDataException("Trailing unexpected JSON content in Pixabay response.")
            }
            if (!hitsPresent) {
                throw JsonDataException("Missing required 'hits' array in Pixabay response.")
            }

            // Pixabay caps accessible results at totalHits (typically <= 500)
            val accessibleTotal = totalHits ?: total ?: validImages.size
            val safeTotalHits = accessibleTotal.coerceAtLeast(0)
            val totalPages = if (safeTotalHits == 0) {
                0
            } else {
                (safeTotalHits + request.perPage - 1) / request.perPage
            }
            val hasNextPage = validImages.isNotEmpty() && request.page < totalPages

            StockImageSearchPage(
                provider = StockImageProvider.PIXABAY,
                query = request.normalizedQuery,
                page = request.page,
                perPage = request.perPage,
                totalHits = safeTotalHits,
                totalPages = totalPages,
                hasNextPage = hasNextPage,
                items = validImages
            )
        }
    }.recoverCatching { err ->
        when (err) {
            is JsonDataException, is JsonEncodingException -> throw err
            else -> throw JsonDataException("Malformed Pixabay JSON payload: ${err.message ?: "parse error"}")
        }
    }

    private fun parseHit(reader: JsonReader): StockImage? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var id: Long? = null
        var pageUrl: String? = null
        var type: String? = null
        var tagsRaw: String? = null
        var previewUrl: String? = null
        var previewWidth: Int? = null
        var previewHeight: Int? = null
        var webformatUrl: String? = null
        var webformatWidth: Int? = null
        var webformatHeight: Int? = null
        var largeImageUrl: String? = null
        var imageWidth: Int? = null
        var imageHeight: Int? = null
        var user: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "id" -> id = readOptionalLong(reader)
                "pageURL" -> pageUrl = readOptionalString(reader)
                "type" -> type = readOptionalString(reader)
                "tags" -> tagsRaw = readOptionalString(reader)
                "previewURL" -> previewUrl = readOptionalString(reader)
                "previewWidth" -> previewWidth = readOptionalInt(reader)
                "previewHeight" -> previewHeight = readOptionalInt(reader)
                "webformatURL" -> webformatUrl = readOptionalString(reader)
                "webformatWidth" -> webformatWidth = readOptionalInt(reader)
                "webformatHeight" -> webformatHeight = readOptionalInt(reader)
                "largeImageURL" -> largeImageUrl = readOptionalString(reader)
                "imageWidth" -> imageWidth = readOptionalInt(reader)
                "imageHeight" -> imageHeight = readOptionalInt(reader)
                "user" -> user = readOptionalString(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val imageId = id?.takeIf { it > 0L }?.toString() ?: return null
        val safePreviewUrl = sanitizeAllowedPixabayUrl(previewUrl) ?: return null
        val safeWebformatUrl = sanitizeAllowedPixabayUrl(webformatUrl)
        val safeLargeImageUrl = sanitizeAllowedPixabayUrl(largeImageUrl)
        val safePageUrl = sanitizeAllowedPixabayUrl(pageUrl)

        val (widthPx, heightPx) = resolveDimensions(
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            webformatWidth = webformatWidth,
            webformatHeight = webformatHeight,
            previewWidth = previewWidth,
            previewHeight = previewHeight
        ) ?: return null

        val tags = tagsRaw
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()

        val title = tags.takeIf { it.isNotEmpty() }?.joinToString(", ")
            ?: type?.trim()?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }

        val attribution = StockImageAttribution.createSafe(
            provider = StockImageProvider.PIXABAY,
            photographerName = user,
            photographerProfileUrl = null, // Not provided directly as a URL by Pixabay /api/ JSON
            sourcePageUrl = safePageUrl
        )

        val candidate = StockImage.createValidated(
            provider = StockImageProvider.PIXABAY,
            providerImageId = imageId,
            title = title,
            previewUrl = safePreviewUrl,
            regularUrl = safeWebformatUrl,
            downloadUrl = safeLargeImageUrl,
            sourcePageUrl = safePageUrl,
            widthPx = widthPx,
            heightPx = heightPx,
            dominantColorHex = null,
            tags = tags,
            attribution = attribution,
            licenseInfo = PixabayCompliancePolicy.defaultLicenseInfo(),
            downloadTrackingToken = null
        ).getOrNull() ?: return null

        return if (PixabayCompliancePolicy.validateCompliance(candidate).isSuccess) {
            candidate
        } else {
            null
        }
    }

    private fun sanitizeAllowedPixabayUrl(rawUrl: String?): String? {
        val candidate = StockUrlValidator.sanitizeHttpsUrlOrNull(rawUrl) ?: return null
        return candidate.takeIf {
            StockUrlValidator.isAllowedHost(it, PixabayCompliancePolicy.allowedHostSuffixes)
        }
    }

    private fun resolveDimensions(
        imageWidth: Int?,
        imageHeight: Int?,
        webformatWidth: Int?,
        webformatHeight: Int?,
        previewWidth: Int?,
        previewHeight: Int?
    ): Pair<Int, Int>? {
        if (imageWidth != null && imageHeight != null && imageWidth > 0 && imageHeight > 0) {
            return imageWidth to imageHeight
        }
        if (webformatWidth != null && webformatHeight != null && webformatWidth > 0 && webformatHeight > 0) {
            return webformatWidth to webformatHeight
        }
        if (previewWidth != null && previewHeight != null && previewWidth > 0 && previewHeight > 0) {
            return previewWidth to previewHeight
        }
        return null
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
