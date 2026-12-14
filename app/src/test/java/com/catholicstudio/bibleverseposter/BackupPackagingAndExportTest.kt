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
import com.catholicstudio.bibleverseposter.data.local.backgrounds.StockTempFileManager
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
import com.catholicstudio.bibleverseposter.domain.model.BackupExportException
import com.catholicstudio.bibleverseposter.domain.model.BackupExportProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupExportStage
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.DecorativeElementsConfig
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import com.catholicstudio.bibleverseposter.domain.model.TextEffectsConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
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
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executor
import java.util.zip.ZipInputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupPackagingAndExportTest {

    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var preferencesDataStore: StudioPreferencesDataStore
    private lateinit var preferencesRepository: LocalPreferencesRepository
    private lateinit var importedStorageManager: ImportedBackgroundStorageManager
    private lateinit var stockTempFileManager: StockTempFileManager
    private lateinit var exporter: BackupPackageExporter
    private lateinit var backupRepository: LocalBackupRepository
    private lateinit var tempTestDir: File
    private val testDispatcher = StandardTestDispatcher()

    private val fixedClockMs = 1_765_000_123_456L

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
        stockTempFileManager = StockTempFileManager(context)

        exporter = BackupPackageExporter(
            context = context,
            database = database,
            preferencesRepository = preferencesRepository,
            appVersionName = "1.0-test",
            appVersionCode = 7,
            ioDispatcher = testDispatcher,
            clockMs = { fixedClockMs }
        )
        val inspector = BackupPackageInspector(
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
        tempTestDir = File(context.cacheDir, "backup_test_outputs").apply { mkdirs() }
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
        File(context.filesDir, "saved_posters").deleteRecursively()
        File(context.filesDir, "poster_thumbnails").deleteRecursively()
        File(context.filesDir, "datastore").deleteRecursively()
        File(context.cacheDir, "shared_exports").deleteRecursively()
        File(context.cacheDir, "stock_temp").deleteRecursively()
        File(context.filesDir, "backup_restore_journal").deleteRecursively()
        File(context.filesDir, "backup_restore_stage").deleteRecursively()
        File(context.cacheDir, "backup_export_stage").deleteRecursively()
        File(context.cacheDir, "backup_inspect_stage").deleteRecursively()
        File(context.cacheDir, "backup_test_outputs").deleteRecursively()
    }

    @Test
    fun `complete backup packages posters active and inactive drafts imported assets and preferences with sha256 integrity and exact UTF8 scripture`() =
        runTest(testDispatcher) {
            // 1. Real imported backgrounds (PNG + JPEG)
            val pngStream = ByteArrayInputStream(createValidImageBytes(Bitmap.CompressFormat.PNG, 240, 320, Color.DKGRAY))
            val importedPng = importedStorageManager.importFromStream(pngStream, "Cathedral Stone")
            database.importedBackgroundDao().upsertImportedBackground(
                ImportedBackgroundEntity(
                    id = importedPng.id,
                    displayName = importedPng.displayName,
                    category = "IMPORTED",
                    filePath = importedPng.filePath,
                    thumbnailPath = importedPng.thumbnailPath,
                    widthPx = importedPng.widthPx,
                    heightPx = importedPng.heightPx,
                    fileFormat = importedPng.fileFormat,
                    importedAtEpochMs = importedPng.importedAtEpochMs,
                    attribution = importedPng.attribution,
                    licenseInfo = importedPng.licenseInfo
                )
            )

            val jpgStream = ByteArrayInputStream(createValidImageBytes(Bitmap.CompressFormat.JPEG, 300, 200, Color.BLUE))
            val importedJpg = importedStorageManager.importFromStream(jpgStream, "Olive Dawn")
            database.importedBackgroundDao().upsertImportedBackground(
                ImportedBackgroundEntity(
                    id = importedJpg.id,
                    displayName = importedJpg.displayName,
                    category = "IMPORTED",
                    filePath = importedJpg.filePath,
                    thumbnailPath = importedJpg.thumbnailPath,
                    widthPx = importedJpg.widthPx,
                    heightPx = importedJpg.heightPx,
                    fileFormat = importedJpg.fileFormat,
                    importedAtEpochMs = importedJpg.importedAtEpochMs,
                    attribution = importedJpg.attribution,
                    licenseInfo = importedJpg.licenseInfo
                )
            )

            // 2. Derived files & stock temp files that MUST be excluded
            val savedPostersDir = File(context.filesDir, "saved_posters").apply { mkdirs() }
            val fakeExportPng = File(savedPostersDir, "poster_derived.png").apply { writeText("DO_NOT_BACKUP_PNG") }
            val posterThumbsDir = File(context.filesDir, "poster_thumbnails").apply { mkdirs() }
            val fakeThumb = File(posterThumbsDir, "poster_thumb.jpg").apply { writeText("DO_NOT_BACKUP_THUMB") }
            val shareCacheFile = File(File(context.cacheDir, "shared_exports").apply { mkdirs() }, "share.png")
                .apply { writeText("DO_NOT_BACKUP_SHARE") }
            stockTempFileManager.writeTempFile(
                stableId = "openverse:999",
                bytes = createValidImageBytes(Bitmap.CompressFormat.JPEG, 128, 128, Color.GREEN),
                extension = "jpg",
                ttlMs = 60_000L
            )
            assertTrue(shareCacheFile.exists())
            assertEquals(1, stockTempFileManager.listStoredFileCount())

            // 3. Exact Scripture stress strings (tabs, leading/trailing spaces, smart quotes, em dashes, Unicode, diacritics, empty string)
            val stressVerse = "  “For God\tso loved the world,\nthat He gave His only Son.” — Señorita ñ é ü 🙏  "
            val stressRef = "\tJuan 3:16 — ‘Sacred’ "
            val stressReflection = "" // intentional empty string
            val stressSignature = "  @parish.st_jude\t "

            val customEditorState = PosterEditorState(
                layoutPreset = EditorLayoutPreset.EDITORIAL,
                aspectRatio = AspectRatioPreset.CUSTOM,
                customAspectWidth = 2f,
                customAspectHeight = 3f,
                verseBlock = TextBlockConfig(
                    fontFamily = PosterFontFamily.CINZEL,
                    fontSizeSp = 28f,
                    isBold = true,
                    isItalic = false,
                    colorArgb = 0xFFFFF4D2,
                    textAlign = PosterTextAlign.LEFT,
                    lineSpacingMultiplier = 1.45f,
                    letterSpacingEm = 0.08f,
                    opacity = 0.96f,
                    centerXFraction = 0.50f,
                    centerYFraction = 0.42f,
                    widthFraction = 0.80f
                ),
                textEffects = TextEffectsConfig(panelEnabled = true, panelOpacity = 0.55f),
                decorativeElements = DecorativeElementsConfig(showCornerAccents = true, borderThicknessDp = 3f),
                backgroundAdjustments = BackgroundAdjustmentsConfig(darkenOverlayAlpha = 0.25f)
            )
            val encodedCustomStateJson = PosterEditorStateCodec.encode(customEditorState)

            // Stock poster metadata (Openverse/Unsplash) — metadata only, never bytes
            val stockMeta = StockPosterBackgroundMetadata(
                stableId = "unsplash:u-42",
                provider = StockImageProvider.UNSPLASH,
                providerImageId = "u-42",
                title = "Golden Dawn Sky",
                previewUrl = "https://images.unsplash.com/photo-u42-small",
                regularUrl = "https://images.unsplash.com/photo-u42-regular",
                downloadUrl = "https://images.unsplash.com/photo-u42-full",
                sourcePageUrl = "https://unsplash.com/photos/u-42",
                widthPx = 1200,
                heightPx = 1600,
                photographerName = "Maria Santos",
                photographerProfileUrl = "https://unsplash.com/@mariasantos?utm_source=test",
                attributionText = "Photo by Maria Santos on Unsplash",
                licenseName = "Unsplash License",
                licenseUrl = "https://unsplash.com/license",
                downloadTrackingEndpoint = "https://api.unsplash.com/photos/u-42/download",
                requiresDownloadTracking = true,
                requiresVisibleExportCredit = true,
                showCreditOnPoster = true,
                trackedActionId = "action-tracked-123"
            )
            val stockEditorStateJson = PosterEditorStateCodec.encode(
                PosterEditorState(stockBackground = stockMeta)
            )

            // Active & inactive drafts
            val activeDraft = PosterDraftEntity(
                id = "draft-active-uuid",
                verseText = stressVerse,
                reference = stressRef,
                language = "Tagalog",
                reflection = stressReflection,
                signature = stressSignature,
                createdAtEpochMs = 1000L,
                updatedAtEpochMs = 2000L,
                isActive = true,
                selectedBackgroundId = importedPng.id,
                selectedBackgroundType = BackgroundSourceType.IMPORTED.name,
                editorStateJson = encodedCustomStateJson
            )
            val inactiveDraft = PosterDraftEntity(
                id = "draft-archived-uuid",
                verseText = "Be still and know.",
                reference = "Psalm 46:10",
                language = "English",
                reflection = "Quiet prayer",
                signature = "",
                createdAtEpochMs = 500L,
                updatedAtEpochMs = 900L,
                isActive = false,
                selectedBackgroundId = stockMeta.stableId,
                selectedBackgroundType = BackgroundSourceType.STOCK.name,
                editorStateJson = stockEditorStateJson
            )
            database.posterDraftDao().upsertDraft(activeDraft)
            database.posterDraftDao().upsertDraft(inactiveDraft)

            // Saved posters (one with imported + device paths/URIs that must be excluded, one with stock metadata)
            val savedId1 = database.posterDao().insertPoster(
                PosterEntity(
                    title = "John 3:16 Custom",
                    verseText = stressVerse,
                    reference = stressRef,
                    language = "Tagalog",
                    reflection = stressReflection,
                    signature = stressSignature,
                    backgroundKey = importedPng.id,
                    backgroundType = BackgroundSourceType.IMPORTED.name,
                    layoutPreset = EditorLayoutPreset.EDITORIAL.name,
                    aspectRatio = AspectRatioPreset.CUSTOM.name,
                    editorStateJson = encodedCustomStateJson,
                    isFavorite = true,
                    exportedImagePath = fakeExportPng.absolutePath,
                    exportedGalleryUri = "content://media/external/images/media/12345",
                    thumbnailPath = fakeThumb.absolutePath,
                    sourceDraftId = activeDraft.id,
                    createdAtEpochMs = 3000L,
                    updatedAtEpochMs = 4000L
                )
            )
            val savedId2 = database.posterDao().insertPoster(
                PosterEntity(
                    title = "Dawn Sky Stock",
                    verseText = "The Lord is my light.",
                    reference = "Psalm 27:1",
                    language = "English",
                    reflection = "Morning meditation",
                    signature = "Studio",
                    backgroundKey = stockMeta.stableId,
                    backgroundType = BackgroundSourceType.STOCK.name,
                    layoutPreset = EditorLayoutPreset.CLASSIC_CATHOLIC.name,
                    aspectRatio = AspectRatioPreset.RATIO_4_5.name,
                    editorStateJson = stockEditorStateJson,
                    isFavorite = false,
                    exportedImagePath = null,
                    exportedGalleryUri = null,
                    thumbnailPath = null,
                    sourceDraftId = inactiveDraft.id,
                    createdAtEpochMs = 5000L,
                    updatedAtEpochMs = 6000L
                )
            )

            // 4. DataStore Preferences
            preferencesRepository.setThemeMode(AppThemeMode.DARK)
            preferencesRepository.setDefaultAspectRatio(AspectRatioPreset.RATIO_16_9)
            preferencesRepository.setDefaultLanguage("Tagalog")

            // 5. Execute backup to SAF-like file URI and observe progress stages
            val backupFile = File(tempTestDir, "studio_backup.zip")
            val progressStages = mutableListOf<BackupExportStage>()
            val result = backupRepository.createBackupToUri(Uri.fromFile(backupFile)) { p: BackupExportProgress ->
                progressStages.add(p.stage)
            }

            assertTrue("Expected export success but got: ${result.exceptionOrNull()}", result.isSuccess)
            val exportResult = result.getOrThrow()
            assertTrue(backupFile.exists() && backupFile.length() > 0L)
            assertEquals(backupFile.length(), exportResult.archiveByteCount)
            assertNull(backupRepository.exportProgress.value.takeIf { it?.stage != BackupExportStage.COMPLETED })

            assertTrue(BackupExportStage.COLLECTING_DATA in progressStages)
            assertTrue(BackupExportStage.VALIDATING_ASSETS in progressStages)
            assertTrue(BackupExportStage.SERIALIZING_DATA in progressStages)
            assertTrue(BackupExportStage.WRITING_ARCHIVE in progressStages)
            assertTrue(BackupExportStage.VERIFYING_OUTPUT in progressStages)
            assertEquals(BackupExportStage.COMPLETED, progressStages.last())

            // 6. Inspect ZIP archive order, entries, SHA-256 digests, and zero-exclusion guarantees
            val entries = readAllZipEntries(backupFile)
            assertEquals(BackupFormatSpec.MANIFEST_ENTRY_NAME, entries[0].first)
            assertEquals(BackupFormatSpec.DATA_ENTRY_NAME, entries[1].first)
            assertEquals(4, entries.size)
            entries.forEach { (name, _) ->
                assertFalse("Disallowed traversal path: $name", name.contains(".."))
                assertFalse("Disallowed leading slash: $name", name.startsWith("/"))
                assertFalse("Must not package stock_temp", name.contains("stock_temp"))
                assertFalse("Must not package shared_exports", name.contains("shared_exports"))
                assertFalse("Must not package saved_posters", name.contains("saved_posters"))
                assertFalse("Must not package thumbnails", name.contains("thumb"))
            }

            val manifestJson = entries[0].second.toString(Charsets.UTF_8)
            val dataBytes = entries[1].second
            val dataJson = dataBytes.toString(Charsets.UTF_8)

            val manifest = BackupArchiveCodec.decodeManifest(manifestJson)
            assertEquals(BackupFormatSpec.CURRENT_FORMAT_VERSION, manifest.backupFormatVersion)
            assertEquals(BackupFormatSpec.MIN_SUPPORTED_READER_VERSION, manifest.minSupportedReaderVersion)
            assertEquals(BackupFormatSpec.APP_ID, manifest.appId)
            assertEquals(BackupFormatSpec.ROOM_SCHEMA_VERSION, manifest.roomSchemaVersion)
            assertEquals(fixedClockMs, manifest.createdAtEpochMs)
            assertEquals(2, manifest.posterCount)
            assertEquals(2, manifest.draftCount)
            assertEquals(2, manifest.importedBackgroundCount)
            assertTrue(manifest.hasPreferences)
            assertEquals(dataBytes.size.toLong(), manifest.dataByteLength)
            assertEquals(BackupArchiveCodec.sha256Hex(dataBytes), manifest.dataSha256)

            // Verify asset binaries match SHA-256 and byte length exactly
            manifest.assets.forEach { assetEntry ->
                val zipAsset = entries.firstOrNull { it.first == assetEntry.archivePath }
                assertNotNull("Missing ZIP asset ${assetEntry.archivePath}", zipAsset)
                val zipBytes = zipAsset!!.second
                assertEquals(assetEntry.byteLength, zipBytes.size.toLong())
                assertEquals(assetEntry.sha256, BackupArchiveCodec.sha256Hex(zipBytes))
                assertTrue(assetEntry.archivePath.startsWith("assets/imported_backgrounds/"))
            }

            // Ensure no device-local paths, content URIs, or derived PNG markers appear in backup JSON
            assertFalse(dataJson.contains(fakeExportPng.absolutePath))
            assertFalse(dataJson.contains(fakeThumb.absolutePath))
            assertFalse(dataJson.contains("content://media/"))
            assertFalse(dataJson.contains(importedPng.filePath))

            // Verify decoded payload exactness
            val payload = BackupArchiveCodec.decodePayload(dataJson)
            assertEquals("DARK", payload.preferences.themeMode)
            assertEquals("RATIO_16_9", payload.preferences.defaultAspectRatio)
            assertEquals("Tagalog", payload.preferences.defaultLanguage)
            assertEquals(2, payload.drafts.size)
            assertTrue(payload.drafts.any { it.id == activeDraft.id && it.isActive })
            assertTrue(payload.drafts.any { it.id == inactiveDraft.id && !it.isActive })

            val restoredPoster1 = payload.posters.first { it.sourcePosterId == savedId1 }
            assertArrayEquals(stressVerse.toByteArray(Charsets.UTF_8), restoredPoster1.verseText.toByteArray(Charsets.UTF_8))
            assertArrayEquals(stressRef.toByteArray(Charsets.UTF_8), restoredPoster1.reference.toByteArray(Charsets.UTF_8))
            assertArrayEquals(stressReflection.toByteArray(Charsets.UTF_8), restoredPoster1.reflection.toByteArray(Charsets.UTF_8))
            assertArrayEquals(stressSignature.toByteArray(Charsets.UTF_8), restoredPoster1.signature.toByteArray(Charsets.UTF_8))
            assertEquals(encodedCustomStateJson, restoredPoster1.editorStateJson)
            assertTrue(restoredPoster1.isFavorite)
            assertEquals(activeDraft.id, restoredPoster1.sourceDraftId)

            val restoredPoster2 = payload.posters.first { it.sourcePosterId == savedId2 }
            assertEquals(BackgroundSourceType.STOCK.name, restoredPoster2.backgroundType)
            val decodedStockState = PosterEditorStateCodec.decodeOrDefault(restoredPoster2.editorStateJson)
            assertEquals("unsplash:u-42", decodedStockState.stockBackground?.stableId)
            assertEquals("action-tracked-123", decodedStockState.stockBackground?.trackedActionId)

            // 7. Repeated backup creation succeeds cleanly
            val secondBackupFile = File(tempTestDir, "studio_backup_repeat.zip")
            val secondResult = backupRepository.createBackupToUri(Uri.fromFile(secondBackupFile))
            assertTrue(secondResult.isSuccess)
            assertTrue(secondBackupFile.exists() && secondBackupFile.length() == backupFile.length())
        }

    @Test
    fun `missing or corrupted imported asset fails export cleanly without writing invalid archive`() =
        runTest(testDispatcher) {
            // Missing source image case
            val missingEntity = ImportedBackgroundEntity(
                id = "imported_missing_1",
                displayName = "Missing File",
                category = "IMPORTED",
                filePath = File(context.filesDir, "imported_backgrounds/does_not_exist.png").absolutePath,
                thumbnailPath = "",
                widthPx = 200,
                heightPx = 200,
                fileFormat = "PNG",
                importedAtEpochMs = 100L,
                attribution = "User",
                licenseInfo = "Local"
            )
            database.importedBackgroundDao().upsertImportedBackground(missingEntity)

            val missingTarget = File(tempTestDir, "should_not_exist_missing.zip")
            val missingResult = backupRepository.createBackupToUri(Uri.fromFile(missingTarget))
            assertTrue(missingResult.isFailure)
            assertTrue(missingResult.exceptionOrNull() is BackupExportException.MissingImportedAsset)
            assertFalse("Missing asset failure must not create output file", missingTarget.exists())

            // Replace missing row with corrupt non-image file
            database.importedBackgroundDao().deleteImportedBackgroundById(missingEntity.id)
            val bgDir = File(context.filesDir, "imported_backgrounds").apply { mkdirs() }
            val corruptFile = File(bgDir, "corrupt_image.png").apply {
                writeText("NOT_A_REAL_IMAGE_PAYLOAD_12345")
            }
            database.importedBackgroundDao().upsertImportedBackground(
                missingEntity.copy(
                    id = "imported_corrupt_1",
                    filePath = corruptFile.absolutePath
                )
            )

            val corruptTarget = File(tempTestDir, "should_not_exist_corrupt.zip")
            val corruptResult = backupRepository.createBackupToUri(Uri.fromFile(corruptTarget))
            assertTrue(corruptResult.isFailure)
            assertTrue(corruptResult.exceptionOrNull() is BackupExportException.CorruptImportedAsset)
            assertFalse("Corrupt asset failure must not create output file", corruptTarget.exists())
        }

    @Test
    fun `secret keys and unsafe local paths inside editorStateJson are stripped while valid style data stays lossless`() {
        val rawWithForbidden = JSONObject().apply {
            put("layoutPreset", "CLASSIC_CATHOLIC")
            put("aspectRatio", "RATIO_4_5")
            put("apiKey", "SECRET_SHOULD_BE_STRIPPED")
            put("stockBackground", JSONObject().apply {
                put("stableId", "openverse:101")
                put("provider", "OPENVERSE")
                put("providerImageId", "101")
                put("previewUrl", "https://cdn.example.org/openverse/101/preview.jpg")
                put("regularUrl", "file:///data/user/0/secret/local.jpg")
                put("clientToken", "BEARER_TOKEN_LEAK")
                put("filePath", "/data/user/0/com.catholicstudio/cache/stock.jpg")
            })
        }.toString()

        val sanitized = BackupArchiveCodec.sanitizeEditorStateJson(rawWithForbidden)
        val decoded = JSONObject(sanitized)
        assertFalse(decoded.has("apiKey"))
        val stock = decoded.getJSONObject("stockBackground")
        assertFalse(stock.has("clientToken"))
        assertFalse(stock.has("filePath"))
        assertFalse(stock.has("regularUrl")) // stripped because not https://
        assertEquals("https://cdn.example.org/openverse/101/preview.jpg", stock.getString("previewUrl"))
    }

    @Test
    fun `null URI, failing SAF output stream, and coroutine cancellation fail safely without leaving valid archive`() =
        runTest(testDispatcher) {
            // 1. Null URI
            val nullResult = backupRepository.createBackupToUri(null)
            assertTrue(nullResult.isFailure)
            assertTrue(nullResult.exceptionOrNull() is BackupExportException.NullDestinationUri)

            // 2. Failing SAF OutputStream mid-write
            database.posterDao().insertPoster(
                PosterEntity(
                    title = "Stream Error Poster",
                    verseText = "Rejoice always.",
                    reference = "1 Thessalonians 5:16",
                    language = "English"
                )
            )
            val failingUri = Uri.parse("content://com.catholicstudio.test.saf/doc/${UUID.randomUUID()}")
            Shadows.shadowOf(context.contentResolver).registerOutputStream(
                failingUri,
                object : OutputStream() {
                    var written = 0
                    override fun write(b: Int) {
                        written++
                        if (written > 20) throw IOException("Simulated ENOSPC out of space")
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        written += len
                        if (written > 20) throw IOException("Simulated ENOSPC out of space")
                    }
                }
            )
            val streamFailResult = backupRepository.createBackupToUri(failingUri)
            assertTrue(streamFailResult.isFailure)
            assertTrue(streamFailResult.exceptionOrNull() is BackupExportException.InsufficientStorageOrWriteError)

            // 3. Cancellation during export with large asset count
            val pngBytes = createValidImageBytes(Bitmap.CompressFormat.PNG, 128, 128, Color.RED)
            repeat(5) { idx ->
                val bg = importedStorageManager.importFromStream(ByteArrayInputStream(pngBytes), "CancelBg $idx")
                database.importedBackgroundDao().upsertImportedBackground(
                    ImportedBackgroundEntity(
                        id = bg.id,
                        displayName = bg.displayName,
                        category = "IMPORTED",
                        filePath = bg.filePath,
                        thumbnailPath = bg.thumbnailPath,
                        widthPx = bg.widthPx,
                        heightPx = bg.heightPx,
                        fileFormat = bg.fileFormat,
                        importedAtEpochMs = bg.importedAtEpochMs,
                        attribution = bg.attribution,
                        licenseInfo = bg.licenseInfo
                    )
                )
            }
            val cancelledTarget = File(tempTestDir, "cancelled_backup.zip")
            var observedCancellation = false
            val job = async {
                try {
                    backupRepository.createBackupToUri(Uri.fromFile(cancelledTarget))
                } catch (c: CancellationException) {
                    observedCancellation = true
                    throw c
                }
            }
            job.cancel(CancellationException("User cancelled backup"))
            runCatching { job.await() }
            assertFalse(cancelledTarget.exists())
            assertTrue(observedCancellation || job.isCancelled)
        }

    private fun readAllZipEntries(zipFile: File): List<Pair<String, ByteArray>> {
        val result = mutableListOf<Pair<String, ByteArray>>()
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val read = zis.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                }
                result.add(entry.name to out.toByteArray())
                zis.closeEntry()
            }
        }
        return result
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
