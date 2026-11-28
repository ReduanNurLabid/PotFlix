package com.potflix.worker

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.potflix.data.local.PotFlixDatabase
import com.potflix.data.local.dao.MovieDao
import com.potflix.data.local.entity.MovieEntity
import com.potflix.data.local.entity.VideoEntity
import com.potflix.data.remote.PotFlixApi
import com.potflix.data.remote.PotFlixScraper
import com.potflix.data.remote.ScrapedEntry
import kotlinx.coroutines.yield

/**
 * Incremental DhakaFlix sync: finds only what changed on the server since the last sync.
 *
 * Every h5ai listing shows each entry's modified time, and a folder's time moves whenever an
 * entry is added, removed or renamed inside it. So starting from each category root we only
 * descend into folders modified after the last sync (the cutoff). Unchanged years, languages and
 * TV buckets cost nothing. Typical sync: a few dozen small listings plus one request per new
 * title, instead of crawling the whole server.
 *
 * Handles: new movies/series, replaced releases (e.g. HDTC -> proper rip, which renames the
 * folder) and renamed series folders ("(TV Series 2024– )" -> "(TV Series 2024–2026)").
 * New episodes/seasons need nothing: episodes are listed live when a series is opened.
 */
class DhakaFlixSync(
    context: Context,
    private val db: PotFlixDatabase,
    private val movieDao: MovieDao,
    private val api: PotFlixApi,
    private val report: suspend (message: String, pct: Float) -> Unit
) {
    private enum class Kind { MOVIE, TV }
    private data class Root(val category: String, val url: String, val kind: Kind)
    private data class Candidate(
        val entry: ScrapedEntry,
        val root: Root,
        val containerUrl: String,
        val siblingKeys: Set<String>
    )

    companion object {
        private const val TAG = "DhakaFlixSync"
        private const val PREFS = "dhakaflix_sync"
        private const val KEY_CUTOFF = "cutoff"

        /**
         * Folders changed after this were not in the bundled JSON. Move it forward whenever the
         * bundled files in assets/database/dhakaflix are regenerated.
         */
        private const val BUNDLE_SNAPSHOT_CUTOFF = "2026-08-15 00:00"
        private const val MAX_DEPTH = 4

        private val ROOTS = listOf(
            Root("Hollywood", "http://172.16.50.7/DHAKA-FLIX-7/English%20Movies/", Kind.MOVIE),
            Root("Hollywood", "http://172.16.50.14/DHAKA-FLIX-14/English%20Movies%20%281080p%29/", Kind.MOVIE),
            Root("Bollywood", "http://172.16.50.14/DHAKA-FLIX-14/Hindi%20Movies/", Kind.MOVIE),
            Root("Animation", "http://172.16.50.14/DHAKA-FLIX-14/Animation%20Movies/", Kind.MOVIE),
            Root("Animation", "http://172.16.50.14/DHAKA-FLIX-14/Animation%20Movies%20%281080p%29/", Kind.MOVIE),
            Root("South Indian", "http://172.16.50.14/DHAKA-FLIX-14/SOUTH%20INDIAN%20MOVIES/", Kind.MOVIE),
            Root("Foreign", "http://172.16.50.7/DHAKA-FLIX-7/Foreign%20Language%20Movies/", Kind.MOVIE),
            Root("Tollywood", "http://172.16.50.7/DHAKA-FLIX-7/Kolkata%20Bangla%20Movies/", Kind.MOVIE),
            Root("TV Series", "http://172.16.50.12/DHAKA-FLIX-12/TV-WEB-Series/", Kind.TV),
            Root("Korean TV Series", "http://172.16.50.14/DHAKA-FLIX-14/KOREAN%20TV%20%26%20WEB%20Series/", Kind.TV)
        )

        /**
         * The bundled JSON tags South Indian, Foreign and IMDb Top 250 files as "Hollywood".
         * Fix labels by where the files actually live. Cheap SQL, safe to run after every sync.
         */
        suspend fun fixCategories(movieDao: MovieDao) {
            try {
                movieDao.relabelCategoryByUrlPrefix("http://172.16.50.14/DHAKA-FLIX-14/SOUTH%20INDIAN%20MOVIES/", "Hollywood", "South Indian")
                movieDao.relabelCategoryByUrlPrefix("http://172.16.50.7/DHAKA-FLIX-7/Foreign%20Language%20Movies/", "Hollywood", "Foreign")
                movieDao.flagImdbTop250ByUrlPrefix("http://172.16.50.14/DHAKA-FLIX-14/IMDb%20Top-250%20Movies/")
            } catch (e: Exception) {
                Log.e(TAG, "Category fix failed", e)
            }
        }
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun decodeKey(url: String): String = try {
        java.net.URLDecoder.decode(url.replace("+", "%2B"), "UTF-8")
    } catch (e: Exception) { url }.trimEnd('/').lowercase()

    private fun normalizeTitle(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    /** A folder that is one movie or one series (vs. a container like "(2026)" or "Hindi Dubbed"). */
    private fun isItemFolder(e: ScrapedEntry): Boolean =
        e.type == "tv" || (e.year != null && e.type != "yearFolder")

    private fun isReachable(): Boolean = try {
        val conn = java.net.URL(ROOTS.first().url).openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "HEAD"
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        val ok = conn.responseCode in 200..399
        conn.disconnect()
        ok
    } catch (e: Exception) { false }

    suspend fun run(): Boolean {
        if (!isReachable()) {
            report("DhakaFlix is not reachable on this network", 100f)
            return false
        }
        val cutoff = prefs.getString(KEY_CUTOFF, null) ?: BUNDLE_SNAPSHOT_CUTOFF
        Log.d(TAG, "Incremental sync, cutoff=$cutoff")

        // What the library already has: folder of every stored DhakaFlix link.
        val knownFolders = HashSet<String>()
        for (u in movieDao.getDhakaFlixVideoUrls()) {
            val folder = if (u.endsWith("/")) u else u.substringBeforeLast('/') + "/"
            knownFolders.add(decodeKey(folder))
        }

        // 1. Walk changed folders only.
        val candidates = mutableListOf<Candidate>()
        var newestSeen = cutoff
        var allRootsOk = true
        for ((i, root) in ROOTS.withIndex()) {
            report("Checking ${root.category} for changes...", i * 40f / ROOTS.size)
            val ok = walk(root.url, root, 0, cutoff, knownFolders, candidates) { m ->
                if (m > newestSeen) newestSeen = m
            }
            if (!ok) allRootsOk = false
            yield()
        }
        Log.d(TAG, "Found ${candidates.size} new or changed titles")

        // 2. Apply them.
        if (candidates.isNotEmpty()) {
            val index = HashMap<String, Long>()
            for (k in movieDao.getMovieKeys()) {
                index[movieKey(k.title, k.year, k.category)] = k.id
            }
            for ((i, c) in candidates.withIndex()) {
                report("Updating ${c.entry.title ?: c.entry.name} (${i + 1}/${candidates.size})",
                    40f + i * 60f / candidates.size)
                try {
                    apply(c, index)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to apply ${c.entry.url}", e)
                }
                yield()
            }
        }

        fixCategories(movieDao)

        // Only move the cutoff forward when every root was listed, so nothing is skipped.
        if (allRootsOk) prefs.edit().putString(KEY_CUTOFF, newestSeen).apply()
        report(
            if (candidates.isEmpty()) "Library is up to date" else "Updated ${candidates.size} titles",
            100f
        )
        return true
    }

    private fun movieKey(title: String, year: String?, category: String?): String {
        val isTv = category?.contains("Series", ignoreCase = true) == true
        // Series: title only (their stored year varies); movies: title + year.
        return if (isTv) "tv|${normalizeTitle(title)}" else "m|${normalizeTitle(title)}|${year?.take(4) ?: ""}"
    }

    /** Returns false if a listing failed (network), so the cutoff is not advanced. */
    private suspend fun walk(
        url: String,
        root: Root,
        depth: Int,
        cutoff: String,
        knownFolders: Set<String>,
        out: MutableList<Candidate>,
        onModified: (String) -> Unit
    ): Boolean {
        val entries = PotFlixScraper.scrapeDirectory(url)
        if (entries.isEmpty()) return false
        val dirs = entries.filter { it.isDirectory }
        val siblingKeys = dirs.map { decodeKey(it.url) }.toSet()
        var ok = true
        for (d in dirs) {
            val modified = d.modified
            if (modified != null) onModified(modified)
            val changed = modified == null || modified >= cutoff
            if (!changed) continue
            if (isItemFolder(d)) {
                if (decodeKey(d.url) !in knownFolders) {
                    out.add(Candidate(d, root, url, siblingKeys))
                }
            } else if (depth < MAX_DEPTH) {
                if (!walk(d.url, root, depth + 1, cutoff, knownFolders, out, onModified)) ok = false
            }
        }
        return ok
    }

    private suspend fun apply(c: Candidate, index: MutableMap<String, Long>) {
        val e = c.entry
        val title = e.title?.takeIf { it.isNotBlank() } ?: return
        val year = e.year?.toString()
            ?: Regex("(19|20)\\d{2}").find(e.seriesInfo ?: "")?.value
        val isTv = c.root.kind == Kind.TV || e.type == "tv"
        val category = c.root.category
        val key = movieKey(title, year, if (isTv) "Series" else category)

        // Network work happens outside the DB transaction.
        val newVideos: List<VideoEntity> = if (isTv) {
            listOf(VideoEntity(movieId = 0, quality = "Folder", url = e.url, fileName = e.name))
        } else {
            val files = PotFlixScraper.scrapeDirectory(e.url).filter { it.isVideo }
            if (files.isEmpty()) return
            files.map { VideoEntity(movieId = 0, quality = it.quality ?: e.quality ?: "720p", url = it.url, fileName = it.name) }
        }

        val existingId = index[key]
        if (existingId != null) {
            // Replaced release / renamed series: add the new link, drop links whose folder
            // disappeared from this same container.
            db.withTransaction {
                for (v in newVideos) {
                    if (movieDao.countVideoForMovie(existingId, v.url!!) == 0) {
                        movieDao.insertVideo(v.copy(movieId = existingId))
                    }
                }
                if (c.siblingKeys.isNotEmpty()) {
                    val containerKey = decodeKey(c.containerUrl)
                    for (old in movieDao.getVideosForMovie(existingId)) {
                        val u = old.url ?: continue
                        val folder = if (u.endsWith("/")) u else u.substringBeforeLast('/') + "/"
                        val folderKey = decodeKey(folder)
                        val parentKey = folderKey.substringBeforeLast('/')
                        if (parentKey == containerKey && folderKey !in c.siblingKeys) {
                            movieDao.deleteVideoById(old.id)
                        }
                    }
                }
            }
            return
        }

        // Brand-new title: fetch metadata, then insert.
        val tmdb = try {
            val results = if (isTv) api.searchTv(title, null).results else api.searchMovie(title, year).results
            results.firstOrNull()
        } catch (ex: Exception) {
            Log.w(TAG, "TMDB lookup failed for $title: ${ex.message}")
            null
        }
        db.withTransaction {
            val id = movieDao.insertMovie(
                MovieEntity(
                    title = title,
                    year = year ?: "",
                    posterUrl = tmdb?.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                    category = category,
                    region = if (isTv) "English" else null,
                    tmdbId = tmdb?.id?.toLong(),
                    overview = tmdb?.overview,
                    rating = tmdb?.voteAverage?.takeIf { it > 0.0 }
                )
            )
            if (id > 0) {
                for (v in newVideos) movieDao.insertVideo(v.copy(movieId = id))
                index[key] = id
            }
        }
    }
}
