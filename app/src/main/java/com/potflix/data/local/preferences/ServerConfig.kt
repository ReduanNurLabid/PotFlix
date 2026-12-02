package com.potflix.data.local.preferences

enum class ServerType { FTP, ALIST, CIRCLE }

data class ServerConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val type: ServerType,
    val isBuiltIn: Boolean
) {
    companion object {
        val DHAKAFLIX = ServerConfig(
            id = "dhakaflix",
            name = "DhakaFlix (BDIX)",
            baseUrl = "http://172.16.50.4/", // Not strictly used for rewriting since paths already contain IPs
            type = ServerType.FTP,
            isBuiltIn = true
        )

        val NAGORDOLA = ServerConfig(
            id = "nagordola",
            name = "Nagordola (BDIX)",
            baseUrl = "https://cdn.nagordola.com.bd/",
            type = ServerType.ALIST,
            isBuiltIn = true
        )

        /** Circle FTP: its titles live in the same library (synced from its catalog API) and
         *  are resolved to files when played; behaves like DhakaFlix everywhere else. */
        val CIRCLE = ServerConfig(
            id = "circle",
            name = "Circle FTP (BDIX)",
            baseUrl = "http://new.circleftp.net:5000/",
            type = ServerType.CIRCLE,
            isBuiltIn = true
        )

        val BUILT_IN_SERVERS = listOf(DHAKAFLIX, CIRCLE, NAGORDOLA)
    }
}
