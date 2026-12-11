package com.catholicstudio.bibleverseposter.data.local.backup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.room.withTransaction
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.db.ImportedBackgroundEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackupDataIntegrityStatus
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionPreview
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionStatus
import com.catholicstudio.bibleverseposter.domain.model.BackupRestoreException
import com.catholicstudio.bibleverseposter.domain.model.BackupSecurityBounds
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.RestoreConfirmationRequest
import com.catholicstudio.bibleverseposter.domain.model.RestorePreview
import com.catholicstudio.bibleverseposter.domain.model.RestoreProgress
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryOutcome
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryResult
import com.catholicstudio.bibleverseposter.domain.model.RestoreResult
import com.catholicstudio.bibleverseposter.domain.model.RestoreStage
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

internal enum class RestoreFaultPoint {
    BEFORE_STAGE_ASSETS,
    AFTER_STAGE_ASSETS_BEFORE_INSTALL,
    MID_INSTALL_ASSETS_SECOND_FILE,
    AFTER_ASSETS_INSTALLED_BEFORE_DB,
    INSIDE_ROOM_TRANSACTION_BEFORE_COMMIT,
    AFTER_ROOM_COMMIT_BEFORE_JOURNAL_MARK,
    AFTER_ROOM_COMMITTED_BEFORE_PREFS,
    MID_APPLY_PREFERENCES,
    AFTER_PREFS_BEFORE_VERIFY,
    BEFORE_COMPLETE_JOURNAL
}

internal fun interface RestoreFaultInjector {
    fun beforeStep(point: RestoreFaultPoint, journal: RestoreJournal)
}

/**
 * Thrown strictly in fault-injection tests to emulate an OS process kill (`SIGKILL`)
 * without running Kotlin `catch`/`finally` cleanup blocks.
 */
internal class SimulatedProcessInterruptionException(message: String) : RuntimeException(message)

/**
 * Crash-recoverable, idempotent, merge-only backup restore engine.
 *
 * Guarantees:
 * - Never executes destructive `REPLACE_ALL` or overwrites existing posters, drafts, backgrounds, or files.
 * - Preserves any active draft as active and imports all restored drafts as inactive (`isActive = false`).
 * - Preserves Scripture fields (`verseText`, `reference`, `reflection`, `signature`, `title`, `editorStateJson`)
 *   without trimming or normalization.
 * - Uses a durable SHA-256-verified journal in `filesDir` (outside `cacheDir`) so interrupted restores
 *   either resume cleanly after Room commits or roll back only unreferenced files created by this session.
 */
internal class BackupRestoreManager(
    private val context: Context,
    private val database: PosterDatabase,
    private val preferencesRepository: PreferencesRepository,
    private val inspector: BackupPackageInspector,
    private val journalStore: BackupRestoreJournalStore = BackupRestoreJournalStore(context),
    private val planner: BackupRestorePlanner = BackupRestorePlanner(context),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val securityBounds: BackupSecurityBounds = BackupSecurityBounds(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val operationIdProvider: () -> String = { "restore_${UUID.randomUUID()}" },
    private val faultInjector: RestoreFaultInjector = RestoreFaultInjector { _, _ -> }
) {
    fun hasPendingJournal(): Boolean = journalStore.hasPendingJournal()

    suspend fun prepareRestorePreview(
        sourceUri: Uri?,
        restorePreferences: Boolean = false,
        onInspectionProgress: ((com.catholicstudio.bibleverseposter.domain.model.BackupInspectionProgress) -> Unit)? = null
    ): RestorePreview = withContext(ioDispatcher) {
        val archiveSha256 = if (sourceUri != null) {
            runCatching { computeUriSha256Bounded(sourceUri) }.getOrDefault("")
        } else {
            ""
        }
        val inspection = inspector.inspectUri(sourceUri, onInspectionProgress)
        if (!inspection.isRestorable ||
            inspection.dataIntegrityStatus != BackupDataIntegrityStatus.VERIFIED ||
            !inspection.allAssetsValid ||
            inspection.validatedManifest == null ||
            inspection.validatedPayload == null
        ) {
            return@withContext RestorePreview(
                sourceUri = inspection.sourceUri,
                archiveSha256 = archiveSha256,
                isEligibleToRestore = false,
                inspectionStatus = inspection.status,
                backupCreatedAtEpochMs = inspection.createdAtEpochMs,
                sourceAppId = inspection.appId,
                appVersionName = inspection.appVersionName,
                backupFormatVersion = inspection.backupFormatVersion,
                preferencesAvailable = inspection.hasPreferences,
                restorePreferencesSelected = false,
                preferencesSummary = inspection.preferencesSummary,
                warnings = inspection.warnings,
                blockingErrors = inspection.errors.ifEmpty {
                    listOf("Backup archive failed pre-restore integrity validation.")
                }
            )
        }
        val (existingPosters, existingDrafts, existingBackgrounds) = database.withTransaction {
            Triple(
                database.posterDao().getAllPostersOnce(),
                database.posterDraftDao().getAllDraftsOnce(),
                database.importedBackgroundDao().getAllImportedBackgroundsOnce()
            )
        }
        val existingHashes = computeExistingBackgroundHashes(existingBackgrounds)
        val currentPrefs = preferencesRepository.observePreferences().first()

        val computed = planner.buildPlan(
            sourceUri = inspection.sourceUri,
            archiveSha256 = archiveSha256,
            inspectionPreview = inspection,
            existingPosters = existingPosters,
            existingDrafts = existingDrafts,
            existingBackgrounds = existingBackgrounds,
            existingBackgroundFileHashes = existingHashes,
            priorPreferences = currentPrefs,
            restorePreferencesSelected = restorePreferences,
            operationId = "preview",
            nowMs = clockMs()
        )
        computed.preview
    }

    suspend fun executeRestore(
        request: RestoreConfirmationRequest,
        onProgress: ((RestoreProgress) -> Unit)? = null
    ): RestoreResult = withContext(ioDispatcher) {
        if (!request.confirmedByUser) {
            throw BackupRestoreException.ConfirmationRequired()
        }

        when (val existingJournal = journalStore.readActiveJournal()) {
            is BackupRestoreJournalStore.JournalReadResult.Loaded -> {
                onProgress?.invoke(
                    RestoreProgress(
                        stage = RestoreStage.RECOVERY_REQUIRED,
                        message = "An interrupted restore must be recovered before starting a new restore."
                    )
                )
                throw BackupRestoreException.PendingRecoveryRequired(
                    operationId = existingJournal.journal.operationId,
                    reason = "Journal currently in state ${existingJournal.journal.state}."
                )
            }
            is BackupRestoreJournalStore.JournalReadResult.Corrupt -> {
                onProgress?.invoke(
                    RestoreProgress(
                        stage = RestoreStage.RECOVERY_REQUIRED,
                        message = "A damaged restore journal was detected and requires recovery."
                    )
                )
                throw BackupRestoreException.PendingRecoveryRequired(
                    operationId = "corrupt",
                    reason = existingJournal.reason
                )
            }
            BackupRestoreJournalStore.JournalReadResult.None -> Unit
        }

        coroutineContext.ensureActive()
        onProgress?.invoke(
            RestoreProgress(
                stage = RestoreStage.PREPARING,
                message = "Preparing merge-only backup restoration…"
            )
        )

        val actualArchiveSha = try {
            computeUriSha256Bounded(request.sourceUri)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            throw BackupRestoreException.ArchiveChangedSincePreview()
        }

        if (!actualArchiveSha.equals(request.expectedArchiveSha256, ignoreCase = true)) {
            throw BackupRestoreException.ArchiveChangedSincePreview()
        }

        coroutineContext.ensureActive()
        onProgress?.invoke(
            RestoreProgress(
                stage = RestoreStage.VALIDATING,
                message = "Revalidating backup archive and asset integrity…"
            )
        )

        val inspection: BackupInspectionPreview = inspector.inspectUri(request.sourceUri)
        if (!inspection.isRestorable ||
            inspection.status !in setOf(BackupInspectionStatus.VALID, BackupInspectionStatus.VALID_WITH_WARNINGS) ||
            inspection.dataIntegrityStatus != BackupDataIntegrityStatus.VERIFIED ||
            !inspection.allAssetsValid ||
            inspection.validatedManifest == null ||
            inspection.validatedPayload == null
        ) {
            onProgress?.invoke(
                RestoreProgress(
                    stage = RestoreStage.FAILED,
                    message = "Backup archive failed pre-restore validation."
                )
            )
            throw BackupRestoreException.ValidationRejected(inspection.errors)
        }

        coroutineContext.ensureActive()
        onProgress?.invoke(
            RestoreProgress(
                stage = RestoreStage.PLANNING,
                message = "Resolving duplicates and ID collisions cleanly…"
            )
        )

        val (existingPosters, existingDrafts, existingBackgrounds) = database.withTransaction {
            Triple(
                database.posterDao().getAllPostersOnce(),
                database.posterDraftDao().getAllDraftsOnce(),
                database.importedBackgroundDao().getAllImportedBackgroundsOnce()
            )
        }
        val existingHashes = computeExistingBackgroundHashes(existingBackgrounds)
        val currentPrefs = preferencesRepository.observePreferences().first()
        val operationId = operationIdProvider()

        var journal = planner.buildPlan(
            sourceUri = request.sourceUri.toString(),
            archiveSha256 = actualArchiveSha,
            inspectionPreview = inspection,
            existingPosters = existingPosters,
            existingDrafts = existingDrafts,
            existingBackgrounds = existingBackgrounds,
            existingBackgroundFileHashes = existingHashes,
            priorPreferences = currentPrefs,
            restorePreferencesSelected = request.restorePreferences,
            operationId = operationId,
            nowMs = clockMs()
        ).journal

        journalStore.writeJournal(journal)

        val assetsToInstall = journal.plannedAssets.filter { it.action != RestorePlannedAssetAction.REUSE_EXISTING }
        val postersToImport = journal.plannedPosters.filter { it.action != RestorePlannedPosterAction.SKIP_DUPLICATE }
        val draftsToImport = journal.plannedDrafts.filter { it.action != RestorePlannedDraftAction.SKIP_DUPLICATE }
        val totalAssetsToInstall = assetsToInstall.size
        val totalRecordsToImport = postersToImport.size + draftsToImport.size
        val totalSkippedDuplicates = (journal.plannedAssets.size - totalAssetsToInstall) +
            (journal.plannedPosters.size - postersToImport.size) +
            (journal.plannedDrafts.size - draftsToImport.size)
        val totalRemapped = journal.plannedAssets.count { it.action == RestorePlannedAssetAction.INSTALL_REMAPPED } +
            journal.plannedPosters.count { it.action == RestorePlannedPosterAction.INSERT_NEW_ID } +
            journal.plannedDrafts.count { it.action == RestorePlannedDraftAction.INSERT_REMAPPED }

        val stageDir = journalStore.stageDirForOperation(operationId)
        var roomCommitted = false

        try {
            // Step 4: Stage assets into dedicated app-private filesDir staging directory
            coroutineContext.ensureActive()
            faultInjector.beforeStep(RestoreFaultPoint.BEFORE_STAGE_ASSETS, journal)
            journal = journal.copy(state = RestoreJournalState.STAGING_ASSETS, updatedAtEpochMs = clockMs())
            journalStore.writeJournal(journal)

            val stagedBinariesByTargetId = stageAssetsFromArchive(
                sourceUri = request.sourceUri,
                plannedAssets = assetsToInstall,
                stageDir = stageDir
            )

            coroutineContext.ensureActive()
            faultInjector.beforeStep(RestoreFaultPoint.AFTER_STAGE_ASSETS_BEFORE_INSTALL, journal)

            // Step 5 & 6: Install assets safely + verify SHA-256 on installed destinations
            journal = journal.copy(state = RestoreJournalState.INSTALLING_ASSETS, updatedAtEpochMs = clockMs())
            journalStore.writeJournal(journal)

            var installedCount = 0
            for (plannedAsset in journal.plannedAssets) {
                if (plannedAsset.action == RestorePlannedAssetAction.REUSE_EXISTING) continue
                coroutineContext.ensureActive()
                if (installedCount >= 1) {
                    faultInjector.beforeStep(RestoreFaultPoint.MID_INSTALL_ASSETS_SECOND_FILE, journal)
                }

                onProgress?.invoke(
                    RestoreProgress(
                        stage = RestoreStage.INSTALLING_ASSETS,
                        processedAssets = installedCount,
                        totalAssets = totalAssetsToInstall,
                        processedRecords = 0,
                        totalRecords = totalRecordsToImport,
                        importedCount = installedCount,
                        skippedDuplicateCount = totalSkippedDuplicates,
                        remappedCount = totalRemapped,
                        message = "Installing background ${installedCount + 1} of $totalAssetsToInstall…"
                    )
                )

                val stagedFile = stagedBinariesByTargetId[plannedAsset.targetAssetId]
                    ?: throw BackupRestoreException.AssetInstallationFailed(plannedAsset.originalAssetId)

                installVerifiedAssetAndThumbnail(
                    plannedAsset = plannedAsset,
                    stagedFile = stagedFile
                )

                journal = journal.copy(
                    updatedAtEpochMs = clockMs(),
                    plannedAssets = journal.plannedAssets.map { item ->
                        if (item.targetAssetId == plannedAsset.targetAssetId) {
                            item.copy(installedVerified = true)
                        } else {
                            item
                        }
                    }
                )
                journalStore.writeJournal(journal)
                installedCount++
            }

            journal = journal.copy(state = RestoreJournalState.ASSETS_INSTALLED, updatedAtEpochMs = clockMs())
            journalStore.writeJournal(journal)

            coroutineContext.ensureActive()
            faultInjector.beforeStep(RestoreFaultPoint.AFTER_ASSETS_INSTALLED_BEFORE_DB, journal)

            // Step 7: Insert assets, posters, and drafts inside a Room transaction
            coroutineContext.ensureActive()
            journal = journal.copy(state = RestoreJournalState.ROOM_COMMITTING, updatedAtEpochMs = clockMs())
            journalStore.writeJournal(journal)

            onProgress?.invoke(
                RestoreProgress(
                    stage = RestoreStage.IMPORTING_POSTERS,
                    processedAssets = totalAssetsToInstall,
                    totalAssets = totalAssetsToInstall,
                    processedRecords = 0,
                    totalRecords = totalRecordsToImport,
                    importedCount = installedCount,
                    skippedDuplicateCount = totalSkippedDuplicates,
                    remappedCount = totalRemapped,
                    message = "Merging posters and drafts into studio database…"
                )
            )

            try {
                database.withTransaction {
                    val existingAssetIdsInTx = database.importedBackgroundDao().getAllImportedBackgroundsOnce()
                        .mapTo(hashSetOf()) { it.id }
                    val existingDraftIdsInTx = database.posterDraftDao().getAllDraftsOnce()
                        .mapTo(hashSetOf()) { it.id }
                    val existingPosterIdsInTx = database.posterDao().getAllPostersOnce()
                        .mapTo(hashSetOf()) { it.id }

                    journal.plannedAssets.forEach { asset ->
                        if (asset.action != RestorePlannedAssetAction.REUSE_EXISTING) {
                            if (asset.targetAssetId in existingAssetIdsInTx) {
                                throw IllegalStateException("Concurrent background ID collision: ${asset.targetAssetId}")
                            }
                            database.importedBackgroundDao().insertRestoredBackgroundAbort(
                                ImportedBackgroundEntity(
                                    id = asset.targetAssetId,
                                    displayName = asset.displayName,
                                    category = asset.category,
                                    filePath = asset.targetMainFilePath,
                                    thumbnailPath = asset.targetThumbnailPath,
                                    widthPx = asset.widthPx,
                                    heightPx = asset.heightPx,
                                    fileFormat = asset.fileFormat,
                                    importedAtEpochMs = asset.importedAtEpochMs,
                                    attribution = asset.attribution,
                                    licenseInfo = asset.licenseInfo
                                )
                            )
                        }
                    }

                    journal.plannedPosters.forEach { poster ->
                        if (poster.action != RestorePlannedPosterAction.SKIP_DUPLICATE) {
                            if (poster.targetPosterId in existingPosterIdsInTx) {
                                throw IllegalStateException("Concurrent poster ID collision: ${poster.targetPosterId}")
                            }
                            database.posterDao().insertRestoredPosterAbort(
                                PosterEntity(
                                    id = poster.targetPosterId,
                                    title = poster.record.title,
                                    verseText = poster.record.verseText,
                                    reference = poster.record.reference,
                                    language = poster.record.language,
                                    reflection = poster.record.reflection,
                                    signature = poster.record.signature,
                                    backgroundKey = poster.backgroundKey,
                                    layoutPreset = poster.record.layoutPreset,
                                    aspectRatio = poster.record.aspectRatio,
                                    isFavorite = poster.record.isFavorite,
                                    createdAtEpochMs = poster.record.createdAtEpochMs,
                                    updatedAtEpochMs = poster.record.updatedAtEpochMs,
                                    backgroundType = poster.backgroundType,
                                    editorStateJson = poster.record.editorStateJson,
                                    exportedImagePath = null,
                                    exportedGalleryUri = null,
                                    thumbnailPath = null,
                                    sourceDraftId = poster.sourceDraftId
                                )
                            )
                        }
                    }

                    journal.plannedDrafts.forEach { draft ->
                        if (draft.action != RestorePlannedDraftAction.SKIP_DUPLICATE) {
                            if (draft.targetDraftId in existingDraftIdsInTx) {
                                throw IllegalStateException("Concurrent draft ID collision: ${draft.targetDraftId}")
                            }
                            database.posterDraftDao().insertRestoredDraftAbort(
                                PosterDraftEntity(
                                    id = draft.targetDraftId,
                                    verseText = draft.record.verseText,
                                    reference = draft.record.reference,
                                    language = draft.record.language,
                                    reflection = draft.record.reflection,
                                    signature = draft.record.signature,
                                    createdAtEpochMs = draft.record.createdAtEpochMs,
                                    updatedAtEpochMs = draft.record.updatedAtEpochMs,
                                    isActive = false, // Active Draft Protection: NEVER activate imported drafts
                                    selectedBackgroundId = draft.selectedBackgroundId,
                                    selectedBackgroundType = draft.selectedBackgroundType,
                                    editorStateJson = draft.record.editorStateJson
                                )
                            )
                        }
                    }

                    faultInjector.beforeStep(RestoreFaultPoint.INSIDE_ROOM_TRANSACTION_BEFORE_COMMIT, journal)
                }
                roomCommitted = true
            } catch (sim: SimulatedProcessInterruptionException) {
                throw sim
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                throw BackupRestoreException.DatabaseTransactionFailed(t)
            }

            onProgress?.invoke(
                RestoreProgress(
                    stage = RestoreStage.IMPORTING_DRAFTS,
                    processedAssets = totalAssetsToInstall,
                    totalAssets = totalAssetsToInstall,
                    processedRecords = totalRecordsToImport,
                    totalRecords = totalRecordsToImport,
                    importedCount = installedCount + totalRecordsToImport,
                    skippedDuplicateCount = totalSkippedDuplicates,
                    remappedCount = totalRemapped,
                    message = "Merged ${postersToImport.size} posters and ${draftsToImport.size} drafts cleanly."
                )
            )

            faultInjector.beforeStep(RestoreFaultPoint.AFTER_ROOM_COMMIT_BEFORE_JOURNAL_MARK, journal)

            journal = journal.copy(
                state = RestoreJournalState.ROOM_COMMITTED,
                updatedAtEpochMs = clockMs(),
                plannedPosters = journal.plannedPosters.map { it.copy(insertedVerified = true) },
                plannedDrafts = journal.plannedDrafts.map { it.copy(insertedVerified = true) }
            )
            journalStore.writeJournal(journal)

            faultInjector.beforeStep(RestoreFaultPoint.AFTER_ROOM_COMMITTED_BEFORE_PREFS, journal)

            // Finish Step 8–11 via shared idempotent post-commit finisher
            finishPostDbCommit(
                initialJournal = journal,
                onProgress = onProgress
            )
        } catch (sim: SimulatedProcessInterruptionException) {
            // Simulate abrupt OS process kill without running cleanup
            throw sim
        } catch (t: Throwable) {
            if (!roomCommitted) {
                withContext(NonCancellable) {
                    rollbackPreDbCommit(journal)
                }
            }
            if (t is CancellationException) {
                throw t
            }
            onProgress?.invoke(
                RestoreProgress(
                    stage = RestoreStage.FAILED,
                    message = t.message ?: "Restore failed safely."
                )
            )
            throw t
        }
    }

    suspend fun recoverPendingRestoreIfNeeded(
        onProgress: ((RestoreProgress) -> Unit)? = null
    ): RestoreRecoveryResult = withContext(ioDispatcher) {
        when (val readResult = journalStore.readActiveJournal()) {
            BackupRestoreJournalStore.JournalReadResult.None -> {
                RestoreRecoveryResult(
                    outcome = RestoreRecoveryOutcome.NO_PENDING_JOURNAL,
                    detailMessage = "No unfinished restore operations found."
                )
            }
            is BackupRestoreJournalStore.JournalReadResult.Corrupt -> {
                onProgress?.invoke(
                    RestoreProgress(
                        stage = RestoreStage.RECOVERY_REQUIRED,
                        message = "Corrupt restore journal quarantined safely; studio data unchanged."
                    )
                )
                journalStore.quarantineCorruptJournal(clockMs())
                journalStore.cleanupAllStageDirs()
                RestoreRecoveryResult(
                    outcome = RestoreRecoveryOutcome.CORRUPT_JOURNAL_QUARANTINED,
                    detailMessage = readResult.reason
                )
            }
            is BackupRestoreJournalStore.JournalReadResult.Loaded -> {
                val journal = readResult.journal
                onProgress?.invoke(
                    RestoreProgress(
                        stage = RestoreStage.RECOVERY_REQUIRED,
                        message = "Recovering interrupted restore operation ${journal.operationId}…"
                    )
                )

                val dbCommitted = when (journal.state) {
                    RestoreJournalState.ROOM_COMMITTED,
                    RestoreJournalState.APPLYING_PREFERENCES,
                    RestoreJournalState.VERIFYING,
                    RestoreJournalState.COMPLETED -> true
                    RestoreJournalState.ROOM_COMMITTING -> areAllPlannedDbInsertsPresent(journal)
                    else -> false
                }

                if (dbCommitted) {
                    try {
                        val updatedJournal = journal.copy(
                            state = if (journal.state == RestoreJournalState.ROOM_COMMITTING) {
                                RestoreJournalState.ROOM_COMMITTED
                            } else {
                                journal.state
                            },
                            updatedAtEpochMs = clockMs(),
                            plannedAssets = journal.plannedAssets.map { it.copy(installedVerified = true) },
                            plannedPosters = journal.plannedPosters.map { it.copy(insertedVerified = true) },
                            plannedDrafts = journal.plannedDrafts.map { it.copy(insertedVerified = true) }
                        )
                        val result = finishPostDbCommit(
                            initialJournal = updatedJournal,
                            onProgress = onProgress
                        )
                        RestoreRecoveryResult(
                            outcome = RestoreRecoveryOutcome.RESUMED_AND_COMPLETED,
                            operationId = journal.operationId,
                            restoredResult = result,
                            detailMessage = "Resumed and completed interrupted restore cleanly without duplicates."
                        )
                    } catch (t: Throwable) {
                        onProgress?.invoke(
                            RestoreProgress(
                                stage = RestoreStage.FAILED,
                                message = t.message ?: "Recovery verification failed."
                            )
                        )
                        RestoreRecoveryResult(
                            outcome = RestoreRecoveryOutcome.RECOVERY_FAILED,
                            operationId = journal.operationId,
                            detailMessage = t.message ?: "Recovery failed after Room commit."
                        )
                    }
                } else {
                    rollbackPreDbCommit(journal)
                    onProgress?.invoke(
                        RestoreProgress(
                            stage = RestoreStage.COMPLETED,
                            message = "Interrupted pre-commit restore rolled back cleanly; retry anytime."
                        )
                    )
                    RestoreRecoveryResult(
                        outcome = RestoreRecoveryOutcome.ROLLED_BACK_CLEANLY,
                        operationId = journal.operationId,
                        detailMessage = "Rolled back uncommitted temporary and restore-created files safely."
                    )
                }
            }
        }
    }

    private suspend fun finishPostDbCommit(
        initialJournal: RestoreJournal,
        onProgress: ((RestoreProgress) -> Unit)?
    ): RestoreResult {
        var journal = initialJournal
        val assetsToInstallCount = journal.plannedAssets.count { it.action != RestorePlannedAssetAction.REUSE_EXISTING }
        val postersToImportCount = journal.plannedPosters.count { it.action != RestorePlannedPosterAction.SKIP_DUPLICATE }
        val draftsToImportCount = journal.plannedDrafts.count { it.action != RestorePlannedDraftAction.SKIP_DUPLICATE }
        val totalRecords = postersToImportCount + draftsToImportCount
        val totalSkipped = (journal.plannedAssets.size - assetsToInstallCount) +
            (journal.plannedPosters.size - postersToImportCount) +
            (journal.plannedDrafts.size - draftsToImportCount)
        val totalRemapped = journal.plannedAssets.count { it.action == RestorePlannedAssetAction.INSTALL_REMAPPED } +
            journal.plannedPosters.count { it.action == RestorePlannedPosterAction.INSERT_NEW_ID } +
            journal.plannedDrafts.count { it.action == RestorePlannedDraftAction.INSERT_REMAPPED }

        // Apply preferences ONLY if explicitly authorized and not yet completed
        var prefsApplied = journal.preferencesPlan.preferencesApplied
        if (journal.preferencesPlan.hasAnyToApply && !prefsApplied) {
            onProgress?.invoke(
                RestoreProgress(
                    stage = RestoreStage.RESTORING_PREFERENCES,
                    processedAssets = assetsToInstallCount,
                    totalAssets = assetsToInstallCount,
                    processedRecords = totalRecords,
                    totalRecords = totalRecords,
                    importedCount = assetsToInstallCount + totalRecords,
                    skippedDuplicateCount = totalSkipped,
                    remappedCount = totalRemapped,
                    message = "Restoring authorized studio preferences…"
                )
            )
            journal = journal.copy(state = RestoreJournalState.APPLYING_PREFERENCES, updatedAtEpochMs = clockMs())
            journalStore.writeJournal(journal)

            try {
                journal.preferencesPlan.themeModeToApply?.let { raw ->
                    val mode = AppThemeMode.entries.firstOrNull { it.name == raw }
                    if (mode != null) preferencesRepository.setThemeMode(mode)
                }
                faultInjector.beforeStep(RestoreFaultPoint.MID_APPLY_PREFERENCES, journal)
                journal.preferencesPlan.defaultAspectRatioToApply?.let { raw ->
                    val ratio = AspectRatioPreset.STANDARD_PRESETS.firstOrNull { it.name == raw }
                    if (ratio != null) preferencesRepository.setDefaultAspectRatio(ratio)
                }
                journal.preferencesPlan.defaultLanguageToApply?.let { lang ->
                    if (lang in PosterDraft.SUPPORTED_LANGUAGES) {
                        preferencesRepository.setDefaultLanguage(lang)
                    }
                }
                prefsApplied = true
                journal = journal.copy(
                    updatedAtEpochMs = clockMs(),
                    preferencesPlan = journal.preferencesPlan.copy(preferencesApplied = true)
                )
                journalStore.writeJournal(journal)
            } catch (sim: SimulatedProcessInterruptionException) {
                throw sim
            } catch (t: Throwable) {
                val rolledBack = restorePriorPreferencesSafely(journal.preferencesPlan)
                // Room commit succeeded cleanly; remove journal so future backups/restores aren't blocked
                withContext(NonCancellable) {
                    journalStore.cleanupStageDir(journal.operationId)
                    journalStore.deleteActiveJournal()
                }
                throw BackupRestoreException.PreferencesRestoreFailed(rolledBack, t)
            }

            faultInjector.beforeStep(RestoreFaultPoint.AFTER_PREFS_BEFORE_VERIFY, journal)
        }

        // Verify post-restore DB references, asset SHA-256 digests, and exact Scripture preservation
        onProgress?.invoke(
            RestoreProgress(
                stage = RestoreStage.VERIFYING,
                processedAssets = assetsToInstallCount,
                totalAssets = assetsToInstallCount,
                processedRecords = totalRecords,
                totalRecords = totalRecords,
                importedCount = assetsToInstallCount + totalRecords,
                skippedDuplicateCount = totalSkipped,
                remappedCount = totalRemapped,
                message = "Verifying restored records, references, and hashes…"
            )
        )
        journal = journal.copy(state = RestoreJournalState.VERIFYING, updatedAtEpochMs = clockMs())
        journalStore.writeJournal(journal)

        verifyPostRestoreIntegrity(journal)

        faultInjector.beforeStep(RestoreFaultPoint.BEFORE_COMPLETE_JOURNAL, journal)

        journal = journal.copy(state = RestoreJournalState.COMPLETED, updatedAtEpochMs = clockMs())
        journalStore.writeJournal(journal)

        val result = RestoreResult(
            operationId = journal.operationId,
            postersImported = postersToImportCount,
            postersSkippedDuplicate = journal.plannedPosters.size - postersToImportCount,
            postersRemapped = journal.plannedPosters.count { it.action == RestorePlannedPosterAction.INSERT_NEW_ID },
            draftsImported = draftsToImportCount,
            draftsSkippedDuplicate = journal.plannedDrafts.size - draftsToImportCount,
            draftsRemapped = journal.plannedDrafts.count { it.action == RestorePlannedDraftAction.INSERT_REMAPPED },
            assetsInstalled = assetsToInstallCount,
            assetsReused = journal.plannedAssets.size - assetsToInstallCount,
            assetsRemapped = journal.plannedAssets.count { it.action == RestorePlannedAssetAction.INSTALL_REMAPPED },
            preferencesRestored = prefsApplied,
            warnings = journal.warnings,
            skippedItems = journal.skippedItems,
            activeDraftPreserved = true
        )

        journalStore.cleanupStageDir(journal.operationId)
        journalStore.deleteActiveJournal()

        onProgress?.invoke(
            RestoreProgress(
                stage = RestoreStage.COMPLETED,
                processedAssets = assetsToInstallCount,
                totalAssets = assetsToInstallCount,
                processedRecords = totalRecords,
                totalRecords = totalRecords,
                importedCount = result.totalImportedCount,
                skippedDuplicateCount = result.totalSkippedDuplicateCount,
                remappedCount = result.totalRemappedCount,
                message = "Merge restore completed cleanly."
            )
        )

        return result
    }

    private suspend fun areAllPlannedDbInsertsPresent(journal: RestoreJournal): Boolean {
        return database.withTransaction {
            val assetsOk = journal.plannedAssets
                .filter { it.action != RestorePlannedAssetAction.REUSE_EXISTING }
                .all { database.importedBackgroundDao().getImportedBackgroundById(it.targetAssetId) != null }
            val postersOk = journal.plannedPosters
                .filter { it.action != RestorePlannedPosterAction.SKIP_DUPLICATE }
                .all { database.posterDao().getPosterById(it.targetPosterId) != null }
            val draftsOk = journal.plannedDrafts
                .filter { it.action != RestorePlannedDraftAction.SKIP_DUPLICATE }
                .all { database.posterDraftDao().getDraftById(it.targetDraftId) != null }
            assetsOk && postersOk && draftsOk
        }
    }

    private suspend fun verifyPostRestoreIntegrity(journal: RestoreJournal) {
        // 1. Verify every installed asset exists on disk and matches expected SHA-256
        for (asset in journal.plannedAssets) {
            if (asset.action == RestorePlannedAssetAction.REUSE_EXISTING) continue
            val mainFile = resolveConfinedTargetFile(
                path = asset.targetMainFilePath,
                expectedSubdir = "imported_backgrounds"
            ) ?: throw BackupRestoreException.VerificationFailed(
                "Installed asset '${asset.targetAssetId}' target path is outside managed storage."
            )
            if (!mainFile.exists() || !mainFile.isFile) {
                throw BackupRestoreException.VerificationFailed(
                    "Installed asset '${asset.targetAssetId}' file missing after restore."
                )
            }
            val (actualLen, actualSha) = streamFileLengthAndSha256(mainFile)
            if (actualLen != asset.byteLength || !actualSha.equals(asset.expectedSha256, ignoreCase = true)) {
                throw BackupRestoreException.VerificationFailed(
                    "Installed asset '${asset.targetAssetId}' checksum verification failed."
                )
            }
        }

        // 2. Verify all planned Room rows exist with exact verbatim UTF-8 content and valid active draft state
        database.withTransaction {
            val allBgIds = database.importedBackgroundDao().getAllImportedBackgroundsOnce()
                .mapTo(hashSetOf()) { it.id }

            journal.plannedAssets.forEach { asset ->
                if (asset.targetAssetId !in allBgIds) {
                    throw BackupRestoreException.VerificationFailed(
                        "Background '${asset.targetAssetId}' missing from database."
                    )
                }
            }

            journal.plannedDrafts.forEach { draft ->
                if (draft.action != RestorePlannedDraftAction.SKIP_DUPLICATE) {
                    val saved = database.posterDraftDao().getDraftById(draft.targetDraftId)
                        ?: throw BackupRestoreException.VerificationFailed(
                            "Restored draft '${draft.targetDraftId}' missing from database."
                        )
                    if (saved.isActive) {
                        throw BackupRestoreException.VerificationFailed(
                            "Restored draft '${draft.targetDraftId}' was unexpectedly marked active."
                        )
                    }
                    if (saved.verseText != draft.record.verseText ||
                        saved.reference != draft.record.reference ||
                        saved.reflection != draft.record.reflection ||
                        saved.signature != draft.record.signature ||
                        saved.editorStateJson != draft.record.editorStateJson
                    ) {
                        throw BackupRestoreException.VerificationFailed(
                            "Restored draft '${draft.targetDraftId}' content mismatch."
                        )
                    }
                }
            }

            journal.plannedPosters.forEach { poster ->
                if (poster.action != RestorePlannedPosterAction.SKIP_DUPLICATE) {
                    val saved = database.posterDao().getPosterById(poster.targetPosterId)
                        ?: throw BackupRestoreException.VerificationFailed(
                            "Restored poster #${poster.targetPosterId} missing from database."
                        )
                    if (saved.title != poster.record.title ||
                        saved.verseText != poster.record.verseText ||
                        saved.reference != poster.record.reference ||
                        saved.reflection != poster.record.reflection ||
                        saved.signature != poster.record.signature ||
                        saved.editorStateJson != poster.record.editorStateJson
                    ) {
                        throw BackupRestoreException.VerificationFailed(
                            "Restored poster #${poster.targetPosterId} content mismatch."
                        )
                    }
                    if (saved.backgroundType == "IMPORTED" && saved.backgroundKey !in allBgIds) {
                        throw BackupRestoreException.VerificationFailed(
                            "Restored poster #${poster.targetPosterId} has dangling background reference '${saved.backgroundKey}'."
                        )
                    }
                }
            }
        }
    }

    private suspend fun rollbackPreDbCommit(journal: RestoreJournal) {
        val dbReferencedPaths = runCatching {
            database.withTransaction {
                buildSet {
                    database.importedBackgroundDao().getAllImportedBackgroundsOnce().forEach { bg ->
                        add(bg.filePath)
                        add(bg.thumbnailPath)
                    }
                    database.posterDao().getAllPostersOnce().forEach { p ->
                        p.exportedImagePath?.let(::add)
                        p.thumbnailPath?.let(::add)
                    }
                }
            }
        }.getOrElse { emptySet() }

        // Only delete files proven to have been created exclusively by this restore session AND unreferenced by Room
        journal.plannedAssets.forEach { asset ->
            if (asset.createdByOperation) {
                deleteIfOwnedAndUnreferenced(asset.targetMainFilePath, dbReferencedPaths)
                deleteIfOwnedAndUnreferenced("${asset.targetMainFilePath}.tmp", dbReferencedPaths)
                deleteIfOwnedAndUnreferenced(asset.targetThumbnailPath, dbReferencedPaths)
                deleteIfOwnedAndUnreferenced("${asset.targetThumbnailPath}.tmp", dbReferencedPaths)
            }
        }

        if (journal.preferencesPlan.restoreRequested) {
            restorePriorPreferencesSafely(journal.preferencesPlan)
        }

        journalStore.cleanupStageDir(journal.operationId)
        journalStore.deleteActiveJournal()
    }

    private fun deleteIfOwnedAndUnreferenced(path: String, dbReferencedPaths: Set<String>) {
        if (path.isBlank() || path in dbReferencedPaths) return
        val confined = resolveConfinedTargetFile(path, "imported_backgrounds")
            ?: resolveConfinedTargetFile(path, "imported_thumbnails")
            ?: return
        if (confined.exists()) {
            runCatching { confined.delete() }
        }
    }

    private fun resolveConfinedTargetFile(path: String, expectedSubdir: String): File? {
        if (path.isBlank()) return null
        return runCatching {
            val baseCanonical = File(context.filesDir, expectedSubdir).canonicalPath
            val candidate = File(path).canonicalFile
            if (candidate.path.startsWith("$baseCanonical${File.separator}")) {
                candidate
            } else {
                null
            }
        }.getOrNull()
    }

    private suspend fun restorePriorPreferencesSafely(plan: RestorePreferencesPlan): Boolean {
        var allSucceeded = true
        plan.priorThemeMode?.let { priorTheme ->
            val mode = AppThemeMode.entries.firstOrNull { it.name == priorTheme }
            if (mode != null && runCatching { preferencesRepository.setThemeMode(mode) }.isFailure) {
                allSucceeded = false
            }
        }
        plan.priorDefaultAspectRatio?.let { priorRatio ->
            val ratio = AspectRatioPreset.entries.firstOrNull { it.name == priorRatio }
            if (ratio != null && runCatching { preferencesRepository.setDefaultAspectRatio(ratio) }.isFailure) {
                allSucceeded = false
            }
        }
        plan.priorDefaultLanguage?.let { priorLang ->
            if (runCatching { preferencesRepository.setDefaultLanguage(priorLang) }.isFailure) {
                allSucceeded = false
            }
        }
        return allSucceeded
    }

    private suspend fun stageAssetsFromArchive(
        sourceUri: Uri,
        plannedAssets: List<RestorePlannedAsset>,
        stageDir: File
    ): Map<String, File> {
        if (plannedAssets.isEmpty()) return emptyMap()
        stageDir.mkdirs()

        val expectedByArchivePath = plannedAssets.associateBy { it.archivePath }
        val stagedByTargetId = linkedMapOf<String, File>()
        val seenArchivePaths = hashSetOf<String>()
        val rawInput = context.contentResolver.openInputStream(sourceUri)
            ?: throw BackupRestoreException.ArchiveChangedSincePreview()

        val buffer = ByteArray(BackupFormatSpec.STREAM_BUFFER_BYTES)
        rawInput.use { input ->
            val bounded = BoundedStream(input, securityBounds.maxArchiveBytes)
            ZipInputStream(BufferedInputStream(bounded, BackupFormatSpec.STREAM_BUFFER_BYTES)).use { zis ->
                while (true) {
                    coroutineContext.ensureActive()
                    val entry = zis.nextEntry ?: break
                    val planned = expectedByArchivePath[entry.name]
                    if (planned == null) {
                        zis.closeEntry()
                        continue
                    }
                    if (!seenArchivePaths.add(entry.name)) {
                        throw BackupRestoreException.AssetInstallationFailed(planned.originalAssetId)
                    }

                    val stageTarget = File(stageDir, "${planned.targetAssetId}.staged")
                    val digest = MessageDigest.getInstance("SHA-256")
                    var totalBytes = 0L

                    BufferedOutputStream(FileOutputStream(stageTarget), BackupFormatSpec.STREAM_BUFFER_BYTES).use { out ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > securityBounds.maxSingleAssetBytes) {
                                throw BackupRestoreException.AssetInstallationFailed(planned.originalAssetId)
                            }
                            digest.update(buffer, 0, read)
                            out.write(buffer, 0, read)
                        }
                        out.flush()
                    }
                    zis.closeEntry()

                    val sha = BackupArchiveCodec.formatSha256Hex(digest.digest())
                    if (totalBytes != planned.byteLength || !sha.equals(planned.expectedSha256, ignoreCase = true)) {
                        throw BackupRestoreException.AssetInstallationFailed(planned.originalAssetId)
                    }
                    stagedByTargetId[planned.targetAssetId] = stageTarget
                }
            }
        }

        plannedAssets.forEach { asset ->
            if (asset.targetAssetId !in stagedByTargetId) {
                throw BackupRestoreException.AssetInstallationFailed(asset.originalAssetId)
            }
        }
        return stagedByTargetId
    }

    private suspend fun installVerifiedAssetAndThumbnail(
        plannedAsset: RestorePlannedAsset,
        stagedFile: File
    ) {
        val mainTarget = resolveConfinedTargetFile(
            path = plannedAsset.targetMainFilePath,
            expectedSubdir = "imported_backgrounds"
        ) ?: throw BackupRestoreException.AssetInstallationFailed(
            plannedAsset.originalAssetId,
            IllegalArgumentException("Target main asset path escaped app-private storage.")
        )
        val thumbTarget = resolveConfinedTargetFile(
            path = plannedAsset.targetThumbnailPath,
            expectedSubdir = "imported_thumbnails"
        ) ?: throw BackupRestoreException.AssetInstallationFailed(
            plannedAsset.originalAssetId,
            IllegalArgumentException("Target thumbnail path escaped app-private storage.")
        )
        mainTarget.parentFile?.mkdirs()
        thumbTarget.parentFile?.mkdirs()

        // Guard against overwriting any existing permanent file
        if (mainTarget.exists() || thumbTarget.exists()) {
            throw BackupRestoreException.AssetInstallationFailed(
                plannedAsset.originalAssetId,
                IllegalStateException("Destination image file already exists; overwrite refused.")
            )
        }

        // Revalidate staged SHA-256 right before copy
        val (stagedLen, stagedSha) = streamFileLengthAndSha256(stagedFile)
        if (stagedLen != plannedAsset.byteLength || !stagedSha.equals(plannedAsset.expectedSha256, ignoreCase = true)) {
            throw BackupRestoreException.AssetInstallationFailed(plannedAsset.originalAssetId)
        }

        val mainTemp = File("${mainTarget.absolutePath}.tmp")
        val thumbTemp = File("${thumbTarget.absolutePath}.tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BackupFormatSpec.STREAM_BUFFER_BYTES)
            var copiedBytes = 0L

            BufferedInputStream(FileInputStream(stagedFile), buffer.size).use { input ->
                BufferedOutputStream(FileOutputStream(mainTemp), buffer.size).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        copiedBytes += read
                    }
                    output.flush()
                }
            }

            val copiedSha = BackupArchiveCodec.formatSha256Hex(digest.digest())
            if (copiedBytes != plannedAsset.byteLength || !copiedSha.equals(plannedAsset.expectedSha256, ignoreCase = true)) {
                throw BackupRestoreException.AssetInstallationFailed(plannedAsset.originalAssetId)
            }

            // Re-check right before move so we never overwrite anything created concurrently
            if (mainTarget.exists()) {
                throw BackupRestoreException.AssetInstallationFailed(plannedAsset.originalAssetId)
            }
            Files.move(mainTemp.toPath(), mainTarget.toPath())

            // Post-install SHA-256 check on final file path
            val (installedLen, installedSha) = streamFileLengthAndSha256(mainTarget)
            if (installedLen != plannedAsset.byteLength || !installedSha.equals(plannedAsset.expectedSha256, ignoreCase = true)) {
                throw BackupRestoreException.AssetInstallationFailed(plannedAsset.originalAssetId)
            }

            generateThumbnailFile(
                sourceFile = mainTarget,
                targetTempFile = thumbTemp,
                targetFile = thumbTarget,
                sourceWidth = plannedAsset.widthPx,
                sourceHeight = plannedAsset.heightPx,
                assetId = plannedAsset.originalAssetId
            )
        } catch (t: Throwable) {
            runCatching { mainTemp.delete() }
            runCatching { thumbTemp.delete() }
            if (t is SimulatedProcessInterruptionException || t is CancellationException || t is BackupRestoreException) {
                throw t
            }
            throw BackupRestoreException.AssetInstallationFailed(plannedAsset.originalAssetId, t)
        }
    }

    private fun generateThumbnailFile(
        sourceFile: File,
        targetTempFile: File,
        targetFile: File,
        sourceWidth: Int,
        sourceHeight: Int,
        assetId: String
    ) {
        val sampleSize = ImportedBackgroundStorageManager.calculateInSampleSize(
            width = sourceWidth,
            height = sourceHeight,
            reqMaxEdge = ImportedBackgroundStorageManager.THUMBNAIL_MAX_EDGE_PX
        )
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = runCatching {
            BitmapFactory.decodeFile(sourceFile.absolutePath, opts)
        }.getOrNull() ?: throw BackupRestoreException.AssetInstallationFailed(assetId)

        var scaled: Bitmap? = null
        try {
            val longest = maxOf(decoded.width, decoded.height)
            val bitmapToSave = if (longest > ImportedBackgroundStorageManager.THUMBNAIL_MAX_EDGE_PX) {
                val ratio = ImportedBackgroundStorageManager.THUMBNAIL_MAX_EDGE_PX.toFloat() / longest.toFloat()
                val targetW = maxOf(1, (decoded.width * ratio).toInt())
                val targetH = maxOf(1, (decoded.height * ratio).toInt())
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also { scaled = it }
            } else {
                decoded
            }
            FileOutputStream(targetTempFile).use { out ->
                if (!bitmapToSave.compress(Bitmap.CompressFormat.JPEG, 82, out)) {
                    throw BackupRestoreException.AssetInstallationFailed(assetId)
                }
            }
            if (targetFile.exists()) {
                throw BackupRestoreException.AssetInstallationFailed(assetId)
            }
            Files.move(targetTempFile.toPath(), targetFile.toPath())
        } finally {
            scaled?.let { scaledBitmap ->
                if (scaledBitmap !== decoded) {
                    scaledBitmap.recycle()
                }
            }
            decoded.recycle()
        }
    }

    private suspend fun computeExistingBackgroundHashes(
        existing: List<ImportedBackgroundEntity>
    ): Map<String, String?> {
        val result = HashMap<String, String?>(existing.size)
        for (bg in existing) {
            coroutineContext.ensureActive()
            val file = File(bg.filePath)
            result[bg.id] = if (file.exists() && file.isFile) {
                runCatching { streamFileLengthAndSha256(file).second }.getOrNull()
            } else {
                null
            }
        }
        return result
    }

    private suspend fun computeUriSha256Bounded(uri: Uri): String {
        val raw = context.contentResolver.openInputStream(uri)
            ?: throw BackupRestoreException.ArchiveChangedSincePreview()
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BackupFormatSpec.STREAM_BUFFER_BYTES)
        raw.use { input ->
            val bounded = BoundedStream(input, securityBounds.maxArchiveBytes)
            while (true) {
                coroutineContext.ensureActive()
                val read = bounded.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return BackupArchiveCodec.formatSha256Hex(digest.digest())
    }

    private suspend fun streamFileLengthAndSha256(file: File): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BackupFormatSpec.STREAM_BUFFER_BYTES)
        var total = 0L
        BufferedInputStream(FileInputStream(file), buffer.size).use { input ->
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
                total += read
            }
        }
        return total to BackupArchiveCodec.formatSha256Hex(digest.digest())
    }

    private class BoundedStream(
        delegate: InputStream,
        private val maxBytes: Long
    ) : FilterInputStream(delegate) {
        private var bytesRead = 0L

        override fun read(): Int {
            val v = `in`.read()
            if (v >= 0) {
                bytesRead++
                if (bytesRead > maxBytes) {
                    throw IOException("Archive exceeds max size limit.")
                }
            }
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = `in`.read(b, off, len)
            if (count > 0) {
                bytesRead += count
                if (bytesRead > maxBytes) {
                    throw IOException("Archive exceeds max size limit.")
                }
            }
            return count
        }
    }
}
