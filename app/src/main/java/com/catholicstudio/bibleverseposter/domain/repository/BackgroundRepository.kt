package com.catholicstudio.bibleverseposter.domain.repository

import android.net.Uri
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import kotlinx.coroutines.flow.Flow

data class BackgroundUsageCheck(
    val draftCount: Int,
    val savedPosterCount: Int
) {
    val isReferenced: Boolean get() = draftCount > 0 || savedPosterCount > 0
}

interface BackgroundRepository {
    fun getBuiltInBackgrounds(): List<BuiltInBackgroundDesign>
    fun observeImportedBackgrounds(): Flow<List<ImportedBackground>>
    suspend fun findBackgroundById(id: String?): PosterBackgroundItem?
    suspend fun importFromGalleryUri(uri: Uri, suggestedName: String? = null): Result<ImportedBackground>
    suspend fun renameImportedBackground(id: String, newName: String): Result<Unit>
    suspend fun checkImportedBackgroundUsage(id: String): Result<BackgroundUsageCheck>
    suspend fun deleteImportedBackground(id: String): Result<Unit>
}
