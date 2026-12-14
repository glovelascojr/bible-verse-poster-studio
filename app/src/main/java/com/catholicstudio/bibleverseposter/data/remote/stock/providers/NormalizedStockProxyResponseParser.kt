package com.catholicstudio.bibleverseposter.data.remote.stock.providers

import com.catholicstudio.bibleverseposter.data.remote.stock.providers.unsplash.UnsplashResponseParser
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.PixabayCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.domain.stock.UnsplashCompliancePolicy
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.JsonReader
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.Buffer

/**
 * Parses normalized JSON envelopes returned by the Cloudflare Workers stock proxy while
 * re-enforcing every local provider compliance policy and HTTPS URL allowlist on the client.
 */
object NormalizedStockProxyResponseParser {

    fun isNormalizedPayload(jsonBody: String): Boolean {
        if (jsonBody.isBlank()) return false
        return runCatching {
            val buffer = Buffer().writeUtf8(jsonBody)
            JsonReader.of(buffer).use { reader ->
                if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) return@use false
                var normalizedFlag = false
                var hasItems = false
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "normalized" -> {
                            normalizedFlag = reader.peek() == JsonReader.Token.BOOLEAN &&
                                reader.nextBoolean()
                        }
                        "items" -> {
                            hasItems = reader.peek() == JsonReader.Token.BEGIN_ARRAY
                            reader.skipValue()
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                normalizedFlag && hasItems
            }
        }.getOrDefault(false)
    }

    fun parseSearchPage(
        jsonBody: String,
        expectedProvider: StockImageProvider,
        request: StockImageSearchRequest,
        utmSource: String = UnsplashResponseParser.DEFAULT_UTM_SOURCE
    ): Result<StockImageSearchPage> = runCatching {
        if (jsonBody.isBlank()) {
            throw JsonDataException("Empty normalized proxy response body.")
        }

        val cleanUtmSource = utmSource.trim().ifEmpty { UnsplashResponseParser.DEFAULT_UTM_SOURCE }
        val buffer = Buffer().writeUtf8(jsonBody)
        JsonReader.of(buffer).use { reader ->
            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                throw JsonDataException("Expected JSON object at normalized proxy root.")
            }

            var normalizedFlag = false
            var responseProviderId: String? = null
            var totalHits: Int? = null
            var totalPages: Int? = null
            var hasNextPageExplicit: Boolean? = null
            var itemsPresent = false
            val validItems = mutableListOf<StockImage>()

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "normalized" -> normalizedFlag = readOptionalBoolean(reader) == true
                    "provider" -> responseProviderId = readOptionalString(reader)
                    "totalHits" -> totalHits = readOptionalInt(reader)
                    "totalPages" -> totalPages = readOptionalInt(reader)
                    "hasNextPage" -> hasNextPageExplicit = readOptionalBoolean(reader)
                    "items" -> {
                        itemsPresent = true
                        if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<Unit>()
                        } else if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                parseNormalizedItem(
                                    reader = reader,
                                    expectedProvider = expectedProvider,
                                    utmSource = cleanUtmSource
                                )?.let { validItems.add(it) }
                            }
                            reader.endArray()
                        } else {
                            throw JsonDataException("Expected 'items' array in normalized proxy response.")
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            if (!normalizedFlag || !itemsPresent) {
                throw JsonDataException("Response is not a valid normalized stock payload.")
            }
            if (!responseProviderId.isNullOrBlank() &&
                !responseProviderId.equals(expectedProvider.id, ignoreCase = true)
            ) {
                throw JsonDataException(
                    "Proxy provider mismatch: expected ${expectedProvider.id}, got $responseProviderId."
                )
            }

            val safeTotalHits = (totalHits ?: validItems.size).coerceAtLeast(0)
            val safeTotalPages = (totalPages ?: if (safeTotalHits == 0) {
                0
            } else {
                (safeTotalHits + request.perPage - 1) / request.perPage
            }).coerceAtLeast(0)
            val hasNextPage = hasNextPageExplicit ?: (validItems.isNotEmpty() && request.page < safeTotalPages)

            StockImageSearchPage(
                provider = expectedProvider,
                query = request.normalizedQuery,
                page = request.page,
                perPage = request.perPage,
                totalHits = safeTotalHits,
                totalPages = safeTotalPages,
                hasNextPage = hasNextPage,
                items = validItems
            )
        }
    }.recoverCatching { err ->
        when (err) {
            is JsonDataException, is JsonEncodingException -> throw err
            else -> throw JsonDataException("Malformed normalized proxy JSON: ${err.message ?: "parse error"}")
        }
    }

    private fun parseNormalizedItem(
        reader: JsonReader,
        expectedProvider: StockImageProvider,
        utmSource: String
    ): StockImage? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var id: String? = null
        var itemProviderId: String? = null
        var title: String? = null
        var imageUrl: String? = null
        var thumbnailUrl: String? = null
        var regularUrl: String? = null
        var downloadUrl: String? = null
        var sourceUrl: String? = null
        var creator: String? = null
        var creatorUrl: String? = null
        var width: Int? = null
        var height: Int? = null
        var dominantColorHex: String? = null
        var tags: List<String> = emptyList()
        var licenseName: String? = null
        var licenseUrl: String? = null
        var downloadTrackingEndpoint: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "id" -> id = readOptionalString(reader)
                "provider" -> itemProviderId = readOptionalString(reader)
                "title" -> title = readOptionalString(reader)
                "imageUrl" -> imageUrl = readOptionalString(reader)
                "thumbnailUrl" -> thumbnailUrl = readOptionalString(reader)
                "regularUrl" -> regularUrl = readOptionalString(reader)
                "downloadUrl" -> downloadUrl = readOptionalString(reader)
                "sourceUrl" -> sourceUrl = readOptionalString(reader)
                "creator" -> creator = readOptionalString(reader)
                "creatorUrl" -> creatorUrl = readOptionalString(reader)
                "width" -> width = readOptionalInt(reader)
                "height" -> height = readOptionalInt(reader)
                "dominantColorHex" -> dominantColorHex = readOptionalString(reader)
                "tags" -> tags = parseTags(reader)
                "licenseName" -> licenseName = readOptionalString(reader)
                "licenseUrl" -> licenseUrl = readOptionalString(reader)
                "downloadTrackingEndpoint" -> downloadTrackingEndpoint = readOptionalString(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (!itemProviderId.isNullOrBlank() &&
            !itemProviderId.equals(expectedProvider.id, ignoreCase = true)
        ) {
            return null
        }

        val cleanId = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val safeWidth = width?.takeIf { it > 0 } ?: return null
        val safeHeight = height?.takeIf { it > 0 } ?: return null

        val policy = StockProviderCompliancePolicy.forProvider(expectedProvider)
        fun sanitizeForProvider(raw: String?): String? {
            val clean = StockUrlValidator.sanitizeHttpsUrlOrNull(raw) ?: return null
            return clean.takeIf { policy.isAssetUrlAllowed(it) }
        }

        val safePreviewUrl = sanitizeForProvider(thumbnailUrl)
            ?: sanitizeForProvider(imageUrl)
            ?: sanitizeForProvider(regularUrl)
            ?: return null
        val safeRegularUrl = sanitizeForProvider(regularUrl)
            ?: sanitizeForProvider(imageUrl)
            ?: safePreviewUrl
        val safeDownloadUrl = sanitizeForProvider(downloadUrl)

        val rawSourceUrl = sanitizeForProvider(sourceUrl)
        val finalSourceUrl = if (expectedProvider == StockImageProvider.UNSPLASH && rawSourceUrl != null) {
            appendUtmReferral(rawSourceUrl, utmSource)
        } else {
            rawSourceUrl
        }
        val rawCreatorUrl = sanitizeForProvider(creatorUrl)
        val finalCreatorUrl = if (expectedProvider == StockImageProvider.UNSPLASH && rawCreatorUrl != null) {
            appendUtmReferral(rawCreatorUrl, utmSource)
        } else {
            rawCreatorUrl
        }

        val finalTrackingEndpoint = if (expectedProvider == StockImageProvider.UNSPLASH) {
            sanitizeForProvider(downloadTrackingEndpoint)?.takeIf { url ->
                val host = url.toHttpUrlOrNull()?.host?.lowercase()
                host == "api.unsplash.com"
            } ?: return null
        } else {
            null
        }

        val safeLicenseInfo = when (expectedProvider) {
            StockImageProvider.PIXABAY -> PixabayCompliancePolicy.defaultLicenseInfo()
            StockImageProvider.UNSPLASH -> UnsplashCompliancePolicy.defaultLicenseInfo()
            StockImageProvider.OPENVERSE -> OpenverseCompliancePolicy.resolveLicenseInfoFromStoredLabel(
                storedLicenseName = licenseName,
                storedLicenseUrl = licenseUrl
            )
        }

        val baseAttribution = StockImageAttribution.createSafe(
            provider = expectedProvider,
            photographerName = creator,
            photographerProfileUrl = finalCreatorUrl,
            sourcePageUrl = finalSourceUrl
        )
        val finalAttribution = if (expectedProvider == StockImageProvider.OPENVERSE) {
            baseAttribution.copy(
                requiredCreditText = OpenverseCompliancePolicy.formatAttributionWithLicense(
                    attribution = baseAttribution,
                    licenseName = safeLicenseInfo.licenseName
                )
            )
        } else {
            baseAttribution
        }

        val candidate = StockImage.createValidated(
            provider = expectedProvider,
            providerImageId = cleanId,
            title = title,
            previewUrl = safePreviewUrl,
            regularUrl = safeRegularUrl,
            downloadUrl = safeDownloadUrl,
            sourcePageUrl = finalSourceUrl,
            widthPx = safeWidth,
            heightPx = safeHeight,
            dominantColorHex = dominantColorHex,
            tags = tags,
            attribution = finalAttribution,
            licenseInfo = safeLicenseInfo,
            downloadTrackingToken = finalTrackingEndpoint
        ).getOrNull() ?: return null

        return candidate.takeIf { policy.validateCompliance(it).isSuccess }
    }

    private fun appendUtmReferral(validUnsplashUrl: String, utmSource: String): String {
        val parsed = validUnsplashUrl.toHttpUrlOrNull() ?: return validUnsplashUrl
        val builder = parsed.newBuilder()
        if (parsed.queryParameter("utm_source") == null) {
            builder.addQueryParameter("utm_source", utmSource)
        }
        if (parsed.queryParameter("utm_medium") == null) {
            builder.addQueryParameter("utm_medium", UnsplashResponseParser.UTM_MEDIUM_REFERRAL)
        }
        return builder.build().toString()
    }

    private fun parseTags(reader: JsonReader): List<String> {
        if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) {
            reader.skipValue()
            return emptyList()
        }
        val list = mutableListOf<String>()
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() == JsonReader.Token.STRING) {
                reader.nextString().trim().takeIf { it.isNotEmpty() }?.let { list.add(it) }
            } else {
                reader.skipValue()
            }
        }
        reader.endArray()
        return list.distinct()
    }

    private fun readOptionalString(reader: JsonReader): String? = when (reader.peek()) {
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

    private fun readOptionalInt(reader: JsonReader): Int? = when (reader.peek()) {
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

    private fun readOptionalBoolean(reader: JsonReader): Boolean? = when (reader.peek()) {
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
