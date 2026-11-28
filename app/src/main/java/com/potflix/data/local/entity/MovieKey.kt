package com.potflix.data.local.entity

/** Lightweight projection of a movie row, used to match server folders to library titles. */
data class MovieKey(
    val id: Long,
    val title: String,
    val year: String?,
    val category: String?
)
