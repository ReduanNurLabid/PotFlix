package com.potflix.data.repository

import com.potflix.data.local.dao.MovieDao
import com.potflix.data.remote.CircleApi
import com.potflix.data.remote.PotFlixApi
import com.potflix.data.remote.PotFlixScraper

import com.potflix.domain.model.Category
import com.potflix.domain.model.Movie
import com.potflix.domain.model.Genre
import com.potflix.domain.model.Season
import com.potflix.domain.model.Episode
import com.potflix.domain.repository.MovieRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import com.potflix.util.TitleCleaner
import javax.inject.Inject
import javax.inject.Singleton

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.potflix.data.remote.TmdbApi

@Singleton
class MovieRepositoryImpl @Inject constructor(
    private val movieDao: MovieDao,
    private val api: PotFlixApi,
    private val tmdbApi: TmdbApi,
    private val theIntroDbApi: com.potflix.data.remote.TheIntroDbApi,
    private val serverPreferences: com.potflix.data.local.preferences.ServerPreferences,
    private val aListScraper: com.potflix.data.remote.AListScraper,
    private val firebaseSyncManager: com.potflix.data.remote.FirebaseSyncManager,
    @ApplicationContext private val context: Context
) : MovieRepository {

    private val prefs = context.getSharedPreferences("continue_watching_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val _watchHistory = MutableStateFlow<List<Movie>>(loadWatchHistory())

    private fun loadWatchHistory(): List<Movie> {
        val json = prefs.getString("history", null) ?: return emptyList()
        val type = object : TypeToken<List<Movie>>() {}.type
        return try {
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    override suspend fun getCategories(): Result<List<Category>> {
        return try {
            val distinctNames = movieDao.getDistinctCategories()
            
            // Format "movies-english" into "Movies English"
            val dynamicCategories = distinctNames.map { rawName ->
                val formattedTitle = rawName.split("-").joinToString(" ") { word -> 
                    word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.getDefault()) else it.toString() }
                }
                
                // Try to assign a relevant emoji
                val emoji = when {
                    rawName.contains("animation", ignoreCase = true) -> "🧸"
                    rawName.contains("hindi", ignoreCase = true) -> "🎭"
                    rawName.contains("korean", ignoreCase = true) -> "🇰🇷"
                    rawName.contains("bangla", ignoreCase = true) -> "🐯"
                    rawName.contains("foreign", ignoreCase = true) -> "🌍"
                    rawName.contains("tv", ignoreCase = true) -> "📺"
                    else -> "🎬"
                }

                val isTv = rawName.contains("tv", ignoreCase = true) || rawName.contains("series", ignoreCase = true)
                Category(
                    id = rawName,
                    name = formattedTitle,
                    type = if (isTv) "tv" else "movies",
                    url = "", 
                    icon = emoji
                )
            }
            
            // IMDb Top 250 is a flag, not a category, so it never shows up in the distinct list.
            val imdbRow = if (movieDao.getImdbTop250Count() > 0) {
                listOf(Category(id = "IMDB Top 250", name = "IMDb Top 250", type = "movies", url = "", icon = "🏆"))
            } else emptyList()

            Result.success(imdbRow + dynamicCategories)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getLatestMovies(categoryId: String, limit: Int): Result<List<Movie>> {
        return try {
            val moviesWithDetails = if (categoryId == "IMDB Top 250") {
                movieDao.getImdbTop250Movies(limit)
            } else {
                movieDao.getRandomMoviesByCategory(categoryId, limit)
            }
            val activeServer = serverPreferences.activeServer.value
            Result.success(moviesWithDetails.map { it.toDomainModel(activeServer) })
        } catch (e: Exception) {
            android.util.Log.e("MovieRepositoryImpl", "Error getting latest movies", e)
            Result.failure(e)
        }
    }

    override suspend fun searchMovies(query: String): Result<List<Movie>> {
        return try {
            val trimmed = query.trim()
            if (trimmed.isBlank()) return Result.success(emptyList())

            val localResults = movieDao.searchMovies(trimmed).toMutableList()
            val activeServer = serverPreferences.activeServer.value

            // If local title/overview search already found plenty of matches,
            // return immediately without blocking on external TMDB network calls!
            // Only query TMDB person if local search found few/no results (< 10)
            if (trimmed.length >= 3 && localResults.size < 10) {
                try {
                    // Single fast network call using pre-packaged known_for (0 extra network calls!)
                    val personResponse = tmdbApi.searchPerson(trimmed)
                    val matchedPerson = personResponse.results.firstOrNull {
                        it.name.contains(trimmed, ignoreCase = true) || trimmed.contains(it.name, ignoreCase = true)
                    } ?: personResponse.results.firstOrNull()

                    if (matchedPerson != null) {
                        val creditTmdbIds = mutableListOf<Long>()
                        val creditTitles = mutableListOf<String>()

                        matchedPerson.known_for.forEach { kf ->
                            creditTmdbIds.add(kf.id.toLong())
                            val title = kf.title ?: kf.name
                            if (!title.isNullOrBlank()) {
                                creditTitles.add(title)
                            }
                        }
                        // Full filmography: everything they acted in, plus what they directed,
                        // wrote or created (known_for only lists ~3 titles and no directing)
                        try {
                            val credits = tmdbApi.getPersonCombinedCredits(matchedPerson.id)
                            val crewJobs = setOf("director", "writer", "screenplay", "creator", "novel", "story")
                            (credits.cast + credits.crew.filter { (it.job ?: "").lowercase() in crewJobs })
                                .forEach { c -> creditTmdbIds.add(c.id) }
                        } catch (e: Exception) { /* known_for is still used */ }

                        val distinctIds = creditTmdbIds.distinct()
                        if (distinctIds.isNotEmpty()) {
                            val castMatchesById = movieDao.getAllByTmdbIds(distinctIds)
                            localResults.addAll(castMatchesById)
                        }

                        val distinctTitles = creditTitles.distinct()
                        if (distinctTitles.isNotEmpty()) {
                            val castMatchesByTitle = movieDao.getMoviesByTitles(distinctTitles)
                            localResults.addAll(castMatchesByTitle)
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.w("MovieRepositoryImpl", "Person/Cast search skipped or timed out", e)
                }
            }

            // Deduplicate results by local movie ID
            val distinctResults = localResults.distinctBy { it.movie.id }
            Result.success(distinctResults.map { it.toDomainModel(activeServer) })
        } catch (e: Exception) {
            android.util.Log.e("MovieRepositoryImpl", "Error searching movies", e)
            Result.failure(e)
        }
    }

    override suspend fun getMovieDetails(movie: Movie): Result<Movie> {
        var currentMovie = movie
        try {
            // Find THIS title in the library: by its link first. A title-only lookup mixed up
            // same-named movies (Street Fighter 2026 got the 1994 film's year and info), so a
            // title match only counts when the years agree.
            val sameYear = { db: com.potflix.data.local.entity.MovieWithDetails? ->
                val a = db?.movie?.year?.take(4)?.toIntOrNull()
                val b = movie.year?.takeIf { it > 0 }
                db != null && (a == null || b == null || kotlin.math.abs(a - b) <= 1)
            }
            val dbMovie = movieDao.getMovieByVideoUrl(movie.url)
                ?: movieDao.getMovieByTitle(movie.title)?.takeIf { sameYear(it) }
                ?: movieDao.getMovieByUrlOrTitle(movie.url, movie.title)?.takeIf { sameYear(it) }
            if (dbMovie != null) {
                val activeServer = serverPreferences.activeServer.value
                val domain = dbMovie.toDomainModel(activeServer)
                currentMovie = currentMovie.copy(
                    title = if (domain.title.isNotBlank()) domain.title else currentMovie.title,
                    tmdbId = domain.tmdbId ?: currentMovie.tmdbId,
                    poster = domain.poster ?: currentMovie.poster,
                    backdrop = domain.backdrop ?: currentMovie.backdrop,
                    overview = domain.overview ?: currentMovie.overview,
                    rating = domain.rating ?: currentMovie.rating,
                    year = if ((domain.year ?: 0) > 0) domain.year else currentMovie.year
                )
            }
        } catch (e: Exception) {
            android.util.Log.w("MovieRepositoryImpl", "Could not check local DB for updated movie details", e)
        }

        var tmdbId = currentMovie.tmdbId
        if (tmdbId == null) {
            try {
                // Auto-resolve TMDB ID if not present in Room
                val cleanTitle = currentMovie.title
                    .replace(Regex("""\b(19\d\d|20\d\d)\b.*"""), "")
                    .replace(Regex("""\b(480p|720p|1080p|2160p|4k|bluray|web-dl|x264|x265|hevc)\b.*""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""[._\-]"""), " ")
                    .trim()
                
                if (cleanTitle.isNotBlank()) {
                    // Use the year: "Street Fighter" (1994) must not become Street Fighter (2026).
                    val localYear = currentMovie.year?.takeIf { it > 1900 }
                    suspend fun search(year: Int?) = if (currentMovie.type == "tv") api.searchTv(query = cleanTitle, year = year?.toString())
                        else api.searchMovie(query = cleanTitle, year = year?.toString())
                    val results = (if (localYear != null) search(localYear).results.ifEmpty { search(null).results } else search(null).results)
                    val yearOf = { r: com.potflix.data.remote.dto.TmdbMovieDto -> (r.releaseDate ?: r.firstAirDate)?.take(4)?.toIntOrNull() }
                    val today = java.time.LocalDate.now().toString()
                    val released = results.filter { r -> (r.releaseDate ?: r.firstAirDate).let { it.isNullOrBlank() || it <= today } }
                    val norm = { s: String? -> (s ?: "").lowercase().replace(Regex("[^a-z0-9]"), "") }
                    val match = if (localYear != null) {
                        released.firstOrNull { r -> yearOf(r)?.let { kotlin.math.abs(it - localYear) <= 1 } == true }
                    } else {
                        // No year: prefer an exact title match among released titles, never an unreleased one
                        released.firstOrNull { norm(it.title ?: it.name) == norm(cleanTitle) } ?: released.firstOrNull()
                    }
                    if (match != null) {
                        tmdbId = match.id
                        currentMovie = currentMovie.copy(
                            tmdbId = match.id,
                            poster = currentMovie.poster ?: match.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                            backdrop = currentMovie.backdrop ?: match.backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" },
                            overview = currentMovie.overview ?: match.overview,
                            rating = currentMovie.rating ?: match.voteAverage
                        )
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("MovieRepositoryImpl", "Auto-search TMDB failed for ${currentMovie.title}", e)
            }
        }

        if (tmdbId == null) return Result.success(currentMovie)
        
        return try {
            val tmdbDetails = if (currentMovie.type == "tv") {
                api.getTvDetail(tmdbId, appendToResponse = "credits,videos,recommendations,similar,images,release_dates,content_ratings")
            } else {
                api.getMovieDetail(tmdbId, appendToResponse = "credits,videos,recommendations,similar,images,release_dates,content_ratings")
            }
            
            var trailerKey: String? = tmdbDetails.videos?.results?.firstOrNull { 
                it.site.equals("YouTube", ignoreCase = true) && it.type.equals("Trailer", ignoreCase = true) 
            }?.key ?: tmdbDetails.videos?.results?.firstOrNull {
                it.site.equals("YouTube", ignoreCase = true) && (it.type.equals("Teaser", ignoreCase = true) || it.type.equals("Clip", ignoreCase = true))
            }?.key ?: tmdbDetails.videos?.results?.firstOrNull {
                it.site.equals("YouTube", ignoreCase = true)
            }?.key

            if (trailerKey == null) {
                try {
                    val directVideos = if (currentMovie.type == "tv") {
                        api.getTvVideos(tmdbId)
                    } else {
                        api.getMovieVideos(tmdbId)
                    }
                    trailerKey = directVideos.results.firstOrNull {
                        it.site.equals("YouTube", ignoreCase = true) && it.type.equals("Trailer", ignoreCase = true)
                    }?.key ?: directVideos.results.firstOrNull {
                        it.site.equals("YouTube", ignoreCase = true)
                    }?.key
                } catch (e: Exception) {
                    android.util.Log.w("MovieRepositoryImpl", "Direct videos query failed for tmdbId $tmdbId", e)
                }
            }

            val updatedMovie = currentMovie.copy(
                tmdbId = tmdbId,
                runtime = tmdbDetails.runtime ?: tmdbDetails.episode_run_time?.firstOrNull(),
                language = tmdbDetails.original_language ?: currentMovie.language,
                cast = tmdbDetails.credits?.cast?.map { it.name }?.take(10),
                rating = tmdbDetails.vote_average ?: currentMovie.rating,
                backdrop = currentMovie.backdrop ?: tmdbDetails.backdrop_path?.let { "https://image.tmdb.org/t/p/w1280$it" },
                poster = currentMovie.poster ?: tmdbDetails.poster_path?.let { "https://image.tmdb.org/t/p/w500$it" },
                overview = if (!currentMovie.overview.isNullOrBlank()) currentMovie.overview else tmdbDetails.overview,
                trailerKey = trailerKey ?: currentMovie.trailerKey,
                director = (if (currentMovie.type == "tv") tmdbDetails.created_by?.map { it.name }
                    else tmdbDetails.credits?.crew?.filter { it.job.equals("Director", true) }?.map { it.name })
                    ?.distinct()?.take(2)?.joinToString(", ")?.takeIf { it.isNotBlank() },
                similarTmdbIds = (tmdbDetails.recommendations?.results.orEmpty() + tmdbDetails.similar?.results.orEmpty())
                    .map { it.id }.distinct().filter { it != tmdbId },
                logoUrl = com.potflix.data.remote.TmdbLogo.best(tmdbDetails.images?.logos) ?: currentMovie.logoUrl,
                genres = tmdbDetails.genres?.map { it.name }?.takeIf { it.isNotEmpty() } ?: currentMovie.genres,
                people = run {
                    val img = { p: String? -> p?.let { "https://image.tmdb.org/t/p/w185$it" } }
                    val makers = if (currentMovie.type == "tv")
                        tmdbDetails.created_by.orEmpty().map { com.potflix.domain.model.Person(it.name, "Creator", img(it.profile_path)) }
                    else
                        tmdbDetails.credits?.crew.orEmpty().filter { it.job.equals("Director", true) }
                            .distinctBy { it.name }.map { com.potflix.domain.model.Person(it.name, "Director", img(it.profile_path)) }
                    val actors = tmdbDetails.credits?.cast.orEmpty().sortedBy { it.order }.take(15)
                        .map { com.potflix.domain.model.Person(it.name, it.character?.takeIf { c -> c.isNotBlank() }, img(it.profile_path)) }
                    (makers.take(2) + actors).takeIf { it.isNotEmpty() }
                },
                voteCount = tmdbDetails.vote_count,
                certification = if (currentMovie.type == "tv")
                    tmdbDetails.content_ratings?.results?.let { r -> (r.firstOrNull { it.iso_3166_1 == "US" } ?: r.firstOrNull())?.rating }
                else
                    tmdbDetails.release_dates?.results?.let { r ->
                        (r.firstOrNull { it.iso_3166_1 == "US" } ?: r.firstOrNull())?.release_dates
                            ?.firstOrNull { !it.certification.isNullOrBlank() }?.certification
                    }
            )
            similarCache[tmdbId] = (tmdbDetails.recommendations?.results.orEmpty() + tmdbDetails.similar?.results.orEmpty())
                .distinctBy { it.id }.filter { it.id != tmdbId }
            Result.success(updatedMovie)
        } catch (e: Exception) {
            android.util.Log.e("MovieRepositoryImpl", "Failed to fetch tmdb details", e)
            Result.success(currentMovie)
        }
    }

    // ===== Multiple sources per title =====
    // A title can carry videos from several servers (DhakaFlix, Nagordola, Circle). Try the
    // requested one first, then the others, and use the first that resolves and answers, so a
    // dead link or an unreachable server falls back silently instead of failing.

    /** Other videos of the same library title, best quality first. */
    private suspend fun alternativeSources(url: String, folderOnly: Boolean): List<String> = try {
        val movie = movieDao.getMovieByVideoUrl(url)
        val rank = { q: String? -> when (q?.lowercase()) { "4k", "2160p" -> 4; "1080p" -> 3; "720p" -> 2; "480p" -> 1; else -> 0 } }
        movie?.videos.orEmpty()
            .filter { it.url != url && (!folderOnly || it.quality.equals("Folder", true) || CircleApi.isCirclePost(it.url)) }
            .sortedByDescending { rank(it.quality) }
            .mapNotNull { it.url }
            .distinct()
    } catch (e: Exception) { emptyList() }

    /** True when the server answers for this file (any HTTP reply below 500). */
    private suspend fun answers(url: String): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "HEAD"
            conn.connectTimeout = 3500
            conn.readTimeout = 3500
            val code = conn.responseCode
            conn.disconnect()
            code in 200..399 || code == 405
        } catch (e: Exception) { false }
    }

    override suspend fun getSeriesEpisodes(url: String): Result<List<Season>> {
        var firstFailure: Result<List<Season>>? = null
        for (candidate in listOf(url) + alternativeSources(url, folderOnly = true)) {
            val result = if (CircleApi.isCirclePost(candidate)) {
                try {
                    Result.success(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CircleApi.seasons(candidate) })
                } catch (e: Exception) { Result.failure(e) }
            } else getSeriesEpisodesFrom(candidate)
            val seasons = result.getOrNull()
            val firstEpisode = seasons?.firstOrNull()?.episodes?.firstOrNull()?.url
            if (!seasons.isNullOrEmpty() && (firstEpisode == null || answers(firstEpisode))) return result
            if (firstFailure == null) firstFailure = result
        }
        return firstFailure ?: Result.failure(Exception("No episodes found"))
    }

    override suspend fun getMovieStreamUrl(folderUrl: String): Result<String> {
        var firstResult: Result<String>? = null
        for (candidate in listOf(folderUrl) + alternativeSources(folderUrl, folderOnly = false)) {
            val result = if (CircleApi.isCirclePost(candidate)) {
                try {
                    val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CircleApi.movieFile(candidate) }
                    if (file != null) Result.success(file) else Result.failure(Exception("No file in Circle post"))
                } catch (e: Exception) { Result.failure(e) }
            } else resolveMovieStreamFrom(candidate)
            val stream = result.getOrNull()
            if (stream != null && answers(stream)) return result
            if (firstResult == null) firstResult = result
        }
        return firstResult ?: Result.failure(Exception("No video stream found"))
    }

    private suspend fun getSeriesEpisodesFrom(url: String): Result<List<Season>> {
        return try {
            val activeServer = serverPreferences.activeServer.value
            val scraper = if (activeServer.type == com.potflix.data.local.preferences.ServerType.ALIST) aListScraper else PotFlixScraper
            
            val mappedUrl = if (activeServer.type == com.potflix.data.local.preferences.ServerType.ALIST) {
                com.potflix.util.ServerUrlMapper.mapUrl(url, activeServer)
            } else url

            var entries = scraper.scrapeDirectory(mappedUrl)
            if (entries.isEmpty() && isDhakaFlixUrl(mappedUrl)) {
                healDeadDhakaFlixFolder(mappedUrl)?.let { entries = scraper.scrapeDirectory(it) }
            }
            val seasonFolderRegex = Regex("""(?:season|s)[.\s_-]*(\d{1,2})""", RegexOption.IGNORE_CASE)
            val seasonFolders = entries.filter { it.isDirectory && seasonFolderRegex.containsMatchIn(it.name) }
                .sortedBy { seasonFolderRegex.find(it.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }

            val allEpisodes = mutableListOf<Episode>()

            if (seasonFolders.isNotEmpty()) {
                for (sf in seasonFolders) {
                    val sfSeasonNum = seasonFolderRegex.find(sf.name)?.groupValues?.get(1)?.toIntOrNull()
                        ?: Regex("\\d+").find(sf.name)?.value?.toIntOrNull() ?: 1
                    try {
                        val seasonEntries = scraper.scrapeDirectory(sf.url)
                        val videoEntries = seasonEntries.filter { it.isVideo }
                        for (e in videoEntries) {
                            val sMatch = Regex("""S(\d{1,2})[.\s_-]*E(\d{1,2})""", RegexOption.IGNORE_CASE).find(e.name)
                                ?: Regex("""(?:season|s)[.\s_-]*(\d{1,2})[.\s_-]*(?:episode|ep|e)[.\s_-]*(\d{1,2})""", RegexOption.IGNORE_CASE).find(e.name)
                            val epOnlyMatch = Regex("""(?:episode|ep|e)[.\s_-]*(\d{1,3})""", RegexOption.IGNORE_CASE).find(e.name)

                            val epSeason = sMatch?.groupValues?.get(1)?.toIntOrNull() ?: sfSeasonNum
                            val epNumber = sMatch?.groupValues?.get(2)?.toIntOrNull()
                                ?: epOnlyMatch?.groupValues?.get(1)?.toIntOrNull()

                            val resolvedEpisodeUrl = if (activeServer.type == com.potflix.data.local.preferences.ServerType.ALIST && e.url.contains(activeServer.baseUrl)) {
                                e.url.replace(activeServer.baseUrl, activeServer.baseUrl.trimEnd('/') + "/d/")
                            } else e.url

                            allEpisodes.add(Episode(
                                title = if (epNumber != null) "Episode $epNumber" else e.name,
                                url = resolvedEpisodeUrl,
                                season = epSeason,
                                number = epNumber
                            ))
                        }
                    } catch (e: Exception) { e.printStackTrace() }
                }
            } else {
                // No explicit "season" folders. Could be direct video files or multi-season pack folders (like S01-S04, Complete, etc.)
                val directVideos = entries.filter { it.isVideo }
                val videosToUse = if (directVideos.isNotEmpty()) directVideos else {
                    val subDirs = entries.filter { it.isDirectory }
                    val allVideos = mutableListOf<com.potflix.data.remote.ScrapedEntry>()
                    for (sub in subDirs) {
                        try {
                            val subEntries = scraper.scrapeDirectory(sub.url)
                            allVideos.addAll(subEntries.filter { it.isVideo })
                        } catch (e: Exception) {}
                    }
                    allVideos
                }

                for (e in videosToUse) {
                    val sMatch = Regex("""S(\d{1,2})[.\s_-]*E(\d{1,2})""", RegexOption.IGNORE_CASE).find(e.name)
                        ?: Regex("""(?:season|s)[.\s_-]*(\d{1,2})[.\s_-]*(?:episode|ep|e)[.\s_-]*(\d{1,2})""", RegexOption.IGNORE_CASE).find(e.name)
                    val epOnlyMatch = Regex("""(?:episode|ep|e)[.\s_-]*(\d{1,3})""", RegexOption.IGNORE_CASE).find(e.name)

                    val epSeason = sMatch?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    val epNumber = sMatch?.groupValues?.get(2)?.toIntOrNull()
                        ?: epOnlyMatch?.groupValues?.get(1)?.toIntOrNull()

                    val resolvedEpisodeUrl = if (activeServer.type == com.potflix.data.local.preferences.ServerType.ALIST && e.url.contains(activeServer.baseUrl)) {
                        e.url.replace(activeServer.baseUrl, activeServer.baseUrl.trimEnd('/') + "/d/")
                    } else e.url

                    allEpisodes.add(Episode(
                        title = if (epNumber != null) "Episode $epNumber" else e.name,
                        url = resolvedEpisodeUrl,
                        season = epSeason,
                        number = epNumber
                    ))
                }
            }

            val seasons = mutableListOf<Season>()
            val groupedBySeason = allEpisodes.groupBy { it.season ?: 1 }
            for ((seasonNum, eps) in groupedBySeason.toSortedMap()) {
                seasons.add(Season(
                    name = "Season $seasonNum",
                    number = seasonNum,
                    episodes = eps.sortedBy { it.number ?: 0 }
                ))
            }

            Result.success(seasons)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun getFallbackTrending(type: String): Result<List<Movie>> {
        return try {
            val calendar = java.util.Calendar.getInstance()
            val minYear = calendar.get(java.util.Calendar.YEAR) - 2
            
            val highRated = when (type) {
                "tv" -> movieDao.getRecentHighRatedTv(minYear, 10)
                "movie" -> movieDao.getRecentHighRatedMovies(minYear, 10)
                else -> movieDao.getRecentHighRatedAll(minYear, 10)
            }
            val activeServer = serverPreferences.activeServer.value
            Result.success(highRated.map { it.toDomainModel(activeServer) })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Keeps the TMDB results that exist in the library, in TMDB's order. A library title only
     * counts when the TMDB id, the type (movie/TV) AND the year (±1) agree: TMDB movie and TV
     * ids overlap, and some library titles carry a wrong TMDB id.
     */
    private suspend fun matchTmdbToLibrary(
        results: List<com.potflix.data.remote.TmdbMovieDto>,
        type: String
    ): List<Movie> {
        if (results.isEmpty()) return emptyList()
        val candidates = movieDao.getAllByTmdbIds(results.map { it.id.toLong() }.distinct())
        fun isTv(m: com.potflix.data.local.entity.MovieWithDetails): Boolean {
            val cat = m.movie.category ?: ""
            return com.potflix.util.MediaKind.isTvCategory(cat) || m.videos.any { com.potflix.util.MediaKind.isSeriesQuality(it.quality) }
        }
        val matched = mutableListOf<com.potflix.data.local.entity.MovieWithDetails>()
        val seen = mutableSetOf<String>()
        val today = java.time.LocalDate.now().toString()
        for (r in results) {
            val mediaType = r.media_type ?: if (type == "tv") "tv" else "movie"
            val date = r.release_date ?: r.first_air_date
            // Not out yet (e.g. Street Fighter 2026): nothing in the library can be it
            if (!date.isNullOrBlank() && date > today) continue
            val tmdbYear = date?.take(4)?.toIntOrNull()
            val hit = candidates.firstOrNull { m ->
                m.movie.tmdbId == r.id.toLong() &&
                    (if (mediaType == "tv") isTv(m) else !isTv(m)) &&
                    run {
                        // Movies need a matching year: a wrong auto-match with no year (old
                        // "Spider-Man" tagged as the new one) must not surface in Trending.
                        // Series keep first-air-year tolerance (later seasons are newer files).
                        val localYear = m.movie.year?.take(4)?.toIntOrNull()
                        when {
                            tmdbYear == null -> true
                            localYear == null -> mediaType == "tv"
                            mediaType == "tv" -> localYear >= tmdbYear - 1
                            else -> kotlin.math.abs(localYear - tmdbYear) <= 1
                        }
                    }
            } ?: continue
            if (seen.add("${hit.movie.title.lowercase()}|${hit.movie.year}")) matched += hit
        }
        val activeServer = serverPreferences.activeServer.value
        return matched.map { it.toDomainModel(activeServer) }
    }

    private val genreCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Movie>>>()

    /**
     * Library titles in a TMDB genre, most popular first: TMDB's top titles of that genre
     * (3 pages = 60) matched against the library. Cached for 6 hours per genre.
     */
    // Title logos by "type:tmdbId" (null = none on TMDB)
    private val logoCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    override suspend fun getLogoUrl(tmdbId: Int, type: String): String? {
        val key = "$type:$tmdbId"
        logoCache[key]?.let { return it.ifEmpty { null } }
        return try {
            val url = com.potflix.data.remote.TmdbLogo.best(api.getImages(if (type == "tv") "tv" else "movie", tmdbId).logos)
            logoCache[key] = url ?: ""
            url
        } catch (e: Exception) { null }
    }

    // TMDB recommendations + similar per title (filled by getMovieDetails)
    private val similarCache = java.util.concurrent.ConcurrentHashMap<Int, List<com.potflix.data.remote.TmdbMovieDto>>()

    /** "More like this": TMDB's recommendations for this title that are actually in the library. */
    override suspend fun getMoreLikeThis(movie: Movie, limit: Int): Result<List<Movie>> = try {
        val tmdbId = movie.tmdbId
        val candidates = tmdbId?.let { similarCache[it] }.orEmpty()
        val matched = if (candidates.isEmpty()) emptyList() else matchTmdbToLibrary(candidates, if (movie.type == "tv") "tv" else "movie")
        Result.success(matched.filter { it.url != movie.url && it.title != movie.title }.distinctBy { it.title + it.year }.take(limit))
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun getTmdbGenreTitles(type: String, tmdbGenreId: Int, limit: Int): Result<List<Movie>> {
        val key = "$type:$tmdbGenreId"
        genreCache[key]?.let { (t, v) ->
            if (System.currentTimeMillis() - t < 6 * 60 * 60 * 1000L && v.isNotEmpty()) return Result.success(v.take(limit))
        }
        return try {
            val pages = if (limit > 30) 1..5 else 1..3
            val results = kotlinx.coroutines.coroutineScope {
                pages.map { page ->
                    async {
                        try {
                            if (type == "tv") tmdbApi.discoverTv(tmdbGenreId, page = page).results
                            else tmdbApi.discoverMovies(tmdbGenreId, page = page).results
                        } catch (e: Exception) { emptyList() }
                    }
                }.awaitAll().flatten()
            }
            val matched = matchTmdbToLibrary(results, type)
            genreCache[key] = System.currentTimeMillis() to matched
            Result.success(matched.take(limit))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getTrendingSuggestions(type: String): Result<List<Movie>> {
        return try {
            // TMDB's worldwide trending/popular list (2 pages = 40 titles, ranked).
            val results = (1..2).flatMap { page ->
                try {
                    when (type) {
                        "tv" -> tmdbApi.getPopularTv(page = page)
                        "movie" -> tmdbApi.getPopularMovies(page = page)
                        else -> tmdbApi.getTrending(page = page)
                    }.results
                } catch (e: Exception) {
                    if (page == 1) throw e else emptyList()
                }
            }
            if (results.isEmpty()) return getFallbackTrending(type)

            val matched = matchTmdbToLibrary(results, type)

            if (matched.isNotEmpty()) Result.success(matched) else getFallbackTrending(type)
        } catch (e: Exception) {
            android.util.Log.e("MovieRepositoryImpl", "Error getting TMDB trending, falling back", e)
            getFallbackTrending(type)
        }
    }

    override fun getTrendingSuggestionsFlow(type: String): kotlinx.coroutines.flow.Flow<List<Movie>> = kotlinx.coroutines.flow.flow {
        val result = getTrendingSuggestions(type)
        if (result.isSuccess) {
            emit(result.getOrNull() ?: emptyList())
        }
    }

    // ---- DhakaFlix dead-link healing -------------------------------------------------------

    private fun isDhakaFlixUrl(url: String) = url.contains("172.16.50.") && url.contains("/DHAKA-FLIX-")

    /** True only for a definite "gone" answer; network trouble is not treated as dead. */
    private suspend fun isDeadLink(url: String): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "HEAD"
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            val code = conn.responseCode
            conn.disconnect()
            code == 404 || code == 410
        } catch (e: Exception) {
            false
        }
    }

    private fun normalizeTitle(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    private fun qualityScore(q: String?) = when (q?.lowercase()) {
        "4k", "2160p" -> 4
        "1080p" -> 3
        "720p" -> 2
        "480p" -> 1
        else -> 0
    }

    /** Finds the folder that replaced [deadFolderUrl] in the same parent folder (same title/year). */
    private suspend fun findReplacementFolder(deadFolderUrl: String): com.potflix.data.remote.ScrapedEntry? {
        val trimmed = deadFolderUrl.trimEnd('/')
        val parentUrl = trimmed.substringBeforeLast('/') + "/"
        val oldName = try {
            java.net.URLDecoder.decode(trimmed.substringAfterLast('/').replace("+", "%2B"), "UTF-8")
        } catch (e: Exception) { return null }
        val old = PotFlixScraper.parseMovieName(oldName, deadFolderUrl, true)
        val key = normalizeTitle(old.title ?: oldName)
        if (key.isEmpty()) return null

        val candidates = PotFlixScraper.scrapeDirectory(parentUrl).filter {
            it.isDirectory && it.url.trimEnd('/') != trimmed &&
                normalizeTitle(it.title ?: it.name) == key &&
                (old.year == null || it.year == null || it.year == old.year)
        }
        return candidates.firstOrNull { it.quality == old.quality } ?: candidates.firstOrNull()
    }

    private suspend fun healDeadDhakaFlixFolder(deadFolderUrl: String): String? {
        val replacement = findReplacementFolder(deadFolderUrl) ?: return null
        android.util.Log.i("MovieRepositoryImpl", "Healed dead folder: $deadFolderUrl -> ${replacement.url}")
        try { movieDao.replaceVideoUrl(deadFolderUrl, replacement.url, replacement.name) } catch (e: Exception) {}
        return replacement.url
    }

    private suspend fun healDeadDhakaFlixFile(deadFileUrl: String): String? {
        val deadFolderUrl = deadFileUrl.substringBeforeLast('/') + "/"
        val replacement = findReplacementFolder(deadFolderUrl) ?: return null
        val videos = PotFlixScraper.scrapeDirectory(replacement.url).filter { it.isVideo }
        if (videos.isEmpty()) return null
        val oldQuality = PotFlixScraper.parseMovieName(
            java.net.URLDecoder.decode(deadFileUrl.substringAfterLast('/').replace("+", "%2B"), "UTF-8"), deadFileUrl, false
        ).quality
        val best = videos.firstOrNull { it.quality == oldQuality } ?: videos.maxByOrNull { qualityScore(it.quality) }!!
        android.util.Log.i("MovieRepositoryImpl", "Healed dead link: $deadFileUrl -> ${best.url}")
        try { movieDao.replaceVideoUrl(deadFileUrl, best.url, best.name) } catch (e: Exception) {}
        return best.url
    }

    private suspend fun resolveMovieStreamFrom(folderUrl: String): Result<String> {
        val isDirectVideo = folderUrl.endsWith(".mkv", true) || 
                            folderUrl.endsWith(".mp4", true) || 
                            folderUrl.endsWith(".avi", true) || 
                            folderUrl.endsWith(".webm", true) ||
                            folderUrl.endsWith(".ts", true)
        if (isDirectVideo) {
            // DhakaFlix replaces releases (e.g. an HDTC copy with a proper rip), which renames the
            // folder and kills the bundled link. Find the new one on the server when that happens.
            if (isDhakaFlixUrl(folderUrl) && isDeadLink(folderUrl)) {
                healDeadDhakaFlixFile(folderUrl)?.let { return Result.success(it) }
            }
            return Result.success(folderUrl)
        }

        return try {
            val activeServer = serverPreferences.activeServer.value
            val scraper = if (activeServer.type == com.potflix.data.local.preferences.ServerType.ALIST) aListScraper else PotFlixScraper
            val mappedUrl = if (activeServer.type == com.potflix.data.local.preferences.ServerType.ALIST) {
                com.potflix.util.ServerUrlMapper.mapUrl(folderUrl, activeServer)
            } else folderUrl

            var entries = scraper.scrapeDirectory(mappedUrl)
            if (entries.isEmpty() && isDhakaFlixUrl(mappedUrl)) {
                healDeadDhakaFlixFolder(mappedUrl)?.let { entries = scraper.scrapeDirectory(it) }
            }
            val videos = entries.filter { it.isVideo }
            val getQualityScore: (com.potflix.data.remote.ScrapedEntry) -> Int = { entry ->
                when (entry.quality?.lowercase()) {
                    "4k", "2160p" -> 4
                    "1080p" -> 3
                    "720p" -> 2
                    "480p" -> 1
                    else -> 0
                }
            }
            if (videos.isNotEmpty()) {
                val best = videos.maxByOrNull(getQualityScore) ?: videos.first()
                val resolvedUrl = if (activeServer.type == com.potflix.data.local.preferences.ServerType.ALIST && best.url.contains(activeServer.baseUrl)) {
                    best.url.replace(activeServer.baseUrl, activeServer.baseUrl.trimEnd('/') + "/d/")
                } else best.url
                Result.success(resolvedUrl)
            } else {
                val subDirs = entries.filter { it.isDirectory }
                for (sub in subDirs) {
                    try {
                        val subEntries = scraper.scrapeDirectory(sub.url)
                        val subVideos = subEntries.filter { it.isVideo }
                        if (subVideos.isNotEmpty()) {
                            val best = subVideos.maxByOrNull(getQualityScore) ?: subVideos.first()
                            val resolvedUrl = if (activeServer.type == com.potflix.data.local.preferences.ServerType.ALIST && best.url.contains(activeServer.baseUrl)) {
                                best.url.replace(activeServer.baseUrl, activeServer.baseUrl.trimEnd('/') + "/d/")
                            } else best.url
                            return Result.success(resolvedUrl)
                        }
                    } catch (e: Exception) {}
                }
                Result.failure(Exception("No video stream found in folder"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getTmdbSeasonDetails(tvId: Int, seasonNumber: Int): Result<com.potflix.data.remote.TmdbSeasonResponse> {
        return try {
            val response = api.getTvSeason(tvId, seasonNumber)
            Result.success(response)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getGenres(): Result<List<Genre>> {
        return try {
            val entities = movieDao.getAllGenres()
            Result.success(entities.map { Genre(id = it.id, name = it.name) })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getMoviesByGenre(genreId: Long, type: String, limit: Int): Result<List<Movie>> {
        return try {
            val movies = if (type == "tv") {
                movieDao.getTvSeriesByGenreId(genreId, limit)
            } else {
                movieDao.getMoviesByGenreId(genreId, limit)
            }
            val activeServer = serverPreferences.activeServer.value
            Result.success(movies.map { it.toDomainModel(activeServer) })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun addToWatchHistory(movie: Movie) {
        val currentHistory = _watchHistory.value.toMutableList()
        // Remove if already exists to move it to the front
        val existingIndex = currentHistory.indexOfFirst { it.url == movie.url }
        val existingMovie = if (existingIndex != -1) currentHistory.removeAt(existingIndex) else null
        
        // Preserve existing playback data when re-inserting
        val movieToInsert = if (existingMovie != null) {
            movie.copy(
                playbackPosition = existingMovie.playbackPosition ?: movie.playbackPosition,
                duration = existingMovie.duration ?: movie.duration,
                lastPlayedStreamUrl = existingMovie.lastPlayedStreamUrl ?: movie.lastPlayedStreamUrl,
                isWatched = existingMovie.isWatched
            )
        } else {
            movie
        }.copy(updatedAt = System.currentTimeMillis())

        currentHistory.add(0, movieToInsert)
        
        // Keep only top 15
        if (currentHistory.size > 15) {
            currentHistory.removeLast()
        }
        
        _watchHistory.value = currentHistory
        
        // Save to SharedPreferences asynchronously so it doesn't block
        prefs.edit().putString("history", gson.toJson(currentHistory)).apply()
        firebaseSyncManager.syncWatchHistory(listOf(movieToInsert))
    }

    override fun getWatchHistoryFlow(): Flow<List<Movie>> {
        return _watchHistory.asStateFlow()
    }

    override suspend fun updateWatchProgress(movieUrl: String, streamUrl: String, position: Long, duration: Long) {
        if (position <= 0L && duration <= 0L) return // Nothing to save
        
        val currentHistory = _watchHistory.value.toMutableList()
        val index = currentHistory.indexOfFirst { it.url == movieUrl }
        val isWatched = duration > 0 && position >= (duration * 0.9)
        
        val now = System.currentTimeMillis()
        if (index != -1) {
            currentHistory[index] = currentHistory[index].copy(
                playbackPosition = if (isWatched) 0L else position,
                duration = duration,
                lastPlayedStreamUrl = streamUrl,
                isWatched = isWatched,
                updatedAt = now
            )
        } else {
            // Movie not in history yet: take its real title/poster from the library,
            // and only fall back to a cleaned-up file name if it isn't there.
            val known = findLibraryMovie(movieUrl, streamUrl)
            val base = known ?: Movie(
                title = cleanTitleFromUrl(movieUrl),
                url = movieUrl,
                type = "movie"
            )
            currentHistory.add(0, base.copy(
                url = movieUrl,
                playbackPosition = if (isWatched) 0L else position,
                duration = duration,
                lastPlayedStreamUrl = streamUrl,
                isWatched = isWatched,
                updatedAt = now
            ))
            if (currentHistory.size > 15) {
                currentHistory.removeLast()
            }
        }

        _watchHistory.value = currentHistory
        prefs.edit().putString("history", gson.toJson(currentHistory)).apply()
        currentHistory.firstOrNull { it.url == movieUrl }?.let { firebaseSyncManager.syncWatchHistory(listOf(it)) }
        
        // Globally track watched streams
        if (isWatched) {
            val watchedSet = prefs.getStringSet("watched_streams", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
            watchedSet.add(streamUrl)
            prefs.edit().putStringSet("watched_streams", watchedSet).apply()
        }
    }

    /** Parent folders of a link, nearest first (episode file -> season folder -> series folder). */
    private fun parentFolders(url: String?, levels: Int = 3): List<String> {
        if (url.isNullOrBlank()) return emptyList()
        val out = mutableListOf<String>()
        var cur = url.trimEnd('/')
        repeat(levels) {
            val cut = cur.lastIndexOf('/')
            if (cut <= "https://x".length) return out
            cur = cur.substring(0, cut)
            out += "$cur/"
        }
        return out
    }

    /**
     * Library title owning any of [urls] as a stored link, mapped for the active server. Series
     * store their folder, not episode files, so parent folders of each link are tried as well.
     */
    private suspend fun findLibraryMovie(vararg links: String?): Movie? {
        val urls = links.toList() + links.flatMap { parentFolders(it) }
        val activeServer = serverPreferences.activeServer.value
        for (u in urls) {
            if (u.isNullOrBlank()) continue
            // Nagordola playback links carry a "/d/" prefix the stored links don't have.
            val variants = listOf(u, u.replace("nagordola.com.bd/d/", "nagordola.com.bd/")).distinct()
            for (v in variants) {
                val hit = try { movieDao.getMovieByVideoUrl(v) } catch (e: Exception) { null }
                if (hit != null) return hit.toDomainModel(activeServer)
            }
        }
        // Last resort: folders get renamed on the server ("…720p" -> "… 1080p", "2020– " -> "2020–2023"),
        // so match the title parsed from the folder names instead of the exact link.
        for (folder in links.flatMap { parentFolders(it) }) {
            val raw = folder.trimEnd('/').substringAfterLast('/')
            val name = try { java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { raw }
            val parsed = PotFlixScraper.parseMovieName(name, folder, true)
            if (parsed.type != "tv" && parsed.year == null) continue // "Season 1", letter buckets, …
            val title = parsed.title?.takeIf { it.isNotBlank() } ?: continue
            val key = normalizeTitle(title)
            val hit = try { movieDao.searchMovies(title) } catch (e: Exception) { emptyList() }
                .firstOrNull { m ->
                    normalizeTitle(m.movie.title) == key &&
                        (parsed.type != "tv" || com.potflix.util.MediaKind.isTvCategory(m.movie.category)) &&
                        (parsed.year == null || m.movie.year?.take(4) == parsed.year.toString())
                }
            if (hit != null) return hit.toDomainModel(activeServer)
        }
        return null
    }

    private fun cleanTitleFromUrl(url: String): String {
        val raw = url.trimEnd('/').substringAfterLast('/')
        val decoded = try { java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { raw }
        return cleanReleaseName(decoded)
    }

    /**
     * "Ted.Lasso.S01E01.Pilot.720p.WEBRip…" -> "Ted Lasso", "She.S01-S02.1080p…" -> "She",
     * "Jurassic World 2025" -> "Jurassic World", "Inception (2010) 1080p" -> "Inception".
     */
    private fun cleanReleaseName(name: String): String {
        val noExt = name.replace(Regex("""\.(mkv|mp4|avi|webm|ts|m4v)$""", RegexOption.IGNORE_CASE), "")
        val cut = Regex("""^(.+?)[ ._\-(\[]+(?:S\d{1,2}(?:E\d{1,3}|[ ._-]?S?\d{0,2})|(?:19|20)\d{2}\b|\d{3,4}p\b)""", RegexOption.IGNORE_CASE)
            .find(noExt)?.groupValues?.get(1) ?: noExt
        val spaced = cut.replace(Regex("[._]+"), " ").replace(Regex("""\s+"""), " ").trim()
        return TitleCleaner.clean(spaced).ifBlank { noExt }
    }

    /** One TMDB lookup for a history entry that has no poster (e.g. a title not in this library). */
    private suspend fun tmdbLookupForHistory(title: String, isTv: Boolean): Pair<String, String?>? = try {
        val r = searchTmdb(title, if (isTv) "tv" else "movie").getOrNull()?.firstOrNull()
        r?.let { (it.title ?: it.name ?: title) to it.poster_path?.let { p -> "https://image.tmdb.org/t/p/w500$p" } }
    } catch (e: Exception) { null }

    private fun looksBroken(m: Movie) = m.poster.isNullOrBlank() || m.title.contains('%') ||
        Regex("\\.(mkv|mp4|avi|webm|ts)$", RegexOption.IGNORE_CASE).containsMatchIn(m.title) ||
        // raw release/episode file names: "Ted.Lasso.S01E01.Pilot.720p…"
        Regex("\\bS\\d{1,2}E\\d{1,3}\\b", RegexOption.IGNORE_CASE).containsMatchIn(m.title) ||
        (!m.title.contains(' ') && m.title.count { it == '.' } >= 2)

    override suspend fun mergeCloudHistory(cloud: List<Movie>): Int {
        // Newest copy wins: a cloud entry replaces ours when its timestamp is newer (e.g. you kept
        // watching on the PC). Entries without a timestamp (old uploads) only fill gaps.
        val byUrl = _watchHistory.value.associateBy { it.url }.toMutableMap()
        var changed = 0
        for (c in cloud) {
            val local = byUrl[c.url]
            val cloudTs = c.updatedAt ?: 0L
            if (local == null) {
                byUrl[c.url] = c
                changed++
            } else if (cloudTs > (local.updatedAt ?: 0L) + 2000) {
                byUrl[c.url] = local.copy(
                    playbackPosition = c.playbackPosition,
                    duration = c.duration,
                    lastPlayedStreamUrl = c.lastPlayedStreamUrl ?: local.lastPlayedStreamUrl,
                    isWatched = c.isWatched,
                    updatedAt = cloudTs
                )
                changed++
            }
        }
        if (changed == 0) return 0
        // Most recent first; entries without a timestamp keep their order after the dated ones
        val merged = byUrl.values.withIndex()
            .sortedWith(compareByDescending<IndexedValue<Movie>> { it.value.updatedAt ?: 0L }.thenBy { it.index })
            .map { it.value }
            .take(15)
        _watchHistory.value = merged
        prefs.edit().putString("history", gson.toJson(merged)).apply()
        repairWatchHistory() // fill titles/posters from the library where possible
        return changed
    }

    override suspend fun repairWatchHistory() {
        val original = _watchHistory.value
        if (original.none(::looksBroken)) return

        val repaired = original.map { entry ->
            if (!looksBroken(entry)) return@map entry
            val known = findLibraryMovie(entry.url, entry.lastPlayedStreamUrl)
            if (known != null) {
                // Re-key to the library URL so the Detail screen and the player agree on it.
                known.copy(
                    playbackPosition = entry.playbackPosition,
                    duration = entry.duration,
                    lastPlayedStreamUrl = entry.lastPlayedStreamUrl,
                    isWatched = entry.isWatched
                )
            } else {
                // Not in this library (e.g. saved while on the other server): tidy the title and,
                // if there's no poster, fetch one from TMDB.
                val episodeLike = Regex("""S\d{1,2}""", RegexOption.IGNORE_CASE).containsMatchIn(entry.title) ||
                    entry.lastPlayedStreamUrl?.let { Regex("""S\d{1,2}E\d{1,3}""", RegexOption.IGNORE_CASE).containsMatchIn(it) } == true
                val cleanTitle = cleanReleaseName(entry.title)
                val tmdb = if (entry.poster.isNullOrBlank()) tmdbLookupForHistory(cleanTitle, episodeLike) else null
                entry.copy(
                    title = tmdb?.first ?: cleanTitle,
                    poster = entry.poster?.takeIf { it.isNotBlank() } ?: tmdb?.second,
                    type = if (episodeLike) "tv" else entry.type
                )
            }
        }

        // Merge duplicates (same movie saved under two URLs): keep the most recent position,
        // place it where the newest of the two was.
        val merged = mutableListOf<Movie>()
        for (m in repaired) {
            val key = m.tmdbId?.let { "tmdb:$it" } ?: m.url
            val i = merged.indexOfFirst { (it.tmdbId?.let { id -> "tmdb:$id" } ?: it.url) == key }
            if (i == -1) {
                merged.add(m)
            } else {
                val kept = merged[i]
                if ((kept.playbackPosition ?: 0L) == 0L && (m.playbackPosition ?: 0L) > 0L) {
                    merged[i] = kept.copy(
                        playbackPosition = m.playbackPosition,
                        duration = m.duration,
                        lastPlayedStreamUrl = m.lastPlayedStreamUrl,
                        isWatched = m.isWatched
                    )
                }
            }
        }

        if (merged != original) {
            _watchHistory.value = merged
            prefs.edit().putString("history", gson.toJson(merged)).apply()
            // Upload only the repaired entries, never the whole list over newer cloud data
            firebaseSyncManager.syncWatchHistory(merged.filter { it !in original })
        }
    }

    override suspend fun removeFromWatchHistory(movieUrl: String) {
        val currentHistory = _watchHistory.value.toMutableList()
        val index = currentHistory.indexOfFirst { it.url == movieUrl }
        if (index != -1) {
            currentHistory.removeAt(index)
            _watchHistory.value = currentHistory
            prefs.edit().putString("history", gson.toJson(currentHistory)).apply()
            firebaseSyncManager.removeHistoryEntry(movieUrl) // otherwise it came back from the cloud
        }
    }

    override suspend fun searchTmdb(query: String, type: String): Result<List<com.potflix.data.remote.TmdbMovieDto>> {
        return try {
            val response = if (type.equals("tv", ignoreCase = true)) {
                tmdbApi.searchTv(query = query)
            } else {
                tmdbApi.searchMovie(query = query)
            }
            Result.success(response.results)
        } catch (e: Exception) {
            android.util.Log.e("MovieRepositoryImpl", "Error searching TMDB", e)
            Result.failure(e)
        }
    }

    override suspend fun getTmdbDetail(tmdbId: Int, type: String): Result<com.potflix.data.remote.TmdbDetailDto> {
        return try {
            val details = if (type.equals("tv", ignoreCase = true)) {
                tmdbApi.getTvDetail(tmdbId)
            } else {
                tmdbApi.getMovieDetail(tmdbId)
            }
            Result.success(details)
        } catch (e: Exception) {
            android.util.Log.e("MovieRepositoryImpl", "Error fetching TMDB detail", e)
            Result.failure(e)
        }
    }

    override suspend fun updateMovieTmdbMatch(
        originalMovie: Movie,
        newTmdbId: Long,
        type: String,
        newTitle: String,
        newOverview: String?,
        newPoster: String?,
        newBackdrop: String?,
        newRating: Double?,
        newYear: Int?
    ): Result<Movie> {
        return try {
            movieDao.updateMovieTmdbInfo(
                newYear = newYear?.toString(),
                videoUrl = originalMovie.url,
                originalTitle = originalMovie.title,
                year = originalMovie.year?.takeIf { it > 0 }?.toString(),
                newTitle = newTitle,
                tmdbId = newTmdbId,
                overview = newOverview,
                posterUrl = newPoster,
                rating = newRating
            )
            val updated = originalMovie.copy(
                title = newTitle,
                tmdbId = newTmdbId.toInt(),
                type = type,
                poster = newPoster ?: originalMovie.poster,
                backdrop = newBackdrop ?: originalMovie.backdrop,
                overview = newOverview ?: originalMovie.overview,
                rating = newRating ?: originalMovie.rating,
                year = newYear ?: originalMovie.year
            )
            Result.success(updated)
        } catch (e: Exception) {
            android.util.Log.e("MovieRepositoryImpl", "Error updating movie TMDB match", e)
            Result.failure(e)
        }
    }

    override suspend fun getIntroTimestamps(
        tmdbId: Long?,
        imdbId: String?,
        tvdbId: Long?,
        season: Int?,
        episode: Int?,
        durationMs: Long?
    ): Result<com.potflix.data.remote.dto.TheIntroDbResponse> {
        return try {
            val response = theIntroDbApi.getMediaTimestamps(
                tmdbId = tmdbId,
                imdbId = imdbId,
                tvdbId = tvdbId,
                season = season,
                episode = episode,
                durationMs = durationMs
            )
            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                Result.failure(Exception("IntroDB returned HTTP ${response.code()}: ${response.message()}"))
            }
        } catch (e: Exception) {
            android.util.Log.w("MovieRepositoryImpl", "Could not fetch IntroDB timestamps: ${e.message}")
            Result.failure(e)
        }
    }
}
