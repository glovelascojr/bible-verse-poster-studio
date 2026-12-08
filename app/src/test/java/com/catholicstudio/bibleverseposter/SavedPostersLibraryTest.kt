package com.catholicstudio.bibleverseposter

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPosterRepository
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.PosterSortOption
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundUsageCheck
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import com.catholicstudio.bibleverseposter.ui.screens.library.MyPostersViewModel
import com.catholicstudio.bibleverseposter.ui.screens.library.PosterDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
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
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SavedPostersLibraryTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var draftRepository: LocalDraftRepository
    private lateinit var posterRepository: LocalPosterRepository
    private lateinit var exportRenderer: PosterExportRenderer
    private lateinit var storageManager: PosterStorageManager
    private lateinit var shareHelper: PosterShareHelper

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "saved_posters").deleteRecursively()
        File(context.filesDir, "poster_thumbnails").deleteRecursively()
        File(context.cacheDir, "shared_exports").deleteRecursively()

        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()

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
            backgroundRepository = FakeBackgroundRepository(),
            storageManager = storageManager
        )
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, "saved_posters").deleteRecursively()
        File(context.filesDir, "poster_thumbnails").deleteRecursively()
        File(context.cacheDir, "shared_exports").deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun `migration 4 to 5 preserves existing v4 posters and drafts`() = runTest(testDispatcher) {
        val dbName = "migration_v4_to_v5_test.db"
        context.deleteDatabase(dbName)

        val exactDraftVerse = "  “Gloria in excelsis Deo”\n— ñ  "
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `posters` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            `title` TEXT NOT NULL,
                            `verseText` TEXT NOT NULL,
                            `reference` TEXT NOT NULL,
                            `language` TEXT NOT NULL,
                            `reflection` TEXT NOT NULL,
                            `signature` TEXT NOT NULL,
                            `backgroundKey` TEXT NOT NULL,
                            `layoutPreset` TEXT NOT NULL,
                            `aspectRatio` TEXT NOT NULL,
                            `isFavorite` INTEGER NOT NULL,
                            `createdAtEpochMs` INTEGER NOT NULL,
                            `updatedAtEpochMs` INTEGER NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `poster_drafts` (
                            `id` TEXT NOT NULL,
                            `verseText` TEXT NOT NULL,
                            `reference` TEXT NOT NULL,
                            `language` TEXT NOT NULL,
                            `reflection` TEXT NOT NULL,
                            `signature` TEXT NOT NULL,
                            `selectedBackgroundId` TEXT,
                            `selectedBackgroundType` TEXT,
                            `isActive` INTEGER NOT NULL,
                            `createdAtEpochMs` INTEGER NOT NULL,
                            `updatedAtEpochMs` INTEGER NOT NULL,
                            `editorStateJson` TEXT NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `imported_backgrounds` (
                            `id` TEXT NOT NULL,
                            `displayName` TEXT NOT NULL,
                            `category` TEXT NOT NULL,
                            `filePath` TEXT NOT NULL,
                            `thumbnailPath` TEXT NOT NULL,
                            `widthPx` INTEGER NOT NULL,
                            `heightPx` INTEGER NOT NULL,
                            `fileFormat` TEXT NOT NULL,
                            `importedAtEpochMs` INTEGER NOT NULL,
                            `attribution` TEXT NOT NULL,
                            `licenseInfo` TEXT NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO posters (id, title, verseText, reference, language, reflection, signature, backgroundKey, layoutPreset, aspectRatio, isFavorite, createdAtEpochMs, updatedAtEpochMs)
                        VALUES (7, 'Legacy Poster', 'Be still and know.', 'Psalm 46:10', 'English', '', '', 'classic_burgundy_missal', 'CLASSIC_CATHOLIC', 'RATIO_4_5', 1, 1000, 2000)
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO poster_drafts (id, verseText, reference, language, reflection, signature, selectedBackgroundId, selectedBackgroundType, isActive, createdAtEpochMs, updatedAtEpochMs, editorStateJson)
                        VALUES ('v4-draft', ?, 'Luke 2:14', 'Latin', '', '', 'classic_ivory_parchment', 'BUILT_IN', 1, 3000, 4000, '')
                        """.trimIndent(),
                        arrayOf(exactDraftVerse)
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, PosterDatabase::class.java, dbName)
            .addMigrations(PosterDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()

        try {
            val repo = LocalPosterRepository(migratedDb.posterDao())
            val restoredPoster = repo.getPosterById(7L).getOrNull()
            assertNotNull(restoredPoster)
            assertEquals("Legacy Poster", restoredPoster!!.title)
            assertEquals("Be still and know.", restoredPoster.verseText)
            assertTrue(restoredPoster.isFavorite)
            assertNull(restoredPoster.exportedImagePath)

            val restoredDraft = LocalDraftRepository(migratedDb.posterDraftDao())
                .getDraftById("v4-draft").getOrNull()
            assertNotNull(restoredDraft)
            assertEquals(exactDraftVerse, restoredDraft!!.verseText)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `save from draft, re-edit saved poster, rename, duplicate, favorite, sort, and delete with safe cleanup`() = runTest(testDispatcher) {
        val exactVerse = "“For God so loved the world,\nthat He gave His only Son.” — ñ"
        val draft = PosterDraft(
            id = "draft-separate-test",
            verseText = exactVerse,
            reference = "John 3:16",
            language = "English",
            reflection = "Sunday Gospel",
            signature = "@st.jude",
            selectedBackgroundId = BuiltInBackgroundCatalog.all.first().id,
            selectedBackgroundType = BackgroundSourceType.BUILT_IN,
            editorState = PosterLayoutPresetDefinitions.forPreset(
                preset = EditorLayoutPreset.CLASSIC_CATHOLIC,
                aspectRatio = AspectRatioPreset.RATIO_4_5
            )
        )
        draftRepository.saveDraft(draft)

        // 1. Save poster from Editor ViewModel
        val editorVm = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper
        )
        advanceUntilIdle()
        editorVm.onRequestSaveToLibrary()
        editorVm.onSavePosterTitleChanged("Sunday John 3:16")
        editorVm.onConfirmSavePoster()
        advanceUntilIdle()

        val savedId = editorVm.uiState.value.lastSavedPosterId
        assertNotNull(savedId)
        val savedPoster = posterRepository.getPosterById(savedId!!).getOrNull()!!
        assertEquals("Sunday John 3:16", savedPoster.title)
        assertEquals(exactVerse, savedPoster.verseText)
        assertNotNull(savedPoster.thumbnailPath)
        assertTrue(File(savedPoster.thumbnailPath!!).exists())

        // 2. Open saved poster in PosterEditorViewModel and modify design WITHOUT mutating original draft
        val savedEditorVm = PosterEditorViewModel(
            draftId = "",
            savedPosterId = savedPoster.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper
        )
        advanceUntilIdle()
        savedEditorVm.onAspectRatioSelected(AspectRatioPreset.RATIO_1_1)
        advanceTimeBy(300L)
        advanceUntilIdle()

        val editedPoster = posterRepository.getPosterById(savedPoster.id).getOrNull()!!
        assertEquals(AspectRatioPreset.RATIO_1_1, editedPoster.editorState.aspectRatio)
        val draftAfterSavedEdit = draftRepository.getDraftById(draft.id).getOrNull()!!
        assertEquals(AspectRatioPreset.RATIO_4_5, draftAfterSavedEdit.editorState.aspectRatio)

        // 3. Duplicate, Rename, Toggle Favorite via MyPostersViewModel
        val libraryVm = MyPostersViewModel(posterRepository)
        val libJob = launch { libraryVm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(1, libraryVm.uiState.value.totalPosterCount)
        val firstSummary = libraryVm.uiState.value.visiblePosters.first()
        libraryVm.toggleFavorite(firstSummary)
        libraryVm.duplicatePoster(firstSummary)
        advanceUntilIdle()

        assertEquals(2, libraryVm.uiState.value.totalPosterCount)
        val copySummary = libraryVm.uiState.value.visiblePosters.first { it.id != savedPoster.id }
        assertEquals("Sunday John 3:16 (Copy)", copySummary.title)
        assertNotNull(copySummary.thumbnailPath)
        assertNotEquals(editedPoster.thumbnailPath, copySummary.thumbnailPath)

        // Rename copy and verify search + favorites filter + sorting
        libraryVm.onRequestRename(copySummary)
        libraryVm.onRenameInputChanged("Weekday Reflection")
        libraryVm.onConfirmRename()
        advanceUntilIdle()

        libraryVm.onFavoritesFilterSelected(true)
        advanceUntilIdle()
        assertEquals(1, libraryVm.uiState.value.visiblePosters.size)
        assertEquals("Sunday John 3:16", libraryVm.uiState.value.visiblePosters.first().title)

        libraryVm.onFavoritesFilterSelected(false)
        libraryVm.onSortOptionSelected(PosterSortOption.CREATION_DATE)
        advanceUntilIdle()
        assertEquals(2, libraryVm.uiState.value.visiblePosters.size)

        // 4. Delete copy and verify copy's thumbnail was cleaned up while original's remains intact
        val copyThumbFile = copySummary.thumbnailPath?.let { File(it) }
        val originalThumbFile = editedPoster.thumbnailPath?.let { File(it) }
        libraryVm.onRequestDelete(copySummary)
        libraryVm.onConfirmDelete()
        advanceUntilIdle()

        assertEquals(1, libraryVm.uiState.value.totalPosterCount)
        if (copyThumbFile != null) assertFalse(copyThumbFile.exists())
        if (originalThumbFile != null) assertTrue(originalThumbFile.exists())

        // 5. Create an orphaned file inside saved_posters and delete remaining poster -> cleanup removes orphan too
        val orphanFile = File(File(context.filesDir, "saved_posters").apply { mkdirs() }, "orphan.png")
        orphanFile.writeBytes(byteArrayOf(1, 2, 3))
        val detailVm = PosterDetailViewModel(
            posterId = savedPoster.id,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper
        )
        advanceUntilIdle()
        var deletedCallbackInvoked = false
        detailVm.onConfirmDelete { deletedCallbackInvoked = true }
        advanceUntilIdle()

        assertTrue(deletedCallbackInvoked)
        assertEquals(0, libraryVm.uiState.value.totalPosterCount)
        assertFalse(orphanFile.exists())
        if (originalThumbFile != null) assertFalse(originalThumbFile.exists())

        libJob.cancel()
    }

    private class FakeBackgroundRepository : BackgroundRepository {
        override fun getBuiltInBackgrounds(): List<BuiltInBackgroundDesign> = BuiltInBackgroundCatalog.all
        override fun observeImportedBackgrounds(): Flow<List<ImportedBackground>> = MutableStateFlow(emptyList())
        override suspend fun findBackgroundById(id: String?): PosterBackgroundItem? {
            return BuiltInBackgroundCatalog.findById(id)?.let { PosterBackgroundItem.BuiltIn(it) }
        }
        override suspend fun importFromGalleryUri(uri: Uri, suggestedName: String?) =
            Result.failure<ImportedBackground>(UnsupportedOperationException())
        override suspend fun renameImportedBackground(id: String, newName: String) = Result.success(Unit)
        override suspend fun checkImportedBackgroundUsage(id: String) = Result.success(BackgroundUsageCheck(0, 0))
        override suspend fun deleteImportedBackground(id: String) = Result.success(Unit)
    }

    private class FakePreferencesRepository : PreferencesRepository {
        private val flow = MutableStateFlow(StudioPreferences())
        override fun observePreferences(): Flow<StudioPreferences> = flow
        override suspend fun setThemeMode(themeMode: AppThemeMode) = Unit
        override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) = Unit
        override suspend fun setDefaultLanguage(language: String) = Unit
    }
}
