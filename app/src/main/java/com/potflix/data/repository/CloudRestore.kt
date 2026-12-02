package com.potflix.data.repository

import android.util.Log
import com.potflix.data.local.dao.LocalMovieDao
import com.potflix.data.local.entity.LocalMovieEntity
import com.potflix.data.remote.FirebaseSyncManager
import com.potflix.domain.model.Movie
import com.potflix.domain.repository.MovieRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Brings a signed-in user's synced watchlist and Continue Watching back onto this device
 * (after a reinstall, on a new phone, or right after signing in). Merges: nothing local is
 * removed, entries that already exist locally are kept as they are.
 */
@Singleton
class CloudRestore @Inject constructor(
    private val firebaseSyncManager: FirebaseSyncManager,
    private val movieRepository: MovieRepository,
    private val localMovieDao: LocalMovieDao
) {
    suspend fun restore(): Int {
        val (history, watchlist) = firebaseSyncManager.fetchCloudData() ?: return 0
        var added = 0

        val localWatchlist = localMovieDao.getWatchlist().first().map { it.url }.toSet()
        for (w in watchlist) {
            val url = w["url"] as? String ?: continue
            if (url in localWatchlist) continue
            localMovieDao.addToWatchlist(
                LocalMovieEntity(
                    url = url,
                    title = w["title"] as? String ?: continue,
                    year = null, quality = null, type = "movie",
                    poster = w["poster"] as? String,
                    backdrop = null, overview = null, rating = null, genres = null, cast = null,
                    language = null, runtime = null,
                    timestamp = (w["timestamp"] as? Number)?.toLong() ?: System.currentTimeMillis()
                )
            )
            added++
        }

        val cloudHistory = history.mapNotNull { h ->
            Movie(
                title = h["title"] as? String ?: return@mapNotNull null,
                url = h["url"] as? String ?: return@mapNotNull null,
                type = "movie",
                poster = h["poster"] as? String,
                playbackPosition = (h["playbackPosition"] as? Number)?.toLong(),
                duration = (h["duration"] as? Number)?.toLong(),
                lastPlayedStreamUrl = h["lastPlayedStreamUrl"] as? String,
                isWatched = h["isWatched"] as? Boolean ?: false,
                updatedAt = (h["timestamp"] as? Number)?.toLong()?.takeIf { it > 0 }
            )
        }
        added += movieRepository.mergeCloudHistory(cloudHistory)
        Log.d("CloudRestore", "Restored $added items from the cloud")
        return added
    }
}
