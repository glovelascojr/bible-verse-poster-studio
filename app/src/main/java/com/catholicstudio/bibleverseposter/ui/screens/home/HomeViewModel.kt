package com.catholicstudio.bibleverseposter.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.domain.model.BackgroundCategory
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(
    posterRepository: PosterRepository
) : ViewModel() {

    val uiState: StateFlow<HomeUiState> = combine(
        posterRepository.observePosterCount(),
        posterRepository.observeRecentPosters()
    ) { count, posters ->
        HomeUiState(
            savedPosterCount = count,
            recentPosters = posters.take(4),
            builtInThemeCategories = BackgroundCategory.entries.size
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState()
    )

    class Factory(
        private val posterRepository: PosterRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(posterRepository) as T
        }
    }
}
