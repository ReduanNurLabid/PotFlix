package com.potflix.util

import com.potflix.data.local.preferences.ServerConfig
import com.potflix.data.local.preferences.ServerType
import java.net.HttpURLConnection
import java.net.URL

/**
 * One reachability rule for every screen (onboarding, settings).
 *
 * Nagordola's CDN answers instantly with "403 Forbidden" to anyone outside its BDIX network, so
 * "the server responded" is not enough: an AList server only counts as reachable when its API
 * returns HTTP 200 with an AList success body ({"code":200,...}).
 */
object ServerReachability {

    /** Blocking; call from a background thread. */
    fun isReachable(server: ServerConfig, timeoutMs: Int = 3000): Boolean = try {
        when (server.type) {
            ServerType.ALIST -> {
                val conn = URL(server.baseUrl.trimEnd('/') + "/api/fs/list").openConnection() as HttpURLConnection
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.outputStream.use {
                    it.write("{\"path\":\"/\",\"password\":\"\",\"page\":1,\"per_page\":1}".toByteArray())
                }
                val ok = conn.responseCode == 200 &&
                    conn.inputStream.bufferedReader().use { it.readText() }
                        .replace(" ", "").contains("\"code\":200")
                conn.disconnect()
                ok
            }
            ServerType.CIRCLE -> com.potflix.data.remote.CircleApi.isReachable()
            ServerType.FTP -> {
                // DhakaFlix content hosts (the config's base host is only a landing page).
                val conn = URL("http://172.16.50.7/DHAKA-FLIX-7/").openConnection() as HttpURLConnection
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.requestMethod = "HEAD"
                val ok = conn.responseCode in 200..399
                conn.disconnect()
                ok
            }
        }
    } catch (e: Exception) {
        false
    }
}
