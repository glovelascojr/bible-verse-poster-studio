package com.catholicstudio.bibleverseposter.data.remote.stock.providers.unsplash

import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.domain.stock.UnsplashCompliancePolicy
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.JsonReader
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.Buffer

/**
 * Parses official Unsplash `/search/photos` JSON responses safely into [StockImageSearchPage].
 * Enforces HTTPS and Unsplash host allowlists, preserves `links.download_location` strictly
 * separate from `urls.*` CDN image URLs, attaches required UTM referral parameters to
 * Unsplash links, and degrades missing optional metadata gracefully without inventing URLs.
 */
object UnsplashResponseParser {

    const val DEFAULT_UTM_SOURCE = "bible_verse_poster_studio"
    const val UTM_MEDIUM_REFERRAL = "referral"

    fun parseSearchPage(
        jsonBody: String,
        request: StockImageSearchRequest,
        utmSource: String = DEFAULT_UTM_SOURCE
    ): Result<StockImageSearchPage> = runCatching {
        if (jsonBody.isBlank()) {
            throw JsonDataException("Empty Unsplash response body.")
        }

        val cleanUtmSource = utmSource.trim().ifEmpty { DEFAULT_UTM_SOURCE }
        val buffer = Buffer().writeUtf8(jsonBody)
        JsonReader.of(buffer).use { reader ->
            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                throw JsonDataException("Expected JSON object at Unsplash response root.")
            }

            var totalHits: Int? = null
            var totalPages: Int? = null
            var resultsPresent = false
            val validImages = mutableListOf<StockImage>()

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "total" -> totalHits = readOptionalInt(reader)
                    "total_pages" -> totalPages = readOptionalInt(reader)
                    "results" -> {
                        resultsPresent = true
                        if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<Unit>()
                        } else if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                parsePhoto(reader, cleanUtmSource)?.let { validImages.add(it) }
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
                throw JsonDataException("Trailing unexpected JSON content in Unsplash response.")
            }
            if (!resultsPresent) {
                throw JsonDataException("Missing required 'results' array in Unsplash response.")
            }

            val safeTotalHits = (totalHits ?: validImages.size).coerceAtLeast(0)
            val safeTotalPages = (totalPages ?: if (safeTotalHits == 0) {
                0
            } else {
                (safeTotalHits + request.perPage - 1) / request.perPage
            }).coerceAtLeast(0)

            val hasNextPage = validImages.isNotEmpty() && request.page < safeTotalPages

            StockImageSearchPage(
                provider = StockImageProvider.UNSPLASH,
                query = request.normalizedQuery,
                page = request.page,
                perPage = request.perPage,
                totalHits = safeTotalHits,
                totalPages = safeTotalPages,
                hasNextPage = hasNextPage,
                items = validImages
            )
        }
    }.recoverCatching { err ->
        when (err) {
            is JsonDataException, is JsonEncodingException -> throw err
            else -> throw JsonDataException("Malformed Unsplash JSON payload: ${err.message ?: "parse error"}")
        }
    }

    private fun parsePhoto(
        reader: JsonReader,
        utmSource: String
    ): StockImage? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var id: String? = null
        var width: Int? = null
        var height: Int? = null
        var colorHex: String? = null
        var description: String? = null
        var altDescription: String? = null
        var urls: UnsplashUrls? = null
        var links: UnsplashLinks? = null
        var user: UnsplashUser? = null
        var tags: List<String> = emptyList()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "id" -> id = readOptionalString(reader)
                "width" -> width = readOptionalInt(reader)
                "height" -> height = readOptionalInt(reader)
                "color" -> colorHex = readOptionalString(reader)
                "description" -> description = readOptionalString(reader)
                "alt_description" -> altDescription = readOptionalString(reader)
                "urls" -> urls = parseUrlsObject(reader)
                "links" -> links = parseLinksObject(reader)
                "user" -> user = parseUserObject(reader)
                "tags" -> tags = parseTagsArray(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val photoId = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val photoWidth = width?.takeIf { it > 0 } ?: return null
        val photoHeight = height?.takeIf { it > 0 } ?: return null
        val safeUrls = urls ?: return null
        val safeLinks = links ?: return null

        // Unsplash requires hotlinking photo.urls.* CDN URLs
        val safePreviewUrl = listOfNotNull(
            safeUrls.small,
            safeUrls.thumb,
            safeUrls.regular
        ).firstOrNull() ?: return null

        val safeRegularUrl = listOfNotNull(
            safeUrls.regular,
            safeUrls.small,
            safeUrls.full
        ).firstOrNull()

        val safeDownloadUrl = listOfNotNull(
            safeUrls.full,
            safeUrls.regular,
            safeUrls.raw
        ).firstOrNull()

        // Critical: Use links.download_location exclusively for tracking, never links.download or urls.*
        val trackingEndpoint = safeLinks.downloadLocation ?: return null

        val safeSourcePageUrl = safeLinks.html?.let { appendUtmReferral(it, utmSource) }
        val safeProfileUrl = user?.profileHtmlUrl?.let { appendUtmReferral(it, utmSource) }
        val photographerName = user?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: user?.username?.trim()?.takeIf { it.isNotEmpty() }

        val title = description?.trim()?.takeIf { it.isNotEmpty() }
            ?: altDescription?.trim()?.takeIf { it.isNotEmpty() }

        val attribution = StockImageAttribution.createSafe(
            provider = StockImageProvider.UNSPLASH,
            photographerName = photographerName,
            photographerProfileUrl = safeProfileUrl,
            sourcePageUrl = safeSourcePageUrl
        )

        val candidate = StockImage.createValidated(
            provider = StockImageProvider.UNSPLASH,
            providerImageId = photoId,
            title = title,
            previewUrl = safePreviewUrl,
            regularUrl = safeRegularUrl,
            downloadUrl = safeDownloadUrl,
            sourcePageUrl = safeSourcePageUrl,
            widthPx = photoWidth,
            heightPx = photoHeight,
            dominantColorHex = colorHex,
            tags = tags,
            attribution = attribution,
            licenseInfo = UnsplashCompliancePolicy.defaultLicenseInfo(),
            downloadTrackingToken = trackingEndpoint
        ).getOrNull() ?: return null

        return if (UnsplashCompliancePolicy.validateCompliance(candidate).isSuccess) {
            candidate
        } else {
            null
        }
    }

    private data class UnsplashUrls(
        val raw: String?,
        val full: String?,
        val regular: String?,
        val small: String?,
        val thumb: String?
    )

    private data class UnsplashLinks(
        val html: String?,
        val downloadLocation: String?
    )

    private data class UnsplashUser(
        val name: String?,
        val username: String?,
        val profileHtmlUrl: String?
    )

    private fun parseUrlsObject(reader: JsonReader): UnsplashUrls? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var raw: String? = null
        var full: String? = null
        var regular: String? = null
        var small: String? = null
        var thumb: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "raw" -> raw = sanitizeAllowedUnsplashUrl(readOptionalString(reader))
                "full" -> full = sanitizeAllowedUnsplashUrl(readOptionalString(reader))
                "regular" -> regular = sanitizeAllowedUnsplashUrl(readOptionalString(reader))
                "small" -> small = sanitizeAllowedUnsplashUrl(readOptionalString(reader))
                "thumb" -> thumb = sanitizeAllowedUnsplashUrl(readOptionalString(reader))
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        return UnsplashUrls(
            raw = raw,
            full = full,
            regular = regular,
            small = small,
            thumb = thumb
        )
    }

    private fun parseLinksObject(reader: JsonReader): UnsplashLinks? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var html: String? = null
        var downloadLocation: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "html" -> html = sanitizeAllowedUnsplashUrl(readOptionalString(reader))
                "download_location" -> downloadLocation = sanitizeAllowedUnsplashUrl(readOptionalString(reader))
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        return UnsplashLinks(
            html = html,
            downloadLocation = downloadLocation
        )
    }

    private fun parseUserObject(reader: JsonReader): UnsplashUser? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var name: String? = null
        var username: String? = null
        var profileHtmlUrl: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "name" -> name = readOptionalString(reader)
                "username" -> username = readOptionalString(reader)
                "links" -> {
                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "html" -> profileHtmlUrl = sanitizeAllowedUnsplashUrl(readOptionalString(reader))
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    } else {
                        reader.skipValue()
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        return UnsplashUser(
            name = name,
            username = username,
            profileHtmlUrl = profileHtmlUrl
        )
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
                    var title: String? = null
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "title" -> title = readOptionalString(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    title?.trim()?.takeIf { it.isNotEmpty() }?.let { tags.add(it) }
                }
                else -> reader.skipValue()
            }
        }
        reader.endArray()
        return tags
    }

    private fun appendUtmReferral(validUnsplashUrl: String, utmSource: String): String {
        val parsed = validUnsplashUrl.toHttpUrlOrNull() ?: return validUnsplashUrl
        val builder = parsed.newBuilder()
        if (parsed.queryParameter("utm_source") == null) {
            builder.addQueryParameter("utm_source", utmSource)
        }
        if (parsed.queryParameter("utm_medium") == null) {
            builder.addQueryParameter("utm_medium", UTM_MEDIUM_REFERRAL)
        }
        return builder.build().toString()
    }

    private fun sanitizeAllowedUnsplashUrl(rawUrl: String?): String? {
        val candidate = StockUrlValidator.sanitizeHttpsUrlOrNull(rawUrl) ?: return null
        return candidate.takeIf {
            StockUrlValidator.isAllowedHost(it, UnsplashCompliancePolicy.allowedHostSuffixes)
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
}
