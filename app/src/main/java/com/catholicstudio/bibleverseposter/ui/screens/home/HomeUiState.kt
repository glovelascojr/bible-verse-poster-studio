package com.catholicstudio.bibleverseposter.ui.screens.home

import com.catholicstudio.bibleverseposter.domain.model.PosterDraftSummary

data class HomeUiState(
    val savedPosterCount: Int = 0,
    val recentPosters: List<PosterDraftSummary> = emptyList(),
    val builtInThemeCategories: Int = 6
)
