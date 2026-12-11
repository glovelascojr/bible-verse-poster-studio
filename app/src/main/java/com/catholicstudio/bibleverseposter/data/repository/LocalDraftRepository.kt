package com.catholicstudio.bibleverseposter.data.repository

import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftDao
import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterEditorStateCodec
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LocalDraftRepository(
    private val posterDraftDao: PosterDraftDao,
    private val ioDispatcher: CoroutineDispatcher? = null
) : DraftRepository {

    private val writeMutex = Mutex()

    private suspend inline fun <T> runOnIo(crossinline block: suspend () -> T): T {
        val dispatcher = ioDispatcher
        return if (dispatcher != null) {
            withContext(dispatcher) { block() }
        } else {
            block()
        }
    }

    override fun observeActiveDraft(): Flow<PosterDraft?> {
        val mapped = posterDraftDao.observeActiveDraft()
            .map { it?.toDomain() }
        return (ioDispatcher?.let { mapped.flowOn(it) } ?: mapped)
            .catch { emit(null) }
    }

    override suspend fun getActiveDraft(): Result<PosterDraft?> {
        return runOnIo {
            runCatching {
                posterDraftDao.getActiveDraft()?.toDomain()
            }
        }
    }

    override suspend fun getDraftById(draftId: String): Result<PosterDraft?> {
        return runOnIo {
            runCatching {
                posterDraftDao.getDraftById(draftId)?.toDomain()
            }
        }
    }

    override suspend fun saveDraft(draft: PosterDraft): Result<PosterDraft> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val now = System.currentTimeMillis()
                    val updatedDraft = draft.copy(
                        updatedAtEpochMs = maxOf(now, draft.updatedAtEpochMs)
                    )
                    posterDraftDao.upsertDraft(updatedDraft.toEntity(isActive = true))
                    updatedDraft
                }
            }
        }
    }

    override suspend fun updateSelectedBackground(
        backgroundId: String,
        sourceType: BackgroundSourceType,
        defaultLanguage: String
    ): Result<PosterDraft> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val now = System.currentTimeMillis()
                    val existing = posterDraftDao.getActiveDraft()?.toDomain()
                    val updated = if (existing != null) {
                        val sanitizedEditorState = if (sourceType != BackgroundSourceType.STOCK) {
                            existing.editorState.copy(stockBackground = null)
                        } else {
                            existing.editorState
                        }
                        existing.copy(
                            selectedBackgroundId = backgroundId,
                            selectedBackgroundType = sourceType,
                            editorState = sanitizedEditorState,
                            updatedAtEpochMs = maxOf(now, existing.updatedAtEpochMs)
                        )
                    } else {
                        PosterDraft(
                            language = defaultLanguage,
                            selectedBackgroundId = backgroundId,
                            selectedBackgroundType = sourceType,
                            createdAtEpochMs = now,
                            updatedAtEpochMs = now
                        )
                    }
                    posterDraftDao.upsertDraft(updated.toEntity(isActive = true))
                    updated
                }
            }
        }
    }

    override suspend fun applyStockBackground(
        metadata: StockPosterBackgroundMetadata,
        defaultLanguage: String
    ): Result<PosterDraft> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val now = System.currentTimeMillis()
                    val existing = posterDraftDao.getActiveDraft()?.toDomain()
                    val updated = if (existing != null) {
                        existing.copy(
                            selectedBackgroundId = metadata.stableId,
                            selectedBackgroundType = BackgroundSourceType.STOCK,
                            editorState = existing.editorState.copy(stockBackground = metadata),
                            updatedAtEpochMs = maxOf(now, existing.updatedAtEpochMs)
                        )
                    } else {
                        PosterDraft(
                            language = defaultLanguage,
                            selectedBackgroundId = metadata.stableId,
                            selectedBackgroundType = BackgroundSourceType.STOCK,
                            editorState = PosterEditorState(stockBackground = metadata),
                            createdAtEpochMs = now,
                            updatedAtEpochMs = now
                        )
                    }
                    posterDraftDao.upsertDraft(updated.toEntity(isActive = true))
                    updated
                }
            }
        }
    }

    override suspend fun updateEditorState(
        draftId: String,
        editorState: PosterEditorState
    ): Result<PosterDraft> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    val existing = posterDraftDao.getDraftById(draftId)?.toDomain()
                        ?: throw IllegalStateException("Draft $draftId not found")
                    val now = System.currentTimeMillis()
                    val updated = existing.copy(
                        editorState = editorState,
                        updatedAtEpochMs = maxOf(now, existing.updatedAtEpochMs)
                    )
                    posterDraftDao.upsertDraft(updated.toEntity(isActive = true))
                    updated
                }
            }
        }
    }

    override suspend fun startNewDraft(defaultLanguage: String): Result<PosterDraft> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    posterDraftDao.deactivateActiveDrafts()
                    val now = System.currentTimeMillis()
                    PosterDraft(
                        language = defaultLanguage,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                }
            }
        }
    }

    override suspend fun clearDraft(draftId: String): Result<Unit> {
        return writeMutex.withLock {
            runOnIo {
                runCatching {
                    posterDraftDao.deleteDraftById(draftId)
                }
            }
        }
    }

    private fun PosterDraftEntity.toDomain(): PosterDraft {
        return PosterDraft(
            id = id,
            verseText = verseText,
            reference = reference,
            language = language,
            reflection = reflection,
            signature = signature,
            selectedBackgroundId = selectedBackgroundId,
            selectedBackgroundType = BackgroundSourceType.fromStoredValue(selectedBackgroundType),
            editorState = PosterEditorStateCodec.decodeOrDefault(editorStateJson),
            createdAtEpochMs = createdAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs
        )
    }

    private fun PosterDraft.toEntity(isActive: Boolean): PosterDraftEntity {
        return PosterDraftEntity(
            id = id,
            verseText = verseText,
            reference = reference,
            language = language,
            reflection = reflection,
            signature = signature,
            createdAtEpochMs = createdAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs,
            isActive = isActive,
            selectedBackgroundId = selectedBackgroundId,
            selectedBackgroundType = selectedBackgroundType?.name,
            editorStateJson = PosterEditorStateCodec.encode(editorState)
        )
    }
}
