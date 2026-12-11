package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.settings.api.ApiAuthScheme
import com.example.monthlyexpense.analysis.settings.api.ApiProtocol

/** Editor defaults only; no credentials, persistence or model capabilities. */
internal interface ProviderPresetCatalog {
    fun list(): List<ProviderPresetDefinition>
}

internal data class ProviderPresetDefinition(val id:String,val label:String,val apiRoot:String,
    val protocol:ApiProtocol,val authScheme:ApiAuthScheme)

internal class StaticProviderPresetCatalog : ProviderPresetCatalog {
    override fun list() = listOf(
        ProviderPresetDefinition("anthropic","Claude","https://api.anthropic.com/v1",ApiProtocol.ANTHROPIC_MESSAGES,ApiAuthScheme.X_API_KEY),
        ProviderPresetDefinition("openai","OpenAI","https://api.openai.com/v1",ApiProtocol.RESPONSES,ApiAuthScheme.BEARER),
        ProviderPresetDefinition("gemini","Gemini","https://generativelanguage.googleapis.com/v1beta/openai",ApiProtocol.CHAT_COMPLETIONS,ApiAuthScheme.BEARER),
        ProviderPresetDefinition("deepseek","DeepSeek","https://api.deepseek.com",ApiProtocol.CHAT_COMPLETIONS,ApiAuthScheme.BEARER),
        ProviderPresetDefinition("openrouter","OpenRouter","https://openrouter.ai/api/v1",ApiProtocol.CHAT_COMPLETIONS,ApiAuthScheme.BEARER)
    )
}
