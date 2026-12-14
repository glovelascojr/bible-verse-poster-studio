package com.catholicstudio.bibleverseposter

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageInspector
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreJournalStore
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreManager
import com.catholicstudio.bibleverseposter.data.local.backup.RestoreJournal
import com.catholicstudio.bibleverseposter.data.local.backup.RestoreJournalState
import com.catholicstudio.bibleverseposter.data.local.backup.RestorePlannedAsset
import com.catholicstudio.bibleverseposter.data.local.backup.RestorePlannedAssetAction
import com.catholicstudio.bibleverseposter.data.local.backup.RestorePreferencesPlan
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.backgrounds.StockTempFileManager
import com.catholicstudio.bibleverseposter.data.local.datastore.StudioPreferencesDataStore
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.data.repository.LocalPreferencesRepository
import com.catholicstudio.bibleverseposter.domain.model.BackupRestoreException
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryOutcome
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.ui.components.UiErrorSanitizer
import com.example.R
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAuditRegressionTest {

    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cleanupSandboxDirs()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
    }

    @After
    fun tearDown() {
        database.close()
        cleanupSandboxDirs()
    }

    private fun cleanupSandboxDirs() {
        listOf(
            File(context.cacheDir, StockTempFileManager.TEMP_DIR_NAME),
            File(context.filesDir, "imported_backgrounds"),
            File(context.filesDir, "imported_thumbnails"),
            File(context.filesDir, "saved_posters"),
            File(context.filesDir, "poster_thumbnails"),
            File(context.filesDir, "backup_restore_journal"),
            File(context.filesDir, "backup_restore_stage"),
            File(context.filesDir, "outside_victim")
        ).forEach { it.deleteRecursively() }
    }

    @Test
    fun `stock url validator blocks ipv6 bracketed, zone-id, ula, ipv4-mapped, hex, integer, octal, and metadata urls`() {
        val disallowedUrls = listOf(
            "http://api.openverse.org/v1/images/",
            "https://[::1]/v1/images/",
            "https://[::]/v1/images/",
            "https://[fe80::1]/v1/images/",
            "https://[fe80::1%25eth0]/v1/images/",
            "https://[fc00::1]/v1/images/",
            "https://[fd12:3456:789a::1]/v1/images/",
            "https://[::ffff:127.0.0.1]/v1/images/",
            "https://[::ffff:10.0.0.1]/v1/images/",
            "https://[::ffff:169.254.169.254]/latest/meta-data",
            "https://[64:ff9b::127.0.0.1]/v1/images/",
            "https://[2002:7f00:0001::]/v1/images/",
            "https://[ff02::1]/v1/images/",
            "https://0x7f000001/v1/images/",
            "https://2130706433/v1/images/",
            "https://0177.0.0.1/v1/images/",
            "https://127.1/v1/images/",
            "https://127.0.0.1./v1/images/",
            "https://localhost./v1/images/",
            "https://api.localhost/v1/images/",
            "https://device.local/v1/images/",
            "https://metadata.google.internal/computeMetadata/v1/",
            "https://service.internal/proxy",
            "https://100.64.0.1/v1/images/",
            "https://0.0.0.0/v1/images/",
            "https://192.168.1.10/v1/images/",
            "https://172.16.0.5/v1/images/",
            "https://169.254.169.254/latest/meta-data",
            "https://api.openverse.org\\@localhost/v1/images/",
            "https://user:pass@api.openverse.org/v1/images/"
        )

        disallowedUrls.forEach { url ->
            assertFalse("Expected URL to be blocked: $url", StockUrlValidator.isValidHttpsUrl(url))
            assertNull("Expected sanitizeHttpsUrlOrNull to return null: $url", StockUrlValidator.sanitizeHttpsUrlOrNull(url))
        }

        // BackendProxy must enforce the same validation in its constructor
        val rejectedProxy = runCatching {
            StockProviderAuthMode.BackendProxy(proxyBaseUrl = "https://[::1]/proxy")
        }
        assertTrue(rejectedProxy.isFailure)

        // Legitimate public provider URLs remain accepted
        assertTrue(StockUrlValidator.isValidHttpsUrl("https://api.openverse.org/v1/images/"))
        assertTrue(StockUrlValidator.isAllowedHost("https://images.unsplash.com/photo-1", setOf("unsplash.com")))
        assertTrue(StockUrlValidator.isAllowedHost("https://cdn.pixabay.com/photo.jpg", setOf("pixabay.com")))
        assertFalse(StockUrlValidator.isAllowedHost("https://evil-unsplash.com/photo.jpg", setOf("unsplash.com")))
    }

    @Test
    fun `stock temp file manager ignores and refuses to delete path traversal entries in index`() {
        val manager = StockTempFileManager(context)
        val tempDir = File(context.cacheDir, StockTempFileManager.TEMP_DIR_NAME).apply { mkdirs() }
        val outsideFile = File(context.cacheDir, "outside_stock_victim.txt").apply {
            writeText("must remain intact")
        }

        // Poison the internal index with a parent-directory traversal entry
        val indexFile = File(tempDir, "stock_temp_index.json")
        indexFile.writeText(
            """
            [
              {
                "stableId": "openverse:999",
                "fileName": "../outside_stock_victim.txt",
                "expiresAtEpochMs": ${System.currentTimeMillis() + 3600_000L},
                "lastAccessedEpochMs": ${System.currentTimeMillis()},
                "sizeBytes": 19
              }
            ]
            """.trimIndent()
        )

        assertNull(manager.getTempFileIfFresh("openverse:999"))
        assertTrue("Outside file must NOT be touched or deleted by getTempFileIfFresh", outsideFile.exists())

        manager.deleteTempFile("openverse:999")
        assertTrue("Outside file must NOT be deleted by deleteTempFile", outsideFile.exists())

        manager.pruneExpiredAndUnreferenced(emptySet())
        assertTrue("Outside file must NOT be deleted by pruneExpiredAndUnreferenced", outsideFile.exists())
        outsideFile.delete()
    }

    @Test
    fun `storage managers refuse to delete files outside their managed app-private directories`() {
        val outsideVictimDir = File(context.filesDir, "outside_victim").apply { mkdirs() }
        val victimBg = File(outsideVictimDir, "victim_bg.jpg").apply { writeText("keep me") }
        val victimThumb = File(outsideVictimDir, "victim_thumb.jpg").apply { writeText("keep me") }
        val victimPoster = File(outsideVictimDir, "victim_poster.png").apply { writeText("keep me") }

        val bgStorage = ImportedBackgroundStorageManager(context)
        bgStorage.deleteStoredFiles(victimBg.absolutePath, victimThumb.absolutePath)
        assertTrue(victimBg.exists())
        assertTrue(victimThumb.exists())

        val traversalPath = File(
            File(context.filesDir, "imported_backgrounds").apply { mkdirs() },
            "../outside_victim/victim_bg.jpg"
        ).absolutePath
        bgStorage.deleteStoredFiles(traversalPath, victimThumb.absolutePath)
        assertTrue(victimBg.exists())

        val posterStorage = PosterStorageManager(
            context = context,
            exportRenderer = PosterExportRenderer(context)
        )
        posterStorage.deleteFileIfExists(victimPoster.absolutePath)
        assertTrue(victimPoster.exists())

        // Verify valid files inside managed directories ARE deleted cleanly
        val validPoster = File(File(context.filesDir, "saved_posters").apply { mkdirs() }, "valid.png")
            .apply { writeText("ok") }
        posterStorage.deleteFileIfExists(validPoster.absolutePath)
        assertFalse(validPoster.exists())
    }

    @Test
    fun `backup restore recovery refuses rollback deletion of target paths escaping managed storage`() = runTest(testDispatcher) {
        val outsideVictimDir = File(context.filesDir, "outside_victim").apply { mkdirs() }
        val outsideVictim = File(outsideVictimDir, "must_not_delete.jpg").apply { writeText("important") }

        val prefsRepo = LocalPreferencesRepository(StudioPreferencesDataStore(context))
        val journalStore = BackupRestoreJournalStore(context)
        val manager = BackupRestoreManager(
            context = context,
            database = database,
            preferencesRepository = prefsRepo,
            inspector = BackupPackageInspector(context, testDispatcher),
            journalStore = journalStore,
            ioDispatcher = testDispatcher
        )

        val escapedPath = File(
            File(context.filesDir, "imported_backgrounds"),
            "../outside_victim/must_not_delete.jpg"
        ).absolutePath

        val journal = RestoreJournal(
            operationId = "op_traversal_test",
            sourceUri = "content://test/backup.zip",
            archiveSha256 = "deadbeef",
            manifestCreatedAtEpochMs = 1_766_000_000_000L,
            createdAtEpochMs = 1_766_000_000_000L,
            updatedAtEpochMs = 1_766_000_000_000L,
            state = RestoreJournalState.INSTALLING_ASSETS,
            assetIdMap = mapOf("imported_1" to "imported_1"),
            draftIdMap = emptyMap(),
            posterIdMap = emptyMap(),
            plannedAssets = listOf(
                RestorePlannedAsset(
                    originalAssetId = "imported_1",
                    targetAssetId = "imported_1",
                    action = RestorePlannedAssetAction.INSTALL_NEW,
                    archivePath = "assets/imported_backgrounds/imported_1.jpg",
                    mimeType = "image/jpeg",
                    fileFormat = "JPEG",
                    widthPx = 100,
                    heightPx = 100,
                    byteLength = 9L,
                    expectedSha256 = "abcd",
                    displayName = "Test",
                    category = "Imported",
                    importedAtEpochMs = 1_766_000_000_000L,
                    attribution = "",
                    licenseInfo = "",
                    targetMainFilePath = escapedPath,
                    targetThumbnailPath = File(
                        File(context.filesDir, "imported_thumbnails"),
                        "../outside_victim/must_not_delete_thumb.jpg"
                    ).absolutePath,
                    createdByOperation = true
                )
            ),
            plannedDrafts = emptyList(),
            plannedPosters = emptyList(),
            preferencesPlan = RestorePreferencesPlan(
                restoreRequested = false,
                themeModeToApply = null,
                defaultAspectRatioToApply = null,
                defaultLanguageToApply = null,
                priorThemeMode = null,
                priorDefaultAspectRatio = null,
                priorDefaultLanguage = null
            ),
            warnings = emptyList(),
            skippedItems = emptyList()
        )

        journalStore.writeJournal(journal)
        val rollbackOutcome = manager.recoverPendingRestoreIfNeeded()
        assertEquals(RestoreRecoveryOutcome.ROLLED_BACK_CLEANLY, rollbackOutcome.outcome)
        assertTrue("Pre-commit rollback must NEVER delete outside files", outsideVictim.exists())

        // Also confirm post-commit verification rejects escaped paths rather than reading outside managed dirs
        val committedJournal = journal.copy(state = RestoreJournalState.ROOM_COMMITTED)
        journalStore.writeJournal(committedJournal)
        val postCommitOutcome = manager.recoverPendingRestoreIfNeeded()
        assertEquals(RestoreRecoveryOutcome.RECOVERY_FAILED, postCommitOutcome.outcome)
        assertTrue(postCommitOutcome.detailMessage.contains("outside managed storage"))
    }

    @Test
    fun `backup restore throws confirmation required if not explicitly confirmed`() = runTest(testDispatcher) {
        val prefsRepo = LocalPreferencesRepository(StudioPreferencesDataStore(context))
        val manager = BackupRestoreManager(
            context = context,
            database = database,
            preferencesRepository = prefsRepo,
            inspector = BackupPackageInspector(context, testDispatcher),
            ioDispatcher = testDispatcher
        )

        val unconfirmed = runCatching {
            manager.executeRestore(
                com.catholicstudio.bibleverseposter.domain.model.RestoreConfirmationRequest(
                    sourceUri = android.net.Uri.parse("content://test/backup.zip"),
                    expectedArchiveSha256 = "abc",
                    restorePreferences = false,
                    confirmedByUser = false
                )
            )
        }
        assertTrue(unconfirmed.exceptionOrNull() is BackupRestoreException.ConfirmationRequired)
    }

    @Test
    fun `ui error sanitizer scrubs local storage paths and credentials while preserving clean domain messages`() {
        val clean = UiErrorSanitizer.sanitize(
            "Unsupported image format: image/gif. Supported formats: JPEG, PNG, WebP.",
            "Fallback"
        )
        assertEquals("Unsupported image format: image/gif. Supported formats: JPEG, PNG, WebP.", clean)

        val rawWithPathAndToken =
            "Failed writing /data/user/0/com.catholicstudio.bibleverseposter/files/saved_posters/a.png while calling https://api.unsplash.com/photos?api_key=SECRET123 with Bearer MYTOKEN"
        val scrubbed = UiErrorSanitizer.sanitize(rawWithPathAndToken, "Fallback")
        assertFalse(scrubbed.contains("/data/user/0"))
        assertFalse(scrubbed.contains("saved_posters/a.png"))
        assertFalse(scrubbed.contains("SECRET123"))
        assertFalse(scrubbed.contains("MYTOKEN"))
        assertTrue(scrubbed.contains("[local storage]"))
        assertTrue(scrubbed.contains("[REDACTED]"))
    }

    @Test
    fun `backup xml rules exclude volatile restore journal and staging directories`() {
        val backupXml = context.resources.getXml(R.xml.backup_rules)
        val excludedPathsBackup = mutableListOf<String>()
        var event = backupXml.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (event == org.xmlpull.v1.XmlPullParser.START_TAG && backupXml.name == "exclude") {
                backupXml.getAttributeValue(null, "path")?.let { excludedPathsBackup.add(it) }
            }
            event = backupXml.next()
        }
        assertTrue(excludedPathsBackup.contains("backup_restore_journal"))
        assertTrue(excludedPathsBackup.contains("backup_restore_stage"))

        val extractionXml = context.resources.getXml(R.xml.data_extraction_rules)
        val excludedPathsExtraction = mutableListOf<String>()
        event = extractionXml.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (event == org.xmlpull.v1.XmlPullParser.START_TAG && extractionXml.name == "exclude") {
                extractionXml.getAttributeValue(null, "path")?.let { excludedPathsExtraction.add(it) }
            }
            event = extractionXml.next()
        }
        assertTrue(excludedPathsExtraction.count { it == "backup_restore_journal" } >= 2)
        assertTrue(excludedPathsExtraction.count { it == "backup_restore_stage" } >= 2)
    }
}
