package com.catholicstudio.bibleverseposter.data.local.backup

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.domain.model.BackupAppCompatibility
import com.catholicstudio.bibleverseposter.domain.model.BackupAssetPreview
import com.catholicstudio.bibleverseposter.domain.model.BackupAssetValidationStatus
import com.catholicstudio.bibleverseposter.domain.model.BackupDataIntegrityStatus
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionException
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionPreview
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionStage
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionStatus
import com.catholicstudio.bibleverseposter.domain.model.BackupManifest
import com.catholicstudio.bibleverseposter.domain.model.BackupPayload
import com.catholicstudio.bibleverseposter.domain.model.BackupSecurityBounds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/**
 * Streams and inspects a user-selected backup archive (`Uri`) in read-only mode.
 *
 * Security & durability guarantees:
 * - Never writes to Room, DataStore, `filesDir`, or permanent image directories.
 * - Never mutates, trims, or rewrites Scripture text or the source archive.
 * - Enforces path confinement, entry allowlists, bounded archive/decompressed sizes,
 *   compression-ratio limits, SHA-256 checksums, and header/bounds-only image verification.
 * - Guarantees cleanup of all temporary staging files in `finally`, including on failure
 *   or coroutine cancellation.
 */
class BackupPackageInspector(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val securityBounds: BackupSecurityBounds = BackupSecurityBounds()
) {

    private data class StagedEntry(
        val entryName: String,
        val file: File,
        val byteLength: Long,
        val sha256: String
    )

    private class ArchiveSecurityViolationException(message: String) : IOException(message)

    private class UnderlyingReadException(cause: Throwable) : IOException(cause.message, cause)

    private class BoundedCountingInputStream(
        delegate: InputStream,
        private val maxBytes: Long
    ) : FilterInputStream(delegate) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val result = try {
                inStreamReadSingle()
            } catch (io: IOException) {
                if (io is ArchiveSecurityViolationException) throw io
                throw UnderlyingReadException(io)
            }
            if (result >= 0) {
                bytesRead++
                if (bytesRead > maxBytes) {
                    throw ArchiveSecurityViolationException(
                        "Backup archive exceeds maximum allowed size (${maxBytes / (1024 * 1024)} MB)."
                    )
                }
            }
            return result
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = try {
                `in`.read(b, off, len)
            } catch (io: IOException) {
                if (io is ArchiveSecurityViolationException) throw io
                throw UnderlyingReadException(io)
            }
            if (count > 0) {
                bytesRead += count
                if (bytesRead > maxBytes) {
                    throw ArchiveSecurityViolationException(
                        "Backup archive exceeds maximum allowed size (${maxBytes / (1024 * 1024)} MB)."
                    )
                }
            }
            return count
        }

        private fun inStreamReadSingle(): Int = `in`.read()
    }

    suspend fun inspectUri(
        sourceUri: Uri?,
        onProgress: ((BackupInspectionProgress) -> Unit)? = null
    ): BackupInspectionPreview = withContext(ioDispatcher) {
        if (sourceUri == null) {
            throw BackupInspectionException.NullSourceUri()
        }
        val sourceUriString = sourceUri.toString()

        coroutineContext.ensureActive()
        onProgress?.invoke(
            BackupInspectionProgress(
                stage = BackupInspectionStage.OPENING_ARCHIVE,
                message = "Opening selected backup archive…"
            )
        )

        val resolver = context.contentResolver
        val rawInput = try {
            resolver.openInputStream(sourceUri)
        } catch (se: SecurityException) {
            throw BackupInspectionException.SourceOpenFailed(se)
        } catch (t: Throwable) {
            throw BackupInspectionException.SourceOpenFailed(t)
        } ?: throw BackupInspectionException.SourceOpenFailed()

        val stageRoot = File(context.applicationContext.cacheDir, STAGING_DIR_NAME).apply { mkdirs() }
        sweepStaleStagingDirs(stageRoot)
        val sessionStageDir = File(stageRoot, "inspect_${UUID.randomUUID()}").apply { mkdirs() }

        try {
            var stagedManifest: StagedEntry? = null
            var stagedData: StagedEntry? = null
            val stagedAssets = linkedMapOf<String, StagedEntry>()
            val seenEntryNames = hashSetOf<String>()

            rawInput.use { stream ->
                val boundedStream = BoundedCountingInputStream(stream, securityBounds.maxArchiveBytes)
                val pushback = PushbackInputStream(boundedStream, 8)
                val header = ByteArray(4)
                val headerRead = readUpTo(pushback, header)

                if (headerRead <= 0) {
                    return@withContext invalidPreview(
                        sourceUri = sourceUriString,
                        error = "Selected backup file is empty."
                    )
                }
                pushback.unread(header, 0, headerRead)

                if (headerRead < 4 || !hasZipLocalHeaderMagic(header)) {
                    return@withContext invalidPreview(
                        sourceUri = sourceUriString,
                        error = "Selected file is not a valid ZIP backup archive."
                    )
                }

                onProgress?.invoke(
                    BackupInspectionProgress(
                        stage = BackupInspectionStage.SCANNING_ENTRIES,
                        message = "Scanning archive structure and security limits…"
                    )
                )

                var totalEntries = 0
                var totalDecompressedBytes = 0L

                ZipInputStream(BufferedInputStream(pushback, BackupFormatSpec.STREAM_BUFFER_BYTES)).use { zis ->
                    val copyBuffer = ByteArray(BackupFormatSpec.STREAM_BUFFER_BYTES)
                    while (true) {
                        coroutineContext.ensureActive()
                        val entry = zis.nextEntry ?: break

                        totalEntries++
                        if (totalEntries > securityBounds.maxEntryCount) {
                            throw ArchiveSecurityViolationException(
                                "Backup archive exceeds maximum allowed entry count (${securityBounds.maxEntryCount})."
                            )
                        }

                        val entryName = entry.name
                        if (!seenEntryNames.add(entryName)) {
                            throw ArchiveSecurityViolationException(
                                "Backup archive contains duplicate entry '$entryName'."
                            )
                        }

                        val entryCheck = BackupSecurityValidator.validateArchiveEntryName(
                            entryName = entryName,
                            stagingDir = sessionStageDir
                        )
                        val (targetFile, entryLimitBytes, kind) = when (entryCheck) {
                            is BackupSecurityValidator.EntryValidationResult.AllowedManifest ->
                                Triple(entryCheck.targetFile, securityBounds.maxManifestJsonBytes, "MANIFEST")
                            is BackupSecurityValidator.EntryValidationResult.AllowedData ->
                                Triple(entryCheck.targetFile, securityBounds.maxDataJsonBytes, "DATA")
                            is BackupSecurityValidator.EntryValidationResult.AllowedAsset ->
                                Triple(entryCheck.targetFile, securityBounds.maxSingleAssetBytes, "ASSET")
                            is BackupSecurityValidator.EntryValidationResult.Rejected ->
                                throw ArchiveSecurityViolationException(entryCheck.reason)
                        }

                        targetFile.parentFile?.mkdirs()

                        val digest = MessageDigest.getInstance("SHA-256")
                        var entryDecompressedBytes = 0L
                        BufferedOutputStream(FileOutputStream(targetFile), BackupFormatSpec.STREAM_BUFFER_BYTES).use { out ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = zis.read(copyBuffer)
                                if (read <= 0) break

                                entryDecompressedBytes += read
                                if (entryDecompressedBytes > entryLimitBytes) {
                                    throw ArchiveSecurityViolationException(
                                        "Archive entry '$entryName' exceeds maximum allowed uncompressed size."
                                    )
                                }

                                totalDecompressedBytes += read
                                if (totalDecompressedBytes > securityBounds.maxDecompressedTotalBytes) {
                                    throw ArchiveSecurityViolationException(
                                        "Backup uncompressed contents exceed safe size limit (${securityBounds.maxDecompressedTotalBytes / (1024 * 1024)} MB)."
                                    )
                                }

                                digest.update(copyBuffer, 0, read)
                                out.write(copyBuffer, 0, read)
                            }
                            out.flush()
                        }

                        zis.closeEntry()

                        val compressedSize = entry.compressedSize
                        if (compressedSize == 0L && entryDecompressedBytes > 0L) {
                            throw ArchiveSecurityViolationException(
                                "Archive entry '$entryName' reports suspicious zero compressed size."
                            )
                        }
                        if (compressedSize > 0L && entryDecompressedBytes > securityBounds.minBytesForRatioCheck) {
                            val ratio = entryDecompressedBytes.toDouble() / compressedSize.toDouble()
                            if (ratio > securityBounds.maxCompressionRatio) {
                                throw ArchiveSecurityViolationException(
                                    "Archive entry '$entryName' exceeds safe compression ratio (${ratio.toInt()}:1)."
                                )
                            }
                        }

                        val stagedEntry = StagedEntry(
                            entryName = entryName,
                            file = targetFile,
                            byteLength = entryDecompressedBytes,
                            sha256 = BackupArchiveCodec.formatSha256Hex(digest.digest())
                        )

                        when (kind) {
                            "MANIFEST" -> stagedManifest = stagedEntry
                            "DATA" -> stagedData = stagedEntry
                            "ASSET" -> stagedAssets[entryName] = stagedEntry
                        }
                    }
                }
            }

            coroutineContext.ensureActive()
            onProgress?.invoke(
                BackupInspectionProgress(
                    stage = BackupInspectionStage.VERIFYING_MANIFEST,
                    message = "Verifying backup manifest and compatibility…"
                )
            )

            val manifestStage = stagedManifest ?: return@withContext invalidPreview(
                sourceUri = sourceUriString,
                error = "Backup archive is missing required '${BackupFormatSpec.MANIFEST_ENTRY_NAME}'."
            )

            val manifestJson = try {
                decodeStrictUtf8File(manifestStage.file)
            } catch (ce: CharacterCodingException) {
                return@withContext invalidPreview(
                    sourceUri = sourceUriString,
                    error = "Manifest file contains invalid UTF-8 encoding.",
                    cause = ce
                )
            }

            val manifest = try {
                BackupArchiveCodec.decodeManifest(manifestJson)
            } catch (je: JSONException) {
                return@withContext invalidPreview(
                    sourceUri = sourceUriString,
                    error = "Malformed backup manifest: ${je.message ?: "invalid JSON"}."
                )
            }

            val manifestValidation = BackupSecurityValidator.validateManifest(manifest, securityBounds)
            if (manifestValidation.isUnsupportedVersion) {
                return@withContext BackupInspectionPreview(
                    sourceUri = sourceUriString,
                    status = BackupInspectionStatus.UNSUPPORTED_VERSION,
                    isRestorable = false,
                    createdAtEpochMs = manifest.createdAtEpochMs,
                    backupFormatVersion = manifest.backupFormatVersion,
                    minSupportedReaderVersion = manifest.minSupportedReaderVersion,
                    appId = manifest.appId,
                    appVersionName = manifest.appVersionName,
                    appVersionCode = manifest.appVersionCode,
                    roomSchemaVersion = manifest.roomSchemaVersion,
                    compatibility = manifestValidation.compatibility,
                    posterCount = manifest.posterCount,
                    draftCount = manifest.draftCount,
                    importedBackgroundCount = manifest.importedBackgroundCount,
                    hasPreferences = manifest.hasPreferences,
                    dataIntegrityStatus = if (stagedData == null) {
                        BackupDataIntegrityStatus.MISSING
                    } else {
                        BackupDataIntegrityStatus.MALFORMED_OR_INVALID
                    },
                    warnings = manifestValidation.warnings,
                    errors = manifestValidation.errors
                )
            }

            val errors = manifestValidation.errors.toMutableList()
            val warnings = manifestValidation.warnings.toMutableList()

            coroutineContext.ensureActive()
            onProgress?.invoke(
                BackupInspectionProgress(
                    stage = BackupInspectionStage.VERIFYING_DATA,
                    message = "Verifying backup payload checksum and cross-references…"
                )
            )

            val (dataIntegrityStatus, decodedPayload) = inspectPayloadStage(
                manifest = manifest,
                stagedData = stagedData,
                errors = errors,
                warnings = warnings
            )

            coroutineContext.ensureActive()
            val assetResults = inspectAssets(
                manifest = manifest,
                stagedAssets = stagedAssets,
                errors = errors,
                onProgress = onProgress
            )
            val allAssetsValid = errors.none { it.startsWith("Unlisted asset") } &&
                assetResults.all { it.status == BackupAssetValidationStatus.VERIFIED }

            val status = when {
                errors.isNotEmpty() -> BackupInspectionStatus.INVALID_OR_UNSAFE
                warnings.isNotEmpty() -> BackupInspectionStatus.VALID_WITH_WARNINGS
                else -> BackupInspectionStatus.VALID
            }
            val isRestorable = status == BackupInspectionStatus.VALID ||
                status == BackupInspectionStatus.VALID_WITH_WARNINGS

            val activeDrafts = decodedPayload?.drafts?.count { it.isActive } ?: 0
            val totalDrafts = decodedPayload?.drafts?.size ?: manifest.draftCount
            val inactiveDrafts = (totalDrafts - activeDrafts).coerceAtLeast(0)

            onProgress?.invoke(
                BackupInspectionProgress(
                    stage = BackupInspectionStage.COMPLETED,
                    processedAssets = assetResults.size,
                    totalAssets = manifest.assets.size,
                    message = if (isRestorable) {
                        "Backup verification complete."
                    } else {
                        "Backup inspection found critical issues."
                    }
                )
            )

            BackupInspectionPreview(
                sourceUri = sourceUriString,
                status = status,
                isRestorable = isRestorable,
                createdAtEpochMs = manifest.createdAtEpochMs,
                backupFormatVersion = manifest.backupFormatVersion,
                minSupportedReaderVersion = manifest.minSupportedReaderVersion,
                appId = manifest.appId,
                appVersionName = manifest.appVersionName,
                appVersionCode = manifest.appVersionCode,
                roomSchemaVersion = manifest.roomSchemaVersion,
                compatibility = manifestValidation.compatibility,
                posterCount = decodedPayload?.posters?.size ?: manifest.posterCount,
                draftCount = totalDrafts,
                activeDraftCount = activeDrafts,
                inactiveDraftCount = inactiveDrafts,
                importedBackgroundCount = decodedPayload?.importedBackgrounds?.size ?: manifest.importedBackgroundCount,
                hasPreferences = manifest.hasPreferences,
                preferencesSummary = decodedPayload?.preferences,
                dataIntegrityStatus = dataIntegrityStatus,
                assetValidationResults = assetResults,
                allAssetsValid = allAssetsValid,
                warnings = warnings.distinct(),
                errors = errors.distinct(),
                validatedManifest = if (isRestorable) manifest else null,
                validatedPayload = if (isRestorable) decodedPayload else null
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (securityViolation: ArchiveSecurityViolationException) {
            invalidPreview(
                sourceUri = sourceUriString,
                error = securityViolation.message ?: "Backup archive failed security validation."
            )
        } catch (zipErr: ZipException) {
            invalidPreview(
                sourceUri = sourceUriString,
                error = "Corrupt or malformed ZIP archive structure (${zipErr.message ?: "invalid ZIP"})."
            )
        } catch (eofErr: EOFException) {
            invalidPreview(
                sourceUri = sourceUriString,
                error = "Backup archive appears truncated or incomplete."
            )
        } catch (argErr: IllegalArgumentException) {
            invalidPreview(
                sourceUri = sourceUriString,
                error = "Invalid ZIP header or filename encoding (${argErr.message ?: "malformed entry"})."
            )
        } catch (readErr: UnderlyingReadException) {
            throw BackupInspectionException.ReadError(readErr.cause ?: readErr)
        } catch (ioErr: IOException) {
            throw BackupInspectionException.ReadError(ioErr)
        } finally {
            runCatching { sessionStageDir.deleteRecursively() }
        }
    }

    private fun inspectPayloadStage(
        manifest: BackupManifest,
        stagedData: StagedEntry?,
        errors: MutableList<String>,
        warnings: MutableList<String>
    ): Pair<BackupDataIntegrityStatus, BackupPayload?> {
        if (stagedData == null) {
            errors.add("Backup archive is missing required '${BackupFormatSpec.DATA_ENTRY_NAME}'.")
            return BackupDataIntegrityStatus.MISSING to null
        }

        if (stagedData.byteLength != manifest.dataByteLength) {
            errors.add(
                "backup_data.json size (${stagedData.byteLength} bytes) does not match manifest (${manifest.dataByteLength} bytes)."
            )
            return BackupDataIntegrityStatus.BYTE_LENGTH_MISMATCH to null
        }

        if (!stagedData.sha256.equals(manifest.dataSha256, ignoreCase = true)) {
            errors.add("backup_data.json SHA-256 checksum does not match manifest.json.")
            return BackupDataIntegrityStatus.CHECKSUM_MISMATCH to null
        }

        val dataJson = try {
            decodeStrictUtf8File(stagedData.file)
        } catch (ce: CharacterCodingException) {
            errors.add("backup_data.json contains invalid UTF-8 byte sequences.")
            return BackupDataIntegrityStatus.MALFORMED_OR_INVALID to null
        }

        val payload = try {
            BackupArchiveCodec.decodePayload(dataJson)
        } catch (je: JSONException) {
            errors.add("Malformed backup_data.json structure: ${je.message ?: "invalid JSON"}.")
            return BackupDataIntegrityStatus.MALFORMED_OR_INVALID to null
        }

        val validation = BackupSecurityValidator.validatePayloadAndCrossReferences(manifest, payload)
        errors.addAll(validation.errors)
        warnings.addAll(validation.warnings)

        val status = if (validation.errors.isEmpty()) {
            BackupDataIntegrityStatus.VERIFIED
        } else {
            BackupDataIntegrityStatus.MALFORMED_OR_INVALID
        }
        return status to payload
    }

    private suspend fun inspectAssets(
        manifest: BackupManifest,
        stagedAssets: Map<String, StagedEntry>,
        errors: MutableList<String>,
        onProgress: ((BackupInspectionProgress) -> Unit)?
    ): List<BackupAssetPreview> {
        val declaredPaths = manifest.assets.mapTo(hashSetOf()) { it.archivePath }
        stagedAssets.keys.forEach { entryPath ->
            if (entryPath !in declaredPaths) {
                errors.add("Unlisted asset '$entryPath' found inside backup archive.")
            }
        }

        val results = ArrayList<BackupAssetPreview>(manifest.assets.size)
        manifest.assets.forEachIndexed { index, expected ->
            coroutineContext.ensureActive()
            onProgress?.invoke(
                BackupInspectionProgress(
                    stage = BackupInspectionStage.VERIFYING_ASSETS,
                    processedAssets = index,
                    totalAssets = manifest.assets.size,
                    message = "Validating imported asset ${index + 1} of ${manifest.assets.size}…"
                )
            )

            val staged = stagedAssets[expected.archivePath]
            val preview = validateStagedAsset(expected, staged)
            if (preview.status != BackupAssetValidationStatus.VERIFIED) {
                errors.add(
                    preview.detailMessage ?: "Asset '${expected.assetId}' failed validation (${preview.status})."
                )
            }
            results.add(preview)
        }
        return results
    }

    private fun validateStagedAsset(
        expected: com.catholicstudio.bibleverseposter.domain.model.BackupAssetManifestEntry,
        staged: StagedEntry?
    ): BackupAssetPreview {
        if (staged == null || !staged.file.exists()) {
            return BackupAssetPreview(
                assetId = expected.assetId,
                archivePath = expected.archivePath,
                mimeType = expected.mimeType,
                widthPx = expected.widthPx,
                heightPx = expected.heightPx,
                byteLength = expected.byteLength,
                status = BackupAssetValidationStatus.MISSING_IN_ARCHIVE,
                detailMessage = "Asset '${expected.archivePath}' referenced by manifest.json is missing from the archive."
            )
        }

        if (staged.byteLength != expected.byteLength) {
            return BackupAssetPreview(
                assetId = expected.assetId,
                archivePath = expected.archivePath,
                mimeType = expected.mimeType,
                widthPx = expected.widthPx,
                heightPx = expected.heightPx,
                byteLength = staged.byteLength,
                status = BackupAssetValidationStatus.BYTE_LENGTH_MISMATCH,
                detailMessage = "Asset '${expected.assetId}' size (${staged.byteLength} bytes) does not match manifest (${expected.byteLength} bytes)."
            )
        }

        if (!staged.sha256.equals(expected.sha256, ignoreCase = true)) {
            return BackupAssetPreview(
                assetId = expected.assetId,
                archivePath = expected.archivePath,
                mimeType = expected.mimeType,
                widthPx = expected.widthPx,
                heightPx = expected.heightPx,
                byteLength = staged.byteLength,
                status = BackupAssetValidationStatus.CHECKSUM_MISMATCH,
                detailMessage = "Asset '${expected.assetId}' SHA-256 checksum does not match manifest."
            )
        }

        if (staged.byteLength <= 0L || staged.byteLength > securityBounds.maxSingleAssetBytes) {
            return BackupAssetPreview(
                assetId = expected.assetId,
                archivePath = expected.archivePath,
                mimeType = expected.mimeType,
                widthPx = expected.widthPx,
                heightPx = expected.heightPx,
                byteLength = staged.byteLength,
                status = BackupAssetValidationStatus.CORRUPT_OR_INVALID,
                detailMessage = "Asset '${expected.assetId}' exceeds allowed image size bounds."
            )
        }

        val sniffedMime = sniffImageMimeFromMagicBytes(staged.file)
        if (sniffedMime == null) {
            return BackupAssetPreview(
                assetId = expected.assetId,
                archivePath = expected.archivePath,
                mimeType = expected.mimeType,
                widthPx = expected.widthPx,
                heightPx = expected.heightPx,
                byteLength = staged.byteLength,
                status = BackupAssetValidationStatus.CORRUPT_OR_INVALID,
                detailMessage = "Asset '${expected.assetId}' header does not match JPEG, PNG, or WebP."
            )
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val decodeAttempt = runCatching {
            BitmapFactory.decodeFile(staged.file.absolutePath, bounds)
        }
        if (decodeAttempt.isFailure) {
            return BackupAssetPreview(
                assetId = expected.assetId,
                archivePath = expected.archivePath,
                mimeType = sniffedMime,
                widthPx = 0,
                heightPx = 0,
                byteLength = staged.byteLength,
                status = BackupAssetValidationStatus.CORRUPT_OR_INVALID,
                detailMessage = "Asset '${expected.assetId}' could not be decoded as a valid image."
            )
        }
        val decodedWidth = bounds.outWidth
        val decodedHeight = bounds.outHeight
        val resolvedMime = normalizeMime(bounds.outMimeType ?: sniffedMime)
        val expectedNormalizedMime = normalizeMime(expected.mimeType)

        if (decodedWidth <= 0 || decodedHeight <= 0) {
            return BackupAssetPreview(
                assetId = expected.assetId,
                archivePath = expected.archivePath,
                mimeType = resolvedMime,
                widthPx = decodedWidth,
                heightPx = decodedHeight,
                byteLength = staged.byteLength,
                status = BackupAssetValidationStatus.CORRUPT_OR_INVALID,
                detailMessage = "Asset '${expected.assetId}' could not be decoded as a valid image."
            )
        }

        if (resolvedMime !in ImportedBackgroundStorageManager.ALLOWED_MIME_TYPES ||
            resolvedMime != expectedNormalizedMime ||
            normalizeMime(sniffedMime) != expectedNormalizedMime
        ) {
            return BackupAssetPreview(
                assetId = expected.assetId,
                archivePath = expected.archivePath,
                mimeType = resolvedMime,
                widthPx = decodedWidth,
                heightPx = decodedHeight,
                byteLength = staged.byteLength,
                status = BackupAssetValidationStatus.CORRUPT_OR_INVALID,
                detailMessage = "Asset '${expected.assetId}' image format ($resolvedMime) does not match manifest (${expected.mimeType})."
            )
        }

        if (decodedWidth < BackupFormatSpec.MIN_ASSET_DIMENSION_PX ||
            decodedHeight < BackupFormatSpec.MIN_ASSET_DIMENSION_PX ||
            decodedWidth > BackupFormatSpec.MAX_ASSET_DIMENSION_PX ||
            decodedHeight > BackupFormatSpec.MAX_ASSET_DIMENSION_PX ||
            decodedWidth != expected.widthPx ||
            decodedHeight != expected.heightPx
        ) {
            return BackupAssetPreview(
                assetId = expected.assetId,
                archivePath = expected.archivePath,
                mimeType = resolvedMime,
                widthPx = decodedWidth,
                heightPx = decodedHeight,
                byteLength = staged.byteLength,
                status = BackupAssetValidationStatus.CORRUPT_OR_INVALID,
                detailMessage = "Asset '${expected.assetId}' dimensions (${decodedWidth}x${decodedHeight}) are invalid or do not match manifest (${expected.widthPx}x${expected.heightPx})."
            )
        }

        return BackupAssetPreview(
            assetId = expected.assetId,
            archivePath = expected.archivePath,
            mimeType = resolvedMime,
            widthPx = decodedWidth,
            heightPx = decodedHeight,
            byteLength = staged.byteLength,
            status = BackupAssetValidationStatus.VERIFIED
        )
    }

    private fun invalidPreview(
        sourceUri: String,
        error: String,
        cause: Throwable? = null
    ): BackupInspectionPreview {
        return BackupInspectionPreview(
            sourceUri = sourceUri,
            status = BackupInspectionStatus.INVALID_OR_UNSAFE,
            isRestorable = false,
            compatibility = BackupAppCompatibility.UNKNOWN_MANIFEST,
            dataIntegrityStatus = BackupDataIntegrityStatus.MALFORMED_OR_INVALID,
            allAssetsValid = false,
            errors = listOf(error)
        )
    }

    private fun decodeStrictUtf8File(file: File): String {
        val bytes = file.readBytes()
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }

    private fun readUpTo(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun hasZipLocalHeaderMagic(header: ByteArray): Boolean {
        return header.size >= 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
    }

    private fun sniffImageMimeFromMagicBytes(file: File): String? {
        val header = ByteArray(12)
        val read = runCatching {
            file.inputStream().use { readUpTo(it, header) }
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

    private fun normalizeMime(mime: String): String {
        return if (mime.equals("image/jpg", ignoreCase = true)) "image/jpeg" else mime.lowercase()
    }

    private fun sweepStaleStagingDirs(stageRoot: File) {
        val cutoffMs = System.currentTimeMillis() - STALE_STAGING_AGE_MS
        stageRoot.listFiles()?.forEach { child ->
            if (child.isDirectory && child.lastModified() in 1L until cutoffMs) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    companion object {
        internal const val STAGING_DIR_NAME = "backup_inspect_stage"
        private const val STALE_STAGING_AGE_MS = 10L * 60L * 1000L
    }
}
