package com.catholicstudio.bibleverseposter

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.backgrounds.GalleryImportException
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.db.ImportedBackgroundEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.data.repository.LocalBackgroundRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundCategory
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundFilter
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundThemesViewModel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackgroundLibraryAndImportTest {

    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var storageManager: ImportedBackgroundStorageManager
    private lateinit var backgroundRepository: LocalBackgroundRepository
    private lateinit var draftRepository: LocalDraftRepository
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "imported_backgrounds").deleteRecursively()
        File(context.filesDir, "imported_thumbnails").deleteRecursively()

        val directExecutor = java.util.concurrent.Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        storageManager = ImportedBackgroundStorageManager(context)
        backgroundRepository = LocalBackgroundRepository(
            importedBackgroundDao = database.importedBackgroundDao(),
            posterDraftDao = database.posterDraftDao(),
            posterDao = database.posterDao(),
            storageManager = storageManager
        )
        draftRepository = LocalDraftRepository(database.posterDraftDao())
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, "imported_backgrounds").deleteRecursively()
        File(context.filesDir, "imported_thumbnails").deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun `built-in catalog has at least 30 distinct backgrounds and 5 per category`() {
        val all = BuiltInBackgroundCatalog.all
        assertTrue("Expected at least 30 backgrounds, got ${all.size}", all.size >= 30)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.motif }.toSet().size)

        BackgroundCategory.entries.forEach { category ->
            val inCategory = all.filter { it.category == category }
            assertTrue(
                "Category $category expected >= 5, got ${inCategory.size}",
                inCategory.size >= 5
            )
            inCategory.forEach { bg ->
                assertTrue(bg.displayName.isNotBlank())
                assertTrue(bg.attribution.isNotBlank())
                assertTrue(bg.licenseInfo.isNotBlank())
            }
        }
    }

    @Test
    fun `themes view model filters searches and selects background without altering exact verse text`() = runTest(testDispatcher) {
        val exactVerse = "“Be still,\n\nand know that I am God!” — ñ"
        val draft = PosterDraft(
            id = "draft-bg-test",
            verseText = exactVerse,
            reference = "Psalm 46:10",
            language = "English",
            reflection = "Evening prayer.",
            signature = "@st.jude"
        )
        draftRepository.saveDraft(draft)

        val viewModel = BackgroundThemesViewModel(
            backgroundRepository = backgroundRepository,
            draftRepository = draftRepository,
            preferencesRepository = FakePreferencesRepo()
        )
        advanceUntilIdle()

        assertEquals(36, viewModel.uiState.value.visibleItems.size)

        viewModel.onFilterSelected(BackgroundFilter.SACRED_ART)
        advanceUntilIdle()
        assertEquals(6, viewModel.uiState.value.visibleItems.size)

        viewModel.onSearchQueryChanged("Cathedral Rose")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.visibleItems.size)
        val cathedral = viewModel.uiState.value.visibleItems.first()
        assertEquals("Cathedral Rose", cathedral.displayName)

        viewModel.onSelectBackground(cathedral)
        advanceUntilIdle()

        val updatedDraft = draftRepository.getActiveDraft().getOrNull()
        assertNotNull(updatedDraft)
        assertEquals(cathedral.id, updatedDraft!!.selectedBackgroundId)
        assertEquals(BackgroundSourceType.BUILT_IN, updatedDraft.selectedBackgroundType)
        // Verse, reference, reflection, and signature must remain untouched
        assertEquals(exactVerse, updatedDraft.verseText)
        assertEquals("Psalm 46:10", updatedDraft.reference)
        assertEquals("Evening prayer.", updatedDraft.reflection)
        assertEquals("@st.jude", updatedDraft.signature)
        assertEquals(cathedral.id, viewModel.uiState.value.selectedBackgroundId)
    }

    @Test
    fun `gallery import saves private file and downsampled thumbnail and rejects invalid streams`() {
        val pngBytes = createEncodedImageBytes(width = 800, height = 600, format = Bitmap.CompressFormat.PNG)
        val imported = storageManager.importFromStream(
            inputStream = ByteArrayInputStream(pngBytes),
            displayName = "Sanctuary Photo"
        )

        assertEquals("Sanctuary Photo", imported.displayName)
        assertEquals(800, imported.widthPx)
        assertEquals(600, imported.heightPx)
        assertEquals("PNG", imported.fileFormat)
        assertTrue(File(imported.filePath).exists())
        assertTrue(File(imported.thumbnailPath).exists())

        // Verify downsampled decode helper obeys maxEdgePx
        val sampled = ImportedBackgroundStorageManager.decodeSampledBitmap(imported.filePath, maxEdgePx = 200)
        assertNotNull(sampled)
        assertTrue(sampled!!.width <= 400 && sampled.height <= 400)
        sampled.recycle()

        // Verify corrupted stream fails gracefully and cleans up
        var corruptedCaught = false
        try {
            storageManager.importFromStream(
                inputStream = "not-an-image-bytes".byteInputStream(),
                displayName = "Broken"
            )
        } catch (_: GalleryImportException.CorruptedOrUnreadable) {
            corruptedCaught = true
        }
        assertTrue(corruptedCaught)

        // Verify tiny (< 64px) image is rejected cleanly
        val tinyBytes = createEncodedImageBytes(width = 32, height = 32, format = Bitmap.CompressFormat.JPEG)
        var tinyCaught = false
        try {
            storageManager.importFromStream(
                inputStream = ByteArrayInputStream(tinyBytes),
                displayName = "Tiny"
            )
        } catch (_: GalleryImportException.InvalidDimensions) {
            tinyCaught = true
        }
        assertTrue(tinyCaught)
    }

    @Test
    fun `imported background supports rename usage warning and safe deletion`() = runTest(testDispatcher) {
        val jpegBytes = createEncodedImageBytes(width = 400, height = 500, format = Bitmap.CompressFormat.JPEG)
        val imported = storageManager.importFromStream(
            inputStream = ByteArrayInputStream(jpegBytes),
            displayName = "Chapel Window"
        )
        database.importedBackgroundDao().upsertImportedBackground(
            ImportedBackgroundEntity(
                id = imported.id,
                displayName = imported.displayName,
                category = "IMPORTED",
                filePath = imported.filePath,
                thumbnailPath = imported.thumbnailPath,
                widthPx = imported.widthPx,
                heightPx = imported.heightPx,
                fileFormat = imported.fileFormat,
                importedAtEpochMs = imported.importedAtEpochMs,
                attribution = imported.attribution,
                licenseInfo = imported.licenseInfo
            )
        )

        // Rename
        backgroundRepository.renameImportedBackground(imported.id, "Afternoon Chapel").getOrThrow()
        val resolved = backgroundRepository.findBackgroundById(imported.id) as? PosterBackgroundItem.Imported
        assertNotNull(resolved)
        assertEquals("Afternoon Chapel", resolved!!.displayName)

        // Reference in both active draft and a saved poster
        val exactVerse = "Peace be with you."
        draftRepository.saveDraft(
            PosterDraft(
                id = "draft-ref",
                verseText = exactVerse,
                reference = "John 20:19",
                selectedBackgroundId = imported.id,
                selectedBackgroundType = BackgroundSourceType.IMPORTED
            )
        )
        database.posterDao().insertPoster(
            PosterEntity(
                title = "Saved",
                verseText = exactVerse,
                reference = "John 20:19",
                language = "English",
                backgroundKey = imported.id
            )
        )

        val usage = backgroundRepository.checkImportedBackgroundUsage(imported.id).getOrThrow()
        assertTrue(usage.isReferenced)
        assertEquals(1, usage.draftCount)
        assertEquals(1, usage.savedPosterCount)

        // Deleting clears draft background reference while keeping draft verse text, and removes files
        backgroundRepository.deleteImportedBackground(imported.id).getOrThrow()
        assertFalse(File(imported.filePath).exists())
        assertFalse(File(imported.thumbnailPath).exists())
        assertTrue(backgroundRepository.observeImportedBackgrounds().first().isEmpty())

        val draftAfterDelete = draftRepository.getActiveDraft().getOrNull()
        assertNotNull(draftAfterDelete)
        assertEquals(exactVerse, draftAfterDelete!!.verseText)
        assertNull(draftAfterDelete.selectedBackgroundId)
        assertNull(draftAfterDelete.selectedBackgroundType)
    }

    @Test
    fun `migration 2 to 3 preserves existing drafts and posters while adding background columns and table`() = runTest(testDispatcher) {
        val dbName = "migration_2_to_3_test.db"
        context.deleteDatabase(dbName)

        val exactDraftVerse = "  “Dominus illuminatio mea”\n\n— Ps 27:1 †  "
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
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
                            `isActive` INTEGER NOT NULL,
                            `createdAtEpochMs` INTEGER NOT NULL,
                            `updatedAtEpochMs` INTEGER NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO posters (id, title, verseText, reference, language, reflection, signature, backgroundKey, layoutPreset, aspectRatio, isFavorite, createdAtEpochMs, updatedAtEpochMs)
                        VALUES (1, 'Saved v2', 'Rejoice always.', '1 Thess 5:16', 'English', '', '', 'classic_burgundy_missal', '', 'RATIO_4_5', 1, 1000, 1000)
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO poster_drafts (id, verseText, reference, language, reflection, signature, isActive, createdAtEpochMs, updatedAtEpochMs)
                        VALUES ('v2-draft', ?, 'Psalm 27:1', 'Latin', 'Light', '@schola', 1, 2000, 2500)
                        """.trimIndent(),
                        arrayOf(exactDraftVerse)
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, PosterDatabase::class.java, dbName)
            .addMigrations(
                PosterDatabase.MIGRATION_1_2,
                PosterDatabase.MIGRATION_2_3,
                PosterDatabase.MIGRATION_3_4,
                PosterDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            val migratedDraftRepo = LocalDraftRepository(migratedDb.posterDraftDao())
            val restoredDraft = migratedDraftRepo.getActiveDraft().getOrNull()
            assertNotNull(restoredDraft)
            assertEquals("v2-draft", restoredDraft!!.id)
            assertEquals(exactDraftVerse, restoredDraft.verseText)
            assertEquals("Latin", restoredDraft.language)
            assertNull(restoredDraft.selectedBackgroundId)
            assertNull(restoredDraft.selectedBackgroundType)

            // Confirm imported_backgrounds table is functional post-migration
            assertEquals(0, migratedDb.importedBackgroundDao().observeAllImportedBackgrounds().first().size)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun createEncodedImageBytes(
        width: Int,
        height: Int,
        format: Bitmap.CompressFormat
    ): ByteArray {
        val image = java.awt.image.BufferedImage(
            width,
            height,
            java.awt.image.BufferedImage.TYPE_INT_RGB
        )
        val graphics = image.createGraphics()
        graphics.color = java.awt.Color(98, 24, 39)
        graphics.fillRect(0, 0, width, height)
        graphics.dispose()
        val formatName = when (format) {
            Bitmap.CompressFormat.PNG -> "png"
            else -> "jpg"
        }
        val out = ByteArrayOutputStream()
        javax.imageio.ImageIO.write(image, formatName, out)
        return out.toByteArray()
    }

    private class FakePreferencesRepo : PreferencesRepository {
        private val prefs = MutableStateFlow(StudioPreferences(defaultLanguage = "English"))
        override fun observePreferences(): Flow<StudioPreferences> = prefs
        override suspend fun setThemeMode(themeMode: AppThemeMode) = Unit
        override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) = Unit
        override suspend fun setDefaultLanguage(language: String) = Unit
    }
}
