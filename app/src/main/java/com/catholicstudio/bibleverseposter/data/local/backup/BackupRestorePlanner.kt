package com.catholicstudio.bibleverseposter.data.local.backup

import android.content.Context
import com.catholicstudio.bibleverseposter.data.local.db.ImportedBackgroundEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.BackupAssetManifestEntry
import com.catholicstudio.bibleverseposter.domain.model.BackupDraftRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionPreview
import com.catholicstudio.bibleverseposter.domain.model.BackupManifest
import com.catholicstudio.bibleverseposter.domain.model.BackupPayload
import com.catholicstudio.bibleverseposter.domain.model.BackupPosterRecord
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.RestoreCollisionDetail
import com.catholicstudio.bibleverseposter.domain.model.RestoreCollisionResolution
import com.catholicstudio.bibleverseposter.domain.model.RestorePreview
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Deterministic merge-only planner and duplicate/collision resolver.
 *
 * Read-only: never writes to Room, DataStore, or app-private asset storage.
 */
internal class BackupRestorePlanner(
    private val context: Context,
    private val uuidProvider: () -> String = { UUID.randomUUID().toString() }
) {
    data class ComputedRestorePlan(
        val journal: RestoreJournal,
        val preview: RestorePreview
    )

    fun buildPlan(
        sourceUri: String,
        archiveSha256: String,
        inspectionPreview: BackupInspectionPreview,
        existingPosters: List<PosterEntity>,
        existingDrafts: List<PosterDraftEntity>,
        existingBackgrounds: List<ImportedBackgroundEntity>,
        existingBackgroundFileHashes: Map<String, String?>,
        priorPreferences: StudioPreferences,
        restorePreferencesSelected: Boolean,
        operationId: String,
        nowMs: Long
    ): ComputedRestorePlan {
        val manifest: BackupManifest = requireNotNull(inspectionPreview.validatedManifest) {
            "Validated manifest required to build restore plan."
        }
        val payload: BackupPayload = requireNotNull(inspectionPreview.validatedPayload) {
            "Validated payload required to build restore plan."
        }

        val backgroundsDir = File(context.filesDir, "imported_backgrounds")
        val thumbnailsDir = File(context.filesDir, "imported_thumbnails")

        val existingBgById = existingBackgrounds.associateBy { it.id }
        val existingDraftById = existingDrafts.associateBy { it.id }
        val existingPosterById = existingPosters.associateBy { it.id }
        val manifestAssetsById = manifest.assets.associateBy { it.assetId }

        val collisions = mutableListOf<RestoreCollisionDetail>()
        val skippedItems = mutableListOf<String>()
        val warnings = inspectionPreview.warnings.toMutableList()

        // ------------------------------------------------------------------
        // 1. Imported Assets Collision & Content-Hash Reuse Resolution
        // ------------------------------------------------------------------
        val assetIdMap = linkedMapOf<String, String>()
        val reservedAssetIds = existingBgById.keys.toMutableSet()
        val reservedMainPaths = existingBackgrounds.mapTo(hashSetOf()) { it.filePath }
        val reservedThumbPaths = existingBackgrounds.mapTo(hashSetOf()) { it.thumbnailPath }
        val plannedAssets = ArrayList<RestorePlannedAsset>(payload.importedBackgrounds.size)

        payload.importedBackgrounds.forEach { bgRecord ->
            val manifestAsset: BackupAssetManifestEntry = manifestAssetsById.getValue(bgRecord.id)
            val existingBg = existingBgById[bgRecord.id]
            val existingHash = existingBackgroundFileHashes[bgRecord.id]

            if (existingBg != null &&
                existingHash != null &&
                existingHash.equals(manifestAsset.sha256, ignoreCase = true)
            ) {
                assetIdMap[bgRecord.id] = bgRecord.id
                plannedAssets.add(
                    RestorePlannedAsset(
                        originalAssetId = bgRecord.id,
                        targetAssetId = bgRecord.id,
                        action = RestorePlannedAssetAction.REUSE_EXISTING,
                        archivePath = bgRecord.archivePath,
                        mimeType = manifestAsset.mimeType,
                        fileFormat = manifestAsset.fileFormat,
                        widthPx = manifestAsset.widthPx,
                        heightPx = manifestAsset.heightPx,
                        byteLength = manifestAsset.byteLength,
                        expectedSha256 = manifestAsset.sha256,
                        displayName = bgRecord.displayName,
                        category = bgRecord.category,
                        importedAtEpochMs = bgRecord.importedAtEpochMs,
                        attribution = bgRecord.attribution,
                        licenseInfo = bgRecord.licenseInfo,
                        targetMainFilePath = existingBg.filePath,
                        targetThumbnailPath = existingBg.thumbnailPath,
                        createdByOperation = false,
                        installedVerified = true
                    )
                )
                collisions.add(
                    RestoreCollisionDetail(
                        entityType = "ASSET",
                        originalId = bgRecord.id,
                        resolvedId = bgRecord.id,
                        resolution = RestoreCollisionResolution.REUSED_EXISTING_ASSET,
                        summary = "Imported background \"${bgRecord.displayName}\" already exists with matching content; existing file reused."
                    )
                )
                skippedItems.add("Reused existing background asset \"${bgRecord.displayName}\" (${bgRecord.id})")
            } else {
                val isCollision = existingBg != null
                val targetAssetId = if (!isCollision) {
                    bgRecord.id.also { reservedAssetIds.add(it) }
                } else {
                    allocateUniqueAssetId(reservedAssetIds).also { newId ->
                        collisions.add(
                            RestoreCollisionDetail(
                                entityType = "ASSET",
                                originalId = bgRecord.id,
                                resolvedId = newId,
                                resolution = RestoreCollisionResolution.REMAPPED_NEW_ID,
                                summary = "Background ID conflict for \"${bgRecord.displayName}\" (${bgRecord.id}); assigned new ID $newId."
                            )
                        )
                    }
                }
                assetIdMap[bgRecord.id] = targetAssetId

                val ext = extensionForMime(manifestAsset.mimeType)
                val targetMainPath = allocateCollisionSafePath(
                    dir = backgroundsDir,
                    stem = targetAssetId,
                    extension = ext,
                    reservedPaths = reservedMainPaths
                )
                val targetThumbPath = allocateCollisionSafePath(
                    dir = thumbnailsDir,
                    stem = "${targetAssetId}_thumb",
                    extension = "jpg",
                    reservedPaths = reservedThumbPaths
                )

                plannedAssets.add(
                    RestorePlannedAsset(
                        originalAssetId = bgRecord.id,
                        targetAssetId = targetAssetId,
                        action = if (isCollision) {
                            RestorePlannedAssetAction.INSTALL_REMAPPED
                        } else {
                            RestorePlannedAssetAction.INSTALL_NEW
                        },
                        archivePath = bgRecord.archivePath,
                        mimeType = manifestAsset.mimeType,
                        fileFormat = manifestAsset.fileFormat,
                        widthPx = manifestAsset.widthPx,
                        heightPx = manifestAsset.heightPx,
                        byteLength = manifestAsset.byteLength,
                        expectedSha256 = manifestAsset.sha256,
                        displayName = bgRecord.displayName,
                        category = bgRecord.category,
                        importedAtEpochMs = bgRecord.importedAtEpochMs,
                        attribution = bgRecord.attribution,
                        licenseInfo = bgRecord.licenseInfo,
                        targetMainFilePath = targetMainPath,
                        targetThumbnailPath = targetThumbPath,
                        createdByOperation = true,
                        installedVerified = false
                    )
                )
            }
        }

        // ------------------------------------------------------------------
        // 2. Drafts Collision & Active Draft Protection
        // ------------------------------------------------------------------
        val draftIdMap = linkedMapOf<String, String>()
        val reservedDraftIds = existingDraftById.keys.toMutableSet()
        val plannedDrafts = ArrayList<RestorePlannedDraft>(payload.drafts.size)

        payload.drafts.forEach { backupDraft ->
            val remappedBgId = remapBackgroundId(
                backgroundType = backupDraft.selectedBackgroundType,
                backgroundId = backupDraft.selectedBackgroundId,
                assetIdMap = assetIdMap
            )

            val existingById = existingDraftById[backupDraft.id]
            val existingContentMatch = existingDrafts.firstOrNull { existing ->
                areDraftsEquivalent(existing, backupDraft, remappedBgId)
            }

            if (existingById != null && areDraftsEquivalent(existingById, backupDraft, remappedBgId)) {
                draftIdMap[backupDraft.id] = existingById.id
                plannedDrafts.add(
                    RestorePlannedDraft(
                        originalDraftId = backupDraft.id,
                        targetDraftId = existingById.id,
                        action = RestorePlannedDraftAction.SKIP_DUPLICATE,
                        selectedBackgroundId = remappedBgId,
                        selectedBackgroundType = backupDraft.selectedBackgroundType,
                        record = backupDraft,
                        insertedVerified = true
                    )
                )
                collisions.add(
                    RestoreCollisionDetail(
                        entityType = "DRAFT",
                        originalId = backupDraft.id,
                        resolvedId = existingById.id,
                        resolution = RestoreCollisionResolution.SKIPPED_DUPLICATE,
                        summary = "Identical draft ${backupDraft.reference.ifBlank { backupDraft.id }} skipped."
                    )
                )
                skippedItems.add("Skipped duplicate draft (${backupDraft.reference.ifBlank { backupDraft.id }})")
            } else if (existingById == null && existingContentMatch != null) {
                // Already imported previously under a remapped draft ID
                draftIdMap[backupDraft.id] = existingContentMatch.id
                plannedDrafts.add(
                    RestorePlannedDraft(
                        originalDraftId = backupDraft.id,
                        targetDraftId = existingContentMatch.id,
                        action = RestorePlannedDraftAction.SKIP_DUPLICATE,
                        selectedBackgroundId = remappedBgId,
                        selectedBackgroundType = backupDraft.selectedBackgroundType,
                        record = backupDraft,
                        insertedVerified = true
                    )
                )
                collisions.add(
                    RestoreCollisionDetail(
                        entityType = "DRAFT",
                        originalId = backupDraft.id,
                        resolvedId = existingContentMatch.id,
                        resolution = RestoreCollisionResolution.SKIPPED_DUPLICATE,
                        summary = "Draft ${backupDraft.reference.ifBlank { backupDraft.id }} already present under ID ${existingContentMatch.id}; skipped."
                    )
                )
                skippedItems.add("Skipped duplicate draft (${backupDraft.reference.ifBlank { backupDraft.id }})")
            } else if (existingById != null) {
                val newDraftId = allocateUniqueUuid(reservedDraftIds)
                draftIdMap[backupDraft.id] = newDraftId
                plannedDrafts.add(
                    RestorePlannedDraft(
                        originalDraftId = backupDraft.id,
                        targetDraftId = newDraftId,
                        action = RestorePlannedDraftAction.INSERT_REMAPPED,
                        selectedBackgroundId = remappedBgId,
                        selectedBackgroundType = backupDraft.selectedBackgroundType,
                        record = backupDraft,
                        insertedVerified = false
                    )
                )
                collisions.add(
                    RestoreCollisionDetail(
                        entityType = "DRAFT",
                        originalId = backupDraft.id,
                        resolvedId = newDraftId,
                        resolution = RestoreCollisionResolution.REMAPPED_NEW_ID,
                        summary = "Draft ID ${backupDraft.id} exists with different content; preserved existing draft and assigned new ID $newDraftId."
                    )
                )
            } else {
                reservedDraftIds.add(backupDraft.id)
                draftIdMap[backupDraft.id] = backupDraft.id
                plannedDrafts.add(
                    RestorePlannedDraft(
                        originalDraftId = backupDraft.id,
                        targetDraftId = backupDraft.id,
                        action = RestorePlannedDraftAction.INSERT_AS_IS,
                        selectedBackgroundId = remappedBgId,
                        selectedBackgroundType = backupDraft.selectedBackgroundType,
                        record = backupDraft,
                        insertedVerified = false
                    )
                )
            }
        }

        // ------------------------------------------------------------------
        // 3. Posters Collision & Relationship Remapping
        // ------------------------------------------------------------------
        val posterIdMap = linkedMapOf<Long, Long>()
        val reservedPosterIds = existingPosterById.keys.toMutableSet()
        var nextPosterIdCandidate = (reservedPosterIds.maxOrNull() ?: 0L) + 1L
        val plannedPosters = ArrayList<RestorePlannedPoster>(payload.posters.size)

        payload.posters.forEach { backupPoster ->
            val remappedBgKey = remapBackgroundId(
                backgroundType = backupPoster.backgroundType,
                backgroundId = backupPoster.backgroundKey,
                assetIdMap = assetIdMap
            ) ?: backupPoster.backgroundKey

            val remappedDraftId = resolveSourceDraftId(
                originalSourceDraftId = backupPoster.sourceDraftId,
                draftIdMap = draftIdMap,
                existingDraftIds = existingDraftById.keys,
                warnings = warnings,
                posterLabel = backupPoster.title.ifBlank { "#${backupPoster.sourcePosterId}" }
            )

            val existingById = if (backupPoster.sourcePosterId > 0L) {
                existingPosterById[backupPoster.sourcePosterId]
            } else {
                null
            }
            val exactContentMatch = existingPosters.firstOrNull { existing ->
                arePostersEquivalent(existing, backupPoster, remappedBgKey)
            }

            if (existingById != null && arePostersEquivalent(existingById, backupPoster, remappedBgKey)) {
                posterIdMap[backupPoster.sourcePosterId] = existingById.id
                plannedPosters.add(
                    RestorePlannedPoster(
                        originalPosterId = backupPoster.sourcePosterId,
                        targetPosterId = existingById.id,
                        action = RestorePlannedPosterAction.SKIP_DUPLICATE,
                        backgroundKey = remappedBgKey,
                        backgroundType = backupPoster.backgroundType,
                        sourceDraftId = remappedDraftId,
                        record = backupPoster,
                        insertedVerified = true
                    )
                )
                collisions.add(
                    RestoreCollisionDetail(
                        entityType = "POSTER",
                        originalId = backupPoster.sourcePosterId.toString(),
                        resolvedId = existingById.id.toString(),
                        resolution = RestoreCollisionResolution.SKIPPED_DUPLICATE,
                        summary = "Identical saved poster \"${backupPoster.title}\" (#${backupPoster.sourcePosterId}) skipped."
                    )
                )
                skippedItems.add("Skipped duplicate poster \"${backupPoster.title}\"")
            } else if (existingById == null && exactContentMatch != null &&
                exactContentMatch.createdAtEpochMs == backupPoster.createdAtEpochMs &&
                exactContentMatch.updatedAtEpochMs == backupPoster.updatedAtEpochMs
            ) {
                posterIdMap[backupPoster.sourcePosterId] = exactContentMatch.id
                plannedPosters.add(
                    RestorePlannedPoster(
                        originalPosterId = backupPoster.sourcePosterId,
                        targetPosterId = exactContentMatch.id,
                        action = RestorePlannedPosterAction.SKIP_DUPLICATE,
                        backgroundKey = remappedBgKey,
                        backgroundType = backupPoster.backgroundType,
                        sourceDraftId = remappedDraftId,
                        record = backupPoster,
                        insertedVerified = true
                    )
                )
                collisions.add(
                    RestoreCollisionDetail(
                        entityType = "POSTER",
                        originalId = backupPoster.sourcePosterId.toString(),
                        resolvedId = exactContentMatch.id.toString(),
                        resolution = RestoreCollisionResolution.SKIPPED_DUPLICATE,
                        summary = "Saved poster \"${backupPoster.title}\" already exists under ID #${exactContentMatch.id}; skipped."
                    )
                )
                skippedItems.add("Skipped duplicate poster \"${backupPoster.title}\"")
            } else if (existingById == null && backupPoster.sourcePosterId > 0L &&
                backupPoster.sourcePosterId !in reservedPosterIds
            ) {
                reservedPosterIds.add(backupPoster.sourcePosterId)
                if (backupPoster.sourcePosterId >= nextPosterIdCandidate) {
                    nextPosterIdCandidate = backupPoster.sourcePosterId + 1L
                }
                posterIdMap[backupPoster.sourcePosterId] = backupPoster.sourcePosterId
                plannedPosters.add(
                    RestorePlannedPoster(
                        originalPosterId = backupPoster.sourcePosterId,
                        targetPosterId = backupPoster.sourcePosterId,
                        action = RestorePlannedPosterAction.INSERT_KEEP_ID,
                        backgroundKey = remappedBgKey,
                        backgroundType = backupPoster.backgroundType,
                        sourceDraftId = remappedDraftId,
                        record = backupPoster,
                        insertedVerified = false
                    )
                )
            } else {
                while (nextPosterIdCandidate in reservedPosterIds) {
                    nextPosterIdCandidate++
                }
                val newPosterId = nextPosterIdCandidate++
                reservedPosterIds.add(newPosterId)
                posterIdMap[backupPoster.sourcePosterId] = newPosterId
                plannedPosters.add(
                    RestorePlannedPoster(
                        originalPosterId = backupPoster.sourcePosterId,
                        targetPosterId = newPosterId,
                        action = RestorePlannedPosterAction.INSERT_NEW_ID,
                        backgroundKey = remappedBgKey,
                        backgroundType = backupPoster.backgroundType,
                        sourceDraftId = remappedDraftId,
                        record = backupPoster,
                        insertedVerified = false
                    )
                )
                if (existingById != null) {
                    collisions.add(
                        RestoreCollisionDetail(
                            entityType = "POSTER",
                            originalId = backupPoster.sourcePosterId.toString(),
                            resolvedId = newPosterId.toString(),
                            resolution = RestoreCollisionResolution.REMAPPED_NEW_ID,
                            summary = "Poster #${backupPoster.sourcePosterId} exists with different content; preserved existing poster and assigned #$newPosterId."
                        )
                    )
                }
            }
        }

        // ------------------------------------------------------------------
        // 4. Optional Preferences Validation Plan
        // ------------------------------------------------------------------
        val backupPrefs = payload.preferences
        val themeToApply = if (restorePreferencesSelected) {
            AppThemeMode.entries.firstOrNull { it.name == backupPrefs.themeMode }?.name.also { valid ->
                if (valid == null) {
                    skippedItems.add("Skipped invalid backup theme mode '${backupPrefs.themeMode}'")
                }
            }
        } else {
            null
        }
        val ratioToApply = if (restorePreferencesSelected) {
            AspectRatioPreset.STANDARD_PRESETS.firstOrNull { it.name == backupPrefs.defaultAspectRatio }?.name.also { valid ->
                if (valid == null) {
                    skippedItems.add("Skipped invalid or unsupported backup default aspect ratio '${backupPrefs.defaultAspectRatio}'")
                }
            }
        } else {
            null
        }
        val langToApply = if (restorePreferencesSelected) {
            backupPrefs.defaultLanguage.takeIf { it in PosterDraft.SUPPORTED_LANGUAGES }.also { valid ->
                if (valid == null) {
                    skippedItems.add("Skipped unsupported backup default language '${backupPrefs.defaultLanguage}'")
                }
            }
        } else {
            null
        }

        val preferencesPlan = RestorePreferencesPlan(
            restoreRequested = restorePreferencesSelected,
            themeModeToApply = themeToApply,
            defaultAspectRatioToApply = ratioToApply,
            defaultLanguageToApply = langToApply,
            priorThemeMode = if (restorePreferencesSelected) priorPreferences.themeMode.name else null,
            priorDefaultAspectRatio = if (restorePreferencesSelected) priorPreferences.defaultAspectRatio.name else null,
            priorDefaultLanguage = if (restorePreferencesSelected) priorPreferences.defaultLanguage else null,
            preferencesApplied = false
        )

        val distinctWarnings = warnings.distinct()
        val distinctSkipped = skippedItems.distinct()

        val journal = RestoreJournal(
            operationId = operationId,
            sourceUri = sourceUri,
            archiveSha256 = archiveSha256,
            manifestCreatedAtEpochMs = manifest.createdAtEpochMs,
            createdAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs,
            state = RestoreJournalState.PLANNED,
            assetIdMap = assetIdMap,
            draftIdMap = draftIdMap,
            posterIdMap = posterIdMap,
            plannedAssets = plannedAssets,
            plannedDrafts = plannedDrafts,
            plannedPosters = plannedPosters,
            preferencesPlan = preferencesPlan,
            warnings = distinctWarnings,
            skippedItems = distinctSkipped
        )

        val preview = RestorePreview(
            sourceUri = sourceUri,
            archiveSha256 = archiveSha256,
            isEligibleToRestore = true,
            inspectionStatus = inspectionPreview.status,
            backupCreatedAtEpochMs = manifest.createdAtEpochMs,
            sourceAppId = manifest.appId,
            appVersionName = manifest.appVersionName,
            backupFormatVersion = manifest.backupFormatVersion,
            postersToImportCount = plannedPosters.count { it.action != RestorePlannedPosterAction.SKIP_DUPLICATE },
            postersSkippedDuplicateCount = plannedPosters.count { it.action == RestorePlannedPosterAction.SKIP_DUPLICATE },
            postersRemappedCount = plannedPosters.count { it.action == RestorePlannedPosterAction.INSERT_NEW_ID },
            draftsToImportCount = plannedDrafts.count { it.action != RestorePlannedDraftAction.SKIP_DUPLICATE },
            draftsSkippedDuplicateCount = plannedDrafts.count { it.action == RestorePlannedDraftAction.SKIP_DUPLICATE },
            draftsRemappedCount = plannedDrafts.count { it.action == RestorePlannedDraftAction.INSERT_REMAPPED },
            importedBackgroundsToImportCount = plannedAssets.count { it.action != RestorePlannedAssetAction.REUSE_EXISTING },
            importedBackgroundsReusedCount = plannedAssets.count { it.action == RestorePlannedAssetAction.REUSE_EXISTING },
            importedBackgroundsRemappedCount = plannedAssets.count { it.action == RestorePlannedAssetAction.INSTALL_REMAPPED },
            collisions = collisions,
            hasExistingActiveDraft = existingDrafts.any { it.isActive },
            activeDraftProtected = true,
            preferencesAvailable = manifest.hasPreferences,
            restorePreferencesSelected = restorePreferencesSelected,
            preferencesSummary = backupPrefs,
            warnings = distinctWarnings,
            skippedItems = distinctSkipped,
            blockingErrors = emptyList()
        )

        return ComputedRestorePlan(journal = journal, preview = preview)
    }

    private fun remapBackgroundId(
        backgroundType: String?,
        backgroundId: String?,
        assetIdMap: Map<String, String>
    ): String? {
        if (backgroundId == null) return null
        return if (backgroundType == BackgroundSourceType.IMPORTED.name) {
            assetIdMap[backgroundId] ?: backgroundId
        } else {
            backgroundId
        }
    }

    private fun resolveSourceDraftId(
        originalSourceDraftId: String?,
        draftIdMap: Map<String, String>,
        existingDraftIds: Set<String>,
        warnings: MutableList<String>,
        posterLabel: String
    ): String? {
        if (originalSourceDraftId.isNullOrBlank()) return null
        val mapped = draftIdMap[originalSourceDraftId]
        if (mapped != null) return mapped
        if (originalSourceDraftId in existingDraftIds) return originalSourceDraftId
        warnings.add(
            "Saved poster \"$posterLabel\" referenced unavailable sourceDraftId '$originalSourceDraftId'; cleared stale draft link while preserving poster content."
        )
        return null
    }

    private fun areDraftsEquivalent(
        existing: PosterDraftEntity,
        backup: BackupDraftRecord,
        resolvedBackupBgId: String?
    ): Boolean {
        return existing.verseText == backup.verseText &&
            existing.reference == backup.reference &&
            existing.language == backup.language &&
            existing.reflection == backup.reflection &&
            existing.signature == backup.signature &&
            existing.selectedBackgroundType == backup.selectedBackgroundType &&
            (existing.selectedBackgroundId == resolvedBackupBgId ||
                existing.selectedBackgroundId == backup.selectedBackgroundId) &&
            areEditorStatesEquivalent(existing.editorStateJson, backup.editorStateJson)
    }

    private fun arePostersEquivalent(
        existing: PosterEntity,
        backup: BackupPosterRecord,
        resolvedBackupBgKey: String
    ): Boolean {
        return existing.title == backup.title &&
            existing.verseText == backup.verseText &&
            existing.reference == backup.reference &&
            existing.language == backup.language &&
            existing.reflection == backup.reflection &&
            existing.signature == backup.signature &&
            existing.backgroundType == backup.backgroundType &&
            (existing.backgroundKey == resolvedBackupBgKey ||
                existing.backgroundKey == backup.backgroundKey) &&
            existing.layoutPreset == backup.layoutPreset &&
            existing.aspectRatio == backup.aspectRatio &&
            existing.isFavorite == backup.isFavorite &&
            areEditorStatesEquivalent(existing.editorStateJson, backup.editorStateJson)
    }

    private fun areEditorStatesEquivalent(existingJson: String, backupJson: String): Boolean {
        if (existingJson == backupJson) return true
        val existingSanitized = BackupArchiveCodec.sanitizeEditorStateJson(existingJson)
        if (existingSanitized == backupJson) return true
        val existingParsed = runCatching { JSONObject(existingSanitized).toString() }.getOrNull()
        val backupParsed = runCatching { JSONObject(backupJson).toString() }.getOrNull()
        return existingParsed != null && existingParsed == backupParsed
    }

    private fun allocateUniqueAssetId(reservedIds: MutableSet<String>): String {
        while (true) {
            val candidate = "imported_${uuidProvider()}"
            if (reservedIds.add(candidate)) return candidate
        }
    }

    private fun allocateUniqueUuid(reservedIds: MutableSet<String>): String {
        while (true) {
            val candidate = uuidProvider()
            if (reservedIds.add(candidate)) return candidate
        }
    }

    private fun allocateCollisionSafePath(
        dir: File,
        stem: String,
        extension: String,
        reservedPaths: MutableSet<String>
    ): String {
        val safeStem = stem.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "asset" }
        var candidate = File(dir, "$safeStem.$extension").absolutePath
        if (candidate !in reservedPaths && !File(candidate).exists()) {
            reservedPaths.add(candidate)
            return candidate
        }
        var suffix = 2
        while (true) {
            candidate = File(dir, "${safeStem}_r$suffix.$extension").absolutePath
            if (candidate !in reservedPaths && !File(candidate).exists()) {
                reservedPaths.add(candidate)
                return candidate
            }
            suffix++
        }
    }

    private fun extensionForMime(mimeType: String): String {
        return when (mimeType.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
    }
}
