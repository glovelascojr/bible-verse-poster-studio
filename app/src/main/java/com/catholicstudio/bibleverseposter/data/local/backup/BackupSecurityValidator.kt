package com.catholicstudio.bibleverseposter.data.local.backup

import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.BackupAppCompatibility
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.BackupManifest
import com.catholicstudio.bibleverseposter.domain.model.BackupPayload
import com.catholicstudio.bibleverseposter.domain.model.BackupSecurityBounds
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import org.json.JSONException
import java.io.File
import java.util.Locale

internal object BackupSecurityValidator {

    private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")
    private val SAFE_ASSET_FILENAME_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,120}\\.(jpg|jpeg|png|webp)$")
    private val BUILT_IN_IDS: Set<String> by lazy {
        BuiltInBackgroundCatalog.all.mapTo(hashSetOf()) { it.id }
    }

    sealed interface EntryValidationResult {
        data class AllowedManifest(val targetFile: File) : EntryValidationResult
        data class AllowedData(val targetFile: File) : EntryValidationResult
        data class AllowedAsset(val targetFile: File, val normalizedEntryName: String) : EntryValidationResult
        data class Rejected(val reason: String) : EntryValidationResult
    }

    data class ManifestValidationResult(
        val compatibility: BackupAppCompatibility,
        val isUnsupportedVersion: Boolean,
        val errors: List<String>,
        val warnings: List<String>
    )

    data class PayloadValidationResult(
        val errors: List<String>,
        val warnings: List<String>
    )

    fun validateArchiveEntryName(
        entryName: String,
        stagingDir: File
    ): EntryValidationResult {
        if (entryName.isBlank()) {
            return EntryValidationResult.Rejected("Archive contains an empty entry name.")
        }
        if (entryName.indexOf('\u0000') >= 0) {
            return EntryValidationResult.Rejected("Archive entry contains an illegal null byte.")
        }
        if (entryName.endsWith("/") || entryName.endsWith("\\")) {
            return EntryValidationResult.Rejected("Archive contains unexpected directory entry '$entryName'.")
        }
        if (entryName.startsWith("/") || entryName.startsWith("\\") || entryName.contains("\\") || entryName.contains(":")) {
            return EntryValidationResult.Rejected("Archive entry '$entryName' uses a disallowed absolute or platform path.")
        }
        val segments = entryName.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
            return EntryValidationResult.Rejected("Archive entry '$entryName' contains unsafe path traversal segments.")
        }

        val kind = when {
            entryName == BackupFormatSpec.MANIFEST_ENTRY_NAME -> "MANIFEST"
            entryName == BackupFormatSpec.DATA_ENTRY_NAME -> "DATA"
            segments.size == 3 &&
                segments[0] == "assets" &&
                segments[1] == "imported_backgrounds" &&
                SAFE_ASSET_FILENAME_REGEX.matches(segments[2].lowercase(Locale.ROOT)) -> "ASSET"
            else -> return EntryValidationResult.Rejected(
                "Archive contains unexpected entry '$entryName' outside allowed backup layout."
            )
        }

        val baseCanonical = runCatching { stagingDir.canonicalFile }.getOrNull()
            ?: return EntryValidationResult.Rejected("Unable to resolve staging root directory.")
        val targetCanonical = runCatching { File(baseCanonical, entryName).canonicalFile }.getOrNull()
            ?: return EntryValidationResult.Rejected("Unable to resolve staging target for '$entryName'.")

        val basePrefix = baseCanonical.path.let { path ->
            if (path.endsWith(File.separator)) path else path + File.separator
        }
        if (!targetCanonical.path.startsWith(basePrefix)) {
            return EntryValidationResult.Rejected("Archive entry '$entryName' escapes staging directory bounds.")
        }

        return when (kind) {
            "MANIFEST" -> EntryValidationResult.AllowedManifest(targetCanonical)
            "DATA" -> EntryValidationResult.AllowedData(targetCanonical)
            else -> EntryValidationResult.AllowedAsset(targetCanonical, entryName)
        }
    }

    fun validateManifest(
        manifest: BackupManifest,
        bounds: BackupSecurityBounds
    ): ManifestValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (manifest.appId != BackupFormatSpec.APP_ID) {
            errors.add(
                "Backup belongs to a different application ('${manifest.appId}') and cannot be restored into Bible Verse Poster Studio."
            )
            return ManifestValidationResult(
                compatibility = BackupAppCompatibility.INCOMPATIBLE_APP_ID,
                isUnsupportedVersion = false,
                errors = errors,
                warnings = warnings
            )
        }

        val isUnsupportedFuture = manifest.backupFormatVersion > BackupFormatSpec.CURRENT_FORMAT_VERSION ||
            manifest.minSupportedReaderVersion > BackupFormatSpec.CURRENT_FORMAT_VERSION ||
            manifest.roomSchemaVersion > BackupFormatSpec.ROOM_SCHEMA_VERSION

        val isUnsupportedOld = manifest.backupFormatVersion <= 0 ||
            manifest.minSupportedReaderVersion <= 0 ||
            manifest.roomSchemaVersion <= 0

        if (isUnsupportedFuture) {
            errors.add(
                "This backup uses format version ${manifest.backupFormatVersion} (schema v${manifest.roomSchemaVersion}), which is newer than this app supports (v${BackupFormatSpec.CURRENT_FORMAT_VERSION}, schema v${BackupFormatSpec.ROOM_SCHEMA_VERSION})."
            )
            return ManifestValidationResult(
                compatibility = BackupAppCompatibility.UNSUPPORTED_FUTURE_FORMAT,
                isUnsupportedVersion = true,
                errors = errors,
                warnings = warnings
            )
        }

        if (isUnsupportedOld) {
            errors.add(
                "Backup format version ${manifest.backupFormatVersion} / schema v${manifest.roomSchemaVersion} is unsupported."
            )
            return ManifestValidationResult(
                compatibility = BackupAppCompatibility.UNSUPPORTED_OLD_FORMAT,
                isUnsupportedVersion = true,
                errors = errors,
                warnings = warnings
            )
        }

        if (manifest.createdAtEpochMs < 0L) {
            errors.add("Manifest creation timestamp is negative.")
        }
        if (manifest.posterCount < 0 || manifest.draftCount < 0 || manifest.importedBackgroundCount < 0) {
            errors.add("Manifest contains negative item counts.")
        }
        if (manifest.dataByteLength <= 0L || manifest.dataByteLength > bounds.maxDataJsonBytes) {
            errors.add("Manifest declares an invalid backup_data.json byte length (${manifest.dataByteLength}).")
        }
        if (!SHA256_HEX_REGEX.matches(manifest.dataSha256)) {
            errors.add("Manifest dataSha256 is not a valid 64-character SHA-256 digest.")
        }
        if (manifest.assets.size != manifest.importedBackgroundCount) {
            errors.add(
                "Manifest asset list count (${manifest.assets.size}) does not match importedBackgroundCount (${manifest.importedBackgroundCount})."
            )
        }

        val seenAssetIds = hashSetOf<String>()
        val seenAssetPaths = hashSetOf<String>()
        manifest.assets.forEach { asset ->
            if (asset.assetId.isBlank()) {
                errors.add("Manifest declares an asset with a blank assetId.")
            } else if (!seenAssetIds.add(asset.assetId)) {
                errors.add("Manifest declares duplicate assetId '${asset.assetId}'.")
            }

            if (asset.archivePath.isBlank()) {
                errors.add("Manifest asset '${asset.assetId}' has a blank archivePath.")
            } else if (!seenAssetPaths.add(asset.archivePath)) {
                errors.add("Manifest declares duplicate asset archivePath '${asset.archivePath}'.")
            }

            if (asset.byteLength <= 0L || asset.byteLength > bounds.maxSingleAssetBytes) {
                errors.add("Manifest asset '${asset.assetId}' has invalid byteLength (${asset.byteLength}).")
            }
            if (!SHA256_HEX_REGEX.matches(asset.sha256)) {
                errors.add("Manifest asset '${asset.assetId}' has an invalid SHA-256 digest format.")
            }
            if (asset.mimeType !in ImportedBackgroundStorageManager.ALLOWED_MIME_TYPES) {
                errors.add("Manifest asset '${asset.assetId}' has unsupported MIME type '${asset.mimeType}'.")
            }
            if (asset.widthPx < BackupFormatSpec.MIN_ASSET_DIMENSION_PX ||
                asset.heightPx < BackupFormatSpec.MIN_ASSET_DIMENSION_PX ||
                asset.widthPx > BackupFormatSpec.MAX_ASSET_DIMENSION_PX ||
                asset.heightPx > BackupFormatSpec.MAX_ASSET_DIMENSION_PX
            ) {
                errors.add(
                    "Manifest asset '${asset.assetId}' declares out-of-range dimensions ${asset.widthPx}x${asset.heightPx}."
                )
            }
        }

        return ManifestValidationResult(
            compatibility = BackupAppCompatibility.COMPATIBLE,
            isUnsupportedVersion = false,
            errors = errors,
            warnings = warnings
        )
    }

    fun validatePayloadAndCrossReferences(
        manifest: BackupManifest,
        payload: BackupPayload
    ): PayloadValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (payload.formatVersion != manifest.backupFormatVersion) {
            errors.add(
                "Payload format version (${payload.formatVersion}) does not match manifest (${manifest.backupFormatVersion})."
            )
        }
        if (payload.posters.size != manifest.posterCount) {
            errors.add(
                "Poster count (${payload.posters.size}) does not match manifest count (${manifest.posterCount})."
            )
        }
        if (payload.drafts.size != manifest.draftCount) {
            errors.add(
                "Draft count (${payload.drafts.size}) does not match manifest count (${manifest.draftCount})."
            )
        }
        if (payload.importedBackgrounds.size != manifest.importedBackgroundCount) {
            errors.add(
                "Imported background count (${payload.importedBackgrounds.size}) does not match manifest count (${manifest.importedBackgroundCount})."
            )
        }

        // Validate imported background records against manifest assets
        val manifestAssetsById = manifest.assets.associateBy { it.assetId }
        val seenBgIds = hashSetOf<String>()
        val seenBgPaths = hashSetOf<String>()
        payload.importedBackgrounds.forEach { bg ->
            if (bg.id.isBlank()) {
                errors.add("Imported background record has a blank ID.")
            } else if (!seenBgIds.add(bg.id)) {
                errors.add("Duplicate imported background ID '${bg.id}' found in backup_data.json.")
            }
            if (bg.archivePath.isBlank()) {
                errors.add("Imported background '${bg.id}' has a blank archivePath.")
            } else if (!seenBgPaths.add(bg.archivePath)) {
                errors.add("Duplicate imported background archivePath '${bg.archivePath}' in backup_data.json.")
            }

            val manifestAsset = manifestAssetsById[bg.id]
            if (manifestAsset == null) {
                errors.add("Imported background '${bg.id}' is missing a matching entry in manifest.json.")
            } else {
                if (manifestAsset.archivePath != bg.archivePath) {
                    errors.add(
                        "Imported background '${bg.id}' archivePath '${bg.archivePath}' mismatches manifest '${manifestAsset.archivePath}'."
                    )
                }
                if (manifestAsset.widthPx != bg.widthPx || manifestAsset.heightPx != bg.heightPx) {
                    errors.add(
                        "Imported background '${bg.id}' dimensions mismatch manifest metadata."
                    )
                }
                if (manifestAsset.mimeType != bg.mimeType) {
                    errors.add(
                        "Imported background '${bg.id}' MIME type '${bg.mimeType}' mismatches manifest '${manifestAsset.mimeType}'."
                    )
                }
            }
        }

        // Validate preferences (invalid stored values are flagged as warnings, non-fatal)
        if (AppThemeMode.entries.none { it.name == payload.preferences.themeMode }) {
            warnings.add("Unrecognized theme mode '${payload.preferences.themeMode}'; default theme will apply if restored.")
        }
        if (AspectRatioPreset.entries.none { it.name == payload.preferences.defaultAspectRatio }) {
            warnings.add("Unrecognized default aspect ratio '${payload.preferences.defaultAspectRatio}'; 4:5 Portrait will apply if restored.")
        }
        if (payload.preferences.defaultLanguage !in PosterDraft.SUPPORTED_LANGUAGES) {
            warnings.add("Unrecognized default language '${payload.preferences.defaultLanguage}'; English fallback will apply if restored.")
        }

        // Validate drafts (read-only: never trims or mutates verse/reference/reflection/signature)
        val seenDraftIds = hashSetOf<String>()
        var activeDraftCount = 0
        payload.drafts.forEach { draft ->
            if (draft.id.isBlank()) {
                errors.add("Draft record has a blank ID.")
            } else if (!seenDraftIds.add(draft.id)) {
                errors.add("Duplicate draft ID '${draft.id}' found in backup_data.json.")
            }
            if (draft.isActive) {
                activeDraftCount++
            }
            if (draft.language !in PosterDraft.SUPPORTED_LANGUAGES) {
                warnings.add("Draft '${draft.id}' uses unrecognized language '${draft.language}'.")
            }

            validateBackgroundReference(
                ownerLabel = "Draft '${draft.id}'",
                backgroundTypeRaw = draft.selectedBackgroundType,
                backgroundId = draft.selectedBackgroundId,
                validImportedIds = seenBgIds,
                errors = errors,
                warnings = warnings
            )

            validateEditorStateJson(
                ownerLabel = "Draft '${draft.id}'",
                rawJson = draft.editorStateJson,
                errors = errors,
                warnings = warnings
            )
        }
        if (activeDraftCount > 1) {
            warnings.add("Backup contains $activeDraftCount active drafts; only one active draft is expected.")
        }

        // Validate saved posters (read-only)
        val seenSourcePosterIds = hashSetOf<Long>()
        payload.posters.forEach { poster ->
            if (poster.sourcePosterId < 0L) {
                errors.add("Poster '${poster.title}' has negative sourcePosterId (${poster.sourcePosterId}).")
            } else if (poster.sourcePosterId > 0L && !seenSourcePosterIds.add(poster.sourcePosterId)) {
                errors.add("Duplicate poster sourcePosterId (${poster.sourcePosterId}) found in backup_data.json.")
            }

            if (poster.language !in PosterDraft.SUPPORTED_LANGUAGES) {
                warnings.add("Poster '${poster.title.ifBlank { "#${poster.sourcePosterId}" }}' uses unrecognized language '${poster.language}'.")
            }
            if (AspectRatioPreset.entries.none { it.name == poster.aspectRatio }) {
                warnings.add("Poster '${poster.title.ifBlank { "#${poster.sourcePosterId}" }}' has unrecognized aspectRatio '${poster.aspectRatio}'.")
            }
            if (EditorLayoutPreset.entries.none { it.name == poster.layoutPreset }) {
                warnings.add("Poster '${poster.title.ifBlank { "#${poster.sourcePosterId}" }}' has unrecognized layoutPreset '${poster.layoutPreset}'.")
            }

            validateBackgroundReference(
                ownerLabel = "Poster '${poster.title.ifBlank { "#${poster.sourcePosterId}" }}'",
                backgroundTypeRaw = poster.backgroundType,
                backgroundId = poster.backgroundKey,
                validImportedIds = seenBgIds,
                errors = errors,
                warnings = warnings
            )

            validateEditorStateJson(
                ownerLabel = "Poster '${poster.title.ifBlank { "#${poster.sourcePosterId}" }}'",
                rawJson = poster.editorStateJson,
                errors = errors,
                warnings = warnings
            )
        }

        return PayloadValidationResult(
            errors = errors,
            warnings = warnings
        )
    }

    private fun validateBackgroundReference(
        ownerLabel: String,
        backgroundTypeRaw: String?,
        backgroundId: String?,
        validImportedIds: Set<String>,
        errors: MutableList<String>,
        warnings: MutableList<String>
    ) {
        if (backgroundTypeRaw == null) {
            if (!backgroundId.isNullOrBlank() && backgroundId !in BUILT_IN_IDS) {
                warnings.add("$ownerLabel references background '$backgroundId' without an explicit backgroundType.")
            }
            return
        }
        val bgType = BackgroundSourceType.fromStoredValue(backgroundTypeRaw)
        if (bgType == null) {
            warnings.add("$ownerLabel references unrecognized backgroundType '$backgroundTypeRaw'.")
            return
        }
        when (bgType) {
            BackgroundSourceType.IMPORTED -> {
                if (backgroundId.isNullOrBlank() || backgroundId !in validImportedIds) {
                    errors.add(
                        "$ownerLabel references imported background '$backgroundId' which is missing from this backup."
                    )
                }
            }
            BackgroundSourceType.BUILT_IN -> {
                if (!backgroundId.isNullOrBlank() && backgroundId !in BUILT_IN_IDS) {
                    warnings.add(
                        "$ownerLabel references unknown built-in background '$backgroundId'."
                    )
                }
            }
            BackgroundSourceType.STOCK -> {
                if (backgroundId.isNullOrBlank()) {
                    warnings.add("$ownerLabel uses STOCK background type with a blank ID.")
                }
            }
        }
    }

    private fun validateEditorStateJson(
        ownerLabel: String,
        rawJson: String,
        errors: MutableList<String>,
        warnings: MutableList<String>
    ) {
        if (rawJson.isBlank()) return
        try {
            val auditFindings = BackupArchiveCodec.auditEditorStateJson(rawJson)
            auditFindings.forEach { finding ->
                warnings.add("$ownerLabel: $finding")
            }
        } catch (je: JSONException) {
            errors.add("$ownerLabel contains malformed editorStateJson: ${je.message ?: "invalid JSON"}.")
        }
    }
}
