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
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreManager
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
import com.catholicstudio.bibleverseposter.domain.model.BackupAppCompatibility
import com.catholicstudio.bibleverseposter.domain.model.BackupAssetManifestEntry
import com.catholicstudio.bibleverseposter.domain.model.BackupAssetValidationStatus
import com.catholicstudio.bibleverseposter.domain.model.BackupDataIntegrityStatus
import com.catholicstudio.bibleverseposter.domain.model.BackupDraftRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.BackupImportedBackgroundRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionException
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionStage
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionStatus
import com.catholicstudio.bibleverseposter.domain.model.BackupManifest
import com.catholicstudio.bibleverseposter.domain.model.BackupPayload
import com.catholicstudio.bibleverseposter.domain.model.BackupPosterRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupPreferencesRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupSecurityBounds
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.Executor
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupArchiveInspectionAndValidationTest {

    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var preferencesDataStore: StudioPreferencesDataStore
    private lateinit var preferencesRepository: LocalPreferencesRepository
    private lateinit var importedStorageManager: ImportedBackgroundStorageManager
    private lateinit var exporter: BackupPackageExporter
    private lateinit var inspector: BackupPackageInspector
    private lateinit var backupRepository: LocalBackupRepository
    private lateinit var tempTestDir: File
    private val testDispatcher = StandardTestDispatcher()

    private val fixedClockMs = 1_765_555_000_000L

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
            appVersionCode = 8,
            ioDispatcher = testDispatcher,
            clockMs = { fixedClockMs }
        )
        inspector = BackupPackageInspector(
            context = context,
            ioDispatcher = testDispatcher
        )
        backupRepository = LocalBackupRepository(
            exporter = exporter,
            inspector = inspector,
            restoreManager = BackupRestoreManager(
                context = context,
                database = database,
                preferencesRepository = preferencesRepository,
                inspector = inspector,
                ioDispatcher = testDispatcher
            )
        )
        tempTestDir = File(context.cacheDir, "inspect_test_archives").apply { mkdirs() }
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
        File(context.cacheDir, "backup_export_stage").deleteRecursively()
        File(context.cacheDir, BackupPackageInspector.STAGING_DIR_NAME).deleteRecursively()
        File(context.cacheDir, "inspect_test_archives").deleteRecursively()
    }

    @Test
    fun `valid Phase 8B archive passes inspection preserves exact UTF8 and leaves existing DB DataStore and files untouched`() =
        runTest(testDispatcher) {
            // Seed rich exported data
            val pngBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 220, 300, Color.MAGENTA)
            val importedBg = importedStorageManager.importFromStream(ByteArrayInputStream(pngBytes), "Sanctuary Light")
            database.importedBackgroundDao().upsertImportedBackground(
                ImportedBackgroundEntity(
                    id = importedBg.id,
                    displayName = importedBg.displayName,
                    category = "IMPORTED",
                    filePath = importedBg.filePath,
                    thumbnailPath = importedBg.thumbnailPath,
                    widthPx = importedBg.widthPx,
                    heightPx = importedBg.heightPx,
                    fileFormat = importedBg.fileFormat,
                    importedAtEpochMs = importedBg.importedAtEpochMs,
                    attribution = importedBg.attribution,
                    licenseInfo = importedBg.licenseInfo
                )
            )

            val stressVerse = "  “The Lord\tis my shepherd;\nI shall not want.” — Señor ñ ü ✨  "
            val stressRef = "\tPsalm 23:1 — ‘Good Shepherd’ "
            val stressReflection = "  Deep peace\t"
            val stressSignature = ""

            val editorJson = PosterEditorStateCodec.encode(PosterEditorState())
            database.posterDraftDao().upsertDraft(
                PosterDraftEntity(
                    id = "draft-active-1",
                    verseText = stressVerse,
                    reference = stressRef,
                    language = "Tagalog",
                    reflection = stressReflection,
                    signature = stressSignature,
                    createdAtEpochMs = 100L,
                    updatedAtEpochMs = 200L,
                    isActive = true,
                    selectedBackgroundId = importedBg.id,
                    selectedBackgroundType = BackgroundSourceType.IMPORTED.name,
                    editorStateJson = editorJson
                )
            )
            database.posterDraftDao().upsertDraft(
                PosterDraftEntity(
                    id = "draft-inactive-2",
                    verseText = "Be still.",
                    reference = "Psalm 46:10",
                    language = "English",
                    reflection = "",
                    signature = "Studio",
                    createdAtEpochMs = 50L,
                    updatedAtEpochMs = 80L,
                    isActive = false,
                    selectedBackgroundId = "classic_burgundy_missal",
                    selectedBackgroundType = BackgroundSourceType.BUILT_IN.name,
                    editorStateJson = editorJson
                )
            )
            database.posterDao().insertPoster(
                PosterEntity(
                    title = "Shepherd Poster",
                    verseText = stressVerse,
                    reference = stressRef,
                    language = "Tagalog",
                    reflection = stressReflection,
                    signature = stressSignature,
                    backgroundKey = importedBg.id,
                    backgroundType = BackgroundSourceType.IMPORTED.name,
                    layoutPreset = EditorLayoutPreset.CLASSIC_CATHOLIC.name,
                    aspectRatio = AspectRatioPreset.RATIO_4_5.name,
                    editorStateJson = editorJson,
                    isFavorite = true,
                    sourceDraftId = "draft-active-1",
                    createdAtEpochMs = 300L,
                    updatedAtEpochMs = 400L
                )
            )
            preferencesRepository.setThemeMode(AppThemeMode.DARK)
            preferencesRepository.setDefaultAspectRatio(AspectRatioPreset.RATIO_9_16)
            preferencesRepository.setDefaultLanguage("Tagalog")

            val archiveFile = File(tempTestDir, "valid_backup.zip")
            val exportRes = backupRepository.createBackupToUri(Uri.fromFile(archiveFile))
            assertTrue(exportRes.isSuccess)
            val archiveShaBefore = BackupArchiveCodec.sha256Hex(archiveFile.readBytes())

            // Now mutate local DB/DataStore AFTER creating archive to simulate different current studio state
            database.posterDao().insertPoster(
                PosterEntity(
                    title = "Current Local Poster That Must Stay Untouched",
                    verseText = "Current local verse",
                    reference = "Luke 1:37",
                    language = "English"
                )
            )
            preferencesRepository.setThemeMode(AppThemeMode.LIGHT)
            val posterCountBefore = database.posterDao().getAllPostersOnce().size
            val draftCountBefore = database.posterDraftDao().getAllDraftsOnce().size
            val bgCountBefore = database.importedBackgroundDao().getAllImportedBackgroundsOnce().size

            val stages = mutableListOf<BackupInspectionStage>()
            val inspectResult = backupRepository.inspectBackupUri(Uri.fromFile(archiveFile)) { progress ->
                stages.add(progress.stage)
            }

            assertTrue("Expected inspection success: ${inspectResult.exceptionOrNull()}", inspectResult.isSuccess)
            val preview = inspectResult.getOrThrow()

            assertEquals(BackupInspectionStatus.VALID, preview.status)
            assertTrue(preview.isRestorable)
            assertEquals(BackupAppCompatibility.COMPATIBLE, preview.compatibility)
            assertEquals(BackupFormatSpec.CURRENT_FORMAT_VERSION, preview.backupFormatVersion)
            assertEquals(BackupFormatSpec.APP_ID, preview.appId)
            assertEquals(BackupFormatSpec.ROOM_SCHEMA_VERSION, preview.roomSchemaVersion)
            assertEquals(1, preview.posterCount)
            assertEquals(2, preview.draftCount)
            assertEquals(1, preview.activeDraftCount)
            assertEquals(1, preview.inactiveDraftCount)
            assertEquals(1, preview.importedBackgroundCount)
            assertTrue(preview.hasPreferences)
            assertEquals("DARK", preview.preferencesSummary?.themeMode)
            assertEquals("RATIO_9_16", preview.preferencesSummary?.defaultAspectRatio)
            assertEquals("Tagalog", preview.preferencesSummary?.defaultLanguage)
            assertEquals(BackupDataIntegrityStatus.VERIFIED, preview.dataIntegrityStatus)
            assertTrue(preview.allAssetsValid)
            assertEquals(1, preview.assetValidationResults.size)
            assertEquals(BackupAssetValidationStatus.VERIFIED, preview.assetValidationResults.first().status)
            assertTrue(preview.warnings.isEmpty())
            assertTrue(preview.errors.isEmpty())
            assertNotNull(preview.validatedManifest)
            assertNotNull(preview.validatedPayload)

            // Exact UTF-8 preservation
            val parsedPoster = preview.validatedPayload!!.posters.first()
            assertArrayEquals(stressVerse.toByteArray(Charsets.UTF_8), parsedPoster.verseText.toByteArray(Charsets.UTF_8))
            assertArrayEquals(stressRef.toByteArray(Charsets.UTF_8), parsedPoster.reference.toByteArray(Charsets.UTF_8))
            assertArrayEquals(stressReflection.toByteArray(Charsets.UTF_8), parsedPoster.reflection.toByteArray(Charsets.UTF_8))
            assertArrayEquals(stressSignature.toByteArray(Charsets.UTF_8), parsedPoster.signature.toByteArray(Charsets.UTF_8))

            // Stages ordered properly
            assertTrue(BackupInspectionStage.OPENING_ARCHIVE in stages)
            assertTrue(BackupInspectionStage.SCANNING_ENTRIES in stages)
            assertTrue(BackupInspectionStage.VERIFYING_MANIFEST in stages)
            assertTrue(BackupInspectionStage.VERIFYING_DATA in stages)
            assertTrue(BackupInspectionStage.VERIFYING_ASSETS in stages)
            assertEquals(BackupInspectionStage.COMPLETED, stages.last())

            // Read-only invariant: current studio DB, preferences, and archive bytes untouched
            assertEquals(posterCountBefore, database.posterDao().getAllPostersOnce().size)
            assertEquals(draftCountBefore, database.posterDraftDao().getAllDraftsOnce().size)
            assertEquals(bgCountBefore, database.importedBackgroundDao().getAllImportedBackgroundsOnce().size)
            assertEquals(AppThemeMode.LIGHT, preferencesRepository.observePreferences().first().themeMode)
            assertEquals(archiveShaBefore, BackupArchiveCodec.sha256Hex(archiveFile.readBytes()))
            assertStagingCleaned()
        }

    @Test
    fun `empty non-zip and truncated zip files fail safely as INVALID_OR_UNSAFE`() =
        runTest(testDispatcher) {
            val emptyFile = File(tempTestDir, "empty.zip").apply { writeBytes(ByteArray(0)) }
            val emptyPreview = backupRepository.inspectBackupUri(Uri.fromFile(emptyFile)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, emptyPreview.status)
            assertFalse(emptyPreview.isRestorable)

            val plainText = File(tempTestDir, "not_a_zip.zip").apply { writeText("Hello Bible Verse Poster Studio") }
            val textPreview = backupRepository.inspectBackupUri(Uri.fromFile(plainText)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, textPreview.status)
            assertFalse(textPreview.isRestorable)

            // Truncate a valid ZIP in half
            val validZip = writeSyntheticBackupZip(File(tempTestDir, "base_for_truncate.zip"))
            val fullBytes = validZip.readBytes()
            val truncatedZip = File(tempTestDir, "truncated.zip").apply {
                writeBytes(fullBytes.copyOf(fullBytes.size / 2))
            }
            val truncatedPreview = backupRepository.inspectBackupUri(Uri.fromFile(truncatedZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, truncatedPreview.status)
            assertFalse(truncatedPreview.isRestorable)
            assertStagingCleaned()
        }

    @Test
    fun `missing or malformed manifest and wrong JSON field types are rejected`() =
        runTest(testDispatcher) {
            // Missing manifest.json
            val missingManifestZip = writeRawZipEntries(
                File(tempTestDir, "missing_manifest.zip"),
                listOf("backup_data.json" to "{}".toByteArray())
            )
            val missingManifest = backupRepository.inspectBackupUri(Uri.fromFile(missingManifestZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, missingManifest.status)
            assertEquals(BackupAppCompatibility.UNKNOWN_MANIFEST, missingManifest.compatibility)
            assertFalse(missingManifest.isRestorable)

            // Malformed JSON manifest
            val badJsonZip = writeRawZipEntries(
                File(tempTestDir, "bad_json_manifest.zip"),
                listOf("manifest.json" to "{ not valid json".toByteArray())
            )
            val badJson = backupRepository.inspectBackupUri(Uri.fromFile(badJsonZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, badJson.status)
            assertEquals(BackupAppCompatibility.UNKNOWN_MANIFEST, badJson.compatibility)

            // Wrong field types (posterCount as string "2" or float version 1.5)
            val baseData = encodeMinimalPayload().toByteArray(Charsets.UTF_8)
            val wrongTypeManifest = JSONObject().apply {
                put("backupFormatVersion", 1)
                put("minSupportedReaderVersion", 1)
                put("appId", BackupFormatSpec.APP_ID)
                put("appVersionName", "1.0")
                put("appVersionCode", 1)
                put("roomSchemaVersion", 5)
                put("createdAtEpochMs", fixedClockMs)
                put("posterCount", "0") // invalid type: String instead of Int
                put("draftCount", 0)
                put("importedBackgroundCount", 0)
                put("hasPreferences", true)
                put("dataSha256", BackupArchiveCodec.sha256Hex(baseData))
                put("dataByteLength", baseData.size.toLong())
                put("assets", org.json.JSONArray())
            }.toString()
            val wrongTypeZip = writeRawZipEntries(
                File(tempTestDir, "wrong_type_manifest.zip"),
                listOf(
                    "manifest.json" to wrongTypeManifest.toByteArray(Charsets.UTF_8),
                    "backup_data.json" to baseData
                )
            )
            val wrongType = backupRepository.inspectBackupUri(Uri.fromFile(wrongTypeZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, wrongType.status)
            assertFalse(wrongType.isRestorable)
            assertStagingCleaned()
        }

    @Test
    fun `unsupported future format version reader version or schema version returns UNSUPPORTED_VERSION`() =
        runTest(testDispatcher) {
            val dataBytes = encodeMinimalPayload().toByteArray(Charsets.UTF_8)
            val futureManifest = BackupManifest(
                backupFormatVersion = 99,
                minSupportedReaderVersion = 99,
                appId = BackupFormatSpec.APP_ID,
                appVersionName = "9.9",
                appVersionCode = 999,
                roomSchemaVersion = 99,
                createdAtEpochMs = fixedClockMs,
                posterCount = 0,
                draftCount = 0,
                importedBackgroundCount = 0,
                hasPreferences = true,
                dataSha256 = BackupArchiveCodec.sha256Hex(dataBytes),
                dataByteLength = dataBytes.size.toLong(),
                assets = emptyList()
            )
            val zip = writeRawZipEntries(
                File(tempTestDir, "future_version.zip"),
                listOf(
                    "manifest.json" to BackupArchiveCodec.encodeManifest(futureManifest).toByteArray(Charsets.UTF_8),
                    "backup_data.json" to dataBytes
                )
            )
            val preview = backupRepository.inspectBackupUri(Uri.fromFile(zip)).getOrThrow()
            assertEquals(BackupInspectionStatus.UNSUPPORTED_VERSION, preview.status)
            assertEquals(BackupAppCompatibility.UNSUPPORTED_FUTURE_FORMAT, preview.compatibility)
            assertFalse(preview.isRestorable)
            assertEquals(99, preview.backupFormatVersion)
            assertNull(preview.validatedPayload)
            assertStagingCleaned()
        }

    @Test
    fun `wrong appId returns INCOMPATIBLE_APP_ID and INVALID_OR_UNSAFE`() =
        runTest(testDispatcher) {
            val dataBytes = encodeMinimalPayload().toByteArray(Charsets.UTF_8)
            val wrongAppManifest = BackupManifest(
                backupFormatVersion = 1,
                minSupportedReaderVersion = 1,
                appId = "com.other.apologetics.app",
                appVersionName = "1.0",
                appVersionCode = 1,
                roomSchemaVersion = 5,
                createdAtEpochMs = fixedClockMs,
                posterCount = 0,
                draftCount = 0,
                importedBackgroundCount = 0,
                hasPreferences = true,
                dataSha256 = BackupArchiveCodec.sha256Hex(dataBytes),
                dataByteLength = dataBytes.size.toLong(),
                assets = emptyList()
            )
            val zip = writeRawZipEntries(
                File(tempTestDir, "wrong_app_id.zip"),
                listOf(
                    "manifest.json" to BackupArchiveCodec.encodeManifest(wrongAppManifest).toByteArray(Charsets.UTF_8),
                    "backup_data.json" to dataBytes
                )
            )
            val preview = backupRepository.inspectBackupUri(Uri.fromFile(zip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, preview.status)
            assertEquals(BackupAppCompatibility.INCOMPATIBLE_APP_ID, preview.compatibility)
            assertFalse(preview.isRestorable)
            assertStagingCleaned()
        }

    @Test
    fun `missing data entry, data checksum mismatch, data length mismatch, and invalid UTF8 are caught`() =
        runTest(testDispatcher) {
            val validPayloadBytes = encodeMinimalPayload().toByteArray(Charsets.UTF_8)
            val baseManifest = BackupManifest(
                appVersionName = "1.0",
                appVersionCode = 1,
                createdAtEpochMs = fixedClockMs,
                posterCount = 0,
                draftCount = 0,
                importedBackgroundCount = 0,
                hasPreferences = true,
                dataSha256 = BackupArchiveCodec.sha256Hex(validPayloadBytes),
                dataByteLength = validPayloadBytes.size.toLong(),
                assets = emptyList()
            )
            val manifestBytes = BackupArchiveCodec.encodeManifest(baseManifest).toByteArray(Charsets.UTF_8)

            // 1. Missing backup_data.json
            val missingDataZip = writeRawZipEntries(
                File(tempTestDir, "missing_data.zip"),
                listOf("manifest.json" to manifestBytes)
            )
            val missingDataPreview = backupRepository.inspectBackupUri(Uri.fromFile(missingDataZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, missingDataPreview.status)
            assertEquals(BackupDataIntegrityStatus.MISSING, missingDataPreview.dataIntegrityStatus)
            assertFalse(missingDataPreview.isRestorable)

            // 2. Data byte length mismatch
            val alteredLenBytes = validPayloadBytes + " ".toByteArray(Charsets.UTF_8)
            val lenMismatchZip = writeRawZipEntries(
                File(tempTestDir, "data_len_mismatch.zip"),
                listOf("manifest.json" to manifestBytes, "backup_data.json" to alteredLenBytes)
            )
            val lenMismatchPreview = backupRepository.inspectBackupUri(Uri.fromFile(lenMismatchZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, lenMismatchPreview.status)
            assertEquals(BackupDataIntegrityStatus.BYTE_LENGTH_MISMATCH, lenMismatchPreview.dataIntegrityStatus)

            // 3. Same length, different content -> SHA-256 mismatch
            val sameLenTampered = validPayloadBytes.copyOf()
            sameLenTampered[sameLenTampered.size - 2] =
                if (sameLenTampered[sameLenTampered.size - 2] == ' '.code.toByte()) '\t'.code.toByte() else ' '.code.toByte()
            val badShaManifest = baseManifest.copy(dataSha256 = "0".repeat(64))
            val shaMismatchZip = writeRawZipEntries(
                File(tempTestDir, "data_sha_mismatch.zip"),
                listOf(
                    "manifest.json" to BackupArchiveCodec.encodeManifest(badShaManifest).toByteArray(Charsets.UTF_8),
                    "backup_data.json" to validPayloadBytes
                )
            )
            val shaMismatchPreview = backupRepository.inspectBackupUri(Uri.fromFile(shaMismatchZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, shaMismatchPreview.status)
            assertEquals(BackupDataIntegrityStatus.CHECKSUM_MISMATCH, shaMismatchPreview.dataIntegrityStatus)

            // 4. Invalid UTF-8 bytes matching length and SHA-256 -> caught by strict UTF-8 decoder
            val invalidUtf8 = byteArrayOf(0x7B, 0xFF.toByte(), 0xFE.toByte(), 0x7D)
            val utf8Manifest = baseManifest.copy(
                dataByteLength = invalidUtf8.size.toLong(),
                dataSha256 = BackupArchiveCodec.sha256Hex(invalidUtf8)
            )
            val badUtf8Zip = writeRawZipEntries(
                File(tempTestDir, "bad_utf8.zip"),
                listOf(
                    "manifest.json" to BackupArchiveCodec.encodeManifest(utf8Manifest).toByteArray(Charsets.UTF_8),
                    "backup_data.json" to invalidUtf8
                )
            )
            val badUtf8Preview = backupRepository.inspectBackupUri(Uri.fromFile(badUtf8Zip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, badUtf8Preview.status)
            assertEquals(BackupDataIntegrityStatus.MALFORMED_OR_INVALID, badUtf8Preview.dataIntegrityStatus)
            assertStagingCleaned()
        }

    @Test
    fun `asset missing, byte-length mismatch, checksum mismatch, corrupt image, and unlisted asset are detected`() =
        runTest(testDispatcher) {
            val pngBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 128, 128, Color.CYAN)
            val assetId = "imported_bg_test"
            val assetPath = "assets/imported_backgrounds/$assetId.png"
            val bgRecord = BackupImportedBackgroundRecord(
                id = assetId,
                displayName = "Test Cyan",
                category = "IMPORTED",
                archivePath = assetPath,
                mimeType = "image/png",
                widthPx = 128,
                heightPx = 128,
                fileFormat = "PNG",
                importedAtEpochMs = 1000L,
                attribution = "User",
                licenseInfo = "Local"
            )
            val payloadJson = encodeMinimalPayload(importedBackgrounds = listOf(bgRecord))
            val payloadBytes = payloadJson.toByteArray(Charsets.UTF_8)
            val expectedAssetEntry = BackupAssetManifestEntry(
                assetId = assetId,
                archivePath = assetPath,
                mimeType = "image/png",
                fileFormat = "PNG",
                widthPx = 128,
                heightPx = 128,
                byteLength = pngBytes.size.toLong(),
                sha256 = BackupArchiveCodec.sha256Hex(pngBytes)
            )
            val manifest = BackupManifest(
                appVersionName = "1.0",
                appVersionCode = 1,
                createdAtEpochMs = fixedClockMs,
                posterCount = 0,
                draftCount = 0,
                importedBackgroundCount = 1,
                hasPreferences = true,
                dataSha256 = BackupArchiveCodec.sha256Hex(payloadBytes),
                dataByteLength = payloadBytes.size.toLong(),
                assets = listOf(expectedAssetEntry)
            )
            val manifestBytes = BackupArchiveCodec.encodeManifest(manifest).toByteArray(Charsets.UTF_8)

            // 1. Missing asset in ZIP
            val missingAssetZip = writeRawZipEntries(
                File(tempTestDir, "missing_asset.zip"),
                listOf("manifest.json" to manifestBytes, "backup_data.json" to payloadBytes)
            )
            val missingPreview = backupRepository.inspectBackupUri(Uri.fromFile(missingAssetZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, missingPreview.status)
            assertFalse(missingPreview.allAssetsValid)
            assertEquals(BackupAssetValidationStatus.MISSING_IN_ARCHIVE, missingPreview.assetValidationResults.single().status)

            // 2. Asset byte-length mismatch
            val shorterBytes = pngBytes.copyOf(pngBytes.size - 10)
            val lenAssetZip = writeRawZipEntries(
                File(tempTestDir, "len_asset.zip"),
                listOf(
                    "manifest.json" to manifestBytes,
                    "backup_data.json" to payloadBytes,
                    assetPath to shorterBytes
                )
            )
            val lenPreview = backupRepository.inspectBackupUri(Uri.fromFile(lenAssetZip)).getOrThrow()
            assertEquals(BackupAssetValidationStatus.BYTE_LENGTH_MISMATCH, lenPreview.assetValidationResults.single().status)

            // 3. Asset SHA-256 mismatch (same byte count, flipped last byte)
            val flippedBytes = pngBytes.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 0xFF).toByte() }
            val shaAssetZip = writeRawZipEntries(
                File(tempTestDir, "sha_asset.zip"),
                listOf(
                    "manifest.json" to manifestBytes,
                    "backup_data.json" to payloadBytes,
                    assetPath to flippedBytes
                )
            )
            val shaPreview = backupRepository.inspectBackupUri(Uri.fromFile(shaAssetZip)).getOrThrow()
            assertEquals(BackupAssetValidationStatus.CHECKSUM_MISMATCH, shaPreview.assetValidationResults.single().status)

            // 4. Corrupt image binary (fake PNG magic + garbage, checksum & length matching manifest)
            val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + "NOT_AN_IMAGE".toByteArray()
            val corruptManifest = manifest.copy(
                assets = listOf(
                    expectedAssetEntry.copy(
                        byteLength = fakePng.size.toLong(),
                        sha256 = BackupArchiveCodec.sha256Hex(fakePng)
                    )
                )
            )
            val corruptZip = writeRawZipEntries(
                File(tempTestDir, "corrupt_asset.zip"),
                listOf(
                    "manifest.json" to BackupArchiveCodec.encodeManifest(corruptManifest).toByteArray(Charsets.UTF_8),
                    "backup_data.json" to payloadBytes,
                    assetPath to fakePng
                )
            )
            val corruptPreview = backupRepository.inspectBackupUri(Uri.fromFile(corruptZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, corruptPreview.status)
            assertEquals(BackupAssetValidationStatus.CORRUPT_OR_INVALID, corruptPreview.assetValidationResults.single().status)

            // 5. Unlisted asset in assets/imported_backgrounds/
            val unlistedZip = writeRawZipEntries(
                File(tempTestDir, "unlisted_asset.zip"),
                listOf(
                    "manifest.json" to manifestBytes,
                    "backup_data.json" to payloadBytes,
                    assetPath to pngBytes,
                    "assets/imported_backgrounds/sneaky_extra.png" to pngBytes
                )
            )
            val unlistedPreview = backupRepository.inspectBackupUri(Uri.fromFile(unlistedZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, unlistedPreview.status)
            assertFalse(unlistedPreview.allAssetsValid)
            assertStagingCleaned()
        }

    @Test
    fun `zip path traversal, unexpected entries, absolute paths, and duplicate entries are rejected`() =
        runTest(testDispatcher) {
            val baseManifestBytes = BackupArchiveCodec.encodeManifest(
                BackupManifest(
                    appVersionName = "1.0",
                    appVersionCode = 1,
                    createdAtEpochMs = fixedClockMs,
                    posterCount = 0,
                    draftCount = 0,
                    importedBackgroundCount = 0,
                    hasPreferences = true,
                    dataSha256 = BackupArchiveCodec.sha256Hex(encodeMinimalPayload().toByteArray()),
                    dataByteLength = encodeMinimalPayload().toByteArray().size.toLong(),
                    assets = emptyList()
                )
            ).toByteArray(Charsets.UTF_8)
            val baseDataBytes = encodeMinimalPayload().toByteArray(Charsets.UTF_8)

            val maliciousPaths = listOf(
                "../evil.png",
                "assets/imported_backgrounds/../../evil.png",
                "/manifest.json",
                "assets\\imported_backgrounds\\win.png",
                "assets/imported_backgrounds/subdir/",
                "unexpected/secret.txt",
                "assets/imported_backgrounds/script.sh"
            )
            maliciousPaths.forEachIndexed { idx, badPath ->
                val zip = writeRawZipEntries(
                    File(tempTestDir, "malicious_$idx.zip"),
                    listOf(
                        "manifest.json" to baseManifestBytes,
                        "backup_data.json" to baseDataBytes,
                        badPath to "x".toByteArray()
                    )
                )
                val preview = backupRepository.inspectBackupUri(Uri.fromFile(zip)).getOrThrow()
                assertEquals("Expected $badPath to fail", BackupInspectionStatus.INVALID_OR_UNSAFE, preview.status)
                assertFalse(preview.isRestorable)
                assertFalse(File(context.cacheDir, "evil.png").exists())
            }

            // Duplicate entry name crafted cleanly by patching entry name bytes in a written ZIP
            val dupZip = File(tempTestDir, "duplicate_entry.zip")
            val placeholderBytes = ByteArrayOutputStream().apply {
                ZipOutputStream(this).use { zos ->
                    zos.putNextEntry(ZipEntry("manifest.json"))
                    zos.write(baseManifestBytes)
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("manifest.jsox"))
                    zos.write(baseManifestBytes)
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("backup_data.json"))
                    zos.write(baseDataBytes)
                    zos.closeEntry()
                }
            }.toByteArray()
            val rawZipStr = String(placeholderBytes, Charsets.ISO_8859_1)
                .replace("manifest.jsox", "manifest.json")
            dupZip.writeBytes(rawZipStr.toByteArray(Charsets.ISO_8859_1))

            val dupPreview = backupRepository.inspectBackupUri(Uri.fromFile(dupZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, dupPreview.status)
            assertStagingCleaned()
        }

    @Test
    fun `oversized archive, excessive entry count, excessive decompressed size, and zip bomb ratio are blocked`() =
        runTest(testDispatcher) {
            val tinyBounds = BackupSecurityBounds(
                maxArchiveBytes = 4_096L,
                maxDecompressedTotalBytes = 8_192L,
                maxManifestJsonBytes = 4_096L,
                maxDataJsonBytes = 4_096L,
                maxSingleAssetBytes = 4_096L,
                maxEntryCount = 4,
                maxCompressionRatio = 10.0,
                minBytesForRatioCheck = 512L
            )
            val boundedInspector = BackupPackageInspector(
                context = context,
                ioDispatcher = testDispatcher,
                securityBounds = tinyBounds
            )

            // 1. Oversized archive (> 4 KB)
            val randomNoise = ByteArray(6_000) { (it * 31 + 7).toByte() }
            val oversizedZip = writeRawZipEntries(
                File(tempTestDir, "oversized.zip"),
                listOf("assets/imported_backgrounds/noise.png" to randomNoise)
            )
            val oversizedPreview = boundedInspector.inspectUri(Uri.fromFile(oversizedZip))
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, oversizedPreview.status)

            // 2. Zip bomb compression ratio (> 10:1 on > 512 bytes)
            val compressibleZeros = ByteArray(20_000) { 0 }
            val ratioBombZip = writeRawZipEntries(
                File(tempTestDir, "ratio_bomb.zip"),
                listOf("assets/imported_backgrounds/zeros.png" to compressibleZeros)
            )
            val bombPreview = boundedInspector.inspectUri(Uri.fromFile(ratioBombZip))
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, bombPreview.status)

            // 3. Excessive entry count (> 4)
            val manyEntriesZip = writeRawZipEntries(
                File(tempTestDir, "many_entries.zip"),
                listOf(
                    "assets/imported_backgrounds/a.png" to byteArrayOf(1),
                    "assets/imported_backgrounds/b.png" to byteArrayOf(1),
                    "assets/imported_backgrounds/c.png" to byteArrayOf(1),
                    "assets/imported_backgrounds/d.png" to byteArrayOf(1),
                    "assets/imported_backgrounds/e.png" to byteArrayOf(1)
                )
            )
            val manyPreview = boundedInspector.inspectUri(Uri.fromFile(manyEntriesZip))
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, manyPreview.status)
            assertStagingCleaned()
        }

    @Test
    fun `duplicate record IDs, missing imported asset reference, and malformed editorStateJson fail validation`() =
        runTest(testDispatcher) {
            // 1. Duplicate draft IDs
            val dupDraft = BackupDraftRecord(
                id = "same-draft-id",
                verseText = "V1",
                reference = "R1",
                language = "English",
                reflection = "",
                signature = "",
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 2L,
                isActive = false,
                selectedBackgroundId = null,
                selectedBackgroundType = null,
                editorStateJson = ""
            )
            val dupDraftZip = writeCustomPayloadZip(
                File(tempTestDir, "dup_drafts.zip"),
                encodeMinimalPayload(drafts = listOf(dupDraft, dupDraft.copy(verseText = "V2")))
            )
            val dupDraftPreview = backupRepository.inspectBackupUri(Uri.fromFile(dupDraftZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, dupDraftPreview.status)

            // 2. Poster referencing missing IMPORTED background
            val orphanPoster = BackupPosterRecord(
                sourcePosterId = 5L,
                title = "Orphan Poster",
                verseText = "Rejoice",
                reference = "Phil 4:4",
                language = "English",
                reflection = "",
                signature = "",
                backgroundKey = "imported_missing_999",
                backgroundType = BackgroundSourceType.IMPORTED.name,
                layoutPreset = EditorLayoutPreset.CLASSIC_CATHOLIC.name,
                aspectRatio = AspectRatioPreset.RATIO_4_5.name,
                editorStateJson = "",
                isFavorite = false,
                sourceDraftId = null,
                createdAtEpochMs = 10L,
                updatedAtEpochMs = 20L
            )
            val orphanZip = writeCustomPayloadZip(
                File(tempTestDir, "orphan_poster.zip"),
                encodeMinimalPayload(posters = listOf(orphanPoster))
            )
            val orphanPreview = backupRepository.inspectBackupUri(Uri.fromFile(orphanZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, orphanPreview.status)

            // 3. Malformed editorStateJson
            val malformedStatePoster = orphanPoster.copy(
                backgroundKey = "classic_burgundy_missal",
                backgroundType = BackgroundSourceType.BUILT_IN.name,
                editorStateJson = "{bad json"
            )
            val malformedZip = writeCustomPayloadZip(
                File(tempTestDir, "malformed_editor_json.zip"),
                encodeMinimalPayload(posters = listOf(malformedStatePoster))
            )
            val malformedPreview = backupRepository.inspectBackupUri(Uri.fromFile(malformedZip)).getOrThrow()
            assertEquals(BackupInspectionStatus.INVALID_OR_UNSAFE, malformedPreview.status)
            assertStagingCleaned()
        }

    @Test
    fun `invalid preferences, multiple active drafts, unknown built-in id, and unsafe stock URL produce VALID_WITH_WARNINGS without modifying payload`() =
        runTest(testDispatcher) {
            val activeDraft1 = BackupDraftRecord(
                id = "d1",
                verseText = "  Exact UTF-8 Text  ",
                reference = "John 1:1",
                language = "English",
                reflection = "",
                signature = "",
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 2L,
                isActive = true,
                selectedBackgroundId = "future_unknown_builtin",
                selectedBackgroundType = BackgroundSourceType.BUILT_IN.name,
                editorStateJson = ""
            )
            val activeDraft2 = activeDraft1.copy(id = "d2", isActive = true)
            val riskyPosterJson = JSONObject().apply {
                put("stockBackground", JSONObject().apply {
                    put("previewUrl", "http://insecure.example.com/img.jpg")
                })
            }.toString()
            val poster = BackupPosterRecord(
                sourcePosterId = 1L,
                title = "Warned Poster",
                verseText = "  Exact Verse  ",
                reference = "Luke 1:37",
                language = "Klingon",
                reflection = "",
                signature = "",
                backgroundKey = "classic_burgundy_missal",
                backgroundType = BackgroundSourceType.BUILT_IN.name,
                layoutPreset = EditorLayoutPreset.CLASSIC_CATHOLIC.name,
                aspectRatio = AspectRatioPreset.RATIO_4_5.name,
                editorStateJson = riskyPosterJson,
                isFavorite = false,
                sourceDraftId = null,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 2L
            )
            val payloadJson = encodeMinimalPayload(
                preferences = BackupPreferencesRecord(
                    themeMode = "UNKNOWN_THEME",
                    defaultAspectRatio = "RATIO_99_1",
                    defaultLanguage = "Esperanto"
                ),
                drafts = listOf(activeDraft1, activeDraft2),
                posters = listOf(poster)
            )
            val zip = writeCustomPayloadZip(File(tempTestDir, "warnings_valid.zip"), payloadJson)
            val preview = backupRepository.inspectBackupUri(Uri.fromFile(zip)).getOrThrow()

            assertEquals(BackupInspectionStatus.VALID_WITH_WARNINGS, preview.status)
            assertTrue(preview.isRestorable)
            assertTrue(preview.errors.isEmpty())
            assertTrue(preview.warnings.size >= 5)
            val validatedPayload = preview.validatedPayload!!
            assertEquals("  Exact UTF-8 Text  ", validatedPayload.drafts.first().verseText)
            assertEquals("  Exact Verse  ", validatedPayload.posters.first().verseText)
            assertStagingCleaned()
        }

    @Test
    fun `null URI, unopenable URI, underlying read IOException, and coroutine cancellation behave safely and clean staging`() =
        runTest(testDispatcher) {
            // 1. Null URI
            val nullRes = backupRepository.inspectBackupUri(null)
            assertTrue(nullRes.isFailure)
            assertTrue(nullRes.exceptionOrNull() is BackupInspectionException.NullSourceUri)

            // 2. Unopenable URI
            val missingUri = Uri.fromFile(File(tempTestDir, "does_not_exist.zip"))
            val missingRes = backupRepository.inspectBackupUri(missingUri)
            assertTrue(missingRes.isFailure)
            assertTrue(missingRes.exceptionOrNull() is BackupInspectionException.SourceOpenFailed)

            // 3. Underlying stream ReadError
            val ioErrUri = Uri.parse("content://com.catholicstudio.test.saf/read_fail/${UUID.randomUUID()}")
            Shadows.shadowOf(context.contentResolver).registerInputStream(
                ioErrUri,
                object : InputStream() {
                    override fun read(): Int = throw IOException("Simulated SAF disconnect")
                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        throw IOException("Simulated SAF disconnect")
                }
            )
            val ioRes = backupRepository.inspectBackupUri(ioErrUri)
            assertTrue(ioRes.isFailure)
            assertTrue(ioRes.exceptionOrNull() is BackupInspectionException.ReadError)

            // 4. Coroutine cancellation mid-inspection
            val validZip = writeSyntheticBackupZip(File(tempTestDir, "cancel_inspect.zip"))
            var observedCancellation = false
            val job = async {
                try {
                    backupRepository.inspectBackupUri(Uri.fromFile(validZip))
                } catch (c: CancellationException) {
                    observedCancellation = true
                    throw c
                }
            }
            job.cancel(CancellationException("User cancelled inspection"))
            runCatching { job.await() }
            assertTrue(observedCancellation || job.isCancelled)
            assertNull(backupRepository.inspectionProgress.value)
            assertStagingCleaned()
        }

    private fun assertStagingCleaned() {
        val stageRoot = File(context.cacheDir, BackupPackageInspector.STAGING_DIR_NAME)
        val remaining = stageRoot.listFiles().orEmpty()
        assertTrue(
            "Expected inspect staging directory to be empty, found: ${remaining.map { it.name }}",
            remaining.isEmpty()
        )
    }

    private fun encodeMinimalPayload(
        preferences: BackupPreferencesRecord = BackupPreferencesRecord("SYSTEM", "RATIO_4_5", "English"),
        importedBackgrounds: List<BackupImportedBackgroundRecord> = emptyList(),
        drafts: List<BackupDraftRecord> = emptyList(),
        posters: List<BackupPosterRecord> = emptyList()
    ): String {
        val payload = BackupPayload(
            formatVersion = BackupFormatSpec.CURRENT_FORMAT_VERSION,
            createdAtEpochMs = fixedClockMs,
            preferences = preferences,
            importedBackgrounds = importedBackgrounds,
            drafts = drafts,
            posters = posters
        )
        return JSONObject().apply {
            put("formatVersion", payload.formatVersion)
            put("createdAtEpochMs", payload.createdAtEpochMs)
            put("preferences", JSONObject().apply {
                put("themeMode", preferences.themeMode)
                put("defaultAspectRatio", preferences.defaultAspectRatio)
                put("defaultLanguage", preferences.defaultLanguage)
            })
            put("importedBackgrounds", org.json.JSONArray().apply {
                importedBackgrounds.forEach { bg ->
                    put(JSONObject().apply {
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
                    })
                }
            })
            put("drafts", org.json.JSONArray().apply {
                drafts.forEach { d ->
                    put(JSONObject().apply {
                        put("id", d.id)
                        put("verseText", d.verseText)
                        put("reference", d.reference)
                        put("language", d.language)
                        put("reflection", d.reflection)
                        put("signature", d.signature)
                        put("createdAtEpochMs", d.createdAtEpochMs)
                        put("updatedAtEpochMs", d.updatedAtEpochMs)
                        put("isActive", d.isActive)
                        put("selectedBackgroundId", d.selectedBackgroundId ?: JSONObject.NULL)
                        put("selectedBackgroundType", d.selectedBackgroundType ?: JSONObject.NULL)
                        put("editorStateJson", d.editorStateJson)
                    })
                }
            })
            put("posters", org.json.JSONArray().apply {
                posters.forEach { p ->
                    put(JSONObject().apply {
                        put("sourcePosterId", p.sourcePosterId)
                        put("title", p.title)
                        put("verseText", p.verseText)
                        put("reference", p.reference)
                        put("language", p.language)
                        put("reflection", p.reflection)
                        put("signature", p.signature)
                        put("backgroundKey", p.backgroundKey)
                        put("backgroundType", p.backgroundType ?: JSONObject.NULL)
                        put("layoutPreset", p.layoutPreset)
                        put("aspectRatio", p.aspectRatio)
                        put("editorStateJson", p.editorStateJson)
                        put("isFavorite", p.isFavorite)
                        put("sourceDraftId", p.sourceDraftId ?: JSONObject.NULL)
                        put("createdAtEpochMs", p.createdAtEpochMs)
                        put("updatedAtEpochMs", p.updatedAtEpochMs)
                    })
                }
            })
        }.toString()
    }

    private fun writeCustomPayloadZip(targetFile: File, rawPayloadJson: String): File {
        val payloadBytes = rawPayloadJson.toByteArray(Charsets.UTF_8)
        val parsed = BackupArchiveCodec.decodePayload(rawPayloadJson)
        val manifest = BackupManifest(
            appVersionName = "1.0",
            appVersionCode = 1,
            createdAtEpochMs = fixedClockMs,
            posterCount = parsed.posters.size,
            draftCount = parsed.drafts.size,
            importedBackgroundCount = parsed.importedBackgrounds.size,
            hasPreferences = true,
            dataSha256 = BackupArchiveCodec.sha256Hex(payloadBytes),
            dataByteLength = payloadBytes.size.toLong(),
            assets = emptyList()
        )
        return writeRawZipEntries(
            targetFile,
            listOf(
                BackupFormatSpec.MANIFEST_ENTRY_NAME to BackupArchiveCodec.encodeManifest(manifest).toByteArray(Charsets.UTF_8),
                BackupFormatSpec.DATA_ENTRY_NAME to payloadBytes
            )
        )
    }

    private fun writeSyntheticBackupZip(targetFile: File): File {
        return writeCustomPayloadZip(targetFile, encodeMinimalPayload())
    }

    private fun writeRawZipEntries(
        targetFile: File,
        entries: List<Pair<String, ByteArray>>
    ): File {
        ZipOutputStream(FileOutputStream(targetFile).buffered()).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                if (!name.endsWith("/") && bytes.isNotEmpty()) {
                    zos.write(bytes)
                }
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
