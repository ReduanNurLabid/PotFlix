package com.potflix.presentation.watchlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.potflix.data.repository.WatchlistRepository
import com.potflix.data.local.entity.toMovie
import com.potflix.domain.model.Movie
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Which My List tab another screen asked to open (e.g. "Downloads" after starting a download). */
object LibraryNav {
    @Volatile var requestedTab: Int? = null
    const val TAB_SAVED = 0
    const val TAB_DOWNLOADS = 1
}

@HiltViewModel
class WatchlistViewModel @Inject constructor(
    private val watchlistRepository: WatchlistRepository
) : ViewModel() {

    val watchlist = watchlistRepository.getWatchlist().map { entities ->
        entities.sortedByDescending { it.timestamp }.map { it.toMovie() }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun remove(movie: Movie) {
        viewModelScope.launch { watchlistRepository.removeByUrl(movie.url) }
    }
}
