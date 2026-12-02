package com.potflix.data.remote

import retrofit2.http.GET
import retrofit2.http.Query

interface TmdbApi {
    @GET("3/search/multi")
    suspend fun searchMulti(
        @Query("query") query: String,
        @Query("language") language: String = "en-US",
        @Query("page") page: Int = 1
    ): TmdbSearchResponse

    @GET("3/search/movie")
    suspend fun searchMovie(
        @Query("query") query: String,
        @Query("primary_release_year") year: Int? = null,
        @Query("language") language: String = "en-US",
        @Query("page") page: Int = 1
    ): TmdbSearchResponse

    @GET("3/search/tv")
    suspend fun searchTv(
        @Query("query") query: String,
        @Query("first_air_date_year") year: Int? = null,
        @Query("language") language: String = "en-US",
        @Query("page") page: Int = 1
    ): TmdbSearchResponse
    
    @GET("3/trending/all/week")
    suspend fun getTrending(
        @Query("language") language: String = "en-US",
        @Query("page") page: Int = 1
    ): TmdbSearchResponse

    @GET("3/movie/popular")
    suspend fun getPopularMovies(
        @Query("language") language: String = "en-US",
        @Query("page") page: Int = 1
    ): TmdbSearchResponse

    @GET("3/movie/now_playing")
    suspend fun getNowPlayingMovies(
        @Query("language") language: String = "en-US",
        @Query("page") page: Int = 1
    ): TmdbSearchResponse

    /** Most popular movies in a genre (used for genre rows, matched against the library). */
    @GET("3/discover/movie")
    suspend fun discoverMovies(
        @Query("with_genres") genreId: Int,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("vote_count.gte") minVotes: Int = 50,
        @Query("page") page: Int = 1,
        @Query("language") language: String = "en-US"
    ): TmdbSearchResponse

    @GET("3/discover/tv")
    suspend fun discoverTv(
        @Query("with_genres") genreId: Int,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("vote_count.gte") minVotes: Int = 30,
        @Query("page") page: Int = 1,
        @Query("language") language: String = "en-US"
    ): TmdbSearchResponse

    @GET("3/tv/popular")
    suspend fun getPopularTv(
        @Query("language") language: String = "en-US",
        @Query("page") page: Int = 1
    ): TmdbSearchResponse

    @GET("3/tv/{tv_id}/season/{season_number}")
    suspend fun getTvSeason(
        @retrofit2.http.Path("tv_id") tvId: Int,
        @retrofit2.http.Path("season_number") seasonNumber: Int,
        @Query("language") language: String = "en-US"
    ): TmdbSeasonResponse
    
    @GET("3/movie/{movie_id}")
    suspend fun getMovieDetail(
        @retrofit2.http.Path("movie_id") movieId: Int,
        @Query("append_to_response") appendToResponse: String = "credits,videos",
        @Query("language") language: String = "en-US"
    ): TmdbDetailDto
    
    @GET("3/tv/{tv_id}")
    suspend fun getTvDetail(
        @retrofit2.http.Path("tv_id") tvId: Int,
        @Query("append_to_response") appendToResponse: String = "credits,videos",
        @Query("language") language: String = "en-US"
    ): TmdbDetailDto

    @GET("3/search/person")
    suspend fun searchPerson(
        @Query("query") query: String,
        @Query("language") language: String = "en-US",
        @Query("page") page: Int = 1
    ): TmdbPersonSearchResponse

    @GET("3/person/{person_id}/combined_credits")
    suspend fun getPersonCombinedCredits(
        @retrofit2.http.Path("person_id") personId: Int,
        @Query("language") language: String = "en-US"
    ): TmdbPersonCreditsResponse
}

data class TmdbSearchResponse(
    val results: List<TmdbMovieDto>
)

data class TmdbMovieDto(
    val id: Int,
    val title: String?,
    val name: String?,
    val overview: String?,
    val poster_path: String?,
    val backdrop_path: String?,
    val vote_average: Double?,
    val release_date: String?,
    val first_air_date: String?,
    val media_type: String?,
    val genre_ids: List<Int>?,
    val original_language: String?
)

data class TmdbSeasonResponse(
    val _id: String?,
    val name: String?,
    val overview: String?,
    val season_number: Int,
    val episodes: List<TmdbEpisodeDto>
)

data class TmdbEpisodeDto(
    val id: Int,
    val name: String?,
    val overview: String?,
    val episode_number: Int,
    val still_path: String?
)

data class TmdbDetailDto(
    val id: Int? = null,
    val title: String? = null,
    val name: String? = null,
    val overview: String? = null,
    val poster_path: String? = null,
    val backdrop_path: String? = null,
    val release_date: String? = null,
    val first_air_date: String? = null,
    val genres: List<TmdbGenre>? = null,
    val original_language: String? = null,
    val runtime: Int? = null, // For movies
    val episode_run_time: List<Int>? = null, // For TV
    val credits: TmdbCredits? = null,
    val videos: TmdbVideosResponse? = null,
    val vote_average: Double? = null,
    val created_by: List<TmdbCreator>? = null, // TV
    val recommendations: TmdbSearchResponse? = null,
    val similar: TmdbSearchResponse? = null,
    val images: TmdbImages? = null,
    val vote_count: Int? = null,
    val release_dates: TmdbReleaseDates? = null, // movie age ratings
    val content_ratings: TmdbContentRatings? = null // TV age ratings
)

data class TmdbVideosResponse(
    val results: List<TmdbVideoDto>? = null
)

data class TmdbVideoDto(
    val id: String? = null,
    val key: String? = null,
    val name: String? = null,
    val site: String? = null,
    val type: String? = null,
    val official: Boolean? = null
)

data class TmdbGenre(
    val id: Int,
    val name: String
)

data class TmdbCredits(
    val cast: List<TmdbCast>?,
    val crew: List<TmdbCrew>? = null
)

data class TmdbCrew(
    val name: String,
    val job: String? = null,
    val profile_path: String? = null
)

data class TmdbCreator(
    val name: String,
    val profile_path: String? = null
)

data class TmdbReleaseDates(val results: List<TmdbCountryReleases>? = null)
data class TmdbCountryReleases(val iso_3166_1: String? = null, val release_dates: List<TmdbReleaseDate>? = null)
data class TmdbReleaseDate(val certification: String? = null)
data class TmdbContentRatings(val results: List<TmdbContentRating>? = null)
data class TmdbContentRating(val iso_3166_1: String? = null, val rating: String? = null)

data class TmdbImages(
    val logos: List<TmdbLogo>? = null
)

data class TmdbLogo(
    val file_path: String? = null,
    val iso_639_1: String? = null,
    val vote_average: Double? = null
) {
    companion object {
        /** Best title logo: English first, then language-neutral; highest rated. */
        fun best(logos: List<TmdbLogo>?): String? = logos.orEmpty()
            .filter { !it.file_path.isNullOrBlank() && (it.iso_639_1 == "en" || it.iso_639_1 == null) }
            .sortedWith(compareByDescending<TmdbLogo> { it.iso_639_1 == "en" }.thenByDescending { it.vote_average ?: 0.0 })
            .firstOrNull()?.file_path?.let { "https://image.tmdb.org/t/p/w500$it" }
    }
}

data class TmdbCast(
    val name: String,
    val character: String?,
    val order: Int,
    val profile_path: String? = null
)

data class TmdbPersonSearchResponse(
    val results: List<TmdbPersonDto> = emptyList()
)

data class TmdbPersonDto(
    val id: Int,
    val name: String,
    val known_for_department: String? = null,
    val profile_path: String? = null,
    val known_for: List<TmdbMovieDto> = emptyList()
)

data class TmdbPersonCreditsResponse(
    val cast: List<TmdbPersonCreditCastDto> = emptyList(),
    /** Directing / writing / creating credits (so searching a director finds their films) */
    val crew: List<TmdbPersonCreditCastDto> = emptyList()
)

data class TmdbPersonCreditCastDto(
    val id: Long,
    val title: String? = null,
    val name: String? = null,
    val release_date: String? = null,
    val first_air_date: String? = null,
    val media_type: String? = null,
    val job: String? = null
)

