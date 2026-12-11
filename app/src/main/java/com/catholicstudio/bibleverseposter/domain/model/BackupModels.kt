package com.catholicstudio.bibleverseposter.domain.model

/**
 * Versioned manifest written as `manifest.json` inside offline studio backup archives.
 *
 * Designed for streaming pre-restore inspection and SHA-256 verification without loading
 * the entire archive or any binary image payload into memory.
 */
data class BackupManifest(
    val backupFormatVersion: Int = BackupFormatSpec.CURRENT_FORMAT_VERSION,
    val minSupportedReaderVersion: Int = BackupFormatSpec.MIN_SUPPORTED_READER_VERSION,
    val appId: String = BackupFormatSpec.APP_ID,
    val appVersionName: String,
    val appVersionCode: Int,
    val roomSchemaVersion: Int = BackupFormatSpec.ROOM_SCHEMA_VERSION,
    val createdAtEpochMs: Long,
    val posterCount: Int,
    val draftCount: Int,
    val importedBackgroundCount: Int,
    val hasPreferences: Boolean,
    val dataSha256: String,
    val dataByteLength: Long,
    val assets: List<BackupAssetManifestEntry>
)

data class BackupAssetManifestEntry(
    val assetId: String,
    val archivePath: String,
    val mimeType: String,
    val fileFormat: String,
    val widthPx: Int,
    val heightPx: Int,
    val byteLength: Long,
    val sha256: String
)

/**
 * Root portable dataset written to `backup_data.json` inside the backup archive.
 * Stores verbatim Scripture strings, editor configurations, validated preferences,
 * and portable archive-relative asset references (never device-local paths or URIs).
 */
data class BackupPayload(
    val formatVersion: Int = BackupFormatSpec.CURRENT_FORMAT_VERSION,
    val createdAtEpochMs: Long,
    val preferences: BackupPreferencesRecord,
    val importedBackgrounds: List<BackupImportedBackgroundRecord>,
    val drafts: List<BackupDraftRecord>,
    val posters: List<BackupPosterRecord>
)

data class BackupPreferencesRecord(
    val themeMode: String,
    val defaultAspectRatio: String,
    val defaultLanguage: String
)

data class BackupImportedBackgroundRecord(
    val id: String,
    val displayName: String,
    val category: String,
    val archivePath: String,
    val mimeType: String,
    val widthPx: Int,
    val heightPx: Int,
    val fileFormat: String,
    val importedAtEpochMs: Long,
    val attribution: String,
    val licenseInfo: String
)

data class BackupDraftRecord(
    val id: String,
    val verseText: String,
    val reference: String,
    val language: String,
    val reflection: String,
    val signature: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val isActive: Boolean,
    val selectedBackgroundId: String?,
    val selectedBackgroundType: String?,
    val editorStateJson: String
)

data class BackupPosterRecord(
    val sourcePosterId: Long,
    val title: String,
    val verseText: String,
    val reference: String,
    val language: String,
    val reflection: String,
    val signature: String,
    val backgroundKey: String,
    val backgroundType: String?,
    val layoutPreset: String,
    val aspectRatio: String,
    val editorStateJson: String,
    val isFavorite: Boolean,
    val sourceDraftId: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

enum class BackupExportStage {
    COLLECTING_DATA,
    VALIDATING_ASSETS,
    SERIALIZING_DATA,
    WRITING_ARCHIVE,
    VERIFYING_OUTPUT,
    COMPLETED
}

data class BackupExportProgress(
    val stage: BackupExportStage,
    val processedAssets: Int = 0,
    val totalAssets: Int = 0,
    val message: String = ""
)

data class BackupExportResult(
    val manifest: BackupManifest,
    val archiveByteCount: Long,
    val destinationUri: String
)

data class BackupLocalSummary(
    val posterCount: Int = 0,
    val draftCount: Int = 0,
    val importedBackgroundCount: Int = 0,
    val backupFormatVersion: Int = BackupFormatSpec.CURRENT_FORMAT_VERSION
)

sealed class BackupExportException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {

    class NullDestinationUri :
        BackupExportException("No backup destination was selected.")

    class DestinationOpenFailed(cause: Throwable? = null) :
        BackupExportException("Unable to open the selected backup destination for writing.", cause)

    class MissingImportedAsset(val assetId: String, val missingPath: String) :
        BackupExportException("Imported background image for \"$assetId\" is missing from local storage.")

    class CorruptImportedAsset(val assetId: String, reason: String) :
        BackupExportException("Imported background \"$assetId\" is invalid or corrupted: $reason")

    class InsufficientStorageOrWriteError(cause: Throwable? = null) :
        BackupExportException(
            "Unable to finish writing the backup archive. Check available device storage and permissions.",
            cause
        )

    class IntegrityVerificationFailed(reason: String) :
        BackupExportException("Backup archive integrity verification failed: $reason")

    class SerializationFailed(cause: Throwable? = null) :
        BackupExportException("Unable to serialize studio backup metadata.", cause)
}

object BackupFormatSpec {
    const val CURRENT_FORMAT_VERSION = 1
    const val MIN_SUPPORTED_READER_VERSION = 1
    const val APP_ID = "com.catholicstudio.bibleverseposter"
    const val ROOM_SCHEMA_VERSION = 5
    const val MANIFEST_ENTRY_NAME = "manifest.json"
    const val DATA_ENTRY_NAME = "backup_data.json"
    const val IMPORTED_ASSETS_ENTRY_DIR = "assets/imported_backgrounds"
    const val BACKUP_MIME_TYPE = "application/zip"
    const val STREAM_BUFFER_BYTES = 32 * 1024
    const val MAX_IMPORTED_ASSET_BYTES = 20L * 1024L * 1024L
    const val MIN_ASSET_DIMENSION_PX = 64
    const val MAX_ASSET_DIMENSION_PX = 8192
}

data class BackupSecurityBounds(
    val maxArchiveBytes: Long = DEFAULT_MAX_ARCHIVE_BYTES,
    val maxDecompressedTotalBytes: Long = DEFAULT_MAX_DECOMPRESSED_TOTAL_BYTES,
    val maxManifestJsonBytes: Long = DEFAULT_MAX_MANIFEST_JSON_BYTES,
    val maxDataJsonBytes: Long = DEFAULT_MAX_DATA_JSON_BYTES,
    val maxSingleAssetBytes: Long = BackupFormatSpec.MAX_IMPORTED_ASSET_BYTES,
    val maxEntryCount: Int = DEFAULT_MAX_ENTRY_COUNT,
    val maxCompressionRatio: Double = DEFAULT_MAX_COMPRESSION_RATIO,
    val minBytesForRatioCheck: Long = DEFAULT_MIN_BYTES_FOR_RATIO_CHECK
) {
    companion object {
        const val DEFAULT_MAX_ARCHIVE_BYTES = 250L * 1024L * 1024L
        const val DEFAULT_MAX_DECOMPRESSED_TOTAL_BYTES = 300L * 1024L * 1024L
        const val DEFAULT_MAX_MANIFEST_JSON_BYTES = 2L * 1024L * 1024L
        const val DEFAULT_MAX_DATA_JSON_BYTES = 16L * 1024L * 1024L
        const val DEFAULT_MAX_ENTRY_COUNT = 1_000
        const val DEFAULT_MAX_COMPRESSION_RATIO = 100.0
        const val DEFAULT_MIN_BYTES_FOR_RATIO_CHECK = 64L * 1024L
    }
}

enum class BackupInspectionStage {
    OPENING_ARCHIVE,
    SCANNING_ENTRIES,
    VERIFYING_MANIFEST,
    VERIFYING_DATA,
    VERIFYING_ASSETS,
    COMPLETED
}

data class BackupInspectionProgress(
    val stage: BackupInspectionStage,
    val processedAssets: Int = 0,
    val totalAssets: Int = 0,
    val message: String = ""
)

enum class BackupInspectionStatus {
    VALID,
    VALID_WITH_WARNINGS,
    INVALID_OR_UNSAFE,
    UNSUPPORTED_VERSION
}

enum class BackupAppCompatibility {
    COMPATIBLE,
    INCOMPATIBLE_APP_ID,
    UNSUPPORTED_FUTURE_FORMAT,
    UNSUPPORTED_OLD_FORMAT,
    UNKNOWN_MANIFEST
}

enum class BackupDataIntegrityStatus {
    VERIFIED,
    MISSING,
    CHECKSUM_MISMATCH,
    BYTE_LENGTH_MISMATCH,
    MALFORMED_OR_INVALID
}

enum class BackupAssetValidationStatus {
    VERIFIED,
    MISSING_IN_ARCHIVE,
    BYTE_LENGTH_MISMATCH,
    CHECKSUM_MISMATCH,
    CORRUPT_OR_INVALID
}

data class BackupAssetPreview(
    val assetId: String,
    val archivePath: String,
    val mimeType: String,
    val widthPx: Int,
    val heightPx: Int,
    val byteLength: Long,
    val status: BackupAssetValidationStatus,
    val detailMessage: String? = null
)

/**
 * Read-only restore preview produced by inspecting and verifying a backup archive
 * without modifying Room, DataStore, or permanent app storage.
 */
data class BackupInspectionPreview(
    val sourceUri: String,
    val status: BackupInspectionStatus,
    val isRestorable: Boolean,
    val createdAtEpochMs: Long? = null,
    val backupFormatVersion: Int? = null,
    val minSupportedReaderVersion: Int? = null,
    val appId: String? = null,
    val appVersionName: String? = null,
    val appVersionCode: Int? = null,
    val roomSchemaVersion: Int? = null,
    val compatibility: BackupAppCompatibility = BackupAppCompatibility.UNKNOWN_MANIFEST,
    val posterCount: Int = 0,
    val draftCount: Int = 0,
    val activeDraftCount: Int = 0,
    val inactiveDraftCount: Int = 0,
    val importedBackgroundCount: Int = 0,
    val hasPreferences: Boolean = false,
    val preferencesSummary: BackupPreferencesRecord? = null,
    val dataIntegrityStatus: BackupDataIntegrityStatus = BackupDataIntegrityStatus.MISSING,
    val assetValidationResults: List<BackupAssetPreview> = emptyList(),
    val allAssetsValid: Boolean = false,
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
    val validatedManifest: BackupManifest? = null,
    val validatedPayload: BackupPayload? = null
)

sealed class BackupInspectionException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {

    class NullSourceUri :
        BackupInspectionException("No backup file was selected.")

    class SourceOpenFailed(cause: Throwable? = null) :
        BackupInspectionException("Unable to open the selected backup archive for reading.", cause)

    class ReadError(cause: Throwable? = null) :
        BackupInspectionException("Unable to read the selected backup file.", cause)
}

enum class RestoreStage {
    PREPARING,
    VALIDATING,
    PLANNING,
    INSTALLING_ASSETS,
    IMPORTING_POSTERS,
    IMPORTING_DRAFTS,
    RESTORING_PREFERENCES,
    VERIFYING,
    COMPLETED,
    FAILED,
    RECOVERY_REQUIRED
}

data class RestoreProgress(
    val stage: RestoreStage,
    val processedAssets: Int = 0,
    val totalAssets: Int = 0,
    val processedRecords: Int = 0,
    val totalRecords: Int = 0,
    val importedCount: Int = 0,
    val skippedDuplicateCount: Int = 0,
    val remappedCount: Int = 0,
    val message: String = ""
)

enum class RestoreCollisionResolution {
    SKIPPED_DUPLICATE,
    REUSED_EXISTING_ASSET,
    REMAPPED_NEW_ID
}

data class RestoreCollisionDetail(
    val entityType: String,
    val originalId: String,
    val resolvedId: String,
    val resolution: RestoreCollisionResolution,
    val summary: String
)

/**
 * Complete pre-confirmation merge preview generated without mutating Room,
 * DataStore, or app-private asset storage.
 */
data class RestorePreview(
    val sourceUri: String,
    val archiveSha256: String,
    val isEligibleToRestore: Boolean,
    val inspectionStatus: BackupInspectionStatus,
    val backupCreatedAtEpochMs: Long? = null,
    val sourceAppId: String? = null,
    val appVersionName: String? = null,
    val backupFormatVersion: Int? = null,
    val postersToImportCount: Int = 0,
    val postersSkippedDuplicateCount: Int = 0,
    val postersRemappedCount: Int = 0,
    val draftsToImportCount: Int = 0,
    val draftsSkippedDuplicateCount: Int = 0,
    val draftsRemappedCount: Int = 0,
    val importedBackgroundsToImportCount: Int = 0,
    val importedBackgroundsReusedCount: Int = 0,
    val importedBackgroundsRemappedCount: Int = 0,
    val collisions: List<RestoreCollisionDetail> = emptyList(),
    val hasExistingActiveDraft: Boolean = false,
    val activeDraftProtected: Boolean = true,
    val preferencesAvailable: Boolean = false,
    val restorePreferencesSelected: Boolean = false,
    val preferencesSummary: BackupPreferencesRecord? = null,
    val warnings: List<String> = emptyList(),
    val skippedItems: List<String> = emptyList(),
    val blockingErrors: List<String> = emptyList(),
    val mergePolicyExplanation: String = DEFAULT_MERGE_POLICY_EXPLANATION
) {
    val totalRecordsToImport: Int
        get() = postersToImportCount + draftsToImportCount + importedBackgroundsToImportCount

    val totalSkippedDuplicates: Int
        get() = postersSkippedDuplicateCount + draftsSkippedDuplicateCount + importedBackgroundsReusedCount

    val totalRemappedRecords: Int
        get() = postersRemappedCount + draftsRemappedCount + importedBackgroundsRemappedCount

    companion object {
        const val DEFAULT_MERGE_POLICY_EXPLANATION =
            "Merge-only restore: your existing saved posters, drafts, currently active draft, " +
                "and imported backgrounds will be kept intact. Backup drafts will be added as inactive drafts."
    }
}

data class RestoreConfirmationRequest(
    val sourceUri: android.net.Uri,
    val expectedArchiveSha256: String,
    val restorePreferences: Boolean = false,
    val confirmedByUser: Boolean
)

data class RestoreResult(
    val operationId: String,
    val postersImported: Int,
    val postersSkippedDuplicate: Int,
    val postersRemapped: Int,
    val draftsImported: Int,
    val draftsSkippedDuplicate: Int,
    val draftsRemapped: Int,
    val assetsInstalled: Int,
    val assetsReused: Int,
    val assetsRemapped: Int,
    val preferencesRestored: Boolean,
    val warnings: List<String> = emptyList(),
    val skippedItems: List<String> = emptyList(),
    val activeDraftPreserved: Boolean = true
) {
    val totalImportedCount: Int
        get() = postersImported + draftsImported + assetsInstalled

    val totalSkippedDuplicateCount: Int
        get() = postersSkippedDuplicate + draftsSkippedDuplicate + assetsReused

    val totalRemappedCount: Int
        get() = postersRemapped + draftsRemapped + assetsRemapped
}

enum class RestoreRecoveryOutcome {
    NO_PENDING_JOURNAL,
    RESUMED_AND_COMPLETED,
    ROLLED_BACK_CLEANLY,
    CORRUPT_JOURNAL_QUARANTINED,
    RECOVERY_FAILED
}

data class RestoreRecoveryResult(
    val outcome: RestoreRecoveryOutcome,
    val operationId: String? = null,
    val restoredResult: RestoreResult? = null,
    val detailMessage: String = ""
)

sealed class BackupRestoreException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {

    class ConfirmationRequired :
        BackupRestoreException("Explicit user confirmation is required before merging backup records.")

    class PendingRecoveryRequired(val operationId: String, reason: String) :
        BackupRestoreException("An interrupted restore ($operationId) requires recovery before continuing: $reason")

    class ValidationRejected(val errors: List<String>) :
        BackupRestoreException(
            errors.firstOrNull() ?: "Backup archive failed pre-restore validation."
        )

    class ArchiveChangedSincePreview :
        BackupRestoreException("The selected backup archive changed or is no longer readable since preview.")

    class AssetInstallationFailed(val assetId: String, cause: Throwable? = null) :
        BackupRestoreException("Failed installing backup background asset \"$assetId\".", cause)

    class DatabaseTransactionFailed(cause: Throwable? = null) :
        BackupRestoreException("Failed merging backup records into local database; database changes were rolled back.", cause)

    class PreferencesRestoreFailed(val rolledBackPriorPrefs: Boolean, cause: Throwable? = null) :
        BackupRestoreException(
            if (rolledBackPriorPrefs) {
                "Failed applying backup preferences; your previous preferences were restored."
            } else {
                "Failed applying backup preferences."
            },
            cause
        )

    class VerificationFailed(reason: String) :
        BackupRestoreException("Post-restore verification failed: $reason")

    class JournalPersistenceFailed(cause: Throwable? = null) :
        BackupRestoreException("Unable to persist durable restore journal safely.", cause)
}

