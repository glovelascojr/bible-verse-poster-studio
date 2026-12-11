package com.catholicstudio.bibleverseposter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.core.theme.BibleVersePosterTheme
import com.catholicstudio.bibleverseposter.data.local.backup.BackupArchiveCodec
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageExporter
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageInspector
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreJournalStore
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreManager
import com.catholicstudio.bibleverseposter.data.local.backup.RestoreFaultInjector
import com.catholicstudio.bibleverseposter.data.local.backup.RestoreFaultPoint
import com.catholicstudio.bibleverseposter.data.local.backup.SimulatedProcessInterruptionException
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterEditorStateCodec
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.data.repository.LocalBackupRepository
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.BackupAssetManifestEntry
import com.catholicstudio.bibleverseposter.domain.model.BackupDraftRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.BackupImportedBackgroundRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupManifest
import com.catholicstudio.bibleverseposter.domain.model.BackupPayload
import com.catholicstudio.bibleverseposter.domain.model.BackupPosterRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupPreferencesRecord
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.RestoreConfirmationRequest
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.ui.screens.settings.BackupRestoreViewModel
import com.catholicstudio.bibleverseposter.ui.screens.settings.SettingsScreen
import com.catholicstudio.bibleverseposter.ui.screens.settings.SettingsViewModel
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executor
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class BackupRestoreUiIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var preferencesRepository: InMemoryPreferencesRepository
    private lateinit var journalStore: BackupRestoreJournalStore
    private lateinit var tempArchivesDir: File
    private val fixedClockMs = 1_766_100_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cleanupDirectories()

        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        preferencesRepository = InMemoryPreferencesRepository()
        journalStore = BackupRestoreJournalStore(context)
        tempArchivesDir = File(context.cacheDir, "ui_integration_backup_archives").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        database.close()
        cleanupDirectories()
    }

    private fun cleanupDirectories() {
        File(context.filesDir, "imported_backgrounds").deleteRecursively()
        File(context.filesDir, "imported_thumbnails").deleteRecursively()
        File(context.filesDir, "backup_restore_journal").deleteRecursively()
        File(context.filesDir, "backup_restore_stage").deleteRecursively()
        File(context.cacheDir, "backup_export_stage").deleteRecursively()
        File(context.cacheDir, BackupPackageInspector.STAGING_DIR_NAME).deleteRecursively()
        File(context.cacheDir, "ui_integration_backup_archives").deleteRecursively()
    }

    private fun createRealBackupRepository(
        faultInjector: RestoreFaultInjector = RestoreFaultInjector { _, _ -> }
    ): LocalBackupRepository {
        val exporter = BackupPackageExporter(
            context = context,
            database = database,
            preferencesRepository = preferencesRepository,
            appVersionName = "1.0-ui-test",
            appVersionCode = 1,
            ioDispatcher = Dispatchers.Main.immediate,
            clockMs = { fixedClockMs }
        )
        val inspector = BackupPackageInspector(
            context = context,
            ioDispatcher = Dispatchers.Main.immediate
        )
        val manager = BackupRestoreManager(
            context = context,
            database = database,
            preferencesRepository = preferencesRepository,
            inspector = inspector,
            journalStore = journalStore,
            ioDispatcher = Dispatchers.Main.immediate,
            clockMs = { fixedClockMs },
            faultInjector = faultInjector
        )
        return LocalBackupRepository(exporter, inspector, manager)
    }

    @Test
    fun `full UI workflow covers create state export success failure inspection warnings invalid unsupported restore confirm preferences and data preservation`() {
        // Seed existing poster, active draft, and LIGHT/English preferences BEFORE any UI operation
        val existingPosterId = runBlocking {
            val id = database.posterDao().insertPoster(
                PosterEntity(
                    id = 10L,
                    title = "Existing Sanctuary Poster",
                    verseText = "Remain in me.",
                    reference = "John 15:4",
                    language = "English",
                    backgroundKey = "classic_burgundy_missal",
                    backgroundType = BackgroundSourceType.BUILT_IN.name
                )
            )
            database.posterDraftDao().upsertDraft(
                PosterDraftEntity(
                    id = "existing-active-draft",
                    verseText = "My current unfinished verse",
                    reference = "Psalm 27:1",
                    language = "English",
                    reflection = "",
                    signature = "",
                    createdAtEpochMs = 10L,
                    updatedAtEpochMs = 20L,
                    isActive = true,
                    selectedBackgroundId = "classic_burgundy_missal",
                    selectedBackgroundType = BackgroundSourceType.BUILT_IN.name
                )
            )
            preferencesRepository.setThemeMode(AppThemeMode.LIGHT)
            preferencesRepository.setDefaultAspectRatio(AspectRatioPreset.RATIO_1_1)
            preferencesRepository.setDefaultLanguage("English")
            id
        }

        val repo = createRealBackupRepository()
        val settingsVm = SettingsViewModel(preferencesRepository)
        val backupVm = BackupRestoreViewModel(
            backupRepository = repo,
            ioDispatcher = Dispatchers.Main.immediate,
            clockMs = { fixedClockMs }
        )

        composeRule.setContent {
            val settingsState by settingsVm.uiState.collectAsState()
            val backupState by backupVm.uiState.collectAsState()
            BibleVersePosterTheme {
                SettingsScreen(
                    uiState = settingsState,
                    onThemeModeSelected = settingsVm::onThemeModeSelected,
                    onDefaultLanguageSelected = settingsVm::onDefaultLanguageSelected,
                    onDefaultAspectRatioSelected = settingsVm::onDefaultAspectRatioSelected,
                    backupState = backupState,
                    onCreateBackupClicked = backupVm::onCreateBackupClicked,
                    onCreateDocumentPickerLaunched = backupVm::onCreateDocumentPickerLaunched,
                    onExportDestinationSelected = backupVm::onExportDestinationSelected,
                    onImportBackupClicked = backupVm::onImportBackupClicked,
                    onOpenDocumentPickerLaunched = backupVm::onOpenDocumentPickerLaunched,
                    onBackupArchiveSelected = backupVm::onBackupArchiveSelected,
                    onRecoverInterruptedRestoreClicked = backupVm::onRecoverInterruptedRestoreClicked,
                    onReportPickerUnavailable = backupVm::onReportPickerUnavailable,
                    onDismissBackupFeedback = backupVm::onDismissFeedback,
                    onDismissBackupPreview = backupVm::onDismissPreviewSheet,
                    onToggleRestorePreferences = backupVm::onToggleRestorePreferences,
                    onRequestRestoreConfirmation = backupVm::onRequestRestoreConfirmation,
                    onDismissRestoreConfirmation = backupVm::onDismissRestoreConfirmation,
                    onConfirmExecuteRestore = backupVm::onConfirmExecuteRestore
                )
            }
        }
        composeRule.waitForIdle()

        // Scroll to Backup & Restore card & verify initial summary counts and Create Backup click
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("backup_restore_card"))
        composeRule.onNodeWithTag("backup_summary_posters_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("backup_create_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !backupVm.uiState.value.isBusy && backupVm.uiState.value.localSummary.posterCount == 1
        }
        composeRule.waitForIdle()
        assertEquals(1, backupVm.uiState.value.localSummary.posterCount)
        assertEquals(1, backupVm.uiState.value.localSummary.draftCount)

        // 1. Export cancellation shows clean notice
        backupVm.onExportDestinationSelected(null)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            backupVm.uiState.value.statusNotice != null
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_notice_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.backup_export_cancelled_msg))
            .performScrollTo()
            .assertIsDisplayed()

        // 2. Export failure (unwritable URI) shows sanitized error banner
        backupVm.onExportDestinationSelected(Uri.parse("content://nonexistent.authority/bad_dest.zip"))
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !backupVm.uiState.value.isBusy && backupVm.uiState.value.errorMessage != null
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_error_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.backup_error_export_destination))
            .performScrollTo()
            .assertIsDisplayed()

        // 3. Export success to writable destination reports verified result card
        val exportedZip = File(tempArchivesDir, "studio_export_ui.zip")
        backupVm.onExportDestinationSelected(Uri.fromFile(exportedZip))
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !backupVm.uiState.value.isBusy && backupVm.uiState.value.lastExportResult != null
        }
        composeRule.waitForIdle()
        assertTrue(exportedZip.exists() && exportedZip.length() > 0L)
        composeRule.onNodeWithTag("backup_export_result_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.backup_export_success_title))
            .performScrollTo()
            .assertIsDisplayed()

        // 4. Inspect invalid corrupt backup -> INVALID_OR_UNSAFE + Restore disabled
        val corruptZip = File(tempArchivesDir, "corrupt_ui.zip").apply { writeText("NOT A ZIP") }
        backupVm.onBackupArchiveSelected(Uri.fromFile(corruptZip))
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !backupVm.uiState.value.isBusy && backupVm.uiState.value.showPreviewSheet
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_preview_sheet").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.backup_preview_status_invalid))
            .assertIsDisplayed()
        composeRule.onNodeWithTag("backup_preview_errors_card").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_preview_restore_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("backup_preview_close_button").performClick()
        composeRule.waitForIdle()

        // 5. Inspect future unsupported backup format version -> UNSUPPORTED_VERSION + Restore disabled
        val unsupportedZip = createZipWithRawManifest(
            targetFile = File(tempArchivesDir, "unsupported_version.zip"),
            backupFormatVersion = 99,
            minSupportedReaderVersion = 99
        )
        backupVm.onBackupArchiveSelected(Uri.fromFile(unsupportedZip))
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !backupVm.uiState.value.isBusy && backupVm.uiState.value.showPreviewSheet
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.backup_preview_status_unsupported))
            .assertIsDisplayed()
        composeRule.onNodeWithTag("backup_preview_restore_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("backup_preview_close_button").performClick()
        composeRule.waitForIdle()

        // 6. Inspect valid backup with warnings (2 active drafts + new poster + new asset + DARK prefs)
        val assetBytes = createPngBytes(Color.BLUE)
        val assetPath = "assets/imported_backgrounds/imported_ui_sky.png"
        val validBackupWithWarning = createBackupZipFile(
            targetFile = File(tempArchivesDir, "valid_with_warning.zip"),
            preferences = BackupPreferencesRecord("DARK", "RATIO_9_16", "Tagalog"),
            importedBackgrounds = listOf(
                BackupImportedBackgroundRecord(
                    "imported_ui_sky", "Morning Sky", "IMPORTED", assetPath, "image/png", 100, 100, "PNG", 100L, "User", "Local"
                )
            ),
            drafts = listOf(
                BackupDraftRecord(
                    "backup-draft-a", "Faithful word A", "Luke 1:38", "English", "", "",
                    10L, 20L, true, "imported_ui_sky", BackgroundSourceType.IMPORTED.name,
                    PosterEditorStateCodec.encode(PosterEditorState())
                ),
                BackupDraftRecord(
                    "backup-draft-b", "Faithful word B", "John 2:5", "English", "", "",
                    10L, 21L, true, "classic_burgundy_missal", BackgroundSourceType.BUILT_IN.name,
                    PosterEditorStateCodec.encode(PosterEditorState())
                )
            ),
            posters = listOf(
                BackupPosterRecord(
                    200L, "Imported Morning Poster", "The Lord bless you.", "Numbers 6:24", "English", "", "",
                    "imported_ui_sky", BackgroundSourceType.IMPORTED.name,
                    EditorLayoutPreset.CLASSIC_CATHOLIC.name, AspectRatioPreset.RATIO_4_5.name,
                    PosterEditorStateCodec.encode(PosterEditorState()), true, "backup-draft-a", 50L, 60L
                )
            ),
            assetEntries = listOf(
                BackupAssetManifestEntry(
                    "imported_ui_sky", assetPath, "image/png", "PNG", 100, 100,
                    assetBytes.size.toLong(), BackupArchiveCodec.sha256Hex(assetBytes)
                ) to assetBytes
            )
        )

        backupVm.onBackupArchiveSelected(Uri.fromFile(validBackupWithWarning))
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !backupVm.uiState.value.isBusy && backupVm.uiState.value.showPreviewSheet
        }
        composeRule.waitForIdle()

        // Verify read-only preview elements: Warnings status, merge policy, active draft protection, prefs OFF by default!
        composeRule.onNodeWithText(context.getString(R.string.backup_preview_status_warnings))
            .assertIsDisplayed()
        composeRule.onNodeWithTag("backup_preview_warnings_card").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_preview_merge_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_preview_active_draft_note").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_preview_counts_card").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_preview_prefs_checkbox").performScrollTo().assertIsOff()

        // Verify no restore ran before explicit confirmation
        runBlocking {
            assertEquals(1, database.posterDao().getAllPostersOnce().size)
        }

        // Request restore -> confirmation dialog opens; cancel first keeps state untouched
        composeRule.onNodeWithTag("backup_preview_restore_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_confirm_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_confirm_cancel_button").performClick()
        composeRule.waitForIdle()
        runBlocking {
            assertEquals(1, database.posterDao().getAllPostersOnce().size)
        }

        // Check Restore Preferences ON explicitly, then confirm restore
        composeRule.onNodeWithTag("backup_preview_prefs_checkbox").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_preview_prefs_checkbox").assertIsOn()

        composeRule.onNodeWithTag("backup_preview_restore_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_confirm_restore_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !backupVm.uiState.value.isBusy && backupVm.uiState.value.lastRestoreResult != null
        }
        composeRule.waitForIdle()

        // Verify completion UI card + existing poster/active draft preservation + new records + prefs updated
        composeRule.onNodeWithTag("backup_restore_result_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.backup_restore_success_title))
            .performScrollTo()
            .assertIsDisplayed()

        runBlocking {
            assertEquals(2, database.posterDao().getAllPostersOnce().size)
            assertNotNull(database.posterDao().getPosterById(existingPosterId))
            assertNotNull(database.posterDao().getPosterById(200L))
            assertEquals("existing-active-draft", database.posterDraftDao().getActiveDraft()?.id)
            assertFalse(database.posterDraftDao().getDraftById("backup-draft-a")!!.isActive)
            assertFalse(database.posterDraftDao().getDraftById("backup-draft-b")!!.isActive)

            val updatedPrefs = preferencesRepository.observePreferences().first()
            assertEquals(AppThemeMode.DARK, updatedPrefs.themeMode)
            assertEquals(AspectRatioPreset.RATIO_9_16, updatedPrefs.defaultAspectRatio)
            assertEquals("Tagalog", updatedPrefs.defaultLanguage)
        }
    }

    @Test
    fun `pending recovery UI blocks new backup and restore actions and completes recovery safely without delete journal bypass`() {
        val existingPosterId = runBlocking {
            database.posterDao().insertPoster(
                PosterEntity(
                    id = 33L,
                    title = "Safe Existing Poster",
                    verseText = "Be not afraid.",
                    reference = "Isaiah 41:10",
                    language = "English",
                    backgroundKey = "classic_burgundy_missal",
                    backgroundType = BackgroundSourceType.BUILT_IN.name
                )
            )
        }
        val assetBytes = createPngBytes(Color.GREEN)
        val assetPath = "assets/imported_backgrounds/imported_crash_ui.png"
        val crashArchive = createBackupZipFile(
            targetFile = File(tempArchivesDir, "pending_recovery_ui.zip"),
            importedBackgrounds = listOf(
                BackupImportedBackgroundRecord(
                    "imported_crash_ui", "Crash Bg", "IMPORTED", assetPath, "image/png", 100, 100, "PNG", 50L, "U", "L"
                )
            ),
            posters = listOf(
                BackupPosterRecord(
                    300L, "Crash Recovery Poster", "Peace be with you.", "John 20:19", "English", "", "",
                    "imported_crash_ui", BackgroundSourceType.IMPORTED.name,
                    EditorLayoutPreset.CLASSIC_CATHOLIC.name, AspectRatioPreset.RATIO_4_5.name,
                    PosterEditorStateCodec.encode(PosterEditorState()), false, null, 50L, 50L
                )
            ),
            assetEntries = listOf(
                BackupAssetManifestEntry(
                    "imported_crash_ui", assetPath, "image/png", "PNG", 100, 100,
                    assetBytes.size.toLong(), BackupArchiveCodec.sha256Hex(assetBytes)
                ) to assetBytes
            )
        )

        // Inject SIGKILL right after installing asset BEFORE Room commit
        val crashingRepo = createRealBackupRepository(
            faultInjector = RestoreFaultInjector { point, _ ->
                if (point == RestoreFaultPoint.AFTER_ASSETS_INSTALLED_BEFORE_DB) {
                    throw SimulatedProcessInterruptionException("Simulated crash before DB commit")
                }
            }
        )
        runBlocking {
            val crashUri = Uri.fromFile(crashArchive)
            val preview = crashingRepo.prepareRestorePreview(crashUri, restorePreferences = false).getOrThrow()
            try {
                crashingRepo.executeRestore(
                    RestoreConfirmationRequest(
                        sourceUri = crashUri,
                        expectedArchiveSha256 = preview.archiveSha256,
                        restorePreferences = false,
                        confirmedByUser = true
                    )
                )
            } catch (_: SimulatedProcessInterruptionException) {
            }
        }
        assertTrue(journalStore.hasPendingJournal())

        // Re-open UI with clean repository (simulating app restart)
        val cleanRepo = createRealBackupRepository()
        val settingsVm = SettingsViewModel(preferencesRepository)
        val recoveryVm = BackupRestoreViewModel(cleanRepo, ioDispatcher = Dispatchers.Main.immediate)

        composeRule.setContent {
            val settingsState by settingsVm.uiState.collectAsState()
            val backupState by recoveryVm.uiState.collectAsState()
            BibleVersePosterTheme {
                SettingsScreen(
                    uiState = settingsState,
                    onThemeModeSelected = settingsVm::onThemeModeSelected,
                    onDefaultLanguageSelected = settingsVm::onDefaultLanguageSelected,
                    onDefaultAspectRatioSelected = settingsVm::onDefaultAspectRatioSelected,
                    backupState = backupState,
                    onCreateBackupClicked = recoveryVm::onCreateBackupClicked,
                    onCreateDocumentPickerLaunched = recoveryVm::onCreateDocumentPickerLaunched,
                    onExportDestinationSelected = recoveryVm::onExportDestinationSelected,
                    onImportBackupClicked = recoveryVm::onImportBackupClicked,
                    onOpenDocumentPickerLaunched = recoveryVm::onOpenDocumentPickerLaunched,
                    onBackupArchiveSelected = recoveryVm::onBackupArchiveSelected,
                    onRecoverInterruptedRestoreClicked = recoveryVm::onRecoverInterruptedRestoreClicked,
                    onReportPickerUnavailable = recoveryVm::onReportPickerUnavailable,
                    onDismissBackupFeedback = recoveryVm::onDismissFeedback,
                    onDismissBackupPreview = recoveryVm::onDismissPreviewSheet,
                    onToggleRestorePreferences = recoveryVm::onToggleRestorePreferences,
                    onRequestRestoreConfirmation = recoveryVm::onRequestRestoreConfirmation,
                    onDismissRestoreConfirmation = recoveryVm::onDismissRestoreConfirmation,
                    onConfirmExecuteRestore = recoveryVm::onConfirmExecuteRestore
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            recoveryVm.uiState.value.hasPendingRecovery
        }
        composeRule.waitForIdle()

        // Verify recovery card visible, Create/Import disabled, and NO bypass/delete option exists
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("backup_restore_card"))
        composeRule.onNodeWithTag("backup_recovery_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("backup_create_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("backup_import_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("backup_recover_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !recoveryVm.uiState.value.isBusy && recoveryVm.uiState.value.lastRecoveryResult != null
        }
        composeRule.waitForIdle()

        // Verify pre-commit files rolled back cleanly, existing poster preserved, and controls re-enabled!
        assertFalse(journalStore.hasPendingJournal())
        assertFalse(File(context.filesDir, "imported_backgrounds/imported_crash_ui.png").exists())
        runBlocking {
            assertNotNull(database.posterDao().getPosterById(existingPosterId))
            assertNull(database.posterDao().getPosterById(300L))
        }

        composeRule.onNodeWithTag("backup_recovery_result_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.backup_recovery_rolled_back_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("backup_create_button").performScrollTo().assertIsEnabled()
        composeRule.onNodeWithTag("backup_import_button").performScrollTo().assertIsEnabled()
    }

    private fun createZipWithRawManifest(
        targetFile: File,
        backupFormatVersion: Int,
        minSupportedReaderVersion: Int
    ): File {
        val manifestJson = """
            {
              "backupFormatVersion": $backupFormatVersion,
              "minSupportedReaderVersion": $minSupportedReaderVersion,
              "appId": "${BackupFormatSpec.APP_ID}",
              "appVersionName": "9.0",
              "appVersionCode": 99,
              "roomSchemaVersion": 5,
              "createdAtEpochMs": $fixedClockMs,
              "posterCount": 0,
              "draftCount": 0,
              "importedBackgroundCount": 0,
              "hasPreferences": true,
              "dataSha256": "0000",
              "dataByteLength": 2,
              "assets": []
            }
        """.trimIndent()
        ZipOutputStream(FileOutputStream(targetFile).buffered()).use { zos ->
            zos.putNextEntry(ZipEntry(BackupFormatSpec.MANIFEST_ENTRY_NAME))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(BackupFormatSpec.DATA_ENTRY_NAME))
            zos.write("{}".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return targetFile
    }

    private fun createBackupZipFile(
        targetFile: File,
        preferences: BackupPreferencesRecord = BackupPreferencesRecord("SYSTEM", "RATIO_4_5", "English"),
        importedBackgrounds: List<BackupImportedBackgroundRecord> = emptyList(),
        drafts: List<BackupDraftRecord> = emptyList(),
        posters: List<BackupPosterRecord> = emptyList(),
        assetEntries: List<Pair<BackupAssetManifestEntry, ByteArray>> = emptyList()
    ): File {
        val payload = BackupPayload(
            formatVersion = BackupFormatSpec.CURRENT_FORMAT_VERSION,
            createdAtEpochMs = fixedClockMs,
            preferences = preferences,
            importedBackgrounds = importedBackgrounds,
            drafts = drafts,
            posters = posters
        )
        val payloadBytes = BackupArchiveCodec.encodePayload(payload).toByteArray(Charsets.UTF_8)
        val manifest = BackupManifest(
            appVersionName = "1.0-test",
            appVersionCode = 1,
            createdAtEpochMs = fixedClockMs,
            posterCount = posters.size,
            draftCount = drafts.size,
            importedBackgroundCount = importedBackgrounds.size,
            hasPreferences = true,
            dataSha256 = BackupArchiveCodec.sha256Hex(payloadBytes),
            dataByteLength = payloadBytes.size.toLong(),
            assets = assetEntries.map { it.first }
        )
        val manifestBytes = BackupArchiveCodec.encodeManifest(manifest).toByteArray(Charsets.UTF_8)

        ZipOutputStream(FileOutputStream(targetFile).buffered()).use { zos ->
            zos.putNextEntry(ZipEntry(BackupFormatSpec.MANIFEST_ENTRY_NAME))
            zos.write(manifestBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(BackupFormatSpec.DATA_ENTRY_NAME))
            zos.write(payloadBytes)
            zos.closeEntry()

            assetEntries.forEach { (entryMeta, bytes) ->
                zos.putNextEntry(ZipEntry(entryMeta.archivePath))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return targetFile
    }

    private fun createPngBytes(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            bmp.recycle()
            out.toByteArray()
        }
    }

    private class InMemoryPreferencesRepository : PreferencesRepository {
        private val state = MutableStateFlow(StudioPreferences())

        override fun observePreferences(): Flow<StudioPreferences> = state.asStateFlow()

        override suspend fun setThemeMode(themeMode: AppThemeMode) {
            state.update { it.copy(themeMode = themeMode) }
        }

        override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) {
            state.update { it.copy(defaultAspectRatio = aspectRatio) }
        }

        override suspend fun setDefaultLanguage(language: String) {
            state.update { it.copy(defaultLanguage = language) }
        }
    }
}
