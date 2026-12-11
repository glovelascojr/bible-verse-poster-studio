package com.catholicstudio.bibleverseposter.data.local.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.catholicstudio.bibleverseposter.domain.model.ExportDimensions
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.domain.stock.StockBackgroundUnavailableException
import com.catholicstudio.bibleverseposter.domain.stock.StockImageProcessingService
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt

sealed class PicturesExportOutcome {
    data class SavedToPictures(
        val contentUri: Uri,
        val managedPngFile: File
    ) : PicturesExportOutcome()

    data class RequiresDocumentPicker(
        val suggestedFileName: String,
        val managedPngFile: File
    ) : PicturesExportOutcome()
}

class PosterStorageManager(
    private val context: Context,
    private val exportRenderer: PosterExportRenderer,
    private val stockImageProcessingService: StockImageProcessingService? = null,
    private val cpuDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val savedPostersDir: File
        get() = File(context.filesDir, "saved_posters").apply { mkdirs() }

    private val posterThumbnailsDir: File
        get() = File(context.filesDir, "poster_thumbnails").apply { mkdirs() }

    private val shareCacheDir: File
        get() = File(context.cacheDir, "shared_exports").apply { mkdirs() }

    suspend fun generateThumbnailFile(
        draft: PosterDraft,
        backgroundItem: PosterBackgroundItem?,
        editorState: PosterEditorState
    ): String? = withContext(cpuDispatcher) {
        if (backgroundItem is PosterBackgroundItem.Stock) {
            val capabilities = StockProviderCompliancePolicy.forProvider(backgroundItem.metadata.provider).capabilities
            if (!capabilities.allowsExportEmbedding) {
                return@withContext null
            }
        }
        val ratio = editorState.resolveAspectRatioValue()
        val (thumbW, thumbH) = if (ratio <= 1f) {
            (THUMBNAIL_MAX_EDGE_PX * ratio).roundToInt().coerceAtLeast(120) to THUMBNAIL_MAX_EDGE_PX
        } else {
            THUMBNAIL_MAX_EDGE_PX to (THUMBNAIL_MAX_EDGE_PX / ratio).roundToInt().coerceAtLeast(120)
        }
        val preResolvedStock = resolveStockBitmapForExport(
            backgroundItem = backgroundItem,
            maxEdgePx = THUMBNAIL_MAX_EDGE_PX,
            allowNetworkFetch = false
        )
        val bitmap = try {
            exportRenderer.renderPosterBitmap(
                draft = draft,
                backgroundItem = backgroundItem,
                editorState = editorState,
                targetWidthPx = thumbW,
                targetHeightPx = thumbH,
                preResolvedStockBitmap = preResolvedStock
            )
        } catch (_: Throwable) {
            return@withContext null
        } finally {
            preResolvedStock?.recycle()
        }
        val fileName = "poster_${UUID.randomUUID()}_thumb.jpg"
        val dest = File(posterThumbnailsDir, fileName)
        val tmp = File(posterThumbnailsDir, "$fileName.tmp")
        try {
            withContext(ioDispatcher) {
                FileOutputStream(tmp).use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)) {
                        throw IOException("Failed to compress thumbnail JPEG")
                    }
                }
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
            }
            dest.absolutePath
        } catch (_: Throwable) {
            tmp.delete()
            dest.delete()
            null
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun renderManagedPng(
        draft: PosterDraft,
        backgroundItem: PosterBackgroundItem?,
        editorState: PosterEditorState,
        dimensions: ExportDimensions = SavedPoster.resolveExportDimensions(editorState),
        forTemporaryShareCache: Boolean = false
    ): File = withContext(cpuDispatcher) {
        if (forTemporaryShareCache) {
            pruneOldShareCacheFiles()
        }
        val preResolvedStock = resolveStockBitmapForExport(
            backgroundItem = backgroundItem,
            maxEdgePx = maxOf(dimensions.widthPx, dimensions.heightPx),
            allowNetworkFetch = true
        )
        val bitmap = try {
            exportRenderer.renderPosterBitmap(
                draft = draft,
                backgroundItem = backgroundItem,
                editorState = editorState,
                targetWidthPx = dimensions.widthPx,
                targetHeightPx = dimensions.heightPx,
                preResolvedStockBitmap = preResolvedStock
            )
        } finally {
            preResolvedStock?.recycle()
        }
        val dir = if (forTemporaryShareCache) shareCacheDir else savedPostersDir
        val fileName = "poster_${UUID.randomUUID()}.png"
        val dest = File(dir, fileName)
        val tmp = File(dir, "$fileName.tmp")
        try {
            withContext(ioDispatcher) {
                FileOutputStream(tmp).use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        throw IOException("Failed to encode PNG file")
                    }
                }
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
            }
            dest
        } catch (t: Throwable) {
            tmp.delete()
            dest.delete()
            throw t
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun resolveStockBitmapForExport(
        backgroundItem: PosterBackgroundItem?,
        maxEdgePx: Int,
        allowNetworkFetch: Boolean
    ): Bitmap? {
        val stockItem = backgroundItem as? PosterBackgroundItem.Stock ?: return null
        val capabilities = StockProviderCompliancePolicy.forProvider(stockItem.metadata.provider).capabilities
        if (!capabilities.allowsImageByteFetch || !capabilities.allowsExportEmbedding) {
            if (allowNetworkFetch) {
                throw StockBackgroundUnavailableException(
                    "${stockItem.metadata.provider.displayName} terms do not permit exporting this image inside a local PNG file."
                )
            }
            return null
        }
        val processor = stockImageProcessingService ?: return null
        val result = processor.resolveForRendering(
            metadata = stockItem.metadata,
            maxEdgePx = maxEdgePx,
            allowNetworkFetch = allowNetworkFetch
        )
        return if (allowNetworkFetch) {
            result.getOrThrow()
        } else {
            result.getOrNull()
        }
    }

    suspend fun exportToPictures(
        managedPngFile: File,
        suggestedFileName: String
    ): PicturesExportOutcome = withContext(ioDispatcher) {
        val cleanName = sanitizePngFileName(suggestedFileName)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Avoid requesting broad legacy storage permissions on Android 8-9;
            // fall back cleanly to the zero-permission SAF document picker.
            return@withContext PicturesExportOutcome.RequiresDocumentPicker(
                suggestedFileName = cleanName,
                managedPngFile = managedPngFile
            )
        }

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, cleanName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/Bible Verse Poster Studio"
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val insertedUri = resolver.insert(collection, values)
            ?: throw IOException("Unable to create MediaStore entry in Pictures folder.")

        try {
            val outputStream = resolver.openOutputStream(insertedUri)
                ?: throw IOException("Unable to open MediaStore output stream.")
            outputStream.use { out ->
                managedPngFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
            val publishValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(insertedUri, publishValues, null, null)
            PicturesExportOutcome.SavedToPictures(
                contentUri = insertedUri,
                managedPngFile = managedPngFile
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(insertedUri, null, null) }
            throw t
        }
    }

    suspend fun copyPngToDocumentUri(
        managedPngFile: File,
        destinationUri: Uri
    ): Unit = withContext(ioDispatcher) {
        val outputStream = context.contentResolver.openOutputStream(destinationUri)
            ?: throw IOException("Unable to open chosen document destination.")
        outputStream.use { out ->
            managedPngFile.inputStream().use { input ->
                input.copyTo(out)
            }
        }
    }

    suspend fun deleteManagedFile(path: String?) = withContext(ioDispatcher) {
        deleteFileIfExists(path)
    }

    fun deleteFileIfExists(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val target = File(path).canonicalFile
            val allowedRoots = listOf(savedPostersDir, posterThumbnailsDir, shareCacheDir)
                .map { it.canonicalPath + File.separator }
            if (allowedRoots.any { root -> target.path.startsWith(root) } && target.exists()) {
                target.delete()
            }
        }
    }

    fun cleanupOrphanedFiles(referencedPaths: Set<String>): Int {
        val canonicalReferenced = referencedPaths
            .mapNotNull { raw -> runCatching { File(raw).canonicalPath }.getOrNull() }
            .toSet()
        var deletedCount = 0
        listOf(savedPostersDir, posterThumbnailsDir).forEach { dir ->
            dir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                if (canonical !in canonicalReferenced) {
                    if (file.delete()) {
                        deletedCount++
                    }
                }
            }
        }
        deletedCount += pruneStaleTempFiles(maxAgeMs = 0L)
        return deletedCount
    }

    fun pruneStaleTempFiles(maxAgeMs: Long = STALE_TEMP_TTL_MS): Int {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        var deletedCount = 0
        listOf(savedPostersDir, posterThumbnailsDir, shareCacheDir).forEach { dir ->
            dir.listFiles()?.forEach { file ->
                if (file.isFile &&
                    file.name.endsWith(".tmp") &&
                    (maxAgeMs <= 0L || file.lastModified() < cutoff)
                ) {
                    if (runCatching { file.delete() }.getOrDefault(false)) {
                        deletedCount++
                    }
                }
            }
        }
        return deletedCount
    }

    private fun pruneOldShareCacheFiles() {
        val cutoff = System.currentTimeMillis() - SHARE_CACHE_TTL_MS
        shareCacheDir.listFiles()?.forEach { file ->
            if (file.isFile && (file.lastModified() < cutoff || file.name.endsWith(".tmp"))) {
                runCatching { file.delete() }
            }
        }
    }

    companion object {
        private const val THUMBNAIL_MAX_EDGE_PX = 360
        private const val SHARE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        private const val STALE_TEMP_TTL_MS = 60L * 60L * 1000L

        fun sanitizePngFileName(rawTitle: String): String {
            val base = rawTitle
                .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                .trim()
                .ifBlank { "bible_verse_poster" }
            val truncated = base.take(48)
            return if (truncated.endsWith(".png", ignoreCase = true)) {
                truncated
            } else {
                "$truncated.png"
            }
        }
    }
}
