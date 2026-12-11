package com.example.monthlyexpense.analysis.settings.api

enum class ApiProtocol(val defaultPath: String) {
    CHAT_COMPLETIONS("/chat/completions"), RESPONSES("/responses"), ANTHROPIC_MESSAGES("/messages")
}

fun validApiPath(path: String): Boolean =
    path.length <= 2048 && path.startsWith("/") && path.drop(1).split('/').all {
        it.matches(Regex("[A-Za-z0-9._~-]+")) && it != "." && it != ".."
    }
enum class ApiAuthScheme { BEARER, X_API_KEY }

/** Persisted, non-secret configuration. revision is assigned by SettingsCommands. */
data class ModelProfile(
    val id: String, val displayName: String, val protocol: ApiProtocol,
    val apiRoot: String, val modelId: String, val revision: Long,
    val authScheme: ApiAuthScheme = ApiAuthScheme.BEARER,
    val apiPath: String? = null
) {
    fun hasValidPath(): Boolean = apiPath == null || validApiPath(apiPath)

    /** apiRoot is normalized and validated before being published. */
    val origin: String get() = apiRoot.substringBefore('/', startIndex = 8)
}

private fun String.substringBefore(delimiter: Char, startIndex: Int): String =
    indexOf(delimiter, startIndex).let { if (it < 0) this else substring(0, it) }
