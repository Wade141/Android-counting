package com.example.monthlyexpense.analysis.settings

import com.example.monthlyexpense.analysis.settings.api.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

/** Pure document conversion. Never reads credentials or writes during migration. */
internal class SettingsDocumentCodec {
    private enum class LegacyPreset { OPENAI, DEEPSEEK, CUSTOM }
    fun decode(bytes: ByteArray): AnalysisSettings {
        require(bytes.size <= 262144)
        val json = JSONObject(bytes.toString(Charsets.UTF_8))
        val version = json.getInt("version")
        require(version in 1..3)
        val rows = json.getJSONArray("profiles")
        require(rows.length() <= 20)
        val profiles = (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            val protocol = ApiProtocol.valueOf(row.getString("protocol"))
            val auth = if (version == 1) {
                require(protocol != ApiProtocol.ANTHROPIC_MESSAGES)
                when (LegacyPreset.valueOf(row.getString("preset"))) {
                    LegacyPreset.OPENAI -> require(protocol == ApiProtocol.RESPONSES)
                    LegacyPreset.DEEPSEEK -> require(protocol == ApiProtocol.CHAT_COMPLETIONS)
                    LegacyPreset.CUSTOM -> Unit
                }
                ApiAuthScheme.BEARER
            } else ApiAuthScheme.valueOf(row.getString("authScheme"))
            ModelProfile(row.getString("id"), row.getString("name"), protocol,
                row.getString("root"), row.getString("model"), row.getLong("revision"), auth,
                if (version >= 3 && row.has("path")) row.getString("path") else null)
        }
        val active = if (json.isNull("active")) null else json.getString("active")
        return AnalysisSettings(Collections.unmodifiableList(profiles), active, json.getString("prompt"),
            json.getBoolean("enabled")).also(::validate)
    }
    fun encode(settings: AnalysisSettings): ByteArray {
        validate(settings)
        val rows = JSONArray()
        settings.profiles.forEach {
            rows.put(JSONObject().put("id", it.id).put("name", it.displayName)
                .put("protocol", it.protocol.name).put("authScheme", it.authScheme.name)
                .put("path", it.apiPath).put("root", it.apiRoot).put("model", it.modelId).put("revision", it.revision))
        }
        return JSONObject().put("version", if (settings.profiles.any { it.apiPath != null }) 3 else 2).put("profiles", rows)
            .put("active", settings.activeProfileId ?: JSONObject.NULL).put("prompt", settings.userPrompt)
            .put("enabled", settings.enabled).toString().toByteArray(Charsets.UTF_8)
            .also { require(it.size <= 262144) }
    }
    private fun validate(settings: AnalysisSettings) {
        require(settings.profiles.size <= 20)
        require(settings.profiles.all { it.revision > 0 && ProfileValidation.normalize(it) == it })
        require(settings.profiles.map { it.id }.distinct().size == settings.profiles.size)
        require(settings.activeProfileId == null || settings.profiles.any { it.id == settings.activeProfileId })
        require(settings.userPrompt.codePointCount(0, settings.userPrompt.length) <= 4000)
    }
}
