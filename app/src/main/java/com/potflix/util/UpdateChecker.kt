package com.potflix.util

import android.util.Log
import com.potflix.BuildConfig
import com.potflix.presentation.settings.AppUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Finds a newer PotFlix release: the latest GitHub release first, update.json as a fallback.
 * Used by the Settings "Check for updates" button and the automatic daily check on Home.
 */
object UpdateChecker {
    private const val RELEASES_API = "https://api.github.com/repos/ReduanNurLabid/PotFlix/releases/latest"
    private val UPDATE_JSON_URLS = listOf(
        "https://raw.githubusercontent.com/ReduanNurLabid/PotFlix/android/update.json",
        "https://raw.githubusercontent.com/ReduanNurLabid/PotFlix/main/update.json"
    )

    private val client by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /** Returns the update if one is newer than this build, else null (also on network errors). */
    suspend fun check(): AppUpdate? = withContext(Dispatchers.IO) {
        fromGitHub() ?: fromUpdateJson()
    }

    private fun fromGitHub(): AppUpdate? = try {
        val request = okhttp3.Request.Builder()
            .url(RELEASES_API)
            .header("Accept", "application/vnd.github.v3+json")
            .header("User-Agent", "PotFlix-Android-App")
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string()
            if (!response.isSuccessful || body.isNullOrBlank()) return@use null
            val json = com.google.gson.JsonParser.parseString(body).asJsonObject
            val tagName = json.get("tag_name")?.asString ?: ""
            if (!isNewerVersion(tagName, BuildConfig.VERSION_NAME)) return@use null

            var arm64: String? = null
            var armV7: String? = null
            var universal: String? = null
            var anyApk: String? = null
            json.getAsJsonArray("assets")?.forEach { el ->
                val o = el.asJsonObject
                val name = o.get("name")?.asString ?: ""
                val url = o.get("browser_download_url")?.asString ?: ""
                when {
                    name.contains("arm64-v8a", true) -> arm64 = url
                    name.contains("armeabi-v7a", true) -> armV7 = url
                    name.contains("universal", true) -> universal = url
                    name.endsWith(".apk", true) && anyApk == null -> anyApk = url
                }
            }
            AppUpdate(
                versionCode = parseVersionCode(tagName),
                versionName = tagName.replace(Regex("[^0-9.]"), "").trim('.')
                    .ifEmpty { json.get("name")?.asString ?: tagName },
                apkUrl = arm64 ?: armV7 ?: universal ?: anyApk
                    ?: "https://github.com/ReduanNurLabid/PotFlix/releases/latest",
                apkUrlArm64 = arm64,
                apkUrlArmV7 = armV7,
                apkUrlUniversal = universal,
                releaseNotes = json.get("body")?.asString
                    ?: "New version available with improvements and fixes."
            )
        }
    } catch (e: Exception) {
        Log.w("UpdateChecker", "GitHub check failed: ${e.message}")
        null
    }

    private fun fromUpdateJson(): AppUpdate? {
        for (url in UPDATE_JSON_URLS) {
            try {
                client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { response ->
                    val body = response.body?.string()
                    if (response.isSuccessful && !body.isNullOrBlank()) {
                        val update = com.google.gson.Gson().fromJson(body, AppUpdate::class.java)
                        if (update.versionCode > BuildConfig.VERSION_CODE ||
                            isNewerVersion(update.versionName, BuildConfig.VERSION_NAME)
                        ) return update
                        return null // reachable and not newer: no need to try the next URL
                    }
                }
            } catch (e: Exception) {
                Log.w("UpdateChecker", "update.json check failed for $url: ${e.message}")
            }
        }
        return null
    }

    fun isNewerVersion(remote: String, current: String): Boolean {
        val r = remote.replace(Regex("[^0-9.]"), "").split(".").mapNotNull { it.toIntOrNull() }
        val c = current.replace(Regex("[^0-9.]"), "").split(".").mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(r.size, c.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = c.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private fun parseVersionCode(version: String): Int {
        val p = version.replace(Regex("[^0-9.]"), "").split(".").mapNotNull { it.toIntOrNull() }
        return when (p.size) {
            3 -> p[0] * 100 + p[1] * 10 + p[2]
            2 -> p[0] * 100 + p[1] * 10
            1 -> p[0]
            else -> BuildConfig.VERSION_CODE + 1
        }
    }
}
