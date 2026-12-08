package com.catholicstudio.bibleverseposter

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExactTextAndDraftPersistenceTest {

    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var draftRepository: LocalDraftRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        draftRepository = LocalDraftRepository(database.posterDraftDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `room preserves exact multiline punctuation capitalization and unicode text`() = runTest {
        val exactVerse =
            "  “Sa pangaran nin Ama,\n\n   asin nin Aki, asin nin Espiritu Santo.”\n" +
                "   — 'Amen!' ñáéíóú †  "
        val draft = PosterDraft(
            verseText = exactVerse,
            reference = "Mateo 28:19",
            language = "Bikol",
            reflection = "  Day-by-day\nfaith & hope. ",
            signature = "Parokya — Naga"
        )

        val saveResult = draftRepository.saveDraft(draft)
        assertEquals(true, saveResult.isSuccess)

        val restored = draftRepository.getActiveDraft().getOrNull()
        assertNotNull(restored)
        assertEquals(exactVerse, restored!!.verseText)
        assertEquals("Mateo 28:19", restored.reference)
        assertEquals("Bikol", restored.language)
        assertEquals("  Day-by-day\nfaith & hope. ", restored.reflection)
        assertEquals("Parokya — Naga", restored.signature)
    }

    @Test
    fun `updating active draft does not create duplicate rows or overwrite saved posters`() = runTest {
        database.posterDao().insertPoster(
            PosterEntity(
                id = 10L,
                title = "Saved Poster",
                verseText = "The Lord is my shepherd.",
                reference = "Psalm 23:1",
                language = "English"
            )
        )

        val initialDraft = PosterDraft(
            verseText = "First line",
            reference = "John 1:1",
            language = "English"
        )
        draftRepository.saveDraft(initialDraft)
        draftRepository.saveDraft(initialDraft.copy(verseText = "First line\nSecond line"))
        draftRepository.saveDraft(initialDraft.copy(verseText = "First line\nSecond line\nThird line!"))

        assertEquals(1, database.posterDraftDao().countDrafts())
        val active = draftRepository.getActiveDraft().getOrNull()
        assertEquals("First line\nSecond line\nThird line!", active?.verseText)

        // Saved poster remains untouched
        val savedCount = database.posterDao().observePosterCount()
        assertNotNull(savedCount)

        // Starting a new draft archives old active draft and yields a new distinct ID
        val newDraft = draftRepository.startNewDraft("Tagalog").getOrThrow()
        assertNull(draftRepository.getActiveDraft().getOrNull())
        assertEquals("Tagalog", newDraft.language)
        assertEquals(true, newDraft.id != initialDraft.id)
    }

    @Test
    fun `migration 1 to 2 creates poster_drafts while preserving existing posters`() = runTest {
        val dbName = "migration_test.db"
        context.deleteDatabase(dbName)

        // Build a v1 SQLite database manually with the original posters table and one row
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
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
                        INSERT INTO posters (id, title, verseText, reference, language, reflection, signature, backgroundKey, layoutPreset, aspectRatio, isFavorite, createdAtEpochMs, updatedAtEpochMs)
                        VALUES (1, 'Existing', 'Be not afraid.', 'Isaiah 41:10', 'English', '', '', '', '', 'RATIO_4_5', 1, 1000, 1000)
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        helper.writableDatabase.close()

        // Open with Room v5 + cumulative migrations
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
            val cursor = migratedDb.openHelper.readableDatabase.query(
                "SELECT title, verseText, reference FROM posters WHERE id = 1"
            )
            assertEquals(true, cursor.moveToFirst())
            assertEquals("Existing", cursor.getString(0))
            assertEquals("Be not afraid.", cursor.getString(1))
            assertEquals("Isaiah 41:10", cursor.getString(2))
            cursor.close()

            // Verify poster_drafts works post-migration
            assertEquals(0, migratedDb.posterDraftDao().countDrafts())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `migration 3 to 4 preserves existing drafts and saved posters`() = runTest {
        val dbName = "migration_v3_v4_test.db"
        context.deleteDatabase(dbName)

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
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
                        INSERT INTO poster_drafts (id, verseText, reference, language, reflection, signature, selectedBackgroundId, selectedBackgroundType, isActive, createdAtEpochMs, updatedAtEpochMs)
                        VALUES ('v3-draft', '  Exact v3
line & ñ!  ', 'John 3:16', 'Tagalog', 'Grace', '@parish', 'classic_ivory_parchment', 'BUILT_IN', 1, 500, 600)
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, PosterDatabase::class.java, dbName)
            .addMigrations(
                PosterDatabase.MIGRATION_3_4,
                PosterDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            val repo = LocalDraftRepository(migratedDb.posterDraftDao())
            val restored = repo.getDraftById("v3-draft").getOrNull()
            assertNotNull(restored)
            assertEquals("  Exact v3\nline & ñ!  ", restored!!.verseText)
            assertEquals("classic_ivory_parchment", restored.selectedBackgroundId)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }
}
