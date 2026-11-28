package com.potflix.data.remote.dto

import com.google.gson.annotations.SerializedName

data class TheIntroDbResponse(
    @SerializedName("tmdb_id") val tmdbId: Long? = null,
    @SerializedName("type") val type: String? = null,
    @SerializedName("season") val season: Int? = null,
    @SerializedName("episode") val episode: Int? = null,
    @SerializedName("intro") val intro: List<SegmentTimestampDto>? = null,
    @SerializedName("recap") val recap: List<SegmentTimestampDto>? = null,
    @SerializedName("credits") val credits: List<SegmentTimestampDto>? = null,
    @SerializedName("preview") val preview: List<SegmentTimestampDto>? = null
)

data class SegmentTimestampDto(
    @SerializedName("start_ms") val startMs: Long? = null,
    @SerializedName("end_ms") val endMs: Long? = null
)
