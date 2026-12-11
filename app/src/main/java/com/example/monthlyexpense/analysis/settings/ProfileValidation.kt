package com.example.monthlyexpense.analysis.settings

import com.example.monthlyexpense.analysis.settings.api.*
import java.net.URI
import java.util.Locale

internal object ProfileValidation {
    fun normalize(profile: ModelProfile): ModelProfile? {
        if (!profile.id.matches(Regex("[A-Za-z0-9_-]{1,80}")) || profile.displayName.isBlank() ||
            profile.displayName.length > 100 || profile.displayName.any { it.isISOControl() } ||
            profile.modelId.isBlank() || profile.modelId.length > 200 ||
            profile.modelId.any { it.isWhitespace() || it.isISOControl() } || profile.apiRoot.length > 2048) return null
        if (!profile.hasValidPath()) return null
        val uri = try { URI(profile.apiRoot) } catch (_: Exception) { return null }
        val path = uri.rawPath.orEmpty().trimEnd('/')
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.rawUserInfo != null ||
            uri.rawQuery != null || uri.rawFragment != null || uri.port !in -1..65535 || uri.port == 0 ||
            path.contains('%') || path.contains("//") || path.split('/').any { it == "." || it == ".." } ||
            path.lowercase(Locale.ROOT).let { it.endsWith("/responses") || it.endsWith("/chat/completions") ||
                it.endsWith("/completions") || it.endsWith("/messages") }) return null
        val host = uri.host.lowercase(Locale.ROOT)
        val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        if (profile.protocol != ApiProtocol.ANTHROPIC_MESSAGES && profile.authScheme != ApiAuthScheme.BEARER) return null
        return profile.copy(apiRoot = "https://$host$port$path")
    }
}
