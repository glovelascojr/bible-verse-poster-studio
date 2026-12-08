package com.catholicstudio.bibleverseposter.ui.screens.library

import com.catholicstudio.bibleverseposter.domain.model.PosterDraftSummary
import com.catholicstudio.bibleverseposter.domain.model.PosterSortOption

data class MyPostersUiState(
    val totalPosterCount: Int = 0,
    val searchQuery: String = "",
    val favoritesOnly: Boolean = false,
    val sortOption: PosterSortOption = PosterSortOption.RECENTLY_MODIFIED,
    val visiblePosters: List<PosterDraftSummary> = emptyList(),
    val renameTarget: PosterDraftSummary? = null,
    val renameInputText: String = "",
    val renameError: String? = null,
    val deleteTarget: PosterDraftSummary? = null,
    val feedbackMessage: String? = null
)
