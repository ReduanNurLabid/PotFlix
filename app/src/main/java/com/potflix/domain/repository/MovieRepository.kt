package com.potflix.domain.repository

import com.potflix.domain.model.*
import kotlinx.coroutines.flow.Flow

interface MovieRepository {
    suspend fun getCategories(): Result<List<Category>>
    suspend fun getLatestMovies(categoryId: String, limit: Int = 30): Result<List<Movie>>
    suspend fun searchMovies(query: String): Result<List<Movie>>
    suspend fun getMovieDetails(movie: Movie): Result<Movie>
    suspend fun getMoreLikeThis(movie: Movie, limit: Int = 20): Result<List<Movie>>
    suspend fun getLogoUrl(tmdbId: Int, type: String): String?
    suspend fun getSeriesEpisodes(url: String): Result<List<Season>>
    suspend fun getTrendingSuggestions(type: String): Result<List<Movie>>
    fun getTrendingSuggestionsFlow(type: String): Flow<List<Movie>>
    suspend fun getMovieStreamUrl(folderUrl: String): Result<String>
    suspend fun getTmdbSeasonDetails(tvId: Int, seasonNumber: Int): Result<com.potflix.data.remote.TmdbSeasonResponse>
    
    // Genre functions
    suspend fun getGenres(): Result<List<Genre>>
    suspend fun getMoviesByGenre(genreId: Long, type: String, limit: Int = 30): Result<List<Movie>>
    
    // History functions
    suspend fun addToWatchHistory(movie: Movie)
    suspend fun updateWatchProgress(movieUrl: String, streamUrl: String, position: Long, duration: Long)
    suspend fun removeFromWatchHistory(movieUrl: String)

    /** Fixes history entries saved without a real title/poster and merges their duplicates. */
    suspend fun repairWatchHistory() {}

    /** Library titles in a TMDB genre (movie or tv), most popular first. */
    suspend fun getTmdbGenreTitles(type: String, tmdbGenreId: Int, limit: Int = 20): Result<List<com.potflix.domain.model.Movie>> =
        Result.success(emptyList())

    /** Adds cloud history entries missing on this device; returns how many were added. */
    suspend fun mergeCloudHistory(cloud: List<com.potflix.domain.model.Movie>): Int = 0
    fun getWatchHistoryFlow(): Flow<List<Movie>>

    // TMDB metadata editing & corrections
    suspend fun searchTmdb(query: String, type: String): Result<List<com.potflix.data.remote.TmdbMovieDto>>
    suspend fun getTmdbDetail(tmdbId: Int, type: String): Result<com.potflix.data.remote.TmdbDetailDto>
    suspend fun updateMovieTmdbMatch(
        originalMovie: Movie,
        newTmdbId: Long,
        type: String,
        newTitle: String,
        newOverview: String?,
        newPoster: String?,
        newBackdrop: String?,
        newRating: Double?,
        newYear: Int? = null
    ): Result<Movie>

    // TheIntroDB integration for Skip Intro / Outro
    suspend fun getIntroTimestamps(
        tmdbId: Long?,
        imdbId: String? = null,
        tvdbId: Long? = null,
        season: Int? = null,
        episode: Int? = null,
        durationMs: Long? = null
    ): Result<com.potflix.data.remote.dto.TheIntroDbResponse>
}
