package com.catholicstudio.bibleverseposter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backup.BackupArchiveCodec
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageExporter
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageInspector
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreJournalStore
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreManager
import com.catholicstudio.bibleverseposter.data.local.backup.RestoreFaultInjector
import com.catholicstudio.bibleverseposter.data.local.backup.RestoreFaultPoint
import com.catholicstudio.bibleverseposter.data.local.backup.SimulatedProcessInterruptionException
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.datastore.StudioPreferencesDataStore
import com.catholicstudio.bibleverseposter.data.local.db.ImportedBackgroundEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterEditorStateCodec
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.data.repository.LocalBackupRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPreferencesRepository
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
import com.catholicstudio.bibleverseposter.domain.model.BackupRestoreException
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.RestoreConfirmationRequest
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryOutcome
import com.catholicstudio.bibleverseposter.domain.model.RestoreStage
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executor
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupRestoreAndRecoveryTest {

    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var preferencesDataStore: StudioPreferencesDataStore
    private lateinit var preferencesRepository: LocalPreferencesRepository
    private lateinit var importedStorageManager: ImportedBackgroundStorageManager
    private lateinit var exporter: BackupPackageExporter
    private lateinit var inspector: BackupPackageInspector
    private lateinit var journalStore: BackupRestoreJournalStore
    private lateinit var tempTestDir: File
    private val testDispatcher = StandardTestDispatcher()

    private val fixedClockMs = 1_766_000_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        cleanupDirectories()

        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()

        preferencesDataStore = StudioPreferencesDataStore(context)
        preferencesRepository = LocalPreferencesRepository(preferencesDataStore)
        importedStorageManager = ImportedBackgroundStorageManager(context)
        exporter = BackupPackageExporter(
            context = context,
            database = database,
            preferencesRepository = preferencesRepository,
            appVersionName = "1.0-test",
            appVersionCode = 9,
            ioDispatcher = testDispatcher,
            clockMs = { fixedClockMs }
        )
        inspector = BackupPackageInspector(
            context = context,
            ioDispatcher = testDispatcher
        )
        journalStore = BackupRestoreJournalStore(context)
        tempTestDir = File(context.cacheDir, "restore_test_archives").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        database.close()
        cleanupDirectories()
        Dispatchers.resetMain()
    }

    private fun cleanupDirectories() {
        File(context.filesDir, "imported_backgrounds").deleteRecursively()
        File(context.filesDir, "imported_thumbnails").deleteRecursively()
        File(context.filesDir, "datastore").deleteRecursively()
        File(context.filesDir, "backup_restore_journal").deleteRecursively()
        File(context.filesDir, "backup_restore_stage").deleteRecursively()
        File(context.filesDir, "stock_temp").deleteRecursively()
        File(context.cacheDir, "stock_temp").deleteRecursively()
        File(context.cacheDir, "backup_export_stage").deleteRecursively()
        File(context.cacheDir, BackupPackageInspector.STAGING_DIR_NAME).deleteRecursively()
        File(context.cacheDir, "restore_test_archives").deleteRecursively()
    }

    private fun createRepository(
        prefsRepo: PreferencesRepository = preferencesRepository,
        faultInjector: RestoreFaultInjector = RestoreFaultInjector { _, _ -> }
    ): LocalBackupRepository {
        val manager = BackupRestoreManager(
            context = context,
            database = database,
            preferencesRepository = prefsRepo,
            inspector = inspector,
            journalStore = journalStore,
            ioDispatcher = testDispatcher,
            clockMs = { fixedClockMs },
            faultInjector = faultInjector
        )
        return LocalBackupRepository(
            exporter = exporter,
            inspector = inspector,
            restoreManager = manager
        )
    }

    @Test
    fun `merge restore preserves existing records active draft UTF8 scripture stock exclusion and skips duplicates on retry`() =
        runTest(testDispatcher) {
            val repo = createRepository()

            // 1. Seed current studio state BEFORE backup
            val existingLocalBgBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 140, 180, Color.GRAY)
            val existingLocalBg = importedStorageManager.importFromStream(
                ByteArrayInputStream(existingLocalBgBytes),
                "Existing Sanctuary"
            )
            database.importedBackgroundDao().upsertImportedBackground(
                ImportedBackgroundEntity(
                    id = existingLocalBg.id,
                    displayName = existingLocalBg.displayName,
                    category = "IMPORTED",
                    filePath = existingLocalBg.filePath,
                    thumbnailPath = existingLocalBg.thumbnailPath,
                    widthPx = existingLocalBg.widthPx,
                    heightPx = existingLocalBg.heightPx,
                    fileFormat = existingLocalBg.fileFormat,
                    importedAtEpochMs = 100L,
                    attribution = "Local User",
                    licenseInfo = "Local"
                )
            )
            val existingActiveDraft = PosterDraftEntity(
                id = "current-active-draft",
                verseText = "Current work in progress",
                reference = "Luke 1:37",
                language = "English",
                reflection = "Keep me active!",
                signature = "Me",
                createdAtEpochMs = 100L,
                updatedAtEpochMs = 200L,
                isActive = true,
                selectedBackgroundId = existingLocalBg.id,
                selectedBackgroundType = BackgroundSourceType.IMPORTED.name
            )
            database.posterDraftDao().upsertDraft(existingActiveDraft)
            val existingPosterId = database.posterDao().insertPoster(
                PosterEntity(
                    id = 10L,
                    title = "My Current Poster",
                    verseText = "Walk in love.",
                    reference = "Ephesians 5:2",
                    language = "English",
                    backgroundKey = "classic_burgundy_missal",
                    backgroundType = BackgroundSourceType.BUILT_IN.name
                )
            )
            preferencesRepository.setThemeMode(AppThemeMode.LIGHT)
            preferencesRepository.setDefaultAspectRatio(AspectRatioPreset.RATIO_1_1)
            preferencesRepository.setDefaultLanguage("English")

            // 2. Build backup archive containing new imported asset, active+inactive backup drafts, exact UTF-8 poster, stock poster, and DARK prefs
            val backupAssetBytes = createValidImageBytes(Bitmap.CompressFormat.JPEG, 220, 220, Color.BLUE)
            val backupAssetId = "imported_backup_dawn"
            val backupAssetPath = "assets/imported_backgrounds/$backupAssetId.jpg"
            val backupAssetEntry = BackupAssetManifestEntry(
                assetId = backupAssetId,
                archivePath = backupAssetPath,
                mimeType = "image/jpeg",
                fileFormat = "JPEG",
                widthPx = 220,
                heightPx = 220,
                byteLength = backupAssetBytes.size.toLong(),
                sha256 = BackupArchiveCodec.sha256Hex(backupAssetBytes)
            )
            val stressVerse = "  “The Lord\tis my light\nand salvation.” — Señorita ñ é ü 🙏  "
            val stressRef = "\tPsalm 27:1 — ‘Trust’ "
            val stressReflection = "  Quiet reflection\t"
            val stressSignature = ""
            val customStateJson = PosterEditorStateCodec.encode(
                PosterEditorState(layoutPreset = EditorLayoutPreset.CINEMATIC_HEAVENLY)
            )
            val stockMeta = StockPosterBackgroundMetadata(
                stableId = "unsplash:stock-77",
                provider = StockImageProvider.UNSPLASH,
                providerImageId = "stock-77",
                title = "Cloud Glory",
                previewUrl = "https://images.unsplash.com/photo-77-small",
                regularUrl = "https://images.unsplash.com/photo-77-reg",
                downloadUrl = "https://images.unsplash.com/photo-77-dl",
                sourcePageUrl = "https://unsplash.com/photos/77",
                widthPx = 1000,
                heightPx = 1250,
                photographerName = "Elena Cruz",
                photographerProfileUrl = "https://unsplash.com/@elenacruz",
                attributionText = "Photo by Elena Cruz on Unsplash",
                licenseName = "Unsplash License",
                licenseUrl = "https://unsplash.com/license",
                downloadTrackingEndpoint = "https://api.unsplash.com/photos/77/download",
                requiresDownloadTracking = true,
                requiresVisibleExportCredit = true
            )
            val stockStateJson = PosterEditorStateCodec.encode(PosterEditorState(stockBackground = stockMeta))

            val backupDraft1 = BackupDraftRecord(
                id = "backup-draft-1",
                verseText = stressVerse,
                reference = stressRef,
                language = "Tagalog",
                reflection = stressReflection,
                signature = stressSignature,
                createdAtEpochMs = 50L,
                updatedAtEpochMs = 60L,
                isActive = true, // must be normalized to FALSE upon import
                selectedBackgroundId = backupAssetId,
                selectedBackgroundType = BackgroundSourceType.IMPORTED.name,
                editorStateJson = customStateJson
            )
            val backupDraft2 = BackupDraftRecord(
                id = "backup-draft-2",
                verseText = "Rejoice always.",
                reference = "1 Thess 5:16",
                language = "English",
                reflection = "",
                signature = "",
                createdAtEpochMs = 40L,
                updatedAtEpochMs = 50L,
                isActive = true, // second active draft in backup also normalized to FALSE
                selectedBackgroundId = stockMeta.stableId,
                selectedBackgroundType = BackgroundSourceType.STOCK.name,
                editorStateJson = stockStateJson
            )
            val backupPoster1 = BackupPosterRecord(
                sourcePosterId = 25L,
                title = "  Exact UTF8 Title\t",
                verseText = stressVerse,
                reference = stressRef,
                language = "Tagalog",
                reflection = stressReflection,
                signature = stressSignature,
                backgroundKey = backupAssetId,
                backgroundType = BackgroundSourceType.IMPORTED.name,
                layoutPreset = EditorLayoutPreset.CINEMATIC_HEAVENLY.name,
                aspectRatio = AspectRatioPreset.RATIO_4_5.name,
                editorStateJson = customStateJson,
                isFavorite = true,
                sourceDraftId = backupDraft1.id,
                createdAtEpochMs = 70L,
                updatedAtEpochMs = 80L
            )
            val backupPoster2 = BackupPosterRecord(
                sourcePosterId = 26L,
                title = "Stock Cloud Poster",
                verseText = "Lift up your hearts.",
                reference = "Lamentations 3:41",
                language = "English",
                reflection = "",
                signature = "Studio",
                backgroundKey = stockMeta.stableId,
                backgroundType = BackgroundSourceType.STOCK.name,
                layoutPreset = EditorLayoutPreset.CLASSIC_CATHOLIC.name,
                aspectRatio = AspectRatioPreset.RATIO_4_5.name,
                editorStateJson = stockStateJson,
                isFavorite = false,
                sourceDraftId = backupDraft2.id,
                createdAtEpochMs = 90L,
                updatedAtEpochMs = 95L
            )

            val archiveFile = createBackupZipFile(
                targetFile = File(tempTestDir, "merge_backup.zip"),
                preferences = BackupPreferencesRecord("DARK", "RATIO_16_9", "Tagalog"),
                importedBackgrounds = listOf(
                    BackupImportedBackgroundRecord(
                        id = backupAssetId,
                        displayName = "Morning Dawn",
                        category = "IMPORTED",
                        archivePath = backupAssetPath,
                        mimeType = "image/jpeg",
                        widthPx = 220,
                        heightPx = 220,
                        fileFormat = "JPEG",
                        importedAtEpochMs = 30L,
                        attribution = "Backup User",
                        licenseInfo = "Local"
                    )
                ),
                drafts = listOf(backupDraft1, backupDraft2),
                posters = listOf(backupPoster1, backupPoster2),
                assetEntries = listOf(backupAssetEntry to backupAssetBytes)
            )
            val archiveUri = Uri.fromFile(archiveFile)

            // 3. Preview before restore (read-only + restorePreferences = false by default)
            val preview = repo.prepareRestorePreview(archiveUri).getOrThrow()
            assertTrue(preview.isEligibleToRestore)
            assertFalse(preview.restorePreferencesSelected)
            assertTrue(preview.hasExistingActiveDraft)
            assertTrue(preview.activeDraftProtected)
            assertEquals(2, preview.postersToImportCount)
            assertEquals(2, preview.draftsToImportCount)
            assertEquals(1, preview.importedBackgroundsToImportCount)
            assertTrue(preview.warnings.isNotEmpty()) // 2 active drafts in backup warning

            // Confirm unconfirmed request is blocked
            val unconfirmedRes = repo.executeRestore(
                RestoreConfirmationRequest(archiveUri, preview.archiveSha256, restorePreferences = false, confirmedByUser = false)
            )
            assertTrue(unconfirmedRes.exceptionOrNull() is BackupRestoreException.ConfirmationRequired)

            // 4. Execute merge restore (preferences disabled by default)
            val stages = mutableListOf<RestoreStage>()
            val result = repo.executeRestore(
                RestoreConfirmationRequest(archiveUri, preview.archiveSha256, restorePreferences = false, confirmedByUser = true)
            ) { progress ->
                stages.add(progress.stage)
            }.getOrThrow()

            assertEquals(2, result.postersImported)
            assertEquals(2, result.draftsImported)
            assertEquals(1, result.assetsInstalled)
            assertFalse(result.preferencesRestored)
            assertTrue(result.activeDraftPreserved)
            assertEquals(RestoreStage.COMPLETED, stages.last())
            assertFalse(RestoreStage.RESTORING_PREFERENCES in stages)

            // Verify existing data untouched and active draft still active
            assertEquals(3, database.posterDao().getAllPostersOnce().size)
            assertNotNull(database.posterDao().getPosterById(existingPosterId))
            assertEquals(existingActiveDraft.id, database.posterDraftDao().getActiveDraft()?.id)

            // Verify BOTH imported drafts are inactive
            assertFalse(database.posterDraftDao().getDraftById("backup-draft-1")!!.isActive)
            assertFalse(database.posterDraftDao().getDraftById("backup-draft-2")!!.isActive)

            // Verify exact UTF-8 Scripture preservation
            val restoredPoster1 = database.posterDao().getPosterById(25L)!!
            assertArrayEquals(stressVerse.toByteArray(Charsets.UTF_8), restoredPoster1.verseText.toByteArray(Charsets.UTF_8))
            assertArrayEquals(stressRef.toByteArray(Charsets.UTF_8), restoredPoster1.reference.toByteArray(Charsets.UTF_8))
            assertArrayEquals(stressReflection.toByteArray(Charsets.UTF_8), restoredPoster1.reflection.toByteArray(Charsets.UTF_8))
            assertArrayEquals(stressSignature.toByteArray(Charsets.UTF_8), restoredPoster1.signature.toByteArray(Charsets.UTF_8))
            assertArrayEquals("  Exact UTF8 Title\t".toByteArray(Charsets.UTF_8), restoredPoster1.title.toByteArray(Charsets.UTF_8))
            assertEquals(customStateJson, restoredPoster1.editorStateJson)

            // Verify imported image file + thumbnail installed & stock temp untouched
            val restoredBg = database.importedBackgroundDao().getImportedBackgroundById(backupAssetId)!!
            assertTrue(File(restoredBg.filePath).exists())
            assertTrue(File(restoredBg.thumbnailPath).exists())
            assertTrue(File(existingLocalBg.filePath).exists())
            assertFalse(File(context.cacheDir, "stock_temp").exists())

            // Verify DataStore preferences preserved (default)
            val prefsAfter = preferencesRepository.observePreferences().first()
            assertEquals(AppThemeMode.LIGHT, prefsAfter.themeMode)
            assertEquals(AspectRatioPreset.RATIO_1_1, prefsAfter.defaultAspectRatio)
            assertEquals("English", prefsAfter.defaultLanguage)
            assertFalse(repo.hasPendingRestoreJournal())

            // 5. Idempotency check: retry same restore -> 0 new inserts, all skipped as duplicates/reused
            val previewRetry = repo.prepareRestorePreview(archiveUri).getOrThrow()
            assertEquals(0, previewRetry.postersToImportCount)
            assertEquals(2, previewRetry.postersSkippedDuplicateCount)
            assertEquals(0, previewRetry.draftsToImportCount)
            assertEquals(2, previewRetry.draftsSkippedDuplicateCount)
            assertEquals(0, previewRetry.importedBackgroundsToImportCount)
            assertEquals(1, previewRetry.importedBackgroundsReusedCount)

            val retryResult = repo.executeRestore(
                RestoreConfirmationRequest(archiveUri, previewRetry.archiveSha256, restorePreferences = false, confirmedByUser = true)
            ).getOrThrow()
            assertEquals(0, retryResult.postersImported)
            assertEquals(2, retryResult.postersSkippedDuplicate)
            assertEquals(0, retryResult.draftsImported)
            assertEquals(2, retryResult.draftsSkippedDuplicate)
            assertEquals(0, retryResult.assetsInstalled)
            assertEquals(1, retryResult.assetsReused)
            assertEquals(3, database.posterDao().getAllPostersOnce().size)
            assertEquals(3, database.posterDraftDao().getAllDraftsOnce().size)
            assertEquals(2, database.importedBackgroundDao().getAllImportedBackgroundsOnce().size)
        }

    @Test
    fun `ID collisions on assets drafts and posters preserve existing data and remap relationships consistently`() =
        runTest(testDispatcher) {
            val repo = createRepository()

            // Existing records with IDs that will COLLIDE with different content in backup
            val localBgBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 128, 128, Color.RED)
            val sharedAssetId = "imported_collision_bg"
            val bgDir = File(context.filesDir, "imported_backgrounds").apply { mkdirs() }
            val thumbDir = File(context.filesDir, "imported_thumbnails").apply { mkdirs() }
            val localBgFile = File(bgDir, "$sharedAssetId.png").apply { writeBytes(localBgBytes) }
            val localThumbFile = File(thumbDir, "${sharedAssetId}_thumb.jpg").apply { writeBytes(localBgBytes) }
            val localBgShaBefore = BackupArchiveCodec.sha256Hex(localBgFile.readBytes())

            database.importedBackgroundDao().upsertImportedBackground(
                ImportedBackgroundEntity(
                    id = sharedAssetId,
                    displayName = "Local Crimson",
                    category = "IMPORTED",
                    filePath = localBgFile.absolutePath,
                    thumbnailPath = localThumbFile.absolutePath,
                    widthPx = 128,
                    heightPx = 128,
                    fileFormat = "PNG",
                    importedAtEpochMs = 100L,
                    attribution = "Local",
                    licenseInfo = "Local"
                )
            )
            database.posterDraftDao().upsertDraft(
                PosterDraftEntity(
                    id = "colliding-draft-uuid",
                    verseText = "Local Original Draft Verse",
                    reference = "Local 1:1",
                    language = "English",
                    reflection = "",
                    signature = "",
                    createdAtEpochMs = 100L,
                    updatedAtEpochMs = 200L,
                    isActive = true,
                    selectedBackgroundId = sharedAssetId,
                    selectedBackgroundType = BackgroundSourceType.IMPORTED.name
                )
            )
            database.posterDao().insertPoster(
                PosterEntity(
                    id = 5L,
                    title = "Local Original Poster #5",
                    verseText = "Local Poster Verse",
                    reference = "John 1:1",
                    language = "English",
                    backgroundKey = sharedAssetId,
                    backgroundType = BackgroundSourceType.IMPORTED.name
                )
            )

            // Backup has SAME IDs (sharedAssetId, colliding-draft-uuid, poster id=5) but DIFFERENT content!
            val backupAssetBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 160, 160, Color.GREEN)
            val backupArchivePath = "assets/imported_backgrounds/$sharedAssetId.png"
            val assetEntry = BackupAssetManifestEntry(
                assetId = sharedAssetId,
                archivePath = backupArchivePath,
                mimeType = "image/png",
                fileFormat = "PNG",
                widthPx = 160,
                heightPx = 160,
                byteLength = backupAssetBytes.size.toLong(),
                sha256 = BackupArchiveCodec.sha256Hex(backupAssetBytes)
            )
            val zipFile = createBackupZipFile(
                targetFile = File(tempTestDir, "collision_backup.zip"),
                preferences = BackupPreferencesRecord("SYSTEM", "RATIO_4_5", "English"),
                importedBackgrounds = listOf(
                    BackupImportedBackgroundRecord(
                        id = sharedAssetId,
                        displayName = "Backup Emerald",
                        category = "IMPORTED",
                        archivePath = backupArchivePath,
                        mimeType = "image/png",
                        widthPx = 160,
                        heightPx = 160,
                        fileFormat = "PNG",
                        importedAtEpochMs = 500L,
                        attribution = "Backup",
                        licenseInfo = "Local"
                    )
                ),
                drafts = listOf(
                    BackupDraftRecord(
                        id = "colliding-draft-uuid",
                        verseText = "Backup Conflicting Draft Verse",
                        reference = "Psalm 100:1",
                        language = "English",
                        reflection = "",
                        signature = "",
                        createdAtEpochMs = 500L,
                        updatedAtEpochMs = 600L,
                        isActive = true,
                        selectedBackgroundId = sharedAssetId,
                        selectedBackgroundType = BackgroundSourceType.IMPORTED.name,
                        editorStateJson = PosterEditorStateCodec.encode(PosterEditorState())
                    )
                ),
                posters = listOf(
                    BackupPosterRecord(
                        sourcePosterId = 5L,
                        title = "Backup Conflicting Poster #5",
                        verseText = "Backup Poster Verse",
                        reference = "Romans 8:28",
                        language = "English",
                        reflection = "",
                        signature = "",
                        backgroundKey = sharedAssetId,
                        backgroundType = BackgroundSourceType.IMPORTED.name,
                        layoutPreset = EditorLayoutPreset.CLASSIC_CATHOLIC.name,
                        aspectRatio = AspectRatioPreset.RATIO_4_5.name,
                        editorStateJson = PosterEditorStateCodec.encode(PosterEditorState()),
                        isFavorite = false,
                        sourceDraftId = "colliding-draft-uuid",
                        createdAtEpochMs = 700L,
                        updatedAtEpochMs = 800L
                    )
                ),
                assetEntries = listOf(assetEntry to backupAssetBytes)
            )

            val uri = Uri.fromFile(zipFile)
            val preview = repo.prepareRestorePreview(uri).getOrThrow()
            assertEquals(1, preview.postersRemappedCount)
            assertEquals(1, preview.draftsRemappedCount)
            assertEquals(1, preview.importedBackgroundsRemappedCount)
            assertEquals(3, preview.collisions.size)

            val res = repo.executeRestore(
                RestoreConfirmationRequest(uri, preview.archiveSha256, restorePreferences = false, confirmedByUser = true)
            ).getOrThrow()
            assertEquals(1, res.postersRemapped)
            assertEquals(1, res.draftsRemapped)
            assertEquals(1, res.assetsRemapped)

            // Verify existing local asset, file bytes, active draft, and poster #5 are 100% preserved!
            assertEquals(localBgShaBefore, BackupArchiveCodec.sha256Hex(localBgFile.readBytes()))
            assertEquals("Local Crimson", database.importedBackgroundDao().getImportedBackgroundById(sharedAssetId)!!.displayName)
            assertEquals("Local Original Draft Verse", database.posterDraftDao().getDraftById("colliding-draft-uuid")!!.verseText)
            assertTrue(database.posterDraftDao().getDraftById("colliding-draft-uuid")!!.isActive)
            assertEquals("Local Original Poster #5", database.posterDao().getPosterById(5L)!!.title)

            // Verify remapped records link cleanly to each other with zero dangling refs!
            val allBgs = database.importedBackgroundDao().getAllImportedBackgroundsOnce()
            assertEquals(2, allBgs.size)
            val newBg = allBgs.first { it.id != sharedAssetId }
            assertEquals("Backup Emerald", newBg.displayName)
            assertNotEquals(localBgFile.absolutePath, newBg.filePath)
            assertEquals(assetEntry.sha256, BackupArchiveCodec.sha256Hex(File(newBg.filePath).readBytes()))

            val allDrafts = database.posterDraftDao().getAllDraftsOnce()
            assertEquals(2, allDrafts.size)
            val newDraft = allDrafts.first { it.id != "colliding-draft-uuid" }
            assertEquals("Backup Conflicting Draft Verse", newDraft.verseText)
            assertFalse(newDraft.isActive)
            assertEquals(newBg.id, newDraft.selectedBackgroundId)

            val allPosters = database.posterDao().getAllPostersOnce()
            assertEquals(2, allPosters.size)
            val newPoster = allPosters.first { it.id != 5L }
            assertEquals("Backup Conflicting Poster #5", newPoster.title)
            assertEquals(newBg.id, newPoster.backgroundKey)
            assertEquals(newDraft.id, newPoster.sourceDraftId)
        }

    @Test
    fun `explicit preferences restoration validates allowed enums and ignores invalid preference values`() =
        runTest(testDispatcher) {
            val repo = createRepository()
            preferencesRepository.setThemeMode(AppThemeMode.LIGHT)
            preferencesRepository.setDefaultAspectRatio(AspectRatioPreset.RATIO_1_1)
            preferencesRepository.setDefaultLanguage("English")

            // 1. Valid preferences restored when authorized
            val validZip = createBackupZipFile(
                targetFile = File(tempTestDir, "valid_prefs_backup.zip"),
                preferences = BackupPreferencesRecord("DARK", "RATIO_16_9", "Bikol")
            )
            val validUri = Uri.fromFile(validZip)
            val preview = repo.prepareRestorePreview(validUri, restorePreferences = true).getOrThrow()
            assertTrue(preview.restorePreferencesSelected)
            val res = repo.executeRestore(
                RestoreConfirmationRequest(validUri, preview.archiveSha256, restorePreferences = true, confirmedByUser = true)
            ).getOrThrow()
            assertTrue(res.preferencesRestored)

            val prefsAfter = preferencesRepository.observePreferences().first()
            assertEquals(AppThemeMode.DARK, prefsAfter.themeMode)
            assertEquals(AspectRatioPreset.RATIO_16_9, prefsAfter.defaultAspectRatio)
            assertEquals("Bikol", prefsAfter.defaultLanguage)

            // 2. Invalid preference values (UNKNOWN_THEME, CUSTOM aspect, unsupported language) are NEVER imported
            val invalidPrefsZip = createBackupZipFile(
                targetFile = File(tempTestDir, "invalid_prefs_backup.zip"),
                preferences = BackupPreferencesRecord("UNKNOWN_THEME", "CUSTOM", "Esperanto")
            )
            val invalidUri = Uri.fromFile(invalidPrefsZip)
            val invalidPrefsPreview = repo.prepareRestorePreview(invalidUri, restorePreferences = true).getOrThrow()
            assertTrue(invalidPrefsPreview.isEligibleToRestore)
            assertTrue(invalidPrefsPreview.warnings.isNotEmpty())
            assertTrue(invalidPrefsPreview.skippedItems.size >= 3)

            val res2 = repo.executeRestore(
                RestoreConfirmationRequest(invalidUri, invalidPrefsPreview.archiveSha256, restorePreferences = true, confirmedByUser = true)
            ).getOrThrow()
            assertFalse(res2.preferencesRestored)
            val prefsUnchanged = preferencesRepository.observePreferences().first()
            assertEquals(AppThemeMode.DARK, prefsUnchanged.themeMode)
            assertEquals(AspectRatioPreset.RATIO_16_9, prefsUnchanged.defaultAspectRatio)
            assertEquals("Bikol", prefsUnchanged.defaultLanguage)
        }

    @Test
    fun `invalid or modified archive after preview is rejected cleanly before storage mutation`() =
        runTest(testDispatcher) {
            val repo = createRepository()

            val corruptFile = File(tempTestDir, "not_a_zip.zip").apply { writeText("INVALID") }
            val rejectedPreview = repo.prepareRestorePreview(Uri.fromFile(corruptFile)).getOrThrow()
            assertFalse(rejectedPreview.isEligibleToRestore)
            assertTrue(rejectedPreview.blockingErrors.isNotEmpty())

            // Corrupt asset bytes inside otherwise valid ZIP -> rejected cleanly before storage mutation
            val assetBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 90, 90, Color.CYAN)
            val assetPath = "assets/imported_backgrounds/imported_bad_sha.png"
            val corruptedAssetArchive = File(tempTestDir, "corrupt_asset_sha.zip")
            run {
                val payload = BackupPayload(
                    formatVersion = BackupFormatSpec.CURRENT_FORMAT_VERSION,
                    createdAtEpochMs = fixedClockMs,
                    preferences = BackupPreferencesRecord("SYSTEM", "RATIO_4_5", "English"),
                    importedBackgrounds = listOf(
                        BackupImportedBackgroundRecord(
                            "imported_bad_sha", "Bad", "IMPORTED", assetPath, "image/png", 90, 90, "PNG", 10L, "U", "L"
                        )
                    ),
                    drafts = emptyList(),
                    posters = emptyList()
                )
                val payloadBytes = BackupArchiveCodec.encodePayload(payload).toByteArray(Charsets.UTF_8)
                val manifest = BackupManifest(
                    appVersionName = "1.0-test",
                    appVersionCode = 9,
                    createdAtEpochMs = fixedClockMs,
                    posterCount = 0,
                    draftCount = 0,
                    importedBackgroundCount = 1,
                    hasPreferences = true,
                    dataSha256 = BackupArchiveCodec.sha256Hex(payloadBytes),
                    dataByteLength = payloadBytes.size.toLong(),
                    assets = listOf(
                        BackupAssetManifestEntry(
                            "imported_bad_sha", assetPath, "image/png", "PNG", 90, 90,
                            assetBytes.size.toLong(), BackupArchiveCodec.sha256Hex(assetBytes)
                        )
                    )
                )
                ZipOutputStream(FileOutputStream(corruptedAssetArchive).buffered()).use { zos ->
                    zos.putNextEntry(ZipEntry(BackupFormatSpec.MANIFEST_ENTRY_NAME))
                    zos.write(BackupArchiveCodec.encodeManifest(manifest).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry(BackupFormatSpec.DATA_ENTRY_NAME))
                    zos.write(payloadBytes)
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry(assetPath))
                    zos.write(assetBytes.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() })
                    zos.closeEntry()
                }
            }
            val corruptAssetUri = Uri.fromFile(corruptedAssetArchive)
            val corruptAssetPreview = repo.prepareRestorePreview(corruptAssetUri).getOrThrow()
            assertFalse(corruptAssetPreview.isEligibleToRestore)
            val corruptAssetExec = repo.executeRestore(
                RestoreConfirmationRequest(corruptAssetUri, corruptAssetPreview.archiveSha256, restorePreferences = false, confirmedByUser = true)
            )
            assertTrue(corruptAssetExec.isFailure)
            assertTrue(corruptAssetExec.exceptionOrNull() is BackupRestoreException.ValidationRejected)
            assertEquals(0, database.importedBackgroundDao().getAllImportedBackgroundsOnce().size)

            // Valid backup created, previewed, then tampered before executeRestore
            val zipFile = createBackupZipFile(targetFile = File(tempTestDir, "tamper_after_preview.zip"))
            val uri = Uri.fromFile(zipFile)
            val validPreview = repo.prepareRestorePreview(uri).getOrThrow()
            assertTrue(validPreview.isEligibleToRestore)

            zipFile.appendText("TAMPER")
            val executeRes = repo.executeRestore(
                RestoreConfirmationRequest(uri, validPreview.archiveSha256, restorePreferences = false, confirmedByUser = true)
            )
            assertTrue(executeRes.isFailure)
            assertTrue(executeRes.exceptionOrNull() is BackupRestoreException.ArchiveChangedSincePreview)
            assertFalse(repo.hasPendingRestoreJournal())
        }

    @Test
    fun `file installation failure and Room transaction failure roll back newly created files while protecting pre-existing files`() =
        runTest(testDispatcher) {
            // Pre-existing imported file on disk that MUST NEVER be deleted on rollback
            val existingFile = File(File(context.filesDir, "imported_backgrounds").apply { mkdirs() }, "preexisting.png")
                .apply { writeBytes(createValidImageBytes(Bitmap.CompressFormat.PNG, 80, 80, Color.BLACK)) }
            database.importedBackgroundDao().upsertImportedBackground(
                ImportedBackgroundEntity(
                    id = "preexisting",
                    displayName = "Pre-existing",
                    category = "IMPORTED",
                    filePath = existingFile.absolutePath,
                    thumbnailPath = existingFile.absolutePath,
                    widthPx = 80,
                    heightPx = 80,
                    fileFormat = "PNG",
                    importedAtEpochMs = 1L,
                    attribution = "Local",
                    licenseInfo = "Local"
                )
            )

            val img1 = createValidImageBytes(Bitmap.CompressFormat.PNG, 100, 100, Color.BLUE)
            val img2 = createValidImageBytes(Bitmap.CompressFormat.PNG, 100, 100, Color.YELLOW)
            val asset1Path = "assets/imported_backgrounds/imported_fault_1.png"
            val asset2Path = "assets/imported_backgrounds/imported_fault_2.png"
            val zipFile = createBackupZipFile(
                targetFile = File(tempTestDir, "two_assets_fault.zip"),
                importedBackgrounds = listOf(
                    BackupImportedBackgroundRecord(
                        "imported_fault_1", "Fault 1", "IMPORTED", asset1Path, "image/png", 100, 100, "PNG", 10L, "U", "L"
                    ),
                    BackupImportedBackgroundRecord(
                        "imported_fault_2", "Fault 2", "IMPORTED", asset2Path, "image/png", 100, 100, "PNG", 11L, "U", "L"
                    )
                ),
                posters = listOf(
                    BackupPosterRecord(
                        1L, "Should Roll Back", "Verse", "Ref", "English", "", "",
                        "imported_fault_1", BackgroundSourceType.IMPORTED.name,
                        EditorLayoutPreset.CLASSIC_CATHOLIC.name, AspectRatioPreset.RATIO_4_5.name,
                        PosterEditorStateCodec.encode(PosterEditorState()), false, null, 10L, 10L
                    )
                ),
                assetEntries = listOf(
                    BackupAssetManifestEntry("imported_fault_1", asset1Path, "image/png", "PNG", 100, 100, img1.size.toLong(), BackupArchiveCodec.sha256Hex(img1)) to img1,
                    BackupAssetManifestEntry("imported_fault_2", asset2Path, "image/png", "PNG", 100, 100, img2.size.toLong(), BackupArchiveCodec.sha256Hex(img2)) to img2
                )
            )
            val uri = Uri.fromFile(zipFile)

            // 1. Fault during 2nd file install -> cleans up 1st file, leaves pre-existing intact, 0 DB changes
            val repoFileFault = createRepository(faultInjector = RestoreFaultInjector { point, _ ->
                if (point == RestoreFaultPoint.MID_INSTALL_ASSETS_SECOND_FILE) {
                    throw IOException("Simulated disk full during 2nd asset")
                }
            })
            val preview1 = repoFileFault.prepareRestorePreview(uri).getOrThrow()
            val fileFailRes = repoFileFault.executeRestore(
                RestoreConfirmationRequest(uri, preview1.archiveSha256, restorePreferences = false, confirmedByUser = true)
            )
            assertTrue(fileFailRes.isFailure)
            assertTrue(existingFile.exists())
            assertFalse(File(context.filesDir, "imported_backgrounds/imported_fault_1.png").exists())
            assertFalse(File(context.filesDir, "imported_thumbnails/imported_fault_1_thumb.jpg").exists())
            assertEquals(1, database.importedBackgroundDao().getAllImportedBackgroundsOnce().size)
            assertEquals(0, database.posterDao().getAllPostersOnce().size)
            assertFalse(repoFileFault.hasPendingRestoreJournal())

            // 2. Fault inside Room transaction before commit -> Room rolls back & both newly installed files are cleaned
            val repoRoomFault = createRepository(faultInjector = RestoreFaultInjector { point, _ ->
                if (point == RestoreFaultPoint.INSIDE_ROOM_TRANSACTION_BEFORE_COMMIT) {
                    throw IllegalStateException("Simulated SQLite write error before commit")
                }
            })
            val roomFailRes = repoRoomFault.executeRestore(
                RestoreConfirmationRequest(uri, preview1.archiveSha256, restorePreferences = false, confirmedByUser = true)
            )
            assertTrue(roomFailRes.isFailure)
            assertTrue(roomFailRes.exceptionOrNull() is BackupRestoreException.DatabaseTransactionFailed)
            assertTrue(existingFile.exists())
            assertFalse(File(context.filesDir, "imported_backgrounds/imported_fault_1.png").exists())
            assertFalse(File(context.filesDir, "imported_backgrounds/imported_fault_2.png").exists())
            assertEquals(1, database.importedBackgroundDao().getAllImportedBackgroundsOnce().size)
            assertEquals(0, database.posterDao().getAllPostersOnce().size)
            assertFalse(repoRoomFault.hasPendingRestoreJournal())
        }

    @Test
    fun `DataStore failure restores prior preferences cleanly while keeping merged Room records intact`() =
        runTest(testDispatcher) {
            val flakyPrefs = object : PreferencesRepository {
                private val flow = MutableStateFlow(
                    StudioPreferences(AppThemeMode.LIGHT, AspectRatioPreset.RATIO_1_1, "English")
                )
                var failOnAspectRatio = true

                override fun observePreferences(): Flow<StudioPreferences> = flow
                override suspend fun setThemeMode(themeMode: AppThemeMode) {
                    flow.value = flow.value.copy(themeMode = themeMode)
                }
                override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) {
                    if (failOnAspectRatio && aspectRatio == AspectRatioPreset.RATIO_16_9) {
                        throw IOException("Simulated DataStore write failure")
                    }
                    flow.value = flow.value.copy(defaultAspectRatio = aspectRatio)
                }
                override suspend fun setDefaultLanguage(language: String) {
                    flow.value = flow.value.copy(defaultLanguage = language)
                }
            }

            val repo = createRepository(prefsRepo = flakyPrefs)
            val zipFile = createBackupZipFile(
                targetFile = File(tempTestDir, "datastore_fail_backup.zip"),
                preferences = BackupPreferencesRecord("DARK", "RATIO_16_9", "Tagalog"),
                posters = listOf(
                    BackupPosterRecord(
                        3L, "Merged Poster Before Pref Fail", "Grace", "John 1:16", "English", "", "",
                        "classic_burgundy_missal", BackgroundSourceType.BUILT_IN.name,
                        EditorLayoutPreset.CLASSIC_CATHOLIC.name, AspectRatioPreset.RATIO_4_5.name,
                        PosterEditorStateCodec.encode(PosterEditorState()), false, null, 10L, 10L
                    )
                )
            )
            val uri = Uri.fromFile(zipFile)
            val preview = repo.prepareRestorePreview(uri, restorePreferences = true).getOrThrow()

            val res = repo.executeRestore(
                RestoreConfirmationRequest(uri, preview.archiveSha256, restorePreferences = true, confirmedByUser = true)
            )
            assertTrue(res.isFailure)
            val err = res.exceptionOrNull()
            assertTrue(err is BackupRestoreException.PreferencesRestoreFailed)
            assertTrue((err as BackupRestoreException.PreferencesRestoreFailed).rolledBackPriorPrefs)

            // Prior preferences restored cleanly (theme was changed to DARK mid-step, then rolled back to LIGHT!)
            val recoveredPrefs = flakyPrefs.observePreferences().first()
            assertEquals(AppThemeMode.LIGHT, recoveredPrefs.themeMode)
            assertEquals(AspectRatioPreset.RATIO_1_1, recoveredPrefs.defaultAspectRatio)
            assertEquals("English", recoveredPrefs.defaultLanguage)
            // Merged poster persisted cleanly
            assertEquals(1, database.posterDao().getAllPostersOnce().size)
            assertFalse(repo.hasPendingRestoreJournal())
        }

    @Test
    fun `crash recovery handles pre-commit file cleanup, post-Room-commit duplicate-free resume, and corrupt journal quarantine`() =
        runTest(testDispatcher) {
            val imgBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 120, 120, Color.GREEN)
            val assetPath = "assets/imported_backgrounds/imported_crash_asset.png"
            val zipFile = createBackupZipFile(
                targetFile = File(tempTestDir, "crash_recovery.zip"),
                preferences = BackupPreferencesRecord("DARK", "RATIO_9_16", "Tagalog"),
                importedBackgrounds = listOf(
                    BackupImportedBackgroundRecord(
                        "imported_crash_asset", "Crash Asset", "IMPORTED", assetPath, "image/png", 120, 120, "PNG", 10L, "U", "L"
                    )
                ),
                drafts = listOf(
                    BackupDraftRecord(
                        "crash-draft-1", "Hold fast", "Rev 3:11", "English", "", "",
                        10L, 20L, true, "imported_crash_asset", BackgroundSourceType.IMPORTED.name,
                        PosterEditorStateCodec.encode(PosterEditorState())
                    )
                ),
                posters = listOf(
                    BackupPosterRecord(
                        44L, "Crash Recovery Poster", "Hold fast", "Rev 3:11", "English", "", "",
                        "imported_crash_asset", BackgroundSourceType.IMPORTED.name,
                        EditorLayoutPreset.CLASSIC_CATHOLIC.name, AspectRatioPreset.RATIO_4_5.name,
                        PosterEditorStateCodec.encode(PosterEditorState()), true, "crash-draft-1", 10L, 20L
                    )
                ),
                assetEntries = listOf(
                    BackupAssetManifestEntry("imported_crash_asset", assetPath, "image/png", "PNG", 120, 120, imgBytes.size.toLong(), BackupArchiveCodec.sha256Hex(imgBytes)) to imgBytes
                )
            )
            val uri = Uri.fromFile(zipFile)

            // Case 1: Crash AFTER file installation BEFORE Room DB commit
            val preCommitCrashRepo = createRepository(faultInjector = RestoreFaultInjector { point, _ ->
                if (point == RestoreFaultPoint.AFTER_ASSETS_INSTALLED_BEFORE_DB) {
                    throw SimulatedProcessInterruptionException("Simulated SIGKILL after file install before DB commit")
                }
            })
            val preview = preCommitCrashRepo.prepareRestorePreview(uri, restorePreferences = true).getOrThrow()
            var crashedPreCommit = false
            try {
                preCommitCrashRepo.executeRestore(
                    RestoreConfirmationRequest(uri, preview.archiveSha256, restorePreferences = true, confirmedByUser = true)
                )
            } catch (_: SimulatedProcessInterruptionException) {
                crashedPreCommit = true
            }
            assertTrue(crashedPreCommit)
            assertTrue(preCommitCrashRepo.hasPendingRestoreJournal())
            assertTrue(File(context.filesDir, "imported_backgrounds/imported_crash_asset.png").exists())

            // Starting another restore while journal is pending must demand recovery first
            val cleanRepo = createRepository()
            val blockedRes = cleanRepo.executeRestore(
                RestoreConfirmationRequest(uri, preview.archiveSha256, restorePreferences = false, confirmedByUser = true)
            )
            assertTrue(blockedRes.exceptionOrNull() is BackupRestoreException.PendingRecoveryRequired)

            // Run startup recovery -> rolls back restore-created files cleanly
            val preCommitRecovery = cleanRepo.recoverPendingRestoreIfNeeded()
            assertEquals(RestoreRecoveryOutcome.ROLLED_BACK_CLEANLY, preCommitRecovery.outcome)
            assertFalse(cleanRepo.hasPendingRestoreJournal())
            assertFalse(File(context.filesDir, "imported_backgrounds/imported_crash_asset.png").exists())
            assertEquals(0, database.posterDao().getAllPostersOnce().size)
            assertEquals(0, database.posterDraftDao().getAllDraftsOnce().size)

            // Case 2: Crash AFTER Room SQLite commit BEFORE journal updates state
            val postRoomCrashRepo = createRepository(faultInjector = RestoreFaultInjector { point, _ ->
                if (point == RestoreFaultPoint.AFTER_ROOM_COMMIT_BEFORE_JOURNAL_MARK) {
                    throw SimulatedProcessInterruptionException("Simulated SIGKILL right after Room commit")
                }
            })
            var crashedPostCommit = false
            try {
                postRoomCrashRepo.executeRestore(
                    RestoreConfirmationRequest(uri, preview.archiveSha256, restorePreferences = true, confirmedByUser = true)
                )
            } catch (_: SimulatedProcessInterruptionException) {
                crashedPostCommit = true
            }
            assertTrue(crashedPostCommit)
            assertTrue(cleanRepo.hasPendingRestoreJournal())
            assertEquals(1, database.posterDao().getAllPostersOnce().size)

            // Startup recovery detects Room commit and RESUMES to complete preferences, verify, and clean journal without duplicating!
            val postCommitRecovery = cleanRepo.recoverPendingRestoreIfNeeded()
            assertEquals(RestoreRecoveryOutcome.RESUMED_AND_COMPLETED, postCommitRecovery.outcome)
            val resumedResult = requireNotNull(postCommitRecovery.restoredResult)
            assertEquals(1, resumedResult.postersImported)
            assertTrue(resumedResult.preferencesRestored)
            assertFalse(cleanRepo.hasPendingRestoreJournal())
            assertEquals(1, database.posterDao().getAllPostersOnce().size)
            assertEquals(1, database.posterDraftDao().getAllDraftsOnce().size)
            assertEquals(1, database.importedBackgroundDao().getAllImportedBackgroundsOnce().size)
            assertEquals(AppThemeMode.DARK, preferencesRepository.observePreferences().first().themeMode)

            // Retrying same restore after crash recovery adds ZERO duplicates
            val retryAfterRecovery = cleanRepo.executeRestore(
                RestoreConfirmationRequest(uri, preview.archiveSha256, restorePreferences = false, confirmedByUser = true)
            ).getOrThrow()
            assertEquals(0, retryAfterRecovery.totalImportedCount)
            assertEquals(3, retryAfterRecovery.totalSkippedDuplicateCount)

            // Case 3: Corrupt journal file handling
            journalStore.activeJournalFile.parentFile?.mkdirs()
            journalStore.activeJournalFile.writeText("{ \"corrupt\": true }")
            assertTrue(cleanRepo.hasPendingRestoreJournal())
            val corruptRecovery = cleanRepo.recoverPendingRestoreIfNeeded()
            assertEquals(RestoreRecoveryOutcome.CORRUPT_JOURNAL_QUARANTINED, corruptRecovery.outcome)
            assertFalse(cleanRepo.hasPendingRestoreJournal())
            // Existing restored records remain intact
            assertEquals(1, database.posterDao().getAllPostersOnce().size)
        }

    @Test
    fun `matching asset SHA256 is reused without overwrite for newly imported poster`() =
        runTest(testDispatcher) {
            val repo = createRepository()
            val sharedBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 150, 150, Color.MAGENTA)
            val sharedAssetId = "imported_reusable_bg"
            val bgFile = File(File(context.filesDir, "imported_backgrounds").apply { mkdirs() }, "$sharedAssetId.png")
                .apply { writeBytes(sharedBytes) }
            val thumbFile = File(File(context.filesDir, "imported_thumbnails").apply { mkdirs() }, "${sharedAssetId}_thumb.jpg")
                .apply { writeBytes(sharedBytes) }
            val originalLastModified = bgFile.lastModified() - 50_000L
            bgFile.setLastModified(originalLastModified)

            database.importedBackgroundDao().upsertImportedBackground(
                ImportedBackgroundEntity(
                    id = sharedAssetId,
                    displayName = "Original Name",
                    category = "IMPORTED",
                    filePath = bgFile.absolutePath,
                    thumbnailPath = thumbFile.absolutePath,
                    widthPx = 150,
                    heightPx = 150,
                    fileFormat = "PNG",
                    importedAtEpochMs = 100L,
                    attribution = "Local",
                    licenseInfo = "Local"
                )
            )

            val assetPath = "assets/imported_backgrounds/$sharedAssetId.png"
            val assetEntry = BackupAssetManifestEntry(
                sharedAssetId,
                assetPath,
                "image/png",
                "PNG",
                150,
                150,
                sharedBytes.size.toLong(),
                BackupArchiveCodec.sha256Hex(sharedBytes)
            )
            val zipFile = createBackupZipFile(
                targetFile = File(tempTestDir, "reuse_asset.zip"),
                importedBackgrounds = listOf(
                    BackupImportedBackgroundRecord(
                        sharedAssetId, "Backup Name", "IMPORTED", assetPath, "image/png", 150, 150, "PNG", 200L, "B", "L"
                    )
                ),
                posters = listOf(
                    BackupPosterRecord(
                        77L, "Poster Reusing Existing Asset", "Light", "John 1:5", "English", "", "",
                        sharedAssetId, BackgroundSourceType.IMPORTED.name,
                        EditorLayoutPreset.CLASSIC_CATHOLIC.name, AspectRatioPreset.RATIO_4_5.name,
                        PosterEditorStateCodec.encode(PosterEditorState()), false, null, 200L, 200L
                    )
                ),
                assetEntries = listOf(assetEntry to sharedBytes)
            )
            val uri = Uri.fromFile(zipFile)
            val preview = repo.prepareRestorePreview(uri).getOrThrow()
            assertEquals(1, preview.importedBackgroundsReusedCount)
            assertEquals(0, preview.importedBackgroundsToImportCount)
            assertEquals(1, preview.postersToImportCount)

            val result = repo.executeRestore(
                RestoreConfirmationRequest(uri, preview.archiveSha256, restorePreferences = false, confirmedByUser = true)
            ).getOrThrow()
            assertEquals(1, result.assetsReused)
            assertEquals(0, result.assetsInstalled)
            assertEquals(1, result.postersImported)
            assertEquals(originalLastModified, bgFile.lastModified())
            assertEquals("Original Name", database.importedBackgroundDao().getImportedBackgroundById(sharedAssetId)!!.displayName)
            assertEquals(sharedAssetId, database.posterDao().getPosterById(77L)!!.backgroundKey)
        }

    @Test
    fun `coroutine cancellation at every major stage cleans temporary and restore-created files cleanly`() =
        runTest(testDispatcher) {
            val imgBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 100, 100, Color.DKGRAY)
            val assetPath = "assets/imported_backgrounds/imported_cancel.png"
            val zipFile = createBackupZipFile(
                targetFile = File(tempTestDir, "cancel_restore.zip"),
                importedBackgrounds = listOf(
                    BackupImportedBackgroundRecord(
                        "imported_cancel", "CancelBg", "IMPORTED", assetPath, "image/png", 100, 100, "PNG", 10L, "U", "L"
                    )
                ),
                posters = listOf(
                    BackupPosterRecord(
                        88L, "Cancel Poster", "Peace", "John 14:27", "English", "", "",
                        "imported_cancel", BackgroundSourceType.IMPORTED.name,
                        EditorLayoutPreset.CLASSIC_CATHOLIC.name, AspectRatioPreset.RATIO_4_5.name,
                        PosterEditorStateCodec.encode(PosterEditorState()), false, null, 10L, 10L
                    )
                ),
                assetEntries = listOf(
                    BackupAssetManifestEntry("imported_cancel", assetPath, "image/png", "PNG", 100, 100, imgBytes.size.toLong(), BackupArchiveCodec.sha256Hex(imgBytes)) to imgBytes
                )
            )
            val uri = Uri.fromFile(zipFile)

            val faultPointsToCancelAt = listOf(
                RestoreFaultPoint.BEFORE_STAGE_ASSETS,
                RestoreFaultPoint.AFTER_STAGE_ASSETS_BEFORE_INSTALL,
                RestoreFaultPoint.AFTER_ASSETS_INSTALLED_BEFORE_DB,
                RestoreFaultPoint.INSIDE_ROOM_TRANSACTION_BEFORE_COMMIT
            )
            for (faultPoint in faultPointsToCancelAt) {
                val cancelingRepo = createRepository(faultInjector = RestoreFaultInjector { point, _ ->
                    if (point == faultPoint) {
                        throw CancellationException("User cancelled at $faultPoint")
                    }
                })
                val preview = cancelingRepo.prepareRestorePreview(uri).getOrThrow()
                var cancelled = false
                val job = async {
                    try {
                        cancelingRepo.executeRestore(
                            RestoreConfirmationRequest(uri, preview.archiveSha256, restorePreferences = false, confirmedByUser = true)
                        )
                    } catch (c: CancellationException) {
                        cancelled = true
                        throw c
                    }
                }
                runCatching { job.await() }
                assertTrue("Expected cancellation at $faultPoint", cancelled || job.isCancelled)
                assertFalse("Pending journal remained after $faultPoint", cancelingRepo.hasPendingRestoreJournal())
                assertFalse("File remained after $faultPoint", File(context.filesDir, "imported_backgrounds/imported_cancel.png").exists())
                assertTrue("Stage dir not empty after $faultPoint", journalStore.stageRootDir.listFiles().orEmpty().isEmpty())
                assertEquals(0, database.posterDao().getAllPostersOnce().size)
                assertNull(cancelingRepo.restoreProgress.value)
            }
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
            appVersionCode = 9,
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

    private fun createValidImageBytes(
        format: Bitmap.CompressFormat,
        width: Int,
        height: Int,
        color: Int
    ): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        return ByteArrayOutputStream().use { out ->
            bmp.compress(format, 90, out)
            bmp.recycle()
            out.toByteArray()
        }
    }
}
