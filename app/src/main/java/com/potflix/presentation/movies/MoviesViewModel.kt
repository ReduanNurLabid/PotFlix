package com.potflix.presentation.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.potflix.domain.model.Category
import com.potflix.domain.model.Movie
import com.potflix.domain.repository.MovieRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import javax.inject.Inject
import com.potflix.data.repository.WatchlistRepository
import com.potflix.data.local.entity.toLocalMovieEntity

@HiltViewModel
class MoviesViewModel @Inject constructor(
    private val repository: MovieRepository,
    private val watchlistRepository: WatchlistRepository
) : ViewModel() {

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories = _categories.asStateFlow()

    private val _trendingMovies = MutableStateFlow<List<Movie>>(emptyList())
    val trendingMovies = _trendingMovies.asStateFlow()

    private val _categoryMovies = MutableStateFlow<Map<String, List<Movie>>>(emptyMap())
    val categoryMovies = _categoryMovies.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()

    private val _isHeroInWatchlist = MutableStateFlow(false)
    val isHeroInWatchlist = _isHeroInWatchlist.asStateFlow()

    /** Watchlist URLs, so every slide of the trending slideshow shows its own My List state. */
    val watchlistUrls = watchlistRepository.getWatchlist()
        .map { list -> list.map { it.url }.toSet() }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), emptySet())

    fun toggleWatchlist(movie: com.potflix.domain.model.Movie) {
        viewModelScope.launch {
            val entity = movie.toLocalMovieEntity()
            if (movie.url in watchlistUrls.value) watchlistRepository.removeFromWatchlist(entity)
            else watchlistRepository.addToWatchlist(entity)
        }
    }

    fun toggleHeroWatchlist() {
        val heroMovie = _trendingMovies.value.firstOrNull() ?: return
        viewModelScope.launch {
            val entity = heroMovie.toLocalMovieEntity()
            if (_isHeroInWatchlist.value) {
                watchlistRepository.removeFromWatchlist(entity)
            } else {
                watchlistRepository.addToWatchlist(entity)
            }
        }
    }

    /** TMDB genre id to (row title, emoji). Rows come from TMDB's popular titles per genre. */
    private val genreRows = listOf(
        28 to ("Action" to "💥"), 878 to ("Sci-Fi" to "🚀"), 35 to ("Comedy" to "😂"),
        53 to ("Thriller" to "🔪"), 27 to ("Horror" to "👻"), 10749 to ("Romance" to "❤️"),
        12 to ("Adventure" to "🗺️"), 80 to ("Crime" to "🕵️"), 10751 to ("Family" to "👨‍👩‍👧"),
        14 to ("Fantasy" to "🐉"), 18 to ("Drama" to "🎭"), 9648 to ("Mystery" to "🔍")
    )

    private var loadDataJob: kotlinx.coroutines.Job? = null
    private var heroWatchlistJob: kotlinx.coroutines.Job? = null

    init {
        loadData()
    }

    fun refresh() {
        loadData()
    }

    private fun loadData() {
        loadDataJob?.cancel()
        loadDataJob = viewModelScope.launch {
            _isLoading.value = true
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val trendingRes = repository.getTrendingSuggestions("movie")
                    val top10 = trendingRes.getOrDefault(emptyList()).take(10)
                    _trendingMovies.value = top10

                    val hero = top10.firstOrNull()
                    if (hero != null) {
                        heroWatchlistJob?.cancel()
                        heroWatchlistJob = viewModelScope.launch {
                            watchlistRepository.isInWatchlist(hero.url).collectLatest { inWatchlist ->
                                _isHeroInWatchlist.value = inWatchlist
                            }
                        }
                        if (hero.backdrop == null || hero.poster == null) {
                            repository.getMovieDetails(hero).onSuccess { detailedHero ->
                                val currentList = _trendingMovies.value.toMutableList()
                                if (currentList.isNotEmpty()) {
                                    currentList[0] = detailedHero
                                    _trendingMovies.value = currentList
                                }
                            }
                        }
                    }

                    repository.getCategories().onSuccess { dbCategories ->
                        val dynamicCategories = mutableListOf<Category>()
                        val dynamicCategoryMovies = mutableMapOf<String, List<Movie>>()
                        
                        val movieCategories = dbCategories.filter { 
                            !it.id.contains("tvshows") && !it.id.contains("Series", ignoreCase = true) 
                        }
                        val selectedCategories = movieCategories.sortedBy { it.name }
                        
                        selectedCategories.forEach { category ->
                            repository.getLatestMovies(category.id).onSuccess { moviesInCat ->
                                if (moviesInCat.isNotEmpty()) {
                                    dynamicCategories.add(category)
                                    dynamicCategoryMovies[category.id] = moviesInCat.take(15)
                                }
                            }
                        }
                        _categories.value = dynamicCategories
                        _categoryMovies.value = dynamicCategoryMovies
                    }

                    // Genre rows (in parallel); placed before the source/language rows.
                    val genreResults = kotlinx.coroutines.coroutineScope {
                        genreRows.map { (id, info) ->
                            async {
                                val titles = repository.getTmdbGenreTitles("movie", id, 20).getOrDefault(emptyList())
                                Triple(id, info, titles)
                            }
                        }.awaitAll()
                    }.filter { it.third.size >= 4 }.let { rows ->
                        // Popular titles belong to several genres. Show titles not already visible
                        // higher up (trending + earlier rows) first, so rows don't all start alike.
                        val shown = _trendingMovies.value.map { it.url }.toMutableSet()
                        rows.map { (id, info, titles) ->
                            val ordered = titles.filter { it.url !in shown } + titles.filter { it.url in shown }
                            ordered.take(6).forEach { shown += it.url }
                            Triple(id, info, ordered)
                        }
                    }
                    if (genreResults.isNotEmpty()) {
                        val genreCats = genreResults.map { (id, info, _) ->
                            Category(id = "tmdbgenre:$id", name = info.first, type = "movies", url = "", icon = info.second)
                        }
                        val sourceCats = _categories.value.filterNot { it.id.startsWith("tmdbgenre:") }
                        _categories.value = genreCats + sourceCats
                        _categoryMovies.value = _categoryMovies.value + genreResults.associate { (id, _, titles) -> "tmdbgenre:$id" to titles }
                    }
                }
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    android.util.Log.e("MoviesViewModel", "Error loading movies data", e)
                }
            } finally {
                kotlinx.coroutines.delay(500)
                _isLoading.value = false
            }
        }
    }
}
