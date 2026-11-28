package com.potflix.worker

import android.util.Log
import androidx.room.withTransaction
import com.potflix.data.local.PotFlixDatabase
import com.potflix.data.local.dao.MovieDao
import com.potflix.util.TitleCleaner

/** Cheap, idempotent fixes applied to the local library after every import/sync. */
object LibraryMaintenance {

    /**
     * Strips collection numbering from titles already in the DB ("01 - Iron Man" -> "Iron Man").
     * If the clean title already exists for the same year (e.g. the 1080p copy), the numbered row
     * is merged into it so the movie shows once with all its qualities.
     */
    suspend fun cleanNumberedTitles(db: PotFlixDatabase, movieDao: MovieDao): Int {
        var changed = 0
        try {
            val rows = movieDao.getNumberLedMovieKeys()
            db.withTransaction {
                for (row in rows) {
                    val clean = TitleCleaner.clean(row.title)
                    if (clean == row.title) continue
                    val other = movieDao.findOtherMovieId(clean, row.year, row.id)
                    if (other != null) {
                        movieDao.moveVideos(row.id, other)
                        movieDao.deleteGenreRefs(row.id)
                        movieDao.deleteMovieById(row.id)
                    } else {
                        movieDao.updateTitle(row.id, clean)
                    }
                    changed++
                }
            }
        } catch (e: Exception) {
            Log.e("LibraryMaintenance", "Title cleanup failed", e)
        }
        return changed
    }
}
