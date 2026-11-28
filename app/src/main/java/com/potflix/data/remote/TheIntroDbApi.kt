package com.potflix.data.remote

import com.potflix.data.remote.dto.TheIntroDbResponse
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

interface TheIntroDbApi {
    companion object {
        const val BASE_URL = "https://api.theintrodb.org/v3/"
        const val DEFAULT_API_KEY = "theintrodb:user_3IxyejChMBnrAhVVD2XRm1woD6s:tSouOzot8E_HSE1rzSn7kgytYNrssfsN9HbU9g1uDy0"
    }

    @GET("media")
    suspend fun getMediaTimestamps(
        @Header("Authorization") authHeader: String = "Bearer $DEFAULT_API_KEY",
        @Query("tmdb_id") tmdbId: Long? = null,
        @Query("imdb_id") imdbId: String? = null,
        @Query("tvdb_id") tvdbId: Long? = null,
        @Query("season") season: Int? = null,
        @Query("episode") episode: Int? = null,
        @Query("duration_ms") durationMs: Long? = null
    ): Response<TheIntroDbResponse>
}
