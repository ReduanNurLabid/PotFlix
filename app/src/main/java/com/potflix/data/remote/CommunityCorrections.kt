package com.potflix.data.remote

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.google.firebase.Timestamp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.potflix.data.local.PotFlixDatabase
import com.potflix.data.local.dao.MovieDao
import com.potflix.util.TitleCleaner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Crowd-sourced TMDB fixes: when someone corrects a title, everyone gets it.
 *
 * - Each signed-in user has one vote per title (Firestore doc "<keyHash>_<uid>").
 * - Devices download only votes newer than their last check (one read per new vote), keep a
 *   local tally, and apply the match with the most votes (ties: the newest) to their library.
 * - A title is identified by its *server folder name* (cleaned title + year), not by URL or by
 *   the editable title, so a fix survives link repairs, new releases and other users' edits.
 */
@Singleton
class CommunityCorrections @Inject constructor(
    @ApplicationContext private val context: Context,
    private val firebaseSyncManager: FirebaseSyncManager,
    private val movieDao: MovieDao,
    private val db: PotFlixDatabase,
    private val api: PotFlixApi
) {
    @androidx.annotation.Keep // stored with Gson; R8 must not rename the fields
    private data class Vote(
        val tmdbId: Long,
        val title: String,
        val type: String?,
        val poster: String?,
        val overview: String?,
        val rating: Double?,
        val ts: Long
    )

    companion object {
        private const val TAG = "CommunityCorrections"
        private const val PREFS = "community_corrections"
        private const val MIN_INTERVAL_MS = 6 * 60 * 60 * 1000L // at most every 6 hours
        /** Different users that must pick the same match before it's applied for everyone. */
        private const val MIN_AGREEING_VOTES = 2
        private val VIDEO_EXT = setOf("mkv", "mp4", "avi", "webm", "ts", "m4v", "mov")

        fun hash(s: String): String = java.security.MessageDigest.getInstance("MD5")
            .digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        /** "ironman|2008" from any link inside the movie's folder (or the series folder itself). */
        fun keyForUrl(url: String): String? {
            val trimmed = url.trimEnd('/')
            val last = trimmed.substringAfterLast('/')
            val isFile = !url.endsWith("/") && last.substringAfterLast('.', "").lowercase() in VIDEO_EXT
            val folderRaw = if (isFile) trimmed.substringBeforeLast('/').substringAfterLast('/') else last
            val folder = try {
                java.net.URLDecoder.decode(folderRaw.replace("+", "%2B"), "UTF-8")
            } catch (e: Exception) { folderRaw }
            if (folder.isBlank()) return null
            val parsed = PotFlixScraper.parseMovieName(folder, url, true)
            val title = TitleCleaner.clean(parsed.title ?: folder)
            val year = parsed.year?.toString()
                ?: Regex("(19|20)\\d{2}").find(parsed.seriesInfo ?: "")?.value ?: ""
            val norm = title.lowercase().replace(Regex("[^a-z0-9]"), "")
            return if (norm.isEmpty()) null else "$norm|$year"
        }
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val votesFile = File(context.filesDir, "community_votes.json")

    private fun loadVotes(): MutableMap<String, MutableMap<String, Vote>> = try {
        if (!votesFile.exists()) mutableMapOf() else {
            val type = object : TypeToken<MutableMap<String, MutableMap<String, Vote>>>() {}.type
            gson.fromJson(votesFile.readText(), type) ?: mutableMapOf()
        }
    } catch (e: Exception) { mutableMapOf() }

    private fun saveVotes(votes: Map<String, Map<String, Vote>>) {
        try { votesFile.writeText(gson.toJson(votes)) } catch (e: Exception) { Log.e(TAG, "save failed", e) }
    }

    /** Downloads new votes and applies winning matches. Safe to call often (throttled). */
    suspend fun pullAndApply(force: Boolean = false): Int = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong("last_pull_ms", 0L) < MIN_INTERVAL_MS) return@withContext 0

        val votes = loadVotes()
        val touched = mutableSetOf<String>()
        var sinceSec = prefs.getLong("since_sec", 0L)
        var sinceNanos = prefs.getInt("since_nanos", 0)
        try {
            while (true) {
                val page = firebaseSyncManager.communityCorrections()
                    .whereGreaterThan("timestamp", Timestamp(sinceSec, sinceNanos))
                    .orderBy("timestamp")
                    .limit(300)
                    .get().await()
                if (page.isEmpty) break
                for (doc in page.documents) {
                    val ts = doc.getTimestamp("timestamp") ?: continue
                    val url = doc.getString("url") ?: ""
                    val key = doc.getString("key") ?: keyForUrl(url) ?: continue
                    val tmdbId = doc.getLong("suggestedTmdbId") ?: continue
                    val uid = doc.getString("submittedBy") ?: doc.id
                    votes.getOrPut(key) { mutableMapOf() }[uid] = Vote(
                        tmdbId = tmdbId,
                        title = doc.getString("suggestedTitle") ?: continue,
                        type = doc.getString("type"),
                        poster = doc.getString("poster"),
                        overview = doc.getString("overview"),
                        rating = doc.getDouble("rating"),
                        ts = ts.seconds
                    )
                    touched += key
                    sinceSec = ts.seconds
                    sinceNanos = ts.nanoseconds
                }
                if (page.size() < 300) break
            }
        } catch (e: Exception) {
            Log.w(TAG, "Download failed: ${e.message}")
        }

        prefs.edit()
            .putLong("last_pull_ms", now)
            .putLong("since_sec", sinceSec)
            .putInt("since_nanos", sinceNanos)
            .apply()
        if (touched.isEmpty()) return@withContext 0
        saveVotes(votes)

        // Winner per title. Your own fix always wins on your device. Otherwise a match is only
        // applied when at least MIN_AGREEING_VOTES different people chose it (and it has the most
        // votes, ties broken by the newest), so one wrong or malicious vote can't relabel a title
        // for everyone.
        val me = firebaseSyncManager.currentUid
        val winners = touched.mapNotNull { key ->
            val byUser = votes[key] ?: return@mapNotNull null
            byUser[me]?.let { return@mapNotNull key to it }
            val byId = byUser.values.groupBy { it.tmdbId }
            val best = byId.values.maxWithOrNull(compareBy({ it.size }, { g -> g.maxOf { it.ts } }))
                ?: return@mapNotNull null
            if (best.size < MIN_AGREEING_VOTES) return@mapNotNull null
            key to best.maxByOrNull { it.ts }!!
        }.toMap()

        // Which local movies each touched title maps to (by their links' folder names).
        val movieIdsByKey = mutableMapOf<String, MutableSet<Long>>()
        for (link in movieDao.getAllVideoLinks()) {
            val u = link.url ?: continue
            val k = keyForUrl(u) ?: continue
            if (k in winners) movieIdsByKey.getOrPut(k) { mutableSetOf() } += link.movieId
        }

        var applied = 0
        for ((key, vote) in winners) {
            val ids = movieIdsByKey[key] ?: continue
            var poster = vote.poster
            var overview = vote.overview
            var rating = vote.rating
            if (poster == null) {
                // Older votes carry no metadata: fetch it once.
                try {
                    val d = if (vote.type.equals("tv", true)) api.getTvDetail(vote.tmdbId.toInt())
                            else api.getMovieDetail(vote.tmdbId.toInt())
                    poster = d.poster_path?.let { "https://image.tmdb.org/t/p/w500$it" }
                    overview = overview ?: d.overview
                    rating = rating ?: d.vote_average
                } catch (e: Exception) { /* keep what we have */ }
            }
            db.withTransaction {
                for (id in ids) movieDao.applyCommunityMatch(id, vote.title, vote.tmdbId, poster, overview, rating)
            }
            applied += ids.size
        }
        Log.d(TAG, "Applied ${winners.size} community fixes to $applied titles")
        applied
    }
}
