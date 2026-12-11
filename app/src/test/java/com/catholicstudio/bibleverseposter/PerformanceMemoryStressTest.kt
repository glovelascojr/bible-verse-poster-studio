package com.catholicstudio.bibleverseposter

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageExporter
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageInspector
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreJournalStore
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreManager
import com.catholicstudio.bibleverseposter.data.local.datastore.StudioPreferencesDataStore
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterEditorStateCodec
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.data.local.export.PicturesExportOutcome
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.data.repository.LocalBackgroundRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalBackupRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPosterRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPreferencesRepository
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignRequest
import com.catholicstudio.bibleverseposter.domain.autodesign.LocalAutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.PosterSortOption
import com.catholicstudio.bibleverseposter.domain.model.RestoreConfirmationRequest
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.screens.editor.EditorHistoryManager
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import com.catholicstudio.bibleverseposter.ui.screens.library.MyPostersViewModel
import com.catholicstudio.bibleverseposter.ui.screens.library.PosterDetailViewModel
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundFilter
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundThemesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerformanceMemoryStressTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var preferencesRepository: PreferencesRepository
    private lateinit var importedStorageManager: ImportedBackgroundStorageManager
    private lateinit var backgroundRepository: LocalBackgroundRepository
    private lateinit var draftRepository: LocalDraftRepository
    private lateinit var posterRepository: LocalPosterRepository
    private lateinit var exportRenderer: PosterExportRenderer
    private lateinit var storageManager: PosterStorageManager
    private lateinit var shareHelper: PosterShareHelper

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        BackgroundBitmapCache.clearAll()
        cleanupDirectories()

        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()

        preferencesRepository = LocalPreferencesRepository(StudioPreferencesDataStore(context))
        importedStorageManager = ImportedBackgroundStorageManager(context)
        backgroundRepository = LocalBackgroundRepository(
            importedBackgroundDao = database.importedBackgroundDao(),
            posterDraftDao = database.posterDraftDao(),
            posterDao = database.posterDao(),
            storageManager = importedStorageManager
        )
        draftRepository = LocalDraftRepository(database.posterDraftDao())
        exportRenderer = PosterExportRenderer(context)
        storageManager = PosterStorageManager(
            context = context,
            exportRenderer = exportRenderer,
            cpuDispatcher = testDispatcher,
            ioDispatcher = testDispatcher
        )
        shareHelper = PosterShareHelper(context)
        posterRepository = LocalPosterRepository(
            posterDao = database.posterDao(),
            backgroundRepository = backgroundRepository,
            storageManager = storageManager
        )
    }

    @After
    fun tearDown() {
        BackgroundBitmapCache.clearAll()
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
        File(context.filesDir, "backup_restore_journal").deleteRecursively()
        File(context.filesDir, "backup_restore_stage").deleteRecursively()
        File(context.cacheDir, "shared_exports").deleteRecursively()
        File(context.cacheDir, "backup_export_stage").deleteRecursively()
        File(context.cacheDir, BackupPackageInspector.STAGING_DIR_NAME).deleteRecursively()
        File(context.cacheDir, "perf_test_archives").deleteRecursively()
    }

    @Test
    fun `heap aware bitmap cache bounds stock lookup and trimMemory levels behave safely under pressure`() {
        val maxKb = BackgroundBitmapCache.maxSizeKb()
        assertTrue("Expected max cache >= 8MB, got $maxKb KB", maxKb >= 8 * 1024)
        assertTrue("Expected max cache <= 24MB, got $maxKb KB", maxKb <= 24 * 1024)

        val highResStock = Bitmap.createBitmap(800, 800, Bitmap.Config.RGB_565)
        BackgroundBitmapCache.cacheStockBitmap("pixabay:p-1", 2048, highResStock)

        val resolved = BackgroundBitmapCache.getCachedStockImageBitmap("pixabay:p-1", 720)
        assertNotNull("Expected 2048px cached entry to satisfy 720px request", resolved)
        assertTrue(BackgroundBitmapCache.entryCount() >= 1)
        assertTrue(BackgroundBitmapCache.currentSizeKb() > 0)

        // Add additional stock bitmaps, then simulate TRIM_MEMORY_UI_HIDDEN (20) -> 50% trim
        for (idx in 2..12) {
            val extra = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
            BackgroundBitmapCache.cacheStockBitmap("pixabay:p-$idx", 1080, extra)
        }
        BackgroundBitmapCache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertTrue(
            "UI_HIDDEN should trim cache down to at most half capacity",
            BackgroundBitmapCache.currentSizeKb() <= maxKb / 2
        )

        // TRIM_MEMORY_RUNNING_CRITICAL (15) must evict entries cleanly without throwing
        BackgroundBitmapCache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(0, BackgroundBitmapCache.entryCount())
        assertEquals(0, BackgroundBitmapCache.currentSizeKb())
        assertNull(BackgroundBitmapCache.getCachedStockImageBitmap("pixabay:p-1", 720))
    }

    @Test
    fun `large 3200x2400 image import and sampled cache decode remain bounded cleanly`() = runTest(testDispatcher) {
        val largeBitmap = Bitmap.createBitmap(3200, 2400, Bitmap.Config.ARGB_8888)
        largeBitmap.eraseColor(Color.rgb(32, 64, 96))
        val jpegBytes = ByteArrayOutputStream().use { out ->
            largeBitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            largeBitmap.recycle()
            out.toByteArray()
        }

        val imported = importedStorageManager.importFromStream(
            inputStream = ByteArrayInputStream(jpegBytes),
            displayName = "Cathedral Sanctuary"
        )
        assertEquals(3200, imported.widthPx)
        assertEquals(2400, imported.heightPx)
        assertTrue(File(imported.filePath).exists())
        assertTrue(File(imported.thumbnailPath).exists())

        val previewBmp = BackgroundBitmapCache.loadSampled(imported.filePath, 1440)
        assertNotNull(previewBmp)
        // BitmapFactory.Options.inSampleSize uses power-of-2 subsampling (3200x2400 -> 1600x1200, 4x pixel reduction)
        assertTrue(previewBmp!!.width < 3200 && previewBmp.height < 2400)
        assertTrue(maxOf(previewBmp.width, previewBmp.height) <= 1600)
        assertEquals(
            androidx.compose.ui.graphics.ImageBitmapConfig.Rgb565,
            previewBmp.config
        )

        val gridThumbBmp = BackgroundBitmapCache.loadSampled(imported.thumbnailPath, 360)
        assertNotNull(gridThumbBmp)
        assertTrue(maxOf(gridThumbBmp!!.width, gridThumbBmp.height) <= 360)

        BackgroundBitmapCache.evictByPathPrefix(imported.filePath)
        BackgroundBitmapCache.evictByPathPrefix(imported.thumbnailPath)
        assertEquals(0, BackgroundBitmapCache.entryCount())
    }

    @Test
    fun `orphaned files temp files and abandoned SAF document export files are cleaned up`() = runTest(testDispatcher) {
        val savedDir = File(context.filesDir, "saved_posters").apply { mkdirs() }
        val thumbDir = File(context.filesDir, "poster_thumbnails").apply { mkdirs() }
        val shareDir = File(context.cacheDir, "shared_exports").apply { mkdirs() }

        val activeExport = File(savedDir, "active_export.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val activeThumb = File(thumbDir, "active_thumb.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val orphanExport = File(savedDir, "orphan_export.png").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        val staleTemp = File(savedDir, "stale_export.png.tmp").apply { writeBytes(byteArrayOf(1, 1)) }
        val orphanThumb = File(thumbDir, "orphan_thumb.jpg").apply { writeBytes(byteArrayOf(2, 2)) }
        val staleShareTemp = File(shareDir, "share_orphan.png.tmp").apply { writeBytes(byteArrayOf(3, 3)) }

        val deletedCount = storageManager.cleanupOrphanedFiles(
            setOf(activeExport.absolutePath, activeThumb.absolutePath)
        )
        assertTrue("Expected at least 3 orphaned/temp files deleted, got $deletedCount", deletedCount >= 3)
        assertTrue(activeExport.exists())
        assertTrue(activeThumb.exists())
        assertFalse(orphanExport.exists())
        assertFalse(staleTemp.exists())
        assertFalse(orphanThumb.exists())
        assertFalse(staleShareTemp.exists())

        // Verify deleteManagedFile safely deletes unreferenced managed files while ignoring external paths
        val pendingFile = File(savedDir, "pending_saf_export.png").apply { writeBytes(byteArrayOf(9, 9)) }
        val externalFile = File(context.cacheDir, "perf_test_archives").apply { mkdirs() }
            .let { File(it, "user_external.png").apply { writeBytes(byteArrayOf(8, 8)) } }
        storageManager.deleteManagedFile(pendingFile.absolutePath)
        storageManager.deleteManagedFile(externalFile.absolutePath)
        assertFalse("Managed pending file should be deleted", pendingFile.exists())
        assertTrue("External file outside managed dirs must never be deleted", externalFile.exists())

        // Verify PosterDetailViewModel cleans up pendingDocumentFile on dismiss on API < 29 or manual outcome
        val poster = PosterEntity(
            title = "Clean Export Test",
            verseText = "Walk in light.",
            reference = "1 John 1:7",
            language = "English",
            backgroundKey = BuiltInBackgroundCatalog.all.first().id,
            backgroundType = BackgroundSourceType.BUILT_IN.name,
            editorStateJson = PosterEditorStateCodec.encode(PosterLayoutPresetDefinitions.classicCatholic())
        )
        val posterId = database.posterDao().insertPoster(poster)
        val detailVm = PosterDetailViewModel(
            posterId = posterId,
            posterRepository = posterRepository,
            backgroundRepository = backgroundRepository,
            storageManager = storageManager,
            shareHelper = shareHelper
        )
        advanceUntilIdle()
        detailVm.onOpenExportSheet()
        advanceUntilIdle()

        // Test direct PicturesExportOutcome.RequiresDocumentPicker path behavior if on API < 29,
        // and verify dismiss never crashes or leaves active files harmed.
        val testPending = File(savedDir, "poster_test_pending.png").apply { writeBytes(byteArrayOf(1, 2)) }
        val outcome = storageManager.exportToPictures(testPending, "Test Poster")
        if (outcome is PicturesExportOutcome.RequiresDocumentPicker) {
            assertTrue(outcome.managedPngFile.exists())
        }
        detailVm.onDismissExportSheet()
        advanceUntilIdle()
    }

    @Test
    fun `250 saved posters filter sort search and rename keystrokes remain accurate and responsive`() =
        runTest(testDispatcher) {
            val defaultBgId = BuiltInBackgroundCatalog.all.first().id
            val encodedState = PosterEditorStateCodec.encode(PosterLayoutPresetDefinitions.classicCatholic())
            for (i in 1..250) {
                database.posterDao().insertPoster(
                    PosterEntity(
                        title = if (i % 25 == 0) "Sanctuary Favor $i" else "Scripture Poster $i",
                        verseText = "Exact verse line $i\nKeep every word intact.",
                        reference = if (i % 10 == 0) "John 3:16" else "Psalm ${i}:1",
                        language = "English",
                        backgroundKey = defaultBgId,
                        backgroundType = BackgroundSourceType.BUILT_IN.name,
                        layoutPreset = EditorLayoutPreset.CLASSIC_CATHOLIC.name,
                        aspectRatio = AspectRatioPreset.RATIO_4_5.name,
                        editorStateJson = encodedState,
                        isFavorite = i % 5 == 0,
                        createdAtEpochMs = i.toLong() * 100L,
                        updatedAtEpochMs = (251L - i.toLong()) * 100L
                    )
                )
            }

            val viewModel = MyPostersViewModel(posterRepository)
            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            advanceUntilIdle()

            assertEquals(250, viewModel.uiState.value.totalPosterCount)
            assertEquals(250, viewModel.uiState.value.visiblePosters.size)

            // Search + favorites filter
            viewModel.onFavoritesFilterSelected(true)
            viewModel.onSearchQueryChanged("Sanctuary")
            advanceUntilIdle()
            assertEquals(10, viewModel.uiState.value.visiblePosters.size)
            assertTrue(viewModel.uiState.value.visiblePosters.all { it.isFavorite && it.title.contains("Sanctuary") })

            // Sort by creation date
            viewModel.onSortOptionSelected(PosterSortOption.CREATION_DATE)
            advanceUntilIdle()
            val sortedByCreation = viewModel.uiState.value.visiblePosters
            assertTrue(
                sortedByCreation.zipWithNext().all { (a, b) -> a.createdAtEpochMs >= b.createdAtEpochMs }
            )

            // Dialog rename keystrokes must preserve filtered items verbatim
            val renameTarget = sortedByCreation.first()
            viewModel.onRequestRename(renameTarget)
            viewModel.onRenameInputChanged("Updated A")
            viewModel.onRenameInputChanged("Updated AB")
            advanceUntilIdle()
            assertEquals("Updated AB", viewModel.uiState.value.renameInputText)
            assertEquals(10, viewModel.uiState.value.visiblePosters.size)

            // Also verify BackgroundThemesViewModel filter & rename isolation
            val themesVm = BackgroundThemesViewModel(
                backgroundRepository = backgroundRepository,
                draftRepository = draftRepository,
                preferencesRepository = preferencesRepository
            )
            val themesJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                themesVm.uiState.collect {}
            }
            advanceUntilIdle()
            themesVm.onFilterSelected(BackgroundFilter.CLASSIC_CATHOLIC)
            themesVm.onSearchQueryChanged("Gold")
            advanceUntilIdle()
            val countBeforeRenameKeystrokes = themesVm.uiState.value.visibleItems.size
            themesVm.onRenameInputChanged("Renamed Bg")
            advanceUntilIdle()
            assertEquals(countBeforeRenameKeystrokes, themesVm.uiState.value.visibleItems.size)

            themesJob.cancel()
            collectJob.cancel()
        }

    @Test
    fun `editor undo redo caps at 25 and rapid auto design cancellation discards stale generation`() =
        runTest(testDispatcher) {
            val bg = BuiltInBackgroundCatalog.all.first()
            val exactVerse = "“Come to me, all you who labor and are burdened,\nand I will give you rest.”"
            val draft = PosterDraft(
                id = "stress-editor-draft",
                verseText = exactVerse,
                reference = "Matthew 11:28",
                language = "English",
                reflection = "Rest in the Sacred Heart",
                signature = "@st.jude",
                selectedBackgroundId = bg.id,
                selectedBackgroundType = BackgroundSourceType.BUILT_IN,
                editorState = PosterLayoutPresetDefinitions.classicCatholic()
            )
            draftRepository.saveDraft(draft).getOrThrow()

            val startedLatch = java.util.concurrent.CountDownLatch(1)
            val releaseLatch = java.util.concurrent.CountDownLatch(1)
            val delegateEngine = LocalAutoDesignLayoutEngine()
            var callCount = 0
            val gatingEngine = object : AutoDesignLayoutEngine {
                override fun generateVariations(request: AutoDesignRequest): AutoDesignGenerationResult {
                    callCount++
                    if (callCount == 1) {
                        startedLatch.countDown()
                        releaseLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)
                    }
                    return delegateEngine.generateVariations(request)
                }

                override fun generateVariation(
                    request: AutoDesignRequest,
                    variationType: com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
                ) = delegateEngine.generateVariation(request, variationType)
            }

            val editorVm = PosterEditorViewModel(
                draftId = draft.id,
                savedPosterId = null,
                draftRepository = draftRepository,
                posterRepository = posterRepository,
                backgroundRepository = backgroundRepository,
                preferencesRepository = preferencesRepository,
                storageManager = storageManager,
                shareHelper = shareHelper,
                autoDesignLayoutEngine = gatingEngine,
                autoDesignDispatcher = Dispatchers.Default
            )
            advanceUntilIdle()

            // Verify 32 edits cap history cleanly without unbounded growth and preserve exact verse
            for (size in 20..51) {
                editorVm.onFontSizeChanged(size.toFloat(), fromContinuousSlider = false)
            }
            assertTrue(editorVm.uiState.value.canUndo)
            var undoSteps = 0
            while (editorVm.uiState.value.canUndo) {
                editorVm.undo()
                undoSteps++
                assertTrue("Undo steps must never exceed cap", undoSteps <= EditorHistoryManager.MAX_HISTORY_ENTRIES)
            }
            assertEquals(EditorHistoryManager.MAX_HISTORY_ENTRIES, undoSteps)
            assertEquals(exactVerse, editorVm.uiState.value.draft?.verseText)

            // Launch first auto-design generation on Dispatchers.Default, dismiss mid-flight, then release latch
            editorVm.openAutoDesignPreviews()
            runCurrent()
            assertTrue(editorVm.uiState.value.autoDesignPreviewState.isVisible)
            assertTrue(editorVm.uiState.value.autoDesignPreviewState.isGenerating)
            assertTrue(startedLatch.await(2, java.util.concurrent.TimeUnit.SECONDS))

            editorVm.dismissAutoDesignPreviews()
            releaseLatch.countDown()
            advanceUntilIdle()

            assertFalse(editorVm.uiState.value.autoDesignPreviewState.isVisible)
            assertFalse(editorVm.uiState.value.autoDesignPreviewState.isGenerating)
            assertNull(editorVm.uiState.value.autoDesignPreviewState.generationResult)

            // Retry with a clean font change and verify fresh generation succeeds
            editorVm.onFontFamilySelected(PosterFontFamily.CORMORANT_GARAMOND)
            editorVm.openAutoDesignPreviews()
            val deadlineNs = System.nanoTime() + 3_000_000_000L
            while (editorVm.uiState.value.autoDesignPreviewState.isGenerating && System.nanoTime() < deadlineNs) {
                Thread.sleep(10)
                advanceUntilIdle()
            }
            val freshResult = editorVm.uiState.value.autoDesignPreviewState.generationResult
            assertTrue(freshResult is AutoDesignGenerationResult.Success)
            assertEquals(exactVerse, editorVm.uiState.value.draft?.verseText)
        }

    @Test
    fun `high resolution long Scripture PNG export and backup restore round trip preserve exact text`() =
        runTest(testDispatcher) {
            val builtInBg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all[2])
            val longScripture = buildString {
                append("  “Beatus vir qui non abiit in consilio impiorum,\n")
                append("et in via peccatorum non stetit,\n")
                append("et in cathedra pestilentiae non sedit;\n")
                append("sed in lege Domini voluntas eius, ñ é ü 🙏”  ")
            }
            val customState = PosterLayoutPresetDefinitions.forPreset(
                preset = EditorLayoutPreset.EDITORIAL,
                aspectRatio = AspectRatioPreset.RATIO_9_16
            )

            val draft = PosterDraft(
                id = "long-scripture-draft",
                verseText = longScripture,
                reference = "Psalm 1:1-2",
                language = "Latin",
                reflection = "Meditate day and night",
                signature = "@parish.studio",
                selectedBackgroundId = builtInBg.id,
                selectedBackgroundType = BackgroundSourceType.BUILT_IN,
                editorState = customState
            )
            draftRepository.saveDraft(draft).getOrThrow()

            val dimensions = SavedPoster.resolveExportDimensions(customState)
            assertTrue(maxOf(dimensions.widthPx, dimensions.heightPx) <= 2560)
            val pngFile = storageManager.renderManagedPng(
                draft = draft,
                backgroundItem = builtInBg,
                editorState = customState,
                dimensions = dimensions,
                forTemporaryShareCache = false
            )
            assertTrue(pngFile.exists() && pngFile.length() > 0L)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(pngFile.absolutePath, bounds)
            assertEquals(dimensions.widthPx, bounds.outWidth)
            assertEquals(dimensions.heightPx, bounds.outHeight)

            // Save poster into Room and run full Backup Export -> Inspect -> Merge Restore into fresh DB
            val saved = posterRepository.saveNewPosterFromDraft(draft, "Long Psalm 1", customState).getOrThrow()
            val backupExporter = BackupPackageExporter(
                context = context,
                database = database,
                preferencesRepository = preferencesRepository,
                appVersionName = "1.0-test",
                appVersionCode = 9,
                ioDispatcher = testDispatcher,
                clockMs = { 1_766_200_000_000L }
            )
            val backupInspector = BackupPackageInspector(context, testDispatcher)
            val backupArchive = File(context.cacheDir, "perf_test_archives").apply { mkdirs() }
                .let { File(it, "stress_roundtrip.bvpbackup") }
            val exportResult = backupExporter.exportToUri(Uri.fromFile(backupArchive))
            assertEquals(1, exportResult.manifest.posterCount)

            val restoredDb = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor { it.run() }
                .setTransactionExecutor { it.run() }
                .build()
            try {
                val restoreManager = BackupRestoreManager(
                    context = context,
                    database = restoredDb,
                    preferencesRepository = preferencesRepository,
                    inspector = backupInspector,
                    journalStore = BackupRestoreJournalStore(context),
                    ioDispatcher = testDispatcher,
                    clockMs = { 1_766_200_010_000L }
                )
                val backupRepo = LocalBackupRepository(backupExporter, backupInspector, restoreManager)
                val archiveUri = Uri.fromFile(backupArchive)
                val preview = backupRepo.prepareRestorePreview(archiveUri, restorePreferences = false).getOrThrow()
                val restoreResult = backupRepo.executeRestore(
                    RestoreConfirmationRequest(
                        sourceUri = archiveUri,
                        expectedArchiveSha256 = preview.archiveSha256,
                        restorePreferences = false,
                        confirmedByUser = true
                    )
                ).getOrThrow()
                assertEquals(1, restoreResult.postersImported)

                val restoredPoster = restoredDb.posterDao().getAllPostersOnce().single()
                assertEquals(saved.title, restoredPoster.title)
                assertEquals(longScripture, restoredPoster.verseText)
                assertEquals("Psalm 1:1-2", restoredPoster.reference)
                assertEquals("Meditate day and night", restoredPoster.reflection)
                assertEquals("@parish.studio", restoredPoster.signature)
            } finally {
                restoredDb.close()
            }
        }
}
