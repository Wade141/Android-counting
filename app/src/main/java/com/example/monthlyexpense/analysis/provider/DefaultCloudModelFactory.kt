package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransport
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.tools.api.ToolDefinition

internal class DefaultCloudModelFactory(private val transport: ModelTransport) : CloudModelFactory {
    override fun open(profile: ModelProfile, systemPrompt: String, tools: List<ToolDefinition>): CloudModelSession =
        when (profile.protocol) {
            ApiProtocol.CHAT_COMPLETIONS -> ChatCompletionsSession(profile, systemPrompt, tools, transport)
            ApiProtocol.RESPONSES -> OpenAiResponsesSession(profile, systemPrompt, tools, transport)
            ApiProtocol.ANTHROPIC_MESSAGES -> AnthropicMessagesSession(profile, systemPrompt, tools, transport)
        }
}
