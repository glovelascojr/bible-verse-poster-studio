package com.catholicstudio.bibleverseposter

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import kotlinx.coroutines.test.runTest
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
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosterExportAndShareTest {

    private lateinit var context: Context
    private lateinit var exportRenderer: PosterExportRenderer
    private lateinit var storageManager: PosterStorageManager
    private lateinit var shareHelper: PosterShareHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "saved_posters").deleteRecursively()
        File(context.filesDir, "poster_thumbnails").deleteRecursively()
        File(context.cacheDir, "shared_exports").deleteRecursively()
        exportRenderer = PosterExportRenderer(context)
        storageManager = PosterStorageManager(context, exportRenderer)
        shareHelper = PosterShareHelper(context)
    }

    @After
    fun tearDown() {
        File(context.filesDir, "saved_posters").deleteRecursively()
        File(context.filesDir, "poster_thumbnails").deleteRecursively()
        File(context.cacheDir, "shared_exports").deleteRecursively()
    }

    @Test
    fun `aspect ratios resolve exact target pixel dimensions and render valid PNG files`() = runTest {
        val exactVerse = "  “The LORD is my shepherd;\n\nI shall not want.” — † ñ  "
        val builtInBg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first())
        val baseDraft = PosterDraft(
            id = "export-draft",
            verseText = exactVerse,
            reference = "Psalm 23:1",
            language = "English",
            reflection = "Peace in Christ",
            signature = "@st.jude",
            selectedBackgroundId = builtInBg.id,
            selectedBackgroundType = BackgroundSourceType.BUILT_IN
        )

        val expectedCases = listOf(
            AspectRatioPreset.RATIO_4_5 to (1080 to 1350),
            AspectRatioPreset.RATIO_1_1 to (1080 to 1080),
            AspectRatioPreset.RATIO_9_16 to (1080 to 1920),
            AspectRatioPreset.RATIO_16_9 to (1920 to 1080),
            AspectRatioPreset.CUSTOM to (1080 to 1440)
        )

        for ((preset, expectedSize) in expectedCases) {
            val state = PosterLayoutPresetDefinitions.forPreset(
                preset = EditorLayoutPreset.CLASSIC_CATHOLIC,
                aspectRatio = preset,
                customAspectWidth = 3f,
                customAspectHeight = 4f
            )
            val dims = SavedPoster.resolveExportDimensions(state)
            assertEquals("Width mismatch for $preset", expectedSize.first, dims.widthPx)
            assertEquals("Height mismatch for $preset", expectedSize.second, dims.heightPx)

            val pngFile = storageManager.renderManagedPng(
                draft = baseDraft.copy(editorState = state),
                backgroundItem = builtInBg,
                editorState = state,
                dimensions = dims,
                forTemporaryShareCache = false
            )
            assertTrue("PNG file should exist: ${pngFile.absolutePath}", pngFile.exists())
            assertTrue("PNG file should be non-empty", pngFile.length() > 0L)

            // Verify valid PNG magic signature bytes
            val header = pngFile.inputStream().use { input ->
                ByteArray(8).also { buf -> input.read(buf) }
            }
            assertArrayEquals(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
                header
            )

            // Decode and verify exact bitmap dimensions
            val decoded = BitmapFactory.decodeFile(pngFile.absolutePath)
            assertNotNull("Decoded bitmap should not be null for $preset", decoded)
            assertEquals(expectedSize.first, decoded!!.width)
            assertEquals(expectedSize.second, decoded.height)
            decoded.recycle()

            // Confirm draft's exact original verse text remains untouched
            assertEquals(exactVerse, baseDraft.verseText)
        }
    }

    @Test
    fun `exporting poster with imported background leaves original imported image file untouched`() = runTest {
        val importDir = File(context.filesDir, "test_imported_bg").apply { mkdirs() }
        val importedFile = File(importDir, "chapel.png")
        val imageBytes = createPngBytes(600, 800)
        importedFile.writeBytes(imageBytes)
        val originalChecksum = importedFile.readBytes().contentHashCode()

        val importedBg = PosterBackgroundItem.Imported(
            ImportedBackground(
                id = "imported_test_1",
                displayName = "Chapel Window",
                filePath = importedFile.absolutePath,
                thumbnailPath = importedFile.absolutePath,
                widthPx = 600,
                heightPx = 800,
                fileFormat = "PNG",
                importedAtEpochMs = 1000L
            )
        )
        val state = PosterLayoutPresetDefinitions.forPreset(
            preset = EditorLayoutPreset.CINEMATIC_HEAVENLY,
            aspectRatio = AspectRatioPreset.RATIO_4_5
        ).let {
            it.copy(
                textEffects = it.textEffects.copy(panelEnabled = true, outlineEnabled = true),
                decorativeElements = it.decorativeElements.copy(vignetteStrength = 0.35f)
            )
        }
        val draft = PosterDraft(
            id = "imported-export",
            verseText = "In lumine tuo videbimus lumen.",
            reference = "Psalmus 36:10",
            language = "Latin",
            selectedBackgroundId = importedBg.id,
            selectedBackgroundType = BackgroundSourceType.IMPORTED,
            editorState = state
        )

        val pngFile = storageManager.renderManagedPng(
            draft = draft,
            backgroundItem = importedBg,
            editorState = state
        )
        assertTrue(pngFile.exists())
        assertTrue(importedFile.exists())
        assertEquals(originalChecksum, importedFile.readBytes().contentHashCode())

        importDir.deleteRecursively()
    }

    @Test
    fun `share helper generates secure FileProvider content uri and rejects missing or empty files`() = runTest {
        val builtInBg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first())
        val state = PosterLayoutPresetDefinitions.classicCatholic()
        val draft = PosterDraft(
            id = "share-draft",
            verseText = "Rejoice in the Lord always.",
            reference = "Philippians 4:4",
            editorState = state
        )

        val shareFile = storageManager.renderManagedPng(
            draft = draft,
            backgroundItem = builtInBg,
            editorState = state,
            forTemporaryShareCache = true
        )
        assertTrue(shareHelper.isShareableFile(shareFile))

        val contentUri = shareHelper.getShareContentUri(shareFile)
        assertNotNull(contentUri)
        assertEquals("content", contentUri!!.scheme)
        assertEquals("${context.packageName}.fileprovider", contentUri.authority)

        val chooserIntent = shareHelper.createShareChooserIntent(
            file = shareFile,
            title = "Philippians 4:4",
            reference = "Philippians 4:4",
            chooserTitle = "Share Poster"
        )
        assertNotNull(chooserIntent)
        assertEquals(Intent.ACTION_CHOOSER, chooserIntent!!.action)
        assertTrue(
            chooserIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        )

        val targetSendIntent: Intent? = chooserIntent.getParcelableExtra(Intent.EXTRA_INTENT)
        assertNotNull(targetSendIntent)
        assertEquals(Intent.ACTION_SEND, targetSendIntent!!.action)
        assertEquals("image/png", targetSendIntent.type)
        assertEquals(contentUri, targetSendIntent.getParcelableExtra(Intent.EXTRA_STREAM))
        assertTrue(
            targetSendIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        )

        // Missing or zero-byte files are safely rejected
        val missingFile = File(context.cacheDir, "does_not_exist.png")
        assertFalse(shareHelper.isShareableFile(missingFile))
        assertNull(shareHelper.getShareContentUri(missingFile))
        assertNull(shareHelper.createShareChooserIntent(missingFile, "Missing", "", "Share"))

        val emptyFile = File(context.cacheDir, "empty.png").apply { writeBytes(ByteArray(0)) }
        assertFalse(shareHelper.isShareableFile(emptyFile))
        assertNull(shareHelper.getShareContentUri(emptyFile))
        emptyFile.delete()
    }

    private fun createPngBytes(width: Int, height: Int): ByteArray {
        val image = java.awt.image.BufferedImage(
            width,
            height,
            java.awt.image.BufferedImage.TYPE_INT_RGB
        )
        val graphics = image.createGraphics()
        graphics.color = java.awt.Color(72, 20, 32)
        graphics.fillRect(0, 0, width, height)
        graphics.dispose()
        val out = ByteArrayOutputStream()
        javax.imageio.ImageIO.write(image, "png", out)
        return out.toByteArray()
    }
}
