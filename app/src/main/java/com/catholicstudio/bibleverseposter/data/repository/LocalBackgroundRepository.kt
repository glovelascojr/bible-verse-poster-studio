package com.catholicstudio.bibleverseposter.data.repository

import android.net.Uri
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.db.ImportedBackgroundDao
import com.catholicstudio.bibleverseposter.data.local.db.ImportedBackgroundEntity
import com.catholicstudio.bibleverseposter.data.local.db.PosterDao
import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftDao
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundUsageCheck
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class LocalBackgroundRepository(
    private val importedBackgroundDao: ImportedBackgroundDao,
    private val posterDraftDao: PosterDraftDao,
    private val posterDao: PosterDao,
    private val storageManager: ImportedBackgroundStorageManager,
    private val ioDispatcher: CoroutineDispatcher? = null
) : BackgroundRepository {

    private suspend inline fun <T> runOnIo(crossinline block: suspend () -> T): T {
        val dispatcher = ioDispatcher
        return if (dispatcher != null) {
            withContext(dispatcher) { block() }
        } else {
            block()
        }
    }

    override fun getBuiltInBackgrounds(): List<BuiltInBackgroundDesign> {
        return BuiltInBackgroundCatalog.all
    }

    override fun observeImportedBackgrounds(): Flow<List<ImportedBackground>> {
        return importedBackgroundDao.observeAllImportedBackgrounds()
            .map { list -> list.map { it.toDomain() } }
            .catch { emit(emptyList()) }
    }

    override suspend fun findBackgroundById(id: String?): PosterBackgroundItem? {
        if (id.isNullOrBlank()) return null
        BuiltInBackgroundCatalog.findById(id)?.let {
            return PosterBackgroundItem.BuiltIn(it)
        }
        return runOnIo {
            runCatching {
                importedBackgroundDao.getImportedBackgroundById(id)?.toDomain()?.let {
                    PosterBackgroundItem.Imported(it)
                }
            }.getOrNull()
        }
    }

    override suspend fun importFromGalleryUri(
        uri: Uri,
        suggestedName: String?
    ): Result<ImportedBackground> = withContext(ioDispatcher ?: Dispatchers.IO) {
        runCatching {
            val imported = storageManager.importFromUri(uri, suggestedName)
            importedBackgroundDao.upsertImportedBackground(imported.toEntity())
            imported
        }
    }

    override suspend fun renameImportedBackground(id: String, newName: String): Result<Unit> {
        return runOnIo {
            runCatching {
                val trimmed = newName.trim()
                require(trimmed.isNotEmpty()) { "Background name cannot be empty." }
                importedBackgroundDao.renameImportedBackground(id, trimmed)
            }
        }
    }

    override suspend fun checkImportedBackgroundUsage(id: String): Result<BackgroundUsageCheck> {
        return runOnIo {
            runCatching {
                val draftCount = posterDraftDao.countDraftsReferencingBackground(id)
                val posterCount = posterDao.countPostersReferencingBackground(id)
                BackgroundUsageCheck(
                    draftCount = draftCount,
                    savedPosterCount = posterCount
                )
            }
        }
    }

    override suspend fun deleteImportedBackground(id: String): Result<Unit> =
        withContext(ioDispatcher ?: Dispatchers.IO) {
            runCatching {
                val existing = importedBackgroundDao.getImportedBackgroundById(id)
                posterDraftDao.clearBackgroundFromDrafts(id)
                importedBackgroundDao.deleteImportedBackgroundById(id)
                if (existing != null) {
                    storageManager.deleteStoredFiles(
                        filePath = existing.filePath,
                        thumbnailPath = existing.thumbnailPath
                    )
                }
            }
        }

    private fun ImportedBackgroundEntity.toDomain(): ImportedBackground {
        return ImportedBackground(
            id = id,
            displayName = displayName,
            filePath = filePath,
            thumbnailPath = thumbnailPath,
            widthPx = widthPx,
            heightPx = heightPx,
            fileFormat = fileFormat,
            importedAtEpochMs = importedAtEpochMs,
            attribution = attribution,
            licenseInfo = licenseInfo
        )
    }

    private fun ImportedBackground.toEntity(): ImportedBackgroundEntity {
        return ImportedBackgroundEntity(
            id = id,
            displayName = displayName,
            category = "IMPORTED",
            filePath = filePath,
            thumbnailPath = thumbnailPath,
            widthPx = widthPx,
            heightPx = heightPx,
            fileFormat = fileFormat,
            importedAtEpochMs = importedAtEpochMs,
            attribution = attribution,
            licenseInfo = licenseInfo
        )
    }
}
