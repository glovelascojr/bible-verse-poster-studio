package com.catholicstudio.bibleverseposter

import android.content.Context
import android.content.res.XmlResourceParser
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.core.di.AppContainer
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.db.ImportedBackgroundEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftEntity
import com.catholicstudio.bibleverseposter.data.remote.stock.config.DefaultDisabledStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.PixabayCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadPreparationResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.domain.stock.UnsplashCompliancePolicy
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockEphemeralImageLoaderHolder
import com.example.R
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase6GValidationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `ephemeral stock ImageLoader is a shared singleton with no disk cache and redirect-disabled HTTPS client`() {
        val loaderA = StockEphemeralImageLoaderHolder.getOrCreate(context)
        val loaderB = StockEphemeralImageLoaderHolder.getOrCreate(context)
        assertSame(loaderA, loaderB)
        assertNull(loaderA.diskCache)
        assertNotNull(loaderA.memoryCache)
        assertTrue((loaderA.memoryCache?.maxSize ?: 0) > 0)

        val client = StockEphemeralImageLoaderHolder.buildHardenedStockPreviewOkHttpClient()
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertTrue(client.connectTimeoutMillis > 0)
        assertTrue(client.readTimeoutMillis > 0)
        assertTrue(client.callTimeoutMillis > 0)

        val disallowedUrls = listOf(
            "http://api.openverse.org/v1/images/",
            "https://localhost/image.jpg",
            "https://127.0.0.1/image.jpg",
            "https://192.168.1.25/image.jpg"
        )
        disallowedUrls.forEach { badUrl ->
            val thrown = runCatching {
                client.newCall(Request.Builder().url(badUrl).build()).execute()
            }.exceptionOrNull()
            assertTrue("Expected IOException for disallowed URL $badUrl, got $thrown", thrown is IOException)
        }
    }

    @Test
    fun `room database migrates cleanly from v1 to v5 with all DAOs operational and verbatim text preserved`() = runTest {
        val dbName = "phase6g_full_migration.db"
        context.deleteDatabase(dbName)

        val multilineVerse = "“For God so loved the world,\n   that He gave His only Son…”\n— Amen! †"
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
                        VALUES (1, 'John 3:16 Legacy', ?, 'John 3:16', 'English', '', '', 'classic_gold', 'CLASSIC', 'RATIO_4_5', 1, 1000, 2000)
                        """.trimIndent(),
                        arrayOf(multilineVerse)
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()

        val db = Room.databaseBuilder(context, PosterDatabase::class.java, dbName)
            .addMigrations(
                PosterDatabase.MIGRATION_1_2,
                PosterDatabase.MIGRATION_2_3,
                PosterDatabase.MIGRATION_3_4,
                PosterDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            val migratedPoster = db.posterDao().getPosterById(1L)
            assertNotNull(migratedPoster)
            assertEquals(multilineVerse, migratedPoster!!.verseText)
            assertEquals("", migratedPoster.editorStateJson)
            assertNull(migratedPoster.backgroundType)

            db.posterDraftDao().upsertDraft(
                PosterDraftEntity(
                    id = "draft-6g",
                    verseText = multilineVerse,
                    reference = "John 3:16",
                    language = "English",
                    reflection = "",
                    signature = "",
                    createdAtEpochMs = 100L,
                    updatedAtEpochMs = 200L,
                    isActive = true,
                    selectedBackgroundId = "classic_parchment_gold",
                    selectedBackgroundType = "BUILT_IN",
                    editorStateJson = ""
                )
            )
            assertEquals(multilineVerse, db.posterDraftDao().getActiveDraft()?.verseText)

            db.importedBackgroundDao().upsertImportedBackground(
                ImportedBackgroundEntity(
                    id = "imp-6g",
                    displayName = "Parish Altar",
                    category = "IMPORTED",
                    filePath = "/tmp/parish.jpg",
                    thumbnailPath = "/tmp/parish_thumb.jpg",
                    widthPx = 1080,
                    heightPx = 1350,
                    fileFormat = "jpg",
                    importedAtEpochMs = 500L,
                    attribution = "Personal Photo",
                    licenseInfo = "User Imported"
                )
            )
            assertEquals("Parish Altar", db.importedBackgroundDao().getImportedBackgroundById("imp-6g")?.displayName)
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `app container ships 36 built-in backgrounds and zero configured stock credentials`() = runTest {
        val container = AppContainer(context)
        assertEquals(36, BuiltInBackgroundCatalog.all.size)
        assertEquals(36, container.backgroundRepository.getBuiltInBackgrounds().size)

        val configProvider = DefaultDisabledStockProviderConfigProvider()
        StockImageProvider.entries.forEach { provider ->
            val cfg = configProvider.getConfig(provider)
            assertFalse(cfg.enabled)
            assertFalse(cfg.isConfigured())
            assertEquals(StockProviderAuthMode.Unconfigured, cfg.authMode)
        }
    }

    @Test
    fun `user-facing release strings contain no internal phase labels and respect play title limit`() {
        val appName = context.getString(R.string.app_name)
        assertTrue(appName.length <= 30)

        val checkedResources = listOf(
            R.string.themes_footer_note,
            R.string.settings_export_badge,
            R.string.settings_version_value,
            R.string.stock_browser_badge,
            R.string.themes_stock_handoff_banner
        )
        checkedResources.forEach { resId ->
            val text = context.getString(resId)
            assertFalse("Unexpected phase label in string $resId: $text", text.contains("Phase ", ignoreCase = true))
            assertFalse("Unexpected future phase copy in string $resId: $text", text.contains("future phase", ignoreCase = true))
        }
    }

    @Test
    fun `fileprovider paths expose only saved_posters and shared_exports`() {
        val exposedPaths = mutableListOf<Pair<String, String>>()
        val parser = context.resources.getXml(R.xml.file_paths)
        while (parser.eventType != XmlResourceParser.END_DOCUMENT) {
            if (parser.eventType == XmlResourceParser.START_TAG) {
                val tag = parser.name
                if (tag == "files-path" || tag == "cache-path" || tag == "external-path") {
                    val pathAttr = parser.getAttributeValue(null, "path").orEmpty()
                    exposedPaths += tag to pathAttr
                }
            }
            parser.next()
        }
        parser.close()

        assertEquals(
            listOf("files-path" to "saved_posters/", "cache-path" to "shared_exports/"),
            exposedPaths
        )
    }

    @Test
    fun `provider compliance matrix enforces strict separation across Pixabay Openverse and Unsplash`() = runTest {
        // 1. Pixabay: search-preview only
        val pixabayCaps = PixabayCompliancePolicy.capabilities
        assertTrue(pixabayCaps.allowsRemotePreview)
        assertFalse(pixabayCaps.allowsImageByteFetch)
        assertFalse(pixabayCaps.allowsBoundedMemoryCache)
        assertFalse(pixabayCaps.allowsTemporaryDiskStorage)
        assertFalse(pixabayCaps.allowsExportEmbedding)

        val pixabayProvider = PixabayProvider(
            configProvider = object : com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider {
                override suspend fun getConfig(
                    provider: StockImageProvider
                ): com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig {
                    return com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig(
                        provider = provider,
                        enabled = true,
                        authMode = StockProviderAuthMode.UserProvidedDevKey(
                            com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential.fromRaw("test-key")
                        )
                    )
                }
            },
            httpClient = object : com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient {
                override val config = com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig()
                override suspend fun execute(
                    request: com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
                ): StockHttpResult = StockHttpResult.Failure(
                    com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError.NetworkFailure("unused")
                )
            }
        )
        val pixabaySample = StockImage.createValidated(
            provider = StockImageProvider.PIXABAY,
            providerImageId = "px-1",
            title = "Olive Grove",
            previewUrl = "https://cdn.pixabay.com/photo/sample_640.jpg",
            regularUrl = "https://cdn.pixabay.com/photo/sample_1280.jpg",
            downloadUrl = "https://cdn.pixabay.com/photo/sample_1280.jpg",
            sourcePageUrl = "https://pixabay.com/photos/olive-1/",
            widthPx = 1280,
            heightPx = 960,
            dominantColorHex = null,
            tags = emptyList(),
            attribution = StockImageAttribution.createSafe(
                provider = StockImageProvider.PIXABAY,
                photographerName = "Mateo",
                photographerProfileUrl = null,
                sourcePageUrl = "https://pixabay.com/photos/olive-1/"
            ),
            licenseInfo = PixabayCompliancePolicy.defaultLicenseInfo()
        ).getOrThrow()
        val pixabayPrep = pixabayProvider.prepareDownload(StockImageDownloadRequest(pixabaySample))
        assertTrue(pixabayPrep is StockDownloadPreparationResult.ComplianceRejected)

        // 2. Openverse: memory-only + meaningful Scripture composition + per-work license checks + locked visible credit
        val openverseCaps = OpenverseCompliancePolicy.capabilities
        assertTrue(openverseCaps.allowsImageByteFetch)
        assertTrue(openverseCaps.allowsBoundedMemoryCache)
        assertFalse(openverseCaps.allowsTemporaryDiskStorage)
        assertTrue(openverseCaps.allowsExportEmbedding)
        assertTrue(openverseCaps.requiresVisibleExportCredit)
        assertFalse(openverseCaps.allowsUserToHideExportCredit)
        val blankVerseCheck = OpenverseCompliancePolicy.validateMeaningfulComposition(
            draft = PosterDraft(verseText = "   ", reference = "Psalm 1:1"),
            editorState = PosterEditorState()
        )
        assertTrue(blankVerseCheck.isFailure)

        // 3. Unsplash: hotlink-only + mandatory tracking + zero local cache or export
        val unsplashCaps = UnsplashCompliancePolicy.capabilities
        assertTrue(unsplashCaps.requiresHotlinkingForRemoteDisplay)
        assertTrue(unsplashCaps.requiresDownloadTracking)
        assertFalse(unsplashCaps.allowsImageByteFetch)
        assertFalse(unsplashCaps.allowsBoundedMemoryCache)
        assertFalse(unsplashCaps.allowsTemporaryDiskStorage)
        assertFalse(unsplashCaps.allowsExportEmbedding)
        assertFalse(unsplashCaps.allowsUserToHideExportCredit)
        assertTrue(StockUrlValidator.isValidHttpsUrl("https://images.unsplash.com/photo-123"))
    }
}
