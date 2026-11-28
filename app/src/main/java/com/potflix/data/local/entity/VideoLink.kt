package com.potflix.data.local.entity

/** Lightweight (movie id, video url) pair. */
data class VideoLink(
    val movieId: Long,
    val url: String?
)
