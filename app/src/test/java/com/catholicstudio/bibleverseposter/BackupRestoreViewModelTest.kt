package com.catholicstudio.bibleverseposter

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.domain.model.BackupExportException
import com.catholicstudio.bibleverseposter.domain.model.BackupExportProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupExportResult
import com.catholicstudio.bibleverseposter.domain.model.BackupExportStage
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionPreview
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionStatus
import com.catholicstudio.bibleverseposter.domain.model.BackupLocalSummary
import com.catholicstudio.bibleverseposter.domain.model.BackupManifest
import com.catholicstudio.bibleverseposter.domain.model.BackupPreferencesRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupRestoreException
import com.catholicstudio.bibleverseposter.domain.model.RestoreConfirmationRequest
import com.catholicstudio.bibleverseposter.domain.model.RestorePreview
import com.catholicstudio.bibleverseposter.domain.model.RestoreProgress
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryOutcome
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryResult
import com.catholicstudio.bibleverseposter.domain.model.RestoreResult
import com.catholicstudio.bibleverseposter.domain.model.RestoreStage
import com.catholicstudio.bibleverseposter.domain.repository.BackupRepository
import com.catholicstudio.bibleverseposter.ui.screens.settings.BackupActiveOperation
import com.catholicstudio.bibleverseposter.ui.screens.settings.BackupRestoreViewModel
import com.catholicstudio.bibleverseposter.ui.screens.settings.resolve
import com.example.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupRestoreViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `duplicate action calls are blocked while export or restore is active`() = runTest(testDispatcher) {
        val exportGate = CompletableDeferred<Result<BackupExportResult>>()
        val restoreGate = CompletableDeferred<Result<RestoreResult>>()
        val fakeRepo = ControlledFakeBackupRepository(
            exportGate = exportGate,
            restoreGate = restoreGate
        )
        val viewModel = BackupRestoreViewModel(fakeRepo, ioDispatcher = testDispatcher, clockMs = { 1_766_000_000_000L })
        advanceUntilIdle()

        // 1. Trigger Create Backup -> emits SAF filename
        viewModel.onCreateBackupClicked()
        advanceUntilIdle()
        val suggested = viewModel.uiState.value.pendingCreateDocumentName
        assertNotNull(suggested)
        assertTrue(suggested!!.endsWith(".zip"))
        viewModel.onCreateDocumentPickerLaunched()

        // Start export, hold at WRITING_ARCHIVE progress
        val destUri = Uri.parse("content://com.example.docs/backup.zip")
        viewModel.onExportDestinationSelected(destUri)
        testDispatcher.scheduler.runCurrent()

        assertTrue(viewModel.uiState.value.isBusy)
        assertEquals(BackupActiveOperation.EXPORTING, viewModel.uiState.value.activeOperation)
        assertFalse(viewModel.uiState.value.canStartBackupOrImport)

        // Attempt duplicate actions while busy -> ignored completely
        viewModel.onCreateBackupClicked()
        viewModel.onImportBackupClicked()
        viewModel.onExportDestinationSelected(destUri)
        viewModel.onBackupArchiveSelected(Uri.parse("content://com.example.docs/other.zip"))
        testDispatcher.scheduler.runCurrent()

        assertEquals(1, fakeRepo.createCalls)
        assertEquals(0, fakeRepo.previewCalls)
        assertNull(viewModel.uiState.value.pendingCreateDocumentName)
        assertFalse(viewModel.uiState.value.launchOpenDocumentPicker)

        // Complete export
        exportGate.complete(
            Result.success(
                BackupExportResult(
                    manifest = BackupManifest(
                        appVersionName = "1.0",
                        appVersionCode = 1,
                        createdAtEpochMs = 1_766_000_000_000L,
                        posterCount = 3,
                        draftCount = 1,
                        importedBackgroundCount = 2,
                        hasPreferences = true,
                        dataSha256 = "abc",
                        dataByteLength = 256L,
                        assets = emptyList()
                    ),
                    archiveByteCount = 4096L,
                    destinationUri = destUri.toString()
                )
            )
        )
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isBusy)
        assertEquals(3, viewModel.uiState.value.lastExportResult?.manifest?.posterCount)

        // 2. Preview backup -> preferences disabled by default, no auto restore
        val sourceUri = Uri.parse("content://com.example.docs/import.zip")
        viewModel.onBackupArchiveSelected(sourceUri)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showPreviewSheet)
        assertFalse(viewModel.uiState.value.restorePreferencesChecked)
        assertEquals(0, fakeRepo.executeRestoreCalls)

        // Confirm restore -> observe progress stage before completion + block duplicate restore calls
        viewModel.onRequestRestoreConfirmation()
        assertTrue(viewModel.uiState.value.showConfirmRestoreDialog)
        viewModel.onConfirmExecuteRestore()
        testDispatcher.scheduler.runCurrent()

        assertTrue(viewModel.uiState.value.isBusy)
        assertEquals(BackupActiveOperation.RESTORING, viewModel.uiState.value.activeOperation)
        assertEquals(1, fakeRepo.executeRestoreCalls)

        // Duplicate confirm or recovery click while busy -> blocked
        viewModel.onConfirmExecuteRestore()
        viewModel.onRecoverInterruptedRestoreClicked()
        testDispatcher.scheduler.runCurrent()
        assertEquals(1, fakeRepo.executeRestoreCalls)
        assertEquals(0, fakeRepo.recoveryCalls)

        restoreGate.complete(
            Result.success(
                RestoreResult(
                    operationId = "op-1",
                    postersImported = 2,
                    postersSkippedDuplicate = 1,
                    postersRemapped = 0,
                    draftsImported = 1,
                    draftsSkippedDuplicate = 0,
                    draftsRemapped = 0,
                    assetsInstalled = 1,
                    assetsReused = 0,
                    assetsRemapped = 0,
                    preferencesRestored = false,
                    activeDraftPreserved = true
                )
            )
        )
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isBusy)
        assertEquals(2, viewModel.uiState.value.lastRestoreResult?.postersImported)
    }

    @Test
    fun `all error scenarios produce user-friendly localized messages without raw stack traces or filesystem paths`() =
        runTest(testDispatcher) {
            val fakeRepo = ControlledFakeBackupRepository()
            val viewModel = BackupRestoreViewModel(fakeRepo, ioDispatcher = testDispatcher)
            advanceUntilIdle()

            // SAF cancellation on export & import
            viewModel.onExportDestinationSelected(null)
            assertEquals(
                context.getString(R.string.backup_export_cancelled_msg),
                viewModel.uiState.value.statusNotice?.resolve(context)
            )
            viewModel.onBackupArchiveSelected(null)
            assertEquals(
                context.getString(R.string.backup_import_cancelled_msg),
                viewModel.uiState.value.statusNotice?.resolve(context)
            )

            // Missing asset with sensitive /data/user/0/... path MUST NOT leak into UI error message!
            fakeRepo.nextExportResult = Result.failure(
                BackupExportException.MissingImportedAsset(
                    assetId = "bg_1",
                    missingPath = "/data/user/0/com.catholicstudio.bibleverseposter/files/imported_backgrounds/secret.png"
                )
            )
            viewModel.onExportDestinationSelected(Uri.parse("content://docs/a.zip"))
            advanceUntilIdle()
            val missingAssetMsg = viewModel.uiState.value.errorMessage?.resolve(context).orEmpty()
            assertEquals(context.getString(R.string.backup_error_export_missing_asset), missingAssetMsg)
            assertFalse(missingAssetMsg.contains("/data/"))

            // Insufficient storage (ENOSPC cause)
            fakeRepo.nextExportResult = Result.failure(
                BackupExportException.InsufficientStorageOrWriteError(IOException("write failed: ENOSPC (No space left on device)"))
            )
            viewModel.onExportDestinationSelected(Uri.parse("content://docs/b.zip"))
            advanceUntilIdle()
            assertEquals(
                context.getString(R.string.backup_error_insufficient_storage),
                viewModel.uiState.value.errorMessage?.resolve(context)
            )

            // Permission failure (SecurityException)
            fakeRepo.nextExportResult = Result.failure(
                BackupExportException.DestinationOpenFailed(SecurityException("Permission Denial"))
            )
            viewModel.onExportDestinationSelected(Uri.parse("content://docs/c.zip"))
            advanceUntilIdle()
            assertEquals(
                context.getString(R.string.backup_error_permission_denied),
                viewModel.uiState.value.errorMessage?.resolve(context)
            )

            // Restore failures: ArchiveChangedSincePreview & PreferencesRestoreFailed(rolledBackPriorPrefs = true)
            val previewUri = Uri.parse("content://docs/valid.zip")
            viewModel.onBackupArchiveSelected(previewUri)
            advanceUntilIdle()
            fakeRepo.nextRestoreResult = Result.failure(BackupRestoreException.ArchiveChangedSincePreview())
            viewModel.onConfirmExecuteRestore()
            advanceUntilIdle()
            assertEquals(
                context.getString(R.string.backup_error_archive_changed),
                viewModel.uiState.value.errorMessage?.resolve(context)
            )

            viewModel.onBackupArchiveSelected(previewUri)
            advanceUntilIdle()
            fakeRepo.nextRestoreResult = Result.failure(
                BackupRestoreException.PreferencesRestoreFailed(rolledBackPriorPrefs = true, cause = IOException("/data/datastore failure"))
            )
            viewModel.onConfirmExecuteRestore()
            advanceUntilIdle()
            val prefFailMsg = viewModel.uiState.value.errorMessage?.resolve(context).orEmpty()
            assertEquals(context.getString(R.string.backup_error_restore_prefs_rolled_back), prefFailMsg)
            assertFalse(prefFailMsg.contains("/data/"))
        }

    @Test
    fun `english and tagalog string resources resolve cleanly for all backup and restore UI keys`() {
        val enContext = localizedContext(Locale.ENGLISH)
        val tlContext = localizedContext(Locale.forLanguageTag("tl"))

        val simpleStringIds = listOf(
            R.string.settings_backup_title,
            R.string.settings_backup_subtitle,
            R.string.backup_summary_posters_label,
            R.string.backup_summary_drafts_label,
            R.string.backup_summary_backgrounds_label,
            R.string.backup_summary_format_label,
            R.string.backup_privacy_note,
            R.string.backup_create_button,
            R.string.backup_import_button,
            R.string.backup_recovery_required_title,
            R.string.backup_recovery_required_body,
            R.string.backup_recover_action,
            R.string.backup_recovery_rolled_back_title,
            R.string.backup_recovery_rolled_back_body,
            R.string.backup_recovery_quarantined_title,
            R.string.backup_recovery_quarantined_body,
            R.string.backup_recovery_failed_title,
            R.string.backup_recovery_failed_body,
            R.string.backup_preview_sheet_title,
            R.string.backup_preview_status_valid,
            R.string.backup_preview_status_warnings,
            R.string.backup_preview_status_invalid,
            R.string.backup_preview_status_unsupported,
            R.string.backup_preview_merge_only_title,
            R.string.backup_preview_merge_only_body,
            R.string.backup_preview_active_draft_protected,
            R.string.backup_preview_prefs_checkbox_label,
            R.string.backup_preview_prefs_checkbox_helper,
            R.string.backup_preview_restore_button,
            R.string.backup_confirm_dialog_title,
            R.string.backup_confirm_dialog_prefs_on,
            R.string.backup_confirm_dialog_prefs_off,
            R.string.backup_confirm_action,
            R.string.backup_export_cancelled_msg,
            R.string.backup_import_cancelled_msg,
            R.string.backup_error_permission_denied,
            R.string.backup_error_insufficient_storage,
            R.string.backup_error_archive_changed,
            R.string.backup_error_restore_prefs_rolled_back
        )

        simpleStringIds.forEach { resId ->
            val en = enContext.getString(resId)
            val tl = tlContext.getString(resId)
            assertTrue("Missing English text for $resId", en.isNotBlank())
            assertTrue("Missing Tagalog text for $resId", tl.isNotBlank())
            assertTrue("Expected distinct Tagalog translation for $resId", en != tl)
        }

        // Verify formatted strings with placeholders in both locales
        assertTrue(tlContext.getString(R.string.settings_backup_badge, 1).contains("1"))
        assertTrue(tlContext.getString(R.string.backup_export_success_body, 1, 2, 3, 4, "12 KB").contains("12 KB"))
        assertTrue(tlContext.getString(R.string.backup_restore_success_body, 2, 1, 1, 3, 1).contains("3"))
        assertTrue(tlContext.getString(R.string.backup_confirm_dialog_body, 2, 1, 1).contains("2"))
        assertTrue(enContext.getString(R.string.backup_progress_restore_assets, 1, 2).contains("1 / 2"))
        assertTrue(tlContext.getString(R.string.backup_progress_restore_assets, 1, 2).contains("1 / 2"))
    }

    private fun localizedContext(locale: Locale): Context {
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    private class ControlledFakeBackupRepository(
        private val exportGate: CompletableDeferred<Result<BackupExportResult>>? = null,
        private val restoreGate: CompletableDeferred<Result<RestoreResult>>? = null
    ) : BackupRepository {
        var createCalls = 0
        var previewCalls = 0
        var executeRestoreCalls = 0
        var recoveryCalls = 0

        var nextExportResult: Result<BackupExportResult> = Result.failure(IllegalStateException("Unset"))
        var nextRestoreResult: Result<RestoreResult> = Result.failure(IllegalStateException("Unset"))

        private val summaryFlow = MutableStateFlow(
            BackupLocalSummary(posterCount = 3, draftCount = 1, importedBackgroundCount = 2)
        )
        private val _exportProgress = MutableStateFlow<BackupExportProgress?>(null)
        private val _inspectionProgress = MutableStateFlow<BackupInspectionProgress?>(null)
        private val _restoreProgress = MutableStateFlow<RestoreProgress?>(null)

        override val exportProgress: StateFlow<BackupExportProgress?> = _exportProgress.asStateFlow()
        override val inspectionProgress: StateFlow<BackupInspectionProgress?> = _inspectionProgress.asStateFlow()
        override val restoreProgress: StateFlow<RestoreProgress?> = _restoreProgress.asStateFlow()

        override fun observeLocalBackupSummary(): Flow<BackupLocalSummary> = summaryFlow
        override suspend fun collectLocalBackupSummary(): Result<BackupLocalSummary> = Result.success(summaryFlow.value)

        override suspend fun createBackupToUri(
            destinationUri: Uri?,
            onProgress: ((BackupExportProgress) -> Unit)?
        ): Result<BackupExportResult> {
            createCalls++
            val progress = BackupExportProgress(BackupExportStage.WRITING_ARCHIVE, 1, 2, "Writing")
            _exportProgress.value = progress
            onProgress?.invoke(progress)
            return if (exportGate != null && !exportGate.isCompleted) {
                exportGate.await()
            } else {
                nextExportResult
            }
        }

        override suspend fun inspectBackupUri(
            sourceUri: Uri?,
            onProgress: ((BackupInspectionProgress) -> Unit)?
        ): Result<BackupInspectionPreview> = Result.failure(UnsupportedOperationException())

        override suspend fun prepareRestorePreview(
            sourceUri: Uri?,
            restorePreferences: Boolean,
            onProgress: ((BackupInspectionProgress) -> Unit)?
        ): Result<RestorePreview> {
            previewCalls++
            return Result.success(
                RestorePreview(
                    sourceUri = sourceUri.toString(),
                    archiveSha256 = "sha256-test",
                    isEligibleToRestore = true,
                    inspectionStatus = BackupInspectionStatus.VALID,
                    backupFormatVersion = BackupFormatSpec.CURRENT_FORMAT_VERSION,
                    appVersionName = "1.0",
                    postersToImportCount = 2,
                    draftsToImportCount = 1,
                    importedBackgroundsToImportCount = 1,
                    hasExistingActiveDraft = true,
                    activeDraftProtected = true,
                    preferencesAvailable = true,
                    restorePreferencesSelected = restorePreferences,
                    preferencesSummary = BackupPreferencesRecord("DARK", "RATIO_16_9", "Tagalog")
                )
            )
        }

        override suspend fun executeRestore(
            request: RestoreConfirmationRequest,
            onProgress: ((RestoreProgress) -> Unit)?
        ): Result<RestoreResult> {
            executeRestoreCalls++
            val p = RestoreProgress(RestoreStage.IMPORTING_POSTERS, 1, 1, 1, 3, message = "Importing")
            _restoreProgress.value = p
            onProgress?.invoke(p)
            return if (restoreGate != null && !restoreGate.isCompleted) {
                restoreGate.await()
            } else {
                nextRestoreResult
            }
        }

        override suspend fun recoverPendingRestoreIfNeeded(): RestoreRecoveryResult {
            recoveryCalls++
            return RestoreRecoveryResult(RestoreRecoveryOutcome.NO_PENDING_JOURNAL)
        }

        override fun hasPendingRestoreJournal(): Boolean = false
        override fun clearExportProgress() { _exportProgress.value = null }
        override fun clearInspectionProgress() { _inspectionProgress.value = null }
        override fun clearRestoreProgress() { _restoreProgress.value = null }
    }
}
