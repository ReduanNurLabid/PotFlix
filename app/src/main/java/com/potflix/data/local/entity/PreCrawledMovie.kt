package com.potflix.data.local.entity

import androidx.annotation.Keep

@Keep
data class PreCrawledVideo(
    val name: String,
    val url: String,
    val quality: String
)

/**
 * One entry of a bundled pre-crawled database (the JSON files under assets/database/{server}).
 *
 * Two JSON shapes exist and both must be supported:
 *  - Nagordola: a `videos` array (one entry per file/quality) and `isTvSeries`.
 *  - DhakaFlix: a single flat `url` (file for movies, folder for series), no `videos`.
 *
 * Gson ignores Kotlin nullability, so missing fields arrive as null even when declared
 * non-null. Always read videos through [resolvedVideos], never `videos` directly.
 */
@Keep
data class PreCrawledMovie(
    val title: String,
    val year: String?,
    val category: String,
    val posterUrl: String?,
    val tmdbId: Long?,
    val overview: String?,
    val rating: Double?,
    val isTvSeries: Boolean = false,
    val videos: List<PreCrawledVideo>? = null,
    val url: String? = null
) {
    fun resolvedVideos(): List<PreCrawledVideo> {
        val list = videos
        if (!list.isNullOrEmpty()) return list

        val flatUrl = url?.takeIf { it.isNotBlank() } ?: return emptyList()
        val decoded = try { java.net.URLDecoder.decode(flatUrl, "UTF-8") } catch (e: Exception) { flatUrl }
        val isFolder = flatUrl.endsWith("/")
        val name = decoded.trimEnd('/').substringAfterLast('/')
        val quality = if (isFolder && category.contains("Series", ignoreCase = true)) {
            "Folder"
        } else {
            Regex("(2160p|4k|1080p|720p|480p)", RegexOption.IGNORE_CASE).find(decoded)
                ?.value?.lowercase()?.let { if (it == "2160p") "4k" else it } ?: "720p"
        }
        return listOf(PreCrawledVideo(name = name, url = flatUrl, quality = quality))
    }
}
