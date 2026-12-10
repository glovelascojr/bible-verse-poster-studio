package com.catholicstudio.bibleverseposter.data.local.backup

import com.catholicstudio.bibleverseposter.domain.model.BackupAssetManifestEntry
import com.catholicstudio.bibleverseposter.domain.model.BackupDraftRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupExportException
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.BackupImportedBackgroundRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupManifest
import com.catholicstudio.bibleverseposter.domain.model.BackupPayload
import com.catholicstudio.bibleverseposter.domain.model.BackupPosterRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupPreferencesRecord
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Lossless UTF-8 JSON serializer/deserializer and SHA-256 helper for offline studio backups.
 *
 * Preserves exact verse text, whitespace, line breaks, tabs, smart quotes, em dashes,
 * Unicode characters, and diacritics without trimming or normalization.
 */
object BackupArchiveCodec {

    fun encodeManifest(manifest: BackupManifest): String {
        return try {
            val root = JSONObject().apply {
                put("backupFormatVersion", manifest.backupFormatVersion)
                put("minSupportedReaderVersion", manifest.minSupportedReaderVersion)
                put("appId", manifest.appId)
                put("appVersionName", manifest.appVersionName)
                put("appVersionCode", manifest.appVersionCode)
                put("roomSchemaVersion", manifest.roomSchemaVersion)
                put("createdAtEpochMs", manifest.createdAtEpochMs)
                put("posterCount", manifest.posterCount)
                put("draftCount", manifest.draftCount)
                put("importedBackgroundCount", manifest.importedBackgroundCount)
                put("hasPreferences", manifest.hasPreferences)
                put("dataSha256", manifest.dataSha256)
                put("dataByteLength", manifest.dataByteLength)
                put("assets", JSONArray().apply {
                    manifest.assets.forEach { asset ->
                        put(
                            JSONObject().apply {
                                put("assetId", asset.assetId)
                                put("archivePath", asset.archivePath)
                                put("mimeType", asset.mimeType)
                                put("fileFormat", asset.fileFormat)
                                put("widthPx", asset.widthPx)
                                put("heightPx", asset.heightPx)
                                put("byteLength", asset.byteLength)
                                put("sha256", asset.sha256)
                            }
                        )
                    }
                })
            }
            root.toString(2)
        } catch (t: Throwable) {
            throw BackupExportException.SerializationFailed(t)
        }
    }

    fun decodeManifest(json: String): BackupManifest {
        val root = JSONObject(json)
        val assetsArray = root.getJSONArray("assets")
        val assets = buildList(assetsArray.length()) {
            for (i in 0 until assetsArray.length()) {
                val obj = assetsArray.getJSONObject(i)
                add(
                    BackupAssetManifestEntry(
                        assetId = obj.requireStrictString("assetId"),
                        archivePath = obj.requireStrictString("archivePath"),
                        mimeType = obj.requireStrictString("mimeType"),
                        fileFormat = obj.requireStrictString("fileFormat"),
                        widthPx = obj.requireStrictInt("widthPx"),
                        heightPx = obj.requireStrictInt("heightPx"),
                        byteLength = obj.requireStrictLong("byteLength"),
                        sha256 = obj.requireStrictString("sha256")
                    )
                )
            }
        }
        return BackupManifest(
            backupFormatVersion = root.requireStrictInt("backupFormatVersion"),
            minSupportedReaderVersion = root.requireStrictInt("minSupportedReaderVersion"),
            appId = root.requireStrictString("appId"),
            appVersionName = root.requireStrictString("appVersionName"),
            appVersionCode = root.requireStrictInt("appVersionCode"),
            roomSchemaVersion = root.requireStrictInt("roomSchemaVersion"),
            createdAtEpochMs = root.requireStrictLong("createdAtEpochMs"),
            posterCount = root.requireStrictInt("posterCount"),
            draftCount = root.requireStrictInt("draftCount"),
            importedBackgroundCount = root.requireStrictInt("importedBackgroundCount"),
            hasPreferences = root.requireStrictBoolean("hasPreferences"),
            dataSha256 = root.requireStrictString("dataSha256"),
            dataByteLength = root.requireStrictLong("dataByteLength"),
            assets = assets
        )
    }

    fun encodePayload(payload: BackupPayload): String {
        return try {
            val root = JSONObject().apply {
                put("formatVersion", payload.formatVersion)
                put("createdAtEpochMs", payload.createdAtEpochMs)
                put(
                    "preferences",
                    JSONObject().apply {
                        put("themeMode", payload.preferences.themeMode)
                        put("defaultAspectRatio", payload.preferences.defaultAspectRatio)
                        put("defaultLanguage", payload.preferences.defaultLanguage)
                    }
                )
                put("importedBackgrounds", JSONArray().apply {
                    payload.importedBackgrounds.forEach { bg ->
                        put(
                            JSONObject().apply {
                                put("id", bg.id)
                                put("displayName", bg.displayName)
                                put("category", bg.category)
                                put("archivePath", bg.archivePath)
                                put("mimeType", bg.mimeType)
                                put("widthPx", bg.widthPx)
                                put("heightPx", bg.heightPx)
                                put("fileFormat", bg.fileFormat)
                                put("importedAtEpochMs", bg.importedAtEpochMs)
                                put("attribution", bg.attribution)
                                put("licenseInfo", bg.licenseInfo)
                            }
                        )
                    }
                })
                put("drafts", JSONArray().apply {
                    payload.drafts.forEach { draft ->
                        put(
                            JSONObject().apply {
                                put("id", draft.id)
                                put("verseText", draft.verseText)
                                put("reference", draft.reference)
                                put("language", draft.language)
                                put("reflection", draft.reflection)
                                put("signature", draft.signature)
                                put("createdAtEpochMs", draft.createdAtEpochMs)
                                put("updatedAtEpochMs", draft.updatedAtEpochMs)
                                put("isActive", draft.isActive)
                                putNullableString("selectedBackgroundId", draft.selectedBackgroundId)
                                putNullableString("selectedBackgroundType", draft.selectedBackgroundType)
                                put("editorStateJson", sanitizeEditorStateJson(draft.editorStateJson))
                            }
                        )
                    }
                })
                put("posters", JSONArray().apply {
                    payload.posters.forEach { poster ->
                        put(
                            JSONObject().apply {
                                put("sourcePosterId", poster.sourcePosterId)
                                put("title", poster.title)
                                put("verseText", poster.verseText)
                                put("reference", poster.reference)
                                put("language", poster.language)
                                put("reflection", poster.reflection)
                                put("signature", poster.signature)
                                put("backgroundKey", poster.backgroundKey)
                                putNullableString("backgroundType", poster.backgroundType)
                                put("layoutPreset", poster.layoutPreset)
                                put("aspectRatio", poster.aspectRatio)
                                put("editorStateJson", sanitizeEditorStateJson(poster.editorStateJson))
                                put("isFavorite", poster.isFavorite)
                                putNullableString("sourceDraftId", poster.sourceDraftId)
                                put("createdAtEpochMs", poster.createdAtEpochMs)
                                put("updatedAtEpochMs", poster.updatedAtEpochMs)
                            }
                        )
                    }
                })
            }
            root.toString()
        } catch (t: Throwable) {
            throw BackupExportException.SerializationFailed(t)
        }
    }

    fun decodePayload(json: String): BackupPayload {
        val root = JSONObject(json)
        val prefsObj = root.getJSONObject("preferences")
        val preferences = BackupPreferencesRecord(
            themeMode = prefsObj.requireStrictString("themeMode"),
            defaultAspectRatio = prefsObj.requireStrictString("defaultAspectRatio"),
            defaultLanguage = prefsObj.requireStrictString("defaultLanguage")
        )

        val bgArray = root.getJSONArray("importedBackgrounds")
        val importedBackgrounds = buildList(bgArray.length()) {
            for (i in 0 until bgArray.length()) {
                val obj = bgArray.getJSONObject(i)
                add(
                    BackupImportedBackgroundRecord(
                        id = obj.requireStrictString("id"),
                        displayName = obj.requireStrictString("displayName"),
                        category = obj.requireStrictString("category"),
                        archivePath = obj.requireStrictString("archivePath"),
                        mimeType = obj.requireStrictString("mimeType"),
                        widthPx = obj.requireStrictInt("widthPx"),
                        heightPx = obj.requireStrictInt("heightPx"),
                        fileFormat = obj.requireStrictString("fileFormat"),
                        importedAtEpochMs = obj.requireStrictLong("importedAtEpochMs"),
                        attribution = obj.requireStrictString("attribution"),
                        licenseInfo = obj.requireStrictString("licenseInfo")
                    )
                )
            }
        }

        val draftsArray = root.getJSONArray("drafts")
        val drafts = buildList(draftsArray.length()) {
            for (i in 0 until draftsArray.length()) {
                val obj = draftsArray.getJSONObject(i)
                add(
                    BackupDraftRecord(
                        id = obj.requireStrictString("id"),
                        verseText = obj.requireStrictString("verseText"),
                        reference = obj.requireStrictString("reference"),
                        language = obj.requireStrictString("language"),
                        reflection = obj.requireStrictString("reflection"),
                        signature = obj.requireStrictString("signature"),
                        createdAtEpochMs = obj.requireStrictLong("createdAtEpochMs"),
                        updatedAtEpochMs = obj.requireStrictLong("updatedAtEpochMs"),
                        isActive = obj.requireStrictBoolean("isActive"),
                        selectedBackgroundId = obj.optNullableStrictString("selectedBackgroundId"),
                        selectedBackgroundType = obj.optNullableStrictString("selectedBackgroundType"),
                        editorStateJson = obj.requireStrictString("editorStateJson")
                    )
                )
            }
        }

        val postersArray = root.getJSONArray("posters")
        val posters = buildList(postersArray.length()) {
            for (i in 0 until postersArray.length()) {
                val obj = postersArray.getJSONObject(i)
                add(
                    BackupPosterRecord(
                        sourcePosterId = obj.requireStrictLong("sourcePosterId"),
                        title = obj.requireStrictString("title"),
                        verseText = obj.requireStrictString("verseText"),
                        reference = obj.requireStrictString("reference"),
                        language = obj.requireStrictString("language"),
                        reflection = obj.requireStrictString("reflection"),
                        signature = obj.requireStrictString("signature"),
                        backgroundKey = obj.requireStrictString("backgroundKey"),
                        backgroundType = obj.optNullableStrictString("backgroundType"),
                        layoutPreset = obj.requireStrictString("layoutPreset"),
                        aspectRatio = obj.requireStrictString("aspectRatio"),
                        editorStateJson = obj.requireStrictString("editorStateJson"),
                        isFavorite = obj.requireStrictBoolean("isFavorite"),
                        sourceDraftId = obj.optNullableStrictString("sourceDraftId"),
                        createdAtEpochMs = obj.requireStrictLong("createdAtEpochMs"),
                        updatedAtEpochMs = obj.requireStrictLong("updatedAtEpochMs")
                    )
                )
            }
        }

        return BackupPayload(
            formatVersion = root.requireStrictInt("formatVersion"),
            createdAtEpochMs = root.requireStrictLong("createdAtEpochMs"),
            preferences = preferences,
            importedBackgrounds = importedBackgrounds,
            drafts = drafts,
            posters = posters
        )
    }

    fun buildUniqueArchiveAssetPath(
        assetId: String,
        extension: String,
        usedArchivePaths: MutableSet<String>
    ): String {
        val cleanStem = assetId
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .trim('_')
            .ifBlank { "imported_asset" }
            .take(80)
        val cleanExt = extension.trim().lowercase().takeIf { it in setOf("jpg", "png", "webp") } ?: "jpg"

        var candidate = "${BackupFormatSpec.IMPORTED_ASSETS_ENTRY_DIR}/$cleanStem.$cleanExt"
        if (usedArchivePaths.add(candidate)) {
            return candidate
        }
        var suffix = 2
        while (true) {
            candidate = "${BackupFormatSpec.IMPORTED_ASSETS_ENTRY_DIR}/${cleanStem}_$suffix.$cleanExt"
            if (usedArchivePaths.add(candidate)) {
                return candidate
            }
            suffix++
        }
    }

    /**
     * Preserves `editorStateJson` losslessly while ensuring no credential keys or
     * local-file stock URIs can be serialized into a portable backup.
     */
    internal fun sanitizeEditorStateJson(rawJson: String): String {
        if (rawJson.isBlank()) return rawJson
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return rawJson
        var mutated = false
        FORBIDDEN_SECRET_KEYS.forEach { key ->
            if (root.has(key)) {
                root.remove(key)
                mutated = true
            }
        }
        val stockObj = root.optJSONObject("stockBackground")
        if (stockObj != null) {
            FORBIDDEN_SECRET_KEYS.forEach { key ->
                if (stockObj.has(key)) {
                    stockObj.remove(key)
                    mutated = true
                }
            }
            STOCK_LOCAL_PATH_KEYS.forEach { key ->
                if (stockObj.has(key)) {
                    stockObj.remove(key)
                    mutated = true
                }
            }
            STOCK_URL_KEYS.forEach { urlKey ->
                if (stockObj.has(urlKey) && !stockObj.isNull(urlKey)) {
                    val value = stockObj.optString(urlKey)
                    if (!value.startsWith("https://", ignoreCase = true)) {
                        stockObj.remove(urlKey)
                        mutated = true
                    }
                }
            }
        }
        return if (mutated) root.toString() else rawJson
    }

    /**
     * Read-only audit of `editorStateJson` for validation/inspection without modifying
     * original backup content. Detects disallowed secret keys, local filesystem keys,
     * and non-HTTPS stock URLs. Throws [JSONException] if non-blank JSON is malformed.
     */
    internal fun auditEditorStateJson(rawJson: String): List<String> {
        if (rawJson.isBlank()) return emptyList()
        val root = JSONObject(rawJson)
        val findings = mutableListOf<String>()
        FORBIDDEN_SECRET_KEYS.forEach { key ->
            if (root.has(key) && !root.isNull(key)) {
                findings.add("Removed/disallowed credential field '$key' detected in editor state metadata.")
            }
        }
        val stockObj = root.optJSONObject("stockBackground")
        if (stockObj != null) {
            FORBIDDEN_SECRET_KEYS.forEach { key ->
                if (stockObj.has(key) && !stockObj.isNull(key)) {
                    findings.add("Credential field '$key' detected inside stock background metadata.")
                }
            }
            STOCK_LOCAL_PATH_KEYS.forEach { key ->
                if (stockObj.has(key) && !stockObj.isNull(key)) {
                    findings.add("Device-local path or binary key '$key' detected inside stock background metadata.")
                }
            }
            STOCK_URL_KEYS.forEach { urlKey ->
                if (stockObj.has(urlKey) && !stockObj.isNull(urlKey)) {
                    val value = stockObj.optString(urlKey, "")
                    if (value.isNotEmpty() && !com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator.isValidHttpsUrl(value)) {
                        findings.add("Non-HTTPS or unsafe stock URL for '$urlKey' detected in stock background metadata.")
                    }
                }
            }
        }
        return findings
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return formatSha256Hex(digest)
    }

    fun formatSha256Hex(digest: ByteArray): String {
        val chars = CharArray(digest.size * 2)
        val hexDigits = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            chars[i * 2] = hexDigits[v ushr 4]
            chars[i * 2 + 1] = hexDigits[v and 0x0F]
        }
        return String(chars)
    }

    private fun JSONObject.putNullableString(key: String, value: String?) {
        if (value == null) {
            put(key, JSONObject.NULL)
        } else {
            put(key, value)
        }
    }

    private fun JSONObject.requireStrictString(key: String): String {
        if (!has(key) || isNull(key)) {
            throw JSONException("Missing or null required string field '$key'.")
        }
        val value = get(key)
        if (value !is String) {
            throw JSONException("Expected string for field '$key' but got ${value::class.java.simpleName}.")
        }
        return value
    }

    private fun JSONObject.optNullableStrictString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = get(key)
        if (value !is String) {
            throw JSONException("Expected nullable string for field '$key' but got ${value::class.java.simpleName}.")
        }
        return value
    }

    private fun JSONObject.requireStrictInt(key: String): Int {
        if (!has(key) || isNull(key)) {
            throw JSONException("Missing or null required integer field '$key'.")
        }
        val value = get(key)
        if (value !is Number || value is Double || value is Float) {
            throw JSONException("Expected integer for field '$key' but got ${value::class.java.simpleName}.")
        }
        val longVal = value.toLong()
        if (longVal < Int.MIN_VALUE || longVal > Int.MAX_VALUE) {
            throw JSONException("Integer overflow for field '$key': $longVal.")
        }
        return longVal.toInt()
    }

    private fun JSONObject.requireStrictLong(key: String): Long {
        if (!has(key) || isNull(key)) {
            throw JSONException("Missing or null required long field '$key'.")
        }
        val value = get(key)
        if (value !is Number || value is Double || value is Float) {
            throw JSONException("Expected long integer for field '$key' but got ${value::class.java.simpleName}.")
        }
        return value.toLong()
    }

    private fun JSONObject.requireStrictBoolean(key: String): Boolean {
        if (!has(key) || isNull(key)) {
            throw JSONException("Missing or null required boolean field '$key'.")
        }
        val value = get(key)
        if (value !is Boolean) {
            throw JSONException("Expected boolean for field '$key' but got ${value::class.java.simpleName}.")
        }
        return value
    }

    private val FORBIDDEN_SECRET_KEYS = setOf(
        "apiKey",
        "api_key",
        "clientToken",
        "client_token",
        "accessToken",
        "access_token",
        "authorization",
        "secret",
        "secretKey"
    )

    private val STOCK_LOCAL_PATH_KEYS = setOf(
        "filePath",
        "localPath",
        "tempFilePath",
        "cachePath",
        "imageBytes",
        "bytes"
    )

    private val STOCK_URL_KEYS = setOf(
        "previewUrl",
        "regularUrl",
        "downloadUrl",
        "sourcePageUrl",
        "photographerProfileUrl",
        "licenseUrl",
        "downloadTrackingEndpoint"
    )
}
