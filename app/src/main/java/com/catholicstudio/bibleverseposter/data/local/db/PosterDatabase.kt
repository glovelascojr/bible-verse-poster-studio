package com.catholicstudio.bibleverseposter.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PosterEntity::class, PosterDraftEntity::class, ImportedBackgroundEntity::class],
    version = 5,
    exportSchema = false
)
abstract class PosterDatabase : RoomDatabase() {
    abstract fun posterDao(): PosterDao
    abstract fun posterDraftDao(): PosterDraftDao
    abstract fun importedBackgroundDao(): ImportedBackgroundDao

    companion object {
        private const val DATABASE_NAME = "bible_verse_poster_studio.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `poster_drafts` (
                        `id` TEXT NOT NULL,
                        `verseText` TEXT NOT NULL,
                        `reference` TEXT NOT NULL,
                        `language` TEXT NOT NULL,
                        `reflection` TEXT NOT NULL,
                        `signature` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        `isActive` INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `poster_drafts` ADD COLUMN `selectedBackgroundId` TEXT")
                db.execSQL("ALTER TABLE `poster_drafts` ADD COLUMN `selectedBackgroundType` TEXT")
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
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `poster_drafts` ADD COLUMN `editorStateJson` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `posters` ADD COLUMN `backgroundType` TEXT")
                db.execSQL("ALTER TABLE `posters` ADD COLUMN `editorStateJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `posters` ADD COLUMN `exportedImagePath` TEXT")
                db.execSQL("ALTER TABLE `posters` ADD COLUMN `exportedGalleryUri` TEXT")
                db.execSQL("ALTER TABLE `posters` ADD COLUMN `thumbnailPath` TEXT")
                db.execSQL("ALTER TABLE `posters` ADD COLUMN `sourceDraftId` TEXT")
            }
        }

        fun create(context: Context): PosterDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                PosterDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
        }
    }
}
