package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.URI
import java.util.Locale

internal data class ProviderEndpoint(val url: HttpUrl, val origin: String) {
    companion object {
        fun resolve(profile: ModelProfile, suffix: String,
            policy: com.example.monthlyexpense.analysis.provider.spi.ProtocolWirePolicy = DefaultProtocolWirePolicy()): ProviderEndpoint {
            val expected = policy.resolve(profile.protocol, profile.authScheme).suffix
            if (suffix != expected || profile.apiRoot.length > 2048 || profile.modelId.isBlank()) ProviderJson.invalid()
            val uri = URI(profile.apiRoot)
            val path = uri.rawPath.orEmpty().trimEnd('/')
            if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.rawUserInfo != null ||
                uri.rawQuery != null || uri.rawFragment != null || uri.port !in -1..65535 || uri.port == 0 ||
                path.contains('%') || path.contains("//") || path.split('/').any { it == "." || it == ".." } ||
                path.lowercase(Locale.ROOT).let { it.endsWith("/responses") || it.endsWith("/chat/completions") ||
                    it.endsWith("/completions") || it.endsWith("/messages") }) ProviderJson.invalid()
            val root = profile.apiRoot.trimEnd('/').toHttpUrl()
            if (!root.isHttps || root.encodedUsername.isNotEmpty() || root.encodedPassword.isNotEmpty()) ProviderJson.invalid()
            val requestPath = profile.apiPath ?: suffix
            if (!profile.hasValidPath()) ProviderJson.invalid()
            val url = (root.toString().trimEnd('/') + requestPath).toHttpUrl()
            if (url.scheme != root.scheme || url.host != root.host || url.port != root.port) ProviderJson.invalid()
            // Credential AAD uses the settings URI normalization contract. OkHttp may compress
            // IPv6 for the socket URL; that equivalent spelling must not change the stored identity.
            val host = uri.host.lowercase(Locale.ROOT)
            val origin = "https://$host" + if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
            return ProviderEndpoint(url, origin)
        }
    }
}
