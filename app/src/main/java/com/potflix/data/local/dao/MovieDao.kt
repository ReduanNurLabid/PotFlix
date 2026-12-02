package com.potflix.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.potflix.data.local.entity.CategoryEntity
import com.potflix.data.local.entity.MovieEntity
import com.potflix.data.local.entity.MovieWithDetails
import com.potflix.data.local.entity.GenreEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MovieDao {
    
    @Transaction
    @Query("SELECT * FROM movies WHERE category = :category GROUP BY title, year ORDER BY CAST(year AS INTEGER) DESC, COALESCE(rating, 0.0) DESC, id DESC LIMIT :limit")
    suspend fun getRandomMoviesByCategory(category: String, limit: Int): List<MovieWithDetails>

    @Transaction
    @Query("SELECT * FROM movies WHERE is_imdb_top_250 = 1 GROUP BY title, year ORDER BY COALESCE(rating, 0.0) DESC, CAST(year AS INTEGER) DESC LIMIT :limit")
    suspend fun getImdbTop250Movies(limit: Int): List<MovieWithDetails>

    @Transaction
    @Query("SELECT * FROM movies GROUP BY title, year ORDER BY CAST(year AS INTEGER) DESC, COALESCE(rating, 0.0) DESC, id DESC LIMIT :limit")
    suspend fun getRandomMoviesAll(limit: Int): List<MovieWithDetails>

    @Transaction
    @Query("SELECT * FROM movies WHERE category NOT LIKE '%Series%' AND category NOT LIKE 'tvshows%' AND CAST(year AS INTEGER) >= :minYear GROUP BY title, year ORDER BY COALESCE(rating, 0.0) DESC, year DESC LIMIT :limit")
    suspend fun getRecentHighRatedMovies(minYear: Int, limit: Int): List<MovieWithDetails>
    
    @Transaction
    @Query("SELECT * FROM movies WHERE (category LIKE '%Series%' OR category LIKE 'tvshows%') AND CAST(year AS INTEGER) >= :minYear GROUP BY title, year ORDER BY COALESCE(rating, 0.0) DESC, year DESC LIMIT :limit")
    suspend fun getRecentHighRatedTv(minYear: Int, limit: Int): List<MovieWithDetails>

    @Transaction
    @Query("SELECT * FROM movies WHERE CAST(year AS INTEGER) >= :minYear GROUP BY title, year ORDER BY COALESCE(rating, 0.0) DESC, year DESC LIMIT :limit")
    suspend fun getRecentHighRatedAll(minYear: Int, limit: Int): List<MovieWithDetails>

    @Transaction
    @Query("SELECT * FROM movies WHERE tmdb_id IN (:tmdbIds) AND (category LIKE '%Series%' OR category LIKE 'tvshows%')")
    suspend fun getTvSeriesByTmdbIds(tmdbIds: List<Long>): List<MovieWithDetails>

    @Transaction
    @Query("SELECT * FROM movies WHERE tmdb_id IN (:tmdbIds) AND category NOT LIKE '%Series%' AND category NOT LIKE 'tvshows%'")
    suspend fun getMoviesByTmdbIds(tmdbIds: List<Long>): List<MovieWithDetails>

    @Transaction
    @Query("SELECT * FROM movies WHERE tmdb_id IN (:tmdbIds)")
    suspend fun getAllByTmdbIds(tmdbIds: List<Long>): List<MovieWithDetails>

    @Transaction
    @Query("""
        SELECT * FROM movies 
        WHERE (title LIKE '%' || :query || '%' COLLATE NOCASE 
           OR overview LIKE '%' || :query || '%' COLLATE NOCASE)
        GROUP BY title, year
        ORDER BY 
            CASE WHEN title LIKE :query COLLATE NOCASE THEN 0 
                 WHEN title LIKE :query || '%' COLLATE NOCASE THEN 1 
                 ELSE 2 END,
            year DESC 
        LIMIT 100
    """)
    suspend fun searchMovies(query: String): List<MovieWithDetails>

    @Transaction
    @Query("SELECT * FROM movies WHERE title IN (:titles) GROUP BY title, year")
    suspend fun getMoviesByTitles(titles: List<String>): List<MovieWithDetails>

    @Transaction
    @Query("SELECT * FROM movies WHERE id = :movieId LIMIT 1")
    suspend fun getMovieById(movieId: Long): MovieWithDetails?

    @Query("SELECT COUNT(*) FROM movies")
    suspend fun getMovieCount(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMovie(movie: MovieEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGenres(genres: List<com.potflix.data.local.entity.GenreEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGenre(genre: com.potflix.data.local.entity.GenreEntity): Long

    @Query("SELECT * FROM genres WHERE name = :name LIMIT 1")
    suspend fun getGenreByName(name: String): com.potflix.data.local.entity.GenreEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMovieGenreCrossRef(crossRef: com.potflix.data.local.entity.MovieGenreCrossRef)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertVideo(video: com.potflix.data.local.entity.VideoEntity)

    // ---- Incremental DhakaFlix sync & category fixes ----

    @Query("SELECT url FROM videos WHERE url LIKE 'http://172.16.50.%'")
    suspend fun getDhakaFlixVideoUrls(): List<String>

    @Query("SELECT id, title, year, category FROM movies")
    suspend fun getMovieKeys(): List<com.potflix.data.local.entity.MovieKey>

    @Query("SELECT * FROM videos WHERE movie_id = :movieId")
    suspend fun getVideosForMovie(movieId: Long): List<com.potflix.data.local.entity.VideoEntity>

    @Query("DELETE FROM videos WHERE id = :videoId")
    suspend fun deleteVideoById(videoId: Long)

    /** Re-labels movies that only live under [urlPrefix] (e.g. South Indian files tagged "Hollywood"). */
    @Query("""
        UPDATE movies SET category = :newCategory
        WHERE category = :oldCategory
          AND id IN (SELECT movie_id FROM videos WHERE url LIKE :urlPrefix || '%')
          AND id NOT IN (SELECT movie_id FROM videos WHERE url LIKE '%/English%20Movies%')
    """)
    suspend fun relabelCategoryByUrlPrefix(urlPrefix: String, oldCategory: String, newCategory: String): Int

    @Query("UPDATE movies SET is_imdb_top_250 = 1 WHERE is_imdb_top_250 = 0 AND id IN (SELECT movie_id FROM videos WHERE url LIKE :urlPrefix || '%')")
    suspend fun flagImdbTop250ByUrlPrefix(urlPrefix: String): Int

    // ---- Title cleanup ----

    @Query("SELECT id, title, year, category FROM movies WHERE title GLOB '[0-9]*'")
    suspend fun getNumberLedMovieKeys(): List<com.potflix.data.local.entity.MovieKey>

    @Query("SELECT id FROM movies WHERE title = :title AND year = :year AND id != :excludeId LIMIT 1")
    suspend fun findOtherMovieId(title: String, year: String?, excludeId: Long): Long?

    @Query("UPDATE movies SET title = :title WHERE id = :movieId")
    suspend fun updateTitle(movieId: Long, title: String)

    @Query("UPDATE videos SET movie_id = :toMovieId WHERE movie_id = :fromMovieId")
    suspend fun moveVideos(fromMovieId: Long, toMovieId: Long)

    @Query("DELETE FROM movie_genres WHERE movie_id = :movieId")
    suspend fun deleteGenreRefs(movieId: Long)

    @Query("DELETE FROM movies WHERE id = :movieId")
    suspend fun deleteMovieById(movieId: Long)

    // ---- Community corrections ----

    @Query("SELECT m.id, m.title, m.year, m.category FROM movies m WHERE m.id IN (SELECT movie_id FROM videos WHERE url = :url)")
    suspend fun getMovieKeysByVideoUrl(url: String): List<com.potflix.data.local.entity.MovieKey>

    @Query("SELECT movie_id AS movieId, url FROM videos")
    suspend fun getAllVideoLinks(): List<com.potflix.data.local.entity.VideoLink>

    @Query("UPDATE movies SET title = :title, tmdb_id = :tmdbId, poster_url = COALESCE(:posterUrl, poster_url), overview = COALESCE(:overview, overview), rating = COALESCE(:rating, rating) WHERE id = :movieId")
    suspend fun applyCommunityMatch(movieId: Long, title: String, tmdbId: Long, posterUrl: String?, overview: String?, rating: Double?)

    @Query("SELECT COUNT(*) FROM movies WHERE is_imdb_top_250 = 1")
    suspend fun getImdbTop250Count(): Int

    @Transaction
    @Query("SELECT m.* FROM movies m JOIN videos v ON m.id = v.movie_id WHERE v.url = :url LIMIT 1")
    suspend fun getMovieByVideoUrl(url: String): MovieWithDetails?

    @Query("UPDATE videos SET url = :newUrl, file_name = :newFileName WHERE url = :oldUrl")
    suspend fun replaceVideoUrl(oldUrl: String, newUrl: String, newFileName: String)

    @Query("SELECT COUNT(*) FROM videos WHERE movie_id = :movieId AND url = :url")
    suspend fun countVideoForMovie(movieId: Long, url: String): Int

    @Query("SELECT id FROM movies WHERE title = :title AND year = :year LIMIT 1")
    suspend fun getMovieIdByTitleAndYear(title: String, year: String?): Long?

    // Categories (Legacy - we can keep this for any dynamic categories they had)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<CategoryEntity>)
    
    @Query("SELECT * FROM categories")
    suspend fun getCategories(): List<CategoryEntity>
    
    @Query("SELECT DISTINCT category FROM movies WHERE category IS NOT NULL AND category != ''")
    suspend fun getDistinctCategories(): List<String>
    
    @Query("SELECT COUNT(*) FROM movies WHERE category = :category")
    suspend fun getCountForCategory(category: String): Int

    @Query("SELECT COUNT(*) FROM movies WHERE category = :category AND year = :year")
    suspend fun getCountForCategoryAndYear(category: String, year: String): Int
    
    @Query("SELECT * FROM categories")
    fun getCategoriesFlow(): Flow<List<CategoryEntity>>

    // New Genre Queries
    @Query("SELECT * FROM genres ORDER BY name ASC")
    suspend fun getAllGenres(): List<GenreEntity>

    @Transaction
    @Query("""
        SELECT m.* FROM movies m
        INNER JOIN movie_genres mg ON m.id = mg.movie_id
        INNER JOIN genres g ON mg.genre_id = g.id
        WHERE g.id = :genreId AND m.category NOT LIKE '%Series%' AND m.category NOT LIKE 'tvshows%'
        GROUP BY m.title, m.year
        ORDER BY CAST(m.year AS INTEGER) DESC, COALESCE(m.rating, 0.0) DESC, m.id DESC
        LIMIT :limit
    """)
    suspend fun getMoviesByGenreId(genreId: Long, limit: Int): List<MovieWithDetails>

    @Transaction
    @Query("""
        SELECT m.* FROM movies m
        INNER JOIN movie_genres mg ON m.id = mg.movie_id
        INNER JOIN genres g ON mg.genre_id = g.id
        WHERE g.id = :genreId AND (m.category LIKE '%Series%' OR m.category LIKE 'tvshows%')
        GROUP BY m.title, m.year
        ORDER BY CAST(m.year AS INTEGER) DESC, COALESCE(m.rating, 0.0) DESC, m.id DESC
        LIMIT :limit
    """)
    suspend fun getTvSeriesByGenreId(genreId: Long, limit: Int): List<MovieWithDetails>

    @Query("""
        UPDATE movies SET 
            tmdb_id = :tmdbId, 
            title = CASE WHEN :newTitle IS NOT NULL AND :newTitle != '' THEN :newTitle ELSE title END,
            overview = COALESCE(:overview, overview), 
            poster_url = COALESCE(:posterUrl, poster_url), 
            rating = COALESCE(:rating, rating),
            year = COALESCE(:newYear, year)
        WHERE id IN (SELECT movie_id FROM videos WHERE url = :videoUrl)
           OR (title = :originalTitle AND (:year IS NULL OR year = :year OR year = '' OR year IS NULL))
    """)
    /** Fixes every copy of the title (the same movie can be in the library once per server), not just one row. */
    suspend fun updateMovieTmdbInfo(
        newYear: String?,
        videoUrl: String,
        originalTitle: String,
        year: String?,
        newTitle: String?,
        tmdbId: Long,
        overview: String?,
        posterUrl: String?,
        rating: Double?
    ): Int

    @Transaction
    @Query("SELECT * FROM movies WHERE title = :title LIMIT 1")
    suspend fun getMovieByTitle(title: String): MovieWithDetails?

    @Transaction
    @Query("""
        SELECT m.* FROM movies m 
        LEFT JOIN videos v ON m.id = v.movie_id 
        WHERE v.url = :videoUrl OR m.title = :title 
        LIMIT 1
    """)
    suspend fun getMovieByUrlOrTitle(videoUrl: String, title: String): MovieWithDetails?
}
