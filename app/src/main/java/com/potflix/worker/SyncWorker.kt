package com.potflix.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.potflix.data.local.dao.MovieDao
import com.potflix.data.remote.PotFlixApi
import com.potflix.data.remote.PotFlixScraper
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.Log
import androidx.work.workDataOf
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.potflix.data.local.entity.PreCrawledMovie
import androidx.room.withTransaction


@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val movieDao: MovieDao,
    private val api: PotFlixApi,
    private val serverPreferences: com.potflix.data.local.preferences.ServerPreferences,
    private val aListScraper: com.potflix.data.remote.AListScraper,
    private val db: com.potflix.data.local.PotFlixDatabase
) : CoroutineWorker(context, workerParams) {

    companion object {
        /** Progress flag: the quick-start titles are in the DB, so the UI can stop blocking. */
        const val KEY_QUICK_READY = "quick_ready"
        private const val QUICK_START_PER_FILE = 40
        private const val IMPORT_CHUNK = 500
    }

    private fun dhakaFlixSync() = DhakaFlixSync(applicationContext, db, movieDao, api) { msg, pct ->
        setProgress(workDataOf("progress_msg" to msg, "progress_pct" to pct, KEY_QUICK_READY to true))
    }

    private fun isTvFile(file: String) =
        file.startsWith("tvshows") || file.contains("anime") && file.contains("tv")

    private fun readBundledFile(serverFolder: String, file: String): List<PreCrawledMovie>? = try {
        applicationContext.assets.open("database/$serverFolder/$file").use { input ->
            java.io.InputStreamReader(input, Charsets.UTF_8).use { reader ->
                val type = object : TypeToken<List<PreCrawledMovie>>() {}.type
                Gson().fromJson<List<PreCrawledMovie>>(reader, type)
            }
        }
    } catch (e: Exception) {
        Log.e("SyncWorker", "Failed to read bundled file $file", e)
        null
    }

    /**
     * Imports the bundled JSON library in two passes:
     *  1. Quick start: the newest titles of every file, so Home has content within seconds
     *     and onboarding can move on (signalled with [KEY_QUICK_READY]).
     *  2. Everything else, in chunked transactions, with progress weighted by title count.
     * Inserts are idempotent (deduped), so a restarted worker simply continues.
     */
    private suspend fun importBundledLibrary(serverFolder: String, jsonFiles: List<String>) {
        setProgress(workDataOf("progress_msg" to "Preparing your library...", "progress_pct" to 0f))

        // Pass 1: quick start
        val counts = mutableMapOf<String, Int>()
        for (file in jsonFiles) {
            val items = readBundledFile(serverFolder, file) ?: continue
            counts[file] = items.size
            val newest = items
                .sortedByDescending { it.year?.take(4)?.toIntOrNull() ?: 0 }
                .take(QUICK_START_PER_FILE)
            try {
                db.withTransaction { insertPreCrawledItems(newest, isTvFile(file)) }
            } catch (e: Exception) {
                Log.e("SyncWorker", "Quick-start import failed for $file", e)
            }
        }

        val total = counts.values.sum().coerceAtLeast(1)
        var done = 0
        setProgress(workDataOf(
            "progress_msg" to "Importing library... 0 / $total titles",
            "progress_pct" to 0f,
            KEY_QUICK_READY to true
        ))

        // Pass 2: full import. One bad file must not abort the others.
        for (file in jsonFiles) {
            if (file !in counts) continue
            val items = readBundledFile(serverFolder, file) ?: continue
            val isTv = isTvFile(file)
            for (chunk in items.chunked(IMPORT_CHUNK)) {
                try {
                    db.withTransaction { insertPreCrawledItems(chunk, isTv) }
                } catch (e: Exception) {
                    Log.e("SyncWorker", "Failed to import a chunk of $file", e)
                }
                done += chunk.size
                setProgress(workDataOf(
                    "progress_msg" to "Importing library... $done / $total titles",
                    "progress_pct" to (done * 100f / total),
                    KEY_QUICK_READY to true
                ))
            }
        }
    }

    /** Must run inside a transaction for speed. Same dedupe rules as before for both sources. */
    /**
     * Pulls Circle FTP's catalog (about 40k titles, straight from its API over BDIX) into the
     * library, at most every 12 hours and only when Circle answers. Titles DhakaFlix also has
     * get Circle as an extra source; the rest are added.
     */
    private suspend fun circleSync() {
        val prefs = applicationContext.getSharedPreferences("circle_sync", android.content.Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val cycleMs = 12 * 60 * 60 * 1000L
        if (now - prefs.getLong("last", 0L) < cycleMs) return
        if (!com.potflix.data.remote.CircleApi.isReachable()) return
        // Android stops background jobs after a few minutes; each finished category is
        // remembered so the next run continues where this one was cut off.
        var cycleStart = prefs.getLong("cycle", 0L)
        if (now - cycleStart > cycleMs) { cycleStart = now; prefs.edit().putLong("cycle", now).apply() }
        // Index the library once (title+year for movies, title+category for series) and the links
        // already stored, so importing is pure inserts instead of a lookup per title.
        val norm = { s: String -> s.lowercase().replace(Regex("[^a-z0-9]"), "") }
        val movieIds = HashMap<String, Long>()
        val seriesIds = HashMap<String, Long>()
        for (k in movieDao.getMovieKeys()) {
            movieIds.putIfAbsent(norm(k.title) + "|" + (k.year ?: ""), k.id)
            seriesIds.putIfAbsent(norm(k.title) + "|" + (k.category ?: ""), k.id)
        }
        val knownLinks = movieDao.getAllVideoLinks().mapNotNull { it.url }.toHashSet()

        val cats = com.potflix.data.remote.CircleApi.CATEGORIES
        var total = 0
        var added = 0
        for ((index, cat) in cats.withIndex()) {
            val (circleId, category, isTv) = cat
            if (prefs.getLong("cat_$circleId", 0L) >= cycleStart) continue
            setProgress(workDataOf(
                "progress_msg" to "Getting $category from Circle FTP",
                "progress_pct" to (index * 100f / cats.size),
                "progress_step" to "${index + 1}/${cats.size}",
                KEY_QUICK_READY to true
            ))
            val items = com.potflix.data.remote.CircleApi.fetchCategory(circleId, category)
                .filter { it.url != null && it.url !in knownLinks }
            setProgress(workDataOf(
                "progress_msg" to "Adding ${items.size} $category titles",
                "progress_pct" to ((index + 0.5f) * 100f / cats.size),
                "progress_step" to "${index + 1}/${cats.size}",
                KEY_QUICK_READY to true
            ))
            items.chunked(1000).forEach { chunk ->
                db.withTransaction {
                    for (raw in chunk) {
                        val item = raw.copy(title = com.potflix.util.TitleCleaner.clean(raw.title))
                        val key = if (isTv) norm(item.title) + "|" + category else norm(item.title) + "|" + (item.year ?: "")
                        var id = (if (isTv) seriesIds else movieIds)[key]
                        if (id == null) {
                            id = movieDao.insertMovie(
                                com.potflix.data.local.entity.MovieEntity(
                                    title = item.title, year = item.year ?: "", posterUrl = item.posterUrl,
                                    category = item.category, region = null, tmdbId = null,
                                    overview = null, rating = null
                                )
                            )
                            if (id <= 0) continue
                            (if (isTv) seriesIds else movieIds)[key] = id
                            added++
                        }
                        for (v in item.resolvedVideos()) {
                            if (!knownLinks.add(v.url)) continue
                            movieDao.insertVideo(com.potflix.data.local.entity.VideoEntity(movieId = id, quality = v.quality, url = v.url, fileName = v.name))
                        }
                    }
                }
            }
            prefs.edit().putLong("cat_$circleId", System.currentTimeMillis()).apply()
            total += items.size
        }
        setProgress(workDataOf("progress_msg" to "Circle FTP is up to date", "progress_pct" to 100f, KEY_QUICK_READY to true))
        prefs.edit().putLong("last", System.currentTimeMillis()).apply()
        Log.d("SyncWorker", "Circle sync: $total new links, $added new titles")
    }

    private suspend fun insertPreCrawledItems(items: List<PreCrawledMovie>, isTv: Boolean) {
        for (raw in items) {
            val item = raw.copy(title = com.potflix.util.TitleCleaner.clean(raw.title))
            if (isTv) {
                val existing = movieDao.searchMovies(item.title)
                    .firstOrNull { it.movie.category == item.category && it.movie.title.equals(item.title, ignoreCase = true) }
                if (existing != null) {
                    // Same series from another source (e.g. Circle): keep it as an extra source
                    insertMissingVideos(existing.movie.id, item)
                    continue
                }
                val movieId = movieDao.insertMovie(
                    com.potflix.data.local.entity.MovieEntity(
                        title = item.title,
                        year = item.year ?: "",
                        posterUrl = item.posterUrl,
                        category = item.category,
                        region = "English", // Defaulting to English as fallback
                        tmdbId = item.tmdbId,
                        overview = item.overview,
                        rating = item.rating?.takeIf { it > 0.0 }
                    )
                )
                if (movieId > 0) insertMissingVideos(movieId, item)
            } else {
                val existing = movieDao.getMovieIdByTitleAndYear(item.title, item.year ?: "")
                if (existing != null) {
                    // Adds the other quality (DhakaFlix lists 720p/1080p separately) and
                    // repairs movies saved without a video by the old importer.
                    insertMissingVideos(existing, item)
                    continue
                }
                val movieId = movieDao.insertMovie(
                    com.potflix.data.local.entity.MovieEntity(
                        title = item.title,
                        year = item.year ?: "",
                        posterUrl = item.posterUrl,
                        category = item.category,
                        region = null,
                        tmdbId = item.tmdbId,
                        overview = item.overview,
                        rating = item.rating?.takeIf { it > 0.0 },
                        isImdbTop250 = item.category == "IMDB Top 250"
                    )
                )
                if (movieId > 0) insertMissingVideos(movieId, item)
            }
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val folderUrl = inputData.getString("folderUrl")
            val categoryName = inputData.getString("categoryName")
            val isTvSeries = inputData.getBoolean("isTvSeries", false)
            val isFullSync = inputData.getBoolean("isFullSync", false)
            val isInitialLoad = inputData.getBoolean("isInitialLoad", true)

            // Automatic background refresh of the Circle FTP catalog (queued on every launch,
            // runs at most every 12 hours)
            if (inputData.getBoolean("circleOnly", false)) {
                circleSync()
                return@withContext Result.success()
            }

            if (folderUrl != null && categoryName != null) {
                setProgress(workDataOf("progress_msg" to "Starting sync for $categoryName...", "progress_pct" to 0f))
                Log.d("SyncWorker", "Starting sync for $categoryName at $folderUrl")

                if (isTvSeries) {
                    syncTvSeries(categoryName, folderUrl)
                } else {
                    val yearsToSync = listOf("2026", "2025", "2024", "2023", "2022")
                    syncMovies(categoryName, folderUrl, yearsToSync, 0f, 100f, isFullSync)
                }
            } else {
                // AUTOMATIC FETCHING
                setProgress(workDataOf("progress_msg" to "Discovering server content...", "progress_pct" to 0f))
                
                // 1. If Initial Load, Try to load all JSON files from assets/database/{serverFolder}.
                // Also do it when the library is (nearly) empty, so users whose first import
                // failed get a full library back from a normal "Sync" in Settings.
                val libraryIsEmpty = try { movieDao.getMovieCount() < 50 } catch (e: Exception) { false }
                if (isInitialLoad || libraryIsEmpty) {
                    try {
                        val server = serverPreferences.activeServer.value
                        val serverFolder = if (server.type == com.potflix.data.local.preferences.ServerType.ALIST) "nagordola" else "dhakaflix"
                        val dbFiles = applicationContext.assets.list("database/$serverFolder") ?: emptyArray()
                        val jsonFiles = dbFiles.filter { it.endsWith(".json") }
                        
                        if (jsonFiles.isNotEmpty()) {
                            Log.d("SyncWorker", "Found ${jsonFiles.size} pre-crawled database files. Bypassing live discovery.")
                            importBundledLibrary(serverFolder, jsonFiles)
                            LibraryMaintenance.cleanNumberedTitles(db, movieDao)
                            if (serverFolder == "dhakaflix") {
                                DhakaFlixSync.fixCategories(movieDao)
                                // Catch up on what changed on the server after the bundle was made.
                                try { dhakaFlixSync().run() } catch (e: Exception) { Log.e("SyncWorker", "Catch-up sync failed", e) }
                            }
                            try { circleSync() } catch (e: Exception) { Log.e("SyncWorker", "Circle sync failed", e) }
                            setProgress(workDataOf("progress_msg" to "Sync completed successfully!", "progress_pct" to 100f, KEY_QUICK_READY to true))
                            return@withContext Result.success()
                        }
                    } catch (e: Exception) {
                        Log.e("SyncWorker", "Error processing local database files", e)
                    }
                }

                // 2. Fallback to live server discovery
                val server = serverPreferences.activeServer.value
                if (server.type == com.potflix.data.local.preferences.ServerType.ALIST) {
                    val bases = listOf(
                        "Movies" to "${server.baseUrl}movies",
                        "TV Series" to "${server.baseUrl}tv-series",
                        "Anime" to "${server.baseUrl}anime"
                    )
                    var currentPct = 10f
                    val pctPerBase = 90f / bases.size
                    for ((parentType, baseUrl) in bases) {
                        try {
                            setProgress(workDataOf("progress_msg" to "Scanning $parentType...", "progress_pct" to currentPct))
                            val entries = aListScraper.scrapeDirectory(baseUrl)
                            val folders = entries.filter { it.isDirectory }
                            
                            val pctPerFolder = pctPerBase / Math.max(1, folders.size)
                            for ((i, f) in folders.withIndex()) {
                                val folderPct = currentPct + (i * pctPerFolder)
                                setProgress(workDataOf("progress_msg" to "Fetching ${f.name}...", "progress_pct" to folderPct))
                                
                                val isTv = parentType == "TV Series" || f.name.contains("tvshows", ignoreCase = true)
                                if (isTv) {
                                    syncTvSeries(f.name, f.url)
                                } else {
                                    syncMovies(f.name, f.url, listOf("2026", "2025", "2024", "2023"), folderPct, folderPct + pctPerFolder, isFullSync)
                                }
                            }
                        } catch (e: Exception) {}
                        currentPct += pctPerBase
                    }
                } else if (server.type == com.potflix.data.local.preferences.ServerType.FTP) {
                    // DhakaFlix: only look at folders changed since the last sync.
                    dhakaFlixSync().run()
                }
            }

            LibraryMaintenance.cleanNumberedTitles(db, movieDao)
            setProgress(workDataOf("progress_msg" to "Sync completed successfully!", "progress_pct" to 100f))
            Log.d("SyncWorker", "Background sync completed successfully")
            Result.success()
        } catch (e: Exception) {
            Log.e("SyncWorker", "Sync failed", e)
            Result.failure()
        }
    }

    private fun getPreCrawledData(categoryName: String): List<PreCrawledMovie>? {
        val server = serverPreferences.activeServer.value
        val serverFolder = if (server.type == com.potflix.data.local.preferences.ServerType.ALIST) "nagordola" else "dhakaflix"
        val fileName = "${categoryName.replace(" ", "_").replace("-", "_").lowercase()}.json"
        return try {
            val inputStream = applicationContext.assets.open("database/$serverFolder/$fileName")
            val reader = java.io.InputStreamReader(inputStream, Charsets.UTF_8)
            val type = object : TypeToken<List<PreCrawledMovie>>() {}.type
            val result: List<PreCrawledMovie> = Gson().fromJson(reader, type)
            reader.close()
            result
        } catch (e: Exception) {
            Log.e("SyncWorker", "Failed to load pre-crawled data for $fileName", e)
            null
        }
    }

    private suspend fun insertMissingVideos(movieId: Long, item: PreCrawledMovie) {
        for (v in item.resolvedVideos()) {
            if (movieDao.countVideoForMovie(movieId, v.url) == 0) {
                movieDao.insertVideo(
                    com.potflix.data.local.entity.VideoEntity(
                        movieId = movieId,
                        quality = v.quality,
                        url = v.url,
                        fileName = v.name
                    )
                )
            }
        }
    }

    private suspend fun syncMovies(categoryName: String, baseUrl: String, yearsToSync: List<String>, basePct: Float = 0f, maxPct: Float = 100f, isFullSync: Boolean = false) {
        val preCrawled = getPreCrawledData(categoryName)
        if (preCrawled != null && preCrawled.isNotEmpty()) {
            Log.d("SyncWorker", "Using pre-crawled database for $categoryName")
            setProgress(workDataOf("progress_msg" to "Importing $categoryName...", "progress_pct" to basePct))
            
            val toProcess = if (isFullSync) preCrawled else preCrawled.take(30)
            var done = 0
            for (chunk in toProcess.chunked(IMPORT_CHUNK)) {
                db.withTransaction { insertPreCrawledItems(chunk, isTv = false) }
                done += chunk.size
                val pct = basePct + (maxPct - basePct) * done / Math.max(1, toProcess.size)
                setProgress(workDataOf("progress_msg" to "Importing $categoryName...", "progress_pct" to pct))
            }
            return
        }

        val scraper = if (serverPreferences.activeServer.value.type == com.potflix.data.local.preferences.ServerType.ALIST) aListScraper else PotFlixScraper
        
        setProgress(workDataOf("progress_msg" to "Fetching $categoryName directory...", "progress_pct" to basePct))
        val rootEntries = scraper.scrapeDirectory(baseUrl)
        
        val pctPerYear = (maxPct - basePct) / Math.max(1, yearsToSync.size)
        
        // 1. Check if we have year folders like "(2024)"
        val yearFoldersFound = rootEntries.filter { it.isDirectory && yearsToSync.any { year -> it.name.contains("($year)") } }
        
        if (yearFoldersFound.isNotEmpty()) {
            for ((index, year) in yearsToSync.withIndex()) {
                val currentBasePct = basePct + (index * pctPerYear)
                setProgress(workDataOf("progress_msg" to "Syncing $categoryName ($year)...", "progress_pct" to currentBasePct))
                
                val yearFolder = rootEntries.find { it.isDirectory && it.name.contains("($year)") }
                if (yearFolder != null) {
                    val movieFolders = scraper.scrapeDirectory(yearFolder.url)
                    val liveCount = movieFolders.size
                    val dbCount = movieDao.getCountForCategoryAndYear(categoryName, year)
                    if (liveCount > 0 && liveCount <= dbCount) {
                        Log.d("SyncWorker", "$categoryName ($year) is up to date (Live: $liveCount, DB: $dbCount). Skipping.")
                        continue
                    }
                    Log.d("SyncWorker", "Syncing $categoryName for year $year")
                    processMovieFolders(if (isFullSync) movieFolders else movieFolders.take(30), categoryName, year, scraper)
                }
            }
        } else {
            // No year folders found, assume movies are directly in the root directory (CDN Structure)
            val liveCount = rootEntries.size
            val dbCount = movieDao.getCountForCategory(categoryName)
            if (liveCount > 0 && liveCount <= dbCount) {
                Log.d("SyncWorker", "$categoryName is up to date (Live: $liveCount, DB: $dbCount). Skipping.")
                return
            }
            
            Log.d("SyncWorker", "No year folders found, syncing $categoryName directly...")
            setProgress(workDataOf("progress_msg" to "Syncing $categoryName...", "progress_pct" to basePct))
            
            // Critical Fix: Filter movies by year to avoid infinite sync times!
            val recentMovies = rootEntries.filter { it.year?.toString() in yearsToSync }
            val moviesToSync = if (isFullSync) {
                if (recentMovies.isNotEmpty()) recentMovies else rootEntries
            } else {
                if (recentMovies.isNotEmpty()) recentMovies.take(30) else rootEntries.take(30)
            }
            
            Log.d("SyncWorker", "Found ${moviesToSync.size} movies for $categoryName")
            processMovieFolders(moviesToSync, categoryName, "", scraper)
        }
    }

    private suspend fun processMovieFolders(folders: List<com.potflix.data.remote.ScrapedEntry>, categoryName: String, defaultYear: String, scraper: com.potflix.data.remote.DirectoryScraper) {
        // Movies might be folders (FTP / some CDNs) or directly video files (sometimes)
        // Here we primarily look for folders that contain the movie, or fallback
        for (mf in folders.filter { it.isDirectory }) {
            val parsedTitle = mf.title ?: mf.name
            val parsedYear = mf.year?.toString() ?: defaultYear
            
            // Check if already in DB
            val existing = movieDao.getMovieIdByTitleAndYear(parsedTitle, parsedYear)
            if (existing == null) {
                try {
                    Log.d("SyncWorker", "New movie discovered: $parsedTitle ($parsedYear)")
                    
                    // Scrape video files
                    val contents = scraper.scrapeDirectory(mf.url)
                    val allVideos = contents.filter { it.isVideo }
                    val ftpPoster = contents.find { it.isImage }?.url
                    
                    // Fetch TMDB metadata safely
                    val tmdbMatch = try {
                        val tmdbSearch = api.searchMovie(parsedTitle, parsedYear)
                        tmdbSearch.results.firstOrNull {
                            when (categoryName) {
                                "Bollywood" -> it.originalLanguage == "hi"
                                "South Indian" -> it.originalLanguage in listOf("te", "ta", "ml", "kn")
                                "Tollywood" -> it.originalLanguage == "bn"
                                "Hollywood", "Animation", "Foreign" -> it.originalLanguage == "en" || it.originalLanguage != "hi"
                                else -> true
                            }
                        } ?: tmdbSearch.results.firstOrNull()
                    } catch (e: Exception) {
                        Log.w("SyncWorker", "Failed to fetch TMDB for $parsedTitle: ${e.message}")
                        null
                    }
                    
                    // Insert Movie
                    val movieId = movieDao.insertMovie(
                        com.potflix.data.local.entity.MovieEntity(
                            title = parsedTitle,
                            year = parsedYear,
                            posterUrl = ftpPoster ?: tmdbMatch?.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" },
                            category = categoryName,
                            region = null,
                            tmdbId = tmdbMatch?.id?.toLong(),
                            overview = tmdbMatch?.overview,
                            rating = tmdbMatch?.voteAverage,
                            isImdbTop250 = categoryName == "IMDB Top 250"
                        )
                    )
                    
                    // Insert Videos
                    if (movieId > 0) {
                        if (allVideos.isNotEmpty()) {
                            for (v in allVideos) {
                                movieDao.insertVideo(
                                    com.potflix.data.local.entity.VideoEntity(
                                        movieId = movieId,
                                        quality = v.quality ?: mf.quality ?: "720p",
                                        url = v.url,
                                        fileName = v.name
                                    )
                                )
                            }
                        } else {
                            movieDao.insertVideo(
                                com.potflix.data.local.entity.VideoEntity(
                                    movieId = movieId,
                                    quality = mf.quality ?: "720p",
                                    url = mf.url,
                                    fileName = mf.name
                                )
                            )
                        }
                    }
                } catch (e: Exception) {
                    Log.e("SyncWorker", "Failed to process movie $parsedTitle", e)
                }
            }
        }
    }

    private suspend fun syncTvSeries(categoryName: String, baseUrl: String) {
        val preCrawled = getPreCrawledData(categoryName)
        if (preCrawled != null && preCrawled.isNotEmpty()) {
            Log.d("SyncWorker", "Using pre-crawled database for TV Series: $categoryName")
            setProgress(workDataOf("progress_msg" to "Importing $categoryName...", "progress_pct" to 90f))
            
            for (chunk in preCrawled.chunked(IMPORT_CHUNK)) {
                db.withTransaction { insertPreCrawledItems(chunk, isTv = true) }
            }
            return
        }

        val scraper = if (serverPreferences.activeServer.value.type == com.potflix.data.local.preferences.ServerType.ALIST) aListScraper else PotFlixScraper
        
        // Root level delta check
        val rootEntries = scraper.scrapeDirectory(baseUrl)
        val liveCount = rootEntries.size
        val dbCount = movieDao.getCountForCategory(categoryName)
        if (liveCount > 0 && liveCount <= dbCount) {
            Log.d("SyncWorker", "TV Series ($categoryName) is up to date (Live: $liveCount, DB: $dbCount). Skipping.")
            return
        }

        // Recursively find series folders up to depth 2
        suspend fun crawl(entries: List<com.potflix.data.remote.ScrapedEntry>, depth: Int, parentFolderName: String = "") {
            if (depth > 2) return
            setProgress(workDataOf("progress_msg" to "Syncing TV Series...", "progress_pct" to 90f))
            for (folder in entries.filter { it.isDirectory }) {
                // If it looks like a series folder (has year or specific name structure)
                // Or if it's a structural folder like "A-L"
                val isSeasonFolder = folder.name.contains("Season", ignoreCase = true)
                val hasYear = folder.name.matches(Regex(".*\\((19|20)\\d{2}.*\\).*"))
                val hasTvSeriesKeyword = folder.name.contains("TV Series", ignoreCase = true)
                
                if (isSeasonFolder || hasTvSeriesKeyword || hasYear) {
                    // If it's just "Season 1", the title should be its parent folder's name (e.g. "13 Reasons Why")
                    val seriesTitle = if (isSeasonFolder) {
                        parentFolderName.takeIf { it.isNotEmpty() } ?: folder.name
                    } else {
                        folder.name
                    }
                    processSeriesFolder(seriesTitle, folder.url, categoryName)
                } else {
                    crawl(scraper.scrapeDirectory(folder.url), depth + 1, parentFolderName = folder.name)
                }
            }
        }
        crawl(rootEntries, 0)
    }

    private suspend fun processSeriesFolder(seriesTitleRaw: String, folderUrl: String, categoryName: String) {
        val title = seriesTitleRaw.substringBefore("(").trim().takeIf { it.isNotEmpty() } ?: seriesTitleRaw
        
        // Search if exists
        val search = movieDao.searchMovies(title)
        val exists = search.any { it.movie.category == categoryName && it.movie.title.equals(title, ignoreCase = true) }
        
        if (!exists) {
            try {
                Log.d("SyncWorker", "New TV Series discovered: $title")
                
                val tmdbMatch = try {
                    val tmdbSearch = api.searchTv(title, null)
                    tmdbSearch.results.firstOrNull()
                } catch (e: Exception) {
                    Log.w("SyncWorker", "Failed to fetch TMDB for $title: ${e.message}")
                    null
                }
                
                val movieId = movieDao.insertMovie(
                    com.potflix.data.local.entity.MovieEntity(
                        title = title,
                        year = "", 
                        posterUrl = tmdbMatch?.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }, 
                        category = categoryName,
                        region = "English",
                        tmdbId = tmdbMatch?.id?.toLong(),
                        overview = tmdbMatch?.overview,
                        rating = tmdbMatch?.voteAverage
                    )
                )
                if (movieId > 0) {
                    movieDao.insertVideo(
                        com.potflix.data.local.entity.VideoEntity(
                            movieId = movieId,
                            quality = "Tv & Web Series",
                            url = folderUrl,
                            fileName = title // Use the title as fallback file name
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e("SyncWorker", "Failed to process series $title", e)
            }
        }
    }
}
