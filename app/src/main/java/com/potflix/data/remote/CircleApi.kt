package com.potflix.data.remote

import com.potflix.data.local.entity.PreCrawledMovie
import com.potflix.data.local.entity.PreCrawledVideo
import com.potflix.domain.model.Episode
import com.potflix.domain.model.Season
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Circle FTP (BDIX) catalog API. Every title is a "post"; the library stores the post URL and
 * the file link (movie) or seasons/episodes (series) are looked up when played, so files Circle
 * moves or replaces never go stale. Same design as the desktop app (circle.js).
 */
object CircleApi {
    const val API = "http://new.circleftp.net:5000/api"
    private val POST_URL = Regex("""^https?://new\.circleftp\.net(?::5000)?/api/posts/(\d+)""", RegexOption.IGNORE_CASE)
    private val VIDEO = Regex("""\.(mkv|mp4|avi|m4v|webm|mov|ts|wmv|flv)(\?|$)""", RegexOption.IGNORE_CASE)

    /** Circle category id -> library category (matching the DhakaFlix names so rows merge). */
    val CATEGORIES: List<Triple<Int, String, Boolean>> = listOf(
        Triple(6, "Hollywood", false),
        Triple(2, "Bollywood", false),
        Triple(4, "South Indian", false),
        Triple(3, "South Indian Dubbed", false),
        Triple(7, "Hindi Dubbed", false),
        Triple(8, "Foreign", false),
        Triple(1, "Animation", false),
        Triple(20, "Animation Dubbed", false),
        Triple(85, "Documentary", false),
        Triple(9, "TV Series", true),
        Triple(21, "Anime", true),
        Triple(22, "Dubbed TV Series", true),
        Triple(5, "Hindi TV Serials", true),
        Triple(238, "Indian TV Shows", true),
        Triple(15, "WWE", false)
    )

    fun isCirclePost(url: String?): Boolean = url != null && POST_URL.containsMatchIn(url)
    private fun postId(url: String): String? = POST_URL.find(url)?.groupValues?.get(1)

    private fun getJson(url: String, timeoutMs: Int = 15000): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs * 2
        try {
            if (conn.responseCode !in 200..299) throw Exception("Circle API HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Quick check that the catalog API answers (BDIX reachability). */
    fun isReachable(): Boolean = try { getJson("$API/categories", 4000).isNotEmpty() } catch (e: Exception) { false }

    private fun prettyName(name: String): String {
        val n = name.replace(Regex("[._]+"), " ").replace(Regex("\\s+"), " ").trim()
        return if (n.isNotEmpty() && n == n.lowercase()) n.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } else n
    }

    /** All posts of one category as importable library entries (1000 per request). */
    fun fetchCategory(circleId: Int, category: String): List<PreCrawledMovie> {
        val out = mutableListOf<PreCrawledMovie>()
        val seen = HashSet<Long>()
        var page = 1
        while (page < 200) {
            val j = JSONObject(getJson("$API/posts?page=$page&limit=1000&category=$circleId"))
            val posts = j.optJSONArray("posts") ?: JSONArray()
            for (i in 0 until posts.length()) {
                val p = posts.getJSONObject(i)
                val id = p.optLong("id")
                val type = p.optString("type")
                if (!seen.add(id) || (type != "series" && type != "singleVideo")) continue
                val title = prettyName(p.optString("name").ifBlank { p.optString("title") })
                if (title.isBlank()) continue
                val year = p.optString("year").trim().takeIf { it.matches(Regex("\\d{4}")) }
                val isTv = type == "series"
                val url = "$API/posts/$id"
                val quality = if (isTv) "Folder" else (p.optString("quality").takeIf { it.isNotBlank() && it != "null" }
                    ?.let { Regex("(2160p|4k|1080p|720p|480p)", RegexOption.IGNORE_CASE).find(it)?.value?.lowercase() } ?: "1080p")
                out += PreCrawledMovie(
                    title = title, year = year, category = category,
                    posterUrl = p.optString("imageSm").takeIf { it.isNotBlank() && it != "null" }?.let { "http://new.circleftp.net:5000/uploads/$it" },
                    tmdbId = null, overview = null, rating = null, isTvSeries = isTv,
                    videos = listOf(PreCrawledVideo(name = title, url = url, quality = quality)),
                    url = url
                )
            }
            val pages = j.optJSONObject("pagination")?.optInt("pages") ?: 1
            if (page >= pages || posts.length() == 0) break
            page++
        }
        return out
    }

    private fun fetchPost(url: String): JSONObject {
        val id = postId(url) ?: throw IllegalArgumentException("Not a Circle post: $url")
        return JSONObject(getJson("$API/posts/$id"))
    }

    private fun fileName(url: String) = try { URLDecoder.decode(url.substringBefore('?').substringAfterLast('/'), "UTF-8") } catch (e: Exception) { url.substringAfterLast('/') }

    /** Direct file link of a movie post. */
    fun movieFile(postUrl: String): String? {
        val content = fetchPost(postUrl).opt("content")
        return (content as? String)?.takeIf { VIDEO.containsMatchIn(it) }
    }

    /** Seasons and episodes of a series post. */
    fun seasons(postUrl: String): List<Season> {
        val content = fetchPost(postUrl).optJSONArray("content") ?: return emptyList()
        val seasons = mutableListOf<Season>()
        for (si in 0 until content.length()) {
            val s = content.optJSONObject(si) ?: continue
            val label = s.optString("seasonName", "Season ${si + 1}").replace(Regex("^Seaso\\s", RegexOption.IGNORE_CASE), "Season ")
            val num = Regex("\\d+").find(label)?.value?.toIntOrNull() ?: (si + 1)
            val eps = s.optJSONArray("episodes") ?: continue
            val list = mutableListOf<Episode>()
            for (ei in 0 until eps.length()) {
                val e = eps.optJSONObject(ei) ?: continue
                val link = e.optString("link").takeIf { it.isNotBlank() } ?: continue
                val name = fileName(link)
                val m = Regex("S(\\d{1,2})E(\\d{1,3})", RegexOption.IGNORE_CASE).find(name)
                    ?: Regex("S:?(\\d{1,2})\\s*E:?(\\d{1,3})", RegexOption.IGNORE_CASE).find(e.optString("title"))
                val epNum = m?.groupValues?.get(2)?.toIntOrNull() ?: (ei + 1)
                list += Episode(
                    title = "Episode $epNum", url = link,
                    season = m?.groupValues?.get(1)?.toIntOrNull() ?: num, number = epNum,
                    quality = Regex("(2160p|1080p|720p|480p)", RegexOption.IGNORE_CASE).find(name)?.value
                )
            }
            if (list.isNotEmpty()) seasons += Season(name = label, number = num, episodes = list.sortedBy { it.number ?: 0 })
        }
        return seasons.sortedBy { it.number }
    }
}
