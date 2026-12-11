package com.catholicstudio.bibleverseposter.data.repository

import com.catholicstudio.bibleverseposter.data.local.db.PosterDao
import com.catholicstudio.bibleverseposter.data.local.db.PosterEditorStateCodec
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterDraftSummary
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.domain.repository.resolvePosterBackground
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LocalPosterRepository(
    private val posterDao: PosterDao,
    private val backgroundRepository: BackgroundRepository? = null,
    private val storageManager: PosterStorageManager? = null,
    private val ioDispatcher: CoroutineDispatcher? = null
) : PosterRepository {

    private val writeMutex = Mutex()

    private suspend inline fun <T> runOnIo(crossinline block: suspend () -> T): T {
        val dispatcher = ioDispatcher
        return if (dispatcher != null) {
            withContext(dispatcher) { block() }
        } else {
            block()
        }
    }

    override fun observePosterCount(): Flow<Int> = posterDao.observePosterCount()

    override fun observeRecentPosters(): Flow<List<PosterDraftSummary>> {
        val mapped = posterDao.observeAllPosters()
            .map { entities -> entities.map { it.toSummary() } }
        return (ioDispatcher?.let { mapped.flowOn(it) } ?: mapped)
            .catch { emit(emptyList()) }
    }

    override fun observePosterById(posterId: Long): Flow<SavedPoster?> {
        val mapped = posterDao.observePosterById(posterId)
            .map { it?.toDomain() }
        return (ioDispatcher?.let { mapped.flowOn(it) } ?: mapped)
            .catch { emit(null) }
    }

    override suspend fun getPosterById(posterId: Long): Result<SavedPoster?> {
        return runOnIo {
            runCatching {
                posterDao.getPosterById(posterId)?.toDomain()
            }
        }
    }

    override suspend fun saveNewPosterFromDraft(
        draft: PosterDraft,
        title: String,
        editorStateOverride: PosterEditorState?
    ): Result<SavedPoster> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val trimmedTitle = title.trim()
                    require(trimmedTitle.isNotEmpty()) { "Poster title cannot be empty." }

                    val effectiveState = editorStateOverride ?: draft.editorState
                    val now = System.currentTimeMillis()
                    val draftSnapshot = draft.copy(editorState = effectiveState)
                    val backgroundItem = resolveEffectiveBackground(
                        backgroundId = draftSnapshot.selectedBackgroundId,
                        backgroundType = draftSnapshot.selectedBackgroundType,
                        editorState = effectiveState
                    )
                    val thumbnailPath = storageManager?.generateThumbnailFile(
                        draft = draftSnapshot,
                        backgroundItem = backgroundItem,
                        editorState = effectiveState
                    )

                    val entity = PosterEntity(
                        title = trimmedTitle,
                        verseText = draftSnapshot.verseText,
                        reference = draftSnapshot.reference,
                        language = draftSnapshot.language,
                        reflection = draftSnapshot.reflection,
                        signature = draftSnapshot.signature,
                        backgroundKey = draftSnapshot.selectedBackgroundId.orEmpty(),
                        layoutPreset = effectiveState.layoutPreset.name,
                        aspectRatio = effectiveState.aspectRatio.name,
                        isFavorite = false,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                        backgroundType = draftSnapshot.selectedBackgroundType?.name,
                        editorStateJson = PosterEditorStateCodec.encode(effectiveState),
                        exportedImagePath = null,
                        exportedGalleryUri = null,
                        thumbnailPath = thumbnailPath,
                        sourceDraftId = draftSnapshot.id
                    )

                    val generatedId = posterDao.insertPoster(entity)
                    entity.copy(id = generatedId).toDomain()
                }
            }
        }
    }

    override suspend fun updatePosterDesign(
        posterId: Long,
        editorState: PosterEditorState,
        backgroundId: String?,
        backgroundType: BackgroundSourceType?
    ): Result<SavedPoster> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val existing = posterDao.getPosterById(posterId)
                        ?: throw IllegalStateException("Saved poster $posterId not found.")
                    val oldThumbnailPath = existing.thumbnailPath
                    val oldExportPath = existing.exportedImagePath

                    val existingDomain = existing.toDomain()
                    val effectiveEditorState = if (backgroundType != BackgroundSourceType.STOCK &&
                        editorState.stockBackground != null
                    ) {
                        editorState.copy(stockBackground = null)
                    } else {
                        editorState
                    }
                    val updatedDraft = existingDomain.toEditableDraft().copy(
                        selectedBackgroundId = backgroundId,
                        selectedBackgroundType = backgroundType,
                        editorState = effectiveEditorState
                    )
                    val backgroundItem = resolveEffectiveBackground(
                        backgroundId = backgroundId,
                        backgroundType = backgroundType,
                        editorState = effectiveEditorState
                    )
                    val newThumbnailPath = storageManager?.generateThumbnailFile(
                        draft = updatedDraft,
                        backgroundItem = backgroundItem,
                        editorState = effectiveEditorState
                    )

                    val now = maxOf(System.currentTimeMillis(), existing.updatedAtEpochMs)
                    posterDao.updatePosterDesign(
                        posterId = posterId,
                        editorStateJson = PosterEditorStateCodec.encode(effectiveEditorState),
                        layoutPreset = effectiveEditorState.layoutPreset.name,
                        aspectRatio = effectiveEditorState.aspectRatio.name,
                        backgroundKey = backgroundId.orEmpty(),
                        backgroundType = backgroundType?.name,
                        thumbnailPath = newThumbnailPath,
                        updatedAtEpochMs = now
                    )

                    deleteFileIfUnreferenced(oldThumbnailPath, excludingPath = newThumbnailPath)
                    deleteFileIfUnreferenced(oldExportPath)

                    posterDao.getPosterById(posterId)?.toDomain()
                        ?: existingDomain.copy(
                            backgroundId = backgroundId,
                            backgroundType = backgroundType,
                            editorState = effectiveEditorState,
                            thumbnailPath = newThumbnailPath,
                            exportedImagePath = null,
                            updatedAtEpochMs = now
                        )
                }
            }
        }
    }

    override suspend fun renamePoster(posterId: Long, newTitle: String): Result<Unit> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val trimmed = newTitle.trim()
                    require(trimmed.isNotEmpty()) { "Poster title cannot be empty." }
                    val existing = posterDao.getPosterById(posterId)
                        ?: throw IllegalStateException("Saved poster $posterId not found.")
                    val now = maxOf(System.currentTimeMillis(), existing.updatedAtEpochMs)
                    posterDao.updatePosterTitle(posterId, trimmed, now)
                }
            }
        }
    }

    override suspend fun duplicatePoster(posterId: Long): Result<SavedPoster> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val existing = posterDao.getPosterById(posterId)
                        ?: throw IllegalStateException("Saved poster $posterId not found.")
                    val domain = existing.toDomain()
                    val copyTitle = "${existing.title} (Copy)"
                    val now = System.currentTimeMillis()
                    val backgroundItem = resolveEffectiveBackground(
                        backgroundId = domain.backgroundId,
                        backgroundType = domain.backgroundType,
                        editorState = domain.editorState
                    )
                    val newThumbnailPath = storageManager?.generateThumbnailFile(
                        draft = domain.toEditableDraft(),
                        backgroundItem = backgroundItem,
                        editorState = domain.editorState
                    )
                    val copyEntity = existing.copy(
                        id = 0L,
                        title = copyTitle,
                        isFavorite = false,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                        exportedImagePath = null,
                        exportedGalleryUri = null,
                        thumbnailPath = newThumbnailPath
                    )
                    val newId = posterDao.insertPoster(copyEntity)
                    copyEntity.copy(id = newId).toDomain()
                }
            }
        }
    }

    override suspend fun toggleFavorite(posterId: Long, isFavorite: Boolean): Result<Unit> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val existing = posterDao.getPosterById(posterId)
                        ?: throw IllegalStateException("Saved poster $posterId not found.")
                    val now = maxOf(System.currentTimeMillis(), existing.updatedAtEpochMs)
                    posterDao.updateFavorite(posterId, isFavorite, now)
                }
            }
        }
    }

    override suspend fun updateExportedImage(
        posterId: Long,
        managedPngPath: String,
        galleryUri: String?
    ): Result<SavedPoster> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val existing = posterDao.getPosterById(posterId)
                        ?: throw IllegalStateException("Saved poster $posterId not found.")
                    val oldExportPath = existing.exportedImagePath
                    val effectiveGalleryUri = galleryUri ?: existing.exportedGalleryUri
                    val now = maxOf(System.currentTimeMillis(), existing.updatedAtEpochMs)

                    posterDao.updateExportMetadata(
                        posterId = posterId,
                        exportedImagePath = managedPngPath,
                        exportedGalleryUri = effectiveGalleryUri,
                        thumbnailPath = null,
                        updatedAtEpochMs = now
                    )

                    deleteFileIfUnreferenced(oldExportPath, excludingPath = managedPngPath)

                    posterDao.getPosterById(posterId)?.toDomain()
                        ?: existing.toDomain().copy(
                            exportedImagePath = managedPngPath,
                            exportedGalleryUri = effectiveGalleryUri,
                            updatedAtEpochMs = now
                        )
                }
            }
        }
    }

    override suspend fun deletePoster(posterId: Long): Result<Unit> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val existing = posterDao.getPosterById(posterId) ?: return@runCatching
                    val oldExportPath = existing.exportedImagePath
                    val oldThumbnailPath = existing.thumbnailPath

                    posterDao.deletePosterById(posterId)

                    deleteFileIfUnreferenced(oldExportPath)
                    deleteFileIfUnreferenced(oldThumbnailPath)

                    val referencedPaths = buildSet {
                        posterDao.getAllPostersOnce().forEach { poster ->
                            poster.exportedImagePath?.takeIf { it.isNotBlank() }?.let(::add)
                            poster.thumbnailPath?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                    storageManager?.cleanupOrphanedFiles(referencedPaths)
                    Unit
                }
            }
        }
    }

    private suspend fun resolveEffectiveBackground(
        backgroundId: String?,
        backgroundType: BackgroundSourceType?,
        editorState: PosterEditorState
    ): PosterBackgroundItem? {
        val repo = backgroundRepository
        return if (repo != null) {
            resolvePosterBackground(repo, backgroundId, backgroundType, editorState)
        } else if (backgroundType == BackgroundSourceType.STOCK) {
            editorState.stockBackground?.let { PosterBackgroundItem.Stock(it) }
        } else {
            null
        }
    }

    private suspend fun deleteFileIfUnreferenced(
        path: String?,
        excludingPath: String? = null
    ) {
        if (path.isNullOrBlank() || path == excludingPath) return
        if (posterDao.countPostersReferencingFile(path) == 0) {
            storageManager?.deleteFileIfExists(path)
        }
    }

    private fun PosterEntity.toSummary(): PosterDraftSummary {
        val aspectPreset = AspectRatioPreset.fromStoredValue(aspectRatio)
        return PosterDraftSummary(
            id = id,
            title = title,
            reference = reference,
            versePreview = verseText,
            isFavorite = isFavorite,
            updatedAtEpochMs = updatedAtEpochMs,
            createdAtEpochMs = createdAtEpochMs,
            thumbnailPath = thumbnailPath,
            aspectRatioLabel = aspectPreset.shortLabel
        )
    }

    private fun PosterEntity.toDomain(): SavedPoster {
        val resolvedState = if (editorStateJson.isNotBlank()) {
            PosterEditorStateCodec.decodeOrDefault(editorStateJson)
        } else {
            PosterEditorState(
                aspectRatio = AspectRatioPreset.fromStoredValue(aspectRatio)
            )
        }
        return SavedPoster(
            id = id,
            title = title,
            verseText = verseText,
            reference = reference,
            language = language,
            reflection = reflection,
            signature = signature,
            backgroundId = backgroundKey.takeIf { it.isNotBlank() },
            backgroundType = BackgroundSourceType.fromStoredValue(backgroundType),
            editorState = resolvedState,
            isFavorite = isFavorite,
            exportedImagePath = exportedImagePath,
            exportedGalleryUri = exportedGalleryUri,
            thumbnailPath = thumbnailPath,
            sourceDraftId = sourceDraftId,
            createdAtEpochMs = createdAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs
        )
    }
}
