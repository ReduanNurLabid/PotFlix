package com.potflix.domain.model

data class Movie(
    val title: String,
    val url: String,
    val year: Int? = null,
    val quality: String? = null,
    val type: String, // "movie" or "tv"
    val poster: String? = null,
    val backdrop: String? = null,
    val overview: String? = null,
    val rating: Double? = null,
    val releaseDate: String? = null,
    val trailerKey: String? = null,
    val genreIds: List<Int>? = null,
    val genres: List<String>? = null,
    val cast: List<String>? = null,
    val language: String? = null,
    val runtime: Int? = null,
    val categoryId: String? = null,
    val tmdbId: Int? = null,
    val videos: List<VideoSource>? = null,
    val playbackPosition: Long? = null,
    val duration: Long? = null,
    val lastPlayedStreamUrl: String? = null,
    val isWatched: Boolean = false,
    /** When this history entry was last watched (ms). Synced as "timestamp" so the newer of the
     *  phone's and the PC's copy wins. Null for entries saved before 3.2. */
    val updatedAt: Long? = null,
    /** Director(s) for movies, creator(s) for series (from TMDB). */
    val director: String? = null,
    /** TMDB recommendations + similar titles, used to build "More like this". */
    val similarTmdbIds: List<Int>? = null,
    /** TMDB title logo artwork (shown instead of plain title text). */
    val logoUrl: String? = null,
    /** Age rating (US): PG-13, R, TV-MA ... */
    val certification: String? = null,
    /** How many TMDB users rated it (context for the score). */
    val voteCount: Int? = null,
    /** Director(s)/creator(s) first, then cast, with photos. */
    val people: List<Person>? = null
)

/** Someone in the credits, as shown on the details page. */
data class Person(
    val name: String,
    val role: String?,      // character, or "Director" / "Creator"
    val photo: String?
)

data class VideoSource(
    val quality: String,
    val url: String
)
