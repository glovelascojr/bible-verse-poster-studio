package com.catholicstudio.bibleverseposter.data.local.backup

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.db.ImportedBackgroundEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.domain.model.BackupAssetManifestEntry
import com.catholicstudio.bibleverseposter.domain.model.BackupDraftRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupExportException
import com.catholicstudio.bibleverseposter.domain.model.BackupExportProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupExportResult
import com.catholicstudio.bibleverseposter.domain.model.BackupExportStage
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.BackupImportedBackgroundRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupLocalSummary
import com.catholicstudio.bibleverseposter.domain.model.BackupManifest
import com.catholicstudio.bibleverseposter.domain.model.BackupPayload
import com.catholicstudio.bibleverseposter.domain.model.BackupPosterRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupPreferencesRecord
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * Streams a complete, verifiable, offline studio backup archive (`manifest.json`, `backup_data.json`,
 * and validated imported background binaries) to a user-selected SAF [Uri].
 *
 * Guarantees:
 * - Zero stock image bytes, stock caches, API secrets, temporary files, or device paths exported.
 * - Zero network requests or Unsplash download tracking calls.
 * - Fixed 32 KB streaming I/O + SHA-256 verification without buffering entire archives in RAM.
 */
class BackupPackageExporter(
    private val context: Context,
    private val database: PosterDatabase,
    private val preferencesRepository: PreferencesRepository,
    private val appVersionName: String,
    private val appVersionCode: Int,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class ValidatedAssetSource(
        val entity: ImportedBackgroundEntity,
        val sourceFile: File,
        val archivePath: String,
        val mimeType: String,
        val fileFormat: String,
        val widthPx: Int,
        val heightPx: Int,
        val byteLength: Long,
        val sha256: String
    )

    private class CountingOutputStream(delegate: OutputStream) : FilterOutputStream(delegate) {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            bytesWritten += len
        }
    }

    fun observeLocalBackupSummary(): Flow<BackupLocalSummary> = combine(
        database.posterDao().observePosterCount(),
        database.posterDraftDao().observeDraftCount(),
        database.importedBackgroundDao().observeAllImportedBackgrounds()
    ) { posterCount, draftCount, importedBackgrounds ->
        BackupLocalSummary(
            posterCount = posterCount,
            draftCount = draftCount,
            importedBackgroundCount = importedBackgrounds.size,
            backupFormatVersion = BackupFormatSpec.CURRENT_FORMAT_VERSION
        )
    }

    suspend fun collectLocalBackupSummary(): BackupLocalSummary = withContext(ioDispatcher) {
        database.withTransaction {
            BackupLocalSummary(
                posterCount = database.posterDao().getAllPostersOnce().size,
                draftCount = database.posterDraftDao().countDrafts(),
                importedBackgroundCount = database.importedBackgroundDao().getAllImportedBackgroundsOnce().size,
                backupFormatVersion = BackupFormatSpec.CURRENT_FORMAT_VERSION
            )
        }
    }

    suspend fun exportToUri(
        destinationUri: Uri?,
        onProgress: ((BackupExportProgress) -> Unit)? = null
    ): BackupExportResult = withContext(ioDispatcher) {
        if (destinationUri == null) {
            throw BackupExportException.NullDestinationUri()
        }

        coroutineContext.ensureActive()
        onProgress?.invoke(
            BackupExportProgress(
                stage = BackupExportStage.COLLECTING_DATA,
                message = "Collecting posters, drafts, backgrounds, and settings…"
            )
        )

        val (posters, drafts, importedBackgrounds) = database.withTransaction {
            Triple(
                database.posterDao().getAllPostersOnce(),
                database.posterDraftDao().getAllDraftsOnce(),
                database.importedBackgroundDao().getAllImportedBackgroundsOnce()
            )
        }
        val prefs = preferencesRepository.observePreferences().first()
        val validatedLanguage = prefs.defaultLanguage.takeIf {
            it in PosterDraft.SUPPORTED_LANGUAGES
        } ?: "English"

        val exportTimestamp = clockMs()
        val usedArchivePaths = hashSetOf<String>()
        val validatedAssets = ArrayList<ValidatedAssetSource>(importedBackgrounds.size)

        importedBackgrounds.forEachIndexed { index, bg ->
            coroutineContext.ensureActive()
            onProgress?.invoke(
                BackupExportProgress(
                    stage = BackupExportStage.VALIDATING_ASSETS,
                    processedAssets = index,
                    totalAssets = importedBackgrounds.size,
                    message = "Validating imported background ${index + 1} of ${importedBackgrounds.size}…"
                )
            )
            validatedAssets.add(validateAndHashAsset(bg, usedArchivePaths))
        }

        coroutineContext.ensureActive()
        onProgress?.invoke(
            BackupExportProgress(
                stage = BackupExportStage.SERIALIZING_DATA,
                processedAssets = validatedAssets.size,
                totalAssets = validatedAssets.size,
                message = "Serializing backup data and SHA-256 digests…"
            )
        )

        val payload = buildPayload(
            exportTimestamp = exportTimestamp,
            themeMode = prefs.themeMode.name,
            defaultAspectRatio = prefs.defaultAspectRatio.name,
            defaultLanguage = validatedLanguage,
            assets = validatedAssets,
            drafts = drafts,
            posters = posters
        )

        val stagingDir = File(context.applicationContext.cacheDir, STAGING_DIR_NAME).apply {
            mkdirs()
        }
        val tempDataFile = File(stagingDir, "payload_${UUID.randomUUID()}.json")
        try {
            val dataJson = BackupArchiveCodec.encodePayload(payload)
            val (dataByteLength, dataSha256) = writeUtf8AndHashToFile(dataJson, tempDataFile)

            val manifest = BackupManifest(
                backupFormatVersion = BackupFormatSpec.CURRENT_FORMAT_VERSION,
                minSupportedReaderVersion = BackupFormatSpec.MIN_SUPPORTED_READER_VERSION,
                appId = BackupFormatSpec.APP_ID,
                appVersionName = appVersionName,
                appVersionCode = appVersionCode,
                roomSchemaVersion = BackupFormatSpec.ROOM_SCHEMA_VERSION,
                createdAtEpochMs = exportTimestamp,
                posterCount = posters.size,
                draftCount = drafts.size,
                importedBackgroundCount = validatedAssets.size,
                hasPreferences = true,
                dataSha256 = dataSha256,
                dataByteLength = dataByteLength,
                assets = validatedAssets.map { asset ->
                    BackupAssetManifestEntry(
                        assetId = asset.entity.id,
                        archivePath = asset.archivePath,
                        mimeType = asset.mimeType,
                        fileFormat = asset.fileFormat,
                        widthPx = asset.widthPx,
                        heightPx = asset.heightPx,
                        byteLength = asset.byteLength,
                        sha256 = asset.sha256
                    )
                }
            )
            val manifestBytes = BackupArchiveCodec.encodeManifest(manifest).toByteArray(Charsets.UTF_8)

            coroutineContext.ensureActive()
            onProgress?.invoke(
                BackupExportProgress(
                    stage = BackupExportStage.WRITING_ARCHIVE,
                    processedAssets = 0,
                    totalAssets = validatedAssets.size,
                    message = "Writing backup archive…"
                )
            )

            val archiveByteCount = writeZipToDestination(
                destinationUri = destinationUri,
                manifestBytes = manifestBytes,
                tempDataFile = tempDataFile,
                expectedDataLength = dataByteLength,
                expectedDataSha256 = dataSha256,
                assets = validatedAssets,
                onProgress = onProgress
            )

            onProgress?.invoke(
                BackupExportProgress(
                    stage = BackupExportStage.COMPLETED,
                    processedAssets = validatedAssets.size,
                    totalAssets = validatedAssets.size,
                    message = "Backup export complete."
                )
            )

            BackupExportResult(
                manifest = manifest,
                archiveByteCount = archiveByteCount,
                destinationUri = destinationUri.toString()
            )
        } finally {
            runCatching { tempDataFile.delete() }
        }
    }

    private fun buildPayload(
        exportTimestamp: Long,
        themeMode: String,
        defaultAspectRatio: String,
        defaultLanguage: String,
        assets: List<ValidatedAssetSource>,
        drafts: List<PosterDraftEntity>,
        posters: List<PosterEntity>
    ): BackupPayload {
        return BackupPayload(
            formatVersion = BackupFormatSpec.CURRENT_FORMAT_VERSION,
            createdAtEpochMs = exportTimestamp,
            preferences = BackupPreferencesRecord(
                themeMode = themeMode,
                defaultAspectRatio = defaultAspectRatio,
                defaultLanguage = defaultLanguage
            ),
            importedBackgrounds = assets.map { asset ->
                BackupImportedBackgroundRecord(
                    id = asset.entity.id,
                    displayName = asset.entity.displayName,
                    category = asset.entity.category,
                    archivePath = asset.archivePath,
                    mimeType = asset.mimeType,
                    widthPx = asset.widthPx,
                    heightPx = asset.heightPx,
                    fileFormat = asset.fileFormat,
                    importedAtEpochMs = asset.entity.importedAtEpochMs,
                    attribution = asset.entity.attribution,
                    licenseInfo = asset.entity.licenseInfo
                )
            },
            drafts = drafts.map { draft ->
                BackupDraftRecord(
                    id = draft.id,
                    verseText = draft.verseText,
                    reference = draft.reference,
                    language = draft.language,
                    reflection = draft.reflection,
                    signature = draft.signature,
                    createdAtEpochMs = draft.createdAtEpochMs,
                    updatedAtEpochMs = draft.updatedAtEpochMs,
                    isActive = draft.isActive,
                    selectedBackgroundId = draft.selectedBackgroundId,
                    selectedBackgroundType = draft.selectedBackgroundType,
                    editorStateJson = draft.editorStateJson
                )
            },
            posters = posters.map { poster ->
                BackupPosterRecord(
                    sourcePosterId = poster.id,
                    title = poster.title,
                    verseText = poster.verseText,
                    reference = poster.reference,
                    language = poster.language,
                    reflection = poster.reflection,
                    signature = poster.signature,
                    backgroundKey = poster.backgroundKey,
                    backgroundType = poster.backgroundType,
                    layoutPreset = poster.layoutPreset,
                    aspectRatio = poster.aspectRatio,
                    editorStateJson = poster.editorStateJson,
                    isFavorite = poster.isFavorite,
                    sourceDraftId = poster.sourceDraftId,
                    createdAtEpochMs = poster.createdAtEpochMs,
                    updatedAtEpochMs = poster.updatedAtEpochMs
                )
            }
        )
    }

    private suspend fun validateAndHashAsset(
        entity: ImportedBackgroundEntity,
        usedArchivePaths: MutableSet<String>
    ): ValidatedAssetSource {
        val file = File(entity.filePath)
        if (!file.exists() || !file.isFile) {
            throw BackupExportException.MissingImportedAsset(
                assetId = entity.id,
                missingPath = entity.filePath
            )
        }
        if (!file.canRead()) {
            throw BackupExportException.CorruptImportedAsset(
                assetId = entity.id,
                reason = "Source image is not readable."
            )
        }
        val length = file.length()
        if (length <= 0L) {
            throw BackupExportException.CorruptImportedAsset(
                assetId = entity.id,
                reason = "Source image file is empty."
            )
        }
        if (length > BackupFormatSpec.MAX_IMPORTED_ASSET_BYTES) {
            throw BackupExportException.CorruptImportedAsset(
                assetId = entity.id,
                reason = "Source image exceeds ${BackupFormatSpec.MAX_IMPORTED_ASSET_BYTES / (1024 * 1024)} MB limit."
            )
        }

        val sniffedMime = sniffImageMimeFromMagicBytes(file)
            ?: throw BackupExportException.CorruptImportedAsset(
                assetId = entity.id,
                reason = "File header does not match JPEG, PNG, or WebP."
            )

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        val resolvedMime = bounds.outMimeType ?: sniffedMime

        if (width <= 0 || height <= 0) {
            throw BackupExportException.CorruptImportedAsset(
                assetId = entity.id,
                reason = "Image dimensions could not be decoded."
            )
        }
        if (width < BackupFormatSpec.MIN_ASSET_DIMENSION_PX ||
            height < BackupFormatSpec.MIN_ASSET_DIMENSION_PX ||
            width > BackupFormatSpec.MAX_ASSET_DIMENSION_PX ||
            height > BackupFormatSpec.MAX_ASSET_DIMENSION_PX
        ) {
            throw BackupExportException.CorruptImportedAsset(
                assetId = entity.id,
                reason = "Dimensions ${width}x$height are outside allowed bounds."
            )
        }
        if (resolvedMime !in ImportedBackgroundStorageManager.ALLOWED_MIME_TYPES) {
            throw BackupExportException.CorruptImportedAsset(
                assetId = entity.id,
                reason = "Unsupported MIME type: $resolvedMime."
            )
        }

        val (formatLabel, extension) = when (resolvedMime) {
            "image/jpeg", "image/jpg" -> "JPEG" to "jpg"
            "image/png" -> "PNG" to "png"
            "image/webp" -> "WEBP" to "webp"
            else -> throw BackupExportException.CorruptImportedAsset(
                assetId = entity.id,
                reason = "Unsupported MIME type: $resolvedMime."
            )
        }

        val (streamedLength, sha256) = streamFileSha256(file)
        if (streamedLength <= 0L) {
            throw BackupExportException.CorruptImportedAsset(
                assetId = entity.id,
                reason = "Streamed file length was zero."
            )
        }

        val archivePath = BackupArchiveCodec.buildUniqueArchiveAssetPath(
            assetId = entity.id,
            extension = extension,
            usedArchivePaths = usedArchivePaths
        )

        return ValidatedAssetSource(
            entity = entity,
            sourceFile = file,
            archivePath = archivePath,
            mimeType = if (resolvedMime == "image/jpg") "image/jpeg" else resolvedMime,
            fileFormat = formatLabel,
            widthPx = width,
            heightPx = height,
            byteLength = streamedLength,
            sha256 = sha256
        )
    }

    private suspend fun writeUtf8AndHashToFile(
        content: String,
        targetFile: File
    ): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L
        BufferedOutputStream(FileOutputStream(targetFile), BackupFormatSpec.STREAM_BUFFER_BYTES).use { out ->
            // Stream chunked UTF-8 conversion to avoid duplicating a massive single ByteArray for large libraries
            val chunkSize = 8192
            var offset = 0
            while (offset < content.length) {
                coroutineContext.ensureActive()
                var end = minOf(offset + chunkSize, content.length)
                // Avoid splitting a UTF-16 surrogate pair across chunk boundaries
                if (end < content.length && Character.isHighSurrogate(content[end - 1])) {
                    end--
                }
                val chunkBytes = content.substring(offset, end).toByteArray(Charsets.UTF_8)
                digest.update(chunkBytes)
                out.write(chunkBytes)
                totalBytes += chunkBytes.size
                offset = end
            }
            out.flush()
        }
        return totalBytes to BackupArchiveCodec.formatSha256Hex(digest.digest())
    }

    private suspend fun writeZipToDestination(
        destinationUri: Uri,
        manifestBytes: ByteArray,
        tempDataFile: File,
        expectedDataLength: Long,
        expectedDataSha256: String,
        assets: List<ValidatedAssetSource>,
        onProgress: ((BackupExportProgress) -> Unit)?
    ): Long {
        val resolver = context.contentResolver
        val rawOutputStream = try {
            resolver.openOutputStream(destinationUri)
        } catch (se: SecurityException) {
            throw BackupExportException.DestinationOpenFailed(se)
        } catch (t: Throwable) {
            throw BackupExportException.DestinationOpenFailed(t)
        } ?: throw BackupExportException.DestinationOpenFailed()

        val countingOut = CountingOutputStream(rawOutputStream)
        val buffer = ByteArray(BackupFormatSpec.STREAM_BUFFER_BYTES)
        var zipCompleted = false

        val zipOut = ZipOutputStream(BufferedOutputStream(countingOut, BackupFormatSpec.STREAM_BUFFER_BYTES))
        try {
            coroutineContext.ensureActive()
            zipOut.putNextEntry(ZipEntry(BackupFormatSpec.MANIFEST_ENTRY_NAME))
            zipOut.write(manifestBytes)
            zipOut.closeEntry()

            coroutineContext.ensureActive()
            zipOut.putNextEntry(ZipEntry(BackupFormatSpec.DATA_ENTRY_NAME))
            val (writtenDataLen, writtenDataSha) = streamFileIntoZip(
                sourceFile = tempDataFile,
                zipOut = zipOut,
                buffer = buffer
            )
            zipOut.closeEntry()
            if (writtenDataLen != expectedDataLength || writtenDataSha != expectedDataSha256) {
                throw BackupExportException.IntegrityVerificationFailed(
                    "Serialized payload digest mismatch during archive write."
                )
            }

            assets.forEachIndexed { index, asset ->
                coroutineContext.ensureActive()
                zipOut.putNextEntry(ZipEntry(asset.archivePath))
                val (writtenAssetLen, writtenAssetSha) = streamFileIntoZip(
                    sourceFile = asset.sourceFile,
                    zipOut = zipOut,
                    buffer = buffer
                )
                zipOut.closeEntry()

                if (writtenAssetLen != asset.byteLength || writtenAssetSha != asset.sha256) {
                    throw BackupExportException.IntegrityVerificationFailed(
                        "Asset \"${asset.entity.id}\" changed or failed checksum verification during export."
                    )
                }

                onProgress?.invoke(
                    BackupExportProgress(
                        stage = BackupExportStage.WRITING_ARCHIVE,
                        processedAssets = index + 1,
                        totalAssets = assets.size,
                        message = "Packaged image ${index + 1} of ${assets.size}…"
                    )
                )
            }

            onProgress?.invoke(
                BackupExportProgress(
                    stage = BackupExportStage.VERIFYING_OUTPUT,
                    processedAssets = assets.size,
                    totalAssets = assets.size,
                    message = "Finalizing and verifying backup archive…"
                )
            )
            coroutineContext.ensureActive()
            zipOut.finish()
            zipOut.flush()
            zipOut.close()
            zipCompleted = true

            if (countingOut.bytesWritten <= 0L) {
                throw BackupExportException.IntegrityVerificationFailed("Generated backup archive was empty.")
            }
            return countingOut.bytesWritten
        } catch (t: Throwable) {
            if (!zipCompleted) {
                runCatching { zipOut.close() }
                runCatching { rawOutputStream.close() }
                cleanupPartialDestination(destinationUri)
            }
            if (t is CancellationException) throw t
            if (t is BackupExportException) throw t
            throw BackupExportException.InsufficientStorageOrWriteError(t)
        }
    }

    private suspend fun streamFileSha256(file: File): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BackupFormatSpec.STREAM_BUFFER_BYTES)
        var total = 0L
        BufferedInputStream(FileInputStream(file), BackupFormatSpec.STREAM_BUFFER_BYTES).use { input ->
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
                total += read
            }
        }
        return total to BackupArchiveCodec.formatSha256Hex(digest.digest())
    }

    private suspend fun streamFileIntoZip(
        sourceFile: File,
        zipOut: ZipOutputStream,
        buffer: ByteArray
    ): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        BufferedInputStream(FileInputStream(sourceFile), buffer.size).use { input ->
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
                zipOut.write(buffer, 0, read)
                total += read
            }
        }
        return total to BackupArchiveCodec.formatSha256Hex(digest.digest())
    }

    private fun cleanupPartialDestination(destinationUri: Uri) {
        val resolver = context.contentResolver
        when (destinationUri.scheme) {
            "file" -> destinationUri.path?.let { path ->
                runCatching { File(path).delete() }
            }
            else -> {
                if (DocumentsContract.isDocumentUri(context, destinationUri)) {
                    runCatching { DocumentsContract.deleteDocument(resolver, destinationUri) }
                } else {
                    runCatching { resolver.delete(destinationUri, null, null) }
                }
            }
        }
    }

    private fun sniffImageMimeFromMagicBytes(file: File): String? {
        val header = ByteArray(12)
        val read = runCatching {
            file.inputStream().use { it.read(header) }
        }.getOrDefault(0)
        if (read < 4) return null

        if (header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        ) {
            return "image/png"
        }
        if (header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
            return "image/jpeg"
        }
        if (read >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        return null
    }

    companion object {
        private const val STAGING_DIR_NAME = "backup_export_stage"
    }
}
